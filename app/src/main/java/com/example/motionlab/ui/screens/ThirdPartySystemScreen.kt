package com.example.motionlab.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.motionlab.model.*
import com.example.motionlab.service.MediaImportHelper
import com.example.motionlab.ui.theme.*
import com.example.motionlab.viewmodel.DeveloperViewModel
import com.example.motionlab.viewmodel.MotionLabViewModel
import com.example.motionlab.viewmodel.ScreenDestination
import kotlinx.coroutines.launch
import java.util.UUID

private enum class ThirdPartyTab(val label: String) {
  AGENTS("Agents"),
  PROVIDERS("Providers"),
  VOICE_API("Voice API"),
  MCP("MCP"),
  PERMISSIONS("Permissions"),
  USAGE("Usage")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThirdPartySystemScreen(
  viewModel: MotionLabViewModel,
  devViewModel: DeveloperViewModel
) {
  var activeTab by remember { mutableStateOf(ThirdPartyTab.AGENTS) }
  val activeExternalAgentId by devViewModel.activeExternalAgentId.collectAsState()
  val externalAgents by devViewModel.externalAgents.collectAsState()

  val activeChatAgent = externalAgents.firstOrNull { it.id == activeExternalAgentId }

  if (activeChatAgent != null) {
    ExternalAgentChatView(
      agent = activeChatAgent,
      viewModel = viewModel,
      devViewModel = devViewModel,
      onBack = { devViewModel.selectExternalAgent(null) }
    )
    return
  }

  BackHandler { viewModel.navigateTo(ScreenDestination.DEVELOPER_MODE_HUB) }

  Scaffold(
    containerColor = MotionLabBackground,
    topBar = {
      TopAppBar(
        title = { Text("Third-Party System", color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 18.sp) },
        navigationIcon = {
          IconButton(onClick = { viewModel.navigateTo(ScreenDestination.DEVELOPER_MODE_HUB) }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MotionLabTextMain)
          }
        },
        actions = {
          IconButton(onClick = { viewModel.navigateTo(ScreenDestination.API_KEY_MANAGEMENT) }) {
            Icon(Icons.Filled.VpnKey, contentDescription = "API Keys", tint = MotionLabAccent)
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MotionLabBackground)
      )
    }
  ) { padding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding)
    ) {
      // Clean emerald underline tabs matching reference image
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .horizontalScroll(rememberScrollState())
          .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
      ) {
        ThirdPartyTab.entries.forEach { tab ->
          val selected = activeTab == tab
          Column(
            modifier = Modifier
              .clickable { activeTab = tab }
              .padding(horizontal = 10.dp, vertical = 10.dp)
              .testTag("tp_tab_${tab.name.lowercase()}"),
            horizontalAlignment = Alignment.CenterHorizontally
          ) {
            Text(
              text = tab.label,
              color = if (selected) MotionLabAccent else MotionLabTextSecondary,
              fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
              fontSize = 13.sp
            )
            Spacer(modifier = Modifier.height(6.dp))
            Box(
              modifier = Modifier
                .width(38.dp)
                .height(2.5.dp)
                .background(if (selected) MotionLabAccent else Color.Transparent, RoundedCornerShape(2.dp))
            )
          }
        }
      }
      HorizontalDivider(color = MotionLabBorder, thickness = 0.7.dp)

      when (activeTab) {
        ThirdPartyTab.AGENTS -> ThirdPartyAgentsTab(devViewModel)
        ThirdPartyTab.PROVIDERS -> ThirdPartyProvidersTab(devViewModel)
        ThirdPartyTab.VOICE_API -> ThirdPartyVoiceApiTab(viewModel, devViewModel)
        ThirdPartyTab.MCP -> ThirdPartyMcpQuickTab(viewModel, devViewModel)
        ThirdPartyTab.PERMISSIONS -> ThirdPartyPermissionsTab(devViewModel)
        ThirdPartyTab.USAGE -> ThirdPartyUsageDiagnosticsTab(devViewModel)
      }
    }
  }
}

