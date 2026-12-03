package com.example.motionlab.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.motionlab.model.CanvasElementType
import com.example.motionlab.ui.components.*
import com.example.motionlab.ui.theme.*
import com.example.motionlab.viewmodel.ActiveEditorTool
import com.example.motionlab.viewmodel.MotionLabViewModel
import com.example.motionlab.viewmodel.ScreenDestination

private data class EditorToolbarItem(
  val tool: ActiveEditorTool,
  val label: String,
  val icon: ImageVector
)

@Composable
fun EditorScreen(
  viewModel: MotionLabViewModel
) {
  val project by viewModel.activeProject.collectAsState()
  val selectedClipId by viewModel.selectedClipId.collectAsState()
  val playheadMs by viewModel.currentPlayheadMs.collectAsState()
  val isPlaying by viewModel.isPlaying.collectAsState()
  val canUndo by viewModel.canUndo.collectAsState()
  val canRedo by viewModel.canRedo.collectAsState()
  val isSaving by viewModel.isSavingProject.collectAsState()
  val activeTool by viewModel.activeTool.collectAsState()
  val isFullscreen by viewModel.isFullscreenPreview.collectAsState()
  val versions by viewModel.projectVersions.collectAsState()
  val showAiAssistant by viewModel.showAiAssistant.collectAsState()
  val aiHistory by viewModel.aiAssistantHistory.collectAsState()
  val isAiBusy by viewModel.isAiAssistantBusy.collectAsState()
  val qualityReport by viewModel.qualityReport.collectAsState()
  val showExportDialog by viewModel.showExportDialog.collectAsState()
  val exportJobState by viewModel.exportJobState.collectAsState()
  val licenseState by viewModel.licenseState.collectAsState()
  val editorMode by viewModel.editorMode.collectAsState()
  val selectedElementType by viewModel.selectedCanvasElementType.collectAsState()
  val selectedElementId by viewModel.selectedCanvasElementId.collectAsState()

  val selectedClip = remember(project.videoClips, selectedClipId) {
    project.videoClips.firstOrNull { it.id == selectedClipId } ?: project.videoClips.firstOrNull()
  }

  BackHandler {
    if (isFullscreen) {
      viewModel.toggleFullscreenPreview()
    } else if (editorMode == "CODE") {
      viewModel.setEditorMode("VISUAL")
    } else if (activeTool != ActiveEditorTool.NONE) {
      viewModel.setActiveTool(ActiveEditorTool.NONE)
    } else {
      viewModel.navigateTo(ScreenDestination.HOME)
    }
  }

  // Zero-permission Android Photo Picker & SAF Launchers
  val pickClipLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia()
  ) { uri: Uri? ->
    if (uri != null) viewModel.importVisualMedia(uri, asCover = false, asOverlay = false)
  }

  val pickCoverLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia()
  ) { uri: Uri? ->
    if (uri != null) viewModel.importVisualMedia(uri, asCover = true, asOverlay = false)
  }

  val pickOverlayLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia()
  ) { uri: Uri? ->
    if (uri != null) viewModel.importVisualMedia(uri, asCover = false, asOverlay = true)
  }

  val pickAudioLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument()
  ) { uri: Uri? ->
    if (uri != null) viewModel.importAudioFromUri(uri, category = "BGM", attachToTimeline = true)
  }

  val importSrtLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument()
  ) { uri: Uri? ->
    if (uri != null) viewModel.importSrtFromUri(uri)
  }

  val exportSrtLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/x-subrip")
  ) { uri: Uri? ->
    if (uri != null) viewModel.exportSrtToUri(uri)
  }

  val exportPackageLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/json")
  ) { uri: Uri? ->
    if (uri != null) viewModel.exportProjectPackageToUri(uri)
  }

  val toolbarItems = remember {
    listOf(
      EditorToolbarItem(ActiveEditorTool.TRIM, "Trim", Icons.Filled.ContentCut),
      EditorToolbarItem(ActiveEditorTool.AUDIO, "Audio", Icons.Filled.MusicNote),
      EditorToolbarItem(ActiveEditorTool.TEXT, "Text", Icons.Filled.Title),
      EditorToolbarItem(ActiveEditorTool.SUBTITLES, "Subtitle", Icons.Filled.ClosedCaption),
      EditorToolbarItem(ActiveEditorTool.STICKERS, "Layers", Icons.Filled.EmojiEmotions),
      EditorToolbarItem(ActiveEditorTool.EFFECTS, "Effects", Icons.Filled.AutoAwesome),
      EditorToolbarItem(ActiveEditorTool.TRANSITIONS, "Transit", Icons.Filled.CompareArrows),
      EditorToolbarItem(ActiveEditorTool.FILTERS, "Filters", Icons.Filled.FilterVintage),
      EditorToolbarItem(ActiveEditorTool.OVERLAY, "Overlay", Icons.Filled.Layers),
      EditorToolbarItem(ActiveEditorTool.ANIMATION, "Motion", Icons.Filled.Animation),
      EditorToolbarItem(ActiveEditorTool.KEYFRAMES, "Keyfrm", Icons.Filled.Diamond),
      EditorToolbarItem(ActiveEditorTool.SPEED, "Speed", Icons.Filled.Speed),
      EditorToolbarItem(ActiveEditorTool.CROP, "Crop", Icons.Filled.Crop),
      EditorToolbarItem(ActiveEditorTool.MASK, "Mask", Icons.Filled.Vignette),
      EditorToolbarItem(ActiveEditorTool.ADJUST, "Grade", Icons.Filled.Tune),
      EditorToolbarItem(ActiveEditorTool.VERSIONS, "History", Icons.Filled.History)
    )
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(MotionLabBackground)
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      // 1. Editor Top Bar with Visual / Code Mode Switcher
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
          IconButton(onClick = { viewModel.navigateTo(ScreenDestination.HOME) }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MotionLabTextMain)
          }
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = project.title,
              color = MotionLabTextMain,
              fontWeight = FontWeight.Bold,
              fontSize = 13.sp,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
            Text(
              text = if (isSaving) "Saving..." else "Synced • v${project.versionCount}",
              color = if (isSaving) MotionLabWarning else MotionLabAccent,
              fontSize = 10.sp
            )
          }
        }

        // Synchronized Visual / Code Mode Switcher Pill
        Row(
          modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MotionLabSurface)
            .border(1.dp, MotionLabBorder, RoundedCornerShape(12.dp))
            .padding(2.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (editorMode == "VISUAL") MotionLabPrimary else Color.Transparent,
            modifier = Modifier
              .clickable { viewModel.setEditorMode("VISUAL") }
              .testTag("editor_mode_visual_tab")
          ) {
            Text(
              text = "Visual",
              color = if (editorMode == "VISUAL") Color.White else MotionLabTextSecondary,
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
            )
          }
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (editorMode == "CODE") MotionLabPrimary else Color.Transparent,
            modifier = Modifier
              .clickable { viewModel.setEditorMode("CODE") }
              .testTag("editor_mode_code_tab")
          ) {
            Text(
              text = "Code",
              color = if (editorMode == "CODE") Color.White else MotionLabTextSecondary,
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
            )
          }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
          IconButton(
            onClick = { viewModel.runQualityInspection() },
            modifier = Modifier.testTag("editor_quality_check_button")
          ) {
            Icon(Icons.Filled.VerifiedUser, contentDescription = "12-Point Completeness Check", tint = MotionLabAccent)
          }
          IconButton(
            onClick = { viewModel.toggleAiAssistant() },
            modifier = Modifier.testTag("editor_ai_assistant_button")
          ) {
            Icon(Icons.Filled.AutoAwesome, contentDescription = "AI Assistant", tint = MotionLabGold)
          }
          Button(
            onClick = { viewModel.openExportDialog() },
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary),
            modifier = Modifier.testTag("editor_export_button")
          ) {
            Text("Export", fontSize = 11.sp, fontWeight = FontWeight.Bold)
          }
        }
      }

      // 2. Live Video Preview Canvas (Shared across Visual & Code Modes!)
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .then(
            when {
              isFullscreen -> Modifier.weight(1f)
              editorMode == "CODE" -> Modifier.height(175.dp).padding(horizontal = 12.dp)
              else -> Modifier.padding(horizontal = 12.dp)
            }
          )
      ) {
        VideoPreviewBox(
          project = project,
          playheadMs = playheadMs,
          isPlaying = isPlaying,
          isFullscreen = isFullscreen,
          selectedElementType = selectedElementType,
          selectedElementId = selectedElementId,
          onSelectElement = { type, id -> viewModel.selectCanvasElement(type, id) },
          onDragElement = { type, id, nx, ny -> viewModel.dragCanvasElement(type, id, nx, ny) },
          onTogglePlay = { viewModel.togglePlayback() },
          onToggleFullscreen = { viewModel.toggleFullscreenPreview() },
          onResolutionClick = { viewModel.openExportDialog() }
        )
      }

      if (!isFullscreen) {
        if (editorMode == "CODE") {
          // Synchronized Modular Code Editor Mode
          SynchronizedModularCodePanel(
            project = project,
            viewModel = viewModel,
            modifier = Modifier.weight(1f)
          )
        } else {
          // 3. Direct Selected Layer Transform Inspector Bar
          ActiveElementTransformBar(
            project = project,
            selectedType = selectedElementType,
            selectedId = selectedElementId ?: selectedClip?.id,
            viewModel = viewModel
          )

          // 4. Transport Bar (Undo / Redo / Play / Keyframe / Ratio / Fullscreen)
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Row {
              IconButton(
                onClick = { viewModel.undo() },
                enabled = canUndo,
                modifier = Modifier.testTag("editor_undo_button")
              ) {
                Icon(
                  Icons.AutoMirrored.Filled.Undo,
                  contentDescription = "Undo",
                  tint = if (canUndo) MotionLabTextMain else MotionLabTextMuted
                )
              }
              IconButton(
                onClick = { viewModel.redo() },
                enabled = canRedo,
                modifier = Modifier.testTag("editor_redo_button")
              ) {
                Icon(
                  Icons.AutoMirrored.Filled.Redo,
                  contentDescription = "Redo",
                  tint = if (canRedo) MotionLabTextMain else MotionLabTextMuted
                )
              }
            }

            IconButton(
              onClick = { viewModel.togglePlayback() },
              modifier = Modifier.testTag("editor_play_pause_button")
            ) {
              Icon(
                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = "Play or Pause",
                tint = Color.White,
                modifier = Modifier.size(30.dp)
              )
            }

            Row {
              IconButton(onClick = { viewModel.setActiveTool(ActiveEditorTool.KEYFRAMES) }) {
                Icon(Icons.Filled.Diamond, contentDescription = "Keyframes", tint = MotionLabTextMain, modifier = Modifier.size(20.dp))
              }
              IconButton(onClick = { viewModel.setActiveTool(ActiveEditorTool.CROP) }) {
                Icon(Icons.Filled.AspectRatio, contentDescription = "Aspect Ratio", tint = MotionLabTextMain, modifier = Modifier.size(20.dp))
              }
              IconButton(onClick = { viewModel.toggleFullscreenPreview() }) {
                Icon(Icons.Filled.Fullscreen, contentDescription = "Fullscreen", tint = MotionLabTextMain, modifier = Modifier.size(22.dp))
              }
            }
          }

          // 5. Multi-Track Timeline
          Box(modifier = Modifier.weight(1f)) {
            TimelineView(
              project = project,
              selectedClipId = selectedClip?.id,
              playheadMs = playheadMs,
              onSelectClip = {
                viewModel.selectClip(it)
                viewModel.selectCanvasElement(CanvasElementType.VIDEO_CLIP, it)
              },
              onSeekTo = { viewModel.seekTo(it) },
              onToggleMuteAll = { viewModel.toggleMuteAll() },
              onEditCoverClick = { viewModel.setActiveTool(ActiveEditorTool.COVER) },
              onAddClipClick = {
                pickClipLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
              },
              onAudioTrackClick = { viewModel.setActiveTool(ActiveEditorTool.AUDIO) },
              onTextTrackClick = { viewModel.setActiveTool(ActiveEditorTool.TEXT) },
              onSubtitleTrackClick = { viewModel.setActiveTool(ActiveEditorTool.SUBTITLES) }
            )
          }

          // 6. Active Tool Panel (when selected)
          BottomToolPanel(
            activeTool = activeTool,
            project = project,
            selectedClip = selectedClip,
            versions = versions,
            viewModel = viewModel,
            onPickVisualMedia = {
              pickClipLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            },
            onPickCoverImage = {
              pickCoverLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onPickOverlayImage = {
              pickOverlayLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onPickAudioFile = {
              pickAudioLauncher.launch(arrayOf("audio/*"))
            },
            onImportSrtFile = {
              importSrtLauncher.launch(arrayOf("text/*", "application/x-subrip", "*/*"))
            },
            onExportSrtFile = {
              exportSrtLauncher.launch("${project.title.replace(" ", "_")}.srt")
            },
            onClose = { viewModel.setActiveTool(ActiveEditorTool.NONE) }
          )

          // 7. Scrollable 16-Tool Bottom Editing Bar
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .background(MotionLabSurface)
              .border(0.5.dp, MotionLabBorder)
              .horizontalScroll(rememberScrollState())
              .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            toolbarItems.forEach { item ->
              val selected = activeTool == item.tool
              Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                  .width(56.dp)
                  .clip(RoundedCornerShape(10.dp))
                  .background(if (selected) MotionLabElevated else Color.Transparent)
                  .clickable { viewModel.setActiveTool(item.tool) }
                  .padding(vertical = 6.dp)
              ) {
                Icon(
                  imageVector = item.icon,
                  contentDescription = item.label,
                  tint = if (selected) MotionLabAccent else MotionLabTextMain,
                  modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                  text = item.label,
                  color = if (selected) MotionLabAccent else MotionLabTextSecondary,
                  fontSize = 10.sp,
                  maxLines = 1
                )
              }
            }
          }
        }
      }
    }

    // Gemini AI Editing Assistant Sheet Overlay
    if (showAiAssistant) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(Color.Black.copy(alpha = 0.45f)),
        contentAlignment = Alignment.BottomCenter
      ) {
        AiAssistantSheet(
          history = aiHistory,
          isBusy = isAiBusy,
          canUndo = canUndo,
          onSendPrompt = { viewModel.sendAiAssistantInstruction(it) },
          onUndo = { viewModel.undo() },
          onDismiss = { viewModel.toggleAiAssistant() }
        )
      }
    }
  }

  // 12-Point Completeness & Quality Report Modal
  qualityReport?.let { report ->
    QualityReportDialog(
      report = report,
      onAutoFixIssue = { viewModel.autoFixQualityIssue(it) },
      onAutoFixAll = { viewModel.autoFixAllQualityIssues() },
      onProceedToExport = { viewModel.openExportDialog() },
      onDismiss = { viewModel.dismissQualityReport() }
    )
  }

  // Real Hardware MP4 Export Modal
  if (showExportDialog) {
    ExportDialog(
      project = project,
      exportState = exportJobState,
      licenseState = licenseState,
      onStartExport = { res, fps, burn -> viewModel.startRealExport(res, fps, burn) },
      onCancelExport = { viewModel.cancelExport() },
      onExportProjectPackage = {
        exportPackageLauncher.launch("${project.title.replace(" ", "_")}.motionlab.json")
      },
      onDismiss = { viewModel.dismissExportDialog() }
    )
  }
}

