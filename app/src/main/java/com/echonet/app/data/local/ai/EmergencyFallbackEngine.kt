package com.echonet.app.data.local.ai

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Structured evaluation result returned by [EmergencyFallbackEngine.evaluate].
 *
 * @property protocolId Canonical identifier for the protocol or triage assessment.
 * @property category Assigned triage priority category [TriageCategory].
 * @property urgency Priority ranking (1 = critical/immediate life threat, 2 = urgent/delayed, 3 = minor, 4 = expectant).
 * @property instructions Actionable step-by-step instructions.
 * @property isImmediateMedicalEmergency Whether immediate life-saving intervention is required.
 * @property triageResult Specific START triage assessment details if triggered via RPM rules.
 * @property protocol Associated emergency protocol record if matched from verified protocols.
 */
data class EmergencyEvaluationResult(
    val protocolId: String,
    val category: TriageCategory,
    val urgency: Int,
    val instructions: String,
    val isImmediateMedicalEmergency: Boolean,
    val triageResult: TriageResult? = null,
    val protocol: EmergencyProtocol? = null
)

/**
 * Fully offline emergency evaluation and fallback engine.
 *
 * Combines the deterministic [StartTriageEngine] and the 12 verified [EmergencyProtocols].
 *
 * Operates with **zero dependencies** on any LLM runtime, network connection, or external service.
 * Guarantees instantaneous, deterministic evaluation (< 1 ms).
 */
@Singleton
class EmergencyFallbackEngine @Inject constructor(
    private val startTriageEngine: StartTriageEngine
) {

    /** Secondary constructor defaulting to a fresh StartTriageEngine instance. */
    constructor() : this(StartTriageEngine())

    private val protocols: List<EmergencyProtocol> = EmergencyProtocols.ALL

    /**
     * Evaluates a user query against both the START triage rule engine and the
     * 12 verified offline emergency protocols.
     *
     * @param query The user's input text.
     * @param disasterMode If true, returns concise disaster-mode instructions; if false, detailed.
     * @return [EmergencyEvaluationResult] if an emergency or triage condition is detected, or `null` if general inquiry.
     */
    fun evaluate(query: String, disasterMode: Boolean = true): EmergencyEvaluationResult? {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return null

        // 1. First priority: Check START Triage Engine (RPM criteria & triage queries)
        val triage = startTriageEngine.evaluateQuery(trimmed)
        if (triage != null) {
            val instructions = buildString {
                appendLine("## 🚨 START TRIAGE: ${triage.category.displayName.uppercase()} (${triage.category.code})")
                appendLine("**Primary Reason:** ${triage.primaryReason}")
                appendLine()
                appendLine("### Immediate Interventions:")
                for ((idx, action) in triage.immediateInterventions.withIndex()) {
                    appendLine("${idx + 1}. $action")
                }
                appendLine()
                appendLine("### Follow-Up / Monitoring:")
                for ((idx, followUp) in triage.followUpInstructions.withIndex()) {
                    appendLine("• $followUp")
                }
            }.trim()

            return EmergencyEvaluationResult(
                protocolId = "triage_${triage.category.code.lowercase()}",
                category = triage.category,
                urgency = triage.priority,
                instructions = instructions,
                isImmediateMedicalEmergency = triage.isImmediateMedicalEmergency,
                triageResult = triage,
                protocol = null
            )
        }

        // 2. Second priority: Match against the 12 verified emergency protocols
        val matchedProtocol = findProtocol(trimmed)
        if (matchedProtocol != null) {
            val icon = getCategoryIcon(matchedProtocol.category)
            val body = if (disasterMode) {
                matchedProtocol.shortInstructions
            } else {
                matchedProtocol.detailedInstructions
            }
            val formattedInstructions = "## $icon ${matchedProtocol.title}\n\n$body"

            val category = when (matchedProtocol.offlinePriorityLevel) {
                1 -> TriageCategory.RED
                2 -> TriageCategory.YELLOW
                else -> TriageCategory.GREEN
            }

            return EmergencyEvaluationResult(
                protocolId = matchedProtocol.id,
                category = category,
                urgency = matchedProtocol.offlinePriorityLevel,
                instructions = formattedInstructions,
                isImmediateMedicalEmergency = (matchedProtocol.offlinePriorityLevel == 1),
                triageResult = null,
                protocol = matchedProtocol
            )
        }

        // No emergency or triage criteria matched
        return null
    }

    /**
     * Backward-compatible helper returning [TriageResult] if query matches triage criteria.
     */
    fun evaluateToTriageResult(query: String): TriageResult? {
        return startTriageEngine.evaluateQuery(query)
    }

    /**
     * Evaluates structured START triage assessment input.
     */
    fun evaluateTriage(input: TriageAssessmentInput): TriageResult {
        return startTriageEngine.evaluate(input)
    }

    /**
     * Finds the most critical matching [EmergencyProtocol] for the given query.
     */
    fun findProtocol(query: String): EmergencyProtocol? {
        val lowerQuery = query.lowercase()

        return (protocols + EmergencyProtocols.SURVIVAL_WATER)
            .filter { protocol ->
                protocol.triggerKeywords.any { keyword ->
                    lowerQuery.contains(keyword.lowercase())
                }
            }
            .minByOrNull { it.offlinePriorityLevel }
    }

    /**
     * Generates a human-readable emergency response for the given query.
     */
    fun generateResponse(query: String, disasterMode: Boolean): String {
        val eval = evaluate(query, disasterMode)
        return eval?.instructions ?: buildNoMatchResponse()
    }

    /**
     * Returns the complete list of all built-in emergency protocols.
     */
    fun getAllProtocols(): List<EmergencyProtocol> = protocols

    /**
     * Returns all protocols belonging to the specified [EmergencyCategory].
     */
    fun getProtocolsByCategory(category: EmergencyCategory): List<EmergencyProtocol> {
        return protocols.filter { it.category == category }
    }

    /**
     * Returns the appropriate emoji icon for a given [EmergencyCategory].
     */
    fun getCategoryIcon(category: EmergencyCategory): String {
        return when (category) {
            EmergencyCategory.MEDICAL -> "🏥"
            EmergencyCategory.SURVIVAL -> "🏕️"
            EmergencyCategory.RESCUE -> "🚨"
            EmergencyCategory.NAVIGATION -> "🧭"
            EmergencyCategory.MENTAL_HEALTH -> "🧠"
        }
    }

    /**
     * Builds a helpful fallback response when no protocol matches the query,
     * listing all available emergency topics.
     */
    private fun buildNoMatchResponse(): String {
        val topicsByCategory = protocols
            .groupBy { it.category }
            .entries
            .sortedBy { it.key.name }

        return buildString {
            appendLine("I don't have a specific protocol for that query, but I can help with these verified emergency topics:")
            appendLine()
            for ((category, categoryProtocols) in topicsByCategory) {
                val icon = getCategoryIcon(category)
                appendLine("**$icon ${category.name}:**")
                for (protocol in categoryProtocols) {
                    appendLine("  • ${protocol.title}")
                }
                appendLine()
            }
            append("Ask about any of these emergency topics for immediate offline step-by-step guidance.")
        }
    }
}
