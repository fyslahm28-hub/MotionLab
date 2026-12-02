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
      val analysis = try {
        // First try deterministic direct parser for JSON Video Spec / structured Remotion / MoviePy / HTML5
        // if it already has explicit scenes/sequences, or use AI compiler with deterministic fallback.
        parseDeterministicCompositionIfComplete(code, framework)
          ?: if (unifiedAi != null) {
            unifiedAi.analyzeCodeComposition(code, framework)
          } else {
            geminiAi.analyzeCodeComposition(code, framework)
          }
      } catch (_: Exception) {
        parseCodeDeterministically(code, framework)
      }
      val clips = mutableListOf<VideoClip>()
      val overlays = mutableListOf<TextOverlayItem>()
      val subtitles = mutableListOf<SubtitleItem>()
      val scenes = mutableListOf<StoryboardScene>()
      var cursor = 0L

      val sceneList = analysis.scenes.ifEmpty {
        parseCodeDeterministically(code, framework).scenes
      }

      val filters = listOf(VideoFilter.CYBERPUNK, VideoFilter.CINEMATIC, VideoFilter.VIVID_HDR, VideoFilter.WARM_GOLD)
      val textPalette = listOf("#42D9A0", "#FFD166", "#56CFE1", "#FF7B9C")

      sceneList.forEachIndexed { idx, sc ->
        val resId = 0
        val durMs = sc.durationSec.coerceIn(2, 30) * 1000L
        val clipFilter = when {
          sc.visualTheme.contains("SUNSET", ignoreCase = true) || sc.mood.contains("Warm", ignoreCase = true) -> VideoFilter.WARM_GOLD
          sc.visualTheme.contains("MOUNTAIN", ignoreCase = true) || sc.mood.contains("Cinematic", ignoreCase = true) -> VideoFilter.CINEMATIC
          else -> filters[idx % filters.size]
        }
        clips.add(
          VideoClip(
            id = "code_clip_${System.currentTimeMillis()}_$idx",
            name = sc.title.take(30).ifBlank { "Scene ${idx + 1}" },
            thumbnailRes = resId,
            durationMs = durMs,
            startOffsetMs = cursor,
            filter = clipFilter,
            transition = if (idx == 0) TransitionType.NONE else TransitionType.ZOOM_IN,
            animation = if (idx % 2 == 0) ClipAnimationStyle.KEN_BURNS_IN else ClipAnimationStyle.KEN_BURNS_OUT
          )
        )
        val headline = sc.headlineText.ifBlank { sc.title }.take(56)
        overlays.add(
          TextOverlayItem(
            id = "code_txt_${System.currentTimeMillis()}_$idx",
            text = headline,
            startMs = cursor + 150L,
            endMs = (cursor + durMs - 150L).coerceAtLeast(cursor + 800L),
            colorHex = textPalette[idx % textPalette.size],
            fontSizeSp = 24,
            animation = TextAnimationStyle.NEON_PULSE,
            alignmentY = 0.35f
          )
        )
        val captionText = sc.voiceoverScript.ifBlank { sc.visualDescription.ifBlank { headline } }
        if (captionText.isNotBlank()) {
          subtitles.add(
            SubtitleItem(
              id = "code_sub_${System.currentTimeMillis()}_$idx",
              index = idx + 1,
              startMs = cursor + 100L,
              endMs = (cursor + durMs - 100L).coerceAtLeast(cursor + 700L),
              text = captionText.take(120),
              speaker = "Narrator"
            )
          )
        }
        scenes.add(
          StoryboardScene(
            sceneNumber = idx + 1,
            title = sc.title.ifBlank { "Scene ${idx + 1}" },
            visualDescription = sc.visualDescription.ifBlank { "Compiled from ${framework.displayName}" },
            voiceoverScript = captionText,
            durationSec = sc.durationSec.coerceIn(2, 30),
            sceneVisualRes = resId,
            cameraMovement = sc.cameraMovement.ifBlank { "Smooth Zoom" },
            mood = sc.mood.ifBlank { "Modern" }
          )
        )
        cursor += durMs
      }

      val cover = clips.firstOrNull()?.thumbnailRes ?: 0
      val project = MotionLabProject(
        id = "proj_code_${System.currentTimeMillis()}",
        title = analysis.title.ifBlank { "Code Video Composition" },
        description = "Compiled from ${framework.displayName}: ${analysis.notes}",
        aspectRatio = analysis.aspectRatio,
        resolution = ExportResolution.RES_1080P,
        fps = analysis.fps,
        durationMs = cursor.coerceAtLeast(3000L),
        videoClips = clips,
        textOverlays = overlays,
        subtitles = subtitles,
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
   * Direct deterministic parser for JSON Video Specs (Claude Artifact JSON, MotionLab JSON,
   * Lottie-style scene JSON) and structured code when complete scene data is already present.
   */
  private fun parseDeterministicCompositionIfComplete(
    code: String,
    framework: CodeFramework
  ): AiCodeBridgeAnalysis? {
    val trimmed = code.trim()
    if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
      return runCatching { parseJsonVideoSpec(trimmed) }.getOrNull()
    }
    if (framework == CodeFramework.JSON_VIDEO_SPEC || framework == CodeFramework.MOTIONLAB_DSL) {
      val start = trimmed.indexOf('{')
      val end = trimmed.lastIndexOf('}')
      if (start >= 0 && end > start) {
        return runCatching { parseJsonVideoSpec(trimmed.substring(start, end + 1)) }.getOrNull()
      }
    }
    return null
  }

  private fun parseJsonVideoSpec(jsonText: String): AiCodeBridgeAnalysis {
    val root = org.json.JSONObject(jsonText)
    val title = root.optString("title", root.optString("projectTitle", root.optString("name", "JSON Video Composition")))
      .ifBlank { "JSON Video Composition" }
    val fps = root.optInt("fps", 30).let { if (it in listOf(24, 30, 60)) it else 30 }
    val width = root.optInt("width", 1920)
    val height = root.optInt("height", 1080)
    val aspectStr = root.optString("aspectRatio", "")
    val aspect = when {
      aspectStr.contains("9:16") || aspectStr.equals("RATIO_9_16", true) || height > width -> AspectRatio.RATIO_9_16
      aspectStr.contains("1:1") || aspectStr.equals("RATIO_1_1", true) || width == height -> AspectRatio.RATIO_1_1
      else -> AspectRatio.RATIO_16_9
    }

    val scenesArr = root.optJSONArray("scenes")
      ?: root.optJSONArray("sequences")
      ?: root.optJSONArray("clips")
      ?: root.optJSONArray("layers")
      ?: org.json.JSONArray()

    val scenes = mutableListOf<GeneratedScenePlan>()
    for (i in 0 until scenesArr.length()) {
      val s = scenesArr.optJSONObject(i) ?: continue
      val scTitle = s.optString("title", s.optString("name", s.optString("id", "Scene ${i + 1}"))).ifBlank { "Scene ${i + 1}" }
      val headline = s.optString("headlineText", s.optString("headline", s.optString("text", scTitle))).ifBlank { scTitle }
      val narration = s.optString("voiceoverScript", s.optString("narration", s.optString("subtitle", s.optString("caption", headline))))
      val visual = s.optString("visualDescription", s.optString("description", s.optString("background", headline)))
      val durFrames = s.optInt("durationInFrames", 0)
      val durMs = s.optLong("durationMs", 0L)
      val durSec = when {
        s.has("durationSec") -> s.optInt("durationSec", 5)
        s.has("duration") -> s.optInt("duration", 5)
        durFrames > 0 -> (durFrames / fps).coerceAtLeast(2)
        durMs > 0L -> (durMs / 1000L).toInt().coerceAtLeast(2)
        else -> 5
      }.coerceIn(2, 30)

      scenes.add(
        GeneratedScenePlan(
          sceneNumber = i + 1,
          title = scTitle,
          visualDescription = visual,
          voiceoverScript = narration,
          durationSec = durSec,
          cameraMovement = s.optString("cameraMovement", s.optString("animation", "Smooth Zoom")),
          mood = s.optString("mood", s.optString("style", "Modern")),
          visualTheme = s.optString("visualTheme", s.optString("filter", "CYBERPUNK")),
          headlineText = headline
        )
      )
    }

    if (scenes.isEmpty()) {
      val singleText = root.optString("headlineText", root.optString("text", title)).ifBlank { title }
      scenes.add(
        GeneratedScenePlan(
          sceneNumber = 1,
          title = title,
          visualDescription = root.optString("description", "Compiled from JSON Video Spec"),
          voiceoverScript = root.optString("voiceoverScript", singleText),
          durationSec = root.optInt("durationSec", root.optInt("duration", 10)).coerceIn(3, 30),
          cameraMovement = "Smooth Zoom",
          mood = "Modern",
          visualTheme = "CYBERPUNK",
          headlineText = singleText
        )
      )
    }

    val totalSec = scenes.sumOf { it.durationSec }.coerceIn(3, 180)
    return AiCodeBridgeAnalysis(
      title = title,
      durationSec = totalSec,
      fps = fps,
      aspectRatio = aspect,
      headlineText = scenes.first().headlineText,
      scenes = scenes,
      notes = "Compiled directly from JSON Video Spec (${scenes.size} scenes)"
    )
  }

  /**
   * Deterministic local fallback compiler for Remotion TSX, MoviePy Python, HTML5/SVG/CSS, and DSL
   * so code-to-video compilation ALWAYS succeeds even offline or when an external LLM returns non-JSON.
   */
  fun parseCodeDeterministically(code: String, framework: CodeFramework): AiCodeBridgeAnalysis {
    parseDeterministicCompositionIfComplete(code, framework)?.let { return it }

    val fps = Regex("""fps\s*[:=]\s*\{?\s*(\d+)""").find(code)?.groupValues?.getOrNull(1)?.toIntOrNull()
      ?.let { if (it in listOf(24, 30, 60)) it else 30 } ?: 30
    val width = Regex("""width\s*[:=]\s*\{?\s*(\d+)""").find(code)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1920
    val height = Regex("""height\s*[:=]\s*\{?\s*(\d+)""").find(code)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1080
    val aspect = when {
      height > width -> AspectRatio.RATIO_9_16
      width == height -> AspectRatio.RATIO_1_1
      else -> AspectRatio.RATIO_16_9
    }

    val compTitle = Regex("""id\s*=\s*["']([^"']+)["']""").find(code)?.groupValues?.getOrNull(1)
      ?: Regex("""export\s+const\s+([A-Za-z0-9_]+)""").find(code)?.groupValues?.getOrNull(1)
      ?: Regex("""<title>([^<]+)</title>""", RegexOption.IGNORE_CASE).find(code)?.groupValues?.getOrNull(1)
      ?: "${framework.displayName.substringBefore(" (")} Video"

    val extractedHeadings = mutableListOf<String>()
    // 1. HTML / JSX tags (h1..h4, p, span, Text, title)
    Regex("""<(?:h[1-4]|Text|title|p|span)[^>]*>([^<]{2,120})</(?:h[1-4]|Text|title|p|span)>""", RegexOption.IGNORE_CASE)
      .findAll(code)
      .forEach { m ->
        val txt = m.groupValues[1].trim()
        if (txt.isNotBlank() && !txt.startsWith("{")) extractedHeadings.add(txt)
      }
    // 2. MoviePy TextClip("...") or DSL text/headline/title = "..."
    Regex("""(?:TextClip|headline|title|text|caption)\s*\(\s*["']([^"']{2,120})["']""")
      .findAll(code)
      .forEach { m -> extractedHeadings.add(m.groupValues[1].trim()) }
    Regex("""(?:headline|title|text|caption)\s*[:=]\s*["']([^"']{2,120})["']""")
      .findAll(code)
      .forEach { m -> extractedHeadings.add(m.groupValues[1].trim()) }

    val distinctTexts = extractedHeadings.distinct().ifEmpty {
      listOf(compTitle, "Scene 2 • Dynamic Motion", "Scene 3 • Final Call to Action")
    }

    val scenes = distinctTexts.take(8).mapIndexed { idx, txt ->
      GeneratedScenePlan(
        sceneNumber = idx + 1,
        title = "Scene ${idx + 1}: ${txt.take(28)}",
        visualDescription = "Programmatic ${framework.displayName} scene rendering '$txt'",
        voiceoverScript = txt,
        durationSec = 5,
        cameraMovement = if (idx % 2 == 0) "Smooth Zoom" else "Dynamic Pan",
        mood = "Modern",
        visualTheme = if (idx % 2 == 0) "CYBERPUNK" else "MOUNTAIN",
        headlineText = txt
      )
    }

    return AiCodeBridgeAnalysis(
      title = compTitle,
      durationSec = scenes.sumOf { it.durationSec }.coerceIn(3, 180),
      fps = fps,
      aspectRatio = aspect,
      headlineText = scenes.first().headlineText,
      scenes = scenes,
      notes = "Deterministically compiled ${scenes.size} scenes from ${framework.displayName}"
    )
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

  fun getSampleForFramework(framework: CodeFramework): String = when (framework) {
    CodeFramework.JSON_VIDEO_SPEC -> getSampleJsonVideoCode()
    CodeFramework.REMOTION_REACT -> getSampleRemotionCode()
    CodeFramework.HTML5_CANVAS_MOTION -> getSampleHtml5MotionCode()
    CodeFramework.MOVIEPY_PYTHON -> getSampleMoviePyCode()
    CodeFramework.MOTIONLAB_DSL -> getSampleJsonVideoCode()
  }

  fun getSampleJsonVideoCode(): String = """
{
  "title": "Claude Artifact Motion Promo",
  "fps": 30,
  "width": 1920,
  "height": 1080,
  "aspectRatio": "16:9",
  "scenes": [
    {
      "title": "Hook & Brand Reveal",
      "headlineText": "MOTIONLAB AI • CODE TO VIDEO",
      "voiceoverScript": "Transform structured JSON, Remotion TSX, and Claude code directly into rendered MP4 videos.",
      "visualDescription": "High-contrast neon kinetic typography with smooth camera push-in",
      "durationSec": 5,
      "cameraMovement": "Smooth Zoom",
      "visualTheme": "CYBERPUNK"
    },
    {
      "title": "Programmatic Scene Engine",
      "headlineText": "JSON • React Remotion • Python • HTML5",
      "voiceoverScript": "Write or paste any scene specification and compile it into multi-track timelines instantly.",
      "visualDescription": "Dynamic motion graphics showcase with synced subtitles",
      "durationSec": 5,
      "cameraMovement": "Dynamic Pan",
      "visualTheme": "MOUNTAIN"
    },
    {
      "title": "On-Device 1080p MP4 Export",
      "headlineText": "Create. Code. Render MP4.",
      "voiceoverScript": "Export real H.264 MP4 video with synthesized voiceover and SRT subtitles right on Android.",
      "visualDescription": "Bold closing title card with glowing emerald accents",
      "durationSec": 5,
      "cameraMovement": "Slow Push In",
      "visualTheme": "SUNSET"
    }
  ]
}
""".trimIndent()

  fun getSampleHtml5MotionCode(): String = """
<!-- HTML5 / SVG / CSS Motion Artifact (fps: 30, width: 1920, height: 1080) -->
<div class="motion-composition" id="ClaudeArtifactMotion">
  <section class="scene" data-duration="5">
    <h1>Claude Artifact -> Native Video</h1>
    <p>Declarative HTML5 &amp; SVG kinetic motion compiled to editable timeline tracks</p>
  </section>
  <section class="scene" data-duration="5">
    <h2>Multi-Track Audio, Voiceover &amp; Subtitles</h2>
    <p>Every scene automatically maps to video clips, neon titles, and timed captions</p>
  </section>
  <section class="scene" data-duration="5">
    <h3>Export Real 1080p H.264 MP4</h3>
    <p>Ready for YouTube, Reels, Shorts, and TikTok</p>
  </section>
</div>
""".trimIndent()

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
