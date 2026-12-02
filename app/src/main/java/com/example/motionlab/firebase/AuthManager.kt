package com.example.motionlab.firebase

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.security.MessageDigest

private const val AUTH_TAG = "Auth"

internal tailrec fun Context.findActivity(): Activity? = when (this) {
  is Activity -> this
  is ContextWrapper -> baseContext.findActivity()
  else -> null
}

internal fun ensureFirebaseAuth(context: Context): FirebaseAuth? {
  return runCatching {
    if (FirebaseApp.getApps(context.applicationContext).isEmpty()) {
      FirebaseApp.initializeApp(context.applicationContext)
    }
    Firebase.auth
  }.getOrNull()
}

private fun resolveDefaultWebClientId(context: Context): String? {
  return try {
    context.getString(R.string.default_web_client_id).takeIf { it.isNotBlank() }
  } catch (_: Exception) {
    null
  }
}

/**
 * Computes the running APK's SHA-1 signing certificate fingerprint (AA:BB:...) for diagnostics.
 */
fun getAppSigningSha1(context: Context): String? {
  return try {
    val pm = context.packageManager
    val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
      info.signingInfo?.apkContentsSigners
    } else {
      @Suppress("DEPRECATION")
      pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures
    }
    val certBytes = signatures?.firstOrNull()?.toByteArray() ?: return null
    val digest = MessageDigest.getInstance("SHA-1").digest(certBytes)
    digest.joinToString(":") { b -> "%02X".format(b) }
  } catch (_: Exception) {
    null
  }
}

private fun buildSha1Hint(context: Context): String {
  val sha1 = getAppSigningSha1(context)
  return if (!sha1.isNullOrBlank()) {
    "\n\nAPK SHA-1: $sha1"
  } else {
    ""
  }
}

/**
 * Silent auto-sign-in for returning Google users (strictly 1 credential option per request).
 */
fun attemptAutoSignIn(
  context: Context,
  credentialManager: CredentialManager,
  onAuthSuccess: () -> Unit,
  onUnauthenticated: () -> Unit,
  scope: CoroutineScope
) {
  val firebaseAuth = ensureFirebaseAuth(context)
  if (firebaseAuth == null) {
    onUnauthenticated()
    return
  }
  if (firebaseAuth.currentUser != null) {
    onAuthSuccess()
    return
  }
  val clientId = resolveDefaultWebClientId(context) ?: run {
    onUnauthenticated()
    return
  }
  val activity = context.findActivity() ?: run {
    onUnauthenticated()
    return
  }
  val activeCredentialManager = CredentialManager.create(activity)
  val googleIdOption = GetGoogleIdOption.Builder()
    .setFilterByAuthorizedAccounts(true)
    .setServerClientId(clientId)
    .setAutoSelectEnabled(true)
    .build()
  val request = GetCredentialRequest.Builder()
    .addCredentialOption(googleIdOption)
    .build()

  scope.launch {
    try {
      val cred = activeCredentialManager.getCredential(activity, request).credential
      if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
        firebaseAuth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
        withContext(Dispatchers.Main) { onAuthSuccess() }
      } else {
        withContext(Dispatchers.Main) { onUnauthenticated() }
      }
    } catch (_: Exception) {
      withContext(Dispatchers.Main) { onUnauthenticated() }
    }
  }
}

/**
 * Interactive Google Sign-In using GetSignInWithGoogleOption (strictly 1 option per GetCredentialRequest).
 * If OEM Play Services throws NoCredentialException on the primary button request, runs a separate
 * single-option GetGoogleIdOption(filterByAuthorizedAccounts = false) request before reporting an error.
 */
