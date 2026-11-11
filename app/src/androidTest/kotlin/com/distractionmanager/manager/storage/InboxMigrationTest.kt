package com.distractionmanager.manager.storage

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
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
}
