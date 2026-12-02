package com.example.motionlab.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.motionlab.model.*
import com.example.motionlab.ui.theme.*
import com.example.motionlab.viewmodel.ActiveEditorTool
import com.example.motionlab.viewmodel.MotionLabViewModel

@Composable
fun BottomToolPanel(
  activeTool: ActiveEditorTool,
  project: MotionLabProject,
  selectedClip: VideoClip?,
  versions: List<ProjectVersion>,
  viewModel: MotionLabViewModel,
  onPickVisualMedia: () -> Unit,
  onPickCoverImage: () -> Unit,
  onPickOverlayImage: () -> Unit,
  onPickAudioFile: () -> Unit,
  onImportSrtFile: () -> Unit,
  onExportSrtFile: () -> Unit,
  onClose: () -> Unit
) {
  if (activeTool == ActiveEditorTool.NONE) return

  Surface(
    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
    color = MotionLabSurface,
    modifier = Modifier
      .fillMaxWidth()
      .border(1.dp, MotionLabBorder, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
  ) {
    Column(modifier = Modifier.padding(14.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text(
          text = activeTool.name.replace('_', ' '),
          color = MotionLabAccent,
          fontSize = 13.sp,
          fontWeight = FontWeight.ExtraBold,
          letterSpacing = 0.8.sp
        )
        IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
          Icon(Icons.Filled.Close, contentDescription = "Close Tool", tint = MotionLabTextSecondary)
        }
      }

      Spacer(modifier = Modifier.height(8.dp))

      when (activeTool) {
        ActiveEditorTool.TRIM -> TrimToolContent(selectedClip, viewModel, onPickVisualMedia)
        ActiveEditorTool.AUDIO -> AudioToolContent(project, viewModel, onPickAudioFile)
        ActiveEditorTool.TEXT -> TextToolContent(project, viewModel)
        ActiveEditorTool.SUBTITLES -> SubtitlesToolContent(project, viewModel, onImportSrtFile, onExportSrtFile)
        ActiveEditorTool.STICKERS -> StickersToolContent(project, viewModel)
        ActiveEditorTool.EFFECTS -> EffectsToolContent(project, viewModel)
        ActiveEditorTool.TRANSITIONS -> TransitionsToolContent(selectedClip, viewModel)
        ActiveEditorTool.FILTERS -> FiltersToolContent(selectedClip, viewModel)
        ActiveEditorTool.OVERLAY -> OverlayToolContent(project, viewModel, onPickOverlayImage)
        ActiveEditorTool.ANIMATION -> AnimationToolContent(selectedClip, viewModel)
        ActiveEditorTool.KEYFRAMES -> KeyframesToolContent(project, selectedClip, viewModel)
        ActiveEditorTool.SPEED -> SpeedToolContent(selectedClip, viewModel)
        ActiveEditorTool.CROP -> CropToolContent(project, selectedClip, viewModel)
        ActiveEditorTool.MASK -> MaskToolContent(project, viewModel)
        ActiveEditorTool.ADJUST -> AdjustToolContent(selectedClip, viewModel)
        ActiveEditorTool.COVER -> CoverToolContent(viewModel, onPickCoverImage)
        ActiveEditorTool.VERSIONS -> VersionsToolContent(versions, viewModel)
        ActiveEditorTool.NONE -> {}
      }
    }
  }
}

