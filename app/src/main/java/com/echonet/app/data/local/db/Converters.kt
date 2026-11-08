package com.echonet.app.data.local.db

import androidx.room.TypeConverter
import com.echonet.app.data.model.*
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.Base64

class Converters {
    private val gson = Gson()

    // --- Enum Converters ---

    @TypeConverter
    fun fromNetworkMode(value: NetworkMode): String = value.name

    @TypeConverter
    fun toNetworkMode(value: String): NetworkMode = NetworkMode.valueOf(value)

    @TypeConverter
    fun fromNodeRole(value: NodeRole): String = value.name

    @TypeConverter
    fun toNodeRole(value: String): NodeRole = NodeRole.valueOf(value)

    @TypeConverter
    fun fromPriority(value: Priority): Int = value.value

    @TypeConverter
    fun toPriority(value: Int): Priority =
        Priority.entries.firstOrNull { it.value == value } ?: Priority.NORMAL

    @TypeConverter
    fun fromPacketStatus(value: PacketStatus): String = value.name

    @TypeConverter
    fun toPacketStatus(value: String): PacketStatus =
        try { PacketStatus.valueOf(value) } catch (_: Exception) { PacketStatus.QUEUED }

    @TypeConverter
    fun fromNodeState(value: NodeState): String = value.name

    @TypeConverter
    fun toNodeState(value: String): NodeState =
        try { NodeState.valueOf(value) } catch (_: Exception) { NodeState.UNKNOWN }

    @TypeConverter
    fun fromMessageStatus(value: MessageStatus): String = value.name

    @TypeConverter
    fun toMessageStatus(value: String): MessageStatus =
        try { MessageStatus.valueOf(value) } catch (_: Exception) { MessageStatus.QUEUED }

    @TypeConverter
    fun fromMessageType(value: MessageType): String = value.name

    @TypeConverter
    fun toMessageType(value: String): MessageType = MessageType.valueOf(value)

    @TypeConverter
    fun fromTrustState(value: TrustState): String = value.name

    @TypeConverter
    fun toTrustState(value: String): TrustState =
        try { TrustState.valueOf(value) } catch (_: Exception) { TrustState.UNVERIFIED }

    // --- List Converters ---

    @TypeConverter
    fun fromStringList(value: List<String>): String = gson.toJson(value)

    @TypeConverter
    fun toStringList(value: String): List<String> {
        val type = object : TypeToken<List<String>>() {}.type
        return gson.fromJson(value, type) ?: emptyList()
    }

    // --- ByteArray Converter ---

    @TypeConverter
    fun fromByteArray(value: ByteArray?): String? = value?.let { Base64.getEncoder().encodeToString(it) }

    @TypeConverter
    fun toByteArray(value: String?): ByteArray? = value?.let {
        try {
            Base64.getDecoder().decode(it)
        } catch (_: Exception) {
            null
        }
    }
}
