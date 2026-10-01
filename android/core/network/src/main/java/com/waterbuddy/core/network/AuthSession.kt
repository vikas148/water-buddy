package com.waterbuddy.core.network

import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.GoogleAuthProvider
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

/**
 * Identity: sign-up is with Google ([signInWithGoogle]); people who skip it use a guest account (the
 * first network call signs in anonymously). Linking a guest account to Google keeps its uid and data.
 */
@Singleton
class AuthSession @Inject constructor() {
    private val auth: FirebaseAuth get() = FirebaseAuth.getInstance()
    private val signInLock = Any()

    /**
     * Blocking, so only call it off the main thread (OkHttp's threads are fine).
     * Failures surface as [IOException]: OkHttp crashes the app on any other exception type
     * thrown from an interceptor, and callers already treat IOException as "retry later".
     */
    fun idToken(forceRefresh: Boolean = false): String = try {
        // One sign-in at a time: requests made together at first launch would otherwise each create a guest account.
        val user = auth.currentUser
            ?: synchronized(signInLock) { auth.currentUser ?: Tasks.await(auth.signInAnonymously(), TIMEOUT_S, TimeUnit.SECONDS).user }
            ?: throw IOException("Anonymous sign-in returned no user")
        Tasks.await(user.getIdToken(forceRefresh), TIMEOUT_S, TimeUnit.SECONDS).token
            ?: throw IOException("Firebase returned no ID token")
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) {
        throw IOException("Firebase sign-in failed: ${e.message}", e)
    }

    /** Shown as the Support ID, so support can find this account (admin panel search). Null before the first sign-in. */
    val uid: String? get() = auth.currentUser?.uid

    /** The next network call signs in anonymously again, as a new user. */
    fun signOut() = auth.signOut()

    /** Signed in with Google (false for a guest, or before any sign-in). */
    val hasGoogleAccount: Boolean get() = auth.currentUser?.let { !it.isAnonymous && it.email != null } == true

    val email: String? get() = auth.currentUser?.email

    /**
     * Signs in with a Google ID token (from Credential Manager). A guest account is linked to Google
     * and keeps its uid and data; if that Google account already has a Water Buddy account (a new
     * phone, a reinstall) the app switches to it instead, and [GoogleSignInResult.switched] is true so
     * the caller restores that account's data. Blocking: call it off the main thread.
     */
    fun signInWithGoogle(idToken: String): GoogleSignInResult = try {
        val credential = GoogleAuthProvider.getCredential(idToken, null)
        val before = auth.currentUser
        var linked = false
        val user = if (before != null && before.isAnonymous) {
            try {
                Tasks.await(before.linkWithCredential(credential), TIMEOUT_S, TimeUnit.SECONDS).user.also { linked = true }
            } catch (e: ExecutionException) {
                if (e.cause !is FirebaseAuthUserCollisionException) throw e
                Tasks.await(auth.signInWithCredential(credential), TIMEOUT_S, TimeUnit.SECONDS).user
            }
        } else {
            Tasks.await(auth.signInWithCredential(credential), TIMEOUT_S, TimeUnit.SECONDS).user
        } ?: throw IOException("Google sign-in returned no user")
        // A fresh token, so the server sees the Google email straight away.
        Tasks.await(user.getIdToken(true), TIMEOUT_S, TimeUnit.SECONDS)
        GoogleSignInResult(email = user.email, name = user.displayName, switched = !linked)
    } catch (e: IOException) {
        throw e
    } catch (e: ExecutionException) {
        throw IOException(e.cause?.message ?: "Google sign-in failed", e.cause ?: e)
    } catch (e: Exception) {
        throw IOException("Google sign-in failed: ${e.message}", e)
    }

    private companion object {
        const val TIMEOUT_S = 20L
    }
}

/**
 * [switched]: signed in to the Google account's own Water Buddy account instead of linking this phone's
 * guest account to it; if that account already has a pond, the caller restores it.
 */
data class GoogleSignInResult(val email: String?, val name: String?, val switched: Boolean)

class AuthInterceptor @Inject constructor(private val session: AuthSession) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response =
        chain.proceed(chain.request().withToken(session.idToken()))
}

/** On a 401, refresh the token once and retry; a second 401 is returned to the caller. */
class TokenRefreshAuthenticator @Inject constructor(private val session: AuthSession) : Authenticator {
    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.priorResponse != null) return null
        return response.request.withToken(session.idToken(forceRefresh = true))
    }
}

private fun Request.withToken(token: String) = newBuilder().header("Authorization", "Bearer $token").build()
