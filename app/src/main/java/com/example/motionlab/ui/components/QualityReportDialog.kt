package com.example.motionlab.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.motionlab.model.ChecklistItemStatus
import com.example.motionlab.model.QualityInspectionReport
import com.example.motionlab.model.QualityIssue
import com.example.motionlab.ui.theme.*

@Composable
fun QualityReportDialog(
  report: QualityInspectionReport,
  onAutoFixIssue: (QualityIssue) -> Unit,
  onAutoFixAll: () -> Unit = {},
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
      Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Production Completeness Checklist",
              color = MotionLabTextMain,
              fontWeight = FontWeight.ExtraBold,
              fontSize = 15.sp
            )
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

        // Summary counters: Completed / Warning / Failed
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          StatusCounterPill(
            label = "Completed",
            count = report.completedCount,
            tint = MotionLabAccent,
            modifier = Modifier.weight(1f)
          )
          StatusCounterPill(
            label = "Warnings",
            count = report.warningCount,
            tint = MotionLabWarning,
            modifier = Modifier.weight(1f)
          )
          StatusCounterPill(
            label = "Failed",
            count = report.failedCount,
            tint = MotionLabError,
            modifier = Modifier.weight(1f)
          )
        }

        if (report.issues.any { it.autoFixAvailable }) {
          Button(
            onClick = onAutoFixAll,
            colors = ButtonDefaults.buttonColors(containerColor = MotionLabPrimary),
            modifier = Modifier.fillMaxWidth()
          ) {
            Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = "Auto-Fix All Supported Issues (${report.issues.count { it.autoFixAvailable }})",
              fontSize = 12.sp,
              fontWeight = FontWeight.Bold
            )
          }
        }

        // 12-Point Checklist View
        LazyColumn(
          modifier = Modifier.heightIn(max = 310.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          if (report.checklist.isNotEmpty()) {
            items(report.checklist, key = { it.id }) { item ->
              val (icon, tint) = when (item.status) {
                ChecklistItemStatus.COMPLETED -> Icons.Filled.CheckCircle to MotionLabAccent
                ChecklistItemStatus.WARNING -> Icons.Filled.Warning to MotionLabWarning
                ChecklistItemStatus.FAILED -> Icons.Filled.Error to MotionLabError
              }
              val matchingIssue = report.issues.firstOrNull { it.id == item.autoFixId }
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(10.dp))
                  .background(MotionLabElevated)
                  .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Icon(icon, contentDescription = item.status.label, tint = tint, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(item.title, color = MotionLabTextMain, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text("• ${item.status.label}", color = tint, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                  }
                  Text(item.detail, color = MotionLabTextSecondary, fontSize = 11.sp, lineHeight = 14.sp)
                }
                if (matchingIssue != null && matchingIssue.autoFixAvailable) {
                  TextButton(onClick = { onAutoFixIssue(matchingIssue) }) {
                    Icon(Icons.Filled.Build, contentDescription = null, tint = MotionLabAccent, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(item.autoFixLabel, color = MotionLabAccent, fontSize = 11.sp)
                  }
                }
              }
            }
          } else {
            items(report.issues, key = { it.id }) { issue ->
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(10.dp))
                  .background(MotionLabElevated)
                  .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = MotionLabWarning, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(issue.title, color = MotionLabTextMain, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                  Text(issue.description, color = MotionLabTextSecondary, fontSize = 11.sp)
                }
                if (issue.autoFixAvailable) {
                  TextButton(onClick = { onAutoFixIssue(issue) }) {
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

@Composable
private fun StatusCounterPill(
  label: String,
  count: Int,
  tint: Color,
  modifier: Modifier = Modifier
) {
  Surface(
    shape = RoundedCornerShape(10.dp),
    color = tint.copy(alpha = 0.14f),
    modifier = modifier
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      modifier = Modifier.padding(vertical = 6.dp, horizontal = 8.dp)
    ) {
      Text(
        text = count.toString(),
        color = tint,
        fontSize = 14.sp,
        fontWeight = FontWeight.ExtraBold
      )
      Text(
        text = label,
        color = MotionLabTextSecondary,
        fontSize = 10.sp
      )
    }
  }
}
