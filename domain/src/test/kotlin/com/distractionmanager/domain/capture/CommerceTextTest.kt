package com.distractionmanager.domain.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommerceTextTest {
    private val source = CommerceSource("example.shopping", profileId = 1)
    private val filter = CommerceFilterRule(ruleId = 8, source = source, enabled = true)

    @Test
    fun onlyExplicitOptInForTheExactPackageAndProfileCanMatch() {
        val promo = "Get cashback on your next payment"

        assertNull(matchCommerceText(source, null, title = null, body = promo))
        assertNull(matchCommerceText(source, filter.copy(enabled = false), title = null, body = promo))
        assertNull(matchCommerceText(source.copy(packageName = "example.other"), filter, title = null, body = promo))
        assertNull(matchCommerceText(source.copy(profileId = 2), filter, title = null, body = promo))
        assertEquals(CommerceMatch(8, CommerceKind.CLEAR_PROMOTION), match(promo))
    }

    @Test
    fun completedOrActiveOrderAndBookingUpdatesAreTransactionEvidence() {
        val examples =
            listOf(
                "Your order is out for delivery. Use coupon SAVE20",
                "Your order has been delivered",
                "Parcel arriving tomorrow",
                "Order placed",
                "Booking confirmed",
            )

        for (body in examples) assertEquals(CommerceMatch(8, CommerceKind.CLEAR_TRANSACTION), match(body))
        assertEquals(
            CommerceMatch(8, CommerceKind.CLEAR_TRANSACTION),
            matchCommerceText(source, filter, title = "Out for delivery", body = "Use coupon SAVE20"),
        )
    }

    @Test
    fun actualReceiptAndVerificationTextWinOverPromotionTerms() {
        assertEquals(
            CommerceMatch(8, CommerceKind.CLEAR_TRANSACTION),
            match("₹500 debited from your account. Cashback was applied."),
        )
        assertEquals(CommerceMatch(8, CommerceKind.CLEAR_TRANSACTION), match("Your OTP is 000000. Use coupon SAVE20."))
    }

    @Test
    fun explicitPromotionCanMatchWithoutPaymentOrArrivalBeingMisread() {
        val examples =
            listOf(
                "Get cashback on your next payment",
                "Sale arriving tomorrow",
                "Use coupon SAVE20",
                "Limited-time offer: shop now",
                "Get 20% off today",
            )

        for (body in examples) assertEquals(CommerceMatch(8, CommerceKind.CLEAR_PROMOTION), match(body))
    }

    @Test
    fun credibleMixedSignalsWithoutAClearTransactionRemainUncertain() {
        val examples =
            listOf(
                "Payment update: cashback details",
                "Get cashback on your next payment. Cashback will be credited to your account.",
                "Order status: limited-time offer",
                "Booking confirmed? Use coupon SAVE20",
                "20% off was applied to your order",
            )

        for (body in examples) assertEquals(CommerceMatch(8, CommerceKind.UNCERTAIN_OVERLAP), match(body))
        assertEquals(
            CommerceMatch(8, CommerceKind.UNCERTAIN_OVERLAP),
            matchCommerceText(source, filter, title = "Order status", body = "Use coupon SAVE20"),
        )
    }

    @Test
    fun prefixedFulfillmentAndBookingUpdatesKeepTheMixedSignalFallback() {
        val safety = NotificationSafetyInput(SourceSafetyContext.NO_CREDIBLE_SAFETY_SIGNAL, SafetyEvidence.ROUTINE, emptyList(), false)
        val examples =
            listOf(
                "Update: Your parcel is out for delivery. Use coupon SAVE20",
                "Update: Your package is arriving tomorrow. Get 20% off today",
                "Update: Your booking has been confirmed. Limited-time offer",
            )
        for (body in examples) {
            val commerce = match(body)
            assertEquals(body, CommerceMatch(8, CommerceKind.UNCERTAIN_OVERLAP), commerce)
            val input = CapturePolicyInput(safety, enabledCommerce = commerce, appRule = DeliveryModeRule(9, DeliveryMode.MUTE))
            assertEquals(
                CaptureDecision.Apply(CaptureRuleMatch(CaptureDisposition.BATCH, CaptureReason.COMMERCE_UNCERTAIN_OVERLAP, 8)),
                evaluateCapturePolicy(input),
            )
        }
    }

    @Test
    fun isolatedKeywordsRedactionAndUnrecognizedTextAreInconclusive() {
        val examples =
            listOf(
                "Delivery",
                "Arriving tomorrow",
                "Offer accepted",
                "Seller update",
                "New message",
                "नमस्ते",
                "   ",
                "Do not use coupon SAVE20",
                "Booking confirmed?",
            )

        for (body in examples) assertNull(match(body))
        assertNull(matchCommerceText(source, filter, title = "Get cashback", body = "Content hidden"))
        assertNull(matchCommerceText(source, filter, title = "Get cashback", body = null))
    }

    @Test
    fun safetyStillWinsAndFocusCanHoldAnOrdinaryCommerceTransaction() {
        val ordinarySafety =
            NotificationSafetyInput(SourceSafetyContext.NO_CREDIBLE_SAFETY_SIGNAL, SafetyEvidence.ROUTINE, emptyList(), false)
        val focus = FocusHold(4)
        val alert =
            CapturePolicyInput(
                safety = ordinarySafety,
                focusHold = focus,
                enabledCommerce = match("Your order is out for delivery. Use coupon SAVE20"),
            )

        assertEquals(
            CaptureDecision.HoldForFocus(
                focus,
                CaptureRuleMatch(CaptureDisposition.INSTANT, CaptureReason.COMMERCE_TRANSACTION, 8),
            ),
            evaluateCapturePolicy(alert),
        )
        assertEquals(
            CaptureDecision.Apply(CaptureRuleMatch(CaptureDisposition.INSTANT, CaptureReason.PROTECTED_ALERT)),
            evaluateCapturePolicy(alert.copy(safety = ordinarySafety.copy(alertEvidence = SafetyEvidence.PROTECTED))),
        )
    }

    @Test
    fun confirmedTransactionsProtectOnlyExactReadableBodiesFromTheEnabledSource() {
        val text = "Get cashback on your next payment"
        val phrase = requireNotNull(normalizeCommerceTransactionPhrase(text))
        val confirmed = filter.copy(confirmedTransactions = setOf(phrase))

        assertEquals(
            CommerceMatch(8, CommerceKind.CLEAR_TRANSACTION),
            matchCommerceText(source, confirmed, title = null, body = "  GET   CASHBACK on your next payment  "),
        )
        assertEquals(
            CommerceMatch(8, CommerceKind.CLEAR_PROMOTION),
            matchCommerceText(source, confirmed, title = text, body = "Get cashback on your next payment today"),
        )
        assertNull(matchCommerceText(source.copy(profileId = 2), confirmed, title = null, body = text))
        assertNull(matchCommerceText(source, confirmed.copy(enabled = false), title = null, body = text))
        assertNull(matchCommerceText(source, confirmed, title = text, body = "Content  hidden"))
        assertNull(matchCommerceText(source, confirmed, title = text, body = null))
        assertNull(normalizeCommerceTransactionPhrase("Your OTP is 000000. Use coupon SAVE20."))
    }

    @Test
    fun confirmationDoesNotInventCommerceMatchesAndSafetyStillWins() {
        val plain = "Delivery information"
        val promo = "Payment update: cashback details"
        val confirmed =
            filter.copy(confirmedTransactions = setOf(plain, promo).mapNotNull(::normalizeCommerceTransactionPhrase).toSet())
        val commerce = matchCommerceText(source, confirmed, title = null, body = promo)
        assertNull(matchCommerceText(source, confirmed, title = null, body = plain))
        assertEquals(CommerceMatch(8, CommerceKind.CLEAR_TRANSACTION), commerce)
        val unreadableSafety =
            NotificationSafetyInput(SourceSafetyContext.POSSIBLE_SAFETY_ALERT, SafetyEvidence.INCONCLUSIVE, emptyList(), false)
        assertEquals(
            CaptureDecision.Apply(CaptureRuleMatch(CaptureDisposition.INSTANT, CaptureReason.POSSIBLE_SAFETY_ALERT)),
            evaluateCapturePolicy(CapturePolicyInput(safety = unreadableSafety, enabledCommerce = commerce)),
        )
    }

    private fun match(body: CharSequence): CommerceMatch? = matchCommerceText(source, filter, title = null, body = body)
}
