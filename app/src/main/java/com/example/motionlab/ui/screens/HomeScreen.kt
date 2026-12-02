package com.example.motionlab.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.motionlab.model.MediaType
import com.example.motionlab.model.MotionLabProject
import com.example.motionlab.service.MediaImportHelper
import com.example.motionlab.ui.components.formatTimecode
import com.example.motionlab.ui.theme.*
import com.example.motionlab.viewmodel.MotionLabViewModel
import com.example.motionlab.viewmodel.ScreenDestination
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun HomeScreen(
  viewModel: MotionLabViewModel
) {
  val projects by viewModel.projects.collectAsState()
  val activeProject by viewModel.activeProject.collectAsState()
  val licenseState by viewModel.licenseState.collectAsState()
  val googleSession by viewModel.googleAuthManager.session.collectAsState()

  var showMoreTools by remember { mutableStateOf(false) }
  var showArchived by remember { mutableStateOf(false) }
  var renameTarget by remember { mutableStateOf<MotionLabProject?>(null) }
  var renameText by remember { mutableStateOf("") }

  val importPackageLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument()
  ) { uri: Uri? ->
    if (uri != null) viewModel.importProjectPackageFromUri(uri)
  }

  val visibleProjects = remember(projects, showArchived) {
    projects.filter { it.isArchived == showArchived }
  }

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .background(MotionLabBackground),
    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp)
  ) {
    // 1. MOTIONLAB AI Header Bar
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Image(
            painter = painterResource(id = R.drawable.ic_motionlab_logo),
            contentDescription = "MOTIONLAB AI Logo",
            modifier = Modifier
              .size(38.dp)
              .clip(RoundedCornerShape(10.dp)),
            contentScale = ContentScale.Fit
          )
          Spacer(modifier = Modifier.width(10.dp))
          Column {
            Row {
              Text("MOTION", color = MotionLabTextMain, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
              Text("LAB AI", color = MotionLabAccent, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
            }
            Text("Create. Edit. Direct. Automatically.", color = MotionLabTextSecondary, fontSize = 10.sp)
          }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Surface(
            shape = RoundedCornerShape(20.dp),
            color = MotionLabGold.copy(alpha = 0.16f),
            modifier = Modifier
              .border(1.dp, MotionLabGold.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
              .clickable { viewModel.navigateTo(ScreenDestination.ADMIN_LICENSE) }
              .testTag("home_pro_badge")
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              Icon(Icons.Filled.WorkspacePremium, contentDescription = null, tint = MotionLabGold, modifier = Modifier.size(14.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text(
                text = if (licenseState.isAdmin) "Studio" else licenseState.tier.displayName.substringBefore(" "),
                color = MotionLabGold,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
              )
            }
          }

          IconButton(
            onClick = { viewModel.navigateTo(ScreenDestination.ADMIN_LICENSE) },
            modifier = Modifier
              .size(40.dp)
              .testTag("home_settings_button")
          ) {
            Icon(Icons.Filled.Settings, contentDescription = "Settings & Account", tint = MotionLabTextMain)
          }
        }
      }
    }

    // 2. Primary 5 Shortcut Tiles (AI Create, Edit Video, Audio & SRT, AI Code, More)
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        ShortcutTile(
          label = "AI\nCreate",
          icon = Icons.Filled.AutoFixHigh,
          isHighlighted = true,
          modifier = Modifier.weight(1f).testTag("shortcut_ai_create")
        ) { viewModel.navigateTo(ScreenDestination.AI_CREATE_AGENT) }

        ShortcutTile(
          label = "Edit\nVideo",
          icon = Icons.Filled.Movie,
          modifier = Modifier.weight(1f).testTag("shortcut_edit_video")
        ) { viewModel.navigateTo(ScreenDestination.EDITOR) }

        ShortcutTile(
          label = "Audio &\nSRT",
          icon = Icons.Filled.GraphicEq,
          modifier = Modifier.weight(1f).testTag("shortcut_audio_srt")
        ) { viewModel.navigateTo(ScreenDestination.AUDIO_SRT_STUDIO) }

        ShortcutTile(
          label = "AI\nCode",
          icon = Icons.Filled.Code,
          modifier = Modifier.weight(1f).testTag("shortcut_ai_code")
        ) { viewModel.navigateTo(ScreenDestination.CLAUDE_STUDIO) }

        ShortcutTile(
          label = if (showMoreTools) "Less" else "More",
          icon = Icons.Filled.GridView,
          modifier = Modifier.weight(1f).testTag("shortcut_more_tools")
        ) { showMoreTools = !showMoreTools }
      }
    }

    // Expandable More Tools drawer
    if (showMoreTools) {
      item {
        Surface(
          shape = RoundedCornerShape(16.dp),
          color = MotionLabSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MotionLabBorder, RoundedCornerShape(16.dp))
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState())
              .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            MiniToolButton("New Project", Icons.Filled.AddBox) {
              viewModel.createNewBlankProject()
            }
            MiniToolButton("Import .json", Icons.Filled.FileOpen) {
              importPackageLauncher.launch(arrayOf("application/json", "*/*"))
            }
            MiniToolButton("Templates", Icons.Filled.DashboardCustomize) {
              viewModel.navigateTo(ScreenDestination.TEMPLATES)
            }
            MiniToolButton("Library", Icons.Filled.Folder) {
              viewModel.navigateTo(ScreenDestination.ASSET_LIBRARY)
            }
            MiniToolButton("Dev Mode", Icons.Filled.Terminal) {
              viewModel.navigateTo(ScreenDestination.DEVELOPER_MODE_HUB)
            }
            MiniToolButton("Cloud Sync", Icons.Filled.CloudSync) {
              viewModel.syncActiveProjectToCloudWithAuth()
            }
          }
        }
      }
    }

    // 3. AI Assistant Welcome Panel (with Robot Avatar)
    item {
      Surface(
        shape = RoundedCornerShape(20.dp),
        color = MotionLabSurface,
        modifier = Modifier
          .fillMaxWidth()
          .border(1.dp, MotionLabAccent.copy(alpha = 0.25f), RoundedCornerShape(20.dp))
      ) {
        Column(
          modifier = Modifier
            .background(
              Brush.horizontalGradient(
                listOf(Color(0xFF102821), Color(0xFF14342B), Color(0xFF0E211C))
              )
            )
            .padding(14.dp)
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Image(
              painter = painterResource(id = R.drawable.robot_avatar),
              contentDescription = "MOTIONLAB AI Assistant",
              modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(16.dp)),
              contentScale = ContentScale.Crop
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text("Hello, ${licenseState.displayName.ifBlank { "Creator" }}!", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 16.sp)
              Text("What do you want to direct today?", color = MotionLabTextSecondary, fontSize = 12.sp)
            }
            IconButton(
              onClick = { viewModel.navigateTo(ScreenDestination.AI_CREATE_AGENT) },
              modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(MotionLabElevated)
            ) {
              Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Open AI Create", tint = MotionLabAccent)
            }
          }

          Spacer(modifier = Modifier.height(10.dp))

          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            QuickPromptPill("Code / JSON -> Video") {
              viewModel.loadCodeBridgeSample(com.example.motionlab.model.CodeFramework.JSON_VIDEO_SPEC)
              viewModel.navigateTo(ScreenDestination.AI_CODE_BRIDGE)
            }
            QuickPromptPill("Claude Studio Artifact") {
              viewModel.navigateTo(ScreenDestination.CLAUDE_STUDIO)
            }
            QuickPromptPill("Make a YouTube video") {
              viewModel.navigateTo(ScreenDestination.AI_CREATE_AGENT)
            }
            QuickPromptPill("Add subtitles") {
              viewModel.navigateTo(ScreenDestination.AUDIO_SRT_STUDIO)
            }
            QuickPromptPill("Auto edit this video") {
              viewModel.navigateTo(ScreenDestination.EDITOR)
              viewModel.toggleAiAssistant()
            }
          }
        }
      }
    }

    // 4. Active Project Hero Card (or clean Start Production card when empty)
    item {
      if (activeProject.hasContent) {
        Surface(
          shape = RoundedCornerShape(18.dp),
          color = MotionLabSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MotionLabBorder, RoundedCornerShape(18.dp))
            .clickable { viewModel.navigateTo(ScreenDestination.EDITOR) }
            .testTag("continue_editing_hero")
        ) {
          Box(modifier = Modifier.height(172.dp)) {
            ProjectCoverArt(
              project = activeProject,
              modifier = Modifier.fillMaxSize()
            )
            Box(
              modifier = Modifier
                .fillMaxSize()
                .background(
                  Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f)))
                )
            )
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = Color.Black.copy(alpha = 0.65f),
              modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
            ) {
              Text(
                text = "${activeProject.resolution.label} • ${activeProject.aspectRatio.label}",
                color = MotionLabAccent,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
              )
            }
            Row(
              modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(14.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("CONTINUE EDITING", color = MotionLabAccent, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                Text(activeProject.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                  "${activeProject.videoClips.size} clips • ${formatTimecode(activeProject.durationMs)} • ${if (googleSession.isConnected) "Cloud Synced" else "Local Workspace"}",
                  color = MotionLabTextSecondary,
                  fontSize = 11.sp
                )
              }
              Box(
                modifier = Modifier
                  .size(44.dp)
                  .clip(CircleShape)
                  .background(MotionLabPrimary),
                contentAlignment = Alignment.Center
              ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = "Open Editor", tint = Color.White)
              }
            }
          }
        }
      } else {
        Surface(
          shape = RoundedCornerShape(18.dp),
          color = MotionLabSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MotionLabBorder, RoundedCornerShape(18.dp))
            .testTag("start_production_card")
        ) {
          Column(
            modifier = Modifier
              .background(
                Brush.linearGradient(listOf(Color(0xFF0E261E), Color(0xFF091813)))
              )
              .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Text("START YOUR PRODUCTION", color = MotionLabAccent, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            Text(
              "Create a blank video timeline, import media from your device, or direct a project with AI.",
              color = MotionLabTextSecondary,
              fontSize = 12.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
              Button(
                onClick = { viewModel.createNewBlankProject() },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary),
                modifier = Modifier.weight(1f)
              ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("New Project", fontSize = 12.sp, fontWeight = FontWeight.Bold)
              }
              OutlinedButton(
                onClick = { viewModel.navigateTo(ScreenDestination.AI_CREATE_AGENT) },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MotionLabAccent.copy(alpha = 0.6f)),
                modifier = Modifier.weight(1f)
              ) {
                Icon(Icons.Filled.AutoFixHigh, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("AI Create", color = MotionLabAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
              }
            }
          }
        }
      }
    }

    // 5. Recent Cloud Projects Header & New Project CTA
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = if (showArchived) "Archived Projects" else "Recent Projects (${visibleProjects.size})",
            color = MotionLabTextMain,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp
          )
          TextButton(onClick = { showArchived = !showArchived }) {
            Text(if (showArchived) "Show Active" else "Archived", color = MotionLabTextMuted, fontSize = 11.sp)
          }
        }
        Button(
          onClick = { viewModel.createNewBlankProject() },
          shape = RoundedCornerShape(12.dp),
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary),
          modifier = Modifier.testTag("home_new_project_button")
        ) {
          Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text("New Project", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
      }
    }

    // 6. Cloud Projects List
    if (visibleProjects.isEmpty()) {
      item {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MotionLabSurface,
          modifier = Modifier.fillMaxWidth()
        ) {
          Text(
            text = if (showArchived) "No archived projects." else "No cloud projects yet. Tap 'New Project' or 'AI Create' to begin.",
            color = MotionLabTextMuted,
            fontSize = 12.sp,
            modifier = Modifier.padding(16.dp)
          )
        }
      }
    } else {
      items(visibleProjects, key = { it.id }) { proj ->
        ProjectListRow(
          project = proj,
          onOpen = { viewModel.loadProjectIntoEditor(proj, navigate = true) },
          onRename = {
            renameTarget = proj
            renameText = proj.title
          },
          onDuplicate = { viewModel.duplicateProject(proj) },
          onToggleArchive = { viewModel.toggleArchiveProject(proj) },
          onDelete = { viewModel.deleteProject(proj.id) }
        )
      }
    }

  }

  // Rename Project Dialog
  renameTarget?.let { target ->
    AlertDialog(
      onDismissRequest = { renameTarget = null },
      containerColor = MotionLabSurface,
      title = { Text("Rename Project", color = MotionLabTextMain) },
      text = {
        OutlinedTextField(
          value = renameText,
          onValueChange = { renameText = it },
          singleLine = true,
          label = { Text("Project Title") }
        )
      },
      confirmButton = {
        Button(
          onClick = {
            viewModel.renameProjectById(target, renameText)
            renameTarget = null
          },
          colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
        ) { Text("Save") }
      },
      dismissButton = {
        TextButton(onClick = { renameTarget = null }) { Text("Cancel", color = MotionLabTextSecondary) }
      }
    )
  }
}

