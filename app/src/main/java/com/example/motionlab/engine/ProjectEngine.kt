package com.example.motionlab.engine

import com.example.motionlab.model.*
import java.util.UUID

/**
 * Pure deterministic Timeline & Project Editing Engine with full Undo/Redo stack.
 * Supports all 15 mobile editor tools: Trim/Split/Reorder, Audio, Text, Subtitles,
 * Stickers, Effects, Transitions, Filters, Overlay/PIP, Animations, Keyframes,
 * Speed, Crop/Scale/Rotate, Mask, Adjust, and Cover selection.
 */
class ProjectEngine(initialProject: MotionLabProject) {

  private val undoStack = ArrayDeque<MotionLabProject>()
  private val redoStack = ArrayDeque<MotionLabProject>()

  var currentProject: MotionLabProject = recalcDuration(initialProject)
    private set

  val canUndo: Boolean get() = undoStack.isNotEmpty()
  val canRedo: Boolean get() = redoStack.isNotEmpty()

  fun loadProject(project: MotionLabProject) {
    undoStack.clear()
    redoStack.clear()
    currentProject = recalcDuration(project)
  }

  private fun commitMutation(mutated: MotionLabProject): MotionLabProject {
    undoStack.addLast(currentProject)
    if (undoStack.size > 40) undoStack.removeFirst()
    redoStack.clear()
    currentProject = recalcDuration(mutated.copy(updatedAt = System.currentTimeMillis()))
    return currentProject
  }

  fun undo(): MotionLabProject {
    if (undoStack.isEmpty()) return currentProject
    redoStack.addLast(currentProject)
    currentProject = undoStack.removeLast()
    return currentProject
  }

  fun redo(): MotionLabProject {
    if (redoStack.isEmpty()) return currentProject
    undoStack.addLast(currentProject)
    currentProject = redoStack.removeLast()
    return currentProject
  }

  private fun recalcDuration(project: MotionLabProject): MotionLabProject {
    var cursor = 0L
    val repositioned = project.videoClips.map { clip ->
      val updated = clip.copy(startOffsetMs = cursor)
      cursor += updated.effectiveDurationMs
      updated
    }
    val audioMax = project.audioTracks.maxOfOrNull { it.startOffsetMs + it.durationMs } ?: 0L
    val finalDur = maxOf(cursor, audioMax).coerceAtLeast(1000L)
    return project.copy(videoClips = repositioned, durationMs = finalDur)
  }

  fun renameProject(newTitle: String): MotionLabProject {
    val trimmed = newTitle.trim().take(140)
    if (trimmed.isBlank()) return currentProject
    return commitMutation(currentProject.copy(title = trimmed))
  }

  fun toggleArchive(): MotionLabProject =
    commitMutation(currentProject.copy(isArchived = !currentProject.isArchived))

  fun updateAspectRatio(aspectRatio: AspectRatio): MotionLabProject =
    commitMutation(currentProject.copy(aspectRatio = aspectRatio))

  fun updateResolutionAndFps(resolution: ExportResolution, fps: Int): MotionLabProject =
    commitMutation(currentProject.copy(resolution = resolution, fps = fps))

  fun updateCover(coverUri: String = "", coverResName: String = currentProject.coverResName): MotionLabProject =
    commitMutation(
      currentProject.copy(
        coverUri = coverUri,
        coverResName = coverResName,
        coverDrawableRes = DrawableNameMapper.toResId(coverResName)
      )
    )

  // --- Video Clips: Add, Split, Trim, Delete, Reorder, Duplicate ---
  fun addClip(clip: VideoClip): MotionLabProject =
    commitMutation(currentProject.copy(videoClips = currentProject.videoClips + clip))

