package com.distractionmanager.manager.digest

import android.content.Context
import com.distractionmanager.manager.settings.SavedDigestSchedule

/** Release scheduling remains disabled pending independently verified notification removal. */
@Suppress("UNUSED_PARAMETER")
internal object DigestWorkSchedule {
    suspend fun reconcile(
        context: Context,
        saved: SavedDigestSchedule,
        replacePending: Boolean,
    ) = Unit

    suspend fun cancel(context: Context) = Unit
}
