package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Http
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.ArtifactEntity
import com.example.data.local.ArtifactStorage
import com.example.tools.ToolRegistry
import com.example.tools.UtilityTools
import com.example.tools.WebScrapeResult
import com.example.tools.WebSearchResult
import com.example.ui.components.CodeRunnerSandbox
import com.example.ui.components.EmptyTerminalState
import com.example.ui.components.MarkdownContent
import com.example.ui.components.SandboxConsoleEntry
import com.example.ui.formatBytes
import com.example.ui.formatClock
import com.example.ui.theme.MonoStyles
import kotlinx.coroutines.launch

enum class ToolsHubSection {
    TOOLS,
    ARTIFACTS
}

enum class ToolKind(val title: String, val subtitle: String, val icon: ImageVector) {
    WEB_SEARCH("Web-Suche", "DuckDuckGo ohne API-Key", Icons.Default.TravelExplore),
    WEB_SCRAPE("Web-Scraper", "Text aus URL extrahieren", Icons.Default.Http),
    CODE_CREATOR("Code-Creator", "Dateien & Code als Artefakt", Icons.Default.Code),
    CODE_RUNNER("Code-Runner", "HTML/CSS/JS Sandbox", Icons.Default.PlayArrow),
    CALCULATOR("Rechner", "Mathe sicher lokal berechnen", Icons.Default.Calculate),
    JSON_FORMAT("JSON-Formatter", "Prüfen, Formatieren, Minify", Icons.Default.DataObject),
    REGEX_TEST("Regex-Tester", "Muster, Treffer & Gruppen", Icons.Default.TextFields)
}

private enum class ArtifactFilter(val label: String) {
    ALL("Alle"),
    MD(".md"),
    TXT(".txt"),
    HTML(".html"),
    CODE("Code"),
    JSON("JSON")
}

