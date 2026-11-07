package com.echonet.app.data.local.ai

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Post-inference safety layer that filters and validates AI-generated responses.
 *
 * Prevents hallucinated medical advice, blocks dangerous outputs, and
 * enforces emergency-mode formatting rules. Especially critical during
 * DISASTER mode where incorrect guidance could endanger lives.
 */
@Singleton
class ResponseSafetyFilter @Inject constructor() {

    companion object {
        /** Keywords that may indicate dangerously specific medical advice. */
        private val DANGEROUS_MEDICAL_PATTERNS = listOf(
            "inject yourself",
            "take [0-9]+ mg",
            "perform surgery",
            "cut open",
            "amputate",
            "drink bleach",
            "induce vomiting",  // can be dangerous depending on substance
            "ignore the pain and continue"
        )

        /** Disclaimer appended to medical responses. */
        private const val MEDICAL_DISCLAIMER =
            "\n\n⚠️ *This is general guidance only. Seek professional medical help when available.*"

        /** Maximum response length in disaster mode (characters). */
        private const val DISASTER_MAX_LENGTH = 2000
    }

    /**
     * Filters a raw AI response, applying safety rules based on the current [mode].
     *
     * @param response The raw output from the inference engine.
     * @param mode The current AI operating mode.
     * @return The filtered, safe response.
     */
    fun filterResponse(response: String, mode: AiMode): String {
        var filtered = response

        // Block dangerously specific medical advice
        if (containsDangerousAdvice(filtered)) {
            filtered = redactDangerousContent(filtered)
        }

        // Enforce disaster mode formatting
        if (mode == AiMode.DISASTER) {
            filtered = enforceDisasterFormatting(filtered)
        }

        // Add safety disclaimer if medical content is detected
        if (containsMedicalContent(filtered)) {
            filtered = addSafetyDisclaimer(filtered)
        }

        return filtered
    }

    /**
     * Checks whether the response contains dangerously specific medical advice
     * that should be blocked or redacted.
     */
    fun containsDangerousAdvice(text: String): Boolean {
        val lower = text.lowercase()
        return DANGEROUS_MEDICAL_PATTERNS.any { pattern ->
            if (pattern.contains("[0-9]")) {
                Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(lower)
            } else {
                lower.contains(pattern)
            }
        }
    }

    /**
     * Enforces DISASTER mode formatting rules:
     * - Truncates to max length
     * - Strips conversational filler
     */
    fun enforceDisasterFormatting(text: String): String {
        var result = text

        // Strip conversational filler phrases
        val fillerPhrases = listOf(
            "Sure!", "Sure thing!", "Great question!",
            "Of course!", "Absolutely!", "Happy to help!",
            "That's a great question!", "No problem!",
            "I'd be happy to help!", "Let me help you with that!"
        )
        for (filler in fillerPhrases) {
            result = result.replace(filler, "", ignoreCase = true)
        }

        // Trim leading whitespace/newlines left after filler removal
        result = result.trimStart()

        // Truncate if too long for disaster readability
        if (result.length > DISASTER_MAX_LENGTH) {
            result = result.take(DISASTER_MAX_LENGTH) + "\n\n⚠️ *Response truncated for readability.*"
        }

        return result
    }

    /**
     * Adds a safety disclaimer to responses containing medical content.
     */
    fun addSafetyDisclaimer(text: String): String {
        // Don't double-add disclaimer
        if (text.contains("Seek professional medical help")) return text
        return text + MEDICAL_DISCLAIMER
    }

    /**
     * Detects whether a response contains medical content.
     */
    private fun containsMedicalContent(text: String): Boolean {
        val medicalKeywords = listOf(
            "cpr", "bleeding", "tourniquet", "fracture", "burn",
            "choking", "unconscious", "shock", "pulse", "airway",
            "compressions", "breathing", "first aid", "wound",
            "medication", "dosage", "symptom", "diagnosis"
        )
        val lower = text.lowercase()
        return medicalKeywords.any { lower.contains(it) }
    }

    /**
     * Redacts dangerously specific medical instructions.
     */
    private fun redactDangerousContent(text: String): String {
        var result = text
        for (pattern in DANGEROUS_MEDICAL_PATTERNS) {
            if (pattern.contains("[0-9]")) {
                result = Regex(pattern, RegexOption.IGNORE_CASE).replace(result) {
                    "⚠️ *[Specific dosage/procedure redacted — consult a medical professional]*"
                }
            } else {
                result = result.replace(
                    pattern,
                    "⚠️ *[Unsafe instruction redacted — consult a medical professional]*",
                    ignoreCase = true
                )
            }
        }
        return result
    }
}
