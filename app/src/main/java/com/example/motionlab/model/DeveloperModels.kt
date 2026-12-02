package com.example.motionlab.model

import com.example.motionlab.service.GeneratedScenePlan

/**
 * Unified data models for MOTIONLAB AI Developer Mode, Claude Studio,
 * Third-Party System, External Voice Studio, Internal Agent Management,
 * Agent Orchestration, MCP Servers, and Encrypted API Key Management.
 *
 * SECURITY RULE: Raw API keys and bearer tokens are NEVER stored inside these
 * models or synced to Firestore. Only a non-secret `vaultKeyId` reference is stored,
 * while actual secrets live encrypted in SecureKeyVault (Android Keystore AES-GCM).
 */

enum class LlmProtocol(val displayName: String, val defaultBaseUrl: String) {
  FIREBASE_GEMINI("Firebase AI Logic (Gemini)", "firebase://ai-logic"),
  ANTHROPIC("Anthropic Messages API", "https://api.anthropic.com"),
  OPENAI_COMPATIBLE("OpenAI-Compatible Chat API", "https://api.openai.com"),
  OPENROUTER("OpenRouter API", "https://openrouter.ai/api"),
  GROQ("Groq Fast Inference API", "https://api.groq.com/openai"),
  LOCAL_LLM("Local LLM (Ollama / LM Studio)", "http://10.0.2.2:11434"),
  CUSTOM_HTTP("Custom HTTP JSON API", "")
}

enum class AuthMethod(val displayName: String, val defaultHeader: String, val prefix: String) {
  NONE("No Auth (Local / App Check)", "", ""),
  BEARER_TOKEN("Bearer Token", "Authorization", "Bearer "),
  X_API_KEY("X-API-Key Header", "x-api-key", ""),
  XI_API_KEY("xi-api-key (ElevenLabs)", "xi-api-key", ""),
  X_GOOG_API_KEY("X-Goog-Api-Key (Google)", "X-Goog-Api-Key", ""),
  CUSTOM_HEADER("Custom Header", "X-Custom-Key", "")
}

enum class ConnectionStatus(val label: String) {
  NOT_CONFIGURED("Not Configured"),
  UNTESTED("Saved • Untested"),
  CONNECTED("Connected"),
  FAILED("Connection Failed"),
  DISABLED("Disabled")
}

data class ExternalAiProvider(
  val id: String,
  val name: String,
  val protocol: LlmProtocol,
  val baseUrl: String,
  val authMethod: AuthMethod,
  val customHeaderName: String = "",
  val vaultKeyId: String = "",
  val enabled: Boolean = true,
  val isBuiltIn: Boolean = false,
  val isBillable: Boolean = false,
  val discoveredModels: List<String> = emptyList(),
  val manualModels: List<String> = emptyList(),
  val selectedModel: String = "",
  val supportsFileAttachments: Boolean = true,
  val connectionStatus: ConnectionStatus = ConnectionStatus.UNTESTED,
  val lastLatencyMs: Long = 0L,
  val lastError: String = "",
  val usageInfo: String = "No usage data reported yet",
  val updatedAt: Long = System.currentTimeMillis()
) {
  val allModels: List<String>
    get() = (discoveredModels + manualModels).distinct().filter { it.isNotBlank() }

  val activeModel: String
    get() = selectedModel.ifBlank { allModels.firstOrNull().orEmpty() }
}

data class ExternalConnectedAgent(
  val id: String,
  val name: String,
  val subtitle: String,
  val providerId: String,
  val modelId: String,
  val systemPrompt: String = "You are a helpful AI production and software engineering assistant for MOTIONLAB AI.",
  val enabled: Boolean = true,
  val supportsCodeAttachments: Boolean = true,
  val defaultTask: String = "Script & Storyboard",
  val createdAt: Long = System.currentTimeMillis()
)

data class AgentChatMessage(
  val id: String,
  val threadId: String,
  val role: String, // "user", "assistant", "system"
  val content: String,
  val attachmentName: String = "",
  val attachmentContent: String = "",
  val providerName: String = "",
  val modelId: String = "",
  val latencyMs: Long = 0L,
  val tokenUsage: String = "",
  val isError: Boolean = false,
  val timestamp: Long = System.currentTimeMillis()
)

