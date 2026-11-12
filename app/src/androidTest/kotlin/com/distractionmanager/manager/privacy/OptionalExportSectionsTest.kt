package com.distractionmanager.manager.privacy

import com.distractionmanager.domain.capture.CaptureReason
import com.distractionmanager.domain.capture.DeliveryMode
import com.distractionmanager.manager.rules.CommerceCategory
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.time.Instant

class OptionalExportSectionsTest {
    @Test
    fun onlyExplicitlyIncludedSectionsAreAdded() {
        val aggregate = """{"schemaVersion":1,"days":[]}"""
        assertEquals(aggregate, OptionalExportSections().addTo(aggregate))
        val document =
            JSONObject(
                OptionalExportSections(
                    rules =
                        listOf(
                            ExportRule(
                                "com.example.source",
                                DeliveryMode.BATCH,
                                alwaysAllow = false,
                                commerceCategory = CommerceCategory.FOOD,
                                phoneNumberSendersEnabled = true,
                            ),
                        ),
                    schedules = emptyList(),
                ).addTo(aggregate),
            )
        val rules = document.getJSONArray("appRules")
        assertEquals(1, rules.length())
        assertEquals("FOOD", rules.getJSONObject(0).getString("commerceCategory"))
        assertEquals(true, rules.getJSONObject(0).getBoolean("phoneNumberSendersEnabled"))
        assertEquals(0, document.getJSONArray("focusSchedules").length())
        assertFalse(document.has("inbox"))
        assertEquals(1, document.getInt("schemaVersion"))
    }

    @Test
    fun savedMetadataContainsOnlyExportableFields() {
        val instant = Instant.parse("2026-11-11T09:00:00Z")
        val document =
            JSONObject(
                OptionalExportSections(
                    inbox = listOf(ExportInboxItem("com.example.source", instant, instant, null, null, CaptureReason.APP_MODE)),
                ).addTo("""{"schemaVersion":1}"""),
            )
        val row = document.getJSONArray("inbox").getJSONObject(0)
        assertEquals(setOf("packageName", "postedAt", "savedAt", "readAt", "handledAt", "reason"), row.keys().asSequence().toSet())
        assertEquals("APP_MODE", row.getString("reason"))
        assertFalse(document.has("appRules"))
    }
}