@Composable
private fun ThirdPartyAgentsTab(devViewModel: DeveloperViewModel) {
  val agents by devViewModel.externalAgents.collectAsState()
  val providers by devViewModel.aiProviders.collectAsState()
  var showAddDialog by remember { mutableStateOf(false) }

  LazyColumn(
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    // Reference Welcome Card + "+ Add New Agent" CTA
    item {
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = MotionLabSurface,
        modifier = Modifier
          .fillMaxWidth()
          .border(1.dp, MotionLabBorder, RoundedCornerShape(16.dp))
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
              modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MotionLabElevated),
              contentAlignment = Alignment.Center
            ) {
              Icon(Icons.Filled.SmartToy, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(26.dp))
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
              Text("Welcome to Third-Party System!", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 15.sp)
              Text("Connect with external AI agents and chat independently.", color = MotionLabTextSecondary, fontSize = 12.sp)
            }
          }
          Button(
            onClick = { showAddDialog = true },
            modifier = Modifier.fillMaxWidth().height(46.dp).testTag("tp_add_agent_btn"),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
          ) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Add New Agent", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
          }
        }
      }
    }

    item {
      Text("Connected Agents (${agents.size})", color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }

    items(agents, key = { it.id }) { agent ->
      val prov = providers.firstOrNull { it.id == agent.providerId }
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MotionLabSurface,
        modifier = Modifier
          .fillMaxWidth()
          .border(1.dp, MotionLabBorder, RoundedCornerShape(14.dp))
          .clickable { devViewModel.selectExternalAgent(agent.id) }
          .testTag("ext_agent_card_${agent.id}")
      ) {
        Row(
          modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Box(
            modifier = Modifier
              .size(40.dp)
              .clip(RoundedCornerShape(10.dp))
              .background(MotionLabElevated),
            contentAlignment = Alignment.Center
          ) {
            Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(20.dp))
          }
          Spacer(modifier = Modifier.width(12.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text(agent.name, color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(
              text = "${agent.modelId.ifBlank { prov?.activeModel ?: "Select model" }} • ${prov?.connectionStatus?.label ?: "Unlinked"}",
              color = MotionLabTextSecondary,
              fontSize = 11.sp,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
          Switch(
            checked = agent.enabled,
            onCheckedChange = { devViewModel.toggleExternalAgentEnabled(agent.id, it) },
            colors = SwitchDefaults.colors(checkedThumbColor = MotionLabAccent, checkedTrackColor = MotionLabPrimary)
          )
          IconButton(onClick = { devViewModel.deleteExternalAgent(agent.id) }) {
            Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove Agent", tint = MotionLabTextMuted, modifier = Modifier.size(18.dp))
          }
        }
      }
    }
  }

  if (showAddDialog) {
    var name by remember { mutableStateOf("") }
    var selectedProvId by remember { mutableStateOf(providers.firstOrNull()?.id.orEmpty()) }
    val selProv = providers.firstOrNull { it.id == selectedProvId }
    var modelId by remember(selProv) { mutableStateOf(selProv?.activeModel.orEmpty()) }
    var systemPrompt by remember { mutableStateOf("You are an AI video & software assistant connected to MOTIONLAB AI.") }

    AlertDialog(
      onDismissRequest = { showAddDialog = false },
      containerColor = MotionLabSurface,
      title = { Text("Add External Agent", color = MotionLabTextMain, fontWeight = FontWeight.Bold) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Agent Name") }, singleLine = true)
          Text("Assign Provider:", color = MotionLabTextSecondary, fontSize = 11.sp)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            providers.forEach { p ->
              FilterChip(
                selected = selectedProvId == p.id,
                onClick = { selectedProvId = p.id },
                label = { Text(p.name.substringBefore(" ("), fontSize = 10.sp) }
              )
            }
          }
          OutlinedTextField(value = modelId, onValueChange = { modelId = it }, label = { Text("Model ID") }, singleLine = true)
          OutlinedTextField(value = systemPrompt, onValueChange = { systemPrompt = it }, label = { Text("System Prompt") }, maxLines = 3)
        }
      },
      confirmButton = {
        Button(
          onClick = {
            if (name.isNotBlank() && selectedProvId.isNotBlank()) {
              devViewModel.upsertExternalAgent(
                ExternalConnectedAgent(
                  id = "ext_ag_${UUID.randomUUID().toString().take(8)}",
                  name = name.trim(),
                  subtitle = modelId.ifBlank { selProv?.name ?: "External" },
                  providerId = selectedProvId,
                  modelId = modelId.trim(),
                  systemPrompt = systemPrompt.trim()
                )
              )
              showAddDialog = false
            }
          },
          colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
        ) { Text("Save Agent") }
      },
      dismissButton = {
        TextButton(onClick = { showAddDialog = false }) { Text("Cancel", color = MotionLabTextSecondary) }
      }
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExternalAgentChatView(
  agent: ExternalConnectedAgent,
  viewModel: MotionLabViewModel,
  devViewModel: DeveloperViewModel,
  onBack: () -> Unit
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val projects by viewModel.projects.collectAsState()
  val activeProject by viewModel.activeProject.collectAsState()
  val providers by devViewModel.aiProviders.collectAsState()
  val allMessages by devViewModel.chatMessages.collectAsState()
  val isBusy by devViewModel.isBusy.collectAsState()

  var selectedProjectId by remember { mutableStateOf(activeProject.id) }
  var selectedProviderId by remember { mutableStateOf(agent.providerId) }
  val curProvider = providers.firstOrNull { it.id == selectedProviderId } ?: providers.first()
  var selectedModel by remember(curProvider) { mutableStateOf(agent.modelId.ifBlank { curProvider.activeModel }) }
  var selectedTask by remember { mutableStateOf(agent.defaultTask) }
  var inputText by remember { mutableStateOf("") }
  var attachedName by remember { mutableStateOf("") }
  var attachedBody by remember { mutableStateOf("") }

  val threadId = "thread_${agent.id}"
  val messages = remember(allMessages, threadId) { allMessages.filter { it.threadId == threadId } }
  val selectedProject = projects.firstOrNull { it.id == selectedProjectId } ?: activeProject

  val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
    if (uri != null) {
      scope.launch {
        val read = MediaImportHelper.readTextFromUri(context, uri)
        if (read.isSuccess) {
          attachedName = uri.lastPathSegment?.substringAfterLast('/') ?: "attached_file.txt"
          attachedBody = read.getOrThrow().take(8000)
          devViewModel.showBanner("Attached '$attachedName' (${attachedBody.length} chars)")
        }
      }
    }
  }

  BackHandler { onBack() }

  Scaffold(
    containerColor = MotionLabBackground,
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(agent.name, color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text(
              text = "${selectedModel.ifBlank { curProvider.name }} • ${curProvider.connectionStatus.label}",
              color = if (curProvider.connectionStatus == ConnectionStatus.CONNECTED) MotionLabAccent else MotionLabTextSecondary,
              fontSize = 11.sp
            )
          }
        },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MotionLabTextMain)
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MotionLabBackground)
      )
    },
    bottomBar = {
      Surface(color = MotionLabSurface, modifier = Modifier.fillMaxWidth().border(0.5.dp, MotionLabBorder)) {
        Column(modifier = Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
          if (attachedName.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Icon(Icons.Filled.AttachFile, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(14.dp))
              Text(attachedName, color = MotionLabAccent, fontSize = 11.sp, modifier = Modifier.weight(1f))
              TextButton(onClick = { attachedName = ""; attachedBody = "" }) {
                Text("Remove", color = MotionLabError, fontSize = 10.sp)
              }
            }
          }
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (curProvider.supportsFileAttachments) {
              IconButton(
                onClick = { filePicker.launch(arrayOf("text/*", "application/json", "*/*")) },
                modifier = Modifier.size(44.dp)
              ) {
                Icon(Icons.Filled.AttachFile, contentDescription = "Attach File", tint = MotionLabTextSecondary)
              }
            }
            OutlinedTextField(
              value = inputText,
              onValueChange = { inputText = it },
              placeholder = { Text("Type a message...", fontSize = 13.sp) },
              singleLine = true,
              shape = RoundedCornerShape(22.dp),
              modifier = Modifier.weight(1f).testTag("agent_chat_input")
            )
            IconButton(
              onClick = {
                val ctx = "Project: ${selectedProject.title} (${selectedProject.aspectRatio.label}, ${selectedProject.durationMs / 1000}s, ${selectedProject.videoClips.size} clips)"
                devViewModel.sendExternalAgentMessage(
                  threadId = threadId,
                  providerId = curProvider.id,
                  modelId = selectedModel,
                  systemPrompt = agent.systemPrompt,
                  userText = inputText,
                  projectContextSummary = ctx,
                  taskType = selectedTask,
                  attachmentName = attachedName,
                  attachmentContent = attachedBody
                )
                inputText = ""
                attachedName = ""
                attachedBody = ""
              },
              enabled = !isBusy && inputText.isNotBlank(),
              modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(MotionLabPrimary)
                .testTag("agent_chat_send")
            ) {
              Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Run Agent", tint = Color.White, modifier = Modifier.size(18.dp))
            }
          }
        }
      }
    }
  ) { padding ->
    Column(modifier = Modifier.fillMaxSize().padding(padding)) {
      // Compact Context Bar: Project, Provider, Task
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .horizontalScroll(rememberScrollState())
          .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        FilterChip(
          selected = true,
          onClick = {
            val nextIdx = (projects.indexOfFirst { it.id == selectedProjectId } + 1) % projects.size.coerceAtLeast(1)
            projects.getOrNull(nextIdx)?.let { selectedProjectId = it.id }
          },
          label = { Text("Project: ${selectedProject.title.take(16)}", fontSize = 10.sp) }
        )
        listOf("Script & Storyboard", "Code Generation", "Subtitles", "Review").forEach { task ->
          FilterChip(
            selected = selectedTask == task,
            onClick = { selectedTask = task },
            label = { Text(task, fontSize = 10.sp) }
          )
        }
      }

      // Suggested prompts strip when empty
      if (messages.isEmpty()) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          listOf(
            "একটি ছোট ভিডিওর জন্য স্ক্রিপ্ট দাও।",
            "Write a 30s YouTube Shorts hook",
            "Generate a Remotion title sequence"
          ).forEach { suggestion ->
            AssistChip(
              onClick = { inputText = suggestion },
              label = { Text(suggestion, fontSize = 11.sp, color = MotionLabTextMain) }
            )
          }
        }
      }

      LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        items(messages, key = { it.id }) { msg ->
          val isUser = msg.role == "user"
          Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
          ) {
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = if (isUser) MotionLabPrimary.copy(alpha = 0.85f) else MotionLabSurface,
              modifier = Modifier
                .widthIn(max = 310.dp)
                .border(1.dp, if (msg.isError) MotionLabError else MotionLabBorder, RoundedCornerShape(14.dp))
            ) {
              Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (msg.attachmentName.isNotBlank()) {
                  Text("File: ${msg.attachmentName}", color = MotionLabAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
                Text(msg.content, color = if (msg.isError) MotionLabError else MotionLabTextMain, fontSize = 13.sp, lineHeight = 18.sp)
                if (!isUser && !msg.isError) {
                  Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                  ) {
                    Text(
                      text = "Use as Subtitles",
                      color = MotionLabAccent,
                      fontSize = 11.sp,
                      fontWeight = FontWeight.SemiBold,
                      modifier = Modifier.clickable { viewModel.transferAgentOutputAsSubtitles(msg.content, agent.name) }
                    )
                    Text(
                      text = "Build Video from Code",
                      color = MotionLabGold,
                      fontSize = 11.sp,
                      fontWeight = FontWeight.SemiBold,
                      modifier = Modifier.clickable {
                        val code = devViewModel.extractFirstCodeBlock(msg.content)
                        devViewModel.selectExternalAgent(null)
                        viewModel.sendCodeToBridgeAndCompile(code)
                      }
                    )
                    Text(
                      text = "Send to Code",
                      color = MotionLabTextSecondary,
                      fontSize = 11.sp,
                      modifier = Modifier.clickable {
                        viewModel.updateCodeBridgeInput(devViewModel.extractFirstCodeBlock(msg.content))
                        devViewModel.showBanner("Sent agent code to Code Bridge.")
                      }
                    )
                  }
                }
              }
            }
          }
        }
        if (isBusy) {
          item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MotionLabAccent)
              Text("${agent.name} is generating response...", color = MotionLabTextSecondary, fontSize = 12.sp)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ThirdPartyProvidersTab(devViewModel: DeveloperViewModel) {
  val providers by devViewModel.aiProviders.collectAsState()
  val vaultEntries by devViewModel.vaultEntries.collectAsState()
  val globalDefaultId by devViewModel.globalDefaultProviderId.collectAsState()
  val isBusy by devViewModel.isBusy.collectAsState()
  var showAddProvider by remember { mutableStateOf(false) }
  var editTarget by remember { mutableStateOf<ExternalAiProvider?>(null) }
  var deleteProviderTarget by remember { mutableStateOf<ExternalAiProvider?>(null) }
  var manualModelTarget by remember { mutableStateOf<ExternalAiProvider?>(null) }
  var manualModelInput by remember { mutableStateOf("") }

  LazyColumn(
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    item {
      Button(
        onClick = { showAddProvider = true },
        modifier = Modifier.fillMaxWidth().height(46.dp).testTag("tp_add_provider_btn"),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
      ) {
        Icon(Icons.Filled.Add, contentDescription = null)
        Spacer(modifier = Modifier.width(6.dp))
        Text("Add AI Provider (Popular or Custom)", fontWeight = FontWeight.SemiBold)
      }
    }

    items(providers, key = { it.id }) { p ->
      val isGlobalDefault = p.id == globalDefaultId
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MotionLabSurface,
        modifier = Modifier
          .fillMaxWidth()
          .border(
            1.dp,
            if (isGlobalDefault) MotionLabAccent else MotionLabBorder,
            RoundedCornerShape(14.dp)
          )
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(p.name, color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                if (isGlobalDefault) {
                  Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MotionLabAccent.copy(alpha = 0.2f)
                  ) {
                    Text(
                      text = "ACTIVE EVERYWHERE",
                      color = MotionLabAccent,
                      fontSize = 9.sp,
                      fontWeight = FontWeight.Bold,
                      modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                  }
                }
              }
              Text("${p.protocol.displayName} • ${p.connectionStatus.label}", color = if (p.connectionStatus == ConnectionStatus.CONNECTED) MotionLabAccent else MotionLabTextSecondary, fontSize = 11.sp)
            }
            Switch(
              checked = p.enabled,
              onCheckedChange = { devViewModel.toggleAiProviderEnabled(p.id, it) },
              colors = SwitchDefaults.colors(checkedThumbColor = MotionLabAccent, checkedTrackColor = MotionLabPrimary)
            )
          }

          Text("Endpoint: ${p.baseUrl}", color = MotionLabTextMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
          if (!p.isBuiltIn && p.authMethod != AuthMethod.NONE) {
            val keySaved = remember(vaultEntries, p.vaultKeyId) { devViewModel.hasStoredKey(p.vaultKeyId) }
            val keyMask = remember(vaultEntries, p.vaultKeyId) { devViewModel.getKeyMask(p.vaultKeyId) }
            Text(
              text = if (keySaved) "API Key Saved Permanently ($keyMask)" else "API Key not set — tap Edit (pencil) to save permanently",
              color = if (keySaved) MotionLabAccent else MotionLabWarning,
              fontSize = 11.sp
            )
          }
          Text(
            text = if (p.allModels.isEmpty()) "Models (0): Tap Test & Discover to fetch from /v1/models"
            else "Models (${p.allModels.size}) • Active: ${p.activeModel}",
            color = MotionLabTextSecondary,
            fontSize = 11.sp
          )
          if (p.allModels.isNotEmpty()) {
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              p.allModels.take(12).forEach { modelId ->
                FilterChip(
                  selected = p.activeModel == modelId,
                  onClick = { devViewModel.selectAiProviderModel(p.id, modelId) },
                  label = { Text(modelId, fontSize = 10.sp) }
                )
              }
            }
          }
          if (p.lastError.isNotBlank()) {
            Text(p.lastError, color = MotionLabError, fontSize = 11.sp)
          }

          Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
              onClick = { devViewModel.setGlobalDefaultProvider(p.id, applyToAllAgents = true) },
              enabled = !isBusy && p.enabled && !isGlobalDefault,
              modifier = Modifier.weight(1f).height(36.dp).testTag("use_everywhere_${p.id}"),
              shape = RoundedCornerShape(10.dp),
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
              colors = ButtonDefaults.buttonColors(
                containerColor = if (isGlobalDefault) MotionLabElevated else MotionLabPrimary
              )
            ) {
              Text(
                text = if (isGlobalDefault) "Active Everywhere" else "Use Everywhere",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
              )
            }
            OutlinedButton(
              onClick = { devViewModel.openOrCreateAgentForProvider(p.id) },
              enabled = !isBusy && p.enabled,
              modifier = Modifier.weight(0.9f).height(36.dp).testTag("open_agent_${p.id}"),
              shape = RoundedCornerShape(10.dp),
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
              border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabAccent.copy(alpha = 0.6f))
            ) {
              Icon(Icons.Filled.SmartToy, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(13.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("Open Agent", color = MotionLabAccent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
              onClick = { devViewModel.testAiProviderConnection(p.id) },
              enabled = !isBusy && p.enabled,
              modifier = Modifier.weight(1f),
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
              border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabAccent.copy(alpha = 0.5f))
            ) { Text("Test & Discover", color = MotionLabAccent, fontSize = 10.sp, maxLines = 1) }

            OutlinedButton(
              onClick = { devViewModel.testAiProviderChat(p.id) },
              enabled = !isBusy && p.enabled && p.activeModel.isNotBlank(),
              modifier = Modifier.weight(0.75f),
              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
              border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabPrimary.copy(alpha = 0.7f))
            ) { Text("Test Chat", color = MotionLabTextMain, fontSize = 10.sp, maxLines = 1) }

            OutlinedButton(
              onClick = { manualModelTarget = p; manualModelInput = "" },
              modifier = Modifier.weight(0.65f),
              contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
              border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabBorder)
            ) { Text("+ Model", color = MotionLabTextMain, fontSize = 10.sp, maxLines = 1) }

            IconButton(onClick = { editTarget = p }) {
              Icon(Icons.Filled.Edit, contentDescription = "Edit Provider", tint = MotionLabTextSecondary, modifier = Modifier.size(18.dp))
            }
            if (!p.isBuiltIn) {
              IconButton(onClick = { deleteProviderTarget = p }) {
                Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete Provider", tint = MotionLabError, modifier = Modifier.size(18.dp))
              }
            }
          }
        }
      }
    }
  }

  // Add / Edit AI Provider Dialog
  if (showAddProvider || editTarget != null) {
    val existing = editTarget
    var name by remember(existing) { mutableStateOf(existing?.name ?: "") }
    var protocol by remember(existing) { mutableStateOf(existing?.protocol ?: LlmProtocol.OPENAI_COMPATIBLE) }
    var baseUrl by remember(existing) { mutableStateOf(existing?.baseUrl ?: LlmProtocol.OPENAI_COMPATIBLE.defaultBaseUrl) }
    var authMethod by remember(existing) { mutableStateOf(existing?.authMethod ?: AuthMethod.BEARER_TOKEN) }
    var apiKey by remember { mutableStateOf("") }
    var initialModel by remember(existing) { mutableStateOf(existing?.selectedModel ?: "") }

    AlertDialog(
      onDismissRequest = { showAddProvider = false; editTarget = null },
      containerColor = MotionLabSurface,
      title = { Text(if (existing == null) "Add AI Provider" else "Edit ${existing.name}", color = MotionLabTextMain, fontWeight = FontWeight.Bold) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Provider Name") }, singleLine = true)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LlmProtocol.entries.filter { it != LlmProtocol.FIREBASE_GEMINI }.forEach { proto ->
              FilterChip(
                selected = protocol == proto,
                onClick = {
                  protocol = proto
                  if (baseUrl.isBlank() || existing == null) baseUrl = proto.defaultBaseUrl
                  authMethod = when (proto) {
                    LlmProtocol.ANTHROPIC -> AuthMethod.X_API_KEY
                    LlmProtocol.LOCAL_LLM -> AuthMethod.NONE
                    else -> AuthMethod.BEARER_TOKEN
                  }
                },
                label = { Text(proto.name.replace('_', ' '), fontSize = 10.sp) }
              )
            }
          }
          OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("API Base URL") }, singleLine = true)
          OutlinedTextField(value = initialModel, onValueChange = { initialModel = it }, label = { Text("Default Model ID") }, singleLine = true)
          OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            label = { Text(if (existing != null) "New API Key (leave blank to keep)" else "API Key (encrypted locally)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            if (name.isNotBlank()) {
              val id = existing?.id ?: "prov_${UUID.randomUUID().toString().take(8)}"
              devViewModel.upsertAiProvider(
                ExternalAiProvider(
                  id = id,
                  name = name.trim(),
                  protocol = protocol,
                  baseUrl = baseUrl.trim(),
                  authMethod = authMethod,
                  vaultKeyId = existing?.vaultKeyId?.ifBlank { "vault_ai_$id" } ?: "vault_ai_$id",
                  enabled = existing?.enabled ?: true,
                  isBuiltIn = existing?.isBuiltIn ?: false,
                  isBillable = protocol != LlmProtocol.LOCAL_LLM,
                  discoveredModels = existing?.discoveredModels ?: emptyList(),
                  manualModels = ((existing?.manualModels ?: emptyList()) + listOfNotNull(initialModel.trim().takeIf { it.isNotBlank() })).distinct(),
                  selectedModel = initialModel.trim()
                ),
                rawApiKey = apiKey.takeIf { it.isNotBlank() }
              )
              showAddProvider = false
              editTarget = null
            }
          },
          colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
        ) { Text("Save") }
      },
      dismissButton = {
        TextButton(onClick = { showAddProvider = false; editTarget = null }) { Text("Cancel", color = MotionLabTextSecondary) }
      }
    )
  }

  manualModelTarget?.let { target ->
    AlertDialog(
      onDismissRequest = { manualModelTarget = null },
      containerColor = MotionLabSurface,
      title = { Text("Register Model on ${target.name}", color = MotionLabTextMain) },
      text = {
        OutlinedTextField(
          value = manualModelInput,
          onValueChange = { manualModelInput = it },
          label = { Text("Exact Model Identifier") },
          singleLine = true
        )
      },
      confirmButton = {
        Button(
          onClick = {
            devViewModel.registerManualModel(target.id, manualModelInput)
            manualModelTarget = null
          },
          colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
        ) { Text("Add") }
      },
      dismissButton = {
        TextButton(onClick = { manualModelTarget = null }) { Text("Cancel", color = MotionLabTextSecondary) }
      }
    )
  }

  deleteProviderTarget?.let { target ->
    AlertDialog(
      onDismissRequest = { deleteProviderTarget = null },
      containerColor = MotionLabSurface,
      title = { Text("Delete ${target.name}?", color = MotionLabTextMain, fontWeight = FontWeight.Bold) },
      text = {
        Text(
          text = "Deleting '${target.name}' will also delete its permanently saved API key from your device.",
          color = MotionLabTextSecondary,
          fontSize = 12.sp
        )
      },
      confirmButton = {
        Button(
          onClick = {
            devViewModel.deleteAiProvider(target.id)
            deleteProviderTarget = null
          },
          colors = ButtonDefaults.buttonColors(containerColor = MotionLabError)
        ) { Text("Delete") }
      },
      dismissButton = {
        TextButton(onClick = { deleteProviderTarget = null }) { Text("Cancel", color = MotionLabTextSecondary) }
      }
    )
  }
}