@Composable
private fun ShortcutTile(
  label: String,
  icon: ImageVector,
  isHighlighted: Boolean = false,
  modifier: Modifier = Modifier,
  onClick: () -> Unit
) {
  val bgModifier = if (isHighlighted) {
    Modifier.background(Brush.linearGradient(listOf(MotionLabAccent, MotionLabPrimary, Color(0xFF0E6850))))
  } else {
    Modifier
      .background(MotionLabSurface)
      .border(1.dp, MotionLabBorder, RoundedCornerShape(16.dp))
  }

  Column(
    modifier = modifier
      .height(82.dp)
      .clip(RoundedCornerShape(16.dp))
      .then(bgModifier)
      .clickable { onClick() }
      .padding(6.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center
  ) {
    Icon(
      imageVector = icon,
      contentDescription = label,
      tint = if (isHighlighted) Color.White else MotionLabAccent,
      modifier = Modifier.size(22.dp)
    )
    Spacer(modifier = Modifier.height(6.dp))
    Text(
      text = label,
      color = if (isHighlighted) Color.White else MotionLabTextMain,
      fontSize = 10.sp,
      fontWeight = FontWeight.SemiBold,
      lineHeight = 12.sp,
      textAlign = androidx.compose.ui.text.style.TextAlign.Center
    )
  }
}

@Composable
private fun MiniToolButton(label: String, icon: ImageVector, onClick: () -> Unit) {
  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    modifier = Modifier
      .clip(RoundedCornerShape(10.dp))
      .clickable { onClick() }
      .padding(8.dp)
  ) {
    Icon(icon, contentDescription = label, tint = MotionLabAccent, modifier = Modifier.size(20.dp))
    Spacer(modifier = Modifier.height(4.dp))
    Text(label, color = MotionLabTextSecondary, fontSize = 10.sp)
  }
}

