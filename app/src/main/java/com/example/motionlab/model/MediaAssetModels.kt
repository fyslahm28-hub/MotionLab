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