  fun splitClipAtPlayhead(playheadMs: Long): MotionLabProject {
    val clips = currentProject.videoClips.toMutableList()
    var cursor = 0L
    for (i in clips.indices) {
      val c = clips[i]
      val end = cursor + c.effectiveDurationMs
      if (playheadMs > cursor + 400L && playheadMs < end - 400L) {
        val localEffective = playheadMs - cursor
        val localSourceDelta = (localEffective * c.speed).toLong()
        val firstPart = c.copy(
          trimEndMs = (c.durationMs - c.trimStartMs - localSourceDelta).coerceAtLeast(0L)
        )
        val secondPart = c.copy(
          id = "clip_split_${UUID.randomUUID().toString().take(6)}",
          name = "${c.name} (2)",
          trimStartMs = (c.trimStartMs + localSourceDelta).coerceAtMost(c.durationMs - 400L)
        )
        clips[i] = firstPart
        clips.add(i + 1, secondPart)
        return commitMutation(currentProject.copy(videoClips = clips))
      }
      cursor = end
    }
    return currentProject
  }

  fun trimClip(clipId: String, trimStartMs: Long, trimEndMs: Long): MotionLabProject =
    commitMutation(
      currentProject.copy(
        videoClips = currentProject.videoClips.map { c ->
          if (c.id == clipId) {
            val safeStart = trimStartMs.coerceIn(0L, (c.durationMs - 500L).coerceAtLeast(0L))
            val safeEnd = trimEndMs.coerceIn(0L, (c.durationMs - safeStart - 500L).coerceAtLeast(0L))
            c.copy(trimStartMs = safeStart, trimEndMs = safeEnd)
          } else c
        }
      )
    )

  fun deleteClip(clipId: String): MotionLabProject =
    commitMutation(
      currentProject.copy(
        videoClips = currentProject.videoClips.filterNot { it.id == clipId },
        keyframes = currentProject.keyframes.filterNot { it.clipId == clipId }
      )
    )

  fun reorderClip(clipId: String, moveLeft: Boolean): MotionLabProject {
    val list = currentProject.videoClips.toMutableList()
    val idx = list.indexOfFirst { it.id == clipId }
    if (idx < 0) return currentProject
    val target = if (moveLeft) idx - 1 else idx + 1
    if (target !in list.indices) return currentProject
    val item = list.removeAt(idx)
    list.add(target, item)
    return commitMutation(currentProject.copy(videoClips = list))
  }

  fun duplicateClip(clipId: String): MotionLabProject {
    val list = currentProject.videoClips.toMutableList()
    val idx = list.indexOfFirst { it.id == clipId }
    if (idx < 0) return currentProject
    val copy = list[idx].copy(
      id = "clip_dup_${UUID.randomUUID().toString().take(6)}",
      name = "${list[idx].name} Copy"
    )
    list.add(idx + 1, copy)
    return commitMutation(currentProject.copy(videoClips = list))
  }

  // --- Clip Styling: Filter, Adjustments, Speed, Transition, Animation, Crop/Transform ---
  fun applyFilter(clipId: String?, filter: VideoFilter): MotionLabProject =
    commitMutation(
      currentProject.copy(
        videoClips = currentProject.videoClips.map { c ->
          if (clipId == null || c.id == clipId) c.copy(filter = filter) else c
        }
      )
    )

  fun updateClipAdjustments(
    clipId: String,
    brightness: Float,
    contrast: Float,
    saturation: Float
  ): MotionLabProject = commitMutation(
    currentProject.copy(
      videoClips = currentProject.videoClips.map { c ->
        if (c.id == clipId) c.copy(
          brightness = brightness.coerceIn(0.4f, 1.8f),
          contrast = contrast.coerceIn(0.4f, 1.8f),
          saturation = saturation.coerceIn(0f, 2.0f)
        ) else c
      }
    )
  )

  fun updateClipSpeed(clipId: String, speed: Float): MotionLabProject =
    commitMutation(
      currentProject.copy(
        videoClips = currentProject.videoClips.map { c ->
          if (c.id == clipId) c.copy(speed = speed.coerceIn(0.25f, 4.0f)) else c
        }
      )
    )

