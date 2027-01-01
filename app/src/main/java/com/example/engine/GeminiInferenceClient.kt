package com.example.engine

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout

sealed interface GeminiStreamEvent {
    data class Started(val modelName: String) : GeminiStreamEvent
    data class Delta(val text: String, val modelName: String) : GeminiStreamEvent
    data class Done(val fullText: String, val modelName: String, val durationMs: Long) : GeminiStreamEvent
    data class Error(val message: String, val modelName: String) : GeminiStreamEvent
}

class GeminiInferenceClient {
    private val defaultPrimaryModel by lazy {
        // gemini-4-hydrogen defaults to HIGH and rejects MINIMAL with HTTP 400; LOW minimizes latency safely.
        createModel(PRIMARY_MODEL_NAME, ThinkingLevel.LOW, systemPrompt = "")
    }

    private val defaultFallbackModel by lazy {
        createModel(FALLBACK_MODEL_NAME, ThinkingLevel.MINIMAL, systemPrompt = "")
    }

    private fun createModel(
        modelName: String,
        level: ThinkingLevel,
        systemPrompt: String
    ): GenerativeModel {
        val sysContent = systemPrompt.trim().takeIf { it.isNotEmpty() }?.let { sys ->
            content { text(sys) }
        }
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = sysContent
        )
    }

    private fun resolveModels(systemPrompt: String): Pair<GenerativeModel, GenerativeModel> {
        val cleanSys = systemPrompt.trim()
        return if (cleanSys.isEmpty()) {
            defaultPrimaryModel to defaultFallbackModel
        } else {
            createModel(PRIMARY_MODEL_NAME, ThinkingLevel.LOW, cleanSys) to
                createModel(FALLBACK_MODEL_NAME, ThinkingLevel.MINIMAL, cleanSys)
        }
    }

    fun streamGenerate(prompt: String, systemPrompt: String = ""): Flow<GeminiStreamEvent> = flow {
        val startedAt = System.currentTimeMillis()
        var currentModelName = PRIMARY_MODEL_NAME
        val (primary, fallback) = try {
            resolveModels(systemPrompt)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize Gemini model", e)
            emit(
                GeminiStreamEvent.Error(
                    message = e.localizedMessage ?: "Gemini konnte nicht initialisiert werden.",
                    modelName = currentModelName
                )
            )
            return@flow
        }

        suspend fun streamAttempt(model: GenerativeModel, modelName: String): String {
            currentModelName = modelName
            emit(GeminiStreamEvent.Started(modelName))
            val accumulated = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    emit(GeminiStreamEvent.Delta(delta, modelName))
                }
            }
            return accumulated.toString()
        }

        try {
            val fullText = try {
                withTimeout(PRIMARY_TIMEOUT_MS) {
                    streamAttempt(primary, PRIMARY_MODEL_NAME)
                }
            } catch (e: TimeoutCancellationException) {
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
                withTimeout(FALLBACK_TIMEOUT_MS) {
                    streamAttempt(fallback, FALLBACK_MODEL_NAME)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isTransientAiFailure(e)) {
                    throw e
                }
                currentCoroutineContext().ensureActive()
                Log.w(TAG, "Primary model hit transient error; falling back", e)
                withTimeout(FALLBACK_TIMEOUT_MS) {
                    streamAttempt(fallback, FALLBACK_MODEL_NAME)
                }
            }

            val elapsed = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
            if (fullText.isNotBlank()) {
                emit(GeminiStreamEvent.Done(fullText, currentModelName, elapsed))
            } else {
                emit(
                    GeminiStreamEvent.Error(
                        message = "Gemini hat eine leere Antwort zurückgegeben.",
                        modelName = currentModelName
                    )
                )
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Gemini streaming timed out after fallback attempt", e)
            emit(
                GeminiStreamEvent.Error(
                    message = "Zeitüberschreitung bei der Gemini-Antwort. Bitte versuche es erneut.",
                    modelName = currentModelName
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini streaming generation failed", e)
            emit(
                GeminiStreamEvent.Error(
                    message = e.localizedMessage ?: "Gemini-Generierung fehlgeschlagen.",
                    modelName = currentModelName
                )
            )
        }
    }

    companion object {
        private const val TAG = "GeminiInferenceClient"
        const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
        const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L

        private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
            "unavailable",
            "overloaded",
            "high demand",
            "resource exhausted",
            "resource_exhausted",
            "quota",
            "rate limit",
            "too many requests",
            "deadline exceeded"
        )

        fun isTransientAiFailure(e: Exception): Boolean {
            if (e is RequestTimeoutException || e is QuotaExceededException) {
                return true
            }
            if (e is ServerException) {
                return isTransientServerMessage(e.message)
            }
            return false
        }

        fun isTransientServerMessage(rawMessage: String?): Boolean {
            val message = rawMessage.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
    }
}
