package com.distractionmanager.manager.privacy

import com.distractionmanager.manager.storage.DailyNotificationCountRecord
import com.distractionmanager.manager.storage.UsageHourTotals
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AggregateExportTest {
    private val start = LocalDate.of(2026, 11, 1)
    private val end = start.plusDays(3)
    private val emptyDay = DailyAggregate(AggregateCoverage.UNAVAILABLE, AggregateCoverage.UNAVAILABLE, null, null, null, emptyMap())

    @Test
    fun exportUsesAnExplicitAggregateSchemaAndHalfOpenDateRange() {
        val activeDay =
            DailyAggregate(
                notificationCoverage = AggregateCoverage.COMPLETE,
                usageCoverage = AggregateCoverage.PARTIAL,
                notifications = NotificationTotals(8, 2, 5),
                screenOnMillis = 40_000,
                unlockProxyCount = 0,
                byPackage =
                    mapOf(
                        "com.example.second" to AppDailyAggregate(null, NotificationTotals(4, 1, 2)),
                        "com.example.first" to AppDailyAggregate(5_000, NotificationTotals(4, 1, 3)),
                    ),
            )
        val export =
            JSONObject(
                serializeAggregateExport(
                    start,
                    end,
                    mapOf(end to activeDay, start.plusDays(2) to emptyDay, start.minusDays(1) to activeDay, start to activeDay),
                ),
            )

        assertKeys(export, "schemaVersion", "period", "days")
        assertEquals(1, export.getInt("schemaVersion"))
        val period = export.getJSONObject("period")
        assertKeys(period, "startInclusive", "endExclusive")
        assertEquals(start.toString(), period.getString("startInclusive"))
        assertEquals(end.toString(), period.getString("endExclusive"))

        val days = export.getJSONArray("days")
        assertEquals(2, days.length())
        val day = days.getJSONObject(0)
        assertKeys(day, "date", "coverage", "notifications", "screenOnMillis", "unlockProxyCount", "apps")
        assertEquals(start.toString(), day.getString("date"))
        assertEquals(40_000L, day.getLong("screenOnMillis"))
        assertEquals(0L, day.getLong("unlockProxyCount"))

        val coverage = day.getJSONObject("coverage")
        assertKeys(coverage, "notifications", "usage")
        assertEquals("complete", coverage.getString("notifications"))
        assertEquals("partial", coverage.getString("usage"))

        val totals = day.getJSONObject("notifications")
        assertKeys(totals, "observed", "confirmedHeld", "leftToAndroid")
        assertEquals(8L, totals.getLong("observed"))
        assertEquals(2L, totals.getLong("confirmedHeld"))
        assertEquals(5L, totals.getLong("leftToAndroid"))

        val apps = day.getJSONArray("apps")
        assertEquals(2, apps.length())
        val firstApp = apps.getJSONObject(0)
        assertKeys(firstApp, "packageName", "foregroundMillis", "notifications")
        assertEquals("com.example.first", firstApp.getString("packageName"))
        assertEquals(5_000L, firstApp.getLong("foregroundMillis"))
        val appTotals = firstApp.getJSONObject("notifications")
        assertKeys(appTotals, "observed", "confirmedHeld", "leftToAndroid")
        assertEquals(4L, appTotals.getLong("observed"))
        assertEquals(1L, appTotals.getLong("confirmedHeld"))
        assertEquals(3L, appTotals.getLong("leftToAndroid"))
        assertEquals("com.example.second", apps.getJSONObject(1).getString("packageName"))
        assertTrue(apps.getJSONObject(1).isNull("foregroundMillis"))

        val unavailable = days.getJSONObject(1)
        assertEquals(start.plusDays(2).toString(), unavailable.getString("date"))
        assertEquals("unavailable", unavailable.getJSONObject("coverage").getString("usage"))
        assertTrue(unavailable.has("screenOnMillis") && unavailable.isNull("screenOnMillis"))
        assertTrue(unavailable.has("unlockProxyCount") && unavailable.isNull("unlockProxyCount"))
        assertTrue(unavailable.has("notifications") && unavailable.isNull("notifications"))
        assertEquals(0, unavailable.getJSONArray("apps").length())
    }

    @Test
    fun observationOnlyRowsExportNullOutcomesWithoutProfileIdentifiers() {
        val days =
            projectAggregateExportDays(
                UsageHourTotals(emptyMap(), emptyList()),
                listOf(
                    DailyNotificationCountRecord("com.example.app", 0, start.toEpochDay(), 2, 0, 0),
                    DailyNotificationCountRecord("com.example.app", 10, start.toEpochDay(), 3, 0, 0),
                ),
            )
        val day = JSONObject(serializeAggregateExport(start, end, days)).getJSONArray("days").getJSONObject(0)
        assertEquals("partial", day.getJSONObject("coverage").getString("notifications"))
        assertEquals("unavailable", day.getJSONObject("coverage").getString("usage"))
        val app = day.getJSONArray("apps").getJSONObject(0)
        assertKeys(app, "packageName", "foregroundMillis", "notifications")

        for (totals in listOf(day.getJSONObject("notifications"), app.getJSONObject("notifications"))) {
            assertKeys(totals, "observed", "confirmedHeld", "leftToAndroid")
            assertEquals(5L, totals.getLong("observed"))
            assertTrue(totals.isNull("confirmedHeld"))
            assertTrue(totals.isNull("leftToAndroid"))
        }
    }

    @Test
    fun marksTheKnownInterruptionWithoutInventingMissingObservations() {
        val days =
            projectAggregateExportDays(
                UsageHourTotals(emptyMap(), emptyList()),
                listOf(
                    DailyNotificationCountRecord("com.example.app", 0, start.toEpochDay(), 2, 0, 0),
                    DailyNotificationCountRecord("com.example.app", 0, start.plusDays(2).toEpochDay(), 3, 0, 0),
                ),
                lastCountInterruption = start,
            )
        val exported = JSONObject(serializeAggregateExport(start, end, days)).getJSONArray("days")
        assertEquals(2, exported.length())
        val interrupted = exported.getJSONObject(0)
        assertEquals(start.toString(), interrupted.getString("date"))
        val coverage = interrupted.getJSONObject("coverage")
        assertEquals("partial", coverage.getString("notifications"))
        assertTrue(coverage.getBoolean("notificationCountingInterrupted"))
        assertEquals(2L, interrupted.getJSONObject("notifications").getLong("observed"))
        assertTrue(!exported.getJSONObject(1).getJSONObject("coverage").has("notificationCountingInterrupted"))
    }

    @Test
    fun emptyExportPreservesItsRequestedPeriod() {
        val export = JSONObject(serializeAggregateExport(start, end, emptyMap()))
        assertEquals(start.toString(), export.getJSONObject("period").getString("startInclusive"))
        assertEquals(0, export.getJSONArray("days").length())
    }

    @Test
    fun malformedRowsCannotSerializeFreeTextOrContradictCoverage() {
        assertThrows(IllegalArgumentException::class.java) {
            val day = emptyDay.copy(byPackage = mapOf("Synthetic sender name" to AppDailyAggregate(null, null)))
            serializeAggregateExport(start, end, mapOf(start to day))
        }
        assertThrows(IllegalArgumentException::class.java) {
            emptyDay.copy(byPackage = mapOf("com.example.app" to AppDailyAggregate(1_000, null)))
        }
        assertThrows(IllegalArgumentException::class.java) { NotificationTotals(1, 1, 1) }
        assertThrows(IllegalArgumentException::class.java) { serializeAggregateExport(start, start, emptyMap()) }
    }

    private fun assertKeys(
        json: JSONObject,
        vararg expected: String,
    ) {
        assertEquals(expected.toSet(), json.keys().asSequence().toSet())
    }
}
