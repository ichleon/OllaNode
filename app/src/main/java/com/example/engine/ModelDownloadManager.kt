package com.example.engine

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import com.example.data.local.LocalModelEntity
import com.example.data.model.DownloadProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.TimeUnit

sealed interface DownloadEvent {
    data class Completed(val model: LocalModelEntity) : DownloadEvent
    data class Failed(val tag: String, val message: String, val partialPreserved: Boolean) : DownloadEvent
    data class Cancelled(val tag: String) : DownloadEvent
}

class ModelDownloadManager(context: Context) {
    private val appContext = context.applicationContext
    val modelsDir: File = File(appContext.filesDir, "models").apply { mkdirs() }

    private val client = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    private val _activeDownloads = MutableStateFlow<Map<String, DownloadProgress>>(emptyMap())
    val activeDownloads: StateFlow<Map<String, DownloadProgress>> = _activeDownloads.asStateFlow()

    private val _events = MutableSharedFlow<DownloadEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<DownloadEvent> = _events.asSharedFlow()

    private val activeCalls = mutableMapOf<String, Call>()
    private val cancelledTags = Collections.synchronizedSet(mutableSetOf<String>())
    private val pausedTags = Collections.synchronizedSet(mutableSetOf<String>())

    fun availableStorageBytes(): Long {
        return runCatching {
            val stat = StatFs(modelsDir.absolutePath)
            stat.availableBytes
        }.getOrDefault(0L)
    }

    fun usedStorageBytes(): Long {
        return modelsDir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
    }

    fun isDownloading(tag: String): Boolean = synchronized(activeCalls) {
        activeCalls.containsKey(tag)
    }

    fun cancelDownload(tag: String, deletePartial: Boolean = true) {
        if (deletePartial) {
            cancelledTags.add(tag)
            pausedTags.remove(tag)
        } else {
            pausedTags.add(tag)
        }
        val activeProgress = _activeDownloads.value[tag]
        synchronized(activeCalls) {
            activeCalls.remove(tag)?.cancel()
        }
        if (deletePartial && activeProgress != null) {
            runCatching {
                File(modelsDir, "${activeProgress.fileName}.part").takeIf { it.exists() }?.delete()
            }
        }
        updateDownload(tag, null)
    }

    fun cancelAllDownloads(deletePartial: Boolean = true) {
        val tags = synchronized(activeCalls) { activeCalls.keys.toList() }
        tags.forEach { cancelDownload(it, deletePartial = deletePartial) }
    }

    fun sanitizeFileName(fileName: String): String {
        return fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .let { if (it.endsWith(".gguf", ignoreCase = true)) it else "$it.gguf" }
    }

