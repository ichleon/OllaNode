package com.example.tools

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.net.URL
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.TimeUnit

class WebTools(
    private val client: OkHttpClient = defaultClient()
) {
    suspend fun searchWeb(query: String, maxResults: Int = 6): Result<List<WebSearchResult>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanQuery = query.trim()
                require(cleanQuery.isNotBlank()) { "Bitte gib einen Suchbegriff ein." }
                val limit = maxResults.coerceIn(1, 10)

                val body = FormBody.Builder()
                    .add("q", cleanQuery)
                    .add("kl", "de-de")
                    .build()

                val req = Request.Builder()
                    .url("https://html.duckduckgo.com/html/")
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "text/html,application/xhtml+xml")
                    .header("Accept-Language", "de,en;q=0.8")
                    .post(body)
                    .build()

                val html = client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Suche fehlgeschlagen (HTTP ${resp.code}).")
                    }
                    readBoundedText(resp.body?.byteStream(), MAX_SEARCH_HTML_BYTES)
                }

                val parsed = parseDuckDuckGoHtml(html, limit)
                if (parsed.isNotEmpty()) {
                    return@runCatching parsed
                }

                // Fallback to DuckDuckGo Lite if HTML layout returned empty
                val liteReq = Request.Builder()
                    .url("https://lite.duckduckgo.com/lite/")
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "text/html")
                    .post(body)
                    .build()
                val liteHtml = client.newCall(liteReq).execute().use { resp ->
                    if (!resp.isSuccessful) emptyList<WebSearchResult>()
                    else parseDuckDuckGoLiteHtml(
                        readBoundedText(resp.body?.byteStream(), MAX_SEARCH_HTML_BYTES),
                        limit
                    )
                }
                liteHtml
            }
        }

    suspend fun scrapeUrl(
        rawUrl: String,
        maxChars: Int = 8_000,
        blockPrivateHosts: Boolean = false
    ): Result<WebScrapeResult> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedUrl = normalizeHttpUrl(rawUrl)
            val parsedUrl = URL(normalizedUrl)
            val protocol = parsedUrl.protocol.lowercase(Locale.ROOT)
            require(protocol == "http" || protocol == "https") {
                "Nur http://- und https://-URLs werden unterstützt."
            }
            if (blockPrivateHosts) {
                val host = parsedUrl.host
                val addr = runCatching { InetAddress.getByName(host) }.getOrNull()
                if (addr != null && (addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress)) {
                    throw SecurityException("Zugriff auf lokale/private Adresse ($host) durch Modell-Schutz blockiert.")
                }
            }

            val req = Request.Builder()
                .url(normalizedUrl)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html,text/plain,application/json;q=0.9,*/*;q=0.5")
                .header("Accept-Language", "de,en;q=0.8")
                .get()
                .build()

            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("Abruf fehlgeschlagen (HTTP ${resp.code}).")
                }
                val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                val rawBody = readBoundedText(resp.body?.byteStream(), MAX_SCRAPE_HTML_BYTES)

                val result = if (contentType.contains("json") || contentType.contains("text/plain") || contentType.contains("markdown")) {
                    val trimmed = rawBody.trim()
                    val clipped = trimmed.length > maxChars
                    WebScrapeResult(
                        url = resp.request.url.toString(),
                        title = parsedUrl.host,
                        description = contentType,
                        textContent = if (clipped) trimmed.take(maxChars) else trimmed,
                        statusCode = resp.code,
                        truncated = clipped
                    )
                } else {
                    extractReadableTextFromHtml(
                        url = resp.request.url.toString(),
                        html = rawBody,
                        statusCode = resp.code,
                        maxChars = maxChars.coerceIn(500, 24_000)
                    )
                }
                result
            }
        }
    }

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36 OllaNode/1.0"
        private const val MAX_SEARCH_HTML_BYTES = 512 * 1024
        private const val MAX_SCRAPE_HTML_BYTES = 1024 * 1024

        private val SCRIPT_STYLE_REGEX = Regex(
            """<(script|style|noscript|svg|iframe|canvas|head|nav|footer|aside)\b[^>]*>.*?</\1>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val COMMENT_REGEX = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
        private val TITLE_REGEX = Regex(
            """<title\b[^>]*>(.*?)</title>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val META_DESC_REGEX = Regex(
            """<meta\b[^>]*name\s*=\s*["']description["'][^>]*content\s*=\s*["'](.*?)["'][^>]*>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val META_DESC_REV_REGEX = Regex(
            """<meta\b[^>]*content\s*=\s*["'](.*?)["'][^>]*name\s*=\s*["']description["'][^>]*>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val BLOCK_TAG_REGEX = Regex(
            """</?(p|div|br|li|ul|ol|h[1-6]|tr|section|article|blockquote|pre)\b[^>]*>""",
            RegexOption.IGNORE_CASE
        )
        private val ANY_TAG_REGEX = Regex("""<[^>]+>""")
        private val MULTI_SPACE_REGEX = Regex("""[ \t\r]+""")
        private val MULTI_NEWLINE_REGEX = Regex("""\n{3,}""")

        private val DDG_LINK_REGEX = Regex(
            """<a\b[^>]*class\s*=\s*["'][^"']*result__a[^"']*["'][^>]*href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val DDG_SNIPPET_REGEX = Regex(
            """<(?:a|div)\b[^>]*class\s*=\s*["'][^"']*result__snippet[^"']*["'][^>]*>(.*?)</(?:a|div)>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val DDG_LITE_LINK_REGEX = Regex(
            """<a\b[^>]*class\s*=\s*["'][^"']*result-link[^"']*["'][^>]*href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )
        private val DDG_LITE_SNIPPET_REGEX = Regex(
            """<td\b[^>]*class\s*=\s*["'][^"']*result-snippet[^"']*["'][^>]*>(.*?)</td>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        )

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        fun normalizeHttpUrl(raw: String): String {
            val trimmed = raw.trim()
            require(trimmed.isNotBlank()) { "Bitte gib eine URL ein." }
            return if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed
            } else {
                "https://$trimmed"
            }
        }

        fun parseDuckDuckGoHtml(html: String, maxResults: Int = 6): List<WebSearchResult> {
            val links = DDG_LINK_REGEX.findAll(html).toList()
            val snippets = DDG_SNIPPET_REGEX.findAll(html).toList()
            val results = mutableListOf<WebSearchResult>()
            for (i in links.indices) {
                if (results.size >= maxResults) break
                val rawHref = decodeHtmlEntities(links[i].groupValues[1])
                val url = unwrapDuckDuckGoRedirect(rawHref)
                if (!url.startsWith("http://") && !url.startsWith("https://")) continue
                val title = cleanInlineHtml(links[i].groupValues[2])
                val snippet = snippets.getOrNull(i)?.let { cleanInlineHtml(it.groupValues[1]) }.orEmpty()
                if (title.isNotBlank()) {
                    results.add(WebSearchResult(title = title, url = url, snippet = snippet))
                }
            }
            return results
        }

        fun parseDuckDuckGoLiteHtml(html: String, maxResults: Int = 6): List<WebSearchResult> {
            val links = DDG_LITE_LINK_REGEX.findAll(html).toList()
            val snippets = DDG_LITE_SNIPPET_REGEX.findAll(html).toList()
            val results = mutableListOf<WebSearchResult>()
            for (i in links.indices) {
                if (results.size >= maxResults) break
                val rawHref = decodeHtmlEntities(links[i].groupValues[1])
                val url = unwrapDuckDuckGoRedirect(rawHref)
                if (!url.startsWith("http://") && !url.startsWith("https://")) continue
                val title = cleanInlineHtml(links[i].groupValues[2])
                val snippet = snippets.getOrNull(i)?.let { cleanInlineHtml(it.groupValues[1]) }.orEmpty()
                if (title.isNotBlank()) {
                    results.add(WebSearchResult(title = title, url = url, snippet = snippet))
                }
            }
            return results
        }

        fun unwrapDuckDuckGoRedirect(href: String): String {
            val clean = href.trim()
            val full = when {
                clean.startsWith("//") -> "https:$clean"
                clean.startsWith("/") -> "https://duckduckgo.com$clean"
                else -> clean
            }
            if (full.contains("duckduckgo.com/l/") && full.contains("uddg=")) {
                val encoded = full.substringAfter("uddg=").substringBefore('&')
                return runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrDefault(full)
            }
            return full
        }

        fun extractReadableTextFromHtml(
            url: String,
            html: String,
            statusCode: Int = 200,
            maxChars: Int = 8_000
        ): WebScrapeResult {
            val title = TITLE_REGEX.find(html)?.groupValues?.get(1)?.let { cleanInlineHtml(it) }.orEmpty()
            val description = (META_DESC_REGEX.find(html) ?: META_DESC_REV_REGEX.find(html))
                ?.groupValues?.get(1)
                ?.let { cleanInlineHtml(it) }
                .orEmpty()

            var body = html
                .replace(COMMENT_REGEX, " ")
                .replace(SCRIPT_STYLE_REGEX, " ")
                .replace(BLOCK_TAG_REGEX, "\n")
                .replace(ANY_TAG_REGEX, " ")

            body = decodeHtmlEntities(body)
            body = body.lines()
                .map { it.replace(MULTI_SPACE_REGEX, " ").trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
                .replace(MULTI_NEWLINE_REGEX, "\n\n")
                .trim()

            val truncated = body.length > maxChars
            val finalContent = if (truncated) body.take(maxChars).trimEnd() + "\n… [gekürzt]" else body
            return WebScrapeResult(
                url = url,
                title = title.ifBlank { url },
                description = description,
                textContent = finalContent,
                statusCode = statusCode,
                truncated = truncated
            )
        }

        private fun cleanInlineHtml(raw: String): String =
            decodeHtmlEntities(raw.replace(ANY_TAG_REGEX, " "))
                .replace(MULTI_SPACE_REGEX, " ")
                .trim()

        fun decodeHtmlEntities(text: String): String {
            var s = text
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&nbsp;", " ")
                .replace("&ndash;", "–")
                .replace("&mdash;", "—")
                .replace("&hellip;", "…")
                .replace("&copy;", "©")
                .replace("&auml;", "ä")
                .replace("&ouml;", "ö")
                .replace("&uuml;", "ü")
                .replace("&Auml;", "Ä")
                .replace("&Ouml;", "Ö")
                .replace("&Uuml;", "Ü")
                .replace("&szlig;", "ß")
                .replace("&euro;", "€")
            s = Regex("""&#(\d+);""").replace(s) { m ->
                val code = m.groupValues[1].toIntOrNull()
                if (code != null && code in 1..0x10FFFF) {
                    runCatching { String(Character.toChars(code)) }.getOrDefault(m.value)
                } else m.value
            }
            s = Regex("""&#x([0-9a-fA-F]+);""").replace(s) { m ->
                val code = m.groupValues[1].toIntOrNull(16)
                if (code != null && code in 1..0x10FFFF) {
                    runCatching { String(Character.toChars(code)) }.getOrDefault(m.value)
                } else m.value
            }
            return s
        }

        private fun readBoundedText(stream: java.io.InputStream?, maxBytes: Int): String {
            if (stream == null) return ""
            val buffer = ByteArray(8192)
            val out = java.io.ByteArrayOutputStream()
            var total = 0
            while (total < maxBytes) {
                val read = stream.read(buffer, 0, minOf(buffer.size, maxBytes - total))
                if (read <= 0) break
                out.write(buffer, 0, read)
                total += read
            }
            return out.toString(Charsets.UTF_8.name())
        }
    }
}
