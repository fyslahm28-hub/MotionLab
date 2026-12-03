package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.motionlab.data.DeveloperFirestoreRepository
import com.example.motionlab.data.FirestoreRepository
import com.example.motionlab.firebase.SharedGoogleAuthManager
import com.example.motionlab.firebase.configureAppCheck
import com.example.motionlab.service.*
import com.example.motionlab.ui.screens.*
import com.example.motionlab.ui.theme.*
import com.example.motionlab.viewmodel.DeveloperViewModel
import com.example.motionlab.viewmodel.MotionLabViewModel
import com.example.motionlab.viewmodel.ScreenDestination

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    // STEP 1 (MANDATORY): Configure Firebase App Check with launch intent BEFORE UI or ViewModels
    configureAppCheck(this, intent)

    enableEdgeToEdge()
    setContent {
      MotionLabTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MotionLabBackground) {
          MotionLabRootApp()
        }
      }
    }
  }
}

private data class SharedMotionLabServices(
  val repo: FirestoreRepository,
  val devRepo: DeveloperFirestoreRepository,
  val googleAuthManager: SharedGoogleAuthManager,
  val gemini: GeminiAiService,
  val tts: RealTtsEngine,
  val audioPlayer: AudioPlaybackEngine,
  val assetGenerator: ProceduralAssetGeneratorService,
  val quality: QualityInspectorService,
  val renderer: RealMp4Renderer,
  val keyVault: SecureKeyVault,
  val providerRegistry: ActiveAiProviderRegistry,
  val llmClient: ExternalLlmClient,
  val unifiedAi: UnifiedAiService,
  val codeBridge: CodeBridgeService,
  val voiceClient: ExternalVoiceClient,
  val mcpClient: McpClient,
  val orchestrator: AgentOrchestratorService
)

/**
 * Launches directly into the MOTIONLAB AI workspace (never shows Google Login at startup or Home).
 * Google Sign-In is triggered strictly on demand through [SharedGoogleAuthManager] when the user
 * accesses a Google-dependent feature, then reused across the entire app until disconnected.
 */
