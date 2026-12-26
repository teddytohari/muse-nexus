package id.musenexus.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.musenexus.app.R
import id.musenexus.app.ui.components.ConfirmActionDialog
import id.musenexus.app.ui.components.EmptyState
import id.musenexus.app.ui.components.ErrorBanner
import id.musenexus.app.ui.components.LoadingState
import id.musenexus.app.ui.components.StatusChip
import id.musenexus.app.ui.components.StatusTone
import id.musenexus.domain.model.ExecutionRunStatus
import id.musenexus.domain.model.UsageSource

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AnalyticsScreen(
    viewModel: AnalyticsViewModel,
    onNavigateBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showClearConfirm by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.analytics_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showClearConfirm = true }) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.analytics_clear_logs)
                        )
                    }
                }
            )
        }
    ) { padding ->
        if (state.isLoading) {
            LoadingState(modifier = Modifier.padding(padding))
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    state.statusNotice?.let { notice ->
                        StatusChip(label = notice, tone = StatusTone.INFO)
                    }
                    state.errorMessage?.let { msg ->
                        ErrorBanner(
                            title = "Kesalahan",
                            message = msg,
                            secondaryActionLabel = stringResource(R.string.action_close),
                            onSecondaryAction = viewModel::clearNotices
                        )
                    }
                }

                item {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = state.periodDays == 7,
                            onClick = { viewModel.onPeriodSelected(7) },
                            label = { Text(stringResource(R.string.analytics_period_7d)) }
                        )
                        FilterChip(
                            selected = state.periodDays == 30,
                            onClick = { viewModel.onPeriodSelected(30) },
                            label = { Text(stringResource(R.string.analytics_period_30d)) }
                        )
                        FilterChip(
                            selected = !state.errorsOnly,
                            onClick = { viewModel.onErrorsOnlyToggle(false) },
                            label = { Text(stringResource(R.string.analytics_filter_all)) }
                        )
                        FilterChip(
                            selected = state.errorsOnly,
                            onClick = { viewModel.onErrorsOnlyToggle(true) },
                            label = { Text(stringResource(R.string.analytics_filter_errors)) }
                        )
                    }
                }

                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                MetricItem(stringResource(R.string.analytics_summary_runs), state.totalRuns.toString())
                                MetricItem(stringResource(R.string.analytics_summary_success), state.succeededRuns.toString())
                                MetricItem(stringResource(R.string.analytics_summary_failed), state.failedRuns.toString())
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                MetricItem(
                                    stringResource(R.string.analytics_summary_latency),
                                    state.avgLatencyMs?.let { "$it ms" } ?: "N/A"
                                )
                                MetricItem(
                                    stringResource(R.string.analytics_summary_tokens),
                                    state.reportedTotalTokens?.toString() ?: "UNAVAILABLE"
                                )
                            }
                            if (state.unavailableTokensCount > 0) {
                                Text(
                                    text = stringResource(R.string.analytics_unavailable_count, state.unavailableTokensCount),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                if (state.filteredRuns.isEmpty()) {
                    item {
                        EmptyState(
                            title = "Kosong",
                            description = stringResource(R.string.analytics_empty)
                        )
                    }
                } else {
                    items(state.filteredRuns, key = { it.id.value }) { run ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.selectRun(run) }
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${run.kind.name} · ${run.providerId.value}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    StatusChip(
                                        label = run.status.name,
                                        tone = when (run.status) {
                                            ExecutionRunStatus.SUCCEEDED -> StatusTone.SUCCESS
                                            ExecutionRunStatus.FAILED -> StatusTone.ERROR
                                            ExecutionRunStatus.INTERRUPTED -> StatusTone.WARNING
                                            ExecutionRunStatus.CANCELED -> StatusTone.NEUTRAL
                                            else -> StatusTone.INFO
                                        }
                                    )
                                }
                                Text(
                                    text = "Model: ${run.modelId.value} · Latensi: ${run.latencyMs?.let { "$it ms" } ?: "N/A"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val tokenText = if (run.usage.source == UsageSource.REPORTED_BY_PROVIDER && run.usage.totalTokens != null) {
                                    stringResource(
                                        R.string.tokens_reported,
                                        run.usage.totalTokens ?: 0,
                                        run.usage.promptTokens ?: 0,
                                        run.usage.completionTokens ?: 0
                                    )
                                } else {
                                    stringResource(R.string.tokens_unavailable)
                                }
                                Text(
                                    text = tokenText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                run.error?.let { err ->
                                    Text(
                                        text = "[${err.category.name}] ${err.sanitizedMessage}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    state.selectedRun?.let { run ->
        AlertDialog(
            onDismissRequest = { viewModel.selectRun(null) },
            title = { Text(stringResource(R.string.analytics_detail_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("ID: ${run.id.value}", style = MaterialTheme.typography.labelSmall)
                    Text("Jenis: ${run.kind.name} · Status: ${run.status.name}")
                    Text("Provider: ${run.providerId.value} · Model: ${run.modelId.value}")
                    Text("Latensi: ${run.latencyMs?.let { "$it ms" } ?: "N/A"}")
                    Text(
                        "Token Source: ${run.usage.source.name}" +
                            (run.usage.totalTokens?.let { " (total=$it)" } ?: " (tidak tersedia)")
                    )
                    run.error?.let { err ->
                        Text(
                            "Error [${err.category.name}]: ${err.sanitizedMessage}",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Text("Event Log (${state.selectedRunEvents.size}):", fontWeight = FontWeight.SemiBold)
                    if (state.selectedRunEvents.isEmpty()) {
                        Text("Tidak ada event tercatat.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        state.selectedRunEvents.forEach { evt ->
                            Text(
                                text = "• ${evt.eventType}: ${evt.detailSanitized}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.selectRun(null) }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }

    if (showClearConfirm) {
        ConfirmActionDialog(
            title = stringResource(R.string.analytics_clear_logs),
            message = "Hapus seluruh log event eksekusi yang berumur lebih dari 30 hari?",
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                showClearConfirm = false
                viewModel.clearOldEventLogs(30)
            },
            onDismiss = { showClearConfirm = false }
        )
    }
}

@Composable
private fun MetricItem(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
    }
}