@Composable
private fun TrimToolContent(
  clip: VideoClip?,
  viewModel: MotionLabViewModel,
  onPickVisualMedia: () -> Unit
) {
  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      ToolActionButton("Split", Icons.Filled.ContentCut) { viewModel.splitClipAtPlayhead() }
      ToolActionButton("Import Clip", Icons.Filled.AddPhotoAlternate) { onPickVisualMedia() }
      ToolActionButton("Move Left", Icons.AutoMirrored.Filled.ArrowBack) { viewModel.reorderSelectedClip(true) }
      ToolActionButton("Move Right", Icons.AutoMirrored.Filled.ArrowForward) { viewModel.reorderSelectedClip(false) }
      ToolActionButton("Duplicate", Icons.Filled.ContentCopy) { viewModel.duplicateSelectedClip() }
      ToolActionButton("Delete", Icons.Filled.Delete, tint = MotionLabError) { viewModel.deleteSelectedClip() }
    }

    if (clip != null) {
      var trimStart by remember(clip.id, clip.trimStartMs) { mutableFloatStateOf(clip.trimStartMs.toFloat()) }
      var trimEnd by remember(clip.id, clip.trimEndMs) { mutableFloatStateOf(clip.trimEndMs.toFloat()) }
      val maxTrim = (clip.durationMs - 600L).coerceAtLeast(100L).toFloat()

      Text("Trim Start: ${(trimStart / 1000f).let { String.format("%.1fs", it) }}", color = MotionLabTextSecondary, fontSize = 11.sp)
      Slider(
        value = trimStart.coerceIn(0f, maxTrim),
        onValueChange = { trimStart = it },
        onValueChangeFinished = { viewModel.trimSelectedClip(trimStart.toLong(), trimEnd.toLong()) },
        valueRange = 0f..maxTrim,
        colors = SliderDefaults.colors(thumbColor = MotionLabAccent, activeTrackColor = MotionLabPrimary)
      )
      Text("Trim End: ${(trimEnd / 1000f).let { String.format("%.1fs", it) }}", color = MotionLabTextSecondary, fontSize = 11.sp)
      Slider(
        value = trimEnd.coerceIn(0f, maxTrim),
        onValueChange = { trimEnd = it },
        onValueChangeFinished = { viewModel.trimSelectedClip(trimStart.toLong(), trimEnd.toLong()) },
        valueRange = 0f..maxTrim,
        colors = SliderDefaults.colors(thumbColor = MotionLabAccent, activeTrackColor = MotionLabPrimary)
      )
    }
  }
}

@Composable
private fun AudioToolContent(
  project: MotionLabProject,
  viewModel: MotionLabViewModel,
  onPickAudioFile: () -> Unit
) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Button(
        onClick = onPickAudioFile,
        colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
      ) {
        Icon(Icons.Filled.AudioFile, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("Import MP3 / WAV / M4A", fontSize = 12.sp)
      }
      OutlinedButton(onClick = { viewModel.navigateTo(com.example.motionlab.viewmodel.ScreenDestination.AUDIO_SRT_STUDIO) }) {
        Text("Voiceover Studio", color = MotionLabAccent, fontSize = 12.sp)
      }
    }

    if (project.audioTracks.isEmpty()) {
      Text("No audio tracks attached yet. Import audio or synthesize a TTS voiceover.", color = MotionLabTextMuted, fontSize = 12.sp)
    } else {
      project.audioTracks.forEach { aud ->
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MotionLabElevated)
            .padding(horizontal = 10.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text("${aud.name} (${aud.category})", color = MotionLabTextMain, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Slider(
              value = aud.volume,
              onValueChange = { viewModel.updateAudioVolume(aud.id, it) },
              valueRange = 0f..1f,
              modifier = Modifier.height(24.dp),
              colors = SliderDefaults.colors(thumbColor = MotionLabAccent, activeTrackColor = MotionLabPrimary)
            )
          }
          IconButton(onClick = { viewModel.toggleAudioMute(aud.id) }) {
            Icon(
              if (aud.isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
              contentDescription = "Mute Track",
              tint = if (aud.isMuted) MotionLabError else MotionLabAccent
            )
          }
          IconButton(onClick = { viewModel.deleteAudioTrack(aud.id) }) {
            Icon(Icons.Filled.Delete, contentDescription = "Delete Track", tint = MotionLabTextMuted)
          }
        }
      }
    }
  }
}

@Composable
private fun TextToolContent(project: MotionLabProject, viewModel: MotionLabViewModel) {
  var textInput by remember { mutableStateOf("") }
  var selectedAnim by remember { mutableStateOf(TextAnimationStyle.POP_BOUNCE) }
  var selectedColor by remember { mutableStateOf("#FFFFFF") }
  val colors = listOf("#FFFFFF", "#42D9A0", "#F59E0B", "#FF5252", "#00E5FF")

  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      OutlinedTextField(
        value = textInput,
        onValueChange = { textInput = it },
        placeholder = { Text("Enter title or caption...", fontSize = 12.sp) },
        singleLine = true,
        modifier = Modifier.weight(1f)
      )
      Button(
        onClick = {
          if (textInput.isNotBlank()) {
            viewModel.addTextOverlay(textInput, selectedColor, selectedAnim)
            textInput = ""
          }
        },
        colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
      ) {
        Text("Add")
      }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
      TextAnimationStyle.entries.forEach { st ->
        FilterChip(
          selected = selectedAnim == st,
          onClick = { selectedAnim = st },
          label = { Text(st.displayName, fontSize = 11.sp) }
        )
      }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
      Text("Color:", color = MotionLabTextSecondary, fontSize = 11.sp)
      colors.forEach { hex ->
        Box(
          modifier = Modifier
            .size(24.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color(android.graphics.Color.parseColor(hex)))
            .border(if (selectedColor == hex) 2.dp else 1.dp, MotionLabAccent, RoundedCornerShape(6.dp))
            .clickable { selectedColor = hex }
        )
      }
    }

    if (project.textOverlays.isNotEmpty()) {
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        project.textOverlays.forEach { ov ->
          InputChip(
            selected = false,
            onClick = { viewModel.deleteTextOverlay(ov.id) },
            label = { Text("${ov.text.take(16)} ×", fontSize = 11.sp) }
          )
        }
      }
    }
  }
}

