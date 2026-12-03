package com.example.motionlab.model

enum class ProductionStatus {
  IDLE,
  ANALYZING_BRIEF,
  GENERATING_SCRIPT,
  CREATING_STORYBOARD,
  GENERATING_VISUALS,
  GENERATING_MOTION_GRAPHICS,
  SYNTHESIZING_VOICEOVER,
  COMPOSING_MUSIC,
  GENERATING_SFX_AMBIENCE,
  APPLYING_COLOR_AND_FX,
  GENERATING_SRT,
  BUILDING_TIMELINE,
  QUALITY_VALIDATION,
  RENDERING_PREVIEW,
  COMPLETED,
  PAUSED,
  FAILED
}

/**
 * Granular 10-Capability Agent Permissions requested in Section 9:
 * - Read project
 * - Create assets
 * - Edit assets
 * - Add/remove timeline elements
 * - Edit source code
 * - Generate audio
 * - Generate visuals
 * - Apply effects
 * - Render video
 * - Export project
 */
enum class ProductionAgentPermission(
  val displayName: String,
  val description: String,
  val defaultEnabled: Boolean = true
) {
  READ_PROJECT("Read Project", "Inspect project timeline, scenes, layers, and metadata"),
  CREATE_ASSETS("Create Assets", "Create new visual backgrounds, graphics, titles, and SFX assets"),
  EDIT_ASSETS("Edit Assets", "Modify properties of existing project assets and layers"),
  MODIFY_TIMELINE("Add/Remove Timeline Elements", "Insert, reorder, split, or remove clips, tracks, and layers"),
  EDIT_SOURCE_CODE("Edit Source Code", "Generate and synchronize modular scene & component code"),
  GENERATE_AUDIO("Generate Audio", "Synthesize voiceover, background music, ambient beds, and SFX WAVs"),
  GENERATE_VISUALS("Generate Visuals", "Render procedural scene backgrounds, overlays, and illustrations"),
  APPLY_EFFECTS("Apply Effects", "Configure color grading, LUTs, transitions, and visual effects"),
  RENDER_VIDEO("Render Video", "Trigger on-device hardware H.264 MP4 preview/final rendering"),
  EXPORT_PROJECT("Export Project", "Export MP4, SRT subtitles, and .motionlab.json packages")
}

data class AgentActivitySnapshot(
  val currentTaskTitle: String = "Idle — Ready for Production",
  val progressPercent: Float = 0f,
  val activeProviderName: String = "Built-in Gemini / Connected Provider",
  val enabledPermissions: Set<ProductionAgentPermission> = ProductionAgentPermission.entries.toSet(),
  val accessibleAssetCategories: List<String> = listOf(
    "Backgrounds", "AI Visuals", "Characters & Objects", "2D/3D Graphics",
    "Motion Graphics", "Animated Titles", "Lower Thirds", "Transitions",
    "Video Effects", "Color LUTs", "BGM", "SFX", "Ambience", "Whooshes & Impacts", "Voiceovers"
  ),
  val modifiableComponents: List<String> = listOf(
    "scenes/Scene_*.tsx", "components/Typography.tsx", "components/VisualLayers.tsx",
    "audio/SoundDesign.json", "animations/Keyframes.json", "project.spec.json"
  ),
  val generatedAssetsLog: List<String> = emptyList(),
  val appliedEffectsAndSfxLog: List<String> = emptyList(),
  val warningsAndRecoveryLog: List<String> = emptyList(),
  val preservedManualEditsCount: Int = 0
)

data class CreativeBrief(
  val prompt: String,
  val language: String = "Bengali", // Bengali, English, Hindi, Spanish, Arabic
  val style: String = "Cinematic Documentary", // Cinematic, Motivational, Fast Tech Reel, Educational
  val durationSeconds: Int = 30,
  val aspectRatio: AspectRatio = AspectRatio.RATIO_16_9,
  val voiceGender: String = "Male", // Male, Female
  val tone: String = "Motivational & Deep",
  val includeBgm: Boolean = true,
  val includeSubtitles: Boolean = true,
  val includeSfxAndAmbience: Boolean = true,
  val includeMotionGraphics: Boolean = true,
  val colorLutPreset: ColorLutPreset = ColorLutPreset.TEAL_ORANGE_CINEMA
)

data class ProductionTaskStep(
  val id: Int,
  val title: String,
  val detail: String,
  val isCompleted: Boolean = false,
  val isCurrent: Boolean = false,
  val outputSummary: String? = null
)

data class ProductionJob(
  val id: String,
  val brief: CreativeBrief,
  val status: ProductionStatus = ProductionStatus.IDLE,
  val currentStep: Int = 0,
  val totalSteps: Int = 10,
  val progressPercent: Float = 0f,
  val currentMessage: String = "Ready to start",
  val steps: List<ProductionTaskStep> = emptyList(),
  val generatedProject: MotionLabProject? = null,
  val generatedAssetsCount: Int = 0,
  val completenessReport: QualityInspectionReport? = null,
  val activitySnapshot: AgentActivitySnapshot = AgentActivitySnapshot(),
  val logOutput: List<String> = emptyList(),
  val error: String? = null
)

data class AiAssistantCommandResult(
  val actionSummary: String,
  val appliedChangesDescription: String,
  val isSuccess: Boolean = true,
  val affectedLayer: String? = null,
  val canUndo: Boolean = true
)
