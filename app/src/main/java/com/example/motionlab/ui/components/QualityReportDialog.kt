package com.example.motionlab.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.motionlab.model.IssueSeverity
import com.example.motionlab.model.QualityInspectionReport
import com.example.motionlab.model.QualityIssue
import com.example.motionlab.ui.theme.*

@Composable
fun QualityReportDialog(
  report: QualityInspectionReport,
  onAutoFixIssue: (QualityIssue) -> Unit,
  onProceedToExport: () -> Unit,
  onDismiss: () -> Unit
) {
  Dialog(onDismissRequest = onDismiss) {
    Surface(
      shape = RoundedCornerShape(22.dp),
      color = MotionLabSurface,
      modifier = Modifier
        .fillMaxWidth()
        .border(1.dp, MotionLabBorder, RoundedCornerShape(22.dp))
    ) {
      Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Column {
            Text("Quality Inspection Report", color = MotionLabTextMain, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(report.summaryText, color = MotionLabTextSecondary, fontSize = 11.sp)
          }
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (report.overallScore >= 85) MotionLabPrimary.copy(alpha = 0.25f) else MotionLabWarning.copy(alpha = 0.25f)
          ) {
            Text(
              text = "${report.overallScore}/100",
              color = if (report.overallScore >= 85) MotionLabAccent else MotionLabWarning,
              fontWeight = FontWeight.ExtraBold,
              fontSize = 15.sp,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
          }
        }

        if (report.issues.isEmpty()) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(12.dp))
              .background(MotionLabElevated)
              .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MotionLabAccent)
            Spacer(modifier = Modifier.width(10.dp))
            Text("All media files, audio levels, subtitles, and FPS checks verified.", color = MotionLabTextMain, fontSize = 12.sp)
          }
        } else {
          LazyColumn(
            modifier = Modifier.heightIn(max = 260.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            items(report.issues, key = { it.id }) { issue ->
              val (icon, tint) = when (issue.severity) {
                IssueSeverity.CRITICAL_ERROR -> Icons.Filled.Error to MotionLabError
                IssueSeverity.WARNING -> Icons.Filled.Warning to MotionLabWarning
                IssueSeverity.INFO -> Icons.Filled.Info to MotionLabAccent
              }
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(12.dp))
                  .background(MotionLabElevated)
                  .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(issue.title, color = MotionLabTextMain, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                  Text(issue.description, color = MotionLabTextSecondary, fontSize = 11.sp, lineHeight = 14.sp)
                }
                if (issue.autoFixAvailable) {
                  TextButton(onClick = { onAutoFixIssue(issue) }) {
                    Icon(Icons.Filled.Build, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(issue.fixActionLabel, color = MotionLabAccent, fontSize = 11.sp)
                  }
                }
              }
            }
          }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
          TextButton(onClick = onDismiss) {
            Text("Close", color = MotionLabTextSecondary)
          }
          Spacer(modifier = Modifier.width(8.dp))
          Button(
            onClick = {
              onDismiss()
              onProceedToExport()
            },
            enabled = report.isReadyForExport,
            colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary)
          ) {
            Text("Proceed to MP4 Export", color = Color.White)
          }
        }
      }
    }
  }
}
