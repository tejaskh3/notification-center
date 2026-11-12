package com.distractionmanager.manager.rules

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.capture.DeliveryMode
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun alwaysAllowPreservesDeliveryModeAndCommerceSettings() =
        runBlocking {
            val current =
                AppRuleSettings(
                    DeliveryMode.BATCH,
                    commerceEnabled = true,
                    commerceTransactions = setOf("order delivered"),
                    commerceCategory = CommerceCategory.SHOPPING,
                )
            store.save(personal, current)
            store.save(work, AppRuleSettings(DeliveryMode.MUTE))

            assertTrue(store.alwaysAllow(personal))
            assertTrue(store.alwaysAllow(personal))

            assertEquals(current.copy(alwaysAllow = true), AppRuleStore(context).get(personal))
            assertEquals(AppRuleSettings(DeliveryMode.MUTE), store.get(work))
        }

    @Test
    fun commerceOptInIsProfileScopedAndKeepsLegacyRulesOff() {
        val preferences = context.getSharedPreferences("app_rules", Context.MODE_PRIVATE)
        preferences.edit().putString("${work.profileId}:${work.packageName}", "MUTE:allow").apply()
        val legacyMute = AppRuleSettings(DeliveryMode.MUTE, alwaysAllow = true)
        val commerceOnly = AppRuleSettings(commerceEnabled = true)
        assertEquals(legacyMute, store.get(work))
        assertFalse(store.get(personal).commerceEnabled)

        store.save(personal, commerceOnly)
        assertEquals(commerceOnly, AppRuleStore(context).get(personal))
        assertEquals(legacyMute, store.get(work))
        assertEquals(setOf(personal, work), store.configuredSources().intersect(setOf(personal, work)))

        store.save(work, legacyMute.copy(commerceEnabled = true))
        assertEquals(legacyMute.copy(commerceEnabled = true), store.get(work))
        store.save(personal, AppRuleSettings())
        assertFalse(personal in store.configuredSources())
        assertEquals(legacyMute.copy(commerceEnabled = true), store.get(work))
    }

    @Test
    fun confirmedTextCanBeRemovedWithoutChangingOptInOrAnotherProfile() {
        val raw = AppRuleSettings(commerceEnabled = true, commerceTransactions = setOf("Order status:  coupon saved"))
        val expected = raw.copy(commerceTransactions = setOf("order status: coupon saved"))
        store.save(personal, raw)
        assertEquals(expected, AppRuleStore(context).get(personal))
        assertEquals(AppRuleSettings(), store.get(work))

        val disabled = expected.copy(commerceEnabled = false)
        store.save(personal, disabled)
        assertEquals(disabled, store.get(personal))
        val enabledWithoutText = expected.copy(commerceTransactions = emptySet())
        store.save(personal, enabledWithoutText)
        assertEquals(enabledWithoutText, store.get(personal))
    }

    @Test
    fun addingConfirmedTextRequiresOptInAndPreservesExistingRules() =
        runBlocking {
            val current = AppRuleSettings(DeliveryMode.BATCH, alwaysAllow = true, commerceEnabled = true)
            store.save(personal, current)

            assertFalse(store.addCommerceTransaction(work, "Order status: coupon saved"))
            assertFalse(store.addCommerceTransaction(personal, "Your OTP is 000000"))
            assertTrue(store.addCommerceTransaction(personal, "Order status:  coupon saved"))
            assertTrue(store.addCommerceTransaction(personal, "ORDER STATUS: COUPON SAVED"))

            assertEquals(current.copy(commerceTransactions = setOf("order status: coupon saved")), AppRuleStore(context).get(personal))
            assertEquals(AppRuleSettings(), store.get(work))
        }

    @Test
    fun failedCommerceSaveRestoresThePreviousRule() =
        runBlocking {
            val current = AppRuleSettings(commerceEnabled = true, commerceTransactions = setOf("order paid"))
            store.save(personal, current)
            val preferences = context.getSharedPreferences("app_rules", Context.MODE_PRIVATE)
            val failingContext =
                object : ContextWrapper(context) {
                    override fun getSharedPreferences(
                        name: String,
                        mode: Int,
                    ): SharedPreferences =
                        object : SharedPreferences by preferences {
                            override fun edit(): SharedPreferences.Editor {
                                val delegate = preferences.edit()
                                return object : SharedPreferences.Editor by delegate {
                                    override fun commit(): Boolean {
                                        // Android exposes the new value in memory even when commit returns false.
                                        delegate.apply()
                                        return false
                                    }
                                }
                            }
                        }
                }
            val failingStore = AppRuleStore(failingContext)
            assertFalse(failingStore.addCommerceTransaction(personal, "Order delivered"))
            assertEquals(current, store.get(personal))
            assertTrue(store.addCommerceTransaction(personal, "Order delivered"))
            assertEquals(setOf("order paid", "order delivered"), store.get(personal).commerceTransactions)
        }
}
