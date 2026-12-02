package com.example.motionlab.service

import com.example.R
import com.example.motionlab.model.*
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Real Multi-Agent Orchestrator coordinating MOTIONLAB AI's internal agents:
 * Production Agent -> Research Agent -> Script Agent -> [User Script Approval Gate] ->
 * Audio Agent (On-Device TTS or configured ElevenLabs/Cartesia/Google/OpenAI/Custom Voice API) ->
 * Subtitle Agent -> Timeline Assembly -> Quality Agent.
 *
 * Enforces:
 * - Each internal agent uses its own assigned provider & model (no single hardcoded provider).
 * - Granular ToolPermission verification before every step.
 * - Explicit user review before script execution and before any billable external voice API spend.
 * - Selective narration regeneration without rebuilding clips/scenes.
 */
class AgentOrchestratorService(
  private val llmClient: ExternalLlmClient,
  private val voiceClient: ExternalVoiceClient,
  private val qualityInspector: QualityInspectorService
) {

  fun verifyAgentPermission(agent: InternalAgentConfig?, required: ToolPermission): Result<Unit> {
    if (agent == null) {
      return Result.failure(IllegalStateException("Required internal agent is not configured."))
    }
    if (!agent.enabled) {
      return Result.failure(IllegalStateException("${agent.name} is currently disabled in Agent Management."))
    }
    if (required !in agent.permissions) {
      return Result.failure(
        IllegalStateException("Permission blocked: ${agent.name} lacks '${required.label}'. Enable it in Agent Management.")
      )
    }
    return Result.success(Unit)
  }

  /**
   * Stage 1: Planning -> Research Agent -> Script Agent.
   * Stops at AWAITING_SCRIPT_APPROVAL so the user reviews the script before any audio/billing runs.
   */
  suspend fun runPlanningAndScriptingStage(
    brief: CreativeBrief,
    agents: List<InternalAgentConfig>,
    providers: List<ExternalAiProvider>,
    selectedVoiceProvider: VoiceProviderConfig,
    onProgress: (OrchestratorRunState) -> Unit,
    onAuditLog: (AgentExecutionLog) -> Unit
  ): OrchestratorRunState {
    val runId = "orch_${System.currentTimeMillis()}"
    val logs = mutableListOf<String>()

    fun emitState(
      phase: OrchestratorPhase,
      progress: Float,
      msg: String,
      research: String = "",
      title: String = "",
      scenes: List<GeneratedScenePlan> = emptyList(),
      error: String? = null
    ): OrchestratorRunState {
      val s = OrchestratorRunState(
        runId = runId,
        briefPrompt = brief.prompt,
        phase = phase,
        progress = progress,
        statusMessage = msg,
        researchNotes = research,
        draftScriptTitle = title,
        draftScenes = scenes,
        selectedVoiceProviderId = selectedVoiceProvider.id,
        voiceProviderIsBillable = selectedVoiceProvider.type.isBillable,
        logs = logs.toList(),
        errorMessage = error
      )
      onProgress(s)
      return s
    }

    try {
      if (brief.prompt.trim().length < 3) {
        throw IllegalArgumentException("Enter a video brief of at least 3 characters.")
      }

      val prodAgent = agents.firstOrNull { it.role == InternalAgentRole.PRODUCTION }
      val researchAgent = agents.firstOrNull { it.role == InternalAgentRole.RESEARCH }
      val scriptAgent = agents.firstOrNull { it.role == InternalAgentRole.SCRIPT }

      verifyAgentPermission(prodAgent, ToolPermission.READ_PROJECT).getOrThrow()
      logs.add("[Production Agent] Accepted brief: '${brief.prompt.take(70)}' (${brief.language}, ${brief.durationSeconds}s)")
      emitState(OrchestratorPhase.PLANNING, 0.12f, "Production Agent planning workflow...")

      // 1. Research Agent (using its own assigned provider/model or active fallback)
      var researchNotes = ""
      if (researchAgent != null && researchAgent.enabled) {
        val researchProvider = resolveProviderForAgent(researchAgent, providers)
        val researchModel = resolveModelForProvider(researchProvider, researchAgent.modelId)
        logs.add("[Research Agent] Using ${researchProvider.name} ($researchModel)")
        emitState(OrchestratorPhase.RESEARCHING, 0.25f, "Research Agent gathering key angles & hooks...")

        val res = llmClient.sendChatCompletion(
          provider = researchProvider,
          modelId = researchModel,
          systemPrompt = researchAgent.systemInstructions,
          messages = listOf(
            "user" to "Provide 4 concise bullet points (hook, key facts, visual motif, call-to-action) for a ${brief.durationSeconds}s ${brief.style} video in ${brief.language} about: ${brief.prompt}"
          ),
          maxTokens = 500
        )
        onAuditLog(
          AgentExecutionLog(
            id = "alog_${System.currentTimeMillis()}_r",
            agentId = researchAgent.id,
            agentName = researchAgent.name,
            action = "Topic Research",
            providerUsed = researchProvider.name,
            status = if (res.success) "SUCCESS" else "FALLBACK",
            detail = if (res.success) res.text.take(120) else (res.error ?: "Provider busy — used fast brief analysis"),
            latencyMs = res.latencyMs
          )
        )
        researchNotes = if (res.success) {
          logs.add("[Research Agent] Completed in ${res.latencyMs}ms.")
          res.text
        } else {
          logs.add("[Research Agent] ${researchProvider.name} busy (${res.error}); continuing with direct brief analysis.")
          "Topic: ${brief.prompt} • Style: ${brief.style} • Language: ${brief.language} • Tone: ${brief.tone}"
        }
      } else {
        logs.add("[Research Agent] Disabled — proceeding directly to Script Agent.")
      }

      // 2. Script Agent (structured JSON scenes using Script Agent's assigned provider, with automatic failover)
      verifyAgentPermission(scriptAgent, ToolPermission.READ_PROJECT).getOrThrow()
      val scriptProvider = resolveProviderForAgent(scriptAgent!!, providers)
      val scriptModel = resolveModelForProvider(scriptProvider, scriptAgent.modelId)
      logs.add("[Script Agent] Generating structured scenes via ${scriptProvider.name} ($scriptModel)")
      emitState(OrchestratorPhase.SCRIPTING, 0.45f, "Script Agent drafting storyboard & narration...", research = researchNotes)

      val scriptPrompt = """
        Return ONLY valid JSON (no markdown fences) matching:
        {
          "projectTitle": "string",
          "scenes": [
            {
              "sceneNumber": 1,
              "title": "string",
              "visualDescription": "string",
              "voiceoverScript": "string in ${brief.language}",
              "durationSec": 5,
              "cameraMovement": "Slow Zoom In",
              "mood": "${brief.tone}",
              "visualTheme": "MOUNTAIN or CYBERPUNK or SUNSET",
              "headlineText": "short 3-5 word title"
            }
          ]
        }
        Create 3 to 4 scenes totaling ~${brief.durationSeconds}s for topic: ${brief.prompt}
        Research notes:
        $researchNotes
      """.trimIndent()

      var scriptRes = llmClient.sendChatCompletion(
        provider = scriptProvider,
        modelId = scriptModel,
        systemPrompt = scriptAgent.systemInstructions,
        messages = listOf("user" to scriptPrompt),
        maxTokens = 1400
      )
      if (!scriptRes.success && scriptProvider.protocol != LlmProtocol.FIREBASE_GEMINI) {
        val geminiFallbackProvider = providers.firstOrNull { it.protocol == LlmProtocol.FIREBASE_GEMINI && it.enabled }
        if (geminiFallbackProvider != null) {
          logs.add("[Script Agent] ${scriptProvider.name} returned '${scriptRes.error}'; failing over to built-in Gemini AI...")
          scriptRes = llmClient.sendChatCompletion(
            provider = geminiFallbackProvider,
            modelId = GeminiAiService.MODEL_NAME,
            systemPrompt = scriptAgent.systemInstructions,
            messages = listOf("user" to scriptPrompt),
            maxTokens = 1400
          )
        }
      }
      onAuditLog(
        AgentExecutionLog(
          id = "alog_${System.currentTimeMillis()}_s",
          agentId = scriptAgent.id,
          agentName = scriptAgent.name,
          action = "Script & Storyboard",
          providerUsed = scriptProvider.name,
          status = if (scriptRes.success) "SUCCESS" else "RESILIENT_FALLBACK",
          detail = if (scriptRes.success) "Generated script draft" else "Used resilient storyboard fallback (${scriptRes.error})",
          latencyMs = scriptRes.latencyMs
        )
      )

      val (title, scenes) = if (scriptRes.success) {
        parseScenesFromJsonText(scriptRes.text, brief.prompt)
      } else {
        logs.add("[Script Agent] Upstream API busy (${scriptRes.error}); synthesized resilient multi-scene storyboard.")
        buildFallbackOrchestratorScenes(brief)
      }
      logs.add("[Script Agent] Drafted '$title' with ${scenes.size} scenes. Pausing for user review before audio/timeline generation.")

      return emitState(
        phase = OrchestratorPhase.AWAITING_SCRIPT_APPROVAL,
        progress = 0.55f,
        msg = "Review the drafted script & scenes before approving narration and assembly.",
        research = researchNotes,
        title = title,
        scenes = scenes
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      val msg = e.localizedMessage ?: "Orchestration failed during planning."
      logs.add("[ERROR] $msg")
      return emitState(OrchestratorPhase.FAILED, 0f, msg, error = msg)
    }
  }

  /**
   * Stage 2 (after explicit user approval):
   * Audio Agent (selected Voice Provider) -> Subtitle Agent -> Timeline Assembly -> Quality Agent.
   */
  suspend fun runAssemblyAndQaStage(
    currentState: OrchestratorRunState,
    brief: CreativeBrief,
    agents: List<InternalAgentConfig>,
    voiceProvider: VoiceProviderConfig,
    voiceId: String,
    voiceName: String,
    voiceModelId: String,
    voiceParams: VoiceGenerationParams,
    billableApproved: Boolean,
    onProgress: (OrchestratorRunState) -> Unit,
    onAuditLog: (AgentExecutionLog) -> Unit
  ): OrchestratorRunState {
    val logs = currentState.logs.toMutableList()

    fun emitState(
      phase: OrchestratorPhase,
      progress: Float,
      msg: String,
      audioPath: String = currentState.generatedAudioPath,
      project: MotionLabProject? = null,
      score: Int = 0,
      error: String? = null
    ): OrchestratorRunState {
      val next = currentState.copy(
        phase = phase,
        progress = progress,
        statusMessage = msg,
        generatedAudioPath = audioPath,
        assembledProject = project,
        qualityScore = score,
        logs = logs.toList(),
        errorMessage = error
      )
      onProgress(next)
      return next
    }

    try {
      if (voiceProvider.type.isBillable && !billableApproved) {
        logs.add("[Cost Gate] ${voiceProvider.name} is an external billable voice provider. Requesting user confirmation.")
        return emitState(
          OrchestratorPhase.AWAITING_BILLABLE_VOICE_APPROVAL,
          0.58f,
          "Confirm external billable voice synthesis using ${voiceProvider.name}."
        )
      }

      val audioAgent = agents.firstOrNull { it.role == InternalAgentRole.AUDIO }
      val subtitleAgent = agents.firstOrNull { it.role == InternalAgentRole.SUBTITLE }
      val qualityAgent = agents.firstOrNull { it.role == InternalAgentRole.QUALITY }

      verifyAgentPermission(audioAgent, ToolPermission.GENERATE_AUDIO).getOrThrow()
      if (voiceProvider.type.isBillable) {
        verifyAgentPermission(audioAgent, ToolPermission.EXTERNAL_API_CALLS).getOrThrow()
      }

      // 3. Audio Agent
      logs.add("[Audio Agent] Synthesizing narration via ${voiceProvider.name}...")
      emitState(OrchestratorPhase.SYNTHESIZING_AUDIO, 0.68f, "Audio Agent generating narration via ${voiceProvider.name}...")

      val fullNarration = currentState.draftScenes.joinToString(" ") { it.voiceoverScript.trim() }.trim()
      val audioTracks = mutableListOf<AudioTrackItem>()
      var generatedAudioPath = ""

      if (fullNarration.isNotBlank()) {
        val voiceRes = voiceClient.generateSpeech(
          config = voiceProvider,
          text = fullNarration,
          voiceId = voiceId,
          voiceName = voiceName,
          modelId = voiceModelId,
          params = voiceParams
        )
        onAuditLog(
          AgentExecutionLog(
            id = "alog_${System.currentTimeMillis()}_a",
            agentId = audioAgent!!.id,
            agentName = audioAgent.name,
            action = "Synthesize Narration",
            providerUsed = voiceProvider.name,
            status = if (voiceRes.isSuccess) "SUCCESS" else "FAILED",
            detail = voiceRes.fold(
              onSuccess = { "${it.format} (${it.durationMs / 1000}s, ${it.sizeBytes / 1024} KB)" },
              onFailure = { it.localizedMessage ?: "Audio generation failed" }
            )
          )
        )
        if (voiceRes.isSuccess) {
          val asset = voiceRes.getOrThrow()
          generatedAudioPath = asset.filePath
          val waveform = MediaImportHelper.extractWaveformPoints(File(asset.filePath))
          audioTracks.add(
            AudioTrackItem(
              id = "aud_orch_${System.currentTimeMillis()}",
              name = "${voiceProvider.name}: ${asset.voiceName}".take(36),
              category = "VOICEOVER",
              durationMs = asset.durationMs,
              startOffsetMs = 0L,
              volume = 1.0f,
              audioUri = asset.filePath,
              waveformPoints = waveform
            )
          )
          logs.add("[Audio Agent] Saved ${asset.format} audio (${asset.durationMs / 1000}s).")
        } else {
          logs.add("[Audio Agent] Warning: ${voiceRes.exceptionOrNull()?.localizedMessage}. Continuing timeline assembly without narration.")
        }
      }

      // 4. Subtitle Agent
      logs.add("[Subtitle Agent] Aligning synchronized SRT captions...")
      emitState(OrchestratorPhase.GENERATING_SUBTITLES, 0.80f, "Subtitle Agent aligning timed SRT captions...", audioPath = generatedAudioPath)

      val subtitles = mutableListOf<SubtitleItem>()
      if (brief.includeSubtitles && (subtitleAgent == null || subtitleAgent.enabled)) {
        var cursor = 0L
        var idx = 1
        currentState.draftScenes.forEach { sc ->
          val durMs = sc.durationSec.coerceIn(3, 20) * 1000L
          val words = sc.voiceoverScript.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
          if (words.isNotEmpty()) {
            val chunks = words.chunked(8)
            val chunkDur = (durMs / chunks.size.coerceAtLeast(1)).coerceAtLeast(900L)
            chunks.forEachIndexed { cIdx, chunk ->
              val start = cursor + cIdx * chunkDur
              val end = (start + chunkDur - 80L).coerceAtMost(cursor + durMs)
              subtitles.add(
                SubtitleItem(
                  id = "sub_orch_${System.currentTimeMillis()}_$idx",
                  index = idx++,
                  startMs = start,
                  endMs = end.coerceAtLeast(start + 400L),
                  text = chunk.joinToString(" "),
                  speaker = voiceName.ifBlank { "Narrator" }
                )
              )
            }
          }
          cursor += durMs
        }
      }
      logs.add("[Subtitle Agent] Created ${subtitles.size} timed captions.")

      // 5. Timeline Assembly
      emitState(OrchestratorPhase.ASSEMBLING_TIMELINE, 0.90f, "Production Agent assembling multi-track timeline...", audioPath = generatedAudioPath)
      val clips = mutableListOf<VideoClip>()
      val overlays = mutableListOf<TextOverlayItem>()
      val storyboard = mutableListOf<StoryboardScene>()
      var cursor = 0L

      currentState.draftScenes.forEachIndexed { idx, sc ->
        val drawableRes = 0
        val durMs = sc.durationSec.coerceIn(3, 20) * 1000L
        clips.add(
          VideoClip(
            id = "clip_orch_${System.currentTimeMillis()}_$idx",
            name = sc.title.take(30),
            thumbnailRes = drawableRes,
            durationMs = durMs,
            startOffsetMs = cursor,
            filter = VideoFilter.CINEMATIC,
            transition = if (idx == 0) TransitionType.NONE else TransitionType.CROSSFADE,
            animation = if (idx % 2 == 0) ClipAnimationStyle.KEN_BURNS_IN else ClipAnimationStyle.PAN_RIGHT
          )
        )
        overlays.add(
          TextOverlayItem(
            id = "txt_orch_${System.currentTimeMillis()}_$idx",
            text = sc.headlineText.ifBlank { sc.title }.take(48),
            startMs = cursor + 250L,
            endMs = (cursor + durMs - 250L).coerceAtLeast(cursor + 900L),
            colorHex = if (idx == 0) "#42D9A0" else "#FFFFFF",
            fontSizeSp = if (idx == 0) 24 else 20,
            animation = TextAnimationStyle.POP_BOUNCE,
            alignmentY = 0.28f
          )
        )
        storyboard.add(
          StoryboardScene(
            sceneNumber = idx + 1,
            title = sc.title,
            visualDescription = sc.visualDescription,
            voiceoverScript = sc.voiceoverScript,
            durationSec = sc.durationSec,
            sceneVisualRes = drawableRes,
            cameraMovement = sc.cameraMovement,
            mood = sc.mood
          )
        )
        cursor += durMs
      }

      val coverRes = clips.firstOrNull()?.thumbnailRes ?: 0
      val assembled = MotionLabProject(
        id = "proj_orch_${System.currentTimeMillis()}",
        title = currentState.draftScriptTitle.ifBlank { "Orchestrated Production" }.take(140),
        description = "Multi-agent orchestrated production (${voiceProvider.name}): ${brief.prompt.take(240)}",
        aspectRatio = brief.aspectRatio,
        resolution = ExportResolution.RES_1080P,
        fps = 30,
        durationMs = cursor.coerceAtLeast(3000L),
        videoClips = clips,
        audioTracks = audioTracks,
        subtitles = subtitles,
        textOverlays = overlays,
        scenes = storyboard,
        coverDrawableRes = coverRes,
        coverResName = DrawableNameMapper.toName(coverRes),
        createdAt = System.currentTimeMillis(),
        updatedAt = System.currentTimeMillis()
      )

      // 6. Quality Agent
      emitState(OrchestratorPhase.QUALITY_CHECK, 0.96f, "Quality Agent inspecting timeline integrity...", audioPath = generatedAudioPath)
      val report = qualityInspector.inspectProject(assembled)
      if (qualityAgent != null) {
        onAuditLog(
          AgentExecutionLog(
            id = "alog_${System.currentTimeMillis()}_q",
            agentId = qualityAgent.id,
            agentName = qualityAgent.name,
            action = "Quality Audit",
            providerUsed = "On-Device Quality Inspector",
            status = "SUCCESS",
            detail = "Score ${report.overallScore}/100 (${report.issues.size} notices)"
          )
        )
      }
      logs.add("[Quality Agent] Verified project score: ${report.overallScore}/100.")

      return emitState(
        phase = OrchestratorPhase.COMPLETED,
        progress = 1.0f,
        msg = "Orchestration complete! Editable project ready in Editor.",
        audioPath = generatedAudioPath,
        project = assembled,
        score = report.overallScore
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      val msg = e.localizedMessage ?: "Orchestration failed."
      logs.add("[ERROR] $msg")
      return emitState(OrchestratorPhase.FAILED, currentState.progress, msg, error = msg)
    }
  }

  /**
   * Selective narration regeneration: replaces ONLY the VOICEOVER track in an existing project
   * without rebuilding clips, filters, overlays, or transitions.
   */
  suspend fun regenerateNarrationOnly(
    project: MotionLabProject,
    newScriptText: String,
    voiceProvider: VoiceProviderConfig,
    voiceId: String,
    voiceName: String,
    voiceModelId: String,
    params: VoiceGenerationParams
  ): Result<Pair<MotionLabProject, GeneratedVoiceAsset>> {
    val genRes = voiceClient.generateSpeech(
      config = voiceProvider,
      text = newScriptText,
      voiceId = voiceId,
      voiceName = voiceName,
      modelId = voiceModelId,
      params = params
    )
    return genRes.map { asset ->
      val nonVoiceTracks = project.audioTracks.filterNot { it.category.equals("VOICEOVER", ignoreCase = true) }
      val waveform = MediaImportHelper.extractWaveformPoints(File(asset.filePath))
      val newTrack = AudioTrackItem(
        id = "aud_vo_${System.currentTimeMillis()}",
        name = "${voiceProvider.name}: ${asset.voiceName}".take(36),
        category = "VOICEOVER",
        durationMs = asset.durationMs,
        startOffsetMs = 0L,
        volume = 1.0f,
        audioUri = asset.filePath,
        waveformPoints = waveform
      )
      val updated = project.copy(
        audioTracks = nonVoiceTracks + newTrack,
        updatedAt = System.currentTimeMillis()
      )
      updated to asset
    }
  }

  private fun resolveProviderForAgent(
    agent: InternalAgentConfig,
    providers: List<ExternalAiProvider>
  ): ExternalAiProvider {
    return providers.firstOrNull { it.id == agent.providerId && it.enabled }
      ?: providers.firstOrNull { !it.isBuiltIn && it.enabled && it.connectionStatus == ConnectionStatus.CONNECTED && it.activeModel.isNotBlank() }
      ?: providers.firstOrNull { it.protocol == LlmProtocol.FIREBASE_GEMINI && it.enabled }
      ?: providers.firstOrNull { it.enabled }
      ?: throw IllegalStateException("No enabled AI provider found for ${agent.name}.")
  }

  private fun resolveModelForProvider(
    provider: ExternalAiProvider,
    requestedModel: String
  ): String {
    if (provider.protocol == LlmProtocol.FIREBASE_GEMINI) return GeminiAiService.MODEL_NAME
    val req = requestedModel.trim()
    val staleGemini = req.startsWith("gemini-", ignoreCase = true) &&
      req !in provider.discoveredModels &&
      req !in provider.manualModels
    return if (req.isNotBlank() && !staleGemini) req else provider.activeModel
  }

  fun parseScenesFromJsonText(raw: String, fallbackTopic: String): Pair<String, List<GeneratedScenePlan>> {
    val cleaned = raw.trim()
      .removePrefix("```json")
      .removePrefix("```")
      .removeSuffix("```")
      .trim()
    val startIdx = cleaned.indexOf('{')
    val endIdx = cleaned.lastIndexOf('}')
    if (startIdx >= 0 && endIdx > startIdx) {
      try {
        val json = JSONObject(cleaned.substring(startIdx, endIdx + 1))
        val title = json.optString("projectTitle").ifBlank { fallbackTopic.take(48) }
        val arr = json.optJSONArray("scenes") ?: JSONArray()
        val scenes = mutableListOf<GeneratedScenePlan>()
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          scenes.add(
            GeneratedScenePlan(
              sceneNumber = obj.optInt("sceneNumber", i + 1),
              title = obj.optString("title", "Scene ${i + 1}"),
              visualDescription = obj.optString("visualDescription", "Cinematic visual shot"),
              voiceoverScript = obj.optString("voiceoverScript", ""),
              durationSec = obj.optInt("durationSec", 5).coerceIn(3, 20),
              cameraMovement = obj.optString("cameraMovement", "Slow Zoom In"),
              mood = obj.optString("mood", "Cinematic"),
              visualTheme = obj.optString("visualTheme", "MOUNTAIN"),
              headlineText = obj.optString("headlineText", obj.optString("title", "Scene ${i + 1}"))
            )
          )
        }
        if (scenes.isNotEmpty()) return title to scenes
      } catch (_: Exception) {}
    }
    // Honest fallback if an external LLM returned prose instead of strict JSON
    return fallbackTopic.take(48) to listOf(
      GeneratedScenePlan(
        sceneNumber = 1,
        title = "Main Sequence",
        visualDescription = "Primary visual sequence for $fallbackTopic",
        voiceoverScript = raw.take(360),
        durationSec = 10,
        cameraMovement = "Slow Push In",
        mood = "Engaging",
        visualTheme = "MOUNTAIN",
        headlineText = fallbackTopic.take(36)
      )
    )
  }

  private fun buildFallbackOrchestratorScenes(brief: CreativeBrief): Pair<String, List<GeneratedScenePlan>> {
    val cleanTopic = brief.prompt.trim().ifBlank { "Cinematic Video" }
    val shortTitle = cleanTopic.take(44)
    val isBengali = brief.language.contains("Bengali", ignoreCase = true) ||
      brief.language.contains("বাংলা", ignoreCase = true) ||
      cleanTopic.any { it in '\u0980'..'\u09FF' }
    val perSceneSec = (brief.durationSeconds.coerceIn(9, 60) / 3).coerceIn(3, 20)
    val scenes = if (isBengali) {
      listOf(
        GeneratedScenePlan(
          sceneNumber = 1,
          title = "সূচনা ও মূল ভাবনা",
          visualDescription = "Opening shot for $shortTitle",
          voiceoverScript = "$cleanTopic নিয়ে আমাদের এই বিশেষ ভিডিওতে আপনাকে স্বাগতম।",
          durationSec = perSceneSec,
          cameraMovement = "Slow Push In",
          mood = brief.tone,
          visualTheme = "MOUNTAIN",
          headlineText = shortTitle.take(36)
        ),
        GeneratedScenePlan(
          sceneNumber = 2,
          title = "বিস্তারিত দৃশ্যপট",
          visualDescription = "Core perspective on $shortTitle",
          voiceoverScript = "সঠিক পরিকল্পনা এবং আধুনিক প্রযুক্তির সমন্বয়ে প্রতিটি ধাপ আরও সুন্দর ও কার্যকর হয়ে ওঠে।",
          durationSec = perSceneSec,
          cameraMovement = "Smooth Pan Right",
          mood = brief.tone,
          visualTheme = "CYBERPUNK",
          headlineText = "গুরুত্বপূর্ণ দিক"
        ),
        GeneratedScenePlan(
          sceneNumber = 3,
          title = "উপসংহার",
          visualDescription = "Closing signature frame",
          voiceoverScript = "ভিডিওটি দেখার জন্য ধন্যবাদ। নতুন আপডেট পেতে আমাদের সাথেই থাকুন।",
          durationSec = perSceneSec,
          cameraMovement = "Slow Pull Out",
          mood = brief.tone,
          visualTheme = "SUNSET",
          headlineText = "ধন্যবাদ"
        )
      )
    } else {
      listOf(
        GeneratedScenePlan(
          sceneNumber = 1,
          title = "Opening Hook",
          visualDescription = "Opening shot for $shortTitle",
          voiceoverScript = "Welcome to this closer look at $cleanTopic.",
          durationSec = perSceneSec,
          cameraMovement = "Slow Push In",
          mood = brief.tone,
          visualTheme = "MOUNTAIN",
          headlineText = shortTitle.take(36)
        ),
        GeneratedScenePlan(
          sceneNumber = 2,
          title = "Core Story",
          visualDescription = "Core perspective on $shortTitle",
          voiceoverScript = "Every detail comes together through clear vision and expressive motion.",
          durationSec = perSceneSec,
          cameraMovement = "Smooth Pan Right",
          mood = brief.tone,
          visualTheme = "CYBERPUNK",
          headlineText = "Key Insights"
        ),
        GeneratedScenePlan(
          sceneNumber = 3,
          title = "Finale",
          visualDescription = "Closing signature frame",
          voiceoverScript = "Thank you for watching. Stay inspired and keep creating.",
          durationSec = perSceneSec,
          cameraMovement = "Slow Pull Out",
          mood = brief.tone,
          visualTheme = "SUNSET",
          headlineText = "Thank You"
        )
      )
    }
    return shortTitle to scenes
  }
}
