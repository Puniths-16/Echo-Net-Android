package com.echonet.app.data.local.ai

import javax.inject.Inject
import javax.inject.Singleton

/**
 * START (Simple Triage and Rapid Treatment) Color Categories.
 *
 * @property code Canonical triage tag code (RED, YELLOW, GREEN, BLACK).
 * @property displayName Human-readable clinical label.
 * @property colorHex Color code used for UI badges and tags.
 * @property priorityLevel Clinical sorting priority (1 = highest / immediate, 4 = lowest / expectant).
 * @property description Clinical definition of the category.
 */
enum class TriageCategory(
    val code: String,
    val displayName: String,
    val colorHex: Long,
    val priorityLevel: Int,
    val description: String
) {
    RED(
        code = "RED",
        displayName = "Immediate",
        colorHex = 0xFFFF3B30,
        priorityLevel = 1,
        description = "Critical life-threatening injury requiring immediate intervention."
    ),
    YELLOW(
        code = "YELLOW",
        displayName = "Delayed",
        colorHex = 0xFFFFCC00,
        priorityLevel = 2,
        description = "Serious injury requiring medical care, but vitals are currently stable."
    ),
    GREEN(
        code = "GREEN",
        displayName = "Minor",
        colorHex = 0xFF34C759,
        priorityLevel = 3,
        description = "Walking wounded with non-life-threatening injuries."
    ),
    BLACK(
        code = "BLACK",
        displayName = "Expectant / Deceased",
        colorHex = 0xFF1C1C1E,
        priorityLevel = 4,
        description = "No respiration after manual airway opening; deceased or non-survivable."
    )
}

/**
 * Structured clinical inputs for the START triage algorithm.
 *
 * @property canWalk Whether the casualty is ambulatory and able to walk to safety.
 * @property isBreathing Whether spontaneous breathing is present upon initial contact.
 * @property breathingAfterReposition If initially apneic, whether breathing resumed after manual airway repositioning.
 * @property respiratoryRateBpm Respiratory rate in breaths per minute (normal range: 10-30 bpm).
 * @property radialPulsePresent Whether the radial pulse is palpable.
 * @property capillaryRefillSeconds Capillary refill time in seconds (normal <= 2.0s).
 * @property canObeyCommands Mental status: whether the casualty can follow simple instructions (e.g., "squeeze my hand").
 * @property hasSevereBleeding Presence of catastrophic external hemorrhage.
 */
data class TriageAssessmentInput(
    val canWalk: Boolean,
    val isBreathing: Boolean = true,
    val breathingAfterReposition: Boolean? = null,
    val respiratoryRateBpm: Int? = null,
    val radialPulsePresent: Boolean? = null,
    val capillaryRefillSeconds: Float? = null,
    val canObeyCommands: Boolean? = null,
    val hasSevereBleeding: Boolean = false
)

/**
 * Result of START triage evaluation.
 *
 * @property category Assigned [TriageCategory].
 * @property priority Numeric priority (1 = immediate, 2 = delayed, 3 = minor, 4 = expectant).
 * @property immediateInterventions Immediate life-saving interventions required on scene.
 * @property followUpInstructions Secondary care and reassessment instructions.
 * @property primaryReason Specific clinical finding that triggered this triage categorization.
 * @property isImmediateMedicalEmergency True if immediate rapid intervention is needed (RED).
 */
data class TriageResult(
    val category: TriageCategory,
    val priority: Int = category.priorityLevel,
    val immediateInterventions: List<String>,
    val followUpInstructions: List<String>,
    val primaryReason: String,
    val isImmediateMedicalEmergency: Boolean = (category == TriageCategory.RED)
)

/**
 * Deterministic START (Simple Triage and Rapid Treatment) Rule Engine.
 *
 * Operates with 100% determinism and ZERO external network or LLM dependencies.
 * Implements the standard mass-casualty RPM (Respiration, Perfusion, Mental Status) protocol.
 */
@Singleton
class StartTriageEngine @Inject constructor() {

