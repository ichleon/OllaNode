package com.example.engine

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.data.model.ServerSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale
import java.util.UUID

enum class VoicePhase {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    ERROR
}

enum class VoiceCaptureMode {
    NONE,
    DICTATION,
    CONVERSATION
}

data class VoiceEngineOption(
    val packageName: String,
    val label: String
)

data class VoiceProfileOption(
    val name: String,
    val displayLabel: String,
    val localeTag: String,
    val isOffline: Boolean,
    val quality: Int
)

data class VoiceUiState(
    val isOverlayOpen: Boolean = false,
    val phase: VoicePhase = VoicePhase.IDLE,
    val captureMode: VoiceCaptureMode = VoiceCaptureMode.NONE,
    val partialTranscript: String = "",
    val lastUserUtterance: String = "",
    val rmsLevel: Float = 0f,
    val speakingEntryId: Long? = null,
    val isTtsReady: Boolean = false,
    val isSttAvailable: Boolean = false,
    val statusText: String = "",
    val errorText: String? = null,
    val needsMicPermission: Boolean = false,
    val needsOfflinePackHint: Boolean = false,
    val availableEngines: List<VoiceEngineOption> = emptyList(),
    val availableVoices: List<VoiceProfileOption> = emptyList(),
    val activeEnginePackage: String = ""
)

