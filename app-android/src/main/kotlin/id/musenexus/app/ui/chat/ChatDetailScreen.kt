package id.musenexus.app.ui.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import id.musenexus.app.R
import id.musenexus.app.ui.components.EmptyState
import id.musenexus.app.ui.components.ErrorBanner
import id.musenexus.app.ui.components.LiteMarkdownText
import id.musenexus.app.ui.components.LoadingState
import id.musenexus.app.ui.components.StatusChip
import id.musenexus.app.ui.components.StatusTone
import id.musenexus.domain.model.MessageRole
import id.musenexus.domain.model.MessageStatus
import id.musenexus.domain.model.UsageSource

/**
 * SCR-03: Chat Detail (Streaming, Stop, Retry, Model Picker, Preset Insert, Markdown Export).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatDetailScreen(
    uiState: ChatDetailUiState,
    onBack: () -> Unit,
    onSendMessage: (String) -> Unit,
    onStopGeneration: () -> Unit,
    onRetryLastFailed: () -> Unit,
    onSelectModel: (String) -> Unit,
    onOpenProviders: () -> Unit,
    onBuildMarkdownExport: () -> String,
    modifier: Modifier = Modifier
) {
    var inputText by remember { mutableStateOf("") }
    var showMenu by remember { mutableStateOf(false) }
    var showPresetPicker by remember { mutableStateOf(false) }
    var showModelPicker by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(uiState.messages.size, uiState.isStreaming) {
        if (uiState.messages.isNotEmpty()) {
            listState.scrollToItem(uiState.messages.lastIndex)
        }
    }

    Scaffold(
        modifier = modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = uiState.agent?.name ?: uiState.conversation?.title ?: stringResource(R.string.nav_chat),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1
                        )
                        val subtitle = listOfNotNull(
                            uiState.providerConfig?.displayName,
                            uiState.selectedModelId.ifBlank { null }
                        ).joinToString(" · ")
                        if (subtitle.isNotBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Menu")
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        if (uiState.availableModels.isNotEmpty()) {
                            DropdownMenuItem(
                                text = { Text("Pilih Model") },
                                onClick = {
                                    showMenu = false
                                    showModelPicker = true
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_export_md)) },
                            onClick = {
                                showMenu = false
                                clipboard.setText(AnnotatedString(onBuildMarkdownExport()))
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_open_providers)) },
                            onClick = {
                                showMenu = false
                                onOpenProviders()
                            }
                        )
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
        ) {
            if (uiState.providerMissingWarning) {
                ErrorBanner(
                    title = stringResource(R.string.providers_title),
                    message = stringResource(R.string.chat_missing_provider),
                    primaryActionLabel = stringResource(R.string.chat_open_providers),
                    onPrimaryAction = onOpenProviders,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            if (uiState.generalError != null) {
                ErrorBanner(
                    title = stringResource(R.string.chat_status_failed),
                    message = uiState.generalError,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            if (uiState.lastError != null) {
                ErrorBanner(
                    title = "${stringResource(R.string.chat_status_failed)} (${uiState.lastError.category.name})",
                    message = uiState.lastError.sanitizedMessage,
                    recoveryHint = uiState.lastError.recoveryHint,
                    primaryActionLabel = stringResource(R.string.action_retry),
                    onPrimaryAction = onRetryLastFailed,
                    secondaryActionLabel = stringResource(R.string.chat_open_providers),
                    onSecondaryAction = onOpenProviders,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            if (uiState.messages.isEmpty() && !uiState.isStreaming) {
                EmptyState(
                    title = uiState.agent?.name ?: stringResource(R.string.nav_chat),
                    description = stringResource(R.string.chat_empty_detail),
                    modifier = Modifier.weight(1f)
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(uiState.messages, key = { it.id.value }) { msg ->
                        val isUser = msg.role == MessageRole.USER
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isUser) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                modifier = Modifier.fillMaxWidth(0.9f)
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (isUser) "Anda" else (uiState.agent?.name ?: "Assistant"),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        when (msg.status) {
                                            MessageStatus.STREAMING,
                                            MessageStatus.PENDING -> StatusChip(
                                                label = stringResource(R.string.chat_streaming),
                                                tone = StatusTone.INFO
                                            )
                                            MessageStatus.PARTIAL_CANCELED -> StatusChip(
                                                label = stringResource(R.string.chat_partial_canceled),
                                                tone = StatusTone.WARNING
                                            )
                                            MessageStatus.PARTIAL_INTERRUPTED -> StatusChip(
                                                label = stringResource(R.string.chat_partial_interrupted),
                                                tone = StatusTone.WARNING
                                            )
                                            MessageStatus.FAILED -> StatusChip(
                                                label = stringResource(R.string.chat_status_failed),
                                                tone = StatusTone.ERROR
                                            )
                                            else -> Unit
                                        }
                                    }
                                    val displayContent = if (
                                        !isUser &&
                                        uiState.isStreaming &&
                                        msg.status in setOf(MessageStatus.PENDING, MessageStatus.STREAMING) &&
                                        uiState.streamingText.isNotEmpty()
                                    ) {
                                        uiState.streamingText
                                    } else {
                                        msg.content
                                    }
                                    if (isUser) {
                                        Text(displayContent, style = MaterialTheme.typography.bodyMedium)
                                    } else {
                                        LiteMarkdownText(displayContent.ifEmpty { "…" })
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Honest token usage row (NEVER fabricates numbers when UNAVAILABLE)
            val usageText = if (uiState.latestReportedUsage.source == UsageSource.REPORTED_BY_PROVIDER) {
                stringResource(
                    R.string.tokens_reported,
                    uiState.latestReportedUsage.totalTokens ?: 0,
                    uiState.latestReportedUsage.inputTokens ?: 0,
                    uiState.latestReportedUsage.outputTokens ?: 0
                )
            } else {
                stringResource(R.string.tokens_unavailable)
            }
            Text(
                text = usageText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (uiState.presets.isNotEmpty()) {
                    TextButton(onClick = { showPresetPicker = true }) {
                        Text(stringResource(R.string.chat_preset_btn))
                    }
                }
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = { Text(stringResource(R.string.chat_input_hint)) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp, max = 140.dp),
                    maxLines = 5
                )
                if (uiState.isStreaming) {
                    Button(
                        onClick = onStopGeneration,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_stop))
                    }
                } else {
                    IconButton(
                        onClick = {
                            val toSend = inputText
                            inputText = ""
                            onSendMessage(toSend)
                        },
                        enabled = inputText.isNotBlank() && !uiState.providerMissingWarning,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = stringResource(R.string.chat_send)
                        )
                    }
                }
            }
        }
    }

    if (showPresetPicker) {
        AlertDialog(
            onDismissRequest = { showPresetPicker = false },
            title = { Text(stringResource(R.string.chat_preset_btn)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    uiState.presets.forEach { preset ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    inputText = if (inputText.isBlank()) {
                                        preset.bodyTemplate
                                    } else {
                                        "$inputText\n${preset.bodyTemplate}"
                                    }
                                    showPresetPicker = false
                                }
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(preset.title, fontWeight = FontWeight.SemiBold)
                                Text(
                                    preset.category,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showPresetPicker = false }) {
                    Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }

    if (showModelPicker) {
        AlertDialog(
            onDismissRequest = { showModelPicker = false },
            title = { Text("Pilih Model") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    uiState.availableModels.forEach { model ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectModel(model.id.value)
                                    showModelPicker = false
                                }
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(model.displayName, fontWeight = FontWeight.SemiBold)
                                Text(
                                    model.id.value,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showModelPicker = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}
