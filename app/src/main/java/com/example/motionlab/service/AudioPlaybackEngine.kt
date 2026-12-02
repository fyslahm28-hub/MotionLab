package com.example.motionlab.service

import android.media.MediaPlayer
import android.util.Log
import com.example.motionlab.model.AudioTrackItem
import java.io.File

/**
 * Real Android MediaPlayer engine for playing imported audio tracks and synthesized
 * TTS voiceovers synchronized with the editor timeline playhead.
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

    val activeIds = mutableSetOf<String>()
    for (track in tracks) {
      if (track.isMuted || track.audioUri.isBlank()) continue
      val trackEnd = track.startOffsetMs + track.durationMs
      if (playheadMs < track.startOffsetMs || playheadMs >= trackEnd) continue

      val file = File(track.audioUri)
      if (!file.exists() || file.length() == 0L) continue

      activeIds.add(track.id)
      val relativePos = (playheadMs - track.startOffsetMs).toInt().coerceAtLeast(0)
      val player = activePlayers[track.id]
      if (player == null) {
        try {
          val mp = MediaPlayer().apply {
            setDataSource(file.absolutePath)
            prepare()
            val vol = track.volume.coerceIn(0f, 1f)
            setVolume(vol, vol)
            if (relativePos < duration) seekTo(relativePos)
            start()
          }
          activePlayers[track.id] = mp
        } catch (e: Exception) {
          Log.w("AudioPlaybackEngine", "Could not start audio track ${track.name}: ${e.message}")
        }
      } else {
        try {
          val vol = track.volume.coerceIn(0f, 1f)
          player.setVolume(vol, vol)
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
