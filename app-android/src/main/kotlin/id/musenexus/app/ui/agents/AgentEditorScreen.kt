package id.musenexus.app.ui.agents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.musenexus.app.R
import id.musenexus.app.ui.components.ConfirmActionDialog
import id.musenexus.app.ui.components.ErrorBanner
import id.musenexus.app.ui.components.LoadingState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AgentEditorScreen(
    viewModel: AgentEditorViewModel,
    onNavigateBack: () -> Unit,
    onOpenProviders: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var providerMenuExpanded by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (state.isEditingExisting) R.string.agent_editor_edit else R.string.agent_editor_new
                        )
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (state.isEditingExisting) {
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.action_delete),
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
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (state.availableProviders.isEmpty()) {
                    ErrorBanner(
                        title = "Belum ada Provider",
                        message = stringResource(R.string.chat_missing_provider),
                        primaryActionLabel = stringResource(R.string.chat_open_providers),
                        onPrimaryAction = onOpenProviders
                    )
                }

                state.errorMessage?.let { msg ->
                    ErrorBanner(
                        title = "Validasi gagal",
                        message = msg
                    )
                }

                OutlinedTextField(
                    value = state.name,
                    onValueChange = viewModel::onNameChange,
                    label = { Text(stringResource(R.string.agent_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = state.roleDescription,
                    onValueChange = viewModel::onRoleChange,
                    label = { Text(stringResource(R.string.agent_role_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                ExposedDropdownMenuBox(
                    expanded = providerMenuExpanded,
                    onExpandedChange = {
                        if (state.availableProviders.isNotEmpty()) {
                            providerMenuExpanded = !providerMenuExpanded
                        }
                    }
                ) {
                    val selectedProviderName = state.availableProviders
                        .firstOrNull { it.id.value == state.selectedProviderId }
                        ?.displayName
                        ?: state.selectedProviderId
                    OutlinedTextField(
                        value = selectedProviderName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.agent_provider_label)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = providerMenuExpanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    )
                    ExposedDropdownMenu(
                        expanded = providerMenuExpanded,
                        onDismissRequest = { providerMenuExpanded = false }
                    ) {
                        state.availableProviders.forEach { provider ->
                            DropdownMenuItem(
                                text = { Text("${provider.displayName} (${provider.id.value})") },
                                onClick = {
                                    viewModel.onProviderSelected(provider.id.value)
                                    providerMenuExpanded = false
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = state.modelId,
                    onValueChange = viewModel::onModelIdChange,
                    label = { Text(stringResource(R.string.agent_model_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (state.availableModels.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        state.availableModels.take(12).forEach { model ->
                            FilterChip(
                                selected = state.modelId == model.id.value,
                                onClick = { viewModel.onModelIdChange(model.id.value) },
                                label = { Text(model.id.value) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = state.systemPrompt,
                    onValueChange = viewModel::onSystemPromptChange,
                    label = { Text(stringResource(R.string.agent_system_prompt_label)) },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = state.temperatureText,
                    onValueChange = viewModel::onTemperatureChange,
                    enabled = state.supportsTemperature,
                    label = { Text(stringResource(R.string.agent_temperature_label)) },
                    supportingText = if (!state.supportsTemperature) {
                        { Text(stringResource(R.string.agent_temperature_unsupported)) }
                    } else null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = state.maxOutputTokensText,
                    onValueChange = viewModel::onMaxOutputTokensChange,
                    label = { Text(stringResource(R.string.agent_max_tokens_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = { viewModel.save(onSaved = onNavigateBack) },
                    enabled = !state.isSaving && state.availableProviders.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.action_save))
                }

                if (state.isEditingExisting) {
                    OutlinedButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            stringResource(R.string.action_delete),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }

    if (showDeleteConfirm) {
        ConfirmActionDialog(
            title = stringResource(R.string.agent_delete_title),
            message = stringResource(R.string.agent_delete_msg),
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                showDeleteConfirm = false
                viewModel.delete(onDeleted = onNavigateBack)
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }
}
