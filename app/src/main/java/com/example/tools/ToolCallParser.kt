package com.example.tools

import org.json.JSONObject

object ToolCallParser {
    private val XML_TOOL_CALL_REGEX = Regex(
        """<tool_call>\s*(\{.*?\})\s*</tool_call>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val FENCED_TOOL_CALL_REGEX = Regex(
        """```(?:tool_call|json)\s*(\{\s*"(?:name|tool)"\s*:.*?\})\s*```""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    fun buildSystemPromptAddon(tools: List<ToolDefinition>): String {
        return buildString {
            appendLine()
            appendLine("Du hast Zugriff auf lokale Werkzeuge. Wenn du ein Werkzeug brauchst, antworte NUR mit einem Block in diesem Format:")
            appendLine("""<tool_call>{"name":"TOOL_NAME","arguments":{...}}</tool_call>""")
            appendLine("Verfügbare Werkzeuge:")
            tools.forEach { t ->
                val params = t.parameters.joinToString(", ") {
                    "${it.name}:${it.type}" + if (it.required) "" else "?"
                }
                appendLine("- ${t.name}($params): ${t.description}")
            }
            appendLine("Wenn du kein Werkzeug brauchst, antworte direkt auf Deutsch (Markdown ist erlaubt).")
        }.trimEnd()
    }

    fun parseFirstToolCall(
        rawOutput: String,
        allowedNames: Set<String>,
        source: ToolSource = ToolSource.TERMINAL
    ): ToolCallRequest? {
        val normalizedAllowed = allowedNames.map { it.lowercase() }.toSet()
        val candidates = mutableListOf<String>()
        XML_TOOL_CALL_REGEX.findAll(rawOutput).forEach { candidates.add(it.groupValues[1]) }
        FENCED_TOOL_CALL_REGEX.findAll(rawOutput).forEach { candidates.add(it.groupValues[1]) }

        if (candidates.isEmpty()) {
            val trimmed = rawOutput.trim()
            if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
                candidates.add(trimmed)
            }
        }

        for (rawJson in candidates) {
            val parsed = parseToolJson(rawJson, normalizedAllowed, source)
            if (parsed != null) return parsed
        }
        return null
    }

    fun stripToolCallMarkup(rawOutput: String): String {
        return rawOutput
            .replace(XML_TOOL_CALL_REGEX, "")
            .replace(FENCED_TOOL_CALL_REGEX, "")
            .trim()
    }

    private fun parseToolJson(
        rawJson: String,
        normalizedAllowed: Set<String>,
        source: ToolSource
    ): ToolCallRequest? {
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return null
        val name = obj.optString("name")
            .ifBlank { obj.optString("tool") }
            .ifBlank { obj.optJSONObject("function")?.optString("name").orEmpty() }
            .trim()
        if (name.isBlank()) return null

        val lower = name.lowercase()
        if (normalizedAllowed.isNotEmpty() && lower !in normalizedAllowed) {
            // Allow common aliases mapped in ToolRegistry
            val aliases = setOf("search", "websearch", "scrape", "fetch_url", "save_artifact", "write_file", "calc", "math", "format_json", "regex", "code_runner", "run_code")
            if (lower !in aliases) return null
        }

        val argsObj = when {
            obj.has("arguments") -> when (val a = obj.opt("arguments")) {
                is JSONObject -> a
                is String -> runCatching { JSONObject(a) }.getOrElse { JSONObject() }
                else -> JSONObject()
            }
            obj.has("args") -> obj.optJSONObject("args") ?: JSONObject()
            obj.has("parameters") -> obj.optJSONObject("parameters") ?: JSONObject()
            obj.has("function") -> {
                val fn = obj.optJSONObject("function")
                when (val a = fn?.opt("arguments")) {
                    is JSONObject -> a
                    is String -> runCatching { JSONObject(a) }.getOrElse { JSONObject() }
                    else -> JSONObject()
                }
            }
            else -> JSONObject()
        }

        return ToolCallRequest(
            name = name,
            arguments = argsObj,
            source = source
        )
    }
}
