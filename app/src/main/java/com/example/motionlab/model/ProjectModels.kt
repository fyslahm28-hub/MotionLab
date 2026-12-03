package com.example.motionlab.model

import com.example.R
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

object DrawableNameMapper {
  fun toName(resId: Int): String = when (resId) {
    R.drawable.ic_motionlab_logo -> "ic_motionlab_logo"
    R.drawable.robot_avatar -> "robot_avatar"
    else -> ""
  }

  fun toResId(name: String?): Int = when (name) {
    "ic_motionlab_logo", "hero_editor_banner", "template_thumb_reel", "template_thumb_doc", "template_thumb_tech" -> R.drawable.ic_motionlab_logo
    "robot_avatar", "ai_agent_avatar" -> R.drawable.robot_avatar
    else -> 0
  }
}

enum class AspectRatio(val label: String, val ratio: Float, val widthPx: Int, val heightPx: Int) {
  RATIO_16_9("16:9", 16f / 9f, 1920, 1080),
  RATIO_9_16("9:16", 9f / 16f, 1080, 1920),
  RATIO_1_1("1:1", 1f, 1080, 1080)
}

enum class ExportResolution(val label: String, val shortSidePx: Int, val bitRateMbps: Int) {
  RES_720P("720P", 720, 5),
  RES_1080P("1080P", 1080, 10),
  RES_4K("4K Ultra", 2160, 24)
}

enum class VideoFilter(val displayName: String, val contrastBoost: Float, val saturationBoost: Float) {
  ORIGINAL("Original", 1.0f, 1.0f),
  CINEMATIC("Cinematic Teal", 1.15f, 0.92f),
  WARM_GOLD("Warm Sunset", 1.08f, 1.20f),
  CYBERPUNK("Neon Cyber", 1.25f, 1.35f),
  MONO_NOIR("Mono Noir", 1.30f, 0.0f),
  VIVID_HDR("Vivid Studio", 1.18f, 1.28f)
}

enum class ColorLutPreset(
  val displayName: String,
  val tempShift: Float,
  val tintShift: Float,
  val contrastMult: Float,
  val satMult: Float
) {
  NONE("None (Linear)", 0f, 0f, 1.0f, 1.0f),
  TEAL_ORANGE_CINEMA("Teal & Orange Cinema", -0.15f, 0.08f, 1.16f, 1.12f),
  KODAK_2383_WARM("Kodak 2383 Film Print", 0.22f, 0.05f, 1.14f, 1.08f),
  CYBER_NEON_NIGHT("Cyber Neon Night", -0.25f, 0.28f, 1.22f, 1.30f),
  DOCUMENTARY_CLEAN("Documentary TrueColor", 0.04f, 0.0f, 1.06f, 1.04f),
  MOODY_DESATURATED("Moody Matte Drama", -0.10f, -0.05f, 1.18f, 0.72f),
  VINTAGE_16MM("Vintage 16mm Kodachrome", 0.28f, -0.08f, 1.05f, 0.88f)
}

enum class BlendModeType(val displayName: String) {
  NORMAL("Normal"),
  SCREEN("Screen"),
  MULTIPLY("Multiply"),
  OVERLAY("Overlay"),
  ADDITIVE_GLOW("Additive Glow")
}

enum class EasingCurve(val displayName: String) {
  LINEAR("Linear"),
  EASE_IN("Ease In"),
  EASE_OUT("Ease Out"),
  EASE_IN_OUT("Ease In-Out"),
  SPRING_BOUNCE("Spring Bounce"),
  CUBIC_BEZIER("Cubic Bezier");

