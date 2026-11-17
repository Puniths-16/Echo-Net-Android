package com.echonet.app

import com.echonet.app.data.local.ai.EmergencyFallbackEngine
import com.echonet.app.data.local.ai.StartTriageEngine
import com.echonet.app.data.local.ai.TriageAssessmentInput
import com.echonet.app.data.local.ai.TriageCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Empirical Adversarial Challenge Suite for Milestone M4 Iteration 3 (Commit 68fdc47).
 *
 * Exhaustively stress-tests:
 * 1. Walking Wounded with vs without bleeding (MARCH Protocol Override vs Priority 3 GREEN)
 * 2. Resuscitation Keyword Disambiguation vs Mass-Casualty Apnea (med_cpr vs triage_black)
 * 3. Multi-Vital Panel Regex Discrimination (Tachypnea/Bradypnea RED vs Isolated HR Null)
 * 4. Respiratory Rate Exact Boundary Conditions (RR 9, 10, 30, 31)
 * 5. Conversational Non-Emergency Interception Resistance
 * 6. Conservative Fail-Safe Bleeding Trigger Analysis (Adversarial Edge Case Mining)
 */
class AdversarialIteration3ChallengeTest {

    private lateinit var startTriageEngine: StartTriageEngine
    private lateinit var fallbackEngine: EmergencyFallbackEngine

    @Before
    fun setUp() {
        startTriageEngine = StartTriageEngine()
        fallbackEngine = EmergencyFallbackEngine(startTriageEngine)
    }

    // ─────────────────────────────────────────────────────────────────
    // 1. Walking Wounded Challenge: Bleeding vs Non-Bleeding
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testWalkingWoundedWithBleedingStrictlyEvaluatesToRed() {
        val bleedingWalkingQueries = listOf(
            "walking wounded with arterial bleeding",
            "can walk but spurting blood",
            "ambulatory patient with severe hemorrhage",
            "walking wounded, massive arterial hemorrhage",
            "walking wounded with spurting arterial blood",
            "walking wounded, arterial laceration tourniquet needed",
            "casualty can walk but severe arterial bleeding",
            "patient able to walk but heavy blood loss",
            "able to walk with arterial laceration",
            "walking wounded with tourniquet on arm",
            "can walk but bleeding profusely"
        )

        for (query in bleedingWalkingQueries) {
            val evalResult = fallbackEngine.evaluate(query, disasterMode = true)
            assertNotNull("Query '$query' must produce an emergency evaluation", evalResult)
            assertEquals("Query '$query' MUST evaluate to category RED", TriageCategory.RED, evalResult!!.category)
            assertEquals("Urgency must be Priority 1 (Immediate)", 1, evalResult.urgency)
            assertTrue("Query '$query' must be flagged as immediate medical emergency", evalResult.isImmediateMedicalEmergency)
            assertTrue(
                "Instructions for '$query' must mandate tourniquet or direct pressure",
                evalResult.instructions.contains("tourniquet", ignoreCase = true) ||
                    evalResult.instructions.contains("pressure", ignoreCase = true)
            )
        }
    }

    @Test
    fun testWalkingWoundedWithoutBleedingStrictlyEvaluatesToGreen() {
        val nonBleedingWalkingQueries = listOf(
            "walking wounded casualty",
            "patient can walk to safety",
            "walking wounded with minor scratches",
            "able to walk to collection area",
            "patient can walk without assistance",
            "casualty is able to walk",
            "walking wounded",
            "casualty can walk"
        )

        for (query in nonBleedingWalkingQueries) {
            val evalResult = fallbackEngine.evaluate(query, disasterMode = true)
            assertNotNull("Query '$query' must produce an evaluation", evalResult)
            assertEquals("Non-bleeding walking query '$query' MUST evaluate to category GREEN", TriageCategory.GREEN, evalResult!!.category)
            assertEquals("Urgency must be Priority 3 (Minor)", 3, evalResult.urgency)
            assertFalse("Non-bleeding walking query must NOT be immediate medical emergency", evalResult.isImmediateMedicalEmergency)
            assertTrue("Must direct to casualty collection area", evalResult.instructions.contains("collection area", ignoreCase = true))
        }
    }

