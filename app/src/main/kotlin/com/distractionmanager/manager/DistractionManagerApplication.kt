package com.distractionmanager.manager

import android.app.Application
import android.content.Intent
import android.database.SQLException
import androidx.work.await
import com.distractionmanager.domain.digest.DigestClockReading
import com.distractionmanager.domain.digest.DigestSlotSchedule
import com.distractionmanager.domain.share.WeeklyShareCard
import com.distractionmanager.manager.digest.AndroidDigestPublisher
import com.distractionmanager.manager.digest.DigestDispatchCoordinator
import com.distractionmanager.manager.digest.DigestDispatchStateReader
import com.distractionmanager.manager.digest.DigestPostingGate
import com.distractionmanager.manager.digest.DigestWorkSchedule
import com.distractionmanager.manager.digest.hasSlots
import com.distractionmanager.manager.inbox.SourceLauncher
import com.distractionmanager.manager.insights.InsightsDisplayStore
import com.distractionmanager.manager.insights.labelFor
import com.distractionmanager.manager.lock.AppLockStore
import com.distractionmanager.manager.lock.ReelCountStore
import com.distractionmanager.manager.maintenance.LocalMaintenanceSchedule
import com.distractionmanager.manager.platform.configuredHttpsUrl
import com.distractionmanager.manager.platform.readAndroidClock
import com.distractionmanager.manager.rules.AppRuleStore
import com.distractionmanager.manager.settings.DigestScheduleStore
import com.distractionmanager.manager.settings.InboxRetention
import com.distractionmanager.manager.settings.LocalResetStatus
import com.distractionmanager.manager.settings.PausePeriod
import com.distractionmanager.manager.settings.PauseStore
import com.distractionmanager.manager.setup.SetupStore
import com.distractionmanager.manager.share.clearWeeklyShareCache
import com.distractionmanager.manager.share.loadWeeklySummary
import com.distractionmanager.manager.share.prepareWeeklyShare
import com.distractionmanager.manager.share.renderWeeklyShareCardBitmap
import com.distractionmanager.manager.storage.DigestClaimStore
import com.distractionmanager.manager.storage.DigestClockStore
import com.distractionmanager.manager.storage.FocusScheduleStore
import com.distractionmanager.manager.storage.GroupRuleStore
import com.distractionmanager.manager.storage.InboxStore
import com.distractionmanager.manager.storage.ManagerDatabase
import com.distractionmanager.manager.storage.NotificationCountStore
import com.distractionmanager.manager.storage.SavedDataStore
import com.distractionmanager.manager.storage.ScheduledFocusWindow
import com.distractionmanager.manager.storage.UsageStore
import com.distractionmanager.manager.storage.VipRuleStore
import com.distractionmanager.manager.storage.pruneInsightsHistory
import com.distractionmanager.manager.usage.UsageCollector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class DistractionManagerApplication : Application() {
    internal val database by lazy { ManagerDatabase.open(this) }
    internal val digestScheduleStore by lazy { DigestScheduleStore(this) }
    internal val inboxRetention by lazy { InboxRetention(this) }
    internal val inboxStore by lazy { InboxStore(database, inboxRetention::days) }
    internal val groupRules by lazy { GroupRuleStore(database, inboxStore) }
    internal val vipRules by lazy { VipRuleStore(database, inboxStore) }
    internal val sourceLauncher = SourceLauncher()
    internal val insightsDisplay by lazy { InsightsDisplayStore(this) }
    internal val notificationCountStore by lazy { NotificationCountStore(database) }
    internal val usageStore by lazy { UsageStore(database) }
    internal val usageCollector by lazy { UsageCollector.create(this, usageStore) }
    internal val appRules by lazy { AppRuleStore(this) }
    internal val pauseStore by lazy { PauseStore(this) { writesAllowed() } }
    internal val setupStore by lazy { SetupStore(this) }
    internal val appLockStore by lazy { AppLockStore(this) }
    internal val reelCountStore by lazy { ReelCountStore(this) }
    private val digestClock by lazy { DigestClockStore(database, Duration.ofSeconds(2)) }
    internal val focusSchedules by lazy { FocusScheduleStore(database, digestClock) }

    private val digestLedger by lazy { DigestClaimStore(database) }
    private val digestStateReader by lazy { DigestDispatchStateReader(digestScheduleStore, pauseStore, digestClock) }
    private val digestCoordinator by lazy {
        DigestDispatchCoordinator(dataWriteMutex, digestLedger, AndroidDigestPublisher(this), focusSchedules) { gate, at ->
            digestScheduleStore.recordPostingAvailability(gate == DigestPostingGate.ALLOWED, at)
        }
    }

    private val dataWriteMutex = Mutex()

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
                } catch (_: SQLException) {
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
        withLocalDataWrite(expectedGeneration) {
            focusSchedules.save(reading, schedules)
            true
        } ?: false

    /** A null period resumes delivery early. Pause changes share the digest policy write lock. */
    internal suspend fun updatePause(
        expectedGeneration: Long,
        period: PausePeriod?,
    ): Boolean =
        withContext(Dispatchers.IO) {
            withLocalDataWrite(expectedGeneration) {
                val clock = readAndroidClock(this@DistractionManagerApplication)
                val saved = if (period == null) pauseStore.resume(clock) else pauseStore.activate(period, clock, ZoneId.systemDefault())
                if (saved) {
                    DigestWorkSchedule.reconcile(
                        this@DistractionManagerApplication,
                        digestScheduleStore.read(),
                        replacePending = false,
                    )
                }
                saved
            } == true
        }

    internal suspend fun setNotificationCountsEnabled(
        expectedGeneration: Long,
        enabled: Boolean,
    ): Boolean =
        withContext(Dispatchers.IO) {
            withLocalDataWrite(expectedGeneration) { setupStore.setNotificationCountsEnabled(enabled) } == true
        }

    internal suspend fun selectInboxRetention(
        expectedGeneration: Long,
        days: Int,
    ): Boolean =
        withContext(Dispatchers.IO) {
            withLocalDataWrite(expectedGeneration) { inboxRetention.select(days) } == true
        }

    internal suspend fun saveDigestSchedule(
        expectedGeneration: Long,
        schedule: DigestSlotSchedule,
    ): Boolean =
        withContext(Dispatchers.IO) {
            withLocalDataWrite(expectedGeneration) {
                val previous = digestScheduleStore.read()
                if (!digestScheduleStore.save(schedule, Instant.now())) return@withLocalDataWrite false
                val saved = digestScheduleStore.read()
                DigestWorkSchedule.reconcile(
                    this@DistractionManagerApplication,
                    saved,
                    replacePending = saved.revision != previous.revision,
                )
                true
            } == true
        }

    internal suspend fun refreshDigestWork(
        expectedGeneration: Long,
        replacePending: Boolean = false,
    ) {
        withContext(Dispatchers.IO) {
            withLocalDataWrite(expectedGeneration) {
                DigestWorkSchedule.reconcile(
                    this@DistractionManagerApplication,
                    digestScheduleStore.read(),
                    replacePending = replacePending,
                )
            }
        }
    }

    /** Return the next wakeup only for work belonging to the current persisted schedule. */
    internal suspend fun reconcileDigest(expectedRevision: Long): Instant? =
        withContext(Dispatchers.IO) {
            var fallbackWakeup: Instant? = null
            val result =
                digestCoordinator.reconcile(
                    readState = {
                        val saved = digestScheduleStore.read()
                        if (!writesAllowed() || saved.revision != expectedRevision || !saved.schedule.hasSlots) {
                            null
                        } else {
                            val reading = readAndroidClock(this@DistractionManagerApplication)
                            val pauseDeadline = pauseStore.activeUntil(reading)
                            // Rollback can put the trusted cutoff beyond the planner's date horizon.
                            fallbackWakeup = pauseDeadline ?: reading.wallTime.plus(Duration.ofDays(1))
                            digestStateReader.read(reading, ZoneId.systemDefault(), inboxRetention.days())
                        }
                    },
                    readCandidates = digestLedger::candidates,
                )
            result.nextFuture?.nominalAt ?: fallbackWakeup
        }

    internal suspend fun maintainLocalData(
        expectedGeneration: Long,
        pruneAggregateHistory: Boolean = false,
    ) {
        withLocalDataWrite(expectedGeneration) {
            val now = Instant.now()
            inboxStore.prune(now)
            if (pruneAggregateHistory) database.pruneInsightsHistory(now)
            usageCollector.refresh()
        }
    }

    internal suspend fun <T> withLocalDataWrite(
        expectedGeneration: Long,
        write: suspend () -> T,
    ): T? =
        dataWriteMutex.withLock {
            if (resetGeneration != expectedGeneration || !writesAllowed()) return@withLock null
            write()
        }

    /** Call from the visible weekly preview on main. */
    internal suspend fun prepareWeeklyPreviewShare(expected: WeeklyShareCard): Intent? {
        val generation = resetGeneration
        val chooser =
            withContext(Dispatchers.IO) {
                val url = configuredHttpsUrl(getString(R.string.weekly_share_download_url)) ?: return@withContext null
                withLocalDataWrite(generation) {
                    if (loadWeeklySummary(usageStore, notificationCountStore) != expected) return@withLocalDataWrite null
                    val bitmap =
                        renderWeeklyShareCardBitmap(
                            this@DistractionManagerApplication,
                            expected,
                            getString(R.string.app_name),
                            url,
                            packageManager::labelFor,
                        )
                    try {
                        if (generation != resetGeneration || !writesAllowed()) return@withLocalDataWrite null
                        prepareWeeklyShare(this@DistractionManagerApplication, bitmap)
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        return chooser?.takeIf { generation == resetGeneration && writesAllowed() }
    }

    internal suspend fun setInsightsAppHidden(
        expectedGeneration: Long,
        packageName: String,
        hidden: Boolean,
    ): Boolean =
        withContext(Dispatchers.IO) {
            withLocalDataWrite(expectedGeneration) { insightsDisplay.setHidden(packageName, hidden) } ?: false
        }

    internal fun writesAllowed(): Boolean = resetStatus.value == LocalResetStatus.IDLE && setupStore.isConfigured

    private suspend fun resetStores(): Boolean {
        if (!withContext(Dispatchers.IO) { setupStore.beginReset() }) return false
        LocalMaintenanceSchedule.cancel(this).await()
        dataWriteMutex.withLock {
            DigestWorkSchedule.cancel(this)
            SavedDataStore(database).delete()
        }
        sourceLauncher.clear()
        return withContext(Dispatchers.IO) {
            AndroidDigestPublisher(this@DistractionManagerApplication).cancelSummaries()
            val pauseCleared = pauseStore.clear()
            val rulesCleared = appRules.clear()
            val digestScheduleCleared = digestScheduleStore.clear()
            val insightsCleared = insightsDisplay.clear()
            val retentionCleared = getSharedPreferences("inbox_retention", MODE_PRIVATE).edit().clear().commit()
            val shareCleared = clearWeeklyShareCache(this@DistractionManagerApplication)
            val lockCleared = appLockStore.clearUnlessLocked()
            val reelsCleared = reelCountStore.clear()
            pauseCleared &&
                rulesCleared &&
                digestScheduleCleared &&
                insightsCleared &&
                retentionCleared &&
                shareCleared &&
                lockCleared &&
                reelsCleared &&
                setupStore.finishReset()
        }
    }
}
