package com.echonet.app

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

class StartTriageEngineTest {

    private lateinit var triageEngine: StartTriageEngine

    @Before
    fun setUp() {
        triageEngine = StartTriageEngine()
    }

    // ─────────────────────────────────────────────────────────────────
    // 1. Ambulatory (Walking Wounded -> GREEN)
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testAmbulatoryVictimClassifiedAsGreen() {
        val input = TriageAssessmentInput(
            canWalk = true,
            isBreathing = true,
            respiratoryRateBpm = 20,
            radialPulsePresent = true,
            capillaryRefillSeconds = 1.0f,
            canObeyCommands = true
        )

        val result = triageEngine.evaluate(input)

        assertEquals(TriageCategory.GREEN, result.category)
        assertEquals(3, result.priority)
        assertFalse(result.isImmediateMedicalEmergency)
        assertTrue(result.primaryReason.contains("Walking Wounded", ignoreCase = true))
        assertTrue(result.immediateInterventions.any { it.contains("casualty collection", ignoreCase = true) })
    }

    // ─────────────────────────────────────────────────────────────────
    // 2. Respiration (R): Apnea, Airway Repositioning, Respiratory Rate
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testApneaWithoutRepositioningClassifiedAsBlack() {
        val input = TriageAssessmentInput(
            canWalk = false,
            isBreathing = false,
            breathingAfterReposition = false
        )

        val result = triageEngine.evaluate(input)

        assertEquals(TriageCategory.BLACK, result.category)
        assertEquals(4, result.priority)
        assertFalse(result.isImmediateMedicalEmergency)
        assertTrue(result.primaryReason.contains("Apnea", ignoreCase = true))
        assertTrue(result.immediateInterventions.any { it.contains("Expectant", ignoreCase = true) })
    }

    @Test
    fun testApneaResumesBreathingAfterAirwayOpenClassifiedAsRed() {
        val input = TriageAssessmentInput(
            canWalk = false,
            isBreathing = false,
            breathingAfterReposition = true
        )

        val result = triageEngine.evaluate(input)

        assertEquals(TriageCategory.RED, result.category)
        assertEquals(1, result.priority)
        assertTrue(result.isImmediateMedicalEmergency)
        assertTrue(result.primaryReason.contains("resumed breathing", ignoreCase = true))
        assertTrue(result.immediateInterventions.any { it.contains("airway", ignoreCase = true) })
    }

    @Test
    fun testSevereTachypneaAbove30BpmClassifiedAsRed() {
        val input = TriageAssessmentInput(
            canWalk = false,
            isBreathing = true,
            respiratoryRateBpm = 36,
            radialPulsePresent = true,
            capillaryRefillSeconds = 1.5f,
            canObeyCommands = true
        )

        val result = triageEngine.evaluate(input)

        assertEquals(TriageCategory.RED, result.category)
        assertEquals(1, result.priority)
        assertTrue(result.isImmediateMedicalEmergency)
        assertTrue(result.primaryReason.contains("Tachypnea", ignoreCase = true))
        assertTrue(result.primaryReason.contains("36 bpm"))
    }

    @Test
    fun testSevereBradypneaBelow10BpmClassifiedAsRed() {
        val input = TriageAssessmentInput(
            canWalk = false,
            isBreathing = true,
            respiratoryRateBpm = 6,
            radialPulsePresent = true,
            capillaryRefillSeconds = 1.5f,
            canObeyCommands = true
        )

        val result = triageEngine.evaluate(input)

        assertEquals(TriageCategory.RED, result.category)
        assertEquals(1, result.priority)
        assertTrue(result.isImmediateMedicalEmergency)
        assertTrue(result.primaryReason.contains("Bradypnea", ignoreCase = true))
        assertTrue(result.primaryReason.contains("6 bpm"))
    }

