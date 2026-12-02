package com.example.motionlab.service

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.motionlab.model.VoicePreset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.Locale
import java.util.UUID

data class SynthesizedVoiceResult(
  val wavFile: File,
  val durationMs: Long,
  val sizeBytes: Long,
  val waveformPoints: List<Float>,
  val usedFallbackLocale: Boolean,
  val statusMessage: String
)

/**
 * Real Android on-device TextToSpeech engine supporting live voice preview
 * and verified .WAV audio synthesis for MOTIONLAB AI voiceover tracks.
 */
class RealTtsEngine(private val appContext: Context) {

  private var tts: TextToSpeech? = null
  private var initDeferred: CompletableDeferred<Boolean>? = null

  private suspend fun ensureInitialized(): Boolean {
    val existing = initDeferred
    if (existing != null) return existing.await()

    val deferred = CompletableDeferred<Boolean>()
    initDeferred = deferred
    withContext(Dispatchers.Main) {
      tts = TextToSpeech(appContext) { status ->
        if (!deferred.isCompleted) {
          deferred.complete(status == TextToSpeech.SUCCESS)
        }
      }
    }
    return withTimeout(10_000L) { deferred.await() }
  }

  private fun resolveLocale(preset: VoicePreset): Pair<Locale, Boolean> {
    val engine = tts ?: return Locale.US to true
    val desired = when {
      preset.language.contains("Bengali", ignoreCase = true) -> Locale("bn", "BD")
      preset.language.contains("Hindi", ignoreCase = true) -> Locale("hi", "IN")
      preset.language.contains("Spanish", ignoreCase = true) -> Locale("es", "ES")
      preset.language.contains("UK", ignoreCase = true) -> Locale.UK
      else -> Locale.US
    }
    val res = engine.setLanguage(desired)
    if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
      if (desired.language == "bn") {
        val altBn = Locale("bn", "IN")
        val altRes = engine.setLanguage(altBn)
        if (altRes != TextToSpeech.LANG_MISSING_DATA && altRes != TextToSpeech.LANG_NOT_SUPPORTED) {
          return altBn to false
        }
      }
      engine.setLanguage(Locale.US)
      return Locale.US to true
    }
    return desired to false
  }

  suspend fun speakPreview(
    text: String,
    preset: VoicePreset,
    speed: Float,
    pitch: Float
  ): Result<String> {
    if (text.isBlank()) return Result.failure(IllegalArgumentException("Enter narration text first."))
    return try {
      val ready = ensureInitialized()
      if (!ready || tts == null) {
        return Result.failure(IllegalStateException("Android TextToSpeech engine is not available on this device."))
      }
      val (locale, usedFallback) = resolveLocale(preset)
      tts?.setSpeechRate(speed.coerceIn(0.5f, 2.0f))
      tts?.setPitch(pitch.coerceIn(0.5f, 2.0f))
      val uttId = "preview_${UUID.randomUUID()}"
      tts?.speak(text.take(2000), TextToSpeech.QUEUE_FLUSH, Bundle(), uttId)
      val note = if (usedFallback) {
        "Playing preview (device lacked ${preset.language} voice pack, using ${locale.displayName})."
      } else {
        "Playing live voice preview (${locale.displayName})."
      }
      Result.success(note)
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  fun stopPreview() {
    try {
      tts?.stop()
    } catch (_: Exception) {
    }
  }

  /**
   * Synthesizes spoken narration into a real .wav file on disk and verifies file existence & duration.
   */
  suspend fun synthesizeToWav(
    text: String,
    preset: VoicePreset,
    speed: Float,
    pitch: Float
  ): Result<SynthesizedVoiceResult> = withContext(Dispatchers.IO) {
    if (text.isBlank()) {
      return@withContext Result.failure(IllegalArgumentException("Script text cannot be blank."))
    }
    try {
      val ready = ensureInitialized()
      val engine = tts
      if (!ready || engine == null) {
        return@withContext Result.failure(
          IllegalStateException("Android TextToSpeech engine failed to initialize on this device.")
        )
      }

      val (locale, usedFallback) = resolveLocale(preset)
      engine.setSpeechRate(speed.coerceIn(0.5f, 2.0f))
      engine.setPitch(pitch.coerceIn(0.5f, 2.0f))

      val outDir = File(appContext.filesDir, "audio").apply { mkdirs() }
      val outFile = File(outDir, "voiceover_${System.currentTimeMillis()}.wav")
      val uttId = "synth_${UUID.randomUUID()}"
      val done = CompletableDeferred<Result<Unit>>()

      engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {}
        override fun onDone(utteranceId: String?) {
          if (utteranceId == uttId && !done.isCompleted) {
            done.complete(Result.success(Unit))
          }
        }
        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
          if (utteranceId == uttId && !done.isCompleted) {
            done.complete(Result.failure(IllegalStateException("TTS synthesis error occurred.")))
          }
        }
        override fun onError(utteranceId: String?, errorCode: Int) {
          if (utteranceId == uttId && !done.isCompleted) {
            done.complete(Result.failure(IllegalStateException("TTS synthesis failed (code $errorCode).")))
          }
        }
      })

      val enqueueRes = engine.synthesizeToFile(text.take(3500), Bundle(), outFile, uttId)
      if (enqueueRes != TextToSpeech.SUCCESS) {
        return@withContext Result.failure(
          IllegalStateException("TTS synthesizeToFile rejected request (code $enqueueRes).")
        )
      }

      val synthOutcome = withTimeout(45_000L) { done.await() }
      if (synthOutcome.isFailure) {
        return@withContext Result.failure(synthOutcome.exceptionOrNull() ?: IllegalStateException("TTS failed."))
      }
      if (!outFile.exists() || outFile.length() <= 44L) {
        return@withContext Result.failure(IllegalStateException("Synthesized WAV file was empty."))
      }

      val durationMs = MediaImportHelper.probeDurationMs(outFile.absolutePath).coerceAtLeast(1000L)
      val waveform = MediaImportHelper.extractWaveformPoints(outFile)
      val msg = if (usedFallback) {
        "Synthesized WAV (${durationMs / 1000}s) using ${locale.displayName} (install ${preset.language} Android TTS voice pack for native pronunciation)."
      } else {
        "Synthesized verified WAV voiceover (${durationMs / 1000}s, ${locale.displayName})."
      }

      Result.success(
        SynthesizedVoiceResult(
          wavFile = outFile,
          durationMs = durationMs,
          sizeBytes = outFile.length(),
          waveformPoints = waveform,
          usedFallbackLocale = usedFallback,
          statusMessage = msg
        )
      )
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  fun release() {
    try {
      tts?.stop()
      tts?.shutdown()
      tts = null
      initDeferred = null
    } catch (_: Exception) {
    }
  }
}
