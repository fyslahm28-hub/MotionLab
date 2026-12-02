package com.example.motionlab.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.motionlab.model.*
import com.example.motionlab.service.MediaImportHelper
import com.example.motionlab.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sin

@Composable
fun VideoPreviewBox(
  project: MotionLabProject,
  playheadMs: Long,
  isPlaying: Boolean,
  isFullscreen: Boolean,
  onTogglePlay: () -> Unit,
  onToggleFullscreen: () -> Unit,
  onResolutionClick: () -> Unit,
  modifier: Modifier = Modifier
) {
  // Determine active clip and local progress
  val activeInfo = remember(project.videoClips, playheadMs) {
    var cursor = 0L
    var found: Triple<VideoClip, Long, Float>? = null
    for (c in project.videoClips) {
      val end = cursor + c.effectiveDurationMs
      if (playheadMs in cursor until end) {
        val localMs = (playheadMs - cursor).coerceAtLeast(0L)
        val prog = (localMs.toFloat() / c.effectiveDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        found = Triple(c, localMs, prog)
        break
      }
      cursor = end
    }
    found ?: project.videoClips.lastOrNull()?.let { Triple(it, 0L, 0f) }
  }

  val activeClip = activeInfo?.first
  val clipLocalMs = activeInfo?.second ?: 0L
  val clipProgress = activeInfo?.third ?: 0f

  // Load real imported photo or sampled video frame asynchronously
  val frameBucketMs = if (activeClip?.mediaType == MediaType.VIDEO) {
    ((activeClip.trimStartMs + (clipLocalMs * activeClip.speed).toLong()) / 250L) * 250L
  } else 0L

  var loadedBitmap by remember { mutableStateOf<Bitmap?>(null) }
  LaunchedEffect(activeClip?.mediaUri, activeClip?.mediaType, frameBucketMs) {
    loadedBitmap = if (activeClip != null && activeClip.mediaUri.isNotBlank()) {
      withContext(Dispatchers.IO) {
        when (activeClip.mediaType) {
          MediaType.IMAGE -> MediaImportHelper.decodeImageBitmap(activeClip.mediaUri, 1080)
          MediaType.VIDEO -> MediaImportHelper.extractVideoFrame(activeClip.mediaUri, frameBucketMs * 1000L)
          MediaType.RESOURCE -> null
        }
      }
    } else null
  }

  var overlayBitmap by remember { mutableStateOf<Bitmap?>(null) }
  LaunchedEffect(project.overlayUri) {
    overlayBitmap = if (project.overlayUri.isNotBlank()) {
      withContext(Dispatchers.IO) { MediaImportHelper.decodeImageBitmap(project.overlayUri, 640) }
    } else null
  }

  val colorFilter = remember(
    activeClip?.filter,
    activeClip?.brightness,
    activeClip?.contrast,
    activeClip?.saturation
  ) {
    activeClip?.let { buildComposeColorFilter(it) }
  }

  // Compute live animation + transition scale/offset/alpha
  val (animScale, animTx, animAlpha) = remember(activeClip, clipProgress) {
    if (activeClip == null) Triple(1f, 0f, 1f)
    else {
      var s = activeClip.scale
      var tx = 0f
      var alpha = 1f
      when (activeClip.animation) {
        ClipAnimationStyle.KEN_BURNS_IN -> s *= (1f + 0.14f * clipProgress)
        ClipAnimationStyle.KEN_BURNS_OUT -> s *= (1.14f - 0.14f * clipProgress)
        ClipAnimationStyle.PAN_LEFT -> { s *= 1.12f; tx = -28f * clipProgress }
        ClipAnimationStyle.PAN_RIGHT -> { s *= 1.12f; tx = 28f * clipProgress }
        ClipAnimationStyle.FADE_IN_OUT -> {
          alpha = when {
            clipProgress < 0.15f -> clipProgress / 0.15f
            clipProgress > 0.85f -> (1f - clipProgress) / 0.15f
            else -> 1f
          }.coerceIn(0f, 1f)
        }
        ClipAnimationStyle.NONE -> {}
      }
      if (activeClip.transition != TransitionType.NONE && clipProgress < 0.18f) {
        val t = (clipProgress / 0.18f).coerceIn(0f, 1f)
        when (activeClip.transition) {
          TransitionType.CROSSFADE, TransitionType.DISSOLVE -> alpha *= t
          TransitionType.ZOOM_IN -> s *= (1.22f - 0.22f * t)
          TransitionType.WHIP_PAN -> tx += (1f - t) * 70f
          else -> {}
        }
      }
      Triple(s, tx, alpha)
    }
  }

  val maskShape = when (project.activeMask) {
    MaskShape.CIRCLE -> CircleShape
    MaskShape.ROUNDED_CARD -> RoundedCornerShape(28.dp)
    else -> RoundedCornerShape(14.dp)
  }

  val activeTextOverlays = remember(project.textOverlays, playheadMs) {
    project.textOverlays.filter { playheadMs in it.startMs..it.endMs }
  }
  val activeStickers = remember(project.stickers, playheadMs) {
    project.stickers.filter { playheadMs in it.startMs..it.endMs }
  }
  val activeSubtitle = remember(project.subtitles, playheadMs) {
    project.subtitles.firstOrNull { playheadMs in it.startMs..it.endMs }
  }

  Box(
    modifier = modifier
      .fillMaxWidth()
      .then(
        if (isFullscreen) Modifier.fillMaxHeight()
        else Modifier.aspectRatio(project.aspectRatio.ratio.coerceIn(0.65f, 1.85f))
      )
      .clip(RoundedCornerShape(16.dp))
      .background(Color(0xFF060C0A))
      .border(1.dp, MotionLabBorder, RoundedCornerShape(16.dp))
      .clickable { onTogglePlay() }
      .testTag("video_preview_box"),
    contentAlignment = Alignment.Center
  ) {
    // Clipped visual frame layer
    Box(
      modifier = Modifier
        .fillMaxSize()
        .padding(
          vertical = if (project.activeMask == MaskShape.CINEMA_21_9) 24.dp else 0.dp,
          horizontal = if (project.activeMask == MaskShape.SPLIT_VERTICAL) 36.dp else 0.dp
        )
        .clip(maskShape)
    ) {
      val bmp = loadedBitmap
      if (bmp != null && !bmp.isRecycled) {
        Image(
          bitmap = bmp.asImageBitmap(),
          contentDescription = activeClip?.name ?: "Video Frame",
          contentScale = ContentScale.Crop,
          colorFilter = colorFilter,
          modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
              scaleX = animScale
              scaleY = animScale
              translationX = animTx
              rotationZ = activeClip?.rotationDeg ?: 0f
              alpha = animAlpha
            }
        )
      } else if (activeClip != null && activeClip.thumbnailRes != 0) {
        Image(
          painter = painterResource(id = activeClip.thumbnailRes),
          contentDescription = activeClip.name,
          contentScale = ContentScale.Crop,
          colorFilter = colorFilter,
          modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
              scaleX = animScale
              scaleY = animScale
              translationX = animTx
              rotationZ = activeClip.rotationDeg
              alpha = animAlpha
            }
        )
      } else if (activeClip != null) {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(
              Brush.linearGradient(
                listOf(Color(0xFF0E2920), Color(0xFF0A1B16), Color(0xFF133329))
              )
            )
            .graphicsLayer {
              scaleX = animScale
              scaleY = animScale
              translationX = animTx
              rotationZ = activeClip.rotationDeg
              alpha = animAlpha
            },
          contentAlignment = Alignment.Center
        ) {
          Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(16.dp)) {
            Text(
              text = activeClip.name,
              color = MotionLabAccent.copy(alpha = 0.85f),
              fontSize = 13.sp,
              fontWeight = FontWeight.SemiBold,
              textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = "Import video or photo to attach footage",
              color = MotionLabTextMuted,
              fontSize = 11.sp,
              textAlign = TextAlign.Center
            )
          }
        }
      } else {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          Text("Empty Timeline — Tap + to Import Media", color = MotionLabTextMuted, fontSize = 13.sp)
        }
      }

      // PIP / Overlay layer
      val ovBmp = overlayBitmap
      if (ovBmp != null && !ovBmp.isRecycled) {
        Image(
          bitmap = ovBmp.asImageBitmap(),
          contentDescription = "Overlay Layer",
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(12.dp)
            .size(88.dp)
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, MotionLabAccent.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
            .graphicsLayer { alpha = project.overlayOpacity }
        )
      }

      // Video Effect Canvas overlay
      if (project.activeEffect != VideoEffect.NONE) {
        Canvas(modifier = Modifier.fillMaxSize()) {
          when (project.activeEffect) {
            VideoEffect.VIGNETTE -> {
              drawRect(
                brush = Brush.radialGradient(
                  colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f)),
                  radius = size.maxDimension * 0.65f
                )
              )
            }
            VideoEffect.SCANLINES -> {
              var y = 0f
              while (y < size.height) {
                drawLine(Color.Black.copy(alpha = 0.25f), Offset(0f, y), Offset(size.width, y), strokeWidth = 2f)
                y += 8f
              }
            }
            VideoEffect.GLITCH_RGB -> {
              val shift = (sin(playheadMs / 70.0) * 14f).toFloat()
              drawRect(
                color = MotionLabAccent.copy(alpha = 0.24f),
                topLeft = Offset(0f, size.height * 0.36f + shift),
                size = androidx.compose.ui.geometry.Size(size.width, 10f)
              )
            }
            VideoEffect.BLOOM_GLOW -> {
              drawRect(color = Color(0xFFFFF4DC).copy(alpha = 0.14f))
            }
            VideoEffect.FILM_GRAIN -> {
              for (i in 0..35) {
                val gx = ((playheadMs * 19 + i * 73) % size.width.toInt().coerceAtLeast(1)).toFloat()
                val gy = ((playheadMs * 11 + i * 41) % size.height.toInt().coerceAtLeast(1)).toFloat()
                drawCircle(Color.White.copy(alpha = 0.18f), radius = 1.5f, center = Offset(gx, gy))
              }
            }
            VideoEffect.NONE -> {}
          }
        }
      }
    }

    // Active Stickers
    activeStickers.forEach { st ->
      Text(
        text = st.emoji,
        fontSize = (28 * st.scale).sp,
        modifier = Modifier
          .align(Alignment.TopCenter)
          .padding(top = (st.posY * 100).dp)
      )
    }

    // Active Text Overlays
    activeTextOverlays.forEach { ov ->
      val display = if (ov.animation == TextAnimationStyle.TYPEWRITER) {
        val p = ((playheadMs - ov.startMs).toFloat() / (ov.endMs - ov.startMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
        ov.text.take((ov.text.length * p).toInt().coerceAtLeast(1))
      } else ov.text

      val parsedColor = remember(ov.colorHex) {
        try { Color(android.graphics.Color.parseColor(ov.colorHex)) } catch (_: Exception) { Color.White }
      }

      val align = when {
        ov.alignmentY < 0.4f -> Alignment.TopCenter
        ov.alignmentY > 0.65f -> Alignment.BottomCenter
        else -> Alignment.Center
      }

      Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color.Black.copy(alpha = 0.48f),
        modifier = Modifier
          .align(align)
          .padding(horizontal = 16.dp, vertical = if (align == Alignment.BottomCenter) 48.dp else 28.dp)
      ) {
        Text(
          text = display,
          color = parsedColor,
          fontSize = ov.fontSizeSp.coerceIn(14, 30).sp,
          fontWeight = if (ov.isBold) FontWeight.ExtraBold else FontWeight.Medium,
          textAlign = TextAlign.Center,
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
        )
      }
    }

    // Active SRT Subtitle Bar
    if (activeSubtitle != null && activeSubtitle.text.isNotBlank()) {
      Surface(
        shape = RoundedCornerShape(8.dp),
        color = Color.Black.copy(alpha = 0.78f),
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .padding(horizontal = 14.dp, vertical = 34.dp)
      ) {
        Text(
          text = activeSubtitle.text,
          color = Color.White,
          fontSize = 13.sp,
          fontWeight = FontWeight.SemiBold,
          textAlign = TextAlign.Center,
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
      }
    }

    // Center Play/Pause overlay when paused
    if (!isPlaying) {
      Box(
        modifier = Modifier
          .size(54.dp)
          .clip(CircleShape)
          .background(Color.Black.copy(alpha = 0.58f))
          .border(1.5.dp, MotionLabAccent.copy(alpha = 0.7f), CircleShape),
        contentAlignment = Alignment.Center
      ) {
        Icon(
          imageVector = Icons.Filled.PlayArrow,
          contentDescription = "Play Video",
          tint = Color.White,
          modifier = Modifier.size(32.dp)
        )
      }
    }

    // Top-right Resolution Pill
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = Color.Black.copy(alpha = 0.68f),
      modifier = Modifier
        .align(Alignment.TopEnd)
        .padding(10.dp)
        .clickable { onResolutionClick() }
        .testTag("resolution_pill")
    ) {
      Text(
        text = "${project.resolution.label} • ${project.fps}FPS",
        color = MotionLabTextMain,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
      )
    }

    // Bottom-left Timecode Badge
    Surface(
      shape = RoundedCornerShape(8.dp),
      color = Color.Black.copy(alpha = 0.68f),
      modifier = Modifier
        .align(Alignment.BottomStart)
        .padding(10.dp)
    ) {
      Text(
        text = "${formatTimecode(playheadMs)} / ${formatTimecode(project.durationMs)}",
        color = MotionLabTextMain,
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
      )
    }

    // Bottom-right Fullscreen Button
    IconButton(
      onClick = onToggleFullscreen,
      modifier = Modifier
        .align(Alignment.BottomEnd)
        .padding(4.dp)
        .size(48.dp)
        .testTag("fullscreen_toggle_button")
    ) {
      Icon(
        imageVector = if (isFullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
        contentDescription = "Toggle Fullscreen",
        tint = Color.White
      )
    }
  }
}

