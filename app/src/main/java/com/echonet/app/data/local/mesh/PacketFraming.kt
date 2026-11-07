package com.echonet.app.data.local.mesh

import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream

/**
 * Minimal length-prefixed packet framing for ECHO-NET over TCP streams.
 *
 * Frame Format:
 * - MAGIC: 2 bytes (0x45 0x43 -> "EC")
 * - VERSION: 1 byte (0x01)
 * - LENGTH: 4 bytes big-endian Int (0..65536)
 * - PAYLOAD: N bytes UTF-8 JSON payload
 */
object PacketFraming {
    const val MAGIC_BYTE_1: Byte = 0x45
    const val MAGIC_BYTE_2: Byte = 0x43
    const val PROTOCOL_VERSION: Byte = 0x01
    const val MAX_PAYLOAD_SIZE: Int = 65536 // 64 KB
    const val HEADER_SIZE: Int = 7 // 2 bytes magic + 1 byte version + 4 bytes length

    /**
     * Encodes raw payload bytes into a framed byte array.
     */
    fun encodeFrame(payload: ByteArray): ByteArray {
        require(payload.size <= MAX_PAYLOAD_SIZE) {
            "Payload size ${payload.size} exceeds maximum allowable frame size $MAX_PAYLOAD_SIZE"
        }
        val frame = ByteArray(HEADER_SIZE + payload.size)
        frame[0] = MAGIC_BYTE_1
        frame[1] = MAGIC_BYTE_2
        frame[2] = PROTOCOL_VERSION
        val length = payload.size
        frame[3] = (length ushr 24).toByte()
        frame[4] = (length ushr 16).toByte()
        frame[5] = (length ushr 8).toByte()
        frame[6] = length.toByte()
        System.arraycopy(payload, 0, frame, HEADER_SIZE, payload.size)
        return frame
    }

    /**
     * Writes an encoded frame directly to an OutputStream and flushes.
     */
    fun writeFrame(outputStream: OutputStream, payload: ByteArray) {
        val frame = encodeFrame(payload)
        outputStream.write(frame)
        outputStream.flush()
    }

    /**
     * Decodes a framed byte array into its raw payload.
     * Validates magic bytes, version, length bounds, and completeness.
     */
    fun decodeFrame(frameBytes: ByteArray): ByteArray {
        if (frameBytes.size < HEADER_SIZE) {
            throw FramingException("Frame size ${frameBytes.size} is smaller than header size $HEADER_SIZE")
        }
        if (frameBytes[0] != MAGIC_BYTE_1 || frameBytes[1] != MAGIC_BYTE_2) {
            throw FramingException("Invalid magic bytes: 0x%02X 0x%02X".format(frameBytes[0], frameBytes[1]))
        }
        if (frameBytes[2] != PROTOCOL_VERSION) {
            throw FramingException("Unsupported protocol version: ${frameBytes[2]}")
        }
        val length = ((frameBytes[3].toInt() and 0xFF) shl 24) or
                ((frameBytes[4].toInt() and 0xFF) shl 16) or
                ((frameBytes[5].toInt() and 0xFF) shl 8) or
                (frameBytes[6].toInt() and 0xFF)

        if (length < 0) {
            throw FramingException("Negative payload length: $length")
        }
        if (length > MAX_PAYLOAD_SIZE) {
            throw FramingException("Payload length $length exceeds maximum allowed $MAX_PAYLOAD_SIZE")
        }
        if (frameBytes.size - HEADER_SIZE < length) {
            throw FramingException("Truncated payload: expected $length bytes, found ${frameBytes.size - HEADER_SIZE}")
        }

        val payload = ByteArray(length)
        System.arraycopy(frameBytes, HEADER_SIZE, payload, 0, length)
        return payload
    }

    /**
     * Reads a single framed payload from an InputStream.
     * Validates magic, version, and length bounds before allocating the payload buffer.
     * Throws FramingException on invalid frame, or EOFException on clean stream closure.
     */
    fun readFrame(inputStream: InputStream): ByteArray {
        val dataIn = if (inputStream is DataInputStream) inputStream else DataInputStream(inputStream)

        // 1. Validate Magic Byte 1
        val b1 = dataIn.read()
        if (b1 == -1) throw EOFException("End of stream reached")
        if (b1.toByte() != MAGIC_BYTE_1) {
            throw FramingException("Invalid magic byte 1: expected 0x%02X, got 0x%02X".format(MAGIC_BYTE_1, b1))
        }

        // 2. Validate Magic Byte 2
        val b2 = dataIn.read()
        if (b2 == -1) throw EOFException("Unexpected EOF reading magic byte 2")
        if (b2.toByte() != MAGIC_BYTE_2) {
            throw FramingException("Invalid magic byte 2: expected 0x%02X, got 0x%02X".format(MAGIC_BYTE_2, b2))
        }

        // 3. Validate Version
        val v = dataIn.read()
        if (v == -1) throw EOFException("Unexpected EOF reading version byte")
        if (v.toByte() != PROTOCOL_VERSION) {
            throw FramingException("Unsupported protocol version: expected $PROTOCOL_VERSION, got $v")
        }

        // 4. Validate Length
        val length = dataIn.readInt()
        if (length < 0) {
            throw FramingException("Negative payload length: $length")
        }
        if (length > MAX_PAYLOAD_SIZE) {
            throw FramingException("Payload length $length exceeds maximum allowed $MAX_PAYLOAD_SIZE")
        }

        // 5. Read payload into pre-validated buffer
        val payload = ByteArray(length)
        dataIn.readFully(payload)
        return payload
    }
}

class FramingException(message: String) : Exception(message)
