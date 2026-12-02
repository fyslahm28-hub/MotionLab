package com.example.motionlab.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.motionlab.model.AspectRatio
import com.example.motionlab.ui.components.formatTimecode
import com.example.motionlab.ui.theme.*
import com.example.motionlab.viewmodel.MotionLabViewModel
import com.example.motionlab.viewmodel.ScreenDestination

private data class BlankCanvasPreset(
  val id: String,
  val title: String,
  val subtitle: String,
  val aspectRatio: AspectRatio,
  val icon: ImageVector
)

private val blankPresets = listOf(
  BlankCanvasPreset(
    id = "preset_16_9",
    title = "16:9 Widescreen Canvas",
    subtitle = "Empty 1080p landscape timeline for YouTube & documentaries.",
    aspectRatio = AspectRatio.RATIO_16_9,
    icon = Icons.Filled.Tv
  ),
  BlankCanvasPreset(
    id = "preset_9_16",
    title = "9:16 Vertical Canvas",
    subtitle = "Empty 1080p portrait timeline for Reels, Shorts & TikTok.",
    aspectRatio = AspectRatio.RATIO_9_16,
    icon = Icons.Filled.Smartphone
  ),
  BlankCanvasPreset(
    id = "preset_1_1",
    title = "1:1 Square Canvas",
    subtitle = "Empty 1080p square timeline for social feeds & promos.",
    aspectRatio = AspectRatio.RATIO_1_1,
    icon = Icons.Filled.CropSquare
  )
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplatesScreen(
  viewModel: MotionLabViewModel
) {
  val userProjects by viewModel.projects.collectAsState()

  BackHandler { viewModel.navigateTo(ScreenDestination.HOME) }

  Scaffold(
    containerColor = MotionLabBackground,
    topBar = {
      TopAppBar(
        title = { Text("Canvas Presets", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MotionLabSurface)
      )
    }
  ) { padding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
      item {
        Text(
          text = "Blank Aspect-Ratio Presets",
          color = MotionLabAccent,
          fontSize = 12.sp,
          fontWeight = FontWeight.Bold
        )
      }

      items(blankPresets, key = { it.id }) { preset ->
        Surface(
          shape = RoundedCornerShape(18.dp),
          color = MotionLabSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MotionLabBorder, RoundedCornerShape(18.dp))
        ) {
          Column(
            modifier = Modifier
              .background(Brush.horizontalGradient(listOf(Color(0xFF0E261E), Color(0xFF0A1B16))))
              .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(preset.icon, contentDescription = preset.title, tint = MotionLabAccent, modifier = Modifier.size(22.dp))
                Text(preset.title, color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 15.sp)
              }
              Text(preset.aspectRatio.label, color = MotionLabAccent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(preset.subtitle, color = MotionLabTextSecondary, fontSize = 12.sp)
            Button(
              onClick = { viewModel.createNewBlankProject(title = "Untitled ${preset.aspectRatio.label}", aspect = preset.aspectRatio) },
              modifier = Modifier.fillMaxWidth(),
              shape = RoundedCornerShape(12.dp),
              colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
            ) {
              Icon(Icons.Filled.AddCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Start Blank Project", fontWeight = FontWeight.Bold)
            }
          }
        }
      }

      if (userProjects.isNotEmpty()) {
        item {
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = "Reuse Your Own Projects",
            color = MotionLabAccent,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
          )
        }
        items(userProjects, key = { it.id }) { proj ->
          Surface(
            shape = RoundedCornerShape(16.dp),
            color = MotionLabSurface,
            modifier = Modifier
              .fillMaxWidth()
              .border(1.dp, MotionLabBorder, RoundedCornerShape(16.dp))
          ) {
            Row(
              modifier = Modifier.padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(proj.title, color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                  "${proj.aspectRatio.label} • ${proj.videoClips.size} clips • ${formatTimecode(proj.durationMs)}",
                  color = MotionLabTextSecondary,
                  fontSize = 11.sp
                )
              }
              OutlinedButton(
                onClick = { viewModel.createProjectFromTemplate(proj) },
                shape = RoundedCornerShape(10.dp)
              ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Clone", color = MotionLabAccent, fontSize = 12.sp)
              }
            }
          }
        }
      }
    }
  }
}
