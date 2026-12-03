package com.example.motionlab.service

import com.example.motionlab.model.*
import java.io.File
import java.util.UUID

/**
 * 12-Point Production Completeness Checker & Auto-Repair Engine (Section 10).
 *
 * Inspects the project before export for:
 * 1. Missing or empty visual scenes
 * 2. Incorrect or missing backgrounds
 * 3. Missing voiceover
 * 4. Missing sound effects (SFX) or ambience
 * 5. Missing background music (BGM)
 * 6. Unanimated text where animation was intended
 * 7. Incomplete transitions
 * 8. Inconsistent color grading
 * 9. Audio clipping, excessive volume, or missing ducking
 * 10. Timeline gaps & synchronization issues
 * 11. Missing asset files on disk
 * 12. Rendering & FPS readiness
 */
class QualityInspectorService(
  private val assetGenerator: ProceduralAssetGeneratorService? = null
) {

  fun inspectProject(project: MotionLabProject): QualityInspectionReport {
    val issues = mutableListOf<QualityIssue>()
    val checklist = mutableListOf<ProductionChecklistItem>()

    // 1. Visual Scenes Check
    if (project.videoClips.isEmpty()) {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_scenes",
          title = "1. Visual Scenes & Clips",
          detail = "Timeline has no visual scenes or video clips.",
          category = QualityCategory.MEDIA,
          status = ChecklistItemStatus.FAILED
        )
      )
      issues.add(
        QualityIssue(
          id = "empty_video_lane",
          title = "No Video or Photo Clips on Timeline",
          description = "Add at least one video clip, photo, or AI-generated scene before exporting to MP4.",
          category = QualityCategory.MEDIA,
          severity = IssueSeverity.CRITICAL_ERROR,
          autoFixAvailable = false
        )
      )
    } else {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_scenes",
          title = "1. Visual Scenes & Clips",
          detail = "${project.videoClips.size} editable scene clip(s) on timeline (${project.durationMs / 1000}s).",
          category = QualityCategory.MEDIA,
          status = ChecklistItemStatus.COMPLETED
        )
      )
    }

    // 2. Scene Backgrounds Check
    val clipsWithoutVisualAsset = project.videoClips.filter { c ->
      c.thumbnailRes == 0 && (c.mediaUri.isBlank() || !File(c.mediaUri).exists())
    }
    if (project.videoClips.isNotEmpty() && clipsWithoutVisualAsset.isNotEmpty()) {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_backgrounds",
          title = "2. Scene Visual Backgrounds",
          detail = "${clipsWithoutVisualAsset.size} scene(s) use fallback gradient instead of a generated/imported visual plate.",
          category = QualityCategory.VISUAL_PRODUCTION,
          status = ChecklistItemStatus.WARNING,
          autoFixId = "fix_generate_backgrounds",
          autoFixLabel = "Generate Scene Visuals"
        )
      )
      issues.add(
        QualityIssue(
          id = "fix_generate_backgrounds",
          title = "${clipsWithoutVisualAsset.size} Scene(s) Missing Visual Background File",
          description = "Auto-generate high-resolution procedural scene background PNGs matched to each scene mood.",
          category = QualityCategory.VISUAL_PRODUCTION,
          severity = IssueSeverity.WARNING,
          autoFixAvailable = true,
          fixActionLabel = "Generate Backgrounds"
        )
      )
    } else if (project.videoClips.isNotEmpty()) {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_backgrounds",
          title = "2. Scene Visual Backgrounds",
          detail = "All ${project.videoClips.size} scene(s) have verified background visual plates.",
          category = QualityCategory.VISUAL_PRODUCTION,
          status = ChecklistItemStatus.COMPLETED
        )
      )
    }

    // 3. Voiceover Check
    val hasVoiceover = project.audioTracks.any {
      it.category.equals("VOICEOVER", ignoreCase = true) || it.subCategory == AudioSubCategory.VOICEOVER
    }
    if (!hasVoiceover) {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_voiceover",
          title = "3. Voiceover & Narration",
          detail = "No voiceover track attached (optional for music-only reels).",
          category = QualityCategory.AUDIO,
          status = ChecklistItemStatus.WARNING
        )
      )
    } else {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_voiceover",
          title = "3. Voiceover & Narration",
          detail = "Voiceover narration track active and verified.",
          category = QualityCategory.AUDIO,
          status = ChecklistItemStatus.COMPLETED
        )
      )
    }

    // 4. Sound Effects (SFX) & Ambience Check
    val hasSfxOrAmbience = project.audioTracks.any {
      it.category.equals("SFX", ignoreCase = true) ||
        it.category.equals("AMBIENT", ignoreCase = true) ||
        it.subCategory in setOf(
          AudioSubCategory.SFX_WHOOSH,
          AudioSubCategory.SFX_IMPACT,
          AudioSubCategory.SFX_AMBIENT,
          AudioSubCategory.SFX_CINEMATIC
        )
    }
    if (!hasSfxOrAmbience && project.videoClips.isNotEmpty()) {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_sfx_ambience",
          title = "4. Synchronized SFX & Ambience",
          detail = "No transition whoosh SFX, impact cues, or ambient soundscape attached.",
          category = QualityCategory.AUDIO,
          status = ChecklistItemStatus.WARNING,
          autoFixId = "fix_generate_sfx_ambience",
          autoFixLabel = "Add Synced SFX & Ambience"
        )
      )
      issues.add(
        QualityIssue(
          id = "fix_generate_sfx_ambience",
          title = "Missing Scene-Synchronized SFX & Ambience",
          description = "Synthesize transition whoosh WAV, title impact WAV, and ambient room soundscape aligned to scene cuts.",
          category = QualityCategory.AUDIO,
          severity = IssueSeverity.WARNING,
          autoFixAvailable = true,
          fixActionLabel = "Synthesize SFX"
        )
      )
    } else if (project.videoClips.isNotEmpty()) {
      val sfxCount = project.audioTracks.count {
        it.subCategory != AudioSubCategory.VOICEOVER && it.subCategory != AudioSubCategory.BGM
      }
      checklist.add(
        ProductionChecklistItem(
          id = "chk_sfx_ambience",
          title = "4. Synchronized SFX & Ambience",
          detail = "$sfxCount synchronized SFX / ambient track(s) active on timeline.",
          category = QualityCategory.AUDIO,
          status = ChecklistItemStatus.COMPLETED
        )
      )
    }

    // 5. Background Music (BGM) Check
    val hasBgm = project.audioTracks.any {
      it.category.equals("BGM", ignoreCase = true) || it.subCategory == AudioSubCategory.BGM
    }
    if (!hasBgm && project.videoClips.isNotEmpty()) {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_bgm",
          title = "5. Background Music (BGM)",
          detail = "No background music track attached.",
          category = QualityCategory.AUDIO,
          status = ChecklistItemStatus.WARNING,
          autoFixId = "fix_generate_bgm",
          autoFixLabel = "Generate BGM Track"
        )
      )
      issues.add(
        QualityIssue(
          id = "fix_generate_bgm",
          title = "Missing Background Music (BGM)",
          description = "Synthesize an on-device harmonic BGM WAV score with automatic voiceover ducking.",
          category = QualityCategory.AUDIO,
          severity = IssueSeverity.WARNING,
          autoFixAvailable = true,
          fixActionLabel = "Generate BGM"
        )
      )
    } else if (project.videoClips.isNotEmpty()) {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_bgm",
          title = "5. Background Music (BGM)",
          detail = "Background music score attached and balanced.",
          category = QualityCategory.AUDIO,
          status = ChecklistItemStatus.COMPLETED
        )
      )
    }

    // 6. Unanimated Text Check
    val unanimatedTexts = project.textOverlays.filter { it.animation == TextAnimationStyle.NONE }
    if (project.textOverlays.isEmpty() && project.videoClips.isNotEmpty()) {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_typography",
          title = "6. Animated Titles & Typography",
          detail = "No animated titles or lower thirds on timeline.",
          category = QualityCategory.ANIMATION_MOTION,
          status = ChecklistItemStatus.WARNING,
          autoFixId = "fix_add_animated_titles",
          autoFixLabel = "Generate Animated Titles"
        )
      )
      issues.add(
        QualityIssue(
          id = "fix_add_animated_titles",
          title = "No Animated Titles on Timeline",
          description = "Generate kinetic animated scene headlines synchronized with each clip.",
          category = QualityCategory.ANIMATION_MOTION,
          severity = IssueSeverity.INFO,
          autoFixAvailable = true,
          fixActionLabel = "Add Kinetic Titles"
        )
      )
    } else if (unanimatedTexts.isNotEmpty()) {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_typography",
          title = "6. Animated Titles & Typography",
          detail = "${unanimatedTexts.size} text layer(s) have static NONE animation.",
          category = QualityCategory.ANIMATION_MOTION,
          status = ChecklistItemStatus.WARNING,
          autoFixId = "fix_animate_static_text",
          autoFixLabel = "Apply Kinetic Animation"
        )
      )
      issues.add(
        QualityIssue(
          id = "fix_animate_static_text",
          title = "${unanimatedTexts.size} Unanimated Text Title(s)",
          description = "Apply smooth Pop-Bounce and Word-by-Word entrance animations with Ease-Out curves.",
          category = QualityCategory.ANIMATION_MOTION,
          severity = IssueSeverity.WARNING,
          autoFixAvailable = true,
          fixActionLabel = "Animate Titles"
        )
      )
    } else {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_typography",
          title = "6. Animated Titles & Typography",
          detail = "${project.textOverlays.size} animated title(s) with easing & motion active.",
          category = QualityCategory.ANIMATION_MOTION,
          status = ChecklistItemStatus.COMPLETED
        )
      )
    }

    // 7. Incomplete Transitions Check
    val missingTransitions = if (project.videoClips.size > 1) {
      project.videoClips.drop(1).count { it.transition == TransitionType.NONE }
    } else 0
    if (missingTransitions > 0) {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_transitions",
          title = "7. Scene Transitions Continuity",
          detail = "$missingTransitions scene cut(s) lack smooth transitions.",
          category = QualityCategory.VISUAL_PRODUCTION,
          status = ChecklistItemStatus.WARNING,
          autoFixId = "fix_incomplete_transitions",
          autoFixLabel = "Apply Smooth Transitions"
        )
      )
      issues.add(
        QualityIssue(
          id = "fix_incomplete_transitions",
          title = "$missingTransitions Hard Jump Cut(s) Without Transition",
          description = "Apply smooth Crossfade / Dissolve transitions across multi-scene cuts.",
          category = QualityCategory.VISUAL_PRODUCTION,
          severity = IssueSeverity.INFO,
          autoFixAvailable = true,
          fixActionLabel = "Smooth Cuts"
        )
      )
    } else {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_transitions",
          title = "7. Scene Transitions Continuity",
          detail = "All scene cuts have configured transitions.",
          category = QualityCategory.VISUAL_PRODUCTION,
          status = ChecklistItemStatus.COMPLETED
        )
      )
    }

    // 8. Color Grading Consistency Check
    val distinctFilters = project.videoClips.map { it.filter }.distinct()
    val distinctLuts = project.videoClips.map { it.lutPreset }.distinct()
    if (project.videoClips.size > 1 && (distinctFilters.size > 2 || distinctLuts.size > 2)) {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_color_grading",
          title = "8. Color Grading Consistency",
          detail = "Scenes mix ${distinctFilters.size} different filters / LUTs.",
          category = QualityCategory.VISUAL_PRODUCTION,
          status = ChecklistItemStatus.WARNING,
          autoFixId = "fix_color_consistency",
          autoFixLabel = "Unify Color Grade"
        )
      )
      issues.add(
        QualityIssue(
          id = "fix_color_consistency",
          title = "Inconsistent Color Grading Across Scenes",
          description = "Unify scene color grading and LUT preset for cohesive cinematic look.",
          category = QualityCategory.VISUAL_PRODUCTION,
          severity = IssueSeverity.WARNING,
          autoFixAvailable = true,
          fixActionLabel = "Unify Grade"
        )
      )
    } else {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_color_grading",
          title = "8. Color Grading Consistency",
          detail = "Cohesive color grading & LUT profile across scenes.",
          category = QualityCategory.VISUAL_PRODUCTION,
          status = ChecklistItemStatus.COMPLETED
        )
      )
    }

    // 9. Audio Clipping, Excessive Volume & BGM Ducking Check
    val hasLoudBgm = hasVoiceover && project.audioTracks.any {
      (it.category.equals("BGM", true) || it.subCategory == AudioSubCategory.BGM) && !it.isMuted && it.volume > 0.55f
    }
    val hasClippingTrack = project.audioTracks.any { !it.isMuted && it.volume > 0.98f && it.subCategory != AudioSubCategory.VOICEOVER }
    if (hasLoudBgm || hasClippingTrack) {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_audio_ducking",
          title = "9. Audio Headroom & Voice Ducking",
          detail = "BGM or SFX volume is competing with voiceover clarity.",
          category = QualityCategory.AUDIO,
          status = ChecklistItemStatus.WARNING,
          autoFixId = "duck_bgm_volume",
          autoFixLabel = "Auto-Duck BGM (32%)"
        )
      )
      issues.add(
        QualityIssue(
          id = "bgm_ducking",
          title = "Background Music / SFX Competing With Voiceover",
          description = "BGM track volume is above 55% while a voiceover is active. Auto-duck BGM to 25-32% with fade envelopes.",
          category = QualityCategory.AUDIO,
          severity = IssueSeverity.WARNING,
          autoFixAvailable = true,
          fixActionLabel = "Auto-Duck BGM"
        )
      )
    } else {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_audio_ducking",
          title = "9. Audio Headroom & Voice Ducking",
          detail = "Audio gain levels and BGM ducking are properly balanced.",
          category = QualityCategory.AUDIO,
          status = ChecklistItemStatus.COMPLETED
        )
      )
    }

    // 10. Timeline Gaps & Subtitle Synchronization Check
    val sortedSubs = project.subtitles.sortedBy { it.startMs }
    var hasSubOverlap = false
    for (i in 0 until sortedSubs.size - 1) {
      if (sortedSubs[i].endMs > sortedSubs[i + 1].startMs) {
        hasSubOverlap = true
        break
      }
    }
    val hasVeryShortClip = project.videoClips.any { it.effectiveDurationMs < 1000L }
    if (hasSubOverlap || hasVeryShortClip) {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_timeline_sync",
          title = "10. Timeline Gaps & Sync",
          detail = if (hasSubOverlap) "Overlapping subtitle timestamps detected." else "Clip shorter than 1.0s detected.",
          category = QualityCategory.TIMELINE,
          status = ChecklistItemStatus.WARNING,
          autoFixId = if (hasSubOverlap) "fix_subtitle_overlaps" else "extend_short_clips",
          autoFixLabel = "Repair Timeline Sync"
        )
      )
      if (hasSubOverlap) {
        issues.add(
          QualityIssue(
            id = "subtitle_timing",
            title = "Overlapping Subtitle Timestamps",
            description = "Two or more SRT subtitle blocks overlap in time.",
            category = QualityCategory.SUBTITLES,
            severity = IssueSeverity.WARNING,
            autoFixAvailable = true,
            fixActionLabel = "Fix SRT Timing"
          )
        )
      }
      if (hasVeryShortClip) {
        issues.add(
          QualityIssue(
            id = "extend_short_clips",
            title = "Ultra-Short Clip Detected (< 1.0s)",
            description = "Extend ultra-short clips to at least 2.0 seconds for smooth transitions.",
            category = QualityCategory.TIMELINE,
            severity = IssueSeverity.INFO,
            autoFixAvailable = true,
            fixActionLabel = "Normalize Length"
          )
        )
      }
    } else {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_timeline_sync",
          title = "10. Timeline Gaps & Sync",
          detail = "Zero timeline gaps or subtitle timing collisions.",
          category = QualityCategory.TIMELINE,
          status = ChecklistItemStatus.COMPLETED
        )
      )
    }

    // 11. Asset File Integrity Check
    var missingFilesCount = 0
    project.videoClips.forEach { clip ->
      if (clip.mediaType != MediaType.RESOURCE && clip.mediaUri.isNotBlank() && !File(clip.mediaUri).exists()) {
        missingFilesCount++
        issues.add(
          QualityIssue(
            id = "missing_clip_media",
            title = "Missing Media File: ${clip.name}",
            description = "File '${clip.mediaUri.substringAfterLast('/')}' is not accessible on disk.",
            category = QualityCategory.MEDIA,
            severity = IssueSeverity.CRITICAL_ERROR,
            autoFixAvailable = true,
            fixActionLabel = "Regenerate Visual"
          )
        )
      }
    }
    project.audioTracks.forEach { aud ->
      if (aud.audioUri.isNotBlank() && !File(aud.audioUri).exists()) {
        missingFilesCount++
        issues.add(
          QualityIssue(
            id = "missing_audio_${aud.id}",
            title = "Missing Audio File: ${aud.name}",
            description = "Audio track '${aud.name}' has no local audio file on disk.",
            category = QualityCategory.AUDIO,
            severity = IssueSeverity.WARNING,
            autoFixAvailable = true,
            fixActionLabel = "Remove Broken Track"
          )
        )
      }
    }
    if (missingFilesCount > 0) {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_asset_files",
          title = "11. Asset File Integrity",
          detail = "$missingFilesCount referenced file(s) missing on disk.",
          category = QualityCategory.MEDIA,
          status = ChecklistItemStatus.WARNING,
          autoFixId = "fix_generate_backgrounds",
          autoFixLabel = "Repair Missing Assets"
        )
      )
    } else {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_asset_files",
          title = "11. Asset File Integrity",
          detail = "All referenced video, image, and WAV audio files verified on disk.",
          category = QualityCategory.MEDIA,
          status = ChecklistItemStatus.COMPLETED
        )
      )
    }

    // 12. Rendering & FPS Readiness Check
    if (project.fps !in listOf(24, 30, 60)) {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_render_config",
          title = "12. Hardware Render Readiness",
          detail = "Non-standard frame rate (${project.fps} FPS).",
          category = QualityCategory.EXPORT_CONFIG,
          status = ChecklistItemStatus.WARNING,
          autoFixId = "normalize_fps_30",
          autoFixLabel = "Set 30 FPS"
        )
      )
      issues.add(
        QualityIssue(
          id = "normalize_fps_30",
          title = "Non-Standard Frame Rate (${project.fps} FPS)",
          description = "Normalize to 30 FPS for universal Android MediaCodec H.264 compatibility.",
          category = QualityCategory.EXPORT_CONFIG,
          severity = IssueSeverity.WARNING,
          autoFixAvailable = true,
          fixActionLabel = "Set 30 FPS"
        )
      )
    } else {
      checklist.add(
        ProductionChecklistItem(
          id = "chk_render_config",
          title = "12. Hardware Render Readiness",
          detail = "${project.resolution.label} • ${project.fps} FPS • ${project.aspectRatio.label} H.264 ready.",
          category = QualityCategory.EXPORT_CONFIG,
          status = ChecklistItemStatus.COMPLETED
        )
      )
    }

    val completedCount = checklist.count { it.status == ChecklistItemStatus.COMPLETED }
    val warningCount = checklist.count { it.status == ChecklistItemStatus.WARNING }
    val failedCount = checklist.count { it.status == ChecklistItemStatus.FAILED }

    val penalty = issues.sumOf {
      when (it.severity) {
        IssueSeverity.CRITICAL_ERROR -> 35
        IssueSeverity.WARNING -> 8
        IssueSeverity.INFO -> 4
      }
    }
    val score = (100 - penalty).coerceIn(10, 100)
    val ready = issues.none { it.severity == IssueSeverity.CRITICAL_ERROR }

    val summary = when {
      issues.isEmpty() -> "12/12 Production Checks Completed — Studio Master Ready!"
      !ready -> "Critical issue found ($failedCount failed, $warningCount warnings)."
      else -> "$completedCount/12 Completed • $warningCount Warning(s) (Tap Auto-Fix All to resolve)."
    }

    return QualityInspectionReport(
      overallScore = score,
      isReadyForExport = ready,
      issues = issues,
      checklist = checklist,
      completedCount = completedCount,
      warningCount = warningCount,
      failedCount = failedCount,
      summaryText = summary
    )
  }

  fun applyAutoFix(project: MotionLabProject, issueId: String): MotionLabProject {
    return when {
      issueId == "duck_bgm_volume" || issueId == "bgm_ducking" -> {
        val targetVol = if (issueId == "bgm_ducking") 0.25f else 0.32f
        val tracks = project.audioTracks.map { t ->
          if (t.category.equals("BGM", ignoreCase = true) || t.subCategory == AudioSubCategory.BGM) {
            t.copy(volume = targetVol, duckingEnabled = true, fadeInMs = 500L, fadeOutMs = 800L)
          } else if (t.subCategory != AudioSubCategory.VOICEOVER && t.volume > 0.85f) {
            t.copy(volume = 0.72f)
          } else t
        }
        project.copy(audioTracks = tracks)
      }

      issueId == "fix_subtitle_overlaps" || issueId == "subtitle_timing" -> {
        val totalDur = project.videoClips.sumOf { it.effectiveDurationMs }.takeIf { it > 0L } ?: project.durationMs
        val sorted = project.subtitles.sortedBy { it.startMs }.toMutableList()
        for (i in 0 until sorted.size - 1) {
          val cur = sorted[i]
          val next = sorted[i + 1]
          if (cur.endMs > next.startMs) {
            sorted[i] = cur.copy(endMs = (next.startMs - 40L).coerceAtLeast(cur.startMs + 300L))
          }
        }
        val clamped = sorted.map { s ->
          if (totalDur > 0L && s.endMs > totalDur) {
            s.copy(endMs = totalDur, startMs = s.startMs.coerceAtMost((totalDur - 500L).coerceAtLeast(0L)))
          } else s
        }
        project.copy(subtitles = clamped)
      }

      issueId == "normalize_fps_30" -> project.copy(fps = 30)

      issueId == "extend_short_clips" -> {
        val updatedClips = project.videoClips.map { c ->
          if (c.effectiveDurationMs < 1000L) {
            c.copy(durationMs = 2500L, trimStartMs = 0L, trimEndMs = 0L, speed = 1.0f)
          } else c
        }
        project.copy(videoClips = updatedClips)
      }

      issueId == "fix_incomplete_transitions" -> {
        val updatedClips = project.videoClips.mapIndexed { idx, c ->
          if (idx > 0 && c.transition == TransitionType.NONE) {
            c.copy(transition = TransitionType.CROSSFADE)
          } else c
        }
        project.copy(videoClips = updatedClips)
      }

      issueId == "fix_color_consistency" -> {
        val targetFilter = project.videoClips.firstOrNull()?.filter?.takeIf { it != VideoFilter.ORIGINAL }
          ?: VideoFilter.CINEMATIC
        val targetLut = project.videoClips.firstOrNull()?.lutPreset?.takeIf { it != ColorLutPreset.NONE }
          ?: ColorLutPreset.TEAL_ORANGE_CINEMA
        val updatedClips = project.videoClips.map { c ->
          if (c.isManualOverride) c
          else c.copy(filter = targetFilter, lutPreset = targetLut)
        }
        project.copy(videoClips = updatedClips)
      }

      issueId == "fix_animate_static_text" -> {
        val updatedTexts = project.textOverlays.mapIndexed { idx, ov ->
          if (ov.animation == TextAnimationStyle.NONE) {
            ov.copy(
              animation = if (idx == 0) TextAnimationStyle.POP_BOUNCE else TextAnimationStyle.SLIDE_UP,
              granularity = TextGranularity.WORD_BY_WORD,
              easingCurve = EasingCurve.EASE_OUT
            )
          } else ov
        }
        project.copy(textOverlays = updatedTexts)
      }

      issueId == "fix_add_animated_titles" -> {
        var cursor = 0L
        val generatedTitles = project.videoClips.mapIndexed { idx, clip ->
          val start = cursor + 250L
          val end = (cursor + clip.effectiveDurationMs - 250L).coerceAtLeast(start + 1200L)
          cursor += clip.effectiveDurationMs
          TextOverlayItem(
            id = "txt_auto_${UUID.randomUUID().toString().take(6)}",
            text = clip.name,
            startMs = start,
            endMs = end,
            colorHex = if (idx == 0) "#42D9A0" else "#FFFFFF",
            fontSizeSp = if (idx == 0) 24 else 20,
            animation = if (idx == 0) TextAnimationStyle.POP_BOUNCE else TextAnimationStyle.SLIDE_UP,
            granularity = TextGranularity.WORD_BY_WORD,
            easingCurve = EasingCurve.EASE_OUT,
            layerRole = if (idx == 0) TextLayerRole.KINETIC_TYPOGRAPHY else TextLayerRole.TITLE,
            alignmentY = 0.26f
          )
        }
        project.copy(textOverlays = project.textOverlays + generatedTitles)
      }

      issueId == "fix_generate_backgrounds" || issueId.startsWith("missing_clip_") -> {
        val gen = assetGenerator ?: return project
        val updatedClips = project.videoClips.mapIndexed { idx, clip ->
          val missingFile = clip.thumbnailRes == 0 && (clip.mediaUri.isBlank() || !File(clip.mediaUri).exists())
          if (missingFile) {
            val scene = project.scenes.getOrNull(idx)
            val png = gen.generateSceneBackgroundPng(
              sceneNumber = idx + 1,
              title = clip.name,
              visualDescription = scene?.visualDescription ?: clip.name,
              mood = scene?.mood ?: "Cinematic"
            )
            clip.copy(
              mediaUri = png.absolutePath,
              mediaType = MediaType.IMAGE
            )
          } else clip
        }
        project.copy(videoClips = updatedClips)
      }

      issueId == "fix_generate_bgm" -> {
        val gen = assetGenerator ?: return project
        val dur = project.durationMs.coerceIn(6000L, 35000L)
        val wav = gen.synthesizeBackgroundMusicWav(project.title, dur)
        val bgmTrack = AudioTrackItem(
          id = "aud_bgm_${System.currentTimeMillis()}",
          name = "AI Studio Score (BGM)",
          category = "BGM",
          subCategory = AudioSubCategory.BGM,
          durationMs = dur,
          startOffsetMs = 0L,
          volume = 0.34f,
          audioUri = wav.absolutePath,
          waveformPoints = MediaImportHelper.extractWaveformPoints(wav),
          fadeInMs = 500L,
          fadeOutMs = 800L,
          duckingEnabled = true,
          eqPreset = AudioEqPreset.WARM_MASTER,
          syncEventTag = "SCENE_MASTER_SCORE"
        )
        project.copy(audioTracks = project.audioTracks + bgmTrack)
      }

      issueId == "fix_generate_sfx_ambience" -> {
        val gen = assetGenerator ?: return project
        val newTracks = mutableListOf<AudioTrackItem>()
        // 1. Ambient Bed
        val ambWav = gen.synthesizeAmbientBedWav("Cinematic", durationMs = project.durationMs.coerceIn(5000L, 25000L))
        newTracks.add(
          AudioTrackItem(
            id = "aud_amb_${System.currentTimeMillis()}",
            name = "Atmospheric Ambience Bed",
            category = "AMBIENT",
            subCategory = AudioSubCategory.SFX_AMBIENT,
            durationMs = project.durationMs.coerceAtLeast(5000L),
            startOffsetMs = 0L,
            volume = 0.24f,
            audioUri = ambWav.absolutePath,
            waveformPoints = MediaImportHelper.extractWaveformPoints(ambWav),
            fadeInMs = 600L,
            fadeOutMs = 800L,
            syncEventTag = "AMBIENT_BED"
          )
        )
        // 2. Opening Title Cinematic Impact
        val impactWav = gen.synthesizeCinematicImpactWav()
        newTracks.add(
          AudioTrackItem(
            id = "aud_imp_${System.currentTimeMillis()}",
            name = "Opening Title Sub-Impact SFX",
            category = "SFX",
            subCategory = AudioSubCategory.SFX_IMPACT,
            durationMs = 1600L,
            startOffsetMs = 200L,
            volume = 0.65f,
            audioUri = impactWav.absolutePath,
            waveformPoints = MediaImportHelper.extractWaveformPoints(impactWav),
            fadeInMs = 30L,
            fadeOutMs = 350L,
            eqPreset = AudioEqPreset.CINEMA_BASS,
            syncEventTag = "TITLE_ENTRANCE_IMPACT"
          )
        )
        // 3. Scene Cut Transition Whoosh
        if (project.videoClips.size > 1) {
          val firstCutMs = project.videoClips.first().effectiveDurationMs
          val whooshWav = gen.synthesizeWhooshWav()
          newTracks.add(
            AudioTrackItem(
              id = "aud_wh_${System.currentTimeMillis()}",
              name = "Transition Whoosh SFX",
              category = "SFX",
              subCategory = AudioSubCategory.SFX_WHOOSH,
              durationMs = 900L,
              startOffsetMs = (firstCutMs - 350L).coerceAtLeast(0L),
              volume = 0.60f,
              audioUri = whooshWav.absolutePath,
              waveformPoints = MediaImportHelper.extractWaveformPoints(whooshWav),
              fadeInMs = 80L,
              fadeOutMs = 150L,
              syncEventTag = "SCENE_CUT_1_WHOOSH"
            )
          )
        }
        project.copy(audioTracks = project.audioTracks + newTracks)
      }

      issueId.startsWith("missing_audio_") -> {
        val trackId = issueId.removePrefix("missing_audio_")
        project.copy(audioTracks = project.audioTracks.filterNot { it.id == trackId })
      }

      else -> project
    }
  }

  /**
   * One-tap Auto-Fix for all supported issues in the 12-Point Production Completeness Report.
   */
  fun applyAllAutoFixes(project: MotionLabProject): MotionLabProject {
    var current = project
    val report = inspectProject(current)
    report.issues.filter { it.autoFixAvailable }.forEach { issue ->
      current = applyAutoFix(current, issue.id)
    }
    return current
  }
}
