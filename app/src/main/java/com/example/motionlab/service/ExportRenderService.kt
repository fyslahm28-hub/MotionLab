package com.example.motionlab.service

import com.example.motionlab.model.ExportResolution
import com.example.motionlab.model.MotionLabProject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow

enum class ExportStatus {
  IDLE, PREPARING, RENDERING_VIDEO, FINALIZING, COMPLETED, CANCELLED, FAILED
}

data class ExportJobState(
  val status: ExportStatus = ExportStatus.IDLE,
  val progress: Float = 0f,
  val currentStepText: String = "Ready to export",
  val resolution: ExportResolution = ExportResolution.RES_1080P,
  val fps: Int = 30,
  val burnInSubtitles: Boolean = true,
  val outputFilePath: String? = null,
  val outputGalleryUri: String? = null,
  val fileSizeMb: Float = 0f,
  val fileSizeBytes: Long = 0L,
  val statusNote: String? = null,
  val error: String? = null
)

/**
 * Real Export & Render Service powered by Android hardware MediaCodec + MediaMuxer (RealMp4Renderer).
 * Never fakes progress or fabricates file sizes; only reports COMPLETED after verifying the
 * rendered .mp4 file exists on disk with size > 0.
 */
class ExportRenderService(
  private val mp4Renderer: RealMp4Renderer
) {

  fun startRealMp4Render(
    project: MotionLabProject,
    resolution: ExportResolution,
    fps: Int,
    burnInSubtitles: Boolean,
    includeWatermark: Boolean
  ): Flow<ExportJobState> = channelFlow {
    send(
      ExportJobState(
        status = ExportStatus.PREPARING,
        progress = 0.02f,
        currentStepText = "Initializing on-device H.264 MediaCodec encoder...",
        resolution = resolution,
        fps = fps,
        burnInSubtitles = burnInSubtitles
      )
    )

    try {
      val result = mp4Renderer.renderProjectToMp4(
        project = project,
        config = RenderConfig(
          resolution = resolution,
          fps = fps,
          burnInSubtitles = burnInSubtitles,
          includeWatermark = includeWatermark
        ),
        onProgress = { pct, msg ->
          trySend(
            ExportJobState(
              status = if (pct >= 0.92f) ExportStatus.FINALIZING else ExportStatus.RENDERING_VIDEO,
              progress = pct,
              currentStepText = msg,
              resolution = resolution,
              fps = fps,
              burnInSubtitles = burnInSubtitles
            )
          )
        }
      )

      if (result.isSuccess) {
        val out = result.getOrThrow()
        send(
          ExportJobState(
            status = ExportStatus.COMPLETED,
            progress = 1.0f,
            currentStepText = "Verified MP4 saved (${out.width}x${out.height} @ ${out.fps}fps)",
            resolution = resolution,
            fps = out.fps,
            burnInSubtitles = burnInSubtitles,
            outputFilePath = out.filePath,
            outputGalleryUri = out.galleryUri,
            fileSizeBytes = out.fileSizeBytes,
            fileSizeMb = (out.fileSizeBytes / (1024f * 1024f)),
            statusNote = out.note
          )
        )
      } else {
        val err = result.exceptionOrNull()?.localizedMessage ?: "Hardware MP4 render failed."
        send(
          ExportJobState(
            status = ExportStatus.FAILED,
            progress = 0f,
            currentStepText = "Render failed",
            resolution = resolution,
            fps = fps,
            burnInSubtitles = burnInSubtitles,
            error = err
          )
        )
      }
    } catch (e: CancellationException) {
      send(
        ExportJobState(
          status = ExportStatus.CANCELLED,
          progress = 0f,
          currentStepText = "Render cancelled by user",
          resolution = resolution,
          fps = fps,
          burnInSubtitles = burnInSubtitles
        )
      )
      throw e
    }
  }
}
