package com.example.motionlab.data

import android.content.Context
import com.example.R
import com.example.motionlab.firebase.OperationType
import com.example.motionlab.firebase.handleFirestoreError
import com.example.motionlab.model.*
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class FirestoreRepository private constructor(
  private val dbProvider: () -> FirebaseFirestore
) {

  constructor(db: FirebaseFirestore) : this({ db })

  constructor(context: Context) : this({
    val appCtx = context.applicationContext
    FirebaseFirestore.getInstance(appCtx.getString(R.string.firestore_database_id))
  })

  private val db: FirebaseFirestore by lazy { dbProvider() }

  private val auth
    get() = runCatching { Firebase.auth }.getOrNull()

  companion object {
    const val BOOTSTRAP_ADMIN_EMAIL = "foysalahamad102@gmail.com"
    val BOOTSTRAP_ADMIN_EMAILS = setOf(
      "foysalahamad102@gmail.com",
      "fyslahm28@gmail.com"
    )
  }

  fun isAuthenticated(): Boolean = auth?.currentUser != null

  private fun requireUserId(): String {
    return auth?.currentUser?.uid
      ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
  }

  private fun currentUserEmail(): String = auth?.currentUser?.email ?: ""

  private fun currentUserDisplayName(): String =
    auth?.currentUser?.displayName?.takeIf { it.isNotBlank() }
      ?: currentUserEmail().substringBefore("@").takeIf { it.isNotBlank() }
      ?: "Creator"

  private fun isCurrentUserBootstrapAdmin(): Boolean {
    val user = auth?.currentUser ?: return false
    val email = user.email?.trim()?.lowercase() ?: return false
    return email in BOOTSTRAP_ADMIN_EMAILS && user.isEmailVerified
  }

  private fun isExpiryDatePast(expiryDate: String): Boolean {
    val clean = expiryDate.trim()
    if (clean.isBlank() || clean.startsWith("2099")) return false
    return try {
      val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
        isLenient = false
      }
      val parsed = sdf.parse(clean) ?: return false
      val endOfExpiryDayMs = parsed.time + (24L * 60L * 60L * 1000L) - 1L
      System.currentTimeMillis() > endOfExpiryDayMs
    } catch (_: Exception) {
      false
    }
  }

  // ------------------------------------------------------------------
  // 1. User Profile & License Management
  // ------------------------------------------------------------------
  suspend fun ensureUserProfile(): Result<LicenseState> {
    val uid = auth?.currentUser?.uid
      ?: return Result.failure(IllegalStateException("Not authenticated"))
    val docPath = "users/$uid"
    return try {
      val docRef = db.collection("users").document(uid)
      val snap = docRef.get().await()
      val bootstrapAdmin = isCurrentUserBootstrapAdmin()
      if (snap.exists()) {
        val currentProfile = parseUserProfile(snap, uid)
        // If this user is a bootstrap admin (e.g. foysalahamad102@gmail.com) and their existing doc
        // is not yet elevated to admin + full permissions, automatically upgrade it in Firestore.
        if (bootstrapAdmin && (currentProfile.role != "admin" || currentProfile.activePermissions.size < FeaturePermission.entries.size)) {
          val allPerms = FeaturePermission.entries.map { it.name }
          docRef.update(
            mapOf(
              "role" to "admin",
              "tier" to LicenseTier.STUDIO_ENTERPRISE.name,
              "active" to true,
              "suspended" to false,
              "licenseKey" to "ADMIN-STUDIO-MASTER",
              "maxDevices" to 10,
              "exportMonthlyLimit" to 10000,
              "expiryDate" to "2099-12-31",
              "permissions" to allPerms,
              "updatedAt" to FieldValue.serverTimestamp()
            )
          ).await()
          val refreshed = docRef.get().await()
          return Result.success(parseUserProfile(refreshed, uid))
        }
        // If non-admin user's redeemed license has expired, automatically revert their Firestore profile to standard Free user
        if (!bootstrapAdmin && currentProfile.role != "admin" && currentProfile.licenseKey.isNotBlank() && isExpiryDatePast(currentProfile.expiryDate)) {
          revertExpiredUserLicenseToFree(uid)
          val refreshed = docRef.get().await()
          return Result.success(parseUserProfile(refreshed, uid))
        }
        Result.success(currentProfile)
      } else {
        val initialPerms = if (bootstrapAdmin) {
          FeaturePermission.entries.map { it.name }
        } else {
          LicenseState.DEFAULT_FREE_PERMISSIONS.map { it.name }
        }
        val payload = buildMap<String, Any> {
          put("userId", uid)
          put("email", currentUserEmail().ifBlank { "$uid@motionlab.ai" }.take(254))
          put("displayName", currentUserDisplayName().take(120))
          auth?.currentUser?.photoUrl?.toString()?.take(1000)?.takeIf { it.isNotBlank() }?.let {
            put("photoUrl", it)
          }
          put("role", if (bootstrapAdmin) "admin" else "user")
          put("tier", if (bootstrapAdmin) LicenseTier.STUDIO_ENTERPRISE.name else LicenseTier.FREE.name)
          put("active", true)
          put("suspended", false)
          put("licenseKey", if (bootstrapAdmin) "ADMIN-STUDIO-MASTER" else "")
          put("maxDevices", if (bootstrapAdmin) 10 else 1)
          put("exportCountMonth", 0)
          put("exportMonthlyLimit", if (bootstrapAdmin) 10000 else 10)
          put("expiryDate", "2099-12-31")
          put("permissions", initialPerms)
          put("createdAt", FieldValue.serverTimestamp())
          put("updatedAt", FieldValue.serverTimestamp())
        }
        docRef.set(payload).await()
        val createdSnap = docRef.get().await()
        Result.success(parseUserProfile(createdSnap, uid))
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, docPath)
      Result.failure(e)
    }
  }

  suspend fun revertExpiredUserLicenseToFree(uid: String): Result<Unit> {
    val docPath = "users/$uid"
    return try {
      db.collection("users").document(uid).update(
        mapOf(
          "licenseKey" to "",
          "tier" to LicenseTier.FREE.name,
          "maxDevices" to 1,
          "assignedDeviceId" to "",
          "exportMonthlyLimit" to 10,
          "expiryDate" to "2099-12-31",
          "permissions" to LicenseState.DEFAULT_FREE_PERMISSIONS.map { it.name },
          "updatedAt" to FieldValue.serverTimestamp()
        )
      ).await()
      logAuditEvent("LICENSE_EXPIRED", "License expired; account automatically reverted to standard user tier", "NORMAL")
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docPath)
      Result.failure(e)
    }
  }

  fun observeUserProfile(): Flow<LicenseState> = flow {
    val uid = requireUserId()
    val path = "users/$uid"
    emitAll(
      db.collection("users").document(uid)
        .snapshots()
        .map { snap ->
          if (snap.exists()) parseUserProfile(snap, uid)
          else LicenseState(userId = uid, ownerEmail = currentUserEmail(), displayName = currentUserDisplayName())
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth?.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.GET, path)
          }
          throw error
        }
    )
  }

  suspend fun incrementMonthlyExportCount(currentCount: Int): Result<Unit> {
    val uid = auth?.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
    val docPath = "users/$uid"
    return try {
      db.collection("users").document(uid)
        .update(
          mapOf(
            "exportCountMonth" to (currentCount + 1),
            "updatedAt" to FieldValue.serverTimestamp()
          )
        ).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun redeemLicenseKey(rawCode: String, deviceId: String = ""): Result<LicenseTier> {
    val uid = auth?.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
    val code = rawCode.trim().uppercase()
    if (code.length < 4 || code.length > 64 || !code.matches(Regex("^[A-Za-z0-9._-]+$"))) {
      return Result.failure(IllegalArgumentException("License key format is invalid (use 4-64 letters, numbers, or dashes)."))
    }
    val safeDeviceId = deviceId.trim().take(120)
    val licPath = "licenses/$code"
    return try {
      val licRef = db.collection("licenses").document(code)
      val licSnap = licRef.get().await()
      if (!licSnap.exists()) {
        return Result.failure(IllegalArgumentException("License key '$code' was not found."))
      }
      val lic = licSnap.toObject(ManagedLicenseRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        ?: return Result.failure(IllegalStateException("Invalid license record."))
      if (!lic.active) {
        return Result.failure(IllegalStateException("License key '$code' has been revoked or deactivated."))
      }
      if (isExpiryDatePast(lic.expiryDate)) {
        return Result.failure(IllegalStateException("License key '$code' expired on ${lic.expiryDate}."))
      }
      if (lic.assignedUserId.isNotBlank() && lic.assignedUserId != uid) {
        return Result.failure(IllegalStateException("License key '$code' is already bound to another account/device."))
      }
      if (lic.assignedDeviceId.isNotBlank() && safeDeviceId.isNotBlank() && lic.assignedDeviceId != safeDeviceId) {
        return Result.failure(IllegalStateException("License key '$code' is locked to a single device and is already active on another device."))
      }

      // 1. Bind license to this account & single device
      if (lic.assignedUserId.isBlank() || (lic.assignedDeviceId.isBlank() && safeDeviceId.isNotBlank())) {
        val claimMap = mutableMapOf<String, Any>(
          "assignedUserId" to uid,
          "assignedEmail" to currentUserEmail(),
          "updatedAt" to FieldValue.serverTimestamp()
        )
        if (safeDeviceId.isNotBlank()) {
          claimMap["assignedDeviceId"] = safeDeviceId
        }
        licRef.update(claimMap).await()
      }

      // 2. Apply verified entitlements to user profile
      val userPath = "users/$uid"
      try {
        val userUpdate = mutableMapOf<String, Any>(
          "licenseKey" to code,
          "tier" to lic.tier,
          "maxDevices" to 1,
          "exportMonthlyLimit" to lic.exportMonthlyLimit,
          "expiryDate" to lic.expiryDate,
          "permissions" to lic.permissions,
          "active" to true,
          "updatedAt" to FieldValue.serverTimestamp()
        )
        if (safeDeviceId.isNotBlank()) {
          userUpdate["assignedDeviceId"] = safeDeviceId
        }
        db.collection("users").document(uid).update(userUpdate).await()
      } catch (e: Exception) {
        handleFirestoreError(e, OperationType.UPDATE, userPath)
        return Result.failure(e)
      }

      logAuditEvent("LICENSE_REDEEMED", "Activated license $code (${lic.tier}, expires ${lic.expiryDate}) on device $safeDeviceId", "NORMAL")
      Result.success(lic.resolvedTier())
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, licPath)
      Result.failure(e)
    }
  }

  // Admin: update own/target user permissions & tier
  suspend fun adminUpdateUserEntitlements(
    targetUserId: String,
    tier: LicenseTier,
    permissions: Set<FeaturePermission>,
    exportMonthlyLimit: Int,
    suspended: Boolean
  ): Result<Unit> {
    val docPath = "users/$targetUserId"
    return try {
      requireUserId()
      db.collection("users").document(targetUserId).update(
        mapOf(
          "tier" to tier.name,
          "permissions" to permissions.map { it.name },
          "exportMonthlyLimit" to exportMonthlyLimit.coerceIn(0, 100000),
          "suspended" to suspended,
          "active" to !suspended,
          "updatedAt" to FieldValue.serverTimestamp()
        )
      ).await()
      logAuditEvent("ADMIN_USER_UPDATE", "Updated entitlements for $targetUserId -> ${tier.name}", "WARNING")
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docPath)
      Result.failure(e)
    }
  }

  // Admin: manage license catalog
  fun observeManagedLicenses(): Flow<List<ManagedLicenseRecord>> = flow {
    val uid = requireUserId()
    val path = "licenses"
    emitAll(
      db.collection("licenses")
        .orderBy("createdAt", Query.Direction.DESCENDING)
        .snapshots()
        .map { snap ->
          snap.toObjects(ManagedLicenseRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth?.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
          }
          throw error
        }
    )
  }

  suspend fun createManagedLicense(
    code: String,
    tier: LicenseTier,
    maxDevices: Int,
    exportMonthlyLimit: Int,
    expiryDate: String,
    permissions: Set<FeaturePermission>
  ): Result<String> {
    val normalized = code.trim().uppercase()
    if (normalized.length < 4 || normalized.length > 64 || !normalized.matches(Regex("^[A-Za-z0-9._-]+$"))) {
      return Result.failure(IllegalArgumentException("Invalid license code format (use 4-64 letters, numbers, or dashes)."))
    }
    val docPath = "licenses/$normalized"
    return try {
      val uid = requireUserId()
      val payload = mapOf(
        "code" to normalized,
        "tier" to tier.name,
        "active" to true,
        "maxDevices" to 1, // Strict 1 license key = 1 device
        "exportMonthlyLimit" to exportMonthlyLimit.coerceIn(0, 100000),
        "expiryDate" to expiryDate.take(32),
        "permissions" to permissions.map { it.name },
        "assignedUserId" to "",
        "assignedEmail" to "",
        "assignedDeviceId" to "",
        "createdBy" to uid,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
      )
      db.collection("licenses").document(normalized).set(payload).await()
      logAuditEvent("LICENSE_CREATED", "Issued 1-device license $normalized (${tier.displayName}, expires $expiryDate)", "NORMAL")
      Result.success(normalized)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun toggleLicenseActive(code: String, active: Boolean): Result<Unit> {
    val docPath = "licenses/$code"
    return try {
      requireUserId()
      db.collection("licenses").document(code).update(
        mapOf("active" to active, "updatedAt" to FieldValue.serverTimestamp())
      ).await()
      logAuditEvent("LICENSE_TOGGLE", "License $code set active=$active", "WARNING")
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.UPDATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun deleteManagedLicense(code: String): Result<Unit> {
    val docPath = "licenses/$code"
    return try {
      requireUserId()
      db.collection("licenses").document(code).delete().await()
      logAuditEvent("LICENSE_DELETED", "Deleted license $code", "WARNING")
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, docPath)
      Result.failure(e)
    }
  }

  // ------------------------------------------------------------------
  // 2. Video Projects & Version History
  // ------------------------------------------------------------------
  fun observeProjects(): Flow<List<MotionLabProject>> = flow {
    val uid = requireUserId()
    val path = "users/$uid/projects"
    emitAll(
      db.collection("users").document(uid).collection("projects")
        .orderBy("updatedAt", Query.Direction.DESCENDING)
        .snapshots()
        .map { snap -> snap.documents.mapNotNull { parseProject(it) } }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth?.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
          }
          throw error
        }
    )
  }

  suspend fun saveProject(project: MotionLabProject, forceCreate: Boolean = false): Result<String> {
    val uid = auth?.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
    val safeId = sanitizeDocId(project.id)
    val docPath = "users/$uid/projects/$safeId"
    return try {
      val docRef = db.collection("users").document(uid).collection("projects").document(safeId)
      val exists = if (forceCreate) false else docRef.get().await().exists()
      val mutableFields = projectToFirestoreMap(uid, project, includeCreatedAt = !exists)
      if (exists) {
        docRef.update(mutableFields).await()
      } else {
        docRef.set(mutableFields).await()
      }
      Result.success(safeId)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.WRITE, docPath)
      Result.failure(e)
    }
  }

  suspend fun deleteProject(projectId: String): Result<Unit> {
    val uid = auth?.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
    val docPath = "users/$uid/projects/$projectId"
    return try {
      db.collection("users").document(uid).collection("projects").document(projectId).delete().await()
      logAuditEvent("PROJECT_DELETED", "Deleted project $projectId", "WARNING")
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, docPath)
      Result.failure(e)
    }
  }

  fun observeProjectVersions(projectId: String): Flow<List<ProjectVersion>> = flow {
    val uid = requireUserId()
    val path = "users/$uid/projects/$projectId/versions"
    emitAll(
      db.collection("users").document(uid)
        .collection("projects").document(projectId)
        .collection("versions")
        .orderBy("createdAt", Query.Direction.DESCENDING)
        .snapshots()
        .map { snap -> snap.documents.mapNotNull { parseVersion(it) } }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth?.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
          }
          throw error
        }
    )
  }

  suspend fun createProjectVersionSnapshot(
    project: MotionLabProject,
    versionNumber: Int,
    description: String
  ): Result<Unit> {
    val uid = auth?.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
    val safeProjId = sanitizeDocId(project.id)
    val verId = "ver_${versionNumber}_${System.currentTimeMillis()}"
    val docPath = "users/$uid/projects/$safeProjId/versions/$verId"
    return try {
      val payload = mapOf(
        "userId" to uid,
        "projectId" to safeProjId,
        "versionNumber" to versionNumber.coerceIn(1, 10000),
        "description" to description.ifBlank { "Saved snapshot" }.take(300),
        "clipCount" to project.videoClips.size.coerceIn(0, 200),
        "durationMs" to project.durationMs.coerceIn(0L, 7200000L),
        "snapshotTitle" to project.title.ifBlank { "Untitled Project" }.take(140),
        "clips" to project.videoClips.take(200).map { clipToMap(it) },
        "audioTracks" to project.audioTracks.take(100).map { audioToMap(it) },
        "subtitles" to project.subtitles.take(1000).map { subtitleToMap(it) },
        "textOverlays" to project.textOverlays.take(200).map { textOverlayToMap(it) },
        "createdAt" to FieldValue.serverTimestamp()
      )
      db.collection("users").document(uid)
        .collection("projects").document(safeProjId)
        .collection("versions").document(verId)
        .set(payload)
        .await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, docPath)
      Result.failure(e)
    }
  }

  // ------------------------------------------------------------------
  // 3. Media Assets Library
  // ------------------------------------------------------------------
  fun observeAssets(): Flow<List<MediaAssetRecord>> = flow {
    val uid = requireUserId()
    val path = "users/$uid/assets"
    emitAll(
      db.collection("users").document(uid).collection("assets")
        .orderBy("createdAt", Query.Direction.DESCENDING)
        .snapshots()
        .map { snap ->
          snap.toObjects(MediaAssetRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth?.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
          }
          throw error
        }
    )
  }

  suspend fun saveAsset(
    title: String,
    assetType: AssetType,
    folder: String,
    format: String,
    durationMs: Long,
    sizeBytes: Long,
    localUri: String,
    mimeType: String
  ): Result<String> {
    val uid = auth?.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
    val assetId = "asset_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
    val docPath = "users/$uid/assets/$assetId"
    return try {
      val payload = mapOf(
        "userId" to uid,
        "title" to title.ifBlank { "Untitled Asset" }.take(200),
        "assetType" to assetType.name,
        "folder" to folder.ifBlank { "Imports" }.take(80),
        "format" to format.ifBlank { "FILE" }.take(32),
        "durationMs" to durationMs.coerceIn(0L, 7200000L),
        "sizeBytes" to sizeBytes.coerceIn(0L, Int.MAX_VALUE.toLong()),
        "localUri" to localUri.take(1000),
        "mimeType" to mimeType.take(120),
        "createdAt" to FieldValue.serverTimestamp()
      )
      db.collection("users").document(uid).collection("assets").document(assetId).set(payload).await()
      Result.success(assetId)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, docPath)
      Result.failure(e)
    }
  }

  suspend fun deleteAsset(assetId: String): Result<Unit> {
    val uid = auth?.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
    val docPath = "users/$uid/assets/$assetId"
    return try {
      db.collection("users").document(uid).collection("assets").document(assetId).delete().await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.DELETE, docPath)
      Result.failure(e)
    }
  }

  // ------------------------------------------------------------------
  // 4. Export History
  // ------------------------------------------------------------------
  fun observeExports(): Flow<List<ExportJobRecord>> = flow {
    val uid = requireUserId()
    val path = "users/$uid/exports"
    emitAll(
      db.collection("users").document(uid).collection("exports")
        .orderBy("createdAt", Query.Direction.DESCENDING)
        .snapshots()
        .map { snap ->
          snap.toObjects(ExportJobRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth?.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
          }
          throw error
        }
    )
  }

  suspend fun recordExport(
    projectId: String,
    projectTitle: String,
    fileName: String,
    resolution: String,
    fps: Int,
    burnInSubtitles: Boolean,
    fileSizeBytes: Long,
    outputUri: String,
    status: String
  ): Result<String> {
    val uid = auth?.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
    val expId = "exp_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
    val docPath = "users/$uid/exports/$expId"
    return try {
      val safeFps = if (fps in listOf(24, 30, 60)) fps else 30
      val safeStatus = if (status in listOf("COMPLETED", "FAILED", "CANCELLED")) status else "FAILED"
      val payload = mapOf(
        "userId" to uid,
        "projectId" to sanitizeDocId(projectId),
        "projectTitle" to projectTitle.ifBlank { "Untitled" }.take(140),
        "fileName" to fileName.ifBlank { "export.mp4" }.take(200),
        "resolution" to resolution.take(32),
        "fps" to safeFps,
        "burnInSubtitles" to burnInSubtitles,
        "fileSizeBytes" to fileSizeBytes.coerceIn(0L, Int.MAX_VALUE.toLong()),
        "outputUri" to outputUri.take(1000),
        "status" to safeStatus,
        "createdAt" to FieldValue.serverTimestamp()
      )
      db.collection("users").document(uid).collection("exports").document(expId).set(payload).await()
      Result.success(expId)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, docPath)
      Result.failure(e)
    }
  }

  // ------------------------------------------------------------------
  // 5. Immutable Audit Logs
  // ------------------------------------------------------------------
  fun observeAuditLogs(isAdmin: Boolean): Flow<List<AuditLogEntry>> = flow {
    val uid = requireUserId()
    val path = "auditLogs"
    val query = if (isAdmin) {
      db.collection("auditLogs")
        .orderBy("createdAt", Query.Direction.DESCENDING)
        .limit(50)
    } else {
      db.collection("auditLogs")
        .whereEqualTo("actorUid", uid)
        .limit(50)
    }
    emitAll(
      query.snapshots()
        .map { snap ->
          snap.documents.mapNotNull { doc ->
            val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return@mapNotNull null
            val ts = (data["createdAt"] as? Timestamp)?.toDate()?.time ?: System.currentTimeMillis()
            AuditLogEntry(
              id = doc.id,
              actorUid = data["actorUid"] as? String ?: "",
              actorEmail = data["actorEmail"] as? String ?: "",
              timestamp = ts,
              eventType = data["eventType"] as? String ?: "EVENT",
              description = data["description"] as? String ?: "",
              severity = data["severity"] as? String ?: "NORMAL"
            )
          }.sortedByDescending { it.timestamp }
        }
        .catch { error ->
          val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (firestoreError == null && error is CancellationException) throw error
          val exceptionToLog = firestoreError ?: (error as? Exception)
          if (exceptionToLog != null && auth?.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, OperationType.LIST, path)
          }
          throw error
        }
    )
  }

  suspend fun logAuditEvent(
    eventType: String,
    description: String,
    severity: String = "NORMAL"
  ): Result<Unit> {
    val uid = auth?.currentUser?.uid ?: return Result.failure(IllegalStateException("Not authenticated"))
    val logId = "log_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
    val docPath = "auditLogs/$logId"
    return try {
      val safeSeverity = if (severity in listOf("NORMAL", "WARNING", "CRITICAL")) severity else "NORMAL"
      val payload = mapOf(
        "actorUid" to uid,
        "actorEmail" to currentUserEmail().take(254),
        "eventType" to eventType.ifBlank { "SYSTEM" }.take(64),
        "description" to description.ifBlank { "Action recorded" }.take(500),
        "severity" to safeSeverity,
        "createdAt" to FieldValue.serverTimestamp()
      )
      db.collection("auditLogs").document(logId).set(payload).await()
      Result.success(Unit)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      handleFirestoreError(e, OperationType.CREATE, docPath)
      Result.failure(e)
    }
  }

  // ------------------------------------------------------------------
  // Native Map Serializers & Safe Deserializers
  // ------------------------------------------------------------------
  private fun sanitizeDocId(raw: String): String {
    val cleaned = raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(120)
    return if (cleaned.isNotBlank()) cleaned else "proj_${System.currentTimeMillis()}"
  }

  private fun parseUserProfile(doc: DocumentSnapshot, uid: String): LicenseState {
    val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return LicenseState(userId = uid)
    val email = (data["email"] as? String ?: currentUserEmail()).trim()
    val isBootstrapAdmin = email.lowercase() in BOOTSTRAP_ADMIN_EMAILS
    val rawRole = data["role"] as? String ?: "user"
    val role = if (isBootstrapAdmin || rawRole == "admin") "admin" else rawRole
    val rawTier = data["tier"] as? String ?: LicenseTier.FREE.name
    val parsedTier = enumValues<LicenseTier>().firstOrNull { it.name == rawTier } ?: LicenseTier.FREE
    val tier = if (role == "admin") LicenseTier.STUDIO_ENTERPRISE else parsedTier
    val rawPerms = (data["permissions"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
    val parsedPerms = rawPerms.mapNotNull { code ->
      enumValues<FeaturePermission>().firstOrNull { it.name == code || it.code == code }
    }.toSet()
    val perms = when {
      role == "admin" -> FeaturePermission.entries.toSet()
      parsedPerms.isEmpty() -> LicenseState.DEFAULT_FREE_PERMISSIONS
      else -> parsedPerms + FeaturePermission.AI_CODE_BRIDGE
    }
    return LicenseState(
      userId = uid,
      displayName = data["displayName"] as? String ?: currentUserDisplayName(),
      role = role,
      licenseKey = data["licenseKey"] as? String ?: "",
      tier = tier,
      isActive = data["active"] as? Boolean ?: true,
      isSuspended = if (role == "admin") false else (data["suspended"] as? Boolean ?: false),
      ownerEmail = email,
      expiryDate = data["expiryDate"] as? String ?: "2099-12-31",
      activeDevices = 1,
      maxDevices = (data["maxDevices"] as? Number)?.toInt() ?: 1,
      assignedDeviceId = data["assignedDeviceId"] as? String ?: "",
      activePermissions = perms,
      exportCountMonth = (data["exportCountMonth"] as? Number)?.toInt() ?: 0,
      exportMonthlyLimit = if (role == "admin") maxOf((data["exportMonthlyLimit"] as? Number)?.toInt() ?: 10000, 10000)
      else ((data["exportMonthlyLimit"] as? Number)?.toInt() ?: 10)
    )
  }

  private fun projectToFirestoreMap(
    uid: String,
    p: MotionLabProject,
    includeCreatedAt: Boolean
  ): Map<String, Any> {
    val map = mutableMapOf<String, Any>(
      "userId" to uid,
      "title" to p.title.ifBlank { "Untitled Project" }.take(140),
      "description" to p.description.take(2000),
      "aspectRatio" to p.aspectRatio.name,
      "resolution" to p.resolution.name,
      "fps" to (if (p.fps in listOf(24, 30, 60)) p.fps else 30),
      "durationMs" to p.durationMs.coerceIn(0L, 7200000L),
      "coverResName" to p.coverResName.ifBlank { DrawableNameMapper.toName(p.coverDrawableRes) }.take(120),
      "activeEffect" to p.activeEffect.name,
      "activeMask" to p.activeMask.name,
      "overlayOpacity" to p.overlayOpacity.coerceIn(0f, 1f).toDouble(),
      "archived" to p.isArchived,
      "versionCount" to p.versionCount.coerceIn(0, 10000),
      "clips" to p.videoClips.take(200).map { clipToMap(it) },
      "audioTracks" to p.audioTracks.take(100).map { audioToMap(it) },
      "subtitles" to p.subtitles.take(1000).map { subtitleToMap(it) },
      "textOverlays" to p.textOverlays.take(200).map { textOverlayToMap(it) },
      "scenes" to p.scenes.take(100).map { sceneToMap(it) },
      "stickers" to p.stickers.take(200).map { stickerToMap(it) },
      "keyframes" to p.keyframes.take(300).map { keyframeToMap(it) },
      "updatedAt" to FieldValue.serverTimestamp()
    )
    if (p.coverUri.isNotBlank()) map["coverUri"] = p.coverUri.take(1000)
    if (p.overlayUri.isNotBlank()) map["overlayUri"] = p.overlayUri.take(1000)
    if (includeCreatedAt) map["createdAt"] = FieldValue.serverTimestamp()
    return map
  }

  private fun parseProject(doc: DocumentSnapshot): MotionLabProject? {
    val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
    val aspect = enumValues<AspectRatio>().firstOrNull { it.name == data["aspectRatio"] } ?: AspectRatio.RATIO_16_9
    val res = enumValues<ExportResolution>().firstOrNull { it.name == data["resolution"] } ?: ExportResolution.RES_1080P
    val effect = enumValues<VideoEffect>().firstOrNull { it.name == data["activeEffect"] } ?: VideoEffect.NONE
    val mask = enumValues<MaskShape>().firstOrNull { it.name == data["activeMask"] } ?: MaskShape.NONE
    val coverName = data["coverResName"] as? String ?: ""
    val createdMs = (data["createdAt"] as? Timestamp)?.toDate()?.time ?: System.currentTimeMillis()
    val updatedMs = (data["updatedAt"] as? Timestamp)?.toDate()?.time ?: createdMs

    return MotionLabProject(
      id = doc.id,
      title = data["title"] as? String ?: "Untitled Project",
      description = data["description"] as? String ?: "",
      aspectRatio = aspect,
      resolution = res,
      fps = (data["fps"] as? Number)?.toInt() ?: 30,
      durationMs = (data["durationMs"] as? Number)?.toLong() ?: 0L,
      videoClips = parseClips(data["clips"]),
      audioTracks = parseAudioTracks(data["audioTracks"]),
      subtitles = parseSubtitles(data["subtitles"]),
      textOverlays = parseTextOverlays(data["textOverlays"]),
      scenes = parseScenes(data["scenes"]),
      stickers = parseStickers(data["stickers"]),
      keyframes = parseKeyframes(data["keyframes"]),
      activeEffect = effect,
      activeMask = mask,
      overlayUri = data["overlayUri"] as? String ?: "",
      overlayOpacity = (data["overlayOpacity"] as? Number)?.toFloat() ?: 0.45f,
      coverDrawableRes = DrawableNameMapper.toResId(coverName),
      coverResName = coverName,
      coverUri = data["coverUri"] as? String ?: "",
      createdAt = createdMs,
      updatedAt = updatedMs,
      isArchived = data["archived"] as? Boolean ?: false,
      versionCount = (data["versionCount"] as? Number)?.toInt() ?: 1
    )
  }

  private fun parseVersion(doc: DocumentSnapshot): ProjectVersion? {
    val data = doc.getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
    val ts = (data["createdAt"] as? Timestamp)?.toDate()?.time ?: System.currentTimeMillis()
    return ProjectVersion(
      versionId = doc.id,
      versionNumber = (data["versionNumber"] as? Number)?.toInt() ?: 1,
      timestamp = ts,
      description = data["description"] as? String ?: "Snapshot",
      clipCount = (data["clipCount"] as? Number)?.toInt() ?: 0,
      durationMs = (data["durationMs"] as? Number)?.toLong() ?: 0L,
      snapshotTitle = data["snapshotTitle"] as? String ?: "",
      snapshotClips = parseClips(data["clips"]),
      snapshotAudioTracks = parseAudioTracks(data["audioTracks"]),
      snapshotSubtitles = parseSubtitles(data["subtitles"]),
      snapshotTextOverlays = parseTextOverlays(data["textOverlays"])
    )
  }

  private fun clipToMap(c: VideoClip): Map<String, Any> = mapOf(
    "id" to c.id,
    "name" to c.name.take(120),
    "thumbResName" to DrawableNameMapper.toName(c.thumbnailRes),
    "mediaUri" to c.mediaUri.take(1000),
    "mediaType" to c.mediaType.name,
    "durationMs" to c.durationMs,
    "startOffsetMs" to c.startOffsetMs,
    "trimStartMs" to c.trimStartMs,
    "trimEndMs" to c.trimEndMs,
    "volume" to c.volume.toDouble(),
    "speed" to c.speed.toDouble(),
    "filter" to c.filter.name,
    "brightness" to c.brightness.toDouble(),
    "contrast" to c.contrast.toDouble(),
    "saturation" to c.saturation.toDouble(),
    "muted" to c.isMuted,
    "transition" to c.transition.name,
    "animation" to c.animation.name,
    "cropAspect" to c.cropAspect,
    "scale" to c.scale.toDouble(),
    "rotationDeg" to c.rotationDeg.toDouble(),
    "posX" to c.posX.toDouble(),
    "posY" to c.posY.toDouble(),
    "opacity" to c.opacity.toDouble(),
    "highlights" to c.highlights.toDouble(),
    "shadows" to c.shadows.toDouble(),
    "temperature" to c.temperature.toDouble(),
    "tint" to c.tint.toDouble(),
    "lutPreset" to c.lutPreset.name,
    "blurRadius" to c.blurRadius.toDouble(),
    "vignetteIntensity" to c.vignetteIntensity.toDouble(),
    "grainIntensity" to c.grainIntensity.toDouble(),
    "bloomIntensity" to c.bloomIntensity.toDouble(),
    "motionBlur" to c.motionBlur.toDouble(),
    "chromaKeyEnabled" to c.chromaKeyEnabled,
    "chromaKeyColorHex" to c.chromaKeyColorHex.take(16),
    "blendMode" to c.blendMode.name,
    "easingCurve" to c.easingCurve.name,
    "backgroundStyleHex" to c.backgroundStyleHex.take(16),
    "isManualOverride" to c.isManualOverride
  )

  @Suppress("UNCHECKED_CAST")
  private fun parseClips(raw: Any?): List<VideoClip> = (raw as? List<*>)?.mapNotNull { item ->
    val m = item as? Map<String, Any?> ?: return@mapNotNull null
    VideoClip(
      id = m["id"] as? String ?: "clip_${UUID.randomUUID().toString().take(6)}",
      name = m["name"] as? String ?: "Clip",
      thumbnailRes = DrawableNameMapper.toResId(m["thumbResName"] as? String),
      mediaUri = m["mediaUri"] as? String ?: "",
      mediaType = enumValues<MediaType>().firstOrNull { it.name == m["mediaType"] } ?: MediaType.RESOURCE,
      durationMs = (m["durationMs"] as? Number)?.toLong() ?: 5000L,
      startOffsetMs = (m["startOffsetMs"] as? Number)?.toLong() ?: 0L,
      trimStartMs = (m["trimStartMs"] as? Number)?.toLong() ?: 0L,
      trimEndMs = (m["trimEndMs"] as? Number)?.toLong() ?: 0L,
      volume = (m["volume"] as? Number)?.toFloat() ?: 1.0f,
      speed = (m["speed"] as? Number)?.toFloat() ?: 1.0f,
      filter = enumValues<VideoFilter>().firstOrNull { it.name == m["filter"] } ?: VideoFilter.ORIGINAL,
      brightness = (m["brightness"] as? Number)?.toFloat() ?: 1.0f,
      contrast = (m["contrast"] as? Number)?.toFloat() ?: 1.0f,
      saturation = (m["saturation"] as? Number)?.toFloat() ?: 1.0f,
      isMuted = m["muted"] as? Boolean ?: false,
      transition = enumValues<TransitionType>().firstOrNull { it.name == m["transition"] } ?: TransitionType.NONE,
      animation = enumValues<ClipAnimationStyle>().firstOrNull { it.name == m["animation"] } ?: ClipAnimationStyle.NONE,
      cropAspect = m["cropAspect"] as? String ?: "FREE",
      scale = (m["scale"] as? Number)?.toFloat() ?: 1.0f,
      rotationDeg = (m["rotationDeg"] as? Number)?.toFloat() ?: 0f,
      posX = (m["posX"] as? Number)?.toFloat() ?: 0.5f,
      posY = (m["posY"] as? Number)?.toFloat() ?: 0.5f,
      opacity = (m["opacity"] as? Number)?.toFloat() ?: 1.0f,
      highlights = (m["highlights"] as? Number)?.toFloat() ?: 0.0f,
      shadows = (m["shadows"] as? Number)?.toFloat() ?: 0.0f,
      temperature = (m["temperature"] as? Number)?.toFloat() ?: 0.0f,
      tint = (m["tint"] as? Number)?.toFloat() ?: 0.0f,
      lutPreset = enumValues<ColorLutPreset>().firstOrNull { it.name == m["lutPreset"] } ?: ColorLutPreset.NONE,
      blurRadius = (m["blurRadius"] as? Number)?.toFloat() ?: 0f,
      vignetteIntensity = (m["vignetteIntensity"] as? Number)?.toFloat() ?: 0.15f,
      grainIntensity = (m["grainIntensity"] as? Number)?.toFloat() ?: 0f,
      bloomIntensity = (m["bloomIntensity"] as? Number)?.toFloat() ?: 0f,
      motionBlur = (m["motionBlur"] as? Number)?.toFloat() ?: 0f,
      chromaKeyEnabled = m["chromaKeyEnabled"] as? Boolean ?: false,
      chromaKeyColorHex = m["chromaKeyColorHex"] as? String ?: "#00FF00",
      blendMode = enumValues<BlendModeType>().firstOrNull { it.name == m["blendMode"] } ?: BlendModeType.NORMAL,
      easingCurve = enumValues<EasingCurve>().firstOrNull { it.name == m["easingCurve"] } ?: EasingCurve.EASE_IN_OUT,
      backgroundStyleHex = m["backgroundStyleHex"] as? String ?: "#0E2920",
      isManualOverride = m["isManualOverride"] as? Boolean ?: false
    )
  } ?: emptyList()

  private fun audioToMap(a: AudioTrackItem): Map<String, Any> = mapOf(
    "id" to a.id,
    "name" to a.name.take(120),
    "category" to a.category,
    "subCategory" to a.subCategory.name,
    "speakerName" to a.speakerName.take(64),
    "durationMs" to a.durationMs,
    "startOffsetMs" to a.startOffsetMs,
    "volume" to a.volume.toDouble(),
    "muted" to a.isMuted,
    "audioUri" to a.audioUri.take(1000),
    "waveformPoints" to a.waveformPoints.take(64).map { it.toDouble() },
    "fadeInMs" to a.fadeInMs,
    "fadeOutMs" to a.fadeOutMs,
    "duckingEnabled" to a.duckingEnabled,
    "noiseReduction" to a.noiseReduction,
    "eqPreset" to a.eqPreset.name,
    "syncEventTag" to a.syncEventTag.take(80),
    "isManualOverride" to a.isManualOverride
  )

  @Suppress("UNCHECKED_CAST")
  private fun parseAudioTracks(raw: Any?): List<AudioTrackItem> = (raw as? List<*>)?.mapNotNull { item ->
    val m = item as? Map<String, Any?> ?: return@mapNotNull null
    val cat = m["category"] as? String ?: "BGM"
    AudioTrackItem(
      id = m["id"] as? String ?: "aud_${UUID.randomUUID().toString().take(6)}",
      name = m["name"] as? String ?: "Audio Track",
      category = cat,
      durationMs = (m["durationMs"] as? Number)?.toLong() ?: 5000L,
      startOffsetMs = (m["startOffsetMs"] as? Number)?.toLong() ?: 0L,
      volume = (m["volume"] as? Number)?.toFloat() ?: 0.85f,
      isMuted = m["muted"] as? Boolean ?: false,
      audioUri = m["audioUri"] as? String ?: "",
      waveformPoints = (m["waveformPoints"] as? List<*>)?.mapNotNull { (it as? Number)?.toFloat() } ?: emptyList(),
      subCategory = enumValues<AudioSubCategory>().firstOrNull { it.name == m["subCategory"] }
        ?: if (cat.equals("VOICEOVER", true)) AudioSubCategory.VOICEOVER else AudioSubCategory.BGM,
      speakerName = m["speakerName"] as? String ?: "Narrator",
      fadeInMs = (m["fadeInMs"] as? Number)?.toLong() ?: 200L,
      fadeOutMs = (m["fadeOutMs"] as? Number)?.toLong() ?: 300L,
      duckingEnabled = m["duckingEnabled"] as? Boolean ?: cat.equals("BGM", true),
      noiseReduction = m["noiseReduction"] as? Boolean ?: cat.equals("VOICEOVER", true),
      eqPreset = enumValues<AudioEqPreset>().firstOrNull { it.name == m["eqPreset"] } ?: AudioEqPreset.FLAT,
      syncEventTag = m["syncEventTag"] as? String ?: "",
      isManualOverride = m["isManualOverride"] as? Boolean ?: false
    )
  } ?: emptyList()

  private fun subtitleToMap(s: SubtitleItem): Map<String, Any> = mapOf(
    "id" to s.id,
    "index" to s.index,
    "startMs" to s.startMs,
    "endMs" to s.endMs,
    "text" to s.text.take(400),
    "speaker" to s.speaker.take(80)
  )

  @Suppress("UNCHECKED_CAST")
  private fun parseSubtitles(raw: Any?): List<SubtitleItem> = (raw as? List<*>)?.mapNotNull { item ->
    val m = item as? Map<String, Any?> ?: return@mapNotNull null
    SubtitleItem(
      id = m["id"] as? String ?: "sub_${UUID.randomUUID().toString().take(6)}",
      index = (m["index"] as? Number)?.toInt() ?: 1,
      startMs = (m["startMs"] as? Number)?.toLong() ?: 0L,
      endMs = (m["endMs"] as? Number)?.toLong() ?: 2500L,
      text = m["text"] as? String ?: "",
      speaker = m["speaker"] as? String ?: "Narrator"
    )
  } ?: emptyList()

  private fun textOverlayToMap(t: TextOverlayItem): Map<String, Any> = mapOf(
    "id" to t.id,
    "text" to t.text.take(240),
    "startMs" to t.startMs,
    "endMs" to t.endMs,
    "colorHex" to t.colorHex,
    "fontSizeSp" to t.fontSizeSp,
    "animation" to t.animation.name,
    "exitAnimation" to t.exitAnimation.name,
    "granularity" to t.granularity.name,
    "easingCurve" to t.easingCurve.name,
    "layerRole" to t.layerRole.name,
    "bold" to t.isBold,
    "posX" to t.posX.toDouble(),
    "alignmentY" to t.alignmentY.toDouble(),
    "scale" to t.scale.toDouble(),
    "rotationDeg" to t.rotationDeg.toDouble(),
    "opacity" to t.opacity.toDouble(),
    "fontFamilyName" to t.fontFamilyName.take(64),
    "backgroundHex" to t.backgroundHex.take(16),
    "shadowGlowHex" to t.shadowGlowHex.take(16),
    "isManualOverride" to t.isManualOverride
  )

  @Suppress("UNCHECKED_CAST")
  private fun parseTextOverlays(raw: Any?): List<TextOverlayItem> = (raw as? List<*>)?.mapNotNull { item ->
    val m = item as? Map<String, Any?> ?: return@mapNotNull null
    TextOverlayItem(
      id = m["id"] as? String ?: "txt_${UUID.randomUUID().toString().take(6)}",
      text = m["text"] as? String ?: "Title",
      startMs = (m["startMs"] as? Number)?.toLong() ?: 0L,
      endMs = (m["endMs"] as? Number)?.toLong() ?: 4000L,
      colorHex = m["colorHex"] as? String ?: "#FFFFFF",
      fontSizeSp = (m["fontSizeSp"] as? Number)?.toInt() ?: 22,
      animation = enumValues<TextAnimationStyle>().firstOrNull { it.name == m["animation"] }
        ?: TextAnimationStyle.POP_BOUNCE,
      exitAnimation = enumValues<TextAnimationStyle>().firstOrNull { it.name == m["exitAnimation"] }
        ?: TextAnimationStyle.FADE_IN,
      granularity = enumValues<TextGranularity>().firstOrNull { it.name == m["granularity"] }
        ?: TextGranularity.FULL_TEXT,
      easingCurve = enumValues<EasingCurve>().firstOrNull { it.name == m["easingCurve"] }
        ?: EasingCurve.EASE_OUT,
      layerRole = enumValues<TextLayerRole>().firstOrNull { it.name == m["layerRole"] }
        ?: TextLayerRole.TITLE,
      isBold = m["bold"] as? Boolean ?: true,
      posX = (m["posX"] as? Number)?.toFloat() ?: 0.5f,
      alignmentY = (m["alignmentY"] as? Number)?.toFloat() ?: 0.75f,
      scale = (m["scale"] as? Number)?.toFloat() ?: 1.0f,
      rotationDeg = (m["rotationDeg"] as? Number)?.toFloat() ?: 0f,
      opacity = (m["opacity"] as? Number)?.toFloat() ?: 1.0f,
      fontFamilyName = m["fontFamilyName"] as? String ?: "Noto Sans / Roboto",
      backgroundHex = m["backgroundHex"] as? String ?: "#78000000",
      shadowGlowHex = m["shadowGlowHex"] as? String ?: "#000000",
      isManualOverride = m["isManualOverride"] as? Boolean ?: false
    )
  } ?: emptyList()

  private fun sceneToMap(s: StoryboardScene): Map<String, Any> = mapOf(
    "sceneNumber" to s.sceneNumber,
    "title" to s.title.take(120),
    "visualDescription" to s.visualDescription.take(400),
    "voiceoverScript" to s.voiceoverScript.take(500),
    "durationSec" to s.durationSec,
    "visualResName" to DrawableNameMapper.toName(s.sceneVisualRes),
    "cameraMovement" to s.cameraMovement.take(80),
    "mood" to s.mood.take(60),
    "backgroundAssetUri" to s.backgroundAssetUri.take(1000),
    "sfxCue" to s.sfxCue.take(80),
    "ambientCue" to s.ambientCue.take(80),
    "colorGradePreset" to s.colorGradePreset.take(64)
  )

  @Suppress("UNCHECKED_CAST")
  private fun parseScenes(raw: Any?): List<StoryboardScene> = (raw as? List<*>)?.mapNotNull { item ->
    val m = item as? Map<String, Any?> ?: return@mapNotNull null
    StoryboardScene(
      sceneNumber = (m["sceneNumber"] as? Number)?.toInt() ?: 1,
      title = m["title"] as? String ?: "Scene",
      visualDescription = m["visualDescription"] as? String ?: "",
      voiceoverScript = m["voiceoverScript"] as? String ?: "",
      durationSec = (m["durationSec"] as? Number)?.toInt() ?: 5,
      sceneVisualRes = DrawableNameMapper.toResId(m["visualResName"] as? String),
      cameraMovement = m["cameraMovement"] as? String ?: "Slow Push In",
      mood = m["mood"] as? String ?: "Cinematic",
      backgroundAssetUri = m["backgroundAssetUri"] as? String ?: "",
      sfxCue = m["sfxCue"] as? String ?: "Cinematic Whoosh",
      ambientCue = m["ambientCue"] as? String ?: "Warm Studio Ambience",
      colorGradePreset = m["colorGradePreset"] as? String ?: ColorLutPreset.TEAL_ORANGE_CINEMA.name
    )
  } ?: emptyList()

  private fun stickerToMap(s: StickerItem): Map<String, Any> = mapOf(
    "id" to s.id,
    "label" to s.label.take(60),
    "emoji" to s.emoji.take(16),
    "startMs" to s.startMs,
    "endMs" to s.endMs,
    "posX" to s.posX.toDouble(),
    "posY" to s.posY.toDouble(),
    "scale" to s.scale.toDouble(),
    "layerCategory" to s.layerCategory.name,
    "colorHex" to s.colorHex.take(16),
    "rotationDeg" to s.rotationDeg.toDouble(),
    "opacity" to s.opacity.toDouble(),
    "entranceAnimation" to s.entranceAnimation.name,
    "exitAnimation" to s.exitAnimation.name,
    "easingCurve" to s.easingCurve.name,
    "motionPath" to s.motionPath.take(40),
    "assetUri" to s.assetUri.take(1000),
    "isManualOverride" to s.isManualOverride
  )

  @Suppress("UNCHECKED_CAST")
  private fun parseStickers(raw: Any?): List<StickerItem> = (raw as? List<*>)?.mapNotNull { item ->
    val m = item as? Map<String, Any?> ?: return@mapNotNull null
    StickerItem(
      id = m["id"] as? String ?: "stk_${UUID.randomUUID().toString().take(6)}",
      label = m["label"] as? String ?: "Sticker",
      emoji = m["emoji"] as? String ?: "✨",
      startMs = (m["startMs"] as? Number)?.toLong() ?: 0L,
      endMs = (m["endMs"] as? Number)?.toLong() ?: 4000L,
      posX = (m["posX"] as? Number)?.toFloat() ?: 0.5f,
      posY = (m["posY"] as? Number)?.toFloat() ?: 0.35f,
      scale = (m["scale"] as? Number)?.toFloat() ?: 1.0f,
      layerCategory = enumValues<GraphicLayerCategory>().firstOrNull { it.name == m["layerCategory"] }
        ?: GraphicLayerCategory.GRAPHIC,
      colorHex = m["colorHex"] as? String ?: "#42D9A0",
      rotationDeg = (m["rotationDeg"] as? Number)?.toFloat() ?: 0f,
      opacity = (m["opacity"] as? Number)?.toFloat() ?: 1.0f,
      entranceAnimation = enumValues<TextAnimationStyle>().firstOrNull { it.name == m["entranceAnimation"] }
        ?: TextAnimationStyle.POP_BOUNCE,
      exitAnimation = enumValues<TextAnimationStyle>().firstOrNull { it.name == m["exitAnimation"] }
        ?: TextAnimationStyle.FADE_IN,
      easingCurve = enumValues<EasingCurve>().firstOrNull { it.name == m["easingCurve"] }
        ?: EasingCurve.SPRING_BOUNCE,
      motionPath = m["motionPath"] as? String ?: "NONE",
      assetUri = m["assetUri"] as? String ?: "",
      isManualOverride = m["isManualOverride"] as? Boolean ?: false
    )
  } ?: emptyList()

  private fun keyframeToMap(k: KeyframeItem): Map<String, Any> = mapOf(
    "id" to k.id,
    "clipId" to k.clipId,
    "timeMs" to k.timeMs,
    "scale" to k.scale.toDouble(),
    "offsetX" to k.offsetX.toDouble(),
    "offsetY" to k.offsetY.toDouble(),
    "opacity" to k.opacity.toDouble(),
    "rotationDeg" to k.rotationDeg.toDouble(),
    "easingCurve" to k.easingCurve.name,
    "targetElementType" to k.targetElementType
  )

  @Suppress("UNCHECKED_CAST")
  private fun parseKeyframes(raw: Any?): List<KeyframeItem> = (raw as? List<*>)?.mapNotNull { item ->
    val m = item as? Map<String, Any?> ?: return@mapNotNull null
    KeyframeItem(
      id = m["id"] as? String ?: "kf_${UUID.randomUUID().toString().take(6)}",
      clipId = m["clipId"] as? String ?: "",
      timeMs = (m["timeMs"] as? Number)?.toLong() ?: 0L,
      scale = (m["scale"] as? Number)?.toFloat() ?: 1.0f,
      offsetX = (m["offsetX"] as? Number)?.toFloat() ?: 0f,
      offsetY = (m["offsetY"] as? Number)?.toFloat() ?: 0f,
      opacity = (m["opacity"] as? Number)?.toFloat() ?: 1.0f,
      rotationDeg = (m["rotationDeg"] as? Number)?.toFloat() ?: 0f,
      easingCurve = enumValues<EasingCurve>().firstOrNull { it.name == m["easingCurve"] }
        ?: EasingCurve.EASE_IN_OUT,
      targetElementType = m["targetElementType"] as? String ?: CanvasElementType.VIDEO_CLIP.name
    )
  } ?: emptyList()
}
