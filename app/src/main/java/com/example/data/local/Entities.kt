package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "local_models",
    indices = [Index(value = ["name"], unique = true)]
)
data class LocalModelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val fileName: String,
    val storagePath: String,
    val isSafUri: Boolean = false,
    val sizeBytes: Long,
    val quantization: String,
    val parameterSize: String,
    val family: String,
    val sourceUrl: String = "",
    val digest: String = "",
    val importedAt: Long = System.currentTimeMillis(),
    val isLoaded: Boolean = false
)

@Entity(tableName = "terminal_entries")
data class TerminalEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String = "default",
    val timestamp: Long = System.currentTimeMillis(),
    val role: String, // "user", "assistant", "system", "command"
    val content: String,
    val modelName: String = "",
    val tokensGenerated: Int = 0,
    val durationMs: Long = 0L,
    val tokensPerSec: Double = 0.0,
    val isError: Boolean = false
)

@Entity(tableName = "prompt_snippets")
data class PromptSnippetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val commandAlias: String = "",
    val content: String,
    val systemPromptOverride: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "request_logs")
data class RequestLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val method: String,
    val path: String,
    val clientIp: String,
    val statusCode: Int,
    val latencyMs: Long,
    val modelName: String = "",
    val tokensOut: Int = 0,
    val errorMessage: String = "",
    val requestPreview: String = ""
)

@Entity(
    tableName = "artifacts",
    indices = [Index(value = ["fileName"]), Index(value = ["updatedAt"])]
)
data class ArtifactEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val mimeType: String,
    val extension: String,
    val sizeBytes: Long,
    val sourceTool: String = "manual",
    val storagePath: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

