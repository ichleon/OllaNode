package com.example.server

import android.util.Log
import com.example.data.OllaNodeRepository
import com.example.data.local.LocalModelEntity
import com.example.data.local.RequestLogEntity
import com.example.data.local.ServerSettingsStore
import com.example.data.model.CURATED_MOBILE_MODELS
import com.example.data.model.GenerationParams
import com.example.data.model.ServerRuntimeState
import com.example.engine.LocalInferenceEngine
import com.example.engine.ModelDownloadManager
import com.example.tools.ToolCallParser
import com.example.tools.ToolCallRequest
import com.example.tools.ToolRegistry
import com.example.tools.ToolSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class OllamaHttpServer(
    private val repository: OllaNodeRepository,
    private val settingsStore: ServerSettingsStore,
    private val engine: LocalInferenceEngine,
    private val downloadManager: ModelDownloadManager,
    private val toolRegistry: ToolRegistry? = null,
    private val runtimeStateProvider: () -> ServerRuntimeState,
    private val onStatsChanged: (activeRequests: Int, totalRequests: Long) -> Unit,
    private val onModelStateChanged: suspend () -> Unit,
    private val onClientAccepted: (String) -> Unit = {}
) {
    private var serverScope: CoroutineScope? = null
    private val acceptJobs = mutableListOf<Job>()
    private val serverSockets = mutableListOf<ServerSocket>()

    val activeRequests = AtomicInteger(0)
    val totalRequests = AtomicLong(0)

    @Volatile
    var isRunning: Boolean = false
        private set

    @Volatile
    var boundEndpoint: String? = null
        private set

    @Volatile
    var boundPort: Int = -1
        private set

    @Volatile
    var lastClientInfo: String? = null
        private set

    fun start(
        bindAllInterfaces: Boolean,
        port: Int,
        preferredLanIp: String? = null
    ): Result<String> {
        stop()
        return runCatching {
            val cleanLanIp = preferredLanIp?.takeIf { it.isNotBlank() && it != "127.0.0.1" }
            val socketsToAccept = mutableListOf<ServerSocket>()
            val endpointLabel: String

            if (!bindAllInterfaces) {
                val loopSocket = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port), 128)
                }
                socketsToAccept.add(loopSocket)
                endpointLabel = "127.0.0.1:${loopSocket.localPort}"
            } else {
                // Step 1: Try dual-stack wildcard (:: with IPV6_V6ONLY=0 on Android accepts both IPv4 & IPv6)
                val wildcardSocket = try {
                    ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(port), 128)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Dual-stack wildcard bind failed (${e.message}), trying explicit 0.0.0.0")
                    ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0)), port), 128)
                    }
                }

                val testPort = wildcardSocket.localPort
                val acceptsLanDirectly = if (cleanLanIp != null) {
                    canProbeSocket(wildcardSocket, cleanLanIp, testPort)
                } else {
                    true
                }

                if (acceptsLanDirectly || cleanLanIp == null) {
                    socketsToAccept.add(wildcardSocket)
                    val addrText = wildcardSocket.inetAddress?.hostAddress
                        ?.takeIf { it != "::" && it != "0:0:0:0:0:0:0:0" }
                        ?: "0.0.0.0"
                    endpointLabel = if (cleanLanIp != null) {
                        "$addrText:$testPort (LAN: $cleanLanIp:$testPort)"
                    } else {
                        "$addrText:$testPort"
                    }
                } else {
                    // Fallback: bind directly to the real LAN IPv4 address AND 127.0.0.1
                    Log.w(TAG, "Wildcard bind did not answer on $cleanLanIp:$testPort; trying explicit IPv4 binds")
                    runCatching { wildcardSocket.close() }
                    val explicitLan = runCatching {
                        ServerSocket().apply {
                            reuseAddress = true
                            bind(InetSocketAddress(InetAddress.getByName(cleanLanIp), port), 128)
                        }
                    }.getOrNull()
                    if (explicitLan != null) {
                        socketsToAccept.add(explicitLan)
                        val loopSock = runCatching {
                            ServerSocket().apply {
                                reuseAddress = true
                                bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), explicitLan.localPort), 128)
                            }
                        }.getOrNull()
                        if (loopSock != null) socketsToAccept.add(loopSock)
                        endpointLabel = "$cleanLanIp:${explicitLan.localPort} + 127.0.0.1:${explicitLan.localPort}"
                    } else {
                        val fallbackWildcard = ServerSocket().apply {
                            reuseAddress = true
                            bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0)), port), 128)
                        }
                        socketsToAccept.add(fallbackWildcard)
                        endpointLabel = "0.0.0.0:${fallbackWildcard.localPort}"
                    }
                }
            }

            synchronized(serverSockets) {
                serverSockets.clear()
                serverSockets.addAll(socketsToAccept)
            }
            val actualPort = socketsToAccept.first().localPort
            isRunning = true
            boundPort = actualPort
            boundEndpoint = endpointLabel
            Log.i(TAG, "Listening on $endpointLabel (sockets=${socketsToAccept.size})")

            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            serverScope = scope
            synchronized(acceptJobs) {
                acceptJobs.clear()
                for (socket in socketsToAccept) {
                    val job = scope.launch {
                        while (isActive && !socket.isClosed) {
                            try {
                                val client = socket.accept()
                                client.tcpNoDelay = true
                                val remoteIp = client.inetAddress?.hostAddress ?: "unknown"
                                if (!remoteIp.startsWith("127.") && remoteIp != "::1" && remoteIp != "0:0:0:0:0:0:0:1") {
                                    val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                                    val info = "$remoteIp · $timeFmt"
                                    lastClientInfo = info
                                    onClientAccepted(info)
                                }
                                launch { handleClient(client) }
                            } catch (e: Exception) {
                                if (!socket.isClosed) {
                                    Log.w(TAG, "Accept error: ${e.message}")
                                }
                            }
                        }
                    }
                    acceptJobs.add(job)
                }
            }
            endpointLabel
        }.onFailure {
            stop()
        }
    }

    /**
     * Quick TCP connect probe while socket is already listening in the kernel backlog queue
     * (doesn't require accept loop to have started yet).
     */
    private fun canProbeSocket(socket: ServerSocket, host: String, port: Int): Boolean {
        if (socket.isClosed) return false
        return runCatching {
            Socket().use { probe ->
                probe.connect(InetSocketAddress(host, port), 500)
            }
            true
        }.getOrDefault(false)
    }

    fun selfCheckLocal(port: Int): Boolean = selfCheckHost("127.0.0.1", port).isSuccess

    fun selfCheckHost(host: String, port: Int, timeoutMs: Int = 2000): Result<Long> {
        val started = System.currentTimeMillis()
        return runCatching {
            Socket().use { test ->
                test.connect(InetSocketAddress(host, port), timeoutMs)
                test.soTimeout = timeoutMs
                val out = test.getOutputStream()
                out.write("GET /api/version HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                out.flush()
                val firstLine = test.getInputStream().bufferedReader(Charsets.UTF_8).readLine().orEmpty()
                check(firstLine.contains("200")) { "HTTP-Antwort unerwartet: $firstLine" }
                (System.currentTimeMillis() - started).coerceAtLeast(1L)
            }
        }
    }

    fun stop() {
        isRunning = false
        boundEndpoint = null
        boundPort = -1
        synchronized(serverSockets) {
            serverSockets.forEach { runCatching { it.close() } }
            serverSockets.clear()
        }
        synchronized(acceptJobs) {
            acceptJobs.forEach { it.cancel() }
            acceptJobs.clear()
        }
        serverScope?.cancel()
        serverScope = null
        activeRequests.set(0)
        onStatsChanged(0, totalRequests.get())
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { client ->
            // Short timeout while waiting for HTTP headers so speculative browser sockets release quickly.
            client.soTimeout = 15_000
            val clientIp = client.inetAddress?.hostAddress ?: "unknown"
            val startMs = System.currentTimeMillis()
            var method = "GET"
            var rawPath = "/"
            var statusCode = 500
            var modelName = ""
            var tokensOut = 0
            var errorMsg = ""
            var preview = ""

            val activeNow = activeRequests.incrementAndGet()
            onStatsChanged(activeNow, totalRequests.get())

            try {
                val input = BufferedInputStream(client.getInputStream())
                val output = BufferedOutputStream(client.getOutputStream())
                val req = readHttpRequest(input) ?: return
                val totalNow = totalRequests.incrementAndGet()
                onStatsChanged(activeNow, totalNow)
                client.soTimeout = 120_000
                method = req.method
                rawPath = req.path
                val cleanPath = rawPath.substringBefore('?').let {
                    if (it.length > 1) it.trimEnd('/') else it
                }
                preview = req.body.take(180)
                val cors = settingsStore.current.corsAllowed

                if (method == "OPTIONS") {
                    statusCode = 204
                    writeResponse(output, 204, "No Content", "text/plain", ByteArray(0), cors)
                    return
                }

                if (method == "HEAD") {
                    statusCode = 200
                    writeResponse(output, 200, "OK", "text/html; charset=utf-8", ByteArray(0), cors)
                    return
                }

                if (method == "GET" && cleanPath == "/favicon.ico") {
                    statusCode = 204
                    writeResponse(output, 204, "No Content", "image/x-icon", ByteArray(0), cors)
                    return
                }

                when {
                    method == "GET" && (cleanPath == "/" || cleanPath == "/index.html") -> {
                        statusCode = 200
                        writeResponse(
                            output,
                            200,
                            "OK",
                            "text/html; charset=utf-8",
                            WebDashboardHtml.HTML.toByteArray(Charsets.UTF_8),
                            cors
                        )
                    }

                    method == "GET" && cleanPath == "/api/version" -> {
                        statusCode = 200
                        val body = JSONObject().put("version", OLLAMA_COMPAT_VERSION).toString()
                        writeJson(output, 200, "OK", body, cors)
                    }

                    method == "GET" && cleanPath == "/api/tags" -> {
                        statusCode = 200
                        val models = repository.getAllModels()
                        writeJson(output, 200, "OK", buildTagsJson(models).toString(), cors)
                    }

                    method == "GET" && cleanPath == "/api/ps" -> {
                        statusCode = 200
                        val loaded = engine.loadedModel.value
                        writeJson(output, 200, "OK", buildPsJson(loaded).toString(), cors)
                    }

                    method == "POST" && cleanPath == "/api/show" -> {
                        val json = parseJsonObject(req.body)
                        val name = json.optString("model").ifBlank { json.optString("name") }
                        modelName = name
                        val model = repository.getModelByName(name) ?: engine.loadedModel.value
                        if (model == null) {
                            statusCode = 404
                            errorMsg = "model '$name' not found"
                            writeJson(output, 404, "Not Found", errorJson(errorMsg), cors)
                        } else {
                            statusCode = 200
                            writeJson(output, 200, "OK", buildShowJson(model).toString(), cors)
                        }
                    }

                    method == "POST" && cleanPath == "/api/generate" -> {
                        val json = parseJsonObject(req.body)
                        val requestedModel = json.optString("model")
                        val prompt = json.optString("prompt")
                        val systemPrompt = json.optString("system")
                        val stream = json.optBoolean("stream", true)
                        modelName = requestedModel.ifBlank { engine.loadedModel.value?.name.orEmpty() }

                        val ensureResult = ensureModelLoaded(requestedModel)
                        if (ensureResult.isFailure) {
                            statusCode = 404
                            errorMsg = ensureResult.exceptionOrNull()?.message ?: "Kein Modell geladen"
                            writeJson(output, 404, "Not Found", errorJson(errorMsg), cors)
                        } else {
                            val activeModelName = engine.loadedModel.value?.name ?: modelName
                            val params = mergeOptions(json.optJSONObject("options"), systemPrompt)
                            statusCode = 200
                            tokensOut = handleGenerateStream(
                                output = output,
                                modelName = activeModelName,
                                prompt = prompt,
                                params = params,
                                stream = stream,
                                cors = cors
                            )
                        }
                    }

                    method == "POST" && cleanPath == "/api/chat" -> {
                        val json = parseJsonObject(req.body)
                        val requestedModel = json.optString("model")
                        val messages = json.optJSONArray("messages") ?: JSONArray()
                        val stream = json.optBoolean("stream", true)
                        modelName = requestedModel.ifBlank { engine.loadedModel.value?.name.orEmpty() }

                        val ensureResult = ensureModelLoaded(requestedModel)
                        if (ensureResult.isFailure) {
                            statusCode = 404
                            errorMsg = ensureResult.exceptionOrNull()?.message ?: "Kein Modell geladen"
                            writeJson(output, 404, "Not Found", errorJson(errorMsg), cors)
                        } else {
                            val activeModelName = engine.loadedModel.value?.name ?: modelName
                            val (formattedPrompt, sysOverride) = formatChatMessages(messages)
                            val useTools = json.optBoolean("use_tools", false) && toolRegistry != null
                            val finalSys = if (useTools) {
                                listOf(sysOverride, ToolCallParser.buildSystemPromptAddon(toolRegistry!!.definitions))
                                    .filter { it.isNotBlank() }
                                    .joinToString("\n")
                            } else sysOverride
                            val params = mergeOptions(json.optJSONObject("options"), finalSys)
                            val resolvedPrompt = if (useTools) {
                                resolvePromptWithOptionalTools(formattedPrompt, params)
                            } else formattedPrompt
                            statusCode = 200
                            tokensOut = handleChatStream(
                                output = output,
                                modelName = activeModelName,
                                prompt = resolvedPrompt,
                                params = params,
                                stream = stream,
                                cors = cors
                            )
                        }
                    }

                    method == "POST" && cleanPath == "/api/pull" -> {
                        val json = parseJsonObject(req.body)
                        val tag = json.optString("model").ifBlank { json.optString("name") }.trim()
                        val customUrl = json.optString("url").trim()
                        modelName = tag
                        val catalog = CURATED_MOBILE_MODELS.firstOrNull { it.tag.equals(tag, ignoreCase = true) }
                        val downloadUrl = customUrl.ifBlank { catalog?.downloadUrl.orEmpty() }

                        if (tag.isBlank() || downloadUrl.isBlank()) {
                            statusCode = 400
                            errorMsg = "Unbekanntes Tag. Gib eine direkte .gguf-URL im Feld 'url' an oder wähle ein Katalog-Tag (z. B. smollm2:135m)."
                            writeJson(output, 400, "Bad Request", errorJson(errorMsg), cors)
                        } else {
                            statusCode = 200
                            startChunkedJsonHeader(output, cors)
                            writeChunk(output, JSONObject().put("status", "pulling $tag").toString() + "\n")
                            val result = downloadManager.downloadGguf(
                                tag = tag,
                                url = downloadUrl,
                                fileName = catalog?.fileName ?: "${tag.replace(':', '-')}.gguf",
                                family = catalog?.family ?: ModelDownloadManager.inferFamily(downloadUrl),
                                parameterSize = catalog?.parameterSize ?: ModelDownloadManager.inferParamSize(downloadUrl),
                                quantization = catalog?.quantization ?: ModelDownloadManager.inferQuantization(downloadUrl)
                            )
                            result.onSuccess { entity ->
                                repository.upsertModel(entity)
                                writeChunk(output, JSONObject().put("status", "success").put("total", entity.sizeBytes).put("completed", entity.sizeBytes).toString() + "\n")
                            }.onFailure { err ->
                                errorMsg = err.message ?: "Download fehlgeschlagen"
                                writeChunk(output, JSONObject().put("error", errorMsg).toString() + "\n")
                            }
                            endChunked(output)
                        }
                    }

                    (method == "DELETE" || method == "POST") && cleanPath == "/api/delete" -> {
                        val json = parseJsonObject(req.body)
                        val name = json.optString("model").ifBlank { json.optString("name") }.trim()
                        modelName = name
                        val model = repository.getModelByName(name)
                        if (model == null) {
                            statusCode = 404
                            errorMsg = "model '$name' not found"
                            writeJson(output, 404, "Not Found", errorJson(errorMsg), cors)
                        } else {
                            if (engine.loadedModel.value?.id == model.id) {
                                engine.unloadModel()
                            }
                            downloadManager.deleteModelFile(model)
                            repository.deleteModel(model.id)
                            onModelStateChanged()
                            statusCode = 200
                            writeJson(output, 200, "OK", JSONObject().put("status", "deleted").toString(), cors)
                        }
                    }

                    method == "POST" && cleanPath == "/api/load" -> {
                        val json = parseJsonObject(req.body)
                        val name = json.optString("model").trim()
                        modelName = name
                        val res = ensureModelLoaded(name)
                        if (res.isSuccess) {
                            statusCode = 200
                            writeJson(output, 200, "OK", JSONObject().put("status", "loaded").put("model", name).toString(), cors)
                        } else {
                            statusCode = 400
                            errorMsg = res.exceptionOrNull()?.message ?: "Konnte Modell nicht laden"
                            writeJson(output, 400, "Bad Request", errorJson(errorMsg), cors)
                        }
                    }

                    method == "POST" && cleanPath == "/api/unload" -> {
                        engine.unloadModel()
                        repository.clearLoadedModelFlags()
                        onModelStateChanged()
                        statusCode = 200
                        writeJson(output, 200, "OK", JSONObject().put("status", "unloaded").toString(), cors)
                    }

                    method == "GET" && cleanPath == "/api/status" -> {
                        statusCode = 200
                        val st = runtimeStateProvider()
                        val body = JSONObject()
                            .put("status", st.status.name)
                            .put("local_ip", st.localIp)
                            .put("port", st.port)
                            .put("uptime_seconds", st.uptimeSeconds)
                            .put("active_requests", activeRequests.get())
                            .put("total_requests", totalRequests.get())
                            .put("loaded_model", st.loadedModelName ?: JSONObject.NULL)
                            .put("ram_used_mb", st.ramUsedMb)
                            .put("ram_total_mb", st.ramTotalMb)
                            .put("wake_lock", st.wakeLockActive)
                            .put("wifi_lock", st.wifiLockActive)
                            .put("battery_unrestricted", st.isBatteryOptimizationIgnored)
                            .toString()
                        writeJson(output, 200, "OK", body, cors)
                    }

                    method == "GET" && cleanPath == "/api/logs" -> {
                        statusCode = 200
                        val logs = repository.getRecentLogs(80)
                        val arr = JSONArray()
                        logs.forEach { l ->
                            arr.put(
                                JSONObject()
                                    .put("id", l.id)
                                    .put("timestamp", l.timestamp)
                                    .put("method", l.method)
                                    .put("path", l.path)
                                    .put("client_ip", l.clientIp)
                                    .put("status_code", l.statusCode)
                                    .put("latency_ms", l.latencyMs)
                                    .put("model_name", l.modelName)
                                    .put("tokens_out", l.tokensOut)
                                    .put("error", l.errorMessage)
                            )
                        }
                        writeJson(output, 200, "OK", JSONObject().put("logs", arr).toString(), cors)
                    }

                    // --- OpenAI-compatible endpoints (/v1/*, /api/*, and bare paths for n8n & OpenAI SDKs) ---
                    method == "GET" && cleanPath in setOf("/v1/models", "/api/models", "/models") -> {
                        statusCode = 200
                        val models = repository.getAllModels()
                        writeJson(output, 200, "OK", OpenAiCompatFormatter.buildModelsListJson(models).toString(), cors)
                    }

                    method == "GET" && (
                        cleanPath.startsWith("/v1/models/") ||
                            cleanPath.startsWith("/api/models/") ||
                            cleanPath.startsWith("/models/")
                        ) -> {
                        val rawId = cleanPath.substringAfter("/models/")
                        val decodedId = runCatching {
                            java.net.URLDecoder.decode(rawId, Charsets.UTF_8.name())
                        }.getOrDefault(rawId)
                        modelName = decodedId
                        val model = repository.getModelByName(decodedId)
                        if (model == null) {
                            statusCode = 404
                            errorMsg = "The model '$decodedId' does not exist"
                            writeJson(
                                output,
                                404,
                                "Not Found",
                                OpenAiCompatFormatter.openAiErrorJson(errorMsg, "invalid_request_error", "model_not_found"),
                                cors
                            )
                        } else {
                            statusCode = 200
                            writeJson(output, 200, "OK", OpenAiCompatFormatter.buildSingleModelJson(model).toString(), cors)
                        }
                    }

                    method == "POST" && cleanPath in setOf(
                        "/v1/chat/completions",
                        "/api/chat/completions",
                        "/chat/completions"
                    ) -> {
                        val json = parseJsonObject(req.body)
                        val requestedModel = json.optString("model")
                        val messages = json.optJSONArray("messages") ?: JSONArray()
                        val stream = json.optBoolean("stream", false)
                        modelName = requestedModel.ifBlank { engine.loadedModel.value?.name.orEmpty() }

                        val ensureResult = ensureModelLoaded(requestedModel)
                        if (ensureResult.isFailure) {
                            statusCode = 404
                            errorMsg = ensureResult.exceptionOrNull()?.message ?: "Kein Modell geladen"
                            writeJson(
                                output,
                                404,
                                "Not Found",
                                OpenAiCompatFormatter.openAiErrorJson(errorMsg, "invalid_request_error", "model_not_found"),
                                cors
                            )
                        } else {
                            val activeModelName = engine.loadedModel.value?.name ?: modelName
                            val (formattedPrompt, sysOverride) = OpenAiCompatFormatter.parseChatMessages(messages)
                            val useTools = json.optBoolean("use_tools", false) && toolRegistry != null
                            val finalSys = if (useTools) {
                                listOf(sysOverride, ToolCallParser.buildSystemPromptAddon(toolRegistry!!.definitions))
                                    .filter { it.isNotBlank() }
                                    .joinToString("\n")
                            } else sysOverride
                            val baseParams = mergeOptions(json.optJSONObject("options"), finalSys)
                            val params = OpenAiCompatFormatter.mergeOpenAiParams(baseParams, json)
                            val resolvedPrompt = if (useTools) {
                                resolvePromptWithOptionalTools(formattedPrompt, params)
                            } else formattedPrompt
                            statusCode = 200
                            tokensOut = handleOpenAiChatCompletions(
                                output = output,
                                modelName = activeModelName,
                                prompt = resolvedPrompt,
                                params = params,
                                stream = stream,
                                cors = cors
                            )
                        }
                    }

                    method == "POST" && cleanPath in setOf(
                        "/v1/responses",
                        "/api/responses",
                        "/responses"
                    ) -> {
                        val json = parseJsonObject(req.body)
                        val requestedModel = json.optString("model")
                        val stream = json.optBoolean("stream", false)
                        modelName = requestedModel.ifBlank { engine.loadedModel.value?.name.orEmpty() }

                        val ensureResult = ensureModelLoaded(requestedModel)
                        if (ensureResult.isFailure) {
                            statusCode = 404
                            errorMsg = ensureResult.exceptionOrNull()?.message ?: "Kein Modell geladen"
                            writeJson(
                                output,
                                404,
                                "Not Found",
                                OpenAiCompatFormatter.openAiErrorJson(errorMsg, "invalid_request_error", "model_not_found"),
                                cors
                            )
                        } else {
                            val activeModelName = engine.loadedModel.value?.name ?: modelName
                            val (formattedPrompt, sysOverride) = OpenAiCompatFormatter.parseResponsesInput(json)
                            val useTools = json.optBoolean("use_tools", false) && toolRegistry != null
                            val finalSys = if (useTools) {
                                listOf(sysOverride, ToolCallParser.buildSystemPromptAddon(toolRegistry!!.definitions))
                                    .filter { it.isNotBlank() }
                                    .joinToString("\n")
                            } else sysOverride
                            val baseParams = mergeOptions(json.optJSONObject("options"), finalSys)
                            val params = OpenAiCompatFormatter.mergeOpenAiParams(baseParams, json)
                            val resolvedPrompt = if (useTools) {
                                resolvePromptWithOptionalTools(formattedPrompt, params)
                            } else formattedPrompt
                            statusCode = 200
                            tokensOut = handleOpenAiResponses(
                                output = output,
                                modelName = activeModelName,
                                prompt = resolvedPrompt,
                                params = params,
                                stream = stream,
                                cors = cors
                            )
                        }
                    }

                    method == "POST" && cleanPath in setOf(
                        "/v1/completions",
                        "/api/completions",
                        "/completions"
                    ) -> {
                        val json = parseJsonObject(req.body)
                        val requestedModel = json.optString("model")
                        val promptText = when (val rawPrompt = json.opt("prompt")) {
                            is String -> rawPrompt
                            is JSONArray -> (0 until rawPrompt.length()).joinToString("\n") { rawPrompt.optString(it) }
                            else -> ""
                        }
                        modelName = requestedModel.ifBlank { engine.loadedModel.value?.name.orEmpty() }

                        val ensureResult = ensureModelLoaded(requestedModel)
                        if (ensureResult.isFailure) {
                            statusCode = 404
                            errorMsg = ensureResult.exceptionOrNull()?.message ?: "Kein Modell geladen"
                            writeJson(
                                output,
                                404,
                                "Not Found",
                                OpenAiCompatFormatter.openAiErrorJson(errorMsg, "invalid_request_error", "model_not_found"),
                                cors
                            )
                        } else {
                            val activeModelName = engine.loadedModel.value?.name ?: modelName
                            val baseParams = mergeOptions(json.optJSONObject("options"), "")
                            val params = OpenAiCompatFormatter.mergeOpenAiParams(baseParams, json)
                            val completionId = OpenAiCompatFormatter.newId("cmpl-")
                            val created = OpenAiCompatFormatter.unixNow()
                            val sb = StringBuilder()
                            var totalTokens = 0
                            var errText: String? = null
                            engine.generate(promptText, params).collect { chunk ->
                                if (chunk.errorMessage != null) errText = chunk.errorMessage
                                if (chunk.text.isNotEmpty()) {
                                    sb.append(chunk.text)
                                    totalTokens = chunk.tokensGenerated
                                }
                                if (chunk.isDone) totalTokens = chunk.tokensGenerated.coerceAtLeast(totalTokens)
                            }
                            tokensOut = totalTokens
                            if (errText != null) {
                                statusCode = 500
                                errorMsg = errText.orEmpty()
                                writeJson(
                                    output,
                                    500,
                                    "Internal Server Error",
                                    OpenAiCompatFormatter.openAiErrorJson(errorMsg, "server_error"),
                                    cors
                                )
                            } else {
                                statusCode = 200
                                val resp = OpenAiCompatFormatter.buildTextCompletionJson(
                                    id = completionId,
                                    created = created,
                                    modelName = activeModelName,
                                    text = sb.toString(),
                                    completionTokens = totalTokens
                                )
                                writeJson(output, 200, "OK", resp.toString(), cors)
                            }
                        }
                    }

                    // --- Tools & Artifacts HTTP API ---
                    method == "GET" && cleanPath in setOf("/api/tools", "/v1/tools") -> {
                        val reg = toolRegistry
                        if (reg == null) {
                            statusCode = 503
                            errorMsg = "ToolRegistry nicht verfügbar"
                            writeJson(output, 503, "Service Unavailable", errorJson(errorMsg), cors)
                        } else {
                            statusCode = 200
                            writeJson(
                                output,
                                200,
                                "OK",
                                JSONObject().put("tools", reg.definitionsJsonArray()).toString(),
                                cors
                            )
                        }
                    }

                    method == "POST" && cleanPath in setOf("/api/tools/run", "/v1/tools/run") -> {
                        val reg = toolRegistry
                        if (reg == null) {
                            statusCode = 503
                            errorMsg = "ToolRegistry nicht verfügbar"
                            writeJson(output, 503, "Service Unavailable", errorJson(errorMsg), cors)
                        } else {
                            val json = parseJsonObject(req.body)
                            val toolName = json.optString("name").ifBlank { json.optString("tool") }.trim()
                            val args = json.optJSONObject("arguments")
                                ?: json.optJSONObject("args")
                                ?: JSONObject()
                            if (toolName.isBlank()) {
                                statusCode = 400
                                errorMsg = "Feld 'name' (Tool-Name) fehlt"
                                writeJson(output, 400, "Bad Request", errorJson(errorMsg), cors)
                            } else {
                                val result = reg.execute(
                                    ToolCallRequest(
                                        name = toolName,
                                        arguments = args,
                                        source = ToolSource.API
                                    )
                                )
                                statusCode = if (result.success) 200 else 400
                                if (!result.success) errorMsg = result.summary
                                writeJson(
                                    output,
                                    statusCode,
                                    if (result.success) "OK" else "Bad Request",
                                    result.toApiJson().toString(),
                                    cors
                                )
                            }
                        }
                    }

                    method == "GET" && cleanPath in setOf("/api/artifacts", "/v1/artifacts") -> {
                        statusCode = 200
                        val list = repository.getAllArtifacts()
                        val arr = JSONArray()
                        list.forEach { a ->
                            arr.put(
                                JSONObject()
                                    .put("id", a.id)
                                    .put("file_name", a.fileName)
                                    .put("extension", a.extension)
                                    .put("mime_type", a.mimeType)
                                    .put("size_bytes", a.sizeBytes)
                                    .put("source_tool", a.sourceTool)
                                    .put("created_at", a.createdAt)
                                    .put("updated_at", a.updatedAt)
                            )
                        }
                        writeJson(output, 200, "OK", JSONObject().put("artifacts", arr).toString(), cors)
                    }

                    method == "POST" && cleanPath in setOf("/api/artifacts", "/v1/artifacts") -> {
                        val json = parseJsonObject(req.body)
                        val fileName = json.optString("file_name").ifBlank { json.optString("filename") }.ifBlank { "artefakt.md" }
                        val content = json.optString("content")
                        if (content.isEmpty()) {
                            statusCode = 400
                            errorMsg = "Feld 'content' darf nicht leer sein"
                            writeJson(output, 400, "Bad Request", errorJson(errorMsg), cors)
                        } else {
                            val saved = repository.saveArtifact(fileName, content, sourceTool = "http_api")
                            statusCode = 201
                            val obj = JSONObject()
                                .put("id", saved.id)
                                .put("file_name", saved.fileName)
                                .put("extension", saved.extension)
                                .put("mime_type", saved.mimeType)
                                .put("size_bytes", saved.sizeBytes)
                                .put("source_tool", saved.sourceTool)
                                .put("created_at", saved.createdAt)
                                .put("updated_at", saved.updatedAt)
                            writeJson(output, 201, "Created", obj.toString(), cors)
                        }
                    }

                    method == "GET" && (cleanPath.startsWith("/api/artifacts/") || cleanPath.startsWith("/v1/artifacts/")) -> {
                        val rawId = cleanPath.substringAfter("/artifacts/").toLongOrNull()
                        val artifact = rawId?.let { repository.getArtifactById(it) }
                        if (artifact == null) {
                            statusCode = 404
                            errorMsg = "Artefakt nicht gefunden"
                            writeJson(output, 404, "Not Found", errorJson(errorMsg), cors)
                        } else {
                            val content = repository.readArtifactContent(artifact)
                            statusCode = 200
                            val obj = JSONObject()
                                .put("id", artifact.id)
                                .put("file_name", artifact.fileName)
                                .put("extension", artifact.extension)
                                .put("mime_type", artifact.mimeType)
                                .put("size_bytes", artifact.sizeBytes)
                                .put("source_tool", artifact.sourceTool)
                                .put("content", content)
                                .put("created_at", artifact.createdAt)
                                .put("updated_at", artifact.updatedAt)
                            writeJson(output, 200, "OK", obj.toString(), cors)
                        }
                    }

                    method == "DELETE" && (cleanPath.startsWith("/api/artifacts/") || cleanPath.startsWith("/v1/artifacts/")) -> {
                        val rawId = cleanPath.substringAfter("/artifacts/").toLongOrNull()
                        val deleted = rawId?.let { repository.deleteArtifact(it) } ?: false
                        if (!deleted) {
                            statusCode = 404
                            errorMsg = "Artefakt nicht gefunden"
                            writeJson(output, 404, "Not Found", errorJson(errorMsg), cors)
                        } else {
                            statusCode = 200
                            writeJson(output, 200, "OK", JSONObject().put("status", "deleted").toString(), cors)
                        }
                    }

                    else -> {
                        statusCode = 404
                        errorMsg = "Endpoint not found: $cleanPath"
                        writeJson(output, 404, "Not Found", errorJson(errorMsg), cors)
                    }
                }
            } catch (e: Exception) {
                errorMsg = e.message ?: "Internal server error"
                Log.e(TAG, "HTTP handler error on $method $rawPath", e)
            } finally {
                val activeAfter = activeRequests.decrementAndGet().coerceAtLeast(0)
                onStatsChanged(activeAfter, totalRequests.get())
                if (rawPath != "/api/status" && rawPath != "/api/logs") {
                    val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                    runCatching {
                        repository.recordLog(
                            RequestLogEntity(
                                timestamp = System.currentTimeMillis(),
                                method = method,
                                path = rawPath,
                                clientIp = clientIp,
                                statusCode = statusCode,
                                latencyMs = latency,
                                modelName = modelName,
                                tokensOut = tokensOut,
                                errorMessage = errorMsg,
                                requestPreview = preview
                            )
                        )
                    }
                }
            }
        }
    }

    private suspend fun resolvePromptWithOptionalTools(
        initialPrompt: String,
        params: GenerationParams
    ): String {
        val reg = toolRegistry ?: return initialPrompt
        var prompt = initialPrompt
        val allowed = reg.definitions.map { it.name }.toSet()
        repeat(2) {
            val sb = StringBuilder()
            engine.generate(prompt, params).collect { chunk ->
                if (chunk.text.isNotEmpty()) sb.append(chunk.text)
            }
            val call = ToolCallParser.parseFirstToolCall(sb.toString(), allowed, ToolSource.API)
                ?: return prompt
            val res = reg.execute(call)
            prompt = "$prompt\n\n[TOOL_RESULT ${res.toolName}]:\n${res.outputText}\n\nAntworte jetzt präzise auf Deutsch anhand dieses Werkzeug-Ergebnisses."
        }
        return prompt
    }

    private suspend fun ensureModelLoaded(requestedName: String): Result<Unit> {
        val current = engine.loadedModel.value
        if (current != null && (requestedName.isBlank() || current.name.equals(requestedName, ignoreCase = true))) {
            return Result.success(Unit)
        }
        val target = if (requestedName.isNotBlank()) {
            repository.getModelByName(requestedName)
                ?: repository.getAllModels().firstOrNull { it.name.contains(requestedName, ignoreCase = true) }
        } else {
            repository.getAllModels().firstOrNull()
        }
        if (target == null) {
            return Result.failure(IllegalStateException("Modell '${requestedName.ifBlank { "(keines installiert)" }}' nicht gefunden"))
        }
        val loadRes = engine.loadModel(target, settingsStore.current.contextSize)
        if (loadRes.isSuccess) {
            repository.markLoadedModel(target.id)
            onModelStateChanged()
        }
        return loadRes
    }

    private suspend fun handleGenerateStream(
        output: OutputStream,
        modelName: String,
        prompt: String,
        params: GenerationParams,
        stream: Boolean,
        cors: Boolean
    ): Int {
        var totalTokens = 0
        val sb = StringBuilder()
        var durationNs = 0L
        var errText: String? = null

        if (stream) startChunkedJsonHeader(output, cors)

        engine.generate(prompt, params).collect { chunk ->
            if (chunk.errorMessage != null) {
                errText = chunk.errorMessage
            }
            if (chunk.text.isNotEmpty()) {
                sb.append(chunk.text)
                totalTokens = chunk.tokensGenerated
                if (stream) {
                    val item = JSONObject()
                        .put("model", modelName)
                        .put("created_at", isoNow())
                        .put("response", chunk.text)
                        .put("done", false)
                    writeChunk(output, item.toString() + "\n")
                }
            }
            if (chunk.isDone) {
                durationNs = chunk.durationMs * 1_000_000L
                totalTokens = chunk.tokensGenerated.coerceAtLeast(totalTokens)
            }
        }

        val finalObj = JSONObject()
            .put("model", modelName)
            .put("created_at", isoNow())
            .put("response", if (stream) "" else sb.toString())
            .put("done", true)
            .put("total_duration", durationNs)
            .put("eval_count", totalTokens)
        if (errText != null) finalObj.put("error", errText)

        if (stream) {
            writeChunk(output, finalObj.toString() + "\n")
            endChunked(output)
        } else {
            val code = if (errText != null) 500 else 200
            writeJson(output, code, if (code == 200) "OK" else "Error", finalObj.toString(), cors)
        }
        return totalTokens
    }

    private suspend fun handleChatStream(
        output: OutputStream,
        modelName: String,
        prompt: String,
        params: GenerationParams,
        stream: Boolean,
        cors: Boolean
    ): Int {
        var totalTokens = 0
        val sb = StringBuilder()
        var durationNs = 0L
        var errText: String? = null

        if (stream) startChunkedJsonHeader(output, cors)

        engine.generate(prompt, params).collect { chunk ->
            if (chunk.errorMessage != null) errText = chunk.errorMessage
            if (chunk.text.isNotEmpty()) {
                sb.append(chunk.text)
                totalTokens = chunk.tokensGenerated
                if (stream) {
                    val msgObj = JSONObject().put("role", "assistant").put("content", chunk.text)
                    val item = JSONObject()
                        .put("model", modelName)
                        .put("created_at", isoNow())
                        .put("message", msgObj)
                        .put("done", false)
                    writeChunk(output, item.toString() + "\n")
                }
            }
            if (chunk.isDone) {
                durationNs = chunk.durationMs * 1_000_000L
                totalTokens = chunk.tokensGenerated.coerceAtLeast(totalTokens)
            }
        }

        val finalMsg = JSONObject().put("role", "assistant").put("content", if (stream) "" else sb.toString())
        val finalObj = JSONObject()
            .put("model", modelName)
            .put("created_at", isoNow())
            .put("message", finalMsg)
            .put("done", true)
            .put("total_duration", durationNs)
            .put("eval_count", totalTokens)
        if (errText != null) finalObj.put("error", errText)

        if (stream) {
            writeChunk(output, finalObj.toString() + "\n")
            endChunked(output)
        } else {
            val code = if (errText != null) 500 else 200
            writeJson(output, code, if (code == 200) "OK" else "Error", finalObj.toString(), cors)
        }
        return totalTokens
    }

    private suspend fun handleOpenAiChatCompletions(
        output: OutputStream,
        modelName: String,
        prompt: String,
        params: GenerationParams,
        stream: Boolean,
        cors: Boolean
    ): Int {
        val completionId = OpenAiCompatFormatter.newId("chatcmpl-")
        val created = OpenAiCompatFormatter.unixNow()
        var totalTokens = 0
        val sb = StringBuilder()
        var errText: String? = null

        if (stream) {
            startSseHeader(output, cors)
            val initialChunk = OpenAiCompatFormatter.buildChatCompletionChunkJson(
                id = completionId,
                created = created,
                modelName = modelName,
                delta = JSONObject().put("role", "assistant").put("content", ""),
                finishReason = null
            )
            writeSseEvent(output, initialChunk.toString())
        }

        engine.generate(prompt, params).collect { chunk ->
            if (chunk.errorMessage != null) errText = chunk.errorMessage
            if (chunk.text.isNotEmpty()) {
                sb.append(chunk.text)
                totalTokens = chunk.tokensGenerated
                if (stream) {
                    val deltaChunk = OpenAiCompatFormatter.buildChatCompletionChunkJson(
                        id = completionId,
                        created = created,
                        modelName = modelName,
                        delta = JSONObject().put("content", chunk.text),
                        finishReason = null
                    )
                    writeSseEvent(output, deltaChunk.toString())
                }
            }
            if (chunk.isDone) {
                totalTokens = chunk.tokensGenerated.coerceAtLeast(totalTokens)
            }
        }

        if (stream) {
            val endChunk = OpenAiCompatFormatter.buildChatCompletionChunkJson(
                id = completionId,
                created = created,
                modelName = modelName,
                delta = JSONObject(),
                finishReason = if (errText != null) "length" else "stop"
            )
            writeSseEvent(output, endChunk.toString())
            writeSseEvent(output, "[DONE]")
        } else {
            if (errText != null) {
                writeJson(
                    output,
                    500,
                    "Internal Server Error",
                    OpenAiCompatFormatter.openAiErrorJson(errText.orEmpty(), "server_error"),
                    cors
                )
            } else {
                val resp = OpenAiCompatFormatter.buildChatCompletionJson(
                    id = completionId,
                    created = created,
                    modelName = modelName,
                    content = sb.toString(),
                    completionTokens = totalTokens
                )
                writeJson(output, 200, "OK", resp.toString(), cors)
            }
        }
        return totalTokens
    }

    private suspend fun handleOpenAiResponses(
        output: OutputStream,
        modelName: String,
        prompt: String,
        params: GenerationParams,
        stream: Boolean,
        cors: Boolean
    ): Int {
        val responseId = OpenAiCompatFormatter.newId("resp_")
        val messageId = OpenAiCompatFormatter.newId("msg_")
        val createdAt = OpenAiCompatFormatter.unixNow()
        var totalTokens = 0
        val sb = StringBuilder()
        var errText: String? = null

        if (stream) {
            startSseHeader(output, cors)
            val createdObj = OpenAiCompatFormatter.buildResponseObjectJson(
                id = responseId,
                createdAt = createdAt,
                modelName = modelName,
                status = "in_progress",
                messageId = messageId,
                text = "",
                params = params,
                includeOutputItem = false
            )
            writeSseEvent(
                output,
                JSONObject().put("type", "response.created").put("response", createdObj).toString(),
                eventName = "response.created"
            )
            val itemObj = JSONObject()
                .put("id", messageId)
                .put("type", "message")
                .put("status", "in_progress")
                .put("role", "assistant")
                .put("content", JSONArray())
            writeSseEvent(
                output,
                JSONObject()
                    .put("type", "response.output_item.added")
                    .put("output_index", 0)
                    .put("item", itemObj)
                    .toString(),
                eventName = "response.output_item.added"
            )
            val partObj = JSONObject()
                .put("type", "output_text")
                .put("text", "")
                .put("annotations", JSONArray())
            writeSseEvent(
                output,
                JSONObject()
                    .put("type", "response.content_part.added")
                    .put("item_id", messageId)
                    .put("output_index", 0)
                    .put("content_index", 0)
                    .put("part", partObj)
                    .toString(),
                eventName = "response.content_part.added"
            )
        }

        engine.generate(prompt, params).collect { chunk ->
            if (chunk.errorMessage != null) errText = chunk.errorMessage
            if (chunk.text.isNotEmpty()) {
                sb.append(chunk.text)
                totalTokens = chunk.tokensGenerated
                if (stream) {
                    writeSseEvent(
                        output,
                        JSONObject()
                            .put("type", "response.output_text.delta")
                            .put("item_id", messageId)
                            .put("output_index", 0)
                            .put("content_index", 0)
                            .put("delta", chunk.text)
                            .toString(),
                        eventName = "response.output_text.delta"
                    )
                }
            }
            if (chunk.isDone) {
                totalTokens = chunk.tokensGenerated.coerceAtLeast(totalTokens)
            }
        }

        val fullText = sb.toString()
        if (stream) {
            writeSseEvent(
                output,
                JSONObject()
                    .put("type", "response.output_text.done")
                    .put("item_id", messageId)
                    .put("output_index", 0)
                    .put("content_index", 0)
                    .put("text", fullText)
                    .toString(),
                eventName = "response.output_text.done"
            )
            val donePart = JSONObject()
                .put("type", "output_text")
                .put("text", fullText)
                .put("annotations", JSONArray())
            writeSseEvent(
                output,
                JSONObject()
                    .put("type", "response.content_part.done")
                    .put("item_id", messageId)
                    .put("output_index", 0)
                    .put("content_index", 0)
                    .put("part", donePart)
                    .toString(),
                eventName = "response.content_part.done"
            )
            val doneItem = JSONObject()
                .put("id", messageId)
                .put("type", "message")
                .put("status", if (errText != null) "failed" else "completed")
                .put("role", "assistant")
                .put("content", JSONArray().put(donePart))
            writeSseEvent(
                output,
                JSONObject()
                    .put("type", "response.output_item.done")
                    .put("output_index", 0)
                    .put("item", doneItem)
                    .toString(),
                eventName = "response.output_item.done"
            )
            val finalObj = OpenAiCompatFormatter.buildResponseObjectJson(
                id = responseId,
                createdAt = createdAt,
                modelName = modelName,
                status = if (errText != null) "failed" else "completed",
                messageId = messageId,
                text = fullText,
                params = params,
                outputTokens = totalTokens
            )
            writeSseEvent(
                output,
                JSONObject().put("type", "response.completed").put("response", finalObj).toString(),
                eventName = "response.completed"
            )
        } else {
            if (errText != null) {
                writeJson(
                    output,
                    500,
                    "Internal Server Error",
                    OpenAiCompatFormatter.openAiErrorJson(errText.orEmpty(), "server_error"),
                    cors
                )
            } else {
                val resp = OpenAiCompatFormatter.buildResponseObjectJson(
                    id = responseId,
                    createdAt = createdAt,
                    modelName = modelName,
                    status = "completed",
                    messageId = messageId,
                    text = fullText,
                    params = params,
                    outputTokens = totalTokens
                )
                writeJson(output, 200, "OK", resp.toString(), cors)
            }
        }
        return totalTokens
    }

    private fun mergeOptions(options: JSONObject?, systemOverride: String): GenerationParams {
        val base = settingsStore.toGenerationParams(systemOverride)
        if (options == null) return base
        return base.copy(
            temperature = if (options.has("temperature")) options.optDouble("temperature", base.temperature.toDouble()).toFloat() else base.temperature,
            topP = if (options.has("top_p")) options.optDouble("top_p", base.topP.toDouble()).toFloat() else base.topP,
            topK = if (options.has("top_k")) options.optInt("top_k", base.topK) else base.topK,
            maxTokens = if (options.has("num_predict")) options.optInt("num_predict", base.maxTokens) else base.maxTokens
        )
    }

    private fun readHttpRequest(input: BufferedInputStream): RawHttpRequest? {
        val headerBytes = ByteArrayOutputStream()
        var prev3 = -1; var prev2 = -1; var prev1 = -1
        while (true) {
            val b = input.read()
            if (b == -1) return null
            headerBytes.write(b)
            if (prev3 == '\r'.code && prev2 == '\n'.code && prev1 == '\r'.code && b == '\n'.code) break
            if (headerBytes.size() > 64 * 1024) return null
            prev3 = prev2; prev2 = prev1; prev1 = b
        }

        val headerStr = headerBytes.toString(Charsets.UTF_8.name())
        val lines = headerStr.split("\r\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        val reqLine = lines[0].split(" ")
        if (reqLine.size < 2) return null

        val method = reqLine[0].uppercase()
        val path = reqLine[1]
        val headers = mutableMapOf<String, String>()
        for (i in 1 until lines.size) {
            val idx = lines[i].indexOf(':')
            if (idx > 0) {
                headers[lines[i].substring(0, idx).trim().lowercase()] = lines[i].substring(idx + 1).trim()
            }
        }

        val isChunked = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
        val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 8 * 1024 * 1024) ?: 0
        val bodyBytes = when {
            isChunked -> readChunkedBody(input)
            contentLength > 0 -> {
                val buf = ByteArray(contentLength)
                var offset = 0
                while (offset < contentLength) {
                    val read = input.read(buf, offset, contentLength - offset)
                    if (read == -1) break
                    offset += read
                }
                buf.copyOf(offset)
            }
            else -> ByteArray(0)
        }

        return RawHttpRequest(method, path, headers, String(bodyBytes, Charsets.UTF_8))
    }

    private fun readChunkedBody(input: BufferedInputStream, maxBytes: Int = 8 * 1024 * 1024): ByteArray {
        val result = ByteArrayOutputStream()
        while (result.size() < maxBytes) {
            val sizeLine = StringBuilder()
            while (true) {
                val b = input.read()
                if (b == -1) return result.toByteArray()
                if (b == '\n'.code) break
                if (b != '\r'.code) sizeLine.append(b.toChar())
            }
            val chunkSize = sizeLine.toString().substringBefore(';').trim().toIntOrNull(16) ?: break
            if (chunkSize <= 0) break
            var remaining = chunkSize.coerceAtMost(maxBytes - result.size())
            val buf = ByteArray(minOf(remaining, 16 * 1024))
            while (remaining > 0) {
                val read = input.read(buf, 0, minOf(buf.size, remaining))
                if (read == -1) return result.toByteArray()
                result.write(buf, 0, read)
                remaining -= read
            }
            // consume trailing CRLF after chunk payload
            input.read()
            input.read()
        }
        return result.toByteArray()
    }

    private fun writeJson(output: OutputStream, code: Int, reason: String, json: String, cors: Boolean) {
        writeResponse(output, code, reason, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8), cors)
    }

    private fun writeResponse(
        output: OutputStream,
        code: Int,
        reason: String,
        contentType: String,
        body: ByteArray,
        cors: Boolean
    ) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 $code $reason\r\n")
        sb.append("Content-Type: $contentType\r\n")
        sb.append("Content-Length: ${body.size}\r\n")
        sb.append("Connection: close\r\n")
        if (cors) {
            sb.append("Access-Control-Allow-Origin: *\r\n")
            sb.append("Access-Control-Allow-Methods: GET, POST, DELETE, OPTIONS\r\n")
            sb.append("Access-Control-Allow-Headers: Content-Type, Authorization, x-api-key, OpenAI-Beta\r\n")
        }
        sb.append("\r\n")
        output.write(sb.toString().toByteArray(Charsets.UTF_8))
        if (body.isNotEmpty()) output.write(body)
        output.flush()
    }

    private fun startChunkedJsonHeader(output: OutputStream, cors: Boolean) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 200 OK\r\n")
        sb.append("Content-Type: application/x-ndjson; charset=utf-8\r\n")
        sb.append("Transfer-Encoding: chunked\r\n")
        sb.append("Cache-Control: no-cache\r\n")
        sb.append("Connection: close\r\n")
        if (cors) {
            sb.append("Access-Control-Allow-Origin: *\r\n")
            sb.append("Access-Control-Allow-Methods: GET, POST, DELETE, OPTIONS\r\n")
            sb.append("Access-Control-Allow-Headers: Content-Type, Authorization, x-api-key, OpenAI-Beta\r\n")
        }
        sb.append("\r\n")
        output.write(sb.toString().toByteArray(Charsets.UTF_8))
        output.flush()
    }

    private fun startSseHeader(output: OutputStream, cors: Boolean) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 200 OK\r\n")
        sb.append("Content-Type: text/event-stream; charset=utf-8\r\n")
        sb.append("Cache-Control: no-cache\r\n")
        sb.append("X-Accel-Buffering: no\r\n")
        sb.append("Connection: close\r\n")
        if (cors) {
            sb.append("Access-Control-Allow-Origin: *\r\n")
            sb.append("Access-Control-Allow-Methods: GET, POST, DELETE, OPTIONS\r\n")
            sb.append("Access-Control-Allow-Headers: Content-Type, Authorization, x-api-key, OpenAI-Beta\r\n")
        }
        sb.append("\r\n")
        output.write(sb.toString().toByteArray(Charsets.UTF_8))
        output.flush()
    }

    private fun writeSseEvent(output: OutputStream, data: String, eventName: String? = null) {
        val sb = StringBuilder()
        if (!eventName.isNullOrBlank()) {
            sb.append("event: ").append(eventName).append("\n")
        }
        sb.append("data: ").append(data).append("\n\n")
        output.write(sb.toString().toByteArray(Charsets.UTF_8))
        output.flush()
    }

    private fun writeChunk(output: OutputStream, text: String) {
        val data = text.toByteArray(Charsets.UTF_8)
        output.write("${data.size.toString(16)}\r\n".toByteArray(Charsets.US_ASCII))
        output.write(data)
        output.write("\r\n".toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    private fun endChunked(output: OutputStream) {
        output.write("0\r\n\r\n".toByteArray(Charsets.US_ASCII))
        output.flush()
    }

    private data class RawHttpRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: String
    )

    companion object {
        private const val TAG = "OllamaHttpServer"
        const val OLLAMA_COMPAT_VERSION = "0.6.0-ollanode"

        fun errorJson(message: String): String =
            JSONObject().put("error", message).toString()

        fun parseJsonObject(raw: String): JSONObject =
            if (raw.isBlank()) JSONObject() else runCatching { JSONObject(raw) }.getOrDefault(JSONObject())

        fun isoNow(): String {
            val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            fmt.timeZone = TimeZone.getTimeZone("UTC")
            return fmt.format(Date())
        }

        fun buildTagsJson(models: List<LocalModelEntity>): JSONObject {
            val arr = JSONArray()
            models.forEach { m ->
                arr.put(
                    JSONObject()
                        .put("name", m.name)
                        .put("model", m.name)
                        .put("modified_at", isoNow())
                        .put("size", m.sizeBytes)
                        .put("digest", m.digest.ifBlank { "ollanode-local" })
                        .put(
                            "details",
                            JSONObject()
                                .put("format", "gguf")
                                .put("family", m.family)
                                .put("parameter_size", m.parameterSize)
                                .put("quantization_level", m.quantization)
                        )
                )
            }
            return JSONObject().put("models", arr)
        }

        fun buildPsJson(loaded: LocalModelEntity?): JSONObject {
            val arr = JSONArray()
            if (loaded != null) {
                arr.put(
                    JSONObject()
                        .put("name", loaded.name)
                        .put("model", loaded.name)
                        .put("size", loaded.sizeBytes)
                        .put("size_vram", loaded.sizeBytes)
                        .put("digest", loaded.digest.ifBlank { "ollanode-local" })
                        .put(
                            "details",
                            JSONObject()
                                .put("format", "gguf")
                                .put("family", loaded.family)
                                .put("parameter_size", loaded.parameterSize)
                                .put("quantization_level", loaded.quantization)
                        )
                )
            }
            return JSONObject().put("models", arr)
        }

        fun buildShowJson(model: LocalModelEntity): JSONObject {
            return JSONObject()
                .put("modelfile", "FROM ${model.fileName}")
                .put("parameters", "format gguf\nquantization ${model.quantization}")
                .put(
                    "details",
                    JSONObject()
                        .put("format", "gguf")
                        .put("family", model.family)
                        .put("parameter_size", model.parameterSize)
                        .put("quantization_level", model.quantization)
                )
        }

        fun formatChatMessages(messages: JSONArray): Pair<String, String> {
            val sysParts = mutableListOf<String>()
            val transcript = StringBuilder()
            for (i in 0 until messages.length()) {
                val obj = messages.optJSONObject(i) ?: continue
                val role = obj.optString("role").lowercase()
                val content = obj.optString("content")
                when (role) {
                    "system" -> sysParts.add(content)
                    "user" -> transcript.append("User: ").append(content).append('\n')
                    "assistant" -> transcript.append("Assistant: ").append(content).append('\n')
                }
            }
            return transcript.toString().trim() to sysParts.joinToString("\n")
        }
    }
}
