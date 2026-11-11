package com.distractionmanager.manager.privacy

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDate

internal class AggregateExportDocument private constructor(
    internal val uri: Uri,
) {
    class Picker : ActivityResultContract<String, AggregateExportDocument?>() {
        private val createDocument = ActivityResultContracts.CreateDocument("application/json")

        override fun createIntent(
            context: Context,
            input: String,
        ): Intent = createDocument.createIntent(context, input).addCategory(Intent.CATEGORY_OPENABLE)

        override fun parseResult(
            resultCode: Int,
            intent: Intent?,
        ): AggregateExportDocument? {
            val uri = createDocument.parseResult(resultCode, intent) ?: return null
            if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority.isNullOrBlank()) return null
            return AggregateExportDocument(uri)
        }
    }
}

internal enum class AggregateExportWriteResult {
    CANCELLED,
    WRITTEN,
    INVALID_AGGREGATES,
    DESTINATION_UNAVAILABLE,
    POSSIBLY_INCOMPLETE,
}

internal class AggregateExportWriter(
    private val openOutput: (Uri) -> OutputStream?,
) {
    constructor(resolver: ContentResolver) : this({ uri -> resolver.openOutputStream(uri, "wt") })

    /** Pass the current picker result and the aggregates the user reviewed for this export. */
    suspend fun write(
        destination: AggregateExportDocument?,
        startInclusive: LocalDate,
        endExclusive: LocalDate,
        byDate: Map<LocalDate, DailyAggregate>,
        sections: OptionalExportSections = OptionalExportSections(),
    ): AggregateExportWriteResult {
        if (destination == null) return AggregateExportWriteResult.CANCELLED
        return withContext(Dispatchers.IO) {
            val bytes =
                try {
                    sections
                        .addTo(serializeAggregateExport(startInclusive, endExclusive, byDate))
                        .toByteArray(Charsets.UTF_8)
                } catch (_: IllegalArgumentException) {
                    return@withContext AggregateExportWriteResult.INVALID_AGGREGATES
                } catch (_: JSONException) {
                    return@withContext AggregateExportWriteResult.INVALID_AGGREGATES
                }

            ensureActive()
            val output =
                try {
                    openOutput(destination.uri)
                } catch (_: IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                } ?: return@withContext AggregateExportWriteResult.DESTINATION_UNAVAILABLE

            try {
                output.use {
                    ensureActive()
                    it.write(bytes)
                }
                AggregateExportWriteResult.WRITTEN
            } catch (_: IOException) {
                AggregateExportWriteResult.POSSIBLY_INCOMPLETE
            } catch (_: SecurityException) {
                AggregateExportWriteResult.POSSIBLY_INCOMPLETE
            }
        }
    }
}