@Composable
private fun ActiveElementTransformBar(
  project: com.example.motionlab.model.MotionLabProject,
  selectedType: CanvasElementType,
  selectedId: String?,
  viewModel: MotionLabViewModel
) {
  val targetId = selectedId ?: return
  val (label, currentScale, currentRot, currentOpacity) = when (selectedType) {
    CanvasElementType.TEXT_OVERLAY -> {
      val ov = project.textOverlays.firstOrNull { it.id == targetId } ?: return
      Quad(ov.text.take(18), ov.scale, ov.rotationDeg, ov.opacity)
    }
    CanvasElementType.STICKER_LAYER -> {
      val st = project.stickers.firstOrNull { it.id == targetId } ?: return
      Quad("${st.emoji} ${st.label}".take(18), st.scale, st.rotationDeg, st.opacity)
    }
    else -> {
      val cl = project.videoClips.firstOrNull { it.id == targetId } ?: return
      Quad(cl.name.take(18), cl.scale, cl.rotationDeg, cl.opacity)
    }
  }

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 12.dp, vertical = 2.dp)
      .clip(RoundedCornerShape(10.dp))
      .background(MotionLabSurface)
      .border(0.5.dp, MotionLabBorder, RoundedCornerShape(10.dp))
      .horizontalScroll(rememberScrollState())
      .padding(horizontal = 10.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp)
  ) {
    Text(
      text = "${selectedType.displayName}: $label",
      color = MotionLabAccent,
      fontSize = 11.sp,
      fontWeight = FontWeight.Bold
    )
    TextButton(
      onClick = { viewModel.transformCanvasElement(selectedType, targetId, scale = (currentScale - 0.1f).coerceAtLeast(0.4f)) },
      contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
      modifier = Modifier.height(26.dp)
    ) {
      Text("Scale -", color = MotionLabTextMain, fontSize = 10.sp)
    }
    Text(String.format("%.1fx", currentScale), color = MotionLabTextSecondary, fontSize = 10.sp)
    TextButton(
      onClick = { viewModel.transformCanvasElement(selectedType, targetId, scale = (currentScale + 0.1f).coerceAtMost(2.5f)) },
      contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
      modifier = Modifier.height(26.dp)
    ) {
      Text("Scale +", color = MotionLabTextMain, fontSize = 10.sp)
    }
    TextButton(
      onClick = { viewModel.transformCanvasElement(selectedType, targetId, rotationDeg = (currentRot + 15f) % 360f) },
      contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
      modifier = Modifier.height(26.dp)
    ) {
      Text("Rotate ${currentRot.toInt()}°", color = MotionLabTextMain, fontSize = 10.sp)
    }
    TextButton(
      onClick = {
        val nextOp = if (currentOpacity > 0.7f) 0.5f else if (currentOpacity > 0.4f) 0.85f else 1.0f
        viewModel.transformCanvasElement(selectedType, targetId, opacity = nextOp)
      },
      contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
      modifier = Modifier.height(26.dp)
    ) {
      Text("Opacity ${(currentOpacity * 100).toInt()}%", color = MotionLabTextMain, fontSize = 10.sp)
    }
  }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
