package com.waterbuddy.core.network

import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

/**
 * Anonymous-first identity: the first network call signs in anonymously, so onboarding
 * never asks for an account. Linking to Google later keeps the same uid and data.
 */
@Singleton
class AuthSession @Inject constructor() {
    private val auth: FirebaseAuth get() = FirebaseAuth.getInstance()

    /**
     * Blocking, so only call it off the main thread (OkHttp's threads are fine).
     * Failures surface as [IOException]: OkHttp crashes the app on any other exception type
     * thrown from an interceptor, and callers already treat IOException as "retry later".
     */
    fun idToken(forceRefresh: Boolean = false): String = try {
        val user = auth.currentUser
            ?: Tasks.await(auth.signInAnonymously(), TIMEOUT_S, TimeUnit.SECONDS).user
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

    private companion object {
        const val TIMEOUT_S = 20L
    }
}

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
