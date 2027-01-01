package com.example.service

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.example.data.OllaNodeRepository
import com.example.data.local.ArtifactStorage
import com.example.data.local.OllaNodeDatabase
import com.example.data.local.ServerSettingsStore
import com.example.data.model.ServerRuntimeState
import com.example.data.model.ServerStatus
import com.example.engine.LlamaCppInferenceEngine
import com.example.engine.LocalInferenceEngine
import com.example.engine.ModelDownloadManager
import com.example.engine.NetworkInfoProvider
import com.example.server.OllamaHttpServer
import com.example.tools.ToolRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database = OllaNodeDatabase.getInstance(appContext)
    val artifactStorage = ArtifactStorage(appContext)
    val repository = OllaNodeRepository(
        modelDao = database.localModelDao(),
        terminalDao = database.terminalDao(),
        snippetDao = database.promptSnippetDao(),
        logDao = database.requestLogDao(),
        artifactDao = database.artifactDao(),
        artifactStorage = artifactStorage
    )
    val toolRegistry = ToolRegistry(repository)
    val settingsStore = ServerSettingsStore(appContext)
    val inferenceEngine: LocalInferenceEngine = LlamaCppInferenceEngine(appContext)
    val downloadManager = ModelDownloadManager(appContext)
    val networkInfo = NetworkInfoProvider(appContext)

    private val _runtimeState = MutableStateFlow(ServerRuntimeState())
    val runtimeState: StateFlow<ServerRuntimeState> = _runtimeState.asStateFlow()

    val httpServer = OllamaHttpServer(
        repository = repository,
        settingsStore = settingsStore,
        engine = inferenceEngine,
        downloadManager = downloadManager,
        toolRegistry = toolRegistry,
        runtimeStateProvider = { _runtimeState.value },
        onStatsChanged = { active, total ->
            _runtimeState.update { it.copy(activeRequests = active, totalRequests = total) }
        },
        onModelStateChanged = { refreshRuntimeSnapshot() },
        onClientAccepted = { info ->
            _runtimeState.update { it.copy(lastClientInfo = info) }
        }
    )

    init {
        networkInfo.startObserving()
        appScope.launch {
            repository.seedDefaultSnippetsIfNeeded()
        }
        appScope.launch {
            networkInfo.snapshot.collect { snap ->
                _runtimeState.update {
                    it.copy(
                        localIp = snap.localIp,
                        allLocalIpv4s = snap.allLocalIpv4s,
                        networkDebugInfo = snap.debugSummary,
                        isWifiConnected = snap.isWifiConnected,
                        isVpnActive = snap.isVpnActive
                    )
                }
            }
        }
        appScope.launch {
            inferenceEngine.loadedModel.collect { model ->
                _runtimeState.update {
                    it.copy(
                        loadedModelName = model?.name,
                        loadedModelSizeBytes = model?.sizeBytes ?: 0L
                    )
                }
            }
        }
        appScope.launch {
            inferenceEngine.isNativeReady.collect { ready ->
                _runtimeState.update { it.copy(isNativeEngineReady = ready) }
            }
        }
        appScope.launch {
            settingsStore.settings.collect { s ->
                _runtimeState.update {
                    it.copy(
                        port = s.port,
                        bindAllInterfaces = s.bindAllInterfaces,
                        manualBindIp = s.manualBindIp
                    )
                }
            }
        }
        refreshRuntimeSnapshotAsync()
    }

    fun updateRuntimeState(transform: (ServerRuntimeState) -> ServerRuntimeState) {
        _runtimeState.update(transform)
    }

    fun refreshRuntimeSnapshotAsync() {
        appScope.launch {
            refreshRuntimeSnapshot()
        }
    }

    fun refreshRuntimeSnapshot() {
        networkInfo.refresh()
        val snap = networkInfo.snapshot.value
        val (usedMb, totalMb) = networkInfo.readMemoryMb()
        val model = inferenceEngine.loadedModel.value
        val s = settingsStore.current
        val localNetGranted = networkInfo.isLocalNetworkPermissionGranted()
        _runtimeState.update {
            it.copy(
                port = s.port,
                bindAllInterfaces = s.bindAllInterfaces,
                manualBindIp = s.manualBindIp,
                localIp = snap.localIp,
                allLocalIpv4s = snap.allLocalIpv4s,
                networkDebugInfo = snap.debugSummary,
                isWifiConnected = snap.isWifiConnected,
                isVpnActive = snap.isVpnActive,
                loadedModelName = model?.name,
                loadedModelSizeBytes = model?.sizeBytes ?: 0L,
                ramUsedMb = usedMb,
                ramTotalMb = totalMb,
                isBatteryOptimizationIgnored = networkInfo.isBatteryOptimizationIgnored(),
                isLocalNetworkPermissionGranted = localNetGranted
            )
        }
    }

    fun runConnectivityDiagnostics(onDone: (String) -> Unit = {}) {
        appScope.launch {
            refreshRuntimeSnapshot()
            val s = settingsStore.current
            val snap = networkInfo.snapshot.value
            val targetLanIp = s.manualBindIp.trim().ifBlank { snap.localIp }
            val loopRes = httpServer.selfCheckHost("127.0.0.1", s.port)
            val lanRes = if (s.bindAllInterfaces && targetLanIp != "127.0.0.1") {
                httpServer.selfCheckHost(targetLanIp, s.port)
            } else {
                null
            }
            val lanText = when {
                !s.bindAllInterfaces -> "Deaktiviert (nur 127.0.0.1)"
                targetLanIp == "127.0.0.1" -> "Keine WLAN-/Hotspot-IP gefunden"
                lanRes == null -> "Übersprungen"
                lanRes.isSuccess -> "OK (${lanRes.getOrNull()} ms)"
                else -> "Blockiert: ${lanRes.exceptionOrNull()?.message ?: "Timeout"}"
            }
            _runtimeState.update {
                it.copy(
                    localIp = snap.localIp,
                    manualBindIp = s.manualBindIp,
                    allLocalIpv4s = snap.allLocalIpv4s,
                    networkDebugInfo = snap.debugSummary,
                    isWifiConnected = snap.isWifiConnected,
                    isVpnActive = snap.isVpnActive,
                    boundEndpoint = httpServer.boundEndpoint ?: it.boundEndpoint,
                    localSelfCheckOk = loopRes.isSuccess,
                    lanSelfCheckResult = lanText
                )
            }
            val summary = when {
                !s.bindAllInterfaces -> "Nur lokal (127.0.0.1) aktiv — WLAN-Freigabe einschalten!"
                loopRes.isSuccess && lanRes?.isSuccess == true ->
                    "Selbsttest OK: $targetLanIp:${s.port} antwortet"
                else -> "Selbsttest: Loopback=${if (loopRes.isSuccess) "OK" else "FEHLER"}, LAN=$lanText"
            }
            onDone(summary)
        }
    }

    fun requestStartServer(context: Context = appContext) {
        settingsStore.setServerShouldRun(true)
        val intent = Intent(context, OllamaForegroundService::class.java).apply {
            action = OllamaForegroundService.ACTION_START
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun requestStopServer(context: Context = appContext) {
        settingsStore.setServerShouldRun(false)
        val intent = Intent(context, OllamaForegroundService::class.java).apply {
            action = OllamaForegroundService.ACTION_STOP
        }
        context.startService(intent)
    }

    fun requestRestartServer(context: Context = appContext) {
        if (_runtimeState.value.status == ServerStatus.RUNNING ||
            _runtimeState.value.status == ServerStatus.STARTING
        ) {
            val intent = Intent(context, OllamaForegroundService::class.java).apply {
                action = OllamaForegroundService.ACTION_RESTART
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }

    fun requestSyncLocks(context: Context = appContext) {
        if (_runtimeState.value.status == ServerStatus.RUNNING) {
            val intent = Intent(context, OllamaForegroundService::class.java).apply {
                action = OllamaForegroundService.ACTION_SYNC_LOCKS
            }
            context.startService(intent)
        }
    }

    fun requestStartModelDownload(
        tag: String,
        url: String,
        fileName: String,
        family: String,
        parameterSize: String,
        quantization: String,
        context: Context = appContext
    ) {
        val intent = Intent(context, ModelDownloadForegroundService::class.java).apply {
            action = ModelDownloadForegroundService.ACTION_START_DOWNLOAD
            putExtra(ModelDownloadForegroundService.EXTRA_TAG, tag)
            putExtra(ModelDownloadForegroundService.EXTRA_URL, url)
            putExtra(ModelDownloadForegroundService.EXTRA_FILE_NAME, fileName)
            putExtra(ModelDownloadForegroundService.EXTRA_FAMILY, family)
            putExtra(ModelDownloadForegroundService.EXTRA_PARAM_SIZE, parameterSize)
            putExtra(ModelDownloadForegroundService.EXTRA_QUANTIZATION, quantization)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun requestCancelModelDownload(tag: String, context: Context = appContext) {
        downloadManager.cancelDownload(tag, deletePartial = true)
        val intent = Intent(context, ModelDownloadForegroundService::class.java).apply {
            action = ModelDownloadForegroundService.ACTION_CANCEL_DOWNLOAD
            putExtra(ModelDownloadForegroundService.EXTRA_TAG, tag)
        }
        runCatching { context.startService(intent) }
    }
}
