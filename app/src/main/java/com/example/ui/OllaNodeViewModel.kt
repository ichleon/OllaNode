package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.OllaNodeApp
import com.example.data.local.LocalModelEntity
import com.example.data.local.PromptSnippetEntity
import com.example.data.local.RequestLogEntity
import com.example.data.local.TerminalEntryEntity
import com.example.data.model.CatalogModel
import com.example.data.model.DownloadProgress
import com.example.data.model.ServerRuntimeState
import com.example.data.model.ServerSettings
import com.example.data.model.ServerStatus
import com.example.engine.AndroidVoiceEngine
import com.example.engine.DownloadEvent
import com.example.engine.ModelDownloadManager
import com.example.engine.ParsedSlashCommand
import com.example.engine.SlashCommandParser
import com.example.engine.VoiceCaptureMode
import com.example.engine.VoicePhase
import com.example.engine.VoiceUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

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

    private val _streamingText = MutableStateFlow("")
    val streamingText: StateFlow<String> = _streamingText.asStateFlow()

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

    private var activeGenJob: Job? = null
    private var autoListenJob: Job? = null
    private var autoListenSuppressed = false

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

        if (isGenerating.value) return

        autoListenJob?.cancel()
        activeGenJob?.cancel()
        activeGenJob = viewModelScope.launch {
            val activeModel = loadedModel.value
            repository.addTerminalEntry(
                TerminalEntryEntity(role = "user", content = trimmed, modelName = activeModel?.name.orEmpty())
            )
            if (activeModel == null) {
                val msg = "Kein GGUF-Modell im RAM geladen. Wechsle zu „Modelle“, lade ein Modell herunter/importiere es und tippe auf „Laden“ — oder nutze /use <name>."
                repository.addTerminalEntry(
                    TerminalEntryEntity(role = "system", content = msg, isError = true)
                )
                if (fromVoiceConversation) {
                    voiceEngine.setThinking(false)
                    _lastVoiceReply.value = "Bitte lade zuerst ein GGUF-Modell."
                }
                return@launch
            }

            if (fromVoiceConversation) {
                autoListenSuppressed = false
                voiceEngine.setThinking(true, "Generiere lokale Antwort…")
            }
            _streamingText.value = ""
            val params = settingsStore.toGenerationParams()
            val accumulated = StringBuilder()
            var finalTokens = 0
            var finalDuration = 0L
            var finalTps = 0.0
            var errMsg: String? = null

            val started = System.currentTimeMillis()
            engine.generate(trimmed, params).collect { chunk ->
                if (chunk.errorMessage != null) {
                    errMsg = chunk.errorMessage
                }
                if (chunk.text.isNotEmpty()) {
                    accumulated.append(chunk.text)
                    _streamingText.value = accumulated.toString()
                }
                if (chunk.isDone) {
                    finalTokens = chunk.tokensGenerated
                    finalDuration = chunk.durationMs
                    finalTps = chunk.tokensPerSec
                }
            }

            // Record local terminal call in request logs too
            repository.recordLog(
                RequestLogEntity(
                    timestamp = System.currentTimeMillis(),
                    method = "POST",
                    path = if (fromVoiceConversation) "/voice/local" else "/terminal/local",
                    clientIp = "127.0.0.1",
                    statusCode = if (errMsg == null) 200 else 500,
                    latencyMs = (System.currentTimeMillis() - started).coerceAtLeast(1L),
                    modelName = activeModel.name,
                    tokensOut = finalTokens,
                    errorMessage = errMsg.orEmpty(),
                    requestPreview = trimmed.take(120)
                )
            )

            val output = accumulated.toString()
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
        }
    }

    fun stopGeneration() {
        autoListenSuppressed = true
        autoListenJob?.cancel()
        engine.stopGeneration()
        voiceEngine.setThinking(false)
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
