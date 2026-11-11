package com.distractionmanager.manager.rules

import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.capture.DeliveryMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AppRuleStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = AppRuleStore(context)
    private val personal = AppSource("com.example.synthetic.rules", 991)
    private val work = personal.copy(profileId = 992)

    @After
    fun clearRules() {
        store.save(personal, AppRuleSettings())
        store.save(work, AppRuleSettings())
    }

    @Test
    fun scopesModesAndAllowToTheSamePackageAndProfile() {
        assertEquals(AppRuleSettings(), store.get(personal))
        assertEquals(AppRuleSettings(), store.get(work))

        val batchWithAllow = AppRuleSettings(DeliveryMode.BATCH, alwaysAllow = true)
        val mute = AppRuleSettings(DeliveryMode.MUTE)
        store.save(personal, batchWithAllow)
        store.save(work, mute)

        val reopened = AppRuleStore(context)
        assertEquals(batchWithAllow, reopened.get(personal))
        assertEquals(mute, reopened.get(work))
        assertEquals(setOf(personal, work), reopened.configuredSources().intersect(setOf(personal, work)))

        reopened.save(personal, AppRuleSettings())
        assertFalse(personal in store.configuredSources())
        assertEquals(mute, store.get(work))
    }
}
