package com.example.tools

import com.example.data.local.ArtifactEntity
import org.json.JSONArray
import org.json.JSONObject

enum class ToolSource {
    UI,
    TERMINAL,
    API
}

data class ToolParamSpec(
    val name: String,
    val type: String,
    val description: String,
    val required: Boolean = true
)

data class ToolDefinition(
    val name: String,
    val title: String,
    val description: String,
    val parameters: List<ToolParamSpec>
) {
    fun toOpenAiToolJson(): JSONObject {
        val props = JSONObject()
        val requiredArr = JSONArray()
        parameters.forEach { p ->
            props.put(
                p.name,
                JSONObject()
                    .put("type", p.type)
                    .put("description", p.description)
            )
            if (p.required) requiredArr.put(p.name)
        }
        val paramsSchema = JSONObject()
            .put("type", "object")
            .put("properties", props)
            .put("required", requiredArr)

        return JSONObject()
            .put("type", "function")
            .put(
                "function",
                JSONObject()
                    .put("name", name)
                    .put("description", description)
                    .put("parameters", paramsSchema)
            )
    }

    fun toApiSummaryJson(): JSONObject {
        return toOpenAiToolJson()
            .put("name", name)
            .put("title", title)
    }
}

data class ToolCallRequest(
    val name: String,
    val arguments: JSONObject = JSONObject(),
    val callId: String = "call_${System.currentTimeMillis()}",
    val source: ToolSource = ToolSource.UI
)

data class ToolExecutionResult(
    val toolName: String,
    val success: Boolean,
    val outputText: String,
    val summary: String,
    val artifact: ArtifactEntity? = null,
    val runnableHtml: String? = null,
    val metadata: JSONObject = JSONObject(),
    val durationMs: Long = 0L
) {
    fun toApiJson(): JSONObject {
        val obj = JSONObject()
            .put("tool", toolName)
            .put("success", success)
            .put("summary", summary)
            .put("output", outputText)
            .put("duration_ms", durationMs)
            .put("metadata", metadata)
        if (artifact != null) {
            obj.put(
                "artifact",
                JSONObject()
                    .put("id", artifact.id)
                    .put("file_name", artifact.fileName)
                    .put("extension", artifact.extension)
                    .put("mime_type", artifact.mimeType)
                    .put("size_bytes", artifact.sizeBytes)
                    .put("source_tool", artifact.sourceTool)
                    .put("updated_at", artifact.updatedAt)
            )
        }
        return obj
    }
}

data class WebSearchResult(
    val title: String,
    val url: String,
    val snippet: String
)

data class WebScrapeResult(
    val url: String,
    val title: String,
    val description: String,
    val textContent: String,
    val statusCode: Int,
    val truncated: Boolean
)
