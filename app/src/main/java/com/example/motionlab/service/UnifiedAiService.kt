package com.example.motionlab.service

import com.example.motionlab.model.*
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/**
 * Universal AI Execution Router for MOTIONLAB AI.
 *
 * Allows ANY configured AI provider (FreeModel, Groq, OpenAI, OpenRouter, Anthropic Claude,
 * Local LLM, Custom OpenAI-compatible HTTP API, OR built-in Firebase AI Logic Gemini) to power
 * EVERY feature in the app:
 * - Autonomous AI Director (full video storyboard, script & scene generation)
 * - AI Code Bridge (generate Remotion/MoviePy/DSL code from prompt + compile code into videos)
 * - Editor AI Assistant (natural-language timeline edits)
 * - AI Code Repair Companion
 * - Developer / Agent Prompts
 */
class UnifiedAiService(
  private val geminiAi: GeminiAiService,
  private val llmClient: ExternalLlmClient,
  private val providerRegistry: ActiveAiProviderRegistry? = null
) {

  fun activeProviderInfo(): Pair<ExternalAiProvider?, String> {
    val reg = providerRegistry ?: return null to "Gemini (${GeminiAiService.MODEL_NAME})"
    val (prov, model) = reg.resolveEffectiveProvider()
    val shortName = prov.name.substringBefore(" (")
    val label = if (model.isNotBlank()) "$shortName ($model)" else shortName
    return prov to label
  }

  suspend fun generateProductionPlan(brief: CreativeBrief): GeneratedProductionPlan {
    val reg = providerRegistry
    if (reg == null) return geminiAi.generateProductionPlan(brief)
    val (provider, model) = reg.resolveEffectiveProvider()
    if (provider.protocol == LlmProtocol.FIREBASE_GEMINI) {
      return geminiAi.generateProductionPlan(brief)
    }

    val systemPrompt =
      "You are the Lead Autonomous Video Director for MOTIONLAB AI. " +
        "Return ONLY valid raw JSON (no markdown fences, no commentary) matching the requested schema. " +
        "Write voiceoverScript and headlineText naturally in the requested language (${brief.language})."

    val userPrompt = """
      Create a complete video production plan for this brief and return ONLY valid JSON:
      {
        "projectTitle": "Concise engaging title",
        "summary": "1-2 sentence summary",
        "musicMood": "Recommended music mood",
        "suggestedFilter": "CINEMATIC",
        "scenes": [
          {
            "sceneNumber": 1,
            "title": "Short scene title",
            "visualDescription": "Detailed visual shot description",
            "voiceoverScript": "Natural spoken narration in ${brief.language}",
            "durationSec": 6,
            "cameraMovement": "Slow Push In",
            "mood": "${brief.tone}",
            "visualTheme": "MOUNTAIN",
            "headlineText": "Short 3-5 word title"
          }
        ]
      }
      Valid suggestedFilter values: ${VideoFilter.entries.joinToString(", ") { it.name }}
      Valid visualTheme values: MOUNTAIN, CYBERPUNK, SUNSET
      Brief:
      - Topic: ${brief.prompt}
      - Style: ${brief.style}
      - Target Duration: ${brief.durationSeconds} seconds (3 to 5 scenes totaling ~${brief.durationSeconds}s)
      - Aspect Ratio: ${brief.aspectRatio.label}
      - Language: ${brief.language}
      - Voice Gender: ${brief.voiceGender}
      - Tone: ${brief.tone}
    """.trimIndent()

    val res = llmClient.sendChatCompletion(
      provider = provider,
      modelId = model,
      systemPrompt = systemPrompt,
      messages = listOf("user" to userPrompt),
      maxTokens = 1800
    )
    if (!res.success) {
      throw IllegalStateException("${provider.name} failed: ${res.error ?: "HTTP ${res.httpStatus}"}")
    }
    return parseProductionPlanJson(res.text, brief)
  }

  suspend fun interpretEditorCommand(
    project: MotionLabProject,
    selectedClipId: String?,
    userPrompt: String
  ): AiEditorActionPlan {
    val reg = providerRegistry
    if (reg == null) return geminiAi.interpretEditorCommand(project, selectedClipId, userPrompt)
    val (provider, model) = reg.resolveEffectiveProvider()
    if (provider.protocol == LlmProtocol.FIREBASE_GEMINI) {
      return geminiAi.interpretEditorCommand(project, selectedClipId, userPrompt)
    }

    val systemPrompt =
      "You are the MOTIONLAB AI Video Editing Assistant. Translate the user's request into exact JSON timeline actions. " +
        "Return ONLY valid JSON with no markdown."

    val prompt = """
      Current project: '${project.title}'
      Duration: ${project.durationMs}ms, Aspect: ${project.aspectRatio.name}, Clips: ${project.videoClips.size}, Subtitles: ${project.subtitles.size}, Audio tracks: ${project.audioTracks.size}
      Selected clip ID: ${selectedClipId ?: "none"}
      User editing request: $userPrompt

      Return ONLY JSON matching:
      {
        "replySummary": "Clear explanation of changes",
        "applyFilter": "UNCHANGED or one of [${VideoFilter.entries.joinToString(", ") { it.name }}]",
        "applyEffect": "UNCHANGED or one of [${VideoEffect.entries.joinToString(", ") { it.name }}]",
        "applyTransition": "UNCHANGED or one of [${TransitionType.entries.joinToString(", ") { it.name }}]",
        "addTextHeadline": "optional headline or empty string",
        "trimEachClipByMs": 0,
        "setSpeedPercent": 0,
        "setAspectRatio": "UNCHANGED or one of [${AspectRatio.entries.joinToString(", ") { it.name }}]",
        "duckBgmVolumePercent": -1,
        "generatedSubtitles": []
      }
    """.trimIndent()

    val res = llmClient.sendChatCompletion(
      provider = provider,
      modelId = model,
      systemPrompt = systemPrompt,
      messages = listOf("user" to prompt),
      maxTokens = 1200
    )
    if (!res.success) {
      throw IllegalStateException("${provider.name} failed: ${res.error ?: "HTTP ${res.httpStatus}"}")
    }
    return parseEditorActionJson(res.text)
  }

  suspend fun generateVideoCodeFromPrompt(
    prompt: String,
    framework: CodeFramework
  ): String {
    val cleanPrompt = prompt.trim()
    if (cleanPrompt.length < 3) {
      throw IllegalArgumentException("Describe the video you want to generate with code (at least 3 characters).")
    }
    val systemPrompt = buildString {
      appendLine("You are the MOTIONLAB AI Video Code Generator.")
      appendLine("Generate clean, complete, valid ${framework.displayName} (${framework.language}) video composition code.")
      appendLine("Rules:")
      appendLine("1. Return ONLY raw ${framework.language} code (no markdown fences or explanations).")
      appendLine("2. Include clear fps (e.g. 30), duration or durationInFrames, and 3-5 named scenes/sequences with engaging titles/captions matching the user's language.")
      appendLine("3. NEVER use shell commands, eval, exec, child_process, subprocess, os.system, fs.unlink, fetch, requests, or process.env.")
    }
    val userPrompt = "Write a complete ${framework.displayName} video composition for: $cleanPrompt"

    val reg = providerRegistry
    val rawCode = if (reg == null) {
      geminiAi.runDeveloperPrompt(systemPrompt, userPrompt)
    } else {
      val (provider, model) = reg.resolveEffectiveProvider()
      if (provider.protocol == LlmProtocol.FIREBASE_GEMINI) {
        geminiAi.runDeveloperPrompt(systemPrompt, userPrompt)
      } else {
        val res = llmClient.sendChatCompletion(
          provider = provider,
          modelId = model,
          systemPrompt = systemPrompt,
          messages = listOf("user" to userPrompt),
          maxTokens = 1800
        )
        if (!res.success) {
          throw IllegalStateException("${provider.name} failed: ${res.error ?: "HTTP ${res.httpStatus}"}")
        }
        res.text
      }
    }
    return stripCodeFences(rawCode)
  }

  suspend fun analyzeCodeComposition(
    code: String,
    framework: CodeFramework
  ): AiCodeBridgeAnalysis {
    val reg = providerRegistry
    if (reg == null) return geminiAi.analyzeCodeComposition(code, framework)
    val (provider, model) = reg.resolveEffectiveProvider()
    if (provider.protocol == LlmProtocol.FIREBASE_GEMINI) {
      return geminiAi.analyzeCodeComposition(code, framework)
    }

    val systemPrompt =
      "You are the MOTIONLAB AI Code Bridge Compiler. Parse ${framework.displayName} video composition code " +
        "and map its sequences, durations, titles, fps, and aspect ratio into structured editable video scenes. " +
        "Return ONLY valid JSON."

    val userPrompt = """
      Analyze this ${framework.displayName} code and return ONLY valid JSON:
      {
        "title": "Project title inferred from code",
        "durationSec": 15,
        "fps": 30,
        "aspectRatio": "RATIO_16_9",
        "headlineText": "Main title",
        "notes": "Brief summary of mapped sequences",
        "scenes": [
          {
            "sceneNumber": 1,
            "title": "Sequence 1",
            "visualDescription": "Visual description",
            "voiceoverScript": "Caption or narration",
            "durationSec": 5,
            "cameraMovement": "Smooth Zoom",
            "mood": "Modern",
            "visualTheme": "CYBERPUNK",
            "headlineText": "Overlay text"
          }
        ]
      }
      Valid aspectRatio values: ${AspectRatio.entries.joinToString(", ") { it.name }}

      Code:
      ${code.take(12000)}
    """.trimIndent()

    val res = llmClient.sendChatCompletion(
      provider = provider,
      modelId = model,
      systemPrompt = systemPrompt,
      messages = listOf("user" to userPrompt),
      maxTokens = 1600
    )
    if (!res.success) {
      throw IllegalStateException("${provider.name} failed: ${res.error ?: "HTTP ${res.httpStatus}"}")
    }
    return parseCodeBridgeJson(res.text)
  }

  suspend fun diagnoseAndRepairCode(
    code: String,
    errorContext: String
  ): CodeRepairProposal {
    val reg = providerRegistry
    if (reg == null) return geminiAi.diagnoseAndRepairCode(code, errorContext)
    val (provider, model) = reg.resolveEffectiveProvider()
    if (provider.protocol == LlmProtocol.FIREBASE_GEMINI) {
      return geminiAi.diagnoseAndRepairCode(code, errorContext)
    }

    val systemPrompt =
      "You are the MOTIONLAB AI Developer Companion. Diagnose bugs, syntax errors, or sandbox issues " +
        "and propose a minimal safe repair patch. Return ONLY valid JSON."

    val userPrompt = """
      Diagnose this issue and return ONLY valid JSON:
      {
        "issueTitle": "Short diagnosis title",
        "rootCause": "Clear technical root cause",
        "suggestedPatch": "Complete fixed safe code snippet",
        "affectedLineNumbers": [1],
        "explanation": "Why this patch fixes the issue"
      }
      Error / Context: $errorContext
      Code:
      ${code.take(12000)}
    """.trimIndent()

    val res = llmClient.sendChatCompletion(
      provider = provider,
      modelId = model,
      systemPrompt = systemPrompt,
      messages = listOf("user" to userPrompt),
      maxTokens = 1600
    )
    if (!res.success) {
      throw IllegalStateException("${provider.name} failed: ${res.error ?: "HTTP ${res.httpStatus}"}")
    }
    return parseRepairProposalJson(res.text, code)
  }

  // ------------------------------------------------------------------
  // Robust JSON Extraction Helpers for Any OpenAI/Anthropic/Gemini LLM
  // ------------------------------------------------------------------
  fun parseProductionPlanJson(raw: String, brief: CreativeBrief): GeneratedProductionPlan {
    val json = extractJsonObject(raw)
    val filterName = json.optString("suggestedFilter", VideoFilter.CINEMATIC.name)
    val filter = enumValues<VideoFilter>().firstOrNull { it.name.equals(filterName, ignoreCase = true) }
      ?: VideoFilter.CINEMATIC

    val scenesArr = json.optJSONArray("scenes") ?: JSONArray()
    val scenes = mutableListOf<GeneratedScenePlan>()
    for (i in 0 until scenesArr.length()) {
      val s = scenesArr.optJSONObject(i) ?: continue
      scenes.add(
        GeneratedScenePlan(
          sceneNumber = s.optInt("sceneNumber", i + 1),
          title = s.optString("title", "Scene ${i + 1}").ifBlank { "Scene ${i + 1}" },
          visualDescription = s.optString("visualDescription", ""),
          voiceoverScript = s.optString("voiceoverScript", ""),
          durationSec = s.optInt("durationSec", 6).coerceIn(3, 20),
          cameraMovement = s.optString("cameraMovement", "Slow Push In"),
          mood = s.optString("mood", brief.tone),
          visualTheme = s.optString("visualTheme", "MOUNTAIN"),
          headlineText = s.optString("headlineText", "")
        )
      )
    }
    if (scenes.isEmpty()) {
      throw IllegalStateException("AI provider returned zero storyboard scenes.")
    }
    return GeneratedProductionPlan(
      projectTitle = json.optString("projectTitle", brief.prompt.take(40)).ifBlank { brief.prompt.take(40) }.take(120),
      summary = json.optString("summary", brief.prompt).ifBlank { brief.prompt },
      musicMood = json.optString("musicMood", "Ambient Electronic"),
      suggestedFilter = filter,
      scenes = scenes
    )
  }

  fun parseEditorActionJson(raw: String): AiEditorActionPlan {
    val json = try {
      extractJsonObject(raw)
    } catch (_: Exception) {
      return AiEditorActionPlan(replySummary = raw.trim().take(300))
    }
    val filterStr = json.optString("applyFilter", "UNCHANGED")
    val effectStr = json.optString("applyEffect", "UNCHANGED")
    val transStr = json.optString("applyTransition", "UNCHANGED")
    val aspectStr = json.optString("setAspectRatio", "UNCHANGED")
    val speedPct = json.optInt("setSpeedPercent", 0)
    val bgmPct = json.optInt("duckBgmVolumePercent", -1)
    val headline = json.optString("addTextHeadline", "").trim().takeIf { it.isNotBlank() }

    val subsArr = json.optJSONArray("generatedSubtitles")
    val subs = mutableListOf<SubtitleItem>()
    if (subsArr != null) {
      for (i in 0 until subsArr.length()) {
        val obj = subsArr.optJSONObject(i) ?: continue
        val text = obj.optString("text", "").trim()
        if (text.isNotBlank()) {
          val start = obj.optLong("startMs", i * 3000L).coerceAtLeast(0L)
          val end = obj.optLong("endMs", start + 2800L).coerceAtLeast(start + 500L)
          subs.add(
            SubtitleItem(
              id = "sub_ai_${System.currentTimeMillis()}_$i",
              index = i + 1,
              startMs = start,
              endMs = end,
              text = text,
              speaker = obj.optString("speaker", "Narrator")
            )
          )
        }
      }
    }

    return AiEditorActionPlan(
      replySummary = json.optString("replySummary", "Applied AI timeline edits."),
      applyFilter = enumValues<VideoFilter>().firstOrNull { it.name.equals(filterStr, ignoreCase = true) },
      applyEffect = enumValues<VideoEffect>().firstOrNull { it.name.equals(effectStr, ignoreCase = true) },
      applyTransition = enumValues<TransitionType>().firstOrNull { it.name.equals(transStr, ignoreCase = true) },
      addTextHeadline = headline,
      addSubtitles = subs,
      trimEachClipByMs = json.optLong("trimEachClipByMs", 0L).coerceIn(0L, 5000L),
      setSpeed = if (speedPct in 25..400) speedPct / 100f else null,
      setAspectRatio = enumValues<AspectRatio>().firstOrNull { it.name.equals(aspectStr, ignoreCase = true) },
      duckBgmVolume = if (bgmPct in 0..100) bgmPct / 100f else null
    )
  }

  fun parseCodeBridgeJson(raw: String): AiCodeBridgeAnalysis {
    val json = extractJsonObject(raw)
    val aspect = enumValues<AspectRatio>().firstOrNull { it.name.equals(json.optString("aspectRatio"), ignoreCase = true) }
      ?: AspectRatio.RATIO_16_9
    val scenesArr = json.optJSONArray("scenes") ?: JSONArray()
    val scenes = mutableListOf<GeneratedScenePlan>()
    for (i in 0 until scenesArr.length()) {
      val s = scenesArr.optJSONObject(i) ?: continue
      scenes.add(
        GeneratedScenePlan(
          sceneNumber = s.optInt("sceneNumber", i + 1),
          title = s.optString("title", "Sequence ${i + 1}").ifBlank { "Sequence ${i + 1}" },
          visualDescription = s.optString("visualDescription", ""),
          voiceoverScript = s.optString("voiceoverScript", ""),
          durationSec = s.optInt("durationSec", 5).coerceIn(2, 30),
          cameraMovement = s.optString("cameraMovement", "Static"),
          mood = s.optString("mood", "Modern"),
          visualTheme = s.optString("visualTheme", "CYBERPUNK"),
          headlineText = s.optString("headlineText", "")
        )
      )
    }
    return AiCodeBridgeAnalysis(
      title = json.optString("title", "Code Composition").ifBlank { "Code Composition" }.take(120),
      durationSec = json.optInt("durationSec", 15).coerceIn(3, 180),
      fps = json.optInt("fps", 30).let { if (it in listOf(24, 30, 60)) it else 30 },
      aspectRatio = aspect,
      headlineText = json.optString("headlineText", "Code Sequence"),
      scenes = scenes,
      notes = json.optString("notes", "Mapped composition to native MOTIONLAB AI tracks.")
    )
  }

  private fun parseRepairProposalJson(raw: String, originalCode: String): CodeRepairProposal {
    val json = try {
      extractJsonObject(raw)
    } catch (_: Exception) {
      return CodeRepairProposal(
        issueTitle = "AI Repair Suggestion",
        rootCause = "Review suggested changes below.",
        suggestedPatch = stripCodeFences(raw).ifBlank { originalCode },
        affectedLineNumbers = listOf(1),
        explanation = "Generated by active AI provider."
      )
    }
    val linesArr = json.optJSONArray("affectedLineNumbers")
    val lineNums = mutableListOf<Int>()
    if (linesArr != null) {
      for (i in 0 until linesArr.length()) {
        lineNums.add(linesArr.optInt(i, 1))
      }
    }
    return CodeRepairProposal(
      issueTitle = json.optString("issueTitle", "Diagnostic Findings"),
      rootCause = json.optString("rootCause", "Detected code structure or sandbox issue."),
      suggestedPatch = json.optString("suggestedPatch", originalCode).ifBlank { originalCode },
      affectedLineNumbers = if (lineNums.isEmpty()) listOf(1) else lineNums,
      explanation = json.optString("explanation", "Review and approve this patch before applying.")
    )
  }

  private fun extractJsonObject(raw: String): JSONObject {
    val cleaned = stripCodeFences(raw)
    val start = cleaned.indexOf('{')
    val end = cleaned.lastIndexOf('}')
    if (start < 0 || end <= start) {
      throw IllegalStateException("AI provider did not return valid JSON: ${cleaned.take(140)}")
    }
    return JSONObject(cleaned.substring(start, end + 1))
  }

  private fun stripCodeFences(raw: String): String {
    val trimmed = raw.trim()
    val fenceRegex = Regex("""```[a-zA-Z0-9_-]*\s*\n([\s\S]*?)```""")
    return fenceRegex.find(trimmed)?.groupValues?.getOrNull(1)?.trim() ?: trimmed
  }
}
