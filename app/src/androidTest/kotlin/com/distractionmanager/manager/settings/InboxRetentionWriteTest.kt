package com.distractionmanager.manager.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.manager.DistractionManagerApplication
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

class InboxRetentionWriteTest {
    @Test
    fun retentionChangeWaitsForPolicyLockAndRejectsStaleGeneration() =
        runBlocking {
            assumeTrue(InstrumentationRegistry.getArguments().getString("runRetentionWriteSmoke") == "true")
            val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as DistractionManagerApplication
            check(app.writesAllowed())
            val generation = app.resetGeneration
            val original = app.inboxRetention.days()
            val changed = if (original == 7) 30 else 7
            try {
                withTimeout(5_000) {
                    val locked = CompletableDeferred<Unit>()
                    val release = CompletableDeferred<Unit>()
                    val holder =
                        async {
                            app.withLocalDataWrite(generation) {
                                locked.complete(Unit)
                                release.await()
                            }
                        }
                    locked.await()

                    val save = async(start = CoroutineStart.UNDISPATCHED) { app.selectInboxRetention(generation, changed) }
                    assertFalse(save.isCompleted)
                    assertEquals(original, app.inboxRetention.days())
                    release.complete(Unit)
                    holder.await()
                    assertTrue(save.await())
                    assertEquals(changed, app.inboxRetention.days())
                    assertFalse(app.selectInboxRetention(generation - 1, original))
                    assertEquals(changed, app.inboxRetention.days())
                }
            } finally {
                app.selectInboxRetention(generation, original)
            }
            assertEquals(original, app.inboxRetention.days())
        }

    @Test
    fun failedRetentionWriteRestoresThePreviousChoice() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "retention-fixture-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            val retention = InboxRetention(preferences)
            assertTrue(retention.select(90))
            val failingPreferences =
                object : SharedPreferences by preferences {
                    override fun edit(): SharedPreferences.Editor {
                        val delegate = preferences.edit()
                        return object : SharedPreferences.Editor by delegate {
                            override fun putInt(
                                key: String,
                                value: Int,
                            ) = this.also { delegate.putInt(key, value) }

                            override fun commit(): Boolean {
                                delegate.apply()
                                return false
                            }
                        }
                    }
                }
            assertFalse(InboxRetention(failingPreferences).select(7))
            assertEquals(90, InboxRetention(preferences).days())
            assertTrue(retention.select(7))
            assertEquals(7, InboxRetention(preferences).days())
        } finally {
            context.deleteSharedPreferences(name)
        }
    }
}
