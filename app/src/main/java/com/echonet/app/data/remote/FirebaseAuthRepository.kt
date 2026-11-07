package com.echonet.app.data.remote

import android.app.Activity
import com.google.firebase.auth.AuthResult
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Wraps [FirebaseAuth] behind a coroutine-friendly, Hilt-injectable API.
 *
 * All one-shot Firebase [com.google.android.gms.tasks.Task] calls are bridged
 * to `suspend` via [suspendCancellableCoroutine] so that callers never need to
 * interact with the Tasks API directly.
 */
@Singleton
class FirebaseAuthRepository @Inject constructor() {

    private val auth: FirebaseAuth = FirebaseAuth.getInstance()

    /* ------------------------------------------------------------------ */
    /*  Auth-state tracking                                               */
    /* ------------------------------------------------------------------ */

    private val _currentUser = MutableStateFlow(auth.currentUser)
    /** Emits the current [FirebaseUser] whenever auth state changes. */
    val currentUser: StateFlow<FirebaseUser?> = _currentUser.asStateFlow()

    /** Convenience — true when a user (anonymous or linked) is signed in. */
    val isSignedIn: Boolean
        get() = auth.currentUser != null

    init {
        auth.addAuthStateListener { firebaseAuth ->
            _currentUser.value = firebaseAuth.currentUser
        }
    }

    /* ------------------------------------------------------------------ */
    /*  Anonymous sign-in                                                 */
    /* ------------------------------------------------------------------ */

    /**
     * Signs the user in anonymously.
     * Useful for first-launch when the user hasn't created an account yet.
     */
    suspend fun signInAnonymously(): Result<FirebaseUser> = runCatching {
        val authResult = auth.signInAnonymously().awaitResult()
        authResult.user ?: throw IllegalStateException("Sign-in succeeded but user is null")
    }

    /* ------------------------------------------------------------------ */
    /*  Google account linking                                            */
    /* ------------------------------------------------------------------ */

    /**
     * Links the current anonymous account with a Google credential.
     *
     * @param activity The calling [Activity] (required by Firebase for linking).
     * @param idToken  The Google ID token obtained from the Google Sign-In SDK.
     * @return [Result] wrapping the linked [FirebaseUser].
     */
    suspend fun linkWithGoogle(activity: Activity, idToken: String): Result<FirebaseUser> =
        runCatching {
            val credential = GoogleAuthProvider.getCredential(idToken, null)
            val currentFirebaseUser = auth.currentUser
                ?: throw IllegalStateException("No current user to link — sign in first")

            val authResult = currentFirebaseUser.linkWithCredential(credential).awaitResult()
            authResult.user ?: throw IllegalStateException("Linking succeeded but user is null")
        }

    /* ------------------------------------------------------------------ */
    /*  Phone / OTP authentication                                        */
    /* ------------------------------------------------------------------ */

    /**
     * Starts the phone-number verification flow.
     *
     * Firebase will either auto-verify the code (instant verification) or call
     * [PhoneAuthProvider.OnVerificationStateChangedCallbacks.onCodeSent] so the
     * caller can prompt the user for the OTP.
     *
     * @param activity    Host [Activity] — needed by Firebase for reCAPTCHA.
     * @param phoneNumber E.164-formatted phone number (e.g. "+14155552671").
     * @param callbacks   Caller-supplied callbacks for code-sent / auto-verified
     *                    / failure events.
     */
    fun signInWithPhoneOtp(
        activity: Activity,
        phoneNumber: String,
        callbacks: PhoneAuthProvider.OnVerificationStateChangedCallbacks
    ) {
        val options = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(phoneNumber)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(callbacks)
            .build()
        PhoneAuthProvider.verifyPhoneNumber(options)
    }

    /**
     * Completes phone authentication by verifying the SMS code entered by the
     * user.
     *
     * @param verificationId The verification ID received via `onCodeSent`.
     * @param code           The 6-digit OTP code entered by the user.
     */
    suspend fun verifyPhoneOtp(verificationId: String, code: String): Result<FirebaseUser> =
        runCatching {
            val credential: PhoneAuthCredential =
                PhoneAuthProvider.getCredential(verificationId, code)
            val authResult = auth.signInWithCredential(credential).awaitResult()
            authResult.user ?: throw IllegalStateException("OTP verification succeeded but user is null")
        }

    /* ------------------------------------------------------------------ */
    /*  Sign-out & helpers                                                */
    /* ------------------------------------------------------------------ */

    /** Signs the current user out and clears the [currentUser] state. */
    fun signOut() {
        auth.signOut()
        // AuthStateListener will update _currentUser automatically
    }

    /**
     * Returns the current user's UID, or an empty string if no user is
     * signed in.
     */
    fun getUserId(): String = auth.currentUser?.uid.orEmpty()

    /* ------------------------------------------------------------------ */
    /*  Internal: Task → suspend bridge                                   */
    /* ------------------------------------------------------------------ */

    /**
     * Bridges a Firebase [com.google.android.gms.tasks.Task] to a suspend
     * function using [suspendCancellableCoroutine].
     *
     * Prefer this over `kotlinx.coroutines.tasks.await()` to avoid an extra
     * dependency when the tasks-coroutines artifact is not on the classpath.
     */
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
