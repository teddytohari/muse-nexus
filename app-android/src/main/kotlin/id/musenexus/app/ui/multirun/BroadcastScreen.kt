package id.musenexus.app.ui.multirun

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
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
import id.musenexus.app.ui.components.LiteMarkdownText
import id.musenexus.app.ui.components.LoadingState
import id.musenexus.app.ui.components.StatusChip
import id.musenexus.app.ui.components.StatusTone
import id.musenexus.domain.model.BroadcastItemStatus
import id.musenexus.domain.model.UsageSource
import id.musenexus.runtime.broadcast.BroadcastTargetSnapshot
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BroadcastScreen(
    viewModel: BroadcastViewModel,
    onNavigateBack: () -> Unit,
    onOpenAgents: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showLargeBroadcastConfirm by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.broadcast_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (state.isRunning) {
                        IconButton(onClick = viewModel::cancelAll) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.broadcast_cancel_all),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (state.isLoading) {
            LoadingState(modifier = Modifier.padding(padding))
        } else if (state.availableAgents.isEmpty() && state.activeSnapshot == null) {
            EmptyState(
                title = stringResource(R.string.agents_empty_title),
                description = stringResource(R.string.agents_empty_desc),
                actionLabel = stringResource(R.string.agents_title),
                onAction = onOpenAgents,
                modifier = Modifier.padding(padding)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    state.errorMessage?.let { msg ->
                        ErrorBanner(
                            title = "Kesalahan Broadcast",
                            message = msg,
                            secondaryActionLabel = stringResource(R.string.action_close),
                            onSecondaryAction = viewModel::clearError
                        )
                    }
                }

                item {
                    OutlinedTextField(
                        value = state.prompt,
                        onValueChange = viewModel::onPromptChange,
                        enabled = !state.isRunning,
                        label = { Text(stringResource(R.string.broadcast_prompt_hint)) },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.broadcast_select_agents),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            state.availableAgents.forEach { agent ->
                                FilterChip(
                                    selected = agent.id in state.selectedAgentIds,
                                    enabled = !state.isRunning,
                                    onClick = { viewModel.toggleAgentSelection(agent.id) },
                                    label = { Text("${agent.name} (${agent.modelId.value})") }
                                )
                            }
                        }
                    }
                }

                item {
                    Column {
                        Text(
                            text = stringResource(R.string.broadcast_concurrency, state.maxConcurrency),
                            style = MaterialTheme.typography.labelLarge
                        )
                        Slider(
                            value = state.maxConcurrency.toFloat(),
                            onValueChange = { viewModel.onConcurrencyChange(it.roundToInt()) },
                            valueRange = 1f..3f,
                            steps = 1,
                            enabled = !state.isRunning
                        )
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                if (state.selectedAgentIds.size > 3) {
                                    showLargeBroadcastConfirm = true
                                } else {
                                    viewModel.startBroadcast()
                                }
                            },
                            enabled = !state.isRunning && state.availableAgents.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(stringResource(R.string.broadcast_start))
                        }
                        if (state.isRunning) {
                            OutlinedButton(
                                onClick = viewModel::cancelAll,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                            ) {
                                Text(stringResource(R.string.broadcast_cancel_all))
                            }
                        } else if (state.canRetryPersisted) {
                            OutlinedButton(onClick = viewModel::retryPersistedFailed) {
                                Icon(Icons.Filled.Refresh, contentDescription = null)
                                Text(" ${stringResource(R.string.broadcast_retry_failed)}")
                            }
                        }
                    }
                }

                state.activeSnapshot?.let { snapshot ->
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Hasil Target (${snapshot.targets.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            StatusChip(
                                label = snapshot.status.name,
                                tone = when (snapshot.status.name) {
                                    "COMPLETED" -> StatusTone.SUCCESS
                                    "RUNNING", "PENDING" -> StatusTone.INFO
                                    "PARTIAL_FAILURE", "INTERRUPTED" -> StatusTone.WARNING
                                    else -> StatusTone.NEUTRAL
                                }
                            )
                        }
                    }

                    items(snapshot.targets, key = { it.targetId }) { target ->
                        BroadcastTargetCard(
                            target = target,
                            agentName = state.availableAgents.firstOrNull { it.id == target.agentId }?.name
                                ?: target.agentId.value,
                            onCancel = { viewModel.cancelTarget(target.targetId) },
                            onRetry = { viewModel.retryTarget(target.targetId) }
                        )
                    }
                }
            }
        }
    }

    if (showLargeBroadcastConfirm) {
        ConfirmActionDialog(
            title = "Konfirmasi Broadcast Besar",
            message = "Anda memilih ${state.selectedAgentIds.size} agent sekaligus. Setiap agent mengirim request terpisah ke provider (berpotensi menambah biaya & memori). Lanjutkan?",
            confirmLabel = stringResource(R.string.broadcast_start),
            onConfirm = {
                showLargeBroadcastConfirm = false
                viewModel.startBroadcast()
            },
            onDismiss = { showLargeBroadcastConfirm = false }
        )
    }
}

@Composable
private fun BroadcastTargetCard(
    target: BroadcastTargetSnapshot,
    agentName: String,
    onCancel: () -> Unit,
    onRetry: () -> Unit
) {
    val tone = when (target.status) {
        BroadcastItemStatus.SUCCEEDED -> StatusTone.SUCCESS
        BroadcastItemStatus.QUEUED, BroadcastItemStatus.RUNNING, BroadcastItemStatus.STREAMING -> StatusTone.INFO
        BroadcastItemStatus.INTERRUPTED -> StatusTone.WARNING
        BroadcastItemStatus.FAILED -> StatusTone.ERROR
        BroadcastItemStatus.CANCELED -> StatusTone.NEUTRAL
    }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = agentName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${target.providerId} · ${target.modelId}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusChip(label = target.status.name, tone = tone)
            }

            if (target.outputText.isNotBlank()) {
                LiteMarkdownText(markdown = target.outputText)
            }

            val errText = target.error?.sanitizedMessage ?: target.persistedErrorCode
            if (!errText.isNullOrBlank()) {
                ErrorBanner(
                    title = "Target gagal",
                    message = errText
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val tokenText = if (target.usage.source == UsageSource.REPORTED_BY_PROVIDER && target.usage.totalTokens != null) {
                    stringResource(
                        R.string.tokens_reported,
                        target.usage.totalTokens ?: 0,
                        target.usage.inputTokens ?: 0,
                        target.usage.outputTokens ?: 0
                    )
                } else {
                    stringResource(R.string.tokens_unavailable)
                }
                Text(
                    text = tokenText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                when (target.status) {
                    BroadcastItemStatus.QUEUED,
                    BroadcastItemStatus.RUNNING,
                    BroadcastItemStatus.STREAMING -> {
                        OutlinedButton(onClick = onCancel) {
                            Text(stringResource(R.string.action_stop))
                        }
                    }
                    BroadcastItemStatus.FAILED,
                    BroadcastItemStatus.INTERRUPTED,
                    BroadcastItemStatus.CANCELED -> {
                        OutlinedButton(onClick = onRetry) {
                            Text(stringResource(R.string.broadcast_retry_target))
                        }
                    }
                    BroadcastItemStatus.SUCCEEDED -> Unit
                }
            }
        }
    }
}
