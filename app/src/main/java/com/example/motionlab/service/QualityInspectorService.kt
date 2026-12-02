package com.example.motionlab.service

import com.example.motionlab.model.*
import java.io.File

/**
 * Real Quality Inspector Service.
 * Verifies actual media & audio file existence on disk, timeline durations,
 * subtitle overlap/overflow bounds, audio mixing ducking, and export readiness.
 * Score is computed strictly from measurable issues (never fabricated).
 */
class QualityInspectorService {

  fun inspectProject(project: MotionLabProject): QualityInspectionReport {
    val issues = mutableListOf<QualityIssue>()

    // 1. Empty timeline check
    if (project.videoClips.isEmpty()) {
      issues.add(
        QualityIssue(
          id = "empty_timeline",
          title = "No Video or Photo Clips",
          description = "Timeline has 0 visual clips. Import a video/photo or add a scene before exporting.",
          category = QualityCategory.TIMELINE,
          severity = IssueSeverity.CRITICAL_ERROR,
          autoFixAvailable = false,
          fixActionLabel = "Import Media"
        )
      )
    }

    // 2. Verify imported clip files exist on disk
    val missingClipFiles = project.videoClips.filter {
      it.mediaUri.isNotBlank() && !File(it.mediaUri).exists()
    }
    if (missingClipFiles.isNotEmpty()) {
      issues.add(
        QualityIssue(
          id = "missing_clip_media",
          title = "${missingClipFiles.size} Imported Clip File(s) Missing",
          description = "Local media for ${missingClipFiles.joinToString { it.name }} was not found on this device. Re-import media or remove broken clips.",
          category = QualityCategory.MEDIA,
          severity = IssueSeverity.CRITICAL_ERROR,
          autoFixAvailable = true,
          fixActionLabel = "Remove Broken Clips"
        )
      )
    }

    // 3. Verify imported audio files exist on disk
    val missingAudioFiles = project.audioTracks.filter {
      it.audioUri.isNotBlank() && !File(it.audioUri).exists()
    }
    if (missingAudioFiles.isNotEmpty()) {
      issues.add(
        QualityIssue(
          id = "missing_audio_media",
          title = "${missingAudioFiles.size} Audio File(s) Missing on Device",
          description = "Audio track(s) ${missingAudioFiles.joinToString { it.name }} cannot be found locally.",
          category = QualityCategory.AUDIO,
          severity = IssueSeverity.WARNING,
          autoFixAvailable = true,
          fixActionLabel = "Remove Missing Audio"
        )
      )
    }

    // 4. BGM vs Voiceover loudness ducking check
    val hasVoiceover = project.audioTracks.any { it.category == "VOICEOVER" && !it.isMuted }
    val loudBgm = project.audioTracks.any { it.category == "BGM" && !it.isMuted && it.volume > 0.45f }
    if (hasVoiceover && loudBgm) {
      issues.add(
        QualityIssue(
          id = "bgm_ducking",
          title = "BGM Loudness Competes With Voiceover",
          description = "Background music volume exceeds 45% while a voiceover track is active. Duck BGM to 25% for clear speech.",
          category = QualityCategory.AUDIO,
          severity = IssueSeverity.WARNING,
          autoFixAvailable = true,
          fixActionLabel = "Auto-Duck BGM"
        )
      )
    }

    // 5. Subtitle overlap, inverted timing, or timeline overflow check
    val totalDurationMs = project.videoClips.sumOf { it.effectiveDurationMs }.coerceAtLeast(1000L)
    val sortedSubs = project.subtitles.sortedBy { it.startMs }
    val hasOverlap = sortedSubs.zipWithNext().any { (a, b) -> a.endMs > b.startMs }
    val hasInvalidRange = sortedSubs.any { it.endMs <= it.startMs || it.endMs > totalDurationMs + 500L }
    if (hasOverlap || hasInvalidRange) {
      issues.add(
        QualityIssue(
          id = "subtitle_timing",
          title = "Subtitle Timing Overlap or Overflow",
          description = "One or more subtitle segments overlap or extend past the ${totalDurationMs / 1000}s video duration.",
          category = QualityCategory.SUBTITLES,
          severity = IssueSeverity.WARNING,
          autoFixAvailable = true,
          fixActionLabel = "Normalize SRT Timing"
        )
      )
    }

    // 6. Hard cuts check (missing transitions across multiple clips)
    if (project.videoClips.size >= 2 && project.videoClips.drop(1).all { it.transition == TransitionType.NONE }) {
      issues.add(
        QualityIssue(
          id = "missing_transitions",
          title = "Abrupt Cuts Between Clips",
          description = "All ${project.videoClips.size} clips use hard cuts with no transitions. Add Crossfades for smoother flow.",
          category = QualityCategory.TIMELINE,
          severity = IssueSeverity.INFO,
          autoFixAvailable = true,
          fixActionLabel = "Add Crossfades"
        )
      )
    }

    // 7. Export FPS validation
    if (project.fps !in listOf(24, 30, 60)) {
      issues.add(
        QualityIssue(
          id = "invalid_fps",
          title = "Non-Standard Frame Rate (${project.fps} fps)",
          description = "Standardize frame rate to 30 fps for reliable H.264 MP4 hardware encoding.",
          category = QualityCategory.EXPORT_CONFIG,
          severity = IssueSeverity.WARNING,
          autoFixAvailable = true,
          fixActionLabel = "Set 30 FPS"
        )
      )
    }

    val criticalCount = issues.count { it.severity == IssueSeverity.CRITICAL_ERROR }
    val warningCount = issues.count { it.severity == IssueSeverity.WARNING }
    val infoCount = issues.count { it.severity == IssueSeverity.INFO }

    val score = (100 - criticalCount * 35 - warningCount * 12 - infoCount * 4).coerceIn(0, 100)
    val ready = criticalCount == 0

    val summary = when {
      !ready -> "$criticalCount critical issue(s) must be resolved before MP4 export."
      warningCount > 0 -> "Export ready with $warningCount warning(s) you can auto-fix."
      infoCount > 0 -> "Timeline verified ($score/100) with $infoCount polish suggestion(s)."
      else -> "All real media, audio, subtitle, and export checks passed (100/100)."
    }

    return QualityInspectionReport(
      timestamp = System.currentTimeMillis(),
      overallScore = score,
      isReadyForExport = ready,
      issues = issues,
      summaryText = summary
    )
  }