private val DEFAULT_SANDBOX_HTML = """
<!DOCTYPE html>
<html lang="de">
<head>
  <meta charset="utf-8">
  <style>
    body {
      font-family: system-ui, sans-serif;
      background: #0A0E12;
      color: #E6F1F5;
      padding: 16px;
      margin: 0;
    }
    .card {
      background: #11171F;
      border: 1px solid #1F2D3A;
      border-radius: 12px;
      padding: 16px;
    }
    button {
      background: #00E676;
      color: #032111;
      border: none;
      border-radius: 8px;
      padding: 10px 16px;
      font-weight: 700;
      margin-top: 10px;
    }
  </style>
</head>
<body>
  <div class="card">
    <h2>OllaNode Sandbox</h2>
    <p id="status">Bereit für HTML, CSS &amp; JavaScript.</p>
    <button onclick="demo()">Test ausführen</button>
  </div>
  <script>
    let count = 0;
    function demo() {
      count++;
      document.getElementById('status').textContent = 'Klick #' + count + ' erfolgreich!';
      console.log('Sandbox Klick #' + count);
    }
  </script>
</body>
</html>
""".trimIndent()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsHubScreen(
    artifacts: List<ArtifactEntity>,
    toolsEnabledInTerminal: Boolean,
    initialSection: ToolsHubSection = ToolsHubSection.TOOLS,
    pendingSandboxCode: String? = null,
    onConsumePendingSandboxCode: () -> Unit = {},
    onToolsEnabledChanged: (Boolean) -> Unit,
    onSearchWeb: suspend (String) -> Result<List<WebSearchResult>>,
    onScrapeUrl: suspend (String) -> Result<WebScrapeResult>,
    onSaveArtifact: suspend (fileName: String, content: String, sourceTool: String) -> Result<ArtifactEntity>,
    onUpdateArtifact: suspend (id: Long, fileName: String, content: String) -> Result<ArtifactEntity?>,
    onReadArtifact: suspend (ArtifactEntity) -> String,
    onDeleteArtifact: (Long) -> Unit,
    onShareArtifact: (ArtifactEntity) -> Unit,
    onInsertIntoTerminal: (String) -> Unit,
    onToast: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var section by remember { mutableStateOf(initialSection) }
    var activeTool by remember { mutableStateOf<ToolKind>(ToolKind.WEB_SEARCH) }

    // Sandbox shared state so Terminal / Code-Creator / Artifacts can open code directly
    var sandboxCode by remember { mutableStateOf(DEFAULT_SANDBOX_HTML) }
    var sandboxRunVersion by remember { mutableIntStateOf(1) }
    val consoleEntries = remember { mutableStateListOf<SandboxConsoleEntry>() }

    // Artifact preview/edit sheet
    var selectedArtifact by remember { mutableStateOf<ArtifactEntity?>(null) }
    var selectedArtifactContent by remember { mutableStateOf("") }

    LaunchedEffect(pendingSandboxCode) {
        if (!pendingSandboxCode.isNullOrBlank()) {
            sandboxCode = ToolRegistry.wrapCodeAsHtmlDocument(pendingSandboxCode)
            sandboxRunVersion++
            consoleEntries.clear()
            activeTool = ToolKind.CODE_RUNNER
            section = ToolsHubSection.TOOLS
            onConsumePendingSandboxCode()
        }
    }

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        onToast("In Zwischenablage kopiert")
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Header with Tools | Artefakte switch
        Surface(
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Build,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = stringResource(R.string.tools_hub_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.tools_terminal_toggle),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Switch(
                            checked = toolsEnabledInTerminal,
                            onCheckedChange = onToolsEnabledChanged,
                            modifier = Modifier.testTag("tools_terminal_enable_switch")
                        )
                    }
                }

                // Segmented hub switcher: Tools | Artefakte
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HubSegmentButton(
                        selected = section == ToolsHubSection.TOOLS,
                        icon = Icons.Default.Build,
                        label = stringResource(R.string.tools_segment_tools),
                        onClick = { section = ToolsHubSection.TOOLS },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tools_segment_tools_button")
                    )
                    HubSegmentButton(
                        selected = section == ToolsHubSection.ARTIFACTS,
                        icon = Icons.Default.FolderOpen,
                        label = stringResource(R.string.tools_segment_artifacts, artifacts.size),
                        onClick = { section = ToolsHubSection.ARTIFACTS },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tools_segment_artifacts_button")
                    )
                }
            }
        }

        AnimatedContent(
            targetState = section,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "tools_hub_section",
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) { target ->
            when (target) {
                ToolsHubSection.TOOLS -> ToolsSectionContent(
                    activeTool = activeTool,
                    onSelectTool = { activeTool = it },
                    sandboxCode = sandboxCode,
                    sandboxRunVersion = sandboxRunVersion,
                    consoleEntries = consoleEntries,
                    onSandboxCodeChange = { sandboxCode = it },
                    onRunSandbox = {
                        consoleEntries.clear()
                        sandboxRunVersion++
                    },
                    onResetSandbox = {
                        sandboxCode = DEFAULT_SANDBOX_HTML
                        consoleEntries.clear()
                        sandboxRunVersion++
                    },
                    onConsoleEntry = { entry ->
                        if (consoleEntries.size > 120) consoleEntries.removeAt(0)
                        consoleEntries.add(entry)
                    },
                    onOpenInSandbox = { code, name ->
                        sandboxCode = ToolRegistry.wrapCodeAsHtmlDocument(code, name)
                        consoleEntries.clear()
                        sandboxRunVersion++
                        activeTool = ToolKind.CODE_RUNNER
                    },
                    onSearchWeb = onSearchWeb,
                    onScrapeUrl = onScrapeUrl,
                    onSaveArtifact = onSaveArtifact,
                    onCopy = ::copyToClipboard,
                    onInsertIntoTerminal = onInsertIntoTerminal,
                    onOpenArtifacts = { section = ToolsHubSection.ARTIFACTS },
                    onToast = onToast
                )

                ToolsHubSection.ARTIFACTS -> ArtifactsSectionContent(
                    artifacts = artifacts,
                    onCreateNew = {
                        activeTool = ToolKind.CODE_CREATOR
                        section = ToolsHubSection.TOOLS
                    },
                    onOpenPreview = { art ->
                        scope.launch {
                            selectedArtifactContent = onReadArtifact(art)
                            selectedArtifact = art
                        }
                    },
                    onOpenInRunner = { art ->
                        scope.launch {
                            val code = onReadArtifact(art)
                            sandboxCode = ToolRegistry.wrapCodeAsHtmlDocument(code, art.fileName)
                            consoleEntries.clear()
                            sandboxRunVersion++
                            activeTool = ToolKind.CODE_RUNNER
                            section = ToolsHubSection.TOOLS
                        }
                    },
                    onCopy = { art ->
                        scope.launch {
                            copyToClipboard(art.fileName, onReadArtifact(art))
                        }
                    },
                    onShare = onShareArtifact,
                    onDelete = onDeleteArtifact
                )
            }
        }
    }

    val previewing = selectedArtifact
    if (previewing != null) {
        ArtifactPreviewSheet(
            artifact = previewing,
            initialContent = selectedArtifactContent,
            onDismiss = { selectedArtifact = null },
            onSave = { newName, newContent ->
                scope.launch {
                    onUpdateArtifact(previewing.id, newName, newContent)
                        .onSuccess {
                            selectedArtifact = null
                            onToast("Artefakt aktualisiert")
                        }
                        .onFailure { onToast("Fehler: ${it.message}") }
                }
            },
            onOpenInRunner = { content, fileName ->
                selectedArtifact = null
                sandboxCode = ToolRegistry.wrapCodeAsHtmlDocument(content, fileName)
                consoleEntries.clear()
                sandboxRunVersion++
                activeTool = ToolKind.CODE_RUNNER
                section = ToolsHubSection.TOOLS
            },
            onCopy = { copyToClipboard(previewing.fileName, it) },
            onShare = { onShareArtifact(previewing) },
            onDelete = {
                selectedArtifact = null
                onDeleteArtifact(previewing.id)
            }
        )
    }
}

