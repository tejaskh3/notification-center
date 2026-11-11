package com.distractionmanager.domain.capture

data class CommerceSource(
    val packageName: String,
    val profileId: Long,
)

data class CommerceFilterRule(
    val ruleId: Long,
    val source: CommerceSource,
    val enabled: Boolean,
    val confirmedTransactions: Set<String> = emptySet(),
)

private const val CLAUSE_START = """(?:^|[.!?\n])\s*"""
private const val STATEMENT = """(?![^.!?\n]*\?)"""
private const val PERCENT_OFF = """(?<![0-9])[0-9]{1,3}\s*%\s*off\b"""
private const val STATUS_LINK = """(?:(?:is|was|has been)\s+)?"""
private const val FULFILLMENT_UPDATE =
    """\b(?:order|parcel|package|shipment)\s+${STATUS_LINK}(?:out for delivery|delivered|placed|arriving)\b"""
private const val BOOKING_UPDATE = """\b(?:booking|reservation)\s+${STATUS_LINK}confirmed\b"""

private val phraseWhitespace = Regex("""\s+""")

private val unavailableBody =
    Regex(
        """(?:content hidden|notification content hidden|sensitive content hidden|new notification|new message)[.!]?""",
        RegexOption.IGNORE_CASE,
    )

private val fulfillmentStatus =
    Regex(
        """$CLAUSE_START(?:your\s+)?$FULFILLMENT_UPDATE$STATEMENT""",
        RegexOption.IGNORE_CASE,
    )

private val standaloneDeliveryStatus =
    Regex("""\s*out for delivery[.!]?\s*""", RegexOption.IGNORE_CASE)

private val bookingStatus =
    Regex(
        """$CLAUSE_START(?:your\s+)?$BOOKING_UPDATE$STATEMENT""",
        RegexOption.IGNORE_CASE,
    )

private val accountReceipt =
    Regex(
        """(?:₹|\bINR\s*|\bRs\.?\s*)[0-9][0-9,.]*\s+(?:(?:was|has been)\s+)?(?:debited from|credited to)\s+(?:your\s+)?(?:bank\s+)?account\b""",
        RegexOption.IGNORE_CASE,
    )

private val transactionHint =
    Regex(
        """\b(?:otp|verification code|debited|credited|receipt|refund|""" +
            """(?:order|parcel|package|shipment|booking)\s+(?:update|status|confirmed|placed|delivered)|""" +
            """payment\s+(?:update|pending|received|failed|completed|successful))\b|""" +
            """$FULFILLMENT_UPDATE|$BOOKING_UPDATE|""" +
            """$PERCENT_OFF\s+(?:(?:was|has been)\s+)?(?:applied|redeemed)\b""",
        RegexOption.IGNORE_CASE,
    )

private val promotionHint =
    Regex("""\b(?:cashback|sale|offer|deal|coupon|promo code|limited[\s-]+time)\b|$PERCENT_OFF""", RegexOption.IGNORE_CASE)

private val clearPromotion =
    Regex(
        """$CLAUSE_START(?:(?:(?:get|earn|claim)\s+cashback|use\s+(?:this\s+)?(?:coupon|promo code)|""" +
            """sale\s+(?:arriving|starts?|starting|ends?|(?:is\s+)?live|today|tomorrow)|""" +
            """limited[\s-]+time\s+offer|deal of the day)\b|(?:(?:get|save|take)\s+)?$PERCENT_OFF)$STATEMENT""",
        RegexOption.IGNORE_CASE,
    )

/** Normalizes confirmed whole-alert text while preserving wording and punctuation. */
fun normalizeCommerceTransactionPhrase(text: CharSequence): String? {
    val normalized = text.trim().replace(phraseWhitespace, " ").lowercase()
    return normalized.takeIf {
        it.isNotEmpty() && !unavailableBody.matches(it) && classifyVerificationText(it) != SafetyEvidence.PROTECTED
    }
}

/**
 * Matches the initial English commerce fixtures. Pass unavailable or redacted previews as
 * null; absent or inconclusive text leaves the commerce rule unmatched. The text alone
 * cannot establish source authenticity or safety. The capture evaluator applies safety first.
 */
fun matchCommerceText(
    source: CommerceSource,
    filter: CommerceFilterRule?,
    title: CharSequence?,
    body: CharSequence?,
): CommerceMatch? {
    if (filter == null || !filter.enabled || filter.source != source) return null

    val readableBody = body?.trim() ?: return null
    if (readableBody.isEmpty() || unavailableBody.matches(readableBody.replace(phraseWhitespace, " "))) return null

    val fields = listOfNotNull(title, readableBody)
    val hasPromotionSignal = fields.any(promotionHint::containsMatchIn)
    val kind =
        when {
            fields.any(::isClearTransaction) -> CommerceKind.CLEAR_TRANSACTION
            hasPromotionSignal &&
                filter.confirmedTransactions.isNotEmpty() &&
                normalizeCommerceTransactionPhrase(readableBody) in filter.confirmedTransactions -> CommerceKind.CLEAR_TRANSACTION
            hasPromotionSignal && fields.any(transactionHint::containsMatchIn) ->
                CommerceKind.UNCERTAIN_OVERLAP
            fields.any(clearPromotion::containsMatchIn) -> CommerceKind.CLEAR_PROMOTION
            else -> return null
        }
    return CommerceMatch(filter.ruleId, kind)
}

private fun isClearTransaction(text: CharSequence): Boolean =
    classifyVerificationText(text) == SafetyEvidence.PROTECTED ||
        fulfillmentStatus.containsMatchIn(text) ||
        standaloneDeliveryStatus.matches(text) ||
        bookingStatus.containsMatchIn(text) ||
        accountReceipt.containsMatchIn(text)