private fun buildComposeColorFilter(clip: VideoClip): ColorFilter {
  val cm = ColorMatrix()
  cm.setToSaturation(clip.saturation.coerceIn(0f, 2f))

  val filterMat = when (clip.filter) {
    VideoFilter.CINEMATIC -> ColorMatrix(floatArrayOf(
      0.92f, 0f, 0f, 0f, -6f,
      0f, 1.03f, 0f, 0f, 4f,
      0f, 0f, 1.12f, 0f, 10f,
      0f, 0f, 0f, 1f, 0f
    ))
    VideoFilter.WARM_GOLD -> ColorMatrix(floatArrayOf(
      1.14f, 0f, 0f, 0f, 12f,
      0f, 1.04f, 0f, 0f, 4f,
      0f, 0f, 0.86f, 0f, -8f,
      0f, 0f, 0f, 1f, 0f
    ))
    VideoFilter.CYBERPUNK -> ColorMatrix(floatArrayOf(
      1.12f, 0f, 0.1f, 0f, 8f,
      0f, 0.96f, 0.12f, 0f, 0f,
      0.08f, 0.12f, 1.25f, 0f, 14f,
      0f, 0f, 0f, 1f, 0f
    ))
    VideoFilter.MONO_NOIR -> ColorMatrix().apply { setToSaturation(0f) }
    VideoFilter.VIVID_HDR -> ColorMatrix(floatArrayOf(
      1.18f, 0f, 0f, 0f, -8f,
      0f, 1.18f, 0f, 0f, -8f,
      0f, 0f, 1.18f, 0f, -8f,
      0f, 0f, 0f, 1f, 0f
    ))
    VideoFilter.ORIGINAL -> ColorMatrix()
  }
  cm.timesAssign(filterMat)

  val c = clip.contrast.coerceIn(0.4f, 1.8f)
  val b = (clip.brightness - 1.0f) * 100f
  val t = (-0.5f * c + 0.5f) * 255f + b
  cm.timesAssign(ColorMatrix(floatArrayOf(
    c, 0f, 0f, 0f, t,
    0f, c, 0f, 0f, t,
    0f, 0f, c, 0f, t,
    0f, 0f, 0f, 1f, 0f
  )))
  return ColorFilter.colorMatrix(cm)
}

fun formatTimecode(ms: Long): String {
  val totalSec = (ms / 1000L).coerceAtLeast(0L)
  val min = totalSec / 60
  val sec = totalSec % 60
  return String.format("%02d:%02d", min, sec)
}
