package com.example.tools

import com.example.data.OllaNodeRepository
import org.json.JSONArray
import org.json.JSONObject

class ToolRegistry(
    private val repository: OllaNodeRepository,
    val webTools: WebTools = WebTools()
) {
    val definitions: List<ToolDefinition> = listOf(
        ToolDefinition(
            name = "web_search",
            title = "Web-Suche",
            description = "Sucht im Web ohne API-Key (DuckDuckGo) und liefert Titel, Links und Kurztexte.",
            parameters = listOf(
                ToolParamSpec("query", "string", "Suchbegriff oder Frage"),
                ToolParamSpec("max_results", "integer", "Anzahl Ergebnisse (1–10)", required = false)
            )
        ),
        ToolDefinition(
            name = "web_scrape",
            title = "Web-Scraping",
            description = "Lädt eine HTTP/HTTPS-Webseite und extrahiert den bereinigten Lesetext.",
            parameters = listOf(
                ToolParamSpec("url", "string", "Vollständige URL (http/https)"),
                ToolParamSpec("max_chars", "integer", "Maximale Textlänge (Standard 6000)", required = false)
            )
        ),
        ToolDefinition(
            name = "create_artifact",
            title = "Artefakt erstellen",
            description = "Speichert Code oder Text (.md, .txt, .html, .css, .js, .json, etc.) als dauerhaftes Artefakt.",
            parameters = listOf(
                ToolParamSpec("file_name", "string", "Dateiname inkl. Endung, z. B. notiz.md oder app.html"),
                ToolParamSpec("content", "string", "Vollständiger Dateiinhalt")
            )
        ),
        ToolDefinition(
            name = "list_artifacts",
            title = "Artefakte auflisten",
            description = "Listet alle gespeicherten Artefakte mit Dateiname, Typ und Größe auf.",
            parameters = emptyList()
        ),
        ToolDefinition(
            name = "read_artifact",
            title = "Artefakt lesen",
            description = "Liest den Inhalt eines gespeicherten Artefakts anhand des Dateinamens oder der ID.",
            parameters = listOf(
                ToolParamSpec("file_name", "string", "Dateiname des Artefakts", required = false),
                ToolParamSpec("id", "integer", "ID des Artefakts", required = false)
            )
        ),
        ToolDefinition(
            name = "run_html_js",
            title = "Code-Runner (HTML/CSS/JS)",
            description = "Speichert HTML/CSS/JS und bereitet es für die sichere lokale WebView-Sandbox vor.",
            parameters = listOf(
                ToolParamSpec("code", "string", "HTML-, CSS- oder JavaScript-Code"),
                ToolParamSpec("file_name", "string", "Optionaler Artefakt-Name", required = false)
            )
        ),
        ToolDefinition(
            name = "calculate",
            title = "Rechner",
            description = "Wertet mathematische Ausdrücke sicher aus (+, -, *, /, ^, %, Klammern, sqrt, sin, cos, log, ln).",
            parameters = listOf(
                ToolParamSpec("expression", "string", "Mathematischer Ausdruck, z. B. (12 + 8) * 1.5")
            )
        ),
        ToolDefinition(
            name = "json_format",
            title = "JSON-Formatter",
            description = "Validiert und formatiert (oder minifiziert) JSON-Text.",
            parameters = listOf(
                ToolParamSpec("json", "string", "Zu prüfender JSON-String"),
                ToolParamSpec("minify", "boolean", "Kompakt ohne Einrückung ausgeben", required = false)
            )
        ),
        ToolDefinition(
            name = "regex_test",
            title = "Regex-Tester",
            description = "Testet einen regulären Ausdruck gegen einen Text und gibt Treffer & Gruppen zurück.",
            parameters = listOf(
                ToolParamSpec("pattern", "string", "Regulärer Ausdruck"),
                ToolParamSpec("text", "string", "Zu durchsuchender Text"),
                ToolParamSpec("ignore_case", "boolean", "Groß-/Kleinschreibung ignorieren", required = false)
            )
        )
    )

    fun definitionsJsonArray(): JSONArray {
        val arr = JSONArray()
        definitions.forEach { arr.put(it.toApiSummaryJson()) }
        return arr
    }

    fun openAiToolsJsonArray(): JSONArray {
        val arr = JSONArray()
        definitions.forEach { arr.put(it.toOpenAiToolJson()) }
        return arr
    }

    suspend fun execute(request: ToolCallRequest): ToolExecutionResult {
        val started = System.currentTimeMillis()
        val toolName = request.name.trim().lowercase()
        val args = request.arguments
        return when (toolName) {
            "web_search", "search", "websearch" -> runWebSearch(args, started)
            "web_scrape", "scrape", "fetch_url" -> runWebScrape(args, request.source, started)
            "create_artifact", "save_artifact", "write_file", "code_creator" ->
                runCreateArtifact(args, request.source, started)
            "list_artifacts" -> runListArtifacts(started)
            "read_artifact" -> runReadArtifact(args, started)
            "run_html_js", "code_runner", "run_code" -> runHtmlJs(args, request.source, started)
            "calculate", "calc", "math" -> runCalculate(args, started)
            "json_format", "format_json", "json" -> runJsonFormat(args, started)
            "regex_test", "regex" -> runRegexTest(args, started)
            else -> ToolExecutionResult(
                toolName = request.name,
                success = false,
                outputText = "Unbekanntes Tool: '${request.name}'. Verfügbar: ${definitions.joinToString(", ") { it.name }}",
                summary = "Unbekanntes Tool",
                durationMs = (System.currentTimeMillis() - started).coerceAtLeast(1L)
            )
        }
    }

    private suspend fun runWebSearch(args: JSONObject, started: Long): ToolExecutionResult {
        val query = args.optString("query").ifBlank { args.optString("q") }
        val maxResults = args.optInt("max_results", 6).coerceIn(1, 10)
        val res = webTools.searchWeb(query, maxResults)
        val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
        return res.fold(
            onSuccess = { list ->
                val arr = JSONArray()
                list.forEach {
                    arr.put(
                        JSONObject()
                            .put("title", it.title)
                            .put("url", it.url)
                            .put("snippet", it.snippet)
                    )
                }
                val text = if (list.isEmpty()) {
                    "Keine Web-Treffer für „$query“ gefunden."
                } else {
                    buildString {
                        appendLine("Web-Suchergebnisse für „$query“ (${list.size}):")
                        list.forEachIndexed { idx, item ->
                            appendLine("${idx + 1}. ${item.title}")
                            appendLine("   URL: ${item.url}")
                            if (item.snippet.isNotBlank()) appendLine("   ${item.snippet}")
                        }
                    }.trimEnd()
                }
                ToolExecutionResult(
                    toolName = "web_search",
                    success = true,
                    outputText = text,
                    summary = "${list.size} Treffer für „$query“",
                    metadata = JSONObject().put("query", query).put("results", arr),
                    durationMs = elapsed
                )
            },
            onFailure = { err ->
                ToolExecutionResult(
                    toolName = "web_search",
                    success = false,
                    outputText = "Web-Suche fehlgeschlagen: ${err.message}",
                    summary = "Suche fehlgeschlagen",
                    durationMs = elapsed
                )
            }
        )
    }

    private suspend fun runWebScrape(args: JSONObject, source: ToolSource, started: Long): ToolExecutionResult {
        val url = args.optString("url")
        val maxChars = args.optInt("max_chars", 6000).coerceIn(500, 20_000)
        val blockPrivate = source != ToolSource.UI
        val res = webTools.scrapeUrl(url, maxChars = maxChars, blockPrivateHosts = blockPrivate)
        val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
        return res.fold(
            onSuccess = { page ->
                val text = buildString {
                    appendLine("# ${page.title}")
                    appendLine("URL: ${page.url}")
                    if (page.description.isNotBlank()) appendLine("Beschreibung: ${page.description}")
                    appendLine()
                    append(page.textContent)
                }.trimEnd()
                ToolExecutionResult(
                    toolName = "web_scrape",
                    success = true,
                    outputText = text,
                    summary = "Extrahiert: ${page.title.take(40)} (${page.textContent.length} Zeichen)",
                    metadata = JSONObject()
                        .put("url", page.url)
                        .put("title", page.title)
                        .put("status_code", page.statusCode)
                        .put("truncated", page.truncated),
                    durationMs = elapsed
                )
            },
            onFailure = { err ->
                ToolExecutionResult(
                    toolName = "web_scrape",
                    success = false,
                    outputText = "Web-Scraping fehlgeschlagen: ${err.message}",
                    summary = "Scraping fehlgeschlagen",
                    durationMs = elapsed
                )
            }
        )
    }

    private suspend fun runCreateArtifact(args: JSONObject, source: ToolSource, started: Long): ToolExecutionResult {
        val fileName = args.optString("file_name").ifBlank { args.optString("filename") }.ifBlank { "artefakt.md" }
        val content = args.optString("content")
        val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
        if (content.isEmpty()) {
            return ToolExecutionResult(
                toolName = "create_artifact",
                success = false,
                outputText = "Inhalt ('content') darf nicht leer sein.",
                summary = "Leerer Inhalt",
                durationMs = elapsed
            )
        }
        return runCatching {
            val saved = repository.saveArtifact(
                fileName = fileName,
                content = content,
                sourceTool = when (source) {
                    ToolSource.TERMINAL -> "terminal_model"
                    ToolSource.API -> "http_api"
                    ToolSource.UI -> "code_creator"
                }
            )
            ToolExecutionResult(
                toolName = "create_artifact",
                success = true,
                outputText = "Artefakt gespeichert: ${saved.fileName} (${saved.sizeBytes} Bytes, Typ: ${saved.mimeType}).",
                summary = "Gespeichert: ${saved.fileName}",
                artifact = saved,
                durationMs = (System.currentTimeMillis() - started).coerceAtLeast(1L)
            )
        }.getOrElse { err ->
            ToolExecutionResult(
                toolName = "create_artifact",
                success = false,
                outputText = "Konnte Artefakt nicht speichern: ${err.message}",
                summary = "Speicherfehler",
                durationMs = (System.currentTimeMillis() - started).coerceAtLeast(1L)
            )
        }
    }

    private suspend fun runListArtifacts(started: Long): ToolExecutionResult {
        val list = repository.getAllArtifacts()
        val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("file_name", it.fileName)
                    .put("extension", it.extension)
                    .put("size_bytes", it.sizeBytes)
                    .put("source_tool", it.sourceTool)
            )
        }
        val text = if (list.isEmpty()) {
            "Noch keine Artefakte gespeichert."
        } else {
            buildString {
                appendLine("Gespeicherte Artefakte (${list.size}):")
                list.forEach {
                    appendLine("- ${it.fileName} (ID ${it.id}, ${it.sizeBytes} B, Quelle: ${it.sourceTool})")
                }
            }.trimEnd()
        }
        return ToolExecutionResult(
            toolName = "list_artifacts",
            success = true,
            outputText = text,
            summary = "${list.size} Artefakte",
            metadata = JSONObject().put("artifacts", arr),
            durationMs = elapsed
        )
    }

    private suspend fun runReadArtifact(args: JSONObject, started: Long): ToolExecutionResult {
        val id = args.optLong("id", -1L)
        val fileName = args.optString("file_name").ifBlank { args.optString("filename") }
        val artifact = when {
            id > 0 -> repository.getArtifactById(id)
            fileName.isNotBlank() -> repository.getArtifactByName(fileName)
            else -> null
        }
        val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
        if (artifact == null) {
            return ToolExecutionResult(
                toolName = "read_artifact",
                success = false,
                outputText = "Artefakt nicht gefunden.",
                summary = "Nicht gefunden",
                durationMs = elapsed
            )
        }
        val content = repository.readArtifactContent(artifact)
        return ToolExecutionResult(
            toolName = "read_artifact",
            success = true,
            outputText = "Datei: ${artifact.fileName}\n\n$content",
            summary = "Gelesen: ${artifact.fileName}",
            artifact = artifact,
            durationMs = elapsed
        )
    }

    private suspend fun runHtmlJs(args: JSONObject, source: ToolSource, started: Long): ToolExecutionResult {
        val code = args.optString("code").ifBlank { args.optString("html") }
        val requestedName = args.optString("file_name").ifBlank { "sandbox_preview.html" }
        val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
        if (code.isBlank()) {
            return ToolExecutionResult(
                toolName = "run_html_js",
                success = false,
                outputText = "Kein HTML/CSS/JS-Code übergeben.",
                summary = "Leerer Code",
                durationMs = elapsed
            )
        }
        val wrappedHtml = wrapCodeAsHtmlDocument(code, requestedName)
        val saved = runCatching {
            repository.saveArtifact(
                fileName = if (requestedName.endsWith(".html", true) || requestedName.endsWith(".htm", true)) {
                    requestedName
                } else {
                    "$requestedName.html"
                },
                content = wrappedHtml,
                sourceTool = when (source) {
                    ToolSource.TERMINAL -> "terminal_model"
                    ToolSource.API -> "http_api"
                    ToolSource.UI -> "code_runner"
                }
            )
        }.getOrNull()
        return ToolExecutionResult(
            toolName = "run_html_js",
            success = true,
            outputText = "HTML/JS-Vorschau bereit in der lokalen WebView-Sandbox" +
                (saved?.let { " und als ${it.fileName} gespeichert." } ?: "."),
            summary = saved?.let { "Sandbox bereit: ${it.fileName}" } ?: "Sandbox bereit",
            artifact = saved,
            runnableHtml = wrappedHtml,
            durationMs = (System.currentTimeMillis() - started).coerceAtLeast(1L)
        )
    }

    private fun runCalculate(args: JSONObject, started: Long): ToolExecutionResult {
        val expr = args.optString("expression").ifBlank { args.optString("expr") }
        val res = UtilityTools.calculate(expr)
        val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
        return res.fold(
            onSuccess = { out ->
                ToolExecutionResult(
                    toolName = "calculate",
                    success = true,
                    outputText = "${out.expression} = ${out.formatted}",
                    summary = "= ${out.formatted}",
                    metadata = JSONObject().put("result", out.result).put("formatted", out.formatted),
                    durationMs = elapsed
                )
            },
            onFailure = { err ->
                ToolExecutionResult(
                    toolName = "calculate",
                    success = false,
                    outputText = "Rechenfehler: ${err.message}",
                    summary = "Rechenfehler",
                    durationMs = elapsed
                )
            }
        )
    }

    private fun runJsonFormat(args: JSONObject, started: Long): ToolExecutionResult {
        val raw = args.optString("json").ifBlank { args.optString("input") }
        val minify = args.optBoolean("minify", false)
        val res = UtilityTools.formatJson(raw, minify = minify)
        val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
        return res.fold(
            onSuccess = { out ->
                ToolExecutionResult(
                    toolName = "json_format",
                    success = true,
                    outputText = out.formatted,
                    summary = "Gültiges JSON-${out.typeLabel} (${out.elementCount} Einträge)",
                    metadata = JSONObject()
                        .put("valid", true)
                        .put("type", out.typeLabel)
                        .put("count", out.elementCount),
                    durationMs = elapsed
                )
            },
            onFailure = { err ->
                ToolExecutionResult(
                    toolName = "json_format",
                    success = false,
                    outputText = "Ungültiges JSON: ${err.message}",
                    summary = "Ungültiges JSON",
                    durationMs = elapsed
                )
            }
        )
    }

    private fun runRegexTest(args: JSONObject, started: Long): ToolExecutionResult {
        val pattern = args.optString("pattern")
        val text = args.optString("text")
        val ignoreCase = args.optBoolean("ignore_case", false)
        val multiline = args.optBoolean("multiline", false)
        val res = UtilityTools.testRegex(pattern, text, ignoreCase, multiline)
        val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
        return res.fold(
            onSuccess = { out ->
                val matchesArr = JSONArray()
                out.matches.forEach { m ->
                    matchesArr.put(
                        JSONObject()
                            .put("match", m.value)
                            .put("start", m.start)
                            .put("end", m.end)
                            .put("groups", JSONArray(m.groups))
                    )
                }
                val formatted = if (out.matches.isEmpty()) {
                    "Keine Treffer für /$pattern/."
                } else {
                    buildString {
                        appendLine("Regex /$pattern/: ${out.matchCount} Treffer" + if (out.truncated) " (gekürzt)" else "")
                        out.matches.take(20).forEachIndexed { idx, m ->
                            appendLine("${idx + 1}. \"${m.value}\" [${m.start}..${m.end}]" +
                                if (m.groups.isNotEmpty()) " Gruppen=${m.groups}" else "")
                        }
                    }.trimEnd()
                }
                ToolExecutionResult(
                    toolName = "regex_test",
                    success = true,
                    outputText = formatted,
                    summary = "${out.matchCount} Treffer",
                    metadata = JSONObject()
                        .put("match_count", out.matchCount)
                        .put("matches", matchesArr),
                    durationMs = elapsed
                )
            },
            onFailure = { err ->
                ToolExecutionResult(
                    toolName = "regex_test",
                    success = false,
                    outputText = "Regex-Fehler: ${err.message}",
                    summary = "Regex-Fehler",
                    durationMs = elapsed
                )
            }
        )
    }

    companion object {
        fun wrapCodeAsHtmlDocument(code: String, hintName: String = ""): String {
            val trimmed = code.trim()
            val lower = trimmed.lowercase()
            if (lower.startsWith("<!doctype html") || lower.contains("<html")) {
                return trimmed
            }
            val ext = hintName.substringAfterLast('.', "").lowercase()
            return when (ext) {
                "js", "mjs", "javascript" -> """
                    <!DOCTYPE html>
                    <html lang="de"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
                    <style>body{font-family:monospace;background:#0A0E12;color:#E6F1F5;padding:12px;margin:0;}</style>
                    </head><body><pre id="out"></pre><script>
                    $trimmed
                    </script></body></html>
                """.trimIndent()
                "css" -> """
                    <!DOCTYPE html>
                    <html lang="de"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
                    <style>$trimmed</style></head><body><h1>CSS Vorschau</h1><p>Beispieltext für deine Styles.</p>
                    <button>Button</button></body></html>
                """.trimIndent()
                else -> """
                    <!DOCTYPE html>
                    <html lang="de"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
                    <style>body{font-family:sans-serif;background:#0A0E12;color:#E6F1F5;padding:14px;margin:0;}button{padding:8px 14px;border-radius:8px;border:none;background:#00E676;color:#032111;font-weight:bold;}</style>
                    </head><body>$trimmed</body></html>
                """.trimIndent()
            }
        }
    }
}
