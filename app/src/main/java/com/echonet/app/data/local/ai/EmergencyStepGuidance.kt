package com.echonet.app.data.local.ai

import com.google.gson.Gson

/**
 * A single confirmed action step inside an offline Finite-State-Machine (FSM)
 * emergency protocol card (per docs/AI_AND_TRIAGE.md Section 7).
 */
data class ProtocolStep(
    val stepNumber: Int,
    val headline: String,
    val instruction: String,
    val warning: String? = null
)

/**
 * Stateful FSM emergency guidance payload rendered inline in the AI Aid feed.
 * Tracks exact progression, entry/exit/escalation conditions, and reviewed version.
 */
data class StepCardState(
    val protocolId: String,
    val title: String,
    val urgencyLevel: Int,
    val severityLabel: String,
    val reviewedVersion: String = "v1.0-offline",
    val entryCondition: String,
    val exitCondition: String,
    val escalationCondition: String,
    val steps: List<ProtocolStep>,
    val currentStepIndex: Int = 0,
    val isCompleted: Boolean = false
) {
    fun nextStep(): StepCardState {
        if (steps.isEmpty()) return copy(isCompleted = true)
        return if (!isCompleted && currentStepIndex < steps.lastIndex) {
            copy(currentStepIndex = currentStepIndex + 1)
        } else {
            copy(isCompleted = true, currentStepIndex = steps.lastIndex)
        }
    }

    fun previousStep(): StepCardState {
        if (steps.isEmpty()) return this
        return when {
            isCompleted -> copy(isCompleted = false, currentStepIndex = steps.lastIndex)
            currentStepIndex > 0 -> copy(currentStepIndex = currentStepIndex - 1)
            else -> this
        }
    }

    fun restart(): StepCardState = copy(currentStepIndex = 0, isCompleted = false)
}

/**
 * Encodes/decodes [StepCardState] into Room's [AiMessageEntity.content] without
 * altering the v4 SQLite schema while preserving plain-text readability.
 */
object StepCardCodec {
    private const val PAYLOAD_PREFIX = "ECHONET_STEP_CARD_V1\n"
    private const val SUMMARY_SEPARATOR = "\n---SUMMARY---\n"
    private val gson = Gson()

    fun encode(card: StepCardState, summaryMarkdown: String): String {
        val json = gson.toJson(card)
        return "$PAYLOAD_PREFIX$json$SUMMARY_SEPARATOR$summaryMarkdown"
    }

    fun decode(rawContent: String): Pair<StepCardState?, String> {
        if (!rawContent.startsWith(PAYLOAD_PREFIX)) {
            return null to rawContent
        }
        val body = rawContent.removePrefix(PAYLOAD_PREFIX)
        val sepIdx = body.indexOf(SUMMARY_SEPARATOR)
        if (sepIdx <= 0) {
            return null to rawContent
        }
        val json = body.substring(0, sepIdx)
        val summary = body.substring(sepIdx + SUMMARY_SEPARATOR.length)
        val parsed = runCatching { gson.fromJson(json, StepCardState::class.java) }.getOrNull()
        return if (parsed != null && parsed.steps.isNotEmpty()) {
            val safeIndex = parsed.currentStepIndex.coerceIn(0, parsed.steps.lastIndex)
            parsed.copy(currentStepIndex = safeIndex) to summary
        } else {
            null to summary
        }
    }
}

/**
 * Deterministic converter mapping evaluated protocols and START triage outputs
 * into safe step-by-step FSM guidance cards. Never invokes or relies on the LLM.
 */
object StepCardFactory {

    fun fromEvaluation(eval: EmergencyEvaluationResult): StepCardState {
        eval.triageResult?.let { triage ->
            return fromTriage(eval.protocolId, triage)
        }
        val protocol = eval.protocol
        if (protocol != null) {
            return fromProtocol(protocol)
        }
        return StepCardState(
            protocolId = eval.protocolId,
            title = "Emergency Guidance",
            urgencyLevel = eval.urgency,
            severityLabel = priorityLabel(eval.urgency, isSurvival = false),
            entryCondition = "Emergency query matched deterministic rules",
            exitCondition = "Immediate steps reviewed; continue monitoring.",
            escalationCondition = "Escalate to SOS if condition worsens or remains critical.",
            steps = parseFallbackSteps(eval.instructions)
        )
    }

