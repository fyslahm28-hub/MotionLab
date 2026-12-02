package com.example.motionlab.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.motionlab.data.DeveloperFirestoreRepository
import com.example.motionlab.data.FirestoreRepository
import com.example.motionlab.firebase.GoogleOAuthScope
import com.example.motionlab.firebase.SharedGoogleAuthManager
import com.example.motionlab.model.*
import com.example.motionlab.service.*
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Dedicated ViewModel for MOTIONLAB AI Developer Mode:
 * - Claude Studio (Anthropic API, Claude Code bridge, Claude.ai clipboard workflow)
 * - Third-Party System (External Agents & Chat, Providers & Models, Voice API Providers, MCP, Permissions, Usage)
 * - External Voice Studio & Audio Result
 * - Internal Agent Management & Multi-Agent Orchestrator
 * - Code Editor & Developer Tools (Diff Viewer, Test Runner, Debug Console)
 * - MCP & Tool Permissions
 * - Encrypted API Key Vault & Cost Management
 */
class DeveloperViewModel(
  private val appContext: Context,
  private val devRepo: DeveloperFirestoreRepository,
  private val coreRepo: FirestoreRepository,
  val keyVault: SecureKeyVault,
  val llmClient: ExternalLlmClient,
  val voiceClient: ExternalVoiceClient,
  val mcpClient: McpClient,
  val orchestrator: AgentOrchestratorService,
  val codeBridge: CodeBridgeService,
  val qualityInspector: QualityInspectorService,
  val audioPlayer: AudioPlaybackEngine,
  val googleAuthManager: SharedGoogleAuthManager,
  val providerRegistry: ActiveAiProviderRegistry = ActiveAiProviderRegistry(appContext, keyVault)
) : ViewModel() {

  // ------------------------------------------------------------------
  // Core Developer Workspace State
  // ------------------------------------------------------------------
  private val _aiProviders = MutableStateFlow(providerRegistry.providers.value)
  val aiProviders: StateFlow<List<ExternalAiProvider>> = _aiProviders.asStateFlow()
  val globalDefaultProviderId: StateFlow<String> = providerRegistry.globalDefaultProviderId

  private val _voiceProviders = MutableStateFlow(providerRegistry.loadVoiceProviders(defaultVoiceProviders()))
  val voiceProviders: StateFlow<List<VoiceProviderConfig>> = _voiceProviders.asStateFlow()

  private val _externalAgents = MutableStateFlow(providerRegistry.loadSavedExternalAgents())
  val externalAgents: StateFlow<List<ExternalConnectedAgent>> = _externalAgents.asStateFlow()

  private val _internalAgents = MutableStateFlow(loadInitialInternalAgents())
  val internalAgents: StateFlow<List<InternalAgentConfig>> = _internalAgents.asStateFlow()

  private val _mcpServers = MutableStateFlow(providerRegistry.loadMcpServers())
  val mcpServers: StateFlow<List<McpServerConfig>> = _mcpServers.asStateFlow()

  private val _chatMessages = MutableStateFlow<List<AgentChatMessage>>(emptyList())
  val chatMessages: StateFlow<List<AgentChatMessage>> = _chatMessages.asStateFlow()

  private val _voiceHistory = MutableStateFlow<List<GeneratedVoiceAsset>>(emptyList())
  val voiceHistory: StateFlow<List<GeneratedVoiceAsset>> = _voiceHistory.asStateFlow()

  private val _latestVoiceResult = MutableStateFlow<GeneratedVoiceAsset?>(null)
  val latestVoiceResult: StateFlow<GeneratedVoiceAsset?> = _latestVoiceResult.asStateFlow()

  private val _diagnostics = MutableStateFlow<List<ApiDiagnosticEvent>>(emptyList())
  val diagnostics: StateFlow<List<ApiDiagnosticEvent>> = _diagnostics.asStateFlow()

  private val _agentExecutionLogs = MutableStateFlow<List<AgentExecutionLog>>(emptyList())
  val agentExecutionLogs: StateFlow<List<AgentExecutionLog>> = _agentExecutionLogs.asStateFlow()

  private val _vaultEntries = MutableStateFlow<List<VaultKeyMetadata>>(emptyList())
  val vaultEntries: StateFlow<List<VaultKeyMetadata>> = _vaultEntries.asStateFlow()

  // Cost protection: always require confirmation before billable 3P API calls unless user disables
  private val _requireBillableConfirmation = MutableStateFlow(providerRegistry.loadRequireBillableConfirmation())
  val requireBillableConfirmation: StateFlow<Boolean> = _requireBillableConfirmation.asStateFlow()

  // Active Chat / Claude / Voice / Orchestrator / Code Tools UI state
  private val _activeExternalAgentId = MutableStateFlow<String?>(null)
  val activeExternalAgentId: StateFlow<String?> = _activeExternalAgentId.asStateFlow()

  private val _claudeMode = MutableStateFlow(ClaudeConnectionMode.ANTHROPIC_API)
  val claudeMode: StateFlow<ClaudeConnectionMode> = _claudeMode.asStateFlow()

  private val _clipboardPreviewCode = MutableStateFlow<String?>(null)
  val clipboardPreviewCode: StateFlow<String?> = _clipboardPreviewCode.asStateFlow()

  private val _isBusy = MutableStateFlow(false)
  val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

  private val _busyLabel = MutableStateFlow("")
  val busyLabel: StateFlow<String> = _busyLabel.asStateFlow()

  private val _orchestratorState = MutableStateFlow(OrchestratorRunState())
  val orchestratorState: StateFlow<OrchestratorRunState> = _orchestratorState.asStateFlow()

  private val _devCodeBaseline = MutableStateFlow("")
  val devCodeBaseline: StateFlow<String> = _devCodeBaseline.asStateFlow()

  private val _devConsoleLogs = MutableStateFlow<List<String>>(
    listOf("[MOTIONLAB DevTools] Console initialized. Sandbox ready.")
  )
  val devConsoleLogs: StateFlow<List<String>> = _devConsoleLogs.asStateFlow()

  private val _statusBanner = MutableStateFlow<String?>(null)
  val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

  private var workspaceObserverJob: Job? = null

  init {
    refreshVaultEntries()
    if (devRepo.isAuthenticated()) {
      observeDeveloperWorkspace()
    }
  }

  fun onGoogleSessionConnected() {
    if (!devRepo.isAuthenticated()) return
    observeDeveloperWorkspace()
  }

  fun onGoogleSessionDisconnected() {
    workspaceObserverJob?.cancel()
    workspaceObserverJob = null
  }

  /**
   * Explicitly sync non-secret Developer Mode metadata (providers, agents, MCP configs)
   * to Firestore using the single shared Google session. Raw API keys remain encrypted on-device.
   */
  fun syncDeveloperWorkspaceToCloud() {
    googleAuthManager.requestAuthIfNeeded(
      featureName = "Developer Workspace Cloud Sync",
      reason = "Connect Google once to sync your non-secret provider, agent, and MCP configurations across devices. API keys stay encrypted locally.",
      requiredScope = GoogleOAuthScope.CLOUD_SYNC
    ) {
      viewModelScope.launch {
        _aiProviders.value.forEach { devRepo.saveAiProvider(it) }
        _voiceProviders.value.forEach { devRepo.saveVoiceProvider(it) }
        _externalAgents.value.forEach { devRepo.saveExternalAgent(it) }
        _internalAgents.value.forEach { devRepo.saveInternalAgent(it) }
        _mcpServers.value.forEach { devRepo.saveMcpServer(it) }
        showBanner("Developer workspace synced to Google Cloud (API keys remain local-only).")
      }
    }
  }

  private fun observeDeveloperWorkspace() {
    if (!devRepo.isAuthenticated()) return
    workspaceObserverJob?.cancel()
    workspaceObserverJob = viewModelScope.launch {
      devRepo.observeWorkspace()
        .catch { err ->
          if (!devRepo.isAuthenticated()) return@catch
          val fsErr = generateSequence(err) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
          if (fsErr == null && err is CancellationException) throw err
          appendConsole("[Firestore Sync] ${fsErr?.localizedMessage ?: err.localizedMessage ?: "Sync error"}")
        }
        .collect { snap ->
          if (snap.aiProviders.isNotEmpty()) {
            val mergedAi = mergePreservingLocal(_aiProviders.value, snap.aiProviders) { it.id }
              .map { p ->
                val hasKey = p.isBuiltIn || p.authMethod == AuthMethod.NONE || keyVault.hasKey(p.vaultKeyId)
                val status = when {
                  p.isBuiltIn -> ConnectionStatus.CONNECTED
                  !p.enabled -> ConnectionStatus.DISABLED
                  !hasKey -> ConnectionStatus.NOT_CONFIGURED
                  p.connectionStatus == ConnectionStatus.NOT_CONFIGURED -> ConnectionStatus.UNTESTED
                  else -> p.connectionStatus
                }
                p.copy(connectionStatus = status)
              }
            setAiProviders(mergedAi)
          }
          if (snap.voiceProviders.isNotEmpty()) {
            val mergedVoice = mergePreservingLocal(_voiceProviders.value, snap.voiceProviders) { it.id }
              .map { v ->
                val hasKey = v.type == VoiceProviderType.ANDROID_LOCAL_TTS || v.authMethod == AuthMethod.NONE || keyVault.hasKey(v.vaultKeyId)
                val status = when {
                  v.type == VoiceProviderType.ANDROID_LOCAL_TTS -> ConnectionStatus.CONNECTED
                  !v.enabled -> ConnectionStatus.DISABLED
                  !hasKey -> ConnectionStatus.NOT_CONFIGURED
                  v.connectionStatus == ConnectionStatus.NOT_CONFIGURED -> ConnectionStatus.UNTESTED
                  else -> v.connectionStatus
                }
                v.copy(connectionStatus = status)
              }
            setVoiceProviders(mergedVoice)
          }
          if (snap.externalAgents.isNotEmpty()) {
            setExternalAgents(mergePreservingLocal(_externalAgents.value, snap.externalAgents) { it.id })
          }
          if (snap.internalAgents.isNotEmpty()) {
            setInternalAgents(mergePreservingLocal(_internalAgents.value, snap.internalAgents) { it.id })
          }
          if (snap.mcpServers.isNotEmpty()) {
            setMcpServers(mergePreservingLocal(_mcpServers.value, snap.mcpServers) { it.id })
          }
          _chatMessages.value = snap.chatMessages
          _voiceHistory.value = snap.voiceGenerations
          refreshVaultEntries()
        }
    }
  }

  private fun setAiProviders(updated: List<ExternalAiProvider>) {
    _aiProviders.value = updated
    providerRegistry.updateProviders(updated)
  }

  private fun setVoiceProviders(updated: List<VoiceProviderConfig>) {
    _voiceProviders.value = updated
    providerRegistry.saveVoiceProviders(updated)
  }

  private fun setMcpServers(updated: List<McpServerConfig>) {
    _mcpServers.value = updated
    providerRegistry.saveMcpServers(updated)
  }

  private fun setExternalAgents(updated: List<ExternalConnectedAgent>) {
    _externalAgents.value = updated
    providerRegistry.saveExternalAgents(updated)
  }

  private fun setInternalAgents(updated: List<InternalAgentConfig>) {
    _internalAgents.value = updated
    providerRegistry.saveInternalAgentOverrides(updated)
  }

  private fun loadInitialInternalAgents(): List<InternalAgentConfig> {
    val overrides = providerRegistry.loadInternalAgentOverrides()
    val defaults = defaultInternalAgents()
    if (overrides.isEmpty()) return defaults
    return defaults.map { agent ->
      val ov = overrides[agent.id]
      if (ov != null && ov.first.isNotBlank()) {
        agent.copy(providerId = ov.first, modelId = ov.second)
      } else {
        agent
      }
    }
  }

  private fun <T> mergePreservingLocal(local: List<T>, remote: List<T>, idOf: (T) -> String): List<T> {
    val remoteMap = remote.associateBy(idOf)
    val merged = local.map { item -> remoteMap[idOf(item)] ?: item }.toMutableList()
    val localIds = local.map(idOf).toSet()
    remote.filter { idOf(it) !in localIds }.forEach { merged.add(it) }
    return merged
  }

  fun showBanner(msg: String) {
    _statusBanner.value = msg
    appendConsole("[Status] $msg")
  }

  fun clearBanner() {
    _statusBanner.value = null
  }

  fun appendConsole(line: String) {
    _devConsoleLogs.value = (listOf(line) + _devConsoleLogs.value).take(80)
  }

  fun setRequireBillableConfirmation(enabled: Boolean) {
    _requireBillableConfirmation.value = enabled
    providerRegistry.saveRequireBillableConfirmation(enabled)
  }

  fun refreshVaultEntries() {
    _vaultEntries.value = keyVault.listStoredEntries()
  }

  fun getKeyMask(vaultKeyId: String): String = keyVault.getMaskedPreview(vaultKeyId)

  fun hasStoredKey(vaultKeyId: String): Boolean = keyVault.hasKey(vaultKeyId)

  // ------------------------------------------------------------------
  // 1. Encrypted API Key Vault Management
  // ------------------------------------------------------------------
  fun saveVaultApiKey(vaultKeyId: String, rawSecret: String, label: String) {
    val cleanSecret = rawSecret.trim()
    if (cleanSecret.length < 4) {
      showBanner("API key is too short (minimum 4 characters).")
      return
    }
    val ok = keyVault.storeKey(vaultKeyId, cleanSecret, label)
    refreshVaultEntries()
    if (ok) {
      // Update matching provider connection status from NOT_CONFIGURED -> UNTESTED
      setAiProviders(_aiProviders.value.map {
        if (it.vaultKeyId == vaultKeyId && it.connectionStatus == ConnectionStatus.NOT_CONFIGURED) {
          it.copy(connectionStatus = ConnectionStatus.UNTESTED)
        } else it
      })
      setVoiceProviders(_voiceProviders.value.map {
        if (it.vaultKeyId == vaultKeyId && it.connectionStatus == ConnectionStatus.NOT_CONFIGURED) {
          it.copy(connectionStatus = ConnectionStatus.UNTESTED)
        } else it
      })
      showBanner("Saved API key permanently for $label (stays until you delete it).")
    } else {
      showBanner("Failed to encrypt key in Android Keystore.")
    }
  }

  fun deleteVaultApiKey(vaultKeyId: String) {
    keyVault.deleteKey(vaultKeyId)
    refreshVaultEntries()
    setAiProviders(_aiProviders.value.map {
      if (it.vaultKeyId == vaultKeyId) it.copy(connectionStatus = ConnectionStatus.NOT_CONFIGURED) else it
    })
    setVoiceProviders(_voiceProviders.value.map {
      if (it.vaultKeyId == vaultKeyId) it.copy(connectionStatus = ConnectionStatus.NOT_CONFIGURED, canUseVoiceCloning = false) else it
    })
    showBanner("Deleted API key permanently from device vault.")
  }

  // ------------------------------------------------------------------
  // 2. AI Providers & Model Discovery / Manual Registration
  // ------------------------------------------------------------------
  fun upsertAiProvider(provider: ExternalAiProvider, rawApiKey: String? = null) {
    val vaultId = provider.vaultKeyId.ifBlank { "vault_ai_${provider.id}" }
    if (!rawApiKey.isNullOrBlank()) {
      keyVault.storeKey(vaultId, rawApiKey.trim(), provider.name)
      refreshVaultEntries()
    }
    val finalStatus = when {
      !provider.enabled -> ConnectionStatus.DISABLED
      provider.protocol == LlmProtocol.FIREBASE_GEMINI -> ConnectionStatus.CONNECTED
      provider.authMethod == AuthMethod.NONE -> ConnectionStatus.UNTESTED
      keyVault.hasKey(vaultId) -> if (provider.connectionStatus == ConnectionStatus.CONNECTED) ConnectionStatus.CONNECTED else ConnectionStatus.UNTESTED
      else -> ConnectionStatus.NOT_CONFIGURED
    }
    val saved = provider.copy(
      vaultKeyId = vaultId,
      connectionStatus = finalStatus,
      updatedAt = System.currentTimeMillis()
    )
    setAiProviders(_aiProviders.value.filterNot { it.id == saved.id } + saved)
    ensureExternalAgentForProvider(saved)
    viewModelScope.launch {
      devRepo.saveAiProvider(saved)
      showBanner("Saved AI provider '${saved.name}'")
    }
  }

  fun deleteAiProvider(providerId: String) {
    val target = _aiProviders.value.firstOrNull { it.id == providerId } ?: return
    if (target.isBuiltIn) {
      showBanner("Built-in Firebase AI Logic provider cannot be deleted; you can disable it instead.")
      return
    }
    keyVault.deleteKey(target.vaultKeyId)
    refreshVaultEntries()
    setAiProviders(_aiProviders.value.filterNot { it.id == providerId })
    viewModelScope.launch {
      devRepo.deleteDevItem(providerId)
      showBanner("Deleted provider '${target.name}'")
    }
  }

  fun toggleAiProviderEnabled(providerId: String, enabled: Boolean) {
    val target = _aiProviders.value.firstOrNull { it.id == providerId } ?: return
    val updated = target.copy(
      enabled = enabled,
      connectionStatus = if (!enabled) ConnectionStatus.DISABLED else if (target.isBuiltIn) ConnectionStatus.CONNECTED else ConnectionStatus.UNTESTED
    )
    upsertAiProvider(updated)
  }

  fun registerManualModel(providerId: String, modelId: String) {
    val clean = modelId.trim()
    if (clean.isBlank()) return
    val target = _aiProviders.value.firstOrNull { it.id == providerId } ?: return
    val updated = target.copy(
      manualModels = (target.manualModels + clean).distinct(),
      selectedModel = target.selectedModel.ifBlank { clean }
    )
    upsertAiProvider(updated)
    showBanner("Registered manual model '$clean' on ${target.name}")
  }

  fun selectAiProviderModel(providerId: String, modelId: String) {
    val clean = modelId.trim()
    if (clean.isBlank()) return
    val target = _aiProviders.value.firstOrNull { it.id == providerId } ?: return
    val updated = target.copy(selectedModel = clean, updatedAt = System.currentTimeMillis())
    setAiProviders(_aiProviders.value.map { if (it.id == updated.id) updated else it })
    // Keep linked internal & external agents synchronized with newly selected model
    setInternalAgents(_internalAgents.value.map { a ->
      if (a.providerId == providerId) a.copy(modelId = clean, updatedAt = System.currentTimeMillis()) else a
    })
    setExternalAgents(_externalAgents.value.map { a ->
      if (a.providerId == providerId) a.copy(modelId = clean) else a
    })
    viewModelScope.launch {
      devRepo.saveAiProvider(updated)
      showBanner("Selected model '$clean' for ${target.name}")
    }
  }

  /**
   * Sets ANY configured provider as the single global AI engine across the entire app:
   * - Autonomous Video Creation, AI Code Bridge (code-to-video), Editor AI Assistant
   * - All 7 Internal Agents (Production, Research, Script, Developer, Audio, Subtitle, Quality)
   * - Ensures a ready-to-chat External Agent exists in Third-Party System -> Agents
   */
  fun setGlobalDefaultProvider(providerId: String, applyToAllAgents: Boolean = true) {
    val target = _aiProviders.value.firstOrNull { it.id == providerId } ?: return
    if (!target.enabled) {
      showBanner("Enable ${target.name} first before setting it as default.")
      return
    }
    if (!target.isBuiltIn && target.authMethod != AuthMethod.NONE && !keyVault.hasKey(target.vaultKeyId)) {
      showBanner("Add an API key for ${target.name} first, then tap Test & Discover.")
      return
    }
    if (!target.isBuiltIn && target.activeModel.isBlank()) {
      showBanner("Discover or register a model for ${target.name} first (tap Test & Discover).")
      return
    }
    providerRegistry.setGlobalDefaultProvider(target.id)
    val model = providerRegistry.resolveSafeModelId(target)
    if (applyToAllAgents) {
      val updatedInternal = _internalAgents.value.map { agent ->
        agent.copy(
          providerId = target.id,
          modelId = model,
          updatedAt = System.currentTimeMillis()
        )
      }
      setInternalAgents(updatedInternal)
      viewModelScope.launch {
        updatedInternal.forEach { devRepo.saveInternalAgent(it) }
      }
    }
    ensureExternalAgentForProvider(target)
    val label = if (model.isNotBlank()) "${target.name} ($model)" else target.name
    showBanner("$label is now active across ALL agents, video creation, code bridge & editor!")
  }

  fun openOrCreateAgentForProvider(providerId: String) {
    val target = _aiProviders.value.firstOrNull { it.id == providerId } ?: return
    val agent = ensureExternalAgentForProvider(target, forceCreate = true) ?: return
    _activeExternalAgentId.value = agent.id
  }

  private fun ensureExternalAgentForProvider(
    provider: ExternalAiProvider,
    forceCreate: Boolean = false
  ): ExternalConnectedAgent? {
    val ready = forceCreate || provider.isBuiltIn ||
      (provider.enabled && (provider.authMethod == AuthMethod.NONE || keyVault.hasKey(provider.vaultKeyId)))
    if (!ready) return null
    val existing = _externalAgents.value.firstOrNull { it.providerId == provider.id }
    val model = providerRegistry.resolveSafeModelId(provider)
    if (existing != null) {
      if (existing.modelId.isBlank() && model.isNotBlank()) {
        val synced = existing.copy(modelId = model)
        setExternalAgents(_externalAgents.value.map { if (it.id == synced.id) synced else it })
        return synced
      }
      return existing
    }
    val created = ExternalConnectedAgent(
      id = "ext_agent_${provider.id}",
      name = "${provider.name.substringBefore(" (")} Agent",
      subtitle = "${provider.protocol.displayName} • Auto-linked Assistant",
      providerId = provider.id,
      modelId = model,
      systemPrompt = "You are a MOTIONLAB AI studio assistant. Help with video scripts, Remotion/MoviePy code for video creation, editing plans, subtitles, and debugging.",
      enabled = true
    )
    setExternalAgents(_externalAgents.value + created)
    viewModelScope.launch { devRepo.saveExternalAgent(created) }
    return created
  }

  fun testAiProviderConnection(providerId: String) {
    val target = _aiProviders.value.firstOrNull { it.id == providerId } ?: return
    viewModelScope.launch {
      _isBusy.value = true
      _busyLabel.value = "Testing ${target.name} (/v1/models)..."
      val res = llmClient.testConnectionAndDiscoverModels(target)

      recordDiagnostic(
        source = target.name,
        endpoint = llmClient.resolveModelsEndpoint(target.baseUrl, target.protocol),
        httpStatus = res.httpStatus,
        latencyMs = res.latencyMs,
        success = res.success,
        summary = res.message
      )

      val discovered = if (res.success && res.discoveredModels.isNotEmpty()) {
        res.discoveredModels
      } else if (res.success) {
        target.discoveredModels
      } else {
        target.discoveredModels
      }
      val resolvedModel = when {
        target.selectedModel.isNotBlank() && (discovered.isEmpty() || target.selectedModel in discovered || target.selectedModel in target.manualModels) ->
          target.selectedModel
        discovered.isNotEmpty() -> discovered.first()
        else -> target.selectedModel
      }

      // For non-billable OpenAI-compatible providers (such as FreeModel), also verify a real chat completion
      var finalSuccess = res.success
      var finalMessage = res.message
      var finalLatency = res.latencyMs

      if (res.success && !target.isBillable && target.protocol != LlmProtocol.FIREBASE_GEMINI && resolvedModel.isNotBlank()) {
        _busyLabel.value = "Verifying real chat completion (${resolvedModel})..."
        val chatRes = llmClient.runRealChatHealthCheck(
          provider = target.copy(discoveredModels = discovered, selectedModel = resolvedModel),
          modelId = resolvedModel
        )
        val (chatEndpoint, _) = llmClient.buildChatRequestPayload(
          baseUrl = target.baseUrl,
          protocol = target.protocol,
          modelId = resolvedModel,
          systemPrompt = "",
          messages = listOf("user" to "Reply with OK."),
          maxTokens = 32
        )
        recordDiagnostic(
          source = "${target.name} Chat Test",
          endpoint = chatEndpoint,
          httpStatus = chatRes.httpStatus,
          latencyMs = chatRes.latencyMs,
          success = chatRes.success,
          summary = if (chatRes.success) {
            "Chat OK ($resolvedModel): ${chatRes.text.take(40)}"
          } else {
            chatRes.error ?: "Chat completion failed"
          }
        )
        finalLatency = chatRes.latencyMs
        if (chatRes.success) {
          finalMessage = "Connected • ${discovered.size} models discovered • Chat verified ($resolvedModel)"
        } else {
          finalSuccess = false
          finalMessage = "Models discovered (${discovered.size}), but chat completion failed for '$resolvedModel': ${chatRes.error ?: "Unknown error"}"
        }
      }

      _isBusy.value = false
      _busyLabel.value = ""

      val updated = target.copy(
        connectionStatus = if (finalSuccess) ConnectionStatus.CONNECTED else ConnectionStatus.FAILED,
        discoveredModels = discovered,
        selectedModel = resolvedModel,
        lastLatencyMs = finalLatency,
        lastError = if (finalSuccess) "" else finalMessage,
        usageInfo = res.usageNote.ifBlank { target.usageInfo },
        updatedAt = System.currentTimeMillis()
      )
      setAiProviders(_aiProviders.value.map { if (it.id == updated.id) updated else it })
      devRepo.saveAiProvider(updated)

      if (finalSuccess) {
        ensureExternalAgentForProvider(updated, forceCreate = true)
        // Auto-activate verified external provider across all agents & app features if currently on built-in default
        if (!updated.isBuiltIn && resolvedModel.isNotBlank() &&
          providerRegistry.globalDefaultProviderId.value == ActiveAiProviderRegistry.BUILT_IN_GEMINI_ID
        ) {
          setGlobalDefaultProvider(updated.id, applyToAllAgents = true)
          showBanner("Connected ${updated.name} ($resolvedModel) & enabled across all agents, video & code tools!")
        } else {
          showBanner(finalMessage)
        }
      } else {
        showBanner(finalMessage)
      }
    }
  }

  fun testAiProviderChat(providerId: String) {
    val target = _aiProviders.value.firstOrNull { it.id == providerId } ?: return
    val modelId = target.activeModel
    if (modelId.isBlank()) {
      showBanner("No model available on ${target.name}. Tap 'Test & Discover' first to fetch models from /v1/models.")
      return
    }
    viewModelScope.launch {
      _isBusy.value = true
      _busyLabel.value = "Running real chat completion on ${target.name} ($modelId)..."
      val chatRes = llmClient.runRealChatHealthCheck(target, modelId)
      _isBusy.value = false
      _busyLabel.value = ""

      val (chatEndpoint, _) = llmClient.buildChatRequestPayload(
        baseUrl = target.baseUrl,
        protocol = target.protocol,
        modelId = modelId,
        systemPrompt = "",
        messages = listOf("user" to "Reply with OK."),
        maxTokens = 32
      )
      recordDiagnostic(
        source = "${target.name} Chat Test",
        endpoint = chatEndpoint,
        httpStatus = chatRes.httpStatus,
        latencyMs = chatRes.latencyMs,
        success = chatRes.success,
        summary = if (chatRes.success) "Chat OK ($modelId): ${chatRes.text.take(60)}" else (chatRes.error ?: "Chat completion failed")
      )

      val msg = if (chatRes.success) {
        "Chat verified (${target.name} • $modelId • ${chatRes.latencyMs}ms): ${chatRes.text.take(60)}"
      } else {
        "Chat test failed (${target.name} • $modelId): ${chatRes.error ?: "Request failed"}"
      }
      val updated = target.copy(
        connectionStatus = if (chatRes.success) ConnectionStatus.CONNECTED else ConnectionStatus.FAILED,
        lastLatencyMs = chatRes.latencyMs,
        lastError = if (chatRes.success) "" else (chatRes.error ?: "Chat test failed"),
        updatedAt = System.currentTimeMillis()
      )
      setAiProviders(_aiProviders.value.map { if (it.id == updated.id) updated else it })
      devRepo.saveAiProvider(updated)
      if (chatRes.success) ensureExternalAgentForProvider(updated, forceCreate = true)
      showBanner(msg)
    }
  }

  // ------------------------------------------------------------------
  // 3. Third-Party External Agents & Chat Workspace
  // ------------------------------------------------------------------
  fun selectExternalAgent(agentId: String?) {
    _activeExternalAgentId.value = agentId
  }

  fun upsertExternalAgent(agent: ExternalConnectedAgent) {
    setExternalAgents(_externalAgents.value.filterNot { it.id == agent.id } + agent)
    viewModelScope.launch {
      devRepo.saveExternalAgent(agent)
      showBanner("Saved external agent '${agent.name}'")
    }
  }

  fun toggleExternalAgentEnabled(agentId: String, enabled: Boolean) {
    val target = _externalAgents.value.firstOrNull { it.id == agentId } ?: return
    upsertExternalAgent(target.copy(enabled = enabled))
  }

  fun deleteExternalAgent(agentId: String) {
    setExternalAgents(_externalAgents.value.filterNot { it.id == agentId })
    if (_activeExternalAgentId.value == agentId) _activeExternalAgentId.value = null
    viewModelScope.launch {
      devRepo.deleteDevItem(agentId)
      showBanner("Removed external agent.")
    }
  }

  fun sendExternalAgentMessage(
    threadId: String,
    providerId: String,
    modelId: String,
    systemPrompt: String,
    userText: String,
    projectContextSummary: String = "",
    taskType: String = "General",
    attachmentName: String = "",
    attachmentContent: String = ""
  ) {
    if (userText.trim().isBlank()) return
    val provider = _aiProviders.value.firstOrNull { it.id == providerId }
    if (provider == null || !provider.enabled) {
      showBanner("Selected AI provider is unavailable or disabled.")
      return
    }
    val chosenModel = modelId.ifBlank { provider.activeModel }

    val userMsg = AgentChatMessage(
      id = "msg_u_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(4)}",
      threadId = threadId,
      role = "user",
      content = userText.trim(),
      attachmentName = attachmentName,
      attachmentContent = attachmentContent.take(8000),
      providerName = provider.name,
      modelId = chosenModel
    )
    _chatMessages.value = _chatMessages.value + userMsg

    viewModelScope.launch {
      devRepo.saveChatMessage(userMsg)
      _isBusy.value = true
      _busyLabel.value = "${provider.name} ($chosenModel) thinking..."

      val threadHistory = _chatMessages.value
        .filter { it.threadId == threadId && !it.isError }
        .takeLast(10)
        .map { msg ->
          val fullContent = buildString {
            append(msg.content)
            if (msg.attachmentContent.isNotBlank()) {
              append("\n\n[Attached File: ${msg.attachmentName}]\n${msg.attachmentContent.take(6000)}")
            }
          }
          msg.role to fullContent
        }

      val enrichedSystem = buildString {
        appendLine(systemPrompt.ifBlank { "You are a helpful AI studio assistant for MOTIONLAB AI." })
        appendLine("Current Task Mode: $taskType")
        if (projectContextSummary.isNotBlank()) {
          appendLine("Active MOTIONLAB AI Project Context:")
          appendLine(projectContextSummary)
        }
      }

      val res = llmClient.sendChatCompletion(
        provider = provider,
        modelId = chosenModel,
        systemPrompt = enrichedSystem,
        messages = threadHistory
      )

      _isBusy.value = false
      _busyLabel.value = ""

      recordDiagnostic(
        source = provider.name,
        endpoint = provider.baseUrl,
        httpStatus = res.httpStatus,
        latencyMs = res.latencyMs,
        success = res.success,
        summary = if (res.success) "Chat reply (${res.tokenUsage.ifBlank { "${res.text.length} chars" }})" else (res.error ?: "Failed")
      )

      val assistantMsg = AgentChatMessage(
        id = "msg_a_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(4)}",
        threadId = threadId,
        role = "assistant",
        content = if (res.success) res.text else "Error: ${res.error ?: "Request failed"}",
        providerName = provider.name,
        modelId = chosenModel,
        latencyMs = res.latencyMs,
        tokenUsage = res.tokenUsage,
        isError = !res.success
      )
      _chatMessages.value = _chatMessages.value + assistantMsg
      devRepo.saveChatMessage(assistantMsg)
      if (!res.success) showBanner(res.error ?: "Agent request failed.")
    }
  }

  // ------------------------------------------------------------------
  // 4. Claude Studio Helpers (Context Export, Clipboard Preview, Code Extract)
  // ------------------------------------------------------------------
  fun setClaudeMode(mode: ClaudeConnectionMode) {
    _claudeMode.value = mode
  }

  fun setClipboardPreview(text: String?) {
    _clipboardPreviewCode.value = text?.takeIf { it.isNotBlank() }
  }

  fun buildClaudeProjectContextPacket(project: MotionLabProject, currentCode: String): String {
    return buildString {
      appendLine("# MOTIONLAB AI — Project Context Packet")
      appendLine("Project: ${project.title} (${project.aspectRatio.label}, ${project.resolution.label} @ ${project.fps}fps)")
      appendLine("Duration: ${project.durationMs / 1000.0}s | Clips: ${project.videoClips.size} | Audio Tracks: ${project.audioTracks.size} | Subtitles: ${project.subtitles.size}")
      if (project.scenes.isNotEmpty()) {
        appendLine("\n## Scenes:")
        project.scenes.forEach { s ->
          appendLine("- Scene ${s.sceneNumber}: ${s.title} (${s.durationSec}s) — ${s.voiceoverScript.take(120)}")
        }
      }
      if (currentCode.isNotBlank()) {
        appendLine("\n## Active Composition Code:")
        appendLine("```tsx")
        appendLine(currentCode.take(4000))
        appendLine("```")
      }
      appendLine("\nReturn clean Remotion TSX, MoviePy Python, or MotionLab DSL code without shell/OS calls.")
    }
  }

  fun extractFirstCodeBlock(markdown: String): String {
    val regex = Regex("""```[a-zA-Z0-9]*\n([\s\S]*?)```""")
    return regex.find(markdown)?.groupValues?.getOrNull(1)?.trim() ?: markdown.trim()
  }

  // ------------------------------------------------------------------
  // 5. Voice API Providers & External Voice Studio
  // ------------------------------------------------------------------
  fun upsertVoiceProvider(config: VoiceProviderConfig, rawApiKey: String? = null) {
    val vaultId = config.vaultKeyId.ifBlank { "vault_voice_${config.id}" }
    if (!rawApiKey.isNullOrBlank()) {
      keyVault.storeKey(vaultId, rawApiKey.trim(), config.name)
      refreshVaultEntries()
    }
    val status = when {
      !config.enabled -> ConnectionStatus.DISABLED
      config.type == VoiceProviderType.ANDROID_LOCAL_TTS -> ConnectionStatus.CONNECTED
      config.authMethod == AuthMethod.NONE -> ConnectionStatus.UNTESTED
      keyVault.hasKey(vaultId) -> if (config.connectionStatus == ConnectionStatus.CONNECTED) ConnectionStatus.CONNECTED else ConnectionStatus.UNTESTED
      else -> ConnectionStatus.NOT_CONFIGURED
    }
    val saved = config.copy(vaultKeyId = vaultId, connectionStatus = status, updatedAt = System.currentTimeMillis())
    setVoiceProviders(_voiceProviders.value.filterNot { it.id == saved.id } + saved)
    viewModelScope.launch {
      devRepo.saveVoiceProvider(saved)
      showBanner("Saved voice provider '${saved.name}'")
    }
  }

  fun deleteVoiceProvider(providerId: String) {
    val target = _voiceProviders.value.firstOrNull { it.id == providerId } ?: return
    if (target.type == VoiceProviderType.ANDROID_LOCAL_TTS) {
      showBanner("Built-in On-Device Android TTS cannot be deleted.")
      return
    }
    keyVault.deleteKey(target.vaultKeyId)
    refreshVaultEntries()
    setVoiceProviders(_voiceProviders.value.filterNot { it.id == providerId })
    viewModelScope.launch {
      devRepo.deleteDevItem(providerId)
      showBanner("Deleted voice provider '${target.name}'")
    }
  }

  fun testVoiceProviderConnection(providerId: String) {
    val target = _voiceProviders.value.firstOrNull { it.id == providerId } ?: return
    viewModelScope.launch {
      _isBusy.value = true
      _busyLabel.value = "Testing ${target.name}..."
      val res = voiceClient.testConnection(target)
      _isBusy.value = false
      _busyLabel.value = ""

      recordDiagnostic(
        source = target.name,
        endpoint = target.baseUrl.ifBlank { target.type.defaultBaseUrl },
        httpStatus = res.httpStatus,
        latencyMs = res.latencyMs,
        success = res.success,
        summary = res.message
      )

      val updated = target.copy(
        connectionStatus = if (res.success) ConnectionStatus.CONNECTED else ConnectionStatus.FAILED,
        discoveredVoices = if (res.voices.isNotEmpty()) res.voices else target.discoveredVoices,
        selectedVoiceId = target.selectedVoiceId.ifBlank { res.voices.firstOrNull()?.voiceId.orEmpty() },
        quotaSummary = res.quotaSummary,
        canUseVoiceCloning = res.canUseVoiceCloning,
        lastError = if (res.success) "" else res.message,
        updatedAt = System.currentTimeMillis()
      )
      setVoiceProviders(_voiceProviders.value.map { if (it.id == updated.id) updated else it })
      devRepo.saveVoiceProvider(updated)
      showBanner(res.message)
    }
  }

  fun generateExternalVoiceAudio(
    providerId: String,
    text: String,
    voiceId: String,
    voiceName: String,
    modelId: String,
    params: VoiceGenerationParams,
    onSuccessNavigateResult: () -> Unit = {}
  ) {
    val target = _voiceProviders.value.firstOrNull { it.id == providerId }
    if (target == null) {
      showBanner("Voice provider not found.")
      return
    }
    viewModelScope.launch {
      _isBusy.value = true
      _busyLabel.value = "Generating audio via ${target.name}..."
      val started = System.currentTimeMillis()
      val res = voiceClient.generateSpeech(target, text, voiceId, voiceName, modelId, params)
      val elapsed = System.currentTimeMillis() - started
      _isBusy.value = false
      _busyLabel.value = ""

      recordDiagnostic(
        source = target.name,
        endpoint = "${target.baseUrl.ifBlank { target.type.defaultBaseUrl }} (TTS)",
        httpStatus = if (res.isSuccess) 200 else 0,
        latencyMs = elapsed,
        success = res.isSuccess,
        summary = res.fold(
          onSuccess = { "Generated ${it.format} (${it.durationMs / 1000}s, ${it.characterCount} chars)" },
          onFailure = { it.localizedMessage ?: "Generation failed" }
        )
      )

      if (res.isSuccess) {
        val asset = res.getOrThrow()
        _latestVoiceResult.value = asset
        _voiceHistory.value = listOf(asset) + _voiceHistory.value
        devRepo.saveVoiceGeneration(asset)
        coreRepo.saveAsset(
          title = "${asset.providerName} - ${asset.voiceName}.${asset.format.lowercase()}",
          assetType = AssetType.VOICEOVER,
          folder = "External Voice",
          format = asset.format,
          durationMs = asset.durationMs,
          sizeBytes = asset.sizeBytes,
          localUri = asset.filePath,
          mimeType = if (asset.format.equals("WAV", ignoreCase = true)) "audio/wav" else "audio/mpeg"
        )
        showBanner("Audio generated (${asset.durationMs / 1000}s ${asset.format})")
        onSuccessNavigateResult()
      } else {
        showBanner(res.exceptionOrNull()?.localizedMessage ?: "Voice generation failed.")
      }
    }
  }

  fun cloneVoiceWithSample(
    providerId: String,
    voiceName: String,
    description: String,
    sampleUri: Uri
  ) {
    val target = _voiceProviders.value.firstOrNull { it.id == providerId } ?: return
    viewModelScope.launch {
      _isBusy.value = true
      _busyLabel.value = "Cloning voice via ${target.name}..."
      val copyRes = MediaImportHelper.persistMediaFromUri(appContext, sampleUri, subDir = "voice_samples")
      if (copyRes.isFailure) {
        _isBusy.value = false
        showBanner("Failed to read audio sample: ${copyRes.exceptionOrNull()?.localizedMessage}")
        return@launch
      }
      val sampleFile = copyRes.getOrThrow().file
      val cloneRes = voiceClient.cloneVoice(target, voiceName, description, sampleFile)
      _isBusy.value = false
      _busyLabel.value = ""

      if (cloneRes.isSuccess) {
        val entry = cloneRes.getOrThrow()
        val updated = target.copy(
          discoveredVoices = listOf(entry) + target.discoveredVoices,
          selectedVoiceId = entry.voiceId
        )
        setVoiceProviders(_voiceProviders.value.map { if (it.id == updated.id) updated else it })
        devRepo.saveVoiceProvider(updated)
        showBanner("Cloned voice '${entry.name}' added to ${target.name}!")
      } else {
        showBanner(cloneRes.exceptionOrNull()?.localizedMessage ?: "Voice cloning failed.")
      }
    }
  }

  fun selectVoiceResult(asset: GeneratedVoiceAsset) {
    _latestVoiceResult.value = asset
  }

  fun exportAudioFileToUri(filePath: String, destinationUri: Uri) {
    viewModelScope.launch {
      try {
        val src = File(filePath)
        if (!src.exists()) {
          showBanner("Audio file no longer exists on device.")
          return@launch
        }
        appContext.contentResolver.openOutputStream(destinationUri)?.use { out ->
          src.inputStream().use { input -> input.copyTo(out) }
        }
        showBanner("Downloaded audio (${src.length() / 1024} KB)")
      } catch (e: Exception) {
        showBanner("Download failed: ${e.localizedMessage}")
      }
    }
  }

  // ------------------------------------------------------------------
  // 6. Internal Agent Management & Multi-Agent Orchestrator
  // ------------------------------------------------------------------
  fun upsertInternalAgent(agent: InternalAgentConfig) {
    val updated = agent.copy(updatedAt = System.currentTimeMillis())
    setInternalAgents(_internalAgents.value.filterNot { it.id == updated.id } + updated)
    viewModelScope.launch {
      devRepo.saveInternalAgent(updated)
      showBanner("Saved internal agent '${updated.name}'")
    }
  }

  fun toggleInternalAgentEnabled(agentId: String, enabled: Boolean) {
    val target = _internalAgents.value.firstOrNull { it.id == agentId } ?: return
    upsertInternalAgent(target.copy(enabled = enabled))
  }

  fun toggleInternalAgentPermission(agentId: String, permission: ToolPermission) {
    val target = _internalAgents.value.firstOrNull { it.id == agentId } ?: return
    val nextPerms = if (permission in target.permissions) target.permissions - permission else target.permissions + permission
    upsertInternalAgent(target.copy(permissions = nextPerms))
  }

  fun deleteInternalAgent(agentId: String) {
    setInternalAgents(_internalAgents.value.filterNot { it.id == agentId })
    viewModelScope.launch {
      devRepo.deleteDevItem(agentId)
      showBanner("Deleted internal agent.")
    }
  }

  fun testInternalAgent(agentId: String, samplePrompt: String) {
    val agent = _internalAgents.value.firstOrNull { it.id == agentId } ?: return
    if (!agent.enabled) {
      showBanner("${agent.name} is disabled. Enable it to test.")
      return
    }
    val (provider, resolvedModel) = providerRegistry.resolveEffectiveProvider(
      preferredProviderId = agent.providerId,
      preferredModelId = agent.modelId
    )
    viewModelScope.launch {
      _isBusy.value = true
      _busyLabel.value = "Testing ${agent.name} via ${provider.name}..."
      val res = llmClient.sendChatCompletion(
        provider = provider,
        modelId = resolvedModel,
        systemPrompt = agent.systemInstructions,
        messages = listOf("user" to samplePrompt.ifBlank { "Briefly describe how you assist inside MOTIONLAB AI." }),
        maxTokens = 300
      )
      _isBusy.value = false
      _busyLabel.value = ""

      val log = AgentExecutionLog(
        id = "alog_${System.currentTimeMillis()}",
        agentId = agent.id,
        agentName = agent.name,
        action = "Agent Diagnostic Test",
        providerUsed = provider.name,
        status = if (res.success) "SUCCESS" else "FAILED",
        detail = if (res.success) res.text.take(180) else (res.error ?: "Test failed"),
        latencyMs = res.latencyMs
      )
      _agentExecutionLogs.value = (listOf(log) + _agentExecutionLogs.value).take(60)
      val updated = agent.copy(
        executionCount = agent.executionCount + 1,
        lastRunSummary = log.detail.take(120)
      )
      upsertInternalAgent(updated)
      showBanner(if (res.success) "${agent.name} responded in ${res.latencyMs}ms" else (res.error ?: "Agent test failed"))
    }
  }

  fun startMultiAgentOrchestration(brief: CreativeBrief, voiceProviderId: String) {
    val voiceProv = _voiceProviders.value.firstOrNull { it.id == voiceProviderId }
      ?: _voiceProviders.value.first { it.type == VoiceProviderType.ANDROID_LOCAL_TTS }
    viewModelScope.launch {
      orchestrator.runPlanningAndScriptingStage(
        brief = brief,
        agents = _internalAgents.value,
        providers = _aiProviders.value,
        selectedVoiceProvider = voiceProv,
        onProgress = { _orchestratorState.value = it },
        onAuditLog = { log -> _agentExecutionLogs.value = (listOf(log) + _agentExecutionLogs.value).take(60) }
      )
    }
  }

  fun approveOrchestratorAndAssemble(
    brief: CreativeBrief,
    voiceProviderId: String,
    voiceId: String,
    voiceName: String,
    voiceModelId: String,
    voiceParams: VoiceGenerationParams,
    billableApproved: Boolean,
    onProjectAssembled: (MotionLabProject) -> Unit
  ) {
    val voiceProv = _voiceProviders.value.firstOrNull { it.id == voiceProviderId }
      ?: _voiceProviders.value.first { it.type == VoiceProviderType.ANDROID_LOCAL_TTS }
    viewModelScope.launch {
      val result = orchestrator.runAssemblyAndQaStage(
        currentState = _orchestratorState.value,
        brief = brief,
        agents = _internalAgents.value,
        voiceProvider = voiceProv,
        voiceId = voiceId,
        voiceName = voiceName,
        voiceModelId = voiceModelId,
        voiceParams = voiceParams,
        billableApproved = billableApproved,
        onProgress = { _orchestratorState.value = it },
        onAuditLog = { log -> _agentExecutionLogs.value = (listOf(log) + _agentExecutionLogs.value).take(60) }
      )
      result.assembledProject?.let { proj ->
        onProjectAssembled(proj)
      }
    }
  }

  fun resetOrchestrator() {
    _orchestratorState.value = OrchestratorRunState()
  }

  // ------------------------------------------------------------------
  // 7. MCP Servers & Granular Permissions
  // ------------------------------------------------------------------
  fun upsertMcpServer(server: McpServerConfig, rawToken: String? = null) {
    val vaultId = server.vaultKeyId.ifBlank { "vault_mcp_${server.id}" }
    if (!rawToken.isNullOrBlank()) {
      keyVault.storeKey(vaultId, rawToken.trim(), "MCP: ${server.name}")
      refreshVaultEntries()
    }
    val saved = server.copy(vaultKeyId = vaultId, updatedAt = System.currentTimeMillis())
    setMcpServers(_mcpServers.value.filterNot { it.id == saved.id } + saved)
    viewModelScope.launch {
      devRepo.saveMcpServer(saved)
      showBanner("Saved MCP server '${saved.name}'")
    }
  }

  fun deleteMcpServer(serverId: String) {
    val target = _mcpServers.value.firstOrNull { it.id == serverId } ?: return
    keyVault.deleteKey(target.vaultKeyId)
    refreshVaultEntries()
    setMcpServers(_mcpServers.value.filterNot { it.id == serverId })
    viewModelScope.launch {
      devRepo.deleteDevItem(serverId)
      showBanner("Removed MCP server '${target.name}'")
    }
  }

  fun toggleMcpPermission(serverId: String, permission: ToolPermission) {
    val target = _mcpServers.value.firstOrNull { it.id == serverId } ?: return
    val next = if (permission in target.grantedPermissions) target.grantedPermissions - permission else target.grantedPermissions + permission
    upsertMcpServer(target.copy(grantedPermissions = next))
  }

  fun testMcpServer(serverId: String) {
    val target = _mcpServers.value.firstOrNull { it.id == serverId } ?: return
    viewModelScope.launch {
      _isBusy.value = true
      _busyLabel.value = "Connecting MCP: ${target.name}..."
      val res = mcpClient.testAndDiscoverTools(target)
      _isBusy.value = false
      _busyLabel.value = ""

      recordDiagnostic(
        source = "MCP: ${target.name}",
        endpoint = target.serverUrl,
        httpStatus = res.httpStatus,
        latencyMs = res.latencyMs,
        success = res.success,
        summary = res.message
      )

      val updated = target.copy(
        connectionStatus = if (res.success) ConnectionStatus.CONNECTED else ConnectionStatus.FAILED,
        serverVersion = res.serverVersion,
        discoveredTools = if (res.tools.isNotEmpty()) res.tools else target.discoveredTools,
        lastError = if (res.success) "" else res.message,
        updatedAt = System.currentTimeMillis()
      )
      setMcpServers(_mcpServers.value.map { if (it.id == updated.id) updated else it })
      devRepo.saveMcpServer(updated)
      showBanner(res.message)
    }
  }

  fun invokeMcpTool(serverId: String, toolName: String, argsJsonText: String, requiredPermission: ToolPermission) {
    val target = _mcpServers.value.firstOrNull { it.id == serverId } ?: return
    viewModelScope.launch {
      val args = try {
        JSONObject(argsJsonText.ifBlank { "{}" })
      } catch (_: Exception) {
        showBanner("Invalid JSON arguments for MCP tool.")
        return@launch
      }
      _isBusy.value = true
      _busyLabel.value = "Calling MCP tool $toolName..."
      val res = mcpClient.callTool(target, toolName, args, requiredPermission)
      _isBusy.value = false
      _busyLabel.value = ""
      recordDiagnostic(
        source = "MCP:${target.name}/$toolName",
        endpoint = target.serverUrl,
        httpStatus = res.httpStatus,
        latencyMs = res.latencyMs,
        success = res.success,
        summary = if (res.success) res.output.take(180) else (res.error ?: "Call failed")
      )
      appendConsole("[MCP $toolName] ${if (res.success) res.output.take(240) else res.error}")
      showBanner(if (res.success) "MCP tool '$toolName' executed (${res.latencyMs}ms)" else (res.error ?: "MCP call blocked/failed"))
    }
  }

  // ------------------------------------------------------------------
  // 8. Code Tools: Line Diff & Diagnostic Test Runner
  // ------------------------------------------------------------------
  fun snapshotCodeBaseline(code: String) {
    _devCodeBaseline.value = code
    appendConsole("[Diff Baseline] Saved snapshot (${code.lines().size} lines).")
    showBanner("Saved code baseline for Diff Viewer.")
  }

  fun computeLineDiff(before: String, after: String): List<Pair<Char, String>> {
    val oldLines = before.lines()
    val newLines = after.lines()
    val result = mutableListOf<Pair<Char, String>>()
    val max = maxOf(oldLines.size, newLines.size)
    for (i in 0 until max) {
      val o = oldLines.getOrNull(i)
      val n = newLines.getOrNull(i)
      when {
        o == n && o != null -> result.add(' ' to o)
        o != null && n == null -> result.add('-' to o)
        o == null && n != null -> result.add('+' to n)
        o != null && n != null -> {
          result.add('-' to o)
          result.add('+' to n)
        }
      }
    }
    return result
  }

  fun runDeveloperSuiteChecks(project: MotionLabProject, code: String, framework: CodeFramework) {
    val validation = codeBridge.validateCodeStatic(code, framework)
    val qa = qualityInspector.inspectProject(project)
    appendConsole("=== Developer Test Run ===")
    appendConsole("1. Code Sandbox (${framework.displayName}): ${if (validation.securityCheckPassed) "PASS" else "BLOCKED"} (${validation.detectedDurationSec}s @ ${validation.detectedFps}fps)")
    if (validation.error != null) appendConsole("   ERROR: ${validation.error}")
    appendConsole("2. Project Quality Inspector: ${qa.overallScore}/100 (${qa.issues.size} notices)")
    qa.issues.forEach { issue -> appendConsole("   [${issue.severity}] ${issue.title}: ${issue.description}") }
    val enabledProviders = _aiProviders.value.count { it.enabled }
    val connectedVoice = _voiceProviders.value.count { it.connectionStatus == ConnectionStatus.CONNECTED }
    appendConsole("3. Integrations: $enabledProviders AI providers enabled, $connectedVoice voice providers connected, ${_mcpServers.value.size} MCP servers.")
    showBanner("Test suite finished: Sandbox ${if (validation.isValid) "OK" else "FAIL"} • QA ${qa.overallScore}/100")
  }

  private fun recordDiagnostic(
    source: String,
    endpoint: String,
    httpStatus: Int,
    latencyMs: Long,
    success: Boolean,
    summary: String
  ) {
    val event = ApiDiagnosticEvent(
      id = "diag_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(4)}",
      source = source,
      endpoint = endpoint,
      httpStatus = httpStatus,
      latencyMs = latencyMs,
      success = success,
      summary = summary.take(240)
    )
    _diagnostics.value = (listOf(event) + _diagnostics.value).take(60)
    appendConsole("[${if (success) "OK" else "ERR"} $source HTTP $httpStatus ${latencyMs}ms] ${event.summary}")
  }

  // ------------------------------------------------------------------
  // Clean Default Catalogs (Honest Statuses — Zero Fabricated Keys/Connections)
  // ------------------------------------------------------------------
  private fun defaultAiProviders(): List<ExternalAiProvider> = listOf(
    ExternalAiProvider(
      id = "prov_firebase_gemini",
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

  private fun defaultVoiceProviders(): List<VoiceProviderConfig> = listOf(
    VoiceProviderConfig(
      id = "voice_elevenlabs",
      name = "ElevenLabs",
      type = VoiceProviderType.ELEVENLABS,
      baseUrl = VoiceProviderType.ELEVENLABS.defaultBaseUrl,
      authMethod = AuthMethod.XI_API_KEY,
      vaultKeyId = "vault_voice_elevenlabs",
      selectedModel = "eleven_multilingual_v2",
      outputFormat = "mp3",
      connectionStatus = if (keyVault.hasKey("vault_voice_elevenlabs")) ConnectionStatus.UNTESTED else ConnectionStatus.NOT_CONFIGURED,
      quotaSummary = "Add xi-api-key and tap Test Connection to fetch real voices & character quota"
    ),
    VoiceProviderConfig(
      id = "voice_cartesia",
      name = "Cartesia",
      type = VoiceProviderType.CARTESIA,
      baseUrl = VoiceProviderType.CARTESIA.defaultBaseUrl,
      authMethod = AuthMethod.X_API_KEY,
      vaultKeyId = "vault_voice_cartesia",
      selectedModel = "sonic-2",
      outputFormat = "wav",
      connectionStatus = if (keyVault.hasKey("vault_voice_cartesia")) ConnectionStatus.UNTESTED else ConnectionStatus.NOT_CONFIGURED,
      quotaSummary = "Uses Cartesia X-API-Key + Cartesia-Version header (/voices & /tts/bytes)"
    ),
    VoiceProviderConfig(
      id = "voice_google_cloud",
      name = "Google Cloud TTS",
      type = VoiceProviderType.GOOGLE_CLOUD_TTS,
      baseUrl = VoiceProviderType.GOOGLE_CLOUD_TTS.defaultBaseUrl,
      authMethod = AuthMethod.X_GOOG_API_KEY,
      vaultKeyId = "vault_voice_google_cloud",
      selectedModel = "Neural2",
      outputFormat = "mp3",
      connectionStatus = if (keyVault.hasKey("vault_voice_google_cloud")) ConnectionStatus.UNTESTED else ConnectionStatus.NOT_CONFIGURED,
      quotaSummary = "Requires Google Cloud Text-to-Speech API key"
    ),
    VoiceProviderConfig(
      id = "voice_openai_audio",
      name = "OpenAI Audio",
      type = VoiceProviderType.OPENAI_AUDIO,
      baseUrl = VoiceProviderType.OPENAI_AUDIO.defaultBaseUrl,
      authMethod = AuthMethod.BEARER_TOKEN,
      vaultKeyId = "vault_voice_openai_audio",
      selectedModel = "gpt-4o-mini-tts",
      selectedVoiceId = "alloy",
      outputFormat = "mp3",
      connectionStatus = if (keyVault.hasKey("vault_voice_openai_audio")) ConnectionStatus.UNTESTED else ConnectionStatus.NOT_CONFIGURED,
      quotaSummary = "Requires OpenAI API key (/v1/audio/speech)"
    ),
    VoiceProviderConfig(
      id = "voice_playht",
      name = "PlayHT",
      type = VoiceProviderType.PLAYHT,
      baseUrl = VoiceProviderType.PLAYHT.defaultBaseUrl,
      authMethod = AuthMethod.CUSTOM_HEADER,
      customHeaderName = "AUTHORIZATION",
      vaultKeyId = "vault_voice_playht",
      selectedModel = "Play3.0-mini",
      outputFormat = "mp3",
      connectionStatus = if (keyVault.hasKey("vault_voice_playht")) ConnectionStatus.UNTESTED else ConnectionStatus.NOT_CONFIGURED,
      quotaSummary = "Requires PlayHT Secret Key + X-USER-ID"
    ),
    VoiceProviderConfig(
      id = "voice_android_local",
      name = "On-Device Android TTS",
      type = VoiceProviderType.ANDROID_LOCAL_TTS,
      baseUrl = VoiceProviderType.ANDROID_LOCAL_TTS.defaultBaseUrl,
      authMethod = AuthMethod.NONE,
      selectedModel = "android.speech.tts",
      selectedVoiceId = "local_bn",
      discoveredVoices = listOf(
        VoiceCatalogEntry("local_bn", "Bengali Narrator (On-Device)", "Bengali", "local"),
        VoiceCatalogEntry("local_en", "English Studio (On-Device)", "English", "local"),
        VoiceCatalogEntry("local_hi", "Hindi Narrator (On-Device)", "Hindi", "local"),
        VoiceCatalogEntry("local_es", "Spanish Narrator (On-Device)", "Spanish", "local")
      ),
      outputFormat = "wav",
      connectionStatus = ConnectionStatus.CONNECTED,
      quotaSummary = "Free • Always available offline WAV synthesis"
    )
  )

  private fun defaultInternalAgents(): List<InternalAgentConfig> = listOf(
    InternalAgentConfig(
      id = "agent_production",
      name = "Production Agent",
      role = InternalAgentRole.PRODUCTION,
      description = InternalAgentRole.PRODUCTION.shortDescription,
      providerId = "prov_firebase_gemini",
      modelId = GeminiAiService.MODEL_NAME,
      systemInstructions = InternalAgentRole.PRODUCTION.defaultInstructions,
      permissions = setOf(ToolPermission.READ_PROJECT, ToolPermission.READ_ASSETS, ToolPermission.MODIFY_PROJECT_FILES)
    ),
    InternalAgentConfig(
      id = "agent_research",
      name = "Research Agent",
      role = InternalAgentRole.RESEARCH,
      description = InternalAgentRole.RESEARCH.shortDescription,
      providerId = "prov_firebase_gemini",
      modelId = GeminiAiService.MODEL_NAME,
      systemInstructions = InternalAgentRole.RESEARCH.defaultInstructions,
      permissions = setOf(ToolPermission.READ_PROJECT)
    ),
    InternalAgentConfig(
      id = "agent_developer",
      name = "Developer Agent",
      role = InternalAgentRole.DEVELOPER,
      description = InternalAgentRole.DEVELOPER.shortDescription,
      providerId = "prov_firebase_gemini",
      modelId = GeminiAiService.MODEL_NAME,
      systemInstructions = InternalAgentRole.DEVELOPER.defaultInstructions,
      permissions = setOf(ToolPermission.READ_PROJECT, ToolPermission.GENERATE_CODE)
    ),
    InternalAgentConfig(
      id = "agent_script",
      name = "Script Agent",
      role = InternalAgentRole.SCRIPT,
      description = InternalAgentRole.SCRIPT.shortDescription,
      providerId = "prov_firebase_gemini",
      modelId = GeminiAiService.MODEL_NAME,
      systemInstructions = InternalAgentRole.SCRIPT.defaultInstructions,
      permissions = setOf(ToolPermission.READ_PROJECT)
    ),
    InternalAgentConfig(
      id = "agent_audio",
      name = "Audio Agent",
      role = InternalAgentRole.AUDIO,
      description = InternalAgentRole.AUDIO.shortDescription,
      providerId = "prov_firebase_gemini",
      modelId = GeminiAiService.MODEL_NAME,
      systemInstructions = InternalAgentRole.AUDIO.defaultInstructions,
      permissions = setOf(ToolPermission.READ_PROJECT, ToolPermission.READ_ASSETS, ToolPermission.GENERATE_AUDIO)
    ),
    InternalAgentConfig(
      id = "agent_subtitle",
      name = "Subtitle Agent",
      role = InternalAgentRole.SUBTITLE,
      description = InternalAgentRole.SUBTITLE.shortDescription,
      providerId = "prov_firebase_gemini",
      modelId = GeminiAiService.MODEL_NAME,
      systemInstructions = InternalAgentRole.SUBTITLE.defaultInstructions,
      permissions = setOf(ToolPermission.READ_PROJECT, ToolPermission.MODIFY_PROJECT_FILES)
    ),
    InternalAgentConfig(
      id = "agent_quality",
      name = "Quality Agent",
      role = InternalAgentRole.QUALITY,
      description = InternalAgentRole.QUALITY.shortDescription,
      providerId = "prov_firebase_gemini",
      modelId = GeminiAiService.MODEL_NAME,
      systemInstructions = InternalAgentRole.QUALITY.defaultInstructions,
      permissions = setOf(ToolPermission.READ_PROJECT, ToolPermission.READ_ASSETS)
    )
  )
}
