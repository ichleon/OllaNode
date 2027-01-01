package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.OllaNodeApp
import com.example.data.local.ArtifactEntity
import com.example.data.local.ArtifactStorage
import com.example.data.local.LocalModelEntity
import com.example.data.local.PromptSnippetEntity
import com.example.data.local.RequestLogEntity
import com.example.data.local.TerminalEntryEntity
import com.example.data.model.CatalogModel
import com.example.data.model.DownloadProgress
import com.example.data.model.ServerRuntimeState
import com.example.data.model.ServerSettings
import com.example.data.model.ServerStatus
import com.example.R
import com.example.engine.AndroidVoiceEngine
import com.example.engine.DownloadEvent
import com.example.engine.GeminiInferenceClient
import com.example.engine.GeminiStreamEvent
import com.example.engine.ModelDownloadManager
import com.example.engine.ParsedSlashCommand
import com.example.engine.RepetitionLoopDetector
import com.example.engine.RepetitionMatch
import com.example.engine.SlashCommandParser
import com.example.engine.VoiceCaptureMode
import com.example.engine.VoicePhase
import com.example.engine.VoiceUiState
import com.example.tools.ToolCallParser
import com.example.tools.ToolSource
import com.example.tools.WebScrapeResult
import com.example.tools.WebSearchResult
import com.example.ui.screens.ToolsHubSection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class RepetitionFailureState(
    val prompt: String,
    val stopsCount: Int,
    val reason: String
)

class OllaNodeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as OllaNodeApp
    private val container = app.container
    private val repository = container.repository
    private val settingsStore = container.settingsStore
    private val engine = container.inferenceEngine
    private val downloader = container.downloadManager
    val voiceEngine = AndroidVoiceEngine(app)

    val runtimeState: StateFlow<ServerRuntimeState> = container.runtimeState
    val settings: StateFlow<ServerSettings> = settingsStore.settings
    val isGenerating: StateFlow<Boolean> = engine.isGenerating
    val loadedModel: StateFlow<LocalModelEntity?> = engine.loadedModel
    val activeLoadPlan: StateFlow<com.example.engine.ModelLoadPlan?> = engine.activeLoadPlan
    val lastCrashNotice: StateFlow<String?> = engine.lastCrashNotice
    val activeDownloads: StateFlow<Map<String, DownloadProgress>> = downloader.activeDownloads
    val voiceState: StateFlow<VoiceUiState> = voiceEngine.state

    val models: StateFlow<List<LocalModelEntity>> = repository.models
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val terminalEntries: StateFlow<List<TerminalEntryEntity>> = repository.observeTerminal()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val snippets: StateFlow<List<PromptSnippetEntity>> = repository.snippets
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val requestLogs: StateFlow<List<RequestLogEntity>> = repository.observeLogs(300)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val artifacts: StateFlow<List<ArtifactEntity>> = repository.observeArtifacts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val toolRegistry = container.toolRegistry
    private val geminiClient by lazy { GeminiInferenceClient() }

    private val _streamingText = MutableStateFlow("")
    val streamingText: StateFlow<String> = _streamingText.asStateFlow()

    private val _isTerminalActive = MutableStateFlow(false)
    val isTerminalActive: StateFlow<Boolean> = _isTerminalActive.asStateFlow()

    private val _streamingGeminiText = MutableStateFlow("")
    val streamingGeminiText: StateFlow<String> = _streamingGeminiText.asStateFlow()

    private val _isGeminiActive = MutableStateFlow(false)
    val isGeminiActive: StateFlow<Boolean> = _isGeminiActive.asStateFlow()

    private val _activeGeminiModelName = MutableStateFlow(GeminiInferenceClient.PRIMARY_MODEL_NAME)
    val activeGeminiModelName: StateFlow<String> = _activeGeminiModelName.asStateFlow()

    private val _retryStatus = MutableStateFlow<String?>(null)
    val retryStatus: StateFlow<String?> = _retryStatus.asStateFlow()

    private val _repetitionFailure = MutableStateFlow<RepetitionFailureState?>(null)
    val repetitionFailure: StateFlow<RepetitionFailureState?> = _repetitionFailure.asStateFlow()

    private val _loadingModelId = MutableStateFlow<Long?>(null)
    val loadingModelId: StateFlow<Long?> = _loadingModelId.asStateFlow()

    private val _lastVoiceReply = MutableStateFlow("")
    val lastVoiceReply: StateFlow<String> = _lastVoiceReply.asStateFlow()

    private val _dictationTextEvents = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val dictationTextEvents: SharedFlow<String> = _dictationTextEvents.asSharedFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private val _exportEvents = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 4)
    val exportEvents: SharedFlow<Pair<String, String>> = _exportEvents.asSharedFlow()

    private val _requestedTab = MutableStateFlow<OllaTab?>(null)
    val requestedTab: StateFlow<OllaTab?> = _requestedTab.asStateFlow()

    private val _pendingSandboxCode = MutableStateFlow<String?>(null)
    val pendingSandboxCode: StateFlow<String?> = _pendingSandboxCode.asStateFlow()

    private val _pendingTerminalDraft = MutableStateFlow<String?>(null)
    val pendingTerminalDraft: StateFlow<String?> = _pendingTerminalDraft.asStateFlow()

    private val _requestedToolsSection = MutableStateFlow<ToolsHubSection?>(null)
    val requestedToolsSection: StateFlow<ToolsHubSection?> = _requestedToolsSection.asStateFlow()

    private var activeGenJob: Job? = null
    private var activeGeminiJob: Job? = null
    private var autoListenJob: Job? = null
    private var autoListenSuppressed = false
    @Volatile
    private var userStoppedGeneration = false

    init {
        voiceEngine.refreshAvailability(settingsStore.current)
        viewModelScope.launch {
            downloader.events.collect { event ->
                when (event) {
                    is DownloadEvent.Completed -> emitToast("${event.model.name} erfolgreich heruntergeladen")
                    is DownloadEvent.Failed -> {
                        val suffix = if (event.partialPreserved) " (Fortschritt gespeichert)" else ""
                        emitToast("${event.tag}: ${event.message}$suffix")
                    }
                    is DownloadEvent.Cancelled -> emitToast("Download abgebrochen")
                }
            }
        }
    }

    fun requestOpenTab(tab: OllaTab) {
        _requestedTab.value = tab
    }

    fun consumeRequestedTab() {
        _requestedTab.value = null
    }

    fun consumePendingSandboxCode() {
        _pendingSandboxCode.value = null
    }

    fun consumePendingTerminalDraft() {
        _pendingTerminalDraft.value = null
    }

    fun consumeRequestedToolsSection() {
        _requestedToolsSection.value = null
    }

    fun setToolsEnabledInTerminal(enabled: Boolean) {
        settingsStore.update { it.copy(toolsEnabledInTerminal = enabled) }
        emitToast(if (enabled) "Auto-Tools im Terminal aktiviert" else "Auto-Tools im Terminal deaktiviert")
    }

    fun setGeminiEnabled(enabled: Boolean) {
        settingsStore.update { it.copy(geminiEnabled = enabled) }
        emitToast(
            if (enabled) "Gemini aktiviert (Prompts gehen an Gemini API + lokal)"
            else "Gemini deaktiviert (nur lokales GGUF-Modell)"
        )
    }

    suspend fun searchWeb(query: String): Result<List<WebSearchResult>> =
        toolRegistry.webTools.searchWeb(query)

    suspend fun scrapeUrl(url: String): Result<WebScrapeResult> =
        toolRegistry.webTools.scrapeUrl(url, blockPrivateHosts = false)

    suspend fun saveArtifact(fileName: String, content: String, sourceTool: String): Result<ArtifactEntity> =
        runCatching { repository.saveArtifact(fileName, content, sourceTool) }

    suspend fun updateArtifact(id: Long, fileName: String, content: String): Result<ArtifactEntity?> =
        runCatching { repository.updateArtifactContent(id, fileName, content) }

    suspend fun readArtifact(artifact: ArtifactEntity): String =
        repository.readArtifactContent(artifact)

    fun deleteArtifact(id: Long) {
        viewModelScope.launch {
            val ok = repository.deleteArtifact(id)
            emitToast(if (ok) "Artefakt gelöscht" else "Konnte Artefakt nicht löschen")
        }
    }

    fun shareArtifact(artifact: ArtifactEntity) {
        viewModelScope.launch {
            val content = repository.readArtifactContent(artifact)
            _exportEvents.tryEmit(artifact.fileName to content)
        }
    }

    fun saveCodeBlockAsArtifact(language: String, code: String) {
        viewModelScope.launch {
            val ext = ArtifactStorage.extensionFromLanguage(language)
            val fileName = "snippet_${System.currentTimeMillis() % 100000}.$ext"
            saveArtifact(fileName, code, "terminal_code")
                .onSuccess { emitToast("Gespeichert: ${it.fileName}") }
                .onFailure { emitToast("Speichern fehlgeschlagen: ${it.message}") }
        }
    }

    fun openCodeInSandbox(language: String, code: String) {
        val ext = ArtifactStorage.extensionFromLanguage(language)
        val wrapped = com.example.tools.ToolRegistry.wrapCodeAsHtmlDocument(code, "preview.$ext")
        _pendingSandboxCode.value = wrapped
        _requestedTab.value = OllaTab.TOOLS
    }

    fun openArtifactsTab() {
        _requestedToolsSection.value = ToolsHubSection.ARTIFACTS
        _requestedTab.value = OllaTab.TOOLS
    }

    fun insertTextIntoTerminal(text: String) {
        _pendingTerminalDraft.value = text
        _requestedTab.value = OllaTab.TERMINAL
    }

    fun refreshSystemStatus() {
        container.refreshRuntimeSnapshotAsync()
    }

    fun runDiagnostics() {
        container.runConnectivityDiagnostics { summary ->
            emitToast(summary)
        }
    }

    fun startServer() {
        container.requestStartServer(app)
    }

    fun stopServer() {
        container.requestStopServer(app)
    }

    fun toggleServer() {
        when (runtimeState.value.status) {
            ServerStatus.RUNNING, ServerStatus.STARTING -> stopServer()
            ServerStatus.STOPPED, ServerStatus.ERROR -> startServer()
        }
    }

    fun enableLanBindingNow() {
        settingsStore.update { it.copy(bindAllInterfaces = true) }
        container.requestRestartServer(app)
        emitToast("WLAN-Freigabe aktiviert — Server neu gestartet")
    }

    fun applyServerConfig(port: Int, bindAll: Boolean, cors: Boolean, manualBindIp: String = "") {
        if (port !in 1024..65535) {
            emitToast("Port muss zwischen 1024 und 65535 liegen")
            return
        }
        val cleanIp = manualBindIp.trim()
        if (cleanIp.isNotEmpty() && !com.example.engine.NetworkInfoProvider.isValidIpv4Format(cleanIp)) {
            emitToast("Ungültige IPv4-Adresse (z. B. 192.168.178.42)")
            return
        }
        val prev = settingsStore.current
        val needsRestart = prev.port != port ||
            prev.bindAllInterfaces != bindAll ||
            prev.manualBindIp != cleanIp
        settingsStore.update {
            it.copy(
                port = port,
                bindAllInterfaces = bindAll,
                manualBindIp = cleanIp,
                corsAllowed = cors
            )
        }
        if (needsRestart) {
            container.requestRestartServer(app)
            emitToast("Konfiguration gespeichert — Server neu gestartet")
        } else {
            emitToast("Konfiguration gespeichert")
        }
    }

    fun setKeepAwake(enabled: Boolean) {
        settingsStore.update { it.copy(keepAwake = enabled) }
        container.requestSyncLocks(app)
    }

    fun setAutoStartOnBoot(enabled: Boolean) {
        settingsStore.update { it.copy(autoStartOnBoot = enabled) }
    }

    fun updateInferenceParams(
        temperature: Float,
        topP: Float,
        topK: Int,
        maxTokens: Int,
        contextSize: Int,
        threads: Int,
        systemPrompt: String
    ) {
        settingsStore.update {
            it.copy(
                temperature = temperature.coerceIn(0f, 2f),
                topP = topP.coerceIn(0.05f, 1f),
                topK = topK.coerceIn(1, 200),
                maxTokens = maxTokens.coerceIn(32, 4096),
                contextSize = contextSize.coerceIn(512, 8192),
                threads = threads.coerceIn(1, 12),
                systemPrompt = systemPrompt.trim()
            )
        }
        emitToast("Parameter gespeichert")
    }

    // --- Terminal ---

    fun sendTerminalInput(rawInput: String, fromVoiceConversation: Boolean = false) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return

        if (!fromVoiceConversation && SlashCommandParser.isSlashCommand(trimmed)) {
            handleSlashCommand(trimmed)
            return
        }

        if (isGenerating.value || _isTerminalActive.value || _isGeminiActive.value) return

        val useGemini = settingsStore.current.geminiEnabled && !fromVoiceConversation
        userStoppedGeneration = false
        _repetitionFailure.value = null
        _retryStatus.value = null
        autoListenJob?.cancel()
        activeGenJob?.cancel()
        activeGeminiJob?.cancel()
        activeGenJob = viewModelScope.launch {
            _isTerminalActive.value = true
            try {
                val activeModel = loadedModel.value
                val userEntryModel = when {
                    useGemini && activeModel != null -> "${activeModel.name} + Gemini"
                    useGemini -> "Gemini"
                    else -> activeModel?.name.orEmpty()
                }
                repository.addTerminalEntry(
                    TerminalEntryEntity(role = "user", content = trimmed, modelName = userEntryModel)
                )

                if (useGemini && !userStoppedGeneration) {
                    launchGeminiParallel(
                        prompt = trimmed,
                        systemPrompt = settingsStore.current.systemPrompt
                    )
                }

                if (activeModel == null) {
                    if (useGemini) {
                        repository.addTerminalEntry(
                            TerminalEntryEntity(
                                role = "system",
                                content = app.getString(R.string.terminal_gemini_no_local_hint),
                                isError = false
                            )
                        )
                    } else {
                        val msg = "Kein GGUF-Modell im RAM geladen. Wechsle zu „Modelle“, lade ein Modell herunter/importiere es und tippe auf „Laden“ — oder nutze /use <name>."
                        repository.addTerminalEntry(
                            TerminalEntryEntity(role = "system", content = msg, isError = true)
                        )
                        if (fromVoiceConversation) {
                            voiceEngine.setThinking(false)
                            _lastVoiceReply.value = "Bitte lade zuerst ein GGUF-Modell."
                        }
                    }
                    return@launch
                }

                if (fromVoiceConversation) {
                    autoListenSuppressed = false
                    voiceEngine.setThinking(true, "Generiere lokale Antwort…")
                }

                val toolsActive = settingsStore.current.toolsEnabledInTerminal && !fromVoiceConversation
                val baseParams = if (toolsActive) {
                    val base = settingsStore.toGenerationParams()
                    val addon = ToolCallParser.buildSystemPromptAddon(toolRegistry.definitions)
                    base.copy(systemPrompt = listOf(base.systemPrompt, addon).filter { it.isNotBlank() }.joinToString("\n"))
                } else {
                    settingsStore.toGenerationParams()
                }
                val allowedTools = toolRegistry.definitions.map { it.name }.toSet()

                var repetitionStops = 0
                var toolRounds = 0
                var currentPrompt = trimmed
                val accumulated = StringBuilder()
                var finalTokens = 0
                var finalDuration = 0L
                var finalTps = 0.0
                var errMsg: String? = null
                val overallStarted = System.currentTimeMillis()

                while (!userStoppedGeneration) {
                    accumulated.setLength(0)
                    _streamingText.value = ""
                    finalTokens = 0
                    finalDuration = 0L
                    finalTps = 0.0
                    errMsg = null

                    val attemptParams = if (repetitionStops == 0) {
                        baseParams
                    } else {
                        baseParams.copy(
                            temperature = (baseParams.temperature + 0.15f * repetitionStops).coerceIn(0f, 2.0f),
                            topP = (baseParams.topP + 0.03f * repetitionStops).coerceIn(0.05f, 1.0f)
                        )
                    }

                    val attemptStarted = System.currentTimeMillis()
                    var loopMatch: RepetitionMatch? = null
                    var charsSinceCheck = 0

                    engine.generate(currentPrompt, attemptParams)
                        .takeWhile { chunk ->
                            if (userStoppedGeneration) return@takeWhile false
                            if (chunk.errorMessage != null) {
                                errMsg = chunk.errorMessage
                            }
                            if (chunk.text.isNotEmpty()) {
                                accumulated.append(chunk.text)
                                charsSinceCheck += chunk.text.length
                                if (accumulated.length >= 24 && charsSinceCheck >= 6) {
                                    charsSinceCheck = 0
                                    val found = RepetitionLoopDetector.detect(accumulated.toString())
                                    if (found != null) {
                                        loopMatch = found
                                        _streamingText.value = ""
                                        engine.stopGeneration()
                                        return@takeWhile false
                                    }
                                }
                                _streamingText.value = accumulated.toString()
                            }
                            if (chunk.isDone) {
                                finalTokens = chunk.tokensGenerated
                                finalDuration = chunk.durationMs
                                finalTps = chunk.tokensPerSec
                            }
                            true
                        }
                        .collect()

                    if (loopMatch == null && !userStoppedGeneration && accumulated.length >= 24) {
                        loopMatch = RepetitionLoopDetector.detect(accumulated.toString())
                    }

                    if (userStoppedGeneration) {
                        break
                    }

                    val detected = loopMatch
                    if (detected != null) {
                        repetitionStops++
                        accumulated.setLength(0)
                        _streamingText.value = ""

                        repository.recordLog(
                            RequestLogEntity(
                                timestamp = System.currentTimeMillis(),
                                method = "POST",
                                path = if (fromVoiceConversation) "/voice/local" else "/terminal/local",
                                clientIp = "127.0.0.1",
                                statusCode = 409,
                                latencyMs = (System.currentTimeMillis() - attemptStarted).coerceAtLeast(1L),
                                modelName = activeModel.name,
                                tokensOut = finalTokens,
                                errorMessage = "Wiederholungsschleife ($repetitionStops/$MAX_REPETITION_STOPS): ${detected.reason}",
                                requestPreview = trimmed.take(120)
                            )
                        )

                        if (repetitionStops >= MAX_REPETITION_STOPS) {
                            val failMsg = "${app.getString(R.string.terminal_loop_failed_title)}. ${app.getString(R.string.terminal_loop_failed_body)}"
                            repository.addTerminalEntry(
                                TerminalEntryEntity(
                                    role = "system",
                                    content = failMsg,
                                    modelName = activeModel.name,
                                    isError = true
                                )
                            )
                            _repetitionFailure.value = RepetitionFailureState(
                                prompt = trimmed,
                                stopsCount = repetitionStops,
                                reason = detected.reason
                            )
                            if (fromVoiceConversation) {
                                voiceEngine.setThinking(false)
                                _lastVoiceReply.value = failMsg
                            }
                            return@launch
                        }

                        val nextAttempt = repetitionStops + 1
                        val statusMsg = app.getString(R.string.terminal_loop_retrying, nextAttempt, MAX_REPETITION_STOPS)
                        _retryStatus.value = statusMsg
                        if (fromVoiceConversation) {
                            voiceEngine.setThinking(true, statusMsg)
                        }
                        delay(RETRY_SETTLE_DELAY_MS)
                        continue
                    }

                    // Check for optional tool call when enabled
                    if (toolsActive && toolRounds < MAX_TOOL_ROUNDS) {
                        val toolCall = ToolCallParser.parseFirstToolCall(
                            rawOutput = accumulated.toString(),
                            allowedNames = allowedTools,
                            source = ToolSource.TERMINAL
                        )
                        if (toolCall != null) {
                            toolRounds++
                            _streamingText.value = ""
                            _retryStatus.value = "Führe Tool aus: ${toolCall.name}…"
                            val toolResult = toolRegistry.execute(toolCall)
                            _retryStatus.value = null
                            val toolLogContent = buildString {
                                append("Tool: ${toolResult.toolName} · ${toolResult.summary}")
                                if (toolResult.artifact != null) {
                                    append("\nArtefakt: ${toolResult.artifact.fileName}")
                                }
                            }
                            repository.addTerminalEntry(
                                TerminalEntryEntity(
                                    role = "tool",
                                    content = toolLogContent,
                                    modelName = toolResult.toolName,
                                    durationMs = toolResult.durationMs,
                                    isError = !toolResult.success
                                )
                            )
                            currentPrompt = buildString {
                                appendLine("Ursprüngliche Anfrage: $trimmed")
                                appendLine()
                                appendLine("[TOOL_RESULT ${toolResult.toolName}]:")
                                appendLine(toolResult.outputText.take(4000))
                                appendLine()
                                append("Nutze dieses Ergebnis und antworte jetzt klar auf Deutsch in Markdown. Wenn du noch ein weiteres Werkzeug brauchst (z. B. create_artifact), rufe es jetzt auf.")
                            }
                            continue
                        }
                    }

                    // Attempt finished cleanly without a repetition loop or tool call
                    _retryStatus.value = null
                    break
                }

                if (userStoppedGeneration && accumulated.isEmpty()) {
                    return@launch
                }

                // Record local terminal call in request logs too
                repository.recordLog(
                    RequestLogEntity(
                        timestamp = System.currentTimeMillis(),
                        method = "POST",
                        path = if (fromVoiceConversation) "/voice/local" else "/terminal/local",
                        clientIp = "127.0.0.1",
                        statusCode = if (errMsg == null) 200 else 500,
                        latencyMs = (System.currentTimeMillis() - overallStarted).coerceAtLeast(1L),
                        modelName = activeModel.name,
                        tokensOut = finalTokens,
                        errorMessage = errMsg.orEmpty(),
                        requestPreview = trimmed.take(120)
                    )
                )

                val output = ToolCallParser.stripToolCallMarkup(accumulated.toString()).ifBlank { accumulated.toString() }
                val finalContent = if (output.isNotBlank()) output else (errMsg ?: "(Keine Ausgabe)")
                _streamingText.value = ""
                val savedId = repository.addTerminalEntry(
                    TerminalEntryEntity(
                        role = "assistant",
                        content = finalContent,
                        modelName = activeModel.name,
                        tokensGenerated = finalTokens,
                        durationMs = finalDuration,
                        tokensPerSec = finalTps,
                        isError = errMsg != null && output.isBlank()
                    )
                )

                if (repetitionStops > 0 && output.isNotBlank()) {
                    emitToast("Antwort nach automatischem Neustart erstellt")
                }

                if (fromVoiceConversation) {
                    _lastVoiceReply.value = finalContent
                    voiceEngine.setThinking(false)
                    val currentSettings = settingsStore.current
                    val shouldSpeak = output.isNotBlank() && !autoListenSuppressed
                    if (shouldSpeak && voiceState.value.isOverlayOpen) {
                        voiceEngine.speak(
                            rawText = output,
                            settings = currentSettings,
                            entryId = savedId
                        ) { interruptedOrError ->
                            if (!interruptedOrError &&
                                !autoListenSuppressed &&
                                settingsStore.current.voiceAutoListen &&
                                voiceState.value.isOverlayOpen
                            ) {
                                scheduleAutoListen()
                            }
                        }
                    }
                } else if (settingsStore.current.voiceSpeakTerminalReplies && output.isNotBlank()) {
                    voiceEngine.speak(
                        rawText = output,
                        settings = settingsStore.current,
                        entryId = savedId
                    )
                }
            } finally {
                _streamingText.value = ""
                _retryStatus.value = null
                _isTerminalActive.value = false
            }
        }
    }

    private fun launchGeminiParallel(prompt: String, systemPrompt: String) {
        activeGeminiJob = viewModelScope.launch {
            _isGeminiActive.value = true
            _streamingGeminiText.value = ""
            _activeGeminiModelName.value = GeminiInferenceClient.PRIMARY_MODEL_NAME
            val buffer = StringBuilder()
            try {
                geminiClient.streamGenerate(prompt = prompt, systemPrompt = systemPrompt).collect { event ->
                    when (event) {
                        is GeminiStreamEvent.Started -> {
                            _activeGeminiModelName.value = event.modelName
                            buffer.setLength(0)
                            _streamingGeminiText.value = ""
                        }
                        is GeminiStreamEvent.Delta -> {
                            _activeGeminiModelName.value = event.modelName
                            buffer.append(event.text)
                            _streamingGeminiText.value = buffer.toString()
                        }
                        is GeminiStreamEvent.Done -> {
                            _activeGeminiModelName.value = event.modelName
                            _streamingGeminiText.value = ""
                            repository.addTerminalEntry(
                                TerminalEntryEntity(
                                    role = "assistant",
                                    content = event.fullText,
                                    modelName = "Gemini · ${event.modelName}",
                                    durationMs = event.durationMs,
                                    isError = false
                                )
                            )
                            repository.recordLog(
                                RequestLogEntity(
                                    timestamp = System.currentTimeMillis(),
                                    method = "POST",
                                    path = "/terminal/gemini",
                                    clientIp = "cloud",
                                    statusCode = 200,
                                    latencyMs = event.durationMs,
                                    modelName = event.modelName,
                                    requestPreview = prompt.take(120)
                                )
                            )
                        }
                        is GeminiStreamEvent.Error -> {
                            _streamingGeminiText.value = ""
                            repository.addTerminalEntry(
                                TerminalEntryEntity(
                                    role = "assistant",
                                    content = event.message,
                                    modelName = "Gemini · ${event.modelName}",
                                    isError = true
                                )
                            )
                            repository.recordLog(
                                RequestLogEntity(
                                    timestamp = System.currentTimeMillis(),
                                    method = "POST",
                                    path = "/terminal/gemini",
                                    clientIp = "cloud",
                                    statusCode = 500,
                                    latencyMs = 1L,
                                    modelName = event.modelName,
                                    errorMessage = event.message,
                                    requestPreview = prompt.take(120)
                                )
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _streamingGeminiText.value = ""
                _isGeminiActive.value = false
            }
        }
    }

    fun clearRepetitionFailure() {
        _repetitionFailure.value = null
    }

    fun stopGeneration() {
        userStoppedGeneration = true
        autoListenSuppressed = true
        autoListenJob?.cancel()
        _retryStatus.value = null
        engine.stopGeneration()
        activeGenJob?.cancel()
        activeGeminiJob?.cancel()
        _streamingText.value = ""
        _streamingGeminiText.value = ""
        _isTerminalActive.value = false
        _isGeminiActive.value = false
        voiceEngine.setThinking(false)
    }

    companion object {
        const val MAX_REPETITION_STOPS = 3
        const val MAX_TOOL_ROUNDS = 3
        private const val RETRY_SETTLE_DELAY_MS = 400L
    }

    // --- Voice & Speech ---

    fun openVoiceOverlay(hasMicPermission: Boolean) {
        autoListenSuppressed = false
        voiceEngine.refreshAvailability(settingsStore.current)
        voiceEngine.setOverlayOpen(true)
        voiceEngine.setMicPermissionNeeded(!hasMicPermission)
        if (hasMicPermission && loadedModel.value != null && !isGenerating.value) {
            startVoiceConversationListening()
        }
    }

    fun closeVoiceOverlay() {
        autoListenSuppressed = true
        autoListenJob?.cancel()
        voiceEngine.stopListening()
        voiceEngine.stopSpeaking()
        voiceEngine.setOverlayOpen(false)
    }

    fun onMicPermissionChanged(granted: Boolean, startMode: VoiceCaptureMode) {
        voiceEngine.setMicPermissionNeeded(!granted)
        if (!granted) {
            emitToast("Mikrofon-Berechtigung wurde verweigert")
            return
        }
        when (startMode) {
            VoiceCaptureMode.DICTATION -> startDictation()
            VoiceCaptureMode.CONVERSATION -> startVoiceConversationListening()
            VoiceCaptureMode.NONE -> Unit
        }
    }

    fun startDictation() {
        autoListenSuppressed = true
        autoListenJob?.cancel()
        voiceEngine.stopSpeaking()
        voiceEngine.startListening(
            settings = settingsStore.current,
            mode = VoiceCaptureMode.DICTATION,
            onPartial = { text -> _dictationTextEvents.tryEmit(text) },
            onFinal = { text -> _dictationTextEvents.tryEmit(text) },
            onError = { msg, _ -> emitToast(msg) }
        )
    }

    fun stopDictation() {
        voiceEngine.stopListening()
    }

    fun startVoiceConversationListening() {
        autoListenSuppressed = false
        autoListenJob?.cancel()
        if (loadedModel.value == null) {
            emitToast("Bitte lade zuerst ein GGUF-Modell")
            return
        }
        if (isGenerating.value) {
            stopGeneration()
        }
        voiceEngine.startListening(
            settings = settingsStore.current,
            mode = VoiceCaptureMode.CONVERSATION,
            onPartial = { /* live partial shown directly via voiceState.partialTranscript */ },
            onFinal = { utterance ->
                sendTerminalInput(utterance, fromVoiceConversation = true)
            },
            onError = { _, _ -> /* shown directly in VoiceOverlay */ }
        )
    }

    fun onVoiceOrbClicked(hasMicPermission: Boolean) {
        if (!hasMicPermission) {
            voiceEngine.setMicPermissionNeeded(true)
            return
        }
        when (voiceState.value.phase) {
            VoicePhase.LISTENING -> {
                autoListenSuppressed = true
                autoListenJob?.cancel()
                voiceEngine.stopListening()
            }
            VoicePhase.THINKING -> {
                stopGeneration()
            }
            VoicePhase.SPEAKING -> {
                // Barge-in: interrupt TTS immediately and start listening again
                autoListenJob?.cancel()
                voiceEngine.stopSpeaking()
                startVoiceConversationListening()
            }
            VoicePhase.IDLE, VoicePhase.ERROR -> {
                startVoiceConversationListening()
            }
        }
    }

    fun stopAllVoiceActivity() {
        autoListenSuppressed = true
        autoListenJob?.cancel()
        voiceEngine.stopListening()
        voiceEngine.stopSpeaking()
        if (isGenerating.value) {
            engine.stopGeneration()
            voiceEngine.setThinking(false)
        }
    }

    fun toggleSpeakEntry(entry: TerminalEntryEntity) {
        if (voiceState.value.speakingEntryId == entry.id && voiceState.value.phase == VoicePhase.SPEAKING) {
            voiceEngine.stopSpeaking()
        } else {
            voiceEngine.speak(
                rawText = entry.content,
                settings = settingsStore.current,
                entryId = entry.id
            )
        }
    }

    fun setVoiceSpeakTerminalReplies(enabled: Boolean) {
        settingsStore.update { it.copy(voiceSpeakTerminalReplies = enabled) }
    }

    fun updateVoiceSettings(updated: ServerSettings) {
        val prev = settingsStore.current
        settingsStore.update {
            it.copy(
                voiceLanguageTag = updated.voiceLanguageTag,
                voiceEnginePackage = updated.voiceEnginePackage,
                voiceTtsName = updated.voiceTtsName,
                voiceSpeechRate = updated.voiceSpeechRate.coerceIn(0.6f, 1.6f),
                voiceSpeechPitch = updated.voiceSpeechPitch.coerceIn(0.7f, 1.4f),
                voicePreferOfflineStt = updated.voicePreferOfflineStt,
                voiceAutoListen = updated.voiceAutoListen,
                voiceSpeakTerminalReplies = updated.voiceSpeakTerminalReplies
            )
        }
        val engineChanged = prev.voiceEnginePackage != updated.voiceEnginePackage
        voiceEngine.ensureTtsInitialized(settingsStore.current, forceReload = engineChanged)
        emitToast("Spracheinstellungen gespeichert")
    }

    fun previewVoiceEngineOrLanguage(enginePackage: String, languageTag: String) {
        val preview = settingsStore.current.copy(
            voiceEnginePackage = enginePackage,
            voiceLanguageTag = languageTag
        )
        val force = voiceState.value.activeEnginePackage != enginePackage
        voiceEngine.ensureTtsInitialized(preview, forceReload = force)
    }

    fun testVoice(draftSettings: ServerSettings) {
        val sample = when (draftSettings.voiceLanguageTag.lowercase().take(2)) {
            "en" -> "Hello! Local voice output on OllaNode is working properly."
            "fr" -> "Bonjour ! La synthèse vocale locale d'OllaNode fonctionne."
            "es" -> "¡Hola! La salida de voz local en OllaNode funciona correctamente."
            else -> "Hallo! Die lokale Sprachausgabe in OllaNode funktioniert einwandfrei."
        }
        voiceEngine.speak(rawText = sample, settings = draftSettings)
    }

    fun openInstallTtsDataIntent(): Intent = voiceEngine.buildInstallTtsDataIntent()

    private fun scheduleAutoListen() {
        autoListenJob?.cancel()
        autoListenJob = viewModelScope.launch {
            delay(350L)
            if (!autoListenSuppressed &&
                settingsStore.current.voiceAutoListen &&
                voiceState.value.isOverlayOpen &&
                !isGenerating.value &&
                voiceState.value.phase == VoicePhase.IDLE
            ) {
                startVoiceConversationListening()
            }
        }
    }

    override fun onCleared() {
        autoListenJob?.cancel()
        voiceEngine.shutdown()
        super.onCleared()
    }

    private fun handleSlashCommand(raw: String) {
        viewModelScope.launch {
            repository.addTerminalEntry(TerminalEntryEntity(role = "command", content = raw))
            when (val cmd = SlashCommandParser.parse(raw)) {
                is ParsedSlashCommand.Help -> {
                    val lines = buildString {
                        appendLine("Verfügbare Slash-Befehle:")
                        appendLine("  /models              Installierte GGUF-Modelle anzeigen")
                        appendLine("  /use <name>          Modell in den RAM laden")
                        appendLine("  /sys <text>          System-Prompt setzen")
                        appendLine("  /temp <0.0-2.0>      Temperature anpassen")
                        appendLine("  /params              Aktive Parameter anzeigen")
                        appendLine("  /save Titel | Text   Snippet speichern")
                        appendLine("  /status              Server-, RAM- & Lock-Status")
                        appendLine("  /export              Verlauf als Markdown teilen")
                        appendLine("  /clear               Terminal-Verlauf leeren")
                    }.trimEnd()
                    addSystemMsg(lines)
                }

                is ParsedSlashCommand.ListModels -> {
                    val list = repository.getAllModels()
                    if (list.isEmpty()) {
                        addSystemMsg("Keine Modelle installiert. Öffne den Tab „Modelle“ zum Herunterladen oder Importieren.")
                    } else {
                        val activeId = loadedModel.value?.id
                        val text = buildString {
                            appendLine("Installierte Modelle (${list.size}):")
                            list.forEach { m ->
                                val mark = if (m.id == activeId) "● [IM RAM]" else "○"
                                appendLine("  $mark ${m.name}  (${formatBytes(m.sizeBytes)}, ${m.quantization})")
                            }
                        }.trimEnd()
                        addSystemMsg(text)
                    }
                }

                is ParsedSlashCommand.UseModel -> {
                    val target = repository.getAllModels().firstOrNull {
                        it.name.equals(cmd.modelQuery, ignoreCase = true) ||
                            it.name.contains(cmd.modelQuery, ignoreCase = true)
                    }
                    if (target == null) {
                        addSystemMsg("Modell „${cmd.modelQuery}“ nicht gefunden. Nutze /models.", isError = true)
                    } else {
                        loadModel(target)
                        addSystemMsg("Lade „${target.name}“ in den Arbeitsspeicher…")
                    }
                }

                is ParsedSlashCommand.SetSystemPrompt -> {
                    settingsStore.update { it.copy(systemPrompt = cmd.prompt) }
                    addSystemMsg("System-Prompt aktualisiert:\n${cmd.prompt}")
                }

                is ParsedSlashCommand.SetTemperature -> {
                    settingsStore.update { it.copy(temperature = cmd.value) }
                    addSystemMsg("Temperature auf ${"%.2f".format(cmd.value)} gesetzt.")
                }

                is ParsedSlashCommand.ShowParams -> {
                    val s = settingsStore.current
                    addSystemMsg(
                        """
                        Aktive Parameter:
                          temperature : ${"%.2f".format(s.temperature)}
                          top_p       : ${"%.2f".format(s.topP)}
                          top_k       : ${s.topK}
                          max_tokens  : ${s.maxTokens}
                          context     : ${s.contextSize}
                          threads     : ${s.threads}
                          system      : ${s.systemPrompt.take(120)}
                        """.trimIndent()
                    )
                }

                is ParsedSlashCommand.SaveSnippet -> {
                    repository.addSnippet(PromptSnippetEntity(title = cmd.title, content = cmd.content))
                    addSystemMsg("Snippet „${cmd.title}“ gespeichert.")
                }

                is ParsedSlashCommand.Status -> {
                    container.refreshRuntimeSnapshot()
                    val st = runtimeState.value
                    addSystemMsg(
                        """
                        OllaNode Status:
                          Server      : ${st.status.name} (${st.baseUrl})
                          Uptime      : ${formatDuration(st.uptimeSeconds)}
                          Requests    : ${st.totalRequests} (aktiv: ${st.activeRequests})
                          Modell      : ${st.loadedModelName ?: "keines geladen"}
                          RAM         : ${st.ramUsedMb} / ${st.ramTotalMb} MB
                          WakeLock    : ${if (st.wakeLockActive) "AKTIV" else "AUS"}
                          Akku-Opt.   : ${if (st.isBatteryOptimizationIgnored) "Ausgenommen (OK)" else "Aktiv (Warnung)"}
                        """.trimIndent()
                    )
                }

                is ParsedSlashCommand.Export -> exportTerminalMarkdown()
                is ParsedSlashCommand.Clear -> {
                    repository.clearTerminal()
                    emitToast("Terminal geleert")
                }
                is ParsedSlashCommand.Unknown -> addSystemMsg(cmd.error, isError = true)
            }
        }
    }

    private suspend fun addSystemMsg(text: String, isError: Boolean = false) {
        repository.addTerminalEntry(
            TerminalEntryEntity(role = "system", content = text, isError = isError)
        )
    }

    fun clearTerminal() {
        viewModelScope.launch {
            repository.clearTerminal()
            emitToast("Terminal geleert")
        }
    }

    fun exportTerminalMarkdown() {
        viewModelScope.launch {
            val entries = repository.getTerminalHistory()
            if (entries.isEmpty()) {
                emitToast("Keine Einträge zum Exportieren")
                return@launch
            }
            val md = buildString {
                appendLine("# OllaNode Terminal Export")
                appendLine()
                entries.forEach { e ->
                    when (e.role) {
                        "user" -> appendLine("**> User**\n\n${e.content}\n")
                        "assistant" -> appendLine("**${e.modelName.ifBlank { "Assistant" }}** (${"%.1f".format(e.tokensPerSec)} tok/s)\n\n${e.content}\n")
                        "command" -> appendLine("`${e.content}`\n")
                        else -> appendLine("> ${e.content}\n")
                    }
                    appendLine("---")
                    appendLine()
                }
            }
            _exportEvents.tryEmit("OllaNode Terminal Export" to md)
        }
    }

    // --- Snippets ---

    fun addSnippet(title: String, alias: String, content: String) {
        if (title.isBlank() || content.isBlank()) return
        viewModelScope.launch {
            repository.addSnippet(
                PromptSnippetEntity(
                    title = title.trim(),
                    commandAlias = alias.trim(),
                    content = content.trim()
                )
            )
            emitToast("Snippet gespeichert")
        }
    }

    fun deleteSnippet(id: Long) {
        viewModelScope.launch {
            repository.deleteSnippet(id)
        }
    }

    // --- Models ---

    fun availableStorageBytes(): Long = downloader.availableStorageBytes()
    fun usedStorageBytes(): Long = downloader.usedStorageBytes()
    fun readMemorySnapshot(): com.example.engine.MemorySnapshot =
        com.example.engine.MemoryBudgetPlanner.readSnapshot(app)

    fun dismissCrashNotice() {
        engine.dismissCrashNotice()
    }

    fun downloadCatalogModel(model: CatalogModel) {
        if (downloader.isDownloading(model.tag)) {
            emitToast("Download für ${model.tag} läuft bereits")
            return
        }
        container.requestStartModelDownload(
            tag = model.tag,
            url = model.downloadUrl,
            fileName = model.fileName,
            family = model.family,
            parameterSize = model.parameterSize,
            quantization = model.quantization,
            context = app
        )
        emitToast("Hintergrund-Download gestartet: ${model.tag}")
    }

    fun downloadCustomUrl(tag: String, url: String) {
        val cleanTag = tag.trim()
        val cleanUrl = url.trim()
        if (cleanTag.isBlank() || cleanUrl.isBlank()) {
            emitToast("Tag und .gguf-URL erforderlich")
            return
        }
        if (downloader.isDownloading(cleanTag)) {
            emitToast("Download für $cleanTag läuft bereits")
            return
        }
        val fileName = cleanUrl.substringAfterLast('/').substringBefore('?').ifBlank { "${cleanTag.replace(':', '-')}.gguf" }
        container.requestStartModelDownload(
            tag = cleanTag,
            url = cleanUrl,
            fileName = fileName,
            family = ModelDownloadManager.inferFamily(fileName),
            parameterSize = ModelDownloadManager.inferParamSize(fileName),
            quantization = ModelDownloadManager.inferQuantization(fileName),
            context = app
        )
        emitToast("Hintergrund-Download gestartet: $cleanTag")
    }

    fun cancelDownload(tag: String) {
        container.requestCancelModelDownload(tag, app)
    }

    fun importSafModel(uri: Uri) {
        runCatching {
            app.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        viewModelScope.launch {
            val res = downloader.importFromSafUri(uri)
            res.onSuccess { entity ->
                repository.upsertModel(entity)
                emitToast("${entity.name} importiert")
            }.onFailure { err ->
                emitToast("Import fehlgeschlagen: ${err.message}")
            }
        }
    }

    fun loadModel(model: LocalModelEntity) {
        if (_loadingModelId.value != null) return
        viewModelScope.launch {
            _loadingModelId.value = model.id
            val res = engine.loadModel(model, settingsStore.current.contextSize)
            _loadingModelId.value = null
            res.onSuccess {
                repository.markLoadedModel(model.id)
                container.refreshRuntimeSnapshot()
                val plan = engine.activeLoadPlan.value
                val modeMsg = if (plan != null) {
                    "${model.name} geladen · ${plan.shortLabel}"
                } else {
                    "${model.name} geladen"
                }
                emitToast(modeMsg)
            }.onFailure { err ->
                emitToast("Fehler beim Laden: ${err.message}")
            }
        }
    }

    fun unloadModel() {
        viewModelScope.launch {
            engine.unloadModel()
            repository.clearLoadedModelFlags()
            container.refreshRuntimeSnapshot()
            emitToast("Modell entladen")
        }
    }

    fun deleteModel(model: LocalModelEntity) {
        viewModelScope.launch {
            if (loadedModel.value?.id == model.id) {
                engine.unloadModel()
            }
            downloader.deleteModelFile(model)
            repository.deleteModel(model.id)
            container.refreshRuntimeSnapshot()
            emitToast("${model.name} gelöscht")
        }
    }

    // --- Logs ---

    fun clearLogs() {
        viewModelScope.launch {
            repository.clearLogs()
            emitToast("Logs geleert")
        }
    }

    fun exportLogsText() {
        viewModelScope.launch {
            val logs = repository.getRecentLogs(200)
            if (logs.isEmpty()) {
                emitToast("Keine Logs zum Teilen")
                return@launch
            }
            val txt = logs.joinToString("\n") { l ->
                "${formatClock(l.timestamp)} | ${l.method} ${l.path} | ${l.statusCode} | ${l.latencyMs}ms | ${l.clientIp} ${l.errorMessage}"
            }
            _exportEvents.tryEmit("OllaNode Server Logs" to txt)
        }
    }

    fun emitToast(message: String) {
        _snackbarEvents.tryEmit(message)
    }
}
