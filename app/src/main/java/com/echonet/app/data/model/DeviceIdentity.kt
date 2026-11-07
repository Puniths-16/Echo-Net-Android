package com.echonet.app.data.model

/**
 * Represents this device's unique identity in the mesh network.
 * Generated on first launch and persisted permanently.
 */
data class DeviceIdentity(
    val deviceId: String,
    val nodeName: String,
    val publicKey: ByteArray,
    val createdAt: Long = System.currentTimeMillis()
) {
    /**
     * Short fingerprint of the public key for display/verification.
     * Shows first 8 hex chars of SHA-256 hash.
     */
    val fingerprint: String
        get() {
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(publicKey)
            return digest.take(4).joinToString("") { "%02X".format(it) }
        }

    /**
     * Stable short identifier for mesh routing, UI badges, and emergency display.
     * Tied directly to the cryptographic public key fingerprint.
     */
    val shortId: String
        get() = fingerprint

    /**
     * Formatted fingerprint grouped in 4-character blocks (e.g. "A1B2-C3D4")
     * for high-stress out-of-band visual verification.
     */
    val formattedFingerprint: String
        get() = if (fingerprint.length >= 8) {
            "${fingerprint.substring(0, 4)}-${fingerprint.substring(4, 8)}"
        } else {
            fingerprint
        }

    val publicKeyBase64: String
        get() = java.util.Base64.getEncoder().encodeToString(publicKey)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DeviceIdentity) return false
        return deviceId == other.deviceId &&
                nodeName == other.nodeName &&
                publicKey.contentEquals(other.publicKey) &&
                createdAt == other.createdAt
    }

    override fun hashCode(): Int {
        var result = deviceId.hashCode()
        result = 31 * result + nodeName.hashCode()
        result = 31 * result + publicKey.contentHashCode()
        result = 31 * result + createdAt.hashCode()
        return result
    }
}