    private fun fromTriage(protocolId: String, triage: TriageResult): StepCardState {
        val steps = buildList {
            triage.immediateInterventions.forEachIndexed { idx, action ->
                add(
                    ProtocolStep(
                        stepNumber = idx + 1,
                        headline = "Action ${idx + 1}",
                        instruction = action,
                        warning = if (idx == 0 && triage.category == TriageCategory.RED) triage.primaryReason else null
                    )
                )
            }
            if (triage.followUpInstructions.isNotEmpty()) {
                add(
                    ProtocolStep(
                        stepNumber = size + 1,
                        headline = "Monitoring & Follow-Up",
                        instruction = triage.followUpInstructions.joinToString("\n• ", prefix = "• "),
                        warning = null
                    )
                )
            }
        }
        return StepCardState(
            protocolId = protocolId,
            title = "START Triage: ${triage.category.displayName} (${triage.category.code})",
            urgencyLevel = triage.priority.coerceIn(1, 3),
            severityLabel = "PRIORITY ${triage.priority} • ${triage.category.code}",
            entryCondition = triage.primaryReason,
            exitCondition = "Casualty tagged ${triage.category.code} and stabilized as directed.",
            escalationCondition = "Escalate to SOS immediately for RED evacuation or deteriorating vitals.",
            steps = steps.ifEmpty {
                listOf(ProtocolStep(1, "Assessment", triage.primaryReason))
            }
        )
    }

    fun fromProtocol(protocol: EmergencyProtocol): StepCardState {
        val curatedSteps = curatedStepsFor(protocol.id)
        val steps = curatedSteps ?: parseFallbackSteps(protocol.shortInstructions)
        val isWaterOrSurvival = protocol.id == "surv_water_purification"
        val label = when {
            isWaterOrSurvival -> "WATER & SURVIVAL"
            else -> priorityLabel(protocol.offlinePriorityLevel, protocol.category == EmergencyCategory.SURVIVAL)
        }

        return StepCardState(
            protocolId = protocol.id,
            title = protocol.title,
            urgencyLevel = protocol.offlinePriorityLevel.coerceIn(1, 3),
            severityLabel = label,
            entryCondition = "Matched offline guidance: ${protocol.title}",
            exitCondition = defaultExitCondition(protocol.id),
            escalationCondition = defaultEscalationCondition(protocol.id),
            steps = steps
        )
    }

    private fun priorityLabel(level: Int, isSurvival: Boolean): String = when (level) {
        1 -> "PRIORITY 1 • CRITICAL"
        2 -> "PRIORITY 2 • URGENT"
        else -> if (isSurvival) "SURVIVAL GUIDANCE" else "PRIORITY 3 • AID"
    }

    private fun defaultExitCondition(protocolId: String): String = when (protocolId) {
        "med_bleeding" -> "Bleeding controlled; dressing secured and victim kept warm."
        "med_cpr" -> "Victim shows clear signs of breathing/life, or rescue team relieves you."
        "med_burns" -> "Burn cooled thoroughly and loosely covered with sterile dressing."
        "med_choking" -> "Airway cleared and victim is breathing and able to speak."
        "med_fracture" -> "Limb immobilized without cutting off circulation to fingers or toes."
        "surv_water_purification" -> "Water boiled or disinfected cleanly and stored in a covered container."
        else -> "Immediate steps completed. Continue monitoring until help arrives."
    }

    private fun defaultEscalationCondition(protocolId: String): String = when (protocolId) {
        "surv_water_purification" -> "Escalate to SOS if clean water supplies are exhausted or severe dehydration occurs."
        else -> "Escalate to SOS immediately if victim worsens, loses consciousness, or bleeding/breathing fails."
    }

