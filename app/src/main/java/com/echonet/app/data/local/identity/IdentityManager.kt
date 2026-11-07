package com.echonet.app.data.local.identity

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.echonet.app.data.model.DeviceIdentity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.*
import java.security.spec.ECGenParameterSpec
import java.util.UUID
import javax.crypto.KeyAgreement
import javax.inject.Inject
import javax.inject.Singleton

private val Context.identityDataStore: DataStore<Preferences> by preferencesDataStore(name = "echo_net_identity")

/**
 * Manages this device's cryptographic identity.
 * - Generates ECDH key pair on first launch
 * - Stores private key in Android Keystore (hardware-backed when available)
 * - Stores public key + device ID in DataStore
 * - Provides identity for mesh network participation
 */
@Singleton
open class IdentityManager @Inject constructor(
    @ApplicationContext private val context: Context?
) {
    constructor() : this(null)

    private object Keys {
        val DEVICE_ID = stringPreferencesKey("device_id")
        val NODE_NAME = stringPreferencesKey("node_name")
        val PUBLIC_KEY = stringPreferencesKey("public_key_b64")
        val CREATED_AT = longPreferencesKey("created_at")
        val ONBOARDING_COMPLETE = booleanPreferencesKey("onboarding_complete")
    }

    companion object {
        private const val KEYSTORE_ALIAS = "echo_net_identity_key"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    }

    /**
     * Flow of the current device identity. Null if not yet initialized.
     */
    val identity: Flow<DeviceIdentity?> = kotlinx.coroutines.flow.flow {
        val ctx = context
        if (ctx != null) {
            ctx.identityDataStore.data.collect { prefs ->
                val deviceId = prefs[Keys.DEVICE_ID] ?: return@collect
                val nodeName = prefs[Keys.NODE_NAME] ?: return@collect
                val pubKeyB64 = prefs[Keys.PUBLIC_KEY] ?: return@collect
                val createdAt = prefs[Keys.CREATED_AT] ?: System.currentTimeMillis()

                val publicKey = android.util.Base64.decode(pubKeyB64, android.util.Base64.NO_WRAP)
                emit(DeviceIdentity(deviceId, nodeName, publicKey, createdAt))
            }
        } else {
            emit(null)
        }
    }

    /**
     * Whether onboarding has been completed.
     */
    val isOnboardingComplete: Flow<Boolean> = kotlinx.coroutines.flow.flow {
        val ctx = context
        if (ctx != null) {
            ctx.identityDataStore.data.collect { prefs ->
                emit(prefs[Keys.ONBOARDING_COMPLETE] ?: false)
            }
        } else {
            emit(false)
        }
    }

    /**
     * Initialize identity with the given node name.
     * Generates ECDH key pair and persists everything.
     */
    suspend fun initializeIdentity(nodeName: String): DeviceIdentity {
        val ctx = context ?: throw IllegalStateException("Context required")
        val deviceId = UUID.randomUUID().toString()
        val keyPair = generateECDHKeyPair()
        val publicKeyBytes = keyPair.public.encoded
        val now = System.currentTimeMillis()

        val pubKeyB64 = android.util.Base64.encodeToString(publicKeyBytes, android.util.Base64.NO_WRAP)

        ctx.identityDataStore.edit { prefs ->
            prefs[Keys.DEVICE_ID] = deviceId
            prefs[Keys.NODE_NAME] = nodeName.uppercase()
            prefs[Keys.PUBLIC_KEY] = pubKeyB64
            prefs[Keys.CREATED_AT] = now
        }

        // Store private key in Android Keystore
        storePrivateKeyInKeystore(keyPair.private)

        return DeviceIdentity(deviceId, nodeName.uppercase(), publicKeyBytes, now)
    }

    /**
     * Mark onboarding as complete.
     */
    suspend fun completeOnboarding() {
        context?.identityDataStore?.edit { prefs ->
            prefs[Keys.ONBOARDING_COMPLETE] = true
        }
    }

    /**
     * Update the node name.
     */
    suspend fun updateNodeName(name: String) {
        context?.identityDataStore?.edit { prefs ->
            prefs[Keys.NODE_NAME] = name.uppercase()
        }
    }

    /**
     * Get the current identity synchronously (blocks until available).
     */
    suspend fun getIdentitySync(): DeviceIdentity? = identity.first()

    /**
     * Get the device ID or "unknown" if not initialized.
     */
    open suspend fun getDeviceId(): String {
        val ctx = context ?: return "unknown"
        return ctx.identityDataStore.data.first()[Keys.DEVICE_ID] ?: "unknown"
    }

    /**
     * Get the node name or "UNKNOWN" if not initialized.
     */
    open suspend fun getNodeName(): String {
        val ctx = context ?: return "UNKNOWN"
        return ctx.identityDataStore.data.first()[Keys.NODE_NAME] ?: "UNKNOWN"
    }

    /**
     * Perform ECDH key agreement with a peer's public key to derive a shared secret.
     */
    fun deriveSharedSecret(peerPublicKeyBytes: ByteArray): ByteArray? {
        return try {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val privateKey = keyStore.getKey(KEYSTORE_ALIAS, null) as? PrivateKey ?: return null

            val keyFactory = KeyFactory.getInstance("EC")
            val peerPublicKey = keyFactory.generatePublic(
                java.security.spec.X509EncodedKeySpec(peerPublicKeyBytes)
            )

            val keyAgreement = KeyAgreement.getInstance("ECDH")
            keyAgreement.init(privateKey)
            keyAgreement.doPhase(peerPublicKey, true)
            keyAgreement.generateSecret()
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Generate an ECDH key pair using secp256r1 curve.
     */
    private fun generateECDHKeyPair(): KeyPair {
        return try {
            // Try Android Keystore first (hardware-backed)
            val kpg = KeyPairGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_EC,
                KEYSTORE_PROVIDER
            )
            kpg.initialize(
                KeyGenParameterSpec.Builder(
                    KEYSTORE_ALIAS,
                    KeyProperties.PURPOSE_AGREE_KEY
                )
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .build()
            )
            kpg.generateKeyPair()
        } catch (e: Exception) {
            // Fallback to software key generation
            val kpg = KeyPairGenerator.getInstance("EC")
            kpg.initialize(ECGenParameterSpec("secp256r1"))
            kpg.generateKeyPair()
        }
    }

    /**
     * Store private key in Android Keystore for hardware-backed protection.
     * Note: If key was generated directly in Keystore, this is a no-op.
     */
    private fun storePrivateKeyInKeystore(privateKey: PrivateKey) {
        // If the key was generated in Keystore, it's already stored
        // This is a safety check for the fallback case
        try {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            if (!keyStore.containsAlias(KEYSTORE_ALIAS)) {
                // Key was generated in software, store it
                val entry = KeyStore.PrivateKeyEntry(privateKey, null)
                keyStore.setEntry(KEYSTORE_ALIAS, entry, null)
            }
        } catch (e: Exception) {
            // Keystore storage failed, key remains in memory only
            e.printStackTrace()
        }
    }
}
