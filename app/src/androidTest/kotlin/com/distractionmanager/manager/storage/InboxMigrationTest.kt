package com.distractionmanager.manager.storage

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class InboxMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val helper = MigrationTestHelper(instrumentation, ManagerDatabase::class.java)

    @Test
    fun addsInboxTableWithoutDiscardingFocusHistory() {
        val databaseName = "inbox-migration-test.db"
        instrumentation.targetContext.deleteDatabase(databaseName)
        helper.createDatabase(databaseName, 1).use { database ->
            database.execSQL(
                "INSERT INTO focus_revision (clockEpochId, effectiveAt, snapshot) VALUES (?, ?, ?)",
                arrayOf<Any>(1L, "2026-11-11T09:00:00Z", "synthetic focus"),
            )
        }

        helper.runMigrationsAndValidate(databaseName, 2, true).use { database ->
            database.query("SELECT snapshot FROM focus_revision").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("synthetic focus", cursor.getString(0))
            }
            database.query("SELECT COUNT(*) FROM inbox_entry").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
        }
    }

    @Test
    fun addsTheLedgerWithoutDiscardingTheInbox() {
        val databaseName = "digest-ledger-migration-test.db"
        instrumentation.targetContext.deleteDatabase(databaseName)
        helper.createDatabase(databaseName, 2).use { database ->
            database.execSQL(
                """
                INSERT INTO inbox_entry
                    (sourcePackage, profileId, sourceKey, generation, postedAtMillis, savedAtMillis, title, reason, ordinaryDisposition)
                VALUES ('com.example.synthetic', 0, 'test', 1, 1000, 1000, 'Synthetic alert', 'APP_MODE', 'BATCH')
                """.trimIndent(),
            )
        }

        helper.runMigrationsAndValidate(databaseName, 3, true).use { database ->
            database.query("SELECT title FROM inbox_entry").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("Synthetic alert", cursor.getString(0))
            }
            database.query("SELECT COUNT(*) FROM digest_attempt").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
        }
    }

    @Test
    fun migrationBuildsSearchIndexForExistingRows() {
        val databaseName = "inbox-search-migration-test.db"
        instrumentation.targetContext.deleteDatabase(databaseName)
        helper.createDatabase(databaseName, 3).use { database ->
            database.execSQL(
                """
                INSERT INTO inbox_entry
                    (sourcePackage, profileId, sourceKey, generation, postedAtMillis, savedAtMillis, title, reason, ordinaryDisposition)
                VALUES ('com.example.synthetic', 0, 'test', 1, 1000, 1000, 'Indexed before migration', 'APP_MODE', 'BATCH')
                """.trimIndent(),
            )
        }

        helper.runMigrationsAndValidate(databaseName, 4, true).use { database ->
            database.query("SELECT rowid FROM inbox_search WHERE inbox_search MATCH 'indexed'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1L, cursor.getLong(0))
            }
        }
    }

    @Test
    fun migrationKeepsPlainPreviewsAndTheirSearchIndex() {
        val name = "inbox-preview-migration-test.db"
        val context = instrumentation.targetContext
        context.deleteDatabase(name)
        try {
            helper.createDatabase(name, 8).use { database ->
                database.execSQL(
                    """
                    INSERT INTO inbox_entry
                        (sourcePackage, profileId, sourceKey, generation, postedAtMillis, savedAtMillis,
                         title, preview, reason, ordinaryDisposition)
                    VALUES ('com.example.synthetic', 0, 'test', 1, 1000, 1000, 'Alert', 'Existing preview', 'APP_MODE', 'BATCH')
                    """.trimIndent(),
                )
            }
            helper.runMigrationsAndValidate(name, 9, true).use { database ->
                database
                    .query(
                        """
                        SELECT inbox_entry.preview, compressedPreview FROM inbox_entry
                        JOIN inbox_search ON inbox_search.rowid = inbox_entry.id
                        WHERE inbox_search MATCH 'existing'
                        """.trimIndent(),
                    ).use { rows ->
                        assertTrue(rows.moveToFirst())
                        assertEquals("Existing preview", rows.getString(0))
                        assertNull(rows.getBlob(1))
                    }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
