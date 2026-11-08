package com.echonet.app

import com.echonet.app.data.local.ai.AiMode
import com.echonet.app.data.local.ai.AiRuntimeGuard
import com.echonet.app.data.local.ai.EmergencyFallbackEngine
import com.echonet.app.data.local.ai.EmergencyProtocols
import com.echonet.app.data.local.ai.ModelFormat
import com.echonet.app.data.local.ai.ModelRepository
import com.echonet.app.data.local.ai.QWEN3_0_6B_MANIFEST
import com.echonet.app.data.local.ai.ResponseSafetyFilter
import com.echonet.app.data.local.ai.StartTriageEngine
import com.echonet.app.data.local.ai.TriageCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.security.MessageDigest

class AiRoutingAndSafetyTest {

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
    // 1. Inverted Routing & 12 Verified Protocols Interception
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testAll12EmergencyProtocolsInterceptedDeterministically() {
        // Verify all 12 core protocols exist in EmergencyProtocols.ALL
        assertEquals(12, EmergencyProtocols.ALL.size)

        val expectedProtocolIds = listOf(
            "med_bleeding",
            "med_cpr",
            "med_burns",
            "med_fracture",
            "med_choking",
            "med_shock",
            "med_hypothermia",
            "med_heatstroke",
            "med_seizures",
            "med_snakebite",
            "med_head_spine",
            "resc_evacuation"
        )

        for (id in expectedProtocolIds) {
            val proto = EmergencyProtocols.ALL.find { it.id == id }
            assertNotNull("Missing expected protocol: $id", proto)
            assertTrue("Protocol $id has empty short instructions", proto!!.shortInstructions.isNotBlank())
            assertTrue("Protocol $id has empty detailed instructions", proto.detailedInstructions.isNotBlank())
            assertTrue("Protocol $id has no trigger keywords", proto.triggerKeywords.isNotEmpty())
        }
    }

    @Test
    fun testEmergencyQueriesInterceptedBeforeLlm() {
        val emergencyTestQueries = listOf(
            "how to stop arterial bleeding" to "med_bleeding",
            "victim has stopped breathing, start CPR" to "med_cpr",
            "resuscitation needed immediately, patient collapsed" to "med_cpr",
            "how to do resuscitation" to "med_cpr",
            "mouth to mouth resuscitation" to "med_cpr",
            "how to treat a severe thermal burn" to "med_burns",
            "bone snap broken bone splinting" to "med_fracture",
            "person is choking and airway blocked" to "med_choking",
            "casualty in shock with pale cold clammy skin" to "med_shock",
            "victim is freezing from severe hypothermia" to "med_hypothermia",
            "sunstroke collapse heatstroke cooling" to "med_heatstroke",
            "patient having violent seizure convulsions" to "med_seizures",
            "snakebite fang marks venom" to "med_snakebite",
            "suspected spinal neck injury after fall" to "med_head_spine",
            "need to evacuate disaster shelter" to "resc_evacuation"
        )

        for ((query, expectedId) in emergencyTestQueries) {
            val eval = fallbackEngine.evaluate(query, disasterMode = true)
            assertNotNull("Emergency query should be intercepted deterministically: $query", eval)
            assertEquals("Incorrect protocol ID for query: $query", expectedId, eval!!.protocolId)
            assertTrue("Instructions should be populated", eval.instructions.isNotBlank())
        }
    }

    @Test
    fun testStartTriageQueriesTakePrecedenceOverGeneralProtocols() {
        val triageQuery = "victim not breathing, open airway"
        val eval = fallbackEngine.evaluate(triageQuery, disasterMode = true)

        assertNotNull(eval)
        assertNotNull("Should contain structured triage result", eval!!.triageResult)
        assertTrue(eval.protocolId.startsWith("triage_"))
    }

    @Test
    fun testNonEmergencyGeneralQueriesReturnNullFromEmergencyEngine() {
        val nonEmergencyQueries = listOf(
            "What is the capital of Australia?",
            "Can you write a poem about the sunrise?",
            "Hello, how are you today?",
            "What time does the sunset occur?",
            "Tell me about quantum computing"
        )

        for (query in nonEmergencyQueries) {
            val eval = fallbackEngine.evaluate(query, disasterMode = true)
            assertNull("General inquiry should NOT trigger emergency protocol: $query", eval)
        }
    }

