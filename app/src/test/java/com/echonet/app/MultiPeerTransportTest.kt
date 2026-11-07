package com.echonet.app

import com.echonet.app.data.local.db.dao.DTNPacketDao
import com.echonet.app.data.local.db.dao.ResearchLogDao
import com.echonet.app.data.local.identity.IdentityManager
import com.echonet.app.data.local.mesh.WifiDirectTransportManager
import com.echonet.app.data.model.DTNPacket
import com.echonet.app.data.model.TransportState
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.net.Socket
import javax.inject.Provider

class MultiPeerTransportTest {

    private lateinit var transportManager: WifiDirectTransportManager
    private lateinit var dummySocketA: Socket
    private lateinit var dummySocketC: Socket

    @Before
    fun setUp() {
        val dtnDao = PacketForwardingEngineTest.FakeDTNPacketDao()
        val researchDao = PacketForwardingEngineTest.FakeResearchLogDao()
        val identityManager = PacketForwardingEngineTest.FakeIdentityManager("node-b")

        transportManager = WifiDirectTransportManager(
            dtnPacketDao = dtnDao,
            researchLogDao = researchDao,
            identityManager = identityManager,
            forwardingEngineProvider = Provider { throw IllegalStateException("Not needed for transport unit test") }
        )

        dummySocketA = TestSocket()
        dummySocketC = TestSocket()
    }

    class TestSocket(var connected: Boolean = true, var closed: Boolean = false) : Socket() {
        override fun isConnected(): Boolean = connected && !closed
        override fun isClosed(): Boolean = closed
        override fun close() {
            closed = true
        }
    }

    @Test
    fun testSecondClientDoesNotOverwriteFirst() {
        val jobA = Job()
        val jobC = Job()

        transportManager.registerPeerForTesting("192.168.49.2", dummySocketA, jobA)
        assertEquals(1, transportManager.getConnectedPeersCount())
        assertTrue(transportManager.isPeerConnected("192.168.49.2"))

        // Connect second client C
        transportManager.registerPeerForTesting("192.168.49.3", dummySocketC, jobC)

        // Both clients must be present concurrently
        assertEquals("Both peers must be connected simultaneously", 2, transportManager.getConnectedPeersCount())
        assertTrue(transportManager.isPeerConnected("192.168.49.2"))
        assertTrue(transportManager.isPeerConnected("192.168.49.3"))
        assertEquals(setOf("192.168.49.2", "192.168.49.3"), transportManager.getConnectedPeerIps())
    }

    @Test
    fun testIndependentReceiveLoops() {
        val jobA = Job()
        val jobC = Job()

        val peerA = transportManager.registerPeerForTesting("192.168.49.2", dummySocketA, jobA)
        val peerC = transportManager.registerPeerForTesting("192.168.49.3", dummySocketC, jobC)

        assertNotSame("Each peer must have an independent receive Job", peerA.receiveJob, peerC.receiveJob)

        // Cancelling peer A's job does not cancel peer C
        peerA.receiveJob.cancel()
        assertTrue(peerA.receiveJob.isCancelled)
        assertFalse(peerC.receiveJob.isCancelled)
    }

    @Test
    fun testDisconnectingADoesNotDisconnectC() {
        val jobA = Job()
        val jobC = Job()

        transportManager.registerPeerForTesting("192.168.49.2", dummySocketA, jobA)
        transportManager.registerPeerForTesting("192.168.49.3", dummySocketC, jobC)

        // Disconnect peer A
        transportManager.removePeerForTesting("192.168.49.2")

        assertFalse("Peer A should be disconnected", transportManager.isPeerConnected("192.168.49.2"))
        assertTrue("Peer C must remain connected", transportManager.isPeerConnected("192.168.49.3"))
        assertEquals(1, transportManager.getConnectedPeersCount())
    }

    @Test
    fun testReadyWhileAtLeastOnePeerExists() {
        assertEquals(TransportState.DISCONNECTED, transportManager.transportState.value)

        transportManager.registerPeerForTesting("192.168.49.2", dummySocketA, Job())
        assertEquals(TransportState.READY, transportManager.transportState.value)

        transportManager.registerPeerForTesting("192.168.49.3", dummySocketC, Job())
        assertEquals(TransportState.READY, transportManager.transportState.value)

        transportManager.removePeerForTesting("192.168.49.2")
        assertEquals("TransportState must stay READY while peer C is still connected", TransportState.READY, transportManager.transportState.value)
    }

    @Test
    fun testDisconnectedWhenAllPeersLeave() {
        transportManager.registerPeerForTesting("192.168.49.2", dummySocketA, Job())
        transportManager.registerPeerForTesting("192.168.49.3", dummySocketC, Job())

        transportManager.removePeerForTesting("192.168.49.2")
        assertEquals(TransportState.READY, transportManager.transportState.value)

        transportManager.removePeerForTesting("192.168.49.3")
        assertEquals("TransportState must transition to DISCONNECTED when zero peers remain", TransportState.DISCONNECTED, transportManager.transportState.value)
    }

    @Test
    fun testUnknownPeerSendFailsSafely() = runBlocking {
        val dummyPacket = DTNPacket(
            packetId = "pkt-unknown-peer",
            destinationNodeId = "node-x",
            payload = "Hello"
        )

        // Sending to a peer IP that does not exist must fail cleanly without throwing
        val success = transportManager.sendPacketToPeer("192.168.49.99", dummyPacket)
        assertFalse("Send to unknown peer IP must return false safely", success)
    }
}
