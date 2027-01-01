package com.example.tools

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

object UtilityTools {

    // --- Safe Recursive-Descent Math Evaluator (no eval/reflection) ---

    data class CalcOutput(
        val expression: String,
        val result: Double,
        val formatted: String
    )

    fun calculate(rawExpression: String): Result<CalcOutput> = runCatching {
        val normalized = rawExpression
            .trim()
            .replace('×', '*')
            .replace('÷', '/')
            .replace('−', '-')
            .replace("²", "^2")
            .replace("³", "^3")
            .replace(",", ".")
            .replace(Regex("""(\d+(?:\.\d+)?)%""")) { "(${it.groupValues[1]}/100)" }

        require(normalized.isNotBlank()) { "Bitte gib einen Rechenausdruck ein." }
        require(normalized.length <= 512) { "Ausdruck ist zu lang (max. 512 Zeichen)." }

        val parser = ExprParser(normalized)
        val value = parser.parse()
        require(!value.isNaN() && !value.isInfinite()) { "Ergebnis ist undefiniert oder unendlich." }

        val formatted = formatDouble(value)
        CalcOutput(
            expression = rawExpression.trim(),
            result = value,
            formatted = formatted
        )
    }

    private fun formatDouble(v: Double): String {
        if (abs(v) < 1e-12) return "0"
        val asLong = v.toLong()
        return if (abs(v - asLong.toDouble()) < 1e-10 && abs(v) < 1e15) {
            asLong.toString()
        } else {
            "%.10f".format(java.util.Locale.ROOT, v).trimEnd('0').trimEnd('.')
        }
    }

    private class ExprParser(private val input: String) {
        private var pos = 0
        private var depth = 0

        fun parse(): Double {
            val result = parseExpression()
            skipWhitespace()
            if (pos < input.length) {
                throw IllegalArgumentException("Unerwartetes Zeichen bei Position ${pos + 1}: '${input[pos]}'")
            }
            return result
        }

        private fun skipWhitespace() {
            while (pos < input.length && input[pos].isWhitespace()) pos++
        }

        private fun peek(): Char? {
            skipWhitespace()
            return if (pos < input.length) input[pos] else null
        }

        private fun consume(ch: Char): Boolean {
            skipWhitespace()
            if (pos < input.length && input[pos] == ch) {
                pos++
                return true
            }
            return false
        }

        private fun parseExpression(): Double {
            var left = parseTerm()
            while (true) {
                when {
                    consume('+') -> left += parseTerm()
                    consume('-') -> left -= parseTerm()
                    else -> return left
                }
            }
        }

        private fun parseTerm(): Double {
            var left = parsePower()
            while (true) {
                when {
                    consume('*') -> left *= parsePower()
                    consume('/') -> {
                        val right = parsePower()
                        require(abs(right) > 1e-15) { "Division durch 0 ist nicht erlaubt." }
                        left /= right
                    }
                    consume('%') -> {
                        val right = parsePower()
                        require(abs(right) > 1e-15) { "Modulo durch 0 ist nicht erlaubt." }
                        left %= right
                    }
                    else -> return left
                }
            }
        }

        private fun parsePower(): Double {
            val base = parseUnary()
            return if (consume('^')) {
                val exp = parsePower()
                base.pow(exp)
            } else {
                base
            }
        }

        private fun parseUnary(): Double {
            return when {
                consume('+') -> parseUnary()
                consume('-') -> -parseUnary()
                else -> parsePrimary()
            }
        }

        private fun parsePrimary(): Double {
            depth++
            require(depth <= 64) { "Ausdruck zu tief verschachtelt." }
            try {
                skipWhitespace()
                if (pos >= input.length) throw IllegalArgumentException("Unvollständiger Ausdruck.")
                val ch = input[pos]
                return when {
                    ch == '(' -> {
                        pos++
                        val v = parseExpression()
                        if (!consume(')')) throw IllegalArgumentException("Schließende Klammer ')' fehlt.")
                        v
                    }
                    ch.isDigit() || ch == '.' -> parseNumber()
                    ch.isLetter() -> parseIdentifier()
                    else -> throw IllegalArgumentException("Ungültiges Zeichen: '$ch'")
                }
            } finally {
                depth--
            }
        }

        private fun parseNumber(): Double {
            val start = pos
            var seenDot = false
            while (pos < input.length) {
                val c = input[pos]
                if (c.isDigit()) {
                    pos++
                } else if (c == '.' && !seenDot) {
                    seenDot = true
                    pos++
                } else {
                    break
                }
            }
            val token = input.substring(start, pos)
            return token.toDoubleOrNull()
                ?: throw IllegalArgumentException("Ungültige Zahl: '$token'")
        }

