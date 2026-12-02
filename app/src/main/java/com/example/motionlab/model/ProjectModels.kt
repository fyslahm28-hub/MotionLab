package com.example.motionlab.model

import androidx.annotation.DrawableRes

enum class AspectRatio(val label: String, val ratio: Float, val widthDp: Int, val heightDp: Int) {
  RATIO_16_9("16:9", 16f / 9f, 320, 180),
  RATIO_9_16("9:16", 9f / 16f, 180, 320),
  RATIO_1_1("1:1", 1f, 240, 240)
}

enum class ExportResolution(val label: String, val width: Int, val height: Int, val bitRateMbps: Int) {
  RES_720P("720P", 1280, 720, 6),
  RES_1080P("1080P", 1920, 1080, 12),
  RES_4K("4K Ultra", 3840, 2160, 28)
}

enum class TextAnimationStyle(val displayName: String) {
  NONE("None"),
  FADE_IN("Fade In"),
  TYPEWRITER("Typewriter"),
  SLIDE_UP("Slide Up"),
  POP_BOUNCE("Pop Bounce"),
  NEON_PULSE("Neon Pulse")
}

enum class ClipAnimationStyle(val displayName: String) {
  NONE("None"),
  KEN_BURNS_IN("Ken Burns Zoom In"),
  KEN_BURNS_OUT("Ken Burns Zoom Out"),
  PAN_LEFT("Cinematic Pan Left"),
  PAN_RIGHT("Cinematic Pan Right"),
  FADE_IN_OUT("Fade In & Out")
}

enum class VideoFilter(val displayName: String) {
  ORIGINAL("Normal"),
  CINEMATIC("Cinematic Teal"),
  WARM_GOLD("Warm Sunset"),
  CYBERPUNK("Cyber Neon"),
  MONO_NOIR("Film Noir"),
  VIVID_HDR("Vivid HDR")
}

enum class VideoEffect(val displayName: String) {
  NONE("None"),
  VIGNETTE("Cinema Vignette"),
  GLITCH_RGB("RGB Glitch"),
  FILM_GRAIN("35mm Film Grain"),
  BLOOM_GLOW("Soft Bloom"),
  SCANLINES("Retro Scanlines")
}

enum class MaskShape(val displayName: String) {
  NONE("Full Frame"),
  CIRCLE("Circle"),
  ROUNDED_CARD("Rounded Frame"),
  CINEMA_21_9("21:9 Letterbox"),
  SPLIT_VERTICAL("Split Screen")
}

enum class TransitionType(val displayName: String) {
  NONE("None"),
  CROSSFADE("Crossfade"),
  DISSOLVE("Dissolve"),
  ZOOM_IN("Zoom In"),
  WHIP_PAN("Whip Pan"),
  LIGHT_LEAK("Light Leak")
}

enum class MediaType {
  RESOURCE, IMAGE, VIDEO
}

data class VideoClip(
  val id: String,
  val name: String,
  @DrawableRes val thumbnailRes: Int = 0,
  val mediaUri: String = "",
  val mediaType: MediaType = MediaType.RESOURCE,
  val durationMs: Long = 5000L,
  val startOffsetMs: Long = 0L,
  val trimStartMs: Long = 0L,
  val trimEndMs: Long = 0L,
  val volume: Float = 1.0f,
  val speed: Float = 1.0f,
  val filter: VideoFilter = VideoFilter.ORIGINAL,
  val brightness: Float = 1.0f,
  val contrast: Float = 1.0f,
  val saturation: Float = 1.0f,
  val isMuted: Boolean = false,
  val transition: TransitionType = TransitionType.NONE,
  val animation: ClipAnimationStyle = ClipAnimationStyle.NONE,
  val cropAspect: String = "FREE",
  val scale: Float = 1.0f,
  val rotationDeg: Float = 0f
) {
  val effectiveDurationMs: Long
    get() = ((durationMs - trimStartMs - trimEndMs).coerceAtLeast(250L) / speed.coerceIn(0.25f, 4.0f))
      .toLong()
      .coerceAtLeast(200L)
}

data class AudioTrackItem(
  val id: String,
  val name: String,
  val category: String, // BGM, VOICEOVER, SFX
  val durationMs: Long,
  val startOffsetMs: Long = 0L,
  val volume: Float = 0.85f,
  val isMuted: Boolean = false,
  val audioUri: String = "",
  val waveformPoints: List<Float> = emptyList()
)

