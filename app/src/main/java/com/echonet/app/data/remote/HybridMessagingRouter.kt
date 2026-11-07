package com.echonet.app.data.remote

import android.util.Log
import com.echonet.app.data.local.sensors.ConnectivityMonitor
import com.echonet.app.data.model.MessageType
import com.echonet.app.data.repository.MessagesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Decides whether to route outgoing messages through the **cloud** path
 * (Firestore via [CloudMessagingRepository]) or the **local DTN** path
 * (Room via [MessagesRepository]) based on real-time connectivity.
 *
 * Design invariant — **every** message is always persisted locally regardless
 * of network state so that the DTN mesh can still relay it if the user moves
 * offline after sending.
 */
@Singleton
class HybridMessagingRouter @Inject constructor(
    private val cloudMessaging: CloudMessagingRepository,
    private val localMessaging: MessagesRepository,
    private val connectivityMonitor: ConnectivityMonitor
) {

    companion object {
        private const val TAG = "HybridRouter"
    }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    /* ------------------------------------------------------------------ */
    /*  Online-state tracking                                             */
    /* ------------------------------------------------------------------ */

    private val _isOnlineMode = MutableStateFlow(false)

    /**
     * Emits `true` when the device has verified internet connectivity,
     * `false` otherwise.  UI layers can observe this to show an
     * online/offline badge.
     */
    val isOnlineMode: StateFlow<Boolean> = _isOnlineMode.asStateFlow()

    init {
        scope.launch {
            connectivityMonitor.getConnectivityUpdates().collect { connected ->
                _isOnlineMode.value = connected
                Log.d(TAG, "Connectivity changed → online=$connected")
            }
        }
    }

    /* ------------------------------------------------------------------ */
    /*  Send message                                                      */
    /* ------------------------------------------------------------------ */

    /**
     * Sends a message through the appropriate channel.
     *
     * 1. The message is **always** saved locally via [MessagesRepository] so
     *    it is available for DTN relay and offline viewing.
     * 2. If the device is currently online the message is **also** pushed to
     *    Firestore for instant delivery to cloud-connected peers.
     *
     * @param threadId  Conversation / thread identifier.
     * @param content   The message body.
     * @param type      Semantic type (TEXT, VOICE, SOS, LOCATION).
     */
    fun sendMessage(threadId: String, content: String, type: MessageType = MessageType.TEXT) {
        // 1️⃣  Always persist locally (Room + DTN pipeline)
        localMessaging.sendMessage(threadId, content, type)

        // 2️⃣  Attempt cloud delivery when online
        if (_isOnlineMode.value) {
            scope.launch {
                try {
                    cloudMessaging.sendCloudMessage(
                        threadId = threadId,
                        content = content,
                        type = type.name
                    )
                    Log.d(TAG, "Cloud send succeeded for thread=$threadId")
                } catch (e: Exception) {
                    Log.w(TAG, "Cloud send failed, message remains local-only", e)
                    // The message is already saved locally — no data loss.
                    // A future sync job can retry cloud delivery.
                }
            }
        } else {
            Log.d(TAG, "Offline — message saved locally only for thread=$threadId")
        }
    }
}