        private fun parseIdentifier(): Double {
            val start = pos
            while (pos < input.length && (input[pos].isLetterOrDigit() || input[pos] == '_')) {
                pos++
            }
            val ident = input.substring(start, pos).lowercase(java.util.Locale.ROOT)
            if (ident == "pi") return Math.PI
            if (ident == "e") return Math.E

            if (!consume('(')) {
                throw IllegalArgumentException("Unbekannter Bezeichner oder fehlende '(' nach '$ident'.")
            }
            val arg = parseExpression()
            if (!consume(')')) {
                throw IllegalArgumentException("Schließende Klammer ')' nach '$ident(...)' fehlt.")
            }
            return when (ident) {
                "sqrt" -> {
                    require(arg >= 0.0) { "Wurzel aus negativer Zahl ist nicht reell." }
                    sqrt(arg)
                }
                "abs" -> abs(arg)
                "sin" -> sin(Math.toRadians(arg))
                "cos" -> cos(Math.toRadians(arg))
                "tan" -> tan(Math.toRadians(arg))
                "sinrad" -> sin(arg)
                "cosrad" -> cos(arg)
                "tanrad" -> tan(arg)
                "log", "log10" -> {
                    require(arg > 0.0) { "Logarithmus erfordert Wert > 0." }
                    log10(arg)
                }
                "ln" -> {
                    require(arg > 0.0) { "ln erfordert Wert > 0." }
                    ln(arg)
                }
                "round" -> round(arg)
                "floor" -> kotlin.math.floor(arg)
                "ceil" -> kotlin.math.ceil(arg)
                else -> throw IllegalArgumentException("Unbekannte Funktion: '$ident'.")
            }
        }
    }

    // --- JSON Formatter & Validator ---

    data class JsonFormatOutput(
        val valid: Boolean,
        val formatted: String,
        val typeLabel: String,
        val elementCount: Int
    )

    fun formatJson(raw: String, minify: Boolean = false, indentSpaces: Int = 2): Result<JsonFormatOutput> =
        runCatching {
            val trimmed = raw.trim()
            require(trimmed.isNotEmpty()) { "Bitte gib JSON-Text ein." }
            val indent = indentSpaces.coerceIn(1, 8)
            when {
                trimmed.startsWith("{") -> {
                    val obj = JSONObject(trimmed)
                    JsonFormatOutput(
                        valid = true,
                        formatted = if (minify) obj.toString() else obj.toString(indent),
                        typeLabel = "Object",
                        elementCount = obj.length()
                    )
                }
                trimmed.startsWith("[") -> {
                    val arr = JSONArray(trimmed)
                    JsonFormatOutput(
                        valid = true,
                        formatted = if (minify) arr.toString() else arr.toString(indent),
                        typeLabel = "Array",
                        elementCount = arr.length()
                    )
                }
                else -> throw IllegalArgumentException("JSON muss mit '{' oder '[' beginnen.")
            }
        }

    // --- Regex Tester ---

    data class RegexMatchItem(
        val index: Int,
        val value: String,
        val start: Int,
        val end: Int,
        val groups: List<String>
    )

    data class RegexTestOutput(
        val pattern: String,
        val matchCount: Int,
        val matches: List<RegexMatchItem>,
        val truncated: Boolean
    )

    fun testRegex(
        pattern: String,
        text: String,
        ignoreCase: Boolean = false,
        multiline: Boolean = false,
        maxMatches: Int = 50
    ): Result<RegexTestOutput> = runCatching {
        require(pattern.isNotEmpty()) { "Bitte gib ein Regex-Muster ein." }
        require(text.length <= 100_000) { "Eingabetext ist zu groß (max. 100.000 Zeichen)." }
        val options = buildSet {
            if (ignoreCase) add(RegexOption.IGNORE_CASE)
            if (multiline) add(RegexOption.MULTILINE)
        }
        val regex = Regex(pattern, options)
        val found = mutableListOf<RegexMatchItem>()
        var truncated = false
        for (m in regex.findAll(text)) {
            if (found.size >= maxMatches) {
                truncated = true
                break
            }
            val groups = if (m.groupValues.size > 1) m.groupValues.drop(1) else emptyList()
            found.add(
                RegexMatchItem(
                    index = found.size,
                    value = m.value,
                    start = m.range.first,
                    end = m.range.last + 1,
                    groups = groups
                )
            )
        }
        RegexTestOutput(
            pattern = pattern,
            matchCount = found.size,
            matches = found,
            truncated = truncated
        )
    }
}
