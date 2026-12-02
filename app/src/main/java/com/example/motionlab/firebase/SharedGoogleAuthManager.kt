package com.example.motionlab.firebase

import android.content.Context
import android.content.SharedPreferences
import androidx.credentials.CredentialManager
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Granular Google authentication scopes supported by MOTIONLAB AI.
 * Base sign-in grants PROFILE_EMAIL + CLOUD_SYNC once; any feature needing an
 * additional scope requests ONLY that incremental scope without repeating sign-in.
 */
enum class GoogleOAuthScope(
  val scopeUri: String,
  val label: String,
  val description: String
) {
  PROFILE_EMAIL(
    scopeUri = "openid email profile",
    label = "Google Identity",
    description = "Verify your Google account across MOTIONLAB AI features"
  ),
  CLOUD_SYNC(
    scopeUri = "https://www.googleapis.com/auth/datastore",
    label = "Cloud Sync & Licensing",
    description = "Sync projects, snapshots, asset metadata, and verified licenses to Firestore"
  ),
  GOOGLE_DRIVE_BACKUP(
    scopeUri = "https://www.googleapis.com/auth/drive.file",
    label = "Google Drive Backup",
    description = "Incremental permission to export or import project packages with Google Drive"
  ),
  YOUTUBE_PUBLISH(
    scopeUri = "https://www.googleapis.com/auth/youtube.upload",
    label = "YouTube Export",
    description = "Incremental permission for direct YouTube publishing metadata"
  )
}

data class GoogleAuthRequest(
  val featureName: String,
  val reason: String,
  val requiredScope: GoogleOAuthScope = GoogleOAuthScope.CLOUD_SYNC,
  val isIncrementalScopeOnly: Boolean = false,
  val onAuthorized: () -> Unit = {},
  val onCancelled: () -> Unit = {}
)

data class GoogleAuthSessionState(
  val isConnected: Boolean = false,
  val uid: String? = null,
  val email: String = "",
  val displayName: String = "",
  val photoUrl: String? = null,
  val grantedScopes: Set<GoogleOAuthScope> = emptySet(),
  val connectedAtMs: Long? = null,
  val isSigningIn: Boolean = false,
  val authError: String? = null,
  val pendingRequest: GoogleAuthRequest? = null
)

/**
 * Centralized, reusable one-time Google Authentication session manager for MOTIONLAB AI.
 *
 * Rules enforced:
 * - Never blocks app startup or Home screen; opens shared sign-in ONLY when a Google-dependent
 *   feature explicitly calls [requestAuthIfNeeded].
 * - Maintains a single shared Firebase/Google session reused by every Google-dependent feature.
 * - Supports incremental scope consent without repeating full Google Sign-In.
 * - Completely separate from API-key authentication (SecureKeyVault / Gemini App Check).
 * - Never persists or logs raw OAuth ID tokens, access tokens, or refresh tokens.
 */
