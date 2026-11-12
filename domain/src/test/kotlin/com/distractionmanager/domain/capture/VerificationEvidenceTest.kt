package com.distractionmanager.domain.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class VerificationEvidenceTest {
    @Test
    fun recognizesCodesBeforeAndAfterExplicitLabels() {
        val samples =
            listOf(
                "Your OTP is 000000.",
                "0000 is your one-time passcode.",
                "Verification code: 00000000",
                "OTP${" ".repeat(24)}00000000",
                "Use 000000 as your AUTHENTICATION CODE.",
                "आपका OTP है १२३४५६।",
                "১২৩৪৫৬ is your verification code.",
                "OTP: １２３４５６",
            )
        for (sample in samples) {
            assertEquals(SafetyEvidence.PROTECTED, classifyVerificationText(sample))
        }
    }

    @Test
    fun unrelatedNumbersAndRedactedTextAreInconclusive() {
        val samples =
            listOf(
                "Save 1000 with promo code SALE.",
                "Verification code hidden",
                "000000",
                "Your OTP is AB000000.",
                "Your OTP is 000000000.",
                "Your OTP is 000000AB.",
                "OTP instructions are available in the account help center. Ticket 000000.",
                "OTP 00000000000000000000000000000000000000000000000000",
                "OTP १२३४५६७८९",
                "OTP AB१२३४५६",
                "OTP १२३४५६AB",
                "OTP ①②③④⑤⑥",
                "Your reference is १२३४५६.",
            )
        for (sample in samples) {
            assertEquals(SafetyEvidence.INCONCLUSIVE, classifyVerificationText(sample))
        }
    }
}
