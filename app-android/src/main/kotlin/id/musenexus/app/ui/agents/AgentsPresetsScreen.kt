package id.musenexus.app.ui.agents

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import id.musenexus.domain.model.AgentProfile
import id.musenexus.domain.model.PromptPreset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentsPresetsScreen(
    viewModel: AgentsPresetsViewModel,
    onCreateAgent: () -> Unit,
    onEditAgent: (String) -> Unit,
    onOpenChat: (String) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedTab by remember { mutableIntStateOf(0) }
    var agentPendingDelete by remember { mutableStateOf<AgentProfile?>(null) }
    var presetPendingDelete by remember { mutableStateOf<PromptPreset?>(null) }
    var editingPreset by remember { mutableStateOf<PromptPreset?>(null) }
    var showPresetEditor by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.agents_title)) }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    if (selectedTab == 0) {
                        onCreateAgent()
                    } else {
                        editingPreset = null
                        showPresetEditor = true
                    }
                }
            ) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.action_add))
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text(stringResource(R.string.agents_tab_agents)) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text(stringResource(R.string.agents_tab_presets)) }
                )
            }

            state.errorMessage?.let { msg ->
                ErrorBanner(
                    title = "Peringatan",
                    message = msg,
                    modifier = Modifier.padding(16.dp),
                    secondaryActionLabel = stringResource(R.string.action_close),
                    onSecondaryAction = viewModel::clearError
                )
            }

            if (state.isLoading) {
                LoadingState()
            } else if (selectedTab == 0) {
                if (state.agents.isEmpty()) {
                    EmptyState(
                        title = stringResource(R.string.agents_empty_title),
                        description = stringResource(R.string.agents_empty_desc),
                        actionLabel = stringResource(R.string.agent_editor_new),
                        onAction = onCreateAgent
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(state.agents, key = { it.agent.id.value }) { item ->
                            AgentCard(
                                item = item,
                                onEdit = { onEditAgent(item.agent.id.value) },
                                onDuplicate = { viewModel.duplicateAgent(item.agent) },
                                onDelete = { agentPendingDelete = item.agent },
                                onTestInChat = {
                                    viewModel.createTestConversation(item.agent, onOpenChat)
                                }
                            )
                        }
                    }
                }
            } else {
                if (state.presets.isEmpty()) {
                    EmptyState(
                        title = stringResource(R.string.presets_empty_title),
                        description = stringResource(R.string.presets_empty_desc),
                        actionLabel = stringResource(R.string.action_add),
                        onAction = {
                            editingPreset = null
                            showPresetEditor = true
                        }
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(state.presets, key = { it.id }) { preset ->
                            PresetCard(
                                preset = preset,
                                onEdit = {
                                    editingPreset = preset
                                    showPresetEditor = true
                                },
                                onDelete = { presetPendingDelete = preset }
                            )
                        }
                    }
                }
            }
        }
    }

    agentPendingDelete?.let { agent ->
        ConfirmActionDialog(
            title = stringResource(R.string.agent_delete_title),
            message = "${agent.name}\n\n${stringResource(R.string.agent_delete_msg)}",
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                viewModel.deleteAgent(agent.id)
                agentPendingDelete = null
            },
            onDismiss = { agentPendingDelete = null }
        )
    }

    presetPendingDelete?.let { preset ->
        ConfirmActionDialog(
            title = "Hapus Prompt Preset?",
            message = "Preset \"${preset.title}\" akan dihapus permanen.",
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                viewModel.deletePreset(preset.id)
                presetPendingDelete = null
            },
            onDismiss = { presetPendingDelete = null }
        )
    }

    if (showPresetEditor) {
        PresetEditorDialog(
            initial = editingPreset,
            onSave = { title, category, body ->
                viewModel.savePreset(
                    existingId = editingPreset?.id,
                    title = title,
                    category = category,
                    bodyTemplate = body,
                    onSaved = {
                        showPresetEditor = false
                        editingPreset = null
                    }
                )
            },
            onDismiss = {
                showPresetEditor = false
                editingPreset = null
            }
        )
    }
}

@Composable
private fun AgentCard(
    item: AgentListItem,
    onEdit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onTestInChat: () -> Unit
) {
    val agent = item.agent
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = agent.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${item.providerName ?: agent.providerId.value} · ${agent.modelId.value}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.action_edit))
                }
            }
            if (agent.roleDescription.isNotBlank()) {
                Text(
                    text = agent.roleDescription,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(onClick = onTestInChat) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(
                        text = " ${stringResource(R.string.agents_test_in_chat)}",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                OutlinedButton(onClick = onDuplicate) {
                    Text(
                        text = stringResource(R.string.action_duplicate),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetCard(
    preset: PromptPreset,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = preset.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = preset.category,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.action_edit))
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
            Text(
                text = preset.bodyTemplate,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PresetEditorDialog(
    initial: PromptPreset?,
    onSave: (String, String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember(initial) { mutableStateOf(initial?.title.orEmpty()) }
    var category by remember(initial) { mutableStateOf(initial?.category ?: "Umum") }
    var body by remember(initial) { mutableStateOf(initial?.bodyTemplate.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.preset_editor_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Judul") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("Kategori") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Template Prompt") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
        },
        confirmButton = {
            Button(onClick = { onSave(title, category, body) }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
