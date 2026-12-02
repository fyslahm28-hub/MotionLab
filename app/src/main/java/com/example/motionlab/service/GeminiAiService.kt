package com.example.motionlab.service

import com.example.motionlab.model.*
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File

data class GeneratedScenePlan(
  val sceneNumber: Int,
  val title: String,
  val visualDescription: String,
  val voiceoverScript: String,
  val durationSec: Int,
  val cameraMovement: String,
  val mood: String,
  val visualTheme: String,
  val headlineText: String
)

data class GeneratedProductionPlan(
  val projectTitle: String,
  val summary: String,
  val musicMood: String,
  val suggestedFilter: VideoFilter,
  val scenes: List<GeneratedScenePlan>
)

data class AiEditorActionPlan(
  val replySummary: String,
  val applyFilter: VideoFilter? = null,
  val applyEffect: VideoEffect? = null,
  val applyTransition: TransitionType? = null,
  val addTextHeadline: String? = null,
  val addSubtitles: List<SubtitleItem> = emptyList(),
  val trimEachClipByMs: Long = 0L,
  val setSpeed: Float? = null,
  val setAspectRatio: AspectRatio? = null,
  val duckBgmVolume: Float? = null
)

data class AiCodeBridgeAnalysis(
  val title: String,
  val durationSec: Int,
  val fps: Int,
  val aspectRatio: AspectRatio,
  val headlineText: String,
  val scenes: List<GeneratedScenePlan>,
  val notes: String
)

/**
 * Real Firebase AI Logic (Gemini) service powered by gemini-3.8-flash.
 * Lazily initializes models, enforces timeouts, parses structured JSON schemas,
 * and propagates genuine errors (never fabricates fake mock responses).
 */
class GeminiAiService {

  companion object {
    const val MODEL_NAME = "gemini-3.8-flash"
    private const val TIMEOUT_MS = 60_000L
    private const val MAX_INLINE_AUDIO_BYTES = 18 * 1024 * 1024 // < 20MB safety cap
  }

  private val productionSchema = Schema.obj(
    mapOf(
      "projectTitle" to Schema.string("Concise, engaging video project title"),
      "summary" to Schema.string("1-2 sentence production summary"),
      "musicMood" to Schema.string("Recommended background music genre and tempo"),
      "suggestedFilter" to Schema.enumeration(VideoFilter.entries.map { it.name }),
      "scenes" to Schema.array(
        Schema.obj(
          mapOf(
            "sceneNumber" to Schema.integer("1-indexed scene number"),
            "title" to Schema.string("Short scene title"),
            "visualDescription" to Schema.string("Detailed shot visual description"),
            "voiceoverScript" to Schema.string("Natural spoken narration in the requested language"),
            "durationSec" to Schema.integer("Scene duration in seconds between 3 and 15"),
            "cameraMovement" to Schema.string("Camera movement e.g. Slow Push In, Aerial Glide"),
            "mood" to Schema.string("Emotional tone"),
            "visualTheme" to Schema.enumeration(listOf("MOUNTAIN", "CYBERPUNK", "SUNSET")),
            "headlineText" to Schema.string("Short punchy on-screen text headline")
          )
        ),
        "Ordered list of 3 to 6 storyboard scenes"
      )
    )
  )

