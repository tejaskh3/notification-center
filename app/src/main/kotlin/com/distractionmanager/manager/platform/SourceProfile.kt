package com.distractionmanager.manager.platform

import android.content.Context
import android.os.UserHandle
import android.os.UserManager

/** Persist the device-local user serial, which is not reused after a profile is deleted. */
internal fun sourceProfileId(
    context: Context,
    user: UserHandle,
): Int? {
    val userManager = context.getSystemService(UserManager::class.java) ?: return null
    val serial = userManager.getSerialNumberForUser(user)
    return serial.takeIf { it in 0..Int.MAX_VALUE.toLong() }?.toInt()
}