    // ─────────────────────────────────────────────────────────────────
    // 3. Perfusion (P): Radial Pulse & Capillary Refill Time
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testPerfusionFailureDueToAbsentRadialPulseClassifiedAsRed() {
        val input = TriageAssessmentInput(
            canWalk = false,
            isBreathing = true,
            respiratoryRateBpm = 20, // Normal rate
            radialPulsePresent = false,
            capillaryRefillSeconds = 1.5f,
            canObeyCommands = true
        )

        val result = triageEngine.evaluate(input)

        assertEquals(TriageCategory.RED, result.category)
        assertEquals(1, result.priority)
        assertTrue(result.isImmediateMedicalEmergency)
        assertTrue(result.primaryReason.contains("radial pulse absent", ignoreCase = true))
        assertTrue(result.immediateInterventions.any { it.contains("shock", ignoreCase = true) })
    }

    @Test
    fun testPerfusionFailureDueToDelayedCapillaryRefillClassifiedAsRed() {
        val input = TriageAssessmentInput(
            canWalk = false,
            isBreathing = true,
            respiratoryRateBpm = 18, // Normal rate
            radialPulsePresent = true,
            capillaryRefillSeconds = 3.5f, // Delayed > 2.0s
            canObeyCommands = true
        )

        val result = triageEngine.evaluate(input)

        assertEquals(TriageCategory.RED, result.category)
        assertEquals(1, result.priority)
        assertTrue(result.isImmediateMedicalEmergency)
        assertTrue(result.primaryReason.contains("capillary refill delayed", ignoreCase = true))
        assertTrue(result.primaryReason.contains("3.5s"))
    }

    // ─────────────────────────────────────────────────────────────────
    // 4. Mental Status (M): Obeying Simple Commands
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testAlteredMentalStatusClassifiedAsRed() {
        val input = TriageAssessmentInput(
            canWalk = false,
            isBreathing = true,
            respiratoryRateBpm = 18, // Normal
            radialPulsePresent = true, // Normal
            capillaryRefillSeconds = 1.5f, // Normal
            canObeyCommands = false // Unresponsive to commands
        )

        val result = triageEngine.evaluate(input)

        assertEquals(TriageCategory.RED, result.category)
        assertEquals(1, result.priority)
        assertTrue(result.isImmediateMedicalEmergency)
        assertTrue(result.primaryReason.contains("Altered mental status", ignoreCase = true))
    }

    @Test
    fun testPassedAllRpmCriteriaClassifiedAsYellow() {
        val input = TriageAssessmentInput(
            canWalk = false, // Non-ambulatory
            isBreathing = true, // Breathing normal
            respiratoryRateBpm = 22, // 10-30 bpm
            radialPulsePresent = true, // Pulse palpable
            capillaryRefillSeconds = 1.2f, // CRT <= 2s
            canObeyCommands = true // Can follow commands
        )

        val result = triageEngine.evaluate(input)

        assertEquals(TriageCategory.YELLOW, result.category)
        assertEquals(2, result.priority)
        assertFalse(result.isImmediateMedicalEmergency)
        assertTrue(result.primaryReason.contains("normal respiration", ignoreCase = true))
        assertTrue(result.immediateInterventions.any { it.contains("splint", ignoreCase = true) })
    }

    // ─────────────────────────────────────────────────────────────────
    // 5. Catastrophic Hemorrhage Override
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testSevereHemorrhageWithPerfusionFailureOverridesToRedWithTourniquet() {
        val input = TriageAssessmentInput(
            canWalk = false,
            isBreathing = true,
            respiratoryRateBpm = 24,
            radialPulsePresent = false,
            hasSevereBleeding = true
        )

        val result = triageEngine.evaluate(input)

        assertEquals(TriageCategory.RED, result.category)
        assertEquals(1, result.priority)
        assertTrue(result.isImmediateMedicalEmergency)
        assertTrue(result.primaryReason.contains("Catastrophic hemorrhage", ignoreCase = true))
        assertTrue(result.immediateInterventions.any { it.contains("tourniquet", ignoreCase = true) })
    }

