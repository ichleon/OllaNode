package com.example.ui.components

import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

data class SandboxConsoleEntry(
    val level: String,
    val message: String,
    val lineNumber: Int
)

/**
 * Isolated local WebView sandbox for HTML/CSS/JS execution.
 * File/content access and external navigation are disabled for Play-Policy safety.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CodeRunnerSandbox(
    htmlDocument: String,
    runVersion: Int,
    modifier: Modifier = Modifier,
    onConsoleEntry: (SandboxConsoleEntry) -> Unit
) {
    val context = LocalContext.current
    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            @Suppress("DEPRECATION")
            settings.allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            settings.allowUniversalAccessFromFileURLs = false
            settings.domStorageEnabled = false
            settings.databaseEnabled = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.cacheMode = WebSettings.LOAD_NO_CACHE

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString().orEmpty()
                    if (url.startsWith("about:") || url.startsWith("data:")) {
                        return false
                    }
                    onConsoleEntry(
                        SandboxConsoleEntry(
                            level = "WARN",
                            message = "Externe Navigation in der Sandbox blockiert: $url",
                            lineNumber = 0
                        )
                    )
                    return true
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                    if (consoleMessage != null) {
                        val levelName = when (consoleMessage.messageLevel()) {
                            ConsoleMessage.MessageLevel.ERROR -> "ERROR"
                            ConsoleMessage.MessageLevel.WARNING -> "WARN"
                            ConsoleMessage.MessageLevel.DEBUG -> "DEBUG"
                            else -> "LOG"
                        }
                        onConsoleEntry(
                            SandboxConsoleEntry(
                                level = levelName,
                                message = consoleMessage.message().orEmpty(),
                                lineNumber = consoleMessage.lineNumber()
                            )
                        )
                    }
                    return true
                }
            }
        }
    }

    DisposableEffect(webView) {
        onDispose {
            runCatching {
                webView.stopLoading()
                webView.destroy()
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        AndroidView(
            factory = { webView },
            update = { view ->
                val tagKey = runVersion to htmlDocument.hashCode()
                if (view.tag != tagKey) {
                    view.tag = tagKey
                    view.loadDataWithBaseURL(
                        null,
                        htmlDocument,
                        "text/html",
                        "UTF-8",
                        null
                    )
                }
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}
