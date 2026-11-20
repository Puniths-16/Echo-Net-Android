package com.echonet.app

import android.util.Log
import com.echonet.app.data.local.ai.AiMode
import com.echonet.app.data.local.ai.AiRuntimeGuard
import com.echonet.app.data.local.ai.AiRuntimeLogger
import com.echonet.app.data.local.ai.AiRuntimeManager
import com.echonet.app.data.local.ai.DownloadState
import com.echonet.app.data.local.ai.EmergencyFallbackEngine
import com.echonet.app.data.local.ai.InstalledModel
import com.echonet.app.data.local.ai.LlmInferenceService
import com.echonet.app.data.local.ai.LlmState
import com.echonet.app.data.local.ai.ModelRepository
import com.echonet.app.data.local.ai.QWEN3_0_6B_MANIFEST
import com.echonet.app.data.local.ai.ResponseSafetyFilter
import com.echonet.app.data.local.ai.StartTriageEngine
import com.echonet.app.data.local.ai.SystemPromptRouter
import com.echonet.app.data.local.ai.TriageAssessmentInput
import com.echonet.app.data.local.ai.TriageCategory
import com.echonet.app.data.local.db.dao.AiMessageDao
import com.echonet.app.data.local.db.entity.AiMessageEntity
import com.echonet.app.data.local.sensors.ConnectivityMonitor
import com.echonet.app.ui.components.parseStreamingMarkdown
import com.echonet.app.ui.screens.ai.AiAidViewModel
import com.echonet.app.ui.screens.ai.RuntimeStatus
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AiAidViewModelAndModeSyncTest {

    private val testDispatcher = StandardTestDispatcher()

    private class FakeAiMessageDao(
        var throwOnInsert: Boolean = false
    ) : AiMessageDao {
        private val records = MutableStateFlow<List<AiMessageEntity>>(emptyList())

        override fun getAllMessages(): Flow<List<AiMessageEntity>> = records

        override suspend fun insertMessage(message: AiMessageEntity) {
            if (throwOnInsert) {
                throw RuntimeException("Simulated Room write error")
            }
            val current = records.value.filterNot { it.id == message.id } + message
            records.value = current.sortedByDescending { it.timestamp }
        }

        override suspend fun deleteAll() {
            records.value = emptyList()
        }
    }

    private lateinit var fakeDao: FakeAiMessageDao
    private lateinit var llmService: LlmInferenceService
    private lateinit var runtimeManager: AiRuntimeManager
    private lateinit var modelRepository: ModelRepository
    private lateinit var fallbackEngine: EmergencyFallbackEngine
    private lateinit var systemPromptRouter: SystemPromptRouter
    private lateinit var safetyFilter: ResponseSafetyFilter
    private lateinit var runtimeGuard: AiRuntimeGuard
    private lateinit var runtimeLogger: AiRuntimeLogger
    private lateinit var connectivityMonitor: ConnectivityMonitor

    private val runtimeStateFlow = MutableStateFlow<LlmState>(LlmState.NotLoaded)
    private val installedModelFlow = MutableStateFlow<InstalledModel?>(null)
    private val downloadStateFlow = MutableStateFlow<DownloadState>(DownloadState.Idle)
    private val aiModeFlow = MutableStateFlow(AiMode.NORMAL)

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockkStatic(Log::class)
        every { Log.d(any(), any()) } returns 0
        every { Log.i(any(), any()) } returns 0
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.e(any(), any()) } returns 0
        every { Log.e(any(), any(), any()) } returns 0

        fakeDao = FakeAiMessageDao()
        llmService = mockk(relaxed = true)
        runtimeManager = mockk(relaxed = true)
        modelRepository = mockk(relaxed = true)
        fallbackEngine = EmergencyFallbackEngine(StartTriageEngine())
        systemPromptRouter = mockk(relaxed = true)
        safetyFilter = ResponseSafetyFilter()
        runtimeGuard = mockk(relaxed = true)
        runtimeLogger = mockk(relaxed = true)
        connectivityMonitor = mockk(relaxed = true)

        every { runtimeManager.runtimeState } returns runtimeStateFlow
        every { runtimeManager.lastInitLog } returns MutableStateFlow("No GGUF model installed")
        every { runtimeManager.loadedModelPath } returns MutableStateFlow(null)
        every { runtimeManager.healthCheckPassed } returns MutableStateFlow(false)
        every { modelRepository.installedModel } returns installedModelFlow
        every { modelRepository.downloadState } returns downloadStateFlow
        every { systemPromptRouter.currentMode } returns aiModeFlow
        every { connectivityMonitor.isNetworkAvailable() } returns false
    }

    @After
    fun tearDown() {
        unmockkStatic(Log::class)
        Dispatchers.resetMain()
    }

    private fun createViewModel(): AiAidViewModel = AiAidViewModel(
        aiMessageDao = fakeDao,
        llmService = llmService,
        runtimeManager = runtimeManager,
        modelRepository = modelRepository,
        fallbackEngine = fallbackEngine,
        systemPromptRouter = systemPromptRouter,
        safetyFilter = safetyFilter,
        runtimeGuard = runtimeGuard,
        runtimeLogger = runtimeLogger,
        connectivityMonitor = connectivityMonitor
    )

    @Test
    fun sendGeneralPromptWithNoModelImportedReturnsSafeGuidanceWithoutCrashing() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.sendMessage("hello can you help me")
        advanceUntilIdle()

        val msgs = viewModel.messages.value
        assertEquals(2, msgs.size)
        // Newest message at index 0 (reverseLayout = true)
        assertEquals("assistant", msgs[0].role)
        assertTrue(msgs[0].content.contains("not downloaded yet"))
        assertTrue(msgs[0].content.contains("Verified Offline Emergency Guidance"))
        assertEquals("user", msgs[1].role)
        assertEquals("hello can you help me", msgs[1].content)
        assertEquals(RuntimeStatus.NO_MODEL, viewModel.runtimeStatus.value)
        assertEquals("NO GGUF → TRIAGE READY", viewModel.lastRoute.value)
        assertEquals(2, msgs.map { it.id }.distinct().size)
    }

    @Test
    fun sendEmergencyAndTriagePromptsWithNoModelInterceptDeterministically() = runTest {
        aiModeFlow.value = AiMode.DISASTER
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.sendMessage("CPR adult")
        advanceUntilIdle()

        var msgs = viewModel.messages.value
        assertEquals(2, msgs.size)
        assertEquals("protocol", msgs[0].role)
        assertTrue(msgs[0].content.contains("chest compressions", ignoreCase = true))
        assertEquals("DETERMINISTIC: med_cpr", viewModel.lastRoute.value)

        viewModel.sendMessage("victim not breathing")
        advanceUntilIdle()

        msgs = viewModel.messages.value
        assertEquals(4, msgs.size)
        assertTrue(msgs[0].role.startsWith("triage_"))
        assertTrue(viewModel.lastRoute.value.startsWith("START_TRIAGE:"))
    }

    @Test
    fun sendMessageSurvivesRoomInsertFailureUsingTransientFallback() = runTest {
        fakeDao.throwOnInsert = true
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.sendMessage("hello offline")
        advanceUntilIdle()

        val msgs = viewModel.messages.value
        assertEquals(2, msgs.size)
        assertEquals("assistant", msgs[0].role)
        assertEquals("user", msgs[1].role)
        assertEquals("hello offline", msgs[1].content)
        assertFalse(viewModel.isGenerating.value)
    }

    @Test
    fun sendMessageWhenRuntimeIsErroredDoesNotCrashAndExplainsFallback() = runTest {
        runtimeStateFlow.value = LlmState.Error("Unsupported ABI x86_64 for prebuilt GGUF runtime")
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.sendMessage("what supplies do I need")
        advanceUntilIdle()

        val msgs = viewModel.messages.value
        assertEquals(2, msgs.size)
        assertEquals("assistant", msgs[0].role)
        assertTrue(msgs[0].content.contains("Local GGUF Runtime Unavailable"))
        assertEquals("LLM ERROR → TRIAGE READY", viewModel.lastRoute.value)
    }

    @Test
    fun clearChatClearsPersistedAndTransientMessages() = runTest {
        fakeDao.throwOnInsert = true
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.sendMessage("test cleanup")
        advanceUntilIdle()
        assertEquals(2, viewModel.messages.value.size)

        viewModel.clearChat()
        advanceUntilIdle()
        assertTrue(viewModel.messages.value.isEmpty())
    }

    @Test
    fun performTriagePostsStructuredStartResultEvenWithoutModel() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        val result = viewModel.performTriage(
            TriageAssessmentInput(canWalk = false, isBreathing = true, respiratoryRateBpm = 35)
        )
        advanceUntilIdle()

        assertEquals(TriageCategory.RED, result.category)
        val msgs = viewModel.messages.value
        assertEquals(1, msgs.size)
        assertEquals("triage_red", msgs[0].role)
        assertTrue(msgs[0].content.contains("START TRIAGE"))
    }

    @Test
    fun respiratoryRateQueriesMatchDeterministically() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.sendMessage("respiratory rate: 36")
        advanceUntilIdle()

        val msgs = viewModel.messages.value
        assertEquals(2, msgs.size)
        assertEquals("triage_red", msgs[0].role)
        assertEquals("START_TRIAGE: RED", viewModel.lastRoute.value)
    }

    @Test
    fun everydayEmergencyQueriesCreateDeterministicStepCardsWithNoModel() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        val cases = listOf(
            "Cut and blood is flowing" to "med_bleeding",
            "Person not breathing — start CPR" to "med_cpr",
            "Severe burn" to "med_burns",
            "Someone is choking" to "med_choking",
            "Possible broken bone" to "med_fracture",
            "How to purify water" to "surv_water_purification"
        )

        for ((query, expectedProtocolId) in cases) {
            viewModel.clearChat()
            advanceUntilIdle()

            viewModel.sendMessage(query)
            advanceUntilIdle()

            val msgs = viewModel.messages.value
            assertEquals("Expected user + card messages for '$query'", 2, msgs.size)
            val card = msgs[0].stepCard
            assertTrue("Expected step card for '$query'", card != null)
            assertEquals(expectedProtocolId, card!!.protocolId)
            assertEquals(0, card.currentStepIndex)
            assertFalse(card.isCompleted)
            assertTrue(card.steps.isNotEmpty())
        }
    }

    @Test
    fun stepCardTransitionsPreviousNextCompleteAndRestartPersistInRoomAndTransient() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.sendMessage("Severe burn")
        advanceUntilIdle()

        var cardMsg = viewModel.messages.value.first()
        var card = cardMsg.stepCard!!
        val totalSteps = card.steps.size
        assertTrue(totalSteps >= 3)
        assertEquals(0, card.currentStepIndex)
        assertFalse(card.isCompleted)

        // Advance through every step to completion
        for (expectedIdx in 1 until totalSteps) {
            viewModel.nextCardStep(cardMsg.id)
            advanceUntilIdle()
            cardMsg = viewModel.messages.value.first()
            card = cardMsg.stepCard!!
            assertEquals(expectedIdx, card.currentStepIndex)
            assertFalse(card.isCompleted)
        }

        // Pressing Finish on the last step marks card completed
        viewModel.nextCardStep(cardMsg.id)
        advanceUntilIdle()
        cardMsg = viewModel.messages.value.first()
        card = cardMsg.stepCard!!
        assertTrue(card.isCompleted)
        assertEquals(totalSteps - 1, card.currentStepIndex)

        // Pressing Previous from completed returns to last active step
        viewModel.previousCardStep(cardMsg.id)
        advanceUntilIdle()
        cardMsg = viewModel.messages.value.first()
        card = cardMsg.stepCard!!
        assertFalse(card.isCompleted)
        assertEquals(totalSteps - 1, card.currentStepIndex)

        // Complete again and Restart resets cleanly to Step 1 (index 0)
        viewModel.nextCardStep(cardMsg.id)
        advanceUntilIdle()
        viewModel.restartCardSteps(cardMsg.id)
        advanceUntilIdle()
        cardMsg = viewModel.messages.value.first()
        card = cardMsg.stepCard!!
        assertFalse(card.isCompleted)
        assertEquals(0, card.currentStepIndex)

        // Also verify step transitions work when Room insert throws (transient fallback)
        fakeDao.throwOnInsert = true
        viewModel.clearChat()
        advanceUntilIdle()
        viewModel.sendMessage("Cut and blood is flowing")
        advanceUntilIdle()
        val transientMsg = viewModel.messages.value.first()
        assertEquals("med_bleeding", transientMsg.stepCard?.protocolId)
        viewModel.nextCardStep(transientMsg.id)
        advanceUntilIdle()
        val updatedTransient = viewModel.messages.value.first()
        assertEquals(1, updatedTransient.stepCard?.currentStepIndex)
        assertEquals(2, viewModel.messages.value.size)
    }

    @Test
    fun incidentalWaterMentionDoesNotFalseTriggerWaterPurificationCard() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.sendMessage("Can I take a water break?")
        advanceUntilIdle()

        val msgs = viewModel.messages.value
        assertEquals(2, msgs.size)
        assertEquals("assistant", msgs[0].role)
        assertTrue(msgs[0].stepCard == null)
        assertEquals("NO GGUF → TRIAGE READY", viewModel.lastRoute.value)
    }

    @Test
    fun startAndCancelHuggingFaceDownloadDelegateToModelRepository() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.startHuggingFaceDownload()
        advanceUntilIdle()
        coVerify(exactly = 1) { modelRepository.installModel(QWEN3_0_6B_MANIFEST) }

        viewModel.cancelHuggingFaceDownload()
        verify(exactly = 1) { modelRepository.cancelDownload() }
    }

    @Test
    fun markdownParserHandlesEdgeCasesSafely() {
        val cases = listOf(
            "",
            "*",
            "**",
            "`",
            "***bold***",
            "- bullet\n* star bullet\n**unclosed bold",
            "🛡️ **Verified** `qwen3-0.6b-q4_k_m.gguf` *italic"
        )
        for (sample in cases) {
            val annotated = parseStreamingMarkdown(sample)
            assertTrue(annotated.text.length <= sample.length + 10)
        }
    }
}
