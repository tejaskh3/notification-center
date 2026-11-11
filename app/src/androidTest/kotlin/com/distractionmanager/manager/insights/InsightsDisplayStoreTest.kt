package com.distractionmanager.manager.insights

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class InsightsDisplayStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val preferenceName = "insights_display_test"

    @Before
    @After
    fun deletePreferences() {
        context.deleteSharedPreferences(preferenceName)
    }

    @Test
    fun selectionSurvivesReopeningAndCanBeRestoredOrCleared() {
        val first = store()
        assertTrue(first.hiddenPackages().isEmpty())
        assertTrue(first.setHidden("com.example.one", hidden = true))
        assertTrue(first.setHidden("com.example.two", hidden = true))

        val reopened = store()
        assertEquals(setOf("com.example.one", "com.example.two"), reopened.hiddenPackages())
        assertTrue(reopened.setHidden("com.example.one", hidden = false))
        assertEquals(setOf("com.example.two"), store().hiddenPackages())
        assertTrue(reopened.clear())
        assertTrue(store().hiddenPackages().isEmpty())
    }

    private fun store(): InsightsDisplayStore = InsightsDisplayStore(context.getSharedPreferences(preferenceName, Context.MODE_PRIVATE))
}
