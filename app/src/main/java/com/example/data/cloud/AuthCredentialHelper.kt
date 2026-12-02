package com.example.data.cloud

import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

sealed interface GoogleSignInResult {
    data class Success(val account: AuthAccountInfo) : GoogleSignInResult
    data object Cancelled : GoogleSignInResult
    data class Failure(val message: String) : GoogleSignInResult
}

class AuthCredentialHelper(private val context: Context) {

    private val credentialManager: CredentialManager by lazy {
        CredentialManager.create(context)
    }

    suspend fun signInWithGoogle(
        activityContext: Context,
        auth: FirebaseAuth?,
    ): GoogleSignInResult {
        if (auth == null) {
            return GoogleSignInResult.Failure("Firebase Auth is not initialized on this device.")
        }

        val webClientId = runCatching {
            activityContext.getString(R.string.default_web_client_id)
        }.getOrNull().orEmpty()

        if (webClientId.isBlank()) {
            return GoogleSignInResult.Failure("Google Sign-In client ID is missing in configuration.")
        }

        val signInWithGoogleOption = GetSignInWithGoogleOption.Builder(webClientId)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInWithGoogleOption)
            .build()

        return try {
            val response = credentialManager.getCredential(
                request = request,
                context = activityContext,
            )
            val credential = response.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
                val firebaseCredential = GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)
                val authResult = auth.signInWithCredential(firebaseCredential).await()
                val user = authResult.user
                    ?: return GoogleSignInResult.Failure("Google Sign-In succeeded but no user profile was returned.")
                GoogleSignInResult.Success(
                    AuthAccountInfo(
                        uid = user.uid,
                        displayName = user.displayName.orEmpty().ifBlank {
                            googleIdTokenCredential.displayName ?: "SoundVault Creator"
                        },
                        email = user.email.orEmpty().ifBlank { googleIdTokenCredential.id },
                        photoUrl = user.photoUrl?.toString().orEmpty(),
                    ),
                )
            } else {
                GoogleSignInResult.Failure("Unsupported credential type returned.")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "User cancelled Google Sign-In", e)
            GoogleSignInResult.Cancelled
        } catch (e: NoCredentialException) {
            Log.w("Auth", "No Google credentials found on device", e)
            GoogleSignInResult.Failure(
                "No Google account is signed into Play Services on this device. Add a Google account in Settings or continue without an account.",
            )
        } catch (e: GoogleIdTokenParsingException) {
            Log.e("Auth", "Invalid Google ID token", e)
            GoogleSignInResult.Failure("Unable to verify Google ID token.")
        } catch (e: GetCredentialException) {
            Log.e("Auth", "Credential Manager error: ${e.type}", e)
            GoogleSignInResult.Failure(e.localizedMessage ?: "Google Sign-In failed.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e.cause is CancellationException) throw e.cause!!
            Log.e("Auth", "Firebase Google Sign-In failed", e)
            GoogleSignInResult.Failure(e.localizedMessage ?: "Sign-in failed. Check network and try again.")
        }
    }

    suspend fun signOut(auth: FirebaseAuth?, onDetachListeners: suspend () -> Unit) {
        withContext(NonCancellable) {
            runCatching { onDetachListeners() }
            runCatching {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            }
            runCatching {
                (auth ?: Firebase.auth).signOut()
            }
        }
    }
}
