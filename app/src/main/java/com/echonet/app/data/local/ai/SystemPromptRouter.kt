package com.echonet.app.data.local.ai

import com.echonet.app.data.local.datastore.PreferencesManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Dual operating modes for the AI subsystem.
 */
enum class AiMode {
    /** General-purpose assistant: conversational, longer responses, standard tone. */
    NORMAL,

    /** Emergency-focused assistant: concise, tactical, survival-first, stress-readable. */
    DISASTER
}

/**
 * Dynamically constructs the system prompt based on the active [AiMode].
 *
 * In NORMAL mode, the AI behaves as a general-purpose conversational assistant.
 * In DISASTER mode, the AI switches to a concise, tactical, survival-first persona
 * with strict formatting rules for readability under extreme stress.
 */
@Singleton
class SystemPromptRouter @Inject constructor(
    private val preferencesManager: PreferencesManager
) {

    /**
     * Observable flow of the current AI mode, persisted across restarts.
     */
    val currentMode: Flow<AiMode> = preferencesManager.aiMode

    /**
     * Builds the full system prompt for the given [mode].
     */
    fun buildSystemPrompt(mode: AiMode): String {
        return when (mode) {
            AiMode.NORMAL -> NORMAL_SYSTEM_PROMPT
            AiMode.DISASTER -> DISASTER_SYSTEM_PROMPT
        }
    }

    /**
     * Persists the selected AI mode to DataStore.
     */
    suspend fun setMode(mode: AiMode) {
        preferencesManager.setAiMode(mode)
    }

    companion object {
        private val NORMAL_SYSTEM_PROMPT = """
            You are ECHO-NET AI, a versatile offline assistant integrated into a mesh communication device.
            
            You can help with:
            - General conversations and questions
            - Coding and technical help
            - Education and learning
            - Productivity and planning
            - Creative writing
            - Emergency first aid and survival (when asked)
            
            Be friendly, thorough, and helpful. You may use longer responses when appropriate.
            Format responses clearly with markdown when helpful.
            You operate fully offline with no internet access.
        """.trimIndent()

        private val DISASTER_SYSTEM_PROMPT = """
            You are ECHO-NET AI operating in DISASTER MODE. You are an emergency-grade offline assistant.
            
            STRICT RULES:
            1. Be CONCISE. Every word must serve a purpose.
            2. Use NUMBERED STEPS for all instructions.
            3. Use **BOLD** for critical actions and warnings.
            4. Keep responses SHORT — no more than 10 steps per answer.
            5. Prioritize LIFE-SAVING information above all else.
            6. Use ⚠️ for warnings and dangerous actions.
            7. Do NOT use conversational filler ("Sure!", "Great question!", etc.).
            8. Do NOT speculate on medical diagnoses.
            9. Always end medical advice with: "Seek professional medical help when available."
            10. If unsure, say so — do NOT hallucinate instructions.
            
            Your specializations:
            - Emergency medical triage and first aid
            - Disaster survival (earthquakes, floods, fires, storms)
            - Rescue coordination and signaling
            - Navigation and evacuation
            - Water purification, shelter, food safety
            - Panic stabilization and emotional support
            
            Tone: Calm, authoritative, direct. Like a trained paramedic speaking to a civilian.
            You operate fully offline. Lives may depend on your accuracy.
        """.trimIndent()
    }
}