@Composable
private fun HubSegmentButton(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier.height(48.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ToolsSectionContent(
    activeTool: ToolKind,
    onSelectTool: (ToolKind) -> Unit,
    sandboxCode: String,
    sandboxRunVersion: Int,
    consoleEntries: List<SandboxConsoleEntry>,
    onSandboxCodeChange: (String) -> Unit,
    onRunSandbox: () -> Unit,
    onResetSandbox: () -> Unit,
    onConsoleEntry: (SandboxConsoleEntry) -> Unit,
    onOpenInSandbox: (String, String) -> Unit,
    onSearchWeb: suspend (String) -> Result<List<WebSearchResult>>,
    onScrapeUrl: suspend (String) -> Result<WebScrapeResult>,
    onSaveArtifact: suspend (String, String, String) -> Result<ArtifactEntity>,
    onCopy: (String, String) -> Unit,
    onInsertIntoTerminal: (String) -> Unit,
    onOpenArtifacts: () -> Unit,
    onToast: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Horizontal quick selector chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ToolKind.entries.forEach { kind ->
                FilterChip(
                    selected = activeTool == kind,
                    onClick = { onSelectTool(kind) },
                    leadingIcon = {
                        Icon(
                            imageVector = kind.icon,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text(kind.title, maxLines = 1) },
                    modifier = Modifier.testTag("tool_chip_${kind.name.lowercase()}")
                )
            }
        }

        // Active tool card
        when (activeTool) {
            ToolKind.WEB_SEARCH -> WebSearchToolCard(
                onSearchWeb = onSearchWeb,
                onSaveArtifact = onSaveArtifact,
                onCopy = onCopy,
                onInsertIntoTerminal = onInsertIntoTerminal,
                onOpenArtifacts = onOpenArtifacts,
                onToast = onToast
            )
            ToolKind.WEB_SCRAPE -> WebScrapeToolCard(
                onScrapeUrl = onScrapeUrl,
                onSaveArtifact = onSaveArtifact,
                onCopy = onCopy,
                onInsertIntoTerminal = onInsertIntoTerminal,
                onOpenArtifacts = onOpenArtifacts,
                onToast = onToast
            )
            ToolKind.CODE_CREATOR -> CodeCreatorToolCard(
                onSaveArtifact = onSaveArtifact,
                onOpenInSandbox = onOpenInSandbox,
                onOpenArtifacts = onOpenArtifacts,
                onToast = onToast
            )
            ToolKind.CODE_RUNNER -> CodeRunnerToolCard(
                code = sandboxCode,
                runVersion = sandboxRunVersion,
                consoleEntries = consoleEntries,
                onCodeChange = onSandboxCodeChange,
                onRun = onRunSandbox,
                onReset = onResetSandbox,
                onConsoleEntry = onConsoleEntry,
                onSaveArtifact = onSaveArtifact,
                onToast = onToast
            )
            ToolKind.CALCULATOR -> CalculatorToolCard(onCopy = onCopy, onInsertIntoTerminal = onInsertIntoTerminal)
            ToolKind.JSON_FORMAT -> JsonFormatterToolCard(
                onSaveArtifact = onSaveArtifact,
                onCopy = onCopy,
                onToast = onToast
            )
            ToolKind.REGEX_TEST -> RegexTesterToolCard(onCopy = onCopy)
        }
    }
}

@Composable
private fun ToolCardFrame(
    kind: ToolKind,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Icon(
                        imageVector = kind.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier
                            .padding(8.dp)
                            .size(18.dp)
                    )
                }
                Column {
                    Text(kind.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        kind.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            content()
        }
    }
}

