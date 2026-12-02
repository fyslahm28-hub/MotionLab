package com.example.motionlab.service

import com.example.motionlab.model.*

/**
 * Honest Runtime Provider & Feature Permission Evaluator.
 * Real license & permission state is synced from Firestore (/users/{uid}, /licenses/{code}, /auditLogs).
 * Provider capabilities honestly report which services are genuinely configured in this Android app
 * vs. external server/3P APIs that are not configured.
 */
class LicenseService {

  fun getHonestProviderStatuses(): List<AiProviderStatus> = listOf(
    AiProviderStatus(
      id = "firebase_ai_gemini",
      name = "Firebase AI Logic (Gemini)",
      category = "LLM / STT / Code",
      isConfigured = true,
      isFreeTier = true,
      currentLatencyMs = 0,
      quotaInfo = "Active via Firebase App Check (No API key needed)",
      modelName = GeminiAiService.MODEL_NAME
    ),
    AiProviderStatus(
      id = "firebase_firestore",
      name = "Firebase Firestore & Google Auth",
      category = "Cloud Sync & RBAC",
      isConfigured = true,
      isFreeTier = true,
      currentLatencyMs = 0,
      quotaInfo = "Active • Projects, Versions, Assets, Licenses & Audit Logs",
      modelName = "Cloud Firestore"
    ),
    AiProviderStatus(
      id = "android_tts",
      name = "Android On-Device TTS",
      category = "Voiceover WAV",
      isConfigured = true,
      isFreeTier = true,
      currentLatencyMs = 0,
      quotaInfo = "Active • Synthesizes real .WAV audio locally (bn/en/hi/es)",
      modelName = "android.speech.tts"
    ),
    AiProviderStatus(
      id = "android_mediacodec",
      name = "Android Hardware H.264 Renderer",
      category = "MP4 Export",
      isConfigured = true,
      isFreeTier = true,
      currentLatencyMs = 0,
      quotaInfo = "Active • On-device Surface MediaCodec + MediaMuxer",
      modelName = "video/avc (H.264)"
    ),
    AiProviderStatus(
      id = "voice_cloning_3p",
      name = "Cloud Neural Voice Cloning",
      category = "Voice Clone",
      isConfigured = false,
      isFreeTier = false,
      currentLatencyMs = 0,
      quotaInfo = "Not Configured • Requires external 3P voice-cloning API",
      modelName = "Unavailable"
    ),
    AiProviderStatus(
      id = "remote_ffmpeg_remotion",
      name = "Remote FFmpeg / Remotion Worker",
      category = "Cloud Render",
      isConfigured = false,
      isFreeTier = false,
      currentLatencyMs = 0,
      quotaInfo = "Not Configured • Android renders video locally via MediaCodec",
      modelName = "Unavailable"
    )
  )

  fun isExpired(expiryDate: String, nowMs: Long = System.currentTimeMillis()): Boolean {
    val clean = expiryDate.trim()
    if (clean.isBlank() || clean.startsWith("2099")) return false
    return try {
      val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
        isLenient = false
      }
      val parsed = sdf.parse(clean) ?: return false
      // Valid through the end of the expiry date (23:59:59.999)
      val endOfExpiryDayMs = parsed.time + (24L * 60L * 60L * 1000L) - 1L
      nowMs > endOfExpiryDayMs
    } catch (_: Exception) {
      false
    }
  }

  /**
   * Normalizes a LicenseState so that:
   * 1. Admins (including foysalahamad102@gmail.com) ALWAYS have every permission and Studio Enterprise access.
   * 2. If a non-admin user's license key has passed its expiryDate, they automatically revert to a standard Free user.
   */
  fun evaluateEffectiveState(state: LicenseState, nowMs: Long = System.currentTimeMillis()): LicenseState {
    if (state.isAdmin) {
      return state.copy(
        role = "admin",
        tier = LicenseTier.STUDIO_ENTERPRISE,
        isActive = true,
        isSuspended = false,
        activePermissions = FeaturePermission.entries.toSet(),
        exportMonthlyLimit = maxOf(state.exportMonthlyLimit, 10000)
      )
    }
    if (state.licenseKey.isNotBlank() && isExpired(state.expiryDate, nowMs)) {
      return state.copy(
        tier = LicenseTier.FREE,
        licenseKey = "",
        maxDevices = 1,
        exportMonthlyLimit = 10,
        activePermissions = LicenseState.DEFAULT_FREE_PERMISSIONS
      )
    }
    return state
  }

  fun hasPermission(state: LicenseState, permission: FeaturePermission): Boolean {
    val effective = evaluateEffectiveState(state)
    if (effective.isAdmin) return true
    if (effective.isSuspended || !effective.isActive) return false
    return permission in effective.activePermissions
  }

  fun canExport(state: LicenseState): Boolean {
    val effective = evaluateEffectiveState(state)
    if (effective.isAdmin) return true
    if (effective.isSuspended || !effective.isActive) return false
    return effective.exportCountMonth < effective.exportMonthlyLimit
  }
}
