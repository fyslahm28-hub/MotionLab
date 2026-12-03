package com.example.motionlab.service

import com.example.motionlab.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.util.UUID

/**
 * Complete 10-Stage Autonomous AI Video Production Agent (Sections 4–10).
 *
 * Performs full multi-layer production while respecting granular user-toggleable
 * ProductionAgentPermission controls:
 * 1. Brief & Script Analysis
 * 2. Scene Structure & Storyboard Planning (via active AI provider with resilient failover)
 * 3. Missing Visual & Graphic Asset Generation (real scene PNG plates + 2D/3D/Character layers)
 * 4. Animation, Kinetic Typography & Lower Thirds Creation (word-by-word, easing, keyframes)
 * 5. Neural Voiceover Narration WAV Synthesis
 * 6. Background Music, Ambient Soundscape & Scene-Synchronized SFX Placement (real WAV synthesis)
 * 7. Color Grading, LUTs, Transitions & Visual Effects Application
 * 8. Synchronized Millisecond SRT Subtitle Alignment
 * 9. Multi-Layer Timeline & Modular Synchronized Code Assembly
 * 10. 12-Point Production Completeness Inspection & Auto-Repair
 */
class AiProductionAgentService(
  private val geminiAi: GeminiAiService,
  private val ttsEngine: RealTtsEngine,
  private val qualityInspector: QualityInspectorService,
  private val unifiedAi: UnifiedAiService? = null,
  private val assetGenerator: ProceduralAssetGeneratorService? = null
) {

  private val baseSteps = listOf(
    ProductionTaskStep(1, "1. Brief & Permission Analysis", "Validating creative brief, language, aspect ratio, and active agent permissions"),
    ProductionTaskStep(2, "2. AI Script & Scene Storyboard", "Planning structured scenes, narration, camera movements, and SFX cues"),
    ProductionTaskStep(3, "3. Visual & Layer Asset Generation", "Generating scene-specific background plates, illustrations, and graphic layers"),
    ProductionTaskStep(4, "4. Animation & Motion Graphics", "Building kinetic word-by-word titles, lower thirds, easing curves, and keyframes"),
    ProductionTaskStep(5, "5. Neural Voiceover Synthesis (WAV)", "Synthesizing spoken narration to verified local WAV audio with Voice Clarity EQ"),
    ProductionTaskStep(6, "6. BGM, Ambience & Synced SFX (WAV)", "Synthesizing background music, room ambience, title impacts, and transition whooshes"),
    ProductionTaskStep(7, "7. Color Grading, LUTs & Visual FX", "Applying cinema LUTs, exposure/contrast grading, transitions, and optical vignette"),
    ProductionTaskStep(8, "8. Synchronized SRT Subtitles", "Aligning millisecond-accurate SRT caption blocks to narration"),
    ProductionTaskStep(9, "9. Multi-Layer Timeline & Code Sync", "Assembling independently editable visual layers and modular code components"),
    ProductionTaskStep(10, "10. 12-Point Completeness Check", "Verifying all 12 production criteria and running automatic repair")
  )

  fun runAutonomousProduction(
    brief: CreativeBrief,
    enabledPermissions: Set<ProductionAgentPermission> = ProductionAgentPermission.entries.toSet(),
    existingProjectForManualPreservation: MotionLabProject? = null,
    isPausedProvider: () -> Boolean
  ): Flow<ProductionJob> = flow {
    val jobId = "prod_${UUID.randomUUID().toString().take(8)}"
    val logs = mutableListOf<String>()
    val generatedAssetsLog = mutableListOf<String>()
    val appliedFxAndSfxLog = mutableListOf<String>()
    val warningsAndRecoveryLog = mutableListOf<String>()
    var steps = baseSteps.map { it.copy() }
    val activeProviderLabel = unifiedAi?.activeProviderInfo()?.second ?: "Gemini (${GeminiAiService.MODEL_NAME})"

    suspend fun waitIfPaused() {
      while (isPausedProvider()) {
        delay(200L)
      }
    }

    fun buildActivitySnapshot(taskTitle: String, progress: Float): AgentActivitySnapshot {
      val preservedCount = existingProjectForManualPreservation?.let { p ->
        p.videoClips.count { it.isManualOverride } +
          p.textOverlays.count { it.isManualOverride } +
          p.stickers.count { it.isManualOverride } +
          p.audioTracks.count { it.isManualOverride }
      } ?: 0
      return AgentActivitySnapshot(
        currentTaskTitle = taskTitle,
        progressPercent = progress,
        activeProviderName = activeProviderLabel,
        enabledPermissions = enabledPermissions,
        generatedAssetsLog = generatedAssetsLog.toList(),
        appliedEffectsAndSfxLog = appliedFxAndSfxLog.toList(),
        warningsAndRecoveryLog = warningsAndRecoveryLog.toList(),
        preservedManualEditsCount = preservedCount
      )
    }

    fun markStep(stepId: Int, running: Boolean, summary: String? = null) {
      steps = steps.map { st ->
        when {
          st.id < stepId -> st.copy(isCompleted = true, isCurrent = false)
          st.id == stepId -> st.copy(
            isCompleted = !running,
            isCurrent = running,
            outputSummary = summary ?: st.outputSummary
          )
          else -> st.copy(isCompleted = false, isCurrent = false)
        }
      }
    }

    try {
      // Stage 1: Validate Brief & Permissions
      markStep(1, running = true)
      if (ProductionAgentPermission.READ_PROJECT !in enabledPermissions) {
        throw IllegalStateException("Production Agent requires 'Read Project' permission. Enable it in Agent Permissions.")
      }
      if (ProductionAgentPermission.MODIFY_TIMELINE !in enabledPermissions) {
        throw IllegalStateException("Production Agent requires 'Add/Remove Timeline Elements' permission to assemble scenes.")
      }
      logs.add("[Stage 1] Brief validated: '${brief.prompt.take(60)}' (${brief.language}, ${brief.durationSeconds}s, ${brief.aspectRatio.label})")
      logs.add("[Stage 1] Active permissions: ${enabledPermissions.size}/${ProductionAgentPermission.entries.size} enabled.")
      emit(
        ProductionJob(
          id = jobId,
          brief = brief,
          status = ProductionStatus.ANALYZING_BRIEF,
          currentStep = 1,
          totalSteps = steps.size,
          progressPercent = 0.08f,
          currentMessage = "Analyzing creative brief & permissions...",
          steps = steps,
          activitySnapshot = buildActivitySnapshot("Stage 1: Brief & Permission Analysis", 0.08f),
          logOutput = logs.toList()
        )
      )
      if (brief.prompt.trim().length < 3) {
        throw IllegalArgumentException("Please enter a video topic or prompt of at least 3 characters.")
      }
      markStep(1, running = false, summary = "${brief.style} • ${brief.language} • ${enabledPermissions.size} perms")
      waitIfPaused()

      // Stage 2: AI Script & Scene Storyboard
      markStep(2, running = true)
      logs.add("[Stage 2] Requesting multi-scene production plan from $activeProviderLabel...")
      emit(
        ProductionJob(
          id = jobId,
          brief = brief,
          status = ProductionStatus.GENERATING_SCRIPT,
          currentStep = 2,
          totalSteps = steps.size,
          progressPercent = 0.18f,
          currentMessage = "$activeProviderLabel is planning scenes, camera moves & script...",
          steps = steps,
          activitySnapshot = buildActivitySnapshot("Stage 2: AI Script & Scene Planning", 0.18f),
          logOutput = logs.toList()
        )
      )

      val aiPlan = if (unifiedAi != null) {
        unifiedAi.generateProductionPlan(brief)
      } else {
        geminiAi.generateProductionPlan(brief)
      }
      logs.add("[Stage 2] Planned '${aiPlan.projectTitle}' with ${aiPlan.scenes.size} scenes.")
      markStep(2, running = false, summary = "${aiPlan.scenes.size} scenes via $activeProviderLabel")
      waitIfPaused()

      // Stage 3: Missing Visual & Layer Asset Generation
      markStep(3, running = true)
      emit(
        ProductionJob(
          id = jobId,
          brief = brief,
          status = ProductionStatus.GENERATING_VISUALS,
          currentStep = 3,
          totalSteps = steps.size,
          progressPercent = 0.30f,
          currentMessage = "Generating scene background plates & visual graphic layers...",
          steps = steps,
          activitySnapshot = buildActivitySnapshot("Stage 3: Generating Visual Assets & Layers", 0.30f),
          logOutput = logs.toList()
        )
      )

      val canGenerateVisuals = ProductionAgentPermission.GENERATE_VISUALS in enabledPermissions &&
        ProductionAgentPermission.CREATE_ASSETS in enabledPermissions
      val scenes = mutableListOf<StoryboardScene>()
      val clips = mutableListOf<VideoClip>()
      val stickers = mutableListOf<StickerItem>()
      var cursorMs = 0L

      val bgColors = listOf("#0E2920", "#122438", "#23182E", "#1E2816", "#2B1912")
      aiPlan.scenes.forEachIndexed { idx, sc ->
        val durMs = (sc.durationSec.coerceIn(3, 20) * 1000L)
        val generatedBgFile = if (canGenerateVisuals && assetGenerator != null) {
          val f = assetGenerator.generateSceneBackgroundPng(
            sceneNumber = idx + 1,
            title = sc.title,
            visualDescription = sc.visualDescription,
            mood = "${brief.style} ${sc.mood}"
          )
          generatedAssetsLog.add("Background PNG: ${f.name} (${f.length() / 1024} KB)")
          f
        } else null

        val bgUri = generatedBgFile?.absolutePath.orEmpty()
        scenes.add(
          StoryboardScene(
            sceneNumber = idx + 1,
            title = sc.title,
            visualDescription = sc.visualDescription,
            voiceoverScript = sc.voiceoverScript,
            durationSec = sc.durationSec,
            sceneVisualRes = 0,
            cameraMovement = sc.cameraMovement,
            mood = sc.mood,
            backgroundAssetUri = bgUri,
            sfxCue = if (idx == 0) "Cinematic Sub-Bass Impact" else "Doppler Transition Whoosh",
            ambientCue = "${sc.mood} Atmosphere Bed",
            colorGradePreset = brief.colorLutPreset.name
          )
        )

        clips.add(
          VideoClip(
            id = "clip_ai_${System.currentTimeMillis()}_$idx",
            name = sc.title.take(32),
            thumbnailRes = 0,
            mediaUri = bgUri,
            mediaType = if (bgUri.isNotBlank()) MediaType.IMAGE else MediaType.RESOURCE,
            durationMs = durMs,
            startOffsetMs = cursorMs,
            filter = aiPlan.suggestedFilter,
            lutPreset = brief.colorLutPreset,
            transition = if (idx == 0) TransitionType.NONE else if (idx % 2 == 1) TransitionType.CROSSFADE else TransitionType.DISSOLVE,
            animation = when (idx % 3) {
              0 -> ClipAnimationStyle.KEN_BURNS_IN
              1 -> ClipAnimationStyle.PAN_RIGHT
              else -> ClipAnimationStyle.KEN_BURNS_OUT
            },
            easingCurve = EasingCurve.EASE_IN_OUT,
            backgroundStyleHex = bgColors[idx % bgColors.size]
          )
        )

        // Add an editable visual graphic / shape / object layer per scene
        if (brief.includeMotionGraphics && canGenerateVisuals) {
          val (cat, emoji, label) = when (idx % 4) {
            0 -> Triple(GraphicLayerCategory.MOTION_GRAPHIC, "✨", "Scene ${idx + 1} Accent")
            1 -> Triple(GraphicLayerCategory.SHAPE, "◆", "Focus Vector")
            2 -> Triple(GraphicLayerCategory.OBJECT, "🎬", "Visual Marker")
            else -> Triple(GraphicLayerCategory.LOGO, "💠", "Studio Badge")
          }
          stickers.add(
            StickerItem(
              id = "stk_ai_${System.currentTimeMillis()}_$idx",
              label = label,
              emoji = emoji,
              startMs = cursorMs + 400L,
              endMs = (cursorMs + durMs - 400L).coerceAtLeast(cursorMs + 1500L),
              posX = if (idx % 2 == 0) 0.84f else 0.16f,
              posY = 0.20f,
              scale = 0.95f,
              layerCategory = cat,
              colorHex = if (idx == 0) "#42D9A0" else "#00E5FF",
              entranceAnimation = TextAnimationStyle.POP_BOUNCE,
              exitAnimation = TextAnimationStyle.FADE_IN,
              easingCurve = EasingCurve.SPRING_BOUNCE,
              motionPath = if (idx % 2 == 0) "FLOAT_ORBIT" else "PULSE_BEAT"
            )
          )
          generatedAssetsLog.add("Layer [${cat.displayName}]: $emoji $label (Scene ${idx + 1})")
        }

        cursorMs += durMs
      }

      logs.add("[Stage 3] Generated ${clips.size} scene visual plates and ${stickers.size} editable graphic layers.")
      markStep(3, running = false, summary = "${clips.size} background PNGs • ${stickers.size} layers")
      waitIfPaused()

      // Stage 4: Animation, Kinetic Typography & Keyframes
      markStep(4, running = true)
      emit(
        ProductionJob(
          id = jobId,
          brief = brief,
          status = ProductionStatus.GENERATING_MOTION_GRAPHICS,
          currentStep = 4,
          totalSteps = steps.size,
          progressPercent = 0.42f,
          currentMessage = "Building animated titles, lower thirds & motion keyframes...",
          steps = steps,
          activitySnapshot = buildActivitySnapshot("Stage 4: Kinetic Typography & Keyframes", 0.42f),
          logOutput = logs.toList()
        )
      )

      val overlays = mutableListOf<TextOverlayItem>()
      val keyframes = mutableListOf<KeyframeItem>()
      var typoCursorMs = 0L

      aiPlan.scenes.forEachIndexed { idx, sc ->
        val durMs = (sc.durationSec.coerceIn(3, 20) * 1000L)
        val headline = sc.headlineText.ifBlank { sc.title }.take(48)
        // Main kinetic headline
        overlays.add(
          TextOverlayItem(
            id = "txt_ai_${System.currentTimeMillis()}_$idx",
            text = headline,
            startMs = typoCursorMs + 250L,
            endMs = (typoCursorMs + durMs - 250L).coerceAtLeast(typoCursorMs + 1200L),
            colorHex = if (idx == 0) "#42D9A0" else "#FFFFFF",
            fontSizeSp = if (idx == 0) 24 else 20,
            animation = if (idx == 0) TextAnimationStyle.POP_BOUNCE else TextAnimationStyle.SLIDE_UP,
            exitAnimation = TextAnimationStyle.FADE_IN,
            granularity = if (idx == 0) TextGranularity.WORD_BY_WORD else TextGranularity.FULL_TEXT,
            easingCurve = if (idx == 0) EasingCurve.SPRING_BOUNCE else EasingCurve.EASE_OUT,
            layerRole = if (idx == 0) TextLayerRole.KINETIC_TYPOGRAPHY else TextLayerRole.TITLE,
            posX = 0.5f,
            alignmentY = 0.25f
          )
        )
        // Lower-third scene context bar on opening scene
        if (idx == 0 && brief.includeMotionGraphics) {
          overlays.add(
            TextOverlayItem(
              id = "txt_lt_${System.currentTimeMillis()}",
              text = "${brief.style} • ${aiPlan.projectTitle.take(28)}",
              startMs = 600L,
              endMs = (durMs - 400L).coerceAtLeast(2200L),
              colorHex = "#F59E0B",
              fontSizeSp = 15,
              animation = TextAnimationStyle.SLIDE_UP,
              exitAnimation = TextAnimationStyle.FADE_IN,
              granularity = TextGranularity.FULL_TEXT,
              easingCurve = EasingCurve.EASE_OUT,
              layerRole = TextLayerRole.LOWER_THIRD,
              posX = 0.5f,
              alignmentY = 0.74f
            )
          )
        }
        // Camera motion keyframes per clip
        val clipId = clips.getOrNull(idx)?.id.orEmpty()
        if (clipId.isNotBlank()) {
          keyframes.add(
            KeyframeItem(
              id = "kf_start_${idx}_${System.currentTimeMillis()}",
              clipId = clipId,
              timeMs = typoCursorMs,
              scale = 1.0f,
              offsetX = 0f,
              offsetY = 0f,
              opacity = 1.0f,
              easingCurve = EasingCurve.EASE_IN_OUT
            )
          )
          keyframes.add(
            KeyframeItem(
              id = "kf_end_${idx}_${System.currentTimeMillis()}",
              clipId = clipId,
              timeMs = typoCursorMs + durMs - 200L,
              scale = 1.12f,
              offsetX = if (idx % 2 == 0) 12f else -12f,
              offsetY = 0f,
              opacity = 1.0f,
              easingCurve = EasingCurve.EASE_OUT
            )
          )
        }
        typoCursorMs += durMs
      }

      appliedFxAndSfxLog.add("Created ${overlays.size} animated titles/lower-thirds & ${keyframes.size} motion keyframes.")
      logs.add("[Stage 4] Configured ${overlays.size} animated typography layers and ${keyframes.size} keyframes.")
      markStep(4, running = false, summary = "${overlays.size} titles • ${keyframes.size} keyframes")
      waitIfPaused()

      // Stage 5: Real On-Device TTS Voiceover WAV Synthesis
      markStep(5, running = true)
      emit(
        ProductionJob(
          id = jobId,
          brief = brief,
          status = ProductionStatus.SYNTHESIZING_VOICEOVER,
          currentStep = 5,
          totalSteps = steps.size,
          progressPercent = 0.55f,
          currentMessage = "Synthesizing neural voiceover WAV (${brief.language})...",
          steps = steps,
          activitySnapshot = buildActivitySnapshot("Stage 5: Voiceover Narration Synthesis", 0.55f),
          logOutput = logs.toList()
        )
      )

      val canGenerateAudio = ProductionAgentPermission.GENERATE_AUDIO in enabledPermissions
      val audioTracks = mutableListOf<AudioTrackItem>()
      val fullNarration = aiPlan.scenes.joinToString(" ") { it.voiceoverScript.trim() }.trim()
      if (canGenerateAudio && fullNarration.isNotBlank()) {
        val voicePreset = VoicePreset(
          id = "auto_${brief.language.lowercase()}",
          name = "${brief.language} Narrator",
          language = brief.language,
          gender = brief.voiceGender,
          description = "Autonomous voiceover preset",
          tags = listOf(brief.tone)
        )
        val ttsRes = ttsEngine.synthesizeToWav(
          text = fullNarration,
          preset = voicePreset,
          speed = 1.0f,
          pitch = if (brief.voiceGender.equals("Female", ignoreCase = true)) 1.12f else 0.94f
        )
        if (ttsRes.isSuccess) {
          val synth = ttsRes.getOrThrow()
          audioTracks.add(
            AudioTrackItem(
              id = "aud_vo_${System.currentTimeMillis()}",
              name = "AI Voiceover (${brief.language})",
              category = "VOICEOVER",
              subCategory = AudioSubCategory.VOICEOVER,
              speakerName = "${brief.language} Narrator",
              durationMs = synth.durationMs,
              startOffsetMs = 0L,
              volume = 1.0f,
              audioUri = synth.wavFile.absolutePath,
              waveformPoints = synth.waveformPoints,
              fadeInMs = 120L,
              fadeOutMs = 250L,
              noiseReduction = true,
              eqPreset = AudioEqPreset.VOICE_CLARITY,
              syncEventTag = "PRIMARY_NARRATION"
            )
          )
          generatedAssetsLog.add("Voiceover WAV: ${synth.wavFile.name} (${synth.sizeBytes / 1024} KB)")
          logs.add("[Stage 5] ${synth.statusMessage}")
          markStep(5, running = false, summary = "WAV verified (${synth.sizeBytes / 1024} KB)")
        } else {
          val err = ttsRes.exceptionOrNull()?.message ?: "Device TTS unavailable"
          warningsAndRecoveryLog.add("Voiceover TTS warning: $err (continuing with BGM & SFX)")
          logs.add("[Stage 5] Note: On-device WAV synthesis skipped ($err).")
          markStep(5, running = false, summary = "Skipped ($err)")
        }
      } else {
        markStep(5, running = false, summary = if (!canGenerateAudio) "Audio perm disabled" else "No narration")
      }
      waitIfPaused()

      // Stage 6: Background Music, Ambience & Scene-Synchronized SFX Placement
      markStep(6, running = true)
      emit(
        ProductionJob(
          id = jobId,
          brief = brief,
          status = ProductionStatus.GENERATING_SFX_AMBIENCE,
          currentStep = 6,
          totalSteps = steps.size,
          progressPercent = 0.68f,
          currentMessage = "Synthesizing BGM score, ambient room bed & transition SFX WAVs...",
          steps = steps,
          activitySnapshot = buildActivitySnapshot("Stage 6: BGM, Ambience & Synchronized SFX", 0.68f),
          logOutput = logs.toList()
        )
      )

      val totalTimelineMs = cursorMs.coerceAtLeast(4000L)
      if (canGenerateAudio && assetGenerator != null) {
        // 6A. Background Music (BGM) with auto-ducking
        if (brief.includeBgm) {
          val bgmWav = assetGenerator.synthesizeBackgroundMusicWav(brief.style, totalTimelineMs)
          audioTracks.add(
            AudioTrackItem(
              id = "aud_bgm_${System.currentTimeMillis()}",
              name = "AI Score: ${brief.style.take(22)}",
              category = "BGM",
              subCategory = AudioSubCategory.BGM,
              speakerName = "Studio Score",
              durationMs = totalTimelineMs,
              startOffsetMs = 0L,
              volume = 0.32f,
              audioUri = bgmWav.absolutePath,
              waveformPoints = MediaImportHelper.extractWaveformPoints(bgmWav),
              fadeInMs = 600L,
              fadeOutMs = 900L,
              duckingEnabled = true,
              eqPreset = AudioEqPreset.WARM_MASTER,
              syncEventTag = "MASTER_BGM_DUCKED"
            )
          )
          generatedAssetsLog.add("BGM WAV: ${bgmWav.name} (${bgmWav.length() / 1024} KB)")
          appliedFxAndSfxLog.add("BGM Track attached at 32% ducked headroom with 600ms/900ms fades.")
        }

        // 6B. Ambient Bed & Scene-Synchronized SFX (Impact + Transition Whooshes)
        if (brief.includeSfxAndAmbience) {
          val ambMood = aiPlan.scenes.firstOrNull()?.mood ?: brief.style
          val ambWav = assetGenerator.synthesizeAmbientBedWav(ambMood, durationMs = totalTimelineMs.coerceAtMost(20000L))
          audioTracks.add(
            AudioTrackItem(
              id = "aud_amb_${System.currentTimeMillis()}",
              name = "$ambMood Ambience Bed",
              category = "AMBIENT",
              subCategory = AudioSubCategory.SFX_AMBIENT,
              speakerName = "Ambience",
              durationMs = totalTimelineMs,
              startOffsetMs = 0L,
              volume = 0.22f,
              audioUri = ambWav.absolutePath,
              waveformPoints = MediaImportHelper.extractWaveformPoints(ambWav),
              fadeInMs = 500L,
              fadeOutMs = 700L,
              syncEventTag = "SCENE_AMBIENCE_BED"
            )
          )
          generatedAssetsLog.add("Ambience WAV: ${ambWav.name}")

          // Opening Title Cinematic Sub-Bass Impact
          val impactWav = assetGenerator.synthesizeCinematicImpactWav()
          audioTracks.add(
            AudioTrackItem(
              id = "aud_imp_${System.currentTimeMillis()}",
              name = "Hero Title Sub-Bass Impact",
              category = "SFX",
              subCategory = AudioSubCategory.SFX_IMPACT,
              speakerName = "SFX",
              durationMs = 1600L,
              startOffsetMs = 220L,
              volume = 0.64f,
              audioUri = impactWav.absolutePath,
              waveformPoints = MediaImportHelper.extractWaveformPoints(impactWav),
              fadeInMs = 20L,
              fadeOutMs = 300L,
              eqPreset = AudioEqPreset.CINEMA_BASS,
              syncEventTag = "HERO_TITLE_IMPACT"
            )
          )
          appliedFxAndSfxLog.add("Synced Sub-Bass Impact SFX at 0.22s (Hero Title Entrance).")

          // Scene Cut Whoosh SFX at each transition boundary
          var cutCursor = 0L
          val whooshWav = assetGenerator.synthesizeWhooshWav()
          val whooshWaveform = MediaImportHelper.extractWaveformPoints(whooshWav)
          clips.forEachIndexed { idx, clip ->
            if (idx > 0) {
              val whooshStart = (cutCursor - 300L).coerceAtLeast(0L)
              audioTracks.add(
                AudioTrackItem(
                  id = "aud_wh_${idx}_${System.currentTimeMillis()}",
                  name = "Scene ${idx + 1} Transition Whoosh",
                  category = "SFX",
                  subCategory = AudioSubCategory.SFX_WHOOSH,
                  speakerName = "SFX",
                  durationMs = 900L,
                  startOffsetMs = whooshStart,
                  volume = 0.58f,
                  audioUri = whooshWav.absolutePath,
                  waveformPoints = whooshWaveform,
                  fadeInMs = 60L,
                  fadeOutMs = 140L,
                  syncEventTag = "SCENE_CUT_${idx + 1}_WHOOSH"
                )
              )
              appliedFxAndSfxLog.add("Synced Doppler Whoosh SFX at ${String.format("%.1fs", whooshStart / 1000.0)} (Scene ${idx + 1} Cut).")
            }
            cutCursor += clip.effectiveDurationMs
          }
        }
      }
      logs.add("[Stage 6] Attached ${audioTracks.size} multi-track audio layers (Voiceover, Ducked BGM, Ambience, Impact & Whoosh SFX).")
      markStep(6, running = false, summary = "${audioTracks.size} synced audio/SFX tracks")
      waitIfPaused()

      // Stage 7: Color Grading, LUTs & Visual Effects
      markStep(7, running = true)
      emit(
        ProductionJob(
          id = jobId,
          brief = brief,
          status = ProductionStatus.APPLYING_COLOR_AND_FX,
          currentStep = 7,
          totalSteps = steps.size,
          progressPercent = 0.78f,
          currentMessage = "Applying color grading LUTs & optical visual effects...",
          steps = steps,
          activitySnapshot = buildActivitySnapshot("Stage 7: Color Grading & Visual Effects", 0.78f),
          logOutput = logs.toList()
        )
      )

      val canApplyEffects = ProductionAgentPermission.APPLY_EFFECTS in enabledPermissions
      val chosenEffect = if (canApplyEffects) {
        when {
          brief.style.contains("Cyber", true) || brief.style.contains("Tech", true) -> VideoEffect.BLOOM_GLOW
          brief.style.contains("Documentary", true) -> VideoEffect.VIGNETTE
          else -> VideoEffect.VIGNETTE
        }
      } else VideoEffect.NONE

      if (canApplyEffects) {
        for (i in clips.indices) {
          val c = clips[i]
          clips[i] = c.copy(
            lutPreset = brief.colorLutPreset,
            brightness = 1.02f,
            contrast = brief.colorLutPreset.contrastMult,
            saturation = brief.colorLutPreset.satMult,
            temperature = brief.colorLutPreset.tempShift,
            tint = brief.colorLutPreset.tintShift,
            vignetteIntensity = 0.22f,
            bloomIntensity = if (chosenEffect == VideoEffect.BLOOM_GLOW) 0.18f else 0.05f
          )
        }
        appliedFxAndSfxLog.add("Color Grade: ${brief.colorLutPreset.displayName} + ${chosenEffect.displayName}")
      }
      markStep(7, running = false, summary = "${brief.colorLutPreset.displayName} • ${chosenEffect.displayName}")
      waitIfPaused()

      // Stage 8: Synchronized Subtitles (.SRT)
      markStep(8, running = true)
      emit(
        ProductionJob(
          id = jobId,
          brief = brief,
          status = ProductionStatus.GENERATING_SRT,
          currentStep = 8,
          totalSteps = steps.size,
          progressPercent = 0.86f,
          currentMessage = "Aligning millisecond-accurate SRT subtitles...",
          steps = steps,
          activitySnapshot = buildActivitySnapshot("Stage 8: Synchronized SRT Subtitles", 0.86f),
          logOutput = logs.toList()
        )
      )

      val subtitles = mutableListOf<SubtitleItem>()
      if (brief.includeSubtitles) {
        var subCursor = 0L
        var subIndex = 1
        aiPlan.scenes.forEach { sc ->
          val durMs = sc.durationSec.coerceIn(3, 20) * 1000L
          val words = sc.voiceoverScript.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
          if (words.isNotEmpty()) {
            val chunks = words.chunked(8)
            val chunkDur = (durMs / chunks.size.coerceAtLeast(1)).coerceAtLeast(900L)
            chunks.forEachIndexed { cIdx, chunk ->
              val start = subCursor + cIdx * chunkDur
              val end = (start + chunkDur - 80L).coerceAtMost(subCursor + durMs)
              subtitles.add(
                SubtitleItem(
                  id = "sub_ai_${System.currentTimeMillis()}_$subIndex",
                  index = subIndex++,
                  startMs = start,
                  endMs = end.coerceAtLeast(start + 400L),
                  text = chunk.joinToString(" "),
                  speaker = "Narrator"
                )
              )
            }
          }
          subCursor += durMs
        }
      }
      logs.add("[Stage 8] Generated ${subtitles.size} timed SRT subtitle segments.")
      markStep(8, running = false, summary = "${subtitles.size} SRT blocks synced")
      waitIfPaused()

      // Stage 9: Multi-Layer Timeline & Modular Code Assembly
      markStep(9, running = true)
      emit(
        ProductionJob(
          id = jobId,
          brief = brief,
          status = ProductionStatus.BUILDING_TIMELINE,
          currentStep = 9,
          totalSteps = steps.size,
          progressPercent = 0.93f,
          currentMessage = "Assembling editable layers & synchronized modular code...",
          steps = steps,
          activitySnapshot = buildActivitySnapshot("Stage 9: Multi-Layer Timeline Assembly", 0.93f),
          logOutput = logs.toList()
        )
      )

      val firstBgUri = clips.firstOrNull()?.mediaUri.orEmpty()
      var assembledProject = MotionLabProject(
        id = existingProjectForManualPreservation?.id ?: "proj_ai_${System.currentTimeMillis()}",
        title = aiPlan.projectTitle,
        description = aiPlan.summary,
        aspectRatio = brief.aspectRatio,
        resolution = ExportResolution.RES_1080P,
        fps = 30,
        durationMs = totalTimelineMs,
        videoClips = clips,
        audioTracks = audioTracks,
        subtitles = subtitles,
        textOverlays = overlays,
        scenes = scenes,
        stickers = stickers,
        keyframes = keyframes,
        activeEffect = chosenEffect,
        coverDrawableRes = 0,
        coverResName = "",
        coverUri = firstBgUri,
        createdAt = existingProjectForManualPreservation?.createdAt ?: System.currentTimeMillis(),
        updatedAt = System.currentTimeMillis()
      )

      if (existingProjectForManualPreservation != null && existingProjectForManualPreservation.hasContent) {
        val tempEngine = com.example.motionlab.engine.ProjectEngine(existingProjectForManualPreservation)
        assembledProject = tempEngine.mergePreservingManualOverrides(assembledProject)
        logs.add("[Stage 9] Preserved manual user overrides from existing project layers.")
      }
      markStep(9, running = false, summary = "${assembledProject.videoClips.size} scenes • ${assembledProject.audioTracks.size} audio • ${assembledProject.stickers.size} graphics")
      waitIfPaused()

      // Stage 10: 12-Point Production Completeness Inspection & Auto-Repair
      markStep(10, running = true)
      emit(
        ProductionJob(
          id = jobId,
          brief = brief,
          status = ProductionStatus.QUALITY_VALIDATION,
          currentStep = 10,
          totalSteps = steps.size,
          progressPercent = 0.97f,
          currentMessage = "Running 12-point completeness inspection & auto-repair...",
          steps = steps,
          activitySnapshot = buildActivitySnapshot("Stage 10: 12-Point Completeness Verification", 0.97f),
          logOutput = logs.toList()
        )
      )

      var report = qualityInspector.inspectProject(assembledProject)
      if (report.issues.any { it.autoFixAvailable }) {
        val autoFixed = qualityInspector.applyAllAutoFixes(assembledProject)
        assembledProject = autoFixed
        val newReport = qualityInspector.inspectProject(assembledProject)
        warningsAndRecoveryLog.add("Auto-repaired ${report.issues.size - newReport.issues.size} completeness item(s).")
        report = newReport
      }
      logs.add("[Stage 10] Completeness score: ${report.overallScore}/100 (${report.completedCount}/12 checks completed).")
      markStep(10, running = false, summary = "${report.completedCount}/12 Completed • Score ${report.overallScore}/100")

      emit(
        ProductionJob(
          id = jobId,
          brief = brief,
          status = ProductionStatus.COMPLETED,
          currentStep = steps.size,
          totalSteps = steps.size,
          progressPercent = 1.0f,
          currentMessage = "Complete multi-layer video project ready in Visual & Code Editor!",
          steps = steps,
          generatedProject = assembledProject,
          generatedAssetsCount = generatedAssetsLog.size,
          completenessReport = report,
          activitySnapshot = buildActivitySnapshot("Production Complete — All Layers Editable", 1.0f),
          logOutput = logs.toList()
        )
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      val msg = e.localizedMessage ?: "Autonomous production failed."
      logs.add("[ERROR] $msg")
      warningsAndRecoveryLog.add("Error: $msg")
      emit(
        ProductionJob(
          id = jobId,
          brief = brief,
          status = ProductionStatus.FAILED,
          currentStep = steps.indexOfFirst { it.isCurrent }.takeIf { it >= 0 }?.plus(1) ?: 1,
          totalSteps = steps.size,
          progressPercent = 0f,
          currentMessage = "Production failed: $msg",
          steps = steps,
          activitySnapshot = buildActivitySnapshot("Failed: $msg", 0f),
          error = msg,
          logOutput = logs.toList()
        )
      )
    }
  }
}
