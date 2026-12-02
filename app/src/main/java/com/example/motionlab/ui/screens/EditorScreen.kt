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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

  val selectedClip = remember(project.videoClips, selectedClipId) {
    project.videoClips.firstOrNull { it.id == selectedClipId } ?: project.videoClips.firstOrNull()
  }

  BackHandler {
    if (isFullscreen) {
      viewModel.toggleFullscreenPreview()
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
      EditorToolbarItem(ActiveEditorTool.STICKERS, "Stickers", Icons.Filled.EmojiEmotions),
      EditorToolbarItem(ActiveEditorTool.EFFECTS, "Effects", Icons.Filled.AutoAwesome),
      EditorToolbarItem(ActiveEditorTool.TRANSITIONS, "Transit", Icons.Filled.CompareArrows),
      EditorToolbarItem(ActiveEditorTool.FILTERS, "Filters", Icons.Filled.FilterVintage),
      EditorToolbarItem(ActiveEditorTool.OVERLAY, "Overlay", Icons.Filled.Layers),
      EditorToolbarItem(ActiveEditorTool.ANIMATION, "Motion", Icons.Filled.Animation),
      EditorToolbarItem(ActiveEditorTool.KEYFRAMES, "Keyfrm", Icons.Filled.Diamond),
      EditorToolbarItem(ActiveEditorTool.SPEED, "Speed", Icons.Filled.Speed),
      EditorToolbarItem(ActiveEditorTool.CROP, "Crop", Icons.Filled.Crop),
      EditorToolbarItem(ActiveEditorTool.MASK, "Mask", Icons.Filled.Vignette),
      EditorToolbarItem(ActiveEditorTool.ADJUST, "Adjust", Icons.Filled.Tune),
      EditorToolbarItem(ActiveEditorTool.VERSIONS, "History", Icons.Filled.History)
    )
  }

  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(MotionLabBackground)
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      // 1. Editor Top Bar
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 10.dp, vertical = 8.dp),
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
              fontSize = 14.sp,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
            Text(
              text = if (isSaving) "Saving to Firestore..." else "Cloud Synced • v${project.versionCount}",
              color = if (isSaving) MotionLabWarning else MotionLabAccent,
              fontSize = 10.sp
            )
          }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          IconButton(
            onClick = { viewModel.runQualityInspection() },
            modifier = Modifier.testTag("editor_quality_check_button")
          ) {
            Icon(Icons.Filled.VerifiedUser, contentDescription = "Quality Inspector", tint = MotionLabAccent)
          }
          IconButton(
            onClick = { viewModel.toggleAiAssistant() },
            modifier = Modifier.testTag("editor_ai_assistant_button")
          ) {
            Icon(Icons.Filled.AutoAwesome, contentDescription = "Gemini AI Assistant", tint = MotionLabGold)
          }
          Button(
            onClick = { viewModel.openExportDialog() },
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary),
            modifier = Modifier.testTag("editor_export_button")
          ) {
            Text("Export", fontSize = 12.sp, fontWeight = FontWeight.Bold)
          }
        }
      }

      // 2. Live Video Preview Canvas
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .then(if (isFullscreen) Modifier.weight(1f) else Modifier.padding(horizontal = 12.dp))
      ) {
        VideoPreviewBox(
          project = project,
          playheadMs = playheadMs,
          isPlaying = isPlaying,
          isFullscreen = isFullscreen,
          onTogglePlay = { viewModel.togglePlayback() },
          onToggleFullscreen = { viewModel.toggleFullscreenPreview() },
          onResolutionClick = { viewModel.openExportDialog() }
        )
      }

      if (!isFullscreen) {
        // 3. Transport Bar (Undo / Redo / Play / Keyframe / Ratio / Fullscreen)
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp),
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

        // 4. Multi-Track Timeline
        Box(modifier = Modifier.weight(1f)) {
          TimelineView(
            project = project,
            selectedClipId = selectedClip?.id,
            playheadMs = playheadMs,
            onSelectClip = { viewModel.selectClip(it) },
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

        // 5. Active Tool Panel (when selected)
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

        // 6. Scrollable 16-Tool Bottom Editing Bar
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

  // Quality Report Modal
  qualityReport?.let { report ->
    QualityReportDialog(
      report = report,
      onAutoFixIssue = { viewModel.autoFixQualityIssue(it) },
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