@Composable
private fun SubtitlesToolContent(
  project: MotionLabProject,
  viewModel: MotionLabViewModel,
  onImportSrtFile: () -> Unit,
  onExportSrtFile: () -> Unit
) {
  var newSubText by remember { mutableStateOf("") }
  val playhead by viewModel.currentPlayheadMs.collectAsState()

  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Button(onClick = onImportSrtFile, colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)) {
        Text("Import .SRT", fontSize = 12.sp)
      }
      OutlinedButton(onClick = onExportSrtFile) {
        Text("Export .SRT", color = MotionLabAccent, fontSize = 12.sp)
      }
      OutlinedButton(onClick = { viewModel.navigateTo(com.example.motionlab.viewmodel.ScreenDestination.AUDIO_SRT_STUDIO) }) {
        Text("Auto STT", color = MotionLabAccent, fontSize = 12.sp)
      }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
      OutlinedTextField(
        value = newSubText,
        onValueChange = { newSubText = it },
        placeholder = { Text("Add subtitle at ${formatTimecode(playhead)}...", fontSize = 12.sp) },
        singleLine = true,
        modifier = Modifier.weight(1f)
      )
      Button(
        onClick = {
          if (newSubText.isNotBlank()) {
            viewModel.addSubtitle(newSubText, playhead, playhead + 3000L)
            newSubText = ""
          }
        },
        colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
      ) {
        Text("Add")
      }
    }

    Text("${project.subtitles.size} subtitle line(s) active on timeline.", color = MotionLabTextMuted, fontSize = 11.sp)
  }
}

@Composable
private fun StickersToolContent(project: MotionLabProject, viewModel: MotionLabViewModel) {
  val palette = listOf(
    "Spark" to "✨", "Fire" to "🔥", "Action" to "🎬", "Star" to "⭐",
    "Rocket" to "🚀", "Idea" to "💡", "Subscribe" to "🔔", "Heart" to "💚"
  )
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
      palette.forEach { (label, emoji) ->
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MotionLabElevated,
          modifier = Modifier.clickable { viewModel.addSticker(label, emoji) }
        ) {
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
          ) {
            Text(emoji, fontSize = 22.sp)
            Text(label, color = MotionLabTextSecondary, fontSize = 10.sp)
          }
        }
      }
    }
    if (project.stickers.isNotEmpty()) {
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        project.stickers.forEach { st ->
          InputChip(
            selected = false,
            onClick = { viewModel.deleteSticker(st.id) },
            label = { Text("${st.emoji} ${st.label} ×", fontSize = 11.sp) }
          )
        }
      }
    }
  }
}

@Composable
private fun EffectsToolContent(project: MotionLabProject, viewModel: MotionLabViewModel) {
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
    VideoEffect.entries.forEach { ef ->
      FilterChip(
        selected = project.activeEffect == ef,
        onClick = { viewModel.setVideoEffect(ef) },
        label = { Text(ef.displayName, fontSize = 12.sp) }
      )
    }
  }
}

@Composable
private fun TransitionsToolContent(clip: VideoClip?, viewModel: MotionLabViewModel) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
      TransitionType.entries.forEach { tr ->
        FilterChip(
          selected = clip?.transition == tr,
          onClick = { viewModel.updateTransition(tr, applyAll = false) },
          label = { Text(tr.displayName, fontSize = 12.sp) }
        )
      }
    }
    OutlinedButton(onClick = { viewModel.updateTransition(clip?.transition ?: TransitionType.CROSSFADE, applyAll = true) }) {
      Text("Apply Selected Transition to All Clips", color = MotionLabAccent, fontSize = 11.sp)
    }
  }
}

