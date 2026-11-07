package com.echonet.app.data.local.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.echonet.app.data.model.TrustState

@Entity(tableName = "peer_identities")
data class PeerIdentityEntity(
    @PrimaryKey
    val deviceId: String,
    val nodeName: String,
    val publicKey: ByteArray,
    val sessionKey: ByteArray? = null,
    val firstSeen: Long = System.currentTimeMillis(),
    val lastSeen: Long = System.currentTimeMillis(),
    val trusted: Boolean = false,
    val trustState: TrustState = TrustState.UNVERIFIED,
    val keyExchangeComplete: Boolean = false
) {
    /**
     * 8-hex character public key fingerprint (SHA-256 first 4 bytes).
     */
    val fingerprint: String
        get() {
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(publicKey)
            return digest.take(4).joinToString("") { "%02X".format(it) }
        }

    /**
     * Formatted fingerprint grouped as "XXXX-XXXX".
     */
    val formattedFingerprint: String
        get() = if (fingerprint.length >= 8) {
            "${fingerprint.substring(0, 4)}-${fingerprint.substring(4, 8)}"
        } else {
            fingerprint
        }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PeerIdentityEntity) return false
        return deviceId == other.deviceId &&
                nodeName == other.nodeName &&
                publicKey.contentEquals(other.publicKey) &&
                (sessionKey?.contentEquals(other.sessionKey) ?: (other.sessionKey == null)) &&
                firstSeen == other.firstSeen &&
                lastSeen == other.lastSeen &&
                trusted == other.trusted &&
                trustState == other.trustState &&
                keyExchangeComplete == other.keyExchangeComplete
    }

    override fun hashCode(): Int {
        var result = deviceId.hashCode()
        result = 31 * result + nodeName.hashCode()
        result = 31 * result + publicKey.contentHashCode()
        result = 31 * result + (sessionKey?.contentHashCode() ?: 0)
        result = 31 * result + firstSeen.hashCode()
        result = 31 * result + lastSeen.hashCode()
        result = 31 * result + trusted.hashCode()
        result = 31 * result + trustState.hashCode()
        result = 31 * result + keyExchangeComplete.hashCode()
        return result
    }
}
