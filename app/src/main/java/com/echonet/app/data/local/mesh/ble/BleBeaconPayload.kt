package com.echonet.app.data.local.mesh.ble

import android.os.ParcelUuid
import java.util.UUID

/**
 * Capability bitmask representation for ECHO-NET BLE beacons.
 * Total size: 1 byte (bits 0..5 used, bits 6..7 reserved).
 */
data class BleCapabilities(
    val wifiDirect: Boolean = false,
    val relay: Boolean = false,
    val batterySaver: Boolean = false,
    val crisisMode: Boolean = false,
    val gateway: Boolean = false,
    val rescueTeam: Boolean = false
) {
    fun toBitmask(): Byte {
        var mask = 0
        if (wifiDirect) mask = mask or CAP_WIFI_DIRECT
        if (relay) mask = mask or CAP_RELAY
        if (batterySaver) mask = mask or CAP_BATTERY_SAVER
        if (crisisMode) mask = mask or CAP_CRISIS_MODE
        if (gateway) mask = mask or CAP_GATEWAY
        if (rescueTeam) mask = mask or CAP_RESCUE_TEAM
        return (mask and 0x3F).toByte()
    }

    companion object {
        const val CAP_WIFI_DIRECT = 0x01
        const val CAP_RELAY = 0x02
        const val CAP_BATTERY_SAVER = 0x04
        const val CAP_CRISIS_MODE = 0x08
        const val CAP_GATEWAY = 0x10
        const val CAP_RESCUE_TEAM = 0x20

        fun fromBitmask(mask: Byte): BleCapabilities {
            val m = mask.toInt()
            return BleCapabilities(
                wifiDirect = (m and CAP_WIFI_DIRECT) != 0,
                relay = (m and CAP_RELAY) != 0,
                batterySaver = (m and CAP_BATTERY_SAVER) != 0,
                crisisMode = (m and CAP_CRISIS_MODE) != 0,
                gateway = (m and CAP_GATEWAY) != 0,
                rescueTeam = (m and CAP_RESCUE_TEAM) != 0
            )
        }
    }
}

/**
 * 6-byte Service Data payload for ECHO-NET BLE beacons.
 * - Byte 0: Protocol Version (0x01)
 * - Bytes 1..4: Short Identifier (4 bytes / 8 hex characters from SHA-256 public key fingerprint)
 * - Byte 5: Capability Bitmask (1 byte)
 */
data class BleBeaconPayload(
    val version: Byte = PROTOCOL_VERSION,
    val shortId: String, // 8 uppercase hex characters (4 bytes)
    val capabilities: BleCapabilities
) {
    fun toByteArray(): ByteArray {
        val shortIdBytes = hexStringToByteArray(shortId)
        val result = ByteArray(6)
        result[0] = version
        System.arraycopy(shortIdBytes, 0, result, 1, 4)
        result[5] = capabilities.toBitmask()
        return result
    }

    companion object {
        const val PROTOCOL_VERSION: Byte = 0x01
        val ECHO_NET_SERVICE_UUID: UUID = UUID.fromString("0000EC00-0000-1000-8000-00805F9B34FB")
        val ECHO_NET_PARCEL_UUID: ParcelUuid = ParcelUuid(ECHO_NET_SERVICE_UUID)

        fun parse(bytes: ByteArray?): BleBeaconPayload? {
            if (bytes == null || bytes.size < 6) return null
            val version = bytes[0]
            if (version != PROTOCOL_VERSION) return null
            val shortIdBytes = bytes.copyOfRange(1, 5)
            val shortId = byteArrayToHexString(shortIdBytes)
            val capabilities = BleCapabilities.fromBitmask(bytes[5])
            return BleBeaconPayload(version, shortId, capabilities)
        }

        fun hexStringToByteArray(s: String): ByteArray {
            val clean = s.trim().replace(":", "").take(8).padStart(8, '0')
            val data = ByteArray(4)
            for (i in 0 until 4) {
                val index = i * 2
                data[i] = clean.substring(index, index + 2).toInt(16).toByte()
            }
            return data
        }

        fun byteArrayToHexString(bytes: ByteArray): String {
            return bytes.take(4).joinToString("") { "%02X".format(it) }
        }
    }
}