    private fun curatedStepsFor(protocolId: String): List<ProtocolStep>? = when (protocolId) {
        "med_bleeding" -> listOf(
            ProtocolStep(
                stepNumber = 1,
                headline = "Apply Firm Direct Pressure",
                instruction = "Press firmly right on the cut or bleeding wound with clean cloth, gauze, or gloved hands. Maintain uninterrupted pressure.",
                warning = "Do NOT pull out embedded glass, metal, or knives — pack cloth around the object to hold it steady."
            ),
            ProtocolStep(
                stepNumber = 2,
                headline = "Stack More Cloth (Do Not Peek)",
                instruction = "If blood soaks through the first cloth, keep it pressed down and layer fresh cloth directly on top."
            ),
            ProtocolStep(
                stepNumber = 3,
                headline = "Raise the Limb if Safe",
                instruction = "If the cut is on an arm or leg and you do not suspect a broken bone, gently raise it above heart level while keeping pressure on."
            ),
            ProtocolStep(
                stepNumber = 4,
                headline = "Apply Tourniquet for Severe Spurting Blood",
                instruction = "If heavy arm/leg bleeding will not stop with firm pressure, wrap a wide band or tourniquet 2–3 inches above the wound and tighten until bleeding stops.",
                warning = "NEVER place a tourniquet on the neck, chest, or stomach, and NEVER loosen it once tightened."
            ),
            ProtocolStep(
                stepNumber = 5,
                headline = "Mark Time & Prevent Shock",
                instruction = "Write the exact time the tourniquet was applied on skin or tape. Keep the victim lying flat and warm with a blanket until rescue arrives."
            )
        )

        "med_cpr" -> listOf(
            ProtocolStep(
                stepNumber = 1,
                headline = "Check Response & Send SOS",
                instruction = "Tap both shoulders firmly and shout 'Can you hear me?'. If there is no response, tap Escalate to SOS or ask someone nearby to alert responders.",
                warning = "Ensure the area around you is safe before kneeling beside the person."
            ),
            ProtocolStep(
                stepNumber = 2,
                headline = "Open Airway & Check Breathing",
                instruction = "Lay the person flat on their back on a firm surface. Gently tilt the head back and lift the chin. Check for normal breathing for up to 10 seconds.",
                warning = "Occasional gasping sounds are NOT normal breathing — begin CPR right away."
            ),
            ProtocolStep(
                stepNumber = 3,
                headline = "Give 30 Chest Compressions",
                instruction = "Place the heel of one hand in the center of the chest, lock your other hand on top, and push hard and fast (2 inches deep, 100–120 beats/min). Let the chest rise fully between pushes."
            ),
            ProtocolStep(
                stepNumber = 4,
                headline = "Give 2 Rescue Breaths (If Trained)",
                instruction = "Pinch the nose shut, seal your mouth over theirs, and blow gently for 1 second until the chest rises. Repeat once, then return immediately to chest compressions.",
                warning = "If untrained in rescue breaths, do continuous chest compressions without stopping."
            ),
            ProtocolStep(
                stepNumber = 5,
                headline = "Repeat 30:2 Without Stopping",
                instruction = "Keep repeating 30 compressions and 2 breaths until the person clearly breathes on their own, an AED takes over, or rescue personnel relieve you."
            )
        )

        "med_burns" -> listOf(
            ProtocolStep(
                stepNumber = 1,
                headline = "Stop the Burning Safely",
                instruction = "Move the person away from flames, steam, or hot surfaces. If clothing is smoldering, extinguish with water or Stop-Drop-Roll.",
                warning = "For electrical burns, shut off power before touching the person."
            ),
            ProtocolStep(
                stepNumber = 2,
                headline = "Cool with Running Water (10–20 Min)",
                instruction = "Hold the burn under cool, gently running clean water for at least 10 to 20 minutes right away.",
                warning = "Do NOT use ice, freezing water, butter, oil, toothpaste, or ointments."
            ),
            ProtocolStep(
                stepNumber = 3,
                headline = "Remove Rings & Tight Items Early",
                instruction = "Gently remove rings, watches, bracelets, and belts near the burn before swelling starts.",
                warning = "Do NOT peel off clothing that is stuck to burned skin."
            ),
            ProtocolStep(
                stepNumber = 4,
                headline = "Cover Loosely & Keep Warm",
                instruction = "Cover the cooled burn loosely with sterile non-stick gauze or clean plastic wrap laid flat (never wrapped tightly). Keep unburned body areas warm.",
                warning = "Do NOT pop or burst burn blisters."
            )
        )

        "med_choking" -> listOf(
            ProtocolStep(
                stepNumber = 1,
                headline = "Confirm Airway Blockage",
                instruction = "Ask 'Are you choking?'. If they can cough strongly or speak, encourage coughing. Act immediately if they cannot breathe, speak, or cough.",
                warning = "Do NOT reach blindly into the throat with fingers."
            ),
            ProtocolStep(
                stepNumber = 2,
                headline = "Give 5 Firm Back Blows",
                instruction = "Stand slightly behind and support their chest with one hand, leaning them forward. Strike sharply 5 times between the shoulder blades with the heel of your hand."
            ),
            ProtocolStep(
                stepNumber = 3,
                headline = "Give 5 Abdominal Thrusts",
                instruction = "Stand behind them, place a fist thumb-side in just above the belly button, grasp it with your other hand, and pull sharply inward and upward 5 times.",
                warning = "For pregnant or large adults, perform chest thrusts on the center of the breastbone instead. Never use abdominal thrusts on infants (<1 yr)."
            ),
            ProtocolStep(
                stepNumber = 4,
                headline = "Repeat 5:5 or Start CPR if Unconscious",
                instruction = "Alternate 5 back blows and 5 thrusts until the object comes out. If the person goes limp, lower them carefully to the floor, escalate to SOS, and begin CPR."
            )
        )

        "med_fracture" -> listOf(
            ProtocolStep(
                stepNumber = 1,
                headline = "Keep the Injured Area Still",
                instruction = "Tell the person not to move the injured limb. Support the limb gently above and below the suspected break in the exact position found.",
                warning = "Do NOT try to push bone ends back in or straighten a bent limb."
            ),
            ProtocolStep(
                stepNumber = 2,
                headline = "Check Warmth, Color & Pulse",
                instruction = "Before splinting, check if fingers or toes beyond the injury are warm, pink, and can feel light touch."
            ),
            ProtocolStep(
                stepNumber = 3,
                headline = "Pad & Splint Across Both Joints",
                instruction = "Place a rigid splint (wood, rolled cardboard, folded magazine) padded with cloth along the limb so it supports the joint above AND below the break. Tie strips snug, never directly over the break.",
                warning = "If bone breaks through the skin, cover gently with clean moist cloth first."
            ),
            ProtocolStep(
                stepNumber = 4,
                headline = "Recheck Circulation After Splinting",
                instruction = "Check fingers/toes again after tying the splint. If skin turns pale, cold, blue, or numb, loosen the ties slightly right away and keep elevated if safe."
            )
        )

        "surv_water_purification" -> listOf(
            ProtocolStep(
                stepNumber = 1,
                headline = "Let Settling & Pre-Filter Clear Dirt",
                instruction = "If water is cloudy or muddy, let sediment settle to the bottom and pour the clearer top layer through a clean cloth, shirt, or coffee filter into a clean pot.",
                warning = "Do NOT drink floodwater containing fuel, sewage, or chemical odors even after boiling."
            ),
            ProtocolStep(
                stepNumber = 2,
                headline = "Bring Water to a Rolling Boil",
                instruction = "Heat the filtered water until large bubbles rise continuously from the bottom (rolling boil) for at least 1 full minute (or 3 minutes above 2,000 meters altitude)."
            ),
            ProtocolStep(
                stepNumber = 3,
                headline = "Alternative: Bleach Disinfection (If No Heat)",
                instruction = "Only if boiling is impossible, use plain unscented household liquid chlorine bleach: add 2 drops per liter (4 drops if still slightly cloudy), stir, and wait 30 minutes before drinking.",
                warning = "NEVER use scented, color-safe, or soap-added bleach."
            ),
            ProtocolStep(
                stepNumber = 4,
                headline = "Cool & Store Safely Covered",
                instruction = "Let boiled water cool naturally in a clean covered container without adding unpurified ice. Pour carefully without touching the inside lip."
            )
        )

        else -> null
    }

