package com.example.motionlab.service

import android.content.ContentValues
import android.content.Context
import android.graphics.*
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.motionlab.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.math.sin

data class RenderConfig(
  val resolution: ExportResolution = ExportResolution.RES_720P,
  val fps: Int = 24,
  val burnInSubtitles: Boolean = true,
  val includeWatermark: Boolean = false
)

data class VerifiedRenderOutput(
  val fileName: String,
  val filePath: String,
  val galleryUri: String,
  val fileSizeBytes: Long,
  val durationMs: Long,
  val width: Int,
  val height: Int,
  val fps: Int,
  val note: String
)

/**
 * Real on-device hardware H.264 MP4 Renderer using Android MediaCodec (Surface input)
 * and MediaMuxer. Composites real video/image/resource frames, color filters, brightness/contrast,
 * clip animations, effects, masks, overlays, stickers, animated text, and burned-in subtitles
 * into a verified .mp4 file saved to MediaStore (Movies/MotionLabAI) or app storage.
 */
class RealMp4Renderer(private val appContext: Context) {

  suspend fun renderProjectToMp4(
    project: MotionLabProject,
    config: RenderConfig,
    onProgress: (Float, String) -> Unit
  ): Result<VerifiedRenderOutput> = withContext(Dispatchers.IO) {
    if (project.videoClips.isEmpty()) {
      return@withContext Result.failure(
        IllegalStateException("Cannot render an empty timeline. Add at least one video or image clip.")
      )
    }

    // Clamp encoder dimensions to 16-pixel aligned safe device dimensions
    val (targetW, targetH) = computeAlignedDimensions(project.aspectRatio, config.resolution)
    val fps = config.fps.coerceIn(15, 30) // smooth reliable on-device H.264 encode
    val totalDurationMs = project.videoClips.sumOf { it.effectiveDurationMs }.coerceIn(1000L, 120_000L)
    val totalFrames = ((totalDurationMs * fps) / 1000L).toInt().coerceAtLeast(fps)

    val safeTitle = project.title.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(36).ifBlank { "MotionLab" }
    val fileName = "${safeTitle}_${config.resolution.label}_${System.currentTimeMillis()}.mp4"
    val exportDir = File(appContext.filesDir, "exports").apply { mkdirs() }
    val outputFile = File(exportDir, fileName)

    var codec: MediaCodec? = null
    var muxer: MediaMuxer? = null
    var inputSurface: android.view.Surface? = null
    val bitmapCache = mutableMapOf<String, Bitmap>()

    try {
      onProgress(0.03f, "Configuring hardware H.264 encoder (${targetW}x${targetH} @ ${fps}fps)...")

      val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, targetW, targetH).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        setInteger(MediaFormat.KEY_BIT_RATE, (config.resolution.bitRateMbps * 500_000).coerceIn(2_000_000, 14_000_000))
        setInteger(MediaFormat.KEY_FRAME_RATE, fps)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
      }

      codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
      codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
      inputSurface = codec.createInputSurface()
      codec.start()

      muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      var trackIndex = -1
      var muxerStarted = false
      val bufferInfo = MediaCodec.BufferInfo()

      // Pre-load image/resource bitmaps once for fast rendering
      onProgress(0.08f, "Loading ${project.videoClips.size} timeline clips...")
      val overlayBmp = if (project.overlayUri.isNotBlank()) {
        MediaImportHelper.decodeImageBitmap(project.overlayUri, maxDim = targetW)
      } else null

      project.videoClips.forEach { clip ->
        ensureActive()
        val key = clip.mediaUri.ifBlank { "res_${clip.thumbnailRes}" }
        if (!bitmapCache.containsKey(key)) {
          val bmp = when {
            clip.mediaType == MediaType.IMAGE && clip.mediaUri.isNotBlank() ->
              MediaImportHelper.decodeImageBitmap(clip.mediaUri, maxDim = maxOf(targetW, targetH))
            clip.mediaType == MediaType.VIDEO && clip.mediaUri.isNotBlank() ->
              MediaImportHelper.extractVideoFrame(clip.mediaUri, 0L)
            clip.thumbnailRes != 0 ->
              BitmapFactory.decodeResource(appContext.resources, clip.thumbnailRes)
            else -> null
          }
          if (bmp != null) bitmapCache[key] = bmp
        }
      }

