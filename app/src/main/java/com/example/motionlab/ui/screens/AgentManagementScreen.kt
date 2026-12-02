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
import com.example.motionlab.viewmodel.DeveloperViewModel
import com.example.motionlab.viewmodel.MotionLabViewModel
import com.example.motionlab.viewmodel.ScreenDestination
import java.util.UUID

private enum class AgentMgmtTab(val label: String) {
  AGENTS("Agents"),
  ORCHESTRATOR("Orchestrator"),
  LOGS("History")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentManagementScreen(
  viewModel: MotionLabViewModel,
  devViewModel: DeveloperViewModel
) {
  var activeTab by remember { mutableStateOf(AgentMgmtTab.AGENTS) }
  val agents by devViewModel.internalAgents.collectAsState()
  val providers by devViewModel.aiProviders.collectAsState()
  val globalDefaultId by devViewModel.globalDefaultProviderId.collectAsState()
  val voiceProviders by devViewModel.voiceProviders.collectAsState()
  val logs by devViewModel.agentExecutionLogs.collectAsState()
  val orchState by devViewModel.orchestratorState.collectAsState()
  val isBusy by devViewModel.isBusy.collectAsState()

  var editingAgent by remember { mutableStateOf<InternalAgentConfig?>(null) }
  var showCreateDialog by remember { mutableStateOf(false) }

  BackHandler { viewModel.navigateTo(ScreenDestination.DEVELOPER_MODE_HUB) }

  Scaffold(
    containerColor = MotionLabBackground,
    topBar = {
      TopAppBar(
        title = { Text("Agent Management", color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 18.sp) },
        navigationIcon = {
          IconButton(onClick = { viewModel.navigateTo(ScreenDestination.DEVELOPER_MODE_HUB) }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MotionLabTextMain)
          }
        },
        actions = {
          Button(
            onClick = { showCreateDialog = true },
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary),
            modifier = Modifier.padding(end = 8.dp).testTag("agent_mgmt_add_btn")
          ) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("Add Agent", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MotionLabBackground)
      )
    }
  ) { padding ->
    Column(modifier = Modifier.fillMaxSize().padding(padding)) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        AgentMgmtTab.entries.forEach { tab ->
          val selected = activeTab == tab
          FilterChip(
            selected = selected,
            onClick = { activeTab = tab },
            label = { Text(tab.label, fontSize = 12.sp) },
            modifier = Modifier.testTag("agent_tab_${tab.name.lowercase()}")
          )
        }
      }

