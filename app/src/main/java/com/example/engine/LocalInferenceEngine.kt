package com.example.engine

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.data.local.LocalModelEntity
import com.example.data.model.GenerationChunk
import com.example.data.model.GenerationParams
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.nehuatl.llamacpp.LlamaHelper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

interface LocalInferenceEngine {
    val loadedModel: StateFlow<LocalModelEntity?>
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
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inferenceMutex = Mutex()
    private val llmEvents = MutableSharedFlow<LlamaHelper.LLMEvent>(extraBufferCapacity = 256)
    private val stopRequested = AtomicBoolean(false)

    private val _loadedModel = MutableStateFlow<LocalModelEntity?>(null)
    override val loadedModel: StateFlow<LocalModelEntity?> = _loadedModel.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    override val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private val _isNativeReady = MutableStateFlow(false)
    override val isNativeReady: StateFlow<Boolean> = _isNativeReady.asStateFlow()

    private var llamaHelper: LlamaHelper? = null

    private fun ensureHelper(): Result<LlamaHelper> {
        llamaHelper?.let { return Result.success(it) }
        return runCatching {
            val helper = LlamaHelper(
                contentResolver = appContext.contentResolver,
                scope = engineScope,
                sharedFlow = llmEvents
            )
            llamaHelper = helper
            _isNativeReady.value = true
            helper
        }.onFailure { err ->
            Log.e(TAG, "Failed to initialize native llama.cpp engine", err)
            _isNativeReady.value = false
        }
    }

    override suspend fun loadModel(model: LocalModelEntity, contextLength: Int): Result<Unit> =
        inferenceMutex.withLock {
            withContext(Dispatchers.IO) {
                val helper = ensureHelper().getOrElse {
                    return@withContext Result.failure(
                        IllegalStateException("Native llama.cpp-Engine konnte nicht geladen werden: ${it.message}")
                    )
                }

                // Resolve URI string cleanly for both internal files and SAF URIs
                val resolvedPath = if (model.isSafUri) {
                    model.storagePath
                } else {
                    val file = File(model.storagePath)
                    if (!file.exists() || !file.canRead()) {
                        return@withContext Result.failure(
                            IllegalStateException("Modelldatei nicht gefunden oder nicht lesbar: ${model.fileName}")
                        )
                    }
                    Uri.fromFile(file).toString()
                }

                runCatching {
                    // Release previous model before loading a new one to avoid OOM
                    if (_loadedModel.value != null) {
                        runCatching { helper.release() }
                        _loadedModel.value = null
                        llamaHelper = null
                    }
                    val activeHelper = ensureHelper().getOrThrow()

                    suspendCancellableCoroutine<Unit> { cont ->
                        var finished = false
                        activeHelper.load(
                            path = resolvedPath,
                            contextLength = contextLength.coerceIn(512, 8192)
                        ) { _ ->
                            if (!finished && cont.isActive) {
                                finished = true
                                cont.resume(Unit)
                            }
                        }
                    }

                    _loadedModel.value = model.copy(isLoaded = true)
                    Unit
                }.onFailure { err ->
                    Log.e(TAG, "Error loading GGUF model ${model.name}", err)
                    _loadedModel.value = null
                }
            }
        }

    override suspend fun unloadModel() {
        inferenceMutex.withLock {
            withContext(Dispatchers.IO) {
                stopRequested.set(true)
                runCatching { llamaHelper?.stopPrediction() }
                runCatching { llamaHelper?.release() }
                llamaHelper = null
                _loadedModel.value = null
                _isGenerating.value = false
            }
        }
    }

    override fun generate(prompt: String, params: GenerationParams): Flow<GenerationChunk> =
        callbackFlow {
            val activeModel = _loadedModel.value
            if (activeModel == null) {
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

            val helper = ensureHelper().getOrElse {
                trySend(
                    GenerationChunk(
                        text = "",
                        isDone = true,
                        errorMessage = "Lokale llama.cpp-Engine nicht verfügbar: ${it.message}"
                    )
                )
                close()
                return@callbackFlow
            }

            val locked = inferenceMutex.tryLock()
            if (!locked) {
                inferenceMutex.lock()
            }

            stopRequested.set(false)
            _isGenerating.value = true
            val startTime = System.currentTimeMillis()
            var tokenCount = 0

            val formattedPrompt = buildPromptWithSystem(prompt, params.systemPrompt)

            val collectorJob = launch(Dispatchers.IO) {
                try {
                    llmEvents.collect { event ->
                        when (event) {
                            is LlamaHelper.LLMEvent.Ongoing -> {
                                if (!stopRequested.get()) {
                                    tokenCount++
                                    val elapsed = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
                                    val tps = tokenCount * 1000.0 / elapsed
                                    trySend(
                                        GenerationChunk(
                                            text = event.word,
                                            isDone = false,
                                            tokensGenerated = tokenCount,
                                            durationMs = elapsed,
                                            tokensPerSec = tps
                                        )
                                    )
                                }
                            }

                            is LlamaHelper.LLMEvent.Done -> {
                                val elapsed = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
                                val tps = tokenCount * 1000.0 / elapsed
                                trySend(
                                    GenerationChunk(
                                        text = "",
                                        isDone = true,
                                        tokensGenerated = tokenCount,
                                        durationMs = elapsed,
                                        tokensPerSec = tps
                                    )
                                )
                                close()
                            }

                            is LlamaHelper.LLMEvent.Error -> {
                                val elapsed = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
                                trySend(
                                    GenerationChunk(
                                        text = "",
                                        isDone = true,
                                        tokensGenerated = tokenCount,
                                        durationMs = elapsed,
                                        errorMessage = event.message
                                    )
                                )
                                close()
                            }

                            else -> Unit
                        }
                    }
                } catch (err: Exception) {
                    trySend(
                        GenerationChunk(
                            text = "",
                            isDone = true,
                            tokensGenerated = tokenCount,
                            durationMs = (System.currentTimeMillis() - startTime).coerceAtLeast(1L),
                            errorMessage = err.message ?: "Fehler während der lokalen Generierung"
                        )
                    )
                    close()
                }
            }

            try {
                helper.predict(formattedPrompt)
            } catch (err: Exception) {
                Log.e(TAG, "predict() failed", err)
                trySend(
                    GenerationChunk(
                        text = "",
                        isDone = true,
                        errorMessage = err.message ?: "Fehler beim Starten der Inferenz"
                    )
                )
                close()
            }

            awaitClose {
                collectorJob.cancel()
                if (stopRequested.get()) {
                    runCatching { helper.stopPrediction() }
                }
                _isGenerating.value = false
                if (inferenceMutex.isLocked) {
                    inferenceMutex.unlock()
                }
            }
        }.flowOn(Dispatchers.IO)

    override fun stopGeneration() {
        stopRequested.set(true)
        runCatching { llamaHelper?.stopPrediction() }
        _isGenerating.value = false
    }

    override fun release() {
        stopRequested.set(true)
        runCatching { llamaHelper?.release() }
        llamaHelper = null
        _loadedModel.value = null
        _isGenerating.value = false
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
    }
}
