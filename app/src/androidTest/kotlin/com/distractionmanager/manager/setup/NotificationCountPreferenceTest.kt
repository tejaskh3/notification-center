package com.distractionmanager.manager.setup

import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class NotificationCountPreferenceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val preferenceName = "synthetic-count-opt-in-${UUID.randomUUID()}"
    private val isolated =
        object : ContextWrapper(context) {
            override fun getSharedPreferences(
                name: String,
                mode: Int,
            ): SharedPreferences = context.getSharedPreferences(preferenceName, mode)
        }

    @After
    fun deleteFixture() {
        context.deleteSharedPreferences(preferenceName)
    }

    @Test
    fun countingRequiresConfiguredOptInAndResetClearsIt() {
        val setup = SetupStore(isolated)
        assertFalse(setup.notificationCounts.value.enabled)
        setup.setNotificationCountsEnabled(true)
        assertFalse(setup.notificationCounts.value.enabled)

        setup.completeManualSetup()
        setup.setNotificationCountsEnabled(true)
        assertTrue(setup.notificationCounts.value.enabled)
        assertTrue(SetupStore(isolated).notificationCounts.value.enabled)
        val optedIn = setup.notificationCounts.value.revision

        setup.setNotificationCountsEnabled(false)
        setup.setNotificationCountsEnabled(true)
        assertTrue(setup.notificationCounts.value.revision > optedIn)
        assertTrue(setup.beginReset())
        assertFalse(setup.notificationCounts.value.enabled)
        assertFalse(SetupStore(isolated).notificationCounts.value.enabled)
    }
}
