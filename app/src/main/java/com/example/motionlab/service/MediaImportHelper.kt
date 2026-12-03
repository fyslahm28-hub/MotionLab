package com.example.motionlab.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.example.motionlab.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

data class ImportedMediaFile(
  val file: File,
  val displayName: String,
  val mimeType: String,
  val format: String,
  val durationMs: Long,
  val sizeBytes: Long,
  val isVideo: Boolean,
  val isAudio: Boolean,
  val waveformPoints: List<Float> = emptyList()
)

/**
 * Zero-permission Android Photo Picker & SAF media helper.
 * Persists selected content URIs into app-private storage, probes real metadata via
 * MediaMetadataRetriever, samples audio waveforms, imports/exports .SRT files,
 * and serializes/deserializes editable .motionlab.json project packages.
 */
object MediaImportHelper {

  suspend fun persistMediaFromUri(
    context: Context,
    uri: Uri,
    subDir: String = "media"
  ): Result<ImportedMediaFile> = withContext(Dispatchers.IO) {
    try {
      val cr = context.contentResolver
      val mimeType = cr.getType(uri) ?: "application/octet-stream"
      val displayName = queryDisplayName(context, uri)
        ?: "import_${System.currentTimeMillis()}.${guessExtension(mimeType)}"
      val safeFileName = "${System.currentTimeMillis()}_${displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")}"

      val dir = File(context.filesDir, subDir).apply { mkdirs() }
      val outFile = File(dir, safeFileName)
      cr.openInputStream(uri)?.use { input ->
        FileOutputStream(outFile).use { output ->
          input.copyTo(output, bufferSize = 16 * 1024)
        }
      } ?: return@withContext Result.failure(IllegalStateException("Unable to open selected file stream."))

      if (!outFile.exists() || outFile.length() == 0L) {
        return@withContext Result.failure(IllegalStateException("Imported file is empty."))
      }

      val isVideo = mimeType.startsWith("video/")
      val isAudio = mimeType.startsWith("audio/")
      val durationMs = if (isVideo || isAudio) {
        probeDurationMs(outFile.absolutePath).coerceAtLeast(1000L)
      } else {
        5000L // default still photo clip duration
      }

      val waveform = if (isAudio) extractWaveformPoints(outFile) else emptyList()
      val ext = displayName.substringAfterLast('.', guessExtension(mimeType)).uppercase().take(12)

      Result.success(
        ImportedMediaFile(
          file = outFile,
          displayName = displayName,
          mimeType = mimeType,
          format = ext,
          durationMs = durationMs,
          sizeBytes = outFile.length(),
          isVideo = isVideo,
          isAudio = isAudio,
          waveformPoints = waveform
        )
      )
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  fun probeDurationMs(filePath: String): Long {
    val retriever = MediaMetadataRetriever()
    return try {
      retriever.setDataSource(filePath)
      retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 5000L
    } catch (_: Exception) {
      5000L
    } finally {
      try {
        retriever.release()
      } catch (_: Exception) {
      }
    }
  }

