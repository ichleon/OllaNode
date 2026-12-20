package com.example.service

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.example.data.OllaNodeRepository
import com.example.data.local.OllaNodeDatabase
import com.example.data.local.ServerSettingsStore
import com.example.data.model.ServerRuntimeState
import com.example.data.model.ServerStatus
import com.example.engine.LlamaCppInferenceEngine
import com.example.engine.LocalInferenceEngine
import com.example.engine.ModelDownloadManager
import com.example.engine.NetworkInfoProvider
import com.example.server.OllamaHttpServer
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
    val repository = OllaNodeRepository(
        modelDao = database.localModelDao(),
        terminalDao = database.terminalDao(),
        snippetDao = database.promptSnippetDao(),
        logDao = database.requestLogDao()
    )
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
        runtimeStateProvider = { _runtimeState.value },
        onStatsChanged = { active, total ->
            _runtimeState.update { it.copy(activeRequests = active, totalRequests = total) }
        },
        onModelStateChanged = { refreshRuntimeSnapshot() }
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
                        bindAllInterfaces = s.bindAllInterfaces
                    )
                }
            }
        }
        refreshRuntimeSnapshot()
    }

    fun updateRuntimeState(transform: (ServerRuntimeState) -> ServerRuntimeState) {
        _runtimeState.update(transform)
    }

    fun refreshRuntimeSnapshot() {
        networkInfo.refresh()
        val (usedMb, totalMb) = networkInfo.readMemoryMb()
        val model = inferenceEngine.loadedModel.value
        val s = settingsStore.current
        _runtimeState.update {
            it.copy(
                port = s.port,
                bindAllInterfaces = s.bindAllInterfaces,
                loadedModelName = model?.name,
                loadedModelSizeBytes = model?.sizeBytes ?: 0L,
                ramUsedMb = usedMb,
                ramTotalMb = totalMb,
                isBatteryOptimizationIgnored = networkInfo.isBatteryOptimizationIgnored()
            )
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
}
