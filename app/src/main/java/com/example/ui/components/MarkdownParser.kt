package com.example.ui.components

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String, val isClosed: Boolean) : MarkdownBlock
    data class BulletList(val items: List<String>) : MarkdownBlock
    data class OrderedList(val items: List<Pair<String, String>>) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MarkdownBlock
    data object Divider : MarkdownBlock
}

object MarkdownParser {
    private val HEADING_REGEX = Regex("""^(#{1,6})\s+(.+?)\s*#*$""")
    private val FENCE_OPEN_REGEX = Regex("""^(`{3,}|~{3,})\s*([a-zA-Z0-9_+#.-]*)\s*$""")
    private val BULLET_REGEX = Regex("""^\s*[-*•]\s+(.+)$""")
    private val ORDERED_REGEX = Regex("""^\s*(\d+)[.)]\s+(.+)$""")
    private val DIVIDER_REGEX = Regex("""^\s*([-*_])(?:\s*\1){2,}\s*$""")
    private val TABLE_SEP_REGEX = Regex("""^\s*\|?(?:\s*:?-{2,}:?\s*\|)+\s*:?-{2,}:?\s*\|?\s*$""")

    fun parseBlocks(raw: String): List<MarkdownBlock> {
        if (raw.isEmpty()) return emptyList()
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val blocks = mutableListOf<MarkdownBlock>()
        var i = 0

        while (i < lines.size) {
            val line = lines[i]

            // Skip blank lines
            if (line.isBlank()) {
                i++
                continue
            }

            // Fenced code block (streaming-safe: unclosed fences still produce CodeBlock)
            val fenceMatch = FENCE_OPEN_REGEX.matchEntire(line.trimStart())
            if (fenceMatch != null) {
                val fenceMarker = fenceMatch.groupValues[1]
                val fenceChar = fenceMarker.first()
                val fenceLen = fenceMarker.length
                val lang = fenceMatch.groupValues[2].trim()
                val codeLines = mutableListOf<String>()
                i++
                var closed = false
                while (i < lines.size) {
                    val candidate = lines[i].trim()
                    if (candidate.length >= fenceLen && candidate.all { it == fenceChar }) {
                        closed = true
                        i++
                        break
                    }
                    codeLines.add(lines[i])
                    i++
                }
                blocks.add(
                    MarkdownBlock.CodeBlock(
                        language = lang,
                        code = codeLines.joinToString("\n"),
                        isClosed = closed
                    )
                )
                continue
            }

            // Divider
            if (DIVIDER_REGEX.matches(line)) {
                blocks.add(MarkdownBlock.Divider)
                i++
                continue
            }

            // Heading
            val headingMatch = HEADING_REGEX.matchEntire(line.trimStart())
            if (headingMatch != null) {
                blocks.add(
                    MarkdownBlock.Heading(
                        level = headingMatch.groupValues[1].length.coerceIn(1, 6),
                        text = headingMatch.groupValues[2].trim()
                    )
                )
                i++
                continue
            }

            // Pipe table
            if (i + 1 < lines.size && line.contains('|') && TABLE_SEP_REGEX.matches(lines[i + 1])) {
                val headers = splitTableRow(line)
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].isNotBlank() && lines[i].contains('|')) {
                    rows.add(splitTableRow(lines[i]))
                    i++
                }
                blocks.add(MarkdownBlock.Table(headers = headers, rows = rows))
                continue
            }

            // Blockquote
            if (line.trimStart().startsWith(">")) {
                val quoteLines = mutableListOf<String>()
                while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                    quoteLines.add(lines[i].trimStart().removePrefix(">").removePrefix(" "))
                    i++
                }
                blocks.add(MarkdownBlock.Quote(quoteLines.joinToString("\n").trim()))
                continue
            }

            // Bullet list
            if (BULLET_REGEX.matches(line)) {
                val items = mutableListOf<String>()
                while (i < lines.size) {
                    val m = BULLET_REGEX.matchEntire(lines[i]) ?: break
                    items.add(m.groupValues[1].trim())
                    i++
                }
                blocks.add(MarkdownBlock.BulletList(items))
                continue
            }

            // Ordered list
            if (ORDERED_REGEX.matches(line)) {
                val items = mutableListOf<Pair<String, String>>()
                while (i < lines.size) {
                    val m = ORDERED_REGEX.matchEntire(lines[i]) ?: break
                    items.add(m.groupValues[1] to m.groupValues[2].trim())
                    i++
                }
                blocks.add(MarkdownBlock.OrderedList(items))
                continue
            }

            // Paragraph until next blank or special block
            val paraLines = mutableListOf<String>()
            while (i < lines.size) {
                val cur = lines[i]
                if (cur.isBlank() || isSpecialBlockStart(lines, i)) break
                paraLines.add(cur)
                i++
            }
            if (paraLines.isNotEmpty()) {
                blocks.add(MarkdownBlock.Paragraph(paraLines.joinToString("\n")))
            } else {
                // Safety guard to avoid infinite loops on unexpected lines
                blocks.add(MarkdownBlock.Paragraph(line))
                i++
            }
        }
        return blocks
    }

    private fun isSpecialBlockStart(lines: List<String>, index: Int): Boolean {
        val line = lines[index]
        if (FENCE_OPEN_REGEX.matches(line.trimStart())) return true
        if (DIVIDER_REGEX.matches(line)) return true
        if (HEADING_REGEX.matches(line.trimStart())) return true
        if (line.trimStart().startsWith(">")) return true
        if (BULLET_REGEX.matches(line)) return true
        if (ORDERED_REGEX.matches(line)) return true
        if (index + 1 < lines.size && line.contains('|') && TABLE_SEP_REGEX.matches(lines[index + 1])) return true
        return false
    }

    private fun splitTableRow(line: String): List<String> {
        val trimmed = line.trim().removePrefix("|").removeSuffix("|")
        return trimmed.split('|').map { it.trim() }
    }
}
