package com.distractionmanager.manager.usage

import android.app.usage.UsageEvents
import com.distractionmanager.domain.usage.DeviceUsageEvent
import com.distractionmanager.domain.usage.ForegroundEvent
import com.distractionmanager.domain.usage.ScreenState
import com.distractionmanager.domain.usage.UsageActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class AndroidUsageEventReaderTest {
    private val millis = 1234L
    private val at = Instant.ofEpochMilli(millis)

    @Test
    fun legacyAndModernLifecycleIdsNormalizeToTheSameEvents() {
        val activity = UsageActivity("app.fixture", "Screen")

        assertEquals(
            ForegroundEvent.Resumed(at, activity),
            normalizeForegroundEvent(UsageEvents.Event.ACTIVITY_RESUMED, millis, activity.packageName, activity.className),
        )
        assertEquals(
            ForegroundEvent.Paused(at, activity),
            normalizeForegroundEvent(UsageEvents.Event.ACTIVITY_PAUSED, millis, activity.packageName, activity.className),
        )
    }

    @Test
    fun runtimeBoundariesNeedNoAppIdentity() {
        assertEquals(ForegroundEvent.Shutdown(at), normalizeForegroundEvent(UsageEvents.Event.DEVICE_SHUTDOWN, millis, null, null))
        assertEquals(ForegroundEvent.Startup(at), normalizeForegroundEvent(UsageEvents.Event.DEVICE_STARTUP, millis, null, null))
    }

    @Test
    fun screenAndKeyguardEventsNormalizeWithoutPackageIdentity() {
        assertEquals(
            DeviceUsageEvent.ScreenChanged(at, ScreenState.INTERACTIVE),
            normalizeDeviceUsageEvent(UsageEvents.Event.SCREEN_INTERACTIVE, millis),
        )
        assertEquals(
            DeviceUsageEvent.ScreenChanged(at, ScreenState.NON_INTERACTIVE),
            normalizeDeviceUsageEvent(UsageEvents.Event.SCREEN_NON_INTERACTIVE, millis),
        )
        assertEquals(DeviceUsageEvent.KeyguardHidden(at), normalizeDeviceUsageEvent(UsageEvents.Event.KEYGUARD_HIDDEN, millis))
        assertNull(normalizeDeviceUsageEvent(UsageEvents.Event.KEYGUARD_SHOWN, millis))
        assertNull(normalizeDeviceUsageEvent(UsageEvents.Event.ACTIVITY_RESUMED, millis))
    }

    @Test
    fun ignoresForegroundServicesAndMalformedLifecycleEvents() {
        assertNull(normalizeForegroundEvent(UsageEvents.Event.FOREGROUND_SERVICE_START, millis, "app.fixture", "Service"))
        assertNull(normalizeForegroundEvent(UsageEvents.Event.ACTIVITY_RESUMED, millis, null, null))
    }
}
