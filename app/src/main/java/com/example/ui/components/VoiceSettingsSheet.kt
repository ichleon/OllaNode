package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.ServerSettings
import com.example.engine.VoiceUiState
import com.example.ui.theme.MonoStyles

private val VOICE_LANGUAGES = listOf(
    "de-DE" to "Deutsch",
    "en-US" to "English (US)",
    "en-GB" to "English (UK)",
    "fr-FR" to "Français",
    "es-ES" to "Español",
    "system" to "System"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceSettingsSheet(
    settings: ServerSettings,
    voiceState: VoiceUiState,
    onDismiss: () -> Unit,
    onApply: (ServerSettings) -> Unit,
    onPreviewEngineOrLang: (enginePackage: String, languageTag: String) -> Unit,
    onTestVoice: (ServerSettings) -> Unit,
    onInstallTtsData: () -> Unit
) {
    var languageTag by remember(settings.voiceLanguageTag) { mutableStateOf(settings.voiceLanguageTag) }
    var enginePackage by remember(settings.voiceEnginePackage) { mutableStateOf(settings.voiceEnginePackage) }
    var ttsVoiceName by remember(settings.voiceTtsName) { mutableStateOf(settings.voiceTtsName) }
    var speechRate by remember(settings.voiceSpeechRate) { mutableFloatStateOf(settings.voiceSpeechRate) }
    var speechPitch by remember(settings.voiceSpeechPitch) { mutableFloatStateOf(settings.voiceSpeechPitch) }
    var preferOfflineStt by remember(settings.voicePreferOfflineStt) { mutableStateOf(settings.voicePreferOfflineStt) }
    var autoListen by remember(settings.voiceAutoListen) { mutableStateOf(settings.voiceAutoListen) }
    var speakTerminalReplies by remember(settings.voiceSpeakTerminalReplies) { mutableStateOf(settings.voiceSpeakTerminalReplies) }

    var engineExpanded by remember { mutableStateOf(false) }
    var voiceExpanded by remember { mutableStateOf(false) }

    fun buildDraft(): ServerSettings = settings.copy(
        voiceLanguageTag = languageTag,
        voiceEnginePackage = enginePackage,
        voiceTtsName = ttsVoiceName,
        voiceSpeechRate = speechRate.coerceIn(0.6f, 1.6f),
        voiceSpeechPitch = speechPitch.coerceIn(0.7f, 1.4f),
        voicePreferOfflineStt = preferOfflineStt,
        voiceAutoListen = autoListen,
        voiceSpeakTerminalReplies = speakTerminalReplies
    )

    val selectedEngineLabel = voiceState.availableEngines
        .firstOrNull { it.packageName == enginePackage }
        ?.label
        ?: if (enginePackage.isBlank()) "Systemstandard" else enginePackage

    val selectedVoiceLabel = voiceState.availableVoices
        .firstOrNull { it.name == ttsVoiceName }
        ?.displayLabel
        ?: if (ttsVoiceName.isBlank()) "Automatisch (beste lokale Stimme)" else ttsVoiceName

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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.RecordVoiceOver,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = stringResource(R.string.voice_settings_title),
                    style = MaterialTheme.typography.titleLarge
                )
            }

            // Language Chips
            Text(
                text = "Sprache (STT & TTS)",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VOICE_LANGUAGES.forEach { (tag, label) ->
                    val selected = languageTag == tag
                    FilterChip(
                        selected = selected,
                        onClick = {
                            languageTag = tag
                            ttsVoiceName = ""
                            onPreviewEngineOrLang(enginePackage, tag)
                        },
                        label = { Text(label, maxLines = 1) },
                        modifier = Modifier.testTag("voice_lang_${tag.replace('-', '_')}")
                    )
                }
            }

            // TTS Engine Picker
            ExposedDropdownMenuBox(
                expanded = engineExpanded,
                onExpandedChange = { engineExpanded = !engineExpanded }
            ) {
                OutlinedTextField(
                    value = selectedEngineLabel,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text("TTS-Engine") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = engineExpanded) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .testTag("voice_engine_dropdown")
                )
                ExposedDropdownMenu(
                    expanded = engineExpanded,
                    onDismissRequest = { engineExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Systemstandard") },
                        onClick = {
                            enginePackage = ""
                            ttsVoiceName = ""
                            engineExpanded = false
                            onPreviewEngineOrLang("", languageTag)
                        }
                    )
                    voiceState.availableEngines.forEach { engine ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = engine.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            onClick = {
                                enginePackage = engine.packageName
                                ttsVoiceName = ""
                                engineExpanded = false
                                onPreviewEngineOrLang(engine.packageName, languageTag)
                            }
                        )
                    }
                }
            }

            // TTS Voice Picker
            ExposedDropdownMenuBox(
                expanded = voiceExpanded,
                onExpandedChange = { voiceExpanded = !voiceExpanded }
            ) {
                OutlinedTextField(
                    value = selectedVoiceLabel,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text("Stimme") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = voiceExpanded) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                        .testTag("voice_profile_dropdown")
                )
                ExposedDropdownMenu(
                    expanded = voiceExpanded,
                    onDismissRequest = { voiceExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Automatisch (beste lokale Stimme)") },
                        onClick = {
                            ttsVoiceName = ""
                            voiceExpanded = false
                        }
                    )
                    voiceState.availableVoices.forEach { voice ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = voice.displayLabel,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            onClick = {
                                ttsVoiceName = voice.name
                                voiceExpanded = false
                            }
                        )
                    }
                }
            }

            // Rate & Pitch Sliders
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Sprechtempo",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "${"%.2f".format(speechRate)}×",
                        style = MonoStyles.LogLine.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                Slider(
                    value = speechRate.coerceIn(0.6f, 1.6f),
                    onValueChange = { speechRate = it },
                    valueRange = 0.6f..1.6f,
                    modifier = Modifier.testTag("voice_rate_slider")
                )
            }

            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Tonhöhe",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "${"%.2f".format(speechPitch)}×",
                        style = MonoStyles.LogLine.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                Slider(
                    value = speechPitch.coerceIn(0.7f, 1.4f),
                    onValueChange = { speechPitch = it },
                    valueRange = 0.7f..1.4f,
                    modifier = Modifier.testTag("voice_pitch_slider")
                )
            }

            // Toggles card
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                    VoiceToggleRow(
                        title = "Offline-Erkennung bevorzugen",
                        subtitle = "Nutzt lokale Sprachpakete auf dem Gerät, falls installiert.",
                        checked = preferOfflineStt,
                        onCheckedChange = { preferOfflineStt = it },
                        testTag = "switch_voice_offline_stt"
                    )
                    VoiceToggleRow(
                        title = "Auto-Listen im Sprachmodus",
                        subtitle = "Hört nach jeder gesprochenen Antwort automatisch wieder zu.",
                        checked = autoListen,
                        onCheckedChange = { autoListen = it },
                        testTag = "switch_voice_auto_listen"
                    )
                    VoiceToggleRow(
                        title = "Terminal-Antworten vorlesen",
                        subtitle = "Liest neue Assistenten-Antworten auch im Text-Terminal vor.",
                        checked = speakTerminalReplies,
                        onCheckedChange = { speakTerminalReplies = it },
                        testTag = "switch_voice_speak_terminal"
                    )
                }
            }

            // Test & Install Data Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { onTestVoice(buildDraft()) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("voice_test_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.voice_test_button), maxLines = 1)
                }
                OutlinedButton(
                    onClick = onInstallTtsData,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("voice_install_data_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Sprachpakete", maxLines = 1)
                }
            }

            Button(
                onClick = {
                    onApply(buildDraft())
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("voice_settings_save_button"),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(stringResource(R.string.action_save))
            }
        }
    }
}

@Composable
private fun VoiceToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