  fun evaluate(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return when (this) {
      LINEAR -> x
      EASE_IN -> x * x * x
      EASE_OUT -> 1f - (1f - x).pow(3)
      EASE_IN_OUT -> if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).pow(3) / 2f
      SPRING_BOUNCE -> {
        val c4 = (2.0 * Math.PI) / 3.0
        if (x == 0f || x == 1f) x
        else (2.0.pow(-10.0 * x) * sin((x * 10.0 - 0.75) * c4) + 1.0).toFloat().coerceIn(0f, 1.15f)
      }
      CUBIC_BEZIER -> (3f * x * x - 2f * x * x * x).coerceIn(0f, 1f)
    }
  }
}

enum class TransitionType(val displayName: String, val durationMs: Long) {
  NONE("None", 0L),
  CROSSFADE("Crossfade", 500L),
  ZOOM_IN("Zoom Cut", 400L),
  WHIP_PAN("Whip Pan", 350L),
  LIGHT_LEAK("Light Leak", 600L),
  DISSOLVE("Film Dissolve", 700L)
}

enum class ClipAnimationStyle(val displayName: String) {
  NONE("Static"),
  KEN_BURNS_IN("Slow Zoom In"),
  KEN_BURNS_OUT("Slow Zoom Out"),
  PAN_LEFT("Pan Left"),
  PAN_RIGHT("Pan Right"),
  FADE_IN_OUT("Smooth Fade")
}

enum class VideoEffect(val displayName: String) {
  NONE("None"),
  VIGNETTE("Cinema Vignette"),
  FILM_GRAIN("35mm Film Grain"),
  GLITCH_RGB("RGB Glitch Pulse"),
  BLOOM_GLOW("Soft Bloom Glow"),
  SCANLINES("CRT Scanlines")
}

enum class MaskShape(val displayName: String) {
  NONE("Full Frame"),
  CIRCLE("Circle Spotlight"),
  ROUNDED_CARD("Rounded Cinema"),
  CINEMA_21_9("21:9 Letterbox"),
  SPLIT_VERTICAL("Vertical Split")
}

enum class MediaType {
  RESOURCE,
  IMAGE,
  VIDEO
}

enum class CanvasElementType(val displayName: String) {
  VIDEO_CLIP("Video / Scene Background"),
  TEXT_OVERLAY("Text / Animated Title"),
  STICKER_LAYER("Graphic / Shape / Character Layer"),
  SUBTITLE("SRT Subtitle"),
  FOREGROUND_OVERLAY("Foreground PIP Overlay"),
  AUDIO_TRACK("Audio / SFX Track")
}

enum class TextGranularity(val displayName: String) {
  FULL_TEXT("Full Line"),
  WORD_BY_WORD("Word by Word"),
  CHAR_BY_CHAR("Character by Character")
}

enum class TextLayerRole(val displayName: String) {
  TITLE("Main Title"),
  LOWER_THIRD("Lower Third"),
  CAPTION("Scene Caption"),
  KINETIC_TYPOGRAPHY("Kinetic Typography")
}

enum class GraphicLayerCategory(val displayName: String, val defaultEmoji: String) {
  SHAPE("2D Vector Shape", "◆"),
  GRAPHIC("2D Motion Graphic", "⚡"),
  ILLUSTRATION("Illustration", "🎨"),
  CHARACTER("Character Layer", "🧑‍🚀"),
  OBJECT("Object Layer", "🪐"),
  LOGO("Brand Logo / Watermark", "💠"),
  FOREGROUND_OVERLAY("Foreground Light / Overlay", "✨"),
  MOTION_GRAPHIC("Animated Callout", "📣"),
  ASSET_3D_BADGE("3D Styled Render Badge", "🧊")
}

enum class AudioSubCategory(val displayName: String) {
  VOICEOVER("Voiceover Narration"),
  DIALOGUE("Character Dialogue"),
  BGM("Background Music (BGM)"),
  SFX_WHOOSH("Transition Whoosh SFX"),
  SFX_IMPACT("Cinematic Impact / Riser"),
  SFX_AMBIENT("Ambient Atmosphere"),
  SFX_CINEMATIC("Scene Sound Effect")
}

