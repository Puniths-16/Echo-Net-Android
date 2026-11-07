package com.echonet.app.data.local.mesh

import com.echonet.app.data.model.DTNPacket
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Minimal serializer and deserializer for DTNPacket over the transport wire.
 * Serializes required transport fields to compact UTF-8 JSON.
 * Rejects malformed JSON and missing required fields safely.
 */
object PacketSerializer {
    private val gson = Gson()

    /**
     * Serializes a DTNPacket into a UTF-8 JSON byte array.
     */
    fun serialize(packet: DTNPacket): ByteArray {
        val json = gson.toJson(packet)
        return json.toByteArray(Charsets.UTF_8)
    }

    /**
     * Deserializes a UTF-8 JSON byte array into a DTNPacket.
     * Rejects malformed or incomplete packets by throwing SerializationException.
     */
    fun deserialize(bytes: ByteArray): DTNPacket {
        if (bytes.isEmpty()) {
            throw SerializationException("Cannot deserialize empty byte array")
        }
        val jsonString = try {
            String(bytes, Charsets.UTF_8)
        } catch (e: Exception) {
            throw SerializationException("Invalid UTF-8 byte sequence", e)
        }

        val jsonElement: JsonElement = try {
            JsonParser.parseString(jsonString)
        } catch (e: Exception) {
            throw SerializationException("Malformed JSON: ${e.message}", e)
        }

        if (!jsonElement.isJsonObject) {
            throw SerializationException("JSON payload is not a JSON object")
        }

        val obj = jsonElement.asJsonObject

        // Validate presence of required transport fields
        if (!obj.has("packetId") || obj.get("packetId").asString.isBlank()) {
            throw SerializationException("Missing or blank 'packetId'")
        }
        if (!obj.has("destinationNodeId") || obj.get("destinationNodeId").asString.isBlank()) {
            throw SerializationException("Missing or blank 'destinationNodeId'")
        }
        if (!obj.has("payload")) {
            throw SerializationException("Missing 'payload'")
        }

        return try {
            gson.fromJson(obj, DTNPacket::class.java)
                ?: throw SerializationException("Deserialized DTNPacket was null")
        } catch (e: Exception) {
            throw SerializationException("Failed to construct DTNPacket: ${e.message}", e)
        }
    }
}

class SerializationException(message: String, cause: Throwable? = null) : Exception(message, cause)
