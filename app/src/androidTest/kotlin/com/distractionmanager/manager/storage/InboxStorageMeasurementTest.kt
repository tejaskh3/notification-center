package com.distractionmanager.manager.storage

import android.os.Bundle
import android.os.SystemClock
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.capture.ChatGroupKey
import com.distractionmanager.domain.capture.ChatSource
import com.distractionmanager.domain.capture.NotificationCountSource
import com.distractionmanager.domain.capture.ObservedNotificationCount
import com.distractionmanager.domain.capture.SenderIdScope
import com.distractionmanager.domain.capture.VerifiedSenderId
import com.distractionmanager.domain.digest.DigestHoldKind
import com.distractionmanager.domain.digest.DigestOccurrence
import com.distractionmanager.domain.digest.DigestSlotAlias
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicLongArray
import java.util.concurrent.atomic.AtomicReference

class InboxStorageMeasurementTest {
    private enum class StoragePhase {
        INSIGHTS,
        INBOX_WRITE,
        DIGEST_CLAIM,
        EXPIRY,
    }

    private data class StorageSample(
        val phase: StoragePhase,
        val databaseBytes: Long,
        val walBytes: Long,
        val sharedMemoryBytes: Long,
    ) {
        val bytes: Long get() = databaseBytes + walBytes + sharedMemoryBytes
    }