  fun updateClipTransition(clipId: String?, transition: TransitionType): MotionLabProject =
    commitMutation(
      currentProject.copy(
        videoClips = currentProject.videoClips.mapIndexed { idx, c ->
          if (clipId == null) {
            if (idx == 0) c else c.copy(transition = transition)
          } else if (c.id == clipId) c.copy(transition = transition) else c
        }
      )
    )

  fun updateClipAnimation(clipId: String, animation: ClipAnimationStyle): MotionLabProject =
    commitMutation(
      currentProject.copy(
        videoClips = currentProject.videoClips.map { c ->
          if (c.id == clipId) c.copy(animation = animation) else c
        }
      )
    )

  fun updateClipTransform(
    clipId: String,
    cropAspect: String,
    scale: Float,
    rotationDeg: Float
  ): MotionLabProject = commitMutation(
    currentProject.copy(
      videoClips = currentProject.videoClips.map { c ->
        if (c.id == clipId) c.copy(
          cropAspect = cropAspect,
          scale = scale.coerceIn(0.5f, 2.5f),
          rotationDeg = rotationDeg % 360f
        ) else c
      }
    )
  )

  // --- Effects, Masks & Overlay (PIP) ---
  fun setVideoEffect(effect: VideoEffect): MotionLabProject =
    commitMutation(currentProject.copy(activeEffect = effect))

  fun setMaskShape(mask: MaskShape): MotionLabProject =
    commitMutation(currentProject.copy(activeMask = mask))

  fun setOverlayLayer(overlayUri: String, opacity: Float = currentProject.overlayOpacity): MotionLabProject =
    commitMutation(
      currentProject.copy(
        overlayUri = overlayUri,
        overlayOpacity = opacity.coerceIn(0.05f, 1.0f)
      )
    )

  // --- Audio Tracks ---
  fun addAudioTrack(track: AudioTrackItem): MotionLabProject =
    commitMutation(currentProject.copy(audioTracks = currentProject.audioTracks + track))

  fun updateAudioTrackVolume(trackId: String, volume: Float): MotionLabProject =
    commitMutation(
      currentProject.copy(
        audioTracks = currentProject.audioTracks.map {
          if (it.id == trackId) it.copy(volume = volume.coerceIn(0f, 1f)) else it
        }
      )
    )

  fun toggleAudioTrackMute(trackId: String): MotionLabProject =
    commitMutation(
      currentProject.copy(
        audioTracks = currentProject.audioTracks.map {
          if (it.id == trackId) it.copy(isMuted = !it.isMuted) else it
        }
      )
    )

  fun deleteAudioTrack(trackId: String): MotionLabProject =
    commitMutation(
      currentProject.copy(audioTracks = currentProject.audioTracks.filterNot { it.id == trackId })
    )

  fun toggleMuteAllClips(): MotionLabProject {
    val allMuted = currentProject.videoClips.all { it.isMuted } && currentProject.audioTracks.all { it.isMuted }
    val nextMute = !allMuted
    return commitMutation(
      currentProject.copy(
        videoClips = currentProject.videoClips.map { it.copy(isMuted = nextMute) },
        audioTracks = currentProject.audioTracks.map { it.copy(isMuted = nextMute) }
      )
    )
  }

  // --- Text Overlays ---
  fun addTextOverlay(
    text: String,
    startMs: Long,
    durationMs: Long = 4000L,
    colorHex: String = "#FFFFFF",
    animation: TextAnimationStyle = TextAnimationStyle.POP_BOUNCE,
    alignmentY: Float = 0.72f
  ): MotionLabProject {
    val clean = text.trim().take(240)
    if (clean.isBlank()) return currentProject
    val item = TextOverlayItem(
      id = "txt_${UUID.randomUUID().toString().take(8)}",
      text = clean,
      startMs = startMs.coerceAtLeast(0L),
      endMs = (startMs + durationMs).coerceAtLeast(startMs + 800L),
      colorHex = colorHex,
      animation = animation,
      alignmentY = alignmentY.coerceIn(0.15f, 0.88f)
    )
    return commitMutation(currentProject.copy(textOverlays = currentProject.textOverlays + item))
  }