class AndroidVoiceEngine(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var initializedEnginePackage: String? = null
    private var activeTtsUtteranceId: String? = null
    private var onTtsDoneCallback: ((String, Boolean) -> Unit)? = null
    private var onPartialCallback: ((String) -> Unit)? = null
    private var onFinalCallback: ((String) -> Unit)? = null
    private var onErrorCallback: ((String, Boolean) -> Unit)? = null

    private val _state = MutableStateFlow(
        VoiceUiState(isSttAvailable = checkSttAvailable())
    )
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    private fun checkSttAvailable(): Boolean = runCatching {
        SpeechRecognizer.isRecognitionAvailable(appContext)
    }.getOrDefault(false)

    fun refreshAvailability(settings: ServerSettings) {
        val sttOk = checkSttAvailable()
        _state.update { it.copy(isSttAvailable = sttOk) }
        ensureTtsInitialized(settings)
    }

    fun ensureTtsInitialized(settings: ServerSettings, forceReload: Boolean = false) {
        mainHandler.post {
            val desiredPkg = settings.voiceEnginePackage.trim()
            if (!forceReload && tts != null && initializedEnginePackage == desiredPkg) {
                refreshVoiceLists(settings.voiceLanguageTag)
                return@post
            }
            runCatching { tts?.stop() }
            runCatching { tts?.shutdown() }
            tts = null
            initializedEnginePackage = desiredPkg
            _state.update { it.copy(isTtsReady = false, activeEnginePackage = desiredPkg) }

            val listener = TextToSpeech.OnInitListener { status ->
                mainHandler.post {
                    if (status == TextToSpeech.SUCCESS) {
                        attachUtteranceListener()
                        _state.update { it.copy(isTtsReady = true) }
                        applyTtsConfig(settings)
                        refreshVoiceLists(settings.voiceLanguageTag)
                    } else {
                        _state.update {
                            it.copy(
                                isTtsReady = false,
                                errorText = "TTS-Engine konnte nicht gestartet werden."
                            )
                        }
                    }
                }
            }
            tts = runCatching {
                if (desiredPkg.isNotBlank()) {
                    TextToSpeech(appContext, listener, desiredPkg)
                } else {
                    TextToSpeech(appContext, listener)
                }
            }.getOrNull()
        }
    }

    private fun attachUtteranceListener() {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                // State already transitions to SPEAKING when speak() succeeds
            }

            override fun onDone(utteranceId: String?) {
                mainHandler.post {
                    val id = utteranceId ?: return@post
                    if (activeTtsUtteranceId == id) {
                        activeTtsUtteranceId = null
                        val cb = onTtsDoneCallback
                        onTtsDoneCallback = null
                        cb?.invoke(id, false)
                    }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                mainHandler.post {
                    val id = utteranceId ?: return@post
                    if (activeTtsUtteranceId == id) {
                        activeTtsUtteranceId = null
                        val cb = onTtsDoneCallback
                        onTtsDoneCallback = null
                        cb?.invoke(id, true)
                    }
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                mainHandler.post {
                    val id = utteranceId ?: return@post
                    if (activeTtsUtteranceId == id) {
                        activeTtsUtteranceId = null
                        val cb = onTtsDoneCallback
                        onTtsDoneCallback = null
                        cb?.invoke(id, true)
                    }
                }
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                mainHandler.post {
                    val id = utteranceId ?: return@post
                    if (activeTtsUtteranceId == id) {
                        activeTtsUtteranceId = null
                        val cb = onTtsDoneCallback
                        onTtsDoneCallback = null
                        cb?.invoke(id, interrupted)
                    }
                }
            }
        })
    }

    fun applyTtsConfig(settings: ServerSettings) {
        val engine = tts ?: return
        runCatching {
            val locale = resolveLocale(settings.voiceLanguageTag)
            engine.language = locale
            engine.setSpeechRate(settings.voiceSpeechRate.coerceIn(0.6f, 1.6f))
            engine.setPitch(settings.voiceSpeechPitch.coerceIn(0.7f, 1.4f))

            if (settings.voiceTtsName.isNotBlank()) {
                val match = engine.voices?.firstOrNull { it.name == settings.voiceTtsName }
                if (match != null) {
                    engine.voice = match
                }
            }
        }
    }

    fun refreshVoiceLists(languageTag: String) {
        val engine = tts ?: return
        val engines = runCatching {
            engine.engines.map {
                VoiceEngineOption(
                    packageName = it.name,
                    label = it.label.ifBlank { it.name }
                )
            }
        }.getOrDefault(emptyList())

        val targetLangPrefix = resolveLocale(languageTag).language.lowercase(Locale.ROOT)
        val voices = runCatching {
            val raw: Set<Voice> = engine.voices ?: emptySet()
            val filtered = raw.filter {
                it.locale.language.lowercase(Locale.ROOT) == targetLangPrefix
            }.ifEmpty { raw.toList() }

            filtered
                .sortedWith(
                    compareByDescending<Voice> { !it.isNetworkConnectionRequired }
                        .thenByDescending { it.quality }
                        .thenBy { it.name }
                )
                .take(40)
                .map { v ->
                    val offlineTag = if (!v.isNetworkConnectionRequired) "Offline" else "Online"
                    val shortName = v.name
                        .substringAfterLast('-')
                        .replace('_', ' ')
                        .replaceFirstChar { it.uppercase() }
                    VoiceProfileOption(
                        name = v.name,
                        displayLabel = "$shortName · ${v.locale.toLanguageTag()} ($offlineTag)",
                        localeTag = v.locale.toLanguageTag(),
                        isOffline = !v.isNetworkConnectionRequired,
                        quality = v.quality
                    )
                }
        }.getOrDefault(emptyList())

        _state.update {
            it.copy(
                availableEngines = engines,
                availableVoices = voices,
                activeEnginePackage = initializedEnginePackage.orEmpty()
            )
        }
    }

    fun speak(
        rawText: String,
        settings: ServerSettings,
        entryId: Long? = null,
        onFinished: (interruptedOrError: Boolean) -> Unit = {}
    ): Boolean {
        val cleaned = VoiceTextCleaner.sanitizeForSpeech(rawText)
        if (cleaned.isBlank()) {
            onFinished(true)
            return false
        }
        stopListeningInternal()
        ensureTtsInitialized(settings)

        val engine = tts
        if (engine == null || !_state.value.isTtsReady) {
            _state.update {
                it.copy(
                    errorText = "Sprachausgabe (TTS) wird initialisiert — bitte kurz erneut versuchen."
                )
            }
            onFinished(true)
            return false
        }

        val utteranceId = "ollanode_${UUID.randomUUID()}"
        activeTtsUtteranceId = utteranceId
        onTtsDoneCallback = { _, interrupted ->
            _state.update { s ->
                if (s.phase == VoicePhase.SPEAKING) {
                    s.copy(
                        phase = VoicePhase.IDLE,
                        speakingEntryId = null,
                        rmsLevel = 0f,
                        statusText = ""
                    )
                } else {
                    s.copy(speakingEntryId = null)
                }
            }
            onFinished(interrupted)
        }

        _state.update {
            it.copy(
                phase = VoicePhase.SPEAKING,
                speakingEntryId = entryId,
                errorText = null,
                statusText = "Spricht…"
            )
        }

        mainHandler.post {
            applyTtsConfig(settings)
            val result = engine.speak(cleaned, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            if (result != TextToSpeech.SUCCESS) {
                activeTtsUtteranceId = null
                onTtsDoneCallback = null
                _state.update {
                    it.copy(
                        phase = VoicePhase.ERROR,
                        speakingEntryId = null,
                        errorText = "Sprachausgabe fehlgeschlagen (TTS-Daten prüfen)."
                    )
                }
                onFinished(true)
            }
        }
        return true
    }

    fun stopSpeaking() {
        mainHandler.post {
            activeTtsUtteranceId = null
            onTtsDoneCallback = null
            runCatching { tts?.stop() }
            _state.update { s ->
                s.copy(
                    phase = if (s.phase == VoicePhase.SPEAKING) VoicePhase.IDLE else s.phase,
                    speakingEntryId = null,
                    rmsLevel = if (s.phase == VoicePhase.SPEAKING) 0f else s.rmsLevel,
                    statusText = if (s.phase == VoicePhase.SPEAKING) "" else s.statusText
                )
            }
        }
    }

    fun startListening(
        settings: ServerSettings,
        mode: VoiceCaptureMode,
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (message: String, offlinePackMissing: Boolean) -> Unit
    ) {
        mainHandler.post {
            if (!checkSttAvailable()) {
                val msg = "Auf diesem Gerät ist kein Spracherkennungs-Dienst verfügbar."
                _state.update {
                    it.copy(
                        isSttAvailable = false,
                        phase = VoicePhase.ERROR,
                        captureMode = VoiceCaptureMode.NONE,
                        errorText = msg,
                        rmsLevel = 0f
                    )
                }
                onError(msg, true)
                return@post
            }

            // Echo prevention: never leave TTS speaking while opening the mic
            activeTtsUtteranceId = null
            onTtsDoneCallback = null
            runCatching { tts?.stop() }

            destroyRecognizerInternal()
            onPartialCallback = onPartial
            onFinalCallback = onFinal
            onErrorCallback = onError

            val recognizer = runCatching {
                SpeechRecognizer.createSpeechRecognizer(appContext)
            }.getOrNull()

            if (recognizer == null) {
                val msg = "Spracherkennung konnte nicht gestartet werden."
                _state.update {
                    it.copy(
                        phase = VoicePhase.ERROR,
                        captureMode = VoiceCaptureMode.NONE,
                        errorText = msg
                    )
                }
                onError(msg, false)
                return@post
            }

            speechRecognizer = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _state.update {
                        it.copy(
                            phase = VoicePhase.LISTENING,
                            captureMode = mode,
                            partialTranscript = "",
                            errorText = null,
                            needsOfflinePackHint = false,
                            statusText = if (mode == VoiceCaptureMode.DICTATION) "Diktiere…" else "Ich höre zu…"
                        )
                    }
                }

                override fun onBeginningOfSpeech() {
                    _state.update { it.copy(statusText = "Sprache erkannt…") }
                }

                override fun onRmsChanged(rmsdB: Float) {
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
                    _state.update { it.copy(rmsLevel = normalized) }
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    _state.update {
                        it.copy(
                            rmsLevel = 0f,
                            statusText = "Verarbeite Sprache…"
                        )
                    }
                }

                override fun onError(error: Int) {
                    val (msg, offlineHint) = mapRecognitionError(error)
                    val capturedMode = _state.value.captureMode
                    _state.update {
                        it.copy(
                            phase = if (capturedMode == VoiceCaptureMode.DICTATION && error == SpeechRecognizer.ERROR_NO_MATCH) {
                                VoicePhase.IDLE
                            } else {
                                VoicePhase.ERROR
                            },
                            captureMode = VoiceCaptureMode.NONE,
                            rmsLevel = 0f,
                            statusText = "",
                            errorText = msg,
                            needsOfflinePackHint = offlineHint
                        )
                    }
                    onErrorCallback?.invoke(msg, offlineHint)
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = matches?.firstOrNull()?.trim().orEmpty()
                    _state.update {
                        it.copy(
                            phase = VoicePhase.IDLE,
                            captureMode = VoiceCaptureMode.NONE,
                            partialTranscript = "",
                            lastUserUtterance = if (text.isNotBlank()) text else it.lastUserUtterance,
                            rmsLevel = 0f,
                            statusText = "",
                            errorText = if (text.isBlank()) "Keine Sprache erkannt." else null
                        )
                    }
                    if (text.isNotBlank()) {
                        onFinalCallback?.invoke(text)
                    } else {
                        onErrorCallback?.invoke("Keine Sprache erkannt.", false)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = matches?.firstOrNull()?.trim().orEmpty()
                    if (text.isNotEmpty()) {
                        _state.update { it.copy(partialTranscript = text) }
                        onPartialCallback?.invoke(text)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val localeTag = settings.voiceLanguageTag.ifBlank { Locale.getDefault().toLanguageTag() }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, settings.voicePreferOfflineStt)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1600L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1300L)
            }

            _state.update {
                it.copy(
                    phase = VoicePhase.LISTENING,
                    captureMode = mode,
                    partialTranscript = "",
                    errorText = null,
                    needsMicPermission = false,
                    needsOfflinePackHint = false,
                    statusText = "Starte Mikrofon…"
                )
            }
            runCatching {
                recognizer.startListening(intent)
            }.onFailure { err ->
                val msg = "Mikrofon-Start fehlgeschlagen: ${err.message ?: "Unbekannt"}"
                _state.update {
                    it.copy(
                        phase = VoicePhase.ERROR,
                        captureMode = VoiceCaptureMode.NONE,
                        errorText = msg
                    )
                }
                onError(msg, false)
            }
        }
    }

    fun stopListening() {
        mainHandler.post { stopListeningInternal() }
    }

    private fun stopListeningInternal() {
        onPartialCallback = null
        onFinalCallback = null
        onErrorCallback = null
        destroyRecognizerInternal()
        _state.update { s ->
            if (s.phase == VoicePhase.LISTENING) {
                s.copy(
                    phase = VoicePhase.IDLE,
                    captureMode = VoiceCaptureMode.NONE,
                    partialTranscript = "",
                    rmsLevel = 0f,
                    statusText = ""
                )
            } else {
                s.copy(captureMode = VoiceCaptureMode.NONE, rmsLevel = 0f)
            }
        }
    }

    private fun destroyRecognizerInternal() {
        speechRecognizer?.let { r ->
            runCatching { r.stopListening() }
            runCatching { r.cancel() }
            runCatching { r.destroy() }
        }
        speechRecognizer = null
    }

    fun setOverlayOpen(open: Boolean) {
        _state.update { it.copy(isOverlayOpen = open, errorText = if (open) it.errorText else null) }
    }

    fun setThinking(thinking: Boolean, status: String = "Generiere lokale Antwort…") {
        _state.update { s ->
            if (thinking) {
                s.copy(
                    phase = VoicePhase.THINKING,
                    rmsLevel = 0f,
                    errorText = null,
                    statusText = status
                )
            } else if (s.phase == VoicePhase.THINKING) {
                s.copy(phase = VoicePhase.IDLE, statusText = "")
            } else {
                s
            }
        }
    }

    fun setMicPermissionNeeded(needed: Boolean) {
        _state.update {
            it.copy(
                needsMicPermission = needed,
                phase = if (needed) VoicePhase.ERROR else it.phase,
                errorText = if (needed) "Mikrofon-Berechtigung wird für Spracheingabe benötigt." else it.errorText
            )
        }
    }

    fun clearError() {
        _state.update {
            it.copy(
                errorText = null,
                needsOfflinePackHint = false,
                phase = if (it.phase == VoicePhase.ERROR) VoicePhase.IDLE else it.phase
            )
        }
    }

    fun buildInstallTtsDataIntent(): Intent =
        Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun shutdown() {
        mainHandler.post {
            stopListeningInternal()
            activeTtsUtteranceId = null
            onTtsDoneCallback = null
            runCatching { tts?.stop() }
            runCatching { tts?.shutdown() }
            tts = null
        }
    }

    private fun resolveLocale(languageTag: String): Locale {
        if (languageTag.isBlank() || languageTag == "system") {
            return Locale.getDefault()
        }
        return Locale.forLanguageTag(languageTag).takeIf { it.language.isNotBlank() }
            ?: Locale.GERMANY
    }

    companion object {
        fun mapRecognitionError(error: Int): Pair<String, Boolean> = when (error) {
            SpeechRecognizer.ERROR_AUDIO -> "Audio-Aufnahme fehlgeschlagen." to false
            SpeechRecognizer.ERROR_CLIENT -> "Spracherkennung abgebrochen." to false
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                "Mikrofon-Berechtigung fehlt." to false
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                "Keine Verbindung zum Sprachdienst. Prüfe ein Offline-Sprachpaket." to true
            SpeechRecognizer.ERROR_NO_MATCH ->
                "Nichts verstanden — bitte erneut sprechen." to false
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                "Spracherkennung ist gerade belegt — kurz warten." to false
            SpeechRecognizer.ERROR_SERVER ->
                "Sprachdienst meldet einen Fehler." to true
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                "Keine Sprache erkannt (Timeout)." to false
            12 -> "Sprachpaket für Offline-Erkennung fehlt (Fehler 12)." to true // ERROR_LANGUAGE_NOT_SUPPORTED
            13 -> "Gewählte Sprache wird noch nicht lokal unterstützt (Fehler 13)." to true // ERROR_LANGUAGE_UNAVAILABLE
            else -> "Spracherkennungs-Fehler ($error)." to false
        }
    }
}
