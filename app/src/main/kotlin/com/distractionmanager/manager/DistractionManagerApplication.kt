package com.distractionmanager.manager

import android.app.Application
import com.distractionmanager.manager.inbox.SourceLauncher
import com.distractionmanager.manager.share.clearWeeklyShareCache
import com.distractionmanager.manager.storage.ManagerDatabase
import com.distractionmanager.manager.storage.SavedDataStore
import com.distractionmanager.manager.storage.UsageStore
import com.distractionmanager.manager.usage.UsageCollector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class DistractionManagerApplication : Application() {
    internal val database by lazy { ManagerDatabase.open(this) }
    internal val sourceLauncher = SourceLauncher()
    internal val usageStore by lazy { UsageStore(database) }
    internal val usageCollector by lazy { UsageCollector.create(this, usageStore) }

    internal suspend fun deleteSavedData(): Boolean =
        // A confirmed deletion can finish cleaning the cache if its screen is closed mid-operation.
        withContext(NonCancellable) {
            SavedDataStore(database).delete()
            withContext(Dispatchers.Main.immediate) { sourceLauncher.clear() }
            withContext(Dispatchers.IO) { clearWeeklyShareCache(this@DistractionManagerApplication) }
        }
}