enum class AudioEqPreset(val displayName: String) {
  FLAT("Flat Studio"),
  VOICE_CLARITY("Voice Presence Boost"),
  CINEMA_BASS("Cinematic Sub-Bass"),
  WARM_MASTER("Warm Analog Master"),
  BRIGHT_AIR("Crisp High-Air")
}

data class VideoClip(
  val id: String,
  val name: String,
  val thumbnailRes: Int = 0,
  val mediaUri: String = "",
  val mediaType: MediaType = MediaType.RESOURCE,
  val durationMs: Long,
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
  val rotationDeg: Float = 0f,
  // Extended Visual Production & Color Grading Properties
  val posX: Float = 0.5f,
  val posY: Float = 0.5f,
  val opacity: Float = 1.0f,
  val highlights: Float = 0.0f,
  val shadows: Float = 0.0f,
  val temperature: Float = 0.0f,
  val tint: Float = 0.0f,
  val lutPreset: ColorLutPreset = ColorLutPreset.NONE,
  val blurRadius: Float = 0f,
  val vignetteIntensity: Float = 0.15f,
  val grainIntensity: Float = 0f,
  val bloomIntensity: Float = 0f,
  val motionBlur: Float = 0f,
  val chromaKeyEnabled: Boolean = false,
  val chromaKeyColorHex: String = "#00FF00",
  val blendMode: BlendModeType = BlendModeType.NORMAL,
  val easingCurve: EasingCurve = EasingCurve.EASE_IN_OUT,
  val backgroundStyleHex: String = "#0E2920",
  val isManualOverride: Boolean = false
) {
  val effectiveDurationMs: Long
    get() = ((durationMs - trimStartMs - trimEndMs).coerceAtLeast(500L) / speed.coerceIn(0.25f, 4.0f)).toLong()
}

data class AudioTrackItem(
  val id: String,
  val name: String,
  val category: String, // "VOICEOVER", "BGM", "SFX", "AMBIENT"
  val durationMs: Long,
  val startOffsetMs: Long = 0L,
  val volume: Float = 0.85f,
  val isMuted: Boolean = false,
  val audioUri: String = "",
  val waveformPoints: List<Float> = emptyList(),
  // Complete Audio & SFX Production Properties
  val subCategory: AudioSubCategory = when (category.uppercase()) {
    "VOICEOVER" -> AudioSubCategory.VOICEOVER
    "SFX" -> AudioSubCategory.SFX_CINEMATIC
    "AMBIENT" -> AudioSubCategory.SFX_AMBIENT
    else -> AudioSubCategory.BGM
  },
  val speakerName: String = "Narrator",
  val fadeInMs: Long = 200L,
  val fadeOutMs: Long = 300L,
  val duckingEnabled: Boolean = category.equals("BGM", ignoreCase = true),
  val noiseReduction: Boolean = category.equals("VOICEOVER", ignoreCase = true),
  val eqPreset: AudioEqPreset = if (category.equals("VOICEOVER", ignoreCase = true)) AudioEqPreset.VOICE_CLARITY else AudioEqPreset.FLAT,
  val syncEventTag: String = "",
  val isManualOverride: Boolean = false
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
  val alignmentY: Float = 0.75f,
  // Extended Animated Typography & Direct Canvas Manipulation Properties
  val posX: Float = 0.5f,
  val scale: Float = 1.0f,
  val rotationDeg: Float = 0f,
  val opacity: Float = 1.0f,
  val exitAnimation: TextAnimationStyle = TextAnimationStyle.FADE_IN,
  val granularity: TextGranularity = TextGranularity.FULL_TEXT,
  val easingCurve: EasingCurve = EasingCurve.EASE_OUT,
  val layerRole: TextLayerRole = TextLayerRole.TITLE,
  val fontFamilyName: String = "Noto Sans / Roboto",
  val backgroundHex: String = "#78000000",
  val shadowGlowHex: String = "#000000",
  val isManualOverride: Boolean = false
)

