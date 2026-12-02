package com.example.motionlab.service

import android.content.Context
import android.content.SharedPreferences
import com.example.motionlab.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Single shared source of truth & permanent local registry for ALL MOTIONLAB AI providers,
 * voice APIs, MCP servers, external agents, and internal agent assignments.
 *
 * Uses synchronous `commit()` on every write so configurations survive app restarts and updates
 * permanently until explicitly deleted by the user, even offline without Google Sign-In.
 * Raw API keys NEVER touch this file — they stay exclusively inside AES-256-GCM [SecureKeyVault].
 */
class ActiveAiProviderRegistry(
  appContext: Context,
  private val keyVault: SecureKeyVault
) {
  private val prefs: SharedPreferences =
    appContext.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  private val _providers = MutableStateFlow(loadInitialProviders())
  val providers: StateFlow<List<ExternalAiProvider>> = _providers.asStateFlow()

  private val _globalDefaultProviderId = MutableStateFlow(loadGlobalDefaultId(_providers.value))
  val globalDefaultProviderId: StateFlow<String> = _globalDefaultProviderId.asStateFlow()

  fun updateProviders(updatedList: List<ExternalAiProvider>) {
    _providers.value = updatedList
    persistProviders(updatedList)
    if (updatedList.none { it.id == _globalDefaultProviderId.value && it.enabled }) {
      val fallback = updatedList.firstOrNull { it.enabled && isProviderReady(it) }?.id
        ?: updatedList.firstOrNull { it.protocol == LlmProtocol.FIREBASE_GEMINI }?.id
        ?: BUILT_IN_GEMINI_ID
      setGlobalDefaultProvider(fallback)
    }
  }

  fun upsertProvider(provider: ExternalAiProvider) {
    val cur = _providers.value
    val updated = if (cur.any { it.id == provider.id }) {
      cur.map { if (it.id == provider.id) provider else it }
    } else {
      cur + provider
    }
    updateProviders(updated)
  }

  fun setGlobalDefaultProvider(providerId: String) {
    val clean = providerId.trim()
    if (clean.isBlank()) return
    _globalDefaultProviderId.value = clean
    prefs.edit().putString(KEY_GLOBAL_DEFAULT_ID, clean).commit()
  }

  fun isProviderReady(provider: ExternalAiProvider): Boolean {
    if (!provider.enabled) return false
    if (provider.protocol == LlmProtocol.FIREBASE_GEMINI) return true
    val hasAuth = provider.authMethod == AuthMethod.NONE || keyVault.hasKey(provider.vaultKeyId)
    val hasModel = provider.activeModel.isNotBlank()
    return hasAuth && hasModel
  }

  /**
   * Resolves the effective (provider, modelId) pair to run any AI feature:
   * 1. Explicit [preferredProviderId] if enabled and ready
   * 2. User-selected [globalDefaultProviderId] if enabled and ready
   * 3. Any enabled CONNECTED external provider that has credentials + model
   * 4. Built-in Firebase AI Logic (Gemini)
   */
  fun resolveEffectiveProvider(
    preferredProviderId: String? = null,
    preferredModelId: String = ""
  ): Pair<ExternalAiProvider, String> {
    val list = _providers.value
    val preferred = preferredProviderId?.let { pid ->
      list.firstOrNull { it.id == pid && isProviderReady(it) }
    }
    val chosen = preferred
      ?: list.firstOrNull { it.id == _globalDefaultProviderId.value && isProviderReady(it) }
      ?: list.firstOrNull { !it.isBuiltIn && it.connectionStatus == ConnectionStatus.CONNECTED && isProviderReady(it) }
      ?: list.firstOrNull { it.protocol == LlmProtocol.FIREBASE_GEMINI && it.enabled }
      ?: list.firstOrNull { it.enabled }
      ?: defaultAiProviders().first()

    val resolvedModel = resolveSafeModelId(chosen, preferredModelId)
    return chosen to resolvedModel
  }

  fun resolveSafeModelId(provider: ExternalAiProvider, requestedModelId: String = ""): String {
    if (provider.protocol == LlmProtocol.FIREBASE_GEMINI) {
      return GeminiAiService.MODEL_NAME
    }
    val req = requestedModelId.trim()
    val looksLikeStaleGemini = req.startsWith("gemini-", ignoreCase = true) &&
      req !in provider.discoveredModels &&
      req !in provider.manualModels
    return when {
      req.isNotBlank() && !looksLikeStaleGemini -> req
      provider.activeModel.isNotBlank() -> provider.activeModel
      else -> ""
    }
  }

  fun activeProviderDisplayLabel(): String {
    val (prov, model) = resolveEffectiveProvider()
    val shortName = prov.name.substringBefore(" (")
    return if (model.isNotBlank()) "$shortName • $model" else shortName
  }

  // ------------------------------------------------------------------
  // Permanent Local Persistence: Voice Providers
  // ------------------------------------------------------------------
  fun loadVoiceProviders(defaults: List<VoiceProviderConfig>): List<VoiceProviderConfig> {
    val raw = prefs.getString(KEY_VOICE_PROVIDERS_JSON, null) ?: return defaults
    return try {
      val arr = JSONArray(raw)
      val saved = (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val id = o.optString("id")
        if (id.isBlank()) return@mapNotNull null
        val type = VoiceProviderType.entries.firstOrNull { it.name == o.optString("type") }
          ?: VoiceProviderType.CUSTOM
        val authMethod = AuthMethod.entries.firstOrNull { it.name == o.optString("authMethod") }
          ?: AuthMethod.BEARER_TOKEN
        val status = ConnectionStatus.entries.firstOrNull { it.name == o.optString("connectionStatus") }
          ?: ConnectionStatus.UNTESTED
        val vaultKeyId = o.optString("vaultKeyId", "")
        val hasStoredKey = authMethod == AuthMethod.NONE || keyVault.hasKey(vaultKeyId)
        val resolvedStatus = when {
          type == VoiceProviderType.ANDROID_LOCAL_TTS -> ConnectionStatus.CONNECTED
          !o.optBoolean("enabled", true) -> ConnectionStatus.DISABLED
          !hasStoredKey -> ConnectionStatus.NOT_CONFIGURED
          status == ConnectionStatus.NOT_CONFIGURED -> ConnectionStatus.UNTESTED
          else -> status
        }
        val voicesArr = o.optJSONArray("discoveredVoices")
        val voices = if (voicesArr != null) {
          (0 until voicesArr.length()).mapNotNull { vi ->
            val vo = voicesArr.optJSONObject(vi) ?: return@mapNotNull null
            val vid = vo.optString("voiceId")
            if (vid.isBlank()) return@mapNotNull null
            VoiceCatalogEntry(
              voiceId = vid,
              name = vo.optString("name", vid),
              language = vo.optString("language", "Multilingual"),
              category = vo.optString("category", "provider"),
              previewUrl = vo.optString("previewUrl", "")
            )
          }
        } else {
          emptyList()
        }
        VoiceProviderConfig(
          id = id,
          name = o.optString("name", type.displayName),
          type = type,
          baseUrl = o.optString("baseUrl", type.defaultBaseUrl),
          endpointPath = o.optString("endpointPath", ""),
          authMethod = authMethod,
          customHeaderName = o.optString("customHeaderName", ""),
          vaultKeyId = vaultKeyId,
          secondaryUserId = o.optString("secondaryUserId", ""),
          enabled = o.optBoolean("enabled", true),
          discoveredVoices = voices,
          selectedVoiceId = o.optString("selectedVoiceId", ""),
          selectedModel = o.optString("selectedModel", ""),
          outputFormat = o.optString("outputFormat", "mp3"),
          customResponseMode = o.optString("customResponseMode", "BINARY_AUDIO"),
          connectionStatus = resolvedStatus,
          quotaSummary = o.optString("quotaSummary", ""),
          canUseVoiceCloning = o.optBoolean("canUseVoiceCloning", false),
          lastError = o.optString("lastError", ""),
          updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
        )
      }
      if (saved.isEmpty()) return defaults
      val savedById = saved.associateBy { it.id }
      val mergedDefaults = defaults.map { d -> savedById[d.id] ?: d }
      val extras = saved.filter { s -> defaults.none { it.id == s.id } }
      mergedDefaults + extras
    } catch (_: Exception) {
      defaults
    }
  }

  fun saveVoiceProviders(list: List<VoiceProviderConfig>) {
    val arr = JSONArray()
    list.forEach { v ->
      val voicesJson = JSONArray()
      v.discoveredVoices.forEach { vc ->
        voicesJson.put(
          JSONObject().apply {
            put("voiceId", vc.voiceId)
            put("name", vc.name)
            put("language", vc.language)
            put("category", vc.category)
            put("previewUrl", vc.previewUrl)
          }
        )
      }
      arr.put(
        JSONObject().apply {
          put("id", v.id)
          put("name", v.name)
          put("type", v.type.name)
          put("baseUrl", v.baseUrl)
          put("endpointPath", v.endpointPath)
          put("authMethod", v.authMethod.name)
          put("customHeaderName", v.customHeaderName)
          put("vaultKeyId", v.vaultKeyId)
          put("secondaryUserId", v.secondaryUserId)
          put("enabled", v.enabled)
          put("discoveredVoices", voicesJson)
          put("selectedVoiceId", v.selectedVoiceId)
          put("selectedModel", v.selectedModel)
          put("outputFormat", v.outputFormat)
          put("customResponseMode", v.customResponseMode)
          put("connectionStatus", v.connectionStatus.name)
          put("quotaSummary", v.quotaSummary)
          put("canUseVoiceCloning", v.canUseVoiceCloning)
          put("lastError", v.lastError)
          put("updatedAt", v.updatedAt)
        }
      )
    }
    prefs.edit().putString(KEY_VOICE_PROVIDERS_JSON, arr.toString()).commit()
  }

  // ------------------------------------------------------------------
  // Permanent Local Persistence: MCP Servers
  // ------------------------------------------------------------------
  fun loadMcpServers(): List<McpServerConfig> {
    val raw = prefs.getString(KEY_MCP_SERVERS_JSON, null) ?: return emptyList()
    return try {
      val arr = JSONArray(raw)
      (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val id = o.optString("id")
        if (id.isBlank()) return@mapNotNull null
        val authMethod = AuthMethod.entries.firstOrNull { it.name == o.optString("authMethod") }
          ?: AuthMethod.NONE
        val status = ConnectionStatus.entries.firstOrNull { it.name == o.optString("connectionStatus") }
          ?: ConnectionStatus.UNTESTED
        val perms = jsonArrayToStrings(o.optJSONArray("grantedPermissions"))
          .mapNotNull { name -> ToolPermission.entries.firstOrNull { it.name == name } }
          .toSet()
        val toolsArr = o.optJSONArray("discoveredTools")
        val tools = if (toolsArr != null) {
          (0 until toolsArr.length()).mapNotNull { ti ->
            val to = toolsArr.optJSONObject(ti) ?: return@mapNotNull null
            val tname = to.optString("name")
            if (tname.isBlank()) return@mapNotNull null
            McpToolInfo(
              name = tname,
              description = to.optString("description", "")
            )
          }
        } else {
          emptyList()
        }
        McpServerConfig(
          id = id,
          name = o.optString("name", "MCP Server"),
          serverUrl = o.optString("serverUrl", ""),
          transport = o.optString("transport", "HTTP_JSON_RPC"),
          authMethod = authMethod,
          customHeaderName = o.optString("customHeaderName", ""),
          vaultKeyId = o.optString("vaultKeyId", ""),
          enabled = o.optBoolean("enabled", true),
          allowLocalHttp = o.optBoolean("allowLocalHttp", false),
          grantedPermissions = perms,
          discoveredTools = tools,
          connectionStatus = status,
          serverVersion = o.optString("serverVersion", ""),
          lastError = o.optString("lastError", ""),
          updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
        )
      }
    } catch (_: Exception) {
      emptyList()
    }
  }

  fun saveMcpServers(servers: List<McpServerConfig>) {
    val arr = JSONArray()
    servers.forEach { s ->
      val toolsJson = JSONArray()
      s.discoveredTools.forEach { t ->
        toolsJson.put(
          JSONObject().apply {
            put("name", t.name)
            put("description", t.description)
          }
        )
      }
      arr.put(
        JSONObject().apply {
          put("id", s.id)
          put("name", s.name)
          put("serverUrl", s.serverUrl)
          put("transport", s.transport)
          put("authMethod", s.authMethod.name)
          put("customHeaderName", s.customHeaderName)
          put("vaultKeyId", s.vaultKeyId)
          put("enabled", s.enabled)
          put("allowLocalHttp", s.allowLocalHttp)
          put("grantedPermissions", JSONArray(s.grantedPermissions.map { it.name }))
          put("discoveredTools", toolsJson)
          put("connectionStatus", s.connectionStatus.name)
          put("serverVersion", s.serverVersion)
          put("lastError", s.lastError)
          put("updatedAt", s.updatedAt)
        }
      )
    }
    prefs.edit().putString(KEY_MCP_SERVERS_JSON, arr.toString()).commit()
  }

  fun loadRequireBillableConfirmation(): Boolean =
    prefs.getBoolean(KEY_BILLABLE_CONFIRM, true)

  fun saveRequireBillableConfirmation(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_BILLABLE_CONFIRM, enabled).commit()
  }

  // ------------------------------------------------------------------
  // Permanent Local Persistence: External Agents & Internal Agent Assignments
  // ------------------------------------------------------------------
  fun loadSavedExternalAgents(): List<ExternalConnectedAgent> {
    val raw = prefs.getString(KEY_EXTERNAL_AGENTS, null) ?: return emptyList()
    return try {
      val arr = JSONArray(raw)
      (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val id = o.optString("id")
        if (id.isBlank()) return@mapNotNull null
        ExternalConnectedAgent(
          id = id,
          name = o.optString("name", "AI Agent"),
          subtitle = o.optString("subtitle", "Connected AI Agent"),
          providerId = o.optString("providerId", ""),
          modelId = o.optString("modelId", ""),
          systemPrompt = o.optString("systemPrompt", ""),
          enabled = o.optBoolean("enabled", true),
          createdAt = o.optLong("createdAt", System.currentTimeMillis())
        )
      }
    } catch (_: Exception) {
      emptyList()
    }
  }

  fun saveExternalAgents(agents: List<ExternalConnectedAgent>) {
    val arr = JSONArray()
    agents.forEach { a ->
      arr.put(
        JSONObject().apply {
          put("id", a.id)
          put("name", a.name)
          put("subtitle", a.subtitle)
          put("providerId", a.providerId)
          put("modelId", a.modelId)
          put("systemPrompt", a.systemPrompt)
          put("enabled", a.enabled)
          put("createdAt", a.createdAt)
        }
      )
    }
    prefs.edit().putString(KEY_EXTERNAL_AGENTS, arr.toString()).commit()
  }

  fun loadInternalAgentOverrides(): Map<String, Pair<String, String>> {
    val raw = prefs.getString(KEY_INTERNAL_AGENT_MAP, null) ?: return emptyMap()
    return try {
      val obj = JSONObject(raw)
      val out = mutableMapOf<String, Pair<String, String>>()
      val keys = obj.keys()
      while (keys.hasNext()) {
        val k = keys.next()
        val entry = obj.optJSONObject(k) ?: continue
        out[k] = entry.optString("providerId") to entry.optString("modelId")
      }
      out
    } catch (_: Exception) {
      emptyMap()
    }
  }

  fun saveInternalAgentOverrides(agents: List<InternalAgentConfig>) {
    val obj = JSONObject()
    agents.forEach { a ->
      obj.put(
        a.id,
        JSONObject().apply {
          put("providerId", a.providerId)
          put("modelId", a.modelId)
        }
      )
    }
    prefs.edit().putString(KEY_INTERNAL_AGENT_MAP, obj.toString()).commit()
  }

  // ------------------------------------------------------------------
  // Default Catalog & Local Serialization (Zero Secrets)
  // ------------------------------------------------------------------
  fun defaultAiProviders(): List<ExternalAiProvider> = listOf(
    ExternalAiProvider(
      id = BUILT_IN_GEMINI_ID,
      name = "Gemini (Firebase AI Logic)",
      protocol = LlmProtocol.FIREBASE_GEMINI,
      baseUrl = LlmProtocol.FIREBASE_GEMINI.defaultBaseUrl,
      authMethod = AuthMethod.NONE,
      enabled = true,
      isBuiltIn = true,
      isBillable = false,
      discoveredModels = listOf(GeminiAiService.MODEL_NAME),
      selectedModel = GeminiAiService.MODEL_NAME,
      connectionStatus = ConnectionStatus.CONNECTED,
      usageInfo = "Built-in via Firebase App Check (no API key required)"
    ),
    ExternalAiProvider(
      id = "prov_anthropic",
      name = "Anthropic Claude API",
      protocol = LlmProtocol.ANTHROPIC,
      baseUrl = LlmProtocol.ANTHROPIC.defaultBaseUrl,
      authMethod = AuthMethod.X_API_KEY,
      vaultKeyId = "vault_ai_prov_anthropic",
      enabled = true,
      isBillable = true,
      manualModels = listOf("claude-sonnet-4-20250514", "claude-3-7-sonnet-20250219", "claude-3-5-haiku-20241022"),
      selectedModel = "claude-sonnet-4-20250514",
      connectionStatus = if (keyVault.hasKey("vault_ai_prov_anthropic")) ConnectionStatus.UNTESTED else ConnectionStatus.NOT_CONFIGURED,
      usageInfo = "Requires Anthropic API key • Direct HTTPS to api.anthropic.com"
    ),
    ExternalAiProvider(
      id = "prov_openai",
      name = "OpenAI API",
      protocol = LlmProtocol.OPENAI_COMPATIBLE,
      baseUrl = LlmProtocol.OPENAI_COMPATIBLE.defaultBaseUrl,
      authMethod = AuthMethod.BEARER_TOKEN,
      vaultKeyId = "vault_ai_prov_openai",
      enabled = true,
      isBillable = true,
      manualModels = listOf("gpt-4o", "gpt-4o-mini"),
      selectedModel = "gpt-4o-mini",
      connectionStatus = if (keyVault.hasKey("vault_ai_prov_openai")) ConnectionStatus.UNTESTED else ConnectionStatus.NOT_CONFIGURED,
      usageInfo = "Requires OpenAI API key • Supports /v1/models discovery"
    ),
    ExternalAiProvider(
      id = "prov_openrouter",
      name = "OpenRouter",
      protocol = LlmProtocol.OPENROUTER,
      baseUrl = LlmProtocol.OPENROUTER.defaultBaseUrl,
      authMethod = AuthMethod.BEARER_TOKEN,
      vaultKeyId = "vault_ai_prov_openrouter",
      enabled = true,
      isBillable = true,
      manualModels = listOf("anthropic/claude-3.5-sonnet", "openai/gpt-4o-mini", "google/gemini-2.5-flash"),
      selectedModel = "anthropic/claude-3.5-sonnet",
      connectionStatus = if (keyVault.hasKey("vault_ai_prov_openrouter")) ConnectionStatus.UNTESTED else ConnectionStatus.NOT_CONFIGURED,
      usageInfo = "Requires OpenRouter key • Multi-model routing"
    ),
    ExternalAiProvider(
      id = "prov_groq",
      name = "Groq",
      protocol = LlmProtocol.GROQ,
      baseUrl = LlmProtocol.GROQ.defaultBaseUrl,
      authMethod = AuthMethod.BEARER_TOKEN,
      vaultKeyId = "vault_ai_prov_groq",
      enabled = true,
      isBillable = false,
      manualModels = listOf("llama-3.3-70b-versatile", "mixtral-8x7b-32768"),
      selectedModel = "llama-3.3-70b-versatile",
      connectionStatus = if (keyVault.hasKey("vault_ai_prov_groq")) ConnectionStatus.UNTESTED else ConnectionStatus.NOT_CONFIGURED,
      usageInfo = "Requires Groq API key • Low-latency inference"
    ),
    ExternalAiProvider(
      id = "prov_freemodel",
      name = "FreeModel",
      protocol = LlmProtocol.OPENAI_COMPATIBLE,
      baseUrl = "https://freemodel.in/v1",
      authMethod = AuthMethod.BEARER_TOKEN,
      vaultKeyId = "vault_ai_prov_freemodel",
      enabled = true,
      isBillable = false,
      discoveredModels = emptyList(),
      manualModels = emptyList(),
      selectedModel = "",
      connectionStatus = if (keyVault.hasKey("vault_ai_prov_freemodel")) ConnectionStatus.UNTESTED else ConnectionStatus.NOT_CONFIGURED,
      usageInfo = "OpenAI-compatible • GET /v1/models & POST /v1/chat/completions (Bearer key)"
    )
  )

  private fun loadInitialProviders(): List<ExternalAiProvider> {
    val defaults = defaultAiProviders()
    val raw = prefs.getString(KEY_PROVIDERS_JSON, null) ?: return defaults
    return try {
      val arr = JSONArray(raw)
      val saved = (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        val id = o.optString("id")
        if (id.isBlank()) return@mapNotNull null
        val protocol = LlmProtocol.entries.firstOrNull { it.name == o.optString("protocol") }
          ?: LlmProtocol.OPENAI_COMPATIBLE
        val authMethod = AuthMethod.entries.firstOrNull { it.name == o.optString("authMethod") }
          ?: AuthMethod.BEARER_TOKEN
        val status = ConnectionStatus.entries.firstOrNull { it.name == o.optString("connectionStatus") }
          ?: ConnectionStatus.UNTESTED
        val vaultKeyId = o.optString("vaultKeyId", "")
        val hasStoredKey = authMethod == AuthMethod.NONE || keyVault.hasKey(vaultKeyId)
        val resolvedStatus = when {
          protocol == LlmProtocol.FIREBASE_GEMINI -> ConnectionStatus.CONNECTED
          !o.optBoolean("enabled", true) -> ConnectionStatus.DISABLED
          !hasStoredKey -> ConnectionStatus.NOT_CONFIGURED
          status == ConnectionStatus.NOT_CONFIGURED -> ConnectionStatus.UNTESTED
          else -> status
        }
        ExternalAiProvider(
          id = id,
          name = o.optString("name", "Provider"),
          protocol = protocol,
          baseUrl = o.optString("baseUrl", protocol.defaultBaseUrl),
          authMethod = authMethod,
          customHeaderName = o.optString("customHeaderName", ""),
          vaultKeyId = vaultKeyId,
          enabled = o.optBoolean("enabled", true),
          isBuiltIn = o.optBoolean("isBuiltIn", id == BUILT_IN_GEMINI_ID),
          isBillable = o.optBoolean("isBillable", true),
          discoveredModels = jsonArrayToStrings(o.optJSONArray("discoveredModels")),
          manualModels = jsonArrayToStrings(o.optJSONArray("manualModels")),
          selectedModel = o.optString("selectedModel", ""),
          connectionStatus = resolvedStatus,
          lastLatencyMs = o.optLong("lastLatencyMs", 0L),
          lastError = o.optString("lastError", ""),
          usageInfo = o.optString("usageInfo", ""),
          supportsFileAttachments = o.optBoolean("supportsFileAttachments", true),
          updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
        )
      }
      if (saved.isEmpty()) return defaults
      val savedById = saved.associateBy { it.id }
      val mergedDefaults = defaults.map { d -> savedById[d.id] ?: d }
      val extras = saved.filter { s -> defaults.none { it.id == s.id } }
      mergedDefaults + extras
    } catch (_: Exception) {
      defaults
    }
  }

  private fun persistProviders(list: List<ExternalAiProvider>) {
    val arr = JSONArray()
    list.forEach { p ->
      arr.put(
        JSONObject().apply {
          put("id", p.id)
          put("name", p.name)
          put("protocol", p.protocol.name)
          put("baseUrl", p.baseUrl)
          put("authMethod", p.authMethod.name)
          put("customHeaderName", p.customHeaderName)
          put("vaultKeyId", p.vaultKeyId)
          put("enabled", p.enabled)
          put("isBuiltIn", p.isBuiltIn)
          put("isBillable", p.isBillable)
          put("discoveredModels", JSONArray(p.discoveredModels))
          put("manualModels", JSONArray(p.manualModels))
          put("selectedModel", p.selectedModel)
          put("connectionStatus", p.connectionStatus.name)
          put("lastLatencyMs", p.lastLatencyMs)
          put("lastError", p.lastError)
          put("usageInfo", p.usageInfo)
          put("supportsFileAttachments", p.supportsFileAttachments)
          put("updatedAt", p.updatedAt)
        }
      )
    }
    prefs.edit().putString(KEY_PROVIDERS_JSON, arr.toString()).commit()
  }

  private fun loadGlobalDefaultId(providers: List<ExternalAiProvider>): String {
    val saved = prefs.getString(KEY_GLOBAL_DEFAULT_ID, null)
    if (!saved.isNullOrBlank() && providers.any { it.id == saved }) {
      return saved
    }
    return BUILT_IN_GEMINI_ID
  }

  private fun jsonArrayToStrings(arr: JSONArray?): List<String> {
    if (arr == null) return emptyList()
    return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
  }

  companion object {
    const val BUILT_IN_GEMINI_ID = "prov_firebase_gemini"
    private const val PREFS_NAME = "motionlab_provider_registry_v1"
    private const val KEY_PROVIDERS_JSON = "ai_providers_json"
    private const val KEY_VOICE_PROVIDERS_JSON = "voice_providers_json"
    private const val KEY_MCP_SERVERS_JSON = "mcp_servers_json"
    private const val KEY_BILLABLE_CONFIRM = "require_billable_confirmation"
    private const val KEY_GLOBAL_DEFAULT_ID = "global_default_provider_id"
    private const val KEY_EXTERNAL_AGENTS = "external_agents_json"
    private const val KEY_INTERNAL_AGENT_MAP = "internal_agent_assignments_json"
  }
}
