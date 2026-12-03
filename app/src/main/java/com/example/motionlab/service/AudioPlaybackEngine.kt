package com.example.motionlab.service

import android.media.MediaPlayer
import android.util.Log
import com.example.motionlab.model.AudioSubCategory
import com.example.motionlab.model.AudioTrackItem
import java.io.File

/**
 * Real Android MediaPlayer engine for multi-track timeline audio playback:
 * - Synchronizes voiceovers, dialogue, BGM, ambient soundscapes, transition whooshes, and impact SFX
 * - Applies real-time fadeInMs / fadeOutMs envelopes
 * - Applies automatic BGM/Ambience ducking when a Voiceover or Dialogue track is active
 */
class AudioPlaybackEngine {

  private val activePlayers = mutableMapOf<String, MediaPlayer>()

  fun syncPlayback(
    tracks: List<AudioTrackItem>,
    playheadMs: Long,
    isPlaying: Boolean,
    globalMuted: Boolean
  ) {
    if (!isPlaying || globalMuted) {
      pauseAll()
      return
    }

    val isVoiceActive = tracks.any { t ->
      !t.isMuted &&
        (t.category.equals("VOICEOVER", ignoreCase = true) ||
          t.subCategory == AudioSubCategory.VOICEOVER ||
          t.subCategory == AudioSubCategory.DIALOGUE) &&
        playheadMs in t.startOffsetMs until (t.startOffsetMs + t.durationMs)
    }

    val activeIds = mutableSetOf<String>()
    for (track in tracks) {
      if (track.isMuted || track.audioUri.isBlank()) continue
      val trackEnd = track.startOffsetMs + track.durationMs
      if (playheadMs < track.startOffsetMs || playheadMs >= trackEnd) continue

      val file = File(track.audioUri)
      if (!file.exists() || file.length() == 0L) continue

      activeIds.add(track.id)
      val relativePos = (playheadMs - track.startOffsetMs).toInt().coerceAtLeast(0)
      val remainingMs = (trackEnd - playheadMs).coerceAtLeast(0L)

      // Compute real-time fade-in, fade-out & voice ducking gain
      val fadeInGain = if (track.fadeInMs > 0L && relativePos < track.fadeInMs) {
        (relativePos.toFloat() / track.fadeInMs.toFloat()).coerceIn(0.05f, 1f)
      } else 1f
      val fadeOutGain = if (track.fadeOutMs > 0L && remainingMs < track.fadeOutMs) {
        (remainingMs.toFloat() / track.fadeOutMs.toFloat()).coerceIn(0.05f, 1f)
      } else 1f
      val duckGain = if (track.duckingEnabled && isVoiceActive &&
        track.subCategory != AudioSubCategory.VOICEOVER &&
        track.subCategory != AudioSubCategory.DIALOGUE
      ) 0.55f else 1.0f

      val effectiveVol = (track.volume * fadeInGain * fadeOutGain * duckGain).coerceIn(0f, 1f)

      val player = activePlayers[track.id]
      if (player == null) {
        try {
          val mp = MediaPlayer().apply {
            setDataSource(file.absolutePath)
            prepare()
            setVolume(effectiveVol, effectiveVol)
            if (relativePos < duration) seekTo(relativePos)
            start()
          }
          activePlayers[track.id] = mp
        } catch (e: Exception) {
          Log.w("AudioPlaybackEngine", "Could not start audio track ${track.name}: ${e.message}")
        }
      } else {
        try {
          player.setVolume(effectiveVol, effectiveVol)
          if (!player.isPlaying && relativePos < player.duration) {
            player.seekTo(relativePos)
            player.start()
          } else if (kotlin.math.abs(player.currentPosition - relativePos) > 650 && relativePos < player.duration) {
            player.seekTo(relativePos)
          }
        } catch (_: Exception) {
        }
      }
    }

    // Stop any players whose track is no longer under the playhead
    val toRemove = activePlayers.keys.filter { it !in activeIds }
    for (id in toRemove) {
      releasePlayer(id)
    }
  }

  fun playSingleFile(filePath: String, volume: Float = 1.0f): Boolean {
    stopAll()
    val file = File(filePath)
    if (!file.exists() || file.length() == 0L) return false
    return try {
      val mp = MediaPlayer().apply {
        setDataSource(file.absolutePath)
        prepare()
        setVolume(volume.coerceIn(0f, 1f), volume.coerceIn(0f, 1f))
        setOnCompletionListener { releasePlayer("_single") }
        start()
      }
      activePlayers["_single"] = mp
      true
    } catch (e: Exception) {
      Log.w("AudioPlaybackEngine", "playSingleFile failed: ${e.message}")
      false
    }
  }

  fun pauseAll() {
    activePlayers.values.forEach { mp ->
      try {
        if (mp.isPlaying) mp.pause()
      } catch (_: Exception) {
      }
    }
  }

  fun stopAll() {
    val keys = activePlayers.keys.toList()
    keys.forEach { releasePlayer(it) }
  }

  private fun releasePlayer(id: String) {
    activePlayers.remove(id)?.let { mp ->
      try {
        if (mp.isPlaying) mp.stop()
        mp.release()
      } catch (_: Exception) {
      }
    }
  }
}
