package com.example.data.local

import android.content.Context
import android.content.SharedPreferences
import com.example.data.model.GenerationParams
import com.example.data.model.ServerSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ServerSettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<ServerSettings> = _settings.asStateFlow()

    val current: ServerSettings
        get() = _settings.value

    private fun load(): ServerSettings {
        val defaultThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
        return ServerSettings(
            port = prefs.getInt(KEY_PORT, 11434).coerceIn(1024, 65535),
            bindAllInterfaces = prefs.getBoolean(KEY_BIND_ALL, true),
            manualBindIp = prefs.getString(KEY_MANUAL_BIND_IP, "")?.trim().orEmpty(),
            corsAllowed = prefs.getBoolean(KEY_CORS, true),
            keepAwake = prefs.getBoolean(KEY_KEEP_AWAKE, true),
            autoStartOnBoot = prefs.getBoolean(KEY_AUTO_START, false),
            serverShouldRun = prefs.getBoolean(KEY_SHOULD_RUN, false),
            temperature = prefs.getFloat(KEY_TEMP, 0.7f).coerceIn(0f, 2f),
            topP = prefs.getFloat(KEY_TOP_P, 0.9f).coerceIn(0.05f, 1f),
            topK = prefs.getInt(KEY_TOP_K, 40).coerceIn(1, 200),
            maxTokens = prefs.getInt(KEY_MAX_TOKENS, 512).coerceIn(32, 4096),
            contextSize = prefs.getInt(KEY_CONTEXT, 2048).coerceIn(512, 8192),
            threads = prefs.getInt(KEY_THREADS, defaultThreads).coerceIn(1, 12),
            systemPrompt = prefs.getString(KEY_SYSTEM_PROMPT, null)
                ?: ServerSettings().systemPrompt,
            voiceLanguageTag = prefs.getString(KEY_VOICE_LANG, "de-DE") ?: "de-DE",
            voiceEnginePackage = prefs.getString(KEY_VOICE_ENGINE, "") ?: "",
            voiceTtsName = prefs.getString(KEY_VOICE_TTS_NAME, "") ?: "",
            voiceSpeechRate = prefs.getFloat(KEY_VOICE_RATE, 1.0f).coerceIn(0.6f, 1.6f),
            voiceSpeechPitch = prefs.getFloat(KEY_VOICE_PITCH, 1.0f).coerceIn(0.7f, 1.4f),
            voicePreferOfflineStt = prefs.getBoolean(KEY_VOICE_OFFLINE_STT, true),
            voiceAutoListen = prefs.getBoolean(KEY_VOICE_AUTO_LISTEN, true),
            voiceSpeakTerminalReplies = prefs.getBoolean(KEY_VOICE_SPEAK_TERMINAL, false),
            toolsEnabledInTerminal = prefs.getBoolean(KEY_TOOLS_ENABLED_TERMINAL, true),
            geminiEnabled = prefs.getBoolean(KEY_GEMINI_ENABLED, false)
        )
    }

    fun update(transform: (ServerSettings) -> ServerSettings) {
        val next = transform(_settings.value)
        prefs.edit()
            .putInt(KEY_PORT, next.port.coerceIn(1024, 65535))
            .putBoolean(KEY_BIND_ALL, next.bindAllInterfaces)
            .putString(KEY_MANUAL_BIND_IP, next.manualBindIp.trim())
            .putBoolean(KEY_CORS, next.corsAllowed)
            .putBoolean(KEY_KEEP_AWAKE, next.keepAwake)
            .putBoolean(KEY_AUTO_START, next.autoStartOnBoot)
            .putBoolean(KEY_SHOULD_RUN, next.serverShouldRun)
            .putFloat(KEY_TEMP, next.temperature.coerceIn(0f, 2f))
            .putFloat(KEY_TOP_P, next.topP.coerceIn(0.05f, 1f))
            .putInt(KEY_TOP_K, next.topK.coerceIn(1, 200))
            .putInt(KEY_MAX_TOKENS, next.maxTokens.coerceIn(32, 4096))
            .putInt(KEY_CONTEXT, next.contextSize.coerceIn(512, 8192))
            .putInt(KEY_THREADS, next.threads.coerceIn(1, 12))
            .putString(KEY_SYSTEM_PROMPT, next.systemPrompt)
            .putString(KEY_VOICE_LANG, next.voiceLanguageTag)
            .putString(KEY_VOICE_ENGINE, next.voiceEnginePackage)
            .putString(KEY_VOICE_TTS_NAME, next.voiceTtsName)
            .putFloat(KEY_VOICE_RATE, next.voiceSpeechRate.coerceIn(0.6f, 1.6f))
            .putFloat(KEY_VOICE_PITCH, next.voiceSpeechPitch.coerceIn(0.7f, 1.4f))
            .putBoolean(KEY_VOICE_OFFLINE_STT, next.voicePreferOfflineStt)
            .putBoolean(KEY_VOICE_AUTO_LISTEN, next.voiceAutoListen)
            .putBoolean(KEY_VOICE_SPEAK_TERMINAL, next.voiceSpeakTerminalReplies)
            .putBoolean(KEY_TOOLS_ENABLED_TERMINAL, next.toolsEnabledInTerminal)
            .putBoolean(KEY_GEMINI_ENABLED, next.geminiEnabled)
            .apply()
        _settings.value = next
    }

    fun setServerShouldRun(shouldRun: Boolean) {
        update { it.copy(serverShouldRun = shouldRun) }
    }

    fun toGenerationParams(overrideSystemPrompt: String? = null): GenerationParams {
        val s = _settings.value
        return GenerationParams(
            temperature = s.temperature,
            topP = s.topP,
            topK = s.topK,
            maxTokens = s.maxTokens,
            contextSize = s.contextSize,
            threads = s.threads,
            systemPrompt = overrideSystemPrompt?.takeIf { it.isNotBlank() } ?: s.systemPrompt
        )
    }

    companion object {
        private const val PREFS_NAME = "ollanode_server_prefs"
        private const val KEY_PORT = "port"
        private const val KEY_BIND_ALL = "bind_all"
        private const val KEY_MANUAL_BIND_IP = "manual_bind_ip"
        private const val KEY_CORS = "cors_allowed"
        private const val KEY_KEEP_AWAKE = "keep_awake"
        private const val KEY_AUTO_START = "auto_start_boot"
        private const val KEY_SHOULD_RUN = "server_should_run"
        private const val KEY_TEMP = "temperature"
        private const val KEY_TOP_P = "top_p"
        private const val KEY_TOP_K = "top_k"
        private const val KEY_MAX_TOKENS = "max_tokens"
        private const val KEY_CONTEXT = "context_size"
        private const val KEY_THREADS = "threads"
        private const val KEY_SYSTEM_PROMPT = "system_prompt"
        private const val KEY_VOICE_LANG = "voice_language_tag"
        private const val KEY_VOICE_ENGINE = "voice_engine_package"
        private const val KEY_VOICE_TTS_NAME = "voice_tts_name"
        private const val KEY_VOICE_RATE = "voice_speech_rate"
        private const val KEY_VOICE_PITCH = "voice_speech_pitch"
        private const val KEY_VOICE_OFFLINE_STT = "voice_prefer_offline_stt"
        private const val KEY_VOICE_AUTO_LISTEN = "voice_auto_listen"
        private const val KEY_VOICE_SPEAK_TERMINAL = "voice_speak_terminal_replies"
        private const val KEY_TOOLS_ENABLED_TERMINAL = "tools_enabled_in_terminal"
        private const val KEY_GEMINI_ENABLED = "gemini_enabled"
    }
}