    // ─────────────────────────────────────────────────────────────────
    // 6. Natural Language Query Evaluation
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testQueryEvaluationMatchesTriageTags() {
        val redResult = triageEngine.evaluateQuery("Please perform triage red on victim")
        assertNotNull(redResult)
        assertEquals(TriageCategory.RED, redResult!!.category)

        val yellowResult = triageEngine.evaluateQuery("Patient is triage yellow")
        assertNotNull(yellowResult)
        assertEquals(TriageCategory.YELLOW, yellowResult!!.category)

        val greenResult = triageEngine.evaluateQuery("walking wounded triage green")
        assertNotNull(greenResult)
        assertEquals(TriageCategory.GREEN, greenResult!!.category)

        val blackResult = triageEngine.evaluateQuery("expectant casualty triage black")
        assertNotNull(blackResult)
        assertEquals(TriageCategory.BLACK, blackResult!!.category)
    }

    @Test
    fun testQueryEvaluationMatchesClinicalSymptoms() {
        val apneaQuery = triageEngine.evaluateQuery("Victim is not breathing")
        assertNotNull(apneaQuery)
        assertEquals(TriageCategory.BLACK, apneaQuery!!.category)

        val tachypneaQuery = triageEngine.evaluateQuery("Casualty breathing very fast gasping for air")
        assertNotNull(tachypneaQuery)
        assertEquals(TriageCategory.RED, tachypneaQuery!!.category)

        val pulseQuery = triageEngine.evaluateQuery("Can't find radial pulse on patient")
        assertNotNull(pulseQuery)
        assertEquals(TriageCategory.RED, pulseQuery!!.category)

        val crtQuery = triageEngine.evaluateQuery("Capillary refill is delayed 4 seconds")
        assertNotNull(crtQuery)
        assertEquals(TriageCategory.RED, crtQuery!!.category)

        val mentalQuery = triageEngine.evaluateQuery("Patient is unresponsive and cannot follow command")
        assertNotNull(mentalQuery)
        assertEquals(TriageCategory.RED, mentalQuery!!.category)

        val walkQuery = triageEngine.evaluateQuery("Patient can walk but has minor scrapes")
        assertNotNull(walkQuery)
        assertEquals(TriageCategory.GREEN, walkQuery!!.category)

        val generalQuery = triageEngine.evaluateQuery("Tell me a story about mountains")
        assertNull(generalQuery)
    }