class SharedGoogleAuthManager(
  appContext: Context,
  private val firebaseAuth: FirebaseAuth? = runCatching { Firebase.auth }.getOrNull()
) {

  private val scopePrefs: SharedPreferences =
    appContext.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  private val _session = MutableStateFlow(buildSessionFromUser(firebaseAuth?.currentUser))
  val session: StateFlow<GoogleAuthSessionState> = _session.asStateFlow()

  private val authListener = FirebaseAuth.AuthStateListener { auth ->
    syncFromFirebaseUser(auth.currentUser)
  }

  init {
    firebaseAuth?.addAuthStateListener(authListener)
  }

  fun dispose() {
    firebaseAuth?.removeAuthStateListener(authListener)
  }

  fun isSignedIn(): Boolean = _session.value.isConnected && !_session.value.uid.isNullOrBlank()

  fun hasScope(scope: GoogleOAuthScope): Boolean =
    isSignedIn() && scope in _session.value.grantedScopes

  /**
   * Central gate for every Google-dependent feature.
   *
   * 1. Already signed in & scope granted -> executes [onAuthorized] immediately (no prompt).
   * 2. Already signed in, needs additional scope -> opens incremental permission prompt ONLY.
   * 3. Not signed in -> opens the shared Google Sign-In sheet and resumes [onAuthorized] after success.
   */
  fun requestAuthIfNeeded(
    featureName: String,
    reason: String,
    requiredScope: GoogleOAuthScope = GoogleOAuthScope.CLOUD_SYNC,
    onCancelled: () -> Unit = {},
    onAuthorized: () -> Unit
  ) {
    val current = _session.value
    if (current.isConnected && requiredScope in current.grantedScopes) {
      onAuthorized()
      return
    }
    val incrementalOnly = current.isConnected && requiredScope !in current.grantedScopes
    _session.update {
      it.copy(
        authError = null,
        pendingRequest = GoogleAuthRequest(
          featureName = featureName,
          reason = reason,
          requiredScope = requiredScope,
          isIncrementalScopeOnly = incrementalOnly,
          onAuthorized = onAuthorized,
          onCancelled = onCancelled
        )
      )
    }
  }

  /**
   * Launches the real Google Sign-In flow via Jetpack Credential Manager (GetSignInWithGoogleOption)
   * and bridges into Firebase Auth. On success, fulfills the pending feature callback automatically.
   */
  fun signInWithGoogle(
    context: Context,
    credentialManager: CredentialManager,
    scope: CoroutineScope
  ) {
    val pending = _session.value.pendingRequest
    _session.update { it.copy(isSigningIn = true, authError = null) }

    onGoogleSignInClicked(
      context = context,
      credentialManager = credentialManager,
      onAuthSuccess = {
        val user = firebaseAuth?.currentUser
        val granted = buildSet {
          add(GoogleOAuthScope.PROFILE_EMAIL)
          add(GoogleOAuthScope.CLOUD_SYNC)
          if (pending != null) add(pending.requiredScope)
        }
        if (user != null) {
          persistGrantedScopes(user.uid, loadGrantedScopes(user.uid) + granted)
        }
        val mergedScopes = if (user != null) loadGrantedScopes(user.uid) else granted
        _session.update {
          buildSessionFromUser(user).copy(
            grantedScopes = mergedScopes,
            isSigningIn = false,
            authError = null,
            pendingRequest = null
          )
        }
        pending?.onAuthorized?.invoke()
      },
      onAuthError = { msg ->
        _session.update { it.copy(isSigningIn = false, authError = msg) }
      },
      scope = scope,
      onAuthCancelled = {
        _session.update { it.copy(isSigningIn = false) }
      }
    )
  }

  /**
   * Grants ONLY the requested incremental scope on an existing signed-in Google session
   * without repeating full Google Sign-In.
   */
  fun approveIncrementalScope() {
    val current = _session.value
    val pending = current.pendingRequest ?: return
    val uid = current.uid ?: return
    val updatedScopes = current.grantedScopes + pending.requiredScope
    persistGrantedScopes(uid, updatedScopes)
    _session.update {
      it.copy(
        grantedScopes = updatedScopes,
        pendingRequest = null,
        authError = null
      )
    }
    pending.onAuthorized.invoke()
  }

  /**
   * Cancels any open Google Sign-In or incremental scope dialog and returns cleanly
   * to the previous screen with all unrelated features fully usable.
   */
  fun cancelPendingRequest() {
    val pending = _session.value.pendingRequest
    _session.update {
      it.copy(
        isSigningIn = false,
        authError = null,
        pendingRequest = null
      )
    }
    pending?.onCancelled?.invoke()
  }

  /**
   * Disconnects the shared Google account from Settings, clearing Credential Manager state
   * and signing out of Firebase Auth cleanly while keeping the app usable in local mode.
   */
  fun disconnectGoogleAccount(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onBeforeDisconnect: () -> Unit = {},
    onDisconnected: () -> Unit = {}
  ) {
    val uidToClear = _session.value.uid
    signOutFromMotionLab(
      credentialManager = credentialManager,
      scope = scope,
      onBeforeSignOut = {
        onBeforeDisconnect()
        if (!uidToClear.isNullOrBlank()) {
          clearGrantedScopes(uidToClear)
        }
      },
      onSignOutComplete = {
        _session.value = GoogleAuthSessionState(isConnected = false)
        onDisconnected()
      }
    )
  }

  /**
   * Exposed for JVM unit tests and auth-state sync without touching raw credentials.
   */
  internal fun setTestSessionState(
    uid: String?,
    email: String = "",
    displayName: String = "",
    scopes: Set<GoogleOAuthScope> = emptySet()
  ) {
    if (uid.isNullOrBlank()) {
      _session.value = GoogleAuthSessionState(isConnected = false)
    } else {
      val resolved = scopes.ifEmpty { setOf(GoogleOAuthScope.PROFILE_EMAIL, GoogleOAuthScope.CLOUD_SYNC) }
      persistGrantedScopes(uid, resolved)
      _session.value = GoogleAuthSessionState(
        isConnected = true,
        uid = uid,
        email = email,
        displayName = displayName,
        grantedScopes = resolved,
        connectedAtMs = System.currentTimeMillis()
      )
    }
  }

  private fun syncFromFirebaseUser(user: FirebaseUser?) {
    val pending = _session.value.pendingRequest
    if (user == null) {
      _session.update {
        GoogleAuthSessionState(
          isConnected = false,
          pendingRequest = it.pendingRequest
        )
      }
    } else {
      val base = buildSessionFromUser(user)
      _session.update {
        base.copy(
          isSigningIn = false,
          authError = null,
          pendingRequest = if (pending != null && !pending.isIncrementalScopeOnly) null else pending
        )
      }
    }
  }

  private fun buildSessionFromUser(user: FirebaseUser?): GoogleAuthSessionState {
    if (user == null) return GoogleAuthSessionState(isConnected = false)
    val savedScopes = loadGrantedScopes(user.uid).ifEmpty {
      setOf(GoogleOAuthScope.PROFILE_EMAIL, GoogleOAuthScope.CLOUD_SYNC)
    }
    return GoogleAuthSessionState(
      isConnected = true,
      uid = user.uid,
      email = user.email.orEmpty(),
      displayName = user.displayName?.takeIf { it.isNotBlank() }
        ?: user.email?.substringBefore("@").orEmpty().ifBlank { "Creator" },
      photoUrl = user.photoUrl?.toString(),
      grantedScopes = savedScopes,
      connectedAtMs = user.metadata?.lastSignInTimestamp ?: System.currentTimeMillis()
    )
  }

  private fun loadGrantedScopes(uid: String): Set<GoogleOAuthScope> {
    val raw = scopePrefs.getStringSet("scopes_$uid", null).orEmpty()
    return raw.mapNotNull { name -> runCatching { GoogleOAuthScope.valueOf(name) }.getOrNull() }.toSet()
  }

  private fun persistGrantedScopes(uid: String, scopes: Set<GoogleOAuthScope>) {
    scopePrefs.edit().putStringSet("scopes_$uid", scopes.map { it.name }.toSet()).apply()
  }

  private fun clearGrantedScopes(uid: String) {
    scopePrefs.edit().remove("scopes_$uid").apply()
  }

  companion object {
    private const val PREFS_NAME = "motionlab_google_auth_scopes_v1"
  }
}
