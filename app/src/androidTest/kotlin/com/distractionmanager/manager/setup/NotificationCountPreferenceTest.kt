package com.distractionmanager.manager.setup

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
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

    @Test
    fun failedResetWritesPreserveTheCorrectRecoveryState() {
        val setup = SetupStore(isolated)
        setup.completeManualSetup()
        setup.setNotificationCountsEnabled(true)
        setup.recordCountInterruption(LocalDate.of(2026, 11, 12))
        val preferences = isolated.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)
        val failingStore = SetupStore(failingContext(preferences))
        assertFalse(failingStore.beginReset())
        assertFalse(setup.resetPending)
        assertTrue(SetupStore(isolated).isConfigured)
        assertTrue(SetupStore(isolated).notificationCounts.value.enabled)

        assertTrue(setup.beginReset())
        assertFalse(failingStore.beginReset())
        val pending = SetupStore(isolated)
        assertTrue(pending.resetPending)
        assertFalse(pending.isConfigured)
        assertFalse(pending.notificationCounts.value.enabled)
        assertNull(pending.lastCountInterruption.value)

        assertFalse(failingStore.finishReset())
        assertTrue(SetupStore(isolated).resetPending)
        assertTrue(setup.finishReset())
        assertFalse(SetupStore(isolated).resetPending)
        assertFalse(SetupStore(isolated).isConfigured)
        assertTrue(preferences.all.isEmpty())
    }

    @Test
    fun failedConsentChangesKeepTheLastSavedChoiceAndRevision() {
        val setup = SetupStore(isolated)
        setup.completeManualSetup()
        val preferences = isolated.getSharedPreferences(preferenceName, Context.MODE_PRIVATE)
        val failing = failingContext(preferences)
        val beforeOptIn = SetupStore(failing)
        val disabled = beforeOptIn.notificationCounts.value
        assertFalse(beforeOptIn.setNotificationCountsEnabled(true))
        assertFalse(SetupStore(isolated).notificationCounts.value.enabled)
        assertEquals(disabled, beforeOptIn.notificationCounts.value)

        assertTrue(setup.setNotificationCountsEnabled(true))
        val beforeOptOut = SetupStore(failing)
        val enabled = beforeOptOut.notificationCounts.value
        assertFalse(beforeOptOut.setNotificationCountsEnabled(false))
        assertTrue(SetupStore(isolated).notificationCounts.value.enabled)
        assertEquals(enabled, beforeOptOut.notificationCounts.value)

        assertTrue(setup.setNotificationCountsEnabled(false))
        assertFalse(SetupStore(isolated).notificationCounts.value.enabled)
    }

    private fun failingContext(preferences: SharedPreferences): Context =
        object : ContextWrapper(isolated) {
            override fun getSharedPreferences(
                name: String,
                mode: Int,
            ): SharedPreferences =
                object : SharedPreferences by preferences {
                    override fun edit(): SharedPreferences.Editor {
                        val delegate = preferences.edit()
                        return object : SharedPreferences.Editor by delegate {
                            override fun clear() = this.also { delegate.clear() }

                            override fun putBoolean(
                                key: String,
                                value: Boolean,
                            ) = this.also { delegate.putBoolean(key, value) }

                            override fun commit(): Boolean {
                                // Android exposes edited values in memory even on a failed commit.
                                delegate.apply()
                                return false
                            }
                        }
                    }
                }
        }
}
