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
            return digest.take(4).joinToString("") { "%02x".format(it) }.uppercase()
        }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DeviceIdentity) return false
        return deviceId == other.deviceId
    }

    override fun hashCode(): Int = deviceId.hashCode()
}