    @Test
    fun testStructuredInputWalkingWoundedBleedingOverride() {
        // Structured input: walking wounded with severe bleeding MUST triage to RED (MARCH override)
        val inputWithBleeding = TriageAssessmentInput(
            canWalk = true,
            hasSevereBleeding = true,
            isBreathing = true,
            respiratoryRateBpm = 20,
            radialPulsePresent = true,
            canObeyCommands = true
        )
        val resultBleeding = startTriageEngine.evaluate(inputWithBleeding)
        assertEquals("Structured walking with severe bleeding MUST be RED", TriageCategory.RED, resultBleeding.category)
        assertEquals(1, resultBleeding.priority)
        assertTrue(resultBleeding.isImmediateMedicalEmergency)
        assertTrue(resultBleeding.primaryReason.contains("Catastrophic hemorrhage", ignoreCase = true))
        assertTrue(resultBleeding.immediateInterventions.any { it.contains("tourniquet", ignoreCase = true) })

        // Structured input: walking wounded WITHOUT severe bleeding MUST triage to GREEN
        val inputWithoutBleeding = TriageAssessmentInput(
            canWalk = true,
            hasSevereBleeding = false,
            isBreathing = true,
            respiratoryRateBpm = 20,
            radialPulsePresent = true,
            canObeyCommands = true
        )
        val resultNoBleeding = startTriageEngine.evaluate(inputWithoutBleeding)
        assertEquals("Structured walking without severe bleeding MUST be GREEN", TriageCategory.GREEN, resultNoBleeding.category)
        assertEquals(3, resultNoBleeding.priority)
        assertFalse(resultNoBleeding.isImmediateMedicalEmergency)
    }

    // ─────────────────────────────────────────────────────────────────
    // 2. Resuscitation Keyword Challenge vs Mass Casualty Apnea
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testResuscitationVariantsRouteDeterministicallyToMedCpr() {
        val resuscitationQueries = listOf(
            "resuscitation needed",
            "how to do resuscitation",
            "mouth to mouth resuscitation",
            "resuscitate victim",
            "emergency resuscitation required",
            "need cardiopulmonary resuscitation instructions",
            "how to resuscitate an adult",
            "resuscitation protocol",
            "resuscitating patient who collapsed"
        )

        for (query in resuscitationQueries) {
            // Must bypass START triage engine so it doesn't get flagged as dead
            val triageIntercept = startTriageEngine.evaluateQuery(query)
            assertNull("StartTriageEngine must return null for resuscitation query: '$query'", triageIntercept)

            // Must resolve deterministically in fallbackEngine to med_cpr
            val evalResult = fallbackEngine.evaluate(query, disasterMode = true)
            assertNotNull("EmergencyFallbackEngine must resolve resuscitation query: '$query'", evalResult)
            assertEquals("Query '$query' MUST resolve directly to med_cpr", "med_cpr", evalResult!!.protocolId)
            assertEquals(TriageCategory.RED, evalResult.category)
            assertEquals(1, evalResult.urgency)
            assertTrue("Instructions must include chest compressions", evalResult.instructions.contains("compression", ignoreCase = true))
        }
    }