  fun deleteTextOverlay(id: String): MotionLabProject =
    commitMutation(currentProject.copy(textOverlays = currentProject.textOverlays.filterNot { it.id == id }))

  // --- Subtitles ---
  fun replaceSubtitles(subtitles: List<SubtitleItem>): MotionLabProject =
    commitMutation(
      currentProject.copy(
        subtitles = subtitles.sortedBy { it.startMs }.mapIndexed { i, s -> s.copy(index = i + 1) }
      )
    )

  fun addSubtitle(text: String, startMs: Long, endMs: Long, speaker: String = "Narrator"): MotionLabProject {
    val clean = text.trim()
    if (clean.isBlank()) return currentProject
    val next = currentProject.subtitles + SubtitleItem(
      id = "sub_${UUID.randomUUID().toString().take(8)}",
      index = currentProject.subtitles.size + 1,
      startMs = startMs.coerceAtLeast(0L),
      endMs = endMs.coerceAtLeast(startMs + 500L),
      text = clean,
      speaker = speaker
    )
    return replaceSubtitles(next)
  }

  fun updateSubtitle(id: String, newText: String, startMs: Long, endMs: Long): MotionLabProject =
    replaceSubtitles(
      currentProject.subtitles.map {
        if (it.id == id) it.copy(text = newText, startMs = startMs, endMs = endMs.coerceAtLeast(startMs + 400L))
        else it
      }
    )

  fun deleteSubtitle(id: String): MotionLabProject =
    replaceSubtitles(currentProject.subtitles.filterNot { it.id == id })

  // --- Stickers ---
  fun addSticker(label: String, emoji: String, startMs: Long, durationMs: Long = 4000L): MotionLabProject {
    val item = StickerItem(
      id = "stk_${UUID.randomUUID().toString().take(8)}",
      label = label,
      emoji = emoji,
      startMs = startMs.coerceAtLeast(0L),
      endMs = (startMs + durationMs).coerceAtLeast(startMs + 1000L)
    )
    return commitMutation(currentProject.copy(stickers = currentProject.stickers + item))
  }

  fun deleteSticker(id: String): MotionLabProject =
    commitMutation(currentProject.copy(stickers = currentProject.stickers.filterNot { it.id == id }))

  // --- Keyframes ---
  fun addKeyframe(clipId: String, timeMs: Long, scale: Float, offsetX: Float, offsetY: Float, opacity: Float): MotionLabProject {
    val kf = KeyframeItem(
      id = "kf_${UUID.randomUUID().toString().take(6)}",
      clipId = clipId,
      timeMs = timeMs.coerceAtLeast(0L),
      scale = scale.coerceIn(0.5f, 2.5f),
      offsetX = offsetX.coerceIn(-1f, 1f),
      offsetY = offsetY.coerceIn(-1f, 1f),
      opacity = opacity.coerceIn(0.1f, 1f)
    )
    val next = currentProject.keyframes.filterNot { it.clipId == clipId && kotlin.math.abs(it.timeMs - timeMs) < 150L } + kf
    return commitMutation(currentProject.copy(keyframes = next.sortedBy { it.timeMs }))
  }

  fun deleteKeyframe(id: String): MotionLabProject =
    commitMutation(currentProject.copy(keyframes = currentProject.keyframes.filterNot { it.id == id }))

  // --- Version Restore ---
  fun restoreVersion(version: ProjectVersion): MotionLabProject =
    commitMutation(
      currentProject.copy(
        title = version.snapshotTitle.ifBlank { currentProject.title },
        videoClips = version.snapshotClips.ifEmpty { currentProject.videoClips },
        audioTracks = version.snapshotAudioTracks,
        subtitles = version.snapshotSubtitles,
        textOverlays = version.snapshotTextOverlays
      )
    )

  fun applyExternalMutation(updated: MotionLabProject): MotionLabProject = commitMutation(updated)
}
