package com.distractionmanager.manager.privacy

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDate

class AggregateExportDocumentTest {
    private val picker = AggregateExportDocument.Picker()
    private val start = LocalDate.of(2026, 11, 1)
    private val end = start.plusDays(1)
    private val document = Uri.parse("content://com.example.synthetic/document/export")

    @Test
    fun pickerRequestsANewJsonDocumentWithoutStandingAccess() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = picker.createIntent(context, "Distraction Manager.json")

        assertEquals(Intent.ACTION_CREATE_DOCUMENT, intent.action)
        assertEquals("application/json", intent.type)
        assertEquals("Distraction Manager.json", intent.getStringExtra(Intent.EXTRA_TITLE))
        assertTrue(intent.hasCategory(Intent.CATEGORY_OPENABLE))
        assertEquals(0, intent.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
    }

    @Test
    fun cancelledPickerDoesNotOpenAStreamEvenIfItReturnsData() =
        runBlocking {
            val cancelled = picker.parseResult(Activity.RESULT_CANCELED, Intent().setData(document))
            val writer = AggregateExportWriter { error("Cancelled export opened the destination") }

            assertEquals(AggregateExportWriteResult.CANCELLED, writer.write(cancelled, start, end, emptyMap()))
            assertNull(picker.parseResult(Activity.RESULT_OK, Intent().setData(Uri.parse("file:///synthetic.json"))))
        }

    @Test
    fun chosenDocumentGetsOnlySerializedAggregatesAndClosesBeforeSuccess() =
        runBlocking {
            var closed = false
            val output =
                object : ByteArrayOutputStream() {
                    override fun close() {
                        closed = true
                        super.close()
                    }
                }
            val writer =
                AggregateExportWriter { uri ->
                    assertEquals(document, uri)
                    output
                }

            assertEquals(AggregateExportWriteResult.WRITTEN, writer.write(selected(), start, end, emptyMap()))
            assertTrue(closed)
            val export = JSONObject(output.toString(Charsets.UTF_8.name()))
            assertEquals(1, export.getInt("schemaVersion"))
            assertEquals(start.toString(), export.getJSONObject("period").getString("startInclusive"))
            assertEquals(0, export.getJSONArray("days").length())
        }

    @Test
    fun invalidAggregatesCannotOpenTheSelectedDocument() =
        runBlocking {
            val writer = AggregateExportWriter { error("Invalid export opened the destination") }
            assertEquals(AggregateExportWriteResult.INVALID_AGGREGATES, writer.write(selected(), end, start, emptyMap()))
        }

    @Test
    fun providerDenialAndMissingStreamAreReported() =
        runBlocking {
            for (writer in listOf(AggregateExportWriter { throw SecurityException() }, AggregateExportWriter { null })) {
                assertEquals(AggregateExportWriteResult.DESTINATION_UNAVAILABLE, writer.write(selected(), start, end, emptyMap()))
            }
        }

    @Test
    fun writeOrCloseFailureLeavesTheDestinationPossiblyIncomplete() =
        runBlocking {
            for (failWhileWriting in listOf(true, false)) {
                var closeAttempted = false
                val output =
                    object : OutputStream() {
                        override fun write(value: Int) {
                            if (failWhileWriting) throw IOException()
                            assertFalse(closeAttempted)
                        }

                        override fun close() {
                            closeAttempted = true
                            if (!failWhileWriting) throw IOException()
                        }
                    }
                val writer = AggregateExportWriter { output }
                assertEquals(AggregateExportWriteResult.POSSIBLY_INCOMPLETE, writer.write(selected(), start, end, emptyMap()))
                assertTrue(closeAttempted)
            }
        }

    private fun selected() = checkNotNull(picker.parseResult(Activity.RESULT_OK, Intent().setData(document)))
}