    @Test
    fun measureSyntheticInboxStorage() =
        runBlocking {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val arguments = InstrumentationRegistry.getArguments()
            assumeTrue(arguments.getString("measureInboxStorage") == "true")
            val includeAppData = arguments.getString("measureAppDataStorage") == "true"
            val includeDigest = arguments.getString("includeDigestStorage") == "true"
            val includeInsights = arguments.getString("includeInsightsStorage") == "true"
            val includeChatIdentity = arguments.getString("includeChatIdentityStorage") == "true"
            val turnoverDays = if (arguments.getString("measureInboxTurnover") == "true") 30 else 0
            val perAlertWrites = arguments.getString("measurePerAlertWrites") == "true"
            val reduceRetention = arguments.getString("measureRetentionReduction") == "true"
            val context = instrumentation.targetContext
            val path = File.createTempFile("inbox-storage-", ".db", context.noBackupFilesDir)
            val database = ManagerDatabase.open(context, path)
            val wal = File(path.path + "-wal")
            val sharedMemory = File(path.path + "-shm")

            fun footprint() = path.length() + wal.length() + sharedMemory.length()
            val peak = AtomicReference(StorageSample(StoragePhase.INSIGHTS, 0, 0, 0))
            val phase = AtomicReference(StoragePhase.INSIGHTS)
            val phasePeaks = AtomicLongArray(StoragePhase.entries.size)
            val appDataRoots =
                if (includeAppData) {
                    listOf(
                        context.dataDir,
                        context.createDeviceProtectedStorageContext().dataDir,
                    ).distinct()
                } else {
                    emptyList()
                }

            fun appDataBytes() =
                appDataRoots.sumOf { root ->
                    root
                        .walkTopDown()
                        .onEnter { !Files.isSymbolicLink(it.toPath()) }
                        .filter { Files.isRegularFile(it.toPath(), LinkOption.NOFOLLOW_LINKS) }
                        .sumOf(File::length)
                }
            val initialAppDataBytes = appDataBytes()
            val peakAppDataBytes = AtomicLong(initialAppDataBytes)

            fun sampleFootprint() {
                val sample = StorageSample(phase.get(), path.length(), wal.length(), sharedMemory.length())
                peak.accumulateAndGet(sample) { previous, current -> if (current.bytes > previous.bytes) current else previous }
                phasePeaks.accumulateAndGet(sample.phase.ordinal, sample.bytes, ::maxOf)
                if (includeAppData) peakAppDataBytes.accumulateAndGet(appDataBytes(), ::maxOf)
            }
            val sampler =
                if (turnoverDays > 0 || reduceRetention || includeAppData) {
                    launch(Dispatchers.IO) {
                        while (true) {
                            sampleFootprint()
                            delay(5)
                        }
                    }
                } else {
                    null
                }
            try {
                var retentionDays = 90
                val store = InboxStore(database) { retentionDays }
                val claims = if (includeDigest) DigestClaimStore(database) else null
                val now = Instant.parse("2026-11-11T10:00:00Z")
                if (includeInsights) {
                    seedInsightsHistory(database, now.atOffset(ZoneOffset.UTC).toLocalDate(), ::sampleFootprint)
                }
                val insightsBytes = if (includeInsights) footprint() else 0L
                var previewBytes = 0L
                var fillPeak = 0L
                var expiredRows = 0
                var expiryMillis = 0L
                val started = SystemClock.elapsedRealtime()
                val firstDay = now.minus(89, ChronoUnit.DAYS)
                repeat(90 + turnoverDays) { day ->
                    phase.set(StoragePhase.INBOX_WRITE)
                    val saved = firstDay.plus(day.toLong(), ChronoUnit.DAYS).toEpochMilli()

                    suspend fun saveRow(withinDay: Int) {
                        val row = day * 1000 + withinDay + 1
                        val source = ChatSource("com.example.synthetic.app${row % 25}", (row % 2).toLong())
                        val preview = fixturePreview(row)
                        val verifiedChat = includeChatIdentity && row % 25 < 5
                        val group =
                            if (verifiedChat && row % 3 == 0) {
                                ChatGroupKey(source, "fixture-conversation-stable-identifier-v1-${row % 300}")
                            } else {
                                null
                            }
                        val sender =
                            if (verifiedChat) {
                                val scope = if (group == null) SenderIdScope.DIRECT else SenderIdScope.GROUP
                                InboxVerifiedSender.from(
                                    VerifiedSenderId.StableId("fixture-sender-stable-identifier-v1-${row % 300}", scope),
                                )
                            } else {
                                null
                            }
                        previewBytes += preview.toByteArray().size
                        val id =
                            requireNotNull(
                                store.save(
                                    InboxEntry(
                                        sourcePackage = source.packageName,
                                        profileId = source.profileId.toInt(),
                                        sourceKey = "alert-key-$row",
                                        generation = 1,
                                        postedAtMillis = saved + withinDay,
                                        savedAtMillis = saved + withinDay,
                                        title = "Synthetic alert $row",
                                        preview = preview,
                                        reason = "APP_MODE",
                                        ordinaryDisposition = "BATCH",
                                        digestHoldKind = if (includeDigest) DigestHoldKind.ORDINARY_BATCH.name else null,
                                        sourceLabel = "Fixture ${row % 25}",
                                        senderLabel = "Synthetic sender ${row % 100}",
                                        verifiedSender = sender,
                                    ),
                                    verifiedGroup = group,
                                ),
                            )
                        if (row % 4 == 0) store.markHandled(id, Instant.ofEpochMilli(saved + 10_000))
                        if (withinDay % 250 == 0) sampleFootprint()
                    }

                    if (perAlertWrites) {
                        repeat(1000) { saveRow(it) }
                    } else {
                        database.writeTransaction { repeat(1000) { saveRow(it) } }
                    }
                    sampleFootprint()
                    if (claims != null) {
                        phase.set(StoragePhase.DIGEST_CLAIM)
                        database.fixtureExec(
                            """
                            INSERT INTO confirmed_inbox_removal (inboxId)
                            SELECT id FROM inbox_entry WHERE savedAtMillis BETWEEN ? AND ? AND handledAtMillis IS NULL
                            """.trimIndent(),
                            saved,
                            saved + 999,
                        )
                        val nominal = Instant.ofEpochMilli(saved).plusSeconds(10)
                        val date = nominal.atOffset(ZoneOffset.UTC).toLocalDate()
                        val slot = DigestOccurrence(nominal, setOf(DigestSlotAlias(date, 600)))
                        val candidates = claims.candidates(slot, nominal, retentionDays)
                        assertEquals(750, candidates.size)
                        val claim = claims.claim(slot, candidates.keys, nominal, retentionDays)
                        assertTrue(claim is DigestClaimResult.Ready && claim.itemCount == 750)
                        sampleFootprint()
                    }
                    if (day == 89) fillPeak = peak.get().bytes
                    if (day >= 90) {
                        phase.set(StoragePhase.EXPIRY)
                        val expiryStarted = SystemClock.elapsedRealtime()
                        val removed = store.prune(Instant.ofEpochMilli(saved + 1_000))
                        expiryMillis += SystemClock.elapsedRealtime() - expiryStarted
                        assertEquals(1_000, removed)
                        expiredRows += removed
                        sampleFootprint()
                    }
                }
                val writeMillis = SystemClock.elapsedRealtime() - started
                val measuredAt = now.plus(turnoverDays.toLong(), ChronoUnit.DAYS).plusSeconds(1)
                assertEquals(turnoverDays * 1_000, expiredRows)
                val reductionStarted = SystemClock.elapsedRealtime()
                val removedByReduction =
                    if (reduceRetention) {
                        phase.set(StoragePhase.EXPIRY)
                        retentionDays = 7
                        // Expired content must already be hidden before its physical deletion.
                        assertEquals(5_250, store.unreadCount(measuredAt))
                        store.prune(measuredAt).also { assertEquals(83_000, it) }
                    } else {
                        0
                    }
                val reductionMillis = if (reduceRetention) SystemClock.elapsedRealtime() - reductionStarted else 0L
                val remainingRows = 90_000 - removedByReduction
                val latestUnread = (90 + turnoverDays) * 1_000 - 1
                val searchStarted = SystemClock.elapsedRealtimeNanos()
                val item = store.page(reference(latestUnread), history = false, measuredAt).entries.single()
                val searchMicros = (SystemClock.elapsedRealtimeNanos() - searchStarted) / 1_000
                assertEquals(fixturePreview(latestUnread), item.preview)
                assertEquals(remainingRows * 3 / 4, store.unreadCount(measuredAt))
                if (expiredRows + removedByReduction > 0) {
                    database.fixtureQuery("SELECT rowid FROM inbox_search WHERE inbox_search MATCH 'reference00000001'") { rows ->
                        assertTrue("Expired references should be removed from the search index", !rows.step())
                    }
                }

                val payload =
                    database.fixtureQuery(
                        """
                        SELECT count(*), count(compressedPreview),
                               sum(coalesce(length(CAST(preview AS BLOB)), 0) + coalesce(length(compressedPreview), 0))
                        FROM inbox_entry
                        """.trimIndent(),
                    ) { rows ->
                        assertTrue(rows.step())
                        assertEquals(remainingRows, rows.getInt(0))
                        "compressed_rows=${rows.getLong(1)} stored_preview_bytes=${rows.getLong(2)}"
                    }
                if (includeDigest) {
                    assertRowCount(database, "digest_attempt", 90 + turnoverDays)
                    assertRowCount(database, "digest_alias_claim", 90 + turnoverDays)
                    assertRowCount(database, "digest_item_claim", remainingRows * 3 / 4)
                    assertRowCount(database, "confirmed_inbox_removal", remainingRows * 3 / 4)
                }
                if (includeChatIdentity) {
                    database.fixtureQuery(
                        "SELECT COUNT(verifiedSenderValue), COUNT(verifiedConversationId) FROM inbox_entry",
                    ) { rows ->
                        assertTrue(rows.step())
                        assertEquals(remainingRows / 5, rows.getInt(0))
                        assertTrue(rows.getInt(1) in 1 until rows.getInt(0))
                    }
                }
                val ftsSegmentBytes =
                    database.fixtureQuery("SELECT coalesce(sum(length(block)), 0) FROM inbox_search_data") { rows ->
                        assertTrue(rows.step())
                        rows.getLong(0)
                    }
                database.fixtureQuery("PRAGMA integrity_check") { rows ->
                    assertTrue(rows.step())
                    assertEquals("ok", rows.getText(0))
                }
                sampler?.cancelAndJoin()
                database.fixtureQuery("PRAGMA wal_checkpoint(TRUNCATE)") { rows ->
                    assertTrue(rows.step())
                    assertEquals(0, rows.getInt(0))
                }
                val peakByPhase =
                    StoragePhase.entries.joinToString(
                        " ",
                    ) { "${it.name.lowercase()}_peak_bytes=${phasePeaks.get(it.ordinal)}" }
                val maximum = peak.get()
                val report =
                    "rows=$remainingRows expired_rows=$expiredRows expiry_ms=$expiryMillis " +
                        "reduced_retention_rows=$removedByReduction reduction_ms=$reductionMillis " +
                        "insights_seeded=$includeInsights insights_seeded_bytes=$insightsBytes digest_seeded=$includeDigest " +
                        "chat_identity_seeded=$includeChatIdentity per_alert_writes=$perAlertWrites " +
                        "input_preview_bytes=$previewBytes $payload fts_segment_bytes=$ftsSegmentBytes fill_peak_bytes=$fillPeak " +
                        "peak_sampled_bytes=${maximum.bytes} checkpointed_bytes=${footprint()} write_ms=$writeMillis " +
                        "prefix_search_us=$searchMicros peak_phase=${maximum.phase.name.lowercase()} " +
                        "peak_database_bytes=${maximum.databaseBytes} peak_wal_bytes=${maximum.walBytes} " +
                        "peak_shm_bytes=${maximum.sharedMemoryBytes} $peakByPhase"
                val appDataReport =
                    if (includeAppData) {
                        " app_data_initial_bytes=$initialAppDataBytes app_data_peak_bytes=${peakAppDataBytes.get()}" +
                            " app_data_checkpointed_bytes=${appDataBytes()}"
                    } else {
                        ""
                    }
                instrumentation.sendStatus(0, Bundle().apply { putString("inbox_storage", report + appDataReport) })
            } finally {
                sampler?.cancelAndJoin()
                database.close()
                android.database.sqlite.SQLiteDatabase
                    .deleteDatabase(path)
            }
        }