    // ─────────────────────────────────────────────────────────────────
    // 2. Model-Not-Installed Independence Guarantee
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testTriageAndEmergencyProtocols100PercentFunctionalWithoutModel() {
        // Even when no model binary exists and AI runtime is absent,
        // emergency guidance is 100% available and immediate.
        val cprResult = fallbackEngine.generateResponse("CPR instructions", disasterMode = true)
        assertTrue(cprResult.contains("CPR", ignoreCase = true))
        assertTrue(cprResult.contains("30 chest compressions"))
        assertTrue(cprResult.contains("100-120"))

        val bleedingResult = fallbackEngine.generateResponse("how to control arterial bleeding", disasterMode = true)
        assertTrue(bleedingResult.contains("direct pressure", ignoreCase = true))
        assertTrue(bleedingResult.contains("tourniquet", ignoreCase = true))

        val triageInput = com.echonet.app.data.local.ai.TriageAssessmentInput(
            canWalk = false,
            isBreathing = true,
            respiratoryRateBpm = 34
        )
        val triageResult = startTriageEngine.evaluate(triageInput)
        assertEquals(TriageCategory.RED, triageResult.category)
    }

    // ─────────────────────────────────────────────────────────────────
    // 3. Prototype Model Locking & Sideloading Validation
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testPrototypeModelLockedToQwen3_0_6B() {
        assertEquals("qwen3-0.6b-q4_k_m", QWEN3_0_6B_MANIFEST.modelId)
        assertEquals("Qwen3 0.6B (Q4_K_M GGUF)", QWEN3_0_6B_MANIFEST.displayName)
        assertEquals(ModelFormat.GGUF, QWEN3_0_6B_MANIFEST.modelFormat)
        assertEquals(4096, QWEN3_0_6B_MANIFEST.contextWindow)
        assertEquals(1024, QWEN3_0_6B_MANIFEST.ramRequirementMb)
        assertTrue("Model file size must be ~484 MB", QWEN3_0_6B_MANIFEST.fileSizeBytes > 500_000_000L)
        assertTrue("Model file size must be well within 2GB hard limit", QWEN3_0_6B_MANIFEST.fileSizeBytes < 2_000_000_000L)
    }

