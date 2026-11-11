package com.distractionmanager.manager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpikeCaptureTest {
    private val trial = SyntheticTrial(id = 42, postedAt = 100)

    @Test
    fun holdSavesBeforeSchedulingCancellation() {
        val actions = mutableListOf<String>()
        val captured =
            captureTrial(
                trial,
                SpikeMode.HOLD,
                save = { item, rollback ->
                    assertEquals(trial, item)
                    assertFalse(rollback)
                    actions += "commit"
                },
                saved = { actions += "schedule cancellation" },
            )
        assertTrue(captured)
        assertEquals(listOf("commit", "schedule cancellation"), actions)
    }

    @Test
    fun delayedHoldAlsoRequiresASuccessfulSave() {
        assertFalse(
            captureTrial(
                trial,
                SpikeMode.HOLD_WITH_DELAY,
                save = { _, _ -> error("Storage failed") },
                saved = { throw AssertionError("Unexpected cancellation") },
            ),
        )
        assertTrue(
            captureTrial(
                trial,
                SpikeMode.HOLD_WITH_DELAY,
                save = { _, rollback -> assertFalse(rollback) },
                saved = {},
            ),
        )
    }

    @Test
    fun instantAndEvaluationFailureNeverSaveOrScheduleCancellation() {
        for (mode in listOf(SpikeMode.INSTANT, SpikeMode.FAIL_EVALUATION)) {
            assertFalse(
                captureTrial(
                    trial,
                    mode,
                    save = { _, _ -> throw AssertionError("Unexpected save") },
                    saved = { throw AssertionError("Unexpected cancellation") },
                ),
            )
        }
    }

    @Test
    fun failedSaveNeverSchedulesCancellation() {
        for (mode in listOf(SpikeMode.HOLD, SpikeMode.ROLLBACK_SAVE)) {
            assertFalse(
                captureTrial(
                    trial,
                    mode,
                    save = { _, rollback ->
                        assertEquals(mode == SpikeMode.ROLLBACK_SAVE, rollback)
                        error("Storage failed")
                    },
                    saved = { throw AssertionError("Unexpected cancellation") },
                ),
            )
        }
    }
}