@Composable
fun MotionLabRootApp() {
  val context = LocalContext.current
  val appContext = context.applicationContext
  val scope = rememberCoroutineScope()
  val credentialManager = remember(context) { CredentialManager.create(context) }

  val services = remember(appContext) {
    val repo = FirestoreRepository(appContext)
    val devRepo = DeveloperFirestoreRepository(appContext)
    val googleAuthManager = SharedGoogleAuthManager(appContext)
    val gemini = GeminiAiService()
    val tts = RealTtsEngine(appContext)
    val audioPlayer = AudioPlaybackEngine()
    val assetGenerator = ProceduralAssetGeneratorService(appContext)
    val quality = QualityInspectorService(assetGenerator)
    val renderer = RealMp4Renderer(appContext)
    val keyVault = SecureKeyVault(appContext)
    val providerRegistry = ActiveAiProviderRegistry(appContext, keyVault)
    val llmClient = ExternalLlmClient(keyVault = keyVault, geminiAi = gemini)
    val unifiedAi = UnifiedAiService(geminiAi = gemini, llmClient = llmClient, providerRegistry = providerRegistry)
    val codeBridge = CodeBridgeService(gemini, unifiedAi)
    val voiceClient = ExternalVoiceClient(appContext = appContext, keyVault = keyVault, localTtsEngine = tts)
    val mcpClient = McpClient(keyVault = keyVault)
    val orchestrator = AgentOrchestratorService(llmClient = llmClient, voiceClient = voiceClient, qualityInspector = quality)
    SharedMotionLabServices(
      repo = repo,
      devRepo = devRepo,
      googleAuthManager = googleAuthManager,
      gemini = gemini,
      tts = tts,
      audioPlayer = audioPlayer,
      assetGenerator = assetGenerator,
      quality = quality,
      renderer = renderer,
      keyVault = keyVault,
      providerRegistry = providerRegistry,
      llmClient = llmClient,
      unifiedAi = unifiedAi,
      codeBridge = codeBridge,
      voiceClient = voiceClient,
      mcpClient = mcpClient,
      orchestrator = orchestrator
    )
  }

  DisposableEffect(services) {
    onDispose { services.googleAuthManager.dispose() }
  }

  val viewModel: MotionLabViewModel = viewModel(
    key = "motionlab_shared_workspace",
    factory = viewModelFactory {
      initializer {
        MotionLabViewModel(
          appContext = appContext,
          repository = services.repo,
          geminiAi = services.gemini,
          ttsEngine = services.tts,
          audioPlayer = services.audioPlayer,
          productionAgent = AiProductionAgentService(services.gemini, services.tts, services.quality, services.unifiedAi, services.assetGenerator),
          audioSrtService = AudioSrtService(services.tts, services.gemini),
          codeBridge = services.codeBridge,
          qualityInspector = services.quality,
          exportRenderer = ExportRenderService(services.renderer),
          licenseService = LicenseService(),
          googleAuthManager = services.googleAuthManager,
          unifiedAi = services.unifiedAi,
          providerRegistry = services.providerRegistry,
          assetGenerator = services.assetGenerator
        )
      }
    }
  )

  val devViewModel: DeveloperViewModel = viewModel(
    key = "motionlab_shared_dev_workspace",
    factory = viewModelFactory {
      initializer {
        DeveloperViewModel(
          appContext = appContext,
          devRepo = services.devRepo,
          coreRepo = services.repo,
          keyVault = services.keyVault,
          llmClient = services.llmClient,
          voiceClient = services.voiceClient,
          mcpClient = services.mcpClient,
          orchestrator = services.orchestrator,
          codeBridge = services.codeBridge,
          qualityInspector = services.quality,
          audioPlayer = services.audioPlayer,
          googleAuthManager = services.googleAuthManager,
          providerRegistry = services.providerRegistry
        )
      }
    }
  )

  val googleAuthSession by services.googleAuthManager.session.collectAsState()
  val currentScreen by viewModel.currentScreen.collectAsState()
  val snackbarMessage by viewModel.snackbarMessage.collectAsState()
  val devBanner by devViewModel.statusBanner.collectAsState()
  val firestoreError by viewModel.firestoreError.collectAsState()
  val appUpdateState by viewModel.appUpdateState.collectAsState()
  val snackbarHostState = remember { SnackbarHostState() }

  // Silently restore returning Google sessions without showing any login screen at startup
  LaunchedEffect(Unit) {
    services.googleAuthManager.attemptSilentReconnect(context)
  }

  // Automatically start/stop Firestore sync whenever the shared Google session connects/disconnects
  LaunchedEffect(googleAuthSession.uid) {
    if (!googleAuthSession.uid.isNullOrBlank()) {
      viewModel.onGoogleSessionConnected()
      devViewModel.onGoogleSessionConnected()
    } else {
      viewModel.onGoogleSessionDisconnected()
      devViewModel.onGoogleSessionDisconnected()
    }
  }

  LaunchedEffect(snackbarMessage) {
    val msg = snackbarMessage
    if (msg != null) {
      snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
      viewModel.clearSnackbar()
    }
  }

  LaunchedEffect(devBanner) {
    val msg = devBanner
    if (msg != null) {
      snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
      devViewModel.clearBanner()
    }
  }

  val showBottomNav = currentScreen in listOf(
    ScreenDestination.HOME,
    ScreenDestination.TEMPLATES,
    ScreenDestination.ASSET_LIBRARY,
    ScreenDestination.ADMIN_LICENSE
  )

  Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
      containerColor = MotionLabBackground,
      contentWindowInsets = WindowInsets.safeDrawing,
      snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
      bottomBar = {
        if (showBottomNav) {
          MotionLabBottomNavBar(
            currentScreen = currentScreen,
            onSelect = { viewModel.navigateTo(it) }
          )
        }
      }
    ) { innerPadding ->
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
      ) {
        // Real-time In-App Auto Update top notification banner
        com.example.motionlab.ui.components.InAppUpdateBanner(
          updateState = appUpdateState,
          onOpenUpdateDialog = { viewModel.openInAppUpdateDialog() }
        )

        if (firestoreError != null) {
          Surface(
            color = MotionLabError.copy(alpha = 0.16f),
            modifier = Modifier
              .fillMaxWidth()
              .clickable { viewModel.clearFirestoreError() }
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Text(
                text = firestoreError ?: "",
                color = MotionLabError,
                fontSize = 11.sp,
                modifier = Modifier.weight(1f)
              )
              Icon(Icons.Filled.Close, contentDescription = "Dismiss Error", tint = MotionLabError, modifier = Modifier.size(16.dp))
            }
          }
        }

        Box(modifier = Modifier.weight(1f)) {
          when (currentScreen) {
            ScreenDestination.HOME -> HomeScreen(viewModel = viewModel)
            ScreenDestination.EDITOR -> EditorScreen(viewModel = viewModel)
            ScreenDestination.AI_CREATE_AGENT -> AutonomousCreateScreen(viewModel = viewModel)
            ScreenDestination.AUDIO_SRT_STUDIO -> AudioSrtScreen(viewModel = viewModel)
            ScreenDestination.AI_CODE_BRIDGE -> CodeBridgeScreen(viewModel = viewModel)
            ScreenDestination.ASSET_LIBRARY -> LibraryScreen(viewModel = viewModel)
            ScreenDestination.TEMPLATES -> TemplatesScreen(viewModel = viewModel)
            ScreenDestination.ADMIN_LICENSE -> AdminLicenseScreen(
              viewModel = viewModel,
              devViewModel = devViewModel,
              onDisconnectGoogle = {
                services.googleAuthManager.disconnectGoogleAccount(
                  credentialManager = credentialManager,
                  onBeforeDisconnect = {
                    viewModel.onGoogleSessionDisconnected()
                    devViewModel.onGoogleSessionDisconnected()
                  },
                  onDisconnected = {
                    viewModel.showSnackbar("Disconnected Google account. Local editing & API keys remain active.")
                  }
                )
              }
            )
            ScreenDestination.DEVELOPER_MODE_HUB -> DeveloperModeHubScreen(viewModel = viewModel, devViewModel = devViewModel)
            ScreenDestination.CLAUDE_STUDIO -> ClaudeStudioScreen(viewModel = viewModel, devViewModel = devViewModel)
            ScreenDestination.THIRD_PARTY_SYSTEM -> ThirdPartySystemScreen(viewModel = viewModel, devViewModel = devViewModel)
            ScreenDestination.EXTERNAL_VOICE_STUDIO -> ExternalVoiceStudioScreen(viewModel = viewModel, devViewModel = devViewModel)
            ScreenDestination.VOICE_AUDIO_RESULT -> VoiceAudioResultScreen(viewModel = viewModel, devViewModel = devViewModel)
            ScreenDestination.AGENT_MANAGEMENT -> AgentManagementScreen(viewModel = viewModel, devViewModel = devViewModel)
            ScreenDestination.DEV_CODE_TOOLS -> CodeDevToolsScreen(viewModel = viewModel, devViewModel = devViewModel)
            ScreenDestination.MCP_INTEGRATIONS -> McpIntegrationsScreen(viewModel = viewModel, devViewModel = devViewModel)
            ScreenDestination.API_KEY_MANAGEMENT -> ApiKeyManagementScreen(viewModel = viewModel, devViewModel = devViewModel)
          }
        }
      }
    }

    // In-App Auto Update Modal Dialog (pops up automatically when a new cloud release is published)
    com.example.motionlab.ui.components.InAppUpdateModalDialog(
      updateState = appUpdateState,
      onTriggerUpdate = { viewModel.triggerInAppUpdateDownloadAndInstall(context) },
      onDismiss = { viewModel.dismissInAppUpdateDialog() }
    )

    // Shared On-Demand Google Authentication Modal (shown ONLY when a Google-dependent feature requests it)
    val pendingRequest = googleAuthSession.pendingRequest
    if (pendingRequest != null) {
      SharedGoogleAuthModal(
        session = googleAuthSession,
        request = pendingRequest,
        onSignInClicked = { ctx, cm, coroutineScope ->
          services.googleAuthManager.signInWithGoogle(ctx, cm, coroutineScope)
        },
        onApproveIncrementalScope = {
          services.googleAuthManager.approveIncrementalScope()
        },
        onCancel = {
          services.googleAuthManager.cancelPendingRequest()
        }
      )
    }
  }
}

