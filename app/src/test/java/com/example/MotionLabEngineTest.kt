package com.example

import com.example.motionlab.engine.ProjectEngine
import com.example.motionlab.model.*
import com.example.motionlab.service.CodeBridgeService
import com.example.motionlab.service.GeminiAiService
import com.example.motionlab.service.LicenseService
import com.example.motionlab.service.MediaImportHelper
import com.example.motionlab.service.QualityInspectorService
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MotionLabEngineTest {

  private lateinit var engine: ProjectEngine
  private lateinit var qualityInspector: QualityInspectorService
  private lateinit var licenseService: LicenseService
  private lateinit var codeBridge: CodeBridgeService

  private fun createTestProject(): MotionLabProject = MotionLabProject(
    id = "test_proj_1",
    title = "Unit Test Timeline",
    description = "Local test fixture",
    aspectRatio = AspectRatio.RATIO_16_9,
    durationMs = 15000L,
    videoClips = listOf(
      VideoClip(id = "c1", name = "Clip 1", durationMs = 5000L, startOffsetMs = 0L),
      VideoClip(id = "c2", name = "Clip 2", durationMs = 5000L, startOffsetMs = 5000L),
      VideoClip(id = "c3", name = "Clip 3", durationMs = 5000L, startOffsetMs = 10000L)
    ),
    subtitles = listOf(
      SubtitleItem(id = "s1", index = 1, startMs = 0L, endMs = 4000L, text = "Test caption line")
    ),
    textOverlays = listOf(
      TextOverlayItem(id = "t1", text = "Test Title", startMs = 500L, endMs = 4500L)
    )
  )

  @Before
  fun setup() {
    engine = ProjectEngine(createTestProject())
    qualityInspector = QualityInspectorService()
    licenseService = LicenseService()
    codeBridge = CodeBridgeService(GeminiAiService())
  }

  @Test
  fun testProjectEngineEditingToolsAndUndoRedo() {
    val initial = engine.currentProject
    assertEquals(3, initial.videoClips.size)
    assertFalse(engine.canUndo)

    // Split clip at 2500ms inside first 5000ms clip
    val splitProj = engine.splitClipAtPlayhead(2500L)
    assertEquals(4, splitProj.videoClips.size)
    assertTrue(engine.canUndo)

    // Add sticker, keyframe, effect, and mask
    engine.addSticker("Fire", "🔥", 1000L)
    engine.addKeyframe(splitProj.videoClips.first().id, 1000L, 1.3f, 0f, 0f, 1.0f)
    engine.setVideoEffect(VideoEffect.VIGNETTE)
    engine.setMaskShape(MaskShape.CINEMA_21_9)

    assertEquals(1, engine.currentProject.stickers.size)
    assertEquals(1, engine.currentProject.keyframes.size)
    assertEquals(VideoEffect.VIGNETTE, engine.currentProject.activeEffect)
    assertEquals(MaskShape.CINEMA_21_9, engine.currentProject.activeMask)

    // Undo and Redo
    engine.undo()
    assertEquals(MaskShape.NONE, engine.currentProject.activeMask)
    assertTrue(engine.canRedo)
    engine.redo()
    assertEquals(MaskShape.CINEMA_21_9, engine.currentProject.activeMask)
  }

  @Test
  fun testSrtParsingAndExportWithBengaliUtf8() {
    val sampleSrt = """
      1
      00:00:01,000 --> 00:00:05,500
      স্বপ্ন দেখতে ভয় পেয়ো না!

      2
      00:00:06,000 --> 00:00:10,000
      MOTIONLAB AI studio ready.
    """.trimIndent()

    val parsed = SrtSubtitleTrack.parseSrt(sampleSrt)
    assertEquals(2, parsed.size)
    assertEquals(1000L, parsed[0].startMs)
    assertEquals(5500L, parsed[0].endMs)
    assertEquals("স্বপ্ন দেখতে ভয় পেয়ো না!", parsed[0].text)

    val exported = SrtSubtitleTrack("t1", "Test", "Bengali", parsed).toSrtString()
    assertTrue(exported.contains("00:00:01,000 --> 00:00:05,500"))
    assertTrue(exported.contains("স্বপ্ন দেখতে ভয় পেয়ো না!"))
  }

  @Test
  fun testProjectPackageJsonRoundTrip() {
    val original = createTestProject().copy(aspectRatio = AspectRatio.RATIO_9_16)
    val json = MediaImportHelper.exportProjectToPackageJson(original)
    assertTrue(json.contains("MOTIONLAB_PROJECT_PACKAGE"))

    val restoredRes = MediaImportHelper.importProjectFromPackageJson(json)
    assertTrue("Package import should succeed", restoredRes.isSuccess)
    val restored = restoredRes.getOrThrow()
    assertEquals(original.title, restored.title)
    assertEquals(original.aspectRatio, restored.aspectRatio)
    assertEquals(original.videoClips.size, restored.videoClips.size)
    assertEquals(original.subtitles.size, restored.subtitles.size)
    assertEquals(original.textOverlays.size, restored.textOverlays.size)
  }

  @Test
  fun testQualityInspectorRealChecksAndAutoFix() {
    // Missing local file + overlapping subtitles + loud BGM over voiceover
    val broken = createTestProject().copy(
      videoClips = listOf(
        VideoClip(
          id = "bad_clip",
          name = "Missing.mp4",
          mediaUri = "/nonexistent/path/video.mp4",
          mediaType = MediaType.VIDEO,
          durationMs = 5000L
        )
      ),
      audioTracks = listOf(
        AudioTrackItem("vo_1", "VO", "VOICEOVER", 5000L, volume = 1.0f),
        AudioTrackItem("bgm_1", "BGM", "BGM", 5000L, volume = 0.85f)
      ),
      subtitles = listOf(
        SubtitleItem("s1", 1, 0L, 4000L, "Line 1"),
        SubtitleItem("s2", 2, 2000L, 9000L, "Overlapping & Overflow")
      )
    )

    val report = qualityInspector.inspectProject(broken)
    assertFalse("Missing media should block export", report.isReadyForExport)
    assertTrue(report.issues.any { it.id == "missing_clip_media" })
    assertTrue(report.issues.any { it.id == "bgm_ducking" })
    assertTrue(report.issues.any { it.id == "subtitle_timing" })

    // Auto-fix BGM ducking & subtitles
    var fixed = qualityInspector.applyAutoFix(broken, "bgm_ducking")
    assertEquals(0.25f, fixed.audioTracks.first { it.id == "bgm_1" }.volume, 0.01f)

    fixed = qualityInspector.applyAutoFix(fixed, "subtitle_timing")
    assertTrue(fixed.subtitles[0].endMs <= fixed.subtitles[1].startMs)
    assertTrue(fixed.subtitles.last().endMs <= 5000L)
  }

  @Test
  fun testCodeBridgeSecuritySandbox() {
    val malicious = "const cp = require('child_process'); cp.exec('rm -rf /');"
    val blocked = codeBridge.validateCodeStatic(malicious, CodeFramework.REMOTION_REACT)
    assertFalse("Malicious code must be blocked", blocked.securityCheckPassed)
    assertFalse(blocked.isValid)

    val clean = codeBridge.getSampleRemotionCode()
    val allowed = codeBridge.validateCodeStatic(clean, CodeFramework.REMOTION_REACT)
    assertTrue("Clean Remotion code should pass static sandbox", allowed.securityCheckPassed)
    assertTrue(allowed.isValid)
    assertEquals(30, allowed.detectedFps)
  }

  @Test
  fun testLicensePermissionsAndHonestProviderReport() {
    val freeUser = LicenseState(
      tier = LicenseTier.FREE,
      isActive = true,
      isSuspended = false,
      activePermissions = setOf(FeaturePermission.AI_VIDEO_CREATION),
      exportCountMonth = 10,
      exportMonthlyLimit = 10
    )
    assertTrue(licenseService.hasPermission(freeUser, FeaturePermission.AI_VIDEO_CREATION))
    assertFalse(licenseService.hasPermission(freeUser, FeaturePermission.UHD_4K_EXPORT))
    assertFalse("Monthly export quota reached must block export", licenseService.canExport(freeUser))

    val providers = licenseService.getHonestProviderStatuses()
    assertTrue(providers.any { it.id == "firebase_ai_gemini" && it.isConfigured })
    assertTrue(providers.any { it.id == "remote_ffmpeg_remotion" && !it.isConfigured })
  }
}