// ------------------------------------------------------------------
// Voice API Providers & External Voice Studio
// ------------------------------------------------------------------
enum class VoiceProviderType(
  val displayName: String,
  val subtitle: String,
  val defaultBaseUrl: String,
  val defaultModels: List<String>,
  val supportsVoiceCloningApi: Boolean,
  val isBillable: Boolean
) {
  ELEVENLABS(
    displayName = "ElevenLabs",
    subtitle = "Premium Voice AI",
    defaultBaseUrl = "https://api.elevenlabs.io",
    defaultModels = listOf("eleven_multilingual_v2", "eleven_turbo_v2_5", "eleven_flash_v2_5", "eleven_monolingual_v1"),
    supportsVoiceCloningApi = true,
    isBillable = true
  ),
  CARTESIA(
    displayName = "Cartesia",
    subtitle = "Ultra-Fast Sonic TTS",
    defaultBaseUrl = "https://api.cartesia.ai",
    defaultModels = listOf("sonic-2", "sonic-multilingual", "sonic-english"),
    supportsVoiceCloningApi = false,
    isBillable = true
  ),
  GOOGLE_CLOUD_TTS(
    displayName = "Google Cloud TTS",
    subtitle = "Neural2 & Studio Voices",
    defaultBaseUrl = "https://texttospeech.googleapis.com",
    defaultModels = listOf("Standard", "WaveNet", "Neural2", "Studio"),
    supportsVoiceCloningApi = false,
    isBillable = true
  ),
  OPENAI_AUDIO(
    displayName = "OpenAI Audio",
    subtitle = "TTS & Audio Speech",
    defaultBaseUrl = "https://api.openai.com",
    defaultModels = listOf("gpt-4o-mini-tts", "tts-1", "tts-1-hd"),
    supportsVoiceCloningApi = false,
    isBillable = true
  ),
  PLAYHT(
    displayName = "PlayHT",
    subtitle = "PlayHT 2.0 / 3.0 Mini",
    defaultBaseUrl = "https://api.play.ht",
    defaultModels = listOf("Play3.0-mini", "PlayHT2.0-turbo", "PlayHT2.0"),
    supportsVoiceCloningApi = false,
    isBillable = true
  ),
  ANDROID_LOCAL_TTS(
    displayName = "On-Device Android TTS",
    subtitle = "Free Offline WAV Engine",
    defaultBaseUrl = "local://android-tts",
    defaultModels = listOf("android.speech.tts"),
    supportsVoiceCloningApi = false,
    isBillable = false
  ),
  CUSTOM(
    displayName = "Custom Provider",
    subtitle = "Add Your Own Voice API",
    defaultBaseUrl = "",
    defaultModels = listOf("default"),
    supportsVoiceCloningApi = false,
    isBillable = true
  )
}

data class VoiceCatalogEntry(
  val voiceId: String,
  val name: String,
  val language: String = "Multi",
  val category: String = "",
  val previewUrl: String = ""
)

data class VoiceProviderConfig(
  val id: String,
  val name: String,
  val type: VoiceProviderType,
  val baseUrl: String,
  val endpointPath: String = "",
  val authMethod: AuthMethod = AuthMethod.XI_API_KEY,
  val customHeaderName: String = "",
  val secondaryUserId: String = "", // e.g., PlayHT X-USER-ID
  val vaultKeyId: String = "",
  val enabled: Boolean = true,
  val selectedModel: String = "",
  val selectedVoiceId: String = "",
  val discoveredVoices: List<VoiceCatalogEntry> = emptyList(),
  val customRequestTemplate: String = """{"text":"{{text}}","voice_id":"{{voice}}","model_id":"{{model}}"}""",
  val customResponseMode: String = "BINARY_AUDIO", // BINARY_AUDIO or BASE64_JSON
  val customBase64Field: String = "audioContent",
  val outputFormat: String = "mp3", // mp3 or wav
  val connectionStatus: ConnectionStatus = ConnectionStatus.NOT_CONFIGURED,
  val quotaSummary: String = "Connect & test to read account quota",
  val canUseVoiceCloning: Boolean = false,
  val lastError: String = "",
  val updatedAt: Long = System.currentTimeMillis()
)

