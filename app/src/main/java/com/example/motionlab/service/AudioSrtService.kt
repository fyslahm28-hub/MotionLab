package com.example.motionlab.service

import com.example.motionlab.model.AudioTrackItem
import com.example.motionlab.model.SubtitleItem
import com.example.motionlab.model.VoicePreset
import java.io.File

/**
 * Real VOICELAB AI -> MOTIONLAB AI Audio & SRT Studio Service.
 * - Live voice preview & verified .WAV file synthesis via Android TextToSpeech (RealTtsEngine)
 * - Real speech-to-text transcription of imported audio files via Gemini AI (GeminiAiService)
 * - Honest separation: Custom neural voice cloning requires an external provider API (not configured).
 */
class AudioSrtService(
  private val ttsEngine: RealTtsEngine,
  private val geminiAi: GeminiAiService
) {

  val voicePresets: List<VoicePreset> = listOf(
    VoicePreset(
      id = "bn_bd_deep",
      name = "Aarav (Bengali Documentary)",
      language = "Bengali (bn-BD)",
      gender = "Male",
      description = "On-device Bengali TTS tuned for documentary & YouTube narration.",
      tags = listOf("Bengali", "Documentary", "On-Device TTS"),
      speed = 0.96f,
      pitch = 0.92f
    ),
    VoicePreset(
      id = "bn_bd_bright",
      name = "Ananya (Bengali Storyteller)",
      language = "Bengali (bn-BD)",
      gender = "Female",
      description = "Clear expressive Bengali voice for explainers and reels.",
      tags = listOf("Bengali", "Explainer", "On-Device TTS"),
      speed = 1.02f,
      pitch = 1.12f
    ),
    VoicePreset(
      id = "en_us_studio",
      name = "Marcus (English Studio)",
      language = "English (en-US)",
      gender = "Male",
      description = "Balanced neutral English studio narrator.",
      tags = listOf("English", "Tech", "Narration"),
      speed = 1.0f,
      pitch = 0.95f
    ),
    VoicePreset(
      id = "en_uk_cinema",
      name = "Clara (English Cinema)",
      language = "English (en-UK)",
      gender = "Female",
      description = "Crisp British English tone for trailers & promos.",
      tags = listOf("English UK", "Promo", "Crisp"),
      speed = 0.98f,
      pitch = 1.08f
    ),
    VoicePreset(
      id = "hi_in_narrator",
      name = "Kabir (Hindi Narrator)",
      language = "Hindi (hi-IN)",
      gender = "Male",
      description = "Hindi on-device TTS voice for regional videos.",
      tags = listOf("Hindi", "Regional"),
      speed = 1.0f,
      pitch = 0.98f
    ),
    VoicePreset(
      id = "es_es_warm",
      name = "Sofia (Spanish Warm)",
      language = "Spanish (es-ES)",
      gender = "Female",
      description = "Warm Spanish narrator for social clips.",
      tags = listOf("Spanish", "Social"),
      speed = 1.0f,
      pitch = 1.05f
    )
  )

  suspend fun previewVoice(
    text: String,
    preset: VoicePreset,
    speed: Float,
    pitch: Float
  ): Result<String> = ttsEngine.speakPreview(text, preset, speed, pitch)

  fun stopPreview() = ttsEngine.stopPreview()

  suspend fun synthesizeVoiceoverTrack(
    text: String,
    preset: VoicePreset,
    speed: Float,
    pitch: Float
  ): Result<Pair<AudioTrackItem, String>> {
    val synthResult = ttsEngine.synthesizeToWav(text, preset, speed, pitch)
    return synthResult.map { wav ->
      val track = AudioTrackItem(
        id = "vo_${System.currentTimeMillis()}",
        name = "${preset.name.substringBefore(" (")} VO (${wav.durationMs / 1000}s)",
        category = "VOICEOVER",
        durationMs = wav.durationMs,
        startOffsetMs = 0L,
        volume = 1.0f,
        audioUri = wav.wavFile.absolutePath,
        waveformPoints = wav.waveformPoints
      )
      track to wav.statusMessage
    }
  }

  suspend fun transcribeAudioFileToSrt(
    filePath: String,
    mimeType: String,
    languageHint: String
  ): Result<Pair<String, List<SubtitleItem>>> {
    return try {
      val file = File(filePath)
      val result = geminiAi.transcribeAudioFile(file, mimeType, languageHint)
      Result.success(result)
    } catch (e: Exception) {
      Result.failure(e)
    }
  }
}
