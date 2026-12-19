package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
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
import com.example.data.local.RequestLogEntity
import com.example.ui.components.EmptyTerminalState
import com.example.ui.components.MethodBadge
import com.example.ui.formatClock
import com.example.ui.theme.MonoStyles

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogsScreen(
    logs: List<RequestLogEntity>,
    onClearLogs: () -> Unit,
    onExportLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    var search by remember { mutableStateOf("") }
    var methodFilter by remember { mutableStateOf("ALL") }
    var selectedLog by remember { mutableStateOf<RequestLogEntity?>(null) }

    val filteredLogs by remember(logs, search, methodFilter) {
        derivedStateOf {
            logs.filter { log ->
                val matchesMethod = when (methodFilter) {
                    "ALL" -> true
                    "ERR" -> log.statusCode >= 400
                    else -> log.method.equals(methodFilter, ignoreCase = true)
                }
                val q = search.trim().lowercase()
                val matchesQuery = q.isEmpty() ||
                    log.path.lowercase().contains(q) ||
                    log.clientIp.lowercase().contains(q) ||
                    log.statusCode.toString().contains(q) ||
                    log.modelName.lowercase().contains(q)
                matchesMethod && matchesQuery
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Filter header
        Surface(
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = {
                            Text(stringResource(R.string.logs_search_hint), style = MonoStyles.LogLine)
                        },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        textStyle = MonoStyles.LogLine,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("logs_search_input")
                    )
                    IconButton(
                        onClick = onExportLogs,
                        modifier = Modifier.testTag("logs_export_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = stringResource(R.string.logs_export),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onClearLogs,
                        modifier = Modifier.testTag("logs_clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteSweep,
                            contentDescription = stringResource(R.string.logs_clear),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("ALL" to "Alle", "GET" to "GET", "POST" to "POST", "DELETE" to "DELETE", "ERR" to "4xx/5xx").forEach { (key, label) ->
                        FilterChip(
                            selected = methodFilter == key,
                            onClick = { methodFilter = key },
                            label = { Text(label, style = MonoStyles.CodeBadge) }
                        )
                    }
                }
            }
        }

        if (filteredLogs.isEmpty()) {
            EmptyTerminalState(
                icon = Icons.Default.ReceiptLong,
                title = stringResource(R.string.logs_empty_title),
                subtitle = stringResource(R.string.logs_empty_subtitle),
                modifier = Modifier.weight(1f)
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filteredLogs, key = { it.id }) { log ->
                    LogEntryCard(log = log, onClick = { selectedLog = log })
                }
            }
        }
    }

    selectedLog?.let { log ->
        ModalBottomSheet(
            onDismissRequest = { selectedLog = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MethodBadge(log.method)
                    Text(log.path, style = MonoStyles.Endpoint.copy(fontWeight = FontWeight.Bold))
                }
                DetailRow("Zeit", formatClock(log.timestamp))
                DetailRow("Client-IP", log.clientIp)
                DetailRow("Status", log.statusCode.toString())
                DetailRow("Latenz", "${log.latencyMs} ms")
                if (log.modelName.isNotBlank()) DetailRow("Modell", log.modelName)
                if (log.tokensOut > 0) DetailRow("Tokens Out", log.tokensOut.toString())
                if (log.errorMessage.isNotBlank()) DetailRow("Fehler", log.errorMessage)
                if (log.requestPreview.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text("Payload-Vorschau", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.background,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = log.requestPreview,
                            style = MonoStyles.LogLine,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LogEntryCard(log: RequestLogEntity, onClick: () -> Unit) {
    val statusColor = when {
        log.statusCode >= 400 -> MaterialTheme.colorScheme.error
        log.statusCode >= 300 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MethodBadge(log.method)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = log.path,
                    style = MonoStyles.LogLine.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = log.statusCode.toString(),
                    style = MonoStyles.CodeBadge,
                    color = statusColor
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${formatClock(log.timestamp)} · ${log.clientIp}" +
                        if (log.modelName.isNotBlank()) " · ${log.modelName}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${log.latencyMs} ms",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MonoStyles.LogLine, color = MaterialTheme.colorScheme.onSurface)
    }
}
