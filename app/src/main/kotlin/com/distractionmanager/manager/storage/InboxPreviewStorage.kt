package com.distractionmanager.manager.storage

import android.database.sqlite.SQLiteException
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

private const val MIN_COMPRESSIBLE_PREVIEW_BYTES = 256

internal fun compressInboxPreview(preview: String): ByteArray? {
    val raw = preview.toByteArray()
    if (raw.size < MIN_COMPRESSIBLE_PREVIEW_BYTES || raw.decodeToString() != preview) return null

    val output = ByteArrayOutputStream()
    DeflaterOutputStream(output).use { it.write(raw) }
    return output.toByteArray().takeIf { it.size < raw.size }
}

/** Call on the same SQLite connection and transaction as the Inbox insert. */
internal fun InboxEntry.withCompressedPreview(
    database: SupportSQLiteDatabase,
    compressed: ByteArray,
): InboxEntry {
    val original = checkNotNull(preview)
    try {
        database.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS temp.inbox_tokenizer USING fts3tokenize(unicode61)")
    } catch (failure: SQLiteException) {
        if (failure.message?.contains("no such module: fts3tokenize") == true) return this
        throw failure
    }
    // Inbox searches are conjunctions of single-token prefixes. Removing repeated tokens
    // retains those matches and leaves FTS4 with persistent content for updates and deletes.
    val tokens =
        database
            .query(
                SimpleSQLiteQuery(
                    """
                    SELECT group_concat(token, ' ')
                    FROM (SELECT DISTINCT token FROM temp.inbox_tokenizer WHERE input = ?)
                    """.trimIndent(),
                    arrayOf(original),
                ),
            ).use { cursor ->
                check(cursor.moveToFirst())
                cursor.getString(0).orEmpty()
            }
    return if (compressed.size.toLong() + tokens.toByteArray().size < original.toByteArray().size) {
        copy(preview = tokens, compressedPreview = compressed)
    } else {
        this
    }
}

internal fun InboxEntry.withDecodedPreview(): InboxEntry {
    val compressed = compressedPreview ?: return this
    return try {
        val original = InflaterInputStream(compressed.inputStream()).use { it.readBytes().decodeToString(throwOnInvalidSequence = true) }
        copy(preview = original, compressedPreview = null)
    } catch (failure: IOException) {
        throw SQLiteException("Could not decode saved notification preview").apply { initCause(failure) }
    }
}