@Composable
private fun ThirdPartyVoiceApiTab(
  viewModel: MotionLabViewModel,
  devViewModel: DeveloperViewModel
) {
  val voiceProviders by devViewModel.voiceProviders.collectAsState()
  val isBusy by devViewModel.isBusy.collectAsState()
  var selectedProviderId by remember { mutableStateOf(voiceProviders.firstOrNull()?.id ?: "voice_elevenlabs") }
  val selected = voiceProviders.firstOrNull { it.id == selectedProviderId } ?: voiceProviders.first()

  var showConfigDialog by remember { mutableStateOf(false) }
  var showCustomAddDialog by remember { mutableStateOf(false) }

  LazyColumn(
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    // Sub-tabs matching Voice API Providers reference screen
    item {
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        voiceProviders.forEach { vp ->
          val active = vp.id == selected.id
          FilterChip(
            selected = active,
            onClick = { selectedProviderId = vp.id },
            label = { Text(vp.name, fontSize = 11.sp) }
          )
        }
        AssistChip(
          onClick = { showCustomAddDialog = true },
          label = { Text("+ Custom", fontSize = 11.sp, color = MotionLabAccent) }
        )
      }
    }

    // Centered Voice Provider Detail Card matching reference
    item {
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = MotionLabSurface,
        modifier = Modifier
          .fillMaxWidth()
          .border(1.dp, MotionLabBorder, RoundedCornerShape(16.dp))
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Text(selected.name, color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 20.sp)
          Text(selected.type.subtitle, color = MotionLabTextSecondary, fontSize = 12.sp)

          // Status pill
          val connected = selected.connectionStatus == ConnectionStatus.CONNECTED
          Surface(
            shape = RoundedCornerShape(20.dp),
            color = if (connected) MotionLabPrimary.copy(alpha = 0.2f) else MotionLabElevated
          ) {
            Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
              Box(
                modifier = Modifier
                  .size(8.dp)
                  .clip(CircleShape)
                  .background(if (connected) MotionLabAccent else MotionLabWarning)
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(selected.connectionStatus.label, color = if (connected) MotionLabAccent else MotionLabTextMain, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
          }

          Text(selected.quotaSummary, color = MotionLabTextSecondary, fontSize = 11.sp)
          if (selected.lastError.isNotBlank()) {
            Text(selected.lastError, color = MotionLabError, fontSize = 11.sp)
          }

          OutlinedButton(
            onClick = { devViewModel.testVoiceProviderConnection(selected.id) },
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth().height(44.dp).testTag("voice_test_connection_btn"),
            border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabAccent)
          ) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(if (isBusy) "Testing..." else "Test Connection & Fetch Voices", color = MotionLabAccent, fontWeight = FontWeight.SemiBold)
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
              onClick = { showConfigDialog = true },
              modifier = Modifier.weight(1f),
              border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabBorder)
            ) {
              Text("Configure Key / API", color = MotionLabTextMain, fontSize = 12.sp)
            }
            Button(
              onClick = { viewModel.navigateTo(ScreenDestination.EXTERNAL_VOICE_STUDIO) },
              modifier = Modifier.weight(1f),
              colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
            ) {
              Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("Voice Studio", fontSize = 12.sp)
            }
          }

          if (selected.discoveredVoices.isNotEmpty()) {
            HorizontalDivider(color = MotionLabBorder)
            Text("Discovered Voices (${selected.discoveredVoices.size})", color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            selected.discoveredVoices.take(8).forEach { v ->
              Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween
              ) {
                Text(v.name, color = MotionLabTextMain, fontSize = 12.sp)
                Text(v.language, color = MotionLabTextMuted, fontSize = 11.sp)
              }
            }
          }
        }
      }
    }
  }

  // Configure existing Voice Provider key/endpoint
  if (showConfigDialog) {
    var apiKey by remember { mutableStateOf("") }
    var baseUrl by remember(selected) { mutableStateOf(selected.baseUrl) }
    var secondaryUserId by remember(selected) { mutableStateOf(selected.secondaryUserId) }

    AlertDialog(
      onDismissRequest = { showConfigDialog = false },
      containerColor = MotionLabSurface,
      title = { Text("Configure ${selected.name}", color = MotionLabTextMain, fontWeight = FontWeight.Bold) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Current key: ${devViewModel.getKeyMask(selected.vaultKeyId)}", color = MotionLabAccent, fontSize = 11.sp)
          OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("Base URL") }, singleLine = true)
          if (selected.type != VoiceProviderType.ANDROID_LOCAL_TTS) {
            OutlinedTextField(value = apiKey, onValueChange = { apiKey = it }, label = { Text("API Key (encrypted locally)") }, singleLine = true)
          }
          if (selected.type == VoiceProviderType.PLAYHT) {
            OutlinedTextField(value = secondaryUserId, onValueChange = { secondaryUserId = it }, label = { Text("PlayHT X-USER-ID") }, singleLine = true)
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            devViewModel.upsertVoiceProvider(
              selected.copy(baseUrl = baseUrl.trim(), secondaryUserId = secondaryUserId.trim()),
              rawApiKey = apiKey.takeIf { it.isNotBlank() }
            )
            showConfigDialog = false
          },
          colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
        ) { Text("Save") }
      },
      dismissButton = {
        TextButton(onClick = { showConfigDialog = false }) { Text("Cancel", color = MotionLabTextSecondary) }
      }
    )
  }

  // Add Custom Voice API Provider Dialog
  if (showCustomAddDialog) {
    var name by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf("https://") }
    var endpointPath by remember { mutableStateOf("/v1/tts") }
    var apiKey by remember { mutableStateOf("") }
    var voiceId by remember { mutableStateOf("default") }
    var modelId by remember { mutableStateOf("v1") }
    var responseMode by remember { mutableStateOf("BINARY_AUDIO") }

    AlertDialog(
      onDismissRequest = { showCustomAddDialog = false },
      containerColor = MotionLabSurface,
      title = { Text("Add Custom Voice API", color = MotionLabTextMain, fontWeight = FontWeight.Bold) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Must include an actual API route path (a website homepage URL alone is rejected).", color = MotionLabTextMuted, fontSize = 11.sp)
          OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Provider Name") }, singleLine = true)
          OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("Base URL") }, singleLine = true)
          OutlinedTextField(value = endpointPath, onValueChange = { endpointPath = it }, label = { Text("Endpoint Path (e.g. /v1/tts)") }, singleLine = true)
          OutlinedTextField(value = voiceId, onValueChange = { voiceId = it }, label = { Text("Default Voice ID") }, singleLine = true)
          OutlinedTextField(value = modelId, onValueChange = { modelId = it }, label = { Text("Model ID") }, singleLine = true)
          OutlinedTextField(value = apiKey, onValueChange = { apiKey = it }, label = { Text("API Key (Bearer)") }, singleLine = true)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = responseMode == "BINARY_AUDIO", onClick = { responseMode = "BINARY_AUDIO" }, label = { Text("Binary MP3", fontSize = 10.sp) })
            FilterChip(selected = responseMode == "BASE64_JSON", onClick = { responseMode = "BASE64_JSON" }, label = { Text("Base64 JSON", fontSize = 10.sp) })
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            if (name.isNotBlank()) {
              val id = "voice_custom_${UUID.randomUUID().toString().take(6)}"
              devViewModel.upsertVoiceProvider(
                VoiceProviderConfig(
                  id = id,
                  name = name.trim(),
                  type = VoiceProviderType.CUSTOM,
                  baseUrl = baseUrl.trim(),
                  endpointPath = endpointPath.trim(),
                  authMethod = AuthMethod.BEARER_TOKEN,
                  vaultKeyId = "vault_voice_$id",
                  selectedModel = modelId.trim(),
                  selectedVoiceId = voiceId.trim(),
                  customResponseMode = responseMode
                ),
                rawApiKey = apiKey.takeIf { it.isNotBlank() }
              )
              selectedProviderId = id
              showCustomAddDialog = false
            }
          },
          colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
        ) { Text("Add Provider") }
      },
      dismissButton = {
        TextButton(onClick = { showCustomAddDialog = false }) { Text("Cancel", color = MotionLabTextSecondary) }
      }
    )
  }
}

