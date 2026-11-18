package com.echonet.app

import android.util.Log
import com.echonet.app.data.local.ai.AiMode
import com.echonet.app.data.local.ai.AiRuntimeGuard
import com.echonet.app.data.local.ai.AiRuntimeLogger
import com.echonet.app.data.local.ai.AiRuntimeManager
import com.echonet.app.data.local.ai.EmergencyFallbackEngine
import com.echonet.app.data.local.ai.InstalledModel
import com.echonet.app.data.local.ai.LlmInferenceService
import com.echonet.app.data.local.ai.LlmState
import com.echonet.app.data.local.ai.ModelRepository
import com.echonet.app.data.local.ai.ResponseSafetyFilter
import com.echonet.app.data.local.ai.StartTriageEngine
import com.echonet.app.data.local.ai.SystemPromptRouter
import com.echonet.app.data.local.ai.TriageAssessmentInput
import com.echonet.app.data.local.ai.TriageCategory
import com.echonet.app.data.local.db.dao.AiMessageDao
import com.echonet.app.data.local.db.entity.AiMessageEntity
import com.echonet.app.ui.components.parseStreamingMarkdown
import com.echonet.app.ui.screens.ai.AiAidViewModel
import com.echonet.app.ui.screens.ai.RuntimeStatus
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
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

    private val runtimeStateFlow = MutableStateFlow<LlmState>(LlmState.NotLoaded)
    private val installedModelFlow = MutableStateFlow<InstalledModel?>(null)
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

        every { runtimeManager.runtimeState } returns runtimeStateFlow
        every { runtimeManager.lastInitLog } returns MutableStateFlow("No GGUF model installed")
        every { runtimeManager.loadedModelPath } returns MutableStateFlow(null)
        every { runtimeManager.healthCheckPassed } returns MutableStateFlow(false)
        every { modelRepository.installedModel } returns installedModelFlow
        every { systemPromptRouter.currentMode } returns aiModeFlow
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
        runtimeLogger = runtimeLogger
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
        assertTrue(msgs[0].content.contains("not imported yet"))
        assertTrue(msgs[0].content.contains("Verified Offline Emergency Triage"))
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
