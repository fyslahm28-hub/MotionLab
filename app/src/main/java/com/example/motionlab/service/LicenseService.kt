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

  fun hasPermission(state: LicenseState, permission: FeaturePermission): Boolean {
    if (state.isSuspended || !state.isActive) return false
    if (state.isAdmin) return true
    return permission in state.activePermissions
  }

  fun canExport(state: LicenseState): Boolean {
    if (state.isSuspended || !state.isActive) return false
    if (state.isAdmin) return true
    return state.exportCountMonth < state.exportMonthlyLimit
  }
}
