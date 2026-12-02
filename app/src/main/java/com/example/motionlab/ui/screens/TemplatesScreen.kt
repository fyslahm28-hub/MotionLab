package com.example.motionlab.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.motionlab.engine.SampleData
import com.example.motionlab.ui.theme.*
import com.example.motionlab.viewmodel.MotionLabViewModel
import com.example.motionlab.viewmodel.ScreenDestination

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplatesScreen(
  viewModel: MotionLabViewModel
) {
  BackHandler { viewModel.navigateTo(ScreenDestination.HOME) }

  Scaffold(
    containerColor = MotionLabBackground,
    topBar = {
      TopAppBar(
        title = { Text("Production Templates", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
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
      items(SampleData.starterTemplates, key = { it.id }) { tpl ->
        Surface(
          shape = RoundedCornerShape(18.dp),
          color = MotionLabSurface,
          modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MotionLabBorder, RoundedCornerShape(18.dp))
        ) {
          Column {
            Image(
              painter = painterResource(id = tpl.coverDrawableRes),
              contentDescription = tpl.title,
              contentScale = ContentScale.Crop,
              modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
            )
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Text(tpl.title, color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text("${tpl.aspectRatio.label} • ${tpl.durationMs / 1000}s", color = MotionLabAccent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
              }
              Text(tpl.description, color = MotionLabTextSecondary, fontSize = 12.sp)
              Spacer(modifier = Modifier.height(4.dp))
              Button(
                onClick = { viewModel.createProjectFromTemplate(tpl) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
              ) {
                Icon(Icons.Filled.AddCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Use Template & Sync to Cloud", fontWeight = FontWeight.Bold)
              }
            }
          }
        }
      }
    }
  }
}
