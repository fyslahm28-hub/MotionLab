package com.example.motionlab.model

enum class CodeFramework(val displayName: String, val language: String) {
  JSON_VIDEO_SPEC("JSON Video Spec (Claude Artifact)", "JSON"),
  REMOTION_REACT("Remotion (React)", "TypeScript / JSX"),
  HTML5_CANVAS_MOTION("HTML5 / SVG / CSS Motion", "HTML / CSS / JS"),
  MOVIEPY_PYTHON("MoviePy (Python)", "Python"),
  MOTIONLAB_DSL("MotionLab Composition DSL", "Kotlin / JSON")
}

data class CodeValidationResult(
  val isValid: Boolean,
  val securityCheckPassed: Boolean,
  val detectedFramework: CodeFramework,
  val detectedDurationSec: Int,
  val detectedFps: Int,
  val detectedTracks: List<String>,
  val warnings: List<String> = emptyList(),
  val error: String? = null
)

data class CodeRepairProposal(
  val issueTitle: String,
  val rootCause: String,
  val suggestedPatch: String,
  val affectedLineNumbers: List<Int>,
  val explanation: String
)

data class CodeCompositionState(
  val id: String = "comp_${System.currentTimeMillis()}",
  val title: String = "Imported Composition",
  val framework: CodeFramework = CodeFramework.REMOTION_REACT,
  val rawCode: String = "",
  val isCompiled: Boolean = false,
  val isCompiling: Boolean = false,
  val validation: CodeValidationResult? = null,
  val repairProposal: CodeRepairProposal? = null,
  val compiledProject: MotionLabProject? = null
)
