package com.example.motionlab.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.motionlab.model.ConnectionStatus
import com.example.motionlab.ui.theme.*
import com.example.motionlab.viewmodel.DeveloperViewModel
import com.example.motionlab.viewmodel.MotionLabViewModel
import com.example.motionlab.viewmodel.ScreenDestination

private val ClaudeCoralAccent = Color(0xFFE07A5F)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeveloperModeHubScreen(
  viewModel: MotionLabViewModel,
  devViewModel: DeveloperViewModel
) {
  val aiProviders by devViewModel.aiProviders.collectAsState()
  val voiceProviders by devViewModel.voiceProviders.collectAsState()
  val internalAgents by devViewModel.internalAgents.collectAsState()
  val mcpServers by devViewModel.mcpServers.collectAsState()
  val vaultEntries by devViewModel.vaultEntries.collectAsState()

  val connectedProviders = aiProviders.count { it.connectionStatus == ConnectionStatus.CONNECTED }
  val enabledInternalAgents = internalAgents.count { it.enabled }
  val connectedVoiceCount = voiceProviders.count { it.connectionStatus == ConnectionStatus.CONNECTED }

  BackHandler { viewModel.navigateTo(ScreenDestination.ADMIN_LICENSE) }

  Scaffold(
    containerColor = MotionLabBackground,
    topBar = {
      TopAppBar(
        title = {
          Text(
            text = "Developer Mode",
            color = MotionLabTextMain,
            fontWeight = FontWeight.SemiBold,
            fontSize = 18.sp
          )
        },
        navigationIcon = {
          IconButton(
            onClick = { viewModel.navigateTo(ScreenDestination.ADMIN_LICENSE) },
            modifier = Modifier.testTag("dev_hub_back")
          ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MotionLabTextMain)
          }
        },
        actions = {
          IconButton(
            onClick = { devViewModel.syncDeveloperWorkspaceToCloud() },
            modifier = Modifier.testTag("dev_hub_cloud_sync")
          ) {
            Icon(Icons.Filled.CloudSync, contentDescription = "Sync Developer Workspace to Cloud", tint = MotionLabAccent)
          }
          IconButton(
            onClick = { viewModel.navigateTo(ScreenDestination.API_KEY_MANAGEMENT) },
            modifier = Modifier.testTag("dev_hub_keys_gear")
          ) {
            Icon(Icons.Filled.Settings, contentDescription = "API Keys & Security", tint = MotionLabTextMain)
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
      contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      // Compact Hub Identity Header matching reference design
      item {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Box(
            modifier = Modifier
              .size(48.dp)
              .clip(CircleShape)
              .background(MotionLabElevated)
              .border(1.dp, MotionLabBorder, CircleShape),
            contentAlignment = Alignment.Center
          ) {
            Icon(
              imageVector = Icons.Filled.Code,
              contentDescription = "MOTIONLAB AI Developer Hub",
              tint = MotionLabAccent,
              modifier = Modifier.size(24.dp)
            )
          }
          Spacer(modifier = Modifier.width(12.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "MOTIONLAB AI",
              color = MotionLabTextMain,
              fontWeight = FontWeight.Bold,
              fontSize = 16.sp
            )
            Text(
              text = "AI Development & Integration Hub",
              color = MotionLabTextSecondary,
              fontSize = 12.sp
            )
          }
        }
      }

      // 1. Claude Studio
      item {
        DeveloperHubCard(
          title = "Claude Studio",
          subtitle = "Claude.ai, Anthropic API & Claude Code",
          icon = Icons.Filled.AutoAwesome,
          iconTint = ClaudeCoralAccent,
          tag = "dev_card_claude_studio",
          onClick = { viewModel.navigateTo(ScreenDestination.CLAUDE_STUDIO) }
        )
      }

      // 2. Third-Party System
      item {
        DeveloperHubCard(
          title = "Third-Party System",
          subtitle = "External AI Agents, Providers ($connectedProviders active) & Voice API",
          icon = Icons.AutoMirrored.Filled.Chat,
          iconTint = MotionLabAccent,
          tag = "dev_card_third_party",
          onClick = { viewModel.navigateTo(ScreenDestination.THIRD_PARTY_SYSTEM) }
        )
      }

      // 3. Agent Management
      item {
        DeveloperHubCard(
          title = "Agent Management",
          subtitle = "Manage Internal Agents ($enabledInternalAgents active) & Orchestrator",
          icon = Icons.Filled.Groups,
          iconTint = MotionLabAccent,
          tag = "dev_card_agent_management",
          onClick = { viewModel.navigateTo(ScreenDestination.AGENT_MANAGEMENT) }
        )
      }

      // 4. External Voice Studio
      item {
        DeveloperHubCard(
          title = "External Voice Studio",
          subtitle = "ElevenLabs, Cartesia, Google & More ($connectedVoiceCount ready)",
          icon = Icons.Filled.GraphicEq,
          iconTint = MotionLabAccent,
          tag = "dev_card_external_voice",
          onClick = { viewModel.navigateTo(ScreenDestination.EXTERNAL_VOICE_STUDIO) }
        )
      }

      // 5. Code Editor & Developer Tools
      item {
        DeveloperHubCard(
          title = "Code Editor & Tools",
          subtitle = "Code, Build, Test, Diff & Debug Console",
          icon = Icons.Filled.Code,
          iconTint = MotionLabAccent,
          tag = "dev_card_code_tools",
          onClick = { viewModel.navigateTo(ScreenDestination.DEV_CODE_TOOLS) }
        )
      }

      // 6. MCP & Integrations
      item {
        DeveloperHubCard(
          title = "MCP & Integrations",
          subtitle = "MCP Servers (${mcpServers.size}) & Granular Tool Permissions",
          icon = Icons.Filled.Hub,
          iconTint = MotionLabAccent,
          tag = "dev_card_mcp_integrations",
          onClick = { viewModel.navigateTo(ScreenDestination.MCP_INTEGRATIONS) }
        )
      }

      // 7. API Key Management
      item {
        DeveloperHubCard(
          title = "API Key Management",
          subtitle = "Encrypted Keystore Vault (${vaultEntries.size} keys) & Cost Controls",
          icon = Icons.Filled.VpnKey,
          iconTint = MotionLabAccent,
          tag = "dev_card_api_keys",
          onClick = { viewModel.navigateTo(ScreenDestination.API_KEY_MANAGEMENT) }
        )
      }
    }
  }
}

@Composable
private fun DeveloperHubCard(
  title: String,
  subtitle: String,
  icon: ImageVector,
  iconTint: Color,
  tag: String,
  onClick: () -> Unit
) {
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = MotionLabSurface,
    modifier = Modifier
      .fillMaxWidth()
      .defaultMinSize(minHeight = 68.dp)
      .border(1.dp, MotionLabBorder, RoundedCornerShape(16.dp))
      .clip(RoundedCornerShape(16.dp))
      .clickable { onClick() }
      .testTag(tag)
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      Box(
        modifier = Modifier
          .size(40.dp)
          .clip(RoundedCornerShape(12.dp))
          .background(MotionLabElevated),
        contentAlignment = Alignment.Center
      ) {
        Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
      }
      Spacer(modifier = Modifier.width(12.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = title,
          color = MotionLabTextMain,
          fontWeight = FontWeight.SemiBold,
          fontSize = 15.sp
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
          text = subtitle,
          color = MotionLabTextSecondary,
          fontSize = 12.sp
        )
      }
      Icon(
        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = "Open $title",
        tint = MotionLabTextMuted,
        modifier = Modifier.size(22.dp)
      )
    }
  }
}
