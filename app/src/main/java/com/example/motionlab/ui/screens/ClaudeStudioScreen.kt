package com.example.motionlab.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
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
import com.example.motionlab.model.*
import com.example.motionlab.ui.theme.*
import com.example.motionlab.viewmodel.DeveloperViewModel
import com.example.motionlab.viewmodel.MotionLabViewModel
import com.example.motionlab.viewmodel.ScreenDestination

private val ClaudeAccent = Color(0xFFE07A5F)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClaudeStudioScreen(
  viewModel: MotionLabViewModel,
  devViewModel: DeveloperViewModel
) {
  val context = LocalContext.current
  val activeProject by viewModel.activeProject.collectAsState()
  val codeState by viewModel.codeBridgeState.collectAsState()
  val claudeMode by devViewModel.claudeMode.collectAsState()
  val aiProviders by devViewModel.aiProviders.collectAsState()
  val allMessages by devViewModel.chatMessages.collectAsState()
  val clipboardPreview by devViewModel.clipboardPreviewCode.collectAsState()
  val isBusy by devViewModel.isBusy.collectAsState()
  val busyLabel by devViewModel.busyLabel.collectAsState()
  val mcpServers by devViewModel.mcpServers.collectAsState()

  val anthropicProvider = aiProviders.firstOrNull { it.protocol == LlmProtocol.ANTHROPIC }
  val claudeThreadId = "claude_studio_main"
  val claudeMessages = remember(allMessages) { allMessages.filter { it.threadId == claudeThreadId } }

  var promptInput by remember { mutableStateOf("") }
  var selectedModel by remember(anthropicProvider) {
    mutableStateOf(anthropicProvider?.activeModel.orEmpty().ifBlank { "claude-sonnet-4-20250514" })
  }
  var showApiKeyDialog by remember { mutableStateOf(false) }
  var apiKeyDraft by remember { mutableStateOf("") }

  BackHandler { viewModel.navigateTo(ScreenDestination.DEVELOPER_MODE_HUB) }

  Scaffold(
    containerColor = MotionLabBackground,
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text("Claude Studio", color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
            Text(claudeMode.badge, color = ClaudeAccent, fontSize = 11.sp)
          }
        },
        navigationIcon = {
          IconButton(onClick = { viewModel.navigateTo(ScreenDestination.DEVELOPER_MODE_HUB) }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MotionLabTextMain)
          }
        },
        actions = {
          IconButton(
            onClick = { showApiKeyDialog = true },
            modifier = Modifier.testTag("claude_configure_key_btn")
          ) {
            Icon(Icons.Filled.VpnKey, contentDescription = "Configure Anthropic API Key", tint = MotionLabAccent)
          }
          IconButton(
            onClick = { viewModel.navigateTo(ScreenDestination.DEV_CODE_TOOLS) },
            modifier = Modifier.testTag("claude_open_code_tools")
          ) {
            Icon(Icons.Filled.Code, contentDescription = "Open Code Tools", tint = MotionLabTextMain)
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MotionLabBackground)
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
      // 1. Honest Mode Selector: Anthropic API vs Claude Code vs Claude.ai Workflow
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          ClaudeConnectionMode.entries.forEach { mode ->
            val selected = claudeMode == mode
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = if (selected) MotionLabElevated else MotionLabSurface,
              modifier = Modifier
                .weight(1f)
                .border(1.dp, if (selected) MotionLabAccent else MotionLabBorder, RoundedCornerShape(10.dp))
                .clickable { devViewModel.setClaudeMode(mode) }
                .testTag("claude_mode_${mode.name.lowercase()}")
            ) {
              Column(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
              ) {
                Text(
                  text = mode.displayName,
                  color = if (selected) MotionLabAccent else MotionLabTextSecondary,
                  fontWeight = FontWeight.SemiBold,
                  fontSize = 11.sp,
                  maxLines = 1
                )
              }
            }
          }
        }
      }

      // 2. Honest Capability & Connection Status Card
      item {
        val hasAnthropicKey = anthropicProvider != null && devViewModel.hasStoredKey(anthropicProvider.vaultKeyId)
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MotionLabSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MotionLabBorder, RoundedCornerShape(14.dp))
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Text(claudeMode.displayName, color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
              val statusColor = when (claudeMode) {
                ClaudeConnectionMode.ANTHROPIC_API ->
                  if (anthropicProvider?.connectionStatus == ConnectionStatus.CONNECTED) MotionLabAccent
                  else if (hasAnthropicKey) MotionLabWarning else MotionLabTextMuted
                ClaudeConnectionMode.CLAUDE_CODE_BRIDGE ->
                  if (mcpServers.any { it.connectionStatus == ConnectionStatus.CONNECTED }) MotionLabAccent else MotionLabWarning
                ClaudeConnectionMode.CLAUDE_AI_WORKFLOW -> MotionLabAccent
              }
              val statusLabel = when (claudeMode) {
                ClaudeConnectionMode.ANTHROPIC_API -> anthropicProvider?.connectionStatus?.label ?: "Not Configured"
                ClaudeConnectionMode.CLAUDE_CODE_BRIDGE -> "${mcpServers.count { it.connectionStatus == ConnectionStatus.CONNECTED }} MCP Connected"
                ClaudeConnectionMode.CLAUDE_AI_WORKFLOW -> "Clipboard Ready"
              }
              Text(statusLabel, color = statusColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }

            Text(claudeMode.explanation, color = MotionLabTextSecondary, fontSize = 12.sp, lineHeight = 16.sp)

            when (claudeMode) {
              ClaudeConnectionMode.ANTHROPIC_API -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                  OutlinedButton(
                    onClick = { showApiKeyDialog = true },
                    modifier = Modifier.weight(1f),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabBorder)
                  ) {
                    Text(if (hasAnthropicKey) "Key: ${devViewModel.getKeyMask(anthropicProvider!!.vaultKeyId)}" else "Set API Key", color = MotionLabTextMain, fontSize = 11.sp)
                  }
                  Button(
                    onClick = { anthropicProvider?.let { devViewModel.testAiProviderConnection(it.id) } },
                    enabled = !isBusy && anthropicProvider != null,
                    colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary),
                    modifier = Modifier.weight(1f).testTag("claude_test_connection_btn")
                  ) {
                    Text("Test API", fontSize = 12.sp)
                  }
                }
              }
              ClaudeConnectionMode.CLAUDE_CODE_BRIDGE -> {
                OutlinedButton(
                  onClick = { viewModel.navigateTo(ScreenDestination.MCP_INTEGRATIONS) },
                  modifier = Modifier.fillMaxWidth(),
                  border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabAccent.copy(alpha = 0.6f))
                ) {
                  Icon(Icons.Filled.Hub, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text("Configure Claude Code MCP Bridge Server", color = MotionLabAccent, fontSize = 12.sp)
                }
              }
              ClaudeConnectionMode.CLAUDE_AI_WORKFLOW -> {
                Text(
                  text = "Workflow: Export Context -> Paste into Claude.ai -> Copy Generated Code -> Tap 'Import from Clipboard' below to preview & validate.",
                  color = MotionLabTextMuted,
                  fontSize = 11.sp
                )
              }
            }
          }
        }
      }

      // 3. Bidirectional Code & Context Transfer Bar
      item {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MotionLabSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MotionLabBorder, RoundedCornerShape(14.dp))
        ) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
              text = "Bidirectional Project Bridge (${activeProject.title})",
              color = MotionLabAccent,
              fontWeight = FontWeight.SemiBold,
              fontSize = 12.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
              OutlinedButton(
                onClick = {
                  val packet = devViewModel.buildClaudeProjectContextPacket(activeProject, codeState.rawCode)
                  val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                  cm.setPrimaryClip(ClipData.newPlainText("MOTIONLAB Project Context", packet))
                  devViewModel.showBanner("Copied project context packet (${packet.length} chars) to clipboard.")
                },
                modifier = Modifier.weight(1f).testTag("claude_export_context_btn"),
                border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabBorder)
              ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Copy Context", color = MotionLabTextMain, fontSize = 11.sp)
              }

              OutlinedButton(
                onClick = {
                  val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                  val clipText = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                  if (clipText.isNullOrBlank()) {
                    devViewModel.showBanner("Clipboard is empty or Android denied clipboard read.")
                  } else {
                    devViewModel.setClipboardPreview(clipText)
                  }
                },
                modifier = Modifier.weight(1f).testTag("claude_import_clipboard_btn"),
                border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabAccent.copy(alpha = 0.5f))
              ) {
                Icon(Icons.Filled.ContentPaste, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Import Clipboard", color = MotionLabAccent, fontSize = 11.sp)
              }
            }
          }
        }
      }

      // 4. Live Anthropic API Code / Review Prompt Input
      item {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MotionLabSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MotionLabBorder, RoundedCornerShape(14.dp))
        ) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Text("Claude Code & Review Prompt", color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
              Text(selectedModel, color = MotionLabTextMuted, fontSize = 10.sp)
            }

            OutlinedTextField(
              value = promptInput,
              onValueChange = { promptInput = it },
              placeholder = { Text("Ask Claude or your active AI to generate JSON Video Spec, Remotion TSX, HTML5 Motion, or MoviePy video code...", fontSize = 12.sp) },
              minLines = 2,
              maxLines = 5,
              modifier = Modifier.fillMaxWidth().testTag("claude_prompt_input")
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
              Button(
                onClick = {
                  val hasAnthropicKey = anthropicProvider != null && devViewModel.hasStoredKey(anthropicProvider.vaultKeyId)
                  val effectiveProv = if (hasAnthropicKey) anthropicProvider!! else aiProviders.firstOrNull { it.id == viewModel.globalDefaultProviderId.value } ?: anthropicProvider
                  val providerId = effectiveProv?.id ?: "prov_firebase_gemini"
                  val modelToUse = if (hasAnthropicKey) selectedModel else effectiveProv?.activeModel.orEmpty().ifBlank { selectedModel }
                  val ctx = devViewModel.buildClaudeProjectContextPacket(activeProject, codeState.rawCode)
                  devViewModel.sendExternalAgentMessage(
                    threadId = claudeThreadId,
                    providerId = providerId,
                    modelId = modelToUse,
                    systemPrompt = "You are Claude Artifact Video Engine inside MOTIONLAB AI Studio. Generate clean, sandbox-safe ${codeState.framework.displayName} (${codeState.framework.language}) video compositions with scenes, headlineText, voiceoverScript, and durationSec without shell, OS, or network calls.",
                    userText = promptInput,
                    projectContextSummary = ctx,
                    taskType = "Claude Studio Code-to-Video"
                  )
                  promptInput = ""
                },
                enabled = !isBusy && promptInput.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary),
                modifier = Modifier.weight(1f).testTag("claude_send_button")
              ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (isBusy) busyLabel.ifBlank { "Running..." } else "Generate Code Artifact", fontSize = 12.sp)
              }

              OutlinedButton(
                onClick = {
                  viewModel.generateVideoCodeWithAi(promptInput, autoCompile = true)
                  promptInput = ""
                },
                enabled = !isBusy && !codeState.isCompiling && promptInput.trim().length >= 3,
                modifier = Modifier.weight(1f).testTag("claude_direct_build_video_btn"),
                border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabAccent)
              ) {
                Icon(Icons.Filled.MovieCreation, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Code -> Video", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
              }
            }
          }
        }
      }

      // 5. Active Code Sandbox Validation, Build & Repair Bridge
      item {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MotionLabSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MotionLabBorder, RoundedCornerShape(14.dp))
        ) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Text("Active Code Buffer (${codeState.rawCode.lines().size} lines)", color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
              TextButton(
                onClick = { viewModel.navigateTo(ScreenDestination.AI_CODE_BRIDGE) },
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
              ) {
                Text("Open Full Code Bridge ->", color = MotionLabAccent, fontSize = 11.sp)
              }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
              listOf(CodeFramework.JSON_VIDEO_SPEC, CodeFramework.REMOTION_REACT, CodeFramework.HTML5_CANVAS_MOTION, CodeFramework.MOVIEPY_PYTHON).forEach { fw ->
                FilterChip(
                  selected = codeState.framework == fw,
                  onClick = { viewModel.loadCodeBridgeSample(fw) },
                  label = { Text(fw.displayName.substringBefore(" ("), fontSize = 10.sp) }
                )
              }
            }
            Surface(shape = RoundedCornerShape(10.dp), color = MotionLabBackground, modifier = Modifier.fillMaxWidth()) {
              Text(
                text = codeState.rawCode.take(420),
                color = MotionLabAccent,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier.padding(10.dp)
              )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
              Button(
                onClick = { viewModel.compileCodeBridgeComposition() },
                enabled = !codeState.isCompiling,
                colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary),
                modifier = Modifier.weight(1f).testTag("claude_validate_compile_btn")
              ) {
                Text(if (codeState.isCompiling) "Compiling..." else "Compile Timeline", fontSize = 12.sp)
              }
              Button(
                onClick = { viewModel.compileCodeAndOpenMp4Export() },
                enabled = !codeState.isCompiling,
                colors = ButtonDefaults.buttonColors(containerColor = MotionLabAccent, contentColor = Color(0xFF062019)),
                modifier = Modifier.weight(1f).testTag("claude_render_mp4_btn")
              ) {
                Text("Render MP4 Video", fontWeight = FontWeight.Bold, fontSize = 12.sp)
              }
            }
            codeState.validation?.let { v ->
              Text(
                text = if (v.isValid) "Sandbox Passed (${v.detectedDurationSec}s @ ${v.detectedFps}fps)" else (v.error ?: "Validation failed"),
                color = if (v.isValid) MotionLabAccent else MotionLabError,
                fontSize = 11.sp
              )
            }
          }
        }
      }

      // 6. Claude Conversation & Task History
      item {
        Text("Claude Conversation History (${claudeMessages.size})", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
      }

      if (claudeMessages.isEmpty()) {
        item {
          Surface(shape = RoundedCornerShape(12.dp), color = MotionLabSurface, modifier = Modifier.fillMaxWidth()) {
            Text(
              text = "No Claude Studio runs yet. Configure your Anthropic API key above or import copied code from Claude.ai via Clipboard.",
              color = MotionLabTextMuted,
              fontSize = 12.sp,
              modifier = Modifier.padding(14.dp)
            )
          }
        }
      } else {
        items(claudeMessages.reversed(), key = { it.id }) { msg ->
          val isUser = msg.role == "user"
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (isUser) MotionLabElevated else MotionLabSurface,
            modifier = Modifier
              .fillMaxWidth()
              .border(1.dp, if (msg.isError) MotionLabError else MotionLabBorder, RoundedCornerShape(14.dp))
          ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                  text = if (isUser) "You" else "${msg.providerName} • ${msg.modelId}",
                  color = if (isUser) MotionLabAccent else ClaudeAccent,
                  fontWeight = FontWeight.Bold,
                  fontSize = 11.sp
                )
                if (msg.latencyMs > 0L) {
                  Text("${msg.latencyMs}ms ${msg.tokenUsage}", color = MotionLabTextMuted, fontSize = 10.sp)
                }
              }
              Text(msg.content, color = if (msg.isError) MotionLabError else MotionLabTextMain, fontSize = 12.sp)
              if (!isUser && !msg.isError) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  TextButton(onClick = {
                    val extracted = devViewModel.extractFirstCodeBlock(msg.content)
                    viewModel.sendCodeToBridgeAndCompile(extracted)
                  }) {
                    Text("Compile to Video", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                  }
                  TextButton(onClick = {
                    val extracted = devViewModel.extractFirstCodeBlock(msg.content)
                    viewModel.updateCodeBridgeInput(extracted)
                    devViewModel.showBanner("Loaded output into Code Buffer.")
                  }) {
                    Text("Load in Buffer", color = MotionLabTextMain, fontSize = 11.sp)
                  }
                  TextButton(onClick = {
                    viewModel.transferAgentOutputAsSubtitles(msg.content, speaker = "Claude")
                  }) {
                    Text("As Subtitles", color = MotionLabTextSecondary, fontSize = 11.sp)
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  // Clipboard Import Preview Dialog (Mandatory before accepting clipboard code)
  clipboardPreview?.let { previewText ->
    val staticCheck = remember(previewText) {
      viewModel.codeBridge.validateCodeStatic(previewText, codeState.framework)
    }
    AlertDialog(
      onDismissRequest = { devViewModel.setClipboardPreview(null) },
      containerColor = MotionLabSurface,
      title = { Text("Preview Clipboard Code Import", color = MotionLabTextMain, fontWeight = FontWeight.Bold) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            text = if (staticCheck.securityCheckPassed) "Static Sandbox: Safe to import (${previewText.lines().size} lines)" else (staticCheck.error ?: "Sandbox warning"),
            color = if (staticCheck.securityCheckPassed) MotionLabAccent else MotionLabError,
            fontSize = 12.sp
          )
          Surface(shape = RoundedCornerShape(8.dp), color = MotionLabBackground, modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp)) {
            Text(
              text = previewText.take(1500),
              color = MotionLabTextMain,
              fontFamily = FontFamily.Monospace,
              fontSize = 11.sp,
              modifier = Modifier.padding(8.dp)
            )
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            viewModel.updateCodeBridgeInput(previewText)
            devViewModel.setClipboardPreview(null)
            devViewModel.showBanner("Accepted clipboard code into active Code Buffer.")
          },
          colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
        ) { Text("Accept & Load") }
      },
      dismissButton = {
        TextButton(onClick = { devViewModel.setClipboardPreview(null) }) {
          Text("Cancel", color = MotionLabTextSecondary)
        }
      }
    )
  }

  // Anthropic API Key Dialog
  if (showApiKeyDialog && anthropicProvider != null) {
    AlertDialog(
      onDismissRequest = { showApiKeyDialog = false },
      containerColor = MotionLabSurface,
      title = { Text("Anthropic API Key", color = MotionLabTextMain, fontWeight = FontWeight.Bold) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Stored encrypted locally in Android Keystore. Never synced to Firestore.", color = MotionLabTextSecondary, fontSize = 11.sp)
          OutlinedTextField(
            value = apiKeyDraft,
            onValueChange = { apiKeyDraft = it },
            label = { Text("x-api-key (sk-ant-...)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            devViewModel.saveVaultApiKey(anthropicProvider.vaultKeyId, apiKeyDraft, anthropicProvider.name)
            apiKeyDraft = ""
            showApiKeyDialog = false
          },
          colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
        ) { Text("Encrypt & Save") }
      },
      dismissButton = {
        TextButton(onClick = { showApiKeyDialog = false }) { Text("Cancel", color = MotionLabTextSecondary) }
      }
    )
  }
}