@Composable
private fun QuickPromptPill(label: String, onClick: () -> Unit) {
  Surface(
    shape = RoundedCornerShape(20.dp),
    color = MotionLabElevated,
    modifier = Modifier
      .border(1.dp, MotionLabAccent.copy(alpha = 0.3f), RoundedCornerShape(20.dp))
      .clickable { onClick() }
  ) {
    Text(
      text = label,
      color = MotionLabTextMain,
      fontSize = 11.sp,
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
    )
  }
}

@Composable
private fun ProjectListRow(
  project: MotionLabProject,
  onOpen: () -> Unit,
  onRename: () -> Unit,
  onDuplicate: () -> Unit,
  onToggleArchive: () -> Unit,
  onDelete: () -> Unit
) {
  var menuExpanded by remember { mutableStateOf(false) }

  Surface(
    shape = RoundedCornerShape(14.dp),
    color = MotionLabSurface,
    modifier = Modifier
      .fillMaxWidth()
      .border(1.dp, MotionLabBorder, RoundedCornerShape(14.dp))
      .clickable { onOpen() }
  ) {
    Row(
      modifier = Modifier.padding(10.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      ProjectCoverArt(
        project = project,
        modifier = Modifier
          .size(64.dp, 48.dp)
          .clip(RoundedCornerShape(8.dp))
      )
      Spacer(modifier = Modifier.width(12.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(project.title, color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
          "${project.videoClips.size} clips • ${formatTimecode(project.durationMs)} • ${project.aspectRatio.label}",
          color = MotionLabTextSecondary,
          fontSize = 11.sp
        )
      }
      Box {
        IconButton(onClick = { menuExpanded = true }) {
          Icon(Icons.Filled.MoreVert, contentDescription = "Project Actions", tint = MotionLabTextSecondary)
        }
        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
          DropdownMenuItem(text = { Text("Open in Editor") }, onClick = { menuExpanded = false; onOpen() })
          DropdownMenuItem(text = { Text("Rename") }, onClick = { menuExpanded = false; onRename() })
          DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menuExpanded = false; onDuplicate() })
          DropdownMenuItem(
            text = { Text(if (project.isArchived) "Unarchive" else "Archive") },
            onClick = { menuExpanded = false; onToggleArchive() }
          )
          DropdownMenuItem(
            text = { Text("Delete", color = MotionLabError) },
            onClick = { menuExpanded = false; onDelete() }
          )
        }
      }
    }
  }
}

