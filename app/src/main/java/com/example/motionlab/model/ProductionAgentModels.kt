package com.example.motionlab.model

enum class ProductionStatus {
  IDLE,
  ANALYZING_BRIEF,
  GENERATING_SCRIPT,
  CREATING_STORYBOARD,
  GENERATING_VISUALS,
  SYNTHESIZING_VOICEOVER,
  GENERATING_SRT,
  COMPOSING_MUSIC,
  BUILDING_TIMELINE,
  QUALITY_VALIDATION,
  RENDERING_PREVIEW,
  COMPLETED,
  PAUSED,
  FAILED
}

data class CreativeBrief(
  val prompt: String,
  val language: String = "Bengali", // Bengali, English, Hindi, Spanish
  val style: String = "Cinematic Documentary", // Cinematic, Motivational, Fast Tech Reel, Educational
  val durationSeconds: Int = 30,
  val aspectRatio: AspectRatio = AspectRatio.RATIO_16_9,
  val voiceGender: String = "Male", // Male, Female
  val tone: String = "Motivational & Deep",
  val includeBgm: Boolean = true,
  val includeSubtitles: Boolean = true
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
  val totalSteps: Int = 8,
  val progressPercent: Float = 0f,
  val currentMessage: String = "Ready to start",
  val steps: List<ProductionTaskStep> = emptyList(),
  val generatedProject: MotionLabProject? = null,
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
