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
}