@Composable
private fun ProjectCoverArt(
  project: MotionLabProject,
  modifier: Modifier = Modifier
) {
  val mediaCandidate = remember(project.coverUri, project.videoClips) {
    when {
      project.coverUri.isNotBlank() -> project.coverUri to MediaType.IMAGE
      else -> project.videoClips.firstOrNull { it.mediaUri.isNotBlank() }?.let { it.mediaUri to it.mediaType }
    }
  }
  var coverBitmap by remember { mutableStateOf<Bitmap?>(null) }
  LaunchedEffect(mediaCandidate) {
    coverBitmap = if (mediaCandidate != null) {
      withContext(Dispatchers.IO) {
        when (mediaCandidate.second) {
          MediaType.VIDEO -> MediaImportHelper.extractVideoFrame(mediaCandidate.first, 0L)
          MediaType.IMAGE -> MediaImportHelper.decodeImageBitmap(mediaCandidate.first, 480)
          MediaType.RESOURCE -> null
        }
      }
    } else null
  }

  val bmp = coverBitmap
  when {
    bmp != null && !bmp.isRecycled -> {
      Image(
        bitmap = bmp.asImageBitmap(),
        contentDescription = project.title,
        contentScale = ContentScale.Crop,
        modifier = modifier
      )
    }
    project.coverDrawableRes != 0 -> {
      Image(
        painter = painterResource(id = project.coverDrawableRes),
        contentDescription = project.title,
        contentScale = ContentScale.Crop,
        modifier = modifier
      )
    }
    else -> {
      Box(
        modifier = modifier.background(
          Brush.linearGradient(listOf(Color(0xFF102D24), Color(0xFF0A1B16)))
        ),
        contentAlignment = Alignment.Center
      ) {
        Icon(
          imageVector = Icons.Filled.Movie,
          contentDescription = project.title,
          tint = MotionLabAccent.copy(alpha = 0.65f),
          modifier = Modifier.size(24.dp)
        )
      }
    }
  }
}