@Composable
private fun FiltersToolContent(clip: VideoClip?, viewModel: MotionLabViewModel) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
      VideoFilter.entries.forEach { f ->
        FilterChip(
          selected = clip?.filter == f,
          onClick = { viewModel.applyFilter(f, applyAll = false) },
          label = { Text(f.displayName, fontSize = 12.sp) }
        )
      }
    }
    OutlinedButton(onClick = { viewModel.applyFilter(clip?.filter ?: VideoFilter.CINEMATIC, applyAll = true) }) {
      Text("Apply Filter to All Clips", color = MotionLabAccent, fontSize = 11.sp)
    }
  }
}

@Composable
private fun OverlayToolContent(
  project: MotionLabProject,
  viewModel: MotionLabViewModel,
  onPickOverlayImage: () -> Unit
) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Button(onClick = onPickOverlayImage, colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)) {
        Text("Pick PIP / Overlay Image", fontSize = 12.sp)
      }
      if (project.overlayUri.isNotBlank()) {
        OutlinedButton(onClick = { viewModel.clearOverlayLayer() }) {
          Text("Remove Overlay", color = MotionLabError, fontSize = 12.sp)
        }
      }
    }
    if (project.overlayUri.isNotBlank()) {
      Text("Overlay Opacity: ${(project.overlayOpacity * 100).toInt()}%", color = MotionLabTextSecondary, fontSize = 11.sp)
      Slider(
        value = project.overlayOpacity,
        onValueChange = { viewModel.setOverlayOpacity(it) },
        valueRange = 0.1f..1.0f,
        colors = SliderDefaults.colors(thumbColor = MotionLabAccent, activeTrackColor = MotionLabPrimary)
      )
    }
  }
}

@Composable
private fun AnimationToolContent(clip: VideoClip?, viewModel: MotionLabViewModel) {
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
    ClipAnimationStyle.entries.forEach { anim ->
      FilterChip(
        selected = clip?.animation == anim,
        onClick = { viewModel.updateClipAnimation(anim) },
        label = { Text(anim.displayName, fontSize = 12.sp) }
      )
    }
  }
}

@Composable
private fun KeyframesToolContent(project: MotionLabProject, clip: VideoClip?, viewModel: MotionLabViewModel) {
  var scale by remember { mutableFloatStateOf(clip?.scale ?: 1.0f) }
  var opacity by remember { mutableFloatStateOf(1.0f) }

  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text("Keyframe Scale: ${String.format("%.2fx", scale)} • Opacity: ${(opacity * 100).toInt()}%", color = MotionLabTextSecondary, fontSize = 11.sp)
    Slider(value = scale, onValueChange = { scale = it }, valueRange = 0.6f..2.0f)
    Slider(value = opacity, onValueChange = { opacity = it }, valueRange = 0.2f..1.0f)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Button(
        onClick = { viewModel.addKeyframeAtPlayhead(scale, 0f, 0f, opacity) },
        colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
      ) {
        Icon(Icons.Filled.Diamond, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("Add Keyframe at Playhead", fontSize = 12.sp)
      }
    }
    if (project.keyframes.isNotEmpty()) {
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        project.keyframes.forEach { kf ->
          InputChip(
            selected = false,
            onClick = { viewModel.deleteKeyframe(kf.id) },
            label = { Text("◆ ${kf.timeMs / 1000.0}s (${String.format("%.1fx", kf.scale)}) ×", fontSize = 11.sp) }
          )
        }
      }
    }
  }
}

@Composable
private fun SpeedToolContent(clip: VideoClip?, viewModel: MotionLabViewModel) {
  val presets = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
    presets.forEach { sp ->
      FilterChip(
        selected = clip?.speed == sp,
        onClick = { viewModel.updateClipSpeed(sp) },
        label = { Text("${sp}x", fontSize = 12.sp) }
      )
    }
  }
}

