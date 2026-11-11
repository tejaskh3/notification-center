package com.distractionmanager.manager.digest

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.distractionmanager.manager.DistractionManagerApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class DigestClockChangeReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> Unit
            else -> return
        }
        val app = context.applicationContext as DistractionManagerApplication
        val generation = app.resetGeneration
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.refreshDigestWork(generation, replacePending = true)
            } finally {
                pending.finish()
            }
        }
    }
}
