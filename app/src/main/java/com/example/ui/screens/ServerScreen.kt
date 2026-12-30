package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.ServerRuntimeState
import com.example.data.model.ServerSettings
import com.example.data.model.ServerStatus
import com.example.engine.QrCodeGenerator
import com.example.ui.components.MetricTile
import com.example.ui.components.PulsingStatusBadge
import com.example.ui.components.SectionHeader
import com.example.ui.components.TerminalCard
import com.example.ui.formatDuration
import com.example.ui.theme.MonoStyles

@Composable
fun ServerScreen(
    runtime: ServerRuntimeState,
    settings: ServerSettings,
    onToggleServer: () -> Unit,
    onApplyConfig: (port: Int, bindAll: Boolean, cors: Boolean, manualBindIp: String) -> Unit,
    onEnableLanBinding: () -> Unit = {},
    onKeepAwakeChanged: (Boolean) -> Unit,
    onAutoStartChanged: (Boolean) -> Unit,
    onRequestLocalNetworkPermission: () -> Unit,
    onRunDiagnostics: () -> Unit,
    onCopied: (String) -> Unit,
    onOpenModels: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        onCopied("$label kopiert")
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val wideLayout = maxWidth >= 720.dp
        if (wideLayout) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        ServerHeroCard(
                            runtime = runtime,
                            onToggleServer = onToggleServer,
                            onOpenModels = onOpenModels,
                            onRequestLocalNetworkPermission = onRequestLocalNetworkPermission,
                            onOpenAppSettings = { openAppDetailsSettings(context) },
                            onRunDiagnostics = onRunDiagnostics
                        )
                    }
                    item {
                        BackgroundPersistenceCard(
                            runtime = runtime,
                            settings = settings,
                            onKeepAwakeChanged = onKeepAwakeChanged,
                            onAutoStartChanged = onAutoStartChanged,
                            onOpenBatterySettings = { openBatterySettings(context) }
                        )
                    }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        EndpointsQrCard(
                            runtime = runtime,
                            onCopy = ::copyToClipboard,
                            onEnableLanBinding = onEnableLanBinding,
                            onOpenBrowser = { openUrlInBrowser(context, runtime.baseUrl) }
                        )
                    }
                    item {
                        ServerConfigCard(
                            settings = settings,
                            onApplyConfig = onApplyConfig
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    ServerHeroCard(
                        runtime = runtime,
                        onToggleServer = onToggleServer,
                        onOpenModels = onOpenModels,
                        onRequestLocalNetworkPermission = onRequestLocalNetworkPermission,
                        onOpenAppSettings = { openAppDetailsSettings(context) },
                        onRunDiagnostics = onRunDiagnostics
                    )
                }
                item {
                    EndpointsQrCard(
                        runtime = runtime,
                        onCopy = ::copyToClipboard,
                        onEnableLanBinding = onEnableLanBinding,
                        onOpenBrowser = { openUrlInBrowser(context, runtime.baseUrl) }
                    )
                }
                item {
                    BackgroundPersistenceCard(
                        runtime = runtime,
                        settings = settings,
                        onKeepAwakeChanged = onKeepAwakeChanged,
                        onAutoStartChanged = onAutoStartChanged,
                        onOpenBatterySettings = { openBatterySettings(context) }
                    )
                }
                item {
                    ServerConfigCard(
                        settings = settings,
                        onApplyConfig = onApplyConfig
                    )
                }
                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
}