enum class TextAnimationStyle(val displayName: String) {
  NONE("None"),
  POP_BOUNCE("Pop Bounce"),
  TYPEWRITER("Typewriter"),
  FADE_IN("Smooth Fade"),
  SLIDE_UP("Slide Up"),
  NEON_PULSE("Neon Pulse")
}

data class StickerItem(
  val id: String,
  val label: String,
  val emoji: String,
  val startMs: Long,
  val endMs: Long,
  val posX: Float = 0.5f,
  val posY: Float = 0.35f,
  val scale: Float = 1.0f,
  // Extended Shapes, Graphics, Illustrations, Character & Object Layer Properties
  val layerCategory: GraphicLayerCategory = GraphicLayerCategory.GRAPHIC,
  val colorHex: String = "#42D9A0",
  val rotationDeg: Float = 0f,
  val opacity: Float = 1.0f,
  val entranceAnimation: TextAnimationStyle = TextAnimationStyle.POP_BOUNCE,
  val exitAnimation: TextAnimationStyle = TextAnimationStyle.FADE_IN,
  val easingCurve: EasingCurve = EasingCurve.SPRING_BOUNCE,
  val motionPath: String = "NONE", // NONE, FLOAT_ORBIT, SLIDE_HORIZONTAL, PULSE_BEAT
  val assetUri: String = "",
  val isManualOverride: Boolean = false
)

data class KeyframeItem(
  val id: String,
  val clipId: String,
  val timeMs: Long,
  val scale: Float = 1.0f,
  val offsetX: Float = 0f,
  val offsetY: Float = 0f,
  val opacity: Float = 1.0f,
  val rotationDeg: Float = 0f,
  val easingCurve: EasingCurve = EasingCurve.EASE_IN_OUT,
  val targetElementType: String = CanvasElementType.VIDEO_CLIP.name
)

data class StoryboardScene(
  val sceneNumber: Int,
  val title: String,
  val visualDescription: String,
  val voiceoverScript: String,
  val durationSec: Int,
  val sceneVisualRes: Int = 0,
  val cameraMovement: String = "Slow Push In",
  val mood: String = "Cinematic",
  val backgroundAssetUri: String = "",
  val sfxCue: String = "Cinematic Whoosh",
  val ambientCue: String = "Warm Studio Ambience",
  val colorGradePreset: String = ColorLutPreset.TEAL_ORANGE_CINEMA.name
)

data class ProjectVersion(
  val versionId: String,
  val versionNumber: Int,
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

data class ModularCodeFile(
  val path: String,
  val title: String,
  val category: String, // "SCENE", "COMPONENT", "AUDIO", "ANIMATION", "SPEC"
  val language: String,
  val code: String,
  val linkedElementId: String = "",
  val hasManualOverride: Boolean = false
)

data class MotionLabProject(
  val id: String,
  val title: String,
  val description: String,
  val aspectRatio: AspectRatio = AspectRatio.RATIO_16_9,
  val resolution: ExportResolution = ExportResolution.RES_1080P,
  val fps: Int = 30,
  val durationMs: Long,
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
  val coverDrawableRes: Int = 0,
  val coverResName: String = "",
  val coverUri: String = "",
  val createdAt: Long = System.currentTimeMillis(),
  val updatedAt: Long = System.currentTimeMillis(),
  val isArchived: Boolean = false,
  val versionCount: Int = 1
) {
  val hasContent: Boolean
    get() = videoClips.isNotEmpty() || audioTracks.isNotEmpty() || subtitles.isNotEmpty() || textOverlays.isNotEmpty() || stickers.isNotEmpty()

  companion object {
    fun createEmpty(
      id: String = "proj_${System.currentTimeMillis()}",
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
      videoClips = emptyList(),
      audioTracks = emptyList(),
      subtitles = emptyList(),
      textOverlays = emptyList(),
      scenes = emptyList(),
      stickers = emptyList(),
      keyframes = emptyList()
    )
  }
}
