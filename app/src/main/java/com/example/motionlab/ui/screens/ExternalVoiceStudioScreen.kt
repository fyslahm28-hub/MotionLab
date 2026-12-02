package com.example.motionlab.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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
import com.example.motionlab.ui.components.formatTimecode
import com.example.motionlab.ui.theme.*
import com.example.motionlab.viewmodel.DeveloperViewModel
import com.example.motionlab.viewmodel.MotionLabViewModel
import com.example.motionlab.viewmodel.ScreenDestination
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExternalVoiceStudioScreen(
  viewModel: MotionLabViewModel,
  devViewModel: DeveloperViewModel
) {
  val voiceProviders by devViewModel.voiceProviders.collectAsState()
  val history by devViewModel.voiceHistory.collectAsState()
  val isBusy by devViewModel.isBusy.collectAsState()
  val busyLabel by devViewModel.busyLabel.collectAsState()
  val requireBillableConfirm by devViewModel.requireBillableConfirmation.collectAsState()

  var modeTab by remember { mutableStateOf(0) } // 0 = TTS, 1 = Voice Clone
  var selectedProviderId by remember { mutableStateOf(voiceProviders.firstOrNull { it.connectionStatus == ConnectionStatus.CONNECTED }?.id ?: voiceProviders.first().id) }
  val provider = voiceProviders.firstOrNull { it.id == selectedProviderId } ?: voiceProviders.first()

  var providerMenuOpen by remember { mutableStateOf(false) }
  var voiceMenuOpen by remember { mutableStateOf(false) }
  var modelMenuOpen by remember { mutableStateOf(false) }

  var selectedVoiceId by remember(provider.id, provider.discoveredVoices) {
    mutableStateOf(provider.selectedVoiceId.ifBlank { provider.discoveredVoices.firstOrNull()?.voiceId.orEmpty() })
  }
  val selectedVoiceName = provider.discoveredVoices.firstOrNull { it.voiceId == selectedVoiceId }?.name ?: selectedVoiceId.ifBlank { "Select voice after Test Connection" }
  var selectedModel by remember(provider.id) {
    mutableStateOf(provider.selectedModel.ifBlank { provider.type.defaultModels.firstOrNull().orEmpty() })
  }

  var textInput by remember { mutableStateOf("") }
  var params by remember { mutableStateOf(VoiceGenerationParams()) }
  var pendingBillableConfirm by remember { mutableStateOf(false) }

  // Voice cloning state (strictly gated by provider.canUseVoiceCloning)
  var cloneVoiceName by remember { mutableStateOf("") }
  var cloneDescription by remember { mutableStateOf("") }
  var cloneSampleUri by remember { mutableStateOf<Uri?>(null) }

  val sampleAudioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) cloneSampleUri = uri
  }

  BackHandler { viewModel.navigateTo(ScreenDestination.DEVELOPER_MODE_HUB) }

  Scaffold(
    containerColor = MotionLabBackground,
    topBar = {
      TopAppBar(
        title = { Text("External Voice Studio", color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 18.sp) },
        navigationIcon = {
          IconButton(onClick = { viewModel.navigateTo(ScreenDestination.DEVELOPER_MODE_HUB) }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MotionLabTextMain)
          }
        },
        actions = {
          TextButton(onClick = { viewModel.navigateTo(ScreenDestination.THIRD_PARTY_SYSTEM) }) {
            Text("Providers", color = MotionLabAccent, fontSize = 12.sp)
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
      // Segmented TTS | Voice Clone tabs matching reference image
      item {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MotionLabSurface)
            .border(1.dp, MotionLabBorder, RoundedCornerShape(12.dp))
            .padding(4.dp)
        ) {
          listOf("TTS", "Voice Clone").forEachIndexed { idx, title ->
            val active = modeTab == idx
            Box(
              modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(9.dp))
                .background(if (active) MotionLabElevated else Color.Transparent)
                .clickable { modeTab = idx }
                .padding(vertical = 10.dp)
                .testTag("voice_studio_tab_$idx"),
              contentAlignment = Alignment.Center
            ) {
              Text(
                text = title,
                color = if (active) MotionLabAccent else MotionLabTextSecondary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp
              )
            }
          }
        }
      }

      // Provider Selector Dropdown
      item {
        Box {
          SelectorRowCard(
            label = "Voice Provider",
            value = "${provider.name} • ${provider.connectionStatus.label}",
            onClick = { providerMenuOpen = true },
            tag = "voice_provider_dropdown"
          )
          DropdownMenu(expanded = providerMenuOpen, onDismissRequest = { providerMenuOpen = false }) {
            voiceProviders.filter { it.enabled }.forEach { vp ->
              DropdownMenuItem(
                text = { Text("${vp.name} (${vp.connectionStatus.label})") },
                onClick = {
                  selectedProviderId = vp.id
                  providerMenuOpen = false
                }
              )
            }
          }
        }
      }

      if (modeTab == 0) {
        // Voice Selector Dropdown
        item {
          Box {
            SelectorRowCard(
              label = "Voice",
              value = selectedVoiceName,
              onClick = { voiceMenuOpen = true },
              tag = "voice_select_dropdown"
            )
            DropdownMenu(expanded = voiceMenuOpen, onDismissRequest = { voiceMenuOpen = false }) {
              if (provider.discoveredVoices.isEmpty()) {
                DropdownMenuItem(
                  text = { Text("No voices loaded — tap Test Connection in Voice API") },
                  onClick = { voiceMenuOpen = false; devViewModel.testVoiceProviderConnection(provider.id) }
                )
              } else {
                provider.discoveredVoices.forEach { v ->
                  DropdownMenuItem(
                    text = { Text("${v.name} (${v.language})") },
                    onClick = {
                      selectedVoiceId = v.voiceId
                      voiceMenuOpen = false
                    }
                  )
                }
              }
            }
          }
        }

        // Model Selector Dropdown
        item {
          Box {
            SelectorRowCard(
              label = "Model",
              value = selectedModel.ifBlank { "default" },
              onClick = { modelMenuOpen = true },
              tag = "voice_model_dropdown"
            )
            DropdownMenu(expanded = modelMenuOpen, onDismissRequest = { modelMenuOpen = false }) {
              provider.type.defaultModels.forEach { m ->
                DropdownMenuItem(
                  text = { Text(m) },
                  onClick = {
                    selectedModel = m
                    modelMenuOpen = false
                  }
                )
              }
            }
          }
        }

        // Text Input with live character counter matching reference
        item {
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = MotionLabSurface,
            modifier = Modifier
              .fillMaxWidth()
              .border(1.dp, MotionLabBorder, RoundedCornerShape(14.dp))
          ) {
            Column(modifier = Modifier.padding(12.dp)) {
              OutlinedTextField(
                value = textInput,
                onValueChange = { if (it.length <= 2000) textInput = it },
                placeholder = { Text("Enter narration text here...", fontSize = 13.sp) },
                minLines = 4,
                maxLines = 7,
                modifier = Modifier.fillMaxWidth().testTag("external_voice_text_input")
              )
              Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
              ) {
                Text(
                  text = if (provider.type.isBillable) "External billable API • ${provider.quotaSummary.take(44)}" else "Free on-device synthesis",
                  color = MotionLabTextMuted,
                  fontSize = 10.sp
                )
                Text("${textInput.length}/2000", color = MotionLabTextSecondary, fontSize = 11.sp)
              }
            }
          }
        }

        // Provider-Specific Voice Settings (Expose ONLY supported controls!)
        item {
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = MotionLabSurface,
            modifier = Modifier
              .fillMaxWidth()
              .border(1.dp, MotionLabBorder, RoundedCornerShape(14.dp))
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text("Supported Controls (${provider.name})", color = MotionLabAccent, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)

              // Speed supported by ElevenLabs, Cartesia, Google, OpenAI, PlayHT, Local
              VoiceSliderRow("Speed", "${"%.2f".format(params.speed)}x", params.speed, 0.7f..1.5f) {
                params = params.copy(speed = it)
              }

              when (provider.type) {
                VoiceProviderType.ELEVENLABS -> {
                  VoiceSliderRow("Stability", "%.2f".format(params.stability), params.stability, 0f..1f) {
                    params = params.copy(stability = it)
                  }
                  VoiceSliderRow("Similarity Boost", "%.2f".format(params.similarityBoost), params.similarityBoost, 0f..1f) {
                    params = params.copy(similarityBoost = it)
                  }
                  VoiceSliderRow("Style Exaggeration", "%.2f".format(params.style), params.style, 0f..1f) {
                    params = params.copy(style = it)
                  }
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Text("Speaker Boost", color = MotionLabTextMain, fontSize = 12.sp)
                    Switch(
                      checked = params.useSpeakerBoost,
                      onCheckedChange = { params = params.copy(useSpeakerBoost = it) },
                      colors = SwitchDefaults.colors(checkedThumbColor = MotionLabAccent, checkedTrackColor = MotionLabPrimary)
                    )
                  }
                }
                VoiceProviderType.CARTESIA -> {
                  Text("Sonic Emotion Control", color = MotionLabTextSecondary, fontSize = 11.sp)
                  Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("neutral", "positivity", "curiosity", "anger", "sadness").forEach { emo ->
                      FilterChip(
                        selected = params.emotion == emo,
                        onClick = { params = params.copy(emotion = emo) },
                        label = { Text(emo, fontSize = 10.sp) }
                      )
                    }
                  }
                }
                VoiceProviderType.GOOGLE_CLOUD_TTS, VoiceProviderType.ANDROID_LOCAL_TTS -> {
                  VoiceSliderRow("Pitch", "${"%.1f".format(params.pitch)} st", params.pitch, -10f..10f) {
                    params = params.copy(pitch = it)
                  }
                }
                else -> Unit
              }
            }
          }
        }

        // Primary Generate Audio CTA
        item {
          Button(
            onClick = {
              if (provider.type.isBillable && requireBillableConfirm) {
                pendingBillableConfirm = true
              } else {
                devViewModel.generateExternalVoiceAudio(
                  providerId = provider.id,
                  text = textInput,
                  voiceId = selectedVoiceId,
                  voiceName = selectedVoiceName,
                  modelId = selectedModel,
                  params = params,
                  onSuccessNavigateResult = { viewModel.navigateTo(ScreenDestination.VOICE_AUDIO_RESULT) }
                )
              }
            },
            enabled = !isBusy && textInput.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("external_voice_generate_btn"),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
          ) {
            if (isBusy) {
              CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
              Spacer(modifier = Modifier.width(8.dp))
              Text(busyLabel.ifBlank { "Generating..." }, fontWeight = FontWeight.Bold)
            } else {
              Icon(Icons.Filled.PlayArrow, contentDescription = null)
              Spacer(modifier = Modifier.width(6.dp))
              Text("Generate Audio", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
          }
        }
      } else {
        // Voice Clone Tab — Honestly gated by API plan & permissions
        item {
          Surface(
            shape = RoundedCornerShape(14.dp),
            color = MotionLabSurface,
            modifier = Modifier
              .fillMaxWidth()
              .border(1.dp, if (provider.canUseVoiceCloning) MotionLabAccent else MotionLabBorder, RoundedCornerShape(14.dp))
          ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
              Text("Instant Voice Cloning (${provider.name})", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
              if (!provider.type.supportsVoiceCloningApi) {
                Text(
                  text = "${provider.name} does not expose instant voice cloning through this adapter. Select ElevenLabs with an eligible API plan to clone a voice.",
                  color = MotionLabTextSecondary,
                  fontSize = 12.sp
                )
              } else if (!provider.canUseVoiceCloning) {
                Text(
                  text = "Voice cloning requires an ElevenLabs plan with 'can_use_instant_voice_cloning' enabled. Configure your API key and run Test Connection to verify account permissions.",
                  color = MotionLabWarning,
                  fontSize = 12.sp
                )
                OutlinedButton(
                  onClick = { devViewModel.testVoiceProviderConnection(provider.id) },
                  modifier = Modifier.fillMaxWidth()
                ) { Text("Verify Plan Permissions", color = MotionLabAccent) }
              } else {
                OutlinedTextField(value = cloneVoiceName, onValueChange = { cloneVoiceName = it }, label = { Text("Cloned Voice Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = cloneDescription, onValueChange = { cloneDescription = it }, label = { Text("Description") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedButton(
                  onClick = { sampleAudioPicker.launch(arrayOf("audio/*")) },
                  modifier = Modifier.fillMaxWidth()
                ) {
                  Icon(Icons.Filled.AudioFile, contentDescription = null, tint = MotionLabAccent)
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(if (cloneSampleUri != null) "Audio sample selected" else "Select Clean Audio Sample (MP3/WAV)", color = MotionLabTextMain)
                }
                Button(
                  onClick = {
                    val uri = cloneSampleUri ?: return@Button
                    devViewModel.cloneVoiceWithSample(provider.id, cloneVoiceName, cloneDescription, uri)
                  },
                  enabled = !isBusy && cloneVoiceName.isNotBlank() && cloneSampleUri != null,
                  modifier = Modifier.fillMaxWidth(),
                  colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
                ) { Text("Create Cloned Voice") }
              }
            }
          }
        }
      }

      // Generation History
      item {
        Text("Generation History (${history.size})", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
      }
      if (history.isEmpty()) {
        item {
          Text("Generated audio clips appear here for preview, download, and project import.", color = MotionLabTextMuted, fontSize = 12.sp)
        }
      } else {
        items(history.take(15), key = { it.id }) { item ->
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MotionLabSurface,
            modifier = Modifier
              .fillMaxWidth()
              .border(1.dp, MotionLabBorder, RoundedCornerShape(12.dp))
              .clickable {
                devViewModel.selectVoiceResult(item)
                viewModel.navigateTo(ScreenDestination.VOICE_AUDIO_RESULT)
              }
          ) {
            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Filled.GraphicEq, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(22.dp))
              Spacer(modifier = Modifier.width(10.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text("${item.providerName} • ${item.voiceName}", color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text("${formatTimecode(item.durationMs)} • ${item.format} • ${item.characterCount} chars", color = MotionLabTextSecondary, fontSize = 11.sp)
              }
              Icon(Icons.Filled.PlayArrow, contentDescription = "Open Audio Result", tint = MotionLabAccent)
            }
          }
        }
      }
    }
  }

  // Cost Protection Confirmation Dialog for Billable External Voice Providers
  if (pendingBillableConfirm) {
    AlertDialog(
      onDismissRequest = { pendingBillableConfirm = false },
      containerColor = MotionLabSurface,
      title = { Text("Confirm External Voice Request", color = MotionLabTextMain, fontWeight = FontWeight.Bold) },
      text = {
        Text(
          text = "This will send ${textInput.length} characters to ${provider.name} ($selectedModel), which may consume credits on your external API account. Continue?",
          color = MotionLabTextSecondary,
          fontSize = 13.sp
        )
      },
      confirmButton = {
        Button(
          onClick = {
            pendingBillableConfirm = false
            devViewModel.generateExternalVoiceAudio(
              providerId = provider.id,
              text = textInput,
              voiceId = selectedVoiceId,
              voiceName = selectedVoiceName,
              modelId = selectedModel,
              params = params,
              onSuccessNavigateResult = { viewModel.navigateTo(ScreenDestination.VOICE_AUDIO_RESULT) }
            )
          },
          colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
        ) { Text("Generate") }
      },
      dismissButton = {
        TextButton(onClick = { pendingBillableConfirm = false }) { Text("Cancel", color = MotionLabTextSecondary) }
      }
    )
  }
}

