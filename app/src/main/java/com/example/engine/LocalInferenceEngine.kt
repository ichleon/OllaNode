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

    suspend fun loadModel(model: LocalModelEntity, contextLength: Int = 2048): Result<Unit>
    suspend fun unloadModel()
    fun generate(prompt: String, params: GenerationParams): Flow<GenerationChunk>
    fun stopGeneration()
    fun release()
}

class LlamaCppInferenceEngine(context: Context) : LocalInferenceEngine {
    private val appContext = context.applicationContext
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

    private var llamaAndroid: LlamaAndroid? = null
    private var currentContextId: Int? = null

    @Volatile
    private var activeTokenSink: ((String) -> Unit)? = null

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
                        "lora_scaled" to 1.0
                    )

                    val result = engine.startEngine(params) { token ->
                        activeTokenSink?.invoke(token)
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

            val formattedPrompt = buildPromptWithSystem(prompt, params.systemPrompt)
            val maxCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            val completionParams = mapOf<String, Any>(
                "prompt" to formattedPrompt,
                "emit_partial_completion" to true,
                "temperature" to params.temperature.toDouble(),
                "top_p" to params.topP.toDouble(),
                "top_k" to params.topK,
                "n_predict" to params.maxTokens,
                "n_threads" to params.threads.coerceIn(1, maxCores)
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

    private fun buildPromptWithSystem(prompt: String, systemPrompt: String): String {
        val sys = systemPrompt.trim()
        return if (sys.isEmpty()) {
            prompt
        } else {
            "<|system|>\n$sys\n<|user|>\n$prompt\n<|assistant|>\n"
        }
    }

    companion object {
        private const val TAG = "OllaNodeEngine"
        private const val MB = 1024L * 1024L
    }
}