  fun applyAutoFix(project: MotionLabProject, issueId: String): MotionLabProject {
    return when (issueId) {
      "missing_clip_media" -> {
        val valid = project.videoClips.filter { it.mediaUri.isBlank() || File(it.mediaUri).exists() }
        project.copy(
          videoClips = valid,
          durationMs = valid.sumOf { it.effectiveDurationMs }.coerceAtLeast(1000L)
        )
      }
      "missing_audio_media" -> {
        val valid = project.audioTracks.filter { it.audioUri.isBlank() || File(it.audioUri).exists() }
        project.copy(audioTracks = valid)
      }
      "bgm_ducking" -> {
        project.copy(
          audioTracks = project.audioTracks.map {
            if (it.category == "BGM") it.copy(volume = 0.25f) else it
          }
        )
      }
      "subtitle_timing" -> {
        val totalMs = project.videoClips.sumOf { it.effectiveDurationMs }.coerceAtLeast(1000L)
        val sorted = project.subtitles.sortedBy { it.startMs }
        val fixed = mutableListOf<SubtitleItem>()
        var lastEnd = 0L
        sorted.forEachIndexed { idx, sub ->
          val start = sub.startMs.coerceAtLeast(lastEnd).coerceAtMost((totalMs - 400L).coerceAtLeast(0L))
          val desiredEnd = sub.endMs.coerceAtLeast(start + 400L)
          val clampedEnd = desiredEnd.coerceAtMost(totalMs)
          if (clampedEnd > start) {
            fixed.add(sub.copy(index = idx + 1, startMs = start, endMs = clampedEnd))
            lastEnd = clampedEnd
          }
        }
        project.copy(subtitles = fixed)
      }
      "missing_transitions" -> {
        project.copy(
          videoClips = project.videoClips.mapIndexed { idx, clip ->
            if (idx == 0) clip else clip.copy(transition = TransitionType.CROSSFADE)
          }
        )
      }
      "invalid_fps" -> project.copy(fps = 30)
      else -> project
    }
  }
}