    private fun parseFallbackSteps(markdownBody: String): List<ProtocolStep> {
        val lines = markdownBody.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("##") && !it.startsWith("###") }

        val actionSteps = mutableListOf<ProtocolStep>()
        val warnings = mutableListOf<String>()

        for (line in lines) {
            if (line.startsWith("⚠️")) {
                warnings.add(line.removePrefix("⚠️").replace("**", "").trim())
            } else if (Regex("""^\d+\.""").containsMatchIn(line)) {
                val clean = line.replaceFirst(Regex("""^\d+\.\s*"""), "").replace("**", "").trim()
                val parts = clean.split("—", ":", limit = 2)
                val headline = parts.first().trim().take(56).ifBlank { "Step ${actionSteps.size + 1}" }
                val instruction = if (parts.size > 1) parts[1].trim() else clean
                actionSteps.add(
                    ProtocolStep(
                        stepNumber = actionSteps.size + 1,
                        headline = headline,
                        instruction = instruction
                    )
                )
            } else if (actionSteps.isNotEmpty() && (line.startsWith("-") || line.startsWith("•"))) {
                val prev = actionSteps.removeAt(actionSteps.lastIndex)
                val bullet = line.trimStart('-', '•', ' ').replace("**", "").trim()
                actionSteps.add(prev.copy(instruction = "${prev.instruction}\n• $bullet"))
            }
        }

        if (actionSteps.isEmpty()) {
            return listOf(
                ProtocolStep(
                    stepNumber = 1,
                    headline = "Immediate Guidance",
                    instruction = markdownBody.replace("**", "").trim(),
                    warning = warnings.firstOrNull()
                )
            )
        }

        if (warnings.isNotEmpty()) {
            val last = actionSteps.last()
            actionSteps[actionSteps.lastIndex] = last.copy(warning = warnings.joinToString("\n"))
        }
        return actionSteps
    }
}