  fun extractVideoFrame(filePath: String, timeUs: Long): Bitmap? {
    val file = File(filePath)
    if (!file.exists()) return null
    val retriever = MediaMetadataRetriever()
    return try {
      retriever.setDataSource(filePath)
      retriever.getFrameAtTime(timeUs.coerceAtLeast(0L), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    } catch (_: Exception) {
      null
    } finally {
      try {
        retriever.release()
      } catch (_: Exception) {
      }
    }
  }

  fun decodeImageBitmap(filePath: String, maxDim: Int = 1280): Bitmap? {
    val file = File(filePath)
    if (!file.exists()) return null
    return try {
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      BitmapFactory.decodeFile(filePath, bounds)
      var sample = 1
      val largest = maxOf(bounds.outWidth, bounds.outHeight)
      while (largest / sample > maxDim) sample *= 2
      val opts = BitmapFactory.Options().apply { inSampleSize = sample }
      BitmapFactory.decodeFile(filePath, opts)
    } catch (_: Exception) {
      null
    }
  }

  /**
   * Extracts real RMS/peak waveform points from a WAV/PCM file, or byte-energy fallback
   * for compressed formats (MP3/M4A/AAC/OGG) without spawning fake RNG patterns.
   */
  fun extractWaveformPoints(file: File, barCount: Int = 48): List<Float> {
    if (!file.exists() || file.length() < 64L) return List(barCount) { 0.2f }
    return try {
      val bytes = file.readBytes()
      val isWav = bytes.size > 44 &&
        bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
        bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte()

      if (isWav) {
        val pcmStart = 44
        val sampleCount = (bytes.size - pcmStart) / 2
        if (sampleCount <= 0) return List(barCount) { 0.25f }
        val chunkSamples = (sampleCount / barCount).coerceAtLeast(1)
        val bb = ByteBuffer.wrap(bytes, pcmStart, sampleCount * 2).order(ByteOrder.LITTLE_ENDIAN)
        val peaks = FloatArray(barCount)
        var maxPeak = 0.001f
        for (b in 0 until barCount) {
          var sumSq = 0.0
          var count = 0
          val startIdx = b * chunkSamples
          val endIdx = ((b + 1) * chunkSamples).coerceAtMost(sampleCount)
          var i = startIdx
          val step = ((endIdx - startIdx) / 128).coerceAtLeast(1)
          while (i < endIdx) {
            val s = bb.getShort(i * 2).toDouble() / 32768.0
            sumSq += s * s
            count++
            i += step
          }
          val rms = if (count > 0) sqrt(sumSq / count).toFloat() else 0.05f
          peaks[b] = rms
          if (rms > maxPeak) maxPeak = rms
        }
        peaks.map { (it / maxPeak).coerceIn(0.12f, 1.0f) }
      } else {
        val chunkSize = (bytes.size / barCount).coerceAtLeast(1)
        val energies = FloatArray(barCount)
        var maxE = 1f
        for (b in 0 until barCount) {
          val start = b * chunkSize
          val end = ((b + 1) * chunkSize).coerceAtMost(bytes.size)
          var acc = 0L
          var cnt = 0
          val step = ((end - start) / 256).coerceAtLeast(1)
          var i = start
          while (i < end) {
            acc += abs(bytes[i].toInt())
            cnt++
            i += step
          }
          val avg = if (cnt > 0) acc.toFloat() / cnt else 16f
          energies[b] = avg
          if (avg > maxE) maxE = avg
        }
        energies.map { (it / maxE).coerceIn(0.15f, 1.0f) }
      }
    } catch (_: Exception) {
      List(barCount) { 0.25f }
    }
  }

  suspend fun readTextFromUri(context: Context, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
    try {
      val content = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
        it.readText()
      } ?: return@withContext Result.failure(IllegalStateException("Could not read selected file."))
      Result.success(content)
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  suspend fun writeTextToUri(context: Context, uri: Uri, text: String): Result<Int> = withContext(Dispatchers.IO) {
    try {
      val bytes = text.toByteArray(Charsets.UTF_8)
      context.contentResolver.openOutputStream(uri)?.use { out ->
        out.write(bytes)
        out.flush()
      } ?: return@withContext Result.failure(IllegalStateException("Could not open destination for writing."))
      Result.success(bytes.size)
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  /**
   * Serializes a MotionLabProject into a portable editable .motionlab.json package.
   */
  fun exportProjectToPackageJson(project: MotionLabProject): String {
    val root = JSONObject().apply {
      put("schemaVersion", 2)
      put("format", "MOTIONLAB_PROJECT_PACKAGE")
      put("id", project.id)
      put("title", project.title)
      put("description", project.description)
      put("aspectRatio", project.aspectRatio.name)
      put("resolution", project.resolution.name)
      put("fps", project.fps)
      put("durationMs", project.durationMs)
      put("activeEffect", project.activeEffect.name)
      put("activeMask", project.activeMask.name)
      put("coverResName", project.coverResName)

      put("clips", JSONArray().apply {
        project.videoClips.forEach { c ->
          put(JSONObject().apply {
            put("id", c.id)
            put("name", c.name)
            put("thumbResName", DrawableNameMapper.toName(c.thumbnailRes))
            put("mediaUri", c.mediaUri)
            put("mediaType", c.mediaType.name)
            put("durationMs", c.durationMs)
            put("trimStartMs", c.trimStartMs)
            put("trimEndMs", c.trimEndMs)
            put("volume", c.volume.toDouble())
            put("speed", c.speed.toDouble())
            put("filter", c.filter.name)
            put("brightness", c.brightness.toDouble())
            put("contrast", c.contrast.toDouble())
            put("saturation", c.saturation.toDouble())
            put("muted", c.isMuted)
            put("transition", c.transition.name)
            put("animation", c.animation.name)
            put("cropAspect", c.cropAspect)
            put("scale", c.scale.toDouble())
            put("rotationDeg", c.rotationDeg.toDouble())
            put("posX", c.posX.toDouble())
            put("posY", c.posY.toDouble())
            put("opacity", c.opacity.toDouble())
            put("highlights", c.highlights.toDouble())
            put("shadows", c.shadows.toDouble())
            put("temperature", c.temperature.toDouble())
            put("tint", c.tint.toDouble())
            put("lutPreset", c.lutPreset.name)
            put("blurRadius", c.blurRadius.toDouble())
            put("vignetteIntensity", c.vignetteIntensity.toDouble())
            put("grainIntensity", c.grainIntensity.toDouble())
            put("bloomIntensity", c.bloomIntensity.toDouble())
            put("motionBlur", c.motionBlur.toDouble())
            put("chromaKeyEnabled", c.chromaKeyEnabled)
            put("chromaKeyColorHex", c.chromaKeyColorHex)
            put("blendMode", c.blendMode.name)
            put("easingCurve", c.easingCurve.name)
            put("backgroundStyleHex", c.backgroundStyleHex)
            put("isManualOverride", c.isManualOverride)
          })
        }
      })

      put("audioTracks", JSONArray().apply {
        project.audioTracks.forEach { a ->
          put(JSONObject().apply {
            put("id", a.id)
            put("name", a.name)
            put("category", a.category)
            put("subCategory", a.subCategory.name)
            put("speakerName", a.speakerName)
            put("durationMs", a.durationMs)
            put("startOffsetMs", a.startOffsetMs)
            put("volume", a.volume.toDouble())
            put("muted", a.isMuted)
            put("audioUri", a.audioUri)
            put("fadeInMs", a.fadeInMs)
            put("fadeOutMs", a.fadeOutMs)
            put("duckingEnabled", a.duckingEnabled)
            put("noiseReduction", a.noiseReduction)
            put("eqPreset", a.eqPreset.name)
            put("syncEventTag", a.syncEventTag)
            put("isManualOverride", a.isManualOverride)
          })
        }
      })

      put("subtitles", JSONArray().apply {
        project.subtitles.forEach { s ->
          put(JSONObject().apply {
            put("id", s.id)
            put("index", s.index)
            put("startMs", s.startMs)
            put("endMs", s.endMs)
            put("text", s.text)
            put("speaker", s.speaker)
          })
        }
      })

      put("textOverlays", JSONArray().apply {
        project.textOverlays.forEach { t ->
          put(JSONObject().apply {
            put("id", t.id)
            put("text", t.text)
            put("startMs", t.startMs)
            put("endMs", t.endMs)
            put("colorHex", t.colorHex)
            put("fontSizeSp", t.fontSizeSp)
            put("animation", t.animation.name)
            put("exitAnimation", t.exitAnimation.name)
            put("granularity", t.granularity.name)
            put("easingCurve", t.easingCurve.name)
            put("layerRole", t.layerRole.name)
            put("bold", t.isBold)
            put("posX", t.posX.toDouble())
            put("alignmentY", t.alignmentY.toDouble())
            put("scale", t.scale.toDouble())
            put("rotationDeg", t.rotationDeg.toDouble())
            put("opacity", t.opacity.toDouble())
            put("isManualOverride", t.isManualOverride)
          })
        }
      })

      put("stickers", JSONArray().apply {
        project.stickers.forEach { st ->
          put(JSONObject().apply {
            put("id", st.id)
            put("label", st.label)
            put("emoji", st.emoji)
            put("startMs", st.startMs)
            put("endMs", st.endMs)
            put("posX", st.posX.toDouble())
            put("posY", st.posY.toDouble())
            put("scale", st.scale.toDouble())
            put("layerCategory", st.layerCategory.name)
            put("colorHex", st.colorHex)
            put("rotationDeg", st.rotationDeg.toDouble())
            put("opacity", st.opacity.toDouble())
            put("entranceAnimation", st.entranceAnimation.name)
            put("exitAnimation", st.exitAnimation.name)
            put("easingCurve", st.easingCurve.name)
            put("motionPath", st.motionPath)
            put("assetUri", st.assetUri)
            put("isManualOverride", st.isManualOverride)
          })
        }
      })
    }
    return root.toString(2)
  }

  /**
   * Parses an exported .motionlab.json package back into an editable MotionLabProject.
   */
  fun importProjectFromPackageJson(jsonStr: String): Result<MotionLabProject> {
    return try {
      val root = JSONObject(jsonStr)
      if (root.optString("format") != "MOTIONLAB_PROJECT_PACKAGE") {
        return Result.failure(IllegalArgumentException("Not a valid MOTIONLAB AI project package (.motionlab.json)."))
      }
      val aspect = enumValues<AspectRatio>().firstOrNull { it.name == root.optString("aspectRatio") }
        ?: AspectRatio.RATIO_16_9
      val res = enumValues<ExportResolution>().firstOrNull { it.name == root.optString("resolution") }
        ?: ExportResolution.RES_1080P
      val effect = enumValues<VideoEffect>().firstOrNull { it.name == root.optString("activeEffect") }
        ?: VideoEffect.NONE
      val mask = enumValues<MaskShape>().firstOrNull { it.name == root.optString("activeMask") }
        ?: MaskShape.NONE
      val coverName = root.optString("coverResName", "")

      val clips = mutableListOf<VideoClip>()
      val clipsArr = root.optJSONArray("clips") ?: JSONArray()
      for (i in 0 until clipsArr.length()) {
        val c = clipsArr.getJSONObject(i)
        clips.add(
          VideoClip(
            id = c.optString("id", "clip_imp_$i"),
            name = c.optString("name", "Clip ${i + 1}"),
            thumbnailRes = DrawableNameMapper.toResId(c.optString("thumbResName")),
            mediaUri = c.optString("mediaUri", ""),
            mediaType = enumValues<MediaType>().firstOrNull { it.name == c.optString("mediaType") }
              ?: MediaType.RESOURCE,
            durationMs = c.optLong("durationMs", 5000L),
            trimStartMs = c.optLong("trimStartMs", 0L),
            trimEndMs = c.optLong("trimEndMs", 0L),
            volume = c.optDouble("volume", 1.0).toFloat(),
            speed = c.optDouble("speed", 1.0).toFloat(),
            filter = enumValues<VideoFilter>().firstOrNull { it.name == c.optString("filter") }
              ?: VideoFilter.ORIGINAL,
            brightness = c.optDouble("brightness", 1.0).toFloat(),
            contrast = c.optDouble("contrast", 1.0).toFloat(),
            saturation = c.optDouble("saturation", 1.0).toFloat(),
            isMuted = c.optBoolean("muted", false),
            transition = enumValues<TransitionType>().firstOrNull { it.name == c.optString("transition") }
              ?: TransitionType.NONE,
            animation = enumValues<ClipAnimationStyle>().firstOrNull { it.name == c.optString("animation") }
              ?: ClipAnimationStyle.NONE,
            cropAspect = c.optString("cropAspect", "FREE"),
            scale = c.optDouble("scale", 1.0).toFloat(),
            rotationDeg = c.optDouble("rotationDeg", 0.0).toFloat(),
            posX = c.optDouble("posX", 0.5).toFloat(),
            posY = c.optDouble("posY", 0.5).toFloat(),
            opacity = c.optDouble("opacity", 1.0).toFloat(),
            highlights = c.optDouble("highlights", 0.0).toFloat(),
            shadows = c.optDouble("shadows", 0.0).toFloat(),
            temperature = c.optDouble("temperature", 0.0).toFloat(),
            tint = c.optDouble("tint", 0.0).toFloat(),
            lutPreset = enumValues<ColorLutPreset>().firstOrNull { it.name == c.optString("lutPreset") }
              ?: ColorLutPreset.NONE,
            blurRadius = c.optDouble("blurRadius", 0.0).toFloat(),
            vignetteIntensity = c.optDouble("vignetteIntensity", 0.15).toFloat(),
            grainIntensity = c.optDouble("grainIntensity", 0.0).toFloat(),
            bloomIntensity = c.optDouble("bloomIntensity", 0.0).toFloat(),
            motionBlur = c.optDouble("motionBlur", 0.0).toFloat(),
            chromaKeyEnabled = c.optBoolean("chromaKeyEnabled", false),
            chromaKeyColorHex = c.optString("chromaKeyColorHex", "#00FF00"),
            blendMode = enumValues<BlendModeType>().firstOrNull { it.name == c.optString("blendMode") }
              ?: BlendModeType.NORMAL,
            easingCurve = enumValues<EasingCurve>().firstOrNull { it.name == c.optString("easingCurve") }
              ?: EasingCurve.EASE_IN_OUT,
            backgroundStyleHex = c.optString("backgroundStyleHex", "#0E2920"),
            isManualOverride = c.optBoolean("isManualOverride", false)
          )
        )
      }

      val audioTracks = mutableListOf<AudioTrackItem>()
      val audArr = root.optJSONArray("audioTracks") ?: JSONArray()
      for (i in 0 until audArr.length()) {
        val a = audArr.getJSONObject(i)
        val cat = a.optString("category", "BGM")
        audioTracks.add(
          AudioTrackItem(
            id = a.optString("id", "aud_imp_$i"),
            name = a.optString("name", "Audio ${i + 1}"),
            category = cat,
            subCategory = enumValues<AudioSubCategory>().firstOrNull { it.name == a.optString("subCategory") }
              ?: if (cat.equals("VOICEOVER", true)) AudioSubCategory.VOICEOVER else AudioSubCategory.BGM,
            speakerName = a.optString("speakerName", "Narrator"),
            durationMs = a.optLong("durationMs", 5000L),
            startOffsetMs = a.optLong("startOffsetMs", 0L),
            volume = a.optDouble("volume", 0.85).toFloat(),
            isMuted = a.optBoolean("muted", false),
            audioUri = a.optString("audioUri", ""),
            fadeInMs = a.optLong("fadeInMs", 200L),
            fadeOutMs = a.optLong("fadeOutMs", 300L),
            duckingEnabled = a.optBoolean("duckingEnabled", cat.equals("BGM", true)),
            noiseReduction = a.optBoolean("noiseReduction", cat.equals("VOICEOVER", true)),
            eqPreset = enumValues<AudioEqPreset>().firstOrNull { it.name == a.optString("eqPreset") }
              ?: AudioEqPreset.FLAT,
            syncEventTag = a.optString("syncEventTag", ""),
            isManualOverride = a.optBoolean("isManualOverride", false)
          )
        )
      }

      val subtitles = mutableListOf<SubtitleItem>()
      val subArr = root.optJSONArray("subtitles") ?: JSONArray()
      for (i in 0 until subArr.length()) {
        val s = subArr.getJSONObject(i)
        subtitles.add(
          SubtitleItem(
            id = s.optString("id", "sub_imp_$i"),
            index = s.optInt("index", i + 1),
            startMs = s.optLong("startMs", 0L),
            endMs = s.optLong("endMs", 2500L),
            text = s.optString("text", ""),
            speaker = s.optString("speaker", "Narrator")
          )
        )
      }

      val overlays = mutableListOf<TextOverlayItem>()
      val ovArr = root.optJSONArray("textOverlays") ?: JSONArray()
      for (i in 0 until ovArr.length()) {
        val t = ovArr.getJSONObject(i)
        overlays.add(
          TextOverlayItem(
            id = t.optString("id", "txt_imp_$i"),
            text = t.optString("text", "Title"),
            startMs = t.optLong("startMs", 0L),
            endMs = t.optLong("endMs", 4000L),
            colorHex = t.optString("colorHex", "#FFFFFF"),
            fontSizeSp = t.optInt("fontSizeSp", 22),
            animation = enumValues<TextAnimationStyle>().firstOrNull { it.name == t.optString("animation") }
              ?: TextAnimationStyle.POP_BOUNCE,
            exitAnimation = enumValues<TextAnimationStyle>().firstOrNull { it.name == t.optString("exitAnimation") }
              ?: TextAnimationStyle.FADE_IN,
            granularity = enumValues<TextGranularity>().firstOrNull { it.name == t.optString("granularity") }
              ?: TextGranularity.FULL_TEXT,
            easingCurve = enumValues<EasingCurve>().firstOrNull { it.name == t.optString("easingCurve") }
              ?: EasingCurve.EASE_OUT,
            layerRole = enumValues<TextLayerRole>().firstOrNull { it.name == t.optString("layerRole") }
              ?: TextLayerRole.TITLE,
            isBold = t.optBoolean("bold", true),
            posX = t.optDouble("posX", 0.5).toFloat(),
            alignmentY = t.optDouble("alignmentY", 0.75).toFloat(),
            scale = t.optDouble("scale", 1.0).toFloat(),
            rotationDeg = t.optDouble("rotationDeg", 0.0).toFloat(),
            opacity = t.optDouble("opacity", 1.0).toFloat(),
            isManualOverride = t.optBoolean("isManualOverride", false)
          )
        )
      }

      val stickers = mutableListOf<StickerItem>()
      val stkArr = root.optJSONArray("stickers") ?: JSONArray()
      for (i in 0 until stkArr.length()) {
        val st = stkArr.getJSONObject(i)
        stickers.add(
          StickerItem(
            id = st.optString("id", "stk_imp_$i"),
            label = st.optString("label", "Sticker"),
            emoji = st.optString("emoji", "✨"),
            startMs = st.optLong("startMs", 0L),
            endMs = st.optLong("endMs", 4000L),
            posX = st.optDouble("posX", 0.5).toFloat(),
            posY = st.optDouble("posY", 0.35).toFloat(),
            scale = st.optDouble("scale", 1.0).toFloat(),
            layerCategory = enumValues<GraphicLayerCategory>().firstOrNull { it.name == st.optString("layerCategory") }
              ?: GraphicLayerCategory.GRAPHIC,
            colorHex = st.optString("colorHex", "#42D9A0"),
            rotationDeg = st.optDouble("rotationDeg", 0.0).toFloat(),
            opacity = st.optDouble("opacity", 1.0).toFloat(),
            entranceAnimation = enumValues<TextAnimationStyle>().firstOrNull { it.name == st.optString("entranceAnimation") }
              ?: TextAnimationStyle.POP_BOUNCE,
            exitAnimation = enumValues<TextAnimationStyle>().firstOrNull { it.name == st.optString("exitAnimation") }
              ?: TextAnimationStyle.FADE_IN,
            easingCurve = enumValues<EasingCurve>().firstOrNull { it.name == st.optString("easingCurve") }
              ?: EasingCurve.SPRING_BOUNCE,
            motionPath = st.optString("motionPath", "NONE"),
            assetUri = st.optString("assetUri", ""),
            isManualOverride = st.optBoolean("isManualOverride", false)
          )
        )
      }

      val totalDuration = clips.sumOf { it.effectiveDurationMs }.coerceAtLeast(root.optLong("durationMs", 5000L))
      Result.success(
        MotionLabProject(
          id = "proj_imp_${System.currentTimeMillis()}",
          title = root.optString("title", "Imported Project"),
          description = root.optString("description", "Imported from .motionlab.json package"),
          aspectRatio = aspect,
          resolution = res,
          fps = root.optInt("fps", 30).let { if (it in listOf(24, 30, 60)) it else 30 },
          durationMs = totalDuration,
          videoClips = clips,
          audioTracks = audioTracks,
          subtitles = subtitles,
          textOverlays = overlays,
          stickers = stickers,
          activeEffect = effect,
          activeMask = mask,
          coverDrawableRes = DrawableNameMapper.toResId(coverName),
          coverResName = coverName
        )
      )
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  private fun queryDisplayName(context: Context, uri: Uri): String? {
    return try {
      context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
      }
    } catch (_: Exception) {
      null
    }
  }

  private fun guessExtension(mimeType: String): String = when {
    mimeType.contains("mp4") -> "mp4"
    mimeType.contains("webm") -> "webm"
    mimeType.contains("png") -> "png"
    mimeType.contains("jpeg") || mimeType.contains("jpg") -> "jpg"
    mimeType.contains("wav") -> "wav"
    mimeType.contains("mpeg") || mimeType.contains("mp3") -> "mp3"
    mimeType.contains("aac") || mimeType.contains("m4a") -> "m4a"
    mimeType.contains("ogg") -> "ogg"
    else -> "bin"
  }
}