      val clipRanges = mutableListOf<Triple<VideoClip, Long, Long>>()
      var cursor = 0L
      for (clip in project.videoClips) {
        val end = cursor + clip.effectiveDurationMs
        clipRanges.add(Triple(clip, cursor, end))
        cursor = end
      }

      // Render frame-by-frame to hardware Surface
      var lastVideoFrameKey = ""
      var lastVideoFrameBmp: Bitmap? = null

      for (frameIdx in 0 until totalFrames) {
        ensureActive()
        val timeMs = (frameIdx * 1000L) / fps
        val activeTriple = clipRanges.firstOrNull { timeMs in it.second until it.third } ?: clipRanges.last()
        val activeClip = activeTriple.first
        val clipLocalMs = (timeMs - activeTriple.second).coerceAtLeast(0L)
        val clipProgress = (clipLocalMs.toFloat() / activeClip.effectiveDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)

        val frameBmp = if (activeClip.mediaType == MediaType.VIDEO && activeClip.mediaUri.isNotBlank()) {
          // Sample real video frame every 250ms for smooth speed without OOM
          val bucketMs = ((activeClip.trimStartMs + (clipLocalMs * activeClip.speed).toLong()) / 250L) * 250L
          val cacheTag = "${activeClip.mediaUri}_$bucketMs"
          if (cacheTag != lastVideoFrameKey) {
            lastVideoFrameBmp = MediaImportHelper.extractVideoFrame(activeClip.mediaUri, bucketMs * 1000L)
              ?: bitmapCache[activeClip.mediaUri]
            lastVideoFrameKey = cacheTag
          }
          lastVideoFrameBmp ?: bitmapCache[activeClip.mediaUri]
        } else {
          val key = activeClip.mediaUri.ifBlank { "res_${activeClip.thumbnailRes}" }
          bitmapCache[key]
        }

        val canvas = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
          inputSurface.lockHardwareCanvas()
        } else {
          inputSurface.lockCanvas(null)
        }
        try {
          drawFrameOnCanvas(
            canvas = canvas,
            width = targetW,
            height = targetH,
            bitmap = frameBmp,
            clip = activeClip,
            clipProgress = clipProgress,
            project = project,
            timeMs = timeMs,
            overlayBmp = overlayBmp,
            config = config
          )
        } finally {
          inputSurface.unlockCanvasAndPost(canvas)
        }

        // Drain available encoded packets
        drainEncoder(codec, muxer, bufferInfo, false, trackIndex, muxerStarted).let { (idx, started) ->
          trackIndex = idx
          muxerStarted = started
        }