@Composable
private fun MotionLabBottomNavBar(
  currentScreen: ScreenDestination,
  onSelect: (ScreenDestination) -> Unit
) {
  Surface(
    color = MotionLabSurface,
    modifier = Modifier
      .fillMaxWidth()
      .border(0.5.dp, MotionLabBorder)
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = 10.dp, vertical = 8.dp),
      horizontalArrangement = Arrangement.SpaceAround,
      verticalAlignment = Alignment.CenterVertically
    ) {
      BottomNavItem(
        label = "Edit",
        icon = Icons.Filled.Movie,
        selected = currentScreen == ScreenDestination.HOME,
        tag = "nav_edit"
      ) { onSelect(ScreenDestination.HOME) }

      BottomNavItem(
        label = "Templates",
        icon = Icons.Filled.SmartDisplay,
        selected = currentScreen == ScreenDestination.TEMPLATES,
        tag = "nav_templates"
      ) { onSelect(ScreenDestination.TEMPLATES) }

      // Center Floating Create (+) Button
      Box(
        modifier = Modifier
          .size(50.dp)
          .clip(CircleShape)
          .background(MotionLabAccent)
          .clickable { onSelect(ScreenDestination.AI_CREATE_AGENT) }
          .testTag("nav_create_plus"),
        contentAlignment = Alignment.Center
      ) {
        Icon(Icons.Filled.Add, contentDescription = "AI Create", tint = MotionLabBackground, modifier = Modifier.size(30.dp))
      }

      BottomNavItem(
        label = "Library",
        icon = Icons.Filled.Folder,
        selected = currentScreen == ScreenDestination.ASSET_LIBRARY,
        tag = "nav_library"
      ) { onSelect(ScreenDestination.ASSET_LIBRARY) }

      BottomNavItem(
        label = "Me",
        icon = Icons.Filled.Person,
        selected = currentScreen == ScreenDestination.ADMIN_LICENSE,
        tag = "nav_me"
      ) { onSelect(ScreenDestination.ADMIN_LICENSE) }
    }
  }
}

@Composable
private fun BottomNavItem(
  label: String,
  icon: ImageVector,
  selected: Boolean,
  tag: String,
  onClick: () -> Unit
) {
  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    modifier = Modifier
      .defaultMinSize(minWidth = 56.dp, minHeight = 48.dp)
      .clip(RoundedCornerShape(10.dp))
      .clickable { onClick() }
      .padding(horizontal = 6.dp, vertical = 4.dp)
      .testTag(tag),
    verticalArrangement = Arrangement.Center
  ) {
    Icon(
      imageVector = icon,
      contentDescription = label,
      tint = if (selected) MotionLabAccent else MotionLabTextSecondary,
      modifier = Modifier.size(22.dp)
    )
    Spacer(modifier = Modifier.height(2.dp))
    Text(
      text = label,
      color = if (selected) MotionLabAccent else MotionLabTextSecondary,
      fontSize = 10.sp,
      fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
    )
  }
}
