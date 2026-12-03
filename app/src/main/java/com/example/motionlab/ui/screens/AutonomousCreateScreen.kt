package com.example.motionlab.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.motionlab.model.*
import com.example.motionlab.ui.theme.*
import com.example.motionlab.viewmodel.MotionLabViewModel
import com.example.motionlab.viewmodel.ScreenDestination

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutonomousCreateScreen(
  viewModel: MotionLabViewModel
) {
  val job by viewModel.productionJob.collectAsState()
  val isPaused by viewModel.isProductionPaused.collectAsState()
  val aiProviders by viewModel.aiProviders.collectAsState()
  val globalDefaultId by viewModel.globalDefaultProviderId.collectAsState()
  val activeProviderLabel = remember(aiProviders, globalDefaultId) { viewModel.activeAiProviderLabel() }
  val grantedPermissions by viewModel.agentPermissions.collectAsState()

  var prompt by remember { mutableStateOf("") }
  var language by remember { mutableStateOf("Bengali") }
  var style by remember { mutableStateOf("Cinematic Documentary") }
  var durationSec by remember { mutableIntStateOf(30) }
  var aspectRatio by remember { mutableStateOf(AspectRatio.RATIO_9_16) }
  var voiceGender by remember { mutableStateOf("Male") }
  var includeSubtitles by remember { mutableStateOf(true) }
  var includeBgm by remember { mutableStateOf(true) }
  var includeSfx by remember { mutableStateOf(true) }
  var includeMotionGraphics by remember { mutableStateOf(true) }
  var showPermissionsPanel by remember { mutableStateOf(false) }

  BackHandler { viewModel.navigateTo(ScreenDestination.HOME) }

  val isRunning = job != null &&
    job?.status != ProductionStatus.IDLE &&
    job?.status != ProductionStatus.COMPLETED &&
    job?.status != ProductionStatus.FAILED

  Scaffold(
    containerColor = MotionLabBackground,
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text("Autonomous AI Production Agent", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text("Active AI: $activeProviderLabel • ${grantedPermissions.size}/10 Permissions", color = MotionLabAccent, fontSize = 10.sp)
          }
        },
        navigationIcon = {
          IconButton(onClick = { viewModel.navigateTo(ScreenDestination.HOME) }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MotionLabTextMain)
          }
        },
        actions = {
          IconButton(
            onClick = { showPermissionsPanel = !showPermissionsPanel },
            modifier = Modifier.testTag("toggle_agent_permissions_button")
          ) {
            Icon(
              Icons.Filled.Security,
              contentDescription = "Agent Activity & Permissions",
              tint = if (showPermissionsPanel) MotionLabGold else MotionLabAccent
            )
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MotionLabSurface)
      )
    }
  ) { padding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
      // 1. Dedicated Agent Activity & 10-Capability Permissions Panel
      item {
        Surface(
          shape = RoundedCornerShape(18.dp),
          color = MotionLabSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, if (showPermissionsPanel) MotionLabGold else MotionLabBorder, RoundedCornerShape(18.dp))
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clickable { showPermissionsPanel = !showPermissionsPanel },
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = MotionLabGold, modifier = Modifier.size(18.dp))
                Column {
                  Text(
                    "Agent Activity & Granular Permissions (${grantedPermissions.size}/10 Enabled)",
                    color = MotionLabTextMain,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                  )
                  Text(
                    "Tap to configure allowed tools, modifiable files & production access",
                    color = MotionLabTextMuted,
                    fontSize = 10.sp
                  )
                }
              }
              Icon(
                if (showPermissionsPanel) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = null,
                tint = MotionLabAccent
              )
            }

            if (showPermissionsPanel) {
              HorizontalDivider(color = MotionLabBorder)

              // Agent Access Scope Summary
              val snap = job?.activitySnapshot
              Text("Connected AI Provider: ${snap?.activeProviderName ?: activeProviderLabel}", color = MotionLabAccent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
              Text(
                "Accessible Asset Categories: Backgrounds, Motion Graphics, Animated Titles, Lower Thirds, LUTs, BGM, Whooshes, Impacts, Ambience & Voiceover",
                color = MotionLabTextSecondary,
                fontSize = 10.sp
              )
              Text(
                "Modifiable Project Files: scenes/Scene_*.tsx, components/Typography.json, components/VisualLayers.json, audio/SoundDesign.json, animations/Keyframes.json",
                color = MotionLabTextSecondary,
                fontSize = 10.sp
              )

              Spacer(modifier = Modifier.height(4.dp))
              Text("Granular Agent Capabilities (Toggle before running):", color = MotionLabGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)

              ProductionAgentPermission.entries.forEach { perm ->
                val enabled = perm in grantedPermissions
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MotionLabElevated)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(perm.displayName, color = MotionLabTextMain, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(perm.description, color = MotionLabTextMuted, fontSize = 10.sp)
                  }
                  Switch(
                    checked = enabled,
                    onCheckedChange = { if (!isRunning) viewModel.toggleProductionAgentPermission(perm) }
                  )
                }
              }
            }
          }
        }
      }

      // 2. Creative Video Brief Form
      item {
        Surface(
          shape = RoundedCornerShape(18.dp),
          color = MotionLabSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MotionLabBorder, RoundedCornerShape(18.dp))
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Creative Video Brief", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            OutlinedTextField(
              value = prompt,
              onValueChange = { prompt = it },
              label = { Text("Describe the video you want MOTIONLAB AI to direct") },
              minLines = 3,
              maxLines = 5,
              enabled = !isRunning,
              modifier = Modifier
                .fillMaxWidth()
                .testTag("ai_create_prompt_input")
            )

            Text("Language", color = MotionLabTextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
              listOf("Bengali", "English", "Hindi", "Spanish").forEach { lang ->
                FilterChip(selected = language == lang, onClick = { if (!isRunning) language = lang }, label = { Text(lang, fontSize = 12.sp) })
              }
            }

            Text("Aspect Ratio & Duration", color = MotionLabTextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
              AspectRatio.entries.forEach { ar ->
                FilterChip(selected = aspectRatio == ar, onClick = { if (!isRunning) aspectRatio = ar }, label = { Text(ar.label, fontSize = 12.sp) })
              }
              listOf(15, 30, 45, 60).forEach { sec ->
                FilterChip(selected = durationSec == sec, onClick = { if (!isRunning) durationSec = sec }, label = { Text("${sec}s", fontSize = 12.sp) })
              }
            }

            Text("Style & Voice", color = MotionLabTextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
              listOf("Cinematic Documentary", "Motivational Short", "Fast Tech Reel", "Educational").forEach { st ->
                FilterChip(selected = style == st, onClick = { if (!isRunning) style = st }, label = { Text(st, fontSize = 11.sp) })
              }
            }

            // Production Elements Toggles (BGM, SFX, Motion Graphics, SRT)
            Text("Autonomous Production Layers", color = MotionLabTextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
              listOf("Male", "Female").forEach { g ->
                FilterChip(selected = voiceGender == g, onClick = { if (!isRunning) voiceGender = g }, label = { Text("$g Voice", fontSize = 11.sp) })
              }
              FilterChip(selected = includeBgm, onClick = { if (!isRunning) includeBgm = !includeBgm }, label = { Text("BGM Track", fontSize = 11.sp) })
              FilterChip(selected = includeSfx, onClick = { if (!isRunning) includeSfx = !includeSfx }, label = { Text("Whoosh & Impact SFX", fontSize = 11.sp) })
              FilterChip(selected = includeMotionGraphics, onClick = { if (!isRunning) includeMotionGraphics = !includeMotionGraphics }, label = { Text("Motion Graphics", fontSize = 11.sp) })
              FilterChip(selected = includeSubtitles, onClick = { if (!isRunning) includeSubtitles = !includeSubtitles }, label = { Text("Sync SRT", fontSize = 11.sp) })
            }

            if (aiProviders.isNotEmpty()) {
              Text("AI Engine (Any Connected Provider)", color = MotionLabTextSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                aiProviders.filter { it.enabled }.forEach { prov ->
                  FilterChip(
                    selected = prov.id == globalDefaultId,
                    onClick = { if (!isRunning) viewModel.selectGlobalAiProvider(prov.id) },
                    label = { Text(prov.name.substringBefore(" ("), fontSize = 11.sp) }
                  )
                }
              }
            }

            if (!isRunning) {
              Button(
                onClick = {
                  viewModel.startAutonomousProduction(
                    CreativeBrief(
                      prompt = prompt,
                      language = language,
                      style = style,
                      durationSeconds = durationSec,
                      aspectRatio = aspectRatio,
                      voiceGender = voiceGender,
                      includeSubtitles = includeSubtitles,
                      includeBgm = includeBgm,
                      includeSfxAndAmbience = includeSfx,
                      includeMotionGraphics = includeMotionGraphics
                    )
                  )
                },
                modifier = Modifier
                  .fillMaxWidth()
                  .height(50.dp)
                  .testTag("start_autonomous_production_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
              ) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Direct Complete Editable Video", fontWeight = FontWeight.Bold)
              }
            } else {
              Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                  onClick = { viewModel.togglePauseProduction() },
                  modifier = Modifier.weight(1f)
                ) {
                  Icon(if (isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause, contentDescription = null, tint = MotionLabAccent)
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(if (isPaused) "Resume" else "Pause", color = MotionLabAccent)
                }
                OutlinedButton(
                  onClick = { viewModel.cancelAutonomousProduction() },
                  modifier = Modifier.weight(1f),
                  colors = ButtonDefaults.outlinedButtonColors(contentColor = MotionLabError)
                ) {
                  Icon(Icons.Filled.Stop, contentDescription = null)
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Cancel")
                }
              }
            }
          }
        }
      }

      // 3. Live 10-Stage Production Job Progress, Generated Assets & Completeness Report
      job?.let { currentJob ->
        item {
          Surface(
            shape = RoundedCornerShape(18.dp),
            color = MotionLabSurface,
            modifier = Modifier
              .fillMaxWidth()
              .border(
                1.dp,
                when (currentJob.status) {
                  ProductionStatus.COMPLETED -> MotionLabAccent
                  ProductionStatus.FAILED -> MotionLabError
                  else -> MotionLabBorder
                },
                RoundedCornerShape(18.dp)
              )
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Text(
                  text = if (isPaused) "PAUSED" else currentJob.status.name.replace('_', ' '),
                  color = if (currentJob.status == ProductionStatus.FAILED) MotionLabError else MotionLabAccent,
                  fontWeight = FontWeight.ExtraBold,
                  fontSize = 12.sp
                )
                Text("${(currentJob.progressPercent * 100).toInt()}%", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 12.sp)
              }

              LinearProgressIndicator(
                progress = { currentJob.progressPercent.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(6.dp),
                color = if (currentJob.status == ProductionStatus.FAILED) MotionLabError else MotionLabAccent,
                trackColor = MotionLabElevated
              )

              Text(currentJob.currentMessage, color = MotionLabTextMain, fontSize = 12.sp)

              currentJob.steps.forEach { st ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Icon(
                    imageVector = when {
                      st.isCompleted -> Icons.Filled.CheckCircle
                      st.isCurrent -> Icons.Filled.Autorenew
                      else -> Icons.Filled.RadioButtonUnchecked
                    },
                    contentDescription = null,
                    tint = when {
                      st.isCompleted -> MotionLabAccent
                      st.isCurrent -> MotionLabGold
                      else -> MotionLabTextMuted
                    },
                    modifier = Modifier.size(16.dp)
                  )
                  Spacer(modifier = Modifier.width(8.dp))
                  Column {
                    Text(st.title, color = MotionLabTextMain, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(st.outputSummary ?: st.detail, color = MotionLabTextMuted, fontSize = 10.sp)
                  }
                }
              }

              // Real-Time Generated Assets & SFX Summary
              val genAssets = currentJob.activitySnapshot.generatedAssetsLog
              if (genAssets.isNotEmpty()) {
                HorizontalDivider(color = MotionLabBorder)
                Text("Generated Visual, Audio & Motion Assets (${genAssets.size}):", color = MotionLabGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                genAssets.forEach { assetLine ->
                  Text("• $assetLine", color = MotionLabTextSecondary, fontSize = 10.sp)
                }
              }

              // 12-Point Completeness Checklist Summary
              currentJob.completenessReport?.let { rep ->
                HorizontalDivider(color = MotionLabBorder)
                Text(
                  "12-Point Production Completeness: ${rep.overallScore}/100 (${rep.completedCount} Completed • ${rep.warningCount} Warnings • ${rep.failedCount} Failed)",
                  color = MotionLabAccent,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold
                )
              }

              if (currentJob.status == ProductionStatus.COMPLETED && currentJob.generatedProject != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                  Button(
                    onClick = {
                      viewModel.setEditorMode("VISUAL")
                      viewModel.navigateTo(ScreenDestination.EDITOR)
                    },
                    modifier = Modifier.weight(1f).testTag("open_generated_project_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
                  ) {
                    Icon(Icons.Filled.MovieCreation, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Visual Editor", fontWeight = FontWeight.Bold, fontSize = 11.sp)
                  }
                  OutlinedButton(
                    onClick = {
                      viewModel.setEditorMode("CODE")
                      viewModel.navigateTo(ScreenDestination.EDITOR)
                    },
                    modifier = Modifier.weight(1f)
                  ) {
                    Icon(Icons.Filled.Code, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Code Editor", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                  }
                }
              }
            }
          }
        }

        if (currentJob.logOutput.isNotEmpty()) {
          item {
            Text("Execution Log", color = MotionLabTextSecondary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
          }
          items(currentJob.logOutput) { line ->
            Text(
              text = line,
              color = if (line.startsWith("[ERROR]")) MotionLabError else MotionLabTextMuted,
              fontSize = 11.sp,
              modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(MotionLabSurface)
                .padding(horizontal = 10.dp, vertical = 6.dp)
            )
          }
        }
      }
    }
  }
}
