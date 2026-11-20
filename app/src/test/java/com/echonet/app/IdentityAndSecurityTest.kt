package com.echonet.app

import com.echonet.app.data.local.identity.IdentityManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.security.MessageDigest
import java.util.UUID

class IdentityAndSecurityTest {

    private lateinit var identityManager: IdentityManager

    @Before
    fun setUp() {
        identityManager = IdentityManager()
    }

    @Test
    fun testIdentityGenerationProducesValidParameters() = runTest {
        val identity = identityManager.initializeIdentity("Node-Alpha")

        assertNotNull(identity)
        // Verify UUID format
        val uuid = UUID.fromString(identity.deviceId)
        assertEquals(identity.deviceId, uuid.toString())

        // Verify exact startup node name is preserved
        assertEquals("Node-Alpha", identity.nodeName)

        // Verify public key is non-empty NIST P-256 DER
        assertTrue(identity.publicKey.isNotEmpty())

        // Verify shortId equals fingerprint (8 hex chars)
        assertEquals(8, identity.shortId.length)
        assertEquals(identity.fingerprint, identity.shortId)
        assertTrue(identity.shortId.matches(Regex("^[0-9A-F]{8}$")))

        // Verify formatted fingerprint
        assertEquals(9, identity.formattedFingerprint.length)
        assertTrue(identity.formattedFingerprint.matches(Regex("^[0-9A-F]{4}-[0-9A-F]{4}$")))
    }

    @Test
    fun testFingerprintCalculationMatchesSha256() = runTest {
        val identity = identityManager.initializeIdentity("Node-Beta")
        val expectedDigest = MessageDigest.getInstance("SHA-256").digest(identity.publicKey)
        val expectedHex = expectedDigest.take(4).joinToString("") { "%02X".format(it) }

        assertEquals(expectedHex, identity.fingerprint)
        assertEquals(expectedHex, identity.shortId)
    }

    @Test
    fun testECDHSharedSecretDerivationSymmetry() = runTest {
        val aliceManager = IdentityManager()
        val bobManager = IdentityManager()

        val aliceIdentity = aliceManager.initializeIdentity("Alice")
        val bobIdentity = bobManager.initializeIdentity("Bob")

        // Alice computes shared secret using Bob's public key
        val aliceSharedSecret = aliceManager.deriveSharedSecret(bobIdentity.publicKey)

        // Bob computes shared secret using Alice's public key
        val bobSharedSecret = bobManager.deriveSharedSecret(aliceIdentity.publicKey)

        assertNotNull(aliceSharedSecret)
        assertNotNull(bobSharedSecret)
        assertTrue(aliceSharedSecret!!.isNotEmpty())
        assertEquals(32, aliceSharedSecret.size) // 256-bit ECDH secret

        // Both derived secrets must be identical (Diffie-Hellman symmetry)
        assertArrayEquals("ECDH shared secrets must match symmetrically", aliceSharedSecret, bobSharedSecret)
    }

    @Test
    fun testECDHWithCorruptedKeyReturnsNull() = runTest {
        identityManager.initializeIdentity("Alice")

        // Corrupted / malformed public keys
        val emptyResult = identityManager.deriveSharedSecret(byteArrayOf())
        assertNull(emptyResult)

        val junkResult = identityManager.deriveSharedSecret(byteArrayOf(0x01, 0x02, 0x03, 0x04))
        assertNull(junkResult)
    }

    @Test
    fun testIdentityFlowAndStateUpdates() = runTest {
        val identity = identityManager.initializeIdentity("Initial-Name")
        assertEquals("Initial-Name", identityManager.getNodeName())
        assertEquals(identity.deviceId, identityManager.getDeviceId())

        val emitted = identityManager.identity.first()
        assertNotNull(emitted)
        assertEquals(identity.deviceId, emitted?.deviceId)

        identityManager.updateNodeName("Updated-Name")
        assertEquals("Updated-Name", identityManager.getNodeName())
    }
}
