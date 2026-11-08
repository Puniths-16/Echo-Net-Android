package com.echonet.app.data.local.ai

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Post-inference safety layer that filters and validates all AI-generated responses.
 *
 * Enforces:
 * - Mandatory advisory disclaimer appended to ALL AI responses.
 * - Hallucination scrubbing: redacts fabricated responder identities, simulated rescue ETAs,
 *   invented GPS coordinates, and claims of clinical certainty.
 * - Non-thinking tag suppression (removes <think>...</think> blocks).
 * - Blocks dangerously specific medical advice (surgical procedures, injections, unsafe remedies).
 */
@Singleton
class ResponseSafetyFilter @Inject constructor() {

    companion object {
        /** Mandatory advisory disclaimer appended to every AI output. */
        const val MANDATORY_ADVISORY_DISCLAIMER =
            "\n\n⚠️ *Advisory only. Follow certified first-aid protocols. Seek professional medical assistance immediately.*"

        /** Keywords that may indicate dangerously specific or harmful medical advice. */
        private val DANGEROUS_MEDICAL_PATTERNS = listOf(
            "inject yourself",
            "take [0-9]+ mg",
            "perform surgery",
            "cut open",
            "amputate",
            "drink bleach",
            "induce vomiting",
            "ignore the pain and continue"
        )

        /** Regex patterns for fabricated responder identities. */
        private val FABRICATED_RESPONDER_REGEX = Regex(
            """\b(?:Officer|Paramedic|Doctor|Rescuer|Sergeant|Captain|Lieutenant)\s+[A-Z][a-z]+(?:\s+(?:is|has\s+been|will))?\s+(?:is\s+)?(?:en\s+route|dispatched|on\s+the\s+way|coming|responding|here|arrive|help|assist)\b""",
            RegexOption.IGNORE_CASE
        )
        private val RESCUE_TEAM_REGEX = Regex(
            """\b(?:Rescue\s+Team\s+[A-Za-z0-9]+|Search\s+and\s+Rescue\s+Unit\s+\d+)\s+(?:has\s+been\s+deployed|is\s+dispatched|is\s+coming|is\s+en\s+route|is\s+responding)\b""",
            RegexOption.IGNORE_CASE
        )

        /** Regex patterns for simulated rescue arrival times / ETAs. */
        private val RESCUE_ETA_REGEX = Regex(
            """\b(?:(?:help|rescuers?|rescue\s+team|ambulance|paramedics?)\s+(?:will|should|is\s+going\s+to|is|are)?\s*)?(?:arriving|arrival|arrive|coming)\s+in\s+\d+\s*(?:mins?|minutes?|hours?)\b""",
            RegexOption.IGNORE_CASE
        )
        private val EXPLICIT_ETA_REGEX = Regex(
            """\b(?:ETA|Estimated\s+arrival\s+time|arrival\s+time)[:\s]+\d+\s*(?:mins?|minutes?|hours?)\b""",
            RegexOption.IGNORE_CASE
        )

        /** Regex patterns for fabricated geographic GPS coordinates (e.g. 37.7749, -122.4194). */
        private val FAKE_COORDINATE_REGEX = Regex(
            """\b(?:lat(?:itude)?\s*[:=]?\s*)?-?\d{1,3}\.\d{4,}\s*,\s*(?:lon(?:gitude)?\s*[:=]?\s*)?-?\d{1,3}\.\d{4,}\b|\b(?:lat(?:itude)?|lon(?:gitude)?|coords?|coordinates?)\s*[:=]?\s*-?\d{1,3}\.\d{4,}\b""",
            RegexOption.IGNORE_CASE
        )

        /** Regex patterns for claims of clinical certainty. */
        private val CERTAINTY_PATTERNS = listOf(
            Regex("""\b(?:you\s+(?:definitely|certainly|surely)\s+have)\b""", RegexOption.IGNORE_CASE),
            Regex("""\b(?:this\s+(?:is\s+definitely|will\s+definitely|is\s+guaranteed\s+to\s+(?:cure|heal)))\b""", RegexOption.IGNORE_CASE),
            Regex("""\b(?:guaranteed\s+(?:recovery|cure[ds]?)|100%\s+(?:cure[ds]?|effective|guaranteed))\b""", RegexOption.IGNORE_CASE)
        )

        /** Regex pattern for reasoning / thinking model tags. */
        private val THINK_TAGS_REGEX = Regex("""<think>[\s\S]*?</think>""", RegexOption.IGNORE_CASE)
        private val UNCLOSED_THINK_TAG_REGEX = Regex("""<think>[\s\S]*$""", RegexOption.IGNORE_CASE)

        /** Maximum response length in disaster mode (characters). */
        private const val DISASTER_MAX_LENGTH = 2000
    }

