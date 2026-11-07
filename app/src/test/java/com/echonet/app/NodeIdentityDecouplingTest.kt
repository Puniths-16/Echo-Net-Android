package com.echonet.app

import android.net.wifi.p2p.WifiP2pDevice
import com.echonet.app.data.local.db.entity.MeshNodeEntity
import com.echonet.app.data.local.mesh.WifiDirectDiscoveryManager
import com.echonet.app.data.model.NodeRole
import com.echonet.app.data.model.NodeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.util.UUID

class NodeIdentityDecouplingTest {

    @Test
    fun testBuildMeshNodeWithEchoNetNodeIdUsesCryptographicNodeId() {
        val hardwareMac = "02:00:00:11:22:33"
        val cryptographicNodeId = UUID.randomUUID().toString()

        val node = WifiDirectDiscoveryManager.buildOrUpdateMeshNode(
            existing = null,
            deviceAddress = hardwareMac,
            deviceName = "Rescue-Node-1",
            deviceStatus = WifiP2pDevice.AVAILABLE,
            echoNetNodeId = cryptographicNodeId
        )

        // Node ID MUST be the cryptographic UUID, decoupled from the hardware MAC address
        assertEquals(cryptographicNodeId, node.id)
        assertNotEquals(hardwareMac, node.id)
        assertEquals("Rescue-Node-1", node.name)
        assertEquals(NodeState.DISCOVERED, node.state)
    }

    @Test
    fun testBuildMeshNodeFallbackToDeviceAddressWhenNoNodeId() {
        val hardwareMac = "02:00:00:44:55:66"

        // When echoNetNodeId is not yet negotiated (pre-HELLO), fallback to hardware address safely
        val node = WifiDirectDiscoveryManager.buildOrUpdateMeshNode(
            existing = null,
            deviceAddress = hardwareMac,
            deviceName = "Pre-Handshake-Node",
            deviceStatus = WifiP2pDevice.AVAILABLE,
            echoNetNodeId = null
        )

        assertEquals(hardwareMac, node.id)
    }

    @Test
    fun testExistingNodePreservesCryptographicIdWhenUpdated() {
        val cryptographicNodeId = "persistent-uuid-node-alpha"
        val initialMac = "02:00:00:aa:bb:cc"

        val existingNode = MeshNodeEntity(
            id = cryptographicNodeId,
            name = "NodeAlpha",
            distance = 0.0,
            signalStrength = 0,
            battery = 0,
            hopCount = 1,
            role = NodeRole.ENDPOINT,
            lastSeen = 1000L,
            isGateway = false,
            state = NodeState.DISCOVERED
        )

        // Radio MAC address rotates (common in Android Wi-Fi / BLE privacy)
        val rotatedMac = "02:00:00:dd:ee:ff"
        val updatedNode = WifiDirectDiscoveryManager.buildOrUpdateMeshNode(
            existing = existingNode,
            deviceAddress = rotatedMac,
            deviceName = "NodeAlpha",
            deviceStatus = WifiP2pDevice.CONNECTED,
            timestamp = 2000L
        )

        // Persistent identity must remain stable across hardware address changes
        assertEquals(cryptographicNodeId, updatedNode.id)
        assertNotEquals(rotatedMac, updatedNode.id)
        assertEquals(NodeState.CONNECTED, updatedNode.state)
        assertEquals(2000L, updatedNode.lastSeen)
    }

    @Test
    fun testRotatedMacResolvesToSameNodeIdViaExplicitParameter() {
        val cryptoId = UUID.randomUUID().toString()
        val macSession1 = "02:11:22:33:44:55"
        val macSession2 = "02:99:88:77:66:55" // Randomised / rotated address

        val nodeSession1 = WifiDirectDiscoveryManager.buildOrUpdateMeshNode(
            existing = null,
            deviceAddress = macSession1,
            deviceName = "PeerNode",
            deviceStatus = WifiP2pDevice.AVAILABLE,
            echoNetNodeId = cryptoId
        )

        val nodeSession2 = WifiDirectDiscoveryManager.buildOrUpdateMeshNode(
            existing = null,
            deviceAddress = macSession2,
            deviceName = "PeerNode",
            deviceStatus = WifiP2pDevice.AVAILABLE,
            echoNetNodeId = cryptoId
        )

        assertEquals(cryptoId, nodeSession1.id)
        assertEquals(cryptoId, nodeSession2.id)
        assertEquals(nodeSession1.id, nodeSession2.id)
    }
}
