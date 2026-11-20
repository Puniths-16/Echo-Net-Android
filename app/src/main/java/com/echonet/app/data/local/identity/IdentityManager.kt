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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import java.security.*
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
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

    private val _inMemoryIdentity = MutableStateFlow<DeviceIdentity?>(null)
    private val _inMemoryOnboarding = MutableStateFlow(false)
    private var cachedPrivateKey: PrivateKey? = null

    /**
     * Flow of the current device identity. Null if not yet initialized.
     */
    val identity: Flow<DeviceIdentity?> = flow {
        val ctx = context
        if (ctx != null) {
            ctx.identityDataStore.data
                .catch { emit(emptyPreferences()) }
                .collect { prefs ->
                    val deviceId = prefs[Keys.DEVICE_ID]
                    val nodeName = prefs[Keys.NODE_NAME]
                    val pubKeyB64 = prefs[Keys.PUBLIC_KEY]
                    if (deviceId == null || nodeName == null || pubKeyB64 == null) {
                        emit(null)
                        return@collect
                    }
                    val createdAt = prefs[Keys.CREATED_AT] ?: System.currentTimeMillis()

                    val publicKey = try {
                        Base64.getDecoder().decode(pubKeyB64)
                    } catch (e: Exception) {
                        emit(null)
                        return@collect
                    }
                    emit(DeviceIdentity(deviceId, nodeName, publicKey, createdAt))
                }
        } else {
            emitAll(_inMemoryIdentity)
        }
    }

    /**
     * Whether onboarding has been completed.
     */
    val isOnboardingComplete: Flow<Boolean> = flow {
        val ctx = context
        if (ctx != null) {
            ctx.identityDataStore.data
                .catch { emit(emptyPreferences()) }
                .collect { prefs ->
                    emit(prefs[Keys.ONBOARDING_COMPLETE] ?: false)
                }
        } else {
            emitAll(_inMemoryOnboarding)
        }
    }

    /**
     * Initialize identity with the given node name.
     * Generates ECDH key pair and persists everything.
     */
    suspend fun initializeIdentity(nodeName: String): DeviceIdentity {
        val deviceId = UUID.randomUUID().toString()
        val keyPair = generateECDHKeyPair()
        val publicKeyBytes = keyPair.public.encoded
        val now = System.currentTimeMillis()
        val exactName = nodeName.trim()

        cachedPrivateKey = keyPair.private

        val ctx = context
        if (ctx != null) {
            val pubKeyB64 = Base64.getEncoder().encodeToString(publicKeyBytes)
            ctx.identityDataStore.edit { prefs ->
                prefs[Keys.DEVICE_ID] = deviceId
                prefs[Keys.NODE_NAME] = exactName
                prefs[Keys.PUBLIC_KEY] = pubKeyB64
                prefs[Keys.CREATED_AT] = now
            }
            storePrivateKeyInKeystore(keyPair.private)
        }

        val identityObj = DeviceIdentity(deviceId, exactName, publicKeyBytes, now)
        _inMemoryIdentity.value = identityObj
        return identityObj
    }

    /**
     * Mark onboarding as complete.
     */
    suspend fun completeOnboarding() {
        val ctx = context
        if (ctx != null) {
            ctx.identityDataStore.edit { prefs ->
                prefs[Keys.ONBOARDING_COMPLETE] = true
            }
        }
        _inMemoryOnboarding.value = true
    }

    /**
     * Update the node name.
     */
    suspend fun updateNodeName(name: String) {
        val exactName = name.trim()
        val ctx = context
        if (ctx != null) {
            ctx.identityDataStore.edit { prefs ->
                prefs[Keys.NODE_NAME] = exactName
            }
        }
        _inMemoryIdentity.value = _inMemoryIdentity.value?.copy(nodeName = exactName)
    }

    /**
     * Get the current identity synchronously (blocks until available).
     */
    suspend fun getIdentitySync(): DeviceIdentity? = identity.first()

    /**
     * Get the device ID or "unknown" if not initialized.
     */
    open suspend fun getDeviceId(): String {
        val ctx = context
        if (ctx != null) {
            return ctx.identityDataStore.data.first()[Keys.DEVICE_ID]
                ?: _inMemoryIdentity.value?.deviceId
                ?: "unknown"
        }
        return _inMemoryIdentity.value?.deviceId ?: "unknown"
    }

    /**
     * Get the node name or "UNKNOWN" if not initialized.
     */
    open suspend fun getNodeName(): String {
        val ctx = context
        if (ctx != null) {
            return ctx.identityDataStore.data.first()[Keys.NODE_NAME]
                ?: _inMemoryIdentity.value?.nodeName
                ?: "UNKNOWN"
        }
        return _inMemoryIdentity.value?.nodeName ?: "UNKNOWN"
    }

    /**
     * Returns an 8-character uppercase hex short identifier derived from SHA-256(publicKey)
     * (first 4 bytes), or fallback from deviceId hex characters when publicKey is unavailable.
     */
    open suspend fun getShortId(): String {
        val id = getIdentitySync()
        val pubKey = id?.publicKey
        if (pubKey != null && pubKey.isNotEmpty()) {
            val digest = MessageDigest.getInstance("SHA-256").digest(pubKey)
            return digest.take(4).joinToString("") { "%02X".format(it) }
        }
        val devId = id?.deviceId ?: getDeviceId()
        val hexOnly = devId.filter { it.lowercaseChar() in '0'..'9' || it.lowercaseChar() in 'a'..'f' }
        return hexOnly.take(8).padEnd(8, '0').uppercase()
    }

    /**
     * Perform ECDH key agreement with a peer's public key to derive a shared secret.
     */
    open fun deriveSharedSecret(peerPublicKeyBytes: ByteArray): ByteArray? {
        return try {
            val privateKey = getPrivateKey() ?: return null

            val keyFactory = KeyFactory.getInstance("EC")
            val peerPublicKey = keyFactory.generatePublic(
                X509EncodedKeySpec(peerPublicKeyBytes)
            )

            val keyAgreement = KeyAgreement.getInstance("ECDH")
            keyAgreement.init(privateKey)
            keyAgreement.doPhase(peerPublicKey, true)
            keyAgreement.generateSecret()
        } catch (e: Exception) {
            null
        }
    }

    private fun getPrivateKey(): PrivateKey? {
        try {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val key = keyStore.getKey(KEYSTORE_ALIAS, null) as? PrivateKey
            if (key != null) return key
        } catch (_: Throwable) {
            // AndroidKeyStore unavailable or failed; fall back to cached software key
        }
        return cachedPrivateKey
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
        } catch (_: Throwable) {
            // Fallback to software key generation (NIST P-256)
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
        } catch (_: Throwable) {
            // Keystore storage failed, key remains in memory only
        }
    }
}
