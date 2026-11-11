package com.distractionmanager.manager.share

import android.content.Context
import android.content.res.Configuration
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.share.DailyHeldSummary
import com.distractionmanager.domain.share.DailyScreenTime
import com.distractionmanager.domain.share.buildWeeklyShareCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.NumberFormat
import java.time.Duration
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.time.format.FormatStyle
import java.util.Locale

class WeeklyShareCardBitmapTest {
    private val start = LocalDate.of(2026, 11, 1)
    private val end = start.plusWeeks(1)

    @Test
    fun formatsInclusiveDatesAndHeldCountInTheSelectedLocale() {
        val context = localizedContext(Locale.GERMANY)
        val card =
            buildWeeklyShareCard(
                end,
                mapOf(start to DailyHeldSummary(mapOf("app.synthetic" to 1234), fullyObserved = false)),
                emptyMap(),
            )
        val content = formatWeeklyShareCard(context, card) { "Fixture app" }
        val dates = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.GERMANY)

        assertEquals("${dates.format(start)} – ${dates.format(end.minusDays(1))}", content.dateRange)
        assertEquals(NumberFormat.getIntegerInstance(Locale.GERMANY).format(1234), content.heldCount)
        assertEquals("Partial notification coverage", content.heldCoverage)
        assertEquals(listOf("Fixture app"), content.leadingAppLabels)
        assertEquals("Unavailable", content.screenTime)
        assertNull(content.screenTimeDetail)
    }

    @Test
    fun usesLocalizedDigitsForNumbersAndDates() {
        val locale = Locale.forLanguageTag("ar-EG")
        val context = localizedContext(locale)
        val card = buildWeeklyShareCard(end, mapOf(start to DailyHeldSummary(mapOf("app.fixture" to 123), true)), emptyMap())

        val content = formatWeeklyShareCard(context, card) { null }
        val digits = DecimalStyle.of(locale)

        assertEquals(NumberFormat.getIntegerInstance(locale).format(123), content.heldCount)
        assertTrue(content.dateRange.contains(digits.zeroDigit + 1))
        assertFalse(content.dateRange.contains("2026"))
    }

    @Test
    fun labelsPartialScreenTimeAndOnlyFormatsComparableTrends() {
        val context = localizedContext(Locale.US)
        val previous = start.minusWeeks(1)
        val fullTime =
            (0L..6L).associate { previous.plusDays(it) to DailyScreenTime(Duration.ofMinutes(30), fullyObserved = true) } +
                (0L..6L).associate { start.plusDays(it) to DailyScreenTime(Duration.ofMinutes(20), fullyObserved = true) }
        val complete = formatWeeklyShareCard(context, buildWeeklyShareCard(end, emptyMap(), fullTime)) { null }
        val partialTime = fullTime + (start to DailyScreenTime(Duration.ofSeconds(25), fullyObserved = false))
        val partial = formatWeeklyShareCard(context, buildWeeklyShareCard(end, emptyMap(), partialTime)) { null }

        assertEquals("2 h 20 min", complete.screenTime)
        assertEquals("1 h 10 min less than the previous week", complete.screenTimeDetail)
        assertEquals("Partial screen-time coverage", partial.screenTimeDetail)
    }

    @Test
    fun limitsTiedAppRowsAndNeverFallsBackToAnInternalAppKey() {
        val context = localizedContext(Locale.US)
        val counts = (1..6).associate { "app.internal.$it" to 4L }
        val card = buildWeeklyShareCard(end, mapOf(start to DailyHeldSummary(counts, fullyObserved = true)), emptyMap())

        val content =
            formatWeeklyShareCard(context, card) { key ->
                if (key.endsWith(".1")) null else "Fixture ${key.last()}"
            }
        val missing = formatWeeklyShareCard(context, card) { it }

        assertEquals(listOf("Fixture 2", "Fixture 3", "Fixture 4", "Fixture 5"), content.leadingAppLabels)
        assertEquals("2 more tied apps", content.additionalAppLabel)
        assertTrue(missing.leadingAppLabels.isEmpty())
        assertEquals("App labels unavailable", missing.additionalAppLabel)
        assertFalse(content.toString().contains("app.internal"))
    }

    @Test
    fun longAppLabelWrapsWithinTheImage() {
        val context = localizedContext(Locale.US)
        val card =
            buildWeeklyShareCard(
                end,
                mapOf(start to DailyHeldSummary(mapOf("app.synthetic" to 1), fullyObserved = true)),
                emptyMap(),
            )
        val short = renderWeeklyShareCardBitmap(context, card, "Fixture manager", "https://example.test/download") { "Short app" }
        val long =
            renderWeeklyShareCardBitmap(context, card, "Fixture manager", "https://example.test/download") {
                "A synthetic application name long enough to wrap across the weekly card"
            }
        try {
            assertEquals(1080, short.width)
            assertEquals(short.width, long.width)
            assertTrue(long.height > short.height)
            val pixels = IntArray(long.width * long.height)
            long.getPixels(pixels, 0, long.width, 0, 0, long.width, long.height)
            assertTrue(pixels.any { it != pixels[0] })
        } finally {
            short.recycle()
            long.recycle()
        }
    }

    private fun localizedContext(locale: Locale): Context {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val configuration = Configuration(app.resources.configuration).apply { setLocale(locale) }
        return app.createConfigurationContext(configuration)
    }
}