    suspend fun downloadGguf(
        tag: String,
        url: String,
        fileName: String,
        family: String = inferFamily(fileName),
        parameterSize: String = inferParamSize(fileName),
        quantization: String = inferQuantization(fileName)
    ): Result<LocalModelEntity> = withContext(Dispatchers.IO) {
        val safeName = sanitizeFileName(fileName)
        val targetFile = File(modelsDir, safeName)
        val partFile = File(modelsDir, "$safeName.part")

        synchronized(activeCalls) {
            if (activeCalls.containsKey(tag)) {
                return@withContext Result.failure(IllegalStateException("Download für $tag läuft bereits"))
            }
        }
        cancelledTags.remove(tag)
        pausedTags.remove(tag)

        val existingBytes = if (partFile.exists()) partFile.length().coerceAtLeast(0L) else 0L

        val initial = DownloadProgress(
            tag = tag,
            fileName = safeName,
            downloadedBytes = existingBytes,
            totalBytes = 0L,
            bytesPerSecond = 0L
        )
        updateDownload(tag, initial)

        val cleanUrl = url.trim()
        fun executeRequest(rangeStart: Long): okhttp3.Response {
            val builder = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", "OllaNode/1.0 Android")
            if (rangeStart > 0L) {
                builder.header("Range", "bytes=$rangeStart-")
            }
            val call = client.newCall(builder.build())
            synchronized(activeCalls) {
                activeCalls[tag] = call
            }
            return call.execute()
        }

        return@withContext try {
            var resumeOffset = existingBytes
            var response = executeRequest(resumeOffset)

            // If server says Range Not Satisfiable (416), restart cleanly from byte 0
            if (response.code == 416 && resumeOffset > 0L) {
                response.close()
                if (partFile.exists()) partFile.delete()
                resumeOffset = 0L
                response = executeRequest(0L)
            }

            response.use { res ->
                if (!res.isSuccessful) {
                    throw IllegalStateException("HTTP ${res.code}: Download fehlgeschlagen")
                }
                val body = res.body ?: throw IllegalStateException("Leere Antwort vom Server")

                val isResumed = res.code == 206 && resumeOffset > 0L
                if (!isResumed && resumeOffset > 0L) {
                    // Server ignored Range header and sent full body; overwrite cleanly
                    if (partFile.exists()) partFile.delete()
                    resumeOffset = 0L
                }

                val remainingBytes = body.contentLength().coerceAtLeast(0L)
                val totalBytes = if (isResumed) {
                    val rangeHeader = res.header("Content-Range")
                    parseContentRangeTotal(rangeHeader)
                        ?: if (remainingBytes > 0L) resumeOffset + remainingBytes else 0L
                } else {
                    remainingBytes
                }

                val free = availableStorageBytes()
                val bytesStillNeeded = if (totalBytes > 0L) (totalBytes - resumeOffset).coerceAtLeast(0L) else remainingBytes
                if (bytesStillNeeded > 0L && free > 0L && bytesStillNeeded > free - 64L * 1024L * 1024L) {
                    throw IllegalStateException("Nicht genügend freier Speicherplatz auf dem Gerät")
                }

                val digest = if (!isResumed) MessageDigest.getInstance("SHA-256") else null
                var downloaded = resumeOffset
                var sessionBytes = 0L
                val startedAt = System.currentTimeMillis()
                var lastEmit = startedAt

                updateDownload(
                    tag,
                    DownloadProgress(
                        tag = tag,
                        fileName = safeName,
                        downloadedBytes = downloaded,
                        totalBytes = totalBytes,
                        bytesPerSecond = 0L
                    )
                )

                body.byteStream().use { input ->
                    FileOutputStream(partFile, isResumed).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (cancelledTags.contains(tag) || pausedTags.contains(tag)) {
                                throw CancellationException("Download gestoppt")
                            }
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            digest?.update(buffer, 0, read)
                            downloaded += read
                            sessionBytes += read

                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 250L) {
                                val elapsedSec = ((now - startedAt) / 1000.0).coerceAtLeast(0.1)
                                updateDownload(
                                    tag,
                                    DownloadProgress(
                                        tag = tag,
                                        fileName = safeName,
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes,
                                        bytesPerSecond = (sessionBytes / elapsedSec).toLong()
                                    )
                                )
                                lastEmit = now
                            }
                        }
                        output.flush()
                    }
                }

