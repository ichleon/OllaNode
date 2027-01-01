package com.example

import com.example.data.local.LocalModelEntity
import com.example.engine.ModelDownloadManager
import com.example.engine.ParsedSlashCommand
import com.example.engine.SlashCommandParser
import com.example.server.OllamaHttpServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OllaNodeUnitTests {

    @Test
    fun slashCommandsParseCorrectly() {
        assertEquals(ParsedSlashCommand.Help, SlashCommandParser.parse("/help"))
        assertEquals(ParsedSlashCommand.ListModels, SlashCommandParser.parse("/models"))
        assertEquals(ParsedSlashCommand.UseModel("qwen2.5:0.5b"), SlashCommandParser.parse("/use qwen2.5:0.5b"))
        assertEquals(ParsedSlashCommand.SetTemperature(0.8f), SlashCommandParser.parse("/temp 0,8"))
        assertTrue(SlashCommandParser.parse("/temp 3.5") is ParsedSlashCommand.Unknown)
        assertEquals(
            ParsedSlashCommand.SaveSnippet("Review", "Prüfe den Code"),
            SlashCommandParser.parse("/save Review | Prüfe den Code")
        )
        assertEquals(ParsedSlashCommand.Clear, SlashCommandParser.parse("/clear"))
        assertTrue(SlashCommandParser.parse("/unbekannt") is ParsedSlashCommand.Unknown)
    }

    @Test
    fun modelFileInferenceWorks() {
        val file = "Qwen2.5-0.5B-Instruct-Q4_K_M.gguf"
        assertEquals("qwen2", ModelDownloadManager.inferFamily(file))
        assertEquals("0.5B", ModelDownloadManager.inferParamSize(file))
        assertEquals("Q4_K_M", ModelDownloadManager.inferQuantization(file))
        assertTrue(ModelDownloadManager.buildTagFromFileName(file).contains("qwen2.5-0.5b"))
    }

    @Test
    fun ollamaTagsAndPsJsonFormat() {
        val model = LocalModelEntity(
            id = 1,
            name = "smollm2:135m",
            fileName = "SmolLM2-135M-Instruct-Q4_K_M.gguf",
            storagePath = "/tmp/model.gguf",
            sizeBytes = 105_000_000L,
            quantization = "Q4_K_M",
            parameterSize = "135M",
            family = "smollm2",
            digest = "abc123",
            isLoaded = true
        )
        val tagsJson = OllamaHttpServer.buildTagsJson(listOf(model))
        val arr = tagsJson.getJSONArray("models")
        assertEquals(1, arr.length())
        assertEquals("smollm2:135m", arr.getJSONObject(0).getString("name"))
        assertEquals("gguf", arr.getJSONObject(0).getJSONObject("details").getString("format"))

        val psEmpty = OllamaHttpServer.buildPsJson(null)
        assertEquals(0, psEmpty.getJSONArray("models").length())

        val psLoaded = OllamaHttpServer.buildPsJson(model)
        assertEquals("smollm2:135m", psLoaded.getJSONArray("models").getJSONObject(0).getString("model"))
    }

    @Test
    fun chatMessagesFormatExtractsSystemPrompt() {
        val arr = JSONArray()
            .put(JSONObject().put("role", "system").put("content", "Antworte knapp."))
            .put(JSONObject().put("role", "user").put("content", "Hallo"))
        val (prompt, sys) = OllamaHttpServer.formatChatMessages(arr)
        assertEquals("Antworte knapp.", sys)
        assertEquals("User: Hallo", prompt)
    }

    @Test
    fun memoryBudgetUsesStandardModeWhenModelFits() {
        val gb = 1024L * 1024L * 1024L
        val snapshot = com.example.engine.MemorySnapshot(totalRamBytes = 12L * gb, availableRamBytes = 7L * gb)
        val plan = com.example.engine.MemoryBudgetPlanner.planLoad(
            modelSizeBytes = 2L * gb,
            requestedContextLength = 2048,
            snapshot = snapshot
        )
        assertEquals(com.example.engine.ModelLoadMode.STANDARD_RAM, plan.mode)
        assertEquals(false, plan.useMmap)
        assertEquals(false, plan.useMlock)
        assertEquals(2048, plan.effectiveContextLength)
        assertEquals(512, plan.batchSize)
        assertEquals(false, plan.exceedsTotalBudget)
    }

    @Test
    fun memoryBudgetBlocksModelWhenExceedingMaxMinus15Gb() {
        val gb = 1024L * 1024L * 1024L
        val snapshot = com.example.engine.MemorySnapshot(totalRamBytes = 12L * gb, availableRamBytes = 8L * gb)
        // 20 GB model on 12 GB device (safe budget = 10.5 GB)
        val plan = com.example.engine.MemoryBudgetPlanner.planLoad(
            modelSizeBytes = 20L * gb,
            requestedContextLength = 4096,
            snapshot = snapshot
        )
        assertEquals(com.example.engine.ModelLoadMode.BLOCKED_EXCEEDS_RAM, plan.mode)
        assertEquals(false, plan.canAttemptLoad)
        assertEquals(false, plan.useMlock)
        assertTrue(plan.exceedsTotalBudget)
        assertTrue(plan.isExtremeOverflow)
        assertTrue(com.example.engine.MemoryBudgetPlanner.recommendedMaxModelHint(snapshot.safeTotalBudgetBytes).contains("30B-A3B"))
    }

    @Test
    fun memoryBudgetSwitchesToMmapWhenAvailableRamIsLow() {
        val gb = 1024L * 1024L * 1024L
        val snapshot = com.example.engine.MemorySnapshot(totalRamBytes = 12L * gb, availableRamBytes = 5L * gb)
        // 7.6 GB (e.g. Qwen3-30B-A3B IQ2_XXS) fits under 10.5 GB total budget (>65%), uses tight Ctx 512 / Batch 128
        val plan = com.example.engine.MemoryBudgetPlanner.planLoad(
            modelSizeBytes = (7.6 * gb).toLong(),
            requestedContextLength = 4096,
            snapshot = snapshot
        )
        assertEquals(com.example.engine.ModelLoadMode.LOW_RAM_MMAP, plan.mode)
        assertTrue(plan.canAttemptLoad)
        assertTrue(plan.useMmap)
        assertEquals(false, plan.useMlock)
        assertEquals(false, plan.exceedsTotalBudget)
        assertTrue(plan.exceedsAvailableBudget)
        assertEquals(512, plan.effectiveContextLength)
        assertEquals(128, plan.batchSize)
    }

    @Test
    fun memoryBudgetUsesModerateMmapForMediumModelWithLowFreeRam() {
        val gb = 1024L * 1024L * 1024L
        val snapshot = com.example.engine.MemorySnapshot(totalRamBytes = 12L * gb, availableRamBytes = 4L * gb)
        // 4.7 GB (Qwen2.5-7B Q4_K_M) is under 65% of 10.5 GB budget -> Ctx 1024 / Batch 256
        val plan = com.example.engine.MemoryBudgetPlanner.planLoad(
            modelSizeBytes = (4.7 * gb).toLong(),
            requestedContextLength = 4096,
            snapshot = snapshot
        )
        assertEquals(com.example.engine.ModelLoadMode.LOW_RAM_MMAP, plan.mode)
        assertTrue(plan.canAttemptLoad)
        assertTrue(plan.useMmap)
        assertEquals(1024, plan.effectiveContextLength)
        assertEquals(256, plan.batchSize)
    }

    @Test
    fun voiceCleanerStripsMarkdownAndCodeBlocks() {
        val raw = """
            # Überschrift
            Hallo **Welt**! Prüfe `code()` und [Doku](https://example.com/docs) oder https://foo.bar/test.
            ```kotlin
            val x = 42
            ```
            - Punkt eins
            * Punkt zwei
        """.trimIndent()
        val cleaned = com.example.engine.VoiceTextCleaner.sanitizeForSpeech(raw)
        assertTrue(!cleaned.contains("**"))
        assertTrue(!cleaned.contains("```"))
        assertTrue(!cleaned.contains("https://"))
        assertTrue(cleaned.contains("Überschrift"))
        assertTrue(cleaned.contains("Hallo Welt!"))
        assertTrue(cleaned.contains("Doku"))
        assertTrue(cleaned.contains("Codeblock übersprungen."))
        assertTrue(cleaned.contains("Punkt eins"))
    }

    @Test
    fun voiceErrorMappingFlagsOfflinePackHints() {
        val (_, langMissingHint) = com.example.engine.AndroidVoiceEngine.mapRecognitionError(13)
        assertTrue(langMissingHint)
        val (permMsg, permHint) = com.example.engine.AndroidVoiceEngine.mapRecognitionError(
            android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
        )
        assertTrue(permMsg.contains("Berechtigung"))
        assertEquals(false, permHint)
    }

    @Test
    fun networkIpv4ClassificationAndFilteringWorks() {
        assertTrue(com.example.engine.NetworkInfoProvider.isPrivateOrCgnatIpv4String("192.168.178.42"))
        assertTrue(com.example.engine.NetworkInfoProvider.isPrivateOrCgnatIpv4String("10.0.0.15"))
        assertTrue(com.example.engine.NetworkInfoProvider.isPrivateOrCgnatIpv4String("172.16.5.2"))
        assertTrue(com.example.engine.NetworkInfoProvider.isPrivateOrCgnatIpv4String("100.80.12.34"))
        assertEquals(false, com.example.engine.NetworkInfoProvider.isPrivateOrCgnatIpv4String("127.0.0.1"))
        assertEquals(false, com.example.engine.NetworkInfoProvider.isPrivateOrCgnatIpv4String("169.254.1.2"))
        assertEquals(false, com.example.engine.NetworkInfoProvider.isPrivateOrCgnatIpv4String("8.8.8.8"))

        assertTrue(
            com.example.engine.NetworkInfoProvider.classifyInterfacePriority("wlan0") <
                com.example.engine.NetworkInfoProvider.classifyInterfacePriority("ap0")
        )
        assertTrue(
            com.example.engine.NetworkInfoProvider.classifyInterfacePriority("ap0") <
                com.example.engine.NetworkInfoProvider.classifyInterfacePriority("tun0")
        )
    }

    @Test
    fun serverBaseUrlPrecedenceAndValidationWork() {
        assertTrue(com.example.engine.NetworkInfoProvider.isValidIpv4Format("192.168.178.42"))
        assertEquals(false, com.example.engine.NetworkInfoProvider.isValidIpv4Format("192.168.01.1"))
        assertEquals(false, com.example.engine.NetworkInfoProvider.isValidIpv4Format("999.1.1.1"))

        val autoState = com.example.data.model.ServerRuntimeState(
            localIp = "192.168.178.10",
            bindAllInterfaces = true
        )
        assertEquals("http://192.168.178.10:11434", autoState.baseUrl)

        val manualState = autoState.copy(manualBindIp = "192.168.178.99")
        assertEquals("http://192.168.178.99:11434", manualState.baseUrl)

        val localOnlyState = manualState.copy(bindAllInterfaces = false)
        assertEquals("http://127.0.0.1:11434", localOnlyState.baseUrl)
    }

    @Test
    fun parseContentRangeTotalParsesValidAndInvalidHeaders() {
        assertEquals(8_128_000_000L, ModelDownloadManager.parseContentRangeTotal("bytes 1024-8127999999/8128000000"))
        assertEquals(null, ModelDownloadManager.parseContentRangeTotal("bytes 0-100/*"))
        assertEquals(null, ModelDownloadManager.parseContentRangeTotal(null))
        assertEquals(null, ModelDownloadManager.parseContentRangeTotal(""))
        assertEquals(null, ModelDownloadManager.parseContentRangeTotal("bytes 0-100/invalid"))
    }

    @Test
    fun openAiCompatFormatterParsesChatAndResponsesAndBuildsValidJson() {
        val chatMessages = org.json.JSONArray()
            .put(org.json.JSONObject().put("role", "system").put("content", "Sei kurz."))
            .put(
                org.json.JSONObject()
                    .put("role", "user")
                    .put(
                        "content",
                        org.json.JSONArray()
                            .put(org.json.JSONObject().put("type", "text").put("text", "Hallo"))
                            .put(org.json.JSONObject().put("type", "input_text").put("text", "Welt"))
                    )
            )
        val (chatPrompt, chatSys) = com.example.server.OpenAiCompatFormatter.parseChatMessages(chatMessages)
        assertEquals("Sei kurz.", chatSys)
        assertEquals("User: Hallo\nWelt", chatPrompt)

        val responsesBody = org.json.JSONObject()
            .put("model", "qwen2.5:3b")
            .put("instructions", "Antworte auf Deutsch.")
            .put(
                "input",
                org.json.JSONArray()
                    .put(
                        org.json.JSONObject()
                            .put("role", "user")
                            .put(
                                "content",
                                org.json.JSONArray()
                                    .put(org.json.JSONObject().put("type", "input_text").put("text", "Wie spät?"))
                            )
                    )
            )
            .put("temperature", 0.3)
            .put("max_output_tokens", 128)
        val (respPrompt, respSys) = com.example.server.OpenAiCompatFormatter.parseResponsesInput(responsesBody)
        assertEquals("Antworte auf Deutsch.", respSys)
        assertEquals("User: Wie spät?", respPrompt)

        val merged = com.example.server.OpenAiCompatFormatter.mergeOpenAiParams(
            com.example.data.model.GenerationParams(),
            responsesBody
        )
        assertEquals(0.3f, merged.temperature, 0.01f)
        assertEquals(128, merged.maxTokens)

        val respJson = com.example.server.OpenAiCompatFormatter.buildResponseObjectJson(
            id = "resp_test",
            createdAt = 1000L,
            modelName = "qwen2.5:3b",
            status = "completed",
            messageId = "msg_test",
            text = "Es ist 18:47 Uhr.",
            params = merged,
            outputTokens = 7
        )
        assertEquals("response", respJson.getString("object"))
        assertEquals("completed", respJson.getString("status"))
        assertEquals("Es ist 18:47 Uhr.", respJson.getString("output_text"))
        assertEquals(7, respJson.getJSONObject("usage").getInt("output_tokens"))
        assertEquals(
            "output_text",
            respJson.getJSONArray("output").getJSONObject(0).getJSONArray("content").getJSONObject(0).getString("type")
        )

        val completionJson = com.example.server.OpenAiCompatFormatter.buildChatCompletionJson(
            id = "chatcmpl-test",
            created = 1000L,
            modelName = "qwen2.5:3b",
            content = "Hi!",
            completionTokens = 2
        )
        assertEquals("chat.completion", completionJson.getString("object"))
        assertEquals(
            "Hi!",
            completionJson.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
        )
        assertEquals(2, completionJson.getJSONObject("usage").getInt("completion_tokens"))
    }

    @Test
    fun repetitionLoopDetectorCatchesLoopsAndIgnoresNormalText() {
        val phraseLoop = "Das ist ein kurzer Test. Das ist ein kurzer Test. Das ist ein kurzer Test."
        assertTrue(com.example.engine.RepetitionLoopDetector.detect(phraseLoop) != null)

        val lineLoop = "Erste Antwortzeile hier\nErste Antwortzeile hier\nErste Antwortzeile hier"
        assertTrue(com.example.engine.RepetitionLoopDetector.detect(lineLoop) != null)

        val singleWordLoop = "Ich denke weiter und und und und und und und und"
        assertTrue(com.example.engine.RepetitionLoopDetector.detect(singleWordLoop) != null)

        val shortLoop = "Ergebnis: ja ok ja ok ja ok ja ok "
        assertTrue(com.example.engine.RepetitionLoopDetector.detect(shortLoop) != null)

        val normalGerman = "Hier ist eine klare Zusammenfassung des Themas. Zuerst betrachten wir die Grundlagen, danach schauen wir uns praktische Beispiele an und ziehen schließlich ein Fazit."
        assertEquals(null, com.example.engine.RepetitionLoopDetector.detect(normalGerman))

        val markdownBorder = "Abschnitt eins\n------------------------------------------------"
        assertEquals(null, com.example.engine.RepetitionLoopDetector.detect(markdownBorder))

        val shortGreeting = "Hallo Welt!"
        assertEquals(null, com.example.engine.RepetitionLoopDetector.detect(shortGreeting))

        // Exact large-paragraph loop cases reported with smollm2:135m
        val longPara = "Diese konstruktive \"KI-Assistance\" wird mit denen die konstruktive \"KI-Assistance\" aufgeordnet und zur Veröffentlichung über die \"KI-Assistance\" und \"kompletedien\" für die konstruktive \"KI-Assistance\" zu finden."
        val backToBackLarge = "$longPara\n\n$longPara"
        assertTrue(com.example.engine.RepetitionLoopDetector.detect(backToBackLarge) != null)

        val interruptedLarge = "$longPara\n\nDas ist es ein guter \"KI-Assistance\" und \"KI-Assistance\".\n\n$longPara"
        assertTrue(com.example.engine.RepetitionLoopDetector.detect(interruptedLarge) != null)

        val midWordTruncatedLarge = "$longPara\n\nDas ist es ein guter \"KI-Assistance\" und \"KI-Assistance\".\n\nDiese konstruktive \"KI-Assistance\" wird mit denen die konstruktive \"KI-Assistance\" aufgeordnet und zur Veröffentlichung über die \"k"
        assertTrue(com.example.engine.RepetitionLoopDetector.detect(midWordTruncatedLarge) != null)

        // Ensure multi-paragraph normal German response does not false-positive
        val normalMultiPara = """
            Die lokale Ausführung von Sprachmodellen auf Smartphones bietet klare Vorteile beim Datenschutz, weil alle Prompts und Antworten direkt auf dem Gerät bleiben.

            Besonders kleine quantisierte Modelle wie Qwen oder SmolLM2 lassen sich auch auf Mittelklasse-Geräten flüssig betreiben, wenn genügend Arbeitsspeicher frei ist.

            Für bessere Ergebnisse helfen präzise Anweisungen, eine moderate Temperature und das Vermeiden von unklaren oder zu breiten Fragestellungen.
        """.trimIndent()
        assertEquals(null, com.example.engine.RepetitionLoopDetector.detect(normalMultiPara))
    }

    @Test
    fun utilityToolsCalculatorJsonAndRegexWork() {
        val calc1 = com.example.tools.UtilityTools.calculate("(12,5 + 7,5) * 3 - sqrt(16)").getOrThrow()
        assertEquals("56", calc1.formatted)
        val calc2 = com.example.tools.UtilityTools.calculate("200 * 15%").getOrThrow()
        assertEquals("30", calc2.formatted)
        val calcErr = com.example.tools.UtilityTools.calculate("10 / 0")
        assertTrue(calcErr.isFailure)

        val formatted = com.example.tools.UtilityTools.formatJson("""{"a":1,"b":[2,3]}""", minify = false).getOrThrow()
        assertTrue(formatted.valid)
        assertEquals("Object", formatted.typeLabel)
        assertEquals(2, formatted.elementCount)
        assertTrue(formatted.formatted.contains("\n"))
        assertTrue(com.example.tools.UtilityTools.formatJson("{broken").isFailure)

        val regexOut = com.example.tools.UtilityTools.testRegex(
            pattern = """([a-z]+)@([a-z]+\.[a-z]+)""",
            text = "Mail: test@example.de und info@ollanode.org",
            ignoreCase = true
        ).getOrThrow()
        assertEquals(2, regexOut.matchCount)
        assertEquals(listOf("test", "example.de"), regexOut.matches[0].groups)
        assertTrue(com.example.tools.UtilityTools.testRegex("[unclosed", "abc").isFailure)
    }

    @Test
    fun webToolsParseDuckDuckGoAndExtractReadableText() {
        val ddgHtml = """
            <div class="result">
              <a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fkotlinlang.org%2Fdocs%2F">Kotlin &amp; Compose</a>
              <a class="result__snippet">Offizielle <b>Dokumentation</b> f&uuml;r Kotlin.</a>
            </div>
        """.trimIndent()
        val results = com.example.tools.WebTools.parseDuckDuckGoHtml(ddgHtml, 5)
        assertEquals(1, results.size)
        assertEquals("https://kotlinlang.org/docs/", results[0].url)
        assertEquals("Kotlin & Compose", results[0].title)
        assertTrue(results[0].snippet.contains("Dokumentation"))

        val pageHtml = """
            <html>
              <head><title>Beispiel &ndash; Seite</title><meta name="description" content="Kurze Info"><style>body{color:red}</style></head>
              <body>
                <nav>Menü Link</nav>
                <article><h1>Hallo Welt</h1><p>Erster Absatz mit &quot;Zitat&quot;.</p></article>
                <script>alert('xss')</script>
                <footer>Copyright</footer>
              </body>
            </html>
        """.trimIndent()
        val scraped = com.example.tools.WebTools.extractReadableTextFromHtml("https://example.com", pageHtml)
        assertEquals("Beispiel – Seite", scraped.title)
        assertEquals("Kurze Info", scraped.description)
        assertTrue(scraped.textContent.contains("Hallo Welt"))
        assertTrue(scraped.textContent.contains("\"Zitat\""))
        assertTrue(!scraped.textContent.contains("alert("))
        assertTrue(!scraped.textContent.contains("Menü Link"))
        assertTrue(!scraped.textContent.contains("Copyright"))
    }

    @Test
    fun toolCallParserAndArtifactSanitizerWork() {
        val allowed = setOf("web_search", "create_artifact", "calculate")
        val xmlOutput = """Ich schaue nach. <tool_call>{"name":"web_search","arguments":{"query":"Kotlin"}}</tool_call>"""
        val call1 = com.example.tools.ToolCallParser.parseFirstToolCall(xmlOutput, allowed)
        assertTrue(call1 != null)
        assertEquals("web_search", call1?.name)
        assertEquals("Kotlin", call1?.arguments?.getString("query"))
        assertEquals("Ich schaue nach.", com.example.tools.ToolCallParser.stripToolCallMarkup(xmlOutput))

        val fenced = "```json\n{\"name\":\"calculate\",\"arguments\":{\"expression\":\"2+2\"}}\n```"
        val call2 = com.example.tools.ToolCallParser.parseFirstToolCall(fenced, allowed)
        assertEquals("calculate", call2?.name)

        val unknown = """<tool_call>{"name":"delete_system","arguments":{}}</tool_call>"""
        assertEquals(null, com.example.tools.ToolCallParser.parseFirstToolCall(unknown, allowed))

        val safe = com.example.data.local.ArtifactStorage.sanitizeFileName("../../evil/path:name?.md")
        assertTrue(!safe.contains(".."))
        assertTrue(!safe.contains("/"))
        assertTrue(safe.endsWith(".md"))
        assertEquals("text/markdown", com.example.data.local.ArtifactStorage.mimeTypeForExtension("md"))
        assertTrue(com.example.data.local.ArtifactStorage.isRunnableWebExtension("html"))
        assertEquals(false, com.example.data.local.ArtifactStorage.isRunnableWebExtension("md"))
    }

    @Test
    fun markdownParserHandlesBlocksAndStreamingUnclosedFences() {
        val md = """
            # Titel
            Hallo **Welt** mit `code`.

            - Punkt A
            - Punkt B

            1. Eins
            2. Zwei

            > Ein Zitat

            ---

            | Name | Wert |
            | --- | --- |
            | A | 1 |

            ```kotlin
            val x = 42
        """.trimIndent()

        val blocks = com.example.ui.components.MarkdownParser.parseBlocks(md)
        assertTrue(blocks[0] is com.example.ui.components.MarkdownBlock.Heading)
        assertEquals(1, (blocks[0] as com.example.ui.components.MarkdownBlock.Heading).level)
        assertTrue(blocks[1] is com.example.ui.components.MarkdownBlock.Paragraph)
        assertTrue(blocks[2] is com.example.ui.components.MarkdownBlock.BulletList)
        assertTrue(blocks[3] is com.example.ui.components.MarkdownBlock.OrderedList)
        assertTrue(blocks[4] is com.example.ui.components.MarkdownBlock.Quote)
        assertTrue(blocks[5] is com.example.ui.components.MarkdownBlock.Divider)
        assertTrue(blocks[6] is com.example.ui.components.MarkdownBlock.Table)
        val codeBlock = blocks[7] as com.example.ui.components.MarkdownBlock.CodeBlock
        assertEquals("kotlin", codeBlock.language)
        assertEquals(false, codeBlock.isClosed)
        assertEquals("val x = 42", codeBlock.code)
    }

    @Test
    fun geminiFailoverClassificationAndDefaultSettingWork() {
        assertEquals(false, com.example.data.model.ServerSettings().geminiEnabled)
        assertTrue(com.example.engine.GeminiInferenceClient.isTransientServerMessage("HTTP 429 Too Many Requests"))
        assertTrue(com.example.engine.GeminiInferenceClient.isTransientServerMessage("503 Service Unavailable"))
        assertTrue(com.example.engine.GeminiInferenceClient.isTransientServerMessage("504 Deadline Exceeded"))
        assertTrue(com.example.engine.GeminiInferenceClient.isTransientServerMessage("Model overloaded due to high demand"))
        assertTrue(com.example.engine.GeminiInferenceClient.isTransientServerMessage("RESOURCE_EXHAUSTED quota"))
        assertEquals(false, com.example.engine.GeminiInferenceClient.isTransientServerMessage("HTTP 400 Invalid argument"))
        assertEquals(false, com.example.engine.GeminiInferenceClient.isTransientServerMessage("HTTP 401 Unauthorized"))
        assertEquals(false, com.example.engine.GeminiInferenceClient.isTransientServerMessage("HTTP 403 Forbidden"))
        assertEquals(false, com.example.engine.GeminiInferenceClient.isTransientServerMessage("App Check token invalid (503)"))
        assertEquals(false, com.example.engine.GeminiInferenceClient.isTransientServerMessage(null))
    }
}