    /**
     * Evaluates a casualty using the START triage algorithm.
     */
    fun evaluate(input: TriageAssessmentInput): TriageResult {
        // Step 0A: Catastrophic hemorrhage check (MARCH protocol: Massive Hemorrhage takes strict precedence)
        if (input.hasSevereBleeding) {
            return TriageResult(
                category = TriageCategory.RED,
                primaryReason = "Catastrophic hemorrhage (MARCH protocol override: immediate arterial bleeding control required)",
                immediateInterventions = listOf(
                    "Apply arterial tourniquet 2-3 inches above wound site immediately",
                    "Pack wound with hemostatic or sterile gauze if tourniquet cannot be placed",
                    "Keep patient warm to prevent trauma-induced hypothermia"
                ),
                followUpInstructions = listOf(
                    "Write exact tourniquet application time on casualty's forehead or limb",
                    "Monitor airway and vitals every 3-5 minutes"
                )
            )
        }

        // Step 0B: Ambulatory check (Walking Wounded -> GREEN, must be breathing)
        if (input.canWalk && input.isBreathing) {
            return TriageResult(
                category = TriageCategory.GREEN,
                primaryReason = "Ambulatory casualty (Walking Wounded)",
                immediateInterventions = listOf(
                    "Direct casualty to designated safe casualty collection area",
                    "Instruct to sit or lie down and avoid unnecessary exertion"
                ),
                followUpInstructions = listOf(
                    "Perform secondary assessment once immediate casualties are triaged",
                    "Recheck vitals every 30 minutes or if symptoms worsen"
                )
            )
        }

        // Step 1: Respiration (R)
        if (!input.isBreathing) {
            val resumed = input.breathingAfterReposition ?: false
            return if (resumed) {
                TriageResult(
                    category = TriageCategory.RED,
                    primaryReason = "Casualty resumed breathing after manual airway repositioning",
                    immediateInterventions = listOf(
                        "Maintain open airway (recovery position or nasopharyngeal airway if trained)",
                        "Continuous observation to ensure airway remains patent"
                    ),
                    followUpInstructions = listOf(
                        "Monitor respiratory rate continuously",
                        "Prepare for immediate evacuation"
                    )
                )
            } else {
                TriageResult(
                    category = TriageCategory.BLACK,
                    primaryReason = "Apnea with no spontaneous respiration after airway repositioning",
                    immediateInterventions = listOf(
                        "Tag as Expectant/Deceased in mass-casualty triage protocol",
                        "Move immediately to the next casualty"
                    ),
                    followUpInstructions = listOf(
                        "Do not expend scarce resuscitation resources during mass-casualty incident",
                        "Mark location for recovery teams"
                    )
                )
            }
        }

        // Check respiratory rate: > 30 or < 10 breaths/min -> RED
        val rate = input.respiratoryRateBpm
        if (rate != null && (rate > 30 || rate < 10)) {
            val reason = if (rate > 30) {
                "Severe tachypnea (>30 bpm: $rate bpm)"
            } else {
                "Severe bradypnea (<10 bpm: $rate bpm)"
            }
            return TriageResult(
                category = TriageCategory.RED,
                primaryReason = reason,
                immediateInterventions = listOf(
                    "Administer oxygen if available",
                    "Place in comfortable posture to ease breathing (unless cervical spine injury suspected)",
                    "Check for tension pneumothorax or chest trauma"
                ),
                followUpInstructions = listOf(
                    "Reassess breathing rate every 5 minutes",
                    "Priority 1 immediate evacuation"
                )
            )
        }

        // Step 2: Perfusion (P)
        val pulseAbsent = input.radialPulsePresent == false
        val refillDelayed = input.capillaryRefillSeconds != null && input.capillaryRefillSeconds > 2.0f
        if (pulseAbsent || refillDelayed) {
            val reason = if (pulseAbsent) {
                "Perfusion failure: radial pulse absent"
            } else {
                "Perfusion failure: capillary refill delayed (>2.0s: ${input.capillaryRefillSeconds}s)"
            }
            return TriageResult(
                category = TriageCategory.RED,
                primaryReason = reason,
                immediateInterventions = listOf(
                    "Control any external bleeding immediately with direct pressure or tourniquet",
                    "Treat for shock: lay flat, elevate legs 12 inches (unless spinal trauma suspected)",
                    "Insulate against ground cold with blankets or coats"
                ),
                followUpInstructions = listOf(
                    "Recheck radial pulse and perfusion every 5 minutes",
                    "Priority 1 immediate transport"
                )
            )
        }

        // Step 3: Mental Status (M)
        if (input.canObeyCommands == false) {
            return TriageResult(
                category = TriageCategory.RED,
                primaryReason = "Altered mental status: unable to follow simple commands",
                immediateInterventions = listOf(
                    "Protect airway and cervical spine",
                    "Maintain recovery position if breathing and no spinal trauma suspected",
                    "Check for severe head trauma or hypoxia"
                ),
                followUpInstructions = listOf(
                    "Monitor Glasgow Coma Scale / AVPU responsiveness",
                    "Priority 1 immediate transport"
                )
            )
        }

        // Casualty passed all RPM checks -> YELLOW (Delayed)
        return TriageResult(
            category = TriageCategory.YELLOW,
            primaryReason = "Non-ambulatory, but normal respiration (10-30 bpm), normal perfusion, and intact mental status",
            immediateInterventions = listOf(
                "Immobilize suspected fractures and splint limbs",
                "Dress and bandage open wounds"
            ),
            followUpInstructions = listOf(
                "Recheck vitals (RPM) every 15 minutes",
                "Evacuate after Priority 1 (RED) casualties"
            )
        )
    }

