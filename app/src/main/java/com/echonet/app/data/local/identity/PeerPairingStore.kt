package com.echonet.app.data.local.identity

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Remembers previously connected & user-accepted peers keyed by cryptographic deviceId -> SHA-256(publicKey).
 *
 * - Unknown peers require explicit user approval (`Accept` / `Decline`) before entering CONNECTED.
 * - Previously accepted peers auto-approve and auto-reconnect ONLY if their public key matches
 *   and they were not manually disconnected by the user during the current session.
 * - Keeps Zero-Trust identity verification (`TrustState.VERIFIED`) strictly separate from pairing memory.
 */
@Singleton
open class PeerPairingStore @Inject constructor(
    @ApplicationContext private val context: Context?
) {
    constructor() : this(null)

    private val inMemoryPairedKeys = ConcurrentHashMap<String, String>()
    private val manuallyDisconnectedPeers = ConcurrentHashMap<String, Long>()

    private val prefs by lazy {
        context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    init {
        loadPersistedPairs()
    }

    private fun loadPersistedPairs() {
        val p = prefs ?: return
        p.all.forEach { (key, value) ->
            if (key.startsWith(KEY_PREFIX) && value is String && value.isNotBlank()) {
                val deviceId = key.removePrefix(KEY_PREFIX)
                inMemoryPairedKeys[deviceId] = value
            }
        }
    }

    open fun rememberPairedPeer(deviceId: String, publicKeyBytes: ByteArray) {
        if (deviceId.isBlank() || publicKeyBytes.isEmpty()) return
        val keyHash = hashPublicKey(publicKeyBytes)
        inMemoryPairedKeys[deviceId] = keyHash
        manuallyDisconnectedPeers.remove(deviceId)
        prefs?.edit()?.putString("$KEY_PREFIX$deviceId", keyHash)?.apply()
    }

    open fun isPreviouslyPaired(deviceId: String): Boolean {
        if (deviceId.isBlank()) return false
        if (inMemoryPairedKeys.containsKey(deviceId)) return true
        val persisted = prefs?.getString("$KEY_PREFIX$deviceId", null)
        if (!persisted.isNullOrBlank()) {
            inMemoryPairedKeys[deviceId] = persisted
            return true
        }
        return false
    }

    open fun isPairedWithMatchingKey(deviceId: String, publicKeyBytes: ByteArray): Boolean {
        if (deviceId.isBlank() || publicKeyBytes.isEmpty()) return false
        val savedHash = inMemoryPairedKeys[deviceId]
            ?: prefs?.getString("$KEY_PREFIX$deviceId", null)?.also {
                inMemoryPairedKeys[deviceId] = it
            }
            ?: return false
        return savedHash.equals(hashPublicKey(publicKeyBytes), ignoreCase = true)
    }

    open fun forgetPeer(deviceId: String) {
        if (deviceId.isBlank()) return
        inMemoryPairedKeys.remove(deviceId)
        manuallyDisconnectedPeers.remove(deviceId)
        prefs?.edit()?.remove("$KEY_PREFIX$deviceId")?.apply()
    }

    open fun markManuallyDisconnected(deviceId: String, timestamp: Long = System.currentTimeMillis()) {
        if (deviceId.isBlank()) return
        manuallyDisconnectedPeers[deviceId] = timestamp
    }

    open fun clearManualDisconnect(deviceId: String) {
        if (deviceId.isBlank()) return
        manuallyDisconnectedPeers.remove(deviceId)
    }

    open fun clearAllManualDisconnects() {
        manuallyDisconnectedPeers.clear()
    }

    open fun isAutoReconnectSuppressed(deviceId: String): Boolean {
        return manuallyDisconnectedPeers.containsKey(deviceId)
    }

    companion object {
        private const val PREFS_NAME = "echo_net_paired_peers"
        private const val KEY_PREFIX = "pair_"

        fun hashPublicKey(publicKeyBytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(publicKeyBytes)
            return digest.joinToString("") { "%02X".format(it) }
        }
    }
}