@Composable
private fun WebSearchToolCard(
    onSearchWeb: suspend (String) -> Result<List<WebSearchResult>>,
    onSaveArtifact: suspend (String, String, String) -> Result<ArtifactEntity>,
    onCopy: (String, String) -> Unit,
    onInsertIntoTerminal: (String) -> Unit,
    onOpenArtifacts: () -> Unit,
    onToast: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<WebSearchResult>>(emptyList()) }

    fun buildMarkdown(): String = buildString {
        appendLine("# Web-Suche: $query")
        appendLine()
        results.forEachIndexed { idx, r ->
            appendLine("${idx + 1}. **${r.title}**")
            appendLine("   - URL: ${r.url}")
            if (r.snippet.isNotBlank()) appendLine("   - ${r.snippet}")
            appendLine()
        }
    }.trimEnd()

    ToolCardFrame(ToolKind.WEB_SEARCH) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Suchbegriff (z. B. Kotlin Compose Neuigkeiten)") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("tool_web_search_input")
        )
        Button(
            onClick = {
                if (query.isBlank() || isLoading) return@Button
                isLoading = true
                errorMsg = null
                scope.launch {
                    onSearchWeb(query)
                        .onSuccess { results = it }
                        .onFailure { errorMsg = it.message ?: "Suche fehlgeschlagen" }
                    isLoading = false
                }
            },
            enabled = query.isNotBlank() && !isLoading,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("tool_web_search_button")
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp),
                    color = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Im Web suchen")
            }
        }
        errorMsg?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (results.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val name = "suche_${query.take(24).replace(Regex("[^a-zA-Z0-9_-]"), "_")}.md"
                            onSaveArtifact(name, buildMarkdown(), "web_search")
                                .onSuccess {
                                    onToast("Gespeichert als ${it.fileName}")
                                    onOpenArtifacts()
                                }
                                .onFailure { onToast("Fehler: ${it.message}") }
                        }
                    },
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Als .md", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { onInsertIntoTerminal("Fasse diese Suchergebnisse kurz zusammen:\n\n${buildMarkdown()}") },
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Default.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Ins Terminal", maxLines = 1)
                }
            }
            results.forEach { r ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            r.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            r.url,
                            style = MonoStyles.LogLine,
                            color = MaterialTheme.colorScheme.secondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (r.snippet.isNotBlank()) {
                            Text(
                                r.snippet,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                            IconButton(onClick = { onCopy(r.title, r.url) }) {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = stringResource(R.string.cd_copy),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WebScrapeToolCard(
    onScrapeUrl: suspend (String) -> Result<WebScrapeResult>,
    onSaveArtifact: suspend (String, String, String) -> Result<ArtifactEntity>,
    onCopy: (String, String) -> Unit,
    onInsertIntoTerminal: (String) -> Unit,
    onOpenArtifacts: () -> Unit,
    onToast: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableStateOf<WebScrapeResult?>(null) }

    ToolCardFrame(ToolKind.WEB_SCRAPE) {
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text("URL (z. B. https://example.com)") },
            singleLine = true,
            textStyle = MonoStyles.LogLine,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("tool_web_scrape_input")
        )
        Button(
            onClick = {
                if (url.isBlank() || isLoading) return@Button
                isLoading = true
                errorMsg = null
                scope.launch {
                    onScrapeUrl(url)
                        .onSuccess { page = it }
                        .onFailure { errorMsg = it.message ?: "Abruf fehlgeschlagen" }
                    isLoading = false
                }
            },
            enabled = url.isNotBlank() && !isLoading,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("tool_web_scrape_button")
        ) {
            if (isLoading) {
                LinearProgressIndicator(modifier = Modifier.width(64.dp))
            } else {
                Icon(Icons.Default.Http, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Seite extrahieren")
            }
        }
        errorMsg?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        page?.let { scraped ->
            val md = "# ${scraped.title}\nURL: ${scraped.url}\n\n${scraped.textContent}"
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            val name = "scrape_${scraped.title.take(24).replace(Regex("[^a-zA-Z0-9_-]"), "_")}.md"
                            onSaveArtifact(name, md, "web_scrape")
                                .onSuccess {
                                    onToast("Gespeichert als ${it.fileName}")
                                    onOpenArtifacts()
                                }
                                .onFailure { onToast("Fehler: ${it.message}") }
                        }
                    },
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Als .md", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { onCopy(scraped.title, md) },
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.cd_copy), modifier = Modifier.size(16.dp))
                }
                OutlinedButton(
                    onClick = { onInsertIntoTerminal("Analysiere folgenden Webseiten-Inhalt:\n\n${md.take(3000)}") },
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Default.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Terminal", maxLines = 1)
                }
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.background,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(scraped.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Text(
                        "HTTP ${scraped.statusCode} · ${scraped.textContent.length} Zeichen" +
                            if (scraped.truncated) " (gekürzt)" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        scraped.textContent.take(2000),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun CodeCreatorToolCard(
    onSaveArtifact: suspend (String, String, String) -> Result<ArtifactEntity>,
    onOpenInSandbox: (String, String) -> Unit,
    onOpenArtifacts: () -> Unit,
    onToast: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var baseName by remember { mutableStateOf("notiz") }
    var selectedExt by remember { mutableStateOf("md") }
    var content by remember { mutableStateOf("# Neue Notiz\n\nHier steht dein Inhalt...") }
    val extensions = listOf("md", "txt", "html", "css", "js", "json", "py", "csv")

    val fullName = remember(baseName, selectedExt) {
        val clean = baseName.trim().substringBeforeLast('.').ifBlank { "artefakt" }
        "$clean.$selectedExt"
    }

    ToolCardFrame(ToolKind.CODE_CREATOR) {
        OutlinedTextField(
            value = baseName,
            onValueChange = { baseName = it },
            label = { Text("Dateiname (wird zu $fullName)") },
            singleLine = true,
            textStyle = MonoStyles.LogLine,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("tool_creator_filename_input")
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            extensions.forEach { ext ->
                FilterChip(
                    selected = selectedExt == ext,
                    onClick = { selectedExt = ext },
                    label = { Text(".$ext", style = MonoStyles.CodeBadge) }
                )
            }
        }
        OutlinedTextField(
            value = content,
            onValueChange = { content = it },
            label = { Text("Dateiinhalt / Code") },
            minLines = 6,
            maxLines = 14,
            textStyle = MonoStyles.TerminalBody,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("tool_creator_content_input")
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    scope.launch {
                        onSaveArtifact(fullName, content, "code_creator")
                            .onSuccess {
                                onToast("Artefakt gespeichert: ${it.fileName}")
                                onOpenArtifacts()
                            }
                            .onFailure { onToast("Speichern fehlgeschlagen: ${it.message}") }
                    }
                },
                enabled = content.isNotBlank(),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("tool_creator_save_button")
            ) {
                Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Speichern")
            }
            if (ArtifactStorage.isRunnableWebExtension(selectedExt)) {
                OutlinedButton(
                    onClick = { onOpenInSandbox(content, fullName) },
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Ausführen")
                }
            }
        }
    }
}

