package com.echonet.app.data.local.identity

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.echonet.app.data.local.datastore.PersistedResponderState
import com.echonet.app.data.local.datastore.PreferencesManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

data class ResponderSession(
    val isVerifiedRescueTeam: Boolean = false,
    val responderLabel: String = "Citizen",
    val credentialId: String = "",
    val activatedAt: Long? = null
) {
    val roleBadgeText: String
        get() = if (isVerifiedRescueTeam) "TEST RESCUE TEAM" else "CITIZEN / RELAY"
}

sealed class ResponderActivationResult {
    data class Success(val session: ResponderSession) : ResponderActivationResult()
    data class Failure(val reason: String) : ResponderActivationResult()
}

data class AckSignatureBundle(
    val responderPublicKeyB64: String,
    val responderCredentialType: String,
    val responderSignatureB64: String
)

/**
 * Offline cryptographic responder credential manager.
 *
 * Security design:
 * - Embeds ONLY the test-issuer ECDSA (NIST P-256) verification public key (never the private key).
 * - Entering the prototype test passcode maps to the pre-signed issuer certificate and genuinely
 *   verifies the ECDSA SHA256withECDSA signature before unlocking the TEST RESCUE TEAM role.
 * - Maintains a dedicated device ECDSA signing keypair (AndroidKeyStore with software fallback for
 *   unit tests) to sign every SOS Acknowledgement packet emitted by this responder device.
 */
