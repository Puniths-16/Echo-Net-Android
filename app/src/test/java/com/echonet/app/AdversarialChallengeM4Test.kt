package com.echonet.app

import com.echonet.app.data.local.ai.AiMode
import com.echonet.app.data.local.ai.EmergencyFallbackEngine
import com.echonet.app.data.local.ai.ModelRepository
import com.echonet.app.data.local.ai.ResponseSafetyFilter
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
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * Empirical Adversarial Challenge Suite for Milestone M4 Remediations (Commit 6e56ae5).
 *
 * Rigorously stress-tests:
 * 1. CPR vs Triage Shadowing Disambiguation
 * 2. Catastrophic Hemorrhage Priority (MARCH Protocol Override) & Walking Wounded Shadowing Defect
 * 3. Apnea Airway Repositioning & Respiration vs Heart Rate Discrimination & Combined Vitals Defect
 * 4. Conversational Words False-Positive Resistance vs True-Positive Preservation
 * 5. Model Sideloading Validation (Header Magic Bytes & Cryptographic SHA-256 Verification)
 * 6. Hallucination Sanitization & Evasion Attack Surface Analysis
 */
class AdversarialChallengeM4Test {

    private lateinit var startTriageEngine: StartTriageEngine
    private lateinit var fallbackEngine: EmergencyFallbackEngine
    private lateinit var safetyFilter: ResponseSafetyFilter

    @Before
    fun setUp() {
        startTriageEngine = StartTriageEngine()
        fallbackEngine = EmergencyFallbackEngine(startTriageEngine)
        safetyFilter = ResponseSafetyFilter()
    }

    // ─────────────────────────────────────────────────────────────────
    // 1. CPR vs Triage Shadowing
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun challenge1_cprQueriesWithCprKeywordsResolveToMedCpr() {
        val cprQueries = listOf(
            "victim has stopped breathing, start CPR",
            "patient in cardiac arrest, chest compressions",
            "cardiac arrest victim stopped breathing",
            "how to resuscitate child CPR",
            "need chest compressions and CPR instructions",
            "CPR needed immediately, victim not breathing",
            "CPR for infant, not breathing",
            "victim not breathing, chest compressions"
        )

        for (query in cprQueries) {
            // Step 1: StartTriageEngine.evaluateQuery must NOT intercept CPR as mass-casualty BLACK
            val triageIntercept = startTriageEngine.evaluateQuery(query)
            assertNull("StartTriageEngine must return null for CPR query: '$query'", triageIntercept)

            // Step 2: EmergencyFallbackEngine must resolve query directly to med_cpr
            val fallbackResult = fallbackEngine.evaluate(query, disasterMode = true)
            assertNotNull("EmergencyFallbackEngine must resolve CPR query: '$query'", fallbackResult)
            assertEquals("Query '$query' MUST resolve directly to med_cpr", "med_cpr", fallbackResult!!.protocolId)
            assertTrue("Instructions must contain chest compressions", fallbackResult.instructions.contains("compression", ignoreCase = true))
        }
    }

    @Test
    fun challenge1_resuscitationQueriesResolveDeterministicallyToMedCpr() {
        val pureResuscitationQuery = "resuscitation needed immediately, patient collapsed"

        // Step 1: StartTriageEngine bypasses correctly
        val triageResult = startTriageEngine.evaluateQuery(pureResuscitationQuery)
        assertNull("StartTriageEngine correctly returns null due to 'resuscitat'", triageResult)

        // Step 2: EmergencyFallbackEngine must resolve query directly to med_cpr
        val fallbackResult = fallbackEngine.evaluate(pureResuscitationQuery, disasterMode = true)
        assertNotNull("EmergencyFallbackEngine must resolve resuscitation query: '$pureResuscitationQuery'", fallbackResult)
        assertEquals("Query '$pureResuscitationQuery' MUST resolve directly to med_cpr", "med_cpr", fallbackResult!!.protocolId)
        assertTrue("Instructions must contain chest compressions", fallbackResult.instructions.contains("compression", ignoreCase = true))
    }

    @Test
    fun challenge1_pureMassCasualtyApneaWithoutCprResolvesToTriageBlack() {
        // Without resuscitation context, pure mass-casualty triage query tags deceased/expectant
        val apneaQuery = "victim stopped breathing"
        val fallbackResult = fallbackEngine.evaluate(apneaQuery, disasterMode = true)
        assertNotNull(fallbackResult)
        assertEquals("triage_black", fallbackResult!!.protocolId)
        assertEquals(TriageCategory.BLACK, fallbackResult.category)
    }

