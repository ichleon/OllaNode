package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.example.data.local.LocalModelEntity
import com.example.data.model.CURATED_MOBILE_MODELS
import com.example.data.model.CatalogModel
import com.example.data.model.DownloadProgress
import com.example.engine.MemoryBudgetPlanner
import com.example.engine.MemorySnapshot
import com.example.engine.ModelLoadMode
import com.example.engine.ModelLoadPlan
import com.example.ui.components.EmptyTerminalState
import com.example.ui.components.SectionHeader
import com.example.ui.components.TerminalCard
import com.example.ui.formatBytes
import com.example.ui.theme.MonoStyles

@Composable
fun ModelsScreen(
    models: List<LocalModelEntity>,
    loadedModel: LocalModelEntity?,
    activeLoadPlan: ModelLoadPlan?,
    loadingModelId: Long?,
    activeDownloads: Map<String, DownloadProgress>,
    availableStorageBytes: Long,
    usedStorageBytes: Long,
    memorySnapshot: MemorySnapshot,
    requestedContextLength: Int,
    lastCrashNotice: String?,
    onDismissCrashNotice: () -> Unit,
    onLoadModel: (LocalModelEntity) -> Unit,
    onUnloadModel: () -> Unit,
    onDeleteModel: (LocalModelEntity) -> Unit,
    onDownloadCatalog: (CatalogModel) -> Unit,
    onDownloadCustomUrl: (tag: String, url: String) -> Unit,
    onCancelDownload: (tag: String) -> Unit,
    onImportSafUri: (Uri) -> Unit,
    modifier: Modifier = Modifier
) {
    var showCustomUrlDialog by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<LocalModelEntity?>(null) }
    var oversizeLoadCandidate by remember { mutableStateOf<Pair<LocalModelEntity, ModelLoadPlan>?>(null) }

    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportSafUri(uri)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Crash-guard recovery notice (shown only if previous native load was killed by OS)
        if (!lastCrashNotice.isNullOrBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Crash-Schutz aktiviert",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = lastCrashNotice,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onDismissCrashNotice,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("dismiss_crash_notice_button")
                        ) {
                            Text("Verstanden")
                        }
                    }
                }
            }
        }

        // Storage & Action Bar
        item {
            TerminalCard {
                SectionHeader(
                    title = "Lokaler GGUF-Speicher",
                    icon = Icons.Default.Storage
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Belegt: ${formatBytes(usedStorageBytes)}",
                        style = MonoStyles.LogLine.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = "Frei: ${formatBytes(availableStorageBytes)}",
                        style = MonoStyles.LogLine,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (memorySnapshot.totalRamBytes > 0L) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "RAM-Budget (max − 1,5 GB): ${formatBytes(memorySnapshot.safeTotalBudgetBytes)}",
                            style = MonoStyles.LogLine,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Frei: ${formatBytes(memorySnapshot.availableRamBytes)}",
                            style = MonoStyles.LogLine,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { safLauncher.launch(arrayOf("*/*")) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("import_gguf_button")
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.models_import_gguf), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { showCustomUrlDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("custom_url_download_button")
                    ) {
                        Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.models_custom_url), maxLines = 1)
                    }
                }
            }
        }

        // Active Downloads
        if (activeDownloads.isNotEmpty()) {
            items(activeDownloads.values.toList(), key = { "dl_${it.tag}" }) { dl ->
                ActiveDownloadCard(
                    progress = dl,
                    onCancel = { onCancelDownload(dl.tag) }
                )
            }
        }

        // Installed Models
        item {
            SectionHeader(
                title = "${stringResource(R.string.models_installed_title)} (${models.size})",
                icon = Icons.Default.Memory,
                accent = MaterialTheme.colorScheme.primary
            )
        }

        if (models.isEmpty()) {
            item {
                TerminalCard {
                    EmptyTerminalState(
                        icon = Icons.Default.Memory,
                        title = stringResource(R.string.models_empty_title),
                        subtitle = stringResource(R.string.models_empty_subtitle)
                    )
                }
            }
        } else {
            items(models, key = { "inst_${it.id}" }) { model ->
                val plannedLoad = remember(model.sizeBytes, requestedContextLength, memorySnapshot) {
                    MemoryBudgetPlanner.planLoad(
                        modelSizeBytes = model.sizeBytes,
                        requestedContextLength = requestedContextLength,
                        snapshot = memorySnapshot
                    )
                }
                InstalledModelCard(
                    model = model,
                    isLoaded = loadedModel?.id == model.id,
                    activePlan = if (loadedModel?.id == model.id) activeLoadPlan else null,
                    plannedLoad = plannedLoad,
                    isLoading = loadingModelId == model.id,
                    onLoad = {
                        if (plannedLoad.exceedsTotalBudget || plannedLoad.exceedsAvailableBudget) {
                            oversizeLoadCandidate = model to plannedLoad
                        } else {
                            onLoadModel(model)
                        }
                    },
                    onUnload = onUnloadModel,
                    onDelete = { deleteCandidate = model }
                )
            }
        }

        // Curated Mobile GGUF Catalog
        item {
            Spacer(Modifier.height(4.dp))
            SectionHeader(
                title = stringResource(R.string.models_catalog_title),
                icon = Icons.Default.CloudDownload
            )
        }

        items(CURATED_MOBILE_MODELS, key = { "cat_${it.tag}" }) { cat ->
            val alreadyInstalled = models.any { it.name.equals(cat.tag, ignoreCase = true) }
            val downloading = activeDownloads.containsKey(cat.tag)
            val catPlan = remember(cat.approxSizeBytes, requestedContextLength, memorySnapshot) {
                MemoryBudgetPlanner.planLoad(
                    modelSizeBytes = cat.approxSizeBytes,
                    requestedContextLength = requestedContextLength,
                    snapshot = memorySnapshot
                )
            }
            CatalogModelCard(
                model = cat,
                alreadyInstalled = alreadyInstalled,
                isDownloading = downloading,
                fitPlan = catPlan,
                onDownload = { onDownloadCatalog(cat) }
            )
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showCustomUrlDialog) {
        CustomUrlDialog(
            onDismiss = { showCustomUrlDialog = false },
            onConfirm = { tag, url ->
                showCustomUrlDialog = false
                onDownloadCustomUrl(tag, url)
            }
        )
    }

    deleteCandidate?.let { candidate ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Modell löschen?") },
            text = { Text("„${candidate.name}“ (${formatBytes(candidate.sizeBytes)}) wird aus OllaNode entfernt.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteModel(candidate)
                        deleteCandidate = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    oversizeLoadCandidate?.let { (candidate, plan) ->
        val blocked = !plan.canAttemptLoad
        val tip = remember(plan.safeTotalBudgetBytes) {
            MemoryBudgetPlanner.recommendedMaxModelHint(plan.safeTotalBudgetBytes)
        }
        AlertDialog(
            onDismissRequest = { oversizeLoadCandidate = null },
            title = {
                Text(
                    if (blocked) "Nicht ladbar (über RAM-Limit)"
                    else "Wenig freier Arbeitsspeicher"
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Modell: ${formatBytes(plan.modelSizeBytes)} · Sicher: ${formatBytes(plan.safeTotalBudgetBytes)} (Gesamt ${formatBytes(plan.totalRamBytes)} − 1,5 GB) · Frei: ${formatBytes(plan.availableRamBytes)}",
                        style = MonoStyles.LogLine,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    if (blocked) {
                        Text(
                            text = "Um einen harten App-Absturz (SIGKILL) zu verhindern, blockiert OllaNode das Laden dieses Modells. Selbst mit mmap lädt llama.cpp zusätzliche CPU_REPACK- und Arbeits-Puffer in den RAM, und Android hat keinen großen Desktop-Swap.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = "Empfehlung für dieses Gerät: $tip.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    } else {
                        Text(
                            text = "Das Modell passt grundsätzlich in deinen Geräte-RAM (${formatBytes(plan.safeTotalBudgetBytes)} Budget), übersteigt aber den aktuell freien RAM. OllaNode lädt es im Sparmodus: ${plan.shortLabel}, mlock deaktiviert.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Tipp: Schließe vorher andere Apps im Hintergrund, damit Android mehr RAM freigibt.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                if (blocked) {
                    Button(
                        onClick = { oversizeLoadCandidate = null },
                        modifier = Modifier.testTag("ack_blocked_ram_button")
                    ) {
                        Text(stringResource(R.string.action_close))
                    }
                } else {
                    Button(
                        onClick = {
                            oversizeLoadCandidate = null
                            onLoadModel(candidate)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.tertiary,
                            contentColor = MaterialTheme.colorScheme.onTertiary
                        ),
                        modifier = Modifier.testTag("confirm_mmap_load_button")
                    ) {
                        Text(stringResource(R.string.models_load_mmap_action))
                    }
                }
            },
            dismissButton = {
                if (!blocked) {
                    TextButton(onClick = { oversizeLoadCandidate = null }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            }
        )
    }
}

@Composable
private fun ActiveDownloadCard(
    progress: DownloadProgress,
    onCancel: () -> Unit
) {
    val percent = if (progress.totalBytes > 0L) (progress.fraction * 100f).toInt().coerceIn(0, 100) else null
    val etaText = if (progress.totalBytes > 0L && progress.bytesPerSecond > 0L) {
        val remSec = ((progress.totalBytes - progress.downloadedBytes).coerceAtLeast(0L) / progress.bytesPerSecond)
        " · noch ${com.example.ui.formatDuration(remSec)}"
    } else {
        ""
    }
    val sizeText = if (progress.totalBytes > 0L) {
        "${formatBytes(progress.downloadedBytes)} / ${formatBytes(progress.totalBytes)}"
    } else {
        formatBytes(progress.downloadedBytes)
    }
    val speedText = if (progress.bytesPerSecond > 0L) " · ${formatBytes(progress.bytesPerSecond)}/s" else ""

    TerminalCard(borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (percent != null) "Lade ${progress.tag} ($percent%)" else "Lade ${progress.tag}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = "$sizeText$speedText$etaText",
                    style = MonoStyles.LogLine,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onCancel,
                modifier = Modifier.testTag("cancel_download_${progress.tag.replace(':', '_')}")
            ) {
                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.models_cancel))
            }
        }
        Spacer(Modifier.height(8.dp))
        if (progress.totalBytes > 0L) {
            LinearProgressIndicator(
                progress = { progress.fraction },
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.models_download_background_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun InstalledModelCard(
    model: LocalModelEntity,
    isLoaded: Boolean,
    activePlan: ModelLoadPlan?,
    plannedLoad: ModelLoadPlan,
    isLoading: Boolean,
    onLoad: () -> Unit,
    onUnload: () -> Unit,
    onDelete: () -> Unit
) {
    val isLowRamMode = activePlan?.mode == ModelLoadMode.LOW_RAM_MMAP
    val willUseMmap = plannedLoad.mode == ModelLoadMode.LOW_RAM_MMAP
    TerminalCard(
        borderColor = when {
            isLoaded && isLowRamMode -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.7f)
            isLoaded -> MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            else -> MaterialTheme.colorScheme.outlineVariant
        }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = model.name,
                        style = MonoStyles.Endpoint.copy(fontWeight = FontWeight.Bold),
                        color = if (isLoaded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isLoaded) {
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = if (isLowRamMode) MaterialTheme.colorScheme.tertiaryContainer
                            else MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = if (isLowRamMode) stringResource(R.string.models_loaded_mmap_badge)
                                else stringResource(R.string.models_loaded_badge),
                                style = MonoStyles.CodeBadge,
                                color = if (isLowRamMode) MaterialTheme.colorScheme.tertiary
                                else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    } else if (willUseMmap) {
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = if (plannedLoad.isExtremeOverflow) MaterialTheme.colorScheme.errorContainer
                            else MaterialTheme.colorScheme.tertiaryContainer
                        ) {
                            Text(
                                text = if (plannedLoad.isExtremeOverflow) stringResource(R.string.models_oversize_badge)
                                else stringResource(R.string.models_loaded_mmap_badge),
                                style = MonoStyles.CodeBadge,
                                color = if (plannedLoad.isExtremeOverflow) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${formatBytes(model.sizeBytes)} · ${model.parameterSize} · ${model.quantization}" +
                        if (model.isSafUri) " · SAF" else "",
                    style = MonoStyles.LogLine,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (isLoaded && activePlan != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = activePlan.shortLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isLowRamMode) MaterialTheme.colorScheme.tertiary
                        else MaterialTheme.colorScheme.primary
                    )
                } else if (willUseMmap) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Automatisch: ${plannedLoad.shortLabel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (plannedLoad.isExtremeOverflow) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.tertiary
                    )
                }
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(R.string.models_delete),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        if (isLoading) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (willUseMmap) "Öffne GGUF im Low-RAM-Modus (mmap)…"
                    else "Lade GGUF in den Arbeitsspeicher…",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        } else if (isLoaded) {
            OutlinedButton(
                onClick = onUnload,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(stringResource(R.string.models_unload))
            }
        } else {
            val isBlocked = !plannedLoad.canAttemptLoad
            Button(
                onClick = onLoad,
                colors = when {
                    isBlocked -> ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.error
                    )
                    plannedLoad.exceedsAvailableBudget -> ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.tertiary
                    )
                    else -> ButtonDefaults.buttonColors()
                },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(
                    when {
                        isBlocked -> stringResource(R.string.models_blocked_ram_button)
                        willUseMmap -> stringResource(R.string.models_load_mmap_action)
                        else -> stringResource(R.string.models_load)
                    }
                )
            }
        }
    }
}

@Composable
private fun CatalogModelCard(
    model: CatalogModel,
    alreadyInstalled: Boolean,
    isDownloading: Boolean,
    fitPlan: ModelLoadPlan,
    onDownload: () -> Unit
) {
    val (fitLabel, fitColor, fitBg) = when (fitPlan.mode) {
        ModelLoadMode.STANDARD_RAM -> Triple(
            "✓ RAM",
            MaterialTheme.colorScheme.primary,
            MaterialTheme.colorScheme.primaryContainer
        )
        ModelLoadMode.LOW_RAM_MMAP -> Triple(
            "✓ mmap",
            MaterialTheme.colorScheme.tertiary,
            MaterialTheme.colorScheme.tertiaryContainer
        )
        ModelLoadMode.BLOCKED_EXCEEDS_RAM -> Triple(
            "> RAM",
            MaterialTheme.colorScheme.error,
            MaterialTheme.colorScheme.errorContainer
        )
    }

    TerminalCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = model.tag,
                    style = MonoStyles.Endpoint.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = model.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Text(
                        text = "~${formatBytes(model.approxSizeBytes)}",
                        style = MonoStyles.CodeBadge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                if (fitPlan.totalRamBytes > 0L) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = fitBg
                    ) {
                        Text(
                            text = fitLabel,
                            style = MonoStyles.CodeBadge,
                            color = fitColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = model.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${model.parameterSize} · ${model.quantization} · ab ${model.recommendedRamGb} GB RAM",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = onDownload,
                enabled = !alreadyInstalled && !isDownloading,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.testTag("download_${model.tag.replace(':', '_')}")
            ) {
                Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    when {
                        alreadyInstalled -> "Installiert"
                        isDownloading -> "Lädt…"
                        else -> "Pull"
                    }
                )
            }
        }
    }
}

@Composable
private fun CustomUrlDialog(
    onDismiss: () -> Unit,
    onConfirm: (tag: String, url: String) -> Unit
) {
    var tag by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("GGUF via URL herunterladen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Gib einen Ollama-Tag und den direkten Link zu einer quantisierten .gguf-Datei ein (z. B. von Hugging Face).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = tag,
                    onValueChange = { tag = it },
                    label = { Text("Modell-Tag (z. B. mein-llm:q4)") },
                    singleLine = true,
                    textStyle = MonoStyles.LogLine,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("https://…/model.gguf") },
                    singleLine = true,
                    textStyle = MonoStyles.LogLine,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(tag, url) },
                enabled = tag.isNotBlank() && url.startsWith("http", ignoreCase = true)
            ) {
                Text("Download")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