  private val editorCommandSchema = Schema.obj(
    mapOf(
      "replySummary" to Schema.string("Clear explanation of the real timeline actions being applied"),
      "applyFilter" to Schema.enumeration(listOf("UNCHANGED") + VideoFilter.entries.map { it.name }),
      "applyEffect" to Schema.enumeration(listOf("UNCHANGED") + VideoEffect.entries.map { it.name }),
      "applyTransition" to Schema.enumeration(listOf("UNCHANGED") + TransitionType.entries.map { it.name }),
      "addTextHeadline" to Schema.string("New text overlay to add, or empty string if none"),
      "trimEachClipByMs" to Schema.integer("Milliseconds to trim from clip ends for tighter pacing, 0 if none"),
      "setSpeedPercent" to Schema.integer("Playback speed percent e.g. 100 for 1.0x, 125 for 1.25x, or 0 for unchanged"),
      "setAspectRatio" to Schema.enumeration(listOf("UNCHANGED") + AspectRatio.entries.map { it.name }),
      "duckBgmVolumePercent" to Schema.integer("BGM volume 0-100, or -1 for unchanged"),
      "generatedSubtitles" to Schema.array(
        Schema.obj(
          mapOf(
            "startMs" to Schema.integer("Start timestamp in ms"),
            "endMs" to Schema.integer("End timestamp in ms"),
            "text" to Schema.string("Spoken subtitle text"),
            "speaker" to Schema.string("Speaker label")
          )
        ),
        "Optional list of subtitle segments to add if requested, otherwise empty list"
      )
    )
  )

  private val transcriptionSchema = Schema.obj(
    mapOf(
      "detectedLanguage" to Schema.string("Detected primary spoken language"),
      "segments" to Schema.array(
        Schema.obj(
          mapOf(
            "startMs" to Schema.integer("Start time in milliseconds"),
            "endMs" to Schema.integer("End time in milliseconds"),
            "text" to Schema.string("Accurate spoken-word transcript segment without sound effects"),
            "speaker" to Schema.string("Speaker label e.g. Speaker 1")
          )
        ),
        "Chronological spoken subtitle segments"
      )
    )
  )

  private val codeBridgeSchema = Schema.obj(
    mapOf(
      "title" to Schema.string("Project title inferred from composition code"),
      "durationSec" to Schema.integer("Total composition duration in seconds (3 to 180)"),
      "fps" to Schema.integer("Frames per second (24, 30, or 60)"),
      "aspectRatio" to Schema.enumeration(AspectRatio.entries.map { it.name }),
      "headlineText" to Schema.string("Main on-screen title extracted from code"),
      "notes" to Schema.string("Brief technical explanation of how code mapped to timeline tracks"),
      "scenes" to Schema.array(
        Schema.obj(
          mapOf(
            "sceneNumber" to Schema.integer("1-indexed scene number"),
            "title" to Schema.string("Scene or sequence label"),
            "visualDescription" to Schema.string("Visual description extracted from code"),
            "voiceoverScript" to Schema.string("Caption or narration line"),
            "durationSec" to Schema.integer("Duration in seconds"),
            "cameraMovement" to Schema.string("Motion or transform style"),
            "mood" to Schema.string("Style mood"),
            "visualTheme" to Schema.enumeration(listOf("MOUNTAIN", "CYBERPUNK", "SUNSET")),
            "headlineText" to Schema.string("Overlay text for this scene")
          )
        )
      )
    )
  )

  private val repairSchema = Schema.obj(
    mapOf(
      "issueTitle" to Schema.string("Short diagnosis title"),
      "rootCause" to Schema.string("Clear technical root cause"),
      "suggestedPatch" to Schema.string("Minimal safe fixed code snippet"),
      "affectedLineNumbers" to Schema.array(Schema.integer("1-indexed line number")),
      "explanation" to Schema.string("Step-by-step explanation of why this patch resolves the issue")
    )
  )

  private val productionModel by lazy {
    Firebase.ai.generativeModel(
      modelName = MODEL_NAME,
      generationConfig = generationConfig {
        responseMimeType = "application/json"
        responseSchema = productionSchema
        temperature = 0.7f
      },
      systemInstruction = content {
        text(
          "You are the Lead Autonomous Video Director for MOTIONLAB AI. " +
            "Produce tight, cinematic, production-ready video storyboards with natural spoken voiceovers " +
            "matching the exact requested language (including Bengali when requested) and target duration."
        )
      }
    )
  }