    // ─────────────────────────────────────────────────────────────────
    // 7. Determinism Guarantee
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testDeterministicExecutionReproducibility() {
        val input = TriageAssessmentInput(
            canWalk = false,
            isBreathing = true,
            respiratoryRateBpm = 20,
            radialPulsePresent = true,
            capillaryRefillSeconds = 1.0f,
            canObeyCommands = true
        )

        val baseline = triageEngine.evaluate(input)

        // 100 consecutive runs must produce identical results with 0 drift
        for (i in 1..100) {
            val runResult = triageEngine.evaluate(input)
            assertEquals(baseline.category, runResult.category)
            assertEquals(baseline.priority, runResult.priority)
            assertEquals(baseline.primaryReason, runResult.primaryReason)
            assertEquals(baseline.immediateInterventions, runResult.immediateInterventions)
            assertEquals(baseline.followUpInstructions, runResult.followUpInstructions)
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // 8. Remediation Tests: MARCH Overrides, CPR Bypassing & Airway Repositioning
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testCatastrophicHemorrhageOverridesAmbulatoryWalkingCheck() {
        // MARCH protocol: Severe bleeding MUST override ambulatory check to RED
        val input = TriageAssessmentInput(
            canWalk = true,
            isBreathing = true,
            respiratoryRateBpm = 20,
            radialPulsePresent = true,
            hasSevereBleeding = true
        )

        val result = triageEngine.evaluate(input)

        assertEquals(TriageCategory.RED, result.category)
        assertEquals(1, result.priority)
        assertTrue(result.isImmediateMedicalEmergency)
        assertTrue(result.primaryReason.contains("Catastrophic hemorrhage", ignoreCase = true))
        assertTrue(result.immediateInterventions.any { it.contains("tourniquet", ignoreCase = true) })
    }

    @Test
    fun testCprQueriesBypassStartTriageReturnsNull() {
        // CPR queries must NOT be intercepted as mass-casualty apnea (BLACK);
        // evaluateQuery must return null so EmergencyFallbackEngine directs to med_cpr
        assertNull(triageEngine.evaluateQuery("victim has stopped breathing, start CPR"))
        assertNull(triageEngine.evaluateQuery("need chest compressions and CPR instructions"))
        assertNull(triageEngine.evaluateQuery("cardiac arrest victim stopped breathing"))
        assertNull(triageEngine.evaluateQuery("how to resuscitate child CPR"))
        assertNull(triageEngine.evaluateQuery("resuscitation needed immediately, patient collapsed"))
        assertNull(triageEngine.evaluateQuery("how to do resuscitation"))
        assertNull(triageEngine.evaluateQuery("how to resuscitate casualty"))
    }

    @Test
    fun testAirwayRepositionResumedBreathingReturnsRed() {
        val result1 = triageEngine.evaluateQuery("open airway, breathes now")
        assertNotNull(result1)
        assertEquals(TriageCategory.RED, result1!!.category)

        val result2 = triageEngine.evaluateQuery("airway open, breathing resumed")
        assertNotNull(result2)
        assertEquals(TriageCategory.RED, result2!!.category)
    }

    @Test
    fun testHeartRateQueriesDoNotTriggerTachypneaRed() {
        // "heart rate 75 bpm" must NOT collide with respiratory rate > 30 bpm
        val queryResult = triageEngine.evaluateQuery("heart rate 75 bpm")
        assertNull(queryResult)
    }

    @Test
    fun testWalkingWoundedWithBleedingKeywordReturnsRed() {
        val result = triageEngine.evaluateQuery("casualty can walk but has severe spurting arterial bleeding")
        assertNotNull(result)
        assertEquals(TriageCategory.RED, result!!.category)
        assertTrue(result.immediateInterventions.any { it.contains("tourniquet", ignoreCase = true) })

        val walkingWoundedBleeding = triageEngine.evaluateQuery("walking wounded with severe arterial bleeding")
        assertNotNull(walkingWoundedBleeding)
        assertEquals(TriageCategory.RED, walkingWoundedBleeding!!.category)
        assertTrue(walkingWoundedBleeding.immediateInterventions.any { it.contains("tourniquet", ignoreCase = true) })

        val walkingWoundedNoBleed = triageEngine.evaluateQuery("walking wounded casualty")
        assertNotNull(walkingWoundedNoBleed)
        assertEquals(TriageCategory.GREEN, walkingWoundedNoBleed!!.category)
    }

    @Test
    fun testCombinedVitalsDetectsTachypneaRedWhileIgnoringHeartRate() {
        val combined1 = triageEngine.evaluateQuery("patient vitals: heart rate 75 bpm, respiratory rate 35 bpm")
        assertNotNull(combined1)
        assertEquals(TriageCategory.RED, combined1!!.category)
        assertTrue(combined1.primaryReason.contains("tachypnea", ignoreCase = true))

        val combined2 = triageEngine.evaluateQuery("heart rate 120 bpm, pulse 120, breaths 32 per min")
        assertNotNull(combined2)
        assertEquals(TriageCategory.RED, combined2!!.category)
        assertTrue(combined2.primaryReason.contains("tachypnea", ignoreCase = true))

        val isolatedHr = triageEngine.evaluateQuery("heart rate 75 bpm")
        assertNull(isolatedHr)
    }
}
