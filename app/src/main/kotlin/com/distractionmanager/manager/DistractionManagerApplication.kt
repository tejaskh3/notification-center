package com.distractionmanager.manager

import android.app.Application
import com.distractionmanager.manager.inbox.SourceLauncher
import com.distractionmanager.manager.storage.ManagerDatabase
import com.distractionmanager.manager.storage.UsageStore
import com.distractionmanager.manager.usage.UsageCollector

class DistractionManagerApplication : Application() {
    internal val database by lazy { ManagerDatabase.open(this) }
    internal val sourceLauncher = SourceLauncher()
    internal val usageStore by lazy { UsageStore(database) }
    internal val usageCollector by lazy { UsageCollector.create(this, usageStore) }
}
