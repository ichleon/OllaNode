package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.LocalModelEntity
import com.example.data.model.ServerSettings
import com.example.engine.VoicePhase
import com.example.engine.VoiceUiState
import com.example.ui.theme.MonoStyles
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun VoiceOverlay(
    voiceState: VoiceUiState,
    settings: ServerSettings,
    loadedModel: LocalModelEntity?,
    streamingText: String,
    lastAssistantReply: String,
    onOrbClick: () -> Unit,
    onStopAll: () -> Unit,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenModels: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onInstallTtsData: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onClose() }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error
    val backgroundColor = MaterialTheme.colorScheme.background

    val orbColor = when (voiceState.phase) {
        VoicePhase.LISTENING -> primaryColor
        VoicePhase.THINKING -> secondaryColor
        VoicePhase.SPEAKING -> secondaryColor
        VoicePhase.ERROR -> errorColor
        VoicePhase.IDLE -> if (loadedModel != null) primaryColor.copy(alpha = 0.7f) else tertiaryColor
    }

    val phaseTitle = when (voiceState.phase) {
        VoicePhase.IDLE -> stringResource(R.string.voice_phase_idle)
        VoicePhase.LISTENING -> voiceState.statusText.ifBlank { stringResource(R.string.voice_phase_listening) }
        VoicePhase.THINKING -> voiceState.statusText.ifBlank { stringResource(R.string.voice_phase_thinking) }
        VoicePhase.SPEAKING -> stringResource(R.string.voice_phase_speaking)
        VoicePhase.ERROR -> voiceState.errorText ?: stringResource(R.string.voice_phase_error)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        backgroundColor,
                        orbColor.copy(alpha = 0.08f),
                        backgroundColor
                    )
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    onClick = onOpenModels,
                    shape = RoundedCornerShape(20.dp),
                    color = if (loadedModel != null) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.tertiaryContainer,
                    border = BorderStroke(
                        1.dp,
                        if (loadedModel != null) primaryColor.copy(alpha = 0.4f)
                        else tertiaryColor.copy(alpha = 0.4f)
                    ),
                    modifier = Modifier.testTag("voice_model_chip")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Memory,
                            contentDescription = null,
                            tint = if (loadedModel != null) primaryColor else tertiaryColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = loadedModel?.name ?: "Kein Modell geladen",
                            style = MonoStyles.LogLine.copy(fontWeight = FontWeight.Bold),
                            color = if (loadedModel != null) primaryColor else tertiaryColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("voice_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Mode metadata line
            val modeMeta = buildString {
                append(if (settings.voiceLanguageTag == "system") "System" else settings.voiceLanguageTag)
                append(" · ")
                append(if (settings.voicePreferOfflineStt) "Offline bevorzugt" else "Standard-STT")
                if (settings.voiceAutoListen) append(" · Auto-Listen")
            }
            Text(
                text = modeMeta,
                style = MonoStyles.LogLine,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Recovery banner when model missing / permission denied / offline pack missing
            AnimatedVisibility(
                visible = loadedModel == null || voiceState.needsMicPermission || voiceState.needsOfflinePackHint
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, tertiaryColor.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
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
                                tint = tertiaryColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = when {
                                    voiceState.needsMicPermission ->
                                        "Mikrofon-Zugriff wird benötigt, um lokal zu diktieren."
                                    loadedModel == null ->
                                        "Lade zuerst ein GGUF-Modell, damit Antworten lokal generiert werden können."
                                    else ->
                                        "Offline-Sprachpaket fehlt eventuell. Installiere es in den Android-Spracheinstellungen."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (voiceState.needsMicPermission) {
                                Button(
                                    onClick = onRequestMicPermission,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("voice_grant_mic_button"),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(stringResource(R.string.voice_grant_mic))
                                }
                            } else if (loadedModel == null) {
                                Button(
                                    onClick = onOpenModels,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("voice_open_models_button"),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(stringResource(R.string.voice_open_models))
                                }
                            }
                            if (voiceState.needsOfflinePackHint) {
                                OutlinedButton(
                                    onClick = onInstallTtsData,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("voice_overlay_install_data_button"),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Pakete")
                                }
                            }
                        }
                    }
                }
            }

            // Center glowing reactive Orb
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    val orbCd = stringResource(R.string.voice_orb_cd)
                    ReactiveVoiceOrb(
                        phase = voiceState.phase,
                        rmsLevel = voiceState.rmsLevel,
                        accentColor = orbColor,
                        onClick = onOrbClick,
                        modifier = Modifier
                            .size(216.dp)
                            .semantics { contentDescription = orbCd }
                            .testTag("voice_orb_button")
                    )

                    Text(
                        text = phaseTitle,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (voiceState.phase == VoicePhase.ERROR) errorColor
                        else MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }

            // Live Transcript & Reply Panel
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val userText = when {
                        voiceState.partialTranscript.isNotBlank() -> voiceState.partialTranscript
                        voiceState.lastUserUtterance.isNotBlank() -> voiceState.lastUserUtterance
                        else -> ""
                    }
                    if (userText.isNotBlank()) {
                        Text(
                            text = "> $userText",
                            style = MonoStyles.TerminalBody,
                            color = secondaryColor
                        )
                    }
                    val assistantText = when {
                        voiceState.phase == VoicePhase.THINKING && streamingText.isNotBlank() -> streamingText
                        lastAssistantReply.isNotBlank() -> lastAssistantReply
                        else -> ""
                    }
                    if (assistantText.isNotBlank()) {
                        Text(
                            text = assistantText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    } else if (userText.isBlank()) {
                        Text(
                            text = "Deine gesprochenen Fragen und Antworten landen direkt im gemeinsamen Terminal-Verlauf.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 44.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            // Bottom Thumb Controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalIconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .size(56.dp)
                        .testTag("voice_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = stringResource(R.string.voice_settings_open),
                        modifier = Modifier.size(24.dp)
                    )
                }

                val isBusy = voiceState.phase == VoicePhase.LISTENING ||
                    voiceState.phase == VoicePhase.THINKING ||
                    voiceState.phase == VoicePhase.SPEAKING
                FilledIconButton(
                    onClick = onOrbClick,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (isBusy) orbColor else primaryColor,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .size(72.dp)
                        .testTag("voice_primary_action_button")
                ) {
                    Icon(
                        imageVector = when (voiceState.phase) {
                            VoicePhase.LISTENING -> Icons.Default.Mic
                            VoicePhase.SPEAKING -> Icons.AutoMirrored.Filled.VolumeUp
                            VoicePhase.THINKING -> Icons.Default.Stop
                            VoicePhase.ERROR -> Icons.Default.MicOff
                            VoicePhase.IDLE -> Icons.Default.Mic
                        },
                        contentDescription = stringResource(R.string.voice_orb_cd),
                        modifier = Modifier.size(30.dp)
                    )
                }

                FilledTonalIconButton(
                    onClick = onStopAll,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        contentColor = errorColor
                    ),
                    modifier = Modifier
                        .size(56.dp)
                        .testTag("voice_stop_all_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Stop,
                        contentDescription = stringResource(R.string.terminal_stop),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ReactiveVoiceOrb(
    phase: VoicePhase,
    rmsLevel: Float,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val smoothRms by animateFloatAsState(
        targetValue = rmsLevel.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = 280f, dampingRatio = 0.65f),
        label = "orb_rms"
    )
    val infinite = rememberInfiniteTransition(label = "orb_pulse")
    val breath by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_breath"
    )
    val wavePhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_wave"
    )

    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = accentColor),
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension / 2f
            val dynamicBoost = when (phase) {
                VoicePhase.LISTENING -> smoothRms * 0.22f + breath * 0.04f
                VoicePhase.SPEAKING -> 0.09f * (0.5f + 0.5f * sin(wavePhase.toDouble()).toFloat())
                VoicePhase.THINKING -> 0.06f * breath
                else -> 0.025f * breath
            }

            // Outer ambient halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.34f + smoothRms * 0.16f),
                        accentColor.copy(alpha = 0.06f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = maxR
                ),
                radius = maxR,
                center = center
            )

            // Secondary harmonic ring
            val ringRadius = maxR * (0.64f + dynamicBoost * 0.85f)
            drawCircle(
                color = accentColor.copy(alpha = 0.42f),
                radius = ringRadius,
                center = center,
                style = Stroke(width = if (phase == VoicePhase.THINKING) 4.dp.toPx() else 2.dp.toPx())
            )

            if (phase == VoicePhase.SPEAKING || phase == VoicePhase.LISTENING) {
                val outerWaveRadius = maxR * (0.78f + dynamicBoost)
                drawCircle(
                    color = accentColor.copy(alpha = 0.20f),
                    radius = outerWaveRadius,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }

            // Core glowing sphere
            val coreRadius = maxR * (0.44f + dynamicBoost * 0.45f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = 0.92f),
                        accentColor.copy(alpha = 0.45f),
                        accentColor.copy(alpha = 0.15f)
                    ),
                    center = Offset(center.x - coreRadius * 0.18f, center.y - coreRadius * 0.18f),
                    radius = coreRadius * 1.2f
                ),
                radius = coreRadius,
                center = center
            )
        }

        Icon(
            imageVector = when (phase) {
                VoicePhase.LISTENING -> Icons.Default.Mic
                VoicePhase.SPEAKING -> Icons.AutoMirrored.Filled.VolumeUp
                VoicePhase.THINKING -> Icons.Default.Stop
                VoicePhase.ERROR -> Icons.Default.MicOff
                VoicePhase.IDLE -> Icons.Default.Mic
            },
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(40.dp)
        )
    }
}
