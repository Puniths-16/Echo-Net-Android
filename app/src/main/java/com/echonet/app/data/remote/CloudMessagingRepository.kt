package com.echonet.app.data.remote

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/* -------------------------------------------------------------------- */
/*  Data classes                                                        */
/* -------------------------------------------------------------------- */

/** A single chat message stored in Firestore. */
data class CloudMessage(
    val id: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val content: String = "",
    val type: String = "TEXT",
    val timestamp: Long = System.currentTimeMillis()
)

/** A conversation thread containing one or more participants. */
data class CloudThread(
    val id: String = "",
    val name: String = "",
    val participants: List<String> = emptyList(),
    val lastMessage: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

/** A user profile document used for discovery / search. */
data class CloudUser(
    val uid: String = "",
    val displayName: String = "",
    val phoneNumber: String = "",
    val email: String = ""
)

/* -------------------------------------------------------------------- */
/*  Repository                                                          */
/* -------------------------------------------------------------------- */

/**
 * Provides real-time cloud messaging backed by Firestore.
 *
 * Firestore layout:
 * ```
 * threads/{threadId}          → CloudThread document
 * messages/{threadId}/items   → CloudMessage sub-collection
 * users/{uid}                 → CloudUser document
 * ```
 *
 * Snapshot listeners are wrapped in [callbackFlow] so that consumers get a
 * standard [Flow] of domain objects.
 */
@Singleton
class CloudMessagingRepository @Inject constructor(
    private val authRepository: FirebaseAuthRepository
) {

    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()

    /* ------------------------------------------------------------------ */
    /*  Send a message                                                    */
    /* ------------------------------------------------------------------ */

    /**
     * Writes a new message document to
     * `messages/{threadId}/items/{auto-id}`.
     *
     * Also updates the parent thread's `lastMessage` and `updatedAt` fields
     * so that thread lists stay sorted.
     */
    suspend fun sendCloudMessage(threadId: String, content: String, type: String = "TEXT") {
        val userId = authRepository.getUserId()
        val userName = authRepository.currentUser.value?.displayName.orEmpty()

        val messageData = hashMapOf(
            "senderId" to userId,
            "senderName" to userName.ifEmpty { "Anonymous" },
            "content" to content,
            "type" to type,
            "timestamp" to Timestamp.now()
        )

        // Write message document
        firestore
            .collection("messages")
            .document(threadId)
            .collection("items")
            .add(messageData)
            .awaitResult()

        // Update thread metadata
        val threadUpdate = hashMapOf<String, Any>(
            "lastMessage" to content,
            "updatedAt" to Timestamp.now()
        )
        firestore
            .collection("threads")
            .document(threadId)
            .set(threadUpdate, SetOptions.merge())
            .awaitResult()
    }

    /* ------------------------------------------------------------------ */
    /*  Observe messages in a thread                                      */
    /* ------------------------------------------------------------------ */

    /**
     * Returns a [Flow] that emits the latest list of [CloudMessage]s every
     * time the Firestore sub-collection changes.
     */
    fun observeCloudMessages(threadId: String): Flow<List<CloudMessage>> = callbackFlow {
        val registration: ListenerRegistration = firestore
            .collection("messages")
            .document(threadId)
            .collection("items")
            .orderBy("timestamp", Query.Direction.ASCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val messages = snapshot?.documents?.mapNotNull { doc ->
                    doc.toCloudMessage()
                } ?: emptyList()
                trySend(messages)
            }

        awaitClose { registration.remove() }
    }

    /* ------------------------------------------------------------------ */
    /*  Thread management                                                 */
    /* ------------------------------------------------------------------ */

    /**
     * Creates a new thread document in the `threads` collection.
     *
     * @return The auto-generated Firestore document ID for the new thread.
     */
    suspend fun createCloudThread(name: String, participants: List<String>): String {
        val threadData = hashMapOf(
            "name" to name,
            "participants" to participants,
            "lastMessage" to "",
            "updatedAt" to Timestamp.now()
        )

        val docRef = firestore
            .collection("threads")
            .add(threadData)
            .awaitResult()

        return docRef.id
    }

    /**
     * Returns a [Flow] that emits the latest list of [CloudThread]s ordered
     * by most-recently-updated first.
     */
    fun observeCloudThreads(): Flow<List<CloudThread>> = callbackFlow {
        val registration: ListenerRegistration = firestore
            .collection("threads")
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val threads = snapshot?.documents?.mapNotNull { doc ->
                    doc.toCloudThread()
                } ?: emptyList()
                trySend(threads)
            }

        awaitClose { registration.remove() }
    }

    /* ------------------------------------------------------------------ */
    /*  User search                                                       */
    /* ------------------------------------------------------------------ */

    /**
     * Queries the `users` collection by display name prefix.
     *
     * Firestore doesn't support full-text search natively, so this uses a
     * `>=` / `<` range query on the `displayName` field for prefix matching.
     * For production use consider Algolia or Cloud Functions.
     */
    suspend fun searchUsers(query: String): List<CloudUser> {
        if (query.isBlank()) return emptyList()

        val endQuery = query + "\uf8ff" // Unicode trick for prefix matching
        val snapshot = firestore
            .collection("users")
            .orderBy("displayName")
            .startAt(query)
            .endAt(endQuery)
            .get()
            .awaitResult()

        return snapshot.documents.mapNotNull { doc ->
            doc.toCloudUser()
        }
    }

    /* ------------------------------------------------------------------ */
    /*  Internal: document → domain mappers                               */
    /* ------------------------------------------------------------------ */

    private fun DocumentSnapshot.toCloudMessage(): CloudMessage? {
        return try {
            CloudMessage(
                id = id,
                senderId = getString("senderId").orEmpty(),
                senderName = getString("senderName").orEmpty(),
                content = getString("content").orEmpty(),
                type = getString("type") ?: "TEXT",
                timestamp = getTimestamp("timestamp")?.toDate()?.time
                    ?: System.currentTimeMillis()
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun DocumentSnapshot.toCloudThread(): CloudThread? {
        return try {
            @Suppress("UNCHECKED_CAST")
            CloudThread(
                id = id,
                name = getString("name").orEmpty(),
                participants = (get("participants") as? List<String>) ?: emptyList(),
                lastMessage = getString("lastMessage").orEmpty(),
                updatedAt = getTimestamp("updatedAt")?.toDate()?.time
                    ?: System.currentTimeMillis()
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun DocumentSnapshot.toCloudUser(): CloudUser? {
        return try {
            CloudUser(
                uid = id,
                displayName = getString("displayName").orEmpty(),
                phoneNumber = getString("phoneNumber").orEmpty(),
                email = getString("email").orEmpty()
            )
        } catch (e: Exception) {
            null
        }
    }

    /* ------------------------------------------------------------------ */
    /*  Internal: Task → suspend bridge                                   */
    /* ------------------------------------------------------------------ */

    private suspend fun <T> com.google.android.gms.tasks.Task<T>.awaitResult(): T =
        suspendCancellableCoroutine { cont ->
            addOnSuccessListener { result ->
                cont.resume(result)
            }
            addOnFailureListener { exception ->
                cont.resumeWithException(exception)
            }
            addOnCanceledListener {
                cont.cancel()
            }
        }
}
