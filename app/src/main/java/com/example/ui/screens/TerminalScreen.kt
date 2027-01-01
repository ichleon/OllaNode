package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import com.example.R
import com.example.data.local.LocalModelEntity
import com.example.data.local.PromptSnippetEntity
import com.example.data.local.TerminalEntryEntity
import com.example.data.model.BUILT_IN_SLASH_COMMANDS
import com.example.data.model.ServerSettings
import com.example.engine.VoiceCaptureMode
import com.example.engine.VoicePhase
import com.example.engine.VoiceUiState
import com.example.ui.components.EmptyTerminalState
import com.example.ui.components.MarkdownContent
import com.example.ui.formatClock
import com.example.ui.theme.MonoStyles
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalScreen(
    entries: List<TerminalEntryEntity>,
    streamingText: String,
    streamingGeminiText: String = "",
    isGenerating: Boolean,
    isLocalGenerating: Boolean = isGenerating,
    isGeminiGenerating: Boolean = false,
    activeGeminiModelName: String = "",
    retryStatus: String? = null,
    repetitionFailurePrompt: String? = null,
    pendingDraft: String? = null,
    onConsumePendingDraft: () -> Unit = {},
    loadedModel: LocalModelEntity?,
    settings: ServerSettings,
    snippets: List<PromptSnippetEntity>,
    voiceState: VoiceUiState = VoiceUiState(),
    dictationEvents: Flow<String> = emptyFlow(),
    onSendInput: (String) -> Unit,
    onStopGeneration: () -> Unit,
    onEditRetryPrompt: () -> Unit = {},
    onSaveParams: (Float, Float, Int, Int, Int, Int, String) -> Unit,
    onAutoSpeakChanged: (Boolean) -> Unit = {},
    onToolsEnabledChanged: (Boolean) -> Unit = {},
    onGeminiEnabledChanged: (Boolean) -> Unit = {},
    onSaveCodeAsArtifact: (language: String, code: String) -> Unit = { _, _ -> },
    onRunCodeInSandbox: (language: String, code: String) -> Unit = { _, _ -> },
    onOpenArtifacts: () -> Unit = {},
    onOpenVoiceMode: () -> Unit = {},
    onOpenVoiceSettings: () -> Unit = {},
    onToggleDictation: () -> Unit = {},
    onToggleSpeakEntry: (TerminalEntryEntity) -> Unit = {},
    onAddSnippet: (title: String, alias: String, content: String) -> Unit,
    onDeleteSnippet: (Long) -> Unit,
    onExportMarkdown: () -> Unit,
    onClearTerminal: () -> Unit,
    onOpenModels: () -> Unit,
    onToast: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var inputText by remember { mutableStateOf("") }
    var showParamsSheet by remember { mutableStateOf(false) }
    var showSnippetsSheet by remember { mutableStateOf(false) }
    val composerFocusRequester = remember { FocusRequester() }
    val isDictating = voiceState.phase == VoicePhase.LISTENING &&
        voiceState.captureMode == VoiceCaptureMode.DICTATION
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    LaunchedEffect(pendingDraft) {
        if (!pendingDraft.isNullOrBlank()) {
            inputText = pendingDraft
            onConsumePendingDraft()
            runCatching { composerFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(dictationEvents) {
        dictationEvents.collect { text ->
            if (text.isNotBlank()) {
                inputText = text
            }
        }
    }
    var autoScrollEnabled by remember { mutableStateOf(true) }
    val isUserDragging by listState.interactionSource.collectIsDraggedAsState()
    val isAtBottom by remember {
        derivedStateOf { !listState.canScrollForward }
    }
    val showJumpToBottom by remember {
        derivedStateOf { !autoScrollEnabled && !isAtBottom }
    }
    val streamingItemsCount = (if (isLocalGenerating) 1 else 0) + (if (isGeminiGenerating) 1 else 0)
    val bottomAnchorIndex = entries.size + streamingItemsCount

    val scrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    autoScrollEnabled = false
                }
                return Offset.Zero
            }
        }
    }

    val showSlashSuggestions by remember(inputText) {
        derivedStateOf { inputText.startsWith("/") && !inputText.contains(" ") }
    }
    val filteredCommands by remember(inputText) {
        derivedStateOf {
            val q = inputText.lowercase()
            BUILT_IN_SLASH_COMMANDS.filter { it.command.startsWith(q) }
        }
    }

    LaunchedEffect(isUserDragging, listState.isScrollInProgress, isAtBottom) {
        if (!isUserDragging && !listState.isScrollInProgress && isAtBottom) {
            autoScrollEnabled = true
        }
    }

    val lastEntry = entries.lastOrNull()
    LaunchedEffect(lastEntry?.id, isGenerating) {
        if (lastEntry != null && (lastEntry.role == "user" || lastEntry.role == "command")) {
            autoScrollEnabled = true
        }
        val hasItems = entries.isNotEmpty() || isGenerating
        if (autoScrollEnabled && hasItems && !isUserDragging && !listState.isScrollInProgress) {
            listState.scrollToItem(bottomAnchorIndex)
        }
    }

    LaunchedEffect(listState, isGenerating, autoScrollEnabled, isUserDragging) {
        if (!isGenerating || !autoScrollEnabled || isUserDragging) return@LaunchedEffect
        snapshotFlow {
            Triple(
                listState.layoutInfo.totalItemsCount,
                listState.canScrollForward,
                listState.isScrollInProgress
            )
        }.collect { (total, canScrollForward, isScrolling) ->
            if (total > 0 && canScrollForward && !isScrolling && !isUserDragging) {
                listState.scrollToItem(total - 1)
            }
        }
    }

    fun copyText(text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("OllaNode Antwort", text))
        onToast("Antwort kopiert")
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        // Top Console Toolbar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    onClick = onOpenModels,
                    shape = RoundedCornerShape(8.dp),
                    color = if (loadedModel != null) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("terminal_model_chip")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Memory,
                            contentDescription = null,
                            tint = if (loadedModel != null) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = loadedModel?.name ?: "Kein Modell geladen",
                            style = MonoStyles.LogLine.copy(fontWeight = FontWeight.Bold),
                            color = if (loadedModel != null) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.tertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onOpenVoiceMode,
                    modifier = Modifier.testTag("terminal_voice_mode_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = stringResource(R.string.terminal_voice_mode),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                IconButton(
                    onClick = { showParamsSheet = true },
                    modifier = Modifier.testTag("terminal_params_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = stringResource(R.string.terminal_params),
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = { showSnippetsSheet = true },
                    modifier = Modifier.testTag("terminal_snippets_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Bookmarks,
                        contentDescription = stringResource(R.string.terminal_snippets),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onExportMarkdown,
                    modifier = Modifier.testTag("terminal_export_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = stringResource(R.string.terminal_export),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onClearTerminal,
                    modifier = Modifier.testTag("terminal_clear_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteSweep,
                        contentDescription = stringResource(R.string.terminal_clear),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Compact Routing Strip: Gemini API + Auto-Tools toggles
        Surface(
            color = MaterialTheme.colorScheme.background,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = settings.geminiEnabled,
                    onClick = { onGeminiEnabledChanged(!settings.geminiEnabled) },
                    leadingIcon = {
                        Icon(
                            imageVector = if (settings.geminiEnabled) Icons.Default.Cloud else Icons.Default.CloudOff,
                            contentDescription = stringResource(R.string.terminal_gemini_toggle_desc),
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = {
                        Text(
                            text = stringResource(
                                if (settings.geminiEnabled) R.string.terminal_gemini_on
                                else R.string.terminal_gemini_off
                            ),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1
                        )
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("terminal_gemini_toggle_button")
                )
                FilterChip(
                    selected = settings.toolsEnabledInTerminal,
                    onClick = { onToolsEnabledChanged(!settings.toolsEnabledInTerminal) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Build,
                            contentDescription = stringResource(R.string.tools_terminal_toggle_long),
                            modifier = Modifier.size(15.dp)
                        )
                    },
                    label = {
                        Text(
                            text = stringResource(R.string.tools_terminal_toggle),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("terminal_tools_toggle_button")
                )
                Spacer(Modifier.weight(1f))
                val modeLabel = when {
                    settings.geminiEnabled && loadedModel != null -> stringResource(R.string.terminal_gemini_mode_dual)
                    settings.geminiEnabled -> stringResource(R.string.terminal_gemini_mode_cloud_only)
                    else -> stringResource(R.string.terminal_gemini_mode_local_only)
                }
                Text(
                    text = modeLabel,
                    style = MonoStyles.LogLine,
                    color = if (settings.geminiEnabled) MaterialTheme.colorScheme.secondary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Scrollable Console Output
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (entries.isEmpty() && !isGenerating) {
                EmptyTerminalState(
                    icon = Icons.Default.Terminal,
                    title = stringResource(R.string.terminal_empty_title),
                    subtitle = stringResource(R.string.terminal_empty_subtitle),
                    modifier = Modifier.align(Alignment.Center),
                    action = {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onSendInput("/help") }) {
                                Text("/help", style = MonoStyles.LogLine)
                            }
                            OutlinedButton(onClick = { onSendInput("/status") }) {
                                Text("/status", style = MonoStyles.LogLine)
                            }
                            OutlinedButton(onClick = { showSnippetsSheet = true }) {
                                Text(stringResource(R.string.terminal_snippets))
                            }
                        }
                    }
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(scrollConnection),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(entries, key = { it.id }) { entry ->
                        val isSpeakingThis = voiceState.speakingEntryId == entry.id &&
                            voiceState.phase == VoicePhase.SPEAKING
                        TerminalEntryRow(
                            entry = entry,
                            isSpeaking = isSpeakingThis,
                            onCopy = { copyText(entry.content) },
                            onCopyCode = { copyText(it) },
                            onSaveCodeAsArtifact = onSaveCodeAsArtifact,
                            onRunCodeInSandbox = onRunCodeInSandbox,
                            onOpenArtifacts = onOpenArtifacts,
                            onToggleSpeak = { onToggleSpeakEntry(entry) }
                        )
                    }
                    if (isGeminiGenerating) {
                        item(key = "streaming_gemini_bubble") {
                            StreamingGeminiRow(
                                text = streamingGeminiText,
                                modelName = activeGeminiModelName.ifBlank { "gemini-4-hydrogen" }
                            )
                        }
                    }
                    if (isLocalGenerating) {
                        item(key = "streaming_bubble") {
                            StreamingAssistantRow(
                                text = streamingText,
                                modelName = loadedModel?.name.orEmpty(),
                                retryStatus = retryStatus
                            )
                        }
                    }
                    if (!isGenerating && repetitionFailurePrompt != null) {
                        item(key = "repetition_failure_card") {
                            RepetitionFailureCard(
                                onEditAndResend = {
                                    inputText = repetitionFailurePrompt
                                    onEditRetryPrompt()
                                    runCatching { composerFocusRequester.requestFocus() }
                                }
                            )
                        }
                    }
                    // Anchor at the end so scrollToItem always lands at the bottom of tall streaming bubbles
                    item(key = "bottom_anchor") {
                        Spacer(modifier = Modifier.height(1.dp))
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = showJumpToBottom,
                    enter = fadeIn() + scaleIn(),
                    exit = fadeOut() + scaleOut(),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = 12.dp)
                ) {
                    FilledIconButton(
                        onClick = {
                            autoScrollEnabled = true
                            coroutineScope.launch {
                                val target = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                                listState.animateScrollToItem(target)
                            }
                        },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.secondary
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("terminal_scroll_to_bottom_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.terminal_scroll_to_bottom),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }

        // Slash Command Autocomplete Chips
        AnimatedVisibility(visible = showSlashSuggestions && filteredCommands.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                filteredCommands.forEach { cmd ->
                    FilterChip(
                        selected = false,
                        onClick = {
                            inputText = if (cmd.syntax.contains(" ")) "${cmd.command} " else cmd.command
                        },
                        label = {
                            Text(
                                text = cmd.command,
                                style = MonoStyles.LogLine,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    )
                }
            }
        }

        // Input Composer
        Surface(
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = {
                        Text(
                            stringResource(R.string.terminal_placeholder),
                            style = MonoStyles.TerminalBody,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    prefix = {
                        Text(
                            "> ",
                            style = MonoStyles.TerminalBody.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                    },
                    textStyle = MonoStyles.TerminalBody,
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (inputText.isNotBlank() && !isGenerating) {
                                autoScrollEnabled = true
                                onSendInput(inputText)
                                inputText = ""
                            }
                        }
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(composerFocusRequester)
                        .testTag("terminal_prompt_input")
                )

                FilledTonalIconButton(
                    onClick = onToggleDictation,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = if (isDictating) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (isDictating) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.secondary
                    ),
                    modifier = Modifier
                        .size(50.dp)
                        .testTag("terminal_mic_button")
                ) {
                    Icon(
                        imageVector = if (isDictating) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = stringResource(
                            if (isDictating) R.string.terminal_dictate_stop else R.string.terminal_dictate
                        ),
                        modifier = Modifier.size(22.dp)
                    )
                }

                if (isGenerating) {
                    FilledIconButton(
                        onClick = onStopGeneration,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier
                            .size(50.dp)
                            .testTag("terminal_stop_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = stringResource(R.string.terminal_stop),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                } else {
                    FilledIconButton(
                        onClick = {
                            if (inputText.isNotBlank()) {
                                autoScrollEnabled = true
                                onSendInput(inputText)
                                inputText = ""
                            }
                        },
                        enabled = inputText.isNotBlank(),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .size(50.dp)
                            .testTag("terminal_send_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = stringResource(R.string.terminal_send),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }

    if (showParamsSheet) {
        ParamsBottomSheet(
            settings = settings,
            onDismiss = { showParamsSheet = false },
            onAutoSpeakChanged = onAutoSpeakChanged,
            onToolsEnabledChanged = onToolsEnabledChanged,
            onGeminiEnabledChanged = onGeminiEnabledChanged,
            onOpenVoiceSettings = {
                showParamsSheet = false
                onOpenVoiceSettings()
            },
            onSave = { temp, topP, topK, maxTok, ctx, threads, sys ->
                onSaveParams(temp, topP, topK, maxTok, ctx, threads, sys)
                showParamsSheet = false
            }
        )
    }

    if (showSnippetsSheet) {
        SnippetsBottomSheet(
            snippets = snippets,
            onDismiss = { showSnippetsSheet = false },
            onInsert = { text ->
                inputText = text
                showSnippetsSheet = false
            },
            onAdd = onAddSnippet,
            onDelete = onDeleteSnippet
        )
    }
}

@Composable
private fun TerminalEntryRow(
    entry: TerminalEntryEntity,
    isSpeaking: Boolean,
    onCopy: () -> Unit,
    onCopyCode: (String) -> Unit,
    onSaveCodeAsArtifact: (String, String) -> Unit,
    onRunCodeInSandbox: (String, String) -> Unit,
    onOpenArtifacts: () -> Unit,
    onToggleSpeak: () -> Unit
) {
    when (entry.role) {
        "user" -> {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                    Text(
                        text = "> ",
                        style = MonoStyles.TerminalBody.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = entry.content,
                        style = MonoStyles.TerminalBody,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        "command" -> {
            Text(
                text = "$ ${entry.content}",
                style = MonoStyles.LogLine.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        "tool" -> {
            val hasArtifact = entry.content.contains("Artefakt:")
            Surface(
                onClick = { if (hasArtifact) onOpenArtifacts() },
                shape = RoundedCornerShape(8.dp),
                color = if (entry.isError) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                border = BorderStroke(
                    1.dp,
                    if (entry.isError) MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                    else MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (hasArtifact) Icons.Default.FolderOpen else Icons.Default.Build,
                        contentDescription = null,
                        tint = if (entry.isError) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = entry.content,
                        style = MonoStyles.LogLine,
                        color = if (entry.isError) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    if (entry.durationMs > 0L) {
                        Text(
                            text = "${entry.durationMs} ms",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }
        }

        "system" -> {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (entry.isError) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                else MaterialTheme.colorScheme.background,
                border = BorderStroke(
                    1.dp,
                    if (entry.isError) MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                    else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = entry.content,
                    style = MonoStyles.LogLine,
                    color = if (entry.isError) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        else -> {
            var showRaw by remember(entry.id) { mutableStateOf(false) }
            val isGeminiEntry = entry.modelName.startsWith("Gemini")
            val accentColor = if (isGeminiEntry) MaterialTheme.colorScheme.secondary
            else MaterialTheme.colorScheme.primary
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    if (entry.isError) MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                    else accentColor.copy(alpha = if (isGeminiEntry) 0.55f else 0.35f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 6.dp)) {
                    if (isGeminiEntry) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(bottom = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Cloud,
                                contentDescription = stringResource(R.string.terminal_gemini_cloud_badge),
                                tint = if (entry.isError) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = stringResource(R.string.terminal_gemini_cloud_badge),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (entry.isError) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                    if (showRaw || entry.isError) {
                        Text(
                            text = entry.content,
                            style = MonoStyles.TerminalBody,
                            color = if (entry.isError) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                    } else {
                        MarkdownContent(
                            markdown = entry.content,
                            textColor = MaterialTheme.colorScheme.onSurface,
                            onCopyCode = onCopyCode,
                            onSaveCodeAsArtifact = onSaveCodeAsArtifact,
                            onRunCodeInSandbox = onRunCodeInSandbox,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val meta = buildString {
                            append(formatClock(entry.timestamp))
                            if (entry.modelName.isNotBlank()) append(" · ${entry.modelName}")
                            if (entry.tokensGenerated > 0) append(" · ${entry.tokensGenerated} tok")
                            if (entry.tokensPerSec > 0.0) append(" · ${"%.1f".format(entry.tokensPerSec)} tok/s")
                            if (entry.tokensGenerated == 0 && entry.durationMs > 0L) append(" · ${entry.durationMs} ms")
                        }
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (entry.isError) MaterialTheme.colorScheme.error
                            else accentColor.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (!entry.isError) {
                            IconButton(
                                onClick = { showRaw = !showRaw },
                                modifier = Modifier.testTag("terminal_toggle_raw_${entry.id}")
                            ) {
                                Icon(
                                    imageVector = if (showRaw) Icons.Default.Visibility else Icons.Default.Code,
                                    contentDescription = stringResource(
                                        if (showRaw) R.string.md_toggle_rendered else R.string.md_toggle_raw
                                    ),
                                    tint = if (showRaw) MaterialTheme.colorScheme.secondary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = onToggleSpeak,
                            modifier = Modifier.testTag("terminal_speak_entry_${entry.id}")
                        ) {
                            Icon(
                                imageVector = if (isSpeaking) Icons.Default.Stop
                                else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = stringResource(
                                    if (isSpeaking) R.string.terminal_read_stop else R.string.terminal_read_aloud
                                ),
                                tint = if (isSpeaking) MaterialTheme.colorScheme.secondary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(onClick = onCopy) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = stringResource(R.string.cd_copy),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamingAssistantRow(
    text: String,
    modelName: String,
    retryStatus: String? = null
) {
    val infinite = rememberInfiniteTransition(label = "cursor_blink")
    val showCursor by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(450), RepeatMode.Reverse),
        label = "cursor"
    )
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (retryStatus != null) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.7f)
            else MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            if (text.isNotEmpty() || retryStatus == null) {
                MarkdownContent(
                    markdown = text,
                    isStreaming = true,
                    showCursor = showCursor > 0.5f,
                    textColor = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(6.dp))
            }
            Text(
                text = if (retryStatus != null) {
                    "$retryStatus · $modelName"
                } else {
                    "Generiere lokal… · $modelName"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (retryStatus != null) MaterialTheme.colorScheme.tertiary
                else MaterialTheme.colorScheme.secondary
            )
        }
    }
}

@Composable
private fun StreamingGeminiRow(
    text: String,
    modelName: String
) {
    val infinite = rememberInfiniteTransition(label = "gemini_cursor_blink")
    val showCursor by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(450), RepeatMode.Reverse),
        label = "gemini_cursor"
    )
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.75f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(bottom = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Cloud,
                    contentDescription = stringResource(R.string.terminal_gemini_cloud_badge),
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = stringResource(R.string.terminal_gemini_cloud_badge),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            if (text.isNotEmpty()) {
                MarkdownContent(
                    markdown = text,
                    isStreaming = true,
                    showCursor = showCursor > 0.5f,
                    textColor = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(6.dp))
            }
            Text(
                text = "${stringResource(R.string.terminal_gemini_streaming)} · $modelName",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary
            )
        }
    }
}

@Composable
private fun RepetitionFailureCard(
    onEditAndResend: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.65f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.terminal_loop_failed_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.error
                )
            }
            Text(
                text = stringResource(R.string.terminal_loop_failed_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Button(
                onClick = onEditAndResend,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("terminal_edit_retry_prompt_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.terminal_loop_edit_resend))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ParamsBottomSheet(
    settings: ServerSettings,
    onDismiss: () -> Unit,
    onAutoSpeakChanged: (Boolean) -> Unit,
    onToolsEnabledChanged: (Boolean) -> Unit,
    onGeminiEnabledChanged: (Boolean) -> Unit,
    onOpenVoiceSettings: () -> Unit,
    onSave: (Float, Float, Int, Int, Int, Int, String) -> Unit
) {
    var temperature by remember { mutableFloatStateOf(settings.temperature) }
    var topP by remember { mutableFloatStateOf(settings.topP) }
    var topK by remember { mutableIntStateOf(settings.topK) }
    var maxTokens by remember { mutableIntStateOf(settings.maxTokens) }
    var contextSize by remember { mutableIntStateOf(settings.contextSize) }
    var threads by remember { mutableIntStateOf(settings.threads) }
    var systemPrompt by remember { mutableStateOf(settings.systemPrompt) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Inferenz-Parameter", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = systemPrompt,
                onValueChange = { systemPrompt = it },
                label = { Text("System-Prompt") },
                maxLines = 3,
                textStyle = MonoStyles.LogLine,
                modifier = Modifier.fillMaxWidth()
            )
            LabeledSlider("Temperature", "${"%.2f".format(temperature)}", temperature, 0f..2f) { temperature = it }
            LabeledSlider("Top-P", "${"%.2f".format(topP)}", topP, 0.1f..1f) { topP = it }
            LabeledSlider("Max Tokens", "$maxTokens", maxTokens.toFloat(), 64f..2048f) { maxTokens = (it / 32f).roundToInt() * 32 }
            LabeledSlider("Context Size", "$contextSize", contextSize.toFloat(), 512f..4096f) { contextSize = (it / 512f).roundToInt() * 512 }
            LabeledSlider("CPU Threads", "$threads", threads.toFloat(), 1f..8f) { threads = it.roundToInt() }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(
                    1.dp,
                    if (settings.geminiEnabled) MaterialTheme.colorScheme.secondary.copy(alpha = 0.65f)
                    else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (settings.geminiEnabled) Icons.Default.Cloud else Icons.Default.CloudOff,
                        contentDescription = stringResource(R.string.terminal_gemini_toggle_desc),
                        tint = if (settings.geminiEnabled) MaterialTheme.colorScheme.secondary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.terminal_gemini_params_title),
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = stringResource(R.string.terminal_gemini_params_desc),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.geminiEnabled,
                        onCheckedChange = onGeminiEnabledChanged,
                        modifier = Modifier.testTag("params_gemini_enabled_switch")
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Build,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.tools_terminal_toggle_long),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = settings.toolsEnabledInTerminal,
                        onCheckedChange = onToolsEnabledChanged,
                        modifier = Modifier.testTag("params_tools_enabled_switch")
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.RecordVoiceOver,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.terminal_auto_speak),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = settings.voiceSpeakTerminalReplies,
                        onCheckedChange = onAutoSpeakChanged,
                        modifier = Modifier.testTag("params_auto_speak_switch")
                    )
                }
            }
            OutlinedButton(
                onClick = onOpenVoiceSettings,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("params_open_voice_settings_button"),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.GraphicEq,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.voice_settings_open))
            }
            Button(
                onClick = { onSave(temperature, topP, topK, maxTokens, contextSize, threads, systemPrompt) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(stringResource(R.string.action_save))
            }
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(valueLabel, style = MonoStyles.LogLine.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.secondary)
        }
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SnippetsBottomSheet(
    snippets: List<PromptSnippetEntity>,
    onDismiss: () -> Unit,
    onInsert: (String) -> Unit,
    onAdd: (title: String, alias: String, content: String) -> Unit,
    onDelete: (Long) -> Unit
) {
    var adding by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Gespeicherte Snippets", style = MaterialTheme.typography.titleLarge)
                OutlinedButton(onClick = { adding = !adding }) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (adding) "Schließen" else "Neu")
                }
            }

            AnimatedVisibility(visible = adding) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Titel") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = content,
                        onValueChange = { content = it },
                        label = { Text("Prompt-Text") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            onAdd(title, "", content)
                            title = ""
                            content = ""
                            adding = false
                        },
                        enabled = title.isNotBlank() && content.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            }

            snippets.forEach { snip ->
                Surface(
                    onClick = { onInsert(snip.content) },
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(snip.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
                            Text(
                                snip.content,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onDelete(snip.id) }) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.action_delete),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
