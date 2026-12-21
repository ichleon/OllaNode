package com.example.engine

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.data.local.LocalModelEntity
import com.example.data.model.GenerationChunk
import com.example.data.model.GenerationParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.nehuatl.llamacpp.LlamaAndroid
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

interface LocalInferenceEngine {
    val loadedModel: StateFlow<LocalModelEntity?>
    val activeLoadPlan: StateFlow<ModelLoadPlan?>
    val isGenerating: StateFlow<Boolean>
    val isNativeReady: StateFlow<Boolean>
    val lastCrashNotice: StateFlow<String?>

    suspend fun loadModel(model: LocalModelEntity, contextLength: Int = 2048): Result<Unit>
    suspend fun unloadModel()
    fun generate(prompt: String, params: GenerationParams): Flow<GenerationChunk>
    fun stopGeneration()
    fun dismissCrashNotice()
    fun release()
}

class LlamaCppInferenceEngine(context: Context) : LocalInferenceEngine {
    private val appContext = context.applicationContext
    private val guardPrefs = appContext.getSharedPreferences(GUARD_PREFS_NAME, Context.MODE_PRIVATE)
    private val inferenceMutex = Mutex()
    private val stopRequested = AtomicBoolean(false)

    private val _loadedModel = MutableStateFlow<LocalModelEntity?>(null)
    override val loadedModel: StateFlow<LocalModelEntity?> = _loadedModel.asStateFlow()

    private val _activeLoadPlan = MutableStateFlow<ModelLoadPlan?>(null)
    override val activeLoadPlan: StateFlow<ModelLoadPlan?> = _activeLoadPlan.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    override val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private val _isNativeReady = MutableStateFlow(false)
    override val isNativeReady: StateFlow<Boolean> = _isNativeReady.asStateFlow()

    private val _lastCrashNotice = MutableStateFlow<String?>(consumePendingCrashGuard())
    override val lastCrashNotice: StateFlow<String?> = _lastCrashNotice.asStateFlow()

    private var llamaAndroid: LlamaAndroid? = null
    private var currentContextId: Int? = null

    @Volatile
    private var activeTokenSink: ((String) -> Unit)? = null

    private fun consumePendingCrashGuard(): String? {
        val pending = guardPrefs.getString(KEY_PENDING_LOAD, null) ?: return null
        guardPrefs.edit().remove(KEY_PENDING_LOAD).commit()
        val parts = pending.split('|')
        val name = parts.getOrNull(0).orEmpty().ifBlank { "Modell" }
        val sizeMb = parts.getOrNull(1)?.toLongOrNull()?.div(MB) ?: 0L
        val mode = parts.getOrNull(2).orEmpty()
        val sizeText = if (sizeMb > 0L) " (${sizeMb} MB)" else ""
        return "Der letzte Ladevorgang von „$name“$sizeText [$mode] wurde von Android hart beendet (meist Speichermangel / SIGKILL oder defekte GGUF-Datei). OllaNode hat den Auto-Load gestoppt, um eine Absturzschleife zu verhindern."
    }

    override fun dismissCrashNotice() {
        _lastCrashNotice.value = null
    }

    private fun ensureEngine(): Result<LlamaAndroid> {
        llamaAndroid?.let { return Result.success(it) }
        return runCatching {
            val engine = LlamaAndroid(appContext.contentResolver)
            engine.setContextLimit(1)
            llamaAndroid = engine
            _isNativeReady.value = true
            engine
        }.onFailure { err ->
            Log.e(TAG, "Failed to initialize native llama.cpp engine", err)
            _isNativeReady.value = false
        }
    }

