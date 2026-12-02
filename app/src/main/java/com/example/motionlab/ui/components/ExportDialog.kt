package com.example.motionlab.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.motionlab.model.ExportResolution
import com.example.motionlab.model.LicenseState
import com.example.motionlab.model.MotionLabProject
import com.example.motionlab.service.ExportJobState
import com.example.motionlab.service.ExportStatus
import com.example.motionlab.ui.theme.*

@Composable
fun ExportDialog(
  project: MotionLabProject,
  exportState: ExportJobState,
  licenseState: LicenseState,
  onStartExport: (ExportResolution, Int, Boolean) -> Unit,
  onCancelExport: () -> Unit,
  onExportProjectPackage: () -> Unit,
  onDismiss: () -> Unit
) {
  var selectedRes by remember { mutableStateOf(project.resolution) }
  var selectedFps by remember { mutableIntStateOf(if (project.fps in listOf(24, 30)) project.fps else 30) }
  var burnInSubtitles by remember { mutableStateOf(true) }

  val isBusy = exportState.status == ExportStatus.PREPARING ||
    exportState.status == ExportStatus.RENDERING_VIDEO ||
    exportState.status == ExportStatus.FINALIZING

  Dialog(onDismissRequest = { if (!isBusy) onDismiss() }) {
    Surface(
      shape = RoundedCornerShape(22.dp),
      color = MotionLabSurface,
      modifier = Modifier
        .fillMaxWidth()
        .border(1.dp, MotionLabBorder, RoundedCornerShape(22.dp))
    ) {
      Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Filled.MovieCreation, contentDescription = null, tint = MotionLabAccent)
          Spacer(modifier = Modifier.width(8.dp))
          Column {
            Text("On-Device H.264 MP4 Export", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(
              "Quota: ${licenseState.exportCountMonth}/${licenseState.exportMonthlyLimit} this month • ${licenseState.tier.displayName}",
              color = MotionLabTextMuted,
              fontSize = 11.sp
            )
          }
        }

        if (exportState.status == ExportStatus.IDLE || exportState.status == ExportStatus.CANCELLED) {
          Text("Resolution", color = MotionLabTextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ExportResolution.entries.forEach { res ->
              FilterChip(
                selected = selectedRes == res,
                onClick = { selectedRes = res },
                label = { Text(res.label, fontSize = 12.sp) }
              )
            }
          }

          Text("Frame Rate", color = MotionLabTextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(24, 30).forEach { fps ->
              FilterChip(
                selected = selectedFps == fps,
                onClick = { selectedFps = fps },
                label = { Text("$fps FPS", fontSize = 12.sp) }
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Burn-in SRT Subtitles", color = MotionLabTextMain, fontSize = 13.sp, fontWeight = FontWeight.Medium)
              Text("Render captions directly into the MP4 video frames", color = MotionLabTextMuted, fontSize = 11.sp)
            }
            Switch(
              checked = burnInSubtitles,
              onCheckedChange = { burnInSubtitles = it },
              colors = SwitchDefaults.colors(checkedThumbColor = MotionLabAccent, checkedTrackColor = MotionLabPrimary)
            )
          }

          if (exportState.status == ExportStatus.CANCELLED) {
            Text("Previous render was cancelled.", color = MotionLabWarning, fontSize = 12.sp)
          }

          Button(
            onClick = { onStartExport(selectedRes, selectedFps, burnInSubtitles) },
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp)
              .testTag("start_real_export_button"),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
          ) {
            Text("Render Real MP4 Video", fontWeight = FontWeight.Bold)
          }

          OutlinedButton(
            onClick = onExportProjectPackage,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
          ) {
            Icon(Icons.Filled.SaveAlt, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Export Editable Package (.motionlab.json)", color = MotionLabAccent, fontSize = 12.sp)
          }

          TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
            Text("Close", color = MotionLabTextSecondary)
          }
        } else if (isBusy) {
          LinearProgressIndicator(
            progress = { exportState.progress.coerceIn(0f, 1f) },
            modifier = Modifier
              .fillMaxWidth()
              .height(8.dp),
            color = MotionLabAccent,
            trackColor = MotionLabElevated
          )
          Text(
            text = "${(exportState.progress * 100).toInt()}% — ${exportState.currentStepText}",
            color = MotionLabTextMain,
            fontSize = 12.sp
          )
          OutlinedButton(
            onClick = onCancelExport,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MotionLabError)
          ) {
            Text("Cancel Render")
          }
        } else if (exportState.status == ExportStatus.COMPLETED) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MotionLabAccent)
            Spacer(modifier = Modifier.width(8.dp))
            Text("MP4 Export Verified!", color = MotionLabAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
          }
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MotionLabElevated,
            modifier = Modifier.fillMaxWidth()
          ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(exportState.currentStepText, color = MotionLabTextMain, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
              Text("File Size: ${String.format("%.2f MB", exportState.fileSizeMb)} (${exportState.fileSizeBytes} bytes)", color = MotionLabTextSecondary, fontSize = 11.sp)
              Text("Saved To: Movies/MotionLabAI", color = MotionLabAccent, fontSize = 11.sp)
              exportState.statusNote?.let {
                Spacer(modifier = Modifier.height(4.dp))
                Text(it, color = MotionLabTextMuted, fontSize = 10.sp, lineHeight = 14.sp)
              }
            }
          }
          Button(
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
          ) {
            Text("Done")
          }
        } else if (exportState.status == ExportStatus.FAILED) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Error, contentDescription = null, tint = MotionLabError)
            Spacer(modifier = Modifier.width(8.dp))
            Text("MP4 Render Failed", color = MotionLabError, fontWeight = FontWeight.Bold, fontSize = 15.sp)
          }
          Text(
            text = exportState.error ?: "Hardware encoder encountered an error on this device.",
            color = MotionLabTextSecondary,
            fontSize = 12.sp
          )
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) { Text("Close", color = MotionLabTextSecondary) }
            Button(
              onClick = { onStartExport(selectedRes, selectedFps, burnInSubtitles) },
              colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
            ) {
              Text("Retry")
            }
          }
        }
      }
    }
  }
}
