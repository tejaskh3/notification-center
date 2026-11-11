package com.distractionmanager.manager

import android.app.Application
import com.distractionmanager.manager.inbox.SourceLauncher
import com.distractionmanager.manager.storage.ManagerDatabase

class DistractionManagerApplication : Application() {
    internal val database by lazy { ManagerDatabase.open(this) }
    internal val sourceLauncher = SourceLauncher()
}
