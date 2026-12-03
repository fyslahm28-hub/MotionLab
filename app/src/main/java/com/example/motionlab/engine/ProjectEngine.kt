package com.example.motionlab.engine

import com.example.motionlab.model.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Pure Kotlin non-destructive multi-track video editing engine with full
 * undo/redo stack, timeline recalculation, clip splitting, trimming,
 * full color grading, animation easing, multi-layer canvas positioning,
 * audio automation/fades/ducking, and two-way Modular Code <-> Visual synchronization.
 */
class ProjectEngine(initialProject: MotionLabProject) {

  private val undoStack = ArrayDeque<MotionLabProject>()
  private val redoStack = ArrayDeque<MotionLabProject>()

  var currentProject: MotionLabProject = recalculateTimeline(initialProject)
    private set

  val canUndo: Boolean get() = undoStack.isNotEmpty()
  val canRedo: Boolean get() = redoStack.isNotEmpty()

  fun loadProject(project: MotionLabProject) {
    undoStack.clear()
    redoStack.clear()
    currentProject = recalculateTimeline(project)
  }

  private fun mutate(transform: (MotionLabProject) -> MotionLabProject): MotionLabProject {
    undoStack.addLast(currentProject)
    if (undoStack.size > 40) {
      undoStack.removeFirst()
    }
    redoStack.clear()
    currentProject = recalculateTimeline(transform(currentProject))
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

  fun renameProject(newTitle: String, newDescription: String = currentProject.description): MotionLabProject {
    val cleanTitle = newTitle.trim().ifEmpty { currentProject.title }
    return mutate { it.copy(title = cleanTitle, description = newDescription.trim(), updatedAt = System.currentTimeMillis()) }
  }

  fun toggleArchive(): MotionLabProject = mutate {
    it.copy(isArchived = !it.isArchived, updatedAt = System.currentTimeMillis())
  }

  // --- Clip Operations ---
  fun addClip(clip: VideoClip): MotionLabProject = mutate { proj ->
    proj.copy(videoClips = proj.videoClips + clip)
  }

  fun replaceClipMedia(clipId: String, newName: String, mediaUri: String, mediaType: MediaType, durationMs: Long): MotionLabProject = mutate { proj ->
    val updated = proj.videoClips.map { c ->
      if (c.id == clipId) {
        c.copy(
          name = newName.take(36),
          mediaUri = mediaUri,
          mediaType = mediaType,
          durationMs = durationMs.coerceAtLeast(1000L),
          isManualOverride = true
        )
      } else c
    }
    proj.copy(videoClips = updated)
  }

  fun splitClipAtPlayhead(playheadMs: Long): MotionLabProject = mutate { proj ->
    val clips = proj.videoClips.toMutableList()
    var accumulated = 0L
    var targetIndex = -1
    var offsetInsideClip = 0L

    for (i in clips.indices) {
      val c = clips[i]
      val dur = c.effectiveDurationMs
      if (playheadMs > accumulated + 400L && playheadMs < accumulated + dur - 400L) {
        targetIndex = i
        offsetInsideClip = playheadMs - accumulated
        break
      }
      accumulated += dur
    }

    if (targetIndex == -1) return@mutate proj

    val original = clips[targetIndex]
    val firstDuration = (offsetInsideClip * original.speed).toLong().coerceAtLeast(600L)
    val secondDuration = ((original.effectiveDurationMs - offsetInsideClip) * original.speed).toLong().coerceAtLeast(600L)

    val partA = original.copy(
      id = "${original.id}_a_${UUID.randomUUID().toString().take(4)}",
      name = "${original.name} (1)",
      durationMs = firstDuration,
      trimStartMs = 0L,
      trimEndMs = 0L,
      isManualOverride = true
    )
    val partB = original.copy(
      id = "${original.id}_b_${UUID.randomUUID().toString().take(4)}",
      name = "${original.name} (2)",
      durationMs = secondDuration,
      trimStartMs = 0L,
      trimEndMs = 0L,
      transition = TransitionType.CROSSFADE,
      isManualOverride = true
    )

    clips.removeAt(targetIndex)
    clips.add(targetIndex, partA)
    clips.add(targetIndex + 1, partB)
    proj.copy(videoClips = clips)
  }

  fun deleteClip(clipId: String): MotionLabProject = mutate { proj ->
    if (proj.videoClips.size <= 1) return@mutate proj
    proj.copy(videoClips = proj.videoClips.filterNot { it.id == clipId })
  }

  fun reorderClip(clipId: String, moveLeft: Boolean): MotionLabProject = mutate { proj ->
    val list = proj.videoClips.toMutableList()
    val idx = list.indexOfFirst { it.id == clipId }
    if (idx == -1) return@mutate proj
    val targetIdx = if (moveLeft) idx - 1 else idx + 1
    if (targetIdx !in list.indices) return@mutate proj
    val temp = list[idx]
    list[idx] = list[targetIdx]
    list[targetIdx] = temp
    proj.copy(videoClips = list)
  }

  fun duplicateClip(clipId: String): MotionLabProject = mutate { proj ->
    val list = proj.videoClips.toMutableList()
    val idx = list.indexOfFirst { it.id == clipId }
    if (idx == -1) return@mutate proj
    val src = list[idx]
    val copy = src.copy(
      id = "clip_${UUID.randomUUID().toString().take(6)}",
      name = "${src.name} Copy",
      isManualOverride = true
    )
    list.add(idx + 1, copy)
    proj.copy(videoClips = list)
  }

  fun trimClip(clipId: String, trimStartMs: Long, trimEndMs: Long): MotionLabProject = mutate { proj ->
    val updated = proj.videoClips.map { c ->
      if (c.id == clipId) {
        val maxTrim = (c.durationMs - 800L).coerceAtLeast(0L)
        val safeStart = trimStartMs.coerceIn(0L, maxTrim / 2)
        val safeEnd = trimEndMs.coerceIn(0L, maxTrim / 2)
        c.copy(trimStartMs = safeStart, trimEndMs = safeEnd, isManualOverride = true)
      } else c
    }
    proj.copy(videoClips = updated)
  }

  fun applyFilter(clipId: String?, filter: VideoFilter): MotionLabProject = mutate { proj ->
    val updated = proj.videoClips.map { c ->
      if (clipId == null || c.id == clipId) c.copy(filter = filter, isManualOverride = true) else c
    }
    proj.copy(videoClips = updated)
  }

  fun updateClipAdjustments(
    clipId: String,
    brightness: Float,
    contrast: Float,
    saturation: Float
  ): MotionLabProject = mutate { proj ->
    val updated = proj.videoClips.map { c ->
      if (c.id == clipId) {
        c.copy(
          brightness = brightness.coerceIn(0.4f, 1.8f),
          contrast = contrast.coerceIn(0.4f, 1.8f),
          saturation = saturation.coerceIn(0.0f, 2.0f),
          isManualOverride = true
        )
      } else c
    }
    proj.copy(videoClips = updated)
  }

  fun updateClipColorGrading(
    clipId: String,
    brightness: Float,
    contrast: Float,
    saturation: Float,
    highlights: Float,
    shadows: Float,
    temperature: Float,
    tint: Float,
    lutPreset: ColorLutPreset,
    blurRadius: Float = 0f,
    vignetteIntensity: Float = 0.15f,
    grainIntensity: Float = 0f,
    bloomIntensity: Float = 0f,
    motionBlur: Float = 0f,
    chromaKeyEnabled: Boolean = false,
    chromaKeyColorHex: String = "#00FF00",
    blendMode: BlendModeType = BlendModeType.NORMAL,
    applyToAllClips: Boolean = false
  ): MotionLabProject = mutate { proj ->
    val updated = proj.videoClips.map { c ->
      if (applyToAllClips || c.id == clipId) {
        c.copy(
          brightness = brightness.coerceIn(0.4f, 1.8f),
          contrast = contrast.coerceIn(0.4f, 1.8f),
          saturation = saturation.coerceIn(0.0f, 2.0f),
          highlights = highlights.coerceIn(-1f, 1f),
          shadows = shadows.coerceIn(-1f, 1f),
          temperature = temperature.coerceIn(-1f, 1f),
          tint = tint.coerceIn(-1f, 1f),
          lutPreset = lutPreset,
          blurRadius = blurRadius.coerceIn(0f, 25f),
          vignetteIntensity = vignetteIntensity.coerceIn(0f, 1f),
          grainIntensity = grainIntensity.coerceIn(0f, 1f),
          bloomIntensity = bloomIntensity.coerceIn(0f, 1f),
          motionBlur = motionBlur.coerceIn(0f, 1f),
          chromaKeyEnabled = chromaKeyEnabled,
          chromaKeyColorHex = chromaKeyColorHex,
          blendMode = blendMode,
          isManualOverride = true
        )
      } else c
    }
    proj.copy(videoClips = updated)
  }

  fun updateClipSpeed(clipId: String, speed: Float): MotionLabProject = mutate { proj ->
    val safeSpeed = speed.coerceIn(0.25f, 4.0f)
    val updated = proj.videoClips.map { c ->
      if (c.id == clipId) c.copy(speed = safeSpeed, isManualOverride = true) else c
    }
    proj.copy(videoClips = updated)
  }

  fun updateClipTransition(clipId: String?, transition: TransitionType): MotionLabProject = mutate { proj ->
    val updated = proj.videoClips.map { c ->
      if (clipId == null || c.id == clipId) c.copy(transition = transition, isManualOverride = true) else c
    }
    proj.copy(videoClips = updated)
  }

  fun updateClipAnimation(clipId: String, animation: ClipAnimationStyle, easing: EasingCurve? = null): MotionLabProject = mutate { proj ->
    val updated = proj.videoClips.map { c ->
      if (c.id == clipId) {
        c.copy(
          animation = animation,
          easingCurve = easing ?: c.easingCurve,
          isManualOverride = true
        )
      } else c
    }
    proj.copy(videoClips = updated)
  }

  fun updateClipTransform(clipId: String, cropAspect: String, scale: Float, rotationDeg: Float): MotionLabProject = mutate { proj ->
    val updated = proj.videoClips.map { c ->
      if (c.id == clipId) {
        c.copy(
          cropAspect = cropAspect,
          scale = scale.coerceIn(0.4f, 3.0f),
          rotationDeg = rotationDeg % 360f,
          isManualOverride = true
        )
      } else c
    }
    proj.copy(videoClips = updated)
  }

  fun updateClipCanvasPosition(
    clipId: String,
    posX: Float,
    posY: Float,
    scale: Float? = null,
    rotationDeg: Float? = null,
    opacity: Float? = null
  ): MotionLabProject = mutate { proj ->
    val updated = proj.videoClips.map { c ->
      if (c.id == clipId) {
        c.copy(
          posX = posX.coerceIn(0.05f, 0.95f),
          posY = posY.coerceIn(0.05f, 0.95f),
          scale = (scale ?: c.scale).coerceIn(0.4f, 3.0f),
          rotationDeg = (rotationDeg ?: c.rotationDeg) % 360f,
          opacity = (opacity ?: c.opacity).coerceIn(0.1f, 1.0f),
          isManualOverride = true
        )
      } else c
    }
    proj.copy(videoClips = updated)
  }

  fun setVideoEffect(effect: VideoEffect): MotionLabProject = mutate { proj ->
    proj.copy(activeEffect = effect)
  }

  fun setMaskShape(mask: MaskShape): MotionLabProject = mutate { proj ->
    proj.copy(activeMask = mask)
  }

  fun setOverlayLayer(uri: String, opacity: Float): MotionLabProject = mutate { proj ->
    proj.copy(overlayUri = uri, overlayOpacity = opacity.coerceIn(0.1f, 1.0f))
  }

  fun addSticker(
    label: String,
    emoji: String,
    startMs: Long,
    durationMs: Long = 4000L,
    layerCategory: GraphicLayerCategory = GraphicLayerCategory.GRAPHIC,
    colorHex: String = "#42D9A0",
    entranceAnimation: TextAnimationStyle = TextAnimationStyle.POP_BOUNCE,
    easingCurve: EasingCurve = EasingCurve.SPRING_BOUNCE,
    motionPath: String = "NONE",
    assetUri: String = ""
  ): MotionLabProject = mutate { proj ->
    val st = StickerItem(
      id = "stk_${UUID.randomUUID().toString().take(6)}",
      label = label,
      emoji = emoji,
      startMs = startMs.coerceAtLeast(0L),
      endMs = (startMs + durationMs).coerceAtMost(proj.durationMs.coerceAtLeast(4000L)),
      layerCategory = layerCategory,
      colorHex = colorHex,
      entranceAnimation = entranceAnimation,
      easingCurve = easingCurve,
      motionPath = motionPath,
      assetUri = assetUri,
      isManualOverride = true
    )
    proj.copy(stickers = proj.stickers + st)
  }

  fun updateStickerLayerProperties(
    id: String,
    label: String? = null,
    emoji: String? = null,
    posX: Float? = null,
    posY: Float? = null,
    scale: Float? = null,
    rotationDeg: Float? = null,
    opacity: Float? = null,
    colorHex: String? = null,
    layerCategory: GraphicLayerCategory? = null,
    entranceAnimation: TextAnimationStyle? = null,
    exitAnimation: TextAnimationStyle? = null,
    easingCurve: EasingCurve? = null,
    motionPath: String? = null,
    startMs: Long? = null,
    endMs: Long? = null
  ): MotionLabProject = mutate { proj ->
    val updated = proj.stickers.map { st ->
      if (st.id == id) {
        st.copy(
          label = label ?: st.label,
          emoji = emoji ?: st.emoji,
          posX = (posX ?: st.posX).coerceIn(0.05f, 0.95f),
          posY = (posY ?: st.posY).coerceIn(0.05f, 0.95f),
          scale = (scale ?: st.scale).coerceIn(0.3f, 3.5f),
          rotationDeg = (rotationDeg ?: st.rotationDeg) % 360f,
          opacity = (opacity ?: st.opacity).coerceIn(0.1f, 1.0f),
          colorHex = colorHex ?: st.colorHex,
          layerCategory = layerCategory ?: st.layerCategory,
          entranceAnimation = entranceAnimation ?: st.entranceAnimation,
          exitAnimation = exitAnimation ?: st.exitAnimation,
          easingCurve = easingCurve ?: st.easingCurve,
          motionPath = motionPath ?: st.motionPath,
          startMs = (startMs ?: st.startMs).coerceAtLeast(0L),
          endMs = (endMs ?: st.endMs).coerceAtLeast((startMs ?: st.startMs) + 400L),
          isManualOverride = true
        )
      } else st
    }
    proj.copy(stickers = updated)
  }

  fun deleteSticker(id: String): MotionLabProject = mutate { proj ->
    proj.copy(stickers = proj.stickers.filterNot { it.id == id })
  }

  fun addKeyframe(
    clipId: String,
    timeMs: Long,
    scale: Float,
    offsetX: Float,
    offsetY: Float,
    opacity: Float,
    rotationDeg: Float = 0f,
    easingCurve: EasingCurve = EasingCurve.EASE_IN_OUT
  ): MotionLabProject = mutate { proj ->
    val kf = KeyframeItem(
      id = "kf_${UUID.randomUUID().toString().take(6)}",
      clipId = clipId,
      timeMs = timeMs,
      scale = scale.coerceIn(0.4f, 3.0f),
      offsetX = offsetX,
      offsetY = offsetY,
      opacity = opacity.coerceIn(0.1f, 1.0f),
      rotationDeg = rotationDeg % 360f,
      easingCurve = easingCurve
    )
    proj.copy(keyframes = (proj.keyframes + kf).sortedBy { it.timeMs })
  }

  fun deleteKeyframe(id: String): MotionLabProject = mutate { proj ->
    proj.copy(keyframes = proj.keyframes.filterNot { it.id == id })
  }

  fun toggleMuteAllClips(): MotionLabProject = mutate { proj ->
    val allMuted = proj.videoClips.all { it.isMuted } && proj.audioTracks.all { it.isMuted }
    val targetMute = !allMuted
    proj.copy(
      videoClips = proj.videoClips.map { it.copy(isMuted = targetMute) },
      audioTracks = proj.audioTracks.map { it.copy(isMuted = targetMute) }
    )
  }

  // --- Audio & Voiceover Operations ---
  fun addAudioTrack(track: AudioTrackItem): MotionLabProject = mutate { proj ->
    proj.copy(audioTracks = proj.audioTracks + track)
  }

  fun updateAudioTrackVolume(trackId: String, volume: Float): MotionLabProject = mutate { proj ->
    val updated = proj.audioTracks.map { t ->
      if (t.id == trackId) t.copy(volume = volume.coerceIn(0f, 1f), isMuted = volume <= 0.01f, isManualOverride = true) else t
    }
    proj.copy(audioTracks = updated)
  }

  fun updateAudioTrackProperties(
    trackId: String,
    volume: Float? = null,
    startOffsetMs: Long? = null,
    fadeInMs: Long? = null,
    fadeOutMs: Long? = null,
    duckingEnabled: Boolean? = null,
    noiseReduction: Boolean? = null,
    eqPreset: AudioEqPreset? = null,
    subCategory: AudioSubCategory? = null
  ): MotionLabProject = mutate { proj ->
    val updated = proj.audioTracks.map { t ->
      if (t.id == trackId) {
        t.copy(
          volume = (volume ?: t.volume).coerceIn(0f, 1f),
          startOffsetMs = (startOffsetMs ?: t.startOffsetMs).coerceAtLeast(0L),
          fadeInMs = (fadeInMs ?: t.fadeInMs).coerceIn(0L, 5000L),
          fadeOutMs = (fadeOutMs ?: t.fadeOutMs).coerceIn(0L, 5000L),
          duckingEnabled = duckingEnabled ?: t.duckingEnabled,
          noiseReduction = noiseReduction ?: t.noiseReduction,
          eqPreset = eqPreset ?: t.eqPreset,
          subCategory = subCategory ?: t.subCategory,
          isManualOverride = true
        )
      } else t
    }
    proj.copy(audioTracks = updated)
  }

  fun toggleAudioTrackMute(trackId: String): MotionLabProject = mutate { proj ->
    val updated = proj.audioTracks.map { t ->
      if (t.id == trackId) t.copy(isMuted = !t.isMuted, isManualOverride = true) else t
    }
    proj.copy(audioTracks = updated)
  }

  fun deleteAudioTrack(trackId: String): MotionLabProject = mutate { proj ->
    proj.copy(audioTracks = proj.audioTracks.filterNot { it.id == trackId })
  }

  // --- Text Overlay & Typography Operations ---
  fun addTextOverlay(
    text: String,
    startMs: Long,
    durationMs: Long = 4000L,
    colorHex: String = "#FFFFFF",
    animation: TextAnimationStyle = TextAnimationStyle.POP_BOUNCE,
    alignmentY: Float = 0.72f,
    granularity: TextGranularity = TextGranularity.FULL_TEXT,
    easingCurve: EasingCurve = EasingCurve.EASE_OUT,
    layerRole: TextLayerRole = TextLayerRole.TITLE
  ): MotionLabProject = mutate { proj ->
    val clean = text.trim()
    if (clean.isEmpty()) return@mutate proj
    val overlay = TextOverlayItem(
      id = "txt_${UUID.randomUUID().toString().take(6)}",
      text = clean,
      startMs = startMs.coerceAtLeast(0L),
      endMs = (startMs + durationMs).coerceAtMost(proj.durationMs.coerceAtLeast(4000L)),
      colorHex = colorHex,
      fontSizeSp = when (layerRole) {
        TextLayerRole.TITLE -> 24
        TextLayerRole.KINETIC_TYPOGRAPHY -> 26
        TextLayerRole.LOWER_THIRD -> 18
        TextLayerRole.CAPTION -> 16
      },
      animation = animation,
      alignmentY = alignmentY.coerceIn(0.10f, 0.90f),
      granularity = granularity,
      easingCurve = easingCurve,
      layerRole = layerRole,
      isManualOverride = true
    )
    proj.copy(textOverlays = proj.textOverlays + overlay)
  }

  fun updateTextOverlayProperties(
    id: String,
    text: String? = null,
    colorHex: String? = null,
    fontSizeSp: Int? = null,
    animation: TextAnimationStyle? = null,
    exitAnimation: TextAnimationStyle? = null,
    granularity: TextGranularity? = null,
    easingCurve: EasingCurve? = null,
    layerRole: TextLayerRole? = null,
    posX: Float? = null,
    alignmentY: Float? = null,
    scale: Float? = null,
    rotationDeg: Float? = null,
    opacity: Float? = null,
    isBold: Boolean? = null,
    startMs: Long? = null,
    endMs: Long? = null
  ): MotionLabProject = mutate { proj ->
    val updated = proj.textOverlays.map { ov ->
      if (ov.id == id) {
        ov.copy(
          text = (text ?: ov.text).trim().ifEmpty { ov.text },
          colorHex = colorHex ?: ov.colorHex,
          fontSizeSp = (fontSizeSp ?: ov.fontSizeSp).coerceIn(12, 48),
          animation = animation ?: ov.animation,
          exitAnimation = exitAnimation ?: ov.exitAnimation,
          granularity = granularity ?: ov.granularity,
          easingCurve = easingCurve ?: ov.easingCurve,
          layerRole = layerRole ?: ov.layerRole,
          posX = (posX ?: ov.posX).coerceIn(0.05f, 0.95f),
          alignmentY = (alignmentY ?: ov.alignmentY).coerceIn(0.08f, 0.92f),
          scale = (scale ?: ov.scale).coerceIn(0.4f, 3.0f),
          rotationDeg = (rotationDeg ?: ov.rotationDeg) % 360f,
          opacity = (opacity ?: ov.opacity).coerceIn(0.1f, 1.0f),
          isBold = isBold ?: ov.isBold,
          startMs = (startMs ?: ov.startMs).coerceAtLeast(0L),
          endMs = (endMs ?: ov.endMs).coerceAtLeast((startMs ?: ov.startMs) + 400L),
          isManualOverride = true
        )
      } else ov
    }
    proj.copy(textOverlays = updated)
  }

  fun deleteTextOverlay(overlayId: String): MotionLabProject = mutate { proj ->
    proj.copy(textOverlays = proj.textOverlays.filterNot { it.id == overlayId })
  }

  // --- Subtitle (SRT) Operations ---
  fun replaceSubtitles(subtitles: List<SubtitleItem>): MotionLabProject = mutate { proj ->
    val reindexed = subtitles.sortedBy { it.startMs }.mapIndexed { idx, item ->
      item.copy(index = idx + 1)
    }
    proj.copy(subtitles = reindexed)
  }

  fun addSubtitle(text: String, startMs: Long, endMs: Long, speaker: String = "Narrator"): MotionLabProject = mutate { proj ->
    val clean = text.trim()
    if (clean.isEmpty()) return@mutate proj
    val nextIdx = proj.subtitles.size + 1
    val item = SubtitleItem(
      id = "sub_${UUID.randomUUID().toString().take(6)}",
      index = nextIdx,
      startMs = startMs.coerceAtLeast(0L),
      endMs = endMs.coerceAtLeast(startMs + 600L),
      text = clean,
      speaker = speaker
    )
    val sorted = (proj.subtitles + item).sortedBy { it.startMs }.mapIndexed { i, s -> s.copy(index = i + 1) }
    proj.copy(subtitles = sorted)
  }

  fun updateSubtitle(subtitleId: String, newText: String, startMs: Long, endMs: Long): MotionLabProject = mutate { proj ->
    val updated = proj.subtitles.map { s ->
      if (s.id == subtitleId) {
        s.copy(
          text = newText.trim().ifEmpty { s.text },
          startMs = startMs.coerceAtLeast(0L),
          endMs = endMs.coerceAtLeast(startMs + 400L)
        )
      } else s
    }.sortedBy { it.startMs }.mapIndexed { idx, item -> item.copy(index = idx + 1) }
    proj.copy(subtitles = updated)
  }

  fun deleteSubtitle(subtitleId: String): MotionLabProject = mutate { proj ->
    val filtered = proj.subtitles.filterNot { it.id == subtitleId }
      .mapIndexed { idx, item -> item.copy(index = idx + 1) }
    proj.copy(subtitles = filtered)
  }

  // --- Canvas & Export Format Operations ---
  fun updateAspectRatio(aspectRatio: AspectRatio): MotionLabProject = mutate { proj ->
    proj.copy(aspectRatio = aspectRatio)
  }

  fun updateResolutionAndFps(resolution: ExportResolution, fps: Int): MotionLabProject = mutate { proj ->
    proj.copy(resolution = resolution, fps = fps.coerceIn(24, 60))
  }

  fun updateCover(drawableRes: Int = 0, coverUri: String = ""): MotionLabProject = mutate { proj ->
    proj.copy(
      coverDrawableRes = drawableRes,
      coverResName = DrawableNameMapper.toName(drawableRes),
      coverUri = coverUri
    )
  }

  // --- Cloud Version Snapshot Restore ---
  fun restoreVersion(version: ProjectVersion): MotionLabProject = mutate { proj ->
    proj.copy(
      title = version.snapshotTitle.ifBlank { proj.title },
      videoClips = if (version.snapshotClips.isNotEmpty()) version.snapshotClips else proj.videoClips,
      audioTracks = if (version.snapshotAudioTracks.isNotEmpty()) version.snapshotAudioTracks else proj.audioTracks,
      subtitles = if (version.snapshotSubtitles.isNotEmpty()) version.snapshotSubtitles else proj.subtitles,
      textOverlays = if (version.snapshotTextOverlays.isNotEmpty()) version.snapshotTextOverlays else proj.textOverlays
    )
  }

  fun applyExternalMutation(updatedProject: MotionLabProject): MotionLabProject = mutate {
    updatedProject
  }

  // ------------------------------------------------------------------
  // Synchronized Modular Code View <-> Visual Editor (Section 2)
  // ------------------------------------------------------------------
  /**
   * Generates modular, component-organized code files for the active project:
   * - Individual scene files: `scenes/Scene_1.tsx`, `scenes/Scene_2.tsx`, ...
   * - Typography component: `components/Typography.tsx`
   * - Visual & Character layers: `components/VisualLayers.tsx`
   * - Multi-track sound design: `audio/SoundDesign.json`
   * - Keyframes & animations: `animations/Keyframes.json`
   * - Master editable spec: `project.spec.json`
   */
  fun generateModularCodeFiles(project: MotionLabProject = currentProject): List<ModularCodeFile> {
    val files = mutableListOf<ModularCodeFile>()

    // 1. Individual Scene Modules
    project.videoClips.forEachIndexed { idx, clip ->
      val sceneNum = idx + 1
      val matchingScene = project.scenes.getOrNull(idx)
      val startFrame = ((clip.startOffsetMs * project.fps) / 1000L).toInt()
      val durationFrames = ((clip.effectiveDurationMs * project.fps) / 1000L).toInt().coerceAtLeast(project.fps)
      val sceneOverlays = project.textOverlays.filter {
        it.startMs in clip.startOffsetMs..(clip.startOffsetMs + clip.effectiveDurationMs)
      }
      val sceneCode = buildString {
        appendLine("// Modular Scene Component: Scene $sceneNum (${clip.name})")
        appendLine("// Two-way synchronized with Visual Preview. Edit properties below and click 'Apply Code'.")
        appendLine("import React from 'react';")
        appendLine("import { AbsoluteFill, Sequence, interpolate, useCurrentFrame } from 'remotion';")
        appendLine()
        appendLine("export const Scene${sceneNum}Config = {")
        appendLine("  clipId: \"${clip.id}\",")
        appendLine("  name: \"${clip.name.replace("\"", "\\\"")}\",")
        appendLine("  durationMs: ${clip.durationMs},")
        appendLine("  speed: ${clip.speed},")
        appendLine("  filter: \"${clip.filter.name}\",")
        appendLine("  lutPreset: \"${clip.lutPreset.name}\",")
        appendLine("  transition: \"${clip.transition.name}\",")
        appendLine("  animation: \"${clip.animation.name}\",")
        appendLine("  easingCurve: \"${clip.easingCurve.name}\",")
        appendLine("  brightness: ${clip.brightness},")
        appendLine("  contrast: ${clip.contrast},")
        appendLine("  saturation: ${clip.saturation},")
        appendLine("  highlights: ${clip.highlights},")
        appendLine("  shadows: ${clip.shadows},")
        appendLine("  temperature: ${clip.temperature},")
        appendLine("  tint: ${clip.tint},")
        appendLine("  vignetteIntensity: ${clip.vignetteIntensity},")
        appendLine("  grainIntensity: ${clip.grainIntensity},")
        appendLine("  bloomIntensity: ${clip.bloomIntensity},")
        appendLine("  posX: ${clip.posX},")
        appendLine("  posY: ${clip.posY},")
        appendLine("  scale: ${clip.scale},")
        appendLine("  rotationDeg: ${clip.rotationDeg},")
        appendLine("  opacity: ${clip.opacity},")
        appendLine("  backgroundStyleHex: \"${clip.backgroundStyleHex}\",")
        appendLine("  manualOverride: ${clip.isManualOverride}")
        appendLine("};")
        appendLine()
        appendLine("export const Scene$sceneNum: React.FC = () => {")
        appendLine("  const frame = useCurrentFrame();")
        appendLine("  return (")
        appendLine("    <Sequence from={$startFrame} durationInFrames={$durationFrames} name=\"${clip.name.replace("\"", "")}\">")
        appendLine("      <AbsoluteFill style={{ backgroundColor: '${clip.backgroundStyleHex}', opacity: ${clip.opacity} }}>")
        if (matchingScene != null && matchingScene.voiceoverScript.isNotBlank()) {
          appendLine("        {/* Narration: ${matchingScene.voiceoverScript.take(120)} */}")
        }
        sceneOverlays.forEach { ov ->
          appendLine("        <div data-overlay-id=\"${ov.id}\" style={{ color: '${ov.colorHex}', fontSize: ${ov.fontSizeSp}, top: '${(ov.alignmentY * 100).toInt()}%', left: '${(ov.posX * 100).toInt()}%' }}>")
          appendLine("          ${ov.text}")
          appendLine("        </div>")
        }
        appendLine("      </AbsoluteFill>")
        appendLine("    </Sequence>")
        appendLine("  );")
        appendLine("};")
      }
      files.add(
        ModularCodeFile(
          path = "scenes/Scene_$sceneNum.tsx",
          title = "Scene $sceneNum: ${clip.name.take(20)}",
          category = "SCENE",
          language = "TypeScript / JSX",
          code = sceneCode,
          linkedElementId = clip.id,
          hasManualOverride = clip.isManualOverride
        )
      )
    }

    // 2. Typography & Animated Titles Module
    val typoJson = JSONArray().apply {
      project.textOverlays.forEach { ov ->
        put(JSONObject().apply {
          put("id", ov.id)
          put("text", ov.text)
          put("layerRole", ov.layerRole.name)
          put("startMs", ov.startMs)
          put("endMs", ov.endMs)
          put("colorHex", ov.colorHex)
          put("fontSizeSp", ov.fontSizeSp)
          put("animation", ov.animation.name)
          put("exitAnimation", ov.exitAnimation.name)
          put("granularity", ov.granularity.name)
          put("easingCurve", ov.easingCurve.name)
          put("posX", ov.posX.toDouble())
          put("alignmentY", ov.alignmentY.toDouble())
          put("scale", ov.scale.toDouble())
          put("rotationDeg", ov.rotationDeg.toDouble())
          put("opacity", ov.opacity.toDouble())
          put("isBold", ov.isBold)
          put("isManualOverride", ov.isManualOverride)
        })
      }
    }
    files.add(
      ModularCodeFile(
        path = "components/Typography.json",
        title = "Animated Typography (${project.textOverlays.size})",
        category = "COMPONENT",
        language = "JSON Component Spec",
        code = JSONObject().apply {
          put("component", "AnimatedTypographyLayer")
          put("items", typoJson)
        }.toString(2),
        hasManualOverride = project.textOverlays.any { it.isManualOverride }
      )
    )

    // 3. Visual Shapes, Graphics, Characters & Objects Module
    val layersJson = JSONArray().apply {
      project.stickers.forEach { st ->
        put(JSONObject().apply {
          put("id", st.id)
          put("label", st.label)
          put("emoji", st.emoji)
          put("layerCategory", st.layerCategory.name)
          put("colorHex", st.colorHex)
          put("startMs", st.startMs)
          put("endMs", st.endMs)
          put("posX", st.posX.toDouble())
          put("posY", st.posY.toDouble())
          put("scale", st.scale.toDouble())
          put("rotationDeg", st.rotationDeg.toDouble())
          put("opacity", st.opacity.toDouble())
          put("entranceAnimation", st.entranceAnimation.name)
          put("exitAnimation", st.exitAnimation.name)
          put("easingCurve", st.easingCurve.name)
          put("motionPath", st.motionPath)
          put("isManualOverride", st.isManualOverride)
        })
      }
    }
    files.add(
      ModularCodeFile(
        path = "components/VisualLayers.json",
        title = "Graphics, Shapes & Characters (${project.stickers.size})",
        category = "COMPONENT",
        language = "JSON Component Spec",
        code = JSONObject().apply {
          put("component", "VisualGraphicsAndCharacters")
          put("activeEffect", project.activeEffect.name)
          put("activeMask", project.activeMask.name)
          put("layers", layersJson)
        }.toString(2),
        hasManualOverride = project.stickers.any { it.isManualOverride }
      )
    )

    // 4. Sound Design, Voiceover, BGM & Synchronized SFX Module
    val audioJson = JSONArray().apply {
      project.audioTracks.forEach { aud ->
        put(JSONObject().apply {
          put("id", aud.id)
          put("name", aud.name)
          put("category", aud.category)
          put("subCategory", aud.subCategory.name)
          put("speakerName", aud.speakerName)
          put("durationMs", aud.durationMs)
          put("startOffsetMs", aud.startOffsetMs)
          put("volume", aud.volume.toDouble())
          put("fadeInMs", aud.fadeInMs)
          put("fadeOutMs", aud.fadeOutMs)
          put("duckingEnabled", aud.duckingEnabled)
          put("noiseReduction", aud.noiseReduction)
          put("eqPreset", aud.eqPreset.name)
          put("syncEventTag", aud.syncEventTag)
          put("muted", aud.isMuted)
          put("isManualOverride", aud.isManualOverride)
        })
      }
    }
    files.add(
      ModularCodeFile(
        path = "audio/SoundDesign.json",
        title = "Audio, BGM & SFX (${project.audioTracks.size})",
        category = "AUDIO",
        language = "JSON Audio Graph",
        code = JSONObject().apply {
          put("component", "MultiTrackSoundDesign")
          put("tracks", audioJson)
        }.toString(2),
        hasManualOverride = project.audioTracks.any { it.isManualOverride }
      )
    )

    // 5. Keyframes & Motion Curves Module
    val kfJson = JSONArray().apply {
      project.keyframes.forEach { kf ->
        put(JSONObject().apply {
          put("id", kf.id)
          put("clipId", kf.clipId)
          put("timeMs", kf.timeMs)
          put("scale", kf.scale.toDouble())
          put("offsetX", kf.offsetX.toDouble())
          put("offsetY", kf.offsetY.toDouble())
          put("opacity", kf.opacity.toDouble())
          put("rotationDeg", kf.rotationDeg.toDouble())
          put("easingCurve", kf.easingCurve.name)
        })
      }
    }
    files.add(
      ModularCodeFile(
        path = "animations/Keyframes.json",
        title = "Keyframes & Easing (${project.keyframes.size})",
        category = "ANIMATION",
        language = "JSON Animation Spec",
        code = JSONObject().apply {
          put("component", "KeyframeTimeline")
          put("keyframes", kfJson)
        }.toString(2)
      )
    )

    return files
  }

  /**
   * Synchronizes code edits from any modular file back into the visual MotionLabProject!
   */
  fun applyModularCodeEdit(filePath: String, editedCode: String): Result<MotionLabProject> {
    return try {
      when {
        filePath.startsWith("scenes/Scene_") -> {
          val clipId = Regex("""clipId:\s*"([^"]+)"""").find(editedCode)?.groupValues?.get(1)
          val name = Regex("""name:\s*"([^"]+)"""").find(editedCode)?.groupValues?.get(1)
          val durationMs = Regex("""durationMs:\s*(\d+)""").find(editedCode)?.groupValues?.get(1)?.toLongOrNull()
          val speed = Regex("""speed:\s*([0-9.]+)""").find(editedCode)?.groupValues?.get(1)?.toFloatOrNull()
          val filterName = Regex("""filter:\s*"([^"]+)"""").find(editedCode)?.groupValues?.get(1)
          val lutName = Regex("""lutPreset:\s*"([^"]+)"""").find(editedCode)?.groupValues?.get(1)
          val transName = Regex("""transition:\s*"([^"]+)"""").find(editedCode)?.groupValues?.get(1)
          val animName = Regex("""animation:\s*"([^"]+)"""").find(editedCode)?.groupValues?.get(1)
          val easingName = Regex("""easingCurve:\s*"([^"]+)"""").find(editedCode)?.groupValues?.get(1)
          val brightness = Regex("""brightness:\s*([0-9.-]+)""").find(editedCode)?.groupValues?.get(1)?.toFloatOrNull()
          val contrast = Regex("""contrast:\s*([0-9.-]+)""").find(editedCode)?.groupValues?.get(1)?.toFloatOrNull()
          val saturation = Regex("""saturation:\s*([0-9.-]+)""").find(editedCode)?.groupValues?.get(1)?.toFloatOrNull()
          val highlights = Regex("""highlights:\s*([0-9.-]+)""").find(editedCode)?.groupValues?.get(1)?.toFloatOrNull()
          val shadows = Regex("""shadows:\s*([0-9.-]+)""").find(editedCode)?.groupValues?.get(1)?.toFloatOrNull()
          val temperature = Regex("""temperature:\s*([0-9.-]+)""").find(editedCode)?.groupValues?.get(1)?.toFloatOrNull()
          val tint = Regex("""tint:\s*([0-9.-]+)""").find(editedCode)?.groupValues?.get(1)?.toFloatOrNull()
          val posX = Regex("""posX:\s*([0-9.-]+)""").find(editedCode)?.groupValues?.get(1)?.toFloatOrNull()
          val posY = Regex("""posY:\s*([0-9.-]+)""").find(editedCode)?.groupValues?.get(1)?.toFloatOrNull()
          val scale = Regex("""scale:\s*([0-9.-]+)""").find(editedCode)?.groupValues?.get(1)?.toFloatOrNull()
          val rotationDeg = Regex("""rotationDeg:\s*([0-9.-]+)""").find(editedCode)?.groupValues?.get(1)?.toFloatOrNull()
          val opacity = Regex("""opacity:\s*([0-9.-]+)""").find(editedCode)?.groupValues?.get(1)?.toFloatOrNull()
          val bgHex = Regex("""backgroundStyleHex:\s*"([^"]+)"""").find(editedCode)?.groupValues?.get(1)

          val sceneIndex = filePath.substringAfter("Scene_").substringBefore(".tsx").toIntOrNull()?.minus(1) ?: 0
          val updated = mutate { proj ->
            val newClips = proj.videoClips.mapIndexed { idx, c ->
              if ((clipId != null && c.id == clipId) || idx == sceneIndex) {
                c.copy(
                  name = name ?: c.name,
                  durationMs = (durationMs ?: c.durationMs).coerceAtLeast(1000L),
                  speed = (speed ?: c.speed).coerceIn(0.25f, 4.0f),
                  filter = enumValues<VideoFilter>().firstOrNull { it.name == filterName } ?: c.filter,
                  lutPreset = enumValues<ColorLutPreset>().firstOrNull { it.name == lutName } ?: c.lutPreset,
                  transition = enumValues<TransitionType>().firstOrNull { it.name == transName } ?: c.transition,
                  animation = enumValues<ClipAnimationStyle>().firstOrNull { it.name == animName } ?: c.animation,
                  easingCurve = enumValues<EasingCurve>().firstOrNull { it.name == easingName } ?: c.easingCurve,
                  brightness = (brightness ?: c.brightness).coerceIn(0.4f, 1.8f),
                  contrast = (contrast ?: c.contrast).coerceIn(0.4f, 1.8f),
                  saturation = (saturation ?: c.saturation).coerceIn(0f, 2f),
                  highlights = (highlights ?: c.highlights).coerceIn(-1f, 1f),
                  shadows = (shadows ?: c.shadows).coerceIn(-1f, 1f),
                  temperature = (temperature ?: c.temperature).coerceIn(-1f, 1f),
                  tint = (tint ?: c.tint).coerceIn(-1f, 1f),
                  posX = (posX ?: c.posX).coerceIn(0.05f, 0.95f),
                  posY = (posY ?: c.posY).coerceIn(0.05f, 0.95f),
                  scale = (scale ?: c.scale).coerceIn(0.4f, 3.0f),
                  rotationDeg = (rotationDeg ?: c.rotationDeg) % 360f,
                  opacity = (opacity ?: c.opacity).coerceIn(0.1f, 1.0f),
                  backgroundStyleHex = bgHex ?: c.backgroundStyleHex,
                  isManualOverride = true
                )
              } else c
            }
            proj.copy(videoClips = newClips)
          }
          Result.success(updated)
        }

        filePath == "components/Typography.json" -> {
          val root = JSONObject(editedCode)
          val arr = root.getJSONArray("items")
          val parsed = mutableListOf<TextOverlayItem>()
          for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            parsed.add(
              TextOverlayItem(
                id = o.optString("id", "txt_code_$i"),
                text = o.optString("text", "Title"),
                startMs = o.optLong("startMs", 0L),
                endMs = o.optLong("endMs", 4000L),
                colorHex = o.optString("colorHex", "#FFFFFF"),
                fontSizeSp = o.optInt("fontSizeSp", 22).coerceIn(12, 48),
                animation = enumValues<TextAnimationStyle>().firstOrNull { it.name == o.optString("animation") }
                  ?: TextAnimationStyle.POP_BOUNCE,
                exitAnimation = enumValues<TextAnimationStyle>().firstOrNull { it.name == o.optString("exitAnimation") }
                  ?: TextAnimationStyle.FADE_IN,
                granularity = enumValues<TextGranularity>().firstOrNull { it.name == o.optString("granularity") }
                  ?: TextGranularity.FULL_TEXT,
                easingCurve = enumValues<EasingCurve>().firstOrNull { it.name == o.optString("easingCurve") }
                  ?: EasingCurve.EASE_OUT,
                layerRole = enumValues<TextLayerRole>().firstOrNull { it.name == o.optString("layerRole") }
                  ?: TextLayerRole.TITLE,
                posX = o.optDouble("posX", 0.5).toFloat().coerceIn(0.05f, 0.95f),
                alignmentY = o.optDouble("alignmentY", 0.72).toFloat().coerceIn(0.08f, 0.92f),
                scale = o.optDouble("scale", 1.0).toFloat().coerceIn(0.4f, 3.0f),
                rotationDeg = o.optDouble("rotationDeg", 0.0).toFloat(),
                opacity = o.optDouble("opacity", 1.0).toFloat().coerceIn(0.1f, 1.0f),
                isBold = o.optBoolean("isBold", true),
                isManualOverride = true
              )
            )
          }
          val updated = mutate { it.copy(textOverlays = parsed) }
          Result.success(updated)
        }

        filePath == "components/VisualLayers.json" -> {
          val root = JSONObject(editedCode)
          val effect = enumValues<VideoEffect>().firstOrNull { it.name == root.optString("activeEffect") }
          val mask = enumValues<MaskShape>().firstOrNull { it.name == root.optString("activeMask") }
          val arr = root.optJSONArray("layers") ?: JSONArray()
          val parsed = mutableListOf<StickerItem>()
          for (i in 0 until arr.length()) {
            val s = arr.getJSONObject(i)
            parsed.add(
              StickerItem(
                id = s.optString("id", "stk_code_$i"),
                label = s.optString("label", "Graphic"),
                emoji = s.optString("emoji", "✨"),
                startMs = s.optLong("startMs", 0L),
                endMs = s.optLong("endMs", 4000L),
                posX = s.optDouble("posX", 0.5).toFloat().coerceIn(0.05f, 0.95f),
                posY = s.optDouble("posY", 0.35).toFloat().coerceIn(0.05f, 0.95f),
                scale = s.optDouble("scale", 1.0).toFloat().coerceIn(0.3f, 3.5f),
                layerCategory = enumValues<GraphicLayerCategory>().firstOrNull { it.name == s.optString("layerCategory") }
                  ?: GraphicLayerCategory.GRAPHIC,
                colorHex = s.optString("colorHex", "#42D9A0"),
                rotationDeg = s.optDouble("rotationDeg", 0.0).toFloat(),
                opacity = s.optDouble("opacity", 1.0).toFloat().coerceIn(0.1f, 1.0f),
                entranceAnimation = enumValues<TextAnimationStyle>().firstOrNull { it.name == s.optString("entranceAnimation") }
                  ?: TextAnimationStyle.POP_BOUNCE,
                exitAnimation = enumValues<TextAnimationStyle>().firstOrNull { it.name == s.optString("exitAnimation") }
                  ?: TextAnimationStyle.FADE_IN,
                easingCurve = enumValues<EasingCurve>().firstOrNull { it.name == s.optString("easingCurve") }
                  ?: EasingCurve.SPRING_BOUNCE,
                motionPath = s.optString("motionPath", "NONE"),
                isManualOverride = true
              )
            )
          }
          val updated = mutate {
            it.copy(
              activeEffect = effect ?: it.activeEffect,
              activeMask = mask ?: it.activeMask,
              stickers = parsed
            )
          }
          Result.success(updated)
        }

        filePath == "audio/SoundDesign.json" -> {
          val root = JSONObject(editedCode)
          val arr = root.getJSONArray("tracks")
          val existingById = currentProject.audioTracks.associateBy { it.id }
          val parsed = mutableListOf<AudioTrackItem>()
          for (i in 0 until arr.length()) {
            val a = arr.getJSONObject(i)
            val id = a.optString("id", "aud_code_$i")
            val prev = existingById[id]
            parsed.add(
              AudioTrackItem(
                id = id,
                name = a.optString("name", prev?.name ?: "Audio Track"),
                category = a.optString("category", prev?.category ?: "BGM"),
                subCategory = enumValues<AudioSubCategory>().firstOrNull { it.name == a.optString("subCategory") }
                  ?: prev?.subCategory ?: AudioSubCategory.BGM,
                speakerName = a.optString("speakerName", prev?.speakerName ?: "Narrator"),
                durationMs = a.optLong("durationMs", prev?.durationMs ?: 5000L),
                startOffsetMs = a.optLong("startOffsetMs", prev?.startOffsetMs ?: 0L),
                volume = a.optDouble("volume", (prev?.volume ?: 0.85f).toDouble()).toFloat().coerceIn(0f, 1f),
                fadeInMs = a.optLong("fadeInMs", prev?.fadeInMs ?: 200L),
                fadeOutMs = a.optLong("fadeOutMs", prev?.fadeOutMs ?: 300L),
                duckingEnabled = a.optBoolean("duckingEnabled", prev?.duckingEnabled ?: false),
                noiseReduction = a.optBoolean("noiseReduction", prev?.noiseReduction ?: false),
                eqPreset = enumValues<AudioEqPreset>().firstOrNull { it.name == a.optString("eqPreset") }
                  ?: prev?.eqPreset ?: AudioEqPreset.FLAT,
                syncEventTag = a.optString("syncEventTag", prev?.syncEventTag ?: ""),
                isMuted = a.optBoolean("muted", prev?.isMuted ?: false),
                audioUri = prev?.audioUri ?: "",
                waveformPoints = prev?.waveformPoints ?: emptyList(),
                isManualOverride = true
              )
            )
          }
          val updated = mutate { it.copy(audioTracks = parsed) }
          Result.success(updated)
        }

        filePath == "animations/Keyframes.json" -> {
          val root = JSONObject(editedCode)
          val arr = root.getJSONArray("keyframes")
          val parsed = mutableListOf<KeyframeItem>()
          for (i in 0 until arr.length()) {
            val k = arr.getJSONObject(i)
            parsed.add(
              KeyframeItem(
                id = k.optString("id", "kf_code_$i"),
                clipId = k.optString("clipId", currentProject.videoClips.firstOrNull()?.id.orEmpty()),
                timeMs = k.optLong("timeMs", 0L),
                scale = k.optDouble("scale", 1.0).toFloat().coerceIn(0.4f, 3.0f),
                offsetX = k.optDouble("offsetX", 0.0).toFloat(),
                offsetY = k.optDouble("offsetY", 0.0).toFloat(),
                opacity = k.optDouble("opacity", 1.0).toFloat().coerceIn(0.1f, 1.0f),
                rotationDeg = k.optDouble("rotationDeg", 0.0).toFloat(),
                easingCurve = enumValues<EasingCurve>().firstOrNull { it.name == k.optString("easingCurve") }
                  ?: EasingCurve.EASE_IN_OUT
              )
            )
          }
          val updated = mutate { it.copy(keyframes = parsed.sortedBy { k -> k.timeMs }) }
          Result.success(updated)
        }

        else -> Result.failure(IllegalArgumentException("Unsupported modular code file: $filePath"))
      }
    } catch (e: Exception) {
      Result.failure(IllegalArgumentException("Code syntax error in $filePath: ${e.localizedMessage}"))
    }
  }

  /**
   * Merges a newly regenerated AI project with manual overrides from the current project
   * so user manual edits (code or visual) are never silently overwritten!
   */
  fun mergePreservingManualOverrides(regenerated: MotionLabProject): MotionLabProject = mutate { current ->
    val manualTexts = current.textOverlays.filter { it.isManualOverride }
    val manualStickers = current.stickers.filter { it.isManualOverride }
    val manualAudios = current.audioTracks.filter { it.isManualOverride }

    val mergedClips = regenerated.videoClips.mapIndexed { idx, newClip ->
      val existingManual = current.videoClips.getOrNull(idx)?.takeIf { it.isManualOverride }
      if (existingManual != null) {
        newClip.copy(
          filter = existingManual.filter,
          lutPreset = existingManual.lutPreset,
          brightness = existingManual.brightness,
          contrast = existingManual.contrast,
          saturation = existingManual.saturation,
          highlights = existingManual.highlights,
          shadows = existingManual.shadows,
          temperature = existingManual.temperature,
          tint = existingManual.tint,
          scale = existingManual.scale,
          posX = existingManual.posX,
          posY = existingManual.posY,
          rotationDeg = existingManual.rotationDeg,
          isManualOverride = true
        )
      } else newClip
    }

    regenerated.copy(
      videoClips = mergedClips,
      textOverlays = (regenerated.textOverlays.filterNot { r -> manualTexts.any { m -> m.id == r.id } } + manualTexts),
      stickers = (regenerated.stickers.filterNot { r -> manualStickers.any { m -> m.id == r.id } } + manualStickers),
      audioTracks = (regenerated.audioTracks.filterNot { r -> manualAudios.any { m -> m.id == r.id } } + manualAudios)
    )
  }

  private fun recalculateTimeline(project: MotionLabProject): MotionLabProject {
    var cursor = 0L
    val recalculatedClips = project.videoClips.map { clip ->
      val updated = clip.copy(startOffsetMs = cursor)
      cursor += clip.effectiveDurationMs
      updated
    }
    val totalDuration = cursor.coerceAtLeast(
      project.audioTracks.maxOfOrNull { it.startOffsetMs + it.durationMs } ?: 0L
    )
    return project.copy(
      videoClips = recalculatedClips,
      durationMs = totalDuration,
      updatedAt = System.currentTimeMillis()
    )
  }
}
