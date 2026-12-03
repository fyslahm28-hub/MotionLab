package com.example.motionlab.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class AssetType(val displayName: String) {
  VIDEO("Video"),
  IMAGE("Image"),
  AUDIO("Audio"),
  VOICEOVER("Voiceover"),
  SRT("Subtitle (SRT)"),
  PROJECT_PACKAGE("Project Package")
}

/**
 * All 21 Comprehensive Professional Asset Library Categories requested in Section 3.
 */
enum class LibraryCategory(val displayName: String, val group: String, val badgeHex: String) {
  ALL("All Assets", "All", "#42D9A0"),
  BACKGROUNDS("Backgrounds", "Visuals", "#14B8A6"),
  STOCK_VIDEO("Stock Video Footage", "Visuals", "#0EA5E9"),
  IMAGES_ILLUSTRATIONS("Images & Illustrations", "Visuals", "#3B82F6"),
  AI_GENERATED_VISUALS("AI-Generated Visuals", "Visuals", "#8B5CF6"),
  CHARACTERS_OBJECTS("Characters & Objects", "Layers", "#EC4899"),
  GRAPHICS_2D("2D Graphics", "Layers", "#F43F5E"),
  ASSETS_3D("3D Styled Assets", "Layers", "#A855F7"),
  TEXTURES_PATTERNS("Textures & Patterns", "Visuals", "#6366F1"),
  MOTION_GRAPHICS("Motion Graphics", "Motion", "#10B981"),
  ANIMATED_TITLES("Animated Titles", "Typography", "#F59E0B"),
  LOWER_THIRDS("Lower Thirds", "Typography", "#EAB308"),
  TRANSITIONS("Transitions", "Effects", "#06B6D4"),
  VIDEO_EFFECTS("Video Effects", "Effects", "#84CC16"),
  COLOR_PRESETS_LUTS("Color Presets & LUTs", "Effects", "#F97316"),
  BACKGROUND_MUSIC("Background Music", "Audio", "#22C55E"),
  SOUND_EFFECTS("Sound Effects (SFX)", "Audio", "#38BDF8"),
  AMBIENT_SOUNDS("Ambient Sounds", "Audio", "#60A5FA"),
  WHOOSHES_IMPACTS("Whooshes, Impacts & Cinematic", "Audio", "#FB7185"),
  VOICEOVERS("Voiceovers", "Audio", "#34D399"),
  LOGOS_BRAND("Logos & Brand Assets", "Layers", "#FBBF24"),
  CUSTOM_UPLOADED("Custom Uploaded Assets", "User", "#42D9A0")
}

data class ProfessionalAssetItem(
  val id: String,
  val title: String,
  val subtitle: String,
  val category: LibraryCategory,
  val assetType: AssetType,
  val format: String,
  val durationMs: Long = 0L,
  val sizeBytes: Long = 0L,
  val localUri: String = "",
  val previewEmoji: String = "🎬",
  val accentHex: String = "#42D9A0",
  val sourceAndLicense: String = "MotionLab Studio Royalty-Free Commercial License",
  val isFavorite: Boolean = false,
  val isAiGenerated: Boolean = false,
  val isCustomUpload: Boolean = false,
  // Payload metadata for direct timeline application
  val presetFilter: VideoFilter? = null,
  val presetLut: ColorLutPreset? = null,
  val presetTransition: TransitionType? = null,
  val presetEffect: VideoEffect? = null,
  val presetTextAnimation: TextAnimationStyle? = null,
  val presetTextRole: TextLayerRole? = null,
  val presetGraphicCategory: GraphicLayerCategory? = null,
  val presetAudioSubCategory: AudioSubCategory? = null
)

@Keep
@IgnoreExtraProperties
data class MediaAssetRecord(
  @DocumentId val id: String = "",
  val userId: String = "",
  val title: String = "",
  val assetType: String = AssetType.VIDEO.name,
  val folder: String = "Imports",
  val format: String = "MP4",
  val durationMs: Long = 0L,
  val sizeBytes: Long = 0L,
  val localUri: String = "",
  val mimeType: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null
) {
  fun resolvedType(): AssetType =
    enumValues<AssetType>().firstOrNull { it.name == assetType } ?: AssetType.VIDEO

  fun formattedSize(): String = when {
    sizeBytes >= 1024L * 1024L -> String.format("%.1f MB", sizeBytes / (1024.0 * 1024.0))
    sizeBytes >= 1024L -> String.format("%.1f KB", sizeBytes / 1024.0)
    else -> "$sizeBytes B"
  }
}

@Keep
@IgnoreExtraProperties
data class ExportJobRecord(
  @DocumentId val id: String = "",
  val userId: String = "",
  val projectId: String = "",
  val projectTitle: String = "",
  val fileName: String = "",
  val resolution: String = "1080P",
  val fps: Int = 30,
  val burnInSubtitles: Boolean = true,
  val fileSizeBytes: Long = 0L,
  val outputUri: String = "",
  val status: String = "COMPLETED",
  @ServerTimestamp val createdAt: Timestamp? = null
) {
  fun formattedSize(): String = when {
    fileSizeBytes >= 1024L * 1024L -> String.format("%.2f MB", fileSizeBytes / (1024.0 * 1024.0))
    fileSizeBytes >= 1024L -> String.format("%.1f KB", fileSizeBytes / 1024.0)
    else -> "$fileSizeBytes B"
  }
}
