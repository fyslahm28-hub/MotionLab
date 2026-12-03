package com.example.motionlab.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.motionlab.model.*
import com.example.motionlab.service.MediaImportHelper
import com.example.motionlab.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun VideoPreviewBox(
  project: MotionLabProject,
  playheadMs: Long,
  isPlaying: Boolean,
  isFullscreen: Boolean,
  selectedElementType: CanvasElementType = CanvasElementType.VIDEO_CLIP,
  selectedElementId: String? = null,
  onSelectElement: (CanvasElementType, String?) -> Unit = { _, _ -> },
  onDragElement: (CanvasElementType, String, Float, Float) -> Unit = { _, _, _, _ -> },
  onTogglePlay: () -> Unit,
  onToggleFullscreen: () -> Unit,
  onResolutionClick: () -> Unit,
  modifier: Modifier = Modifier
) {
  var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }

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
    activeClip?.lutPreset,
    activeClip?.brightness,
    activeClip?.contrast,
    activeClip?.saturation,
    activeClip?.highlights,
    activeClip?.shadows,
    activeClip?.temperature,
    activeClip?.tint
  ) {
    activeClip?.let { buildComposeColorFilter(it) }
  }

  // Compute live animation + transition scale/offset/alpha with easing
  val (animScale, animTx, animAlpha) = remember(activeClip, clipProgress) {
    if (activeClip == null) Triple(1f, 0f, 1f)
    else {
      val easedProgress = activeClip.easingCurve.evaluate(clipProgress)
      var s = activeClip.scale
      var tx = (activeClip.posX - 0.5f) * 180f
      var alpha = activeClip.opacity.coerceIn(0.05f, 1f)
      when (activeClip.animation) {
        ClipAnimationStyle.KEN_BURNS_IN -> s *= (1f + 0.14f * easedProgress)
        ClipAnimationStyle.KEN_BURNS_OUT -> s *= (1.14f - 0.14f * easedProgress)
        ClipAnimationStyle.PAN_LEFT -> { s *= 1.12f; tx -= 28f * easedProgress }
        ClipAnimationStyle.PAN_RIGHT -> { s *= 1.12f; tx += 28f * easedProgress }
        ClipAnimationStyle.FADE_IN_OUT -> {
          alpha *= when {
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

  val parsedBgColor = remember(activeClip?.backgroundStyleHex) {
    try {
      Color(android.graphics.Color.parseColor(activeClip?.backgroundStyleHex ?: "#0E2920"))
    } catch (_: Exception) {
      Color(0xFF0E2920)
    }
  }

  Box(
    modifier = modifier
      .fillMaxWidth()
      .then(
        if (isFullscreen) Modifier.fillMaxHeight()
        else Modifier.aspectRatio(project.aspectRatio.ratio.coerceIn(0.65f, 1.85f))
      )
      .onSizeChanged { canvasSize = it }
      .clip(RoundedCornerShape(16.dp))
      .background(Color(0xFF060C0A))
      .border(1.dp, MotionLabBorder, RoundedCornerShape(16.dp))
      .clickable {
        if (activeClip != null) {
          onSelectElement(CanvasElementType.VIDEO_CLIP, activeClip.id)
        }
        onTogglePlay()
      }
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
              translationY = ((activeClip?.posY ?: 0.5f) - 0.5f) * 140f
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
              translationY = (activeClip.posY - 0.5f) * 140f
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
                listOf(parsedBgColor, Color(0xFF0A1B16), parsedBgColor.copy(alpha = 0.75f))
              )
            )
            .graphicsLayer {
              scaleX = animScale
              scaleY = animScale
              translationX = animTx
              translationY = (activeClip.posY - 0.5f) * 140f
              rotationZ = activeClip.rotationDeg
              alpha = animAlpha
            },
          contentAlignment = Alignment.Center
        ) {
          Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(16.dp)) {
            Text(
              text = activeClip.name,
              color = MotionLabAccent.copy(alpha = 0.9f),
              fontSize = 13.sp,
              fontWeight = FontWeight.SemiBold,
              textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = "Scene Background • Tap or drag elements to edit",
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

      // Global & Per-Clip Visual FX Canvas overlay (Vignette, Bloom, Film Grain, Scanlines, Glitch)
      val vigAlpha = maxOf(
        if (project.activeEffect == VideoEffect.VIGNETTE) 0.65f else 0f,
        (activeClip?.vignetteIntensity ?: 0f) * 0.72f
      )
      val bloomAlpha = maxOf(
        if (project.activeEffect == VideoEffect.BLOOM_GLOW) 0.14f else 0f,
        (activeClip?.bloomIntensity ?: 0f) * 0.22f
      )
      val grainAlpha = maxOf(
        if (project.activeEffect == VideoEffect.FILM_GRAIN) 0.18f else 0f,
        (activeClip?.grainIntensity ?: 0f) * 0.26f
      )

      if (project.activeEffect != VideoEffect.NONE || vigAlpha > 0.01f || bloomAlpha > 0.01f || grainAlpha > 0.01f) {
        Canvas(modifier = Modifier.fillMaxSize()) {
          if (vigAlpha > 0.01f) {
            drawRect(
              brush = Brush.radialGradient(
                colors = listOf(Color.Transparent, Color.Black.copy(alpha = vigAlpha)),
                radius = size.maxDimension * 0.65f
              )
            )
          }
          if (bloomAlpha > 0.01f) {
            drawRect(color = Color(0xFFFFF4DC).copy(alpha = bloomAlpha))
          }
          if (grainAlpha > 0.01f) {
            for (i in 0..35) {
              val gx = ((playheadMs * 19 + i * 73) % size.width.toInt().coerceAtLeast(1)).toFloat()
              val gy = ((playheadMs * 11 + i * 41) % size.height.toInt().coerceAtLeast(1)).toFloat()
              drawCircle(Color.White.copy(alpha = grainAlpha), radius = 1.5f, center = Offset(gx, gy))
            }
          }
          when (project.activeEffect) {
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
            else -> {}
          }
        }
      }
    }

    // Active Stickers, Shapes, Characters & Graphic Layers (Directly Selectable & Draggable)
    activeStickers.forEach { st ->
      val isSelected = selectedElementType == CanvasElementType.STICKER_LAYER && selectedElementId == st.id
      val stRawProg = ((playheadMs - st.startMs).toFloat() / (st.endMs - st.startMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
      val stProg = st.easingCurve.evaluate(stRawProg)
      val orbitX = if (st.motionPath == "FLOAT_ORBIT") (sin(playheadMs / 350.0) * 8f).toFloat() else 0f
      val orbitY = if (st.motionPath == "FLOAT_ORBIT") (sin(playheadMs / 260.0) * 6f).toFloat() else 0f
      val pulseScale = if (st.motionPath == "PULSE_BEAT") (1f + 0.08f * sin(playheadMs / 180.0).toFloat()) else 1f

      var dragPosX by remember(st.id, st.posX) { mutableFloatStateOf(st.posX) }
      var dragPosY by remember(st.id, st.posY) { mutableFloatStateOf(st.posY) }

      val offsetX = ((dragPosX - 0.5f) * canvasSize.width + orbitX).roundToInt()
      val offsetY = ((dragPosY - 0.5f) * canvasSize.height + orbitY).roundToInt()

      Box(
        modifier = Modifier
          .offset { IntOffset(offsetX, offsetY) }
          .graphicsLayer {
            scaleX = st.scale * pulseScale * (0.85f + 0.15f * stProg.coerceAtMost(1f))
            scaleY = st.scale * pulseScale * (0.85f + 0.15f * stProg.coerceAtMost(1f))
            rotationZ = st.rotationDeg
            alpha = st.opacity
          }
          .clip(RoundedCornerShape(10.dp))
          .then(
            if (isSelected) Modifier.border(1.5.dp, MotionLabAccent, RoundedCornerShape(10.dp))
            else Modifier
          )
          .clickable { onSelectElement(CanvasElementType.STICKER_LAYER, st.id) }
          .pointerInput(st.id, canvasSize) {
            detectDragGestures(
              onDragStart = { onSelectElement(CanvasElementType.STICKER_LAYER, st.id) },
              onDragEnd = { onDragElement(CanvasElementType.STICKER_LAYER, st.id, dragPosX, dragPosY) }
            ) { change, dragAmount ->
              change.consume()
              val w = canvasSize.width.coerceAtLeast(1).toFloat()
              val h = canvasSize.height.coerceAtLeast(1).toFloat()
              dragPosX = (dragPosX + dragAmount.x / w).coerceIn(0.06f, 0.94f)
              dragPosY = (dragPosY + dragAmount.y / h).coerceIn(0.06f, 0.94f)
            }
          }
          .padding(horizontal = 8.dp, vertical = 4.dp)
      ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(text = st.emoji, fontSize = 26.sp)
          if (st.layerCategory != GraphicLayerCategory.SHAPE && st.label.isNotBlank() && isSelected) {
            Text(
              text = st.label,
              color = MotionLabAccent,
              fontSize = 10.sp,
              fontWeight = FontWeight.Bold
            )
          }
        }
      }
    }

    // Active Text Overlays, Kinetic Typography & Lower Thirds (Directly Selectable & Draggable)
    activeTextOverlays.forEach { ov ->
      val isSelected = selectedElementType == CanvasElementType.TEXT_OVERLAY && selectedElementId == ov.id
      val rawP = ((playheadMs - ov.startMs).toFloat() / (ov.endMs - ov.startMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
      val p = ov.easingCurve.evaluate(rawP)

      val display = when {
        ov.granularity == TextGranularity.WORD_BY_WORD -> {
          val words = ov.text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
          if (words.isEmpty()) ov.text
          else {
            val count = ((words.size * (rawP * 1.4f).coerceIn(0f, 1f)).toInt()).coerceIn(1, words.size)
            words.take(count).joinToString(" ")
          }
        }
        ov.granularity == TextGranularity.CHAR_BY_CHAR || ov.animation == TextAnimationStyle.TYPEWRITER -> {
          ov.text.take((ov.text.length * (rawP * 1.25f).coerceIn(0f, 1f)).toInt().coerceAtLeast(1))
        }
        else -> ov.text
      }

      val parsedColor = remember(ov.colorHex) {
        try { Color(android.graphics.Color.parseColor(ov.colorHex)) } catch (_: Exception) { Color.White }
      }
      val parsedBg = remember(ov.backgroundHex) {
        try { Color(android.graphics.Color.parseColor(ov.backgroundHex)) } catch (_: Exception) { Color.Black.copy(alpha = 0.52f) }
      }

      var dragAlignX by remember(ov.id, ov.posX) { mutableFloatStateOf(ov.posX) }
      var dragAlignY by remember(ov.id, ov.alignmentY) { mutableFloatStateOf(ov.alignmentY) }

      val offsetX = ((dragAlignX - 0.5f) * canvasSize.width).roundToInt()
      val offsetY = ((dragAlignY - 0.5f) * canvasSize.height).roundToInt()

      Surface(
        shape = RoundedCornerShape(10.dp),
        color = parsedBg,
        modifier = Modifier
          .offset { IntOffset(offsetX, offsetY) }
          .graphicsLayer {
            val entranceScale = if (ov.animation == TextAnimationStyle.POP_BOUNCE && rawP < 0.25f) {
              0.75f + 0.25f * p
            } else 1f
            scaleX = ov.scale * entranceScale
            scaleY = ov.scale * entranceScale
            rotationZ = ov.rotationDeg
            alpha = ov.opacity
          }
          .then(
            if (isSelected) Modifier.border(1.5.dp, MotionLabAccent, RoundedCornerShape(10.dp))
            else Modifier
          )
          .clickable { onSelectElement(CanvasElementType.TEXT_OVERLAY, ov.id) }
          .pointerInput(ov.id, canvasSize) {
            detectDragGestures(
              onDragStart = { onSelectElement(CanvasElementType.TEXT_OVERLAY, ov.id) },
              onDragEnd = { onDragElement(CanvasElementType.TEXT_OVERLAY, ov.id, dragAlignX, dragAlignY) }
            ) { change, dragAmount ->
              change.consume()
              val w = canvasSize.width.coerceAtLeast(1).toFloat()
              val h = canvasSize.height.coerceAtLeast(1).toFloat()
              dragAlignX = (dragAlignX + dragAmount.x / w).coerceIn(0.08f, 0.92f)
              dragAlignY = (dragAlignY + dragAmount.y / h).coerceIn(0.08f, 0.92f)
            }
          }
      ) {
        Text(
          text = display,
          color = parsedColor,
          fontSize = ov.fontSizeSp.coerceIn(12, 34).sp,
          fontWeight = if (ov.isBold) FontWeight.ExtraBold else FontWeight.Medium,
          textAlign = TextAlign.Center,
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
        )
      }
    }

    // Active SRT Subtitle Bar
    if (activeSubtitle != null && activeSubtitle.text.isNotBlank()) {
      val subSelected = selectedElementType == CanvasElementType.SUBTITLE && selectedElementId == activeSubtitle.id
      Surface(
        shape = RoundedCornerShape(8.dp),
        color = Color.Black.copy(alpha = 0.78f),
        modifier = Modifier
          .align(Alignment.BottomCenter)
          .padding(horizontal = 14.dp, vertical = 34.dp)
          .then(
            if (subSelected) Modifier.border(1.dp, MotionLabAccent, RoundedCornerShape(8.dp))
            else Modifier
          )
          .clickable { onSelectElement(CanvasElementType.SUBTITLE, activeSubtitle.id) }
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

    // Top-left Selected Element Badge
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = Color.Black.copy(alpha = 0.68f),
      modifier = Modifier
        .align(Alignment.TopStart)
        .padding(10.dp)
    ) {
      Text(
        text = "Selected: ${selectedElementType.displayName}",
        color = MotionLabAccent,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
      )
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

  val lutMat = when (clip.lutPreset) {
    ColorLutPreset.TEAL_ORANGE_CINEMA -> ColorMatrix(floatArrayOf(
      1.08f, 0f, 0f, 0f, 6f,
      0f, 1.02f, 0f, 0f, 2f,
      0f, 0.06f, 1.12f, 0f, 8f,
      0f, 0f, 0f, 1f, 0f
    ))
    ColorLutPreset.KODAK_2383_WARM -> ColorMatrix(floatArrayOf(
      1.10f, 0.02f, 0f, 0f, 8f,
      0f, 1.05f, 0f, 0f, 4f,
      0f, 0f, 0.94f, 0f, -4f,
      0f, 0f, 0f, 1f, 0f
    ))
    ColorLutPreset.MOODY_DESATURATED -> ColorMatrix(floatArrayOf(
      0.90f, 0f, 0f, 0f, -6f,
      0f, 0.95f, 0.04f, 0f, -2f,
      0f, 0.04f, 1.02f, 0f, 4f,
      0f, 0f, 0f, 1f, 0f
    ))
    ColorLutPreset.VINTAGE_16MM -> ColorMatrix(floatArrayOf(
      1.16f, 0.04f, 0f, 0f, 14f,
      0f, 1.06f, 0f, 0f, 6f,
      0f, 0f, 0.84f, 0f, -10f,
      0f, 0f, 0f, 1f, 0f
    ))
    ColorLutPreset.DOCUMENTARY_CLEAN -> ColorMatrix(floatArrayOf(
      1.10f, 0f, 0f, 0f, -4f,
      0f, 1.10f, 0f, 0f, -4f,
      0f, 0f, 1.12f, 0f, -2f,
      0f, 0f, 0f, 1f, 0f
    ))
    ColorLutPreset.CYBER_NEON_NIGHT -> ColorMatrix(floatArrayOf(
      1.12f, 0f, 0.1f, 0f, 8f,
      0f, 0.96f, 0.12f, 0f, 0f,
      0.08f, 0.12f, 1.25f, 0f, 14f,
      0f, 0f, 0f, 1f, 0f
    ))
    ColorLutPreset.NONE -> ColorMatrix()
  }
  cm.timesAssign(lutMat)

  val c = (clip.contrast * (1f + (clip.highlights - clip.shadows) * 0.18f)).coerceIn(0.4f, 1.8f)
  val b = (clip.brightness - 1.0f) * 100f + (clip.highlights + clip.shadows) * 28f
  val t = (-0.5f * c + 0.5f) * 255f + b
  val tempShift = clip.temperature * 22f
  val tintShift = clip.tint * 18f

  cm.timesAssign(ColorMatrix(floatArrayOf(
    c, 0f, 0f, 0f, t + tempShift,
    0f, c, 0f, 0f, t + tintShift,
    0f, 0f, c, 0f, t - tempShift,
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
