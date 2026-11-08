package com.echonet.app.data.model

enum class NetworkMode {
    PEACETIME, CRISIS
}

enum class NodeRole {
    RELAY, GATEWAY, ENDPOINT
}

enum class Priority(val value: Int, val label: String) {
    CRITICAL_SOS(0, "Critical SOS"),
    SOS(1, "SOS"),
    MEDICAL(2, "Medical"),
    HELP(3, "Help"),
    INFORMATION(4, "Information"),
    NORMAL(5, "Normal");

    companion object {
        val INFO: Priority get() = INFORMATION
    }
}

enum class PacketStatus {
    CREATION,
    QUEUED,
    STORED,
    FORWARDING,
    RELAYED,
    DELIVERED,
    ACKNOWLEDGED,
    EXPIRED,
    CANCELLED,
    FAILED,
    UNKNOWN,
    RETRYING
}

enum class NodeState {
    UNKNOWN, DISCOVERED, CONNECTING, CONNECTED, ONLINE, DEGRADED, OFFLINE
}

enum class MessageStatus {
    SENT,
    QUEUED,
    RELAYED,
    DELIVERED,
    EXPIRED,
    CANCELLED,
    FAILED
}

enum class MessageType {
    TEXT, VOICE, SOS, LOCATION
}

enum class TrustState {
    UNVERIFIED,
    VERIFICATION_NEEDED,
    VERIFIED
}
