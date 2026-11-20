package com.echonet.app

import android.content.Context
import com.echonet.app.data.local.db.dao.DTNPacketDao
import com.echonet.app.data.local.db.dao.ForwardingEventDao
import com.echonet.app.data.local.db.dao.MeshNodeDao
import com.echonet.app.data.local.db.dao.ResearchLogDao
import com.echonet.app.data.local.db.entity.MeshNodeEntity
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.local.identity.PeerPairingStore
import com.echonet.app.data.local.mesh.ConnectionConsentPayload
import com.echonet.app.data.local.mesh.PacketForwardingEngine
import com.echonet.app.data.local.mesh.WifiDirectDiscoveryManager
import com.echonet.app.data.local.mesh.WifiDirectTransportManager
import com.echonet.app.data.local.mesh.ble.BleBeaconPayload
import com.echonet.app.data.local.mesh.ble.BleCapabilities
import com.echonet.app.data.local.mesh.ble.BleDiscoveryManager
import com.echonet.app.data.model.DTNPacket
import com.echonet.app.data.model.NodeState
import com.echonet.app.ui.screens.onboarding.OnboardingViewModel
import com.google.gson.Gson
import io.mockk.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.util.Base64

class ConnectionConsentAndNamingTest {

    private val gson = Gson()

    @Test
    fun onboardingViewModelPreservesExactStartupNameCasingAndSpaces() = runTest {
        val identityManager = IdentityManager()
        val vm = OnboardingViewModel(identityManager)

        vm.updateNodeName("Alpha Team 1")
        assertTrue(vm.state.value.isNodeNameValid)
        assertNull(vm.state.value.nodeNameError)
        assertEquals("Alpha Team 1", vm.state.value.nodeName)

        val identity = identityManager.initializeIdentity(vm.state.value.nodeName)
        assertEquals("Alpha Team 1", identity.nodeName)
        assertEquals("Alpha Team 1", identityManager.getNodeName())
    }

    @Test
    fun bleScanResponseManufacturerDataRoundtripsAndUpgradesPlaceholder() {
        val encoded = BleBeaconPayload.encodeScanResponseName("Rescue Alpha 1")
        val decoded = BleBeaconPayload.parseScanResponseName(encoded)
        assertEquals("Rescue Alpha 1", decoded)

        val placeholderNode = MeshNodeEntity(
            id = "11223344",
            name = "ECHO-11223344",
            state = NodeState.DISCOVERED
        )
        val updated = BleDiscoveryManager.buildOrUpdateBleNode(
            existing = placeholderNode,
            shortId = "11223344",
            deviceAddress = "02:00:00:11:22:33",
            rssi = -59,
            capabilities = BleCapabilities(wifiDirect = true),
            advertisedName = decoded
        )
        assertEquals("Rescue Alpha 1", updated.name)
    }

    @Test
    fun wifiDirectResolvesBleShortIdToP2pMac() = runTest {
        val meshNodeDao = mockk<MeshNodeDao>(relaxed = true)
        val researchLogDao = mockk<ResearchLogDao>(relaxed = true)
        val transportManager = mockk<WifiDirectTransportManager>(relaxed = true)
        val context = mockk<Context>(relaxed = true)
        every { context.getSystemService(Context.WIFI_P2P_SERVICE) } returns null
        coEvery { meshNodeDao.getById(any()) } returns null

        val discovery = WifiDirectDiscoveryManager(
            context = context,
            meshNodeDao = meshNodeDao,
            researchLogDao = researchLogDao,
            wifiDirectTransportManager = transportManager
        )

        discovery.recordPeerNodeId(
            deviceAddress = "02:AA:BB:CC:DD:EE",
            nodeId = "uuid-peer-1",
            shortId = "A1B2C3D4",
            displayName = "Alpha Phone"
        )

        assertEquals("02:AA:BB:CC:DD:EE", discovery.resolveAddressForPeer("a1b2c3d4"))
        assertEquals("02:AA:BB:CC:DD:EE", discovery.resolveAddressForPeer("uuid-peer-1"))
        assertEquals("02:AA:BB:CC:DD:EE", discovery.resolveAddressForPeer("Alpha Phone"))
    }

