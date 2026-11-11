package com.distractionmanager.manager.storage

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.Instant

class BundledInboxSearchTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val migration = MigrationTestHelper(instrumentation, ManagerDatabase::class.java)

    @Test
    fun bundledRoomReadsAndUpdatesExistingPlatformInbox() =
        runBlocking {
            val context = instrumentation.targetContext
            val file = File.createTempFile("bundled-inbox-", ".db", context.noBackupFilesDir)

            fun builder() = Room.databaseBuilder(context, ManagerDatabase::class.java, file.path)
            val now = Instant.parse("2026-11-11T09:00:00Z")
            val preview = "Café भारत. Pickup reference. ".repeat(40)
            try {
                val platform = builder().build()
                val id =
                    try {
                        requireNotNull(
                            InboxStore(platform).save(
                                InboxEntry(
                                    sourcePackage = "com.example.synthetic",
                                    profileId = 0,
                                    sourceKey = "bundled-sqlite-smoke",
                                    generation = 1,
                                    postedAtMillis = now.toEpochMilli(),
                                    savedAtMillis = now.toEpochMilli(),
                                    title = "Synthetic alert",
                                    preview = preview,
                                    reason = "APP_MODE",
                                    ordinaryDisposition = "BATCH",
                                ),
                            ),
                        )
                    } finally {
                        platform.close()
                    }

                val bundled = builder().setDriver(BundledSQLiteDriver()).build()
                try {
                    val store = InboxStore(bundled)
                    assertEquals(preview, store.search("caf pick", history = false, now).single().preview)
                    val entry = requireNotNull(store.activeEntry(id, now))
                    val rollback =
                        runCatching {
                            bundled.writeTransaction {
                                store.save(entry.copy(id = 0, generation = 2, preview = "Synthetic rollback marker. ".repeat(40)))
                                error("Synthetic rollback")
                            }
                        }
                    assertEquals("Synthetic rollback", rollback.exceptionOrNull()?.message)
                    assertTrue(store.search("rollback", history = false, now).isEmpty())
                    val newPreview = "Synthetic confirmed pickup. ".repeat(40)
                    val newId = requireNotNull(store.save(entry.copy(id = 0, generation = 2, preview = newPreview)))
                    assertEquals(newPreview, store.search("confirm", history = false, now).single().preview)
                    store.clear(newId)
                    store.markHandled(id, now)
                    assertEquals(id, store.history(now).single().id)
                    SavedDataStore(bundled).delete()
                    assertTrue(store.history(now).isEmpty())
                } finally {
                    bundled.close()
                }
            } finally {
                SQLiteDatabase.deleteDatabase(file)
            }
        }

    @Test
    fun bundledMigrationRebuildsLegacyInboxSearch() =
        runBlocking {
            val context = instrumentation.targetContext
            val name = "bundled-legacy-inbox-test.db"
            context.deleteDatabase(name)
            try {
                migration.createDatabase(name, 3).use { old ->
                    old.execSQL(
                        """
                        INSERT INTO inbox_entry
                            (sourcePackage, profileId, sourceKey, generation, postedAtMillis, savedAtMillis,
                             title, preview, reason, ordinaryDisposition)
                        VALUES ('com.example.synthetic', 0, 'legacy', 1, 1000, 1000, 'Legacy alert',
                                'Indexed during upgrade', 'APP_MODE', 'BATCH')
                        """.trimIndent(),
                    )
                }
                val database = Room.databaseBuilder(context, ManagerDatabase::class.java, name).setDriver(BundledSQLiteDriver()).build()
                try {
                    val result = InboxStore(database).search("upgrade", history = false, Instant.ofEpochMilli(2000))
                    assertEquals("Indexed during upgrade", result.single().preview)
                } finally {
                    database.close()
                }
            } finally {
                context.deleteDatabase(name)
            }
        }

    @Test
    fun contentlessSearchKeepsPrefixMatchesAndRollsBackDeletes() {
        BundledSQLiteDriver().open(":memory:").use { database ->
            database.execSQL(
                """
                CREATE VIRTUAL TABLE inbox_search USING fts5(
                    app, title, preview, tokenize=unicode61,
                    content='', contentless_delete=1, detail=none
                )
                """.trimIndent(),
            )
            database.execSQL("INSERT INTO inbox_search(inbox_search, rank) VALUES ('secure-delete', 1)")
            database.execSQL("INSERT INTO inbox_search(rowid, app, title, preview) VALUES (1, 'Fixture', 'Parcel', 'Café भारत')")
            database.execSQL("INSERT INTO inbox_search(rowid, app, title, preview) VALUES (2, 'Fixture', 'Parcel', 'Locker')")
            assertEquals(listOf(1L), database.matches("\"fix\"* \"caf\"*"))
            assertEquals(listOf(1L), database.matches("\"भ\"*"))

            database.execSQL("BEGIN")
            database.execSQL("DELETE FROM inbox_search WHERE rowid = 1")
            assertEquals(emptyList<Long>(), database.matches("\"caf\"*"))
            database.execSQL("ROLLBACK")
            assertEquals(listOf(1L), database.matches("\"caf\"*"))

            database.execSQL("DELETE FROM inbox_search WHERE rowid = 1")
            assertEquals(emptyList<Long>(), database.matches("\"caf\"*"))
            assertEquals(listOf(2L), database.matches("\"lock\"*"))
            database.execSQL("INSERT INTO inbox_search(inbox_search) VALUES ('integrity-check')")
        }
    }

    private fun SQLiteConnection.matches(query: String): List<Long> =
        prepare("SELECT rowid FROM inbox_search WHERE inbox_search MATCH ? ORDER BY rowid").use { statement ->
            statement.bindText(1, query)
            buildList {
                while (statement.step()) add(statement.getLong(0))
            }
        }
}
