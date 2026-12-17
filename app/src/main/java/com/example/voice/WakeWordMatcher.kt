package com.example.voice

data class ReferenceVoiceSlot(
    val id: String,
    val displayName: String,
    val configuredVoiceId: String = "",
    val verifiedInAccount: Boolean = false
) {
    val isAvailable: Boolean get() = configuredVoiceId.isNotBlank()
}

/**
 * Exact 11 user-requested reference voice names.
 * Displayed cleanly by name only — no supplied descriptive labels, categories, or popularity numbers.
 * Never ship fake or guessed ElevenLabs voice IDs; users must supply/verify real authorized IDs.
 */
fun referenceVoiceNames(): List<ReferenceVoiceSlot> = listOf(
    ReferenceVoiceSlot(id = "ref_bunty", displayName = "Bunty"),
    ReferenceVoiceSlot(id = "ref_modulated_viraj", displayName = "ModulatedViraj"),
    ReferenceVoiceSlot(id = "ref_justin_time", displayName = "Justin Time"),
    ReferenceVoiceSlot(id = "ref_eve", displayName = "Eve"),
    ReferenceVoiceSlot(id = "ref_sam", displayName = "Sam"),
    ReferenceVoiceSlot(id = "ref_monika_sogam", displayName = "Monika Sogam"),
    ReferenceVoiceSlot(id = "ref_mark", displayName = "Mark"),
    ReferenceVoiceSlot(id = "ref_jane", displayName = "Jane"),
    ReferenceVoiceSlot(id = "ref_hope", displayName = "Hope"),
    ReferenceVoiceSlot(id = "ref_jack_john", displayName = "Jack John"),
    ReferenceVoiceSlot(id = "ref_geet_bunty", displayName = "GeetBunty")
)

data class WakeWordMatchResult(
    val matched: Boolean,
    val matchedPhrase: String = "",
    val trailingCommand: String = ""
)

data class WakePhraseValidationResult(
    val valid: Boolean,
    val normalizedPhrase: String,
    val errorMessage: String? = null
)

object WakeWordMatcher {

    const val DEFAULT_WAKE_PHRASE = "Hey Touch"

    fun validateWakePhrase(rawPhrase: String): WakePhraseValidationResult {
        val normalized = rawPhrase.trim().replace(Regex("\\s+"), " ")
        if (normalized.isBlank()) {
            return WakePhraseValidationResult(
                valid = false,
                normalizedPhrase = DEFAULT_WAKE_PHRASE,
                errorMessage = "Wake phrase cannot be empty. Default is \"$DEFAULT_WAKE_PHRASE\"."
            )
        }
        if (normalized.length > 40) {
            return WakePhraseValidationResult(
                valid = false,
                normalizedPhrase = normalized.take(40),
                errorMessage = "Wake phrase must be 40 characters or fewer."
            )
        }
        val words = normalized.split(" ").filter { it.isNotBlank() }
        if (normalized.length < 4 || (words.size == 1 && normalized.length < 6)) {
            return WakePhraseValidationResult(
                valid = false,
                normalizedPhrase = normalized,
                errorMessage = "Use at least two words (e.g. \"Hey Nova\") or a distinct 6+ character word to prevent false triggers."
            )
        }
        return WakePhraseValidationResult(
            valid = true,
            normalizedPhrase = normalized,
            errorMessage = null
        )
    }

    fun resolveEffectivePhrase(rawPhrase: String): String {
        val validation = validateWakePhrase(rawPhrase)
        return if (validation.valid) validation.normalizedPhrase else DEFAULT_WAKE_PHRASE
    }

    fun matchWakePhrase(transcript: String, configuredPhrase: String): WakeWordMatchResult {
        val raw = transcript.trim()
        if (raw.isBlank()) return WakeWordMatchResult(matched = false)

        val effectivePhrase = resolveEffectivePhrase(configuredPhrase)
        val candidates = listOf(effectivePhrase)

        val normalizedInput = normalizeSpeech(raw)
        for (phrase in candidates) {
            val normalizedPhrase = normalizeSpeech(phrase)
            if (normalizedPhrase.isBlank()) continue

            if (normalizedInput == normalizedPhrase) {
                return WakeWordMatchResult(matched = true, matchedPhrase = phrase, trailingCommand = "")
            }

            // Look for phrase anywhere in recognized utterance (with word boundaries)
            val pattern = Regex("(?i)(?:^|\\s)${Regex.escape(phrase)}(?:[\\s,.:;!?]+(.*))?$")
            val m = pattern.find(raw)
            if (m != null) {
                val trailing = m.groupValues.getOrNull(1)?.trim()?.trimStart(',', '.', ':', ';', '-', ' ').orEmpty()
                return WakeWordMatchResult(
                    matched = true,
                    matchedPhrase = phrase,
                    trailingCommand = trailing
                )
            }

            // Fallback normalized prefix match (handles punctuation like "Hey, Touch!")
            if (normalizedInput.startsWith("$normalizedPhrase ")) {
                val trailingWords = normalizedInput.removePrefix(normalizedPhrase).trim()
                return WakeWordMatchResult(
                    matched = true,
                    matchedPhrase = phrase,
                    trailingCommand = trailingWords
                )
            }
        }

        return WakeWordMatchResult(matched = false)
    }

    private fun normalizeSpeech(input: String): String = input
        .lowercase()
        .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}
