package com.example.motionlab.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.motionlab.service.InAppUpdateState
import com.example.motionlab.service.InAppUpdateStatus
import com.example.motionlab.ui.theme.*

@Composable
fun InAppUpdateBanner(
  updateState: InAppUpdateState,
  onOpenUpdateDialog: () -> Unit
) {
  val release = updateState.latestRelease ?: return
  if (!updateState.isUpdateAvailable) return

  Surface(
    color = MotionLabPrimary.copy(alpha = 0.25f),
    modifier = Modifier
      .fillMaxWidth()
      .clickable { onOpenUpdateDialog() }
      .testTag("in_app_update_banner")
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 14.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.weight(1f)
      ) {
        Icon(
          imageVector = Icons.Filled.SystemUpdate,
          contentDescription = "Update Available",
          tint = MotionLabAccent,
          modifier = Modifier.size(18.dp)
        )
        Column {
          Text(
            text = "New Auto-Update Available: v${release.versionName} (Build ${release.versionCode})",
            color = MotionLabTextMain,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp
          )
          Text(
            text = when (updateState.status) {
              InAppUpdateStatus.DOWNLOADING -> "Downloading (${(updateState.downloadProgress * 100).toInt()}%)..."
              InAppUpdateStatus.READY_TO_INSTALL -> "Downloaded & Ready to Install — Tap to update"
              else -> "Tap to view release notes & install update"
            },
            color = MotionLabAccent,
            fontSize = 10.sp
          )
        }
      }

      Surface(
        shape = RoundedCornerShape(8.dp),
        color = MotionLabAccent
      ) {
        Text(
          text = if (updateState.status == InAppUpdateStatus.READY_TO_INSTALL) "INSTALL" else "UPDATE",
          color = MotionLabBackground,
          fontWeight = FontWeight.ExtraBold,
          fontSize = 10.sp,
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
      }
    }
  }
}

@Composable
fun InAppUpdateModalDialog(
  updateState: InAppUpdateState,
  onTriggerUpdate: () -> Unit,
  onDismiss: () -> Unit
) {
  val release = updateState.latestRelease ?: return
  if (!updateState.showUpdateDialog || !updateState.isUpdateAvailable) return

  Dialog(
    onDismissRequest = {
      if (!release.mandatory) onDismiss()
    },
    properties = DialogProperties(
      dismissOnBackPress = !release.mandatory,
      dismissOnClickOutside = !release.mandatory
    )
  ) {
    Surface(
      shape = RoundedCornerShape(22.dp),
      color = MotionLabSurface,
      modifier = Modifier
        .fillMaxWidth()
        .border(1.5.dp, MotionLabAccent, RoundedCornerShape(22.dp))
        .testTag("in_app_update_modal")
    ) {
      Column(
        modifier = Modifier.padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Box(
              modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MotionLabPrimary.copy(alpha = 0.25f)),
              contentAlignment = Alignment.Center
            ) {
              Icon(
                imageVector = Icons.Filled.SystemUpdate,
                contentDescription = "In-App Auto Update",
                tint = MotionLabAccent,
                modifier = Modifier.size(24.dp)
              )
            }
            Column {
              Text(
                text = "In-App Auto Update",
                color = MotionLabTextMain,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.sp
              )
              Text(
                text = "v${updateState.installedVersionName} (${updateState.installedVersionCode}) → v${release.versionName} (${release.versionCode})",
                color = MotionLabAccent,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp
              )
            }
          }

          Surface(
            shape = RoundedCornerShape(8.dp),
            color = if (release.mandatory) MotionLabError.copy(alpha = 0.2f) else MotionLabPrimary.copy(alpha = 0.25f)
          ) {
            Text(
              text = if (release.mandatory) "MANDATORY" else release.channel,
              color = if (release.mandatory) MotionLabError else MotionLabAccent,
              fontSize = 10.sp,
              fontWeight = FontWeight.Bold,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
          }
        }

        HorizontalDivider(color = MotionLabBorder)

        Text(
          text = "What's New in v${release.versionName}:",
          color = MotionLabTextMain,
          fontWeight = FontWeight.Bold,
          fontSize = 13.sp
        )

        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MotionLabElevated,
          modifier = Modifier.fillMaxWidth()
        ) {
          Text(
            text = release.releaseNotes.ifBlank {
              "• Performance & stability improvements\n• Enhanced AI Director & Code-to-Video Engine"
            },
            color = MotionLabTextSecondary,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            modifier = Modifier.padding(12.dp)
          )
        }

        if (updateState.status == InAppUpdateStatus.DOWNLOADING || updateState.status == InAppUpdateStatus.READY_TO_INSTALL) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Text(
                text = updateState.statusMessage,
                color = MotionLabAccent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
              )
              Text(
                text = "${(updateState.downloadProgress * 100).toInt()}%",
                color = MotionLabTextMain,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
              )
            }
            LinearProgressIndicator(
              progress = { updateState.downloadProgress.coerceIn(0f, 1f) },
              modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(4.dp)),
              color = MotionLabAccent,
              trackColor = MotionLabElevated
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          if (!release.mandatory) {
            OutlinedButton(
              onClick = onDismiss,
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(12.dp)
            ) {
              Text("Later", color = MotionLabTextSecondary, fontSize = 12.sp)
            }
          }

          Button(
            onClick = onTriggerUpdate,
            enabled = updateState.status != InAppUpdateStatus.DOWNLOADING,
            modifier = Modifier
              .weight(1.4f)
              .testTag("in_app_update_now_button"),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
              containerColor = MotionLabPrimary,
              contentColor = Color.White
            )
          ) {
            Icon(
              imageVector = if (updateState.status == InAppUpdateStatus.READY_TO_INSTALL) {
                Icons.Filled.InstallMobile
              } else {
                Icons.Filled.CloudDownload
              },
              contentDescription = null,
              modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = when (updateState.status) {
                InAppUpdateStatus.DOWNLOADING -> "Downloading..."
                InAppUpdateStatus.READY_TO_INSTALL -> "Install Update Now"
                else -> "Update Now"
              },
              fontWeight = FontWeight.Bold,
              fontSize = 12.sp
            )
          }
        }
      }
    }
  }
}
