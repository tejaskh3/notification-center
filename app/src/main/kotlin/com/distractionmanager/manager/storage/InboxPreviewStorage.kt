package com.distractionmanager.manager.storage

import android.database.sqlite.SQLiteException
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

internal fun InboxEntry.withDecodedPreview(): InboxEntry {
    val compressed = compressedPreview ?: return this
    return copy(preview = decodeInboxPreview(compressed), compressedPreview = null)
}

internal fun decodeInboxPreview(compressed: ByteArray): String =
    try {
        InflaterInputStream(compressed.inputStream()).use { it.readBytes().decodeToString(throwOnInvalidSequence = true) }
    } catch (failure: IOException) {
        throw SQLiteException("Could not decode saved notification preview").apply { initCause(failure) }
    }
