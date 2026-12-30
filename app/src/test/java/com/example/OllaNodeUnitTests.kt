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
}
