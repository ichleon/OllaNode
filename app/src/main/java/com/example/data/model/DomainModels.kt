package com.example.data.model

data class ServerSettings(
    val port: Int = 11434,
    val bindAllInterfaces: Boolean = true,
    val manualBindIp: String = "",
    val corsAllowed: Boolean = true,
    val keepAwake: Boolean = true,
    val autoStartOnBoot: Boolean = false,
    val serverShouldRun: Boolean = false,
    val temperature: Float = 0.7f,
    val topP: Float = 0.9f,
    val topK: Int = 40,
    val maxTokens: Int = 512,
    val contextSize: Int = 2048,
    val threads: Int = 4,
    val systemPrompt: String = "Du bist ein präziser, hilfreicher lokaler KI-Assistent auf einem Android-Gerät. Antworte klar und kompakt.",
    val voiceLanguageTag: String = "de-DE",
    val voiceEnginePackage: String = "",
    val voiceTtsName: String = "",
    val voiceSpeechRate: Float = 1.0f,
    val voiceSpeechPitch: Float = 1.0f,
    val voicePreferOfflineStt: Boolean = true,
    val voiceAutoListen: Boolean = true,
    val voiceSpeakTerminalReplies: Boolean = false,
    val toolsEnabledInTerminal: Boolean = true,
    val geminiEnabled: Boolean = false
) {
    val bindAddress: String
        get() = when {
            !bindAllInterfaces -> "127.0.0.1"
            manualBindIp.isNotBlank() -> manualBindIp.trim()
            else -> "0.0.0.0"
        }
}

enum class ServerStatus {
    STOPPED,
    STARTING,
    RUNNING,
    ERROR
}

data class ServerRuntimeState(
    val status: ServerStatus = ServerStatus.STOPPED,
    val localIp: String = "127.0.0.1",
    val manualBindIp: String = "",
    val allLocalIpv4s: List<String> = emptyList(),
    val networkDebugInfo: String = "",
    val isWifiConnected: Boolean = false,
    val isVpnActive: Boolean = false,
    val isLocalNetworkPermissionGranted: Boolean = true,
    val port: Int = 11434,
    val bindAllInterfaces: Boolean = true,
    val boundEndpoint: String? = null,
    val localSelfCheckOk: Boolean? = null,
    val lanSelfCheckResult: String? = null,
    val lastClientInfo: String? = null,
    val uptimeSeconds: Long = 0L,
    val activeRequests: Int = 0,
    val totalRequests: Long = 0L,
    val loadedModelName: String? = null,
    val loadedModelSizeBytes: Long = 0L,
    val ramUsedMb: Long = 0L,
    val ramTotalMb: Long = 0L,
    val isBatteryOptimizationIgnored: Boolean = false,
    val wakeLockActive: Boolean = false,
    val wifiLockActive: Boolean = false,
    val errorMessage: String? = null,
    val isNativeEngineReady: Boolean = false
) {
    val effectiveHost: String
        get() = when {
            !bindAllInterfaces -> "127.0.0.1"
            manualBindIp.isNotBlank() -> manualBindIp.trim()
            localIp.isNotBlank() -> localIp
            else -> "127.0.0.1"
        }

    val baseUrl: String
        get() = "http://$effectiveHost:$port"

    val localLoopbackUrl: String
        get() = "http://127.0.0.1:$port"

    val curlExample: String
        get() {
            val model = loadedModelName ?: "modell:tag"
            return "curl $baseUrl/api/generate -d '{\"model\":\"$model\",\"prompt\":\"Hallo\",\"stream\":false}'"
        }
}

data class CatalogModel(
    val tag: String,
    val title: String,
    val family: String,
    val parameterSize: String,
    val quantization: String,
    val approxSizeBytes: Long,
    val recommendedRamGb: Int,
    val fileName: String,
    val downloadUrl: String,
    val description: String
)

