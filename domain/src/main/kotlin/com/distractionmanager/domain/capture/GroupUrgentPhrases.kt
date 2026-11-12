package com.distractionmanager.domain.capture

import java.text.Normalizer

val defaultGroupUrgentPhrases: Set<String> = setOf("urgent", "hospital", "call me", "emergency")

private val groupPhraseWhitespace = Regex("""[\s\p{Z}]+""")
private val groupPhraseWord = Regex("""[\p{L}\p{N}]""")
private const val WORD_CHARACTER = """[\p{L}\p{M}\p{N}_]"""

fun normalizeGroupUrgentPhrase(text: String): String? = normalizeGroupText(text).takeIf(groupPhraseWord::containsMatchIn)

internal fun matchesGroupUrgentPhrase(
    message: NewestChatPreview,
    phrases: Set<String>,
): Boolean {
    if (message !is NewestChatPreview.Text) return false
    val body = normalizeGroupText(message.body)
    return phrases.any { phrase ->
        val normalized = normalizeGroupUrgentPhrase(phrase) ?: return@any false
        Regex("(?<!$WORD_CHARACTER)${Regex.escape(normalized)}(?!$WORD_CHARACTER)").containsMatchIn(body)
    }
}

private fun normalizeGroupText(text: String): String =
    Normalizer.normalize(text.lowercase(), Normalizer.Form.NFC).replace(groupPhraseWhitespace, " ").trim()
