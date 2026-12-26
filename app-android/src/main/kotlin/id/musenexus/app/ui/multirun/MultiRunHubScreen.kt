package id.musenexus.app.ui.multirun

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.musenexus.app.R
import id.musenexus.app.ui.components.ConfirmActionDialog
import id.musenexus.app.ui.components.EmptyState
import id.musenexus.app.ui.components.ErrorBanner
import id.musenexus.app.ui.components.LoadingState
import id.musenexus.app.ui.components.StatusChip
import id.musenexus.app.ui.components.StatusTone
import id.musenexus.domain.model.BroadcastRunId
import id.musenexus.domain.model.BroadcastRunStatus
import id.musenexus.domain.model.ExecutionRunStatus
import id.musenexus.domain.model.TaskChainRunId
import id.musenexus.domain.model.UsageSource
import id.musenexus.domain.taskchain.TaskChainRunStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiRunHubScreen(
    viewModel: MultiRunHubViewModel,
    onOpenBroadcast: (String?) -> Unit,
    onOpenTaskChain: (String?) -> Unit,
    onOpenAnalytics: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedTab by remember { mutableIntStateOf(0) }
    var pendingDeleteBroadcast by remember { mutableStateOf<BroadcastRunId?>(null) }
    var pendingDeleteChain by remember { mutableStateOf<TaskChainRunId?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.multirun_title)) }
            )
        },
        floatingActionButton = {
            when (selectedTab) {
                0 -> FloatingActionButton(onClick = { onOpenBroadcast(null) }) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.multirun_new_broadcast))
                }
                1 -> FloatingActionButton(onClick = { onOpenTaskChain(null) }) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.multirun_new_chain))
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (state.interruptedCount > 0) {
                ErrorBanner(
                    title = "Eksekusi Terputus",
                    message = stringResource(R.string.multirun_interrupted_banner, state.interruptedCount),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    secondaryActionLabel = "Lihat Log",
                    onSecondaryAction = onOpenAnalytics
                )
            }

            state.errorMessage?.let { msg ->
                ErrorBanner(
                    title = "Peringatan",
                    message = msg,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    secondaryActionLabel = stringResource(R.string.action_close),
                    onSecondaryAction = viewModel::clearError
                )
            }

            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text(stringResource(R.string.multirun_tab_broadcast)) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text(stringResource(R.string.multirun_tab_chain)) }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text(stringResource(R.string.multirun_tab_history)) }
                )
            }

            if (state.isLoading) {
                LoadingState()
            } else {
                when (selectedTab) {
                    0 -> {
                        if (state.broadcastRuns.isEmpty()) {
                            EmptyState(
                                title = "Belum ada Broadcast",
                                description = stringResource(R.string.multirun_empty_broadcast),
                                actionLabel = stringResource(R.string.multirun_new_broadcast),
                                onAction = { onOpenBroadcast(null) }
                            )
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(state.broadcastRuns, key = { it.id.value }) { run ->
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onOpenBroadcast(run.id.value) }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(14.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    text = run.prompt,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    StatusChip(
                                                        label = run.status.name,
                                                        tone = broadcastTone(run.status)
                                                    )
                                                    Text(
                                                        text = "Konkurensi ${run.maxConcurrency}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                            IconButton(onClick = { pendingDeleteBroadcast = run.id }) {
                                                Icon(
                                                    Icons.Filled.Delete,
                                                    contentDescription = stringResource(R.string.action_delete)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    1 -> {
                        if (state.taskChainRuns.isEmpty()) {
                            EmptyState(
                                title = "Belum ada TaskChain",
                                description = stringResource(R.string.multirun_empty_chain),
                                actionLabel = stringResource(R.string.multirun_new_chain),
                                onAction = { onOpenTaskChain(null) }
                            )
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(state.taskChainRuns, key = { it.runId.value }) { chain ->
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onOpenTaskChain(chain.runId.value) }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(14.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    text = chain.templateNameSnapshot,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = chain.initialInput,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    StatusChip(
                                                        label = chain.status.name,
                                                        tone = chainTone(chain.status)
                                                    )
                                                    Text(
                                                        text = "Langkah ${chain.currentStepIndex + 1}/${chain.steps.size}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                            IconButton(onClick = { pendingDeleteChain = chain.runId }) {
                                                Icon(
                                                    Icons.Filled.Delete,
                                                    contentDescription = stringResource(R.string.action_delete)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    else -> {
                        if (state.recentExecutions.isEmpty()) {
                            EmptyState(
                                title = "Belum ada riwayat",
                                description = stringResource(R.string.analytics_empty),
                                actionLabel = stringResource(R.string.analytics_title),
                                onAction = onOpenAnalytics
                            )
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(state.recentExecutions, key = { it.id.value }) { run ->
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(onClick = onOpenAnalytics)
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
                                                    text = "${run.kind.name} · ${run.modelId.value}",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                StatusChip(
                                                    label = run.status.name,
                                                    tone = execTone(run.status)
                                                )
                                            }
                                            val tokenLabel = if (run.usage.source == UsageSource.REPORTED_BY_PROVIDER && run.usage.totalTokens != null) {
                                                stringResource(
                                                    R.string.tokens_reported,
                                                    run.usage.totalTokens ?: 0,
                                                    run.usage.inputTokens ?: 0,
                                                    run.usage.outputTokens ?: 0
                                                )
                                            } else {
                                                stringResource(R.string.tokens_unavailable)
                                            }
                                            Text(
                                                text = "${run.providerId.value} · $tokenLabel",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDeleteBroadcast?.let { runId ->
        ConfirmActionDialog(
            title = "Hapus Riwayat Broadcast?",
            message = "Riwayat dan seluruh hasil target Broadcast ini akan dihapus permanen.",
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                viewModel.deleteBroadcast(runId)
                pendingDeleteBroadcast = null
            },
            onDismiss = { pendingDeleteBroadcast = null }
        )
    }

    pendingDeleteChain?.let { runId ->
        ConfirmActionDialog(
            title = "Hapus Riwayat TaskChain?",
            message = "Riwayat langkah dan output TaskChain ini akan dihapus permanen.",
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                viewModel.deleteTaskChain(runId)
                pendingDeleteChain = null
            },
            onDismiss = { pendingDeleteChain = null }
        )
    }
}

private fun broadcastTone(status: BroadcastRunStatus): StatusTone = when (status) {
    BroadcastRunStatus.COMPLETED -> StatusTone.SUCCESS
    BroadcastRunStatus.RUNNING, BroadcastRunStatus.PENDING -> StatusTone.INFO
    BroadcastRunStatus.PARTIAL_FAILURE, BroadcastRunStatus.INTERRUPTED -> StatusTone.WARNING
    BroadcastRunStatus.CANCELED -> StatusTone.NEUTRAL
}

private fun chainTone(status: TaskChainRunStatus): StatusTone = when (status) {
    TaskChainRunStatus.COMPLETED -> StatusTone.SUCCESS
    TaskChainRunStatus.RUNNING, TaskChainRunStatus.PENDING -> StatusTone.INFO
    TaskChainRunStatus.AWAITING_TRUNCATION_APPROVAL,
    TaskChainRunStatus.PAUSED,
    TaskChainRunStatus.INTERRUPTED -> StatusTone.WARNING
    TaskChainRunStatus.FAILED -> StatusTone.ERROR
    TaskChainRunStatus.CANCELED -> StatusTone.NEUTRAL
}

private fun execTone(status: ExecutionRunStatus): StatusTone = when (status) {
    ExecutionRunStatus.SUCCEEDED -> StatusTone.SUCCESS
    ExecutionRunStatus.QUEUED, ExecutionRunStatus.RUNNING, ExecutionRunStatus.STREAMING -> StatusTone.INFO
    ExecutionRunStatus.INTERRUPTED -> StatusTone.WARNING
    ExecutionRunStatus.FAILED -> StatusTone.ERROR
    ExecutionRunStatus.CANCELED -> StatusTone.NEUTRAL
}