@Composable
private fun CodeRunnerToolCard(
    code: String,
    runVersion: Int,
    consoleEntries: List<SandboxConsoleEntry>,
    onCodeChange: (String) -> Unit,
    onRun: () -> Unit,
    onReset: () -> Unit,
    onConsoleEntry: (SandboxConsoleEntry) -> Unit,
    onSaveArtifact: suspend (String, String, String) -> Result<ArtifactEntity>,
    onToast: (String) -> Unit
) {
    val scope = rememberCoroutineScope()

    ToolCardFrame(ToolKind.CODE_RUNNER) {
        Text(
            text = "Abgeschottete lokale WebView-Sandbox (kein Dateizugriff, keine externen Navigationen).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.tertiary
        )
        OutlinedTextField(
            value = code,
            onValueChange = onCodeChange,
            label = { Text("HTML / CSS / JS Code") },
            minLines = 6,
            maxLines = 12,
            textStyle = MonoStyles.LogLine,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("tool_runner_code_input")
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onRun,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("tool_runner_execute_button")
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Ausführen")
            }
            OutlinedButton(
                onClick = onReset,
                modifier = Modifier.height(48.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = "Zurücksetzen", modifier = Modifier.size(18.dp))
            }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        onSaveArtifact("sandbox_${System.currentTimeMillis() % 10000}.html", code, "code_runner")
                            .onSuccess { onToast("Gespeichert: ${it.fileName}") }
                            .onFailure { onToast("Fehler: ${it.message}") }
                    }
                },
                modifier = Modifier.height(48.dp)
            ) {
                Icon(Icons.Default.Save, contentDescription = "Speichern", modifier = Modifier.size(18.dp))
            }
        }
        CodeRunnerSandbox(
            htmlDocument = code,
            runVersion = runVersion,
            onConsoleEntry = onConsoleEntry,
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .testTag("tool_runner_webview")
        )
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.background,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "JS-Konsole (${consoleEntries.size})",
                    style = MonoStyles.CodeBadge,
                    color = MaterialTheme.colorScheme.secondary
                )
                if (consoleEntries.isEmpty()) {
                    Text(
                        "Keine Konsolenausgaben.",
                        style = MonoStyles.LogLine,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    consoleEntries.takeLast(12).forEach { entry ->
                        val col = when (entry.level) {
                            "ERROR" -> MaterialTheme.colorScheme.error
                            "WARN" -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        }
                        Text(
                            "[${entry.level}] ${entry.message}",
                            style = MonoStyles.LogLine,
                            color = col
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalculatorToolCard(
    onCopy: (String, String) -> Unit,
    onInsertIntoTerminal: (String) -> Unit
) {
    var expr by remember { mutableStateOf("(1250 * 1.19) + sqrt(144)") }
    val evalResult by remember(expr) {
        derivedStateOf {
            if (expr.isBlank()) null else UtilityTools.calculate(expr)
        }
    }

    ToolCardFrame(ToolKind.CALCULATOR) {
        OutlinedTextField(
            value = expr,
            onValueChange = { expr = it },
            label = { Text("Ausdruck (+, -, *, /, ^, %, sqrt, sin, cos, log, ln, pi)") },
            singleLine = true,
            textStyle = MonoStyles.Endpoint,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("tool_calc_input")
        )
        evalResult?.fold(
            onSuccess = { out ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "= ${out.formatted}",
                            style = MonoStyles.MetricValue,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { onCopy("Ergebnis", out.formatted) }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.cd_copy))
                        }
                        IconButton(onClick = { onInsertIntoTerminal("${out.expression} = ${out.formatted}") }) {
                            Icon(Icons.Default.Terminal, contentDescription = "Ins Terminal")
                        }
                    }
                }
            },
            onFailure = { err ->
                Text(
                    err.message ?: "Ungültiger Ausdruck",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        )
    }
}

@Composable
private fun JsonFormatterToolCard(
    onSaveArtifact: suspend (String, String, String) -> Result<ArtifactEntity>,
    onCopy: (String, String) -> Unit,
    onToast: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var rawJson by remember { mutableStateOf("""{"app":"OllaNode","tools":["web_search","code_runner"],"lokal":true}""") }
    var output by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    fun run(minify: Boolean) {
        UtilityTools.formatJson(rawJson, minify = minify).fold(
            onSuccess = {
                output = it.formatted
                statusMsg = "Gültiges JSON-${it.typeLabel} (${it.elementCount} Einträge)"
                isError = false
            },
            onFailure = {
                statusMsg = it.message ?: "Ungültiges JSON"
                isError = true
            }
        )
    }

    ToolCardFrame(ToolKind.JSON_FORMAT) {
        OutlinedTextField(
            value = rawJson,
            onValueChange = { rawJson = it },
            label = { Text("JSON-Eingabe") },
            minLines = 4,
            maxLines = 10,
            textStyle = MonoStyles.LogLine,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("tool_json_input")
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { run(minify = false) },
                modifier = Modifier.weight(1f).height(48.dp)
            ) { Text("Formatieren") }
            OutlinedButton(
                onClick = { run(minify = true) },
                modifier = Modifier.weight(1f).height(48.dp)
            ) { Text("Minify") }
        }
        statusMsg?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
        }
        if (output.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.background,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        IconButton(onClick = { onCopy("JSON", output) }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.cd_copy), modifier = Modifier.size(16.dp))
                        }
                        IconButton(onClick = {
                            scope.launch {
                                onSaveArtifact("daten_${System.currentTimeMillis() % 10000}.json", output, "json_format")
                                    .onSuccess { onToast("Gespeichert: ${it.fileName}") }
                            }
                        }) {
                            Icon(Icons.Default.Save, contentDescription = "Als .json speichern", modifier = Modifier.size(16.dp))
                        }
                    }
                    Text(output, style = MonoStyles.LogLine)
                }
            }
        }
    }
}

