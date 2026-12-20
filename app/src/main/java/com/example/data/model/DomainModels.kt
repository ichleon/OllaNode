package com.example.data.model

data class ServerSettings(
    val port: Int = 11434,
    val bindAllInterfaces: Boolean = true,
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
    val systemPrompt: String = "Du bist ein präziser, hilfreicher lokaler KI-Assistent auf einem Android-Gerät. Antworte klar und kompakt."
) {
    val bindAddress: String
        get() = if (bindAllInterfaces) "0.0.0.0" else "127.0.0.1"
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
    val allLocalIpv4s: List<String> = emptyList(),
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
    val baseUrl: String
        get() {
            val host = if (bindAllInterfaces && localIp.isNotBlank()) localIp else "127.0.0.1"
            return "http://$host:$port"
        }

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
        tag = "smollm2:135m",
        title = "SmolLM2 135M Instruct",
        family = "smollm2",
        parameterSize = "135M",
        quantization = "Q4_K_M",
        approxSizeBytes = 105_000_000L,
        recommendedRamGb = 2,
        fileName = "SmolLM2-135M-Instruct-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/bartowski/SmolLM2-135M-Instruct-GGUF/resolve/main/SmolLM2-135M-Instruct-Q4_K_M.gguf",
        description = "Ultra-leicht & sehr schnell — ideal zum sofortigen Testen auf jedem Smartphone."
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
        description = "Starkes Deutsch & Code-Verständnis bei minimalem Speicherbedarf."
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
        tag = "qwen2.5:1.5b",
        title = "Qwen2.5 1.5B Instruct",
        family = "qwen2",
        parameterSize = "1.5B",
        quantization = "Q4_K_M",
        approxSizeBytes = 1_120_000_000L,
        recommendedRamGb = 6,
        fileName = "Qwen2.5-1.5B-Instruct-Q4_K_M.gguf",
        downloadUrl = "https://huggingface.co/bartowski/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/Qwen2.5-1.5B-Instruct-Q4_K_M.gguf",
        description = "Hohe Antwortqualität für komplexe Zusammenfassungen und Scripting."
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
        description = "Guter Kompromiss zwischen Geschwindigkeit und Kohärenz."
    )
)
