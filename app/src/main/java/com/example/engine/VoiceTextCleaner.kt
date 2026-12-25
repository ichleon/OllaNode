package com.example.engine

/**
 * Strips Markdown formatting, code blocks, and noisy raw URLs so Android TextToSpeech
 * reads LLM responses naturally without spelling out punctuation characters.
 */
object VoiceTextCleaner {
    private val FENCED_CODE_REGEX = Regex("```[a-zA-Z0-9_-]*\\s*[\\s\\S]*?```")
    private val INLINE_CODE_REGEX = Regex("`([^`]+)`")
    private val MARKDOWN_LINK_REGEX = Regex("\\[([^\\]]+)]\\((https?://[^\\s)]+)\\)")
    private val RAW_URL_REGEX = Regex("https?://\\S+")
    private val HEADING_REGEX = Regex("(?m)^\\s{0,3}#{1,6}\\s+")
    private val BULLET_REGEX = Regex("(?m)^\\s*[-*+]\\s+")
    private val BLOCKQUOTE_REGEX = Regex("(?m)^\\s*>+\\s*")
    private val BOLD_ITALIC_REGEX = Regex("(\\*\\*|__|\\*|_)")
    private val MULTI_SPACE_REGEX = Regex("[ \\t]+")
    private val MULTI_NEWLINE_REGEX = Regex("\\n{3,}")

    fun sanitizeForSpeech(raw: String, maxChars: Int = 1800): String {
        if (raw.isBlank()) return ""
        var text = raw.replace("\r\n", "\n")
        text = FENCED_CODE_REGEX.replace(text, " Codeblock übersprungen. ")
        text = MARKDOWN_LINK_REGEX.replace(text) { it.groupValues[1] }
        text = RAW_URL_REGEX.replace(text, " Link ")
        text = INLINE_CODE_REGEX.replace(text) { it.groupValues[1] }
        text = HEADING_REGEX.replace(text, "")
        text = BLOCKQUOTE_REGEX.replace(text, "")
        text = BULLET_REGEX.replace(text, "")
        text = BOLD_ITALIC_REGEX.replace(text, "")
        text = MULTI_SPACE_REGEX.replace(text, " ")
        text = MULTI_NEWLINE_REGEX.replace(text, "\n\n")
        text = text.lines()
            .joinToString("\n") { it.trim() }
            .trim()
        if (text.length > maxChars) {
            val cut = text.lastIndexOf(' ', maxChars).takeIf { it > maxChars / 2 } ?: maxChars
            text = text.substring(0, cut).trimEnd() + "…"
        }
        return text
    }
}
