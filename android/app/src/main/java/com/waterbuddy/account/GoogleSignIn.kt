package com.waterbuddy.account

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.waterbuddy.core.data.config.ConfigRepository
import com.waterbuddy.core.data.social.AccountRestore
import com.waterbuddy.core.data.sync.SyncScheduler
import com.waterbuddy.core.network.AuthSession
import com.waterbuddy.core.network.GoogleSignInResult
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** How "Continue with Google" ended. */
sealed interface GoogleSignInOutcome {
    /** Signed in. [restored]: an existing account's data came back, so sign-up can be skipped. */
    data class SignedIn(val email: String?, val name: String?, val restored: Boolean) : GoogleSignInOutcome
    data object Cancelled : GoogleSignInOutcome
    data class Failed(val message: String) : GoogleSignInOutcome
}

/**
 * "Continue with Google": the Google account sheet (Credential Manager), then Firebase Auth with its
 * ID token. A guest's account is linked and keeps its data; a Google account that already has a Water
 * Buddy account is switched to and its data restored.
 */
@Singleton
class GoogleSignIn @Inject constructor(
    @ApplicationContext private val context: Context,
    private val session: AuthSession,
    private val restore: AccountRestore,
    private val scheduler: SyncScheduler,
    private val config: ConfigRepository,
) {
    /** The OAuth web client from google-services.json; missing until Google sign-in is set up in Firebase. */
    private val webClientId: String?
        get() = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
            .takeIf { it != 0 }?.let(context::getString)

    suspend fun signIn(activity: Activity): GoogleSignInOutcome {
        val clientId = webClientId ?: return GoogleSignInOutcome.Failed("Google sign-in isn't set up for this version of the app yet.")
        val idToken = try {
            val request = GetCredentialRequest.Builder().addCredentialOption(GetSignInWithGoogleOption.Builder(clientId).build()).build()
            val credential = CredentialManager.create(activity).getCredential(activity, request).credential
            if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                return GoogleSignInOutcome.Failed("Google didn't return an account. Please try again.")
            }
            GoogleIdTokenCredential.createFrom(credential.data).idToken
        } catch (e: GetCredentialCancellationException) {
            return GoogleSignInOutcome.Cancelled
        } catch (e: NoCredentialException) {
            return GoogleSignInOutcome.Failed("There's no Google account on this phone. Add one in the phone's Settings → Accounts, then try again.")
        } catch (e: GetCredentialException) {
            Log.w(TAG, "Credential Manager: ${e.type} ${e.message}")
            return GoogleSignInOutcome.Failed("Google sign-in didn't work (${e.message ?: e.type}). Check your internet connection and try again.")
        }
        return try {
            val result: GoogleSignInResult = withContext(Dispatchers.IO) { session.signInWithGoogle(idToken) }
            // A Google account used before: bring back its pond. (A linked guest keeps what's on the phone.)
            val restored = result.switched && runCatching { restore.restore() }.getOrDefault(false)
            scheduler.requestAccountSync(Duration.ZERO)
            // The email is now on the account: if it was on the waitlist, the free month of Premium starts.
            runCatching { config.refresh() }.onFailure { Log.w(TAG, "Config refresh after sign-in", it) }
            GoogleSignInOutcome.SignedIn(result.email, result.name, restored)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "Firebase sign-in", e)
            GoogleSignInOutcome.Failed("Couldn't sign in: ${e.message}. Check your internet connection and try again.")
        }
    }

    /** Forgets the picked Google account, so the next sign-in asks which account to use. */
    suspend fun forgetAccount() {
        runCatching { CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest()) }
            .onFailure { Log.w(TAG, "Couldn't clear the Google account", it) }
    }

    /** For a returning account found after sign-in without a switch (e.g. reinstall with the same guest). */
    suspend fun restoreIfAny(): Boolean = runCatching { restore.restore() }.getOrDefault(false)

    private companion object {
        const val TAG = "GoogleSignIn"
    }
}
