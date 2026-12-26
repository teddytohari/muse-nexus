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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import id.musenexus.app.ui.components.EmptyState
import id.musenexus.app.ui.components.ErrorBanner
import id.musenexus.app.ui.components.LiteMarkdownText
import id.musenexus.app.ui.components.LoadingState
import id.musenexus.app.ui.components.StatusChip
import id.musenexus.app.ui.components.StatusTone
import id.musenexus.domain.taskchain.TaskChainConstants
import id.musenexus.domain.taskchain.TaskChainRunStatus
import id.musenexus.domain.taskchain.TaskChainStepState
import id.musenexus.domain.taskchain.TaskChainStepStatus

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TaskChainScreen(
    viewModel: TaskChainViewModel,
    onNavigateBack: () -> Unit,
    onOpenAgents: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.chain_title)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (state.activeRunState != null) {
                        TextButton(onClick = viewModel::resetToBuilder) {
                            Text("Baru")
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (state.isLoading) {
            LoadingState(modifier = Modifier.padding(padding))
        } else if (state.availableAgents.isEmpty() && state.activeRunState == null) {
            EmptyState(
                title = stringResource(R.string.agents_empty_title),
                description = stringResource(R.string.agents_empty_desc),
                actionLabel = stringResource(R.string.agents_title),
                onAction = onOpenAgents,
                modifier = Modifier.padding(padding)
            )
        } else if (state.activeRunState == null) {
            // Builder Mode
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
                            title = "Validasi TaskChain",
                            message = msg,
                            secondaryActionLabel = stringResource(R.string.action_close),
                            onSecondaryAction = viewModel::clearError
                        )
                    }
                }

                item {
                    OutlinedTextField(
                        value = state.chainName,
                        onValueChange = viewModel::onChainNameChange,
                        label = { Text(stringResource(R.string.chain_name_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                item {
                    OutlinedTextField(
                        value = state.initialInput,
                        onValueChange = viewModel::onInitialInputChange,
                        label = { Text(stringResource(R.string.chain_input_hint)) },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                itemsIndexed(state.draftSteps, key = { _, step -> step.localId }) { idx, draft ->
                    DraftStepCard(
                        index = idx,
                        total = state.draftSteps.size,
                        draft = draft,
                        availableAgents = state.availableAgents,
                        onMoveUp = { viewModel.moveStepUp(idx) },
                        onMoveDown = { viewModel.moveStepDown(idx) },
                        onRemove = { viewModel.removeDraftStep(idx) },
                        onSelectAgent = { viewModel.updateStepAgent(idx, it) },
                        onInstructionChange = { viewModel.updateStepInstruction(idx, it) }
                    )
                }

                item {
                    val atMax = state.draftSteps.size >= TaskChainConstants.MAX_MVP_CHAIN_STEPS
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = viewModel::addDraftStep,
                            enabled = !atMax,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Text(" ${stringResource(R.string.chain_add_step)}")
                        }
                        if (atMax) {
                            Text(
                                text = stringResource(R.string.chain_max_steps_reached),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = viewModel::startNewChain,
                            enabled = !state.isStarting,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.chain_start))
                        }
                    }
                }
            }
        } else {
            // Runner Mode
            val run = state.activeRunState!!
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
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
                                Text(
                                    text = run.templateNameSnapshot,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                StatusChip(
                                    label = run.status.name,
                                    tone = when (run.status) {
                                        TaskChainRunStatus.COMPLETED -> StatusTone.SUCCESS
                                        TaskChainRunStatus.RUNNING, TaskChainRunStatus.PENDING -> StatusTone.INFO
                                        TaskChainRunStatus.AWAITING_TRUNCATION_APPROVAL,
                                        TaskChainRunStatus.PAUSED,
                                        TaskChainRunStatus.INTERRUPTED -> StatusTone.WARNING
                                        TaskChainRunStatus.FAILED -> StatusTone.ERROR
                                        TaskChainRunStatus.CANCELED -> StatusTone.NEUTRAL
                                    }
                                )
                            }
                            Text(
                                text = "Batas handoff: ${run.maxHandoffChars} karakter · Langkah aktif: ${run.currentStepIndex + 1}/${run.steps.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (state.isPauseDeferred) {
                                Text(
                                    text = stringResource(R.string.chain_pause_deferred),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            state.statusNotice?.let {
                                Text(
                                    text = it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (run.status == TaskChainRunStatus.RUNNING) {
                                    OutlinedButton(onClick = viewModel::requestPause) {
                                        Text(stringResource(R.string.action_pause))
                                    }
                                }
                                if (run.status == TaskChainRunStatus.PENDING) {
                                    Button(onClick = viewModel::startExistingChain) {
                                        Text(stringResource(R.string.chain_start))
                                    }
                                }
                                val canResumeInterrupted = run.status == TaskChainRunStatus.INTERRUPTED &&
                                    run.steps.getOrNull(run.currentStepIndex)?.status == TaskChainStepStatus.PENDING
                                if (run.status == TaskChainRunStatus.PAUSED || canResumeInterrupted) {
                                    Button(onClick = viewModel::resumeChain) {
                                        Text(stringResource(R.string.action_resume))
                                    }
                                }
                                if (run.status == TaskChainRunStatus.AWAITING_TRUNCATION_APPROVAL) {
                                    Button(onClick = viewModel::approveTruncation) {
                                        Text(stringResource(R.string.chain_truncation_approve))
                                    }
                                    OutlinedButton(onClick = viewModel::rejectTruncation) {
                                        Text(stringResource(R.string.chain_truncation_reject))
                                    }
                                }
                                if (run.status == TaskChainRunStatus.RUNNING ||
                                    run.status == TaskChainRunStatus.PAUSED ||
                                    run.status == TaskChainRunStatus.INTERRUPTED ||
                                    run.status == TaskChainRunStatus.AWAITING_TRUNCATION_APPROVAL
                                ) {
                                    OutlinedButton(onClick = viewModel::cancelChain) {
                                        Text(
                                            stringResource(R.string.action_cancel),
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    state.errorMessage?.let { msg ->
                        ErrorBanner(
                            title = "Kesalahan TaskChain",
                            message = msg,
                            secondaryActionLabel = stringResource(R.string.action_close),
                            onSecondaryAction = viewModel::clearError
                        )
                    }
                }

                itemsIndexed(run.steps, key = { idx, _ -> "${run.runId.value}_$idx" }) { idx, step ->
                    val streamingOverride = if (idx == run.currentStepIndex && run.status == TaskChainRunStatus.RUNNING) {
                        state.activeStepStreamingText.takeIf { it.isNotBlank() }
                    } else null
                    StepRunnerCard(
                        index = idx,
                        step = step,
                        streamingText = streamingOverride,
                        onInspect = { viewModel.inspectStep(step) },
                        onRetry = { viewModel.retryStep(idx) }
                    )
                }
            }
        }
    }

    val run = state.activeRunState
    if (run != null && run.status == TaskChainRunStatus.AWAITING_TRUNCATION_APPROVAL) {
        val trunc = state.pendingTruncation
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.chain_truncation_title)) },
            text = {
                if (trunc != null) {
                    Text(
                        stringResource(
                            R.string.chain_truncation_msg,
                            run.currentStepIndex + 1,
                            trunc.originalLength,
                            trunc.maxAllowedChars,
                            trunc.droppedChars
                        )
                    )
                } else {
                    Text("Payload handoff melebihi batas ${run.maxHandoffChars} karakter. Konfirmasi pemotongan atau batalkan TaskChain.")
                }
            },
            confirmButton = {
                Button(onClick = viewModel::approveTruncation) {
                    Text(stringResource(R.string.chain_truncation_approve))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::rejectTruncation) {
                    Text(stringResource(R.string.chain_truncation_reject))
                }
            }
        )
    }

    state.inspectedStep?.let { step ->
        AlertDialog(
            onDismissRequest = { viewModel.inspectStep(null) },
            title = {
                Text("${stringResource(R.string.chain_handoff_inspector)} — Langkah ${step.definition.stepOrder + 1}")
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Agent: ${step.definition.agentNameSnapshot}", fontWeight = FontWeight.SemiBold)
                    Text("Input Payload:", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = step.inputPayload ?: "(belum dieksekusi)",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text("Output:", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = step.outputText ?: "(belum ada output)",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (step.wasTruncated) {
                        Text(
                            text = "Catatan: Output/handoff dipotong dengan persetujuan (${step.truncationApprovedByUser ?: "user"}).",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.inspectStep(null) }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DraftStepCard(
    index: Int,
    total: Int,
    draft: TaskChainDraftStep,
    availableAgents: List<id.musenexus.domain.model.AgentProfile>,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit,
    onSelectAgent: (id.musenexus.domain.model.AgentId) -> Unit,
    onInstructionChange: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedAgent = availableAgents.firstOrNull { it.id == draft.agentId }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Langkah ${index + 1}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Row {
                    IconButton(onClick = onMoveUp, enabled = index > 0) {
                        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "Naik")
                    }
                    IconButton(onClick = onMoveDown, enabled = index < total - 1) {
                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Turun")
                    }
                    IconButton(onClick = onRemove, enabled = total > 1) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete))
                    }
                }
            }

            ExposedDropdownMenuBox(
                expanded = expanded,
                onExpandedChange = { expanded = !expanded }
            ) {
                OutlinedTextField(
                    value = selectedAgent?.let { "${it.name} (${it.modelId.value})" } ?: "Pilih Agent",
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Agent") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                )
                ExposedDropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false }
                ) {
                    availableAgents.forEach { agent ->
                        DropdownMenuItem(
                            text = { Text("${agent.name} (${agent.modelId.value})") },
                            onClick = {
                                onSelectAgent(agent.id)
                                expanded = false
                            }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = draft.instructionTemplate,
                onValueChange = onInstructionChange,
                label = { Text("Instruksi (gunakan {{prev_output}} / {{initial_input}})") },
                minLines = 2,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun StepRunnerCard(
    index: Int,
    step: TaskChainStepState,
    streamingText: String?,
    onInspect: () -> Unit,
    onRetry: () -> Unit
) {
    val tone = when (step.status) {
        TaskChainStepStatus.SUCCEEDED -> StatusTone.SUCCESS
        TaskChainStepStatus.RUNNING -> StatusTone.INFO
        TaskChainStepStatus.AWAITING_TRUNCATION_APPROVAL,
        TaskChainStepStatus.INTERRUPTED,
        TaskChainStepStatus.BLOCKED -> StatusTone.WARNING
        TaskChainStepStatus.FAILED -> StatusTone.ERROR
        TaskChainStepStatus.PENDING, TaskChainStepStatus.CANCELED -> StatusTone.NEUTRAL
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
                        text = "${index + 1}. ${step.definition.agentNameSnapshot}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${step.definition.providerId.value} · ${step.definition.modelId.value}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusChip(label = step.status.name, tone = tone)
            }

            val bodyText = streamingText ?: step.outputText
            if (!bodyText.isNullOrBlank()) {
                LiteMarkdownText(markdown = bodyText)
            }

            step.error?.let { err ->
                ErrorBanner(
                    title = "Langkah gagal",
                    message = err.sanitizedMessage
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = onInspect) {
                    Icon(Icons.Filled.Info, contentDescription = null)
                    Text(" ${stringResource(R.string.chain_handoff_inspector)}")
                }
                if (step.status == TaskChainStepStatus.FAILED ||
                    step.status == TaskChainStepStatus.INTERRUPTED ||
                    step.status == TaskChainStepStatus.CANCELED
                ) {
                    Button(onClick = onRetry) {
                        Text(stringResource(R.string.chain_retry_step))
                    }
                }
            }
        }
    }
}