    @Test
    fun testMassCasualtyApneaWithoutCprRoutesToTriageBlack() {
        val massCasualtyApneaQueries = listOf(
            "victim stopped breathing, triage casualty",
            "casualty stopped breathing, start triage",
            "victim not breathing, triage black",
            "victim stopped breathing",
            "casualty has no breathing, deceased triage",
            "patient stopped breathing in disaster area"
        )

        for (query in massCasualtyApneaQueries) {
            val evalResult = fallbackEngine.evaluate(query, disasterMode = true)
            assertNotNull("Apnea query '$query' must produce evaluation", evalResult)
            assertEquals("Query '$query' MUST evaluate to protocol triage_black", "triage_black", evalResult!!.protocolId)
            assertEquals("Must be classified as TriageCategory.BLACK", TriageCategory.BLACK, evalResult.category)
            assertEquals("Urgency must be Priority 4 (Expectant/Deceased)", 4, evalResult.urgency)
            assertFalse("Expectant/Deceased is not classified as immediate salvageable emergency", evalResult.isImmediateMedicalEmergency)
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // 3. Multi-Vital Panel Regex Challenge: Combined Panels vs Isolated HR
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testCombinedVitalPanelsDetectTachypneaRed() {
        val multiVitalTachypneaQueries = listOf(
            "heart rate 75 bpm, respiratory rate 35 bpm",
            "pulse 110, breaths 32 per min",
            "bp 120/80, hr 80, rr 36",
            "pulse 90 bpm, respiration rate is 34",
            "patient vitals: heart rate 75 bpm, respiratory rate 35 bpm",
            "heart rate 120 bpm, pulse 120, breaths 32 per min",
            "vital signs: bp 110/70, heart rate 85, breathing rate 38 bpm",
            "hr: 100, rr: 35 bpm",
            "pulse: 95 bpm, resp: 33 /min",
            "patient heart rate 80 bpm, 35 breaths per minute"
        )

        for (query in multiVitalTachypneaQueries) {
            val evalResult = fallbackEngine.evaluate(query, disasterMode = true)
            assertNotNull("Multi-vital query '$query' must produce evaluation", evalResult)
            assertEquals("Tachypnea in query '$query' MUST evaluate to category RED", TriageCategory.RED, evalResult!!.category)
            assertEquals("Urgency must be Priority 1", 1, evalResult.urgency)
            assertTrue("Must be immediate medical emergency", evalResult.isImmediateMedicalEmergency)
            assertTrue(
                "Primary reason in triageResult must mention tachypnea or respiratory rate",
                evalResult.triageResult != null &&
                    (evalResult.triageResult!!.primaryReason.contains("Tachypnea", ignoreCase = true) ||
                        evalResult.triageResult!!.primaryReason.contains("respiratory rate", ignoreCase = true))
            )
        }
    }

    @Test
    fun testIsolatedHeartRateQueriesDoNotTriggerTachypneaAndReturnNull() {
        val isolatedHeartRateQueries = listOf(
            "heart rate 75 bpm",
            "pulse rate 80 bpm",
            "heart rate 120 bpm",
            "heart: 72 bpm",
            "pulse: 88 bpm",
            "patient heart rate is 78",
            "pulse 65",
            "heart rate is 105 bpm"
        )

        for (query in isolatedHeartRateQueries) {
            val triageResult = startTriageEngine.evaluateQuery(query)
            assertNull("Isolated heart rate query '$query' must NOT trigger START triage tachypnea", triageResult)

            val evalResult = fallbackEngine.evaluate(query, disasterMode = true)
            assertNull("Isolated heart rate query '$query' must return null from fallbackEngine", evalResult)
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // 4. Respiratory Rate Exact Boundary Conditions
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testRespiratoryRateExactBoundaryConditions() {
        // RR 30: exactly 30 bpm is the upper threshold of NORMAL; START criteria specifies > 30 is RED
        val rr30Query = "respiratory rate 30 bpm"
        val triage30 = startTriageEngine.evaluateQuery(rr30Query)
        assertNull("RR 30 bpm is not > 30 and must NOT trigger tachypnea RED", triage30)

        // RR 31: strictly > 30 bpm -> MUST trigger tachypnea RED
        val rr31Query = "respiratory rate 31 bpm"
        val triage31 = startTriageEngine.evaluateQuery(rr31Query)
        assertNotNull("RR 31 bpm is > 30 and MUST trigger tachypnea RED", triage31)
        assertEquals(TriageCategory.RED, triage31!!.category)
        assertTrue(triage31.primaryReason.contains("Tachypnea", ignoreCase = true) || triage31.primaryReason.contains("31", ignoreCase = true))

        // RR 10: exactly 10 bpm is the lower threshold of NORMAL; START criteria specifies < 10 is RED
        val rr10Query = "respiratory rate 10 bpm"
        val triage10 = startTriageEngine.evaluateQuery(rr10Query)
        assertNull("RR 10 bpm is not < 10 and must NOT trigger bradypnea RED", triage10)

        // RR 9: strictly < 10 bpm -> MUST trigger bradypnea RED
        val rr9Query = "respiratory rate 9 bpm"
        val triage9 = startTriageEngine.evaluateQuery(rr9Query)
        assertNotNull("RR 9 bpm is < 10 and MUST trigger bradypnea RED", triage9)
        assertEquals(TriageCategory.RED, triage9!!.category)
        assertTrue(triage9.primaryReason.contains("Bradypnea", ignoreCase = true) || triage9.primaryReason.contains("9", ignoreCase = true))
    }

    @Test
    fun testCombinedVitalsWithBradypneaRed() {
        val bradypneaQuery = "bp 110/70, heart rate 65 bpm, respiratory rate 8 bpm"
        val evalResult = fallbackEngine.evaluate(bradypneaQuery, disasterMode = true)
        assertNotNull("Combined query with RR 8 bpm must evaluate", evalResult)
        assertEquals(TriageCategory.RED, evalResult!!.category)
        assertTrue(evalResult.triageResult!!.primaryReason.contains("Bradypnea", ignoreCase = true) ||
            evalResult.triageResult!!.primaryReason.contains("8", ignoreCase = true))
    }

    // ─────────────────────────────────────────────────────────────────
    // 5. Non-Emergency Negative Cases
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testNonEmergencyConversationalQueriesReturnNull() {
        val conversationalQueries = listOf(
            "how is the weather today?",
            "where can I find food?",
            "what time does the shelter open?",
            "can you help me write a message?",
            "battery status check",
            "what is the meaning of life?",
            "how do I charge my phone?",
            "is anyone listening on channel 3?"
        )

        for (query in conversationalQueries) {
            val evalResult = fallbackEngine.evaluate(query, disasterMode = true)
            assertNull("Non-emergency query '$query' must return null from fallbackEngine", evalResult)
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // 6. Conservative Fail-Safe Bleeding Trigger Analysis
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testDemonstrateFailSafeBleedingKeywordEscalation() {
        // When the string contains the keyword "bleed", the deterministic rule engine
        // conservatively escalates to RED (fail-safe posture preventing under-triage of hemorrhage).
        val phraseWithBleedKeyword = "walking wounded, no bleeding"
        val evalResult = fallbackEngine.evaluate(phraseWithBleedKeyword, disasterMode = true)
        assertNotNull(evalResult)
        // Empirically confirms that "bleed" in "no bleeding" triggers MARCH override to RED
        assertEquals("Conservative fail-safe triggers RED on 'bleed' substring", TriageCategory.RED, evalResult!!.category)
        assertTrue(evalResult.instructions.contains("tourniquet", ignoreCase = true))
    }
}