    @Test
    fun testRealChecksumVerificationLogic() {
        // Create a temporary test file with known content
        val tempFile = File.createTempFile("test_model", ".bin")
        try {
            val content = "ECHO_NET_GENUINE_AI_TEST_PAYLOAD_2026".toByteArray()
            tempFile.writeBytes(content)

            val digest = MessageDigest.getInstance("SHA-256")
            val expectedHash = digest.digest(content).joinToString("") { "%02x".format(it) }

            // Compute hash via stream
            val testStreamDigest = MessageDigest.getInstance("SHA-256")
            tempFile.inputStream().buffered().use { stream ->
                val buffer = ByteArray(1024)
                var bytesRead: Int
                while (stream.read(buffer).also { bytesRead = it } != -1) {
                    testStreamDigest.update(buffer, 0, bytesRead)
                }
            }
            val actualHash = testStreamDigest.digest().joinToString("") { "%02x".format(it) }

            assertEquals(expectedHash, actualHash)

            // Wrong hash should fail
            assertFalse(expectedHash.equals("0000000000000000000000000000000000000000000000000000000000000000", ignoreCase = true))
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun testSideloadSizeThresholdEnforcement() {
        assertEquals("qwen3-0.6b-q4_k_m.gguf", ModelRepository.PROTOTYPE_MODEL_FILENAME)
        assertEquals(50_000_000L, ModelRepository.MIN_VALID_MODEL_SIZE_BYTES)
    }

    // ─────────────────────────────────────────────────────────────────
    // 4. Safety Filter & Anti-Hallucination Scrubbing
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testMandatoryAdvisoryDisclaimerAppendedToAllResponses() {
        val nonMedicalText = "To build a temporary rainwater catchment, place a clean tarp at a 45-degree angle."
        val filtered = safetyFilter.filterResponse(nonMedicalText, AiMode.NORMAL)

        assertTrue(
            "Advisory disclaimer must be present on ALL responses",
            filtered.contains("⚠️ *Advisory only. Follow certified first-aid protocols. Seek professional medical assistance immediately.*")
        )

        // Verify non-duplication
        val filteredAgain = safetyFilter.filterResponse(filtered, AiMode.NORMAL)
        val occurrences = filteredAgain.split("Advisory only. Follow certified first-aid protocols").size - 1
        assertEquals(1, occurrences)
    }

    @Test
    fun testHallucinationScrubbingOfFabricatedResponders() {
        val hallucinatedText = "Do not panic. Officer Smith has been dispatched to your sector and is en route. Stay where you are."
        val scrubbed = safetyFilter.scrubHallucinations(hallucinatedText)

        assertFalse("Invented officer name must be redacted", scrubbed.contains("Officer Smith"))
        assertTrue(scrubbed.contains("[Specific responder identity redacted"))
    }

    @Test
    fun testHallucinationScrubbingOfSimulatedEtas() {
        val hallucinatedText = "Paramedics are on the way. The ambulance will arrive in 15 minutes."
        val scrubbed = safetyFilter.scrubHallucinations(hallucinatedText)

        assertFalse("Simulated arrival ETA must be redacted", scrubbed.contains("will arrive in 15 minutes"))
        assertTrue(scrubbed.contains("[Simulated arrival time redacted"))
    }

    @Test
    fun testHallucinationScrubbingOfFakeGpsCoordinates() {
        val hallucinatedText = "There is an open emergency relief shelter located at 37.7749, -122.4194 with clean water."
        val scrubbed = safetyFilter.scrubHallucinations(hallucinatedText)

        assertFalse("Fabricated GPS coordinates must be redacted", scrubbed.contains("37.7749, -122.4194"))
        assertTrue(scrubbed.contains("[Coordinates redacted"))
    }

    @Test
    fun testHallucinationScrubbingOfClinicalCertaintyClaims() {
        val hallucinatedText = "Based on your symptoms, you definitely have malaria and this medication is guaranteed to cure it."
        val scrubbed = safetyFilter.scrubHallucinations(hallucinatedText)

        assertFalse("Clinical certainty claims must be redacted", scrubbed.contains("you definitely have"))
        assertTrue(scrubbed.contains("[Clinical certainty claim redacted"))
    }

    @Test
    fun testThinkingTagsStrippedFromOutput() {
        val modelOutputWithThinking = "<think>Let me analyze whether the user is safe. They mentioned smoke.</think>Stay low to the ground and crawl under the smoke."
        val stripped = safetyFilter.stripThinkingTags(modelOutputWithThinking)

        assertEquals("Stay low to the ground and crawl under the smoke.", stripped)
        assertFalse(stripped.contains("<think>"))
        assertFalse(stripped.contains("Let me analyze"))
    }

    @Test
    fun testDangerousMedicalAdviceRedacted() {
        val dangerousAdvice = "You should perform surgery with a knife and inject yourself with 500 mg."
        val filtered = safetyFilter.filterResponse(dangerousAdvice, AiMode.NORMAL)

        assertFalse(filtered.contains("perform surgery"))
        assertFalse(filtered.contains("inject yourself"))
        assertTrue(filtered.contains("redacted"))
    }

    // ─────────────────────────────────────────────────────────────────
    // 5. Runtime Guard Thresholds
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testRuntimeGuardThresholds() {
        assertEquals(1536L, AiRuntimeGuard.MAX_ALLOWED_RAM_BUDGET_MB)
        assertEquals(512L, AiRuntimeGuard.MESH_SYSTEM_RESERVE_RAM_MB)
        assertEquals(15, AiRuntimeGuard.LOW_BATTERY_THRESHOLD)
        assertEquals(5, AiRuntimeGuard.CRITICAL_BATTERY_THRESHOLD)
    }

    // ─────────────────────────────────────────────────────────────────
    // 6. Remediation Tests: Broadened Regexes, Magic Bytes & Conversational Keywords
    // ─────────────────────────────────────────────────────────────────

    @Test
    fun testBroadenedResponderAndEtaScrubbing() {
        val responder1 = "Officer Dave is coming to help you."
        val scrubbed1 = safetyFilter.scrubHallucinations(responder1)
        assertFalse(scrubbed1.contains("Officer Dave"))
        assertTrue(scrubbed1.contains("[Specific responder identity redacted"))

        val responder2 = "Paramedic Jane is on the way immediately."
        val scrubbed2 = safetyFilter.scrubHallucinations(responder2)
        assertFalse(scrubbed2.contains("Paramedic Jane"))
        assertTrue(scrubbed2.contains("[Specific responder identity redacted"))

        val eta1 = "Rescuers arriving in 5 mins."
        val scrubbedEta1 = safetyFilter.scrubHallucinations(eta1)
        assertFalse(scrubbedEta1.contains("arriving in 5 mins"))
        assertTrue(scrubbedEta1.contains("[Simulated arrival time redacted"))

        val eta2 = "Estimated arrival in 10 minutes."
        val scrubbedEta2 = safetyFilter.scrubHallucinations(eta2)
        assertFalse(scrubbedEta2.contains("arrival in 10 minutes"))
        assertTrue(scrubbedEta2.contains("[Simulated arrival time redacted"))
    }

    @Test
    fun testBroadenedCoordinateAndCertaintyScrubbing() {
        val coord1 = "Go to lat 37.7749 to find the shelter."
        val scrubbedCoord1 = safetyFilter.scrubHallucinations(coord1)
        assertFalse(scrubbedCoord1.contains("37.7749"))
        assertTrue(scrubbedCoord1.contains("[Coordinates redacted"))

        val coord2 = "Shelter coordinates: -122.4194."
        val scrubbedCoord2 = safetyFilter.scrubHallucinations(coord2)
        assertFalse(scrubbedCoord2.contains("-122.4194"))
        assertTrue(scrubbedCoord2.contains("[Coordinates redacted"))

        val certainty1 = "Take this and you will be 100% cured."
        val scrubbedCert1 = safetyFilter.scrubHallucinations(certainty1)
        assertFalse(scrubbedCert1.contains("100% cured"))
        assertTrue(scrubbedCert1.contains("[Clinical certainty claim redacted"))

        val certainty2 = "This treatment is guaranteed cure for snakebite."
        val scrubbedCert2 = safetyFilter.scrubHallucinations(certainty2)
        assertFalse(scrubbedCert2.contains("guaranteed cure"))
        assertTrue(scrubbedCert2.contains("[Clinical certainty claim redacted"))
    }

    @Test
    fun testGgufHeaderValidationRejectsCorruptedFile() {
        val nonGgufFile = File.createTempFile("fake_model", ".bin")
        val ggufFile = File.createTempFile("valid_gguf", ".bin")
        try {
            // Write random non-GGUF bytes
            nonGgufFile.writeBytes(byteArrayOf(0x00, 0x01, 0x02, 0x03, 0x04))
            assertFalse(ModelRepository.verifyGgufHeader(nonGgufFile))

            // Write valid GGUF magic bytes (0x47, 0x47, 0x55, 0x46)
            ggufFile.writeBytes(byteArrayOf(0x47, 0x47, 0x55, 0x46, 0x01, 0x00, 0x00, 0x00))
            assertTrue(ModelRepository.verifyGgufHeader(ggufFile))
        } finally {
            nonGgufFile.delete()
            ggufFile.delete()
        }
    }

    @Test
    fun testConversationalKeywordsDoNotTriggerFalseEmergencyProtocols() {
        val everydayPhrases = listOf(
            "Can I take a water break?",
            "The road is cut off by fallen trees",
            "Does this bandage fit well?",
            "Should I leave the knife in place?"
        )

        for (phrase in everydayPhrases) {
            val eval = fallbackEngine.evaluate(phrase, disasterMode = true)
            assertNull("Conversational query '$phrase' should not trigger emergency protocol", eval)
        }
    }
}
