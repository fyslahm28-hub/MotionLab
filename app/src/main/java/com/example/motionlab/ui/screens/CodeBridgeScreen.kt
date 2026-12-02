package com.example.motionlab.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.motionlab.model.CodeFramework
import com.example.motionlab.ui.theme.*
import com.example.motionlab.viewmodel.MotionLabViewModel
import com.example.motionlab.viewmodel.ScreenDestination

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodeBridgeScreen(
  viewModel: MotionLabViewModel
) {
  val state by viewModel.codeBridgeState.collectAsState()
  val aiProviders by viewModel.aiProviders.collectAsState()
  val globalDefaultId by viewModel.globalDefaultProviderId.collectAsState()
  val activeProviderLabel = remember(aiProviders, globalDefaultId) { viewModel.activeAiProviderLabel() }
  var videoCodePrompt by remember { mutableStateOf("") }

  BackHandler { viewModel.navigateTo(ScreenDestination.HOME) }

  Scaffold(
    containerColor = MotionLabBackground,
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text("AI Code Bridge", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text("Active AI: $activeProviderLabel", color = MotionLabAccent, fontSize = 10.sp)
          }
        },
        navigationIcon = {
          IconButton(onClick = { viewModel.navigateTo(ScreenDestination.HOME) }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MotionLabTextMain)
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
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      if (aiProviders.isNotEmpty()) {
        item {
          Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            aiProviders.filter { it.enabled }.forEach { prov ->
              FilterChip(
                selected = prov.id == globalDefaultId,
                onClick = { viewModel.selectGlobalAiProvider(prov.id) },
                label = { Text(prov.name.substringBefore(" ("), fontSize = 11.sp) }
              )
            }
          }
        }
      }

      item {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          CodeFramework.entries.forEach { fw ->
            FilterChip(
              selected = state.framework == fw,
              onClick = { viewModel.loadCodeBridgeSample(fw) },
              label = { Text(fw.displayName.substringBefore(" ("), fontSize = 11.sp) }
            )
          }
        }
      }

      item {
        Surface(
          shape = RoundedCornerShape(16.dp),
          color = MotionLabSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MotionLabAccent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
        ) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Create Video with Code (AI Generator)", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            OutlinedTextField(
              value = videoCodePrompt,
              onValueChange = { videoCodePrompt = it },
              placeholder = { Text("Describe the video (e.g. 15s tech launch intro with kinetic titles)...", fontSize = 12.sp) },
              minLines = 2,
              maxLines = 4,
              enabled = !state.isCompiling,
              modifier = Modifier.fillMaxWidth().testTag("code_bridge_ai_prompt")
            )
            Button(
              onClick = { viewModel.generateVideoCodeWithAi(videoCodePrompt, autoCompile = true) },
              enabled = !state.isCompiling && videoCodePrompt.trim().length >= 3,
              modifier = Modifier.fillMaxWidth().testTag("code_bridge_generate_video_btn"),
              colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
            ) {
              Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Generate Code & Build Video", fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
          }
        }
      }

      item {
        Surface(
          shape = RoundedCornerShape(16.dp),
          color = MotionLabSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MotionLabBorder, RoundedCornerShape(16.dp))
        ) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Composition Source (${state.framework.language})", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            OutlinedTextField(
              value = state.rawCode,
              onValueChange = { viewModel.updateCodeBridgeInput(it) },
              minLines = 10,
              maxLines = 18,
              textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("code_bridge_editor")
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
              Button(
                onClick = { viewModel.compileCodeBridgeComposition() },
                enabled = !state.isCompiling,
                modifier = Modifier.weight(1.2f).testTag("compile_code_button"),
                colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
              ) {
                if (state.isCompiling) {
                  CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Compiling...")
                } else {
                  Icon(Icons.Filled.PlayArrow, contentDescription = null)
                  Spacer(modifier = Modifier.width(4.dp))
                  Text("Validate & Compile")
                }
              }

              OutlinedButton(
                onClick = {
                  val errCtx = state.validation?.error ?: "Review composition code for syntax or timeline improvements"
                  viewModel.requestDeveloperCompanionRepair(errCtx)
                },
                enabled = !state.isCompiling,
                modifier = Modifier.weight(1f)
              ) {
                Icon(Icons.Filled.Build, contentDescription = null, tint = MotionLabGold, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("AI Repair", color = MotionLabGold, fontSize = 12.sp)
              }
            }

            Text(
              text = "Security Sandbox blocks shell/OS/network execution. Code is structurally compiled via your active AI provider into native editable MOTIONLAB AI timelines.",
              color = MotionLabTextMuted,
              fontSize = 10.sp,
              lineHeight = 14.sp
            )
          }
        }
      }

      // Validation / Compilation Result
      state.validation?.let { v ->
        item {
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = MotionLabSurface,
            modifier = Modifier
              .fillMaxWidth()
              .border(1.dp, if (v.isValid) MotionLabAccent else MotionLabError, RoundedCornerShape(14.dp))
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                text = if (v.isValid) "Sandbox Passed • Compiled Successfully" else "Sandbox / Compilation Issue",
                color = if (v.isValid) MotionLabAccent else MotionLabError,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
              )
              if (v.error != null) {
                Text(v.error, color = MotionLabError, fontSize = 12.sp)
              } else {
                Text("Duration: ${v.detectedDurationSec}s • ${v.detectedFps} FPS • Tracks: ${v.detectedTracks.joinToString()}", color = MotionLabTextSecondary, fontSize = 11.sp)
              }
              v.warnings.forEach { w ->
                Text("• $w", color = MotionLabTextMuted, fontSize = 11.sp)
              }
              if (state.isCompiled && state.compiledProject != null) {
                Button(
                  onClick = { viewModel.navigateTo(ScreenDestination.EDITOR) },
                  modifier = Modifier.fillMaxWidth(),
                  colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
                ) {
                  Text("Open Compiled Timeline in Editor")
                }
              }
            }
          }
        }
      }

      // Separate AI Developer Companion Repair Proposal (Requires explicit approval)
      state.repairProposal?.let { proposal ->
        item {
          Surface(
            shape = RoundedCornerShape(16.dp),
            color = MotionLabElevated,
            modifier = Modifier
              .fillMaxWidth()
              .border(1.dp, MotionLabGold.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.AutoFixHigh, contentDescription = null, tint = MotionLabGold)
                Spacer(modifier = Modifier.width(6.dp))
                Text("AI Developer Companion Proposal", color = MotionLabGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
              }
              Text(proposal.issueTitle, color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 13.sp)
              Text("Root Cause: ${proposal.rootCause}", color = MotionLabTextSecondary, fontSize = 12.sp)
              Text("Explanation: ${proposal.explanation}", color = MotionLabTextMuted, fontSize = 11.sp)
              Surface(shape = RoundedCornerShape(8.dp), color = MotionLabBackground, modifier = Modifier.fillMaxWidth()) {
                Text(
                  text = proposal.suggestedPatch,
                  color = MotionLabAccent,
                  fontFamily = FontFamily.Monospace,
                  fontSize = 11.sp,
                  modifier = Modifier.padding(10.dp)
                )
              }
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                  onClick = { viewModel.approveRepairPatch() },
                  modifier = Modifier.weight(1f),
                  colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
                ) { Text("Approve & Apply Patch") }
                OutlinedButton(
                  onClick = { viewModel.dismissRepairPatch() },
                  modifier = Modifier.weight(0.7f)
                ) { Text("Reject", color = MotionLabTextSecondary) }
              }
            }
          }
        }
      }
    }
  }
}
