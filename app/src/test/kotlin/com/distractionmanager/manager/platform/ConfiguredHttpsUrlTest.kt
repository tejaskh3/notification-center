package com.distractionmanager.manager.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConfiguredHttpsUrlTest {
    @Test
    fun acceptsOnlyConfiguredHttpsUrlsWithoutCredentials() {
        assertNull(configuredHttpsUrl(""))
        assertNull(configuredHttpsUrl("http://example.invalid/download"))
        assertNull(configuredHttpsUrl("https://user:secret@example.invalid/download"))
        assertNull(configuredHttpsUrl("https:/download"))
        assertEquals("https://example.invalid/download", configuredHttpsUrl(" https://example.invalid/download "))
    }
}