  private val editorModel by lazy {
    Firebase.ai.generativeModel(
      modelName = MODEL_NAME,
      generationConfig = generationConfig {
        responseMimeType = "application/json"
        responseSchema = editorCommandSchema
        temperature = 0.4f
      },
      systemInstruction = content {
        text(
          "You are the MOTIONLAB AI Video Editing Assistant. Translate natural language editing requests " +
            "into exact structured timeline actions (filters, effects, transitions, text headlines, pacing trims, " +
            "speed, aspect ratio, BGM ducking, or subtitles). Only set actions the user asked for; leave others UNCHANGED/0/-1."
        )
      }
    )
  }

  private val sttModel by lazy {
    Firebase.ai.generativeModel(
      modelName = MODEL_NAME,
      generationConfig = generationConfig {
        responseMimeType = "application/json"
        responseSchema = transcriptionSchema
        temperature = 0.1f
      },
      systemInstruction = content {
        text(
          "You are a precision speech-to-text transcription engine. Transcribe ONLY actual human speech with " +
            "accurate millisecond timestamps suitable for .SRT subtitles. Ignore background music and silence."
        )
      }
    )
  }

  private val codeBridgeModel by lazy {
    Firebase.ai.generativeModel(
      modelName = MODEL_NAME,
      generationConfig = generationConfig {
        responseMimeType = "application/json"
        responseSchema = codeBridgeSchema
        temperature = 0.2f
      },
      systemInstruction = content {
        text(
          "You are the MOTIONLAB AI Code Bridge Compiler. Parse Remotion (React/TSX), MoviePy (Python), " +
            "or MotionLab Composition DSL code and map its sequences, durations, titles, fps, and aspect ratio " +
            "into structured editable video scenes."
        )
      }
    )
  }

  private val repairModel by lazy {
    Firebase.ai.generativeModel(
      modelName = MODEL_NAME,
      generationConfig = generationConfig {
        responseMimeType = "application/json"
        responseSchema = repairSchema
        temperature = 0.2f
      },
      systemInstruction = content {
        text(
          "You are the MOTIONLAB AI Developer Companion. Diagnose bugs, syntax errors, or sandbox issues " +
            "and propose a minimal, safe repair patch for user approval. Never hide errors."
        )
      }
    )
  }

