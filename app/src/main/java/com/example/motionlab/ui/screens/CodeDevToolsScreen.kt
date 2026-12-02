package com.example.motionlab.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.motionlab.model.CodeFramework
import com.example.motionlab.service.MediaImportHelper
import com.example.motionlab.ui.theme.*
import com.example.motionlab.viewmodel.DeveloperViewModel
import com.example.motionlab.viewmodel.MotionLabViewModel
import com.example.motionlab.viewmodel.ScreenDestination
import kotlinx.coroutines.launch

private enum class DevToolTab(val label: String) {
  EDITOR("Code Editor"),
  EXPLORER("Explorer"),
  DIFF("Diff Viewer"),
  CONSOLE("Console & Logs"),
  VERSIONS("Versions")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodeDevToolsScreen(
  viewModel: MotionLabViewModel,
  devViewModel: DeveloperViewModel
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val activeProject by viewModel.activeProject.collectAsState()
  val codeState by viewModel.codeBridgeState.collectAsState()
  val versions by viewModel.projectVersions.collectAsState()
  val baseline by devViewModel.devCodeBaseline.collectAsState()
  val consoleLogs by devViewModel.devConsoleLogs.collectAsState()
  val diagnostics by devViewModel.diagnostics.collectAsState()

  var activeTab by remember { mutableStateOf(DevToolTab.EDITOR) }

  val importCodeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
    if (uri != null) {
      scope.launch {
        val res = MediaImportHelper.readTextFromUri(context, uri)
        if (res.isSuccess) {
          viewModel.updateCodeBridgeInput(res.getOrThrow())
          devViewModel.showBanner("Imported code file into Code Editor.")
        } else {
          devViewModel.showBanner("Failed to read file.")
        }
      }
    }
  }

