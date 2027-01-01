package com.example.engine

/**
 * Result returned when [RepetitionLoopDetector] detects a stuck repetition loop.
 */
data class RepetitionMatch(
    val reason: String,
    val repeatedSnippet: String
)

/**
 * Lightweight, allocation-conscious detector for repetition loops commonly produced by small
 * quantized GGUF models — covering both tight token/phrase loops and large multi-line
 * paragraph/sentence loops (including non-consecutive repeats with filler sentences in between).
 *
 * Intentionally ignores pure whitespace, punctuation, and markdown borders (e.g. `---`, `...`).
 */
object RepetitionLoopDetector {

    private const val TAIL_WINDOW_CHARS = 4000
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val BLANK_LINE_REGEX = Regex("\\n\\s*\\n+")
    private val SENTENCE_SPLIT_REGEX = Regex("[\\n.!?]+")

    fun detect(generatedText: String): RepetitionMatch? {
        if (generatedText.length < 24) return null
        val tail = if (generatedText.length > TAIL_WINDOW_CHARS) {
            generatedText.substring(generatedText.length - TAIL_WINDOW_CHARS)
        } else {
            generatedText
        }

        // 1. Repeated paragraphs (consecutive 2× for large blocks, or 3× anywhere)
        detectRepeatedParagraphs(tail)?.let { return it }

        // 2. Repeated identical non-empty lines (consecutive 3×, or 2× for long lines >= 60 chars)
        detectRepeatedLines(tail)?.let { return it }

        // 3. Repeated sentences (consecutive 2× for long sentences, or 3× anywhere)
        detectRepeatedSentences(tail)?.let { return it }

        // 4. Repeated exact suffix blocks (large 2×, medium 3×, short 4×)
        detectRepeatedSuffixBlock(tail)?.let { return it }

        // 5. Word n-gram loops (catches non-consecutive / interrupted / mid-word truncated big blocks)
        detectRepeatedWordNGrams(tail)?.let { return it }

        return null
    }

    private fun detectRepeatedParagraphs(tail: String): RepetitionMatch? {
        val paragraphs = tail.split(BLANK_LINE_REGEX)
            .map { normalizeWhitespace(it) }
            .filter { it.length >= 30 && hasMeaningfulContent(it, minAlnum = 10) }
        if (paragraphs.size < 2) return null

        // Back-to-back duplicate paragraph >= 45 chars
        val last = paragraphs.last()
        val prev = paragraphs[paragraphs.size - 2]
        if (last.length >= 45 && last.equals(prev, ignoreCase = true)) {
            return RepetitionMatch(
                reason = "Absatz direkt wiederholt",
                repeatedSnippet = last.take(60)
            )
        }

        // Non-consecutive duplicate paragraph (3× anywhere in window)
        val counts = HashMap<String, Int>()
        for (p in paragraphs) {
            val key = p.lowercase()
            val c = (counts[key] ?: 0) + 1
            if (c >= 3) {
                return RepetitionMatch(
                    reason = "Absatz 3× wiederholt",
                    repeatedSnippet = p.take(60)
                )
            }
            counts[key] = c
        }
        return null
    }

    private fun detectRepeatedLines(tail: String): RepetitionMatch? {
        val lines = tail.split('\n')
            .map { normalizeWhitespace(it) }
            .filter { it.isNotEmpty() }
        if (lines.size < 2) return null

        val last = lines.last()
        val prev1 = lines[lines.size - 2]
        if (last.length >= 60 &&
            hasMeaningfulContent(last, minAlnum = 20) &&
            last.equals(prev1, ignoreCase = true)
        ) {
            return RepetitionMatch(
                reason = "Lange Zeile direkt wiederholt",
                repeatedSnippet = last.take(60)
            )
        }

        if (lines.size >= 3) {
            val prev2 = lines[lines.size - 3]
            if (last.length >= 8 &&
                hasMeaningfulContent(last, minAlnum = 3) &&
                last.equals(prev1, ignoreCase = true) &&
                last.equals(prev2, ignoreCase = true)
            ) {
                return RepetitionMatch(
                    reason = "Identische Zeile 3× hintereinander",
                    repeatedSnippet = last.take(60)
                )
            }
        }
        return null
    }

    private fun detectRepeatedSentences(tail: String): RepetitionMatch? {
        val sentences = tail.split(SENTENCE_SPLIT_REGEX)
            .map { normalizeWhitespace(it) }
            .filter { it.length >= 40 && hasMeaningfulContent(it, minAlnum = 12) }
        if (sentences.size < 2) return null

        val last = sentences.last()
        val prev = sentences[sentences.size - 2]
        if (last.length >= 45 && last.equals(prev, ignoreCase = true)) {
            return RepetitionMatch(
                reason = "Satz direkt wiederholt",
                repeatedSnippet = last.take(60)
            )
        }

        val counts = HashMap<String, Int>()
        for (s in sentences) {
            val key = s.lowercase()
            val c = (counts[key] ?: 0) + 1
            if (c >= 3) {
                return RepetitionMatch(
                    reason = "Satz 3× wiederholt",
                    repeatedSnippet = s.take(60)
                )
            }
            counts[key] = c
        }
        return null
    }

