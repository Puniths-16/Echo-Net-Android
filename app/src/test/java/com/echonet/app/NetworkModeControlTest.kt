package com.echonet.app

import com.echonet.app.data.local.ai.AiMode
import com.echonet.app.data.local.datastore.PreferencesManager
import com.echonet.app.data.local.db.dao.DTNPacketDao
import com.echonet.app.data.local.db.dao.MeshNodeDao
import com.echonet.app.data.local.db.dao.ResearchLogDao
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.local.mesh.PacketForwardingEngine
import com.echonet.app.data.local.mesh.WifiDirectDiscoveryManager
import com.echonet.app.data.local.mesh.WifiDirectTransportManager
import com.echonet.app.data.local.sensors.BatteryMonitor
import com.echonet.app.data.local.sensors.ConnectivityMonitor
import com.echonet.app.data.model.NetworkMode
import com.echonet.app.data.model.TransportState
import com.echonet.app.data.repository.NetworkRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NetworkModeControlTest {

    private val preferencesManager: PreferencesManager = mockk(relaxed = true)
    private val meshNodeDao: MeshNodeDao = mockk(relaxed = true)
    private val dtnPacketDao: DTNPacketDao = mockk(relaxed = true)
    private val batteryMonitor: BatteryMonitor = mockk(relaxed = true)
    private val connectivityMonitor: ConnectivityMonitor = mockk(relaxed = true)
    private val wifiDirectDiscoveryManager: WifiDirectDiscoveryManager = mockk(relaxed = true)
    private val wifiDirectTransportManager: WifiDirectTransportManager = mockk(relaxed = true)
    private val identityManager: IdentityManager = mockk(relaxed = true)
    private val packetForwardingEngine: PacketForwardingEngine = mockk(relaxed = true)
    private val researchLogDao: ResearchLogDao = mockk(relaxed = true)

    private val networkModeFlow = MutableStateFlow(NetworkMode.PEACETIME)
    private val aiModeFlow = MutableStateFlow(AiMode.NORMAL)
    private val connectivityFlow = MutableSharedFlow<Boolean>(replay = 1)
    private val testDispatcher = StandardTestDispatcher()

    private lateinit var repository: NetworkRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)

        every { preferencesManager.networkMode } returns networkModeFlow
        every { preferencesManager.aiMode } returns aiModeFlow
        every { preferencesManager.isGateway } returns MutableStateFlow(false)
        coEvery { preferencesManager.setNetworkMode(any()) } answers {
            networkModeFlow.value = firstArg()
        }
        coEvery { preferencesManager.setAiMode(any()) } answers {
            aiModeFlow.value = firstArg()
        }

        every { meshNodeDao.getAllNodes() } returns flowOf(emptyList())
        coEvery { dtnPacketDao.deleteExpired(any()) } returns Unit
        every { batteryMonitor.getBatteryLevelUpdates() } returns flowOf(100)
        every { connectivityMonitor.getConnectivityUpdates() } returns connectivityFlow
        every { wifiDirectDiscoveryManager.isDiscovering } returns MutableStateFlow(false)
        every { wifiDirectTransportManager.transportState } returns MutableStateFlow(TransportState.DISCONNECTED)
        coEvery { identityManager.getDeviceId() } returns "node-self-uuid"
        coEvery { packetForwardingEngine.startup() } returns Unit

        repository = NetworkRepository(
            preferencesManager = preferencesManager,
            meshNodeDao = meshNodeDao,
            dtnPacketDao = dtnPacketDao,
            batteryMonitor = batteryMonitor,
            connectivityMonitor = connectivityMonitor,
            wifiDirectDiscoveryManager = wifiDirectDiscoveryManager,
            wifiDirectTransportManager = wifiDirectTransportManager,
            identityManager = identityManager,
            packetForwardingEngine = packetForwardingEngine,
            researchLogDao = researchLogDao
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private suspend fun waitForMode(expected: NetworkMode, timeoutMs: Long = 2000L) {
        val start = System.currentTimeMillis()
        while (repository.state.value.mode != expected && System.currentTimeMillis() - start < timeoutMs) {
            kotlinx.coroutines.delay(20)
        }
        assertEquals(expected, repository.state.value.mode)
    }

    private suspend fun waitForAiMode(expected: AiMode, timeoutMs: Long = 2000L) {
        val start = System.currentTimeMillis()
        while (aiModeFlow.value != expected && System.currentTimeMillis() - start < timeoutMs) {
            kotlinx.coroutines.delay(20)
        }
        assertEquals(expected, aiModeFlow.value)
    }

    private suspend fun waitForInternetAvailable(expected: Boolean, timeoutMs: Long = 2000L) {
        val start = System.currentTimeMillis()
        while (repository.state.value.internetAvailable != expected && System.currentTimeMillis() - start < timeoutMs) {
            kotlinx.coroutines.delay(20)
        }
        assertEquals(expected, repository.state.value.internetAvailable)
    }

    @Test
    fun testInternetLossDoesNotTriggerAutoModeSwitch() = runTest {
        // Initial state is PEACETIME
        waitForMode(NetworkMode.PEACETIME)
        assertEquals(AiMode.NORMAL, aiModeFlow.value)

        // Internet is lost
        connectivityFlow.emit(false)
        waitForInternetAvailable(false)

        // DEC-008 & AGENTS.md §4: Mode MUST NOT silently switch to CRISIS
        assertEquals(
            "Mode must remain in PEACETIME upon internet disconnection unless explicitly changed by user",
            NetworkMode.PEACETIME,
            repository.state.value.mode
        )
        assertEquals(AiMode.NORMAL, aiModeFlow.value)
    }

    @Test
    fun testInternetRestorationDoesNotTriggerAutoModeSwitch() = runTest {
        // Explicitly set to CRISIS mode
        repository.switchMode(NetworkMode.CRISIS)
        waitForMode(NetworkMode.CRISIS)
        waitForAiMode(AiMode.DISASTER)

        // Internet is restored
        connectivityFlow.emit(true)
        waitForInternetAvailable(true)

        // DEC-008 & AGENTS.md §4: Mode MUST NOT silently revert to PEACETIME
        assertEquals(
            "Mode must remain in CRISIS upon internet reconnection unless explicitly changed by user",
            NetworkMode.CRISIS,
            repository.state.value.mode
        )
        assertEquals(AiMode.DISASTER, aiModeFlow.value)
    }

    @Test
    fun testUserExplicitSwitchModeControlsModeAndSyncsAiMode() = runTest {
        waitForMode(NetworkMode.PEACETIME)
        assertEquals(AiMode.NORMAL, aiModeFlow.value)

        repository.switchMode(NetworkMode.CRISIS)
        waitForMode(NetworkMode.CRISIS)
        waitForAiMode(AiMode.DISASTER)

        repository.switchMode(NetworkMode.PEACETIME)
        waitForMode(NetworkMode.PEACETIME)
        waitForAiMode(AiMode.NORMAL)
    }
}
