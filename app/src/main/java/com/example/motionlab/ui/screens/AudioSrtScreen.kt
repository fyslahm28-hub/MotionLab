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
fun AudioSrtScreen(
  viewModel: MotionLabViewModel
) {
  val project by viewModel.activeProject.collectAsState()
  val assets by viewModel.assets.collectAsState()
  val isBusy by viewModel.isAudioStudioBusy.collectAsState()
  val presets = viewModel.audioSrtService.voicePresets

  var selectedTab by remember { mutableIntStateOf(0) }
  var scriptText by remember { mutableStateOf("স্বপ্ন দেখতে ভয় পেয়ো না, কারণ সাহসই বিজয়ের প্রথম চাবিকাঠি।") }
  var selectedPreset by remember { mutableStateOf(presets.first()) }
  var speed by remember { mutableFloatStateOf(1.0f) }
  var pitch by remember { mutableFloatStateOf(1.0f) }
  var languageHint by remember { mutableStateOf("Bengali / English") }

  var newSubText by remember { mutableStateOf("") }

  BackHandler { viewModel.navigateTo(ScreenDestination.HOME) }

  val importAudioLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument()
  ) { uri: Uri? ->
    if (uri != null) viewModel.importAudioFromUri(uri, category = "VOICEOVER", attachToTimeline = true)
  }

  val importSrtLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument()
  ) { uri: Uri? ->
    if (uri != null) viewModel.importSrtFromUri(uri)
  }

  val exportSrtLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/x-subrip")
  ) { uri: Uri? ->
    if (uri != null) viewModel.exportSrtToUri(uri)
  }

  val audioAssets = remember(assets) {
    assets.filter { it.resolvedType() == AssetType.AUDIO || it.resolvedType() == AssetType.VOICEOVER }
  }

  Scaffold(
    containerColor = MotionLabBackground,
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text("Audio & SRT Studio", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text("VOICELAB AI Engine • Android TTS WAV + Gemini STT", color = MotionLabAccent, fontSize = 10.sp)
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
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding)
    ) {
      TabRow(
        selectedTabIndex = selectedTab,
        containerColor = MotionLabSurface,
        contentColor = MotionLabAccent
      ) {
        Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Voiceover (TTS)", fontSize = 12.sp) })
        Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Audio -> SRT", fontSize = 12.sp) })
        Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("SRT Editor (${project.subtitles.size})", fontSize = 12.sp) })
      }

      if (isBusy) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = MotionLabAccent, trackColor = MotionLabElevated)
      }

      when (selectedTab) {
        0 -> {
          LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
          ) {
            item {
              Surface(
                shape = RoundedCornerShape(14.dp),
                color = MotionLabSurface,
                modifier = Modifier
                  .fillMaxWidth()
                  .border(1.dp, MotionLabBorder, RoundedCornerShape(14.dp))
              ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                  Text("Narration Script (Bengali / English / Hindi / Spanish)", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                  OutlinedTextField(
                    value = scriptText,
                    onValueChange = { scriptText = it },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth().testTag("tts_script_input")
                  )
                  Text("Speed: ${String.format("%.2fx", speed)} • Pitch: ${String.format("%.2f", pitch)}", color = MotionLabTextSecondary, fontSize = 11.sp)
                  Slider(value = speed, onValueChange = { speed = it }, valueRange = 0.6f..1.6f)
                  Slider(value = pitch, onValueChange = { pitch = it }, valueRange = 0.6f..1.5f)

                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                      onClick = { viewModel.previewVoicePreset(scriptText, selectedPreset, speed, pitch) },
                      enabled = !isBusy,
                      modifier = Modifier.weight(1f)
                    ) {
                      Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = MotionLabAccent)
                      Spacer(modifier = Modifier.width(4.dp))
                      Text("Preview", color = MotionLabAccent, fontSize = 12.sp)
                    }
                    Button(
                      onClick = { viewModel.synthesizeVoiceoverAndAttach(scriptText, selectedPreset, speed, pitch) },
                      enabled = !isBusy,
                      modifier = Modifier.weight(1.3f).testTag("synthesize_wav_button"),
                      colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
                    ) {
                      Icon(Icons.Filled.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(modifier = Modifier.width(6.dp))
                      Text("Synthesize WAV", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                  }

                  Text(
                    text = "Uses real Android TextToSpeech to synthesize local .WAV audio attached to your timeline. Note: Custom cloud neural voice cloning requires an external 3P API (not configured).",
                    color = MotionLabTextMuted,
                    fontSize = 10.sp,
                    lineHeight = 14.sp
                  )
                }
              }
            }

            item {
              Text("Voice Presets", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }

            items(presets, key = { it.id }) { preset ->
              val isSel = selectedPreset.id == preset.id
              Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (isSel) MotionLabElevated else MotionLabSurface,
                modifier = Modifier
                  .fillMaxWidth()
                  .border(1.dp, if (isSel) MotionLabAccent else MotionLabBorder, RoundedCornerShape(14.dp))
                  .clickable {
                    selectedPreset = preset
                    speed = preset.speed
                    pitch = preset.pitch
                  }
              ) {
                Column(modifier = Modifier.padding(12.dp)) {
                  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(preset.name, color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(preset.language, color = MotionLabAccent, fontSize = 11.sp)
                  }
                  Text(preset.description, color = MotionLabTextSecondary, fontSize = 11.sp)
                }
              }
            }
          }
        }

        1 -> {
          LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
          ) {
            item {
              Surface(
                shape = RoundedCornerShape(16.dp),
                color = MotionLabSurface,
                modifier = Modifier
                  .fillMaxWidth()
                  .border(1.dp, MotionLabBorder, RoundedCornerShape(16.dp))
              ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                  Text("Import Real Audio File (MP3, WAV, M4A, AAC, OGG)", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                  OutlinedTextField(
                    value = languageHint,
                    onValueChange = { languageHint = it },
                    label = { Text("Spoken Language Hint for Gemini STT") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                  )
                  Button(
                    onClick = { importAudioLauncher.launch(arrayOf("audio/*")) },
                    modifier = Modifier.fillMaxWidth().testTag("import_audio_file_button"),
                    colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
                  ) {
                    Icon(Icons.Filled.UploadFile, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Import Audio From Device")
                  }
                }
              }
            }

            item {
              Text("Imported Audio & Synthesized Voiceovers (${audioAssets.size})", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }

            if (audioAssets.isEmpty()) {
              item {
                Text(
                  "No audio files imported or synthesized yet. Import an MP3/WAV above or synthesize a Voiceover in Tab 1, then tap 'Transcribe -> SRT' to run real Gemini speech-to-text.",
                  color = MotionLabTextMuted,
                  fontSize = 12.sp
                )
              }
            } else {
              items(audioAssets, key = { it.id }) { asset ->
                Surface(
                  shape = RoundedCornerShape(14.dp),
                  color = MotionLabSurface,
                  modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MotionLabBorder, RoundedCornerShape(14.dp))
                ) {
                  Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Text(asset.title, color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                      Text("${asset.format} • ${asset.durationMs / 1000}s • ${asset.formattedSize()}", color = MotionLabTextMuted, fontSize = 11.sp)
                    }
                    IconButton(onClick = { viewModel.audioPlayer.playSingleFile(asset.localUri) }) {
                      Icon(Icons.Filled.PlayArrow, contentDescription = "Play Audio", tint = MotionLabAccent)
                    }
                    Button(
                      onClick = { viewModel.transcribeAudioFileToSrt(asset.localUri, asset.mimeType, languageHint) },
                      enabled = !isBusy,
                      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                      colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
                    ) {
                      Text("Gemini STT", fontSize = 11.sp)
                    }
                  }
                }
              }
            }
          }
        }

        2 -> {
          LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            item {
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                  onClick = { importSrtLauncher.launch(arrayOf("text/*", "application/x-subrip", "*/*")) },
                  modifier = Modifier.weight(1f).testTag("import_srt_button"),
                  colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
                ) {
                  Text("Import .SRT", fontSize = 12.sp)
                }
                OutlinedButton(
                  onClick = { exportSrtLauncher.launch("${project.title.replace(" ", "_")}.srt") },
                  modifier = Modifier.weight(1f).testTag("export_srt_button")
                ) {
                  Text("Export .SRT", color = MotionLabAccent, fontSize = 12.sp)
                }
              }
            }

            item {
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                  value = newSubText,
                  onValueChange = { newSubText = it },
                  placeholder = { Text("Add new subtitle line...", fontSize = 12.sp) },
                  singleLine = true,
                  modifier = Modifier.weight(1f)
                )
                Button(
                  onClick = {
                    if (newSubText.isNotBlank()) {
                      val start = (project.subtitles.maxOfOrNull { it.endMs } ?: 0L) + 200L
                      viewModel.addSubtitle(newSubText, start, start + 3000L)
                      newSubText = ""
                    }
                  },
                  colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
                ) { Text("Add") }
              }
            }

            items(project.subtitles, key = { it.id }) { sub ->
              var editLine by remember(sub.id, sub.text) { mutableStateOf(sub.text) }
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = MotionLabSurface,
                modifier = Modifier
                  .fillMaxWidth()
                  .border(1.dp, MotionLabBorder, RoundedCornerShape(12.dp))
              ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                      "#${sub.index} • ${SrtSubtitleTrack.formatTimestamp(sub.startMs)} --> ${SrtSubtitleTrack.formatTimestamp(sub.endMs)}",
                      color = MotionLabAccent,
                      fontSize = 10.sp,
                      fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = { viewModel.deleteSubtitle(sub.id) }, modifier = Modifier.size(24.dp)) {
                      Icon(Icons.Filled.Delete, contentDescription = "Delete Subtitle", tint = MotionLabError, modifier = Modifier.size(16.dp))
                    }
                  }
                  OutlinedTextField(
                    value = editLine,
                    onValueChange = {
                      editLine = it
                      viewModel.updateSubtitle(sub.id, it, sub.startMs, sub.endMs)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = LocalTextStyle.current.copy(fontSize = 12.sp)
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}
