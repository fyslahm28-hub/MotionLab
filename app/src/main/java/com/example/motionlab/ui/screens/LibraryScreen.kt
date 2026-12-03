package com.example.motionlab.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.motionlab.model.LibraryCategory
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
  val refreshTick by viewModel.catalogRefreshTick.collectAsState()

  var selectedTab by remember { mutableIntStateOf(0) }
  var selectedCategory by remember { mutableStateOf<LibraryCategory?>(null) }
  var showFavoritesOnly by remember { mutableStateOf(false) }
  var searchQuery by remember { mutableStateOf("") }
  var aiAssetPrompt by remember { mutableStateOf("") }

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

  val catalog = remember(assets, refreshTick) {
    viewModel.getProfessionalAssetCatalog()
  }

  val filteredCatalog = remember(catalog, selectedCategory, showFavoritesOnly, searchQuery) {
    catalog.filter { item ->
      val catOk = selectedCategory == null || item.category == selectedCategory
      val favOk = !showFavoritesOnly || item.isFavorite
      val queryOk = searchQuery.isBlank() ||
        item.title.contains(searchQuery, ignoreCase = true) ||
        item.category.displayName.contains(searchQuery, ignoreCase = true) ||
        item.subtitle.contains(searchQuery, ignoreCase = true)
      catOk && favOk && queryOk
    }
  }

  Scaffold(
    containerColor = MotionLabBackground,
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text("Professional Asset Library & Exports", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text("21 Categories • Reusable Visuals, Motion Graphics, LUTs, BGM & SFX", color = MotionLabAccent, fontSize = 10.sp)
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
      TabRow(selectedTabIndex = selectedTab, containerColor = MotionLabSurface, contentColor = MotionLabAccent) {
        Tab(
          selected = selectedTab == 0,
          onClick = { selectedTab = 0 },
          text = { Text("Asset Library (${catalog.size})", fontSize = 12.sp) }
        )
        Tab(
          selected = selectedTab == 1,
          onClick = { selectedTab = 1 },
          text = { Text("Export History (${exports.size})", fontSize = 12.sp) }
        )
      }

      if (selectedTab == 0) {
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(14.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          // 1. Custom Device Media Import Row
          item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
              Button(
                onClick = { pickVisualLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                modifier = Modifier.weight(1f).testTag("library_import_visual"),
                colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
              ) {
                Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Import Video / Photo", fontSize = 11.sp)
              }
              OutlinedButton(
                onClick = { pickAudioLauncher.launch(arrayOf("audio/*")) },
                modifier = Modifier.weight(1f).testTag("library_import_audio")
              ) {
                Icon(Icons.Filled.AudioFile, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Import Audio", color = MotionLabAccent, fontSize = 11.sp)
              }
            }
          }

          // 2. On-Demand AI Procedural Asset Generator Card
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
                  text = "AI Asset Generator (${selectedCategory?.displayName ?: "AI-Generated Visuals"})",
                  color = MotionLabGold,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold
                )
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                  OutlinedTextField(
                    value = aiAssetPrompt,
                    onValueChange = { aiAssetPrompt = it },
                    placeholder = { Text("Describe background, title, graphic or SFX...", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                  )
                  Button(
                    onClick = {
                      viewModel.generateAiAssetInLibrary(
                        prompt = aiAssetPrompt,
                        category = selectedCategory ?: LibraryCategory.AI_GENERATED_VISUALS
                      )
                      aiAssetPrompt = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
                  ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Create", fontSize = 11.sp)
                  }
                }
              }
            }
          }

          // 3. Search & Favorites Filter
          item {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              modifier = Modifier.fillMaxWidth()
            ) {
              OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search across 21 asset categories...", fontSize = 12.sp) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.weight(1f)
              )
              FilterChip(
                selected = showFavoritesOnly,
                onClick = { showFavoritesOnly = !showFavoritesOnly },
                label = { Text("★ Favorites", fontSize = 11.sp) }
              )
            }
          }

          // 4. All 21 Professional Category Chips
          item {
            Row(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
              FilterChip(
                selected = selectedCategory == null,
                onClick = { selectedCategory = null },
                label = { Text("All 21 Categories (${catalog.size})", fontSize = 11.sp) }
              )
              LibraryCategory.entries.forEach { cat ->
                FilterChip(
                  selected = selectedCategory == cat,
                  onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                  label = { Text(cat.displayName, fontSize = 11.sp) }
                )
              }
            }
          }

          // 5. Filtered Asset Cards
          items(filteredCatalog, key = { it.id }) { item ->
            val accentColor = remember(item.accentHex) {
              try { Color(android.graphics.Color.parseColor(item.accentHex)) } catch (_: Exception) { MotionLabAccent }
            }

            Surface(
              shape = RoundedCornerShape(14.dp),
              color = MotionLabSurface,
              modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MotionLabBorder, RoundedCornerShape(14.dp))
            ) {
              Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  // Preview Swatch Thumbnail
                  Box(
                    modifier = Modifier
                      .size(44.dp)
                      .clip(RoundedCornerShape(10.dp))
                      .background(accentColor.copy(alpha = 0.22f))
                      .border(1.dp, accentColor, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                  ) {
                    Text(item.previewEmoji, fontSize = 20.sp)
                  }
                  Spacer(modifier = Modifier.width(10.dp))
                  Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                      Text(
                        text = item.title,
                        color = MotionLabTextMain,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                      )
                      if (item.isAiGenerated) {
                        Text("AI", color = MotionLabGold, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold)
                      }
                    }
                    Text(
                      text = "${item.category.displayName} • ${item.format} • ${if (item.durationMs > 0) "${item.durationMs / 1000.0}s" else "Preset"}",
                      color = MotionLabAccent,
                      fontSize = 10.sp
                    )
                    Text(
                      text = item.sourceAndLicense,
                      color = MotionLabTextMuted,
                      fontSize = 9.sp,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis
                    )
                  }
                  IconButton(
                    onClick = { viewModel.toggleAssetFavorite(item.id) },
                    modifier = Modifier.size(32.dp)
                  ) {
                    Icon(
                      imageVector = if (item.isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                      contentDescription = "Favorite",
                      tint = if (item.isFavorite) MotionLabGold else MotionLabTextMuted
                    )
                  }
                }

                // Actions Row: Add to Project, Replace in Scene, or Delete Custom Asset
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                  Button(
                    onClick = { viewModel.addProfessionalAssetToProject(item) },
                    colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.weight(1f).height(32.dp)
                  ) {
                    Text("+ Add to Project", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                  }
                  OutlinedButton(
                    onClick = { viewModel.replaceSelectedWithProfessionalAsset(item) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.weight(1f).height(32.dp)
                  ) {
                    Text("Replace Scene", color = MotionLabAccent, fontSize = 11.sp)
                  }
                  if (item.category == LibraryCategory.CUSTOM_UPLOADED) {
                    val rawMatch = assets.firstOrNull { it.localUri == item.localUri && it.localUri.isNotBlank() }
                    if (rawMatch != null) {
                      IconButton(
                        onClick = { viewModel.deleteAsset(rawMatch) },
                        modifier = Modifier.size(32.dp)
                      ) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete Custom Asset", tint = MotionLabError, modifier = Modifier.size(16.dp))
                      }
                    }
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