data class SubtitleItem(
  val id: String,
  val index: Int,
  val startMs: Long,
  val endMs: Long,
  val text: String,
  val speaker: String = "Narrator"
)

data class TextOverlayItem(
  val id: String,
  val text: String,
  val startMs: Long,
  val endMs: Long,
  val colorHex: String = "#FFFFFF",
  val fontSizeSp: Int = 22,
  val animation: TextAnimationStyle = TextAnimationStyle.POP_BOUNCE,
  val isBold: Boolean = true,
  val alignmentY: Float = 0.75f
)

data class StickerItem(
  val id: String,
  val label: String,
  val emoji: String,
  val startMs: Long,
  val endMs: Long,
  val posX: Float = 0.5f,
  val posY: Float = 0.35f,
  val scale: Float = 1.0f
)

data class KeyframeItem(
  val id: String,
  val clipId: String,
  val timeMs: Long,
  val scale: Float = 1.0f,
  val offsetX: Float = 0f,
  val offsetY: Float = 0f,
  val opacity: Float = 1.0f
)

data class StoryboardScene(
  val sceneNumber: Int,
  val title: String,
  val visualDescription: String,
  val voiceoverScript: String,
  val durationSec: Int,
  @DrawableRes val sceneVisualRes: Int = 0,
  val cameraMovement: String = "Slow Cinematic Push In",
  val mood: String = "Inspiring"
)

data class ProjectVersion(
  val versionId: String,
  val versionNumber: Int = 1,
  val timestamp: Long,
  val description: String,
  val clipCount: Int,
  val durationMs: Long,
  val snapshotTitle: String = "",
  val snapshotClips: List<VideoClip> = emptyList(),
  val snapshotAudioTracks: List<AudioTrackItem> = emptyList(),
  val snapshotSubtitles: List<SubtitleItem> = emptyList(),
  val snapshotTextOverlays: List<TextOverlayItem> = emptyList()
)

data class MotionLabProject(
  val id: String,
  val title: String,
  val description: String,
  val aspectRatio: AspectRatio = AspectRatio.RATIO_16_9,
  val resolution: ExportResolution = ExportResolution.RES_1080P,
  val fps: Int = 30,
  val durationMs: Long = 0L,
  val videoClips: List<VideoClip> = emptyList(),
  val audioTracks: List<AudioTrackItem> = emptyList(),
  val subtitles: List<SubtitleItem> = emptyList(),
  val textOverlays: List<TextOverlayItem> = emptyList(),
  val scenes: List<StoryboardScene> = emptyList(),
  val stickers: List<StickerItem> = emptyList(),
  val keyframes: List<KeyframeItem> = emptyList(),
  val activeEffect: VideoEffect = VideoEffect.NONE,
  val activeMask: MaskShape = MaskShape.NONE,
  val overlayUri: String = "",
  val overlayOpacity: Float = 0.45f,
  @DrawableRes val coverDrawableRes: Int = 0,
  val coverResName: String = "",
  val coverUri: String = "",
  val updatedAt: Long = System.currentTimeMillis(),
  val createdAt: Long = System.currentTimeMillis(),
  val isArchived: Boolean = false,
  val versionCount: Int = 1,
  val versionHistory: List<ProjectVersion> = emptyList()
) {
  val hasContent: Boolean
    get() = videoClips.isNotEmpty() || audioTracks.isNotEmpty() || subtitles.isNotEmpty() || textOverlays.isNotEmpty() || scenes.isNotEmpty()

  companion object {
    fun createEmpty(
      id: String = "proj_empty",
      title: String = "Untitled Project",
      description: String = "",
      aspectRatio: AspectRatio = AspectRatio.RATIO_16_9
    ): MotionLabProject = MotionLabProject(
      id = id,
      title = title,
      description = description,
      aspectRatio = aspectRatio,
      resolution = ExportResolution.RES_1080P,
      fps = 30,
      durationMs = 0L,
      coverDrawableRes = 0,
      coverResName = "",
      createdAt = System.currentTimeMillis(),
      updatedAt = System.currentTimeMillis()
    )
  }
}

object DrawableNameMapper {
  fun toName(@DrawableRes resId: Int): String = ""

  @DrawableRes
  fun toResId(name: String?): Int = 0
}