    @Test
    fun measurePopulatedV17Upgrade() = measurePopulatedUpgrade(17)

    @Test
    fun measurePopulatedV18Upgrade() = measurePopulatedUpgrade(18)

    private fun measurePopulatedUpgrade(sourceVersion: Int) =
        runBlocking {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            assumeTrue(InstrumentationRegistry.getArguments().getString("measurePopulatedV${sourceVersion}Upgrade") == "true")
            val context = instrumentation.targetContext
            val path = File(context.noBackupFilesDir, "v$sourceVersion-upgrade-fixture.db")
            check(path.isFile) { "Seed the Room v$sourceVersion fixture before running this measurement" }
            BundledSQLiteDriver().open(path.path).use { old ->
                old.prepare("PRAGMA user_version").use { rows ->
                    assertTrue(rows.step())
                    assertEquals(sourceVersion, rows.getInt(0))
                }
            }
            val wal = File(path.path + "-wal")
            val shm = File(path.path + "-shm")

            fun footprint() = path.length() + wal.length() + shm.length()
            val initial = footprint()
            val peak = AtomicLong(initial)
            val sampler =
                launch(Dispatchers.IO) {
                    while (true) {
                        peak.accumulateAndGet(footprint(), ::maxOf)
                        delay(5)
                    }
                }
            val database = ManagerDatabase.open(context, path)
            try {
                val started = SystemClock.elapsedRealtime()
                val store = InboxStore(database) { 90 }
                val now = Instant.parse("2026-11-11T10:00:00Z").plus(30, ChronoUnit.DAYS).plusSeconds(1)
                assertEquals(67_500, store.unreadCount(now))
                val upgradeMillis = SystemClock.elapsedRealtime() - started
                sampler.cancelAndJoin()
                peak.accumulateAndGet(footprint(), ::maxOf)

                val latest = 119_999
                assertEquals(fixturePreview(latest), store.search(reference(latest), history = false, now).single().preview)
                assertRowCount(database, "inbox_entry", 90_000)
                assertRowCount(database, "inbox_generation", 90_000)
                assertRowCount(database, "confirmed_inbox_removal", 67_500)
                assertRowCount(database, "digest_item_claim", 67_500)
                database.fixtureQuery("SELECT COUNT(verifiedSenderValue), COUNT(verifiedConversationId) FROM inbox_entry") { rows ->
                    assertTrue(rows.step())
                    assertEquals(18_000, rows.getInt(0))
                    assertEquals(6_000, rows.getInt(1))
                }
                database.fixtureQuery("PRAGMA integrity_check") { rows ->
                    assertTrue(rows.step())
                    assertEquals("ok", rows.getText(0))
                }
                database.fixtureQuery("PRAGMA wal_checkpoint(TRUNCATE)") { rows ->
                    assertTrue(rows.step())
                    assertEquals(0, rows.getInt(0))
                }
                val report =
                    "source_version=$sourceVersion rows=90000 initial_bytes=$initial peak_sampled_bytes=${peak.get()} " +
                        "checkpointed_bytes=${footprint()} first_access_ms=$upgradeMillis"
                instrumentation.sendStatus(0, Bundle().apply { putString("populated_upgrade", report) })
            } finally {
                sampler.cancelAndJoin()
                database.close()
            }
        }