      when (activeTab) {
        AgentMgmtTab.AGENTS -> {
          LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            item {
              Surface(
                shape = RoundedCornerShape(14.dp),
                color = MotionLabSurface,
                modifier = Modifier
                  .fillMaxWidth()
                  .border(1.dp, MotionLabAccent.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
              ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  Text("Apply One Provider to All Agents & App Features", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                  Text("Tap any configured provider to power all 7 agents, video creation, code bridge & editor.", color = MotionLabTextMuted, fontSize = 11.sp)
                  Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                  ) {
                    providers.filter { it.enabled }.forEach { prov ->
                      FilterChip(
                        selected = prov.id == globalDefaultId,
                        onClick = { devViewModel.setGlobalDefaultProvider(prov.id, applyToAllAgents = true) },
                        label = { Text(prov.name.substringBefore(" ("), fontSize = 11.sp) }
                      )
                    }
                  }
                }
              }
            }
            items(agents, key = { it.id }) { agent ->
              val prov = providers.firstOrNull { it.id == agent.providerId }
              Surface(
                shape = RoundedCornerShape(14.dp),
                color = MotionLabSurface,
                modifier = Modifier
                  .fillMaxWidth()
                  .border(1.dp, MotionLabBorder, RoundedCornerShape(14.dp))
                  .clickable { editingAgent = agent }
                  .testTag("internal_agent_${agent.id}")
              ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                      modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MotionLabElevated),
                      contentAlignment = Alignment.Center
                    ) {
                      Icon(iconForRole(agent.role), contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(20.dp))
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                      Text(agent.name, color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                      Text(agent.description, color = MotionLabTextSecondary, fontSize = 11.sp)
                    }
                    Switch(
                      checked = agent.enabled,
                      onCheckedChange = { devViewModel.toggleInternalAgentEnabled(agent.id, it) },
                      colors = SwitchDefaults.colors(checkedThumbColor = MotionLabAccent, checkedTrackColor = MotionLabPrimary)
                    )
                  }
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Text(
                      text = "${prov?.name ?: "Unassigned"} • ${agent.permissions.size} permissions",
                      color = MotionLabTextMuted,
                      fontSize = 11.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                      TextButton(
                        onClick = { devViewModel.testInternalAgent(agent.id, "Confirm your role and readiness.") },
                        enabled = !isBusy && agent.enabled
                      ) { Text("Test", color = MotionLabAccent, fontSize = 11.sp) }
                      TextButton(onClick = { editingAgent = agent }) {
                        Text("Configure", color = MotionLabTextSecondary, fontSize = 11.sp)
                      }
                    }
                  }
                }
              }
            }
          }
        }

        AgentMgmtTab.ORCHESTRATOR -> {
          OrchestratorPanel(
            orchState = orchState,
            voiceProviders = voiceProviders,
            viewModel = viewModel,
            devViewModel = devViewModel
          )
        }

        AgentMgmtTab.LOGS -> {
          LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            if (logs.isEmpty()) {
              item {
                Text("No internal agent runs recorded yet. Tap Test on any agent or run the Orchestrator.", color = MotionLabTextMuted, fontSize = 12.sp)
              }
            } else {
              items(logs, key = { it.id }) { log ->
                Surface(
                  shape = RoundedCornerShape(12.dp),
                  color = MotionLabSurface,
                  modifier = Modifier.fillMaxWidth().border(1.dp, MotionLabBorder, RoundedCornerShape(12.dp))
                ) {
                  Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                      Text("${log.agentName} • ${log.action}", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                      Text("${log.status} • ${log.latencyMs}ms", color = if (log.status == "SUCCESS") MotionLabAccent else MotionLabError, fontSize = 10.sp)
                    }
                    Text("Provider: ${log.providerUsed}", color = MotionLabTextMuted, fontSize = 10.sp)
                    Text(log.detail, color = MotionLabTextMain, fontSize = 12.sp)
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  // Edit / Create Internal Agent Dialog
  if (showCreateDialog || editingAgent != null) {
    val existing = editingAgent
    var name by remember(existing) { mutableStateOf(existing?.name ?: "") }
    var role by remember(existing) { mutableStateOf(existing?.role ?: InternalAgentRole.PRODUCTION) }
    var desc by remember(existing) { mutableStateOf(existing?.description ?: role.shortDescription) }
    var providerId by remember(existing) { mutableStateOf(existing?.providerId ?: providers.first().id) }
    val selProv = providers.firstOrNull { it.id == providerId } ?: providers.first()
    var modelId by remember(existing, selProv) { mutableStateOf(existing?.modelId?.ifBlank { selProv.activeModel } ?: selProv.activeModel) }
    var instructions by remember(existing) { mutableStateOf(existing?.systemInstructions ?: role.defaultInstructions) }
    var perms by remember(existing) { mutableStateOf(existing?.permissions ?: setOf(ToolPermission.READ_PROJECT)) }

    AlertDialog(
      onDismissRequest = { showCreateDialog = false; editingAgent = null },
      containerColor = MotionLabSurface,
      title = { Text(if (existing == null) "Create Internal Agent" else "Configure ${existing.name}", color = MotionLabTextMain, fontWeight = FontWeight.Bold) },
      text = {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.heightIn(max = 420.dp)) {
          item { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Agent Name") }, singleLine = true) }
          item { OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") }, singleLine = true) }
          item {
            Text("Role:", color = MotionLabTextSecondary, fontSize = 11.sp)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              InternalAgentRole.entries.forEach { r ->
                FilterChip(selected = role == r, onClick = { role = r }, label = { Text(r.name, fontSize = 10.sp) })
              }
            }
          }
          item {
            Text("Assigned AI Provider:", color = MotionLabTextSecondary, fontSize = 11.sp)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              providers.forEach { p ->
                FilterChip(selected = providerId == p.id, onClick = { providerId = p.id; modelId = p.activeModel }, label = { Text(p.name.substringBefore(" ("), fontSize = 10.sp) })
              }
            }
          }
          item { OutlinedTextField(value = modelId, onValueChange = { modelId = it }, label = { Text("Model ID") }, singleLine = true) }
          item { OutlinedTextField(value = instructions, onValueChange = { instructions = it }, label = { Text("System Instructions") }, maxLines = 3) }
          item { Text("Tool Permissions (Least-Privilege):", color = MotionLabAccent, fontWeight = FontWeight.SemiBold, fontSize = 12.sp) }
          items(ToolPermission.entries) { tp ->
            Row(
              modifier = Modifier.fillMaxWidth().clickable {
                perms = if (tp in perms) perms - tp else perms + tp
              }.padding(vertical = 2.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              Checkbox(checked = tp in perms, onCheckedChange = {
                perms = if (it) perms + tp else perms - tp
              })
              Column {
                Text(tp.label, color = MotionLabTextMain, fontSize = 12.sp)
                Text(tp.description, color = MotionLabTextMuted, fontSize = 10.sp)
              }
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            if (name.isNotBlank()) {
              devViewModel.upsertInternalAgent(
                InternalAgentConfig(
                  id = existing?.id ?: "agent_${UUID.randomUUID().toString().take(8)}",
                  name = name.trim(),
                  role = role,
                  description = desc.trim().ifBlank { role.shortDescription },
                  providerId = providerId,
                  modelId = modelId.trim(),
                  systemInstructions = instructions.trim(),
                  permissions = perms,
                  enabled = existing?.enabled ?: true
                )
              )
              showCreateDialog = false
              editingAgent = null
            }
          },
          colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
        ) { Text("Save") }
      },
      dismissButton = {
        Row {
          if (existing != null) {
            TextButton(onClick = {
              devViewModel.deleteInternalAgent(existing.id)
              editingAgent = null
            }) { Text("Delete", color = MotionLabError) }
          }
          TextButton(onClick = { showCreateDialog = false; editingAgent = null }) { Text("Cancel", color = MotionLabTextSecondary) }
        }
      }
    )
  }
}

@Composable
private fun OrchestratorPanel(
  orchState: OrchestratorRunState,
  voiceProviders: List<VoiceProviderConfig>,
  viewModel: MotionLabViewModel,
  devViewModel: DeveloperViewModel
) {
  var briefPrompt by remember { mutableStateOf("") }
  var language by remember { mutableStateOf("Bengali") }
  var selectedVoiceProvId by remember { mutableStateOf("voice_android_local") }
  val selectedVoiceProv = voiceProviders.firstOrNull { it.id == selectedVoiceProvId } ?: voiceProviders.first()

  LazyColumn(
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    item {
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MotionLabSurface,
        modifier = Modifier.fillMaxWidth().border(1.dp, MotionLabBorder, RoundedCornerShape(14.dp))
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text("Multi-Agent Production Orchestrator", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
          Text(
            text = "Coordinates Production -> Research -> Script -> [Your Approval] -> Audio Agent -> Subtitle Agent -> Quality Agent using each agent's configured AI & Voice provider.",
            color = MotionLabTextSecondary,
            fontSize = 11.sp
          )
          OutlinedTextField(
            value = briefPrompt,
            onValueChange = { briefPrompt = it },
            label = { Text("Video Production Brief") },
            placeholder = { Text("e.g., 20s promo for an AI mobile video studio in Bengali") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth().testTag("orch_brief_input")
          )
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Bengali", "English", "Hindi").forEach { lang ->
              FilterChip(selected = language == lang, onClick = { language = lang }, label = { Text(lang, fontSize = 11.sp) })
            }
          }
          Text("Audio Agent Voice Provider:", color = MotionLabTextSecondary, fontSize = 11.sp)
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            voiceProviders.filter { it.enabled }.forEach { vp ->
              FilterChip(
                selected = selectedVoiceProvId == vp.id,
                onClick = { selectedVoiceProvId = vp.id },
                label = { Text(vp.name, fontSize = 10.sp) }
              )
            }
          }
          Button(
            onClick = {
              val brief = CreativeBrief(prompt = briefPrompt, language = language, durationSeconds = 20)
              devViewModel.startMultiAgentOrchestration(brief, selectedVoiceProv.id)
            },
            enabled = briefPrompt.trim().length >= 3 && orchState.phase in listOf(OrchestratorPhase.IDLE, OrchestratorPhase.COMPLETED, OrchestratorPhase.FAILED),
            modifier = Modifier.fillMaxWidth().testTag("orch_start_btn"),
            colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
          ) { Text("Start Orchestration (Research & Script)") }
        }
      }
    }

    if (orchState.phase != OrchestratorPhase.IDLE) {
      item {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MotionLabElevated,
          modifier = Modifier.fillMaxWidth().border(1.dp, MotionLabAccent.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Phase: ${orchState.phase.name}", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            LinearProgressIndicator(
              progress = { orchState.progress.coerceIn(0f, 1f) },
              modifier = Modifier.fillMaxWidth(),
              color = MotionLabAccent
            )
            Text(orchState.statusMessage, color = MotionLabTextMain, fontSize = 12.sp)

            if (orchState.draftScenes.isNotEmpty()) {
              Text("Drafted Scenes (${orchState.draftScriptTitle}):", color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
              orchState.draftScenes.forEach { sc ->
                Text("• Scene ${sc.sceneNumber}: ${sc.title} (${sc.durationSec}s) — ${sc.voiceoverScript.take(90)}", color = MotionLabTextSecondary, fontSize = 11.sp)
              }
            }

            if (orchState.phase == OrchestratorPhase.AWAITING_SCRIPT_APPROVAL || orchState.phase == OrchestratorPhase.AWAITING_BILLABLE_VOICE_APPROVAL) {
              val needsBillable = orchState.phase == OrchestratorPhase.AWAITING_BILLABLE_VOICE_APPROVAL
              Button(
                onClick = {
                  val brief = CreativeBrief(prompt = orchState.briefPrompt, language = language, durationSeconds = 20)
                  val chosenVoice = selectedVoiceProv.selectedVoiceId.ifBlank { selectedVoiceProv.discoveredVoices.firstOrNull()?.voiceId ?: "local_bn" }
                  val chosenVoiceName = selectedVoiceProv.discoveredVoices.firstOrNull { it.voiceId == chosenVoice }?.name ?: chosenVoice
                  devViewModel.approveOrchestratorAndAssemble(
                    brief = brief,
                    voiceProviderId = selectedVoiceProv.id,
                    voiceId = chosenVoice,
                    voiceName = chosenVoiceName,
                    voiceModelId = selectedVoiceProv.selectedModel,
                    voiceParams = VoiceGenerationParams(),
                    billableApproved = needsBillable || !selectedVoiceProv.type.isBillable,
                    onProjectAssembled = { proj -> viewModel.acceptOrchestratedProject(proj, openEditor = false) }
                  )
                },
                modifier = Modifier.fillMaxWidth().testTag("orch_approve_btn"),
                colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
              ) {
                Text(if (needsBillable) "Confirm External Billing & Generate Audio" else "Approve Script & Assemble Timeline")
              }
            }

            if (orchState.phase == OrchestratorPhase.COMPLETED && orchState.assembledProject != null) {
              Button(
                onClick = { viewModel.navigateTo(ScreenDestination.EDITOR) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
              ) { Text("Open Assembled Project in Editor (QA ${orchState.qualityScore}/100)") }
            }

            orchState.logs.forEach { line ->
              Text(line, color = MotionLabTextMuted, fontSize = 10.sp)
            }
          }
        }
      }
    }
  }
}

private fun iconForRole(role: InternalAgentRole) = when (role) {
  InternalAgentRole.PRODUCTION -> Icons.Filled.PlayCircle
  InternalAgentRole.RESEARCH -> Icons.Filled.Search
  InternalAgentRole.DEVELOPER -> Icons.Filled.Code
  InternalAgentRole.SCRIPT -> Icons.Filled.Edit
  InternalAgentRole.AUDIO -> Icons.Filled.GraphicEq
  InternalAgentRole.SUBTITLE -> Icons.Filled.Subtitles
  InternalAgentRole.QUALITY -> Icons.Filled.Verified
}