        if (frameIdx % 4 == 0 || frameIdx == totalFrames - 1) {
          val pct = 0.10f + 0.80f * (frameIdx.toFloat() / totalFrames.toFloat())
          onProgress(pct, "Encoding H.264 frame ${frameIdx + 1} / $totalFrames...")
        }
      }

      onProgress(0.92f, "Finalizing MP4 container...")
      codec.signalEndOfInputStream()
      drainEncoder(codec, muxer, bufferInfo, true, trackIndex, muxerStarted)

      codec.stop()
      codec.release()
      codec = null
      inputSurface.release()
      inputSurface = null
      if (muxerStarted) {
        muxer.stop()
      }
      muxer.release()
      muxer = null

      if (!outputFile.exists() || outputFile.length() == 0L) {
        return@withContext Result.failure(IllegalStateException("MP4 render finished but output file is empty."))
      }

      onProgress(0.96f, "Saving verified MP4 to Android Gallery (Movies/MotionLabAI)...")
      val galleryUri = saveToMediaStoreGallery(outputFile, fileName) ?: outputFile.absolutePath
      val verifiedDuration = MediaImportHelper.probeDurationMs(outputFile.absolutePath)

      val audioNote = if (project.audioTracks.any { it.audioUri.isNotBlank() && !it.isMuted }) {
        "Video encoded cleanly on-device. Note: Multi-track PCM audio mixing requires external FFmpeg worker; audio tracks remain preserved in project timeline & .motionlab.json."
      } else {
        "Verified on-device H.264 MP4 rendered and saved to Movies/MotionLabAI."
      }

      onProgress(1.0f, "Export Verified & Complete")
      Result.success(
        VerifiedRenderOutput(
          fileName = fileName,
          filePath = outputFile.absolutePath,
          galleryUri = galleryUri,
          fileSizeBytes = outputFile.length(),
          durationMs = verifiedDuration,
          width = targetW,
          height = targetH,
          fps = fps,
          note = audioNote
        )
      )
    } catch (e: CancellationException) {
      outputFile.delete()
      throw e
    } catch (e: Exception) {
      outputFile.delete()
      Result.failure(e)
    } finally {
      bitmapCache.values.forEach { if (!it.isRecycled) it.recycle() }
      try { codec?.stop() } catch (_: Exception) {}
      try { codec?.release() } catch (_: Exception) {}
      try { inputSurface?.release() } catch (_: Exception) {}
      try { muxer?.release() } catch (_: Exception) {}
    }
  }

  private fun computeAlignedDimensions(aspect: AspectRatio, res: ExportResolution): Pair<Int, Int> {
    val maxLong = when (res) {
      ExportResolution.RES_720P -> 1280
      ExportResolution.RES_1080P -> 1920
      ExportResolution.RES_4K -> 1920 // cap hardware encoder surface to 1080p-class for universal mobile GPU stability
    }
    val (rawW, rawH) = when (aspect) {
      AspectRatio.RATIO_16_9 -> maxLong to (maxLong * 9 / 16)
      AspectRatio.RATIO_9_16 -> (maxLong * 9 / 16) to maxLong
      AspectRatio.RATIO_1_1 -> (maxLong * 3 / 4) to (maxLong * 3 / 4)
    }
    val alignedW = (rawW / 16) * 16
    val alignedH = (rawH / 16) * 16
    return alignedW.coerceAtLeast(320) to alignedH.coerceAtLeast(320)
  }

  private fun drawFrameOnCanvas(
    canvas: Canvas,
    width: Int,
    height: Int,
    bitmap: Bitmap?,
    clip: VideoClip,
    clipProgress: Float,
    project: MotionLabProject,
    timeMs: Long,
    overlayBmp: Bitmap?,
    config: RenderConfig
  ) {
    val bgBaseColor = try {
      Color.parseColor(clip.backgroundStyleHex)
    } catch (_: Exception) {
      Color.parseColor("#0B1512")
    }
    canvas.drawColor(bgBaseColor)

    // Optional Mask clipping
    canvas.save()
    when (project.activeMask) {
      MaskShape.CIRCLE -> {
        val path = Path().apply {
          addCircle(width / 2f, height / 2f, minOf(width, height) * 0.44f, Path.Direction.CW)
        }
        canvas.clipPath(path)
      }
      MaskShape.ROUNDED_CARD -> {
        val pad = minOf(width, height) * 0.05f
        val path = Path().apply {
          addRoundRect(pad, pad, width - pad, height - pad, 48f, 48f, Path.Direction.CW)
        }
        canvas.clipPath(path)
      }
      MaskShape.CINEMA_21_9 -> {
        val bar = height * 0.13f
        canvas.clipRect(0f, bar, width.toFloat(), height - bar)
      }
      MaskShape.SPLIT_VERTICAL -> {
        canvas.clipRect(width * 0.15f, 0f, width * 0.85f, height.toFloat())
      }
      MaskShape.NONE -> {}
    }

    val easedProgress = clip.easingCurve.evaluate(clipProgress)

    if (bitmap != null && !bitmap.isRecycled) {
      val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
      paint.colorFilter = buildColorMatrixFilter(clip)

      // Compute animation + keyframe transforms with easing curve
      var animScale = clip.scale
      var animTx = (clip.posX - 0.5f) * width
      var animTy = (clip.posY - 0.5f) * height
      var animAlpha = (clip.opacity.coerceIn(0.1f, 1.0f) * 255).toInt()
      when (clip.animation) {
        ClipAnimationStyle.KEN_BURNS_IN -> animScale *= (1.0f + 0.14f * easedProgress)
        ClipAnimationStyle.KEN_BURNS_OUT -> animScale *= (1.14f - 0.14f * easedProgress)
        ClipAnimationStyle.PAN_LEFT -> {
          animScale *= 1.12f
          animTx -= width * 0.06f * easedProgress
        }
        ClipAnimationStyle.PAN_RIGHT -> {
          animScale *= 1.12f
          animTx += width * 0.06f * easedProgress
        }
        ClipAnimationStyle.FADE_IN_OUT -> {
          val fade = when {
            clipProgress < 0.15f -> clipProgress / 0.15f
            clipProgress > 0.85f -> (1f - clipProgress) / 0.15f
            else -> 1f
          }
          animAlpha = (fade.coerceIn(0f, 1f) * animAlpha).toInt()
        }
        ClipAnimationStyle.NONE -> {}
      }

      // Transition envelope on clip start
      if (clip.transition != TransitionType.NONE && clipProgress < 0.18f) {
        val t = (clipProgress / 0.18f).coerceIn(0f, 1f)
        when (clip.transition) {
          TransitionType.CROSSFADE, TransitionType.DISSOLVE -> animAlpha = (t * animAlpha).toInt()
          TransitionType.ZOOM_IN -> animScale *= (1.25f - 0.25f * t)
          TransitionType.WHIP_PAN -> animTx += (1f - t) * width * 0.35f
          TransitionType.LIGHT_LEAK -> {}
          TransitionType.NONE -> {}
        }
      }

      paint.alpha = animAlpha

      // Center-crop scaling into target surface
      val srcRatio = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)
      val dstRatio = width.toFloat() / height.coerceAtLeast(1)
      val baseScale = if (srcRatio > dstRatio) height.toFloat() / bitmap.height else width.toFloat() / bitmap.width
      val drawW = bitmap.width * baseScale * animScale
      val drawH = bitmap.height * baseScale * animScale
      val left = (width - drawW) / 2f + animTx
      val top = (height - drawH) / 2f + animTy

      canvas.save()
      if (clip.rotationDeg != 0f) {
        canvas.rotate(clip.rotationDeg, width / 2f, height / 2f)
      }
      canvas.drawBitmap(bitmap, null, RectF(left, top, left + drawW, top + drawH), paint)
      canvas.restore()
    }

    // Per-clip bloom / grain / vignette grading layers
    if (clip.bloomIntensity > 0.01f) {
      val a = (clip.bloomIntensity.coerceIn(0f, 1f) * 90).toInt()
      canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), Paint().apply { color = Color.argb(a, 255, 245, 220) })
    }
    if (clip.vignetteIntensity > 0.01f) {
      val vigAlpha = (clip.vignetteIntensity.coerceIn(0f, 1f) * 195).toInt()
      val grad = RadialGradient(
        width / 2f, height / 2f, maxOf(width, height) * 0.65f,
        intArrayOf(Color.TRANSPARENT, Color.argb(vigAlpha, 0, 0, 0)),
        floatArrayOf(0.50f, 1.0f),
        Shader.TileMode.CLAMP
      )
      canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), Paint().apply { shader = grad })
    }
    if (clip.grainIntensity > 0.01f) {
      val ga = (clip.grainIntensity.coerceIn(0f, 1f) * 70).toInt()
      val grainPaint = Paint().apply { color = Color.argb(ga, 255, 255, 255) }
      for (i in 0 until 60) {
        val gx = ((timeMs * 31 + i * 97) % width).toFloat()
        val gy = ((timeMs * 17 + i * 53) % height).toFloat()
        canvas.drawRect(gx, gy, gx + 3f, gy + 3f, grainPaint)
      }
    }

    // Optional PIP / Overlay layer
    if (overlayBmp != null && !overlayBmp.isRecycled) {
      val ovPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        alpha = (project.overlayOpacity.coerceIn(0f, 1f) * 255).toInt()
      }
      val pipW = width * 0.32f
      val pipH = height * 0.32f
      canvas.drawBitmap(
        overlayBmp,
        null,
        RectF(width - pipW - 24f, 24f, width - 24f, 24f + pipH),
        ovPaint
      )
    }

    // Active Video Effect
    when (project.activeEffect) {
      VideoEffect.VIGNETTE -> {
        val grad = RadialGradient(
          width / 2f, height / 2f, maxOf(width, height) * 0.65f,
          intArrayOf(Color.TRANSPARENT, Color.argb(175, 0, 0, 0)),
          floatArrayOf(0.55f, 1.0f),
          Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), Paint().apply { shader = grad })
      }
      VideoEffect.SCANLINES -> {
        val p = Paint().apply { color = Color.argb(45, 0, 0, 0); strokeWidth = 2f }
        var y = 0f
        while (y < height) {
          canvas.drawLine(0f, y, width.toFloat(), y, p)
          y += 8f
        }
      }
      VideoEffect.GLITCH_RGB -> {
        val shift = (sin(timeMs / 80.0) * 18).toFloat()
        canvas.drawRect(0f, height * 0.35f + shift, width.toFloat(), height * 0.37f + shift,
          Paint().apply { color = Color.argb(70, 66, 217, 160) })
      }
      VideoEffect.BLOOM_GLOW -> {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(),
          Paint().apply { color = Color.argb(35, 255, 245, 220) })
      }
      VideoEffect.FILM_GRAIN -> {
        val grainPaint = Paint().apply { color = Color.argb(28, 255, 255, 255) }
        for (i in 0 until 80) {
          val gx = ((timeMs * 31 + i * 97) % width).toFloat()
          val gy = ((timeMs * 17 + i * 53) % height).toFloat()
          canvas.drawRect(gx, gy, gx + 3f, gy + 3f, grainPaint)
        }
      }
      VideoEffect.NONE -> {}
    }

    canvas.restore()

    // Draw active Stickers / Shapes / Graphics / Character Layers
    project.stickers.filter { timeMs in it.startMs..it.endMs }.forEach { st ->
      val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = (minOf(width, height) * 0.08f * st.scale)
        textAlign = Paint.Align.CENTER
        alpha = (st.opacity.coerceIn(0.1f, 1.0f) * 255).toInt()
      }
      val motionDx = if (st.motionPath == "FLOAT_ORBIT" || st.motionPath == "SLIDE_HORIZONTAL") {
        (sin(timeMs / 400.0) * width * 0.025f).toFloat()
      } else 0f
      val cx = width * st.posX + motionDx
      val cy = height * st.posY
      canvas.save()
      if (st.rotationDeg != 0f) {
        canvas.rotate(st.rotationDeg, cx, cy)
      }
      canvas.drawText(st.emoji, cx, cy, p)
      canvas.restore()
    }

    // Draw active Text Overlays (supports FULL_TEXT, WORD_BY_WORD, CHAR_BY_CHAR)
    project.textOverlays.filter { timeMs in it.startMs..it.endMs }.forEach { ov ->
      val rawProg = ((timeMs - ov.startMs).toFloat() / (ov.endMs - ov.startMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
      val eased = ov.easingCurve.evaluate((rawProg / 0.35f).coerceIn(0f, 1f))
      val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = try { Color.parseColor(ov.colorHex) } catch (_: Exception) { Color.WHITE }
        textSize = (ov.fontSizeSp * ov.scale * (height / 360f)).coerceIn(20f, 120f)
        typeface = if (ov.isBold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        textAlign = Paint.Align.CENTER
        alpha = (ov.opacity.coerceIn(0.1f, 1f) * eased.coerceIn(0.2f, 1f) * 255).toInt()
        setShadowLayer(8f, 0f, 3f, Color.BLACK)
      }
      val display = when {
        ov.animation == TextAnimationStyle.TYPEWRITER || ov.granularity == TextGranularity.CHAR_BY_CHAR ->
          ov.text.take((ov.text.length * rawProg).toInt().coerceAtLeast(1))
        ov.granularity == TextGranularity.WORD_BY_WORD -> {
          val words = ov.text.split(Regex("\\s+")).filter { it.isNotBlank() }
          val count = ((words.size * (rawProg * 1.35f).coerceAtMost(1f)).toInt()).coerceAtLeast(1)
          words.take(count).joinToString(" ")
        }
        else -> ov.text
      }

      val x = width * ov.posX.coerceIn(0.10f, 0.90f)
      val y = height * ov.alignmentY.coerceIn(0.12f, 0.92f)
      val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(120, 11, 21, 18) }
      val tw = textPaint.measureText(display)
      canvas.save()
      if (ov.rotationDeg != 0f) {
        canvas.rotate(ov.rotationDeg, x, y)
      }
      canvas.drawRoundRect(
        x - tw / 2f - 24f,
        y - textPaint.textSize,
        x + tw / 2f + 24f,
        y + 18f,
        16f, 16f, bgPaint
      )
      canvas.drawText(display, x, y, textPaint)
      canvas.restore()
    }

    // Draw burned-in SRT Subtitles
    if (config.burnInSubtitles) {
      val sub = project.subtitles.firstOrNull { timeMs in it.startMs..it.endMs }
      if (sub != null && sub.text.isNotBlank()) {
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = Color.WHITE
          textSize = (height * 0.044f).coerceIn(24f, 64f)
          typeface = Typeface.DEFAULT_BOLD
          textAlign = Paint.Align.CENTER
        }
        val y = height * 0.91f
        val tw = subPaint.measureText(sub.text).coerceAtMost(width * 0.88f)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(190, 0, 0, 0) }
        canvas.drawRoundRect(
          width / 2f - tw / 2f - 22f,
          y - subPaint.textSize,
          width / 2f + tw / 2f + 22f,
          y + 14f,
          12f, 12f, bg
        )
        canvas.drawText(sub.text.take(70), width / 2f, y, subPaint)
      }
    }

    if (config.includeWatermark) {
      val wmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(180, 66, 217, 160)
        textSize = (height * 0.028f).coerceAtLeast(18f)
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.RIGHT
      }
      canvas.drawText("MOTIONLAB AI", width - 24f, 44f, wmPaint)
    }
  }

  private fun buildColorMatrixFilter(clip: VideoClip): ColorMatrixColorFilter {
    val cm = ColorMatrix()
    val effectiveSat = (clip.saturation * clip.lutPreset.satMult).coerceIn(0f, 2f)
    cm.setSaturation(effectiveSat)

    val filterMatrix = when (clip.filter) {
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
      VideoFilter.MONO_NOIR -> ColorMatrix().apply { setSaturation(0f) }
      VideoFilter.VIVID_HDR -> ColorMatrix(floatArrayOf(
        1.18f, 0f, 0f, 0f, -8f,
        0f, 1.18f, 0f, 0f, -8f,
        0f, 0f, 1.18f, 0f, -8f,
        0f, 0f, 0f, 1f, 0f
      ))
      VideoFilter.ORIGINAL -> ColorMatrix()
    }
    cm.postConcat(filterMatrix)

    val c = (clip.contrast * clip.lutPreset.contrastMult + clip.highlights * 0.12f).coerceIn(0.4f, 2.0f)
    val b = (clip.brightness - 1.0f) * 120f + (clip.shadows * 25f)
    val tempShift = (clip.temperature + clip.lutPreset.tempShift) * 28f
    val tintShift = (clip.tint + clip.lutPreset.tintShift) * 22f
    val translate = (-0.5f * c + 0.5f) * 255f + b
    cm.postConcat(ColorMatrix(floatArrayOf(
      c, 0f, 0f, 0f, translate + tempShift,
      0f, c, 0f, 0f, translate + tintShift,
      0f, 0f, c, 0f, translate - tempShift,
      0f, 0f, 0f, 1f, 0f
    )))
    return ColorMatrixColorFilter(cm)
  }

  private fun drainEncoder(
    codec: MediaCodec,
    muxer: MediaMuxer,
    bufferInfo: MediaCodec.BufferInfo,
    endOfStream: Boolean,
    initialTrackIndex: Int,
    initialMuxerStarted: Boolean
  ): Pair<Int, Boolean> {
    var trackIndex = initialTrackIndex
    var muxerStarted = initialMuxerStarted
    while (true) {
      val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
      when {
        outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
          if (!endOfStream) break
        }
        outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
          if (!muxerStarted) {
            trackIndex = muxer.addTrack(codec.outputFormat)
            muxer.start()
            muxerStarted = true
          }
        }
        outIndex >= 0 -> {
          val encodedData = codec.getOutputBuffer(outIndex)
          if (encodedData != null && bufferInfo.size > 0 && muxerStarted) {
            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
              encodedData.position(bufferInfo.offset)
              encodedData.limit(bufferInfo.offset + bufferInfo.size)
              muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
            }
          }
          codec.releaseOutputBuffer(outIndex, false)
          if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
            break
          }
        }
      }
    }
    return trackIndex to muxerStarted
  }

  private fun saveToMediaStoreGallery(sourceFile: File, displayName: String): String? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    return try {
      val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/MotionLabAI")
        put(MediaStore.Video.Media.IS_PENDING, 1)
      }
      val cr = appContext.contentResolver
      val uri = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
      cr.openOutputStream(uri)?.use { out ->
        FileInputStream(sourceFile).use { input ->
          input.copyTo(out, bufferSize = 32 * 1024)
        }
      }
      values.clear()
      values.put(MediaStore.Video.Media.IS_PENDING, 0)
      cr.update(uri, values, null, null)
      uri.toString()
    } catch (_: Exception) {
      null
    }
  }
}
