package com.example.engine

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import com.example.data.local.LocalModelEntity
import com.example.data.model.DownloadProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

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

    private val activeCalls = mutableMapOf<String, Call>()

    fun availableStorageBytes(): Long {
        return runCatching {
            val stat = StatFs(modelsDir.absolutePath)
            stat.availableBytes
        }.getOrDefault(0L)
    }

    fun usedStorageBytes(): Long {
        return modelsDir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
    }

    fun cancelDownload(tag: String) {
        synchronized(activeCalls) {
            activeCalls.remove(tag)?.cancel()
        }
        updateDownload(tag, null)
    }

    suspend fun downloadGguf(
        tag: String,
        url: String,
        fileName: String,
        family: String = inferFamily(fileName),
        parameterSize: String = inferParamSize(fileName),
        quantization: String = inferQuantization(fileName)
    ): Result<LocalModelEntity> = withContext(Dispatchers.IO) {
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .let { if (it.endsWith(".gguf", ignoreCase = true)) it else "$it.gguf" }
        val targetFile = File(modelsDir, safeName)
        val partFile = File(modelsDir, "$safeName.part")

        if (partFile.exists()) partFile.delete()

        val initial = DownloadProgress(
            tag = tag,
            fileName = safeName,
            downloadedBytes = 0L,
            totalBytes = 0L,
            bytesPerSecond = 0L
        )
        updateDownload(tag, initial)

        val request = try {
            Request.Builder()
                .url(url.trim())
                .header("User-Agent", "OllaNode/1.0 Android")
                .build()
        } catch (e: Exception) {
            updateDownload(tag, initial.copy(errorMessage = "Ungültige URL: ${e.message}"))
            return@withContext Result.failure(e)
        }

        val call = client.newCall(request)
        synchronized(activeCalls) {
            activeCalls[tag] = call
        }

        return@withContext runCatching {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IllegalStateException("HTTP ${response.code}: Download fehlgeschlagen")
                }
                val body = response.body ?: throw IllegalStateException("Leere Antwort vom Server")
                val totalBytes = body.contentLength().coerceAtLeast(0L)

                val free = availableStorageBytes()
                if (totalBytes > 0L && free > 0L && totalBytes > free - 64L * 1024L * 1024L) {
                    throw IllegalStateException("Nicht genügend freier Speicherplatz auf dem Gerät")
                }

                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                val startedAt = System.currentTimeMillis()
                var lastEmit = startedAt

                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 200L) {
                                val elapsedSec = ((now - startedAt) / 1000.0).coerceAtLeast(0.1)
                                updateDownload(
                                    tag,
                                    DownloadProgress(
                                        tag = tag,
                                        fileName = safeName,
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes,
                                        bytesPerSecond = (downloaded / elapsedSec).toLong()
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

                val shaHex = digest.digest().joinToString("") { "%02x".format(it) }.take(16)
                updateDownload(tag, null)

                LocalModelEntity(
                    name = tag.lowercase().trim(),
                    fileName = safeName,
                    storagePath = targetFile.absolutePath,
                    isSafUri = false,
                    sizeBytes = targetFile.length(),
                    quantization = quantization,
                    parameterSize = parameterSize,
                    family = family,
                    sourceUrl = url.trim(),
                    digest = shaHex
                )
            }
        }.onFailure { err ->
            if (partFile.exists()) partFile.delete()
            updateDownload(tag, null)
        }.also {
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
    }
}
