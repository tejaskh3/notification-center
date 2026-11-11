package com.distractionmanager.manager.platform

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import com.distractionmanager.domain.digest.DigestClockReading
import java.time.Instant

/** Reads the boot setting through the system provider. Call from an I/O context. */
internal fun readAndroidClock(context: Context): DigestClockReading {
    val bootCount =
        try {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1).takeIf { it >= 0 }
        } catch (_: SecurityException) {
            null
        }
    return DigestClockReading(Instant.ofEpochMilli(System.currentTimeMillis()), SystemClock.elapsedRealtime(), bootCount)
}
