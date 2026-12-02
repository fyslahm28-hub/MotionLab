package com.example.motionlab.service

import com.example.R
import com.example.motionlab.model.*

/**
 * Real AI Code Bridge & Static Security Sandbox.
 * 1. Performs strict static security inspection blocking shell execution, filesystem abuse,
 *    network exfiltration, and dynamic code execution.
 * 2. Uses real Gemini AI (gemini-3.8-flash) to parse Remotion/MoviePy/DSL code into an
 *    editable MOTIONLAB AI timeline (never executes untrusted Node/Python on-device).
 * 3. Separate AI Developer Companion proposes minimal patches requiring explicit user approval.
 */
class CodeBridgeService(
  private val geminiAi: GeminiAiService,
  private val unifiedAi: UnifiedAiService? = null
) {

  private val dangerousPatterns = listOf(
    "child_process" to "Shell process execution blocked",
    "exec(" to "Arbitrary command execution blocked",
    "eval(" to "Dynamic code evaluation blocked",
    "os.system" to "OS command execution blocked",
    "subprocess" to "Subprocess execution blocked",
    "fs.unlink" to "Filesystem deletion blocked",
    "rm -rf" to "Destructive shell command blocked",
    "__import__" to "Dynamic Python import blocked",
    "process.env" to "Environment secret access blocked",
    "fetch(" to "Unverified outbound network call blocked",
    "requests." to "Unverified outbound Python HTTP call blocked"
  )

  fun validateCodeStatic(code: String, framework: CodeFramework): CodeValidationResult {
    if (code.trim().length < 15) {
      return CodeValidationResult(
        isValid = false,
        securityCheckPassed = false,
        detectedFramework = framework,
        detectedDurationSec = 0,
        detectedFps = 30,
        detectedTracks = emptyList(),
        error = "Composition code is too short. Paste a valid Remotion, MoviePy, or MotionLab DSL snippet."
      )
    }

    val violations = dangerousPatterns.filter { (token, _) ->
      code.contains(token, ignoreCase = true)
    }
    if (violations.isNotEmpty()) {
      return CodeValidationResult(
        isValid = false,
        securityCheckPassed = false,
        detectedFramework = framework,
        detectedDurationSec = 0,
        detectedFps = 30,
        detectedTracks = emptyList(),
        warnings = violations.map { it.second },
        error = "Security Sandbox Blocked: ${violations.joinToString("; ") { it.second }}"
      )
    }

    val fpsMatch = Regex("""fps\s*[:=]\s*(\d+)""").find(code)
    val fps = fpsMatch?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
      if (it in listOf(24, 30, 60)) it else 30
    } ?: 30

    val durFramesMatch = Regex("""durationInFrames\s*[:=]\s*(\d+)""").find(code)
    val durSecMatch = Regex("""duration\s*[:=]\s*(\d+)""").find(code)
    val durationSec = when {
      durFramesMatch != null -> ((durFramesMatch.groupValues[1].toIntOrNull() ?: 300) / fps).coerceIn(3, 180)
      durSecMatch != null -> (durSecMatch.groupValues[1].toIntOrNull() ?: 15).coerceIn(3, 180)
      else -> 15
    }

    val tracks = mutableListOf<String>()
    if (code.contains("Sequence", ignoreCase = true) || code.contains("VideoFileClip", ignoreCase = true) || code.contains("scene", ignoreCase = true)) {
      tracks.add("Video Sequence Layer")
    }
    if (code.contains("Audio", ignoreCase = true) || code.contains("audio", ignoreCase = true)) {
      tracks.add("Audio Layer")
    }
    if (code.contains("Text", ignoreCase = true) || code.contains("h1", ignoreCase = true) || code.contains("title", ignoreCase = true)) {
      tracks.add("Kinetic Typography Layer")
    }
    if (tracks.isEmpty()) tracks.add("Main Composition Track")

    return CodeValidationResult(
      isValid = true,
      securityCheckPassed = true,
      detectedFramework = framework,
      detectedDurationSec = durationSec,
      detectedFps = fps,
      detectedTracks = tracks,
      warnings = listOf(
        "Static sandbox passed. Note: Android compiles code structurally into editable MOTIONLAB AI timelines (remote Node/Python execution worker is not configured)."
      )
    )
  }

  suspend fun generateCodeFromPrompt(
    prompt: String,
    framework: CodeFramework
  ): Result<String> {
    return try {
      val generated = if (unifiedAi != null) {
        unifiedAi.generateVideoCodeFromPrompt(prompt, framework)
      } else {
        geminiAi.runDeveloperPrompt(
          systemPrompt = "Return ONLY clean, sandbox-safe ${framework.displayName} video composition code without markdown fences.",
          userPrompt = "Write a complete ${framework.displayName} video composition for: $prompt"
        )
      }
      Result.success(generated)
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  suspend fun compileCodeToEditableProject(
    code: String,
    framework: CodeFramework
  ): Result<Pair<CodeValidationResult, MotionLabProject>> {
    val validation = validateCodeStatic(code, framework)
    if (!validation.isValid || !validation.securityCheckPassed) {
      return Result.failure(IllegalArgumentException(validation.error ?: "Code validation failed."))
    }

    return try {
      val analysis = if (unifiedAi != null) {
        unifiedAi.analyzeCodeComposition(code, framework)
      } else {
        geminiAi.analyzeCodeComposition(code, framework)
      }
      val clips = mutableListOf<VideoClip>()
      val overlays = mutableListOf<TextOverlayItem>()
      val scenes = mutableListOf<StoryboardScene>()
      var cursor = 0L

      val sceneList = analysis.scenes.ifEmpty {
        listOf(
          GeneratedScenePlan(
            sceneNumber = 1,
            title = analysis.title,
            visualDescription = analysis.notes,
            voiceoverScript = analysis.headlineText,
            durationSec = analysis.durationSec.coerceIn(5, 30),
            cameraMovement = "Smooth Zoom",
            mood = "Modern",
            visualTheme = "CYBERPUNK",
            headlineText = analysis.headlineText
          )
        )
      }

      sceneList.forEachIndexed { idx, sc ->
        val resId = 0
        val durMs = sc.durationSec.coerceIn(2, 30) * 1000L
        clips.add(
          VideoClip(
            id = "code_clip_${System.currentTimeMillis()}_$idx",
            name = sc.title.take(30),
            thumbnailRes = resId,
            durationMs = durMs,
            startOffsetMs = cursor,
            filter = VideoFilter.CYBERPUNK,
            transition = if (idx == 0) TransitionType.NONE else TransitionType.ZOOM_IN,
            animation = ClipAnimationStyle.KEN_BURNS_IN
          )
        )
        overlays.add(
          TextOverlayItem(
            id = "code_txt_${System.currentTimeMillis()}_$idx",
            text = sc.headlineText.ifBlank { sc.title }.take(48),
            startMs = cursor + 200L,
            endMs = (cursor + durMs - 200L).coerceAtLeast(cursor + 800L),
            colorHex = "#42D9A0",
            fontSizeSp = 24,
            animation = TextAnimationStyle.NEON_PULSE,
            alignmentY = 0.35f
          )
        )
        scenes.add(
          StoryboardScene(
            sceneNumber = idx + 1,
            title = sc.title,
            visualDescription = sc.visualDescription,
            voiceoverScript = sc.voiceoverScript,
            durationSec = sc.durationSec,
            sceneVisualRes = resId,
            cameraMovement = sc.cameraMovement,
            mood = sc.mood
          )
        )
        cursor += durMs
      }

      val cover = clips.firstOrNull()?.thumbnailRes ?: 0
      val project = MotionLabProject(
        id = "proj_code_${System.currentTimeMillis()}",
        title = analysis.title,
        description = "Compiled from ${framework.displayName}: ${analysis.notes}",
        aspectRatio = analysis.aspectRatio,
        resolution = ExportResolution.RES_1080P,
        fps = analysis.fps,
        durationMs = cursor.coerceAtLeast(3000L),
        videoClips = clips,
        textOverlays = overlays,
        scenes = scenes,
        coverDrawableRes = cover,
        coverResName = DrawableNameMapper.toName(cover),
        createdAt = System.currentTimeMillis(),
        updatedAt = System.currentTimeMillis()
      )
      Result.success(validation to project)
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  /**
   * Separate AI Developer Companion: diagnoses errors and returns a minimal repair proposal
   * for explicit user approval (does not modify project or code automatically).
   */
  suspend fun proposeRepair(code: String, errorLog: String): Result<CodeRepairProposal> {
    return try {
      val proposal = if (unifiedAi != null) {
        unifiedAi.diagnoseAndRepairCode(code, errorLog)
      } else {
        geminiAi.diagnoseAndRepairCode(code, errorLog)
      }
      Result.success(proposal)
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  fun getSampleRemotionCode(): String = """
import { Composition, Sequence } from 'remotion';

export const MotionLabPromo = () => {
  return (
    <Composition
      id="MotionLabLaunch"
      durationInFrames={450}
      fps={30}
      width={1920}
      height={1080}
    >
      <Sequence from={0} durationInFrames={150}>
        <h1>MOTIONLAB AI Studio</h1>
      </Sequence>
      <Sequence from={150} durationInFrames={150}>
        <h1>Autonomous Video Direction</h1>
      </Sequence>
      <Sequence from={300} durationInFrames={150}>
        <h1>Create. Edit. Direct. Automatically.</h1>
      </Sequence>
    </Composition>
  );
};
""".trimIndent()

  fun getSampleMoviePyCode(): String = """
from moviepy.editor import VideoFileClip, TextClip, CompositeVideoClip

# fps = 30, duration = 12
clip = VideoFileClip("mountain_intro.mp4").subclip(0, 12)
title = TextClip("MOTIONLAB AI Cinema", fontsize=70, color="white").set_duration(6)
sub = TextClip("Mobile-First Studio", fontsize=52, color="#42D9A0").set_start(6).set_duration(6)
final = CompositeVideoClip([clip, title, sub])
""".trimIndent()
}