    private suspend fun assertRowCount(
        database: ManagerDatabase,
        table: String,
        expected: Int,
    ) {
        database.fixtureQuery("SELECT count(*) FROM $table") { rows ->
            assertTrue(rows.step())
            assertEquals(table, expected, rows.getInt(0))
        }
    }

    private suspend fun seedInsightsHistory(
        database: ManagerDatabase,
        endExclusive: LocalDate,
        sampleFootprint: () -> Unit,
    ) {
        val usage = database.usageDao()
        val counts = NotificationCountStore(database)
        val sources = List(50) { NotificationCountSource("com.example.synthetic.app${it % 25}", (it / 25).toLong()) }
        val start = endExclusive.minusDays(365)
        repeat(365) { day ->
            val date = start.plusDays(day.toLong())
            val midnight = date.atStartOfDay().toInstant(ZoneOffset.UTC)
            database.writeTransaction {
                for (firstHour in 0..20 step 4) {
                    val from = midnight.plus(firstHour.toLong(), ChronoUnit.HOURS).toEpochMilli()
                    val end = midnight.plus((firstHour + 4).toLong(), ChronoUnit.HOURS).toEpochMilli()
                    val epochDay = date.toEpochDay()
                    val coveredHours = firstHour until firstHour + 4
                    val activeHours = coveredHours.filter { it in 7..22 }
                    usage.insertWindow(UsageWindowRecord(from, end, "Z"))
                    usage.insertCoverage(coveredHours.map { hour -> UsageHourCoverageRecord(from, epochDay, hour, 0, 3_600_000) })
                    if (activeHours.isNotEmpty()) {
                        usage.insertAppHours(
                            activeHours.flatMap { hour ->
                                List(6) { app ->
                                    val packageName = sources[(day + hour + app) % 25].packageName
                                    UsageAppHourRecord(from, epochDay, hour, 0, packageName, 180_000, 1)
                                }
                            },
                        )
                    }
                    usage.insertDeviceDays(
                        listOf(
                            UsageDeviceDayRecord(
                                from,
                                epochDay,
                                end - from,
                                end - from,
                                activeHours.size * 1_200_000L,
                                activeHours.size * 2L,
                            ),
                        ),
                    )
                }
                val observed = sources.map { ObservedNotificationCount(it, date, 20) }
                assertEquals(NotificationCountWriteResult.APPLIED, counts.record(day.toLong(), observed))
            }
            sampleFootprint()
        }
        val lastDayCounts = counts.snapshot(endExclusive.minusDays(1), endExclusive)
        assertEquals(50, lastDayCounts.rows.size)
        assertEquals(1_000L, lastDayCounts.rows.sumOf { it.observed })
        val lastDay = endExclusive.minusDays(1)
        val lastDayUsage = UsageStore(database).totals(lastDay, lastDay, ZoneOffset.UTC)
        assertEquals(24, lastDayUsage.coverage.size)
        assertEquals(96, lastDayUsage.apps.size)
        assertEquals(1, lastDayUsage.device.size)
    }

