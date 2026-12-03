package com.example.motionlab.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.motionlab.data.FirestoreRepository
import com.example.motionlab.engine.ProjectEngine
import com.example.motionlab.firebase.GoogleOAuthScope
import com.example.motionlab.firebase.SharedGoogleAuthManager
import com.example.motionlab.model.*
import com.example.motionlab.service.*
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

enum class ScreenDestination {
  HOME,
  EDITOR,
  AI_CREATE_AGENT,
  AUDIO_SRT_STUDIO,
  AI_CODE_BRIDGE,
  ASSET_LIBRARY,
  TEMPLATES,
  ADMIN_LICENSE,
  // Developer Mode & Connected Systems
  DEVELOPER_MODE_HUB,
  CLAUDE_STUDIO,
  THIRD_PARTY_SYSTEM,
  EXTERNAL_VOICE_STUDIO,
  VOICE_AUDIO_RESULT,
  AGENT_MANAGEMENT,
  DEV_CODE_TOOLS,
  MCP_INTEGRATIONS,
  API_KEY_MANAGEMENT
}

enum class ActiveEditorTool {
  NONE,
  TRIM,
  AUDIO,
  TEXT,
  SUBTITLES,
  STICKERS,
  EFFECTS,
  TRANSITIONS,
  FILTERS,
  OVERLAY,
  ANIMATION,
  KEYFRAMES,
  SPEED,
  CROP,
  MASK,
  ADJUST,
  COVER,
  VERSIONS
}