fun onGoogleSignInClicked(
  context: Context,
  credentialManager: CredentialManager,
  onAuthSuccess: () -> Unit,
  onAuthError: (String) -> Unit,
  scope: CoroutineScope,
  onAuthCancelled: (String?) -> Unit = {}
) {
  val firebaseAuth = ensureFirebaseAuth(context)
  if (firebaseAuth == null) {
    onAuthError("Firebase is not initialized in this build. Please reinstall the latest APK.")
    return
  }
  val clientId = resolveDefaultWebClientId(context)
  if (clientId == null) {
    onAuthError("Google Sign-In Web Client ID (default_web_client_id) is missing in this build.")
    return
  }
  val activity = context.findActivity()
  if (activity == null) {
    onAuthError("Unable to launch Google Sign-In without an active Activity.")
    return
  }

  val activityCredentialManager = CredentialManager.create(activity)
  val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
  val primaryRequest = GetCredentialRequest.Builder()
    .addCredentialOption(signInOption)
    .build()

  scope.launch {
    try {
      val cred = try {
        activityCredentialManager.getCredential(activity, primaryRequest).credential
      } catch (noCred: NoCredentialException) {
        Log.w(AUTH_TAG, "Primary GetSignInWithGoogleOption returned NoCredentialException; trying separate Google ID request", noCred)
        val fallbackOption = GetGoogleIdOption.Builder()
          .setFilterByAuthorizedAccounts(false)
          .setServerClientId(clientId)
          .setAutoSelectEnabled(false)
          .build()
        val fallbackRequest = GetCredentialRequest.Builder()
          .addCredentialOption(fallbackOption)
          .build()
        activityCredentialManager.getCredential(activity, fallbackRequest).credential
      }

      if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
        firebaseAuth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
        withContext(Dispatchers.Main) { onAuthSuccess() }
      } else {
        withContext(Dispatchers.Main) {
          onAuthError("Unexpected credential type (${cred.type}) returned by Google Sign-In.")
        }
      }
    } catch (e: GetCredentialCancellationException) {
      val rawMsg = e.errorMessage?.toString().orEmpty().ifBlank { e.message.orEmpty() }
      Log.w(AUTH_TAG, "Google Sign-In cancelled or dismissed: $rawMsg", e)
      val looksLikeConfigFailure = rawMsg.contains("16", ignoreCase = true) ||
        rawMsg.contains("10", ignoreCase = true) ||
        rawMsg.contains("284", ignoreCase = true) ||
        rawMsg.contains("developer", ignoreCase = true) ||
        rawMsg.contains("reauth", ignoreCase = true) ||
        rawMsg.contains("blocked", ignoreCase = true) ||
        rawMsg.contains("matching credential", ignoreCase = true)
      val diagnosticMsg = if (looksLikeConfigFailure) {
        "Google Play Services rejected sign-in ($rawMsg). Please check internet connection and reinstall the latest signed APK.${buildSha1Hint(context)}"
      } else {
        "Google Sign-In was cancelled before completion. Tap 'Continue with Google' to try again.${buildSha1Hint(context)}"
      }
      withContext(Dispatchers.Main) {
        if (looksLikeConfigFailure) onAuthError(diagnosticMsg) else onAuthCancelled(diagnosticMsg)
      }
    } catch (e: NoCredentialException) {
      val rawMsg = e.errorMessage?.toString().orEmpty().ifBlank { e.message.orEmpty() }
      Log.w(AUTH_TAG, "No Google credential available: $rawMsg", e)
      withContext(Dispatchers.Main) {
        onAuthError("No Google account available on this device ($rawMsg). Make sure a Google account is signed in under Android Settings.${buildSha1Hint(context)}")
      }
    } catch (e: GetCredentialException) {
      val rawMsg = e.errorMessage?.toString().orEmpty().ifBlank { e.localizedMessage ?: e.javaClass.simpleName }
      Log.e(AUTH_TAG, "Credential Manager error: ${e.type} - $rawMsg", e)
      withContext(Dispatchers.Main) {
        onAuthError("Google Sign-In error (${e.type}): $rawMsg${buildSha1Hint(context)}")
      }
    } catch (e: Exception) {
      Log.e(AUTH_TAG, "Google Sign-In failed", e)
      val msg = e.localizedMessage ?: "Sign-in failed. Please try again."
      withContext(Dispatchers.Main) {
        onAuthError("Firebase Google Sign-In failed: $msg${buildSha1Hint(context)}")
      }
    }
  }
}

/**
 * Safe sign-out clearing Credential Manager state inside NonCancellable before auth.signOut().
 */
fun signOutFromMotionLab(
  credentialManager: CredentialManager,
  scope: CoroutineScope,
  onBeforeSignOut: () -> Unit = {},
  onSignOutComplete: () -> Unit = {}
) {
  scope.launch {
    withContext(NonCancellable) {
      try {
        onBeforeSignOut()
        credentialManager.clearCredentialState(ClearCredentialStateRequest())
      } catch (e: Exception) {
        Log.w(AUTH_TAG, "Failed to clear credential state: ${e.message}")
      } finally {
        runCatching { Firebase.auth.signOut() }
        withContext(Dispatchers.Main) { onSignOutComplete() }
      }
    }
  }
}