  val exportCodeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri: Uri? ->
    if (uri != null) {
      scope.launch {
        val res = MediaImportHelper.writeTextToUri(context, uri, codeState.rawCode)
        if (res.isSuccess) devViewModel.showBanner("Exported code (${res.getOrThrow()} bytes)")
      }
    }
  }

  BackHandler { viewModel.navigateTo(ScreenDestination.DEVELOPER_MODE_HUB) }

  Scaffold(
    containerColor = MotionLabBackground,
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text("Code Editor & Tools", color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
            Text(activeProject.title, color = MotionLabAccent, fontSize = 11.sp)
          }
        },
        navigationIcon = {
          IconButton(onClick = { viewModel.navigateTo(ScreenDestination.DEVELOPER_MODE_HUB) }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MotionLabTextMain)
          }
        },
        actions = {
          IconButton(onClick = { viewModel.navigateTo(ScreenDestination.MCP_INTEGRATIONS) }) {
            Icon(Icons.Filled.Hub, contentDescription = "MCP Management", tint = MotionLabAccent)
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MotionLabBackground)
      )
    }
  ) { padding ->
    Column(modifier = Modifier.fillMaxSize().padding(padding)) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .horizontalScroll(rememberScrollState())
          .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        DevToolTab.entries.forEach { tab ->
          FilterChip(
            selected = activeTab == tab,
            onClick = { activeTab = tab },
            label = { Text(tab.label, fontSize = 11.sp) },
            modifier = Modifier.testTag("devtools_tab_${tab.name.lowercase()}")
          )
        }
      }

      when (activeTab) {
        DevToolTab.EDITOR -> {
          LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                CodeFramework.entries.forEach { fw ->
                  FilterChip(
                    selected = codeState.framework == fw,
                    onClick = { viewModel.loadCodeBridgeSample(fw) },
                    label = { Text(fw.displayName.substringBefore(" ("), fontSize = 11.sp) }
                  )
                }
              }
            }
            item {
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                  onClick = { importCodeLauncher.launch(arrayOf("text/*", "*/*")) },
                  modifier = Modifier.weight(1f),
                  border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabBorder)
                ) { Text("Import File", color = MotionLabTextMain, fontSize = 11.sp) }
                OutlinedButton(
                  onClick = { exportCodeLauncher.launch("motionlab_composition.tsx") },
                  modifier = Modifier.weight(1f),
                  border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabBorder)
                ) { Text("Export File", color = MotionLabTextMain, fontSize = 11.sp) }
                OutlinedButton(
                  onClick = { devViewModel.snapshotCodeBaseline(codeState.rawCode) },
                  modifier = Modifier.weight(1f),
                  border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabAccent.copy(alpha = 0.5f))
                ) { Text("Set Diff Base", color = MotionLabAccent, fontSize = 11.sp) }
              }
            }
            item {
              OutlinedTextField(
                value = codeState.rawCode,
                onValueChange = { viewModel.updateCodeBridgeInput(it) },
                minLines = 12,
                maxLines = 20,
                textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                modifier = Modifier.fillMaxWidth().testTag("devtools_code_input")
              )
            }
            item {
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                  onClick = { viewModel.compileCodeBridgeComposition() },
                  enabled = !codeState.isCompiling,
                  modifier = Modifier.weight(1f).testTag("devtools_build_btn"),
                  colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
                ) { Text(if (codeState.isCompiling) "Building..." else "Build & Compile") }

                OutlinedButton(
                  onClick = { devViewModel.runDeveloperSuiteChecks(activeProject, codeState.rawCode, codeState.framework) },
                  modifier = Modifier.weight(0.8f).testTag("devtools_test_btn"),
                  border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabAccent)
                ) { Text("Run Tests", color = MotionLabAccent) }
              }
            }
            codeState.validation?.let { v ->
              item {
                Surface(
                  shape = RoundedCornerShape(12.dp),
                  color = MotionLabSurface,
                  modifier = Modifier.fillMaxWidth().border(1.dp, if (v.isValid) MotionLabAccent else MotionLabError, RoundedCornerShape(12.dp))
                ) {
                  Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (v.isValid) "Build Ready • Sandbox Passed" else "Build Blocked / Error", color = if (v.isValid) MotionLabAccent else MotionLabError, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(v.error ?: "Duration: ${v.detectedDurationSec}s @ ${v.detectedFps}fps • Tracks: ${v.detectedTracks.joinToString()}", color = MotionLabTextSecondary, fontSize = 11.sp)
                  }
                }
              }
            }
          }
        }

        DevToolTab.EXPLORER -> {
          LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
              Text("Active Project Explorer", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
              Text("${activeProject.title} • ${activeProject.aspectRatio.label} • ${activeProject.resolution.label} @ ${activeProject.fps}fps", color = MotionLabTextSecondary, fontSize = 12.sp)
            }
            item { ExplorerSectionCard("Video Clips (${activeProject.videoClips.size})", activeProject.videoClips.map { "${it.name} (${it.effectiveDurationMs}ms, ${it.filter.displayName})" }) }
            item { ExplorerSectionCard("Audio Tracks (${activeProject.audioTracks.size})", activeProject.audioTracks.map { "[${it.category}] ${it.name} (${it.durationMs / 1000}s)" }) }
            item { ExplorerSectionCard("Subtitles (${activeProject.subtitles.size})", activeProject.subtitles.take(12).map { "#${it.index}: ${it.text.take(60)}" }) }
            item { ExplorerSectionCard("Scenes (${activeProject.scenes.size})", activeProject.scenes.map { "Scene ${it.sceneNumber}: ${it.title} (${it.durationSec}s)" }) }
          }
        }

        DevToolTab.DIFF -> {
          val diffLines = remember(baseline, codeState.rawCode) {
            devViewModel.computeLineDiff(baseline, codeState.rawCode)
          }
          LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            item {
              Text("Diff Viewer (Baseline vs Current Buffer)", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
            }
            items(diffLines) { (prefix, line) ->
              val bg = when (prefix) {
                '+' -> MotionLabPrimary.copy(alpha = 0.22f)
                '-' -> MotionLabError.copy(alpha = 0.20f)
                else -> Color.Transparent
              }
              val fg = when (prefix) {
                '+' -> MotionLabAccent
                '-' -> MotionLabError
                else -> MotionLabTextSecondary
              }
              Text(
                text = "$prefix $line",
                color = fg,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth().background(bg).padding(horizontal = 6.dp, vertical = 1.dp)
              )
            }
          }
        }

        DevToolTab.CONSOLE -> {
          LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("Debug Console & Integration Diagnostics", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
            items(consoleLogs) { line ->
              Text(line, color = MotionLabTextMain, fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
            if (diagnostics.isNotEmpty()) {
              item { HorizontalDivider(color = MotionLabBorder, modifier = Modifier.padding(vertical = 6.dp)) }
              item { Text("Recent Network Diagnostics (${diagnostics.size})", color = MotionLabTextSecondary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp) }
              items(diagnostics.take(15), key = { it.id }) { d ->
                Text("[${d.source} HTTP ${d.httpStatus} ${d.latencyMs}ms] ${d.summary}", color = if (d.success) MotionLabAccent else MotionLabError, fontSize = 11.sp)
              }
            }
          }
        }

        DevToolTab.VERSIONS -> {
          LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
              Button(
                onClick = { viewModel.saveVersionSnapshot("Developer Tools checkpoint") },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
              ) { Text("Create Cloud Version Snapshot") }
            }
            items(versions, key = { it.versionId }) { ver ->
              Surface(shape = RoundedCornerShape(12.dp), color = MotionLabSurface, modifier = Modifier.fillMaxWidth().border(1.dp, MotionLabBorder, RoundedCornerShape(12.dp))) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text("v${ver.versionNumber} • ${ver.description}", color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text("${ver.clipCount} clips • ${ver.durationMs / 1000}s", color = MotionLabTextMuted, fontSize = 11.sp)
                  }
                  TextButton(onClick = { viewModel.restoreProjectVersion(ver) }) {
                    Text("Restore", color = MotionLabAccent, fontSize = 12.sp)
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ExplorerSectionCard(title: String, rows: List<String>) {
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MotionLabSurface,
    modifier = Modifier.fillMaxWidth().border(1.dp, MotionLabBorder, RoundedCornerShape(12.dp))
  ) {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Text(title, color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 13.sp)
      if (rows.isEmpty()) {
        Text("Empty", color = MotionLabTextMuted, fontSize = 11.sp)
      } else {
        rows.forEach { r -> Text("• $r", color = MotionLabTextSecondary, fontSize = 11.sp) }
      }
    }
  }
}
