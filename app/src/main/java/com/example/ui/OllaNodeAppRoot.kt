package com.example.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.ServerStatus
import com.example.engine.NetworkInfoProvider
import com.example.engine.VoiceCaptureMode
import com.example.engine.VoicePhase
import com.example.ui.components.VoiceOverlay
import com.example.ui.components.VoiceSettingsSheet
import com.example.ui.screens.LogsScreen
import com.example.ui.screens.ModelsScreen
import com.example.ui.screens.ServerScreen
import com.example.ui.screens.TerminalScreen
import com.example.ui.screens.ToolsHubScreen
import com.example.ui.screens.ToolsHubSection

enum class OllaTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
) {
    SERVER(R.string.nav_server, Icons.Filled.Router, Icons.Outlined.Router, "nav_server"),
    TERMINAL(R.string.nav_terminal, Icons.Filled.Terminal, Icons.Outlined.Terminal, "nav_terminal"),
    TOOLS(R.string.nav_tools, Icons.Filled.Build, Icons.Outlined.Build, "nav_tools"),
    MODELS(R.string.nav_models, Icons.Filled.Memory, Icons.Outlined.Memory, "nav_models"),
    LOGS(R.string.nav_logs, Icons.Filled.ReceiptLong, Icons.Outlined.ReceiptLong, "nav_logs")
}

