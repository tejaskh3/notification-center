package com.distractionmanager.manager

import android.app.Application
import android.database.sqlite.SQLiteException
import com.distractionmanager.domain.digest.DigestClockReading
import com.distractionmanager.manager.digest.AndroidDigestPublisher
import com.distractionmanager.manager.inbox.SourceLauncher
import com.distractionmanager.manager.rules.AppRuleStore
import com.distractionmanager.manager.settings.InboxRetention
import com.distractionmanager.manager.settings.LocalResetStatus
import com.distractionmanager.manager.settings.PauseStore
import com.distractionmanager.manager.setup.SetupStore
import com.distractionmanager.manager.share.clearWeeklyShareCache
import com.distractionmanager.manager.storage.DigestClockStore
import com.distractionmanager.manager.storage.FocusScheduleStore
import com.distractionmanager.manager.storage.InboxStore
import com.distractionmanager.manager.storage.ManagerDatabase
import com.distractionmanager.manager.storage.SavedDataStore
import com.distractionmanager.manager.storage.ScheduledFocusWindow
import com.distractionmanager.manager.storage.UsageStore
import com.distractionmanager.manager.usage.UsageCollector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Duration

class DistractionManagerApplication : Application() {
    internal val database by lazy { ManagerDatabase.open(this) }
    internal val inboxRetention by lazy { InboxRetention(this) }
    internal val inboxStore by lazy { InboxStore(database.inboxDao(), inboxRetention::days) }
    internal val sourceLauncher = SourceLauncher()
    internal val usageStore by lazy { UsageStore(database) }
    internal val usageCollector by lazy { UsageCollector.create(this, usageStore) }
    internal val appRules by lazy { AppRuleStore(this) }
    internal val pauseStore by lazy { PauseStore(this) { writesAllowed() } }
    internal val setupStore by lazy { SetupStore(this) }
    internal val focusSchedules by lazy { FocusScheduleStore(database, DigestClockStore(database, Duration.ofSeconds(2))) }

    // Focus edits can already be in flight on a previous screen when reset starts.
    private val focusWriteMutex = Mutex()

    @Volatile
    internal var resetGeneration = 0L
        private set

    private val mutableResetStatus by lazy {
        MutableStateFlow(if (setupStore.resetPending) LocalResetStatus.PENDING else LocalResetStatus.IDLE)
    }
    internal val resetStatus by lazy { mutableResetStatus.asStateFlow() }

    internal suspend fun deleteAllData() =
        withContext(NonCancellable + Dispatchers.Main.immediate) {
            if (mutableResetStatus.value == LocalResetStatus.DELETING) return@withContext
            mutableResetStatus.value = LocalResetStatus.DELETING
            resetGeneration++
            val deleted =
                try {
                    resetStores()
                } catch (_: SQLiteException) {
                    false
                } catch (_: SecurityException) {
                    false
                }
            mutableResetStatus.value = if (deleted) LocalResetStatus.COMPLETE else LocalResetStatus.FAILED
        }

    internal fun acknowledgeReset() {
        mutableResetStatus.compareAndSet(LocalResetStatus.COMPLETE, LocalResetStatus.IDLE)
    }

    internal suspend fun saveFocusSchedules(
        expectedGeneration: Long,
        reading: DigestClockReading,
        schedules: List<ScheduledFocusWindow>,
    ): Boolean =
        focusWriteMutex.withLock {
            if (resetGeneration != expectedGeneration || !writesAllowed()) return@withLock false
            focusSchedules.save(reading, schedules)
            true
        }

    internal fun writesAllowed(): Boolean = resetStatus.value == LocalResetStatus.IDLE && setupStore.isConfigured

    private suspend fun resetStores(): Boolean {
        if (!withContext(Dispatchers.IO) { setupStore.beginReset() }) return false
        focusWriteMutex.withLock { SavedDataStore(database).delete() }
        sourceLauncher.clear()
        return withContext(Dispatchers.IO) {
            AndroidDigestPublisher(this@DistractionManagerApplication).cancelSummaries()
            val pauseCleared = pauseStore.clear()
            val rulesCleared = appRules.clear()
            val insightsCleared = getSharedPreferences("insights_display", MODE_PRIVATE).edit().clear().commit()
            val retentionCleared = getSharedPreferences("inbox_retention", MODE_PRIVATE).edit().clear().commit()
            val shareCleared = clearWeeklyShareCache(this@DistractionManagerApplication)
            pauseCleared && rulesCleared && insightsCleared && retentionCleared && shareCleared && setupStore.finishReset()
        }
    }
}
