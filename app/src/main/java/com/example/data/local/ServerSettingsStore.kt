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
                ?: ServerSettings().systemPrompt
        )
    }

    fun update(transform: (ServerSettings) -> ServerSettings) {
        val next = transform(_settings.value)
        prefs.edit()
            .putInt(KEY_PORT, next.port.coerceIn(1024, 65535))
            .putBoolean(KEY_BIND_ALL, next.bindAllInterfaces)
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
    }
}