@Composable
fun OllaNodeAppRoot(viewModel: OllaNodeViewModel) {
    val context = LocalContext.current
    var currentTab by rememberSaveable { mutableStateOf(OllaTab.SERVER) }
    val snackbarHostState = remember { SnackbarHostState() }

    val runtime by viewModel.runtimeState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val models by viewModel.models.collectAsStateWithLifecycle()
    val loadedModel by viewModel.loadedModel.collectAsStateWithLifecycle()
    val activeLoadPlan by viewModel.activeLoadPlan.collectAsStateWithLifecycle()
    val lastCrashNotice by viewModel.lastCrashNotice.collectAsStateWithLifecycle()
    val loadingModelId by viewModel.loadingModelId.collectAsStateWithLifecycle()
    val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()
    val entries by viewModel.terminalEntries.collectAsStateWithLifecycle()
    val streamingText by viewModel.streamingText.collectAsStateWithLifecycle()
    val isGenerating by viewModel.isGenerating.collectAsStateWithLifecycle()
    val isTerminalActive by viewModel.isTerminalActive.collectAsStateWithLifecycle()
    val streamingGeminiText by viewModel.streamingGeminiText.collectAsStateWithLifecycle()
    val isGeminiActive by viewModel.isGeminiActive.collectAsStateWithLifecycle()
    val activeGeminiModelName by viewModel.activeGeminiModelName.collectAsStateWithLifecycle()
    val retryStatus by viewModel.retryStatus.collectAsStateWithLifecycle()
    val repetitionFailure by viewModel.repetitionFailure.collectAsStateWithLifecycle()
    val snippets by viewModel.snippets.collectAsStateWithLifecycle()
    val logs by viewModel.requestLogs.collectAsStateWithLifecycle()
    val artifacts by viewModel.artifacts.collectAsStateWithLifecycle()
    val pendingSandboxCode by viewModel.pendingSandboxCode.collectAsStateWithLifecycle()
    val pendingTerminalDraft by viewModel.pendingTerminalDraft.collectAsStateWithLifecycle()
    val requestedToolsSection by viewModel.requestedToolsSection.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val lastVoiceReply by viewModel.lastVoiceReply.collectAsStateWithLifecycle()
    val requestedTab by viewModel.requestedTab.collectAsStateWithLifecycle()
    var showVoiceSettings by remember { mutableStateOf(false) }
    var pendingMicMode by remember { mutableStateOf(VoiceCaptureMode.NONE) }
    var pendingDownloadAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    LaunchedEffect(requestedTab) {
        val target = requestedTab
        if (target != null) {
            currentTab = target
            viewModel.consumeRequestedTab()
        }
    }

    val downloadNotifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        val action = pendingDownloadAction
        pendingDownloadAction = null
        action?.invoke()
    }

    fun runWithNotificationPermission(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                pendingDownloadAction = action
                downloadNotifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        action()
    }

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val mode = pendingMicMode
        pendingMicMode = VoiceCaptureMode.NONE
        viewModel.onMicPermissionChanged(granted, mode)
    }

    fun requestMicFor(mode: VoiceCaptureMode) {
        if (hasMicPermission()) {
            viewModel.onMicPermissionChanged(true, mode)
        } else {
            pendingMicMode = mode
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun launchInstallTtsData() {
        runCatching {
            context.startActivity(viewModel.openInstallTtsDataIntent())
        }.onFailure {
            viewModel.emitToast("Kein Installer für TTS-Sprachdaten auf diesem Gerät gefunden.")
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshSystemStatus()
                viewModel.voiceEngine.refreshAvailability(settings)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var pendingStartAfterPermission by remember { mutableStateOf(false) }

    // Request POST_NOTIFICATIONS (Android 13+) and ACCESS_LOCAL_NETWORK (Android 17+ / targetSdk 37)
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        viewModel.refreshSystemStatus()
        val localNetDenied = results[NetworkInfoProvider.PERMISSION_ACCESS_LOCAL_NETWORK] == false
        if (localNetDenied) {
            viewModel.emitToast("Hinweis: Ohne „Lokales Netzwerk“-Freigabe blockiert Android 17 LAN-Zugriffe.")
        }
        if (pendingStartAfterPermission) {
            pendingStartAfterPermission = false
            viewModel.startServer()
        }
    }

    fun missingPermissionsForServer(includeNotifications: Boolean): Array<String> {
        val missing = mutableListOf<String>()
        if (includeNotifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val notifGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!notifGranted) missing.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT >= NetworkInfoProvider.ANDROID_17_API_LEVEL) {
            val lanGranted = ContextCompat.checkSelfPermission(
                context,
                NetworkInfoProvider.PERMISSION_ACCESS_LOCAL_NETWORK
            ) == PackageManager.PERMISSION_GRANTED
            if (!lanGranted) missing.add(NetworkInfoProvider.PERMISSION_ACCESS_LOCAL_NETWORK)
        }
        return missing.toTypedArray()
    }

    fun handleRequestLocalNetworkPermission() {
        val perms = missingPermissionsForServer(includeNotifications = false)
        if (perms.isNotEmpty()) {
            pendingStartAfterPermission = false
            permissionLauncher.launch(perms)
        } else {
            viewModel.refreshSystemStatus()
        }
    }

    fun handleToggleServer() {
        val starting = runtime.status == ServerStatus.STOPPED || runtime.status == ServerStatus.ERROR
        if (starting) {
            val missing = missingPermissionsForServer(includeNotifications = true)
            if (missing.isNotEmpty()) {
                pendingStartAfterPermission = true
                permissionLauncher.launch(missing)
                return
            }
        }
        viewModel.toggleServer()
    }

    BackHandler(enabled = currentTab != OllaTab.SERVER) {
        currentTab = OllaTab.SERVER
    }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.exportEvents.collect { (subject, text) ->
            runCatching {
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, subject)
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                context.startActivity(Intent.createChooser(sendIntent, subject))
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp,
                            modifier = Modifier.navigationBarsPadding()
                        ) {
                            OllaTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { currentTab = tab },
                                    icon = {
                                        Box {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = stringResource(tab.labelRes)
                                            )
                                            if (tab == OllaTab.SERVER && runtime.status == ServerStatus.RUNNING) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(8.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.primary)
                                                )
                                            }
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(tab.labelRes),
                                            maxLines = 1
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag(tab.tag)
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(WindowInsets.safeDrawing)
                    ) {
                        OllaTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes), maxLines = 1) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }

                Crossfade(
                    targetState = currentTab,
                    animationSpec = tween(durationMillis = 180),
                    label = "tab_crossfade",
                    modifier = Modifier.weight(1f).fillMaxHeight()
                ) { tab ->
                    when (tab) {
                        OllaTab.SERVER -> ServerScreen(
                            runtime = runtime,
                            settings = settings,
                            onToggleServer = ::handleToggleServer,
                            onApplyConfig = { port, bindAll, cors, manualIp ->
                                viewModel.applyServerConfig(port, bindAll, cors, manualIp)
                                if (bindAll && Build.VERSION.SDK_INT >= NetworkInfoProvider.ANDROID_17_API_LEVEL) {
                                    handleRequestLocalNetworkPermission()
                                }
                            },
                            onEnableLanBinding = {
                                viewModel.enableLanBindingNow()
                                if (Build.VERSION.SDK_INT >= NetworkInfoProvider.ANDROID_17_API_LEVEL) {
                                    handleRequestLocalNetworkPermission()
                                }
                            },
                            onKeepAwakeChanged = viewModel::setKeepAwake,
                            onAutoStartChanged = viewModel::setAutoStartOnBoot,
                            onRequestLocalNetworkPermission = ::handleRequestLocalNetworkPermission,
                            onRunDiagnostics = viewModel::runDiagnostics,
                            onCopied = viewModel::emitToast,
                            onOpenModels = { currentTab = OllaTab.MODELS }
                        )

                        OllaTab.TERMINAL -> TerminalScreen(
                            entries = entries,
                            streamingText = streamingText,
                            streamingGeminiText = streamingGeminiText,
                            isGenerating = isGenerating || isTerminalActive || isGeminiActive,
                            isLocalGenerating = isGenerating || isTerminalActive,
                            isGeminiGenerating = isGeminiActive,
                            activeGeminiModelName = activeGeminiModelName,
                            retryStatus = retryStatus,
                            repetitionFailurePrompt = repetitionFailure?.prompt,
                            pendingDraft = pendingTerminalDraft,
                            onConsumePendingDraft = viewModel::consumePendingTerminalDraft,
                            loadedModel = loadedModel,
                            settings = settings,
                            snippets = snippets,
                            voiceState = voiceState,
                            dictationEvents = viewModel.dictationTextEvents,
                            onSendInput = { viewModel.sendTerminalInput(it) },
                            onStopGeneration = viewModel::stopGeneration,
                            onEditRetryPrompt = viewModel::clearRepetitionFailure,
                            onSaveParams = viewModel::updateInferenceParams,
                            onAutoSpeakChanged = viewModel::setVoiceSpeakTerminalReplies,
                            onToolsEnabledChanged = viewModel::setToolsEnabledInTerminal,
                            onGeminiEnabledChanged = viewModel::setGeminiEnabled,
                            onSaveCodeAsArtifact = viewModel::saveCodeBlockAsArtifact,
                            onRunCodeInSandbox = viewModel::openCodeInSandbox,
                            onOpenArtifacts = viewModel::openArtifactsTab,
                            onOpenVoiceMode = {
                                val granted = hasMicPermission()
                                viewModel.openVoiceOverlay(granted)
                                if (!granted) {
                                    pendingMicMode = VoiceCaptureMode.CONVERSATION
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            onOpenVoiceSettings = {
                                viewModel.voiceEngine.refreshAvailability(settings)
                                showVoiceSettings = true
                            },
                            onToggleDictation = {
                                if (voiceState.phase == VoicePhase.LISTENING &&
                                    voiceState.captureMode == VoiceCaptureMode.DICTATION
                                ) {
                                    viewModel.stopDictation()
                                } else {
                                    requestMicFor(VoiceCaptureMode.DICTATION)
                                }
                            },
                            onToggleSpeakEntry = viewModel::toggleSpeakEntry,
                            onAddSnippet = viewModel::addSnippet,
                            onDeleteSnippet = viewModel::deleteSnippet,
                            onExportMarkdown = viewModel::exportTerminalMarkdown,
                            onClearTerminal = viewModel::clearTerminal,
                            onOpenModels = { currentTab = OllaTab.MODELS },
                            onToast = viewModel::emitToast
                        )

                        OllaTab.TOOLS -> {
                            val initSec = requestedToolsSection ?: ToolsHubSection.TOOLS
                            LaunchedEffect(requestedToolsSection) {
                                if (requestedToolsSection != null) {
                                    viewModel.consumeRequestedToolsSection()
                                }
                            }
                            ToolsHubScreen(
                                artifacts = artifacts,
                                toolsEnabledInTerminal = settings.toolsEnabledInTerminal,
                                initialSection = initSec,
                                pendingSandboxCode = pendingSandboxCode,
                                onConsumePendingSandboxCode = viewModel::consumePendingSandboxCode,
                                onToolsEnabledChanged = viewModel::setToolsEnabledInTerminal,
                                onSearchWeb = viewModel::searchWeb,
                                onScrapeUrl = viewModel::scrapeUrl,
                                onSaveArtifact = viewModel::saveArtifact,
                                onUpdateArtifact = viewModel::updateArtifact,
                                onReadArtifact = viewModel::readArtifact,
                                onDeleteArtifact = viewModel::deleteArtifact,
                                onShareArtifact = viewModel::shareArtifact,
                                onInsertIntoTerminal = viewModel::insertTextIntoTerminal,
                                onToast = viewModel::emitToast
                            )
                        }

                        OllaTab.MODELS -> {
                            val memorySnapshot = remember(runtime.ramUsedMb, runtime.ramTotalMb, models) {
                                viewModel.readMemorySnapshot()
                            }
                            ModelsScreen(
                                models = models,
                                loadedModel = loadedModel,
                                activeLoadPlan = activeLoadPlan,
                                loadingModelId = loadingModelId,
                                activeDownloads = activeDownloads,
                                availableStorageBytes = viewModel.availableStorageBytes(),
                                usedStorageBytes = viewModel.usedStorageBytes(),
                                memorySnapshot = memorySnapshot,
                                requestedContextLength = settings.contextSize,
                                lastCrashNotice = lastCrashNotice,
                                onDismissCrashNotice = viewModel::dismissCrashNotice,
                                onLoadModel = viewModel::loadModel,
                                onUnloadModel = viewModel::unloadModel,
                                onDeleteModel = viewModel::deleteModel,
                                onDownloadCatalog = { model ->
                                    runWithNotificationPermission { viewModel.downloadCatalogModel(model) }
                                },
                                onDownloadCustomUrl = { tag, url ->
                                    runWithNotificationPermission { viewModel.downloadCustomUrl(tag, url) }
                                },
                                onCancelDownload = viewModel::cancelDownload,
                                onImportSafUri = viewModel::importSafModel
                            )
                        }

                        OllaTab.LOGS -> LogsScreen(
                            logs = logs,
                            onClearLogs = viewModel::clearLogs,
                            onExportLogs = viewModel::exportLogsText
                        )
                    }
                }
            }
        }

        if (voiceState.isOverlayOpen) {
            VoiceOverlay(
                voiceState = voiceState,
                settings = settings,
                loadedModel = loadedModel,
                streamingText = streamingText,
                lastAssistantReply = lastVoiceReply,
                onOrbClick = {
                    val granted = hasMicPermission()
                    if (!granted) {
                        requestMicFor(VoiceCaptureMode.CONVERSATION)
                    } else {
                        viewModel.onVoiceOrbClicked(true)
                    }
                },
                onStopAll = viewModel::stopAllVoiceActivity,
                onClose = viewModel::closeVoiceOverlay,
                onOpenSettings = {
                    viewModel.voiceEngine.refreshAvailability(settings)
                    showVoiceSettings = true
                },
                onOpenModels = {
                    viewModel.closeVoiceOverlay()
                    currentTab = OllaTab.MODELS
                },
                onRequestMicPermission = {
                    requestMicFor(VoiceCaptureMode.CONVERSATION)
                },
                onInstallTtsData = ::launchInstallTtsData
            )
        }

        if (showVoiceSettings) {
            VoiceSettingsSheet(
                settings = settings,
                voiceState = voiceState,
                onDismiss = { showVoiceSettings = false },
                onApply = viewModel::updateVoiceSettings,
                onPreviewEngineOrLang = viewModel::previewVoiceEngineOrLanguage,
                onTestVoice = viewModel::testVoice,
                onInstallTtsData = ::launchInstallTtsData
            )
        }
    }
}
