package com.example.motionlab.model

enum class IssueSeverity {
  INFO, WARNING, CRITICAL_ERROR
}

enum class ChecklistItemStatus(val label: String) {
  COMPLETED("Completed"),
  WARNING("Warning"),
  FAILED("Failed")
}

enum class QualityCategory(val displayName: String) {
  MEDIA("Media & Assets"),
  AUDIO("Audio & Voice"),
  SUBTITLES("Subtitles (SRT)"),
  TIMELINE("Timeline & Sync"),
  VISUAL_PRODUCTION("Visuals, Color & FX"),
  ANIMATION_MOTION("Animation & Motion"),
  EXPORT_CONFIG("Export Config")
}

data class ProductionChecklistItem(
  val id: String,
  val title: String,
  val detail: String,
  val category: QualityCategory,
  val status: ChecklistItemStatus,
  val autoFixId: String? = null,
  val autoFixLabel: String = "Auto-Fix"
)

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
  val checklist: List<ProductionChecklistItem> = emptyList(),
  val completedCount: Int = 0,
  val warningCount: Int = 0,
  val failedCount: Int = 0,
  val summaryText: String = "All quality checks passed!"
)
