package com.distractionmanager.manager.setup

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LocalPrivacyDisclosureTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun disclosureIsAvailableWithoutAPublicPolicyUrl() {
        compose.setContent { ManagerTheme { LocalPrivacyDisclosure(policyUrl = "") } }

        compose.onNodeWithText("Privacy and data").performClick()
        compose.onNodeWithText("Distraction Manager processes data", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Open privacy policy").assertDoesNotExist()
    }

    @Test
    fun policyOpensOnlyOnTapAndCanBeRetriedAfterFailure() {
        val url = "https://example.invalid/privacy"
        val attempts = mutableListOf<String>()
        val handler =
            object : UriHandler {
                override fun openUri(uri: String) {
                    attempts.add(uri)
                    if (attempts.size == 1) throw IllegalArgumentException("No handler in test")
                }
            }
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides handler) {
                ManagerTheme { LocalPrivacyDisclosure(policyUrl = url) }
            }
        }

        compose.onNodeWithText("Privacy and data").performClick()
        compose.runOnIdle { assertEquals(emptyList<String>(), attempts) }
        compose.onNodeWithText("Open privacy policy").performScrollTo().performClick()
        compose.onNodeWithText("Could not open the privacy policy.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Open privacy policy").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(url, url), attempts) }
        compose.onNodeWithText("Could not open the privacy policy.").assertDoesNotExist()
    }
}
