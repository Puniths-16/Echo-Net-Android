package com.echonet.app.data.local.ai

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fully offline emergency response engine that matches user queries against
 * the built-in [EmergencyProtocols] knowledge base.
 *
 * This engine has **zero dependencies** on any AI runtime, network connection,
 * or external service. It is designed to provide life-saving guidance even when
 * the device is completely disconnected.
 *
 * Usage:
 * ```kotlin
 * val engine = EmergencyFallbackEngine()
 * val response = engine.generateResponse("how to do cpr", disasterMode = true)
 * ```
 */
@Singleton
class EmergencyFallbackEngine @Inject constructor() {

    private val protocols: List<EmergencyProtocol> = EmergencyProtocols.ALL

    /**
     * Finds the most critical matching [EmergencyProtocol] for the given query.
     *
     * Searches all protocols by checking whether any of their trigger keywords
     * are contained in the query (case-insensitive). When multiple protocols
     * match, the one with the **lowest** [EmergencyProtocol.offlinePriorityLevel]
     * (most critical) is returned.
     *
     * @param query The user's natural-language query.
     * @return The best-matching [EmergencyProtocol], or `null` if no keywords match.
     */
    fun findProtocol(query: String): EmergencyProtocol? {
        val lowerQuery = query.lowercase()

        return protocols
            .filter { protocol ->
                protocol.triggerKeywords.any { keyword ->
                    lowerQuery.contains(keyword.lowercase())
                }
            }
            .minByOrNull { it.offlinePriorityLevel }
    }

    /**
     * Generates a human-readable emergency response for the given query.
     *
     * If a matching protocol is found, returns the appropriate instructions
     * (concise for disaster mode, detailed for normal mode) with a formatted
     * header including the category emoji and title.
     *
     * If no protocol matches, returns a helpful message listing all available
     * emergency topics the user can ask about.
     *
     * @param query The user's natural-language query.
     * @param disasterMode When `true`, returns concise stress-readable instructions.
     *                     When `false`, returns thorough detailed instructions.
     * @return Formatted emergency response string with markdown formatting.
     */
    fun generateResponse(query: String, disasterMode: Boolean): String {
        val protocol = findProtocol(query)

        return if (protocol != null) {
            val icon = getCategoryIcon(protocol.category)
            val instructions = if (disasterMode) {
                protocol.shortInstructions
            } else {
                protocol.detailedInstructions
            }
            "## $icon ${protocol.title}\n\n$instructions"
        } else {
            buildNoMatchResponse()
        }
    }

    /**
     * Returns the complete list of all built-in emergency protocols.
     *
     * @return All available [EmergencyProtocol] entries.
     */
    fun getAllProtocols(): List<EmergencyProtocol> = protocols

    /**
     * Returns all protocols belonging to the specified [EmergencyCategory].
     *
     * @param category The category to filter by.
     * @return List of [EmergencyProtocol] entries in the given category.
     */
    fun getProtocolsByCategory(category: EmergencyCategory): List<EmergencyProtocol> {
        return protocols.filter { it.category == category }
    }

    /**
     * Returns the appropriate emoji icon for a given [EmergencyCategory].
     */
    private fun getCategoryIcon(category: EmergencyCategory): String {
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
     * listing all available emergency topics grouped by category.
     */
    private fun buildNoMatchResponse(): String {
        val topicsByCategory = protocols
            .groupBy { it.category }
            .entries
            .sortedBy { it.key.name }

        val topicList = buildString {
            appendLine("I don't have a specific protocol for that query, but I can help with these emergency topics:")
            appendLine()
            for ((category, categoryProtocols) in topicsByCategory) {
                val icon = getCategoryIcon(category)
                appendLine("**$icon ${category.name}:**")
                for (protocol in categoryProtocols) {
                    appendLine("  • ${protocol.title}")
                }
                appendLine()
            }
            append("Try asking about any of these topics, and I'll provide step-by-step guidance.")
        }

        return topicList
    }
}