data class VoiceGenerationParams(
  val stability: Float = 0.50f,         // ElevenLabs
  val similarityBoost: Float = 0.75f,   // ElevenLabs
  val style: Float = 0.0f,              // ElevenLabs
  val useSpeakerBoost: Boolean = true,  // ElevenLabs
  val speed: Float = 1.0f,              // ElevenLabs, Cartesia, Google, OpenAI
  val pitch: Float = 0.0f,              // Google Cloud TTS (-20..20), Local TTS
  val emotion: String = "neutral",      // Cartesia sonic controls
  val languageCode: String = "en"       // Cartesia / Google / Local
)

data class GeneratedVoiceAsset(
  val id: String,
  val providerId: String,
  val providerName: String,
  val providerType: VoiceProviderType,
  val voiceId: String,
  val voiceName: String,
  val modelId: String,
  val text: String,
  val characterCount: Int,
  val filePath: String,
  val format: String,
  val durationMs: Long,
  val sizeBytes: Long,
  val costEstimateNote: String,
  val createdAt: Long = System.currentTimeMillis()
)

// ------------------------------------------------------------------
// Internal Agent Management & Granular Tool Permissions
// ------------------------------------------------------------------
enum class InternalAgentRole(
  val displayName: String,
  val shortDescription: String,
  val defaultInstructions: String
) {
  PRODUCTION(
    "Production Agent",
    "Video Generation & Orchestration Expert",
    "Analyze creative briefs, plan multi-scene timelines, coordinate script, voiceover, subtitles, and quality checks."
  ),
  DEVELOPER(
    "Developer Agent",
    "Code, Validation & Debugging Expert",
    "Inspect permitted project code, diagnose compilation/validation errors, and propose minimal reviewed patches."
  ),
  RESEARCH(
    "Research Agent",
    "Topic Research & Fact Structuring",
    "Gather structured talking points, hooks, audience insights, and concise visual references for video scripts."
  ),
  SCRIPT(
    "Script Agent",
    "Script Writing & Storyboard Expert",
    "Write engaging narration scripts with clear scene pacing, visual directions, and kinetic on-screen headlines."
  ),
  AUDIO(
    "Audio Agent",
    "Audio & Voice Synthesis Expert",
    "Coordinate voice selection, narration synthesis via configured voice providers, and timeline audio synchronization."
  ),
  SUBTITLE(
    "Subtitle Agent",
    "SRT Timing & Caption Alignment",
    "Generate accurate, readable, millisecond-synced SRT subtitles matched to narration pacing and language."
  ),
  QUALITY(
    "Quality Agent",
    "Project QA & Continuity Inspector",
    "Audit video timelines, clip integrity, audio files, subtitle timing overlaps, and export readiness."
  )
}

enum class ToolPermission(
  val label: String,
  val description: String,
  val requiresApproval: Boolean
) {
  READ_PROJECT("Read Project", "Inspect project metadata, timeline, scenes, and subtitles", false),
  READ_ASSETS("Read Assets", "Inspect media library records and durations", false),
  GENERATE_CODE("Generate Code", "Draft Remotion, MoviePy, or MotionLab DSL code proposals", false),
  MODIFY_PROJECT_FILES("Modify Project Files", "Apply edits to timeline, scenes, or code files", true),
  GENERATE_AUDIO("Generate Audio", "Synthesize voiceovers via local TTS or configured Voice APIs", true),
  EXECUTE_RENDERING("Execute Rendering", "Trigger hardware H.264 MP4 rendering", true),
  EXPORT_FILES("Export Files", "Write exported MP4, SRT, or .motionlab.json files", true),
  EXTERNAL_API_CALLS("External API Calls", "Send requests to user-configured third-party endpoints", true)
}

