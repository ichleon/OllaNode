package com.example.engine

sealed class ParsedSlashCommand {
    data object Help : ParsedSlashCommand()
    data object ListModels : ParsedSlashCommand()
    data class UseModel(val modelQuery: String) : ParsedSlashCommand()
    data class SetSystemPrompt(val prompt: String) : ParsedSlashCommand()
    data class SetTemperature(val value: Float) : ParsedSlashCommand()
    data object ShowParams : ParsedSlashCommand()
    data class SaveSnippet(val title: String, val content: String) : ParsedSlashCommand()
    data object Status : ParsedSlashCommand()
    data object Export : ParsedSlashCommand()
    data object Clear : ParsedSlashCommand()
    data class Unknown(val raw: String, val error: String) : ParsedSlashCommand()
}

object SlashCommandParser {
    fun isSlashCommand(input: String): Boolean = input.trimStart().startsWith("/")

    fun parse(rawInput: String): ParsedSlashCommand {
        val trimmed = rawInput.trim()
        val parts = trimmed.split(Regex("\\s+"), limit = 2)
        val cmd = parts[0].lowercase()
        val arg = parts.getOrNull(1)?.trim().orEmpty()

        return when (cmd) {
            "/help", "/?" -> ParsedSlashCommand.Help
            "/models", "/ls", "/list" -> ParsedSlashCommand.ListModels
            "/use", "/load" -> {
                if (arg.isBlank()) {
                    ParsedSlashCommand.Unknown(trimmed, "Verwendung: /use <modellname>")
                } else {
                    ParsedSlashCommand.UseModel(arg)
                }
            }
            "/sys", "/system" -> {
                if (arg.isBlank()) {
                    ParsedSlashCommand.Unknown(trimmed, "Verwendung: /sys <system-prompt>")
                } else {
                    ParsedSlashCommand.SetSystemPrompt(arg)
                }
            }
            "/temp", "/temperature" -> {
                val parsed = arg.replace(',', '.').toFloatOrNull()
                if (parsed == null || parsed !in 0f..2f) {
                    ParsedSlashCommand.Unknown(trimmed, "Temperature muss zwischen 0.0 und 2.0 liegen (z. B. /temp 0.7)")
                } else {
                    ParsedSlashCommand.SetTemperature(parsed)
                }
            }
            "/params" -> ParsedSlashCommand.ShowParams
            "/save" -> {
                val split = arg.split("|", limit = 2)
                if (split.size < 2 || split[0].isBlank() || split[1].isBlank()) {
                    ParsedSlashCommand.Unknown(trimmed, "Verwendung: /save <titel> | <prompt-text>")
                } else {
                    ParsedSlashCommand.SaveSnippet(split[0].trim(), split[1].trim())
                }
            }
            "/status" -> ParsedSlashCommand.Status
            "/export" -> ParsedSlashCommand.Export
            "/clear", "/cls" -> ParsedSlashCommand.Clear
            else -> ParsedSlashCommand.Unknown(
                trimmed,
                "Unbekannter Befehl „$cmd“. Tippe /help für eine Übersicht."
            )
        }
    }
}