@Composable
private fun ThirdPartyMcpQuickTab(viewModel: MotionLabViewModel, devViewModel: DeveloperViewModel) {
  val servers by devViewModel.mcpServers.collectAsState()
  LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    item {
      Button(
        onClick = { viewModel.navigateTo(ScreenDestination.MCP_INTEGRATIONS) },
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
      ) { Text("Open Full MCP Server & Tool Manager (${servers.size})") }
    }
    items(servers, key = { it.id }) { srv ->
      Surface(shape = RoundedCornerShape(12.dp), color = MotionLabSurface, modifier = Modifier.fillMaxWidth().border(1.dp, MotionLabBorder, RoundedCornerShape(12.dp))) {
        Column(modifier = Modifier.padding(12.dp)) {
          Text(srv.name, color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
          Text("${srv.serverUrl} • ${srv.connectionStatus.label} (${srv.discoveredTools.size} tools)", color = MotionLabTextSecondary, fontSize = 11.sp)
        }
      }
    }
  }
}

@Composable
private fun ThirdPartyPermissionsTab(devViewModel: DeveloperViewModel) {
  val mcpServers by devViewModel.mcpServers.collectAsState()
  val internalAgents by devViewModel.internalAgents.collectAsState()
  LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    item {
      Text("Granular Tool Permissions Matrix (Deny-by-Default)", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
      Text("External MCP servers start with zero permissions. Toggle permissions individually below or in Agent Management.", color = MotionLabTextSecondary, fontSize = 11.sp)
    }
    items(ToolPermission.entries) { perm ->
      val agentCount = internalAgents.count { perm in it.permissions }
      val mcpCount = mcpServers.count { perm in it.grantedPermissions }
      Surface(shape = RoundedCornerShape(12.dp), color = MotionLabSurface, modifier = Modifier.fillMaxWidth().border(1.dp, MotionLabBorder, RoundedCornerShape(12.dp))) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
          Column(modifier = Modifier.weight(1f)) {
            Text(perm.label, color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Text(perm.description, color = MotionLabTextMuted, fontSize = 11.sp)
          }
          Column(horizontalAlignment = Alignment.End) {
            Text("$agentCount Agents • $mcpCount MCP", color = MotionLabAccent, fontSize = 11.sp)
            if (perm.requiresApproval) {
              Text("Approval Gate", color = MotionLabWarning, fontSize = 10.sp)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ThirdPartyUsageDiagnosticsTab(devViewModel: DeveloperViewModel) {
  val diagnostics by devViewModel.diagnostics.collectAsState()
  LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    item {
      Text("Recorded API Usage & Diagnostics (${diagnostics.size})", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
      Text("Shows only verified runtime requests from this session. No simulated metrics.", color = MotionLabTextMuted, fontSize = 11.sp)
    }
    if (diagnostics.isEmpty()) {
      item {
        Surface(shape = RoundedCornerShape(12.dp), color = MotionLabSurface, modifier = Modifier.fillMaxWidth()) {
          Text("No external API calls recorded yet. Test a provider or run an agent to inspect live latency and status codes.", color = MotionLabTextSecondary, fontSize = 12.sp, modifier = Modifier.padding(14.dp))
        }
      }
    } else {
      items(diagnostics, key = { it.id }) { ev ->
        Surface(shape = RoundedCornerShape(12.dp), color = MotionLabSurface, modifier = Modifier.fillMaxWidth().border(1.dp, if (ev.success) MotionLabBorder else MotionLabError, RoundedCornerShape(12.dp))) {
          Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text(ev.source, color = if (ev.success) MotionLabAccent else MotionLabError, fontWeight = FontWeight.Bold, fontSize = 12.sp)
              Text("HTTP ${ev.httpStatus} • ${ev.latencyMs}ms", color = MotionLabTextMuted, fontSize = 10.sp)
            }
            Text(ev.summary, color = MotionLabTextMain, fontSize = 12.sp)
          }
        }
      }
    }
  }
}