    override suspend fun loadModel(model: LocalModelEntity, contextLength: Int): Result<Unit> =
        inferenceMutex.withLock {
            withContext(Dispatchers.IO) {
                val engine = ensureEngine().getOrElse {
                    return@withContext Result.failure(
                        IllegalStateException("Native llama.cpp-Engine konnte nicht geladen werden: ${it.message}")
                    )
                }

                // Resolve URI & actual file size cleanly for both internal files and SAF URIs
                val resolvedUri: Uri
                val fileSizeFromFs: Long
                if (model.isSafUri) {
                    resolvedUri = Uri.parse(model.storagePath)
                    fileSizeFromFs = -1L
                } else {
                    val file = File(model.storagePath)
                    if (!file.exists() || !file.canRead()) {
                        return@withContext Result.failure(
                            IllegalStateException("Modelldatei nicht gefunden oder nicht lesbar: ${model.fileName}")
                        )
                    }
                    resolvedUri = Uri.fromFile(file)
                    fileSizeFromFs = file.length()
                }

                runCatching {
                    // Release previous model first so OS can reclaim RAM before evaluating budget
                    releaseCurrentContextLocked()
                    System.gc()

                    val pfd = appContext.contentResolver.openFileDescriptor(resolvedUri, "r")
                        ?: throw IllegalStateException("Konnte Datei-Deskriptor für ${model.fileName} nicht öffnen")

                    val statSize = runCatching { pfd.statSize }.getOrDefault(-1L)
                    val actualSizeBytes = maxOf(model.sizeBytes, fileSizeFromFs, statSize, 0L)

                    val memorySnapshot = MemoryBudgetPlanner.readSnapshot(appContext)
                    val loadPlan = MemoryBudgetPlanner.planLoad(
                        modelSizeBytes = actualSizeBytes,
                        requestedContextLength = contextLength,
                        snapshot = memorySnapshot
                    )

                    // Hard guard BEFORE invoking native llama.cpp — prevents uncatchable SIGKILL
                    if (!loadPlan.canAttemptLoad) {
                        runCatching { pfd.close() }
                        val sizeGb = "%.1f".format(actualSizeBytes / (1024.0 * 1024.0 * 1024.0))
                        val budgetGb = "%.1f".format(memorySnapshot.safeTotalBudgetBytes / (1024.0 * 1024.0 * 1024.0))
                        val totalGb = "%.1f".format(memorySnapshot.totalRamBytes / (1024.0 * 1024.0 * 1024.0))
                        val hint = MemoryBudgetPlanner.recommendedMaxModelHint(memorySnapshot.safeTotalBudgetBytes)
                        throw IllegalStateException(
                            "Modell ist zu groß für dieses Gerät ($sizeGb GB > sicheres Limit $budgetGb GB bei $totalGb GB RAM). " +
                                "Auch mit mmap beendet Android die App wegen CPU_REPACK/Puffer-RAM ohne großen Swap. Empfehlung: $hint."
                        )
                    }

                    Log.i(
                        TAG,
                        "Loading ${model.name}: size=${actualSizeBytes / MB}MB, " +
                            "totalRAM=${memorySnapshot.totalRamBytes / MB}MB, " +
                            "availRAM=${memorySnapshot.availableRamBytes / MB}MB, " +
                            "safeBudget=${memorySnapshot.safeTotalBudgetBytes / MB}MB, " +
                            "mode=${loadPlan.mode}, use_mmap=${loadPlan.useMmap}, " +
                            "n_ctx=${loadPlan.effectiveContextLength}, n_batch=${loadPlan.batchSize}"
                    )

                    val fd = try {
                        pfd.detachFd()
                    } catch (e: Exception) {
                        runCatching { pfd.close() }
                        throw e
                    }

                    val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
                    val params = mapOf<String, Any>(
                        "model" to resolvedUri.toString(),
                        "model_fd" to fd,
                        "use_mmap" to loadPlan.useMmap,
                        "use_mlock" to false,
                        "n_ctx" to loadPlan.effectiveContextLength,
                        "n_batch" to loadPlan.batchSize,
                        "n_threads" to threads,
                        "n_gpu_layers" to 0,
                        "embedding" to false,
                        "vocab_only" to false,
                        "lora" to "",
                        "lora_scaled" to 1.0,
                        "rope_freq_base" to 0.0,
                        "rope_freq_scale" to 0.0
                    )

                    // Flush crash guard synchronously so we detect uncatchable native SIGKILL/SIGABRT on next launch
                    guardPrefs.edit()
                        .putString(KEY_PENDING_LOAD, "${model.name}|$actualSizeBytes|${loadPlan.mode.name}")
                        .commit()

                    val result = try {
                        engine.startEngine(params) { token ->
                            activeTokenSink?.invoke(token)
                        }
                    } finally {
                        guardPrefs.edit().remove(KEY_PENDING_LOAD).commit()
                    }

                    val ctxId = result?.get("contextId") as? Int
                        ?: throw IllegalStateException("Engine lieferte keine gültige contextId zurück")

                    currentContextId = ctxId
                    _activeLoadPlan.value = loadPlan
                    _loadedModel.value = model.copy(
                        sizeBytes = if (actualSizeBytes > 0L) actualSizeBytes else model.sizeBytes,
                        isLoaded = true
                    )
                    Unit
                }.onFailure { err ->
                    guardPrefs.edit().remove(KEY_PENDING_LOAD).commit()
                    Log.e(TAG, "Error loading GGUF model ${model.name}", err)
                    currentContextId = null
                    _activeLoadPlan.value = null
                    _loadedModel.value = null
                }
            }
        }