@Composable
private fun CropToolContent(project: MotionLabProject, clip: VideoClip?, viewModel: MotionLabViewModel) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      AspectRatio.entries.forEach { ar ->
        FilterChip(
          selected = project.aspectRatio == ar,
          onClick = { viewModel.setAspectRatio(ar) },
          label = { Text("Canvas ${ar.label}", fontSize = 12.sp) }
        )
      }
    }
    if (clip != null) {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { viewModel.updateClipTransform(clip.cropAspect, clip.scale, (clip.rotationDeg + 90f) % 360f) }) {
          Icon(Icons.Filled.RotateRight, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text("Rotate 90°", color = MotionLabAccent, fontSize = 12.sp)
        }
        OutlinedButton(onClick = { viewModel.updateClipTransform("FREE", 1.0f, 0f) }) {
          Text("Reset", color = MotionLabTextSecondary, fontSize = 12.sp)
        }
      }
      Text("Zoom / Scale: ${String.format("%.2fx", clip.scale)}", color = MotionLabTextSecondary, fontSize = 11.sp)
      Slider(
        value = clip.scale,
        onValueChange = { viewModel.updateClipTransform(clip.cropAspect, it, clip.rotationDeg) },
        valueRange = 0.6f..2.2f
      )
    }
  }
}

@Composable
private fun MaskToolContent(project: MotionLabProject, viewModel: MotionLabViewModel) {
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
    MaskShape.entries.forEach { m ->
      FilterChip(
        selected = project.activeMask == m,
        onClick = { viewModel.setMaskShape(m) },
        label = { Text(m.displayName, fontSize = 12.sp) }
      )
    }
  }
}

@Composable
private fun AdjustToolContent(clip: VideoClip?, viewModel: MotionLabViewModel) {
  if (clip == null) {
    Text("Select a clip on the timeline to adjust color grading.", color = MotionLabTextMuted, fontSize = 12.sp)
    return
  }
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text("Brightness: ${(clip.brightness * 100).toInt()}%", color = MotionLabTextSecondary, fontSize = 11.sp)
    Slider(
      value = clip.brightness,
      onValueChange = { viewModel.updateAdjustments(it, clip.contrast, clip.saturation) },
      valueRange = 0.5f..1.6f
    )
    Text("Contrast: ${(clip.contrast * 100).toInt()}%", color = MotionLabTextSecondary, fontSize = 11.sp)
    Slider(
      value = clip.contrast,
      onValueChange = { viewModel.updateAdjustments(clip.brightness, it, clip.saturation) },
      valueRange = 0.5f..1.6f
    )
    Text("Saturation: ${(clip.saturation * 100).toInt()}%", color = MotionLabTextSecondary, fontSize = 11.sp)
    Slider(
      value = clip.saturation,
      onValueChange = { viewModel.updateAdjustments(clip.brightness, clip.contrast, it) },
      valueRange = 0f..1.8f
    )
  }
}

@Composable
private fun CoverToolContent(viewModel: MotionLabViewModel, onPickCoverImage: () -> Unit) {
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Button(onClick = onPickCoverImage, colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)) {
      Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
      Spacer(modifier = Modifier.width(6.dp))
      Text("Choose Cover From Gallery", fontSize = 12.sp)
    }
  }
}

@Composable
private fun VersionsToolContent(versions: List<ProjectVersion>, viewModel: MotionLabViewModel) {
  var note by remember { mutableStateOf("") }
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
      OutlinedTextField(
        value = note,
        onValueChange = { note = it },
        placeholder = { Text("Snapshot note (e.g. Before color grade)...", fontSize = 12.sp) },
        singleLine = true,
        modifier = Modifier.weight(1f)
      )
      Button(
        onClick = {
          viewModel.saveVersionSnapshot(note.ifBlank { "Manual Checkpoint" })
          note = ""
        },
        colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
      ) {
        Text("Save v+")
      }
    }
    if (versions.isEmpty()) {
      Text("No saved cloud snapshots yet. Save a version checkpoint above.", color = MotionLabTextMuted, fontSize = 11.sp)
    } else {
      versions.take(5).forEach { ver ->
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MotionLabElevated)
            .padding(horizontal = 10.dp, vertical = 8.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text("v${ver.versionNumber} • ${ver.description}", color = MotionLabTextMain, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text("${ver.clipCount} clips • ${ver.durationMs / 1000}s", color = MotionLabTextMuted, fontSize = 10.sp)
          }
          TextButton(onClick = { viewModel.restoreProjectVersion(ver) }) {
            Text("Restore", color = MotionLabAccent, fontSize = 12.sp)
          }
        }
      }
    }
  }
}

@Composable
private fun ToolActionButton(
  label: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  tint: Color = MotionLabTextMain,
  onClick: () -> Unit
) {
  Surface(
    shape = RoundedCornerShape(10.dp),
    color = MotionLabElevated,
    modifier = Modifier.clickable { onClick() }
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
      Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(18.dp))
      Spacer(modifier = Modifier.height(2.dp))
      Text(label, color = tint, fontSize = 10.sp)
    }
  }
}