data class InternalAgentConfig(
  val id: String,
  val name: String,
  val role: InternalAgentRole,
  val description: String,
  val providerId: String,
  val modelId: String,
  val systemInstructions: String,
  val permissions: Set<ToolPermission>,
  val allowedProjectIds: Set<String> = emptySet(), // empty = active project only
  val enabled: Boolean = true,
  val executionCount: Int = 0,
  val lastRunSummary: String = "Not executed yet",
  val updatedAt: Long = System.currentTimeMillis()
)

data class AgentExecutionLog(
  val id: String,
  val agentId: String,
  val agentName: String,
  val action: String,
  val providerUsed: String,
  val status: String, // SUCCESS, BLOCKED, FAILED, PENDING_APPROVAL
  val detail: String,
  val latencyMs: Long = 0L,
  val timestamp: Long = System.currentTimeMillis()
)

// ------------------------------------------------------------------
// MCP Servers & Diagnostics
// ------------------------------------------------------------------
data class McpToolInfo(
  val name: String,
  val description: String
)

data class McpServerConfig(
  val id: String,
  val name: String,
  val serverUrl: String,
  val transport: String = "HTTP_JSON_RPC",
  val authMethod: AuthMethod = AuthMethod.BEARER_TOKEN,
  val customHeaderName: String = "",
  val vaultKeyId: String = "",
  val enabled: Boolean = true,
  val allowLocalHttp: Boolean = false,
  val connectionStatus: ConnectionStatus = ConnectionStatus.UNTESTED,
  val serverVersion: String = "",
  val discoveredTools: List<McpToolInfo> = emptyList(),
  val grantedPermissions: Set<ToolPermission> = emptySet(), // Deny-by-default!
  val lastError: String = "",
  val updatedAt: Long = System.currentTimeMillis()
)

data class ApiDiagnosticEvent(
  val id: String,
  val source: String, // e.g. "ElevenLabs", "Anthropic", "Cartesia", "MCP"
  val endpoint: String,
  val httpStatus: Int,
  val latencyMs: Long,
  val success: Boolean,
  val summary: String,
  val timestamp: Long = System.currentTimeMillis()
)

// ------------------------------------------------------------------
// Claude Studio Workflow State
// ------------------------------------------------------------------
enum class ClaudeConnectionMode(val displayName: String, val badge: String, val explanation: String) {
  ANTHROPIC_API(
    "Anthropic API",
    "Direct API",
    "Real HTTPS calls to api.anthropic.com/v1/messages using your encrypted Anthropic API key."
  ),
  CLAUDE_CODE_BRIDGE(
    "Claude Code",
    "CLI / MCP Bridge",
    "Export project context packets & connect a local/remote Claude Code MCP bridge endpoint. Android cannot spawn desktop CLI binaries locally."
  ),
  CLAUDE_AI_WORKFLOW(
    "Claude.ai Workflow",
    "Copy / Clipboard",
    "Claude.ai personal web sessions have no public remote-control API. Copy structured context briefs for Claude.ai and import returned code via Android clipboard with preview."
  )
}

// ------------------------------------------------------------------
// Multi-Agent Orchestrator State
// ------------------------------------------------------------------
enum class OrchestratorPhase {
  IDLE,
  PLANNING,
  RESEARCHING,
  SCRIPTING,
  AWAITING_SCRIPT_APPROVAL,
  AWAITING_BILLABLE_VOICE_APPROVAL,
  SYNTHESIZING_AUDIO,
  GENERATING_SUBTITLES,
  ASSEMBLING_TIMELINE,
  QUALITY_CHECK,
  COMPLETED,
  FAILED
}

data class OrchestratorRunState(
  val runId: String = "",
  val briefPrompt: String = "",
  val phase: OrchestratorPhase = OrchestratorPhase.IDLE,
  val progress: Float = 0f,
  val statusMessage: String = "",
  val researchNotes: String = "",
  val draftScriptTitle: String = "",
  val draftScenes: List<GeneratedScenePlan> = emptyList(),
  val selectedVoiceProviderId: String = "voice_android_local",
  val voiceProviderIsBillable: Boolean = false,
  val generatedAudioPath: String = "",
  val assembledProject: MotionLabProject? = null,
  val qualityScore: Int = 0,
  val logs: List<String> = emptyList(),
  val errorMessage: String? = null
)
