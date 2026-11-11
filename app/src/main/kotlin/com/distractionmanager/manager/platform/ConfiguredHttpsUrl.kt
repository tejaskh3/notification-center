package com.distractionmanager.manager.platform

import java.net.URI

internal fun configuredHttpsUrl(configuredValue: String): String? {
    val value = configuredValue.trim()
    if (value.isEmpty()) return null
    val uri =
        try {
            URI.create(value)
        } catch (_: IllegalArgumentException) {
            return null
        }
    return value.takeIf { uri.scheme.equals("https", ignoreCase = true) && uri.host != null && uri.userInfo == null }
}