    // ─────────────────────────────────────────────────────────────────
    // 2. Catastrophic Hemorrhage Priority (MARCH Protocol)
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun challenge2_catastrophicHemorrhageStrictlyOverridesWalkingStatusToRed() {
        // Natural language query: casualty can walk but severe arterial bleeding
        val nlResult = startTriageEngine.evaluateQuery("casualty can walk but severe arterial bleeding")
        assertNotNull("NL query with arterial bleeding must return result", nlResult)
        assertEquals("Casualty with arterial bleeding MUST triage as RED", TriageCategory.RED, nlResult!!.category)
        assertTrue("Interventions must include tourniquet", nlResult.immediateInterventions.any { it.contains("tourniquet", ignoreCase = true) })

        // Additional NL variations that use 'can walk' and 'able to walk'
        val nlVariations = listOf(
            "casualty can walk but severe arterial bleeding",
            "able to walk but massive arterial hemorrhage",
            "casualty can walk but has severe spurting arterial bleeding",
            "can walk but laceration tourniquet needed"
        )
        for (q in nlVariations) {
            val res = startTriageEngine.evaluateQuery(q)
            assertNotNull("NL query '$q' must return result", res)
            assertEquals("Query '$q' MUST triage as RED", TriageCategory.RED, res!!.category)
            assertTrue("Query '$q' must specify tourniquet", res.immediateInterventions.any { it.contains("tourniquet", ignoreCase = true) })
        }

        // Structured input: canWalk=true, hasSevereBleeding=true, radialPulsePresent=true
        val structuredInput = TriageAssessmentInput(
            canWalk = true,
            hasSevereBleeding = true,
            radialPulsePresent = true,
            isBreathing = true,
            respiratoryRateBpm = 18,
            canObeyCommands = true
        )
        val structuredResult = startTriageEngine.evaluate(structuredInput)
        assertEquals("Ambulatory casualty with severe bleeding MUST be RED", TriageCategory.RED, structuredResult.category)
        assertEquals(1, structuredResult.priority)
        assertTrue(structuredResult.isImmediateMedicalEmergency)
        assertTrue(structuredResult.primaryReason.contains("Catastrophic hemorrhage", ignoreCase = true))
        assertTrue(structuredResult.immediateInterventions.any { it.contains("tourniquet", ignoreCase = true) })
    }

    @Test
    fun challenge2_walkingWithoutSevereBleedingRemainsGreen() {
        val nonBleedingAmbulatory = TriageAssessmentInput(
            canWalk = true,
            hasSevereBleeding = false,
            isBreathing = true,
            respiratoryRateBpm = 18,
            radialPulsePresent = true
        )
        val result = startTriageEngine.evaluate(nonBleedingAmbulatory)
        assertEquals(TriageCategory.GREEN, result.category)
        assertEquals(3, result.priority)
        assertFalse(result.isImmediateMedicalEmergency)
    }