    private fun reference(row: Int): String = "Reference" + row.toString().padStart(8, '0')

    private fun fixturePreview(row: Int): String =
        buildString {
            append(reference(row)).append(' ')
            val length = 320 + row % 705
            var choice = row
            while (this.length < length) {
                append(sentences[Math.floorMod(choice, sentences.size)]).append(' ')
                choice = choice * 31 + 17
            }
            setLength(length)
        }

    private companion object {
        val sentences =
            listOf(
                "Your parcel is at the locker. Bring the pickup reference and a photo ID.",
                "The study group moved to the second floor after the library closed.",
                "La réservation est confirmée. Consultez le message pour l’heure exacte.",
                "आपकी यात्रा का समय बदल गया है। नया समय टिकट में देखें।",
                "تم تأكيد الطلب. يرجى مراجعة التفاصيل قبل الاستلام.",
                "ご注文を確認しました。受け取り予定はアプリで確認できます。",
                "Payment completed. The invoice is ready in your account.",
                "The appointment moved to Friday. Please confirm that the new time works.",
                "Café fermé ce matin. Les commandes seront disponibles cet après-midi.",
                "गाड़ी दूसरे प्लेटफ़ॉर्म से रवाना होगी। घोषणा पर ध्यान दें।",
            )
    }
}
