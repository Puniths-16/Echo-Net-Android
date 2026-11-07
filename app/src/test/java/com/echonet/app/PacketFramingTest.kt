package com.echonet.app

import com.echonet.app.data.local.mesh.FramingException
import com.echonet.app.data.local.mesh.PacketFraming
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class PacketFramingTest {

    @Test
    fun testValidFrameRoundTrip() {
        val payload = "HELLO ECHO-NET MESH TRANSPORT".toByteArray(Charsets.UTF_8)
        val encoded = PacketFraming.encodeFrame(payload)

        // Verify header structure
        assertEquals(PacketFraming.HEADER_SIZE + payload.size, encoded.size)
        assertEquals(PacketFraming.MAGIC_BYTE_1, encoded[0])
        assertEquals(PacketFraming.MAGIC_BYTE_2, encoded[1])
        assertEquals(PacketFraming.PROTOCOL_VERSION, encoded[2])

        // Verify byte array decode
        val decoded = PacketFraming.decodeFrame(encoded)
        assertArrayEquals(payload, decoded)

        // Verify stream read
        val inStream = ByteArrayInputStream(encoded)
        val readPayload = PacketFraming.readFrame(inStream)
        assertArrayEquals(payload, readPayload)
    }

    @Test
    fun testInvalidMagic() {
        val payload = "test payload".toByteArray(Charsets.UTF_8)
        val encoded = PacketFraming.encodeFrame(payload)

        // Corrupt first magic byte
        encoded[0] = 0x00
        try {
            PacketFraming.decodeFrame(encoded)
            fail("Expected FramingException for corrupted magic byte 1")
        } catch (e: FramingException) {
            // Expected
        }

        // Test stream read
        try {
            PacketFraming.readFrame(ByteArrayInputStream(encoded))
            fail("Expected FramingException for stream read corrupted magic")
        } catch (e: FramingException) {
            // Expected
        }
    }

    @Test
    fun testInvalidVersion() {
        val payload = "test payload".toByteArray(Charsets.UTF_8)
        val encoded = PacketFraming.encodeFrame(payload)

        // Corrupt version byte
        encoded[2] = 0x02
        try {
            PacketFraming.decodeFrame(encoded)
            fail("Expected FramingException for unsupported protocol version")
        } catch (e: FramingException) {
            // Expected
        }

        try {
            PacketFraming.readFrame(ByteArrayInputStream(encoded))
            fail("Expected FramingException for stream read unsupported version")
        } catch (e: FramingException) {
            // Expected
        }
    }

    @Test
    fun testNegativeLength() {
        val corruptFrame = ByteArray(PacketFraming.HEADER_SIZE)
        corruptFrame[0] = PacketFraming.MAGIC_BYTE_1
        corruptFrame[1] = PacketFraming.MAGIC_BYTE_2
        corruptFrame[2] = PacketFraming.PROTOCOL_VERSION
        // Set negative length: 0xFFFFFFFF (-1)
        corruptFrame[3] = 0xFF.toByte()
        corruptFrame[4] = 0xFF.toByte()
        corruptFrame[5] = 0xFF.toByte()
        corruptFrame[6] = 0xFF.toByte()

        try {
            PacketFraming.decodeFrame(corruptFrame)
            fail("Expected FramingException for negative length")
        } catch (e: FramingException) {
            // Expected
        }

        try {
            PacketFraming.readFrame(ByteArrayInputStream(corruptFrame))
            fail("Expected FramingException for stream read negative length")
        } catch (e: FramingException) {
            // Expected
        }
    }

    @Test
    fun testOversizedLength() {
        val corruptFrame = ByteArray(PacketFraming.HEADER_SIZE)
        corruptFrame[0] = PacketFraming.MAGIC_BYTE_1
        corruptFrame[1] = PacketFraming.MAGIC_BYTE_2
        corruptFrame[2] = PacketFraming.PROTOCOL_VERSION
        // Set length to 70000 (> 65536 max limit)
        val oversizedLength = 70000
        corruptFrame[3] = (oversizedLength ushr 24).toByte()
        corruptFrame[4] = (oversizedLength ushr 16).toByte()
        corruptFrame[5] = (oversizedLength ushr 8).toByte()
        corruptFrame[6] = oversizedLength.toByte()

        try {
            PacketFraming.decodeFrame(corruptFrame)
            fail("Expected FramingException for length exceeding 65536")
        } catch (e: FramingException) {
            // Expected
        }

        try {
            PacketFraming.readFrame(ByteArrayInputStream(corruptFrame))
            fail("Expected FramingException for stream read length exceeding 65536")
        } catch (e: FramingException) {
            // Expected
        }
    }

    @Test
    fun testTruncatedFrame() {
        val payload = "A complete payload".toByteArray(Charsets.UTF_8)
        val encoded = PacketFraming.encodeFrame(payload)

        // Truncate last 5 bytes
        val truncated = encoded.copyOf(encoded.size - 5)

        try {
            PacketFraming.decodeFrame(truncated)
            fail("Expected FramingException for truncated frame")
        } catch (e: FramingException) {
            // Expected
        }
    }
}