private fun SynchronizedModularCodePanel(
  project: com.example.motionlab.model.MotionLabProject,
  viewModel: MotionLabViewModel,
  modifier: Modifier = Modifier
) {
  val files = remember(project) { viewModel.getModularCodeFiles() }
  var selectedPath by remember(files) {
    mutableStateOf(files.firstOrNull()?.path ?: "scenes/Scene_1.tsx")
  }
  val activeFile = files.firstOrNull { it.path == selectedPath } ?: files.firstOrNull()
  var codeDraft by remember(activeFile?.path, activeFile?.code) {
    mutableStateOf(activeFile?.code ?: "")
  }
  var searchQuery by remember { mutableStateOf("") }

  val searchMatchCount = remember(codeDraft, searchQuery) {
    if (searchQuery.isBlank()) 0
    else Regex(Regex.escape(searchQuery), RegexOption.IGNORE_CASE).findAll(codeDraft).count()
  }

  Column(
    modifier = modifier
      .fillMaxWidth()
      .padding(horizontal = 12.dp, vertical = 6.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp)
  ) {
    // 1. Modular File Explorer Tabs (Scenes, Typography, VisualLayers, SoundDesign, Keyframes)
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
      files.forEach { file ->
        val isSelected = file.path == activeFile?.path
        FilterChip(
          selected = isSelected,
          onClick = {
            selectedPath = file.path
            codeDraft = file.code
          },
          label = { Text(file.path, fontSize = 11.sp) }
        )
      }
    }

    // 2. Code Search & Two-Way Sync Bar
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      OutlinedTextField(
        value = searchQuery,
        onValueChange = { searchQuery = it },
        placeholder = { Text("Search symbol or property...", fontSize = 11.sp) },
        singleLine = true,
        trailingIcon = {
          if (searchQuery.isNotBlank()) {
            Text(
              "$searchMatchCount",
              color = MotionLabAccent,
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              modifier = Modifier.padding(end = 8.dp)
            )
          }
        },
        modifier = Modifier
          .weight(1f)
          .height(48.dp)
      )
      Button(
        onClick = {
          activeFile?.let { file ->
            viewModel.applyModularCodeFileEdit(file.path, codeDraft)
          }
        },
        colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.testTag("sync_modular_code_button")
      ) {
        Icon(Icons.Filled.Sync, contentDescription = null, modifier = Modifier.size(15.dp))
        Spacer(modifier = Modifier.width(4.dp))
        Text("Sync to Preview", fontSize = 11.sp, fontWeight = FontWeight.Bold)
      }
    }

    // 3. Editable Modular Code Canvas
    OutlinedTextField(
      value = codeDraft,
      onValueChange = { codeDraft = it },
      textStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        color = MotionLabTextMain
      ),
      modifier = Modifier
        .fillMaxWidth()
        .weight(1f)
        .testTag("modular_code_editor_input")
    )

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Text(
        text = "Two-Way Synced • Manual edits preserved on AI regeneration",
        color = MotionLabAccent,
        fontSize = 10.sp
      )
      TextButton(onClick = { viewModel.navigateTo(ScreenDestination.AI_CODE_BRIDGE) }) {
        Text("Open Full AI Code Bridge →", color = MotionLabGold, fontSize = 10.sp)
      }
    }
  }
}