    @Test
    fun unknownPeerRequiresConsentAndAcceptRemembersPeerForFutureAutoConnect() = runTest {
        val receiverIdMgr = IdentityManager().apply { initializeIdentity("Receiver Phone") }
        val senderIdMgr = IdentityManager().apply { initializeIdentity("Sender Alpha") }
        val senderId = senderIdMgr.getIdentitySync()!!

        val dtnDao = mockk<DTNPacketDao>(relaxed = true)
        val fwdDao = mockk<ForwardingEventDao>(relaxed = true)
        val logDao = mockk<ResearchLogDao>(relaxed = true)
        val transport = mockk<WifiDirectTransportManager>(relaxed = true)
        val pairingStore = PeerPairingStore()

        coEvery { dtnDao.getForwardableToOrBroadcast(any(), any()) } returns emptyList()
        coEvery { transport.sendControlPacketToPeer(any(), any()) } returns true
        coEvery { transport.sendPacketToPeer(any(), any()) } returns true

        val engine = PacketForwardingEngine(
            dtnPacketDao = dtnDao,
            forwardingEventDao = fwdDao,
            researchLogDao = logDao,
            identityManager = receiverIdMgr,
            transportManager = transport,
            peerPairingStore = pairingStore
        )

        val requestPayload = ConnectionConsentPayload(
            nodeId = senderId.deviceId,
            nodeName = "Sender Alpha",
            publicKey = Base64.getEncoder().encodeToString(senderId.publicKey),
            shortId = senderId.shortId,
            isInitiator = true
        )

        // 1. Unknown peer sends CONNECT_REQUEST -> must prompt user and NOT auto-approve
        engine.onConnectionRequestReceived(
            peerIp = "192.168.49.10",
            peerNodeId = senderId.deviceId,
            payloadRaw = gson.toJson(requestPayload)
        )

        val prompt = engine.incomingConnectionRequest.value
        assertNotNull("Unknown peer must trigger Accept/Decline consent prompt", prompt)
        assertEquals("Sender Alpha", prompt!!.peerName)
        verify(exactly = 0) { transport.approvePeerSocket("192.168.49.10") }

        // 2. Receiving user accepts -> sends CONNECT_ACCEPT, approves socket, and remembers pairing
        engine.acceptIncomingConnection("192.168.49.10")
        assertNull(engine.incomingConnectionRequest.value)
        verify(atLeast = 1) { transport.approvePeerSocket("192.168.49.10") }
        coVerify(atLeast = 1) {
            transport.sendControlPacketToPeer(
                "192.168.49.10",
                match<DTNPacket> { it.messageType == PacketForwardingEngine.MESSAGE_TYPE_CONNECT_ACCEPT }
            )
        }
        assertTrue(pairingStore.isPairedWithMatchingKey(senderId.deviceId, senderId.publicKey))

        // 3. Peer later reconnects with same key -> auto-accepts with NO confirmation prompt
        clearMocks(transport, answers = false, recordedCalls = true)
        coEvery { transport.sendControlPacketToPeer(any(), any()) } returns true
        coEvery { transport.sendPacketToPeer(any(), any()) } returns true

        engine.onConnectionRequestReceived(
            peerIp = "192.168.49.11",
            peerNodeId = senderId.deviceId,
            payloadRaw = gson.toJson(requestPayload)
        )

        assertNull("Previously connected peer must auto-approve without prompt", engine.incomingConnectionRequest.value)
        verify(exactly = 1) { transport.approvePeerSocket("192.168.49.11") }
        coVerify(exactly = 1) {
            transport.sendControlPacketToPeer(
                "192.168.49.11",
                match<DTNPacket> { it.messageType == PacketForwardingEngine.MESSAGE_TYPE_CONNECT_ACCEPT }
            )
        }

        // 4. Different public key claiming same deviceId -> anti-spoofing blocks auto-accept and prompts again
        val rogueId = IdentityManager().apply { initializeIdentity("Spoofed Alpha") }.getIdentitySync()!!
        val roguePayload = requestPayload.copy(
            publicKey = Base64.getEncoder().encodeToString(rogueId.publicKey)
        )
        engine.onConnectionRequestReceived(
            peerIp = "192.168.49.12",
            peerNodeId = senderId.deviceId,
            payloadRaw = gson.toJson(roguePayload)
        )
        assertNotNull("Key mismatch must re-prompt instead of auto-connecting", engine.incomingConnectionRequest.value)
    }

    @Test
    fun decliningConnectionSendsRejectAndDisconnectsLink() = runTest {
        val receiverIdMgr = IdentityManager().apply { initializeIdentity("Receiver Phone") }
        val senderIdMgr = IdentityManager().apply { initializeIdentity("Stranger Node") }
        val senderId = senderIdMgr.getIdentitySync()!!

        val dtnDao = mockk<DTNPacketDao>(relaxed = true)
        val fwdDao = mockk<ForwardingEventDao>(relaxed = true)
        val logDao = mockk<ResearchLogDao>(relaxed = true)
        val transport = mockk<WifiDirectTransportManager>(relaxed = true)
        val pairingStore = PeerPairingStore()

        coEvery { transport.sendControlPacketToPeer(any(), any()) } returns true

        val engine = PacketForwardingEngine(
            dtnPacketDao = dtnDao,
            forwardingEventDao = fwdDao,
            researchLogDao = logDao,
            identityManager = receiverIdMgr,
            transportManager = transport,
            peerPairingStore = pairingStore
        )

        val requestPayload = ConnectionConsentPayload(
            nodeId = senderId.deviceId,
            nodeName = "Stranger Node",
            publicKey = Base64.getEncoder().encodeToString(senderId.publicKey),
            shortId = senderId.shortId
        )

        engine.onConnectionRequestReceived("192.168.49.20", senderId.deviceId, gson.toJson(requestPayload))
        assertNotNull(engine.incomingConnectionRequest.value)

        engine.declineIncomingConnection("192.168.49.20")
        assertNull(engine.incomingConnectionRequest.value)
        assertFalse(pairingStore.isPreviouslyPaired(senderId.deviceId))

        coVerify(exactly = 1) {
            transport.sendControlPacketToPeer(
                "192.168.49.20",
                match<DTNPacket> { it.messageType == PacketForwardingEngine.MESSAGE_TYPE_CONNECT_REJECT }
            )
        }
        verify(exactly = 1) { transport.disconnectPeerIp("192.168.49.20") }
    }
}