    private fun detectRepeatedSuffixBlock(tail: String): RepetitionMatch? {
        val trimmed = tail.trimEnd()
        val len = trimmed.length
        if (len < 24) return null

        // Large exact block repeated 2× back-to-back (80..500 chars)
        val maxLarge = minOf(500, len / 2)
        for (p in maxLarge downTo 80) {
            val s1 = len - p
            val s2 = len - 2 * p
            if (regionsMatchIgnoreCase(trimmed, s1, s2, p)) {
                val unit = trimmed.substring(s1, len).trim()
                if (hasMeaningfulContent(unit, minAlnum = 25)) {
                    return RepetitionMatch(
                        reason = "Großer Textblock 2× wiederholt",
                        repeatedSnippet = unit.take(60)
                    )
                }
            }
        }

        // Medium sentence/phrase repeats (3× consecutive, 12..300 chars)
        val maxPeriod = minOf(300, len / 3)
        for (p in maxPeriod downTo 12) {
            val s1 = len - p
            val s2 = len - 2 * p
            val s3 = len - 3 * p
            if (regionsMatchIgnoreCase(trimmed, s1, s2, p) &&
                regionsMatchIgnoreCase(trimmed, s2, s3, p)
            ) {
                val unit = trimmed.substring(s1, len).trim()
                if (hasMeaningfulContent(unit, minAlnum = 4)) {
                    return RepetitionMatch(
                        reason = "Textblock 3× wiederholt",
                        repeatedSnippet = unit.take(60)
                    )
                }
            }
        }

        // Tight short loops (4× consecutive, 4..11 chars, e.g. "ja ja ja ja")
        val maxShort = minOf(11, len / 4)
        for (p in maxShort downTo 4) {
            val s1 = len - p
            val s2 = len - 2 * p
            val s3 = len - 3 * p
            val s4 = len - 4 * p
            if (regionsMatchIgnoreCase(trimmed, s1, s2, p) &&
                regionsMatchIgnoreCase(trimmed, s2, s3, p) &&
                regionsMatchIgnoreCase(trimmed, s3, s4, p)
            ) {
                val unit = trimmed.substring(s1, len).trim()
                if (hasMeaningfulContent(unit, minAlnum = 2)) {
                    return RepetitionMatch(
                        reason = "Kurzmuster 4× wiederholt",
                        repeatedSnippet = unit.take(40)
                    )
                }
            }
        }

        return null
    }

    private fun detectRepeatedWordNGrams(tail: String): RepetitionMatch? {
        val words = tail.trim()
            .split(WHITESPACE_REGEX)
            .filter { it.isNotEmpty() }
            .map { it.lowercase() }
        val count = words.size
        if (count < 8) return null

        // Single word repeated 8× consecutively (ignoring pure punctuation like "---")
        val lastWord = words[count - 1]
        if (hasMeaningfulContent(lastWord, minAlnum = 2)) {
            var allSame = true
            for (i in 2..8) {
                if (words[count - i] != lastWord) {
                    allSame = false
                    break
                }
            }
            if (allSame) {
                return RepetitionMatch(
                    reason = "Einzelwort 8× wiederholt",
                    repeatedSnippet = lastWord.take(40)
                )
            }
        }

        // Back-to-back phrase of 4..30 words repeated 3×
        val maxK = minOf(30, count / 3)
        for (k in maxK downTo 4) {
            var same = true
            var alnumChars = 0
            for (j in 0 until k) {
                val w1 = words[count - k + j]
                val w2 = words[count - 2 * k + j]
                val w3 = words[count - 3 * k + j]
                if (w1 != w2 || w2 != w3) {
                    same = false
                    break
                }
                alnumChars += w1.count { it.isLetterOrDigit() }
            }
            if (same && alnumChars >= 6) {
                val snippet = words.subList(count - k, count).joinToString(" ").take(60)
                return RepetitionMatch(
                    reason = "Wortfolge 3× wiederholt",
                    repeatedSnippet = snippet
                )
            }
        }

        // Non-consecutive large n-gram (14 words repeating 2× anywhere in window — catches mid-paragraph repeats)
        if (count >= 28) {
            val n = 14
            val seen = HashMap<String, Int>()
            for (i in 0..(count - n)) {
                val gram = words.subList(i, i + n).joinToString(" ")
                if (!hasMeaningfulContent(gram, minAlnum = 24)) continue
                val firstIdx = seen[gram]
                if (firstIdx != null && i - firstIdx >= n) {
                    return RepetitionMatch(
                        reason = "Großer Abschnitt wiederholt",
                        repeatedSnippet = gram.take(60)
                    )
                }
                if (firstIdx == null) seen[gram] = i
            }
        }

        // Non-consecutive medium n-gram (8 words repeating 3× anywhere — catches interrupted loops)
        if (count >= 24) {
            val n = 8
            val positions = HashMap<String, MutableList<Int>>()
            for (i in 0..(count - n)) {
                val gram = words.subList(i, i + n).joinToString(" ")
                if (!hasMeaningfulContent(gram, minAlnum = 16)) continue
                val list = positions.getOrPut(gram) { mutableListOf() }
                // Only count non-overlapping occurrences
                if (list.isEmpty() || i - list.last() >= n) {
                    list.add(i)
                    if (list.size >= 3) {
                        return RepetitionMatch(
                            reason = "Wortfolge 3× im Text wiederholt",
                            repeatedSnippet = gram.take(60)
                        )
                    }
                }
            }
        }

        return null
    }

    private fun normalizeWhitespace(text: String): String =
        text.trim().replace(WHITESPACE_REGEX, " ")

    private fun regionsMatchIgnoreCase(text: String, startA: Int, startB: Int, length: Int): Boolean {
        for (i in 0 until length) {
            if (!text[startA + i].equals(text[startB + i], ignoreCase = true)) {
                return false
            }
        }
        return true
    }

    private fun hasMeaningfulContent(text: String, minAlnum: Int): Boolean {
        var count = 0
        for (ch in text) {
            if (ch.isLetterOrDigit()) {
                count++
                if (count >= minAlnum) return true
            }
        }
        return false
    }
}