@Singleton
open class ResponderAuthManager @Inject constructor(
    @ApplicationContext private val context: Context?,
    private val preferencesManager: PreferencesManager?
) {
    constructor() : this(null, null)

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val _session = MutableStateFlow(ResponderSession())
    val session: StateFlow<ResponderSession> = _session.asStateFlow()

    @Volatile
    private var cachedSigningKeyPair: KeyPair? = null

    init {
        preferencesManager?.let { prefs ->
            scope.launch {
                prefs.responderState.collect { persisted ->
                    if (persisted.isVerifiedRescueTeam) {
                        _session.value = ResponderSession(
                            isVerifiedRescueTeam = true,
                            responderLabel = persisted.responderLabel.ifBlank { DEFAULT_RESPONDER_LABEL },
                            credentialId = persisted.credentialId.ifBlank { DEFAULT_CREDENTIAL_ID },
                            activatedAt = persisted.activatedAt
                        )
                    } else {
                        _session.value = ResponderSession()
                    }
                }
            }
        }
    }

    open fun isVerifiedRescueTeam(): Boolean = _session.value.isVerifiedRescueTeam

    open fun currentResponderLabel(): String =
        if (_session.value.isVerifiedRescueTeam) _session.value.responderLabel else "Citizen"

    /**
     * Verifies a prototype responder activation passcode or signed certificate token offline.
     */
    suspend fun activateWithPasscode(
        passcodeOrToken: String,
        customUnitLabel: String? = null
    ): ResponderActivationResult {
        val cleaned = passcodeOrToken.trim()
        if (cleaned.isBlank()) {
            return ResponderActivationResult.Failure("Enter a valid test responder passcode or signed token.")
        }

        val (payload, signatureB64, resolvedLabel) = when {
            cleaned.equals(TEST_PASSCODE, ignoreCase = true) -> {
                Triple(
                    SIGNED_TEST_CERT_PAYLOAD,
                    SIGNED_TEST_CERT_SIGNATURE_B64,
                    customUnitLabel?.trim()?.takeIf { it.isNotBlank() } ?: DEFAULT_RESPONDER_LABEL
                )
            }
            cleaned.contains("::") -> {
                val parts = cleaned.split("::", limit = 2)
                Triple(
                    parts[0].trim(),
                    parts[1].trim(),
                    customUnitLabel?.trim()?.takeIf { it.isNotBlank() } ?: DEFAULT_RESPONDER_LABEL
                )
            }
            else -> {
                return ResponderActivationResult.Failure(
                    "Invalid test passcode or malformed signed responder token."
                )
            }
        }

        if (!verifyIssuerSignature(payload, signatureB64)) {
            return ResponderActivationResult.Failure(
                "ECDSA signature verification failed against issuer public key."
            )
        }

        if (!payload.contains(CREDENTIAL_TYPE_TEST_RESCUE)) {
            return ResponderActivationResult.Failure(
                "Credential does not grant TEST_RESCUE_TEAM capability."
            )
        }

        val now = System.currentTimeMillis()
        val newSession = ResponderSession(
            isVerifiedRescueTeam = true,
            responderLabel = resolvedLabel,
            credentialId = DEFAULT_CREDENTIAL_ID,
            activatedAt = now
        )
        _session.value = newSession
        preferencesManager?.setResponderState(
            PersistedResponderState(
                isVerifiedRescueTeam = true,
                responderLabel = newSession.responderLabel,
                credentialId = newSession.credentialId,
                activatedAt = now
            )
        )
        return ResponderActivationResult.Success(newSession)
    }

    suspend fun deactivateResponder() {
        _session.value = ResponderSession()
        preferencesManager?.setResponderState(PersistedResponderState(isVerifiedRescueTeam = false))
    }

    /**
     * Generates a genuine ECDSA SHA256withECDSA signature over an SOS ACK packet.
     */
    fun signAckPayload(
        originalPacketId: String,
        originalSenderId: String,
        responderNodeId: String,
        acknowledgedAt: Long
    ): AckSignatureBundle? {
        if (!isVerifiedRescueTeam()) return null
        val keyPair = getOrCreateSigningKeyPair() ?: return null
        val canonical = canonicalAckData(
            originalPacketId = originalPacketId,
            originalSenderId = originalSenderId,
            responderNodeId = responderNodeId,
            acknowledgedAt = acknowledgedAt,
            responderCredentialType = CREDENTIAL_TYPE_TEST_RESCUE
        )
        return try {
            val sig = Signature.getInstance("SHA256withECDSA")
            sig.initSign(keyPair.private)
            sig.update(canonical.toByteArray(StandardCharsets.UTF_8))
            val sigBytes = sig.sign()
            AckSignatureBundle(
                responderPublicKeyB64 = Base64.getEncoder().encodeToString(keyPair.public.encoded),
                responderCredentialType = CREDENTIAL_TYPE_TEST_RESCUE,
                responderSignatureB64 = Base64.getEncoder().encodeToString(sigBytes)
            )
        } catch (_: Exception) {
            null
        }
    }

    fun verifyAckSignature(
        originalPacketId: String,
        originalSenderId: String,
        responderNodeId: String,
        acknowledgedAt: Long,
        responderCredentialType: String,
        responderPublicKeyB64: String,
        responderSignatureB64: String
    ): Boolean {
        return verifyAckSignatureStatic(
            originalPacketId = originalPacketId,
            originalSenderId = originalSenderId,
            responderNodeId = responderNodeId,
            acknowledgedAt = acknowledgedAt,
            responderCredentialType = responderCredentialType,
            responderPublicKeyB64 = responderPublicKeyB64,
            responderSignatureB64 = responderSignatureB64
        )
    }

    private fun getOrCreateSigningKeyPair(): KeyPair? {
        cachedSigningKeyPair?.let { return it }
        if (context != null) {
            try {
                val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
                val existingPriv = ks.getKey(KEYSTORE_SIG_ALIAS, null) as? PrivateKey
                val existingPub = ks.getCertificate(KEYSTORE_SIG_ALIAS)?.publicKey
                if (existingPriv != null && existingPub != null) {
                    return KeyPair(existingPub, existingPriv).also { cachedSigningKeyPair = it }
                }

                val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE_PROVIDER)
                kpg.initialize(
                    KeyGenParameterSpec.Builder(
                        KEYSTORE_SIG_ALIAS,
                        KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
                    )
                        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_SHA256)
                        .build()
                )
                return kpg.generateKeyPair().also { cachedSigningKeyPair = it }
            } catch (_: Throwable) {
                // Fall back cleanly to software P-256 keypair if AndroidKeyStore is absent
            }
        }
        return try {
            val kpg = KeyPairGenerator.getInstance("EC")
            kpg.initialize(ECGenParameterSpec("secp256r1"))
            kpg.generateKeyPair().also { cachedSigningKeyPair = it }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val TEST_PASSCODE = "ECHO-RESCUE-2026"
        const val CREDENTIAL_TYPE_TEST_RESCUE = "TEST_RESCUE_TEAM"
        const val DEFAULT_RESPONDER_LABEL = "Test Rescue Team Alpha"
        const val DEFAULT_CREDENTIAL_ID = "ECHONET-TEST-RESPONDER-v1"

        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEYSTORE_SIG_ALIAS = "echo_net_responder_sig_key"

        // Verification-only NIST P-256 public key (issuer private key is NOT in the application)
        const val TEST_ISSUER_PUBLIC_KEY_B64 =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEOrhABDZ0r5RgtP0jIHjDA+yMBDzYghbBu+OIHksyP1rpkFUdLrGIWT/kITp6F9qUKF3IKddK3n4wq1VkCyqS/g=="

        const val SIGNED_TEST_CERT_PAYLOAD =
            "ECHONET-TEST-RESPONDER|v1|RESCUE-UNIT-ALPHA|TEST_RESCUE_TEAM"

        const val SIGNED_TEST_CERT_SIGNATURE_B64 =
            "MEUCIQDcm2gsjovMMttFmKXzaMc+PUxOHVnmqplXS97Q3hyYNgIgBCy3TW0KRTD+USgak/2mv5KsrxSU5LgmWYhpiGiFPlI="

        fun verifyIssuerSignature(payload: String, signatureB64: String): Boolean {
            return verifyEcdsaSignature(
                message = payload.toByteArray(StandardCharsets.UTF_8),
                publicKeyB64 = TEST_ISSUER_PUBLIC_KEY_B64,
                signatureB64 = signatureB64
            )
        }

        fun canonicalAckData(
            originalPacketId: String,
            originalSenderId: String,
            responderNodeId: String,
            acknowledgedAt: Long,
            responderCredentialType: String
        ): String = "$originalPacketId|$originalSenderId|$responderNodeId|$acknowledgedAt|$responderCredentialType"

        fun verifyAckSignatureStatic(
            originalPacketId: String,
            originalSenderId: String,
            responderNodeId: String,
            acknowledgedAt: Long,
            responderCredentialType: String,
            responderPublicKeyB64: String,
            responderSignatureB64: String
        ): Boolean {
            if (responderCredentialType != CREDENTIAL_TYPE_TEST_RESCUE) return false
            if (responderPublicKeyB64.isBlank() || responderSignatureB64.isBlank()) return false
            val canonical = canonicalAckData(
                originalPacketId = originalPacketId,
                originalSenderId = originalSenderId,
                responderNodeId = responderNodeId,
                acknowledgedAt = acknowledgedAt,
                responderCredentialType = responderCredentialType
            )
            return verifyEcdsaSignature(
                message = canonical.toByteArray(StandardCharsets.UTF_8),
                publicKeyB64 = responderPublicKeyB64,
                signatureB64 = responderSignatureB64
            )
        }

        fun verifyEcdsaSignature(
            message: ByteArray,
            publicKeyB64: String,
            signatureB64: String
        ): Boolean {
            return try {
                val pubBytes = Base64.getDecoder().decode(publicKeyB64)
                val sigBytes = Base64.getDecoder().decode(signatureB64)
                val keyFactory = KeyFactory.getInstance("EC")
                val publicKey = keyFactory.generatePublic(X509EncodedKeySpec(pubBytes))
                val verifier = Signature.getInstance("SHA256withECDSA")
                verifier.initVerify(publicKey)
                verifier.update(message)
                verifier.verify(sigBytes)
            } catch (_: Exception) {
                false
            }
        }
    }
}
