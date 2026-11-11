package com.distractionmanager.manager.storage

import androidx.room.PooledConnection
import androidx.room.execSQL
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.execSQL

internal const val INSERT_INBOX_SEARCH =
    "INSERT INTO inbox_search(rowid, sourcePackage, sourceLabel, senderLabel, title, preview) VALUES (?, ?, ?, ?, ?, ?)"

internal fun SQLiteConnection.createInboxSearch() {
    execSQL(
        """
        CREATE VIRTUAL TABLE inbox_search USING fts5(
            sourcePackage, sourceLabel, senderLabel, title, preview,
            tokenize=unicode61, content='', contentless_delete=1, detail=none
        )
        """.trimIndent(),
    )
    execSQL("INSERT INTO inbox_search(inbox_search, rank) VALUES ('secure-delete', 1)")
    execSQL(
        """
        CREATE TRIGGER inbox_search_delete AFTER DELETE ON inbox_entry
        BEGIN DELETE FROM inbox_search WHERE rowid = OLD.id; END
        """.trimIndent(),
    )
}

internal suspend fun PooledConnection.inboxSearchQuery(text: String): String {
    execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS temp.inbox_tokenizer USING fts3tokenize(unicode61)")
    return usePrepared("SELECT token FROM temp.inbox_tokenizer WHERE input = ? ORDER BY position") { statement ->
        statement.bindText(1, text)
        buildList {
            while (statement.step()) add(statement.getText(0))
        }.distinct().joinToString(" ") { token -> "\"$token\"*" }
    }
}

internal fun SQLiteStatement.bindInboxSearch(
    id: Long,
    sourcePackage: String,
    sourceLabel: String?,
    senderLabel: String?,
    title: String,
    preview: String?,
) {
    bindLong(1, id)
    bindText(2, sourcePackage)
    bindOptionalText(3, sourceLabel)
    bindOptionalText(4, senderLabel)
    bindText(5, title)
    bindOptionalText(6, preview)
}

private fun SQLiteStatement.bindOptionalText(
    index: Int,
    text: String?,
) {
    if (text == null) bindNull(index) else bindText(index, text)
}

private data class LegacySearchRow(
    val id: Long,
    val sourcePackage: String,
    val sourceLabel: String?,
    val senderLabel: String?,
    val title: String,
    val preview: String?,
    val compressedPreview: ByteArray?,
)

internal object MigrateInboxSearchToFts5 : Migration(9, 10) {
    override fun migrate(connection: SQLiteConnection) {
        for (action in listOf("BEFORE_UPDATE", "AFTER_UPDATE", "BEFORE_DELETE", "AFTER_INSERT")) {
            connection.execSQL("DROP TRIGGER IF EXISTS room_fts_content_sync_inbox_search_$action")
        }
        connection.execSQL("DROP TABLE inbox_search")
        connection.createInboxSearch()
        var lastId = 0L
        connection.prepare(INSERT_INBOX_SEARCH).use { index ->
            connection.prepare("UPDATE inbox_entry SET preview = NULL, compressedPreview = ? WHERE id = ?").use { pack ->
                while (true) {
                    val rows = connection.readLegacySearchRows(lastId)
                    if (rows.isEmpty()) break
                    for (row in rows) {
                        val preview = row.compressedPreview?.let(::decodeInboxPreview) ?: row.preview
                        index.bindInboxSearch(row.id, row.sourcePackage, row.sourceLabel, row.senderLabel, row.title, preview)
                        index.step()
                        index.reset()
                        val compressed = row.compressedPreview ?: preview?.let(::compressInboxPreview)
                        if (compressed != null) {
                            pack.bindBlob(1, compressed)
                            pack.bindLong(2, row.id)
                            pack.step()
                            pack.reset()
                        }
                    }
                    lastId = rows.last().id
                }
            }
        }
    }

    private fun SQLiteConnection.readLegacySearchRows(afterId: Long): List<LegacySearchRow> =
        prepare(
            """
            SELECT id, sourcePackage, sourceLabel, senderLabel, title, preview, compressedPreview
            FROM inbox_entry WHERE id > ? ORDER BY id LIMIT 128
            """.trimIndent(),
        ).use { statement ->
            statement.bindLong(1, afterId)
            buildList {
                while (statement.step()) {
                    add(
                        LegacySearchRow(
                            statement.getLong(0),
                            statement.getText(1),
                            statement.optionalText(2),
                            statement.optionalText(3),
                            statement.getText(4),
                            statement.optionalText(5),
                            if (statement.isNull(6)) null else statement.getBlob(6),
                        ),
                    )
                }
            }
        }

    private fun SQLiteStatement.optionalText(index: Int): String? = if (isNull(index)) null else getText(index)
}
