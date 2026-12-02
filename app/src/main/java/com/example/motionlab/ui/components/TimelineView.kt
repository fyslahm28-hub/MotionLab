package com.example.motionlab.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.motionlab.model.*
import com.example.motionlab.service.MediaImportHelper
import com.example.motionlab.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun TimelineView(
  project: MotionLabProject,
  selectedClipId: String?,
  playheadMs: Long,
  onSelectClip: (String) -> Unit,
  onSeekTo: (Long) -> Unit,
  onToggleMuteAll: () -> Unit,
  onEditCoverClick: () -> Unit,
  onAddClipClick: () -> Unit,
  onAudioTrackClick: () -> Unit,
  onTextTrackClick: () -> Unit,
  onSubtitleTrackClick: () -> Unit,
  modifier: Modifier = Modifier
) {
  val scrollState = rememberScrollState()
  val allMuted = project.videoClips.all { it.isMuted } && project.audioTracks.all { it.isMuted }
  val pxPerSecond = 26

  Column(
    modifier = modifier
      .fillMaxWidth()
      .background(MotionLabBackground)
      .padding(vertical = 6.dp)
  ) {
    // Interactive Playhead Scrubber
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      Text(
        text = formatTimecode(playheadMs),
        color = MotionLabAccent,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold
      )
      Slider(
        value = playheadMs.toFloat(),
        onValueChange = { onSeekTo(it.toLong()) },
        valueRange = 0f..project.durationMs.coerceAtLeast(1000L).toFloat(),
        colors = SliderDefaults.colors(
          thumbColor = MotionLabAccent,
          activeTrackColor = MotionLabPrimary,
          inactiveTrackColor = MotionLabElevated
        ),
        modifier = Modifier
          .weight(1f)
          .padding(horizontal = 8.dp)
          .height(28.dp)
          .testTag("timeline_scrubber")
      )
      Text(
        text = formatTimecode(project.durationMs),
        color = MotionLabTextMuted,
        fontSize = 11.sp
      )
    }

    Spacer(modifier = Modifier.height(4.dp))

    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 10.dp),
      verticalAlignment = Alignment.Top
    ) {
      // Left Fixed Controls: Mute & Cover
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.width(64.dp)
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { onToggleMuteAll() }
            .padding(6.dp)
            .testTag("timeline_mute_button")
        ) {
          Icon(
            imageVector = if (allMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
            contentDescription = "Mute All",
            tint = if (allMuted) MotionLabError else MotionLabTextMain,
            modifier = Modifier.size(20.dp)
          )
          Text(
            text = if (allMuted) "Muted" else "Mute",
            color = MotionLabTextSecondary,
            fontSize = 10.sp
          )
        }

        Box(
          modifier = Modifier
            .size(52.dp)
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, MotionLabAccent.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .clickable { onEditCoverClick() }
            .testTag("timeline_cover_button"),
          contentAlignment = Alignment.Center
        ) {
          CoverThumbnail(project = project)
          Box(
            modifier = Modifier
              .fillMaxSize()
              .background(Color.Black.copy(alpha = 0.45f)),
            contentAlignment = Alignment.Center
          ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              Icon(Icons.Filled.Edit, contentDescription = "Cover", tint = Color.White, modifier = Modifier.size(14.dp))
              Text("Cover", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
          }
        }
      }

      Spacer(modifier = Modifier.width(6.dp))

      // Scrollable Multi-Track Lanes
      Column(
        modifier = Modifier
          .weight(1f)
          .horizontalScroll(scrollState),
        verticalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        // 1. Video Clip Lane
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
          project.videoClips.forEach { clip ->
            val widthDp = ((clip.effectiveDurationMs / 1000L).toInt().coerceAtLeast(3) * pxPerSecond).dp
            val isSelected = clip.id == selectedClipId
            ClipTrackCard(
              clip = clip,
              isSelected = isSelected,
              widthDp = widthDp,
              onClick = { onSelectClip(clip.id) }
            )
          }

          // Add Clip (+) Button -> opens Android Photo Picker
          Box(
            modifier = Modifier
              .size(48.dp)
              .clip(RoundedCornerShape(10.dp))
              .background(MotionLabElevated)
              .border(1.dp, MotionLabAccent.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
              .clickable { onAddClipClick() }
              .testTag("timeline_add_clip_button"),
            contentAlignment = Alignment.Center
          ) {
            Icon(Icons.Filled.Add, contentDescription = "Import Video or Photo", tint = MotionLabAccent)
          }
        }

        // 2. Text & Stickers Lane
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier
            .height(28.dp)
            .clickable { onTextTrackClick() }
        ) {
          if (project.textOverlays.isEmpty() && project.stickers.isEmpty()) {
            TrackPlaceholderPill(
              icon = Icons.Filled.Title,
              label = "Tap to add Text or Stickers",
              bg = Color(0xFF3E2D6B).copy(alpha = 0.55f)
            )
          } else {
            project.textOverlays.forEach { ov ->
              val w = (((ov.endMs - ov.startMs) / 1000L).toInt().coerceAtLeast(3) * pxPerSecond).dp
              Row(
                modifier = Modifier
                  .width(w)
                  .fillMaxHeight()
                  .clip(RoundedCornerShape(8.dp))
                  .background(Color(0xFF6B4FE0))
                  .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Text("T", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
                Spacer(modifier = Modifier.width(6.dp))
                Text(ov.text, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
              }
            }
            project.stickers.forEach { st ->
              Row(
                modifier = Modifier
                  .height(28.dp)
                  .clip(RoundedCornerShape(8.dp))
                  .background(Color(0xFF8C44B8))
                  .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Text("${st.emoji} ${st.label}", color = Color.White, fontSize = 11.sp, maxLines = 1)
              }
            }
          }
        }

        // 3. Subtitles Lane
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          modifier = Modifier
            .height(26.dp)
            .clickable { onSubtitleTrackClick() }
        ) {
          if (project.subtitles.isEmpty()) {
            TrackPlaceholderPill(
              icon = Icons.Filled.Subtitles,
              label = "Tap to add or import SRT subtitles",
              bg = Color(0xFF1E4035)
            )
          } else {
            project.subtitles.take(12).forEach { sub ->
              val w = (((sub.endMs - sub.startMs) / 1000L).toInt().coerceAtLeast(2) * pxPerSecond).dp
              Row(
                modifier = Modifier
                  .width(w)
                  .fillMaxHeight()
                  .clip(RoundedCornerShape(6.dp))
                  .background(Color(0xFF205E47))
                  .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Text(
                  text = sub.text,
                  color = MotionLabTextMain,
                  fontSize = 10.sp,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }
            }
          }
        }

        // 4. Audio & Voiceover Lane with Real Waveform Bars
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier
            .height(34.dp)
            .clickable { onAudioTrackClick() }
        ) {
          if (project.audioTracks.isEmpty()) {
            TrackPlaceholderPill(
              icon = Icons.Filled.MusicNote,
              label = "Tap to import MP3/WAV or Voiceover",
              bg = Color(0xFF143547)
            )
          } else {
            project.audioTracks.forEach { aud ->
              val w = ((aud.durationMs / 1000L).toInt().coerceAtLeast(4) * pxPerSecond).dp
              Row(
                modifier = Modifier
                  .width(w)
                  .fillMaxHeight()
                  .clip(RoundedCornerShape(8.dp))
                  .background(if (aud.isMuted) Color(0xFF222E35) else Color(0xFF134B69))
                  .border(1.dp, MotionLabAccent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                  .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Icon(
                  imageVector = if (aud.category == "VOICEOVER") Icons.Filled.Mic else Icons.Filled.MusicNote,
                  contentDescription = null,
                  tint = MotionLabAccent,
                  modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                  text = aud.name,
                  color = Color.White,
                  fontSize = 10.sp,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.widthIn(max = 90.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                // Waveform bars
                Row(
                  horizontalArrangement = Arrangement.spacedBy(2.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  modifier = Modifier.height(20.dp)
                ) {
                  val pts = aud.waveformPoints.ifEmpty { listOf(0.3f, 0.7f, 0.5f, 0.9f, 0.4f, 0.6f, 0.8f) }
                  pts.take(24).forEach { v ->
                    Box(
                      modifier = Modifier
                        .width(2.dp)
                        .height((v.coerceIn(0.15f, 1f) * 18).dp)
                        .background(MotionLabAccent.copy(alpha = 0.85f), RoundedCornerShape(1.dp))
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
}

@Composable
private fun CoverThumbnail(project: MotionLabProject) {
  var coverBmp by remember { mutableStateOf<Bitmap?>(null) }
  LaunchedEffect(project.coverUri) {
    coverBmp = if (project.coverUri.isNotBlank()) {
      withContext(Dispatchers.IO) { MediaImportHelper.decodeImageBitmap(project.coverUri, 200) }
    } else null
  }
  val bmp = coverBmp
  if (bmp != null && !bmp.isRecycled) {
    Image(bmp.asImageBitmap(), contentDescription = "Cover", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
  } else if (project.coverDrawableRes != 0) {
    Image(
      painter = painterResource(id = project.coverDrawableRes),
      contentDescription = "Cover",
      contentScale = ContentScale.Crop,
      modifier = Modifier.fillMaxSize()
    )
  } else {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(Color(0xFF102A22)),
      contentAlignment = Alignment.Center
    ) {
      Icon(Icons.Filled.Movie, contentDescription = "Cover", tint = MotionLabAccent.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
    }
  }
}

@Composable
private fun ClipTrackCard(
  clip: VideoClip,
  isSelected: Boolean,
  widthDp: androidx.compose.ui.unit.Dp,
  onClick: () -> Unit
) {
  var thumbBmp by remember { mutableStateOf<Bitmap?>(null) }
  LaunchedEffect(clip.mediaUri, clip.mediaType) {
    thumbBmp = if (clip.mediaUri.isNotBlank()) {
      withContext(Dispatchers.IO) {
        when (clip.mediaType) {
          MediaType.IMAGE -> MediaImportHelper.decodeImageBitmap(clip.mediaUri, 240)
          MediaType.VIDEO -> MediaImportHelper.extractVideoFrame(clip.mediaUri, 0L)
          MediaType.RESOURCE -> null
        }
      }
    } else null
  }

  Box(
    modifier = Modifier
      .width(widthDp)
      .height(50.dp)
      .clip(RoundedCornerShape(10.dp))
      .border(
        width = if (isSelected) 2.dp else 1.dp,
        color = if (isSelected) MotionLabAccent else MotionLabBorder,
        shape = RoundedCornerShape(10.dp)
      )
      .clickable { onClick() }
  ) {
    val bmp = thumbBmp
    if (bmp != null && !bmp.isRecycled) {
      Image(bmp.asImageBitmap(), contentDescription = clip.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    } else if (clip.thumbnailRes != 0) {
      Image(
        painter = painterResource(id = clip.thumbnailRes),
        contentDescription = clip.name,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize()
      )
    } else {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .background(Color(0xFF123026))
      )
    }
    Box(
      modifier = Modifier
        .fillMaxSize()
        .background(Color.Black.copy(alpha = 0.32f))
        .padding(4.dp)
    ) {
      Text(
        text = clip.name,
        color = Color.White,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.align(Alignment.TopStart)
      )
      Text(
        text = "${String.format("%.1f", clip.effectiveDurationMs / 1000.0)}s • ${clip.speed}x",
        color = MotionLabAccent,
        fontSize = 9.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.align(Alignment.BottomStart)
      )
    }
  }
}

@Composable
private fun TrackPlaceholderPill(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  label: String,
  bg: Color
) {
  Row(
    modifier = Modifier
      .height(26.dp)
      .clip(RoundedCornerShape(8.dp))
      .background(bg)
      .padding(horizontal = 10.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Icon(icon, contentDescription = null, tint = MotionLabTextSecondary, modifier = Modifier.size(13.dp))
    Spacer(modifier = Modifier.width(6.dp))
    Text(label, color = MotionLabTextSecondary, fontSize = 10.sp)
  }
}
