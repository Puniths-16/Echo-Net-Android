package com.echonet.app

import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import com.echonet.app.data.local.db.dao.MeshNodeDao
import com.echonet.app.data.local.db.dao.ResearchLogDao
import com.echonet.app.data.local.db.entity.MeshNodeEntity
import com.echonet.app.data.local.db.entity.ResearchLogEntity
import com.echonet.app.data.local.mesh.ble.BleAdvertiserManager
import com.echonet.app.data.local.mesh.ble.BleBeaconPayload
import com.echonet.app.data.local.mesh.ble.BleCapabilities
import com.echonet.app.data.local.mesh.ble.BleDiscoveryManager
import com.echonet.app.data.local.mesh.ble.BlePeerAgingEngine
import com.echonet.app.data.model.NodeRole
import com.echonet.app.data.model.NodeState
import io.mockk.*
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class BleSubsystemTest {

    // ==========================================
    // 1. BleBeaconPayload & BleCapabilities Tests
    // ==========================================

    @Test
    fun testBleCapabilitiesBitmaskSerialization() {
        val caps = BleCapabilities(
            wifiDirect = true,
            relay = true,
            batterySaver = false,
            crisisMode = true,
            gateway = false
        )
        // wifiDirect(1) + relay(2) + crisisMode(8) = 11 (0x0B)
        val bitmask = caps.toBitmask()
        assertEquals(0x0B.toByte(), bitmask)

        val restored = BleCapabilities.fromBitmask(bitmask)
        assertTrue(restored.wifiDirect)
        assertTrue(restored.relay)
        assertFalse(restored.batterySaver)
        assertTrue(restored.crisisMode)
        assertFalse(restored.gateway)
    }

    @Test
    fun testBleCapabilitiesAllFlags() {
        val allCaps = BleCapabilities(
            wifiDirect = true,
            relay = true,
            batterySaver = true,
            crisisMode = true,
            gateway = true
        )
        // 1 + 2 + 4 + 8 + 16 = 31 (0x1F)
        val bitmask = allCaps.toBitmask()
        assertEquals(0x1F.toByte(), bitmask)

        val restored = BleCapabilities.fromBitmask(bitmask)
        assertTrue(restored.wifiDirect)
        assertTrue(restored.relay)
        assertTrue(restored.batterySaver)
        assertTrue(restored.crisisMode)
        assertTrue(restored.gateway)
    }

    @Test
    fun testBleBeaconPayloadExactSizeAndRoundtrip() {
        val originalPayload = BleBeaconPayload(
            version = BleBeaconPayload.PROTOCOL_VERSION,
            shortId = "1A2B3C4D",
            capabilities = BleCapabilities(wifiDirect = true, relay = true)
        )

        val bytes = originalPayload.toByteArray()
        // Must be strictly 6 bytes: 1B version + 4B shortId + 1B bitmask
        assertEquals(6, bytes.size)
        assertEquals(0x01.toByte(), bytes[0]) // Version

        val parsed = BleBeaconPayload.parse(bytes)
        assertNotNull(parsed)
        assertEquals(0x01.toByte(), parsed!!.version)
        assertEquals("1A2B3C4D", parsed.shortId)
        assertTrue(parsed.capabilities.wifiDirect)
        assertTrue(parsed.capabilities.relay)
        assertFalse(parsed.capabilities.batterySaver)
    }

    @Test
    fun testBleBeaconPayloadRejectionOfInvalidData() {
        // Null
        assertNull(BleBeaconPayload.parse(null))

        // Too short (< 6 bytes)
        assertNull(BleBeaconPayload.parse(byteArrayOf(0x01, 0x02, 0x03)))

        // Wrong version (e.g., 0x02 instead of 0x01)
        val wrongVersion = byteArrayOf(0x02, 0x1A.toByte(), 0x2B.toByte(), 0x3C.toByte(), 0x4D.toByte(), 0x01)
        assertNull(BleBeaconPayload.parse(wrongVersion))
    }

    @Test
    fun testHexConversionHelpers() {
        val hex = "A1B2C3D4"
        val bytes = BleBeaconPayload.hexStringToByteArray(hex)
        assertEquals(4, bytes.size)
        val restoredHex = BleBeaconPayload.byteArrayToHexString(bytes)
        assertEquals("A1B2C3D4", restoredHex)
    }

    // ==========================================
    // 2. BleAdvertiserManager Tests
    // ==========================================

    @Test
    fun testAdvertiseSettingsModes() {
        mockkConstructor(AdvertiseSettings.Builder::class)
        try {
            var capturedMode = -1
            var capturedTxPower = -1
            every { anyConstructed<AdvertiseSettings.Builder>().setAdvertiseMode(any()) } answers {
                capturedMode = firstArg()
                self as AdvertiseSettings.Builder
            }
            every { anyConstructed<AdvertiseSettings.Builder>().setTxPowerLevel(any()) } answers {
                capturedTxPower = firstArg()
                self as AdvertiseSettings.Builder
            }
            every { anyConstructed<AdvertiseSettings.Builder>().setConnectable(any()) } answers { self as AdvertiseSettings.Builder }
            every { anyConstructed<AdvertiseSettings.Builder>().setTimeout(any()) } answers { self as AdvertiseSettings.Builder }
            every { anyConstructed<AdvertiseSettings.Builder>().build() } answers {
                val s = mockk<AdvertiseSettings>()
                every { s.mode } returns capturedMode
                every { s.txPowerLevel } returns capturedTxPower
                s
            }

            // Battery saver throttles to LOW_POWER
            val throttled = BleAdvertiserManager.buildAdvertiseSettings(isCrisisMode = true, isBatterySaver = true)
            assertEquals(AdvertiseSettings.ADVERTISE_MODE_LOW_POWER, throttled.mode)
            assertEquals(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM, throttled.txPowerLevel)

            // Peacetime normal uses LOW_POWER
            val peacetime = BleAdvertiserManager.buildAdvertiseSettings(isCrisisMode = false, isBatterySaver = false)
            assertEquals(AdvertiseSettings.ADVERTISE_MODE_LOW_POWER, peacetime.mode)

            // Crisis mode unthrottled uses BALANCED and HIGH power
            val crisis = BleAdvertiserManager.buildAdvertiseSettings(isCrisisMode = true, isBatterySaver = false)
            assertEquals(AdvertiseSettings.ADVERTISE_MODE_BALANCED, crisis.mode)
            assertEquals(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH, crisis.txPowerLevel)
        } finally {
            unmockkConstructor(AdvertiseSettings.Builder::class)
        }
    }

    @Test
    fun testAdvertiseDataExcludesDeviceName() {
        mockkConstructor(AdvertiseData.Builder::class)
        try {
            var capturedIncludeName = true
            var capturedIncludeTxPower = true
            var capturedMfgId: Int? = null
            var capturedMfgBytes: ByteArray? = null
            every { anyConstructed<AdvertiseData.Builder>().setIncludeDeviceName(any()) } answers {
                capturedIncludeName = firstArg()
                self as AdvertiseData.Builder
            }
            every { anyConstructed<AdvertiseData.Builder>().setIncludeTxPowerLevel(any()) } answers {
                capturedIncludeTxPower = firstArg()
                self as AdvertiseData.Builder
            }
            every { anyConstructed<AdvertiseData.Builder>().addServiceUuid(any()) } answers { self as AdvertiseData.Builder }
            every { anyConstructed<AdvertiseData.Builder>().addServiceData(any(), any()) } answers { self as AdvertiseData.Builder }
            every { anyConstructed<AdvertiseData.Builder>().addManufacturerData(any(), any()) } answers {
                capturedMfgId = firstArg()
                capturedMfgBytes = secondArg()
                self as AdvertiseData.Builder
            }
            every { anyConstructed<AdvertiseData.Builder>().build() } answers {
                val d = mockk<AdvertiseData>()
                every { d.includeDeviceName } returns capturedIncludeName
                every { d.includeTxPowerLevel } returns capturedIncludeTxPower
                d
            }

            val payload = BleBeaconPayload(
                shortId = "DEADBEEF",
                capabilities = BleCapabilities(relay = true)
            )
            val advData = BleAdvertiserManager.buildAdvertiseData(payload)
            // Device name is excluded from primary advertisement to prevent 31-byte limit overflow
            assertFalse(advData.includeDeviceName)
            assertFalse(advData.includeTxPowerLevel)

            val scanResp = BleAdvertiserManager.buildScanResponse("Crisis-Node-Alpha")
            assertFalse(scanResp.includeDeviceName)
            assertEquals(BleBeaconPayload.ECHO_NET_MANUFACTURER_ID, capturedMfgId)
            assertEquals("Crisis-Node-Alpha", BleBeaconPayload.parseScanResponseName(capturedMfgBytes))
        } finally {
            unmockkConstructor(AdvertiseData.Builder::class)
        }
    }

    @Test
    fun testAdvertiseErrorMapping() {
        assertEquals("ALREADY_STARTED", BleAdvertiserManager.mapAdvertiseError(AdvertiseCallback.ADVERTISE_FAILED_ALREADY_STARTED))
        assertEquals("DATA_TOO_LARGE", BleAdvertiserManager.mapAdvertiseError(AdvertiseCallback.ADVERTISE_FAILED_DATA_TOO_LARGE))
        assertEquals("FEATURE_UNSUPPORTED", BleAdvertiserManager.mapAdvertiseError(AdvertiseCallback.ADVERTISE_FAILED_FEATURE_UNSUPPORTED))
        assertEquals("INTERNAL_ERROR", BleAdvertiserManager.mapAdvertiseError(AdvertiseCallback.ADVERTISE_FAILED_INTERNAL_ERROR))
        assertEquals("TOO_MANY_ADVERTISERS", BleAdvertiserManager.mapAdvertiseError(AdvertiseCallback.ADVERTISE_FAILED_TOO_MANY_ADVERTISERS))
        assertEquals("UNKNOWN_ERROR_99", BleAdvertiserManager.mapAdvertiseError(99))
    }

    // ==========================================
    // 3. BleDiscoveryManager Tests
    // ==========================================

    @Test
    fun testBuildOrUpdateBleNodeNewDiscovered() {
        val timestamp = 1700000000000L
        val caps = BleCapabilities(wifiDirect = true, relay = true, gateway = true)
        val node = BleDiscoveryManager.buildOrUpdateBleNode(
            existing = null,
            shortId = "1A2B3C4D",
            deviceAddress = "02:00:00:11:22:33",
            rssi = -68,
            capabilities = caps,
            timestamp = timestamp
        )

        assertEquals("1A2B3C4D", node.id)
        assertEquals("ECHO-1A2B3C4D", node.name)
        assertEquals(-68, node.signalStrength)
        assertEquals(0.0, node.distance, 0.001) // Truthful: distance is unmeasured
        assertEquals(1, node.hopCount) // 1-hop BLE neighbor
        assertEquals(NodeRole.GATEWAY, node.role)
        assertTrue(node.isGateway)
        assertTrue(node.capabilities.contains("WIFI_DIRECT"))
        assertTrue(node.capabilities.contains("RELAY"))
        assertTrue(node.capabilities.contains("GATEWAY"))
        assertEquals(NodeState.DISCOVERED, node.state)
        assertEquals(timestamp, node.lastSeen)

        val relayOnlyNode = BleDiscoveryManager.buildOrUpdateBleNode(
            existing = null,
            shortId = "5E6F7A8B",
            deviceAddress = "02:00:00:44:55:66",
            rssi = -72,
            capabilities = BleCapabilities(wifiDirect = true, relay = true, gateway = false),
            timestamp = timestamp
        )
        assertEquals(NodeRole.RELAY, relayOnlyNode.role)
        assertFalse(relayOnlyNode.isGateway)
    }

    @Test
    fun testBuildOrUpdateBleNodeRetainsConnectedState() {
        val existing = MeshNodeEntity(
            id = "1A2B3C4D",
            name = "Named-Peer",
            distance = 0.0,
            signalStrength = -80,
            battery = 50,
            hopCount = 1,
            role = NodeRole.ENDPOINT,
            lastSeen = 1699999900000L,
            isGateway = false,
            capabilities = listOf("BLE"),
            state = NodeState.CONNECTED
        )

        val updated = BleDiscoveryManager.buildOrUpdateBleNode(
            existing = existing,
            shortId = "1A2B3C4D",
            deviceAddress = "02:00:00:11:22:33",
            rssi = -62,
            capabilities = BleCapabilities(relay = true),
            timestamp = 1700000000000L
        )

        assertEquals(NodeState.CONNECTED, updated.state) // Does not downgrade active connection
        assertEquals("Named-Peer", updated.name)
        assertEquals(-62, updated.signalStrength) // Real RSSI updated
        assertEquals(0.0, updated.distance, 0.001)
        assertEquals(NodeRole.RELAY, updated.role)
    }

    @Test
    fun testScanErrorMapping() {
        assertEquals("ALREADY_STARTED", BleDiscoveryManager.mapScanError(ScanCallback.SCAN_FAILED_ALREADY_STARTED))
        assertEquals("APPLICATION_REGISTRATION_FAILED", BleDiscoveryManager.mapScanError(ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED))
        assertEquals("INTERNAL_ERROR", BleDiscoveryManager.mapScanError(ScanCallback.SCAN_FAILED_INTERNAL_ERROR))
        assertEquals("FEATURE_UNSUPPORTED", BleDiscoveryManager.mapScanError(ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED))
        assertEquals("UNKNOWN_ERROR_88", BleDiscoveryManager.mapScanError(88))
    }

    // ==========================================
    // 4. BlePeerAgingEngine Tests
    // ==========================================

    @Test
    fun testPeerAgingStateTransitions() {
        val now = 1700000100000L

        // 1. < 30s elapsed -> retains DISCOVERED
        val activeState = BlePeerAgingEngine.evaluateNodeState(
            currentState = NodeState.DISCOVERED,
            lastSeen = now - 15_000L,
            currentTime = now
        )
        assertEquals(NodeState.DISCOVERED, activeState)

        // 2. < 30s elapsed with CONNECTED -> retains CONNECTED
        val connectedState = BlePeerAgingEngine.evaluateNodeState(
            currentState = NodeState.CONNECTED,
            lastSeen = now - 20_000L,
            currentTime = now
        )
        assertEquals(NodeState.CONNECTED, connectedState)

        // 3. 30s to 60s elapsed -> transitions to DEGRADED
        val degradedState = BlePeerAgingEngine.evaluateNodeState(
            currentState = NodeState.DISCOVERED,
            lastSeen = now - 45_000L,
            currentTime = now
        )
        assertEquals(NodeState.DEGRADED, degradedState)

        // 4. >= 60s elapsed -> transitions to OFFLINE
        val offlineState = BlePeerAgingEngine.evaluateNodeState(
            currentState = NodeState.DEGRADED,
            lastSeen = now - 75_000L,
            currentTime = now
        )
        assertEquals(NodeState.OFFLINE, offlineState)
    }

    @Test
    fun testPeerAgingEngineExecution() = runBlocking {
        val now = 1700000100000L
        val mockMeshNodeDao = mockk<MeshNodeDao>(relaxed = true)
        val mockResearchLogDao = mockk<ResearchLogDao>(relaxed = true)

        val freshNode = MeshNodeEntity(
            id = "node-fresh",
            name = "Fresh",
            distance = 0.0,
            signalStrength = -60,
            battery = 80,
            hopCount = 1,
            role = NodeRole.ENDPOINT,
            lastSeen = now - 5_000L,
            state = NodeState.DISCOVERED
        )

        val staleNode = MeshNodeEntity(
            id = "node-stale",
            name = "Stale",
            distance = 0.0,
            signalStrength = -75,
            battery = 40,
            hopCount = 1,
            role = NodeRole.ENDPOINT,
            lastSeen = now - 35_000L, // 35s -> should age to DEGRADED
            state = NodeState.DISCOVERED
        )

        val expiredNode = MeshNodeEntity(
            id = "node-expired",
            name = "Expired",
            distance = 0.0,
            signalStrength = -85,
            battery = 20,
            hopCount = 1,
            role = NodeRole.ENDPOINT,
            lastSeen = now - 70_000L, // 70s -> should age to OFFLINE
            state = NodeState.DEGRADED
        )

        coEvery { mockMeshNodeDao.getAllNodes() } returns flowOf(listOf(freshNode, staleNode, expiredNode))

        val engine = BlePeerAgingEngine(mockMeshNodeDao, mockResearchLogDao)
        engine.performAging(now)

        // freshNode unchanged -> upsert not called for it
        coVerify(exactly = 0) { mockMeshNodeDao.upsert(match { it.id == "node-fresh" }) }

        // staleNode aged to DEGRADED
        coVerify(exactly = 1) {
            mockMeshNodeDao.upsert(match { it.id == "node-stale" && it.state == NodeState.DEGRADED })
        }

        // expiredNode aged to OFFLINE
        coVerify(exactly = 1) {
            mockMeshNodeDao.upsert(match { it.id == "node-expired" && it.state == NodeState.OFFLINE })
        }

        // Research logs recorded
        coVerify(atLeast = 2) { mockResearchLogDao.insert(any()) }
    }
}
