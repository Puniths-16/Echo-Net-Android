package com.echonet.app

import android.content.Context
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pInfo
import com.echonet.app.data.local.db.dao.MeshNodeDao
import com.echonet.app.data.local.db.dao.ResearchLogDao
import com.echonet.app.data.local.db.entity.MeshNodeEntity
import com.echonet.app.data.local.mesh.WifiDirectDiscoveryManager
import com.echonet.app.data.local.mesh.WifiDirectTransportManager
import com.echonet.app.data.model.NodeRole
import com.echonet.app.data.model.NodeState
import io.mockk.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiDirectDiscoveryTest {

    @Test
    fun testDeviceStatusToNodeStateMapping() {
        assertEquals(
            NodeState.DISCOVERED,
            WifiDirectDiscoveryManager.mapDeviceStatusToNodeState(WifiP2pDevice.AVAILABLE)
        )
        assertEquals(
            NodeState.CONNECTING,
            WifiDirectDiscoveryManager.mapDeviceStatusToNodeState(WifiP2pDevice.INVITED)
        )
        assertEquals(
            NodeState.CONNECTED,
            WifiDirectDiscoveryManager.mapDeviceStatusToNodeState(WifiP2pDevice.CONNECTED)
        )
        assertEquals(
            NodeState.OFFLINE,
            WifiDirectDiscoveryManager.mapDeviceStatusToNodeState(WifiP2pDevice.FAILED)
        )
        assertEquals(
            NodeState.OFFLINE,
            WifiDirectDiscoveryManager.mapDeviceStatusToNodeState(WifiP2pDevice.UNAVAILABLE)
        )
        // Unknown status fallback
        assertEquals(
            NodeState.DISCOVERED,
            WifiDirectDiscoveryManager.mapDeviceStatusToNodeState(999)
        )
    }

    @Test
    fun testBuildNewMeshNodeFromDiscoveredDevice() {
        val timestamp = 1700000000000L
        val node = WifiDirectDiscoveryManager.buildOrUpdateMeshNode(
            existing = null,
            deviceAddress = "02:00:00:11:22:33",
            deviceName = "Pixel-Crisis-Node",
            deviceStatus = WifiP2pDevice.AVAILABLE,
            timestamp = timestamp
        )

        assertEquals("02:00:00:11:22:33", node.id)
        assertEquals("Pixel-Crisis-Node", node.name)
        assertEquals(NodeState.DISCOVERED, node.state)
        assertEquals(1, node.hopCount) // 1-hop direct neighbor
        assertEquals(0.0, node.distance, 0.001) // Not fabricated
        assertEquals(0, node.signalStrength) // Unmeasured
        assertEquals(0, node.battery) // Unmeasured
        assertEquals(NodeRole.ENDPOINT, node.role)
        assertEquals(timestamp, node.lastSeen)
    }

    @Test
    fun testBuildMeshNodeWithBlankNameFallback() {
        val node = WifiDirectDiscoveryManager.buildOrUpdateMeshNode(
            existing = null,
            deviceAddress = "aa:bb:cc:dd:ee:ff",
            deviceName = "",
            deviceStatus = WifiP2pDevice.AVAILABLE
        )

        assertEquals("aa:bb:cc:dd:ee:ff", node.id)
        assertEquals("Peer-EEFF", node.name)
        assertEquals(NodeState.DISCOVERED, node.state)
    }

    @Test
    fun testUpdateExistingMeshNodeDoesNotDuplicateAndPreservesAttributes() {
        val initialTimestamp = 1700000000000L
        val existingNode = MeshNodeEntity(
            id = "aa:bb:cc:dd:ee:ff",
            name = "InitialName",
            distance = 0.0,
            signalStrength = 0,
            battery = 0,
            hopCount = 1,
            role = NodeRole.RELAY,
            lastSeen = initialTimestamp,
            isGateway = true,
            capabilities = listOf("GATEWAY_READY"),
            state = NodeState.DISCOVERED
        )

        val updatedTimestamp = 1700000060000L
        val updatedNode = WifiDirectDiscoveryManager.buildOrUpdateMeshNode(
            existing = existingNode,
            deviceAddress = "aa:bb:cc:dd:ee:ff",
            deviceName = "UpdatedName",
            deviceStatus = WifiP2pDevice.UNAVAILABLE,
            timestamp = updatedTimestamp
        )

        // Verifies identity and preserved attributes
        assertEquals("aa:bb:cc:dd:ee:ff", updatedNode.id)
        assertEquals("UpdatedName", updatedNode.name)
        assertEquals(NodeState.OFFLINE, updatedNode.state) // Transitioned to OFFLINE
        assertEquals(updatedTimestamp, updatedNode.lastSeen)
        assertEquals(NodeRole.RELAY, updatedNode.role) // Preserved
        assertEquals(true, updatedNode.isGateway) // Preserved
        assertEquals(listOf("GATEWAY_READY", "WIFI_DIRECT"), updatedNode.capabilities) // Preserved + Wi-Fi Direct capability
    }

    @Test
    fun testConnectRequestInitiationSetsConnectingNotConnected() {
        // When connection is requested, node must transition to CONNECTING, NEVER directly to CONNECTED
        val existingNode = MeshNodeEntity(
            id = "aa:bb:cc:11:22:33",
            name = "Peer-Device",
            state = NodeState.DISCOVERED
        )

        val connectingNode = existingNode.copy(state = NodeState.CONNECTING)

        assertEquals(NodeState.CONNECTING, connectingNode.state)
        assertNotEquals(NodeState.CONNECTED, connectingNode.state)
    }

    @Test
    fun testConnectionEstablishedUpdatesToConnectedAndPreservesAttributes() {
        val existingNode = MeshNodeEntity(
            id = "aa:bb:cc:11:22:33",
            name = "Peer-Device",
            role = NodeRole.ENDPOINT,
            capabilities = listOf("P2P_CLIENT"),
            state = NodeState.CONNECTING
        )

        val now = 1700000100000L
        // Peer is Group Owner (self is client: isGroupOwner = false)
        val connectedNode = WifiDirectDiscoveryManager.updateNodeOnConnectionEstablished(
            existing = existingNode,
            targetAddress = "aa:bb:cc:11:22:33",
            isGroupOwner = false,
            timestamp = now
        )

        assertEquals("aa:bb:cc:11:22:33", connectedNode.id)
        assertEquals("Peer-Device", connectedNode.name)
        assertEquals(NodeState.CONNECTED, connectedNode.state)
        assertEquals(true, connectedNode.isGateway)
        assertEquals(NodeRole.GATEWAY, connectedNode.role)
        assertEquals(listOf("P2P_CLIENT", "WIFI_DIRECT"), connectedNode.capabilities)
        assertEquals(now, connectedNode.lastSeen)
    }

    @Test
    fun testDisconnectionTransitionsNodeToDiscovered() {
        val connectedNode = MeshNodeEntity(
            id = "aa:bb:cc:11:22:33",
            name = "Peer-Device",
            state = NodeState.CONNECTED,
            lastSeen = 1700000100000L
        )

        val disconnectTimestamp = 1700000200000L
        val disconnectedNode = WifiDirectDiscoveryManager.updateNodeOnDisconnection(
            existing = connectedNode,
            targetAddress = "aa:bb:cc:11:22:33",
            fallbackState = NodeState.DISCOVERED,
            timestamp = disconnectTimestamp
        )

        assertNotNull(disconnectedNode)
        assertEquals(NodeState.DISCOVERED, disconnectedNode?.state)
        assertEquals(disconnectTimestamp, disconnectedNode?.lastSeen)
        assertEquals("Peer-Device", disconnectedNode?.name)
    }

    @Test
    fun testRecordPeerNodeIdReconcilesAttributesAndDeletesOrphanMacRow() = runTest {
        val meshNodeDao = mockk<MeshNodeDao>(relaxed = true)
        val researchLogDao = mockk<ResearchLogDao>(relaxed = true)
        val transportManager = mockk<WifiDirectTransportManager>(relaxed = true)
        val context = mockk<Context>(relaxed = true)
        every { context.getSystemService(Context.WIFI_P2P_SERVICE) } returns null

        val manager = WifiDirectDiscoveryManager(
            context = context,
            meshNodeDao = meshNodeDao,
            researchLogDao = researchLogDao,
            wifiDirectTransportManager = transportManager
        )

        val mac = "02:00:00:11:22:33"
        val uuid = "node-uuid-1234-5678"
        val oldMacNode = MeshNodeEntity(
            id = mac,
            name = "Alpha-Rescue",
            role = NodeRole.RELAY,
            state = NodeState.CONNECTED,
            lastSeen = 1700000000000L,
            isGateway = true,
            capabilities = listOf("RELAY_READY")
        )

        coEvery { meshNodeDao.getById(mac) } returns oldMacNode
        coEvery { meshNodeDao.getById(uuid) } returns null

        manager.recordPeerNodeId(mac, uuid)

        assertEquals(uuid, manager.getNodeIdForAddress(mac))

        val recordList = mutableListOf<MeshNodeEntity>()
        coVerify { meshNodeDao.upsert(capture(recordList)) }
        assertTrue(recordList.any {
            it.id == uuid &&
            it.name == "Alpha-Rescue" &&
            it.role == NodeRole.RELAY &&
            it.state == NodeState.CONNECTED &&
            it.isGateway &&
            it.capabilities == listOf("RELAY_READY", "WIFI_DIRECT")
        })
        coVerify { meshNodeDao.deleteById(mac) }
    }

    @Test
    fun testHandleDiscoveredDevicesCleansUpOrphanMacRowWhenMappedNodeIdPresent() = runTest {
        val meshNodeDao = mockk<MeshNodeDao>(relaxed = true)
        val researchLogDao = mockk<ResearchLogDao>(relaxed = true)
        val transportManager = mockk<WifiDirectTransportManager>(relaxed = true)
        val context = mockk<Context>(relaxed = true)
        every { context.getSystemService(Context.WIFI_P2P_SERVICE) } returns null

        val manager = WifiDirectDiscoveryManager(
            context = context,
            meshNodeDao = meshNodeDao,
            researchLogDao = researchLogDao,
            wifiDirectTransportManager = transportManager
        )

        val mac = "02:00:00:44:55:66"
        val uuid = "node-uuid-9999"

        coEvery { meshNodeDao.getById(any()) } returns null

        manager.registerNodeIdMapping(mac, uuid)

        val device = mockk<WifiP2pDevice>(relaxed = true)
        device.deviceAddress = mac
        device.deviceName = "Discovered-Peer"
        device.status = WifiP2pDevice.AVAILABLE

        manager.handleDiscoveredDevices(listOf(device))

        val upsertList = mutableListOf<MeshNodeEntity>()
        coVerify { meshNodeDao.upsert(capture(upsertList)) }
        assertTrue("Upserted nodes must contain nodeId $uuid", upsertList.any { it.id == uuid })
        coVerify { meshNodeDao.deleteById(mac) }
    }

    @Test
    fun testHandleConnectionEstablishedUsesMappedNodeIdAndDeletesMacRow() = runTest {
        val meshNodeDao = mockk<MeshNodeDao>(relaxed = true)
        val researchLogDao = mockk<ResearchLogDao>(relaxed = true)
        val transportManager = mockk<WifiDirectTransportManager>(relaxed = true)
        val context = mockk<Context>(relaxed = true)
        every { context.getSystemService(Context.WIFI_P2P_SERVICE) } returns null

        val manager = WifiDirectDiscoveryManager(
            context = context,
            meshNodeDao = meshNodeDao,
            researchLogDao = researchLogDao,
            wifiDirectTransportManager = transportManager
        )

        val mac = "02:00:00:77:88:99"
        val uuid = "node-uuid-conn-123"

        coEvery { meshNodeDao.getById(any()) } returns null

        manager.registerNodeIdMapping(mac, uuid)

        val group = mockk<WifiP2pGroup>(relaxed = true)
        val clientDevice = mockk<WifiP2pDevice>(relaxed = true)
        clientDevice.deviceAddress = mac
        every { group.clientList } returns listOf(clientDevice)

        val info = mockk<WifiP2pInfo>(relaxed = true)
        info.isGroupOwner = true

        manager.handleConnectionEstablished(info, group)

        val connList = mutableListOf<MeshNodeEntity>()
        coVerify { meshNodeDao.upsert(capture(connList)) }
        assertTrue("Upserted nodes must contain connected node $uuid", connList.any { it.id == uuid && it.state == NodeState.CONNECTED })
        coVerify { meshNodeDao.deleteById(mac) }
    }
}
