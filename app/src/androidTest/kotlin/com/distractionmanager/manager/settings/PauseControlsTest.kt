package com.distractionmanager.manager.settings

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.digest.DigestClockReading
import com.distractionmanager.manager.setup.ManagerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class PauseControlsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun stoppedPauseControlsWaitUntilResumeToRefresh() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = context.getSharedPreferences("pause_controls_test", Context.MODE_PRIVATE)
        val store = PauseStore(preferences)
        val owner =
            object : LifecycleOwner {
                override val lifecycle = LifecycleRegistry(this)
            }
        val startedAt = Instant.parse("2026-01-10T10:00:00Z")
        var now = startedAt
        var clockReads = 0
        assertTrue(store.activate(PausePeriod.THIRTY_MINUTES, DigestClockReading(startedAt, 0, null), ZoneOffset.UTC))
        try {
            compose.runOnUiThread {
                owner.lifecycle.currentState = Lifecycle.State.CREATED
            }
            compose.setContent {
                CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                    ManagerTheme {
                        PauseControls(store, updatePause = { error("Unexpected write") }) {
                            clockReads++
                            now
                        }
                    }
                }
            }

            compose.runOnIdle {
                assertEquals("Only the initial render reads the clock while stopped", 1, clockReads)
                now = startedAt.plusSeconds(30 * 60L)
                owner.lifecycle.currentState = Lifecycle.State.RESUMED
            }
            compose.onNodeWithText("30 minutes").assertIsDisplayed()
            compose.onNodeWithText("Resume now").assertDoesNotExist()
        } finally {
            compose.runOnUiThread {
                owner.lifecycle.currentState = Lifecycle.State.DESTROYED
            }
            store.clear()
        }
    }
}