  suspend fun generateProductionPlan(brief: CreativeBrief): GeneratedProductionPlan =
    withTimeout(TIMEOUT_MS) {
      try {
        val prompt = buildString {
          appendLine("Create a complete video production plan for the following brief:")
          appendLine("- Topic / Idea: ${brief.prompt}")
          appendLine("- Video Style: ${brief.style}")
          appendLine("- Target Duration: ${brief.durationSeconds} seconds")
          appendLine("- Aspect Ratio: ${brief.aspectRatio.label}")
          appendLine("- Voiceover Language: ${brief.language}")
          appendLine("- Voice Gender Preference: ${brief.voiceGender}")
          appendLine("- Tone: ${brief.tone}")
          appendLine("Ensure the sum of scene durations is close to ${brief.durationSeconds} seconds.")
          appendLine("Write voiceoverScript and headlineText in ${brief.language}.")
        }

        val response = productionModel.generateContent(prompt)
        val rawText = response.text ?: throw IllegalStateException("Gemini returned an empty response.")
        val json = JSONObject(rawText)

        val filterName = json.optString("suggestedFilter", VideoFilter.CINEMATIC.name)
        val filter = enumValues<VideoFilter>().firstOrNull { it.name == filterName } ?: VideoFilter.CINEMATIC

        val scenesArr = json.optJSONArray("scenes")
        val scenes = mutableListOf<GeneratedScenePlan>()
        if (scenesArr != null) {
          for (i in 0 until scenesArr.length()) {
            val s = scenesArr.getJSONObject(i)
            scenes.add(
              GeneratedScenePlan(
                sceneNumber = s.optInt("sceneNumber", i + 1),
                title = s.optString("title", "Scene ${i + 1}"),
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
        }
        if (scenes.isEmpty()) {
          throw IllegalStateException("Gemini returned zero storyboard scenes.")
        }

        GeneratedProductionPlan(
          projectTitle = json.optString("projectTitle", brief.prompt.take(40)).take(120),
          summary = json.optString("summary", brief.prompt),
          musicMood = json.optString("musicMood", "Ambient Electronic"),
          suggestedFilter = filter,
          scenes = scenes
        )
      } catch (e: CancellationException) {
        throw e
      }
    }

  suspend fun interpretEditorCommand(
    project: MotionLabProject,
    selectedClipId: String?,
    userPrompt: String
  ): AiEditorActionPlan = withTimeout(TIMEOUT_MS) {
    try {
      val contextPrompt = buildString {
        appendLine("Current project: '${project.title}'")
        appendLine("Duration: ${project.durationMs}ms, Aspect: ${project.aspectRatio.name}, Clips: ${project.videoClips.size}, Subtitles: ${project.subtitles.size}, Audio tracks: ${project.audioTracks.size}")
        appendLine("Selected clip ID: ${selectedClipId ?: "none"}")
        appendLine("User editing request: $userPrompt")
        appendLine("Return structured actions to execute on this timeline.")
      }

      val response = editorModel.generateContent(contextPrompt)
      val rawText = response.text ?: throw IllegalStateException("Gemini returned an empty response.")
      val json = JSONObject(rawText)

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
          val obj = subsArr.getJSONObject(i)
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

      AiEditorActionPlan(
        replySummary = json.optString("replySummary", "Applied AI timeline edits."),
        applyFilter = enumValues<VideoFilter>().firstOrNull { it.name == filterStr },
        applyEffect = enumValues<VideoEffect>().firstOrNull { it.name == effectStr },
        applyTransition = enumValues<TransitionType>().firstOrNull { it.name == transStr },
        addTextHeadline = headline,
        addSubtitles = subs,
        trimEachClipByMs = json.optLong("trimEachClipByMs", 0L).coerceIn(0L, 5000L),
        setSpeed = if (speedPct in 25..400) speedPct / 100f else null,
        setAspectRatio = enumValues<AspectRatio>().firstOrNull { it.name == aspectStr },
        duckBgmVolume = if (bgmPct in 0..100) bgmPct / 100f else null
      )
    } catch (e: CancellationException) {
      throw e
    }
  }

  suspend fun transcribeAudioFile(
    audioFile: File,
    mimeType: String,
    languageHint: String
  ): Pair<String, List<SubtitleItem>> = withTimeout(TIMEOUT_MS) {
    try {
      if (!audioFile.exists() || audioFile.length() == 0L) {
        throw IllegalArgumentException("Audio file does not exist or is empty on device.")
      }
      if (audioFile.length() > MAX_INLINE_AUDIO_BYTES) {
        throw IllegalArgumentException("Audio file exceeds the 18 MB inline transcription limit.")
      }
      val bytes = audioFile.readBytes()
      val safeMime = mimeType.ifBlank { "audio/wav" }

      val response = sttModel.generateContent(
        content {
          inlineData(bytes, safeMime)
          text(
            "Transcribe all spoken words from this audio into accurate millisecond-timed subtitle segments. " +
              "Language hint: $languageHint. Exclude background music and non-speech noises."
          )
        }
      )
      val rawText = response.text ?: throw IllegalStateException("Gemini transcription returned empty text.")
      val json = JSONObject(rawText)
      val detectedLang = json.optString("detectedLanguage", languageHint)
      val segArr = json.optJSONArray("segments")
      val results = mutableListOf<SubtitleItem>()
      if (segArr != null) {
        for (i in 0 until segArr.length()) {
          val s = segArr.getJSONObject(i)
          val text = s.optString("text", "").trim()
          if (text.isNotBlank()) {
            val start = s.optLong("startMs", i * 2500L).coerceAtLeast(0L)
            val end = s.optLong("endMs", start + 2400L).coerceAtLeast(start + 400L)
            results.add(
              SubtitleItem(
                id = "stt_${System.currentTimeMillis()}_$i",
                index = i + 1,
                startMs = start,
                endMs = end,
                text = text,
                speaker = s.optString("speaker", "Speaker 1")
              )
            )
          }
        }
      }
      detectedLang to results
    } catch (e: CancellationException) {
      throw e
    }
  }

  suspend fun analyzeCodeComposition(
    code: String,
    framework: CodeFramework
  ): AiCodeBridgeAnalysis = withTimeout(TIMEOUT_MS) {
    try {
      val prompt = buildString {
        appendLine("Analyze this ${framework.displayName} video composition code and map it to MOTIONLAB AI editable scenes:")
        appendLine(code.take(12000))
      }
      val response = codeBridgeModel.generateContent(prompt)
      val rawText = response.text ?: throw IllegalStateException("Gemini Code Bridge returned empty response.")
      val json = JSONObject(rawText)
      val aspect = enumValues<AspectRatio>().firstOrNull { it.name == json.optString("aspectRatio") }
        ?: AspectRatio.RATIO_16_9
      val scenesArr = json.optJSONArray("scenes")
      val scenes = mutableListOf<GeneratedScenePlan>()
      if (scenesArr != null) {
        for (i in 0 until scenesArr.length()) {
          val s = scenesArr.getJSONObject(i)
          scenes.add(
            GeneratedScenePlan(
              sceneNumber = s.optInt("sceneNumber", i + 1),
              title = s.optString("title", "Sequence ${i + 1}"),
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
      }
      AiCodeBridgeAnalysis(
        title = json.optString("title", "Code Composition").take(120),
        durationSec = json.optInt("durationSec", 15).coerceIn(3, 180),
        fps = json.optInt("fps", 30).let { if (it in listOf(24, 30, 60)) it else 30 },
        aspectRatio = aspect,
        headlineText = json.optString("headlineText", "Code Sequence"),
        scenes = scenes,
        notes = json.optString("notes", "Mapped composition to native MOTIONLAB AI tracks.")
      )
    } catch (e: CancellationException) {
      throw e
    }
  }

  suspend fun diagnoseAndRepairCode(
    code: String,
    errorContext: String
  ): CodeRepairProposal = withTimeout(TIMEOUT_MS) {
    try {
      val prompt = buildString {
        appendLine("Diagnose the following issue and produce a minimal safe repair patch:")
        appendLine("Error / Diagnostic Context: $errorContext")
        appendLine("Code:")
        appendLine(code.take(12000))
      }
      val response = repairModel.generateContent(prompt)
      val rawText = response.text ?: throw IllegalStateException("AI Developer Companion returned empty response.")
      val json = JSONObject(rawText)
      val linesArr = json.optJSONArray("affectedLineNumbers")
      val lineNums = mutableListOf<Int>()
      if (linesArr != null) {
        for (i in 0 until linesArr.length()) {
          lineNums.add(linesArr.optInt(i, 1))
        }
      }
      CodeRepairProposal(
        issueTitle = json.optString("issueTitle", "Diagnostic Findings"),
        rootCause = json.optString("rootCause", "Detected code structure or sandbox issue."),
        suggestedPatch = json.optString("suggestedPatch", code),
        affectedLineNumbers = if (lineNums.isEmpty()) listOf(1) else lineNums,
        explanation = json.optString("explanation", "Review and approve this patch before applying.")
      )
    } catch (e: CancellationException) {
      throw e
    }
  }

  private val developerChatModel by lazy {
    Firebase.ai.generativeModel(
      modelName = MODEL_NAME,
      generationConfig = generationConfig {
        temperature = 0.45f
      }
    )
  }

  suspend fun runDeveloperPrompt(
    systemPrompt: String,
    userPrompt: String
  ): String = withTimeout(TIMEOUT_MS) {
    try {
      val combined = buildString {
        if (systemPrompt.isNotBlank()) {
          appendLine("System Instructions: ${systemPrompt.take(2000)}")
          appendLine()
        }
        append(userPrompt.take(16000))
      }
      val response = developerChatModel.generateContent(combined)
      response.text?.trim()?.takeIf { it.isNotBlank() }
        ?: throw IllegalStateException("Gemini returned an empty response.")
    } catch (e: CancellationException) {
      throw e
    }
  }
}