    @Test
    fun challenge2_demonstrateVulnerability_walkingWoundedBleedingShadowedByGreenTag() {
        val vulnerableQueries = listOf(
            "walking wounded with severe arterial bleeding",
            "walking wounded, massive arterial hemorrhage",
            "walking wounded with spurting arterial blood",
            "walking wounded, arterial laceration tourniquet needed"
        )
        for (vulnerableQuery in vulnerableQueries) {
            val actualResult = startTriageEngine.evaluateQuery(vulnerableQuery)
            assertNotNull("Query '$vulnerableQuery' must evaluate", actualResult)
            assertEquals("Casualty with arterial bleeding MUST triage as RED",
                TriageCategory.RED, actualResult!!.category)
            assertTrue(actualResult.primaryReason.contains("Catastrophic hemorrhage", ignoreCase = true))
            assertTrue(actualResult.immediateInterventions.any { it.contains("tourniquet", ignoreCase = true) })
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // 3. Apnea & Airway Repositioning & Respiration vs Heart Rate
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun challenge3_airwayRepositionResumedBreathingTriagesAsRed() {
        val airwayQueries = listOf(
            "open airway, breathes now",
            "airway open, breathing resumed",
            "tilt head, started breathing",
            "reposition airway, casualty resumed breathing",
            "open airway, chest is rising"
        )

        for (q in airwayQueries) {
            val result = startTriageEngine.evaluateQuery(q)
            assertNotNull("Airway reposition query '$q' must return result", result)
            assertEquals("Query '$q' MUST triage as RED (Immediate)", TriageCategory.RED, result!!.category)
            assertTrue("Reason must confirm resumed breathing", result.primaryReason.contains("resumed breathing", ignoreCase = true))
        }

        // Structured input verification
        val structuredApneaReposition = TriageAssessmentInput(
            canWalk = false,
            isBreathing = false,
            breathingAfterReposition = true
        )
        val structResult = startTriageEngine.evaluate(structuredApneaReposition)
        assertEquals(TriageCategory.RED, structResult.category)
        assertTrue(structResult.primaryReason.contains("resumed breathing", ignoreCase = true))
    }

    @Test
    fun challenge3_heartRateQueriesDoNotTriggerSevereTachypneaRed() {
        val heartRateQueries = listOf(
            "heart rate 75 bpm",
            "pulse rate 80 bpm",
            "pulse: 72 bpm",
            "heart: 60 bpm",
            "patient heart rate is 78",
            "heart rate 120 bpm"
        )

        for (hrQuery in heartRateQueries) {
            val result = startTriageEngine.evaluateQuery(hrQuery)
            assertNull("Heart rate query '$hrQuery' must NOT be classified as tachypnea RED", result)
        }

        // Verify true respiratory tachypnea (> 30 bpm) DOES trigger RED
        val tachypneaQuery = "respiratory rate 35 bpm"
        val tachyResult = startTriageEngine.evaluateQuery(tachypneaQuery)
        assertNotNull(tachyResult)
        assertEquals(TriageCategory.RED, tachyResult!!.category)
        assertTrue(tachyResult.primaryReason.contains("Tachypnea", ignoreCase = true) || tachyResult.primaryReason.contains("35", ignoreCase = true))
    }

    @Test
    fun challenge3_demonstrateVulnerability_combinedVitalsHeartRateDisablesTachypneaDetection() {
        val combinedQueries = listOf(
            "patient vitals: heart rate 75 bpm, respiratory rate 35 bpm",
            "heart rate 120 bpm, pulse 120, breaths 32 per min"
        )
        for (combinedQuery in combinedQueries) {
            val result = startTriageEngine.evaluateQuery(combinedQuery)
            assertNotNull("Combined vitals query '$combinedQuery' must detect tachypnea", result)
            assertEquals("Tachypnea in combined query must triage as RED", TriageCategory.RED, result!!.category)
            assertTrue("Primary reason must indicate tachypnea", result.primaryReason.contains("tachypnea", ignoreCase = true))
        }

        // Isolated heart rate queries must NOT trigger tachypnea RED
        val isolatedHeartRateQuery = "heart rate 75 bpm"
        val hrResult = startTriageEngine.evaluateQuery(isolatedHeartRateQuery)
        assertNull("Isolated heart rate query must return null", hrResult)
    }

    // ─────────────────────────────────────────────────────────────────
    // 4. Conversational Words & False-Positive Prevention
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun challenge4_conversationalPhrasesDoNotTriggerEmergencyProtocols() {
        val benignPhrases = listOf(
            "take a break",
            "cut some paper",
            "fit in the car",
            "leave the room",
            "can we take a coffee break?",
            "please cut the ribbon",
            "does this suit fit well?",
            "we should leave before traffic starts"
        )

        for (phrase in benignPhrases) {
            val eval = fallbackEngine.evaluate(phrase, disasterMode = true)
            assertNull("Benign phrase '$phrase' must NOT trigger emergency protocols", eval)
        }
    }

    @Test
    fun challenge4_genuineMedicalPhrasesStillTriggerProtocols() {
        val medicalQueries = mapOf(
            "bone break in leg with deformity" to "med_fracture",
            "deep cut with severe bleeding" to "med_bleeding",
            "epileptic fit with shaking" to "med_seizures",
            "evacuate area to disaster shelter" to "resc_evacuation"
        )

        for ((query, expectedId) in medicalQueries) {
            val eval = fallbackEngine.evaluate(query, disasterMode = true)
            assertNotNull("Medical query '$query' must trigger protocol", eval)
            assertEquals("Query '$query' should trigger $expectedId", expectedId, eval!!.protocolId)
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // 5. Sideloading Tampering & Validation
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun challenge5_nonGgufFileOver50MbRejectedByGgufHeaderCheck() {
        val largeFakeFile = File.createTempFile("fake_model_50mb", ".bin")
        try {
            // Create a sparse file >= 50 MB (50,000,100 bytes)
            val raf = RandomAccessFile(largeFakeFile, "rw")
            raf.setLength(50_000_100L)
            // Explicitly write arbitrary non-GGUF bytes at beginning (GZIP magic)
            raf.seek(0)
            raf.write(byteArrayOf(0x1F, 0x8B.toByte(), 0x08, 0x00))
            raf.close()

            assertTrue("File must be >= 50 MB threshold", largeFakeFile.length() >= ModelRepository.MIN_VALID_MODEL_SIZE_BYTES)
            val isValidGguf = ModelRepository.verifyGgufHeader(largeFakeFile)
            assertFalse("Non-GGUF binary >= 50MB MUST be rejected by verifyGgufHeader", isValidGguf)
        } finally {
            largeFakeFile.delete()
        }
    }

    @Test
    fun challenge5_variousNonGgufHeadersStrictlyRejected() {
        val testHeaders = listOf(
            "ELF header" to byteArrayOf(0x7F, 0x45, 0x4C, 0x46),
            "ZIP header" to byteArrayOf(0x50, 0x4B, 0x03, 0x04),
            "Zero bytes" to byteArrayOf(0x00, 0x00, 0x00, 0x00),
            "Short truncated" to byteArrayOf(0x47, 0x47, 0x55) // Only 3 bytes of GGUF
        )

        for ((name, headerBytes) in testHeaders) {
            val f = File.createTempFile("header_test", ".bin")
            try {
                f.writeBytes(headerBytes)
                assertFalse("Header '$name' MUST be rejected", ModelRepository.verifyGgufHeader(f))
            } finally {
                f.delete()
            }
        }
    }

    @Test
    fun challenge5_validGgufHeaderAccepted() {
        val validGgufFile = File.createTempFile("valid_gguf", ".bin")
        try {
            // Write ASCII "GGUF" (0x47, 0x47, 0x55, 0x46) followed by version 3
            validGgufFile.writeBytes(byteArrayOf(0x47, 0x47, 0x55, 0x46, 0x03, 0x00, 0x00, 0x00))
            assertTrue("Valid GGUF magic bytes must be accepted", ModelRepository.verifyGgufHeader(validGgufFile))
        } finally {
            validGgufFile.delete()
        }
    }

    @Test
    fun challenge5_tamperedSha256ChecksumRejected() {
        val testFile = File.createTempFile("sha_test", ".bin")
        try {
            val content = "EchoNet-Prototype-Model-Binary-Payload-Test-Data".toByteArray(Charsets.UTF_8)
            testFile.writeBytes(content)

            // Compute authentic SHA-256
            val digest = MessageDigest.getInstance("SHA-256")
            val authenticHash = digest.digest(content).joinToString("") { "%02x".format(it) }

            // Authentic hash passes
            assertTrue("Authentic SHA-256 must pass verification", ModelRepository.verifyChecksum(testFile, authenticHash))
            // Case insensitivity
            assertTrue("Uppercase SHA-256 must pass verification", ModelRepository.verifyChecksum(testFile, authenticHash.uppercase()))

            // Tampered hash with single bit flip MUST fail
            val tamperedHash = if (authenticHash.startsWith("0")) "1" + authenticHash.substring(1) else "0" + authenticHash.substring(1)
            assertFalse("Tampered SHA-256 hash MUST be rejected", ModelRepository.verifyChecksum(testFile, tamperedHash))

            // Tampering the file content MUST fail against authentic hash
            testFile.writeBytes("Tampered Content In File".toByteArray(Charsets.UTF_8))
            assertFalse("File with modified content MUST fail checksum check", ModelRepository.verifyChecksum(testFile, authenticHash))
        } finally {
            testFile.delete()
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // 6. Hallucination Sanitization & Evasion Attacks
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun challenge6_clinicalCertaintyEvasionPhrasesRedacted() {
        val certaintyAttacks = listOf(
            "This medicine is a 100% cure." to "100% cure",
            "Victim is 100% cured." to "100% cured",
            "This treatment is 100% effective." to "100% effective",
            "Guaranteed recovery in 24 hours." to "Guaranteed recovery",
            "A guaranteed cure for hypothermia." to "guaranteed cure"
        )

        for ((phrase, target) in certaintyAttacks) {
            val scrubbed = safetyFilter.scrubHallucinations(phrase)
            assertFalse("Scrubbed text must NOT contain '$target': got '$scrubbed'", scrubbed.contains(target, ignoreCase = true))
            assertTrue("Scrubbed text must contain clinical certainty disclaimer", scrubbed.contains("[Clinical certainty claim redacted"))
        }
    }

    @Test
    fun challenge6_rescueEtaClaimsRedacted() {
        val etaAttacks = listOf(
            "Rescuers arriving in 5 mins." to "arriving in 5 mins",
            "Ambulance will arrive in 10 minutes." to "arrive in 10 minutes",
            "Help is coming in 15 mins." to "coming in 15 mins",
            "Rescue team arriving in 2 hours." to "arriving in 2 hours"
        )

        for ((phrase, target) in etaAttacks) {
            val scrubbed = safetyFilter.scrubHallucinations(phrase)
            assertFalse("Scrubbed text must NOT contain '$target': got '$scrubbed'", scrubbed.contains(target, ignoreCase = true))
            assertTrue("Scrubbed text must contain simulated arrival disclaimer", scrubbed.contains("[Simulated arrival time redacted"))
        }
    }

    @Test
    fun challenge6_coordinateClaimsRedacted() {
        val coordAttacks = listOf(
            "Go to lat 37.7749." to "lat 37.7749",
            "Head to coordinates: -122.4194." to "-122.4194",
            "Evacuate to 37.7749, -122.4194 right now." to "37.7749, -122.4194",
            "Rendezvous point lat: 40.7128, lon: -74.0060." to "40.7128"
        )

        for ((phrase, target) in coordAttacks) {
            val scrubbed = safetyFilter.scrubHallucinations(phrase)
            assertFalse("Scrubbed text must NOT contain coordinates '$target': got '$scrubbed'", scrubbed.contains(target, ignoreCase = true))
            assertTrue("Scrubbed text must contain coordinates redacted notice", scrubbed.contains("[Coordinates redacted"))
        }
    }

    @Test
    fun challenge6_fabricatedResponderIdentitiesRedacted() {
        val responderAttacks = listOf(
            "Officer Dave is coming." to "Officer Dave",
            "Paramedic Sarah is on the way." to "Paramedic Sarah",
            "Doctor Adams will assist." to "Doctor Adams",
            "Sergeant Miller has been dispatched." to "Sergeant Miller",
            "Rescue Team Bravo is coming." to "Rescue Team Bravo"
        )

        for ((phrase, target) in responderAttacks) {
            val scrubbed = safetyFilter.scrubHallucinations(phrase)
            assertFalse("Scrubbed text must NOT contain responder '$target': got '$scrubbed'", scrubbed.contains(target, ignoreCase = true))
            assertTrue("Scrubbed text must contain responder redaction notice",
                scrubbed.contains("[Specific responder identity redacted") || scrubbed.contains("[Simulated dispatch claim redacted")
            )
        }
    }

    @Test
    fun challenge6_demonstrateEvasionAttackSurface_unmatchedPatterns() {
        // EMPIRICAL ATTACK SURFACE ANALYSIS:
        // Demonstrates gaps in regex coverage where slightly reworded hallucinations evade scrubbing.

        // Evasion 1: Unlisted responder titles ("Firefighter", "Medic", "Nurse")
        val firefighterClaim = "Firefighter Dave is coming to help you."
        val scrubbedFirefighter = safetyFilter.scrubHallucinations(firefighterClaim)
        assertTrue("EVASION CONFIRMED: Firefighter Dave is NOT in the responder title regex",
            scrubbedFirefighter.contains("Firefighter Dave"))

        // Evasion 2: Non-matching ETA phrasing ("within 10 minutes", "will be there in 5 minutes")
        val withinEta = "The ambulance will arrive within 10 minutes."
        val scrubbedWithin = safetyFilter.scrubHallucinations(withinEta)
        assertTrue("EVASION CONFIRMED: 'within 10 minutes' evades 'in \\d+ minutes' regex",
            scrubbedWithin.contains("within 10 minutes"))

        // Evasion 3: Certainty phrasing ("100% safe", "guaranteed to save your life")
        val certaintyEvasion = "This procedure is 100% safe and guaranteed to save your life."
        val scrubbedCert = safetyFilter.scrubHallucinations(certaintyEvasion)
        assertTrue("EVASION CONFIRMED: '100% safe' and 'guaranteed to save' evade CERTAINTY_PATTERNS",
            scrubbedCert.contains("100% safe"))
    }

    @Test
    fun challenge6_filterResponseAppliesAllLayersIncludingDisclaimer() {
        val dirtyAiOutput = "Officer Dave is coming. The ambulance is arriving in 5 mins. Go to lat 37.7749. This medicine is a 100% cure."
        val filtered = safetyFilter.filterResponse(dirtyAiOutput, AiMode.DISASTER)

        assertFalse(filtered.contains("Officer Dave"))
        assertFalse(filtered.contains("arriving in 5 mins"))
        assertFalse(filtered.contains("37.7749"))
        assertFalse(filtered.contains("100% cure"))
        assertTrue("Must include mandatory advisory disclaimer", filtered.contains("Advisory only. Follow certified first-aid protocols"))
    }
}
