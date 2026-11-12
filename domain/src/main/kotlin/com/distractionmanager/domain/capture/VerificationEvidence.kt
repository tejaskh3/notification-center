package com.distractionmanager.domain.capture

private const val VERIFICATION_LABEL =
    """\b(?:otp|one[\s-]+time[\s-]+(?:password|passcode|code)|verification[\s-]+code|authentication[\s-]+code)\b"""
private const val STANDALONE_CODE = """(?<![\p{L}\p{N}])\p{Nd}{4,8}(?![\p{L}\p{N}])"""
private const val NEARBY_TEXT = """[^\p{N}]{0,24}"""

private val visibleVerificationCode =
    Regex(
        """(?:$VERIFICATION_LABEL$NEARBY_TEXT$STANDALONE_CODE|$STANDALONE_CODE$NEARBY_TEXT$VERIFICATION_LABEL)""",
        RegexOption.IGNORE_CASE,
    )

/**
 * Finds positive evidence in visible text. Unmatched text is inconclusive because Android
 * may hide an OTP and this matcher covers only a small set of English labels.
 */
fun classifyVerificationText(text: CharSequence): SafetyEvidence =
    if (visibleVerificationCode.containsMatchIn(text)) SafetyEvidence.PROTECTED else SafetyEvidence.INCONCLUSIVE
