package com.example.motionlab.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class LicenseTier(val displayName: String, val badgeColorHex: String) {
  FREE("Free Tier", "#A0B5AC"),
  PRO_CREATOR("Pro Creator", "#F59E0B"),
  STUDIO_ENTERPRISE("Studio Master", "#10B981")
}

enum class FeaturePermission(val code: String, val title: String, val description: String) {
  AI_VIDEO_CREATION("ai_video", "Autonomous AI Video Creation", "Gemini-powered brief-to-video pipeline"),
  VOICE_CLONING("voice_clone", "AI Voiceover & Speech", "On-device neural TTS narration & audio synthesis"),
  SRT_STUDIO("srt_studio", "Audio & SRT Studio", "Gemini speech-to-text & real .SRT import/export"),
  AI_CODE_BRIDGE("code_bridge", "AI Code Bridge", "Sandbox-verified Remotion/MoviePy code bridge"),
  UHD_4K_EXPORT("export_4k", "Ultra HD 4K Export", "High-resolution on-device MP4 export"),
  ADVANCED_EDITING("adv_edit", "Advanced Keyframes & Masking", "Multi-layer composition, masks & keyframes")
}

data class LicenseState(
  val userId: String = "",
  val displayName: String = "",
  val role: String = "user",
  val licenseKey: String = "",
  val tier: LicenseTier = LicenseTier.FREE,
  val isActive: Boolean = true,
  val isSuspended: Boolean = false,
  val ownerEmail: String = "",
  val expiryDate: String = "2099-12-31",
  val activeDevices: Int = 1,
  val maxDevices: Int = 1,
  val assignedDeviceId: String = "",
  val activePermissions: Set<FeaturePermission> = setOf(
    FeaturePermission.AI_VIDEO_CREATION,
    FeaturePermission.VOICE_CLONING,
    FeaturePermission.SRT_STUDIO,
    FeaturePermission.AI_CODE_BRIDGE
  ),
  val exportCountMonth: Int = 0,
  val exportMonthlyLimit: Int = 10
) {
  companion object {
    val BOOTSTRAP_ADMIN_EMAILS = setOf(
      "foysalahamad102@gmail.com",
      "fyslahm28@gmail.com"
    )
    val DEFAULT_FREE_PERMISSIONS = setOf(
      FeaturePermission.AI_VIDEO_CREATION,
      FeaturePermission.VOICE_CLONING,
      FeaturePermission.SRT_STUDIO,
      FeaturePermission.AI_CODE_BRIDGE
    )
  }

  val isAdmin: Boolean
    get() = role == "admin" || ownerEmail.trim().lowercase() in BOOTSTRAP_ADMIN_EMAILS
}

@Keep
@IgnoreExtraProperties
data class ManagedLicenseRecord(
  @DocumentId val id: String = "",
  val code: String = "",
  val tier: String = LicenseTier.PRO_CREATOR.name,
  val active: Boolean = true,
  val maxDevices: Int = 1,
  val exportMonthlyLimit: Int = 100,
  val expiryDate: String = "2028-12-31",
  val permissions: List<String> = emptyList(),
  val assignedUserId: String = "",
  val assignedEmail: String = "",
  val assignedDeviceId: String = "",
  val createdBy: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
) {
  fun resolvedTier(): LicenseTier =
    enumValues<LicenseTier>().firstOrNull { it.name == tier } ?: LicenseTier.FREE
}

data class AiProviderStatus(
  val id: String,
  val name: String,
  val category: String, // LLM, TTS, STT, Render, Code
  val isConfigured: Boolean,
  val isFreeTier: Boolean,
  val currentLatencyMs: Int,
  val quotaInfo: String,
  val modelName: String
)

data class AuditLogEntry(
  val id: String,
  val actorUid: String = "",
  val actorEmail: String = "",
  val timestamp: Long = System.currentTimeMillis(),
  val eventType: String,
  val description: String,
  val severity: String = "NORMAL"
)
