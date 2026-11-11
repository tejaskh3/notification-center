package com.distractionmanager.manager.storage

import android.os.Bundle
import android.os.SystemClock
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit

class InboxStorageMeasurementTest {
    @Test
    fun measureNinetyDaysOfSyntheticInboxStorage() =
        runBlocking {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            assumeTrue(InstrumentationRegistry.getArguments().getString("measureInboxStorage") == "true")
            val context = instrumentation.targetContext
            val path = File.createTempFile("inbox-storage-", ".db", context.noBackupFilesDir)
            val database =
                Room
                    .databaseBuilder(context, ManagerDatabase::class.java, path.path)
                    .setJournalMode(androidx.room.RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                    .build()
            try {
                val store = InboxStore(database) { 90 }
                val now = Instant.parse("2026-11-11T10:00:00Z")
                val wal = File(path.path + "-wal")
                val sharedMemory = File(path.path + "-shm")

                fun footprint() = path.length() + wal.length() + sharedMemory.length()
                var peak = 0L
                var previewBytes = 0L
                val started = SystemClock.elapsedRealtime()
                repeat(90) { day ->
                    val saved = now.minus((89 - day).toLong(), ChronoUnit.DAYS).toEpochMilli()
                    database.withTransaction {
                        repeat(1000) { withinDay ->
                            val row = day * 1000 + withinDay + 1
                            val preview = fixturePreview(row)
                            previewBytes += preview.toByteArray().size
                            val id =
                                requireNotNull(
                                    store.save(
                                        InboxEntry(
                                            sourcePackage = "com.example.synthetic.app${row % 25}",
                                            profileId = row % 2,
                                            sourceKey = "alert-key-$row",
                                            generation = 1,
                                            postedAtMillis = saved + withinDay,
                                            savedAtMillis = saved + withinDay,
                                            title = "Synthetic alert $row",
                                            preview = preview,
                                            reason = "APP_MODE",
                                            ordinaryDisposition = "BATCH",
                                            sourceLabel = "Fixture ${row % 25}",
                                            senderLabel = "Synthetic sender ${row % 100}",
                                        ),
                                    ),
                                )
                            if (row % 4 == 0) store.markHandled(id, Instant.ofEpochMilli(saved + 10_000))
                            if (withinDay % 250 == 0) peak = maxOf(peak, footprint())
                        }
                    }
                    peak = maxOf(peak, footprint())
                }
                val writeMillis = SystemClock.elapsedRealtime() - started
                val searchStarted = SystemClock.elapsedRealtimeNanos()
                val item = store.page("reference00089999", history = false, now).entries.single()
                val searchMicros = (SystemClock.elapsedRealtimeNanos() - searchStarted) / 1_000
                assertEquals(fixturePreview(89_999), item.preview)
                assertEquals(67_500, store.unreadCount(now))

                val sqlite = database.openHelper.writableDatabase
                val payload =
                    sqlite
                        .query(
                            """
                            SELECT count(compressedPreview),
                                   sum(length(CAST(preview AS BLOB)) + coalesce(length(compressedPreview), 0))
                            FROM inbox_entry
                            """.trimIndent(),
                        ).use { rows ->
                            assertTrue(rows.moveToFirst())
                            "compressed_rows=${rows.getLong(0)} stored_preview_bytes=${rows.getLong(1)}"
                        }
                val ftsSegmentBytes =
                    sqlite.query("SELECT coalesce(sum(length(block)), 0) FROM inbox_search_segments").use { rows ->
                        assertTrue(rows.moveToFirst())
                        rows.getLong(0)
                    }
                sqlite.query("PRAGMA integrity_check").use { rows ->
                    assertTrue(rows.moveToFirst())
                    assertEquals("ok", rows.getString(0))
                }
                sqlite.query("PRAGMA wal_checkpoint(TRUNCATE)").use { rows ->
                    assertTrue(rows.moveToFirst())
                    assertEquals(0, rows.getInt(0))
                }
                val report =
                    "rows=90000 original_preview_bytes=$previewBytes $payload fts_segment_bytes=$ftsSegmentBytes " +
                        "peak_sampled_bytes=$peak checkpointed_bytes=${footprint()} write_ms=$writeMillis prefix_search_us=$searchMicros"
                instrumentation.sendStatus(0, Bundle().apply { putString("inbox_storage", report) })
            } finally {
                database.close()
                android.database.sqlite.SQLiteDatabase
                    .deleteDatabase(path)
            }
        }

    private fun fixturePreview(row: Int): String =
        buildString {
            append("Reference").append(row.toString().padStart(8, '0')).append(' ')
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
