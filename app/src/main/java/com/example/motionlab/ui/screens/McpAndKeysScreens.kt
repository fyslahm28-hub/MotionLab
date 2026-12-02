package com.example.motionlab.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

/**
 * Phase 10: Dedicated MCP Server & Granular Tool Permissions Manager.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun McpIntegrationsScreen(
  viewModel: MotionLabViewModel,
  devViewModel: DeveloperViewModel
) {
  val servers by devViewModel.mcpServers.collectAsState()
  val isBusy by devViewModel.isBusy.collectAsState()
  var showAddDialog by remember { mutableStateOf(false) }
  var invokeTarget by remember { mutableStateOf<Pair<McpServerConfig, McpToolInfo>?>(null) }

  BackHandler { viewModel.navigateTo(ScreenDestination.DEVELOPER_MODE_HUB) }

  Scaffold(
    containerColor = MotionLabBackground,
    topBar = {
      TopAppBar(
        title = { Text("MCP & Integrations", color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 18.sp) },
        navigationIcon = {
          IconButton(onClick = { viewModel.navigateTo(ScreenDestination.DEVELOPER_MODE_HUB) }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MotionLabTextMain)
          }
        },
        actions = {
          TextButton(onClick = { showAddDialog = true }, modifier = Modifier.testTag("mcp_add_server_btn")) {
            Text("+ Add Server", color = MotionLabAccent, fontWeight = FontWeight.SemiBold)
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MotionLabBackground)
      )
    }
  ) { padding ->
    LazyColumn(
      modifier = Modifier.fillMaxSize().padding(padding),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      item {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MotionLabSurface,
          modifier = Modifier.fillMaxWidth().border(1.dp, MotionLabBorder, RoundedCornerShape(14.dp))
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Model Context Protocol (JSON-RPC 2.0 over HTTP)", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(
              text = "All newly added MCP servers start with ZERO tool permissions. Grant individual permissions explicitly and verify via Test Connection (initialize + tools/list).",
              color = MotionLabTextSecondary,
              fontSize = 11.sp
            )
          }
        }
      }

      if (servers.isEmpty()) {
        item {
          Surface(shape = RoundedCornerShape(14.dp), color = MotionLabSurface, modifier = Modifier.fillMaxWidth()) {
            Text("No MCP servers configured yet. Tap '+ Add Server' to connect a remote HTTPS or local dev MCP server.", color = MotionLabTextMuted, fontSize = 12.sp, modifier = Modifier.padding(16.dp))
          }
        }
      } else {
        items(servers, key = { it.id }) { srv ->
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = MotionLabSurface,
            modifier = Modifier.fillMaxWidth().border(1.dp, MotionLabBorder, RoundedCornerShape(14.dp))
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(srv.name, color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                  Text("${srv.serverUrl} • ${srv.connectionStatus.label}", color = if (srv.connectionStatus == ConnectionStatus.CONNECTED) MotionLabAccent else MotionLabTextSecondary, fontSize = 11.sp)
                }
                Switch(
                  checked = srv.enabled,
                  onCheckedChange = { devViewModel.upsertMcpServer(srv.copy(enabled = it)) },
                  colors = SwitchDefaults.colors(checkedThumbColor = MotionLabAccent, checkedTrackColor = MotionLabPrimary)
                )
              }

              if (srv.lastError.isNotBlank()) {
                Text(srv.lastError, color = MotionLabError, fontSize = 11.sp)
              }

              Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                  onClick = { devViewModel.testMcpServer(srv.id) },
                  enabled = !isBusy && srv.enabled,
                  modifier = Modifier.weight(1f),
                  border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabAccent)
                ) { Text("Test & Discover Tools", color = MotionLabAccent, fontSize = 11.sp) }
                IconButton(onClick = { devViewModel.deleteMcpServer(srv.id) }) {
                  Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete MCP Server", tint = MotionLabError)
                }
              }

              if (srv.discoveredTools.isNotEmpty()) {
                Text("Discovered Tools (${srv.discoveredTools.size})", color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                srv.discoveredTools.forEach { tool ->
                  Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Text(tool.name, color = MotionLabAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                      Text(tool.description, color = MotionLabTextMuted, fontSize = 10.sp)
                    }
                    TextButton(onClick = { invokeTarget = srv to tool }) {
                      Text("Run", color = MotionLabTextMain, fontSize = 11.sp)
                    }
                  }
                }
              }

              HorizontalDivider(color = MotionLabBorder)
              Text("Granted Tool Permissions (${srv.grantedPermissions.size}/${ToolPermission.entries.size})", color = MotionLabTextSecondary, fontWeight = FontWeight.SemiBold, fontSize = 11.sp)
              ToolPermission.entries.forEach { perm ->
                Row(
                  modifier = Modifier.fillMaxWidth().clickable { devViewModel.toggleMcpPermission(srv.id, perm) },
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Checkbox(checked = perm in srv.grantedPermissions, onCheckedChange = { devViewModel.toggleMcpPermission(srv.id, perm) })
                  Text(perm.label, color = MotionLabTextMain, fontSize = 12.sp)
                }
              }
            }
          }
        }
      }
    }
  }

  if (showAddDialog) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("https://") }
    var token by remember { mutableStateOf("") }
    var allowLocal by remember { mutableStateOf(false) }

    AlertDialog(
      onDismissRequest = { showAddDialog = false },
      containerColor = MotionLabSurface,
      title = { Text("Add MCP Server", color = MotionLabTextMain, fontWeight = FontWeight.Bold) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Server Name") }, singleLine = true)
          OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("MCP JSON-RPC Endpoint URL") }, singleLine = true)
          OutlinedTextField(value = token, onValueChange = { token = it }, label = { Text("Bearer Token (optional, encrypted)") }, singleLine = true)
          Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = allowLocal, onCheckedChange = { allowLocal = it })
            Text("Allow local http:// dev endpoint", color = MotionLabTextSecondary, fontSize = 12.sp)
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            if (name.isNotBlank() && url.isNotBlank()) {
              val id = "mcp_${UUID.randomUUID().toString().take(8)}"
              devViewModel.upsertMcpServer(
                McpServerConfig(
                  id = id,
                  name = name.trim(),
                  serverUrl = url.trim(),
                  authMethod = if (token.isNotBlank()) AuthMethod.BEARER_TOKEN else AuthMethod.NONE,
                  vaultKeyId = "vault_mcp_$id",
                  allowLocalHttp = allowLocal,
                  grantedPermissions = emptySet() // Always deny-by-default!
                ),
                rawToken = token.takeIf { it.isNotBlank() }
              )
              showAddDialog = false
            }
          },
          colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
        ) { Text("Add Server") }
      },
      dismissButton = {
        TextButton(onClick = { showAddDialog = false }) { Text("Cancel", color = MotionLabTextSecondary) }
      }
    )
  }

  invokeTarget?.let { (srv, tool) ->
    var argsJson by remember { mutableStateOf("{}") }
    AlertDialog(
      onDismissRequest = { invokeTarget = null },
      containerColor = MotionLabSurface,
      title = { Text("Invoke MCP Tool: ${tool.name}", color = MotionLabTextMain) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Requires '${ToolPermission.EXTERNAL_API_CALLS.label}' permission on ${srv.name}.", color = MotionLabTextSecondary, fontSize = 11.sp)
          OutlinedTextField(value = argsJson, onValueChange = { argsJson = it }, label = { Text("JSON Arguments") }, minLines = 2)
        }
      },
      confirmButton = {
        Button(
          onClick = {
            devViewModel.invokeMcpTool(srv.id, tool.name, argsJson, ToolPermission.EXTERNAL_API_CALLS)
            invokeTarget = null
          },
          colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
        ) { Text("Execute") }
      },
      dismissButton = {
        TextButton(onClick = { invokeTarget = null }) { Text("Cancel", color = MotionLabTextSecondary) }
      }
    )
  }
}

/**
 * Phase 13: Dedicated Encrypted API Key Management & Cost Protection Screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApiKeyManagementScreen(
  viewModel: MotionLabViewModel,
  devViewModel: DeveloperViewModel
) {
  val vaultEntries by devViewModel.vaultEntries.collectAsState()
  val aiProviders by devViewModel.aiProviders.collectAsState()
  val voiceProviders by devViewModel.voiceProviders.collectAsState()
  val mcpServers by devViewModel.mcpServers.collectAsState()
  val requireBillableConfirm by devViewModel.requireBillableConfirmation.collectAsState()

  var addKeyTarget by remember { mutableStateOf<Pair<String, String>?>(null) } // (vaultKeyId, label)
  var deleteKeyTarget by remember { mutableStateOf<Pair<String, String>?>(null) } // (vaultKeyId, label)
  var rawSecretInput by remember { mutableStateOf("") }

  val knownVaultIds = remember(aiProviders, voiceProviders, mcpServers) {
    (aiProviders.map { it.vaultKeyId } + voiceProviders.map { it.vaultKeyId } + mcpServers.map { it.vaultKeyId })
      .filter { it.isNotBlank() }
      .toSet()
  }
  val extraVaultEntries = remember(vaultEntries, knownVaultIds) {
    vaultEntries.filter { it.vaultKeyId !in knownVaultIds }
  }

  BackHandler { viewModel.navigateTo(ScreenDestination.DEVELOPER_MODE_HUB) }

  Scaffold(
    containerColor = MotionLabBackground,
    topBar = {
      TopAppBar(
        title = { Text("API Key Management", color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 18.sp) },
        navigationIcon = {
          IconButton(onClick = { viewModel.navigateTo(ScreenDestination.DEVELOPER_MODE_HUB) }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MotionLabTextMain)
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MotionLabBackground)
      )
    }
  ) { padding ->
    LazyColumn(
      modifier = Modifier.fillMaxSize().padding(padding),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      // Security & Permanent Persistence Card
      item {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MotionLabSurface,
          modifier = Modifier.fillMaxWidth().border(1.dp, MotionLabAccent.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Permanent Encrypted Key Vault (AES-256-GCM)", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(
              text = "Add a key once and it stays saved permanently on your device across restarts and updates until you explicitly delete it. Keys are encrypted locally, masked in UI, and never sent to Firestore.",
              color = MotionLabTextSecondary,
              fontSize = 11.sp,
              lineHeight = 16.sp
            )
            HorizontalDivider(color = MotionLabBorder)
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text("Require Billable API Confirmation", color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text("Ask before calling paid external voice or LLM endpoints", color = MotionLabTextMuted, fontSize = 11.sp)
              }
              Switch(
                checked = requireBillableConfirm,
                onCheckedChange = { devViewModel.setRequireBillableConfirmation(it) },
                colors = SwitchDefaults.colors(checkedThumbColor = MotionLabAccent, checkedTrackColor = MotionLabPrimary)
              )
            }
          }
        }
      }

      // Quick Configure Key per Provider
      item {
        Text("AI & Voice Provider Credentials (${vaultEntries.size} Saved Permanently)", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
      }

      items(aiProviders.filter { !it.isBuiltIn && it.authMethod != AuthMethod.NONE }, key = { "k_${it.id}" }) { p ->
        KeyVaultRow(
          label = p.name,
          subtitle = "LLM • ${p.protocol.displayName}",
          masked = devViewModel.getKeyMask(p.vaultKeyId),
          hasKey = devViewModel.hasStoredKey(p.vaultKeyId),
          onSet = { addKeyTarget = p.vaultKeyId to p.name; rawSecretInput = "" },
          onDelete = { deleteKeyTarget = p.vaultKeyId to p.name }
        )
      }

      items(voiceProviders.filter { it.type != VoiceProviderType.ANDROID_LOCAL_TTS && it.authMethod != AuthMethod.NONE }, key = { "vk_${it.id}" }) { v ->
        KeyVaultRow(
          label = v.name,
          subtitle = "Voice API • ${v.type.subtitle}",
          masked = devViewModel.getKeyMask(v.vaultKeyId),
          hasKey = devViewModel.hasStoredKey(v.vaultKeyId),
          onSet = { addKeyTarget = v.vaultKeyId to v.name; rawSecretInput = "" },
          onDelete = { deleteKeyTarget = v.vaultKeyId to v.name }
        )
      }

      items(mcpServers.filter { it.authMethod != AuthMethod.NONE && it.vaultKeyId.isNotBlank() }, key = { "mk_${it.id}" }) { m ->
        KeyVaultRow(
          label = m.name,
          subtitle = "MCP Server • ${m.serverUrl}",
          masked = devViewModel.getKeyMask(m.vaultKeyId),
          hasKey = devViewModel.hasStoredKey(m.vaultKeyId),
          onSet = { addKeyTarget = m.vaultKeyId to m.name; rawSecretInput = "" },
          onDelete = { deleteKeyTarget = m.vaultKeyId to m.name }
        )
      }

      if (extraVaultEntries.isNotEmpty()) {
        item {
          Text("Other Saved Vault Keys (${extraVaultEntries.size})", color = MotionLabTextSecondary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
        }
        items(extraVaultEntries, key = { "extra_${it.vaultKeyId}" }) { entry ->
          KeyVaultRow(
            label = entry.label,
            subtitle = "Vault ID • ${entry.vaultKeyId}",
            masked = entry.maskedPreview,
            hasKey = true,
            onSet = { addKeyTarget = entry.vaultKeyId to entry.label; rawSecretInput = "" },
            onDelete = { deleteKeyTarget = entry.vaultKeyId to entry.label }
          )
        }
      }
    }
  }

  addKeyTarget?.let { (vaultId, label) ->
    AlertDialog(
      onDismissRequest = { addKeyTarget = null },
      containerColor = MotionLabSurface,
      title = { Text("Save Permanent API Key: $label", color = MotionLabTextMain, fontWeight = FontWeight.Bold) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(
            text = "Saved permanently on this device until you delete it.",
            color = MotionLabTextSecondary,
            fontSize = 11.sp
          )
          OutlinedTextField(
            value = rawSecretInput,
            onValueChange = { rawSecretInput = it },
            label = { Text("Paste API Key") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("vault_secret_input")
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            devViewModel.saveVaultApiKey(vaultId, rawSecretInput, label)
            rawSecretInput = ""
            addKeyTarget = null
          },
          colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary),
          modifier = Modifier.testTag("vault_save_key_btn")
        ) { Text("Save Permanently") }
      },
      dismissButton = {
        TextButton(onClick = { addKeyTarget = null }) { Text("Cancel", color = MotionLabTextSecondary) }
      }
    )
  }

  deleteKeyTarget?.let { (vaultId, label) ->
    AlertDialog(
      onDismissRequest = { deleteKeyTarget = null },
      containerColor = MotionLabSurface,
      title = { Text("Delete Saved API Key?", color = MotionLabTextMain, fontWeight = FontWeight.Bold) },
      text = {
        Text(
          text = "Remove the permanently stored key for '$label'? You will need to enter it again if you want to reconnect this provider later.",
          color = MotionLabTextSecondary,
          fontSize = 12.sp
        )
      },
      confirmButton = {
        Button(
          onClick = {
            devViewModel.deleteVaultApiKey(vaultId)
            deleteKeyTarget = null
          },
          colors = ButtonDefaults.buttonColors(containerColor = MotionLabError),
          modifier = Modifier.testTag("vault_confirm_delete_btn")
        ) { Text("Delete Key") }
      },
      dismissButton = {
        TextButton(onClick = { deleteKeyTarget = null }) { Text("Keep Key", color = MotionLabTextSecondary) }
      }
    )
  }
}

@Composable
private fun KeyVaultRow(
  label: String,
  subtitle: String,
  masked: String,
  hasKey: Boolean,
  onSet: () -> Unit,
  onDelete: () -> Unit
) {
  Surface(
    shape = RoundedCornerShape(12.dp),
    color = MotionLabSurface,
    modifier = Modifier.fillMaxWidth().border(1.dp, if (hasKey) MotionLabAccent.copy(alpha = 0.35f) else MotionLabBorder, RoundedCornerShape(12.dp))
  ) {
    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
      Column(modifier = Modifier.weight(1f)) {
        Text(label, color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Text(subtitle, color = MotionLabTextMuted, fontSize = 11.sp)
        Text(
          text = if (hasKey) "Saved permanently • $masked" else "Not configured",
          color = if (hasKey) MotionLabAccent else MotionLabWarning,
          fontSize = 11.sp
        )
      }
      OutlinedButton(
        onClick = onSet,
        border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabBorder)
      ) { Text(if (hasKey) "Update" else "Add Key", color = MotionLabTextMain, fontSize = 11.sp) }
      if (hasKey) {
        IconButton(onClick = onDelete) {
          Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete Saved Key", tint = MotionLabError, modifier = Modifier.size(18.dp))
        }
      }
    }
  }
}
