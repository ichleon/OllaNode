package com.example.server

import com.example.data.local.LocalModelEntity
import com.example.data.model.GenerationParams
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Pure formatting and request-parsing helpers for OpenAI-compatible endpoints
 * (`/v1/chat/completions`, `/api/chat/completions`, `/v1/responses`, `/api/responses`, `/v1/models`).
 * Used by tools like n8n, LangChain, and OpenAI SDKs targeting OllaNode.
 */
object OpenAiCompatFormatter {

    fun openAiErrorJson(message: String, type: String = "invalid_request_error", code: String? = null): String {
        val errObj = JSONObject()
            .put("message", message)
            .put("type", type)
            .put("code", code ?: JSONObject.NULL)
        return JSONObject().put("error", errObj).toString()
    }

    fun newId(prefix: String): String =
        "${prefix}${UUID.randomUUID().toString().replace("-", "").take(24)}"

    fun unixNow(): Long = System.currentTimeMillis() / 1000L

    /**
     * Extracts plain text from an OpenAI message `content` field, supporting both:
     * - plain String (`"Hallo"`)
     * - array of content parts (`[{"type":"text","text":"Hallo"}]` or `[{"type":"input_text","text":"..."}]`)
     */
    fun extractContentText(content: Any?): String {
        return when (content) {
            is String -> content
            is JSONArray -> {
                val parts = mutableListOf<String>()
                for (i in 0 until content.length()) {
                    val item = content.opt(i)
                    when (item) {
                        is String -> if (item.isNotBlank()) parts.add(item)
                        is JSONObject -> {
                            val type = item.optString("type").lowercase()
                            if (type == "text" || type == "input_text" || type == "output_text" || type.isEmpty()) {
                                val text = item.optString("text")
                                if (text.isNotEmpty()) parts.add(text)
                            }
                        }
                    }
                }
                parts.joinToString("\n")
            }
            else -> ""
        }
    }

    /**
     * Parses OpenAI `/chat/completions` `messages` into a `(prompt, systemOverride)` pair.
     */
    fun parseChatMessages(messages: JSONArray): Pair<String, String> {
        val sysParts = mutableListOf<String>()
        val transcript = StringBuilder()
        for (i in 0 until messages.length()) {
            val obj = messages.optJSONObject(i) ?: continue
            val role = obj.optString("role").lowercase()
            val text = extractContentText(obj.opt("content"))
            if (text.isEmpty()) continue
            when (role) {
                "system", "developer" -> sysParts.add(text)
                "user" -> transcript.append("User: ").append(text).append('\n')
                "assistant" -> transcript.append("Assistant: ").append(text).append('\n')
                "tool" -> transcript.append("Tool: ").append(text).append('\n')
            }
        }
        return transcript.toString().trim() to sysParts.joinToString("\n")
    }

    /**
     * Parses OpenAI `/responses` `input` + optional `instructions` into a `(prompt, systemOverride)` pair.
     */
    fun parseResponsesInput(json: JSONObject): Pair<String, String> {
        val sysParts = mutableListOf<String>()
        val instructions = json.optString("instructions").trim()
        if (instructions.isNotEmpty()) {
            sysParts.add(instructions)
        }
        val transcript = StringBuilder()
        when (val input = json.opt("input")) {
            is String -> {
                if (input.isNotBlank()) {
                    transcript.append(input.trim())
                }
            }
            is JSONArray -> {
                for (i in 0 until input.length()) {
                    val item = input.opt(i)
                    when (item) {
                        is String -> {
                            if (item.isNotBlank()) transcript.append("User: ").append(item).append('\n')
                        }
                        is JSONObject -> {
                            val role = item.optString("role").lowercase()
                            val text = extractContentText(item.opt("content"))
                            if (text.isNotEmpty()) {
                                when (role) {
                                    "system", "developer" -> sysParts.add(text)
                                    "assistant" -> transcript.append("Assistant: ").append(text).append('\n')
                                    "tool" -> transcript.append("Tool: ").append(text).append('\n')
                                    else -> transcript.append("User: ").append(text).append('\n')
                                }
                            }
                        }
                    }
                }
            }
        }
        if (transcript.isEmpty()) {
            val fallbackMessages = json.optJSONArray("messages")
            if (fallbackMessages != null) {
                val (msgPrompt, msgSys) = parseChatMessages(fallbackMessages)
                if (msgSys.isNotBlank()) sysParts.add(msgSys)
                return msgPrompt to sysParts.joinToString("\n")
            }
        }
        return transcript.toString().trim() to sysParts.joinToString("\n")
    }

