package com.example.motionlab.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.motionlab.model.AssetType
import com.example.motionlab.ui.theme.*
import com.example.motionlab.viewmodel.MotionLabViewModel
import com.example.motionlab.viewmodel.ScreenDestination

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
  viewModel: MotionLabViewModel
) {
  val assets by viewModel.assets.collectAsState()
  val exports by viewModel.exports.collectAsState()

  var selectedTab by remember { mutableIntStateOf(0) }
  var selectedFolder by remember { mutableStateOf("All") }
  var searchQuery by remember { mutableStateOf("") }

  BackHandler { viewModel.navigateTo(ScreenDestination.HOME) }

  val pickVisualLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia()
  ) { uri: Uri? ->
    if (uri != null) viewModel.importVisualMedia(uri)
  }

  val pickAudioLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument()
  ) { uri: Uri? ->
    if (uri != null) viewModel.importAudioFromUri(uri, category = "BGM", attachToTimeline = false)
  }

  val folders = remember(assets) {
    listOf("All") + assets.map { it.folder }.distinct().sorted()
  }

  val filteredAssets = remember(assets, selectedFolder, searchQuery) {
    assets.filter { asset ->
      val folderOk = selectedFolder == "All" || asset.folder == selectedFolder
      val queryOk = searchQuery.isBlank() || asset.title.contains(searchQuery, ignoreCase = true)
      folderOk && queryOk
    }
  }

  Scaffold(
    containerColor = MotionLabBackground,
    topBar = {
      TopAppBar(
        title = { Text("Asset Library & Exports", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MotionLabSurface)
      )
    }
  ) { padding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding)
    ) {
      TabRow(selectedTabIndex = selectedTab, containerColor = MotionLabSurface, contentColor = MotionLabAccent) {
        Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Media Assets (${assets.size})", fontSize = 12.sp) })
        Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Export History (${exports.size})", fontSize = 12.sp) })
      }

      if (selectedTab == 0) {
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
              Button(
                onClick = { pickVisualLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                modifier = Modifier.weight(1f).testTag("library_import_visual"),
                colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
              ) {
                Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Video / Photo", fontSize = 12.sp)
              }
              OutlinedButton(
                onClick = { pickAudioLauncher.launch(arrayOf("audio/*")) },
                modifier = Modifier.weight(1f).testTag("library_import_audio")
              ) {
                Icon(Icons.Filled.AudioFile, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Audio File", color = MotionLabAccent, fontSize = 12.sp)
              }
            }
          }

          item {
            OutlinedTextField(
              value = searchQuery,
              onValueChange = { searchQuery = it },
              placeholder = { Text("Search imported media...", fontSize = 12.sp) },
              leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
              singleLine = true,
              modifier = Modifier.fillMaxWidth()
            )
          }

          item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
              folders.forEach { folder ->
                FilterChip(
                  selected = selectedFolder == folder,
                  onClick = { selectedFolder = folder },
                  label = { Text(folder, fontSize = 11.sp) }
                )
              }
            }
          }

          if (filteredAssets.isEmpty()) {
            item {
              Text(
                "No media assets yet. Use 'Video / Photo' or 'Audio File' above to import files from your device into your Firestore-synced library.",
                color = MotionLabTextMuted,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 12.dp)
              )
            }
          } else {
            items(filteredAssets, key = { it.id }) { asset ->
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
                  Icon(
                    imageVector = when (asset.resolvedType()) {
                      AssetType.VIDEO -> Icons.Filled.Videocam
                      AssetType.IMAGE -> Icons.Filled.Image
                      AssetType.VOICEOVER -> Icons.Filled.Mic
                      AssetType.AUDIO -> Icons.Filled.MusicNote
                      else -> Icons.Filled.Description
                    },
                    contentDescription = null,
                    tint = MotionLabAccent,
                    modifier = Modifier.size(24.dp)
                  )
                  Spacer(modifier = Modifier.width(10.dp))
                  Column(modifier = Modifier.weight(1f)) {
                    Text(asset.title, color = MotionLabTextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${asset.folder} • ${asset.format} • ${asset.durationMs / 1000}s • ${asset.formattedSize()}", color = MotionLabTextMuted, fontSize = 10.sp)
                  }
                  TextButton(onClick = { viewModel.attachAssetToTimeline(asset) }) {
                    Text("+ Timeline", color = MotionLabAccent, fontSize = 11.sp)
                  }
                  IconButton(onClick = { viewModel.deleteAsset(asset) }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete Asset", tint = MotionLabError, modifier = Modifier.size(18.dp))
                  }
                }
              }
            }
          }
        }
      } else {
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          if (exports.isEmpty()) {
            item {
              Text(
                "No MP4 exports recorded yet. Open a project in Editor and tap 'Export' to render a verified H.264 MP4.",
                color = MotionLabTextMuted,
                fontSize = 12.sp
              )
            }
          } else {
            items(exports, key = { it.id }) { exp ->
              Surface(
                shape = RoundedCornerShape(14.dp),
                color = MotionLabSurface,
                modifier = Modifier
                  .fillMaxWidth()
                  .border(1.dp, MotionLabBorder, RoundedCornerShape(14.dp))
              ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(exp.projectTitle, color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(
                      exp.status,
                      color = if (exp.status == "COMPLETED") MotionLabAccent else MotionLabError,
                      fontWeight = FontWeight.Bold,
                      fontSize = 11.sp
                    )
                  }
                  Text("${exp.fileName} • ${exp.resolution} @ ${exp.fps}fps • ${exp.formattedSize()}", color = MotionLabTextSecondary, fontSize = 11.sp)
                  if (exp.outputUri.isNotBlank()) {
                    Text("Output: Movies/MotionLabAI", color = MotionLabTextMuted, fontSize = 10.sp)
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
