package com.echonet.app.data.model

/**
 * Represents the state of the application-level TCP transport channel over Wi-Fi Direct.
 * Kept strictly separate from NodeState (which tracks Wi-Fi Direct peer discovery and link state).
 */
enum class TransportState {
    DISCONNECTED,
    CONNECTING,
    READY,
    FAILED
}