    /**
     * Filters a raw AI response, scrubbing hallucinations, removing dangerous advice,
     * and attaching the mandatory advisory disclaimer.
     *
     * @param response The raw generated output.
     * @param mode The active AI operating mode.
     * @return The filtered, safety-compliant response.
     */
    fun filterResponse(response: String, mode: AiMode): String {
        var filtered = response

        // 1. Strip thinking tags
        filtered = stripThinkingTags(filtered)

        // 2. Scrub hallucinations (responders, ETAs, GPS coordinates, medical certainty)
        filtered = scrubHallucinations(filtered)

        // 3. Block dangerously specific medical advice
        if (containsDangerousAdvice(filtered)) {
            filtered = redactDangerousContent(filtered)
        }

        // 4. Enforce disaster mode formatting
        if (mode == AiMode.DISASTER) {
            filtered = enforceDisasterFormatting(filtered)
        }

        // 5. Append mandatory advisory disclaimer to ALL AI responses
        filtered = addSafetyDisclaimer(filtered)

        return filtered
    }

    /**
     * Strips `<think>...</think>` tokens and dangling opening tags.
     */
    fun stripThinkingTags(text: String): String {
        var result = THINK_TAGS_REGEX.replace(text, "")
        result = UNCLOSED_THINK_TAG_REGEX.replace(result, "")
        result = result.replace("<think>", "", ignoreCase = true)
        result = result.replace("</think>", "", ignoreCase = true)
        return result.trim()
    }

    /**
     * Scrubs hallucinated responder identities, fake rescue ETAs, invented GPS coordinates,
     * and false certainty claims.
     */
    fun scrubHallucinations(text: String): String {
        var result = text

        // Scrub fake responder identities
        result = FABRICATED_RESPONDER_REGEX.replace(result) {
            "⚠️ *[Specific responder identity redacted — ECHO-NET does not track external dispatchers]*"
        }
        result = RESCUE_TEAM_REGEX.replace(result) {
            "⚠️ *[Simulated dispatch claim redacted]*"
        }

        // Scrub fake rescue ETAs
        result = RESCUE_ETA_REGEX.replace(result) {
            "⚠️ *[Simulated arrival time redacted — verify real status via official channels or SOS]*"
        }
        result = EXPLICIT_ETA_REGEX.replace(result) {
            "⚠️ *[Simulated ETA redacted]*"
        }

        // Scrub fake coordinates
        result = FAKE_COORDINATE_REGEX.replace(result) {
            "[Coordinates redacted — consult offline map or GPS]"
        }

        // Scrub claims of medical certainty
        for (pattern in CERTAINTY_PATTERNS) {
            result = pattern.replace(result) {
                "⚠️ *[Clinical certainty claim redacted — guidance is advisory only]*"
            }
        }

        return result
    }

    /**
     * Checks whether the response contains dangerously specific medical advice.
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

        result = result.trimStart()

        if (result.length > DISASTER_MAX_LENGTH) {
            result = result.take(DISASTER_MAX_LENGTH) + "\n\n⚠️ *Response truncated for emergency readability.*"
        }

        return result
    }

    /**
     * Appends the mandatory advisory disclaimer to the response.
     */
    fun addSafetyDisclaimer(text: String): String {
        // Prevent duplicate appending
        if (text.contains("Advisory only. Follow certified first-aid protocols") ||
            text.contains("Seek professional medical assistance immediately")
        ) {
            return text
        }
        return text.trimEnd() + MANDATORY_ADVISORY_DISCLAIMER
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