    /**
     * Applies OpenAI generation parameters (`temperature`, `top_p`, `max_tokens`,
     * `max_completion_tokens`, `max_output_tokens`) onto base [GenerationParams].
     */
    fun mergeOpenAiParams(base: GenerationParams, json: JSONObject): GenerationParams {
        val temp = if (json.has("temperature") && !json.isNull("temperature")) {
            json.optDouble("temperature", base.temperature.toDouble()).toFloat().coerceIn(0f, 2f)
        } else {
            base.temperature
        }
        val topP = if (json.has("top_p") && !json.isNull("top_p")) {
            json.optDouble("top_p", base.topP.toDouble()).toFloat().coerceIn(0.05f, 1f)
        } else {
            base.topP
        }
        val maxTok = when {
            json.has("max_output_tokens") && !json.isNull("max_output_tokens") -> json.optInt("max_output_tokens", base.maxTokens)
            json.has("max_completion_tokens") && !json.isNull("max_completion_tokens") -> json.optInt("max_completion_tokens", base.maxTokens)
            json.has("max_tokens") && !json.isNull("max_tokens") -> json.optInt("max_tokens", base.maxTokens)
            else -> base.maxTokens
        }.coerceIn(1, 8192)
        return base.copy(temperature = temp, topP = topP, maxTokens = maxTok)
    }

    fun buildModelsListJson(models: List<LocalModelEntity>): JSONObject {
        val data = JSONArray()
        models.forEach { data.put(buildSingleModelJson(it)) }
        return JSONObject()
            .put("object", "list")
            .put("data", data)
    }

    fun buildSingleModelJson(model: LocalModelEntity): JSONObject {
        return JSONObject()
            .put("id", model.name)
            .put("object", "model")
            .put("created", unixNow())
            .put("owned_by", "ollanode")
    }

    fun buildChatCompletionJson(
        id: String,
        created: Long,
        modelName: String,
        content: String,
        completionTokens: Int,
        promptTokens: Int = 0
    ): JSONObject {
        val choice = JSONObject()
            .put("index", 0)
            .put(
                "message",
                JSONObject()
                    .put("role", "assistant")
                    .put("content", content)
            )
            .put("finish_reason", "stop")
        val usage = JSONObject()
            .put("prompt_tokens", promptTokens)
            .put("completion_tokens", completionTokens)
            .put("total_tokens", promptTokens + completionTokens)
        return JSONObject()
            .put("id", id)
            .put("object", "chat.completion")
            .put("created", created)
            .put("model", modelName)
            .put("choices", JSONArray().put(choice))
            .put("usage", usage)
    }

    fun buildChatCompletionChunkJson(
        id: String,
        created: Long,
        modelName: String,
        delta: JSONObject,
        finishReason: String? = null
    ): JSONObject {
        val choice = JSONObject()
            .put("index", 0)
            .put("delta", delta)
            .put("finish_reason", finishReason ?: JSONObject.NULL)
        return JSONObject()
            .put("id", id)
            .put("object", "chat.completion.chunk")
            .put("created", created)
            .put("model", modelName)
            .put("choices", JSONArray().put(choice))
    }

    fun buildTextCompletionJson(
        id: String,
        created: Long,
        modelName: String,
        text: String,
        completionTokens: Int,
        promptTokens: Int = 0
    ): JSONObject {
        val choice = JSONObject()
            .put("index", 0)
            .put("text", text)
            .put("finish_reason", "stop")
        val usage = JSONObject()
            .put("prompt_tokens", promptTokens)
            .put("completion_tokens", completionTokens)
            .put("total_tokens", promptTokens + completionTokens)
        return JSONObject()
            .put("id", id)
            .put("object", "text_completion")
            .put("created", created)
            .put("model", modelName)
            .put("choices", JSONArray().put(choice))
            .put("usage", usage)
    }

    fun buildResponseObjectJson(
        id: String,
        createdAt: Long,
        modelName: String,
        status: String,
        messageId: String,
        text: String,
        params: GenerationParams,
        outputTokens: Int = 0,
        inputTokens: Int = 0,
        includeOutputItem: Boolean = true
    ): JSONObject {
        val outputArr = JSONArray()
        if (includeOutputItem) {
            val contentPart = JSONObject()
                .put("type", "output_text")
                .put("text", text)
                .put("annotations", JSONArray())
            val msgItem = JSONObject()
                .put("id", messageId)
                .put("type", "message")
                .put("status", status)
                .put("role", "assistant")
                .put("content", JSONArray().put(contentPart))
            outputArr.put(msgItem)
        }
        val usage = JSONObject()
            .put("input_tokens", inputTokens)
            .put("output_tokens", outputTokens)
            .put("total_tokens", inputTokens + outputTokens)
        return JSONObject()
            .put("id", id)
            .put("object", "response")
            .put("created_at", createdAt)
            .put("status", status)
            .put("error", JSONObject.NULL)
            .put("incomplete_details", JSONObject.NULL)
            .put("model", modelName)
            .put("output", outputArr)
            .put("output_text", text)
            .put("parallel_tool_calls", false)
            .put("temperature", params.temperature.toDouble())
            .put("top_p", params.topP.toDouble())
            .put("usage", usage)
    }
}
