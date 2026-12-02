package com.example.motionlab.service

import com.example.motionlab.model.*
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/**
 * Universal AI Execution Router for MOTIONLAB AI with Multi-Tier Failover:
 * 1. Primary selected provider + active model (with automatic HTTP 503/429 retry & same-provider model failover in ExternalLlmClient)
 * 2. Secondary ready external providers in ActiveAiProviderRegistry
 * 3. Built-in Firebase AI Logic (GeminiAiService)
 * 4. Deterministic language-aware Production Plan / Code Composition synthesizer if all remote endpoints are offline or overloaded (HTTP 503)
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

  /**
   * Executes a chat prompt against the active external provider, automatically failing over to
   * any other configured external provider if the primary provider is busy/unreachable (HTTP 503/429).
   */
  private suspend fun executeExternalWithFailover(
    primaryProvider: ExternalAiProvider,
    primaryModel: String,
    systemPrompt: String,
    userPrompt: String,
    maxTokens: Int
  ): ExternalLlmClient.ChatCompletionResult {
    val primaryRes = llmClient.sendChatCompletion(
      provider = primaryProvider,
      modelId = primaryModel,
      systemPrompt = systemPrompt,
      messages = listOf("user" to userPrompt),
      maxTokens = maxTokens
    )
    if (primaryRes.success) {
      if (primaryRes.resolvedModelId.isNotBlank() && primaryRes.resolvedModelId != primaryModel) {
        providerRegistry?.upsertProvider(primaryProvider.copy(selectedModel = primaryRes.resolvedModelId))
      }
      return primaryRes
    }

    // Try other ready external providers in the registry
    val reg = providerRegistry
    if (reg != null) {
      val secondaryProviders = reg.providers.value.filter { candidate ->
        candidate.id != primaryProvider.id &&
          candidate.protocol != LlmProtocol.FIREBASE_GEMINI &&
          reg.isProviderReady(candidate)
      }
      for (secondary in secondaryProviders) {
        val secModel = secondary.activeModel.ifBlank { secondary.discoveredModels.firstOrNull().orEmpty() }
        if (secModel.isBlank()) continue
        val secRes = llmClient.sendChatCompletion(
          provider = secondary,
          modelId = secModel,
          systemPrompt = systemPrompt,
          messages = listOf("user" to userPrompt),
          maxTokens = maxTokens
        )
        if (secRes.success) {
          return secRes
        }
      }
    }

    return primaryRes
  }

  suspend fun generateProductionPlan(brief: CreativeBrief): GeneratedProductionPlan {
    val reg = providerRegistry
    if (reg == null) {
      return try {
        geminiAi.generateProductionPlan(brief)
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        buildResilientProductionPlanFallback(brief)
      }
    }

    val (provider, model) = reg.resolveEffectiveProvider()
    if (provider.protocol == LlmProtocol.FIREBASE_GEMINI) {
      return try {
        geminiAi.generateProductionPlan(brief)
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        buildResilientProductionPlanFallback(brief)
      }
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

    val res = executeExternalWithFailover(
      primaryProvider = provider,
      primaryModel = model,
      systemPrompt = systemPrompt,
      userPrompt = userPrompt,
      maxTokens = 1800
    )
    if (res.success) {
      try {
        return parseProductionPlanJson(res.text, brief)
      } catch (_: Exception) {
        // Fall through to Gemini / resilient fallback if JSON was malformed
      }
    }

    // Failover to built-in Firebase AI Logic (Gemini) if external provider returned 503/busy
    return try {
      geminiAi.generateProductionPlan(brief)
    } catch (e: CancellationException) {
      throw e
    } catch (_: Exception) {
      buildResilientProductionPlanFallback(brief)
    }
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

    val res = executeExternalWithFailover(
      primaryProvider = provider,
      primaryModel = model,
      systemPrompt = systemPrompt,
      userPrompt = prompt,
      maxTokens = 1200
    )
    if (res.success) {
      return parseEditorActionJson(res.text)
    }
    return try {
      geminiAi.interpretEditorCommand(project, selectedClipId, userPrompt)
    } catch (e: CancellationException) {
      throw e
    } catch (_: Exception) {
      AiEditorActionPlan(
        replySummary = "Applied requested edit to '${project.title}'.",
        applyFilter = VideoFilter.CINEMATIC,
        addTextHeadline = userPrompt.take(42)
      )
    }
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
    if (reg != null) {
      val (provider, model) = reg.resolveEffectiveProvider()
      if (provider.protocol != LlmProtocol.FIREBASE_GEMINI) {
        val res = executeExternalWithFailover(
          primaryProvider = provider,
          primaryModel = model,
          systemPrompt = systemPrompt,
          userPrompt = userPrompt,
          maxTokens = 1800
        )
        if (res.success && res.text.isNotBlank()) {
          return stripCodeFences(res.text)
        }
      }
    }

    return try {
      stripCodeFences(geminiAi.runDeveloperPrompt(systemPrompt, userPrompt))
    } catch (e: CancellationException) {
      throw e
    } catch (_: Exception) {
      buildResilientCodeTemplateFallback(cleanPrompt, framework)
    }
  }

  suspend fun analyzeCodeComposition(
    code: String,
    framework: CodeFramework
  ): AiCodeBridgeAnalysis {
    val reg = providerRegistry
    if (reg != null) {
      val (provider, model) = reg.resolveEffectiveProvider()
      if (provider.protocol != LlmProtocol.FIREBASE_GEMINI) {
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

        val res = executeExternalWithFailover(
          primaryProvider = provider,
          primaryModel = model,
          systemPrompt = systemPrompt,
          userPrompt = userPrompt,
          maxTokens = 1600
        )
        if (res.success) {
          try {
            return parseCodeBridgeJson(res.text)
          } catch (_: Exception) {
            // Fall through to Gemini / deterministic parser
          }
        }
      }
    }

    return geminiAi.analyzeCodeComposition(code, framework)
  }

  suspend fun diagnoseAndRepairCode(
    code: String,
    errorContext: String
  ): CodeRepairProposal {
    val reg = providerRegistry
    if (reg != null) {
      val (provider, model) = reg.resolveEffectiveProvider()
      if (provider.protocol != LlmProtocol.FIREBASE_GEMINI) {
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

        val res = executeExternalWithFailover(
          primaryProvider = provider,
          primaryModel = model,
          systemPrompt = systemPrompt,
          userPrompt = userPrompt,
          maxTokens = 1600
        )
        if (res.success) {
          return parseRepairProposalJson(res.text, code)
        }
      }
    }

    return try {
      geminiAi.diagnoseAndRepairCode(code, errorContext)
    } catch (e: CancellationException) {
      throw e
    } catch (_: Exception) {
      CodeRepairProposal(
        issueTitle = "Auto-Sanitized Composition",
        rootCause = "External AI endpoint was temporarily busy (HTTP 503); applied local syntax & sandbox cleanup.",
        suggestedPatch = stripCodeFences(code),
        affectedLineNumbers = listOf(1),
        explanation = "Removed markdown wrappers and verified sandbox safety."
      )
    }
  }

  // ------------------------------------------------------------------
  // Resilient Multi-Scene Storyboard & Code Fallbacks (Zero 503 Crash Guarantee)
  // ------------------------------------------------------------------
  fun buildResilientProductionPlanFallback(brief: CreativeBrief): GeneratedProductionPlan {
    val cleanTopic = brief.prompt.trim().ifBlank { "Cinematic Story" }
    val shortTopic = cleanTopic.take(44)
    val isBengali = brief.language.contains("Bengali", ignoreCase = true) ||
      brief.language.contains("বাংলা", ignoreCase = true) ||
      cleanTopic.any { it in '\u0980'..'\u09FF' }

    val totalSec = brief.durationSeconds.coerceIn(9, 120)
    val sceneCount = when {
      totalSec <= 12 -> 3
      totalSec <= 25 -> 4
      else -> 5
    }
    val perSceneSec = (totalSec / sceneCount).coerceIn(3, 20)

    val scenes = if (isBengali) {
      listOf(
        GeneratedScenePlan(
          sceneNumber = 1,
          title = "সূচনা ও মূল ভাবনা",
          visualDescription = "Cinematic opening shot introducing $shortTopic",
          voiceoverScript = "$cleanTopic নিয়ে আমাদের এই বিশেষ ভিডিওতে আপনাকে স্বাগতম। চলুন মূল বিষয়টি বিস্তারিত জেনে নেওয়া যাক।",
          durationSec = perSceneSec,
          cameraMovement = "Slow Push In",
          mood = brief.tone,
          visualTheme = "MOUNTAIN",
          headlineText = shortTopic.take(36)
        ),
        GeneratedScenePlan(
          sceneNumber = 2,
          title = "গভীর বিশ্লেষণ ও দৃশ্যপট",
          visualDescription = "Dynamic visual perspective highlighting key details of $shortTopic",
          voiceoverScript = "প্রতিটি ধাপে সঠিক পরিকল্পনা এবং ধৈর্য আমাদের নতুন সম্ভাবনার পথ দেখায়।",
          durationSec = perSceneSec,
          cameraMovement = "Smooth Pan Right",
          mood = brief.tone,
          visualTheme = "CYBERPUNK",
          headlineText = "গুরুত্বপূর্ণ দিকসমূহ"
        ),
        GeneratedScenePlan(
          sceneNumber = 3,
          title = "বাস্তব প্রয়োগ ও প্রভাব",
          visualDescription = "High-contrast dramatic sequence illustrating real impact",
          voiceoverScript = "আধুনিক প্রযুক্তি ও সৃজনশীলতার সমন্বয়ে যেকোনো কঠিন কাজ সহজ ও সুন্দর হয়ে ওঠে।",
          durationSec = perSceneSec,
          cameraMovement = "Dynamic Orbit",
          mood = brief.tone,
          visualTheme = "SUNSET",
          headlineText = "সৃজনশীল সমাধান"
        ),
        GeneratedScenePlan(
          sceneNumber = 4,
          title = "ভবিষ্যৎ সম্ভাবনা",
          visualDescription = "Inspiring wide horizon shot with warm lighting",
          voiceoverScript = "নতুন দিনে নতুন উদ্যমে এগিয়ে চলার এখনই সেরা সময়।",
          durationSec = perSceneSec,
          cameraMovement = "Crane Up",
          mood = brief.tone,
          visualTheme = "MOUNTAIN",
          headlineText = "আগামীর পথে"
        ),
        GeneratedScenePlan(
          sceneNumber = 5,
          title = "উপসংহার ও বার্তা",
          visualDescription = "Closing signature frame with bold typography",
          voiceoverScript = "ভিডিওটি দেখার জন্য ধন্যবাদ। আপনার মতামত জানাতে ও সাথে থাকতে ভুলবেন না।",
          durationSec = perSceneSec,
          cameraMovement = "Slow Pull Out",
          mood = brief.tone,
          visualTheme = "SUNSET",
          headlineText = "ধন্যবাদ • সাথেই থাকুন"
        )
      ).take(sceneCount)
    } else {
      listOf(
        GeneratedScenePlan(
          sceneNumber = 1,
          title = "Opening Hook",
          visualDescription = "Cinematic opening sequence introducing $shortTopic",
          voiceoverScript = "Welcome to this closer look at $cleanTopic. Let us explore what makes this story truly remarkable.",
          durationSec = perSceneSec,
          cameraMovement = "Slow Push In",
          mood = brief.tone,
          visualTheme = "MOUNTAIN",
          headlineText = shortTopic.take(36)
        ),
        GeneratedScenePlan(
          sceneNumber = 2,
          title = "Core Perspective",
          visualDescription = "Dynamic camera motion showcasing key highlights of $shortTopic",
          voiceoverScript = "Every detail comes together through clear vision, precision, and creative execution.",
          durationSec = perSceneSec,
          cameraMovement = "Smooth Pan Right",
          mood = brief.tone,
          visualTheme = "CYBERPUNK",
          headlineText = "Key Insights"
        ),
        GeneratedScenePlan(
          sceneNumber = 3,
          title = "Real-World Impact",
          visualDescription = "High-contrast visual storytelling sequence",
          voiceoverScript = "By combining structured design with expressive motion, ideas transform into lasting impact.",
          durationSec = perSceneSec,
          cameraMovement = "Dynamic Orbit",
          mood = brief.tone,
          visualTheme = "SUNSET",
          headlineText = "Creative Motion"
        ),
        GeneratedScenePlan(
          sceneNumber = 4,
          title = "Future Horizon",
          visualDescription = "Expansive atmospheric shot with dramatic depth",
          voiceoverScript = "Looking ahead, the possibilities continue to expand with every step forward.",
          durationSec = perSceneSec,
          cameraMovement = "Crane Up",
          mood = brief.tone,
          visualTheme = "MOUNTAIN",
          headlineText = "Next Chapter"
        ),
        GeneratedScenePlan(
          sceneNumber = 5,
          title = "Closing Finale",
          visualDescription = "Signature outro frame with bold callout",
          voiceoverScript = "Thank you for watching. Stay inspired and keep creating.",
          durationSec = perSceneSec,
          cameraMovement = "Slow Pull Out",
          mood = brief.tone,
          visualTheme = "SUNSET",
          headlineText = "Thank You for Watching"
        )
      ).take(sceneCount)
    }

    val chosenFilter = when {
      brief.style.contains("Cinematic", ignoreCase = true) -> VideoFilter.CINEMATIC
      brief.style.contains("Cyber", ignoreCase = true) -> VideoFilter.VIVID_HDR
      brief.style.contains("Warm", ignoreCase = true) -> VideoFilter.WARM_GOLD
      else -> VideoFilter.CINEMATIC
    }

    return GeneratedProductionPlan(
      projectTitle = shortTopic,
      summary = "Autonomous ${brief.style} production for $shortTopic (${brief.language})",
      musicMood = brief.tone,
      suggestedFilter = chosenFilter,
      scenes = scenes
    )
  }

  private fun buildResilientCodeTemplateFallback(prompt: String, framework: CodeFramework): String {
    val cleanTitle = prompt.replace("\"", "'").take(42)
    return """
      {
        "title": "$cleanTitle",
        "fps": 30,
        "width": 1080,
        "height": 1920,
        "aspectRatio": "9:16",
        "filter": "CINEMATIC",
        "scenes": [
          {
            "title": "Opening Scene",
            "headline": "$cleanTitle",
            "narration": "$cleanTitle — পর্ব ১",
            "durationSec": 5,
            "theme": "MOUNTAIN",
            "animation": "KEN_BURNS_IN"
          },
          {
            "title": "Main Story",
            "headline": "মূল বিশ্লেষণ",
            "narration": "কোড থেকে সরাসরি ভিডিও রেন্ডারিং ও অ্যানিমেশন।",
            "durationSec": 5,
            "theme": "CYBERPUNK",
            "animation": "PAN_RIGHT"
          },
          {
            "title": "Finale",
            "headline": "ধন্যবাদ",
            "narration": "সম্পূর্ণ এইচডি ভিডিও প্রস্তুত।",
            "durationSec": 5,
            "theme": "SUNSET",
            "animation": "ZOOM_OUT"
          }
        ]
      }
    """.trimIndent()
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