class MotionLabViewModel(
  private val appContext: Context,
  private val repository: FirestoreRepository,
  val geminiAi: GeminiAiService,
  val ttsEngine: RealTtsEngine,
  val audioPlayer: AudioPlaybackEngine,
  val productionAgent: AiProductionAgentService,
  val audioSrtService: AudioSrtService,
  val codeBridge: CodeBridgeService,
  val qualityInspector: QualityInspectorService,
  val exportRenderer: ExportRenderService,
  val licenseService: LicenseService,
  val googleAuthManager: SharedGoogleAuthManager,
  val unifiedAi: UnifiedAiService? = null,
  val providerRegistry: ActiveAiProviderRegistry? = null,
  val appUpdateService: AppUpdateService = AppUpdateService(appContext),
  val assetGenerator: ProceduralAssetGeneratorService = ProceduralAssetGeneratorService(appContext)
) : ViewModel() {

  val appUpdateState: StateFlow<InAppUpdateState> = appUpdateService.state

  val aiProviders: StateFlow<List<ExternalAiProvider>> =
    providerRegistry?.providers ?: MutableStateFlow(emptyList())

  val globalDefaultProviderId: StateFlow<String> =
    providerRegistry?.globalDefaultProviderId ?: MutableStateFlow(ActiveAiProviderRegistry.BUILT_IN_GEMINI_ID)

  fun activeAiProviderLabel(): String =
    unifiedAi?.activeProviderInfo()?.second ?: "Gemini (${GeminiAiService.MODEL_NAME})"

  fun selectGlobalAiProvider(providerId: String) {
    val reg = providerRegistry ?: return
    val target = reg.providers.value.firstOrNull { it.id == providerId } ?: return
    if (!reg.isProviderReady(target)) {
      showSnackbar("Configure API key & discover models for ${target.name} in Third-Party System -> Providers first.")
      return
    }
    reg.setGlobalDefaultProvider(target.id)
    showSnackbar("Switched active AI provider to ${target.name.substringBefore(" (")} (${target.activeModel})")
  }

  private val projectEngine = ProjectEngine(MotionLabProject.createEmpty())

  // --- Navigation & Editor Chrome ---
  private val _currentScreen = MutableStateFlow(ScreenDestination.HOME)
  val currentScreen: StateFlow<ScreenDestination> = _currentScreen.asStateFlow()

  private val _activeTool = MutableStateFlow(ActiveEditorTool.NONE)
  val activeTool: StateFlow<ActiveEditorTool> = _activeTool.asStateFlow()

  private val _isFullscreenPreview = MutableStateFlow(false)
  val isFullscreenPreview: StateFlow<Boolean> = _isFullscreenPreview.asStateFlow()

  private val _snackbarMessage = MutableStateFlow<String?>(null)
  val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

  private val _firestoreError = MutableStateFlow<String?>(null)
  val firestoreError: StateFlow<String?> = _firestoreError.asStateFlow()

  // --- Active Editor Project & Playback ---
  private val _activeProject = MutableStateFlow(projectEngine.currentProject)
  val activeProject: StateFlow<MotionLabProject> = _activeProject.asStateFlow()

  private val _selectedClipId = MutableStateFlow<String?>(projectEngine.currentProject.videoClips.firstOrNull()?.id)
  val selectedClipId: StateFlow<String?> = _selectedClipId.asStateFlow()

  private val _currentPlayheadMs = MutableStateFlow(0L)
  val currentPlayheadMs: StateFlow<Long> = _currentPlayheadMs.asStateFlow()

  private val _isPlaying = MutableStateFlow(false)
  val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

  private val _canUndo = MutableStateFlow(false)
  val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

  private val _canRedo = MutableStateFlow(false)
  val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

  private val _isSavingProject = MutableStateFlow(false)
  val isSavingProject: StateFlow<Boolean> = _isSavingProject.asStateFlow()

  // --- Realtime Firestore Data Streams (Two-Tier CancellationException Unwrapping) ---
  private val _licenseState = MutableStateFlow(LicenseState())
  val licenseState: StateFlow<LicenseState> = _licenseState.asStateFlow()

  private val _projects = MutableStateFlow<List<MotionLabProject>>(emptyList())
  val projects: StateFlow<List<MotionLabProject>> = _projects.asStateFlow()

  private val _projectVersions = MutableStateFlow<List<ProjectVersion>>(emptyList())
  val projectVersions: StateFlow<List<ProjectVersion>> = _projectVersions.asStateFlow()

  private val _assets = MutableStateFlow<List<MediaAssetRecord>>(emptyList())
  val assets: StateFlow<List<MediaAssetRecord>> = _assets.asStateFlow()

  private val _exports = MutableStateFlow<List<ExportJobRecord>>(emptyList())
  val exports: StateFlow<List<ExportJobRecord>> = _exports.asStateFlow()

  private val _managedLicenses = MutableStateFlow<List<ManagedLicenseRecord>>(emptyList())
  val managedLicenses: StateFlow<List<ManagedLicenseRecord>> = _managedLicenses.asStateFlow()

  private val _auditLogs = MutableStateFlow<List<AuditLogEntry>>(emptyList())
  val auditLogs: StateFlow<List<AuditLogEntry>> = _auditLogs.asStateFlow()

  // --- AI Assistant, Production Agent, Code Bridge, Quality, Export ---
  private val _showAiAssistant = MutableStateFlow(false)
  val showAiAssistant: StateFlow<Boolean> = _showAiAssistant.asStateFlow()

  private val _isAiAssistantBusy = MutableStateFlow(false)
  val isAiAssistantBusy: StateFlow<Boolean> = _isAiAssistantBusy.asStateFlow()

  private val _aiAssistantHistory = MutableStateFlow<List<Pair<String, AiAssistantCommandResult>>>(emptyList())
  val aiAssistantHistory: StateFlow<List<Pair<String, AiAssistantCommandResult>>> = _aiAssistantHistory.asStateFlow()

  private val _productionJob = MutableStateFlow<ProductionJob?>(null)
  val productionJob: StateFlow<ProductionJob?> = _productionJob.asStateFlow()

  private val _isProductionPaused = MutableStateFlow(false)
  val isProductionPaused: StateFlow<Boolean> = _isProductionPaused.asStateFlow()

  private val _codeBridgeState = MutableStateFlow(CodeCompositionState(rawCode = ""))
  val codeBridgeState: StateFlow<CodeCompositionState> = _codeBridgeState.asStateFlow()

  private val _isAudioStudioBusy = MutableStateFlow(false)
  val isAudioStudioBusy: StateFlow<Boolean> = _isAudioStudioBusy.asStateFlow()

  private val _qualityReport = MutableStateFlow<QualityInspectionReport?>(null)
  val qualityReport: StateFlow<QualityInspectionReport?> = _qualityReport.asStateFlow()

  private val _showExportDialog = MutableStateFlow(false)
  val showExportDialog: StateFlow<Boolean> = _showExportDialog.asStateFlow()

  private val _exportJobState = MutableStateFlow(ExportJobState())
  val exportJobState: StateFlow<ExportJobState> = _exportJobState.asStateFlow()

  // --- Visual vs. Synchronized Modular Code Mode & Direct Canvas Selection ---
  private val _editorMode = MutableStateFlow("VISUAL")
  val editorMode: StateFlow<String> = _editorMode.asStateFlow()

  private val _selectedCanvasElementType = MutableStateFlow(CanvasElementType.VIDEO_CLIP)
  val selectedCanvasElementType: StateFlow<CanvasElementType> = _selectedCanvasElementType.asStateFlow()

  private val _selectedCanvasElementId = MutableStateFlow<String?>(null)
  val selectedCanvasElementId: StateFlow<String?> = _selectedCanvasElementId.asStateFlow()

  // --- 21-Category Professional Asset Library & 10-Capability Production Agent Permissions ---
  private val _catalogRefreshTick = MutableStateFlow(0)
  val catalogRefreshTick: StateFlow<Int> = _catalogRefreshTick.asStateFlow()

  private val _agentPermissions = MutableStateFlow(ProductionAgentPermission.entries.toSet())
  val agentPermissions: StateFlow<Set<ProductionAgentPermission>> = _agentPermissions.asStateFlow()

  private var playbackJob: Job? = null
  private var autoSaveJob: Job? = null
  private var realtimeObserversJob: Job? = null
  private var versionsListenerJob: Job? = null
  private var adminListenersJob: Job? = null
  private var productionCoroutineJob: Job? = null
  private var exportCoroutineJob: Job? = null
  private var hasSeededInitialProject = false

  init {
    startPlaybackTicker()
    observeGoogleSessionForAdminSync()
    if (repository.isAuthenticated()) {
      bootstrapUserAndStreams()
    }
  }

  private fun observeGoogleSessionForAdminSync() {
    viewModelScope.launch {
      googleAuthManager.session.collect { session ->
        if (session.isConnected) {
          val email = session.email.trim()
          if (email.lowercase() in LicenseState.BOOTSTRAP_ADMIN_EMAILS) {
            val cur = _licenseState.value
            if (!cur.isAdmin || cur.ownerEmail != email) {
              _licenseState.value = licenseService.evaluateEffectiveState(
                cur.copy(
                  userId = session.uid.orEmpty().ifBlank { cur.userId },
                  displayName = session.displayName.ifBlank { cur.displayName },
                  ownerEmail = email,
                  role = "admin",
                  tier = LicenseTier.STUDIO_ENTERPRISE,
                  activePermissions = FeaturePermission.entries.toSet(),
                  exportMonthlyLimit = maxOf(cur.exportMonthlyLimit, 10000)
                )
              )
            }
          }
        }
      }
    }
  }

  fun getInstallationDeviceId(): String {
    val prefs = appContext.getSharedPreferences("motionlab_device_installation", Context.MODE_PRIVATE)
    val saved = prefs.getString("installation_device_id", null)
    if (!saved.isNullOrBlank()) return saved
    val androidId = try {
      android.provider.Settings.Secure.getString(
        appContext.contentResolver,
        android.provider.Settings.Secure.ANDROID_ID
      )
    } catch (_: Exception) {
      null
    }
    val resolved = if (!androidId.isNullOrBlank() && androidId != "9774d56d682e549c") {
      "dev_${androidId.take(24)}"
    } else {
      "dev_${UUID.randomUUID().toString().replace("-", "").take(16)}"
    }
    prefs.edit().putString("installation_device_id", resolved).apply()
    return resolved
  }

  /**
   * Called automatically when the shared one-time Google session connects.
   * Starts Firestore cloud sync without losing any local editor state.
   */
  fun onGoogleSessionConnected() {
    val session = googleAuthManager.session.value
    if (session.isConnected && session.email.trim().lowercase() in LicenseState.BOOTSTRAP_ADMIN_EMAILS) {
      _licenseState.value = licenseService.evaluateEffectiveState(
        _licenseState.value.copy(
          userId = session.uid.orEmpty().ifBlank { _licenseState.value.userId },
          displayName = session.displayName,
          ownerEmail = session.email.trim(),
          role = "admin",
          tier = LicenseTier.STUDIO_ENTERPRISE,
          activePermissions = FeaturePermission.entries.toSet(),
          exportMonthlyLimit = 10000
        )
      )
    }
    if (!repository.isAuthenticated()) return
    _firestoreError.value = null
    bootstrapUserAndStreams()
  }

  /**
   * Called before signing out / disconnecting Google Account in Settings.
   * Stops all Firestore listeners cleanly while keeping local editing usable.
   */
  fun onGoogleSessionDisconnected() {
    autoSaveJob?.cancel()
    realtimeObserversJob?.cancel()
    versionsListenerJob?.cancel()
    adminListenersJob?.cancel()
    hasSeededInitialProject = false
    _firestoreError.value = null
    _licenseState.value = LicenseState()
    _managedLicenses.value = emptyList()
    _auditLogs.value = emptyList()
    _projectVersions.value = emptyList()
    _projects.value = if (_activeProject.value.hasContent) listOf(_activeProject.value) else emptyList()
  }

  private fun bootstrapUserAndStreams() {
    if (!repository.isAuthenticated()) return
    realtimeObserversJob?.cancel()
    realtimeObserversJob = viewModelScope.launch {
      val profileRes = repository.ensureUserProfile()
      if (profileRes.isSuccess) {
        val state = licenseService.evaluateEffectiveState(profileRes.getOrThrow())
        _licenseState.value = state
        startAdminOrScopedAuditStream(state.isAdmin)
      } else {
        _firestoreError.value = profileRes.exceptionOrNull()?.localizedMessage
          ?: "Could not initialize user profile in Firestore."
      }
      startRealtimeObservers()
    }
  }

  private fun kotlinx.coroutines.CoroutineScope.startRealtimeObservers() {
    // 1. User Profile
    launch {
      repository.observeUserProfile()
        .catch { err -> handleStreamFailure("profile", err) }
        .collect { profile ->
          val prevAdmin = _licenseState.value.isAdmin
          val effective = licenseService.evaluateEffectiveState(profile)
          _licenseState.value = effective
          if (!profile.isAdmin && profile.licenseKey.isNotBlank() && licenseService.isExpired(profile.expiryDate)) {
            launch {
              repository.revertExpiredUserLicenseToFree(profile.userId)
              showSnackbar("License key expired (${profile.expiryDate}). Account reverted to standard Free User.")
            }
          }
          if (effective.isAdmin != prevAdmin) {
            startAdminOrScopedAuditStream(effective.isAdmin)
          }
        }
    }

    // 2. Projects
    launch {
      repository.observeProjects()
        .catch { err -> handleStreamFailure("projects", err) }
        .collect { list ->
          _projects.value = list
          if (list.isNotEmpty() && !hasSeededInitialProject) {
            hasSeededInitialProject = true
            loadProjectIntoEditor(list.first(), navigate = false)
          } else if (list.isEmpty()) {
            hasSeededInitialProject = true
          }
        }
    }

    // 3. Assets
    launch {
      repository.observeAssets()
        .catch { err -> handleStreamFailure("assets", err) }
        .collect { _assets.value = it }
    }

    // 4. Exports
    launch {
      repository.observeExports()
        .catch { err -> handleStreamFailure("exports", err) }
        .collect { _exports.value = it }
    }
  }

  private fun startAdminOrScopedAuditStream(isAdmin: Boolean) {
    if (!repository.isAuthenticated()) return
    adminListenersJob?.cancel()
    adminListenersJob = viewModelScope.launch {
      launch {
        repository.observeAuditLogs(isAdmin)
          .catch { err -> handleStreamFailure("audit logs", err) }
          .collect { _auditLogs.value = it }
      }
      if (isAdmin) {
        launch {
          repository.observeManagedLicenses()
            .catch { err -> handleStreamFailure("licenses", err) }
            .collect { _managedLicenses.value = it }
        }
      } else {
        _managedLicenses.value = emptyList()
      }
    }
  }

  private fun observeVersionsFor(projectId: String) {
    versionsListenerJob?.cancel()
    if (!repository.isAuthenticated()) {
      _projectVersions.value = emptyList()
      return
    }
    versionsListenerJob = viewModelScope.launch {
      repository.observeProjectVersions(projectId)
        .catch { err -> handleStreamFailure("versions", err) }
        .collect { _projectVersions.value = it }
    }
  }

  private fun handleStreamFailure(label: String, error: Throwable) {
    if (!repository.isAuthenticated()) return
    val firestoreError = generateSequence(error) { it.cause }
      .filterIsInstance<FirebaseFirestoreException>()
      .firstOrNull()
    if (firestoreError == null && error is CancellationException) throw error
    val root = firestoreError ?: error
    _firestoreError.value = "Failed to sync $label: ${root.localizedMessage ?: "Permission or network error"}"
  }

  // ------------------------------------------------------------------
  // Playback & Synchronized MediaPlayer
  // ------------------------------------------------------------------
  private fun startPlaybackTicker() {
    playbackJob?.cancel()
    playbackJob = viewModelScope.launch {
      while (true) {
        if (_isPlaying.value) {
          val proj = _activeProject.value
          val next = _currentPlayheadMs.value + 50L
          if (next >= proj.durationMs) {
            _currentPlayheadMs.value = 0L
            _isPlaying.value = false
            audioPlayer.stopAll()
          } else {
            _currentPlayheadMs.value = next
            val allMuted = proj.audioTracks.all { it.isMuted }
            audioPlayer.syncPlayback(proj.audioTracks, next, isPlaying = true, globalMuted = allMuted)
          }
        }
        delay(50L)
      }
    }
  }

  fun togglePlayback() {
    val next = !_isPlaying.value
    _isPlaying.value = next
    if (!next) {
      audioPlayer.pauseAll()
    } else {
      val proj = _activeProject.value
      audioPlayer.syncPlayback(proj.audioTracks, _currentPlayheadMs.value, true, proj.audioTracks.all { it.isMuted })
    }
  }

  fun seekTo(ms: Long) {
    val clamped = ms.coerceIn(0L, _activeProject.value.durationMs.coerceAtLeast(1000L))
    _currentPlayheadMs.value = clamped
    if (_isPlaying.value) {
      val proj = _activeProject.value
      audioPlayer.syncPlayback(proj.audioTracks, clamped, true, proj.audioTracks.all { it.isMuted })
    }
  }

  fun navigateTo(screen: ScreenDestination) {
    _currentScreen.value = screen
    if (screen != ScreenDestination.EDITOR) {
      _isPlaying.value = false
      audioPlayer.pauseAll()
      ttsEngine.stopPreview()
    }
  }

  fun setActiveTool(tool: ActiveEditorTool) {
    _activeTool.value = if (_activeTool.value == tool) ActiveEditorTool.NONE else tool
  }

  fun toggleFullscreenPreview() {
    _isFullscreenPreview.value = !_isFullscreenPreview.value
  }

  fun toggleAiAssistant() {
    _showAiAssistant.value = !_showAiAssistant.value
  }

  fun showSnackbar(msg: String) {
    _snackbarMessage.value = msg
  }

  fun clearSnackbar() {
    _snackbarMessage.value = null
  }

  fun clearFirestoreError() {
    _firestoreError.value = null
  }

  // ------------------------------------------------------------------
  // Project CRUD, Autosave & Version Snapshots
  // ------------------------------------------------------------------
  fun loadProjectIntoEditor(project: MotionLabProject, navigate: Boolean = true) {
    _isPlaying.value = false
    audioPlayer.stopAll()
    projectEngine.loadProject(project)
    _activeProject.value = projectEngine.currentProject
    _selectedClipId.value = projectEngine.currentProject.videoClips.firstOrNull()?.id
    _currentPlayheadMs.value = 0L
    syncUndoRedoFlags()
    observeVersionsFor(projectEngine.currentProject.id)
    if (navigate) {
      _currentScreen.value = ScreenDestination.EDITOR
    }
  }

  fun createNewBlankProject(title: String = "Untitled Project", aspect: AspectRatio = AspectRatio.RATIO_16_9) {
    val newProj = MotionLabProject.createEmpty(
      id = "proj_${System.currentTimeMillis()}",
      title = title.ifBlank { "Untitled Project" }.take(140),
      description = "",
      aspectRatio = aspect
    )
    loadProjectIntoEditor(newProj, navigate = true)
    upsertLocalProjectList(newProj)
    saveActiveProjectToCloud(forceCreate = true)
    showSnackbar(
      if (repository.isAuthenticated()) "Created '${newProj.title}' & synced to cloud"
      else "Created '${newProj.title}' locally"
    )
  }

  fun createProjectFromTemplate(template: MotionLabProject) {
    val cloned = template.copy(
      id = "proj_${System.currentTimeMillis()}",
      title = "${template.title} Copy",
      createdAt = System.currentTimeMillis(),
      updatedAt = System.currentTimeMillis()
    )
    loadProjectIntoEditor(cloned, navigate = true)
    upsertLocalProjectList(cloned)
    saveActiveProjectToCloud(forceCreate = true)
    showSnackbar(
      if (repository.isAuthenticated()) "Template '${template.title}' cloned to your cloud workspace"
      else "Template '${template.title}' opened locally"
    )
  }

  fun duplicateProject(project: MotionLabProject) {
    val copy = project.copy(
      id = "proj_${System.currentTimeMillis()}",
      title = "${project.title} (Copy)".take(140),
      createdAt = System.currentTimeMillis(),
      updatedAt = System.currentTimeMillis()
    )
    upsertLocalProjectList(copy)
    if (!repository.isAuthenticated()) {
      showSnackbar("Duplicated '${project.title}' locally")
      return
    }
    viewModelScope.launch {
      val res = repository.saveProject(copy, forceCreate = true)
      if (res.isSuccess) showSnackbar("Duplicated '${project.title}'")
      else showSnackbar("Duplicate failed: ${res.exceptionOrNull()?.localizedMessage}")
    }
  }

  fun renameProjectById(project: MotionLabProject, newTitle: String) {
    val clean = newTitle.trim().take(140)
    if (clean.isBlank()) return
    if (project.id == _activeProject.value.id) {
      applyEngineEdit { renameProject(clean) }
    } else {
      val updated = project.copy(title = clean, updatedAt = System.currentTimeMillis())
      upsertLocalProjectList(updated)
      if (repository.isAuthenticated()) {
        viewModelScope.launch {
          repository.saveProject(updated)
        }
      }
      showSnackbar("Renamed project to '$clean'")
    }
  }

  fun toggleArchiveProject(project: MotionLabProject) {
    val next = project.copy(isArchived = !project.isArchived, updatedAt = System.currentTimeMillis())
    if (project.id == _activeProject.value.id) {
      applyEngineEdit { toggleArchive() }
    } else {
      upsertLocalProjectList(next)
      if (repository.isAuthenticated()) {
        viewModelScope.launch { repository.saveProject(next) }
      }
      showSnackbar(if (next.isArchived) "Archived '${project.title}'" else "Restored '${project.title}'")
    }
  }

  fun deleteProject(projectId: String) {
    _projects.value = _projects.value.filterNot { it.id == projectId }
    if (!repository.isAuthenticated()) {
      showSnackbar("Removed local project")
      return
    }
    viewModelScope.launch {
      val res = repository.deleteProject(projectId)
      if (res.isSuccess) {
        showSnackbar("Deleted project permanently")
      } else {
        showSnackbar("Delete failed: ${res.exceptionOrNull()?.localizedMessage}")
      }
    }
  }

  /**
   * On-demand Google-gated Cloud Sync:
   * Checks the shared Google session first; prompts Sign-In ONLY if not yet connected.
   */
  fun syncActiveProjectToCloudWithAuth() {
    googleAuthManager.requestAuthIfNeeded(
      featureName = "Cloud Project Sync",
      reason = "Connect Google once to back up your MOTIONLAB AI projects and sync across devices.",
      requiredScope = GoogleOAuthScope.CLOUD_SYNC
    ) {
      saveActiveProjectToCloud(forceCreate = true, showSuccessToast = true)
    }
  }

  /**
   * On-demand incremental Google Drive Backup scope check:
   * Reuses the existing Google session without repeating full sign-in.
   */
  fun requestGoogleDriveBackupScope(onAuthorized: () -> Unit) {
    googleAuthManager.requestAuthIfNeeded(
      featureName = "Google Drive Backup",
      reason = "Allow Google Drive file access to back up or import MOTIONLAB project packages.",
      requiredScope = GoogleOAuthScope.GOOGLE_DRIVE_BACKUP,
      onAuthorized = onAuthorized
    )
  }

  fun saveVersionSnapshot(description: String) {
    googleAuthManager.requestAuthIfNeeded(
      featureName = "Cloud Version History",
      reason = "Connect your Google account once to store immutable project snapshots in the cloud.",
      requiredScope = GoogleOAuthScope.CLOUD_SYNC
    ) {
      val proj = _activeProject.value
      val nextNum = (proj.versionCount + 1).coerceAtLeast(1)
      viewModelScope.launch {
        val snapRes = repository.createProjectVersionSnapshot(proj, nextNum, description)
        if (snapRes.isSuccess) {
          applyEngineEdit { applyExternalMutation(currentProject.copy(versionCount = nextNum)) }
          showSnackbar("Saved Version v$nextNum to Cloud")
        } else {
          showSnackbar("Version save failed: ${snapRes.exceptionOrNull()?.localizedMessage}")
        }
      }
    }
  }

  fun restoreProjectVersion(version: ProjectVersion) {
    applyEngineEdit { restoreVersion(version) }
    showSnackbar("Restored snapshot v${version.versionNumber}: ${version.description}")
  }

  private fun upsertLocalProjectList(project: MotionLabProject) {
    val cur = _projects.value.toMutableList()
    val idx = cur.indexOfFirst { it.id == project.id }
    if (idx >= 0) cur[idx] = project else cur.add(0, project)
    _projects.value = cur
  }

  private fun applyEngineEdit(block: ProjectEngine.() -> MotionLabProject) {
    val updated = projectEngine.block()
    _activeProject.value = updated
    upsertLocalProjectList(updated)
    if (_selectedClipId.value == null || updated.videoClips.none { it.id == _selectedClipId.value }) {
      _selectedClipId.value = updated.videoClips.firstOrNull()?.id
    }
    syncUndoRedoFlags()
    scheduleAutoSave()
  }

  private fun syncUndoRedoFlags() {
    _canUndo.value = projectEngine.canUndo
    _canRedo.value = projectEngine.canRedo
  }

  private fun scheduleAutoSave() {
    if (!repository.isAuthenticated()) return
    autoSaveJob?.cancel()
    autoSaveJob = viewModelScope.launch {
      delay(900L)
      saveActiveProjectToCloud(forceCreate = false)
    }
  }

  fun saveActiveProjectToCloud(forceCreate: Boolean = false, showSuccessToast: Boolean = false) {
    if (!repository.isAuthenticated()) return
    val proj = _activeProject.value
    viewModelScope.launch {
      _isSavingProject.value = true
      val res = repository.saveProject(proj, forceCreate = forceCreate)
      _isSavingProject.value = false
      if (res.isFailure) {
        _firestoreError.value = "Autosave error: ${res.exceptionOrNull()?.localizedMessage}"
      } else if (showSuccessToast) {
        showSnackbar("Synced '${proj.title}' to Google Cloud")
      }
    }
  }

  fun undo() {
    _activeProject.value = projectEngine.undo()
    syncUndoRedoFlags()
    scheduleAutoSave()
  }

  fun redo() {
    _activeProject.value = projectEngine.redo()
    syncUndoRedoFlags()
    scheduleAutoSave()
  }

  fun selectClip(clipId: String?) {
    _selectedClipId.value = clipId
  }

  // ------------------------------------------------------------------
  // All 15 Mobile Editor Tool Actions
  // ------------------------------------------------------------------
  fun splitClipAtPlayhead() {
    val beforeCount = _activeProject.value.videoClips.size
    applyEngineEdit { splitClipAtPlayhead(_currentPlayheadMs.value) }
    if (_activeProject.value.videoClips.size > beforeCount) {
      showSnackbar("Split clip at ${_currentPlayheadMs.value / 1000.0}s")
    } else {
      showSnackbar("Move playhead inside a clip (at least 0.4s from edges) to split")
    }
  }

  fun trimSelectedClip(trimStartMs: Long, trimEndMs: Long) {
    val cid = _selectedClipId.value ?: return
    applyEngineEdit { trimClip(cid, trimStartMs, trimEndMs) }
  }

  fun deleteSelectedClip() {
    val cid = _selectedClipId.value ?: return
    applyEngineEdit { deleteClip(cid) }
    showSnackbar("Removed clip from timeline")
  }

  fun reorderSelectedClip(moveLeft: Boolean) {
    val cid = _selectedClipId.value ?: return
    applyEngineEdit { reorderClip(cid, moveLeft) }
  }

  fun duplicateSelectedClip() {
    val cid = _selectedClipId.value ?: return
    applyEngineEdit { duplicateClip(cid) }
    showSnackbar("Duplicated selected clip")
  }

  fun applyFilter(filter: VideoFilter, applyAll: Boolean = false) {
    applyEngineEdit { applyFilter(if (applyAll) null else _selectedClipId.value, filter) }
  }

  fun updateAdjustments(brightness: Float, contrast: Float, saturation: Float) {
    val cid = _selectedClipId.value ?: return
    applyEngineEdit { updateClipAdjustments(cid, brightness, contrast, saturation) }
  }

  fun updateClipSpeed(speed: Float) {
    val cid = _selectedClipId.value ?: return
    applyEngineEdit { updateClipSpeed(cid, speed) }
  }

  fun updateTransition(transition: TransitionType, applyAll: Boolean = false) {
    applyEngineEdit { updateClipTransition(if (applyAll) null else _selectedClipId.value, transition) }
  }

  fun updateClipAnimation(animation: ClipAnimationStyle) {
    val cid = _selectedClipId.value ?: return
    applyEngineEdit { updateClipAnimation(cid, animation) }
  }

  fun updateClipTransform(cropAspect: String, scale: Float, rotationDeg: Float) {
    val cid = _selectedClipId.value ?: return
    applyEngineEdit { updateClipTransform(cid, cropAspect, scale, rotationDeg) }
  }

  fun setVideoEffect(effect: VideoEffect) = applyEngineEdit { setVideoEffect(effect) }

  fun setMaskShape(mask: MaskShape) {
    if (!licenseService.hasPermission(_licenseState.value, FeaturePermission.ADVANCED_EDITING)) {
      showSnackbar("Masking requires Advanced Editing permission (upgrade or activate license in Me tab).")
      return
    }
    applyEngineEdit { setMaskShape(mask) }
  }

  fun setOverlayOpacity(opacity: Float) {
    applyEngineEdit { setOverlayLayer(_activeProject.value.overlayUri, opacity) }
  }

  fun clearOverlayLayer() = applyEngineEdit { setOverlayLayer("", 0.45f) }

  fun setAspectRatio(ratio: AspectRatio) = applyEngineEdit { updateAspectRatio(ratio) }

  fun setResolutionAndFps(res: ExportResolution, fps: Int) = applyEngineEdit { updateResolutionAndFps(res, fps) }

  fun toggleMuteAll() {
    applyEngineEdit { toggleMuteAllClips() }
    audioPlayer.pauseAll()
  }

  fun updateAudioVolume(trackId: String, vol: Float) = applyEngineEdit { updateAudioTrackVolume(trackId, vol) }

  fun toggleAudioMute(trackId: String) = applyEngineEdit { toggleAudioTrackMute(trackId) }

  fun deleteAudioTrack(trackId: String) = applyEngineEdit { deleteAudioTrack(trackId) }

  fun addTextOverlay(text: String, colorHex: String, anim: TextAnimationStyle, alignmentY: Float = 0.72f) {
    applyEngineEdit { addTextOverlay(text, _currentPlayheadMs.value, 4000L, colorHex, anim, alignmentY) }
    showSnackbar("Added text overlay '$text'")
  }

  fun deleteTextOverlay(id: String) = applyEngineEdit { deleteTextOverlay(id) }

  fun addSubtitle(text: String, startMs: Long, endMs: Long, speaker: String = "Narrator") {
    applyEngineEdit { addSubtitle(text, startMs, endMs, speaker) }
  }

  fun updateSubtitle(id: String, text: String, startMs: Long, endMs: Long) {
    applyEngineEdit { updateSubtitle(id, text, startMs, endMs) }
  }

  fun deleteSubtitle(id: String) = applyEngineEdit { deleteSubtitle(id) }

  fun addSticker(label: String, emoji: String) {
    applyEngineEdit { addSticker(label, emoji, _currentPlayheadMs.value, 4000L) }
    showSnackbar("Added sticker $emoji")
  }

  fun deleteSticker(id: String) = applyEngineEdit { deleteSticker(id) }

  fun addKeyframeAtPlayhead(scale: Float, offsetX: Float, offsetY: Float, opacity: Float) {
    if (!licenseService.hasPermission(_licenseState.value, FeaturePermission.ADVANCED_EDITING)) {
      showSnackbar("Keyframes require Advanced Editing permission.")
      return
    }
    val cid = _selectedClipId.value ?: return
    applyEngineEdit { addKeyframe(cid, _currentPlayheadMs.value, scale, offsetX, offsetY, opacity) }
    showSnackbar("Added keyframe at ${_currentPlayheadMs.value / 1000.0}s")
  }

  fun deleteKeyframe(id: String) = applyEngineEdit { deleteKeyframe(id) }

  // ------------------------------------------------------------------
  // Synchronized Visual + Modular Code Mode & Direct Canvas Manipulation
  // ------------------------------------------------------------------
  fun setEditorMode(mode: String) {
    _editorMode.value = if (mode == "CODE") "CODE" else "VISUAL"
  }

  fun getModularCodeFiles(): List<ModularCodeFile> =
    projectEngine.generateModularCodeFiles(_activeProject.value)

  fun applyModularCodeFileEdit(filePath: String, editedCode: String) {
    var applyResult: Result<MotionLabProject>? = null
    applyEngineEdit {
      val res = applyModularCodeEdit(filePath, editedCode)
      applyResult = res
      res.getOrElse { currentProject }
    }
    if (applyResult?.isSuccess == true) {
      showSnackbar("Synchronized '$filePath' with Visual Preview & Timeline (manual overrides preserved)")
    } else {
      showSnackbar("Code sync error: ${applyResult?.exceptionOrNull()?.localizedMessage ?: "Syntax error"}")
    }
  }

  fun selectCanvasElement(type: CanvasElementType, id: String?) {
    _selectedCanvasElementType.value = type
    _selectedCanvasElementId.value = id
    if (type == CanvasElementType.VIDEO_CLIP && id != null) {
      _selectedClipId.value = id
    }
  }

  fun dragCanvasElement(type: CanvasElementType, id: String, newPosX: Float, newPosY: Float) {
    when (type) {
      CanvasElementType.VIDEO_CLIP, CanvasElementType.FOREGROUND_OVERLAY -> {
        applyEngineEdit { updateClipCanvasPosition(id, newPosX, newPosY) }
      }
      CanvasElementType.TEXT_OVERLAY -> {
        applyEngineEdit { updateTextOverlayProperties(id, posX = newPosX, alignmentY = newPosY) }
      }
      CanvasElementType.STICKER_LAYER -> {
        applyEngineEdit { updateStickerLayerProperties(id, posX = newPosX, posY = newPosY) }
      }
      else -> {}
    }
  }

  fun transformCanvasElement(
    type: CanvasElementType,
    id: String,
    scale: Float? = null,
    rotationDeg: Float? = null,
    opacity: Float? = null
  ) {
    when (type) {
      CanvasElementType.VIDEO_CLIP, CanvasElementType.FOREGROUND_OVERLAY -> {
        val clip = _activeProject.value.videoClips.firstOrNull { it.id == id } ?: return
        applyEngineEdit {
          updateClipCanvasPosition(
            clipId = id,
            posX = clip.posX,
            posY = clip.posY,
            scale = scale,
            rotationDeg = rotationDeg,
            opacity = opacity
          )
        }
      }
      CanvasElementType.TEXT_OVERLAY -> {
        applyEngineEdit {
          updateTextOverlayProperties(
            id = id,
            scale = scale,
            rotationDeg = rotationDeg,
            opacity = opacity
          )
        }
      }
      CanvasElementType.STICKER_LAYER -> {
        applyEngineEdit {
          updateStickerLayerProperties(
            id = id,
            scale = scale,
            rotationDeg = rotationDeg,
            opacity = opacity
          )
        }
      }
      else -> {}
    }
  }

  fun updateSelectedClipColorGrading(
    brightness: Float? = null,
    contrast: Float? = null,
    saturation: Float? = null,
    highlights: Float? = null,
    shadows: Float? = null,
    temperature: Float? = null,
    tint: Float? = null,
    lutPreset: ColorLutPreset? = null,
    vignetteIntensity: Float? = null,
    grainIntensity: Float? = null,
    bloomIntensity: Float? = null,
    opacity: Float? = null,
    backgroundStyleHex: String? = null,
    applyAll: Boolean = false
  ) {
    val curClip = _activeProject.value.videoClips.firstOrNull { it.id == _selectedClipId.value }
      ?: _activeProject.value.videoClips.firstOrNull()
      ?: return
    applyEngineEdit {
      var p = updateClipColorGrading(
        clipId = curClip.id,
        brightness = brightness ?: curClip.brightness,
        contrast = contrast ?: curClip.contrast,
        saturation = saturation ?: curClip.saturation,
        highlights = highlights ?: curClip.highlights,
        shadows = shadows ?: curClip.shadows,
        temperature = temperature ?: curClip.temperature,
        tint = tint ?: curClip.tint,
        lutPreset = lutPreset ?: curClip.lutPreset,
        vignetteIntensity = vignetteIntensity ?: curClip.vignetteIntensity,
        grainIntensity = grainIntensity ?: curClip.grainIntensity,
        bloomIntensity = bloomIntensity ?: curClip.bloomIntensity,
        applyToAllClips = applyAll
      )
      if (opacity != null) {
        p = updateClipCanvasPosition(curClip.id, curClip.posX, curClip.posY, opacity = opacity)
      }
      if (backgroundStyleHex != null) {
        val updatedClips = p.videoClips.map { c ->
          if (applyAll || c.id == curClip.id) c.copy(backgroundStyleHex = backgroundStyleHex, isManualOverride = true) else c
        }
        p = applyExternalMutation(p.copy(videoClips = updatedClips))
      }
      p
    }
  }

  fun updateTextOverlayFull(
    id: String,
    text: String? = null,
    colorHex: String? = null,
    fontSizeSp: Int? = null,
    animation: TextAnimationStyle? = null,
    alignmentX: Float? = null,
    alignmentY: Float? = null,
    scale: Float? = null,
    rotationDeg: Float? = null,
    opacity: Float? = null,
    granularity: TextGranularity? = null,
    easing: EasingCurve? = null,
    layerRole: TextLayerRole? = null
  ) {
    applyEngineEdit {
      updateTextOverlayProperties(
        id = id,
        text = text,
        colorHex = colorHex,
        fontSizeSp = fontSizeSp,
        animation = animation,
        posX = alignmentX,
        alignmentY = alignmentY,
        scale = scale,
        rotationDeg = rotationDeg,
        opacity = opacity,
        granularity = granularity,
        easingCurve = easing,
        layerRole = layerRole
      )
    }
  }

  fun addGraphicLayer(
    label: String,
    emoji: String,
    category: GraphicLayerCategory = GraphicLayerCategory.GRAPHIC,
    colorHex: String = "#42D9A0",
    motionPath: String = "FLOAT_ORBIT"
  ) {
    val item = StickerItem(
      id = "stk_${UUID.randomUUID().toString().take(8)}",
      label = label.take(36),
      emoji = emoji,
      startMs = _currentPlayheadMs.value,
      endMs = (_currentPlayheadMs.value + 4500L).coerceAtMost(_activeProject.value.durationMs.coerceAtLeast(4500L)),
      posX = 0.5f,
      posY = 0.25f,
      scale = 1.0f,
      layerCategory = category,
      colorHex = colorHex,
      motionPath = motionPath,
      easingCurve = EasingCurve.EASE_IN_OUT
    )
    applyEngineEdit {
      applyExternalMutation(currentProject.copy(stickers = currentProject.stickers + item))
    }
    selectCanvasElement(CanvasElementType.STICKER_LAYER, item.id)
    showSnackbar("Added ${category.displayName}: '$label'")
  }

  fun updateStickerLayerFull(
    id: String,
    label: String? = null,
    emoji: String? = null,
    posX: Float? = null,
    posY: Float? = null,
    scale: Float? = null,
    rotationDeg: Float? = null,
    opacity: Float? = null,
    layerCategory: GraphicLayerCategory? = null,
    colorHex: String? = null,
    easing: EasingCurve? = null,
    motionPath: String? = null
  ) {
    applyEngineEdit {
      updateStickerLayerProperties(
        id = id,
        label = label,
        emoji = emoji,
        posX = posX,
        posY = posY,
        scale = scale,
        rotationDeg = rotationDeg,
        opacity = opacity,
        layerCategory = layerCategory,
        colorHex = colorHex,
        easingCurve = easing,
        motionPath = motionPath
      )
    }
  }

  fun updateAudioTrackFull(
    trackId: String,
    volume: Float? = null,
    startOffsetMs: Long? = null,
    fadeInMs: Long? = null,
    fadeOutMs: Long? = null,
    duckingEnabled: Boolean? = null,
    noiseReductionEnabled: Boolean? = null,
    eqPreset: AudioEqPreset? = null
  ) {
    applyEngineEdit {
      updateAudioTrackProperties(
        trackId = trackId,
        volume = volume,
        startOffsetMs = startOffsetMs,
        fadeInMs = fadeInMs,
        fadeOutMs = fadeOutMs,
        duckingEnabled = duckingEnabled,
        noiseReduction = noiseReductionEnabled,
        eqPreset = eqPreset
      )
    }
  }

  fun synthesizeAndAttachProceduralAudio(subCategory: AudioSubCategory, customLabel: String = "") {
    viewModelScope.launch {
      val projDur = _activeProject.value.durationMs.coerceAtLeast(5000L)
      val file = when (subCategory) {
        AudioSubCategory.BGM -> assetGenerator.synthesizeBackgroundMusicWav("Cinematic", projDur)
        AudioSubCategory.SFX_AMBIENT -> assetGenerator.synthesizeAmbientBedWav("Studio Warmth", durationMs = projDur)
        AudioSubCategory.SFX_IMPACT -> assetGenerator.synthesizeCinematicImpactWav(durationMs = 1400L)
        AudioSubCategory.SFX_WHOOSH -> assetGenerator.synthesizeWhooshWav(durationMs = 850L)
        AudioSubCategory.SFX_CINEMATIC -> assetGenerator.synthesizeWhooshWav(durationMs = 1200L)
        else -> assetGenerator.synthesizeWhooshWav(durationMs = 850L)
      }
      val isLongBed = subCategory == AudioSubCategory.BGM || subCategory == AudioSubCategory.SFX_AMBIENT
      val durMs = if (isLongBed) projDur else 1200L
      val offsetMs = if (isLongBed) 0L else _currentPlayheadMs.value
      val track = AudioTrackItem(
        id = "aud_proc_${UUID.randomUUID().toString().take(8)}",
        name = customLabel.ifBlank { "Procedural ${subCategory.displayName}" }.take(36),
        category = if (subCategory == AudioSubCategory.BGM) "BGM" else "SFX",
        durationMs = durMs,
        startOffsetMs = offsetMs,
        volume = when (subCategory) {
          AudioSubCategory.BGM -> 0.34f
          AudioSubCategory.SFX_AMBIENT -> 0.22f
          else -> 0.65f
        },
        audioUri = file.absolutePath,
        waveformPoints = MediaImportHelper.extractWaveformPoints(file),
        subCategory = subCategory,
        fadeInMs = if (isLongBed) 800L else 60L,
        fadeOutMs = if (isLongBed) 1100L else 160L,
        duckingEnabled = isLongBed,
        eqPreset = if (subCategory == AudioSubCategory.SFX_IMPACT) AudioEqPreset.CINEMA_BASS else AudioEqPreset.FLAT
      )
      applyEngineEdit { addAudioTrack(track) }
      showSnackbar("Synthesized & attached ${track.name} (${durMs / 1000.0}s WAV)")
    }
  }

  // ------------------------------------------------------------------
  // 21-Category Professional Asset Library & AI Asset Generation
  // ------------------------------------------------------------------
  fun getProfessionalAssetCatalog(): List<ProfessionalAssetItem> =
    assetGenerator.getFullCatalog(_assets.value)

  fun toggleAssetFavorite(assetId: String) {
    val favSet = assetGenerator.toggleFavorite(assetId)
    _catalogRefreshTick.value += 1
    showSnackbar(if (assetId in favSet) "Added to favorite assets" else "Removed from favorites")
  }

  fun generateAiAssetInLibrary(prompt: String, category: LibraryCategory) {
    if (prompt.isBlank()) {
      showSnackbar("Enter a prompt to generate a ${category.displayName} asset.")
      return
    }
    viewModelScope.launch {
      val created = assetGenerator.generateCustomAssetOnDemand(prompt.trim(), category)
      _catalogRefreshTick.value += 1
      showSnackbar("AI Asset Generated: '${created.title}' (${created.format})")
    }
  }

  fun addProfessionalAssetToProject(rawItem: ProfessionalAssetItem) {
    val item = assetGenerator.materializeAssetFileIfNeeded(rawItem)
    when (item.category) {
      LibraryCategory.ALL,
      LibraryCategory.BACKGROUNDS,
      LibraryCategory.STOCK_VIDEO,
      LibraryCategory.IMAGES_ILLUSTRATIONS,
      LibraryCategory.AI_GENERATED_VISUALS,
      LibraryCategory.TEXTURES_PATTERNS -> {
        val file = if (item.localUri.isNotBlank() && File(item.localUri).exists()) {
          File(item.localUri)
        } else {
          assetGenerator.generateSceneBackgroundPng(
            sceneNumber = _activeProject.value.videoClips.size + 1,
            title = item.title,
            visualDescription = item.subtitle,
            mood = item.category.displayName
          )
        }
        val clip = VideoClip(
          id = "clip_${UUID.randomUUID().toString().take(8)}",
          name = item.title.take(28),
          mediaUri = file.absolutePath,
          mediaType = if (item.format.equals("MP4", ignoreCase = true)) MediaType.VIDEO else MediaType.IMAGE,
          durationMs = item.durationMs.coerceAtLeast(4000L),
          transition = TransitionType.CROSSFADE,
          animation = ClipAnimationStyle.KEN_BURNS_IN,
          backgroundStyleHex = item.accentHex
        )
        applyEngineEdit { addClip(clip) }
        _selectedClipId.value = clip.id
        showSnackbar("Added '${item.title}' to video timeline")
      }
      LibraryCategory.CHARACTERS_OBJECTS,
      LibraryCategory.GRAPHICS_2D,
      LibraryCategory.ASSETS_3D,
      LibraryCategory.MOTION_GRAPHICS,
      LibraryCategory.LOGOS_BRAND -> {
        val cat = item.presetGraphicCategory ?: when (item.category) {
          LibraryCategory.CHARACTERS_OBJECTS -> GraphicLayerCategory.CHARACTER
          LibraryCategory.ASSETS_3D -> GraphicLayerCategory.ASSET_3D_BADGE
          LibraryCategory.MOTION_GRAPHICS -> GraphicLayerCategory.MOTION_GRAPHIC
          LibraryCategory.LOGOS_BRAND -> GraphicLayerCategory.LOGO
          else -> GraphicLayerCategory.GRAPHIC
        }
        addGraphicLayer(
          label = item.title,
          emoji = item.previewEmoji,
          category = cat,
          colorHex = item.accentHex,
          motionPath = "FLOAT_ORBIT"
        )
      }
      LibraryCategory.ANIMATED_TITLES,
      LibraryCategory.LOWER_THIRDS -> {
        val isLowerThird = item.category == LibraryCategory.LOWER_THIRDS
        val ov = TextOverlayItem(
          id = "txt_${UUID.randomUUID().toString().take(8)}",
          text = item.title,
          startMs = _currentPlayheadMs.value,
          endMs = (_currentPlayheadMs.value + item.durationMs.coerceAtLeast(3500L))
            .coerceAtMost(_activeProject.value.durationMs.coerceAtLeast(4000L)),
          colorHex = item.accentHex,
          fontSizeSp = if (isLowerThird) 18 else 26,
          isBold = true,
          animation = item.presetTextAnimation ?: if (isLowerThird) TextAnimationStyle.SLIDE_UP else TextAnimationStyle.POP_BOUNCE,
          posX = if (isLowerThird) 0.35f else 0.5f,
          alignmentY = if (isLowerThird) 0.78f else 0.25f,
          granularity = if (isLowerThird) TextGranularity.FULL_TEXT else TextGranularity.WORD_BY_WORD,
          easingCurve = EasingCurve.SPRING_BOUNCE,
          layerRole = item.presetTextRole ?: if (isLowerThird) TextLayerRole.LOWER_THIRD else TextLayerRole.TITLE
        )
        applyEngineEdit {
          applyExternalMutation(currentProject.copy(textOverlays = currentProject.textOverlays + ov))
        }
        selectCanvasElement(CanvasElementType.TEXT_OVERLAY, ov.id)
        showSnackbar("Added ${item.category.displayName} '${item.title}'")
      }
      LibraryCategory.TRANSITIONS -> {
        val tr = item.presetTransition ?: TransitionType.entries.firstOrNull {
          item.title.contains(it.displayName.substringBefore(" "), ignoreCase = true)
        } ?: TransitionType.CROSSFADE
        updateTransition(tr, applyAll = true)
        showSnackbar("Applied transition '${tr.displayName}' across timeline")
      }
      LibraryCategory.VIDEO_EFFECTS -> {
        val ef = item.presetEffect ?: VideoEffect.entries.firstOrNull {
          item.title.contains(it.displayName.substringBefore(" "), ignoreCase = true)
        } ?: VideoEffect.BLOOM_GLOW
        setVideoEffect(ef)
        showSnackbar("Applied visual effect '${ef.displayName}'")
      }
      LibraryCategory.COLOR_PRESETS_LUTS -> {
        val lut = item.presetLut ?: ColorLutPreset.entries.firstOrNull {
          item.title.contains(it.displayName.substringBefore(" "), ignoreCase = true)
        } ?: ColorLutPreset.TEAL_ORANGE_CINEMA
        updateSelectedClipColorGrading(lutPreset = lut, applyAll = true)
        showSnackbar("Applied Color LUT '${lut.displayName}' to all scenes")
      }
      LibraryCategory.BACKGROUND_MUSIC,
      LibraryCategory.SOUND_EFFECTS,
      LibraryCategory.AMBIENT_SOUNDS,
      LibraryCategory.WHOOSHES_IMPACTS,
      LibraryCategory.VOICEOVERS -> {
        val file = if (item.localUri.isNotBlank() && File(item.localUri).exists()) {
          File(item.localUri)
        } else {
          when (item.category) {
            LibraryCategory.BACKGROUND_MUSIC ->
              assetGenerator.synthesizeBackgroundMusicWav(item.title, item.durationMs.coerceAtLeast(12000L))
            LibraryCategory.AMBIENT_SOUNDS ->
              assetGenerator.synthesizeAmbientBedWav(item.title, durationMs = item.durationMs.coerceAtLeast(12000L))
            else ->
              assetGenerator.synthesizeCinematicImpactWav(durationMs = item.durationMs.coerceAtLeast(1000L))
          }
        }
        val isBed = item.category == LibraryCategory.BACKGROUND_MUSIC || item.category == LibraryCategory.AMBIENT_SOUNDS
        val subCat = item.presetAudioSubCategory ?: when (item.category) {
          LibraryCategory.BACKGROUND_MUSIC -> AudioSubCategory.BGM
          LibraryCategory.AMBIENT_SOUNDS -> AudioSubCategory.SFX_AMBIENT
          LibraryCategory.VOICEOVERS -> AudioSubCategory.VOICEOVER
          LibraryCategory.WHOOSHES_IMPACTS -> AudioSubCategory.SFX_IMPACT
          else -> AudioSubCategory.SFX_WHOOSH
        }
        val track = AudioTrackItem(
          id = "aud_lib_${UUID.randomUUID().toString().take(8)}",
          name = item.title.take(36),
          category = if (item.category == LibraryCategory.BACKGROUND_MUSIC) "BGM" else "SFX",
          durationMs = if (isBed) _activeProject.value.durationMs.coerceAtLeast(item.durationMs) else item.durationMs.coerceAtLeast(1000L),
          startOffsetMs = if (isBed) 0L else _currentPlayheadMs.value,
          volume = if (isBed) 0.34f else 0.7f,
          audioUri = file.absolutePath,
          waveformPoints = MediaImportHelper.extractWaveformPoints(file),
          subCategory = subCat,
          fadeInMs = if (isBed) 800L else 50L,
          fadeOutMs = if (isBed) 1100L else 150L,
          duckingEnabled = isBed
        )
        applyEngineEdit { addAudioTrack(track) }
        showSnackbar("Attached audio '${item.title}' to project")
      }
      LibraryCategory.CUSTOM_UPLOADED -> {
        val match = _assets.value.firstOrNull { it.localUri == item.localUri && it.localUri.isNotBlank() }
        if (match != null) {
          attachAssetToTimeline(match)
        } else {
          showSnackbar("Import a file from device to attach custom media.")
        }
      }
    }
  }

  fun replaceSelectedWithProfessionalAsset(rawItem: ProfessionalAssetItem) {
    val item = assetGenerator.materializeAssetFileIfNeeded(rawItem)
    val cid = _selectedClipId.value ?: _activeProject.value.videoClips.firstOrNull()?.id
    if (cid == null) {
      addProfessionalAssetToProject(item)
      return
    }
    val file = if (item.localUri.isNotBlank() && File(item.localUri).exists()) {
      File(item.localUri)
    } else {
      assetGenerator.generateSceneBackgroundPng(
        sceneNumber = 1,
        title = item.title,
        visualDescription = item.subtitle,
        mood = item.category.displayName
      )
    }
    applyEngineEdit {
      replaceClipMedia(
        clipId = cid,
        newName = item.title,
        mediaUri = file.absolutePath,
        mediaType = if (item.format.equals("MP4", ignoreCase = true)) MediaType.VIDEO else MediaType.IMAGE,
        durationMs = item.durationMs.coerceAtLeast(4000L)
      )
    }
    showSnackbar("Replaced selected scene media with '${item.title}'")
  }

  // ------------------------------------------------------------------
  // Real Media, Audio, SRT & Editable Project Package Import / Export
  // ------------------------------------------------------------------
  fun importVisualMedia(uri: Uri, asCover: Boolean = false, asOverlay: Boolean = false) {
    viewModelScope.launch {
      val res = MediaImportHelper.persistMediaFromUri(appContext, uri, subDir = "media")
      if (res.isFailure) {
        showSnackbar("Import failed: ${res.exceptionOrNull()?.localizedMessage}")
        return@launch
      }
      val imported = res.getOrThrow()
      val assetType = if (imported.isVideo) AssetType.VIDEO else AssetType.IMAGE
      repository.saveAsset(
        title = imported.displayName,
        assetType = assetType,
        folder = if (imported.isVideo) "Videos" else "Photos",
        format = imported.format,
        durationMs = imported.durationMs,
        sizeBytes = imported.sizeBytes,
        localUri = imported.file.absolutePath,
        mimeType = imported.mimeType
      )

      when {
        asCover -> {
          applyEngineEdit { updateCover(coverUri = imported.file.absolutePath) }
          showSnackbar("Updated project cover from device gallery")
        }
        asOverlay -> {
          applyEngineEdit { setOverlayLayer(imported.file.absolutePath, 0.7f) }
          showSnackbar("Added PIP overlay layer '${imported.displayName}'")
        }
        else -> {
          val clip = VideoClip(
            id = "clip_${UUID.randomUUID().toString().take(8)}",
            name = imported.displayName.substringBeforeLast('.').take(28),
            thumbnailRes = 0,
            mediaUri = imported.file.absolutePath,
            mediaType = if (imported.isVideo) MediaType.VIDEO else MediaType.IMAGE,
            durationMs = imported.durationMs,
            transition = TransitionType.CROSSFADE
          )
          applyEngineEdit { addClip(clip) }
          _selectedClipId.value = clip.id
          showSnackbar("Imported ${imported.format} (${imported.durationMs / 1000}s) into timeline")
        }
      }
    }
  }

  fun importAudioFromUri(uri: Uri, category: String = "BGM", attachToTimeline: Boolean = true) {
    viewModelScope.launch {
      val res = MediaImportHelper.persistMediaFromUri(appContext, uri, subDir = "audio")
      if (res.isFailure) {
        showSnackbar("Audio import failed: ${res.exceptionOrNull()?.localizedMessage}")
        return@launch
      }
      val imported = res.getOrThrow()
      repository.saveAsset(
        title = imported.displayName,
        assetType = if (category == "VOICEOVER") AssetType.VOICEOVER else AssetType.AUDIO,
        folder = "Audio",
        format = imported.format,
        durationMs = imported.durationMs,
        sizeBytes = imported.sizeBytes,
        localUri = imported.file.absolutePath,
        mimeType = imported.mimeType
      )
      if (attachToTimeline) {
        val track = AudioTrackItem(
          id = "aud_${UUID.randomUUID().toString().take(8)}",
          name = imported.displayName.substringBeforeLast('.').take(32),
          category = category,
          durationMs = imported.durationMs,
          startOffsetMs = 0L,
          volume = if (category == "BGM") 0.4f else 1.0f,
          audioUri = imported.file.absolutePath,
          waveformPoints = imported.waveformPoints
        )
        applyEngineEdit { addAudioTrack(track) }
      }
      showSnackbar("Imported ${imported.displayName} (${imported.durationMs / 1000}s)")
    }
  }

  fun attachAssetToTimeline(asset: MediaAssetRecord) {
    val file = File(asset.localUri)
    if (!file.exists()) {
      showSnackbar("Local file not found on this device. Re-import media to attach.")
      return
    }
    when (asset.resolvedType()) {
      AssetType.VIDEO, AssetType.IMAGE -> {
        val clip = VideoClip(
          id = "clip_${UUID.randomUUID().toString().take(8)}",
          name = asset.title.substringBeforeLast('.').take(28),
          mediaUri = asset.localUri,
          mediaType = if (asset.resolvedType() == AssetType.VIDEO) MediaType.VIDEO else MediaType.IMAGE,
          durationMs = asset.durationMs.coerceAtLeast(3000L),
          transition = TransitionType.CROSSFADE
        )
        applyEngineEdit { addClip(clip) }
        showSnackbar("Added '${asset.title}' to timeline")
      }
      AssetType.AUDIO, AssetType.VOICEOVER -> {
        val track = AudioTrackItem(
          id = "aud_${UUID.randomUUID().toString().take(8)}",
          name = asset.title.take(32),
          category = if (asset.resolvedType() == AssetType.VOICEOVER) "VOICEOVER" else "BGM",
          durationMs = asset.durationMs.coerceAtLeast(2000L),
          audioUri = asset.localUri,
          waveformPoints = MediaImportHelper.extractWaveformPoints(file)
        )
        applyEngineEdit { addAudioTrack(track) }
        showSnackbar("Attached audio '${asset.title}' to timeline")
      }
      else -> showSnackbar("Asset type '${asset.assetType}' cannot be added directly to timeline.")
    }
  }

  fun deleteAsset(asset: MediaAssetRecord) {
    viewModelScope.launch {
      if (asset.localUri.isNotBlank()) {
        try { File(asset.localUri).delete() } catch (_: Exception) {}
      }
      repository.deleteAsset(asset.id)
      showSnackbar("Deleted '${asset.title}'")
    }
  }

  fun importSrtFromUri(uri: Uri) {
    viewModelScope.launch {
      val readRes = MediaImportHelper.readTextFromUri(appContext, uri)
      if (readRes.isFailure) {
        showSnackbar("Failed to read .SRT file: ${readRes.exceptionOrNull()?.localizedMessage}")
        return@launch
      }
      val parsed = SrtSubtitleTrack.parseSrt(readRes.getOrThrow())
      if (parsed.isEmpty()) {
        showSnackbar("No valid SRT subtitle blocks found in selected file.")
        return@launch
      }
      applyEngineEdit { replaceSubtitles(parsed) }
      showSnackbar("Imported ${parsed.size} subtitle lines into project!")
    }
  }

  fun exportSrtToUri(uri: Uri) {
    val subs = _activeProject.value.subtitles
    if (subs.isEmpty()) {
      showSnackbar("No subtitles to export.")
      return
    }
    viewModelScope.launch {
      val srt = SrtSubtitleTrack("srt", _activeProject.value.title, "Auto", subs).toSrtString()
      val res = MediaImportHelper.writeTextToUri(appContext, uri, srt)
      if (res.isSuccess) showSnackbar("Exported .SRT file (${res.getOrThrow()} bytes)")
      else showSnackbar("SRT export failed: ${res.exceptionOrNull()?.localizedMessage}")
    }
  }

  fun exportProjectPackageToUri(uri: Uri) {
    viewModelScope.launch {
      val json = MediaImportHelper.exportProjectToPackageJson(_activeProject.value)
      val res = MediaImportHelper.writeTextToUri(appContext, uri, json)
      if (res.isSuccess) {
        repository.logAuditEvent("PACKAGE_EXPORT", "Exported .motionlab.json for '${_activeProject.value.title}'")
        showSnackbar("Exported editable .motionlab.json package (${res.getOrThrow()} bytes)")
      } else {
        showSnackbar("Package export failed: ${res.exceptionOrNull()?.localizedMessage}")
      }
    }
  }

  fun importProjectPackageFromUri(uri: Uri) {
    viewModelScope.launch {
      val readRes = MediaImportHelper.readTextFromUri(appContext, uri)
      if (readRes.isFailure) {
        showSnackbar("Could not read project package.")
        return@launch
      }
      val parseRes = MediaImportHelper.importProjectFromPackageJson(readRes.getOrThrow())
      if (parseRes.isFailure) {
        showSnackbar("Invalid package: ${parseRes.exceptionOrNull()?.localizedMessage}")
        return@launch
      }
      val imported = parseRes.getOrThrow()
      loadProjectIntoEditor(imported, navigate = true)
      saveActiveProjectToCloud(forceCreate = true)
      showSnackbar("Imported editable project '${imported.title}'")
    }
  }

  // ------------------------------------------------------------------
  // Real Audio & SRT Studio (TTS Preview, WAV Synthesis, Gemini STT)
  // ------------------------------------------------------------------
  fun previewVoicePreset(text: String, preset: VoicePreset, speed: Float, pitch: Float) {
    viewModelScope.launch {
      val res = audioSrtService.previewVoice(text, preset, speed, pitch)
      showSnackbar(res.getOrElse { "Voice preview failed: ${it.localizedMessage}" })
    }
  }

  fun synthesizeVoiceoverAndAttach(text: String, preset: VoicePreset, speed: Float, pitch: Float) {
    if (!licenseService.hasPermission(_licenseState.value, FeaturePermission.VOICE_CLONING)) {
      showSnackbar("Voiceover synthesis permission is disabled for your account.")
      return
    }
    viewModelScope.launch {
      _isAudioStudioBusy.value = true
      val res = audioSrtService.synthesizeVoiceoverTrack(text, preset, speed, pitch)
      _isAudioStudioBusy.value = false
      if (res.isSuccess) {
        val (track, msg) = res.getOrThrow()
        applyEngineEdit { addAudioTrack(track) }
        val file = File(track.audioUri)
        repository.saveAsset(
          title = "${track.name}.wav",
          assetType = AssetType.VOICEOVER,
          folder = "Voiceovers",
          format = "WAV",
          durationMs = track.durationMs,
          sizeBytes = if (file.exists()) file.length() else 0L,
          localUri = track.audioUri,
          mimeType = "audio/wav"
        )
        audioPlayer.playSingleFile(track.audioUri, 1.0f)
        showSnackbar(msg)
      } else {
        showSnackbar("TTS synthesis failed: ${res.exceptionOrNull()?.localizedMessage}")
      }
    }
  }

  fun transcribeAudioFileToSrt(filePath: String, mimeType: String, languageHint: String) {
    if (!licenseService.hasPermission(_licenseState.value, FeaturePermission.SRT_STUDIO)) {
      showSnackbar("Audio & SRT Studio permission is disabled for your account.")
      return
    }
    viewModelScope.launch {
      _isAudioStudioBusy.value = true
      val res = audioSrtService.transcribeAudioFileToSrt(filePath, mimeType, languageHint)
      _isAudioStudioBusy.value = false
      if (res.isSuccess) {
        val (detectedLang, subs) = res.getOrThrow()
        if (subs.isEmpty()) {
          showSnackbar("Gemini found no spoken words in the selected audio file.")
        } else {
          applyEngineEdit { replaceSubtitles(subs) }
          showSnackbar("Transcribed ${subs.size} spoken SRT segments ($detectedLang)")
        }
      } else {
        showSnackbar("Transcription failed: ${res.exceptionOrNull()?.localizedMessage}")
      }
    }
  }

  // ------------------------------------------------------------------
  // Real Gemini Editor AI Assistant
  // ------------------------------------------------------------------
  fun sendAiAssistantInstruction(prompt: String) {
    if (prompt.isBlank() || _isAiAssistantBusy.value) return
    viewModelScope.launch {
      _isAiAssistantBusy.value = true
      try {
        val plan = if (unifiedAi != null) {
          unifiedAi.interpretEditorCommand(
            project = _activeProject.value,
            selectedClipId = _selectedClipId.value,
            userPrompt = prompt
          )
        } else {
          geminiAi.interpretEditorCommand(
            project = _activeProject.value,
            selectedClipId = _selectedClipId.value,
            userPrompt = prompt
          )
        }
        val applied = mutableListOf<String>()
        plan.applyFilter?.let { f ->
          applyEngineEdit { applyFilter(null, f) }
          applied.add("Filter -> ${f.displayName}")
        }
        plan.applyEffect?.let { ef ->
          applyEngineEdit { setVideoEffect(ef) }
          applied.add("Effect -> ${ef.displayName}")
        }
        plan.applyTransition?.let { tr ->
          applyEngineEdit { updateClipTransition(null, tr) }
          applied.add("Transitions -> ${tr.displayName}")
        }
        plan.addTextHeadline?.let { headline ->
          applyEngineEdit { addTextOverlay(headline, _currentPlayheadMs.value, 4500L, "#42D9A0", TextAnimationStyle.POP_BOUNCE) }
          applied.add("Added headline '$headline'")
        }
        if (plan.addSubtitles.isNotEmpty()) {
          applyEngineEdit { replaceSubtitles(plan.addSubtitles) }
          applied.add("Updated ${plan.addSubtitles.size} subtitles")
        }
        plan.setSpeed?.let { sp ->
          _selectedClipId.value?.let { cid ->
            applyEngineEdit { updateClipSpeed(cid, sp) }
            applied.add("Clip speed -> ${sp}x")
          }
        }
        plan.setAspectRatio?.let { ar ->
          applyEngineEdit { updateAspectRatio(ar) }
          applied.add("Aspect -> ${ar.label}")
        }
        plan.duckBgmVolume?.let { vol ->
          applyEngineEdit {
            val updatedTracks = currentProject.audioTracks.map {
              if (it.category == "BGM") it.copy(volume = vol) else it
            }
            applyExternalMutation(currentProject.copy(audioTracks = updatedTracks))
          }
          applied.add("BGM ducked to ${(vol * 100).toInt()}%")
        }
        if (plan.trimEachClipByMs > 0L) {
          applyEngineEdit {
            val trimmed = currentProject.videoClips.map { c ->
              val maxTrim = (c.durationMs - c.trimStartMs - 1000L).coerceAtLeast(0L)
              c.copy(trimEndMs = (c.trimEndMs + plan.trimEachClipByMs).coerceAtMost(maxTrim))
            }
            applyExternalMutation(currentProject.copy(videoClips = trimmed))
          }
          applied.add("Tightened clip pacing by ${plan.trimEachClipByMs}ms")
        }

        val desc = if (applied.isEmpty()) plan.replySummary else applied.joinToString(" • ")
        val cmdRes = AiAssistantCommandResult(
          actionSummary = plan.replySummary,
          appliedChangesDescription = desc,
          isSuccess = true,
          canUndo = true
        )
        _aiAssistantHistory.value = listOf(prompt to cmdRes) + _aiAssistantHistory.value
        showSnackbar(desc)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        val msg = e.localizedMessage ?: "Gemini AI request failed."
        val errRes = AiAssistantCommandResult(
          actionSummary = "AI Request Failed",
          appliedChangesDescription = msg,
          isSuccess = false,
          canUndo = false
        )
        _aiAssistantHistory.value = listOf(prompt to errRes) + _aiAssistantHistory.value
        showSnackbar(msg)
      } finally {
        _isAiAssistantBusy.value = false
      }
    }
  }

  // ------------------------------------------------------------------
  // Real Autonomous Production Pipeline & 10-Capability Agent Permissions
  // ------------------------------------------------------------------
  fun toggleProductionAgentPermission(permission: ProductionAgentPermission) {
    val cur = _agentPermissions.value.toMutableSet()
    if (permission in cur) cur.remove(permission) else cur.add(permission)
    _agentPermissions.value = cur
  }

  fun startAutonomousProduction(brief: CreativeBrief) {
    if (!licenseService.hasPermission(_licenseState.value, FeaturePermission.AI_VIDEO_CREATION)) {
      showSnackbar("Autonomous AI Video Creation permission is disabled for your account.")
      return
    }
    val existingToPreserve = _activeProject.value.takeIf { it.hasContent }
    val activePerms = _agentPermissions.value

    productionCoroutineJob?.cancel()
    _isProductionPaused.value = false
    productionCoroutineJob = viewModelScope.launch {
      productionAgent.runAutonomousProduction(
        brief = brief,
        enabledPermissions = activePerms,
        existingProjectForManualPreservation = existingToPreserve
      ) { _isProductionPaused.value }
        .collect { job ->
          _productionJob.value = job
          if (job.status == ProductionStatus.COMPLETED && job.generatedProject != null) {
            loadProjectIntoEditor(job.generatedProject, navigate = false)
            saveActiveProjectToCloud(forceCreate = true)
            repository.logAuditEvent("AI_PRODUCTION", "Generated '${job.generatedProject.title}' via Autonomous Production Agent")
          }
        }
    }
  }

  fun togglePauseProduction() {
    _isProductionPaused.value = !_isProductionPaused.value
  }

  fun cancelAutonomousProduction() {
    productionCoroutineJob?.cancel()
    _isProductionPaused.value = false
    _productionJob.value = _productionJob.value?.copy(
      status = ProductionStatus.IDLE,
      currentMessage = "Production cancelled by user"
    )
  }

  // ------------------------------------------------------------------
  // Real AI Code Bridge & Developer Companion
  // ------------------------------------------------------------------
  fun updateCodeBridgeInput(code: String, framework: CodeFramework = _codeBridgeState.value.framework) {
    _codeBridgeState.value = _codeBridgeState.value.copy(rawCode = code, framework = framework)
  }

  fun loadCodeBridgeSample(framework: CodeFramework) {
    val cur = _codeBridgeState.value
    val shouldLoadSample = cur.rawCode.isBlank() ||
      CodeFramework.entries.any { cur.rawCode.trim() == codeBridge.getSampleForFramework(it).trim() }
    val nextCode = if (shouldLoadSample) codeBridge.getSampleForFramework(framework) else cur.rawCode
    _codeBridgeState.value = cur.copy(
      framework = framework,
      rawCode = nextCode,
      validation = codeBridge.validateCodeStatic(nextCode, framework)
    )
  }

  /**
   * One-click Claude-style Code/JSON -> Editable Timeline -> On-Device MP4 Export dialog launch.
   */
  fun compileCodeAndOpenMp4Export() {
    if (!licenseService.hasPermission(_licenseState.value, FeaturePermission.AI_CODE_BRIDGE)) {
      showSnackbar("AI Code Bridge permission is disabled for your account.")
      return
    }
    val cur = _codeBridgeState.value
    val codeToCompile = cur.rawCode.ifBlank { codeBridge.getSampleForFramework(cur.framework) }
    viewModelScope.launch {
      _codeBridgeState.value = cur.copy(rawCode = codeToCompile, isCompiling = true, isCompiled = false, repairProposal = null)
      val res = codeBridge.compileCodeToEditableProject(codeToCompile, cur.framework)
      if (res.isSuccess) {
        val (validation, proj) = res.getOrThrow()
        _codeBridgeState.value = _codeBridgeState.value.copy(
          isCompiling = false,
          isCompiled = true,
          validation = validation,
          compiledProject = proj
        )
        loadProjectIntoEditor(proj, navigate = true)
        saveActiveProjectToCloud(forceCreate = true)
        openExportDialog()
        showSnackbar("Compiled '${proj.title}' from ${cur.framework.displayName} — ready to render MP4!")
      } else {
        val validation = codeBridge.validateCodeStatic(codeToCompile, cur.framework)
        val err = res.exceptionOrNull()?.localizedMessage ?: "Compilation failed."
        _codeBridgeState.value = _codeBridgeState.value.copy(
          isCompiling = false,
          isCompiled = false,
          validation = validation.copy(isValid = false, error = err)
        )
        showSnackbar(err)
      }
    }
  }

  /**
   * Uses the active global AI provider (FreeModel, OpenAI, Groq, Anthropic, OpenRouter, Gemini, etc.)
   * to write complete sandbox-safe Remotion / MoviePy / MotionLab DSL video code from a prompt,
   * and optionally compiles it straight into an editable video timeline.
   */
  fun generateVideoCodeWithAi(prompt: String, autoCompile: Boolean = true) {
    if (!licenseService.hasPermission(_licenseState.value, FeaturePermission.AI_CODE_BRIDGE)) {
      showSnackbar("AI Code Bridge permission is disabled for your account.")
      return
    }
    val clean = prompt.trim()
    if (clean.length < 3) {
      showSnackbar("Describe the video you want to build with code.")
      return
    }
    val cur = _codeBridgeState.value
    viewModelScope.launch {
      _codeBridgeState.value = cur.copy(isCompiling = true, isCompiled = false, repairProposal = null)
      val genRes = codeBridge.generateCodeFromPrompt(clean, cur.framework)
      if (genRes.isFailure) {
        val err = genRes.exceptionOrNull()?.localizedMessage ?: "Code generation failed."
        _codeBridgeState.value = _codeBridgeState.value.copy(
          isCompiling = false,
          validation = CodeValidationResult(
            isValid = false,
            securityCheckPassed = true,
            detectedFramework = cur.framework,
            detectedDurationSec = 0,
            detectedFps = 30,
            detectedTracks = emptyList(),
            error = err
          )
        )
        showSnackbar(err)
        return@launch
      }
      val generatedCode = genRes.getOrThrow()
      _codeBridgeState.value = _codeBridgeState.value.copy(rawCode = generatedCode)
      if (!autoCompile) {
        _codeBridgeState.value = _codeBridgeState.value.copy(isCompiling = false)
        showSnackbar("Generated ${cur.framework.displayName} code via ${activeAiProviderLabel()}")
        return@launch
      }
      val compileRes = codeBridge.compileCodeToEditableProject(generatedCode, cur.framework)
      if (compileRes.isSuccess) {
        val (validation, proj) = compileRes.getOrThrow()
        _codeBridgeState.value = _codeBridgeState.value.copy(
          isCompiling = false,
          isCompiled = true,
          validation = validation,
          compiledProject = proj
        )
        loadProjectIntoEditor(proj, navigate = false)
        saveActiveProjectToCloud(forceCreate = true)
        showSnackbar("Generated & compiled '${proj.title}' via ${activeAiProviderLabel()}!")
      } else {
        val validation = codeBridge.validateCodeStatic(generatedCode, cur.framework)
        val err = compileRes.exceptionOrNull()?.localizedMessage ?: "Compilation failed."
        _codeBridgeState.value = _codeBridgeState.value.copy(
          isCompiling = false,
          isCompiled = false,
          validation = validation.copy(isValid = false, error = err)
        )
        showSnackbar("Code generated, but compile needed review: $err")
      }
    }
  }

  fun sendCodeToBridgeAndCompile(code: String) {
    updateCodeBridgeInput(code)
    navigateTo(ScreenDestination.AI_CODE_BRIDGE)
    compileCodeBridgeComposition()
  }

  fun compileCodeBridgeComposition() {
    if (!licenseService.hasPermission(_licenseState.value, FeaturePermission.AI_CODE_BRIDGE)) {
      showSnackbar("AI Code Bridge permission is disabled for your account.")
      return
    }
    val cur = _codeBridgeState.value
    viewModelScope.launch {
      _codeBridgeState.value = cur.copy(isCompiling = true, isCompiled = false, repairProposal = null)
      val res = codeBridge.compileCodeToEditableProject(cur.rawCode, cur.framework)
      if (res.isSuccess) {
        val (validation, proj) = res.getOrThrow()
        _codeBridgeState.value = _codeBridgeState.value.copy(
          isCompiling = false,
          isCompiled = true,
          validation = validation,
          compiledProject = proj
        )
        loadProjectIntoEditor(proj, navigate = false)
        saveActiveProjectToCloud(forceCreate = true)
        repository.logAuditEvent("CODE_BRIDGE_COMPILE", "Compiled ${cur.framework.displayName} into '${proj.title}'")
        showSnackbar("Compiled into editable project '${proj.title}'")
      } else {
        val validation = codeBridge.validateCodeStatic(cur.rawCode, cur.framework)
        val err = res.exceptionOrNull()?.localizedMessage ?: "Compilation failed."
        _codeBridgeState.value = _codeBridgeState.value.copy(
          isCompiling = false,
          isCompiled = false,
          validation = validation.copy(isValid = false, error = err)
        )
        showSnackbar(err)
      }
    }
  }

  fun requestDeveloperCompanionRepair(errorLog: String) {
    val cur = _codeBridgeState.value
    viewModelScope.launch {
      _codeBridgeState.value = cur.copy(isCompiling = true)
      val res = codeBridge.proposeRepair(cur.rawCode, errorLog)
      _codeBridgeState.value = _codeBridgeState.value.copy(
        isCompiling = false,
        repairProposal = res.getOrNull()
      )
      if (res.isFailure) {
        showSnackbar("Repair companion error: ${res.exceptionOrNull()?.localizedMessage}")
      }
    }
  }

  fun approveRepairPatch() {
    val proposal = _codeBridgeState.value.repairProposal ?: return
    _codeBridgeState.value = _codeBridgeState.value.copy(
      rawCode = proposal.suggestedPatch,
      repairProposal = null
    )
    showSnackbar("Applied approved repair patch. Click Compile to verify.")
  }

  fun dismissRepairPatch() {
    _codeBridgeState.value = _codeBridgeState.value.copy(repairProposal = null)
  }

  // ------------------------------------------------------------------
  // Real Quality Inspector & Real On-Device H.264 MP4 Export
  // ------------------------------------------------------------------
  fun runQualityInspection() {
    _qualityReport.value = qualityInspector.inspectProject(_activeProject.value)
  }

  fun dismissQualityReport() {
    _qualityReport.value = null
  }

  fun autoFixQualityIssue(issue: QualityIssue) {
    val fixed = qualityInspector.applyAutoFix(_activeProject.value, issue.id)
    applyEngineEdit { applyExternalMutation(fixed) }
    runQualityInspection()
    showSnackbar("Applied auto-fix for: ${issue.title}")
  }

  fun autoFixAllQualityIssues() {
    val fixed = qualityInspector.applyAllAutoFixes(_activeProject.value)
    applyEngineEdit { applyExternalMutation(fixed) }
    runQualityInspection()
    showSnackbar("Completed 12-Point Auto-Fix across visuals, audio, animations & color grading!")
  }

  fun openExportDialog() {
    _exportJobState.value = ExportJobState(
      resolution = _activeProject.value.resolution,
      fps = _activeProject.value.fps
    )
    _showExportDialog.value = true
  }

  fun dismissExportDialog() {
    if (_exportJobState.value.status == ExportStatus.RENDERING_VIDEO) {
      cancelExport()
    }
    _showExportDialog.value = false
  }

  fun cancelExport() {
    exportCoroutineJob?.cancel()
    _exportJobState.value = _exportJobState.value.copy(
      status = ExportStatus.CANCELLED,
      currentStepText = "Render cancelled"
    )
  }

  fun startRealExport(resolution: ExportResolution, fps: Int, burnInSubtitles: Boolean) {
    val lic = _licenseState.value
    if (!licenseService.canExport(lic)) {
      showSnackbar("Monthly export quota reached (${lic.exportCountMonth}/${lic.exportMonthlyLimit}) or account suspended.")
      return
    }
    if (resolution == ExportResolution.RES_4K && !licenseService.hasPermission(lic, FeaturePermission.UHD_4K_EXPORT)) {
      showSnackbar("4K Ultra Export requires Pro/Studio license permission.")
      return
    }

    val proj = _activeProject.value
    exportCoroutineJob?.cancel()
    exportCoroutineJob = viewModelScope.launch {
      exportRenderer.startRealMp4Render(
        project = proj,
        resolution = resolution,
        fps = fps,
        burnInSubtitles = burnInSubtitles,
        includeWatermark = lic.tier == LicenseTier.FREE
      ).collect { state ->
        _exportJobState.value = state
        if (state.status == ExportStatus.COMPLETED) {
          repository.recordExport(
            projectId = proj.id,
            projectTitle = proj.title,
            fileName = state.outputFilePath?.substringAfterLast('/') ?: "export.mp4",
            resolution = resolution.label,
            fps = state.fps,
            burnInSubtitles = burnInSubtitles,
            fileSizeBytes = state.fileSizeBytes,
            outputUri = state.outputGalleryUri ?: state.outputFilePath ?: "",
            status = "COMPLETED"
          )
          repository.incrementMonthlyExportCount(lic.exportCountMonth)
          repository.logAuditEvent("MP4_EXPORT", "Rendered ${proj.title} (${resolution.label}, ${state.fileSizeBytes / 1024} KB)")
          showSnackbar("Verified MP4 saved to Movies/MotionLabAI!")
        } else if (state.status == ExportStatus.FAILED) {
          repository.recordExport(
            projectId = proj.id,
            projectTitle = proj.title,
            fileName = "failed_export.mp4",
            resolution = resolution.label,
            fps = fps,
            burnInSubtitles = burnInSubtitles,
            fileSizeBytes = 0L,
            outputUri = "",
            status = "FAILED"
          )
        }
      }
    }
  }

  // ------------------------------------------------------------------
  // Real Firestore License & Admin Controls
  // ------------------------------------------------------------------
  fun redeemLicenseKey(code: String) {
    googleAuthManager.requestAuthIfNeeded(
      featureName = "License Key Verification",
      reason = "Connect your Google account once to bind and verify this 1-device license key.",
      requiredScope = GoogleOAuthScope.CLOUD_SYNC
    ) {
      viewModelScope.launch {
        val deviceId = getInstallationDeviceId()
        val res = repository.redeemLicenseKey(code, deviceId)
        if (res.isSuccess) {
          showSnackbar("License activated on this device! Upgraded to ${res.getOrThrow().displayName}")
        } else {
          showSnackbar(res.exceptionOrNull()?.localizedMessage ?: "License activation failed.")
        }
      }
    }
  }

  fun adminCreateLicense(
    code: String,
    tier: LicenseTier,
    maxDevices: Int = 1,
    exportMonthlyLimit: Int,
    expiryDate: String
  ) {
    googleAuthManager.requestAuthIfNeeded(
      featureName = "Admin License Issuer",
      reason = "Verify your administrator Google account before issuing licenses.",
      requiredScope = GoogleOAuthScope.CLOUD_SYNC
    ) {
      viewModelScope.launch {
        val perms = when (tier) {
          LicenseTier.FREE -> LicenseState.DEFAULT_FREE_PERMISSIONS
          LicenseTier.PRO_CREATOR -> FeaturePermission.entries.toSet()
          LicenseTier.STUDIO_ENTERPRISE -> FeaturePermission.entries.toSet()
        }
        val res = repository.createManagedLicense(
          code = code,
          tier = tier,
          maxDevices = 1,
          exportMonthlyLimit = exportMonthlyLimit,
          expiryDate = expiryDate,
          permissions = perms
        )
        if (res.isSuccess) showSnackbar("Issued 1-Device License '${res.getOrThrow()}' (Expires $expiryDate)")
        else showSnackbar("Failed to create license: ${res.exceptionOrNull()?.localizedMessage}")
      }
    }
  }

  fun adminToggleLicense(code: String, active: Boolean) {
    googleAuthManager.requestAuthIfNeeded(
      featureName = "Admin License Control",
      reason = "Verify your administrator Google account to update license status.",
      requiredScope = GoogleOAuthScope.CLOUD_SYNC
    ) {
      viewModelScope.launch {
        val res = repository.toggleLicenseActive(code, active)
        if (res.isSuccess) showSnackbar("License $code ${if (active) "activated" else "revoked"}")
        else showSnackbar("Failed: ${res.exceptionOrNull()?.localizedMessage}")
      }
    }
  }

  fun adminDeleteLicense(code: String) {
    googleAuthManager.requestAuthIfNeeded(
      featureName = "Admin License Delete",
      reason = "Verify your administrator Google account to delete this license key.",
      requiredScope = GoogleOAuthScope.CLOUD_SYNC
    ) {
      viewModelScope.launch {
        val res = repository.deleteManagedLicense(code)
        if (res.isSuccess) showSnackbar("Deleted license key '$code'")
        else showSnackbar("Failed to delete: ${res.exceptionOrNull()?.localizedMessage}")
      }
    }
  }

  fun adminToggleOwnPermission(permission: FeaturePermission) {
    val cur = _licenseState.value
    if (!cur.isAdmin) {
      showSnackbar("Only administrators can modify feature permissions directly.")
      return
    }
    val nextPerms = cur.activePermissions.toMutableSet()
    if (permission in nextPerms) nextPerms.remove(permission) else nextPerms.add(permission)
    viewModelScope.launch {
      val res = repository.adminUpdateUserEntitlements(
        targetUserId = cur.userId,
        tier = cur.tier,
        permissions = nextPerms,
        exportMonthlyLimit = cur.exportMonthlyLimit,
        suspended = cur.isSuspended
      )
      if (res.isFailure) showSnackbar("Update failed: ${res.exceptionOrNull()?.localizedMessage}")
    }
  }

  // ------------------------------------------------------------------
  // In-App Auto Update System Controls
  // ------------------------------------------------------------------
  fun checkForAppUpdatesNow() {
    viewModelScope.launch {
      val res = appUpdateService.checkForUpdatesNow(manualTrigger = true)
      if (res.isSuccess) {
        val state = appUpdateService.state.value
        showSnackbar(state.statusMessage)
      } else {
        showSnackbar(res.exceptionOrNull()?.localizedMessage ?: "Failed to check for updates.")
      }
    }
  }

  fun setAutoUpdateCheckEnabled(enabled: Boolean) {
    appUpdateService.setAutoCheckEnabled(enabled)
    showSnackbar(if (enabled) "In-App Auto-Update check enabled" else "In-App Auto-Update check paused")
  }

  fun setAutoUpdateDownloadEnabled(enabled: Boolean) {
    appUpdateService.setAutoDownloadEnabled(enabled)
    showSnackbar(if (enabled) "Auto-download updates enabled" else "Auto-download updates disabled")
  }

  fun setUpdateChannel(channel: String) {
    appUpdateService.setUpdateChannel(channel)
    showSnackbar("Switched update channel to $channel")
  }

  fun setCustomUpdateManifestUrl(url: String) {
    appUpdateService.setCustomManifestUrl(url)
    showSnackbar("Saved custom update manifest URL")
  }

  fun triggerInAppUpdateDownloadAndInstall(context: Context) {
    viewModelScope.launch {
      val res = appUpdateService.startUpdateDownloadAndHandoff(context)
      if (res.isFailure) {
        showSnackbar(res.exceptionOrNull()?.localizedMessage ?: "Update download failed.")
      }
    }
  }

  fun dismissInAppUpdateDialog() {
    appUpdateService.dismissUpdateDialog()
  }

  fun openInAppUpdateDialog() {
    appUpdateService.openUpdateDialog()
  }

  fun adminPublishAppUpdate(
    versionCode: Int,
    versionName: String,
    channel: String,
    downloadUrl: String,
    releaseNotes: String,
    mandatory: Boolean
  ) {
    googleAuthManager.requestAuthIfNeeded(
      featureName = "Admin In-App Update Publisher",
      reason = "Verify your administrator Google account to publish a live in-app update.",
      requiredScope = GoogleOAuthScope.CLOUD_SYNC
    ) {
      viewModelScope.launch {
        val adminEmail = googleAuthManager.session.value.email.ifBlank { _licenseState.value.ownerEmail }
        val res = appUpdateService.publishAdminRelease(
          versionCode = versionCode,
          versionName = versionName,
          channel = channel,
          downloadUrl = downloadUrl,
          releaseNotes = releaseNotes,
          mandatory = mandatory,
          autoDownloadWifi = true,
          adminEmail = adminEmail
        )
        if (res.isSuccess) {
          val published = res.getOrThrow()
          repository.logAuditEvent(
            "APP_RELEASE_PUBLISHED",
            "Published In-App Update v${published.versionName} (Build ${published.versionCode})"
          )
          showSnackbar("Published In-App Auto Update v${published.versionName} (Build ${published.versionCode})!")
        } else {
          showSnackbar("Failed to publish update: ${res.exceptionOrNull()?.localizedMessage}")
        }
      }
    }
  }

  // ------------------------------------------------------------------
  // Unified Bridge Hooks for Developer Mode, External Voice & Agents
  // ------------------------------------------------------------------
  fun attachExternalVoiceToProject(asset: GeneratedVoiceAsset, replaceExistingVoiceover: Boolean = false) {
    val file = File(asset.filePath)
    if (!file.exists()) {
      showSnackbar("Audio file not found on device.")
      return
    }
    val waveform = MediaImportHelper.extractWaveformPoints(file)
    val track = AudioTrackItem(
      id = "aud_ext_${System.currentTimeMillis()}",
      name = "${asset.providerName}: ${asset.voiceName}".take(36),
      category = "VOICEOVER",
      durationMs = asset.durationMs.coerceAtLeast(1000L),
      startOffsetMs = 0L,
      volume = 1.0f,
      audioUri = asset.filePath,
      waveformPoints = waveform
    )
    applyEngineEdit {
      val updatedTracks = if (replaceExistingVoiceover) {
        currentProject.audioTracks.filterNot { it.category.equals("VOICEOVER", ignoreCase = true) } + track
      } else {
        currentProject.audioTracks + track
      }
      applyExternalMutation(currentProject.copy(audioTracks = updatedTracks))
    }
    showSnackbar(
      if (replaceExistingVoiceover) "Replaced narration track with ${asset.providerName} audio!"
      else "Imported ${asset.providerName} audio into project timeline!"
    )
  }

  fun transferAgentOutputAsSubtitles(text: String, speaker: String = "AI Agent") {
    val words = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    if (words.isEmpty()) return
    val chunks = words.chunked(9).take(40)
    val perChunkMs = 2600L
    val subs = chunks.mapIndexed { idx, chunk ->
      val start = idx * perChunkMs
      SubtitleItem(
        id = "sub_ag_${System.currentTimeMillis()}_$idx",
        index = idx + 1,
        startMs = start,
        endMs = start + perChunkMs - 100L,
        text = chunk.joinToString(" "),
        speaker = speaker.take(40)
      )
    }
    applyEngineEdit { replaceSubtitles(subs) }
    showSnackbar("Transferred ${subs.size} caption lines into '${_activeProject.value.title}'")
  }

  fun acceptOrchestratedProject(project: MotionLabProject, openEditor: Boolean = true) {
    loadProjectIntoEditor(project, navigate = openEditor)
    saveActiveProjectToCloud(forceCreate = true)
    viewModelScope.launch {
      repository.logAuditEvent("AGENT_ORCHESTRATION", "Created '${project.title}' via Internal Agent Orchestrator")
    }
    showSnackbar("Project '${project.title}' assembled & synced to Firestore!")
  }

  fun prepareForSignOut() {
    _isPlaying.value = false
    onGoogleSessionDisconnected()
    productionCoroutineJob?.cancel()
    exportCoroutineJob?.cancel()
    audioPlayer.stopAll()
    ttsEngine.stopPreview()
  }

  override fun onCleared() {
    super.onCleared()
    prepareForSignOut()
    ttsEngine.release()
  }
}