data class DownloadProgress(
    val tag: String,
    val fileName: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val bytesPerSecond: Long,
    val isCompleted: Boolean = false,
    val errorMessage: String? = null
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class GenerationParams(
    val temperature: Float = 0.7f,
    val topP: Float = 0.9f,
    val topK: Int = 40,
    val maxTokens: Int = 512,
    val contextSize: Int = 2048,
    val threads: Int = 4,
    val systemPrompt: String = ""
)

data class GenerationChunk(
    val text: String,
    val isDone: Boolean = false,
    val tokensGenerated: Int = 0,
    val durationMs: Long = 0L,
    val tokensPerSec: Double = 0.0,
    val errorMessage: String? = null
)

data class SlashCommandInfo(
    val command: String,
    val syntax: String,
    val description: String
)

val BUILT_IN_SLASH_COMMANDS = listOf(
    SlashCommandInfo("/help", "/help", "Zeigt alle verfügbaren Befehle"),
    SlashCommandInfo("/models", "/models", "Listet installierte GGUF-Modelle"),
    SlashCommandInfo("/use", "/use <modell>", "Lädt ein installiertes Modell in den RAM"),
    SlashCommandInfo("/sys", "/sys <text>", "Setzt den System-Prompt"),
    SlashCommandInfo("/temp", "/temp <0.0–2.0>", "Ändert die Temperature"),
    SlashCommandInfo("/params", "/params", "Zeigt aktive Inferenz-Parameter"),
    SlashCommandInfo("/save", "/save <titel> | <text>", "Speichert ein neues Prompt-Snippet"),
    SlashCommandInfo("/status", "/status", "Zeigt Server-, RAM- und Modell-Status"),
    SlashCommandInfo("/export", "/export", "Exportiert den Terminal-Verlauf"),
    SlashCommandInfo("/clear", "/clear", "Leert die aktuelle Terminal-Ausgabe")
)

val CURATED_MOBILE_MODELS = listOf(
    CatalogModel(
        tag = "qwen3:30b-a3b-iq2",
        title = "Qwen3 30B-A3B Instruct (MoE)",
        family = "qwen3",
        parameterSize = "30B (3B aktiv)",
        quantization = "IQ2_XXS",
        approxSizeBytes = 8_128_000_000L, // ~7.57 GiB
        recommendedRamGb = 12,
        fileName = "Qwen_Qwen3-30B-A3B-Instruct-2507-IQ2_XXS.gguf",
        downloadUrl = "https://huggingface.co/bartowski/Qwen_Qwen3-30B-A3B-Instruct-2507-GGUF/resolve/main/Qwen_Qwen3-30B-A3B-Instruct-2507-IQ2_XXS.gguf",
        description = "Flaggschiff-MoE: 30B Wissen, aber nur 3B aktive Parameter pro Token — stark & überraschend schnell auf 12-GB-Handys."
    ),
    CatalogModel(
        tag = "qwen2.5:14b-iq4",
        title = "Qwen2.5 14B Instruct (IQ4_XS)",
        family = "qwen2",
        parameterSize = "14B",
        quantization = "IQ4_XS",
        approxSizeBytes = 8_719_000_000L, // ~8.12 GiB
        recommendedRamGb = 12,
        fileName = "Qwen2.5-14B-Instruct-IQ4_XS.gguf",
        downloadUrl = "https://huggingface.co/bartowski/Qwen2.5-14B-Instruct-GGUF/resolve/main/Qwen2.5-14B-Instruct-IQ4_XS.gguf",
        description = "Leistungsstarkes 14B-Dense-Modell in kompakter 4-Bit-Imatrix-Quantisierung für 12-GB-Geräte."
    ),
    CatalogModel(
        tag = "qwen2.5:14b-iq3",
        title = "Qwen2.5 14B Instruct (IQ3_M)",
        family = "qwen2",
        parameterSize = "14B",
        quantization = "IQ3_M",
        approxSizeBytes = 7_430_000_000L, // ~6.92 GiB
        recommendedRamGb = 10,
        fileName = "Qwen2.5-14B-Instruct-IQ3_M.gguf",
        downloadUrl = "https://huggingface.co/bartowski/Qwen2.5-14B-Instruct-GGUF/resolve/main/Qwen2.5-14B-Instruct-IQ3_M.gguf",
        description = "Sehr gute 14B-Qualität mit mehr RAM-Puffer für stabilen Dauerbetrieb auf 10–12-GB-Smartphones."
    ),
    CatalogModel(
        tag = "qwen2.5:7b",
        title = "Qwen2.5 7B Instruct",
        family = "qwen2",
        parameterSize = "7B",
        quantization = "Q4_K_M",
        approxSizeBytes = 5_025_000_000L, // ~4.68 GiB
        recommendedRamGb = 8,
        fileName = "Qwen2.5-7B-Instruct-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/bartowski/Qwen2.5-7B-Instruct-GGUF/resolve/main/Qwen2.5-7B-Instruct-Q4_K_M.gguf",
        description = "Starker Allrounder für Deutsch, Code & Reasoning — idealer Sweet Spot für 8–12 GB RAM."
    ),
    CatalogModel(
        tag = "qwen2.5:3b",
        title = "Qwen2.5 3B Instruct",
        family = "qwen2",
        parameterSize = "3B",
        quantization = "Q4_K_M",
        approxSizeBytes = 2_072_000_000L, // ~1.93 GiB
        recommendedRamGb = 4,
        fileName = "Qwen2.5-3B-Instruct-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/bartowski/Qwen2.5-3B-Instruct-GGUF/resolve/main/Qwen2.5-3B-Instruct-Q4_K_M.gguf",
        description = "Schnell und deutlich fähiger als 0.5B/1B bei geringem RAM-Bedarf."
    ),
    CatalogModel(
        tag = "qwen2.5:1.5b",
        title = "Qwen2.5 1.5B Instruct",
        family = "qwen2",
        parameterSize = "1.5B",
        quantization = "Q4_K_M",
        approxSizeBytes = 1_120_000_000L,
        recommendedRamGb = 4,
        fileName = "Qwen2.5-1.5B-Instruct-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/bartowski/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/Qwen2.5-1.5B-Instruct-Q4_K_M.gguf",
        description = "Kompakt und flott für schnelle Zusammenfassungen und Scripting."
    ),
    CatalogModel(
        tag = "llama3.2:1b",
        title = "Llama 3.2 1B Instruct",
        family = "llama",
        parameterSize = "1.2B",
        quantization = "Q4_K_M",
        approxSizeBytes = 808_000_000L,
        recommendedRamGb = 4,
        fileName = "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
        description = "Ausgewogene Qualität und Geschwindigkeit für moderne Mobilgeräte."
    ),
    CatalogModel(
        tag = "qwen2.5:0.5b",
        title = "Qwen2.5 0.5B Instruct",
        family = "qwen2",
        parameterSize = "0.5B",
        quantization = "Q4_K_M",
        approxSizeBytes = 398_000_000L,
        recommendedRamGb = 3,
        fileName = "Qwen2.5-0.5B-Instruct-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/bartowski/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/Qwen2.5-0.5B-Instruct-Q4_K_M.gguf",
        description = "Sehr geringes RAM-Profil zum schnellen Testen."
    ),
    CatalogModel(
        tag = "smollm2:360m",
        title = "SmolLM2 360M Instruct",
        family = "smollm2",
        parameterSize = "360M",
        quantization = "Q4_K_M",
        approxSizeBytes = 271_000_000L,
        recommendedRamGb = 3,
        fileName = "SmolLM2-360M-Instruct-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/bartowski/SmolLM2-360M-Instruct-GGUF/resolve/main/SmolLM2-360M-Instruct-Q4_K_M.gguf",
        description = "Leichtgewicht für einfache Tests."
    ),
    CatalogModel(
        tag = "smollm2:135m",
        title = "SmolLM2 135M Instruct",
        family = "smollm2",
        parameterSize = "135M",
        quantization = "Q4_K_M",
        approxSizeBytes = 105_000_000L,
        recommendedRamGb = 2,
        fileName = "SmolLM2-135M-Instruct-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/bartowski/SmolLM2-135M-Instruct-GGUF/resolve/main/SmolLM2-135M-Instruct-Q4_K_M.gguf",
        description = "Ultra-leicht & sofort startklar auf jedem Smartphone."
    )
)