                if (targetFile.exists()) targetFile.delete()
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }

                val shaHex = digest?.digest()?.joinToString("") { "%02x".format(it) }?.take(16)
                    ?: "gguf-${targetFile.length().toString(16)}"
                updateDownload(tag, null)

                val entity = LocalModelEntity(
                    name = tag.lowercase().trim(),
                    fileName = safeName,
                    storagePath = targetFile.absolutePath,
                    isSafUri = false,
                    sizeBytes = targetFile.length(),
                    quantization = quantization,
                    parameterSize = parameterSize,
                    family = family,
                    sourceUrl = cleanUrl,
                    digest = shaHex
                )
                _events.tryEmit(DownloadEvent.Completed(entity))
                Result.success(entity)
            }
        } catch (err: Throwable) {
            val explicitlyCancelled = cancelledTags.remove(tag)
            val paused = pausedTags.remove(tag)
            updateDownload(tag, null)

            if (explicitlyCancelled) {
                if (partFile.exists()) partFile.delete()
                _events.tryEmit(DownloadEvent.Cancelled(tag))
            } else if (paused) {
                // Keep .part file so user can resume later
                _events.tryEmit(
                    DownloadEvent.Failed(
                        tag = tag,
                        message = "Download pausiert — Fortschritt gespeichert.",
                        partialPreserved = partFile.exists() && partFile.length() > 0L
                    )
                )
            } else {
                // Keep .part file on transient network failure for seamless Range resume
                val msg = if (err is IllegalArgumentException) {
                    "Ungültige URL: ${err.message}"
                } else {
                    err.message ?: "Download fehlgeschlagen"
                }
                _events.tryEmit(
                    DownloadEvent.Failed(
                        tag = tag,
                        message = msg,
                        partialPreserved = partFile.exists() && partFile.length() > 0L
                    )
                )
            }
            Result.failure(err)
        } finally {
            synchronized(activeCalls) {
                activeCalls.remove(tag)
            }
        }
    }

    suspend fun importFromSafUri(uri: Uri): Result<LocalModelEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val contentResolver = appContext.contentResolver
            var displayName = "imported_model.gguf"
            var sizeBytes = 0L

            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0 && !cursor.isNull(nameIdx)) displayName = cursor.getString(nameIdx)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
                    }
                }

            val tag = buildTagFromFileName(displayName)
            LocalModelEntity(
                name = tag,
                fileName = displayName,
                storagePath = uri.toString(),
                isSafUri = true,
                sizeBytes = sizeBytes,
                quantization = inferQuantization(displayName),
                parameterSize = inferParamSize(displayName),
                family = inferFamily(displayName),
                sourceUrl = "local://saf",
                digest = "local-${System.currentTimeMillis().toString(16)}"
            )
        }
    }

    fun deleteModelFile(model: LocalModelEntity) {
        if (!model.isSafUri) {
            runCatching {
                val file = File(model.storagePath)
                if (file.exists()) file.delete()
            }
        }
    }

    private fun updateDownload(tag: String, progress: DownloadProgress?) {
        val current = _activeDownloads.value.toMutableMap()
        if (progress == null) current.remove(tag) else current[tag] = progress
        _activeDownloads.value = current
    }

    companion object {
        fun buildTagFromFileName(fileName: String): String {
            val base = fileName.substringBeforeLast('.').lowercase()
            val cleaned = base.replace(Regex("-(q\\d+_[a-z0-9_]+|f16|f32|instruct|chat|gguf)"), "")
                .replace(Regex("[^a-z0-9._-]+"), "-")
                .trim('-')
            return if (cleaned.isBlank()) "custom:local" else "$cleaned:local"
        }

        fun inferQuantization(fileName: String): String {
            val match = Regex("(Q[0-9]_[A-Z0-9_]+|F16|F32|IQ[0-9]_[A-Z0-9_]+)", RegexOption.IGNORE_CASE)
                .find(fileName)
            return match?.value?.uppercase() ?: "GGUF"
        }

        fun inferParamSize(fileName: String): String {
            val match = Regex("(\\d+(?:\\.\\d+)?[MB])", RegexOption.IGNORE_CASE).find(fileName)
            return match?.value?.uppercase() ?: "N/A"
        }

        fun inferFamily(fileName: String): String {
            val lower = fileName.lowercase()
            return when {
                "smollm" in lower -> "smollm2"
                "qwen" in lower -> "qwen2"
                "llama" in lower -> "llama"
                "phi" in lower -> "phi"
                "gemma" in lower -> "gemma"
                "mistral" in lower -> "mistral"
                "deepseek" in lower -> "deepseek"
                else -> "gguf"
            }
        }

        fun parseContentRangeTotal(contentRange: String?): Long? {
            if (contentRange.isNullOrBlank()) return null
            val totalPart = contentRange.substringAfter('/', missingDelimiterValue = "").trim()
            if (totalPart.isEmpty() || totalPart == "*") return null
            return totalPart.toLongOrNull()?.takeIf { it > 0L }
        }
    }
}