/**
 * Dedicated Audio Result Screen matching the top-right reference image:
 * Real MediaPlayer preview, Download via SAF, + Use in Project / Replace Narration, Generation Info.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceAudioResultScreen(
  viewModel: MotionLabViewModel,
  devViewModel: DeveloperViewModel
) {
  val asset by devViewModel.latestVoiceResult.collectAsState()
  var isPlaying by remember { mutableStateOf(false) }

  val downloadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/*")) { uri: Uri? ->
    val path = asset?.filePath
    if (uri != null && !path.isNullOrBlank()) {
      devViewModel.exportAudioFileToUri(path, uri)
    }
  }

  DisposableEffect(Unit) {
    onDispose { devViewModel.audioPlayer.stopAll() }
  }

  BackHandler { viewModel.navigateTo(ScreenDestination.EXTERNAL_VOICE_STUDIO) }

  Scaffold(
    containerColor = MotionLabBackground,
    topBar = {
      TopAppBar(
        title = { Text("Audio Result", color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 18.sp) },
        navigationIcon = {
          IconButton(onClick = { viewModel.navigateTo(ScreenDestination.EXTERNAL_VOICE_STUDIO) }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = MotionLabTextMain)
          }
        },
        actions = {
          IconButton(onClick = { viewModel.navigateTo(ScreenDestination.HOME) }) {
            Icon(Icons.Filled.Home, contentDescription = "Home", tint = MotionLabTextMain)
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MotionLabBackground)
      )
    }
  ) { padding ->
    val item = asset
    if (item == null) {
      Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
        Text("No generated audio selected.", color = MotionLabTextSecondary)
      }
      return@Scaffold
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize().padding(padding),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
      // Success Banner Card matching reference
      item {
        Surface(
          shape = RoundedCornerShape(16.dp),
          color = MotionLabSurface,
          modifier = Modifier.fillMaxWidth().border(1.dp, MotionLabAccent.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
        ) {
          Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Box(
              modifier = Modifier.size(44.dp).clip(CircleShape).background(MotionLabAccent),
              contentAlignment = Alignment.Center
            ) {
              Icon(Icons.Filled.Check, contentDescription = null, tint = MotionLabBackground, modifier = Modifier.size(26.dp))
            }
            Text("Audio Generated Successfully!", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text("Duration: ${formatTimecode(item.durationMs)} • ${item.sizeBytes / 1024} KB", color = MotionLabTextSecondary, fontSize = 12.sp)
          }
        }
      }

      // Real Audio Player Bar
      item {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MotionLabSurface,
          modifier = Modifier.fillMaxWidth().border(1.dp, MotionLabBorder, RoundedCornerShape(14.dp))
        ) {
          Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
          ) {
            IconButton(
              onClick = {
                if (isPlaying) {
                  devViewModel.audioPlayer.stopAll()
                  isPlaying = false
                } else {
                  if (File(item.filePath).exists()) {
                    devViewModel.audioPlayer.playSingleFile(item.filePath, 1.0f)
                    isPlaying = true
                  } else {
                    devViewModel.showBanner("Local audio file not found on this device.")
                  }
                }
              },
              modifier = Modifier.size(48.dp).clip(CircleShape).background(MotionLabAccent).testTag("audio_result_play_btn")
            ) {
              Icon(
                imageVector = if (isPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                contentDescription = "Play Audio Preview",
                tint = MotionLabBackground,
                modifier = Modifier.size(26.dp)
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(item.voiceName, color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
              Text("${item.format} • ${formatTimecode(item.durationMs)}", color = MotionLabTextSecondary, fontSize = 11.sp)
            }
            Icon(Icons.Filled.VolumeUp, contentDescription = null, tint = MotionLabAccent)
          }
        }
      }

      // Download & Use in Project Buttons matching reference
      item {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
          OutlinedButton(
            onClick = {
              val ext = item.format.lowercase()
              downloadLauncher.launch("motionlab_${item.providerName.lowercase().replace(' ', '_')}.$ext")
            },
            modifier = Modifier.weight(1f).height(46.dp).testTag("audio_result_download_btn"),
            border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabBorder)
          ) {
            Icon(Icons.Filled.Download, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Download", color = MotionLabTextMain, fontSize = 13.sp)
          }
          Button(
            onClick = {
              viewModel.attachExternalVoiceToProject(item, replaceExistingVoiceover = false)
              viewModel.navigateTo(ScreenDestination.EDITOR)
            },
            modifier = Modifier.weight(1f).height(46.dp).testTag("audio_result_use_project_btn"),
            colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
          ) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("Use in Project", fontSize = 13.sp)
          }
        }
      }

      item {
        OutlinedButton(
          onClick = {
            viewModel.attachExternalVoiceToProject(item, replaceExistingVoiceover = true)
            viewModel.navigateTo(ScreenDestination.EDITOR)
          },
          modifier = Modifier.fillMaxWidth().height(44.dp),
          border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabAccent.copy(alpha = 0.5f))
        ) {
          Text("Replace Narration Only (Keep Clips & Edits)", color = MotionLabAccent, fontSize = 12.sp)
        }
      }

      // Generation Info Card matching reference
      item {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = MotionLabSurface,
          modifier = Modifier.fillMaxWidth().border(1.dp, MotionLabBorder, RoundedCornerShape(14.dp))
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Generation Info", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            HorizontalDivider(color = MotionLabBorder)
            InfoRow("Provider", item.providerName)
            InfoRow("Voice", item.voiceName)
            InfoRow("Model", item.modelId)
            InfoRow("Characters", item.characterCount.toString())
            InfoRow("Billing Note", item.costEstimateNote)
          }
        }
      }

      item {
        OutlinedButton(
          onClick = { viewModel.navigateTo(ScreenDestination.EXTERNAL_VOICE_STUDIO) },
          modifier = Modifier.fillMaxWidth().height(46.dp),
          border = androidx.compose.foundation.BorderStroke(1.dp, MotionLabBorder)
        ) {
          Text("Generate Another", color = MotionLabTextMain, fontWeight = FontWeight.SemiBold)
        }
      }
    }
  }
}

@Composable
private fun SelectorRowCard(label: String, value: String, onClick: () -> Unit, tag: String) {
  Surface(
    shape = RoundedCornerShape(14.dp),
    color = MotionLabSurface,
    modifier = Modifier
      .fillMaxWidth()
      .border(1.dp, MotionLabBorder, RoundedCornerShape(14.dp))
      .clickable { onClick() }
      .testTag(tag)
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(label, color = MotionLabTextMuted, fontSize = 10.sp)
        Text(value, color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
      }
      Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = MotionLabTextSecondary)
    }
  }
}

@Composable
private fun VoiceSliderRow(
  label: String,
  valueText: String,
  value: Float,
  range: ClosedFloatingPointRange<Float>,
  onChange: (Float) -> Unit
) {
  Column {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
      Text(label, color = MotionLabTextMain, fontSize = 12.sp)
      Text(valueText, color = MotionLabAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
    Slider(
      value = value.coerceIn(range.start, range.endInclusive),
      onValueChange = onChange,
      valueRange = range,
      colors = SliderDefaults.colors(thumbColor = MotionLabAccent, activeTrackColor = MotionLabPrimary)
    )
  }
}

@Composable
private fun InfoRow(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, color = MotionLabTextSecondary, fontSize = 12.sp)
    Text(value, color = MotionLabTextMain, fontSize = 12.sp, fontWeight = FontWeight.Medium)
  }
}