@Composable
private fun ServerHeroCard(
    runtime: ServerRuntimeState,
    onToggleServer: () -> Unit,
    onOpenModels: () -> Unit,
    onRequestLocalNetworkPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onRunDiagnostics: () -> Unit
) {
    val isRunning = runtime.status == ServerStatus.RUNNING
    val isStarting = runtime.status == ServerStatus.STARTING
    val isError = runtime.status == ServerStatus.ERROR

    val (badgeLabel, badgeColor, badgeBg) = when (runtime.status) {
        ServerStatus.RUNNING -> Triple(
            stringResource(R.string.server_status_online),
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.primaryContainer
        )
        ServerStatus.STARTING -> Triple(
            stringResource(R.string.server_status_starting),
            MaterialTheme.colorScheme.tertiary,
            MaterialTheme.colorScheme.tertiaryContainer
        )
        ServerStatus.ERROR -> Triple(
            stringResource(R.string.server_status_error),
            MaterialTheme.colorScheme.error,
            MaterialTheme.colorScheme.errorContainer
        )
        ServerStatus.STOPPED -> Triple(
            stringResource(R.string.server_status_stopped),
            MaterialTheme.colorScheme.onSurfaceVariant,
            MaterialTheme.colorScheme.surfaceVariant
        )
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (isRunning) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_server_hero),
                contentDescription = stringResource(R.string.cd_server_hero),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(18.dp))
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                MaterialTheme.colorScheme.background.copy(alpha = 0.94f),
                                MaterialTheme.colorScheme.background.copy(alpha = 0.72f),
                                MaterialTheme.colorScheme.background.copy(alpha = 0.45f)
                            )
                        )
                    )
            )

            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "OLLANODE HOST",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = runtime.baseUrl,
                            style = MonoStyles.Endpoint.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    PulsingStatusBadge(
                        label = badgeLabel,
                        color = badgeColor,
                        containerColor = badgeBg,
                        pulsing = isRunning || isStarting
                    )
                }

                Spacer(Modifier.height(14.dp))

                // Active model quick bar
                Surface(
                    onClick = onOpenModels,
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("server_model_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Memory,
                            contentDescription = null,
                            tint = if (runtime.loadedModelName != null) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = runtime.loadedModelName ?: "Kein GGUF-Modell geladen",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (runtime.loadedModelName != null)
                                    "Aktiv im RAM · Bereit für /api/generate & /api/chat"
                                else "Tippen, um ein Modell herunterzuladen oder zu importieren",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (!runtime.isLocalNetworkPermissionGranted && runtime.bindAllInterfaces) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = stringResource(R.string.server_local_net_perm_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.error
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.server_local_net_perm_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = onRequestLocalNetworkPermission,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError
                                    ),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("request_local_net_button")
                                ) {
                                    Text(stringResource(R.string.server_local_net_perm_allow), maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onOpenAppSettings,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("open_app_settings_button")
                                ) {
                                    Text(stringResource(R.string.server_local_net_perm_settings), maxLines = 1)
                                }
                            }
                        }
                    }
                }

                if (isRunning && !runtime.boundEndpoint.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    val loopOk = runtime.localSelfCheckOk == true
                    val lanText = runtime.lanSelfCheckResult ?: "Prüfe…"
                    val lanOk = lanText.startsWith("OK")
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.background.copy(alpha = 0.85f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Socket: ${runtime.boundEndpoint} · Loopback: ${if (loopOk) "OK" else "FEHLER"}",
                                style = MonoStyles.LogLine,
                                color = if (loopOk) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = "LAN-Test (${runtime.effectiveHost}): $lanText",
                                style = MonoStyles.LogLine,
                                color = if (lanOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                            )
                            Text(
                                text = "Letzter Client: ${runtime.lastClientInfo ?: "Noch kein Zugriff von außen"}",
                                style = MonoStyles.LogLine,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (runtime.allLocalIpv4s.isNotEmpty()) {
                                Text(
                                    text = "IPv4s: ${runtime.allLocalIpv4s.joinToString(" · ")}",
                                    style = MonoStyles.LogLine,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (runtime.networkDebugInfo.isNotBlank()) {
                                Text(
                                    text = "Scan: ${runtime.networkDebugInfo}",
                                    style = MonoStyles.LogLine,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            OutlinedButton(
                                onClick = onRunDiagnostics,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("run_diagnostics_button")
                            ) {
                                Text(stringResource(R.string.server_run_diagnostics), maxLines = 1)
                            }
                            Text(
                                text = "Im Browser unbedingt http:// (nicht https://) öffnen. Bei Timeout trotz OK: AP-/Client-Isolation im Router prüfen.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (isRunning && runtime.isVpnActive) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Hinweis: Aktives VPN erkannt — schalte das VPN testweise aus oder prüfe AP-/Gäste-WLAN-Isolation im Router.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                } else if (isRunning && !runtime.isWifiConnected) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Hinweis: Keine aktive WLAN-Verbindung erkannt — im Mobilfunknetz ist das Handy nicht per LAN-IP erreichbar.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }

                if (isError && !runtime.errorMessage.isNullOrBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = runtime.errorMessage,
                        style = MonoStyles.LogLine,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Spacer(Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricTile(
                        label = "Uptime",
                        value = if (isRunning) formatDuration(runtime.uptimeSeconds) else "—",
                        accent = if (isRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "Anfragen",
                        value = runtime.totalRequests.toString(),
                        accent = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "RAM",
                        value = if (runtime.ramTotalMb > 0) "${runtime.ramUsedMb / 1000}G/${runtime.ramTotalMb / 1000}G" else "—",
                        accent = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(16.dp))

                Button(
                    onClick = onToggleServer,
                    colors = if (isRunning || isStarting) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    } else {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("server_toggle_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.PowerSettingsNew,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isRunning || isStarting) stringResource(R.string.server_stop_button)
                        else stringResource(R.string.server_start_button),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }
        }
    }
}

@Composable
private fun EndpointsQrCard(
    runtime: ServerRuntimeState,
    onCopy: (String, String) -> Unit,
    onEnableLanBinding: () -> Unit,
    onOpenBrowser: () -> Unit
) {
    val qrBitmap = remember(runtime.baseUrl) {
        QrCodeGenerator.generate(runtime.baseUrl, sizePx = 384)
    }
    val hasLanUrl = runtime.bindAllInterfaces && runtime.effectiveHost != "127.0.0.1"
    val isRunning = runtime.status == ServerStatus.RUNNING
    val isStarting = runtime.status == ServerStatus.STARTING

    TerminalCard {
        SectionHeader(
            title = stringResource(R.string.server_endpoint_title),
            icon = Icons.Default.QrCode2
        )
        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFFE6F1F5),
                modifier = Modifier.size(120.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(6.dp)) {
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = stringResource(R.string.cd_qr_code),
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.QrCode2,
                            contentDescription = null,
                            tint = Color(0xFF0A0E12),
                            modifier = Modifier.size(48.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val statusLabel = when {
                    isRunning && hasLanUrl -> "WLAN aktiv"
                    isRunning -> "Nur lokal aktiv"
                    isStarting -> "Startet…"
                    else -> "Server gestoppt"
                }
                val statusColor = when {
                    isRunning && hasLanUrl -> MaterialTheme.colorScheme.primary
                    isRunning -> MaterialTheme.colorScheme.tertiary
                    isStarting -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.tertiary
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = statusColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }

                Text(
                    text = if (hasLanUrl) {
                        "Im selben WLAN erreichbar. Scanne den QR-Code oder nutze die WLAN Base-URL unten."
                    } else {
                        "Aktuell nur über Loopback erreichbar. Prüfe die WLAN-Freigabe unten."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (hasLanUrl && !isRunning && !isStarting) {
                    Text(
                        text = "Tippe oben auf „Server starten“, damit die WLAN-URL antwortet.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            EndpointCopyRow(
                label = if (hasLanUrl) {
                    "WLAN Base-URL (für PC / Tablet / andere Geräte)"
                } else {
                    "Aktive Base-URL"
                },
                value = runtime.baseUrl,
                isPrimary = hasLanUrl,
                onCopy = { onCopy("WLAN Base-URL", runtime.baseUrl) }
            )
            EndpointCopyRow(
                label = "Nur dieses Handy (Loopback)",
                value = runtime.localLoopbackUrl,
                isPrimary = false,
                onCopy = { onCopy("Loopback URL", runtime.localLoopbackUrl) }
            )
        }

        val extraUrls = runtime.allLocalIpv4s
            .mapNotNull { entry ->
                val parts = entry.split(": ", limit = 2)
                if (parts.size == 2 && parts[1] != runtime.localIp && parts[1] != "127.0.0.1") {
                    parts[0] to "http://${parts[1]}:${runtime.port}"
                } else {
                    null
                }
            }
        if (runtime.bindAllInterfaces && extraUrls.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                extraUrls.forEach { (iface, url) ->
                    EndpointCopyRow(
                        label = "Netzwerk ($iface)",
                        value = url,
                        isPrimary = false,
                        onCopy = { onCopy("Netzwerk-URL ($iface)", url) }
                    )
                }
            }
        }

        if (!runtime.bindAllInterfaces) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Hinweis: „Im WLAN freigeben (0.0.0.0)“ ist aktuell deaktiviert — der Server bindet deshalb absichtlich nur an 127.0.0.1.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary
            )
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = onEnableLanBinding,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("enable_lan_now_button")
            ) {
                Text("Jetzt im WLAN freigeben")
            }
        } else if (runtime.effectiveHost == "127.0.0.1") {
            Spacer(Modifier.height(8.dp))
            Text(
                text = buildString {
                    append("Keine WLAN-/Hotspot-IPv4 erkannt. Du kannst deine IP auch manuell unten eintragen.")
                    if (runtime.networkDebugInfo.isNotBlank()) {
                        append("\nDiagnose: ${runtime.networkDebugInfo}")
                    }
                },
                style = MonoStyles.LogLine,
                color = MaterialTheme.colorScheme.tertiary
            )
        }

        Spacer(Modifier.height(12.dp))

        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.background,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = runtime.curlExample,
                    style = MonoStyles.LogLine,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { onCopy("curl-Befehl", runtime.curlExample) },
                    modifier = Modifier.testTag("copy_curl_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = stringResource(R.string.cd_copy),
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { onCopy("Base-URL", runtime.baseUrl) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("copy_base_url_button"),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.server_copy_url), maxLines = 1)
            }
            OutlinedButton(
                onClick = onOpenBrowser,
                modifier = Modifier
                    .weight(1f)
                    .testTag("open_webui_button"),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f))
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.server_copy_webui),
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun EndpointCopyRow(
    label: String,
    value: String,
    isPrimary: Boolean = false,
    onCopy: () -> Unit
) {
    val borderColor = if (isPrimary) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val containerColor = if (isPrimary) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    }
    val labelColor = if (isPrimary) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val valueColor = if (isPrimary) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        onClick = onCopy,
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = if (isPrimary) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = labelColor
                )
                Text(
                    text = value,
                    style = MonoStyles.LogLine,
                    color = valueColor,
                    maxLines = 2
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Default.ContentCopy,
                contentDescription = stringResource(R.string.cd_copy),
                tint = if (isPrimary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun BackgroundPersistenceCard(
    runtime: ServerRuntimeState,
    settings: ServerSettings,
    onKeepAwakeChanged: (Boolean) -> Unit,
    onAutoStartChanged: (Boolean) -> Unit,
    onOpenBatterySettings: () -> Unit
) {
    TerminalCard {
        SectionHeader(
            title = stringResource(R.string.server_background_title),
            icon = Icons.Default.Shield,
            accent = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Der HTTP-Server läuft als unabhängiger Hintergrunddienst weiter — auch wenn du OllaNode schließt oder aus den letzten Apps wischst.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))

        SwitchSettingRow(
            title = stringResource(R.string.server_keep_awake_label),
            subtitle = if (runtime.wakeLockActive || runtime.wifiLockActive)
                "Aktiv: CPU-WakeLock & WLAN-Lock gehalten"
            else stringResource(R.string.server_keep_awake_desc),
            checked = settings.keepAwake,
            onCheckedChange = onKeepAwakeChanged,
            testTag = "switch_keep_awake"
        )
        Spacer(Modifier.height(10.dp))
        SwitchSettingRow(
            title = stringResource(R.string.server_autostart_label),
            subtitle = stringResource(R.string.server_autostart_desc),
            checked = settings.autoStartOnBoot,
            onCheckedChange = onAutoStartChanged,
            testTag = "switch_autostart_boot"
        )
        Spacer(Modifier.height(12.dp))

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (runtime.isBatteryOptimizationIgnored)
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
            else MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
            border = BorderStroke(
                1.dp,
                if (runtime.isBatteryOptimizationIgnored) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (runtime.isBatteryOptimizationIgnored) Icons.Default.BatteryChargingFull
                    else Icons.Default.BatteryAlert,
                    contentDescription = null,
                    tint = if (runtime.isBatteryOptimizationIgnored) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (runtime.isBatteryOptimizationIgnored) stringResource(R.string.server_battery_ok)
                    else stringResource(R.string.server_battery_warn),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (!runtime.isBatteryOptimizationIgnored) {
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = onOpenBatterySettings,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.testTag("battery_settings_button")
                    ) {
                        Text(stringResource(R.string.server_battery_action), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerConfigCard(
    settings: ServerSettings,
    onApplyConfig: (port: Int, bindAll: Boolean, cors: Boolean, manualBindIp: String) -> Unit
) {
    var portText by remember(settings.port) { mutableStateOf(settings.port.toString()) }
    var bindAll by remember(settings.bindAllInterfaces) { mutableStateOf(settings.bindAllInterfaces) }
    var manualIpText by remember(settings.manualBindIp) { mutableStateOf(settings.manualBindIp) }
    var cors by remember(settings.corsAllowed) { mutableStateOf(settings.corsAllowed) }
    val portInt = portText.toIntOrNull()
    val portValid = portInt != null && portInt in 1024..65535
    val cleanManualIp = manualIpText.trim()
    val manualIpValid = cleanManualIp.isEmpty() ||
        com.example.engine.NetworkInfoProvider.isValidIpv4Format(cleanManualIp)

    TerminalCard {
        SectionHeader(
            title = stringResource(R.string.server_settings_title),
            icon = Icons.Default.Tune
        )
        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = portText,
            onValueChange = { if (it.length <= 5 && it.all(Char::isDigit)) portText = it },
            label = { Text(stringResource(R.string.server_port_label)) },
            leadingIcon = { Icon(Icons.Default.Router, contentDescription = null) },
            isError = !portValid,
            supportingText = if (!portValid) {
                { Text(stringResource(R.string.server_port_error)) }
            } else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            textStyle = MonoStyles.Endpoint,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("server_port_input")
        )
        Spacer(Modifier.height(10.dp))

        SwitchSettingRow(
            title = stringResource(R.string.server_bind_lan),
            subtitle = if (bindAll) "Erreichbar über WLAN-IP für PCs & Tablets"
            else stringResource(R.string.server_bind_local),
            checked = bindAll,
            onCheckedChange = { bindAll = it },
            testTag = "switch_bind_lan"
        )
        if (bindAll) {
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = manualIpText,
                onValueChange = { if (it.length <= 15) manualIpText = it.filter { c -> c.isDigit() || c == '.' } },
                label = { Text("Netzwerk-IPv4 (optional, leer = Auto)") },
                placeholder = { Text("z. B. 192.168.178.42") },
                isError = !manualIpValid,
                supportingText = if (!manualIpValid) {
                    { Text("Bitte gültige IPv4 eingeben (z. B. 192.168.1.25)") }
                } else {
                    { Text("Nur nötig, falls dein Gerät keine IP automatisch meldet.") }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                textStyle = MonoStyles.LogLine,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("server_manual_ip_input")
            )
        }
        Spacer(Modifier.height(8.dp))
        SwitchSettingRow(
            title = stringResource(R.string.server_cors_label),
            subtitle = "Ermöglicht Web-Apps & Browser-Clients direkten API-Zugriff",
            checked = cors,
            onCheckedChange = { cors = it },
            testTag = "switch_cors"
        )
        Spacer(Modifier.height(14.dp))

        val hasUnsavedChanges = (portInt != settings.port) ||
            (bindAll != settings.bindAllInterfaces) ||
            (cleanManualIp != settings.manualBindIp) ||
            (cors != settings.corsAllowed)
        if (hasUnsavedChanges) {
            Text(
                text = "Änderungen noch nicht aktiv — tippe auf Speichern, um den Server neu zu binden.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary
            )
            Spacer(Modifier.height(8.dp))
        }
        Button(
            onClick = { if (portInt != null && manualIpValid) onApplyConfig(portInt, bindAll, cors, cleanManualIp) },
            enabled = portValid && manualIpValid,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("save_server_config_button")
        ) {
            Text(stringResource(R.string.action_save))
        }
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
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

private fun openBatterySettings(context: Context) {
    runCatching {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }
}

private fun openAppDetailsSettings(context: Context) {
    runCatching {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }
}

private fun openUrlInBrowser(context: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    }
}