    /**
     * Evaluates natural-language emergency queries to determine if START triage criteria
     * or triage queries are present.
     *
     * @param query Natural language input text.
     * @return [TriageResult] if triage criteria are matched, or `null` otherwise.
     */
    fun evaluateQuery(query: String): TriageResult? {
        val lower = query.lowercase().trim()

        // 0. CPR & Resuscitation Bypass: Check if query contains CPR keywords
        // If so, return null so EmergencyFallbackEngine resolves directly to med_cpr
        val isCprQuery = lower.contains("cpr") ||
            lower.contains("chest compression") ||
            lower.contains("cardiac arrest") ||
            lower.contains("resuscitat")
        if (isCprQuery) {
            return null
        }

        // 0.1 General START Triage inquiry
        if (lower == "start triage" || lower == "triage" || lower == "start triage assessment" || lower == "triage protocol" || lower.startsWith("start triage")) {
            return TriageResult(
                category = TriageCategory.RED,
                primaryReason = "START (Simple Triage and Rapid Treatment) Algorithm Activated",
                immediateInterventions = listOf(
                    "Step 1 - Ambulation: Direct all walking wounded to a safe casualty collection area (GREEN)",
                    "Step 2 - Respiration: If not breathing, manually open airway (Head-Tilt/Chin-Lift). If breathing resumes = RED (Immediate). If no respiration = BLACK (Expectant). If rate > 30 bpm = RED",
                    "Step 3 - Perfusion: Assess radial pulse. If absent or capillary refill > 2 sec = RED. Control catastrophic bleeding immediately with tourniquet or direct pressure",
                    "Step 4 - Mental Status: Ask to follow simple commands (e.g. 'squeeze hand'). If unable to follow commands = RED. If can obey commands = YELLOW (Delayed)"
                ),
                followUpInstructions = listOf(
                    "Select an interactive assessment below to input specific victim vitals",
                    "Apply standard color-coded disaster triage tags (Red / Yellow / Green / Black)",
                    "RED casualties receive immediate priority transport to advanced care"
                )
            )
        }

        // 1. Explicit Triage Tag queries
        if (lower.contains("triage red") || lower.contains("category red") || lower.contains("immediate triage")) {
            return TriageResult(
                category = TriageCategory.RED,
                primaryReason = "Immediate (RED) triage requested",
                immediateInterventions = listOf(
                    "Open and secure airway",
                    "Control severe bleeding immediately with tourniquet or direct pressure",
                    "Treat for shock and position casualty appropriately"
                ),
                followUpInstructions = listOf(
                    "Tag as Priority 1 (RED)",
                    "Prepare for immediate transport to advanced medical care"
                )
            )
        }
        if (lower.contains("triage yellow") || lower.contains("category yellow") || lower.contains("delayed triage")) {
            return TriageResult(
                category = TriageCategory.YELLOW,
                primaryReason = "Delayed (YELLOW) triage requested",
                immediateInterventions = listOf(
                    "Splint fractures and dress wounds",
                    "Ensure patient is stable and comfortable"
                ),
                followUpInstructions = listOf(
                    "Tag as Priority 2 (YELLOW)",
                    "Recheck vitals every 15 minutes"
                )
            )
        }
        if (lower.contains("triage green") || lower.contains("category green")) {
            return TriageResult(
                category = TriageCategory.GREEN,
                primaryReason = "Minor / Walking Wounded (GREEN) triage requested",
                immediateInterventions = listOf(
                    "Direct to casualty collection area",
                    "Provide basic first aid for minor cuts and abrasions"
                ),
                followUpInstructions = listOf(
                    "Tag as Priority 3 (GREEN)",
                    "Reassess periodically"
                )
            )
        }
        if (lower.contains("triage black") || lower.contains("category black") || lower.contains("expectant") || lower.contains("deceased triage")) {
            return TriageResult(
                category = TriageCategory.BLACK,
                primaryReason = "Expectant / Deceased (BLACK) triage criteria",
                immediateInterventions = listOf(
                    "Verify lack of spontaneous respiration after airway opening",
                    "Tag as Expectant/Deceased in mass casualty incident"
                ),
                followUpInstructions = listOf(
                    "Move immediately to salvageable victims",
                    "Do not perform CPR during mass-casualty triage when resources are overwhelmed"
                )
            )
        }

        // 2. Apnea / Respiration failure & Airway Repositioning
        val isAirwayReposition = lower.contains("open airway") || lower.contains("airway open") || lower.contains("tilt head") || lower.contains("reposition")
        val resumedBreathing = lower.contains("breathes now") || lower.contains("started breathing") ||
            lower.contains("breathing resumed") || lower.contains("resumed breathing") ||
            lower.contains("breathing again") || lower.contains("resumed") ||
            lower.contains("chest is rising")

        if (isAirwayReposition && resumedBreathing) {
            return evaluate(
                TriageAssessmentInput(
                    canWalk = false,
                    isBreathing = false,
                    breathingAfterReposition = true
                )
            )
        }

        if ((lower.contains("not breathing") || lower.contains("stopped breathing") || lower.contains("no breathing")) &&
            !lower.contains("can walk")
        ) {
            return evaluate(
                TriageAssessmentInput(
                    canWalk = false,
                    isBreathing = false,
                    breathingAfterReposition = if (isAirwayReposition) resumedBreathing else null
                )
            )
        }

        // 3. Respiratory rate indicators (>30 or <10)
        // Scoped regex extraction: isolates respiratory context without global heart rate suppression
        // Note: use [=:-] instead of [:=-] because Android ICU treats "[:...]" as a POSIX Unicode property.
        val rrMatch = RR_PREFIX_REGEX.find(lower) ?: RR_SUFFIX_REGEX.find(lower)

        if (rrMatch != null) {
            val rate = rrMatch.groupValues[1].toIntOrNull()
            if (rate != null && (rate > 30 || rate < 10)) {
                return evaluate(
                    TriageAssessmentInput(
                        canWalk = false,
                        isBreathing = true,
                        respiratoryRateBpm = rate
                    )
                )
            }
        }
        if (lower.contains("breathing very fast") || lower.contains("gasping for air") || lower.contains("hyperventilat")) {
            return evaluate(
                TriageAssessmentInput(
                    canWalk = false,
                    isBreathing = true,
                    respiratoryRateBpm = 35
                )
            )
        }
        if (lower.contains("barely breathing") || lower.contains("breathing very slow")) {
            return evaluate(
                TriageAssessmentInput(
                    canWalk = false,
                    isBreathing = true,
                    respiratoryRateBpm = 6
                )
            )
        }

        // 4. Perfusion indicators
        if (lower.contains("no pulse") || lower.contains("pulse absent") || lower.contains("can't find radial pulse") || lower.contains("no radial pulse")) {
            return evaluate(
                TriageAssessmentInput(
                    canWalk = false,
                    isBreathing = true,
                    respiratoryRateBpm = 20,
                    radialPulsePresent = false
                )
            )
        }
        if (lower.contains("capillary refill") && (lower.contains("slow") || lower.contains("delayed") || lower.contains("3 sec") || lower.contains("4 sec") || lower.contains("5 sec"))) {
            return evaluate(
                TriageAssessmentInput(
                    canWalk = false,
                    isBreathing = true,
                    respiratoryRateBpm = 20,
                    capillaryRefillSeconds = 3.5f
                )
            )
        }

        // 5. Mental status indicators
        if (lower.contains("unresponsive") || lower.contains("cannot follow command") || lower.contains("won't squeeze hand") || lower.contains("confused and disoriented")) {
            return evaluate(
                TriageAssessmentInput(
                    canWalk = false,
                    isBreathing = true,
                    respiratoryRateBpm = 20,
                    radialPulsePresent = true,
                    capillaryRefillSeconds = 1.5f,
                    canObeyCommands = false
                )
            )
        }

        // 6. Walking wounded check (must not classify as GREEN if bleeding keywords are present)
        if (lower.contains("can walk") || lower.contains("walking wounded") || lower.contains("able to walk")) {
            val hasBleeding = lower.contains("bleed") || lower.contains("blood") || lower.contains("hemorrh") ||
                lower.contains("arterial") || lower.contains("tourniquet") || lower.contains("lacerat")
            if (hasBleeding) {
                return evaluate(
                    TriageAssessmentInput(
                        canWalk = true,
                        hasSevereBleeding = true
                    )
                )
            }
            return evaluate(
                TriageAssessmentInput(
                    canWalk = true
                )
            )
        }

        return null
    }

    companion object {
        private val RR_PREFIX_REGEX = Regex(
            """\b(?:respiratory\s+rate|respiration\s+rate|breathing\s+rate|respirat\w*|resp\b|breaths?\b|rr\b)(?:[\s:]+(?:is|at|of|approx\w*|around|about))*[\s:]*[=:-]?[\s:]*\b(\d{1,2})\b(?:\s*(?:breaths?\s*(?:/|\s*per\s*)\s*min(?:ute)?|breaths\b|bpm\b|rpm\b|/min\b))?"""
        )
        private val RR_SUFFIX_REGEX = Regex(
            """\b(\d{1,2})\s*(?:breaths?\s*(?:/|\s*per\s*|\s*a\s*)\s*min(?:ute)?|breaths\b|rpm\b)"""
        )
    }
}
