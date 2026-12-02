package com.example.motionlab.model

enum class IssueSeverity {
  INFO, WARNING, CRITICAL_ERROR
}

enum class QualityCategory(val displayName: String) {
  MEDIA("Media & Assets"),
  AUDIO("Audio & Voice"),
  SUBTITLES("Subtitles (SRT)"),
  TIMELINE("Timeline & Sync"),
  EXPORT_CONFIG("Export Config")
}

data class QualityIssue(
  val id: String,
  val title: String,
  val description: String,
  val category: QualityCategory,
  val severity: IssueSeverity,
  val autoFixAvailable: Boolean = true,
  val fixActionLabel: String = "Auto Fix",
  val isResolved: Boolean = false
)

data class QualityInspectionReport(
  val timestamp: Long = System.currentTimeMillis(),
  val overallScore: Int = 95,
  val isReadyForExport: Boolean = true,
  val issues: List<QualityIssue> = emptyList(),
  val summaryText: String = "All quality checks passed!"
)