@Composable
private fun RegexTesterToolCard(onCopy: (String, String) -> Unit) {
    var pattern by remember { mutableStateOf("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""") }
    var sampleText by remember { mutableStateOf("Kontakt: max@example.de oder support@ollanode.local") }
    var ignoreCase by remember { mutableStateOf(true) }

    val regexResult by remember(pattern, sampleText, ignoreCase) {
        derivedStateOf {
            if (pattern.isBlank()) null else UtilityTools.testRegex(pattern, sampleText, ignoreCase = ignoreCase)
        }
    }

    ToolCardFrame(ToolKind.REGEX_TEST) {
        OutlinedTextField(
            value = pattern,
            onValueChange = { pattern = it },
            label = { Text("Regex-Muster") },
            singleLine = true,
            textStyle = MonoStyles.LogLine,
            modifier = Modifier.fillMaxWidth().testTag("tool_regex_pattern_input")
        )
        OutlinedTextField(
            value = sampleText,
            onValueChange = { sampleText = it },
            label = { Text("Testtext") },
            minLines = 3,
            maxLines = 6,
            textStyle = MonoStyles.LogLine,
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Groß-/Kleinschreibung ignorieren", style = MaterialTheme.typography.bodySmall)
            Switch(checked = ignoreCase, onCheckedChange = { ignoreCase = it })
        }
        regexResult?.fold(
            onSuccess = { out ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "${out.matchCount} Treffer" + if (out.truncated) " (gekürzt)" else "",
                            style = MonoStyles.CodeBadge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        out.matches.forEachIndexed { idx, m ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "${idx + 1}. \"${m.value}\" [${m.start}..${m.end}]" +
                                        if (m.groups.isNotEmpty()) " ${m.groups}" else "",
                                    style = MonoStyles.LogLine,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { onCopy("Treffer", m.value) }) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.cd_copy), modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            },
            onFailure = {
                Text(it.message ?: "Regex-Fehler", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        )
    }
}

@Composable
private fun ArtifactsSectionContent(
    artifacts: List<ArtifactEntity>,
    onCreateNew: () -> Unit,
    onOpenPreview: (ArtifactEntity) -> Unit,
    onOpenInRunner: (ArtifactEntity) -> Unit,
    onCopy: (ArtifactEntity) -> Unit,
    onShare: (ArtifactEntity) -> Unit,
    onDelete: (Long) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(ArtifactFilter.ALL) }

    val filtered by remember(artifacts, search, filter) {
        derivedStateOf {
            artifacts.filter { art ->
                val matchesSearch = search.isBlank() ||
                    art.fileName.contains(search, ignoreCase = true) ||
                    art.sourceTool.contains(search, ignoreCase = true)
                val matchesFilter = when (filter) {
                    ArtifactFilter.ALL -> true
                    ArtifactFilter.MD -> art.extension in setOf("md", "markdown")
                    ArtifactFilter.TXT -> art.extension in setOf("txt", "log")
                    ArtifactFilter.HTML -> art.extension in setOf("html", "htm")
                    ArtifactFilter.CODE -> art.extension in setOf("js", "ts", "css", "py", "kt", "java", "sh", "sql")
                    ArtifactFilter.JSON -> art.extension in setOf("json", "yaml", "yml", "xml", "csv")
                }
                matchesSearch && matchesFilter
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Artefakte durchsuchen…") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("artifacts_search_input")
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ArtifactFilter.entries.forEach { f ->
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        label = { Text(f.label, style = MonoStyles.CodeBadge) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                EmptyTerminalState(
                    icon = Icons.Default.Description,
                    title = stringResource(R.string.artifacts_empty_title),
                    subtitle = stringResource(R.string.artifacts_empty_subtitle),
                    modifier = Modifier.align(Alignment.Center),
                    action = {
                        Button(onClick = onCreateNew, modifier = Modifier.height(48.dp)) {
                            Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.artifacts_create_first))
                        }
                    }
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.id }) { art ->
                    ArtifactListCard(
                        artifact = art,
                        onOpen = { onOpenPreview(art) },
                        onRun = { onOpenInRunner(art) },
                        onCopy = { onCopy(art) },
                        onShare = { onShare(art) },
                        onDelete = { onDelete(art.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtifactListCard(
    artifact: ArtifactEntity,
    onOpen: () -> Unit,
    onRun: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    val isRunnable = ArtifactStorage.isRunnableWebExtension(artifact.extension)
    val badgeColor = when (artifact.extension) {
        "md", "markdown" -> MaterialTheme.colorScheme.primary
        "html", "htm", "js", "css" -> MaterialTheme.colorScheme.secondary
        "json" -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("artifact_item_${artifact.id}")
    ) {
        Column(modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = badgeColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = ".${artifact.extension.uppercase()}",
                        style = MonoStyles.CodeBadge,
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        artifact.fileName,
                        style = MonoStyles.Endpoint,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${formatBytes(artifact.sizeBytes)} · ${artifact.sourceTool} · ${formatClock(artifact.updatedAt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isRunnable) {
                    IconButton(onClick = onRun) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = stringResource(R.string.md_run_in_sandbox),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                IconButton(onClick = onCopy) {
                    Icon(
                        Icons.Default.ContentCopy,
                        contentDescription = stringResource(R.string.cd_copy),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp)
                    )
                }
                IconButton(onClick = onShare) {
                    Icon(
                        Icons.Default.Share,
                        contentDescription = stringResource(R.string.terminal_export),
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(17.dp)
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArtifactPreviewSheet(
    artifact: ArtifactEntity,
    initialContent: String,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
    onOpenInRunner: (String, String) -> Unit,
    onCopy: (String) -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    var fileName by remember(artifact.id) { mutableStateOf(artifact.fileName) }
    var content by remember(artifact.id, initialContent) { mutableStateOf(initialContent) }
    var previewMarkdown by remember(artifact.id) {
        mutableStateOf(artifact.extension in setOf("md", "markdown"))
    }
    val isMarkdown = artifact.extension in setOf("md", "markdown")
    val isRunnable = ArtifactStorage.isRunnableWebExtension(artifact.extension)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    artifact.fileName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.action_close))
                }
            }

            OutlinedTextField(
                value = fileName,
                onValueChange = { fileName = it },
                label = { Text("Dateiname") },
                singleLine = true,
                textStyle = MonoStyles.LogLine,
                modifier = Modifier.fillMaxWidth()
            )

            if (isMarkdown) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = previewMarkdown,
                        onClick = { previewMarkdown = true },
                        label = { Text("Vorschau") }
                    )
                    FilterChip(
                        selected = !previewMarkdown,
                        onClick = { previewMarkdown = false },
                        leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("Bearbeiten") }
                    )
                }
            }

            if (isMarkdown && previewMarkdown) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.background,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(modifier = Modifier.padding(12.dp)) {
                        MarkdownContent(
                            markdown = content,
                            onCopyCode = onCopy
                        )
                    }
                }
            } else {
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Inhalt") },
                    minLines = 8,
                    maxLines = 16,
                    textStyle = MonoStyles.LogLine,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onSave(fileName, content) },
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_save))
                }
                if (isRunnable) {
                    OutlinedButton(
                        onClick = { onOpenInRunner(content, fileName) },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = stringResource(R.string.md_run_in_sandbox), modifier = Modifier.size(18.dp))
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { onCopy(content) },
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Kopieren")
                }
                OutlinedButton(
                    onClick = onShare,
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Teilen")
                }
                OutlinedButton(
                    onClick = onDelete,
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
