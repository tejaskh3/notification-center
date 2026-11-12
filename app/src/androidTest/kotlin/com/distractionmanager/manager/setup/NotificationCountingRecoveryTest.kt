package com.distractionmanager.manager.setup

import android.os.ParcelFileDescriptor
import android.os.UserManager
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.manager.DistractionManagerApplication
import com.distractionmanager.manager.storage.fixtureExec
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.LocalDate

class NotificationCountingRecoveryTest {
    @Test
    fun writeFailureInterruptsCountingWithoutDisconnectingTheListener() =
        runBlocking {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val user = InstrumentationRegistry.getArguments().getString("countingRecoveryFixtureUser")?.toIntOrNull()
            // This trial changes real listener settings and needs a fresh emulator user with the source APK.
            val app = instrumentation.targetContext.applicationContext as DistractionManagerApplication
            assumeTrue(user != null && user > 0 && app.getSystemService(UserManager::class.java)?.isSystemUser == false)
            val setup = app.setupStore
            val counting = AccessStatusNotificationListener.countingActive
            val connected = AccessStatusNotificationListener.connected
            val listener = "${app.packageName}/.setup.AccessStatusNotificationListener"

            fun shell(command: String) {
                val output = instrumentation.uiAutomation.executeShellCommand(command)
                ParcelFileDescriptor.AutoCloseInputStream(output).use { it.readBytes() }
            }

            fun post(step: Int) {
                shell(
                    "am start --user $user --activity-single-top " +
                        "-n com.distractionmanager.spikesource/.SyntheticSourceActivity " +
                        "--ei com.distractionmanager.spikesource.CHAT_STEP $step",
                )
            }

            setup.completeManualSetup()
            try {
                shell("cmd notification allow_listener $listener $user")
                setup.setNotificationCountsEnabled(true)
                withTimeout(10_000) { counting.first { it } }

                app.database.fixtureExec(
                    "CREATE TRIGGER reject_count BEFORE INSERT ON notification_count_checkpoint " +
                        "BEGIN SELECT RAISE(ABORT, 'fixture rollback'); END",
                )
                post(1)
                withTimeout(10_000) { counting.first { !it } }
                assertTrue(connected.value)
                assertEquals(LocalDate.now().toEpochDay(), setup.lastCountInterruption.value)

                app.database.fixtureExec("DROP TRIGGER reject_count")
                post(2)
                withTimeout(10_000) { counting.first { it } }
                assertEquals(LocalDate.now().toEpochDay(), setup.lastCountInterruption.value)
            } finally {
                app.database.fixtureExec("DROP TRIGGER IF EXISTS reject_count")
                setup.setNotificationCountsEnabled(false)
                shell("cmd notification disallow_listener $listener $user")
            }
        }
}
