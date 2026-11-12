package com.distractionmanager.manager.storage

import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.capture.ChatGroupKey
import com.distractionmanager.domain.capture.ChatSource
import com.distractionmanager.domain.capture.DeliveryMode
import com.distractionmanager.domain.capture.GroupBatchException
import com.distractionmanager.domain.capture.defaultGroupUrgentPhrases
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

class BundledInboxSearchTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val migration = MigrationTestHelper(instrumentation, ManagerDatabase::class.java)

    @Test
    fun fts5MigrationKeepsExactCompressedPreviewAndSearch() =
        runBlocking {
            val context = instrumentation.targetContext
            val name = "bundled-v9-inbox-test.db"
            val file = context.getDatabasePath(name)
            val now = Instant.parse("2026-11-11T09:00:00Z")
            val preview = "Café भारत. Pickup reference. ".repeat(40)
            val id = 1L
            context.deleteDatabase(name)
            try {
                migration.createDatabase(name, 9).use { old ->
                    old.execSQL(
                        """
                        INSERT INTO inbox_entry
                            (id, sourcePackage, profileId, sourceKey, generation, postedAtMillis, savedAtMillis,
                             title, preview, reason, ordinaryDisposition, compressedPreview, senderLabel)
                        VALUES (?, 'com.example.synthetic', 0, 'legacy', 1, ?, ?,
                                'Synthetic alert', 'cafe pickup reference', 'APP_MODE', 'BATCH', ?, 'Synthetic sender')
                        """.trimIndent(),
                        arrayOf(id, now.toEpochMilli(), now.toEpochMilli(), requireNotNull(compressInboxPreview(preview))),
                    )
                    old.execSQL("INSERT INTO confirmed_inbox_removal(inboxId) VALUES (1)")
                    old.execSQL("INSERT INTO digest_attempt(id, nominalAtMillis, claimedAtMillis, itemCount) VALUES (1, 1000, 1000, 1)")
                    old.execSQL("INSERT INTO digest_item_claim(inboxId, attemptId) VALUES (1, 1)")
                }
                val bundled = ManagerDatabase.open(context, file)
                try {
                    val store = InboxStore(bundled)
                    assertEquals(preview, store.search("caf pick भारत", history = false, now).single().preview)
                    bundled.fixtureQuery("SELECT inboxId FROM digest_item_claim JOIN confirmed_inbox_removal USING (inboxId)") { rows ->
                        assertTrue(rows.step())
                        assertEquals(id, rows.getLong(0))
                    }
                    val entry = requireNotNull(store.activeEntry(id, now))
                    assertNull(entry.digestHoldKind)
                    assertEquals("Synthetic sender", entry.senderLabel)
                    assertNull(entry.verifiedSender)
                    assertNull(entry.greetingConversationId)
                    assertNull(entry.verifiedGroup())
                    assertTrue(VipRuleStore(bundled, store).rules(entry.sourcePackage, entry.profileId).isEmpty())
                    assertTrue(GroupRuleStore(bundled, store).rules(entry.sourcePackage, entry.profileId).isEmpty())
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
    fun groupRuleUpgradePreservesSettingsWithNameFallbackOff() =
        runBlocking {
            val context = instrumentation.targetContext
            val name = "bundled-v17-group-rules-test.db"
            val file = context.getDatabasePath(name)
            val source = ChatSource("com.example.synthetic.upgrade", 7)
            context.deleteDatabase(name)
            try {
                migration.createDatabase(name, 17).use { old ->
                    old.execSQL(
                        """
                        INSERT INTO verified_group_rule
                            (id, sourcePackage, profileId, conversationId, mode, allowMentions, allowUrgentWords, urgentPhrasesJson)
                        VALUES (21, ?, 7, 'custom-fixture', 'BATCH', 1, 1, '["meeting moved"]'),
                               (22, ?, 7, 'default-fixture', 'BATCH', 0, 1, NULL)
                        """.trimIndent(),
                        arrayOf(source.packageName, source.packageName),
                    )
                }
                val database = ManagerDatabase.open(context, file)
                try {
                    val rules = GroupRuleStore(database, InboxStore(database))
                    val custom = checkNotNull(rules.ruleFor(ChatGroupKey(source, "custom-fixture"))).captureRule()
                    val defaults = checkNotNull(rules.ruleFor(ChatGroupKey(source, "default-fixture"))).captureRule()

                    assertEquals(21L, custom.mode.ruleId)
                    assertEquals(DeliveryMode.BATCH, custom.mode.mode)
                    assertEquals(setOf(GroupBatchException.MENTION, GroupBatchException.URGENT_WORD), custom.enabledBatchExceptions)
                    assertEquals(setOf("meeting moved"), custom.urgentPhrases)
                    assertNull(custom.mentionFallbackName)
                    assertEquals(22L, defaults.mode.ruleId)
                    assertEquals(defaultGroupUrgentPhrases, defaults.urgentPhrases)
                    assertNull(defaults.mentionFallbackName)
                    assertTrue(rules.rules(source.packageName, 0).isEmpty())
                    database.fixtureQuery("PRAGMA integrity_check") { rows ->
                        assertTrue(rows.step())
                        assertEquals("ok", rows.getText(0))
                    }
                } finally {
                    database.close()
                }
            } finally {
                SQLiteDatabase.deleteDatabase(file)
            }
        }

    @Test
    fun failedFts5RebuildKeepsTheLegacyIndexAndCanBeRetried() =
        runBlocking {
            val context = instrumentation.targetContext
            val name = "bundled-v9-rollback-test.db"
            val file = context.getDatabasePath(name)
            val original = "Synthetic recovery reference. ".repeat(40)
            val now = Instant.ofEpochMilli(2000)
            context.deleteDatabase(name)
            try {
                migration.createDatabase(name, 9).use { old ->
                    old.execSQL(
                        """
                        INSERT INTO inbox_entry
                            (id, sourcePackage, profileId, sourceKey, generation, postedAtMillis, savedAtMillis,
                             title, preview, reason, ordinaryDisposition, compressedPreview)
                        VALUES (1, 'com.example.synthetic', 0, 'first', 1, 1000, 1000,
                                'First alert', ?, 'APP_MODE', 'BATCH', NULL),
                               (2, 'com.example.synthetic', 0, 'second', 1, 1000, 1000,
                                'Second alert', 'Legacy text', 'APP_MODE', 'BATCH', X'00')
                        """.trimIndent(),
                        arrayOf(original),
                    )
                }
                val upgrading = ManagerDatabase.open(context, file)
                try {
                    val failure =
                        runCatching { InboxStore(upgrading).search("recovery", history = false, now) }.exceptionOrNull()
                    assertEquals("Could not decode saved notification preview", failure?.message)
                } finally {
                    upgrading.close()
                }
                BundledSQLiteDriver().open(file.path).use { old ->
                    old.prepare("PRAGMA user_version").use { version ->
                        assertTrue(version.step())
                        assertEquals(9, version.getInt(0))
                    }
                    old
                        .prepare(
                            "SELECT inbox_entry.preview, compressedPreview FROM inbox_entry " +
                                "JOIN inbox_search ON inbox_search.docid = inbox_entry.id " +
                                "WHERE inbox_search MATCH 'recovery'",
                        ).use { rows ->
                            assertTrue(rows.step())
                            assertEquals(original, rows.getText(0))
                            assertTrue(rows.isNull(1))
                        }
                    old.execSQL("UPDATE inbox_entry SET preview = 'Repaired preview', compressedPreview = NULL WHERE id = 2")
                    old.prepare("SELECT docid FROM inbox_search WHERE inbox_search MATCH 'repaired'").use { rows ->
                        assertTrue(rows.step())
                        assertEquals(2L, rows.getLong(0))
                    }
                }
                val recovered = ManagerDatabase.open(context, file)
                try {
                    val store = InboxStore(recovered)
                    assertEquals(original, store.search("recovery", history = false, now).single().preview)
                    assertEquals("Repaired preview", store.search("repaired", history = false, now).single().preview)
                } finally {
                    recovered.close()
                }
            } finally {
                SQLiteDatabase.deleteDatabase(file)
            }
        }

    @Test
    fun fullDatabaseDuringFts5UpgradePreservesLegacyRowsAndAllowsRetry() =
        runBlocking {
            val context = instrumentation.targetContext
            val name = "bundled-v9-full-test.db"
            val file = context.getDatabasePath(name)
            val saved = Instant.ofEpochMilli(1_000)
            val now = saved.plusSeconds(1)
            val count = 200

            fun preview(row: Int) = (1..300).joinToString(" ") { "fixture${row}token$it" }
            context.deleteDatabase(name)
            try {
                migration.createDatabase(name, 9).use { old ->
                    old.beginTransaction()
                    try {
                        repeat(count) { row ->
                            old.execSQL(
                                """
                                INSERT INTO inbox_entry
                                    (sourcePackage, profileId, sourceKey, generation, postedAtMillis, savedAtMillis,
                                     title, preview, reason, ordinaryDisposition, compressedPreview)
                                VALUES ('com.example.synthetic', 0, ?, 1, 1000, 1000,
                                        'Synthetic alert', 'legacy recovery', 'APP_MODE', 'BATCH', ?)
                                """.trimIndent(),
                                arrayOf("legacy-$row", requireNotNull(compressInboxPreview(preview(row)))),
                            )
                        }
                        old.setTransactionSuccessful()
                    } finally {
                        old.endTransaction()
                    }
                }
                val driver = BundledSQLiteDriver()
                assertMigrationRunsOutOfSpace(file.path, now, driver)

                driver.open(file.path).use { old ->
                    assertEquals(9, old.readInteger("PRAGMA user_version"))
                    assertEquals(count, old.readInteger("SELECT count(*) FROM inbox_search WHERE inbox_search MATCH 'recovery'"))
                }
                val recovered = ManagerDatabase.open(context, file)
                try {
                    val store = InboxStore(recovered)
                    assertEquals(count, store.unreadCount(now))
                    assertEquals(preview(count - 1), store.search("fixture199token300", history = false, now).single().preview)
                    recovered.fixtureQuery("PRAGMA integrity_check") {
                        assertTrue(it.step())
                        assertEquals("ok", it.getText(0))
                    }
                } finally {
                    recovered.close()
                }
            } finally {
                SQLiteDatabase.deleteDatabase(file)
            }
        }

    @Test
    fun fullDatabaseDuringIdentityUpgradePreservesOldIndexAndAllowsRetry() =
        runBlocking {
            val context = instrumentation.targetContext
            val name = "bundled-v18-full-test.db"
            val file = context.getDatabasePath(name)
            val now = Instant.ofEpochMilli(2_000)
            val driver = BundledSQLiteDriver()
            context.deleteDatabase(name)
            try {
                migration.createDatabase(name, 18).close()
                driver.open(file.path).use { old ->
                    old.createInboxSearch()
                    old.execSQL(
                        """
                        INSERT INTO inbox_entry
                            (id, sourcePackage, profileId, sourceKey, generation, postedAtMillis, savedAtMillis,
                             title, preview, reason, ordinaryDisposition)
                        VALUES (1, 'com.example.synthetic', 0, 'legacy', 1, 1000, 1000,
                                'Legacy alert', 'Identity recovery fixture', 'APP_MODE', 'BATCH')
                        """.trimIndent(),
                    )
                    old.prepare(INSERT_INBOX_SEARCH).use { index ->
                        index.bindInboxSearch(1, "com.example.synthetic", null, null, "Legacy alert", "Identity recovery fixture")
                        index.step()
                    }
                }

                assertMigrationRunsOutOfSpace(file.path, now, driver)
                driver.open(file.path).use { old ->
                    assertEquals(18, old.readInteger("PRAGMA user_version"))
                    assertEquals(1, old.readInteger("SELECT count(*) FROM inbox_search WHERE inbox_search MATCH 'recovery'"))
                    assertEquals(
                        1,
                        old.readInteger(
                            "SELECT count(*) FROM sqlite_master WHERE name='index_inbox_entry_sourcePackage_profileId_sourceKey_generation'",
                        ),
                    )
                    assertEquals(0, old.readInteger("SELECT count(*) FROM sqlite_master WHERE name='inbox_generation'"))
                }

                val recovered = ManagerDatabase.open(context, file)
                try {
                    val store = InboxStore(recovered)
                    val existing = store.search("recovery", history = false, now).single()
                    assertEquals("Identity recovery fixture", existing.preview)
                    assertNull(store.save(existing.copy(id = 0)))
                    checkNotNull(store.save(existing.copy(id = 0, generation = 2)))
                    assertEquals(2, store.unreadCount(now))
                    recovered.fixtureQuery("PRAGMA integrity_check") {
                        assertTrue(it.step())
                        assertEquals("ok", it.getText(0))
                    }
                } finally {
                    recovered.close()
                }
            } finally {
                context.deleteDatabase(name)
            }
        }

    private suspend fun assertMigrationRunsOutOfSpace(
        path: String,
        now: Instant,
        driver: BundledSQLiteDriver,
    ) {
        val sawDatabaseFull = AtomicBoolean()
        val cappedDriver =
            object : SQLiteDriver {
                override fun open(fileName: String): SQLiteConnection {
                    val connection = driver.open(fileName)
                    val pages = connection.readInteger("PRAGMA page_count")
                    assertEquals(pages, connection.readInteger("PRAGMA max_page_count = $pages"))
                    return object : SQLiteConnection by connection {
                        override fun prepare(sql: String): SQLiteStatement {
                            val statement = connection.prepare(sql)
                            return object : SQLiteStatement by statement {
                                override fun step(): Boolean =
                                    try {
                                        statement.step()
                                    } catch (error: SQLException) {
                                        if (error.message.orEmpty().contains("database or disk is full")) sawDatabaseFull.set(true)
                                        throw error
                                    }
                            }
                        }
                    }
                }
            }
        val capped =
            Room
                .databaseBuilder(instrumentation.targetContext, ManagerDatabase::class.java, path)
                .setDriver(cappedDriver)
                .addMigrations(MigrateInboxSearchToFts5, MigrateInboxGenerationIdentity)
                .build()
        try {
            val failure = runCatching { InboxStore(capped).unreadCount(now) }.exceptionOrNull()
            assertTrue("Expected a failed migration, saw $failure", failure is SQLException)
            // SQLite can roll back on SQLITE_FULL before Room issues its own rollback.
            assertTrue("Expected the driver to report SQLITE_FULL", sawDatabaseFull.get())
        } finally {
            capped.close()
        }
    }

    private fun SQLiteConnection.readInteger(sql: String): Int =
        prepare(sql).use {
            assertTrue(it.step())
            it.getInt(0)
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
                val database = ManagerDatabase.open(context, context.getDatabasePath(name))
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
