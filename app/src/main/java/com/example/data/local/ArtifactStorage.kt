package com.example.data.local

import android.content.Context
import java.io.File
import java.util.Locale

class ArtifactStorage(context: Context) {
    val artifactsDir: File = File(context.applicationContext.filesDir, "artifacts").apply {
        if (!exists()) mkdirs()
    }

    fun writeArtifactFile(rawFileName: String, content: String): StoredArtifactFile {
        val safeName = sanitizeFileName(rawFileName)
        if (!artifactsDir.exists()) artifactsDir.mkdirs()
        val target = resolveSafeFile(safeName)
        val bytes = content.toByteArray(Charsets.UTF_8)
        target.writeBytes(bytes)
        val ext = extensionOf(safeName)
        return StoredArtifactFile(
            fileName = safeName,
            extension = ext,
            mimeType = mimeTypeForExtension(ext),
            storagePath = target.absolutePath,
            sizeBytes = bytes.size.toLong()
        )
    }

    fun writeAtPath(storagePath: String, content: String): Long {
        val file = verifyInsideArtifactsDir(File(storagePath))
        file.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val bytes = content.toByteArray(Charsets.UTF_8)
        file.writeBytes(bytes)
        return bytes.size.toLong()
    }

    fun readContent(storagePath: String): String {
        val file = verifyInsideArtifactsDir(File(storagePath))
        if (!file.exists()) return ""
        return runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
    }

    fun deleteFile(storagePath: String): Boolean {
        return runCatching {
            val file = verifyInsideArtifactsDir(File(storagePath))
            if (file.exists()) file.delete() else true
        }.getOrDefault(false)
    }

    private fun resolveSafeFile(safeName: String): File {
        val candidate = File(artifactsDir, safeName)
        return verifyInsideArtifactsDir(candidate)
    }

    private fun verifyInsideArtifactsDir(file: File): File {
        val baseCanonical = artifactsDir.canonicalPath.trimEnd(File.separatorChar) + File.separator
        val fileCanonical = file.canonicalPath
        require(fileCanonical.startsWith(baseCanonical)) {
            "Ungültiger Artefakt-Pfad außerhalb des geschützten Ordners."
        }
        return File(fileCanonical)
    }

    data class StoredArtifactFile(
        val fileName: String,
        val extension: String,
        val mimeType: String,
        val storagePath: String,
        val sizeBytes: Long
    )

    companion object {
        private val FORBIDDEN_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F]""")
        private val MULTI_UNDERSCORE = Regex("""_+""")

        fun sanitizeFileName(raw: String, defaultExtension: String = "txt"): String {
            var cleaned = raw.trim()
                .replace('\\', '/')
                .substringAfterLast('/')
                .replace("..", "")
                .replace(FORBIDDEN_CHARS, "_")
                .replace(Regex("""\s+"""), "_")
                .replace(MULTI_UNDERSCORE, "_")
                .trim('_', '.', ' ')

            if (cleaned.isBlank()) {
                val safeDefaultExt = defaultExtension.trim().trimStart('.').lowercase(Locale.ROOT)
                    .ifBlank { "txt" }
                return "artefakt_${System.currentTimeMillis()}.$safeDefaultExt"
            }

            if (!cleaned.contains('.')) {
                val safeDefaultExt = defaultExtension.trim().trimStart('.').lowercase(Locale.ROOT)
                    .ifBlank { "txt" }
                cleaned = "$cleaned.$safeDefaultExt"
            }

            if (cleaned.length > 96) {
                val ext = cleaned.substringAfterLast('.', "")
                val base = cleaned.substringBeforeLast('.')
                cleaned = if (ext.isNotEmpty() && ext.length <= 12) {
                    "${base.take(96 - ext.length - 1)}.$ext"
                } else {
                    cleaned.take(96)
                }
            }
            return cleaned
        }

        fun extensionOf(fileName: String): String {
            val ext = fileName.substringAfterLast('.', "").trim().lowercase(Locale.ROOT)
            return if (ext.isBlank() || ext == fileName.lowercase(Locale.ROOT)) "txt" else ext
        }

        fun mimeTypeForExtension(extension: String): String {
            return when (extension.trim().trimStart('.').lowercase(Locale.ROOT)) {
                "md", "markdown" -> "text/markdown"
                "txt", "log" -> "text/plain"
                "html", "htm" -> "text/html"
                "css" -> "text/css"
                "js", "mjs", "javascript" -> "text/javascript"
                "json" -> "application/json"
                "xml", "svg" -> "application/xml"
                "csv" -> "text/csv"
                "py" -> "text/x-python"
                "kt" -> "text/x-kotlin"
                "sh" -> "text/x-shellscript"
                "yaml", "yml" -> "application/x-yaml"
                else -> "text/plain"
            }
        }

        fun isRunnableWebExtension(extension: String): Boolean {
            return extension.trim().trimStart('.').lowercase(Locale.ROOT) in setOf(
                "html", "htm", "css", "js", "mjs", "javascript"
            )
        }

        fun extensionFromLanguage(language: String): String {
            return when (language.trim().lowercase(Locale.ROOT)) {
                "md", "markdown" -> "md"
                "html", "htm" -> "html"
                "css" -> "css"
                "js", "javascript", "node" -> "js"
                "ts", "typescript" -> "ts"
                "json" -> "json"
                "xml" -> "xml"
                "svg" -> "svg"
                "csv" -> "csv"
                "py", "python" -> "py"
                "kt", "kotlin" -> "kt"
                "java" -> "java"
                "sh", "bash", "shell", "zsh" -> "sh"
                "sql" -> "sql"
                "yaml", "yml" -> "yml"
                "toml" -> "toml"
                else -> "txt"
            }
        }
    }
}
