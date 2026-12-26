package id.musenexus.app.ui.providers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import id.musenexus.app.R
import id.musenexus.app.ui.components.ConfirmActionDialog
import id.musenexus.app.ui.components.ErrorBanner
import id.musenexus.app.ui.components.LoadingState
import id.musenexus.app.ui.components.StatusChip
import id.musenexus.app.ui.components.StatusTone
import id.musenexus.domain.provider.AdapterType
import id.musenexus.domain.provider.CapabilityQualificationStatus

/**
 * SCR-10: Add/Edit Provider & Vault Key.
 * Security rule: API key text is held strictly inside transient `remember` (never `rememberSaveable`,
 * never ViewModel StateFlow, never SavedStateHandle) and cleared immediately on save or dispose.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProviderEditorScreen(
    uiState: ProviderEditorUiState,
    onBack: () -> Unit,
    onProviderIdChange: (String) -> Unit,
    onDisplayNameChange: (String) -> Unit,
    onAdapterTypeSelected: (AdapterType) -> Unit,
    onBaseUrlChange: (String) -> Unit,
    onSave: (CharArray?) -> Unit,
    onTestConnection: () -> Unit,
    onFetchModels: () -> Unit,
    onDeleteKey: () -> Unit,
    onDeleteProvider: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Strictly in-memory transient field (NOT rememberSaveable)
    var transientApiKey by remember { mutableStateOf("") }
    var showDeleteKeyDialog by remember { mutableStateOf(false) }
    var showDeleteProviderDialog by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            transientApiKey = ""
        }
    }

    LaunchedEffect(uiState.savedSuccessfully, uiState.deletedSuccessfully) {
        if (uiState.savedSuccessfully || uiState.deletedSuccessfully) {
            transientApiKey = ""
            onBack()
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (uiState.isEditingExisting) R.string.provider_editor_edit else R.string.provider_editor_new
                        )
                    )
                },
                navigationIcon = {
                    IconButton(onClick = {
                        transientApiKey = ""
                        onBack()
                    }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    if (uiState.isEditingExisting) {
                        IconButton(onClick = { showDeleteProviderDialog = true }) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.provider_delete_title)
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (uiState.isLoading) {
            LoadingState(modifier = Modifier.padding(innerPadding))
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.provider_privacy_notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }

            if (uiState.feedbackMessage != null) {
                if (uiState.feedbackIsError) {
                    ErrorBanner(
                        title = stringResource(R.string.providers_title),
                        message = uiState.feedbackMessage
                    )
                } else {
                    StatusChip(label = uiState.feedbackMessage, tone = StatusTone.SUCCESS)
                }
            }

            Text(
                text = stringResource(R.string.provider_adapter_label),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(AdapterType.OPENAI, AdapterType.GEMINI).forEach { type ->
                    FilterChip(
                        selected = uiState.adapterType == type,
                        onClick = { if (!uiState.isEditingExisting) onAdapterTypeSelected(type) },
                        enabled = !uiState.isEditingExisting,
                        label = { Text(if (type == AdapterType.OPENAI) "OpenAI GPT" else "Google Gemini") }
                    )
                }
            }

            OutlinedTextField(
                value = uiState.providerId,
                onValueChange = onProviderIdChange,
                enabled = !uiState.isEditingExisting,
                label = { Text(stringResource(R.string.provider_id_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = uiState.displayName,
                onValueChange = onDisplayNameChange,
                label = { Text(stringResource(R.string.provider_name_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = uiState.baseUrl,
                onValueChange = onBaseUrlChange,
                label = { Text(stringResource(R.string.provider_baseurl_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                text = if (uiState.maskedFingerprint != null) {
                    stringResource(R.string.provider_apikey_stored, uiState.maskedFingerprint)
                } else {
                    stringResource(R.string.provider_apikey_missing)
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = transientApiKey,
                onValueChange = { transientApiKey = it },
                label = { Text(stringResource(R.string.provider_apikey_label)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false
                ),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                StatusChip(
                    label = when (uiState.qualificationStatus) {
                        CapabilityQualificationStatus.VERIFIED_LIVE -> stringResource(R.string.providers_status_verified_live)
                        else -> stringResource(R.string.providers_status_live_not_run)
                    },
                    tone = if (uiState.qualificationStatus == CapabilityQualificationStatus.VERIFIED_LIVE) {
                        StatusTone.SUCCESS
                    } else {
                        StatusTone.NEUTRAL
                    }
                )
            }

            Button(
                onClick = {
                    val chars = if (transientApiKey.isNotBlank()) transientApiKey.trim().toCharArray() else null
                    transientApiKey = ""
                    onSave(chars)
                },
                enabled = !uiState.isSaving,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                if (uiState.isSaving) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Text(stringResource(R.string.action_save))
                }
            }

            if (uiState.isEditingExisting) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = onTestConnection,
                        enabled = !uiState.isTesting,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (uiState.isTesting) stringResource(R.string.state_loading)
                            else stringResource(R.string.provider_test_connection)
                        )
                    }
                    OutlinedButton(
                        onClick = onFetchModels,
                        enabled = !uiState.isFetchingModels,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (uiState.isFetchingModels) stringResource(R.string.state_loading)
                            else stringResource(R.string.provider_fetch_models)
                        )
                    }
                }

                if (uiState.maskedFingerprint != null) {
                    OutlinedButton(
                        onClick = { showDeleteKeyDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.provider_delete_key),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                if (uiState.cachedModels.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.provider_models_heading, uiState.cachedModels.size),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        uiState.cachedModels.take(30).forEach { model ->
                            StatusChip(label = model.id.value, tone = StatusTone.INFO)
                        }
                    }
                }
            }
        }
    }

    if (showDeleteKeyDialog) {
        ConfirmActionDialog(
            title = stringResource(R.string.provider_delete_key_title),
            message = stringResource(R.string.provider_delete_key_msg),
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                showDeleteKeyDialog = false
                onDeleteKey()
            },
            onDismiss = { showDeleteKeyDialog = false }
        )
    }

    if (showDeleteProviderDialog) {
        ConfirmActionDialog(
            title = stringResource(R.string.provider_delete_title),
            message = stringResource(R.string.provider_delete_msg),
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                showDeleteProviderDialog = false
                onDeleteProvider()
            },
            onDismiss = { showDeleteProviderDialog = false }
        )
    }
}
