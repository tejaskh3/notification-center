package com.distractionmanager.manager.maintenance

import android.content.ComponentName
import android.os.Build
import android.service.notification.NotificationListenerService
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.distractionmanager.manager.DistractionManagerApplication
import com.distractionmanager.manager.setup.AccessStatusNotificationListener
import com.distractionmanager.manager.setup.SetupStore
import com.distractionmanager.manager.setup.hasNotificationListenerAccess
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.LocalDate

class LocalMaintenanceRecoveryTest {
    @Test
    fun maintenanceRebindsGrantedListenerWithoutOpeningAnActivity() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        assumeTrue(InstrumentationRegistry.getArguments().getString("runMaintenanceListenerRecovery") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as DistractionManagerApplication
        check(!app.setupStore.isConfigured) { "Run this smoke test in a fresh emulator user" }
        check(app.hasNotificationListenerAccess()) { "Grant notification listener access for the smoke test" }

        val listener = ComponentName(app, AccessStatusNotificationListener::class.java)
        val connected = AccessStatusNotificationListener.connected
        val counting = AccessStatusNotificationListener.countingActive
        val workManager = WorkManager.getInstance(app)
        runBlocking {
            withTimeout(15_000) { connected.first { it } }
            NotificationListenerService.requestUnbind(listener)
            withTimeout(15_000) { connected.first { !it } }
            assertTrue(app.hasNotificationListenerAccess())

            runMaintenance(workManager)
            assertFalse(connected.value)

            app.setupStore.completeManualSetup()
            runMaintenance(workManager)
            withTimeout(15_000) { connected.first { it } }
            assertFalse(counting.value)

            app.setupStore.setNotificationCountsEnabled(true)
            withTimeout(15_000) { counting.first { it } }
            NotificationListenerService.requestUnbind(listener)
            withTimeout(15_000) { counting.first { !it } }
            assertFalse(connected.value)
            val interruptionDay = LocalDate.now().toEpochDay()
            assertEquals(interruptionDay, app.setupStore.lastCountInterruption.value)
            runMaintenance(workManager)
            withTimeout(15_000) { counting.first { it } }
            assertTrue(connected.value)
            assertEquals(interruptionDay, SetupStore(app).lastCountInterruption.value)
        }
    }

    private suspend fun runMaintenance(workManager: WorkManager) {
        val request = OneTimeWorkRequestBuilder<LocalMaintenanceWorker>().build()
        workManager.enqueue(request)
        val result =
            withTimeout(15_000) {
                workManager.getWorkInfoByIdFlow(request.id).filterNotNull().first { it.state.isFinished }
            }
        assertEquals(WorkInfo.State.SUCCEEDED, result.state)
    }
}