    override suspend fun unloadModel() {
        inferenceMutex.withLock {
            withContext(Dispatchers.IO) {
                stopRequested.set(true)
                activeTokenSink = null
                releaseCurrentContextLocked()
                _isGenerating.value = false
            }
        }
    }

    override fun generate(prompt: String, params: GenerationParams): Flow<GenerationChunk> =
        callbackFlow {
            val activeModel = _loadedModel.value
            val ctxId = currentContextId
            val engine = llamaAndroid
            if (activeModel == null || ctxId == null || engine == null) {
                trySend(
                    GenerationChunk(
                        text = "",
                        isDone = true,
                        errorMessage = "Kein GGUF-Modell im RAM geladen. Öffne „Modelle“ oder nutze /use <modell>."
                    )
                )
                close()
                return@callbackFlow
            }

            if (!inferenceMutex.tryLock()) {
                inferenceMutex.lock()
            }

            stopRequested.set(false)
            _isGenerating.value = true
            val startTime = System.currentTimeMillis()
            var tokenCount = 0

            val formattedPrompt = buildPromptWithSystem(activeModel, prompt, params.systemPrompt)
            val stopTokens = buildStopTokens(activeModel)
            val maxCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            val completionParams = mapOf<String, Any>(
                "prompt" to formattedPrompt,
                "emit_partial_completion" to true,
                "temperature" to params.temperature.toDouble(),
                "top_p" to params.topP.toDouble(),
                "top_k" to params.topK,
                "n_predict" to params.maxTokens,
                "n_threads" to params.threads.coerceIn(1, maxCores),
                "stop" to stopTokens
            )

            activeTokenSink = { token ->
                if (!stopRequested.get() && token.isNotEmpty()) {
                    tokenCount++
                    val elapsed = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
                    val tps = tokenCount * 1000.0 / elapsed
                    trySend(
                        GenerationChunk(
                            text = token,
                            isDone = false,
                            tokensGenerated = tokenCount,
                            durationMs = elapsed,
                            tokensPerSec = tps
                        )
                    )
                }
            }

            val workerJob = launch(Dispatchers.IO) {
                try {
                    val result = engine.launchCompletion(ctxId, completionParams)
                    val elapsed = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
                    val tps = tokenCount * 1000.0 / elapsed
                    val errText = if (result == null && !stopRequested.get()) {
                        "Fehler während der lokalen Generierung"
                    } else {
                        null
                    }
                    trySend(
                        GenerationChunk(
                            text = "",
                            isDone = true,
                            tokensGenerated = tokenCount,
                            durationMs = elapsed,
                            tokensPerSec = tps,
                            errorMessage = errText
                        )
                    )
                } catch (err: Exception) {
                    Log.e(TAG, "launchCompletion() failed", err)
                    val elapsed = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
                    trySend(
                        GenerationChunk(
                            text = "",
                            isDone = true,
                            tokensGenerated = tokenCount,
                            durationMs = elapsed,
                            errorMessage = err.message ?: "Fehler beim Starten der Inferenz"
                        )
                    )
                } finally {
                    close()
                }
            }

            awaitClose {
                activeTokenSink = null
                if (stopRequested.get()) {
                    // Best-effort cancellation on a separate coroutine since stopCompletion is suspend
                    workerJob.cancel()
                    kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                        runCatching { engine.stopCompletion(ctxId) }
                    }
                } else {
                    workerJob.cancel()
                }
                _isGenerating.value = false
                if (inferenceMutex.isLocked) {
                    inferenceMutex.unlock()
                }
            }
        }.flowOn(Dispatchers.IO)

    override fun stopGeneration() {
        stopRequested.set(true)
        activeTokenSink = null
        val engine = llamaAndroid
        val ctxId = currentContextId
        if (engine != null && ctxId != null) {
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                runCatching { engine.stopCompletion(ctxId) }
            }
        }
        _isGenerating.value = false
    }

    override fun release() {
        stopRequested.set(true)
        activeTokenSink = null
        releaseCurrentContextLocked()
        _isGenerating.value = false
    }

    private fun releaseCurrentContextLocked() {
        val ctxId = currentContextId
        if (ctxId != null) {
            runCatching { llamaAndroid?.releaseContext(ctxId) }
        }
        currentContextId = null
        _loadedModel.value = null
        _activeLoadPlan.value = null
    }

    private fun buildPromptWithSystem(model: LocalModelEntity, prompt: String, systemPrompt: String): String {
        val sys = systemPrompt.trim()
        val key = "${model.family} ${model.name} ${model.fileName}".lowercase()
        return when {
            "qwen" in key || "smollm" in key || "deepseek" in key -> {
                buildString {
                    if (sys.isNotEmpty()) {
                        append("<|im_start|>system\n").append(sys).append("<|im_end|>\n")
                    }
                    append("<|im_start|>user\n").append(prompt).append("<|im_end|>\n<|im_start|>assistant\n")
                }
            }
            "llama" in key -> {
                buildString {
                    append("<|begin_of_text|>")
                    if (sys.isNotEmpty()) {
                        append("<|start_header_id|>system<|end_header_id|>\n\n").append(sys).append("<|eot_id|>")
                    }
                    append("<|start_header_id|>user<|end_header_id|>\n\n").append(prompt).append("<|eot_id|><|start_header_id|>assistant<|end_header_id|>\n\n")
                }
            }
            else -> {
                if (sys.isEmpty()) prompt
                else "<|system|>\n$sys\n<|user|>\n$prompt\n<|assistant|>\n"
            }
        }
    }

    private fun buildStopTokens(model: LocalModelEntity): List<String> {
        val key = "${model.family} ${model.name} ${model.fileName}".lowercase()
        return when {
            "qwen" in key || "smollm" in key || "deepseek" in key -> listOf("<|im_end|>", "<|endoftext|>")
            "llama" in key -> listOf("<|eot_id|>", "<|end_of_text|>")
            else -> listOf("<|im_end|>", "<|eot_id|>", "<|endoftext|>")
        }
    }

    companion object {
        private const val TAG = "OllaNodeEngine"
        private const val MB = 1024L * 1024L
        private const val GUARD_PREFS_NAME = "ollanode_native_guard"
        private const val KEY_PENDING_LOAD = "pending_native_load"
    }
}
