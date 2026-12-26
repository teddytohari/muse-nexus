package id.musenexus.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.musenexus.app.BuildConfig
import id.musenexus.app.R
import id.musenexus.app.ui.components.ConfirmActionDialog
import id.musenexus.app.ui.components.ErrorBanner
import id.musenexus.app.ui.components.StatusChip
import id.musenexus.app.ui.components.StatusTone
import id.musenexus.data.export.ImportConflictStrategy
import id.musenexus.domain.model.LocalePreference
import id.musenexus.domain.model.ThemePreference
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenProviders: () -> Unit,
    onOpenAnalytics: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    var showClearLogsConfirm by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.settings_title)) })
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            state.statusNotice?.let { notice ->
                StatusChip(label = notice, tone = StatusTone.INFO)
            }
            state.errorMessage?.let { msg ->
                ErrorBanner(
                    title = "Peringatan",
                    message = msg,
                    secondaryActionLabel = stringResource(R.string.action_close),
                    onSecondaryAction = viewModel::clearNotices
                )
            }

            // Entry cards to SCR-09 Provider Registry and SCR-11 Local Analytics
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenProviders)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.settings_providers_card),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            stringResource(R.string.settings_providers_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenAnalytics)
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.settings_analytics_card),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            stringResource(R.string.settings_analytics_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            HorizontalDivider()

            // Theme
            Text(stringResource(R.string.settings_theme_label), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemePreference.entries.forEach { theme ->
                    FilterChip(
                        selected = state.preferences.preferredTheme == theme,
                        onClick = { viewModel.updateTheme(theme) },
                        label = { Text(theme.name) }
                    )
                }
            }

            // Locale
            Text(stringResource(R.string.settings_locale_label), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LocalePreference.entries.forEach { locale ->
                    FilterChip(
                        selected = state.preferences.preferredLocale == locale,
                        onClick = { viewModel.updateLocale(locale) },
                        label = {
                            Text(
                                when (locale) {
                                    LocalePreference.INDONESIAN -> "Indonesia"
                                    LocalePreference.ENGLISH -> "English"
                                    LocalePreference.SYSTEM -> "Sistem"
                                }
                            )
                        }
                    )
                }
            }

            // Default Concurrency
            Column {
                Text(
                    stringResource(R.string.settings_concurrency_label, state.preferences.defaultMaxConcurrency),
                    style = MaterialTheme.typography.titleSmall
                )
                Slider(
                    value = state.preferences.defaultMaxConcurrency.toFloat(),
                    onValueChange = { viewModel.updateDefaultConcurrency(it.roundToInt()) },
                    valueRange = 1f..3f,
                    steps = 1
                )
            }

            // Default Handoff Chars
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = state.handoffCharsText,
                    onValueChange = viewModel::onHandoffCharsInput,
                    label = { Text(stringResource(R.string.settings_handoff_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = viewModel::saveDefaultHandoffChars) {
                    Text(stringResource(R.string.action_save))
                }
            }

            // Redact debug logs toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.settings_redact_logs),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Switch(
                    checked = state.preferences.redactDebugLogs,
                    onCheckedChange = viewModel::updateRedactLogs
                )
            }

            HorizontalDivider()

            // Backup Export / Import (strictly non-secret)
            Button(
                onClick = viewModel::exportNonSecretJson,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.settings_export_btn))
            }

            OutlinedTextField(
                value = state.importInputText,
                onValueChange = viewModel::onImportInputChange,
                label = { Text(stringResource(R.string.settings_import_hint)) },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                onClick = viewModel::previewImport,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.settings_import_btn))
            }

            OutlinedButton(
                onClick = { showClearLogsConfirm = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    stringResource(R.string.settings_clear_logs_btn),
                    color = MaterialTheme.colorScheme.error
                )
            }

            HorizontalDivider()

            // About
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Settings, contentDescription = null)
                    Column {
                        Text(
                            stringResource(R.string.settings_about_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            stringResource(
                                R.string.settings_version_info,
                                BuildConfig.VERSION_NAME,
                                BuildConfig.VERSION_CODE
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    // Export Preview Dialog
    state.exportedJson?.let { json ->
        AlertDialog(
            onDismissRequest = viewModel::dismissExportPreview,
            title = { Text("JSON Backup (Non-Secret)") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "API key, credentialRef, token sesi, dan riwayat percakapan tidak disertakan.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(json.take(4000), style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(json))
                        viewModel.dismissExportPreview()
                    }
                ) {
                    Text(stringResource(R.string.action_copy))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissExportPreview) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }

    // Import Confirmation Dialog
    state.pendingImportPreview?.let { preview ->
        AlertDialog(
            onDismissRequest = viewModel::dismissImportPreview,
            title = { Text(stringResource(R.string.settings_import_preview_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Schema v${preview.schemaVersion}")
                    Text("• Provider: ${preview.providersCount}")
                    Text("• Agent: ${preview.agentsCount}")
                    Text("• Preset: ${preview.presetsCount}")
                    Text("• Template Chain: ${preview.templatesCount}")
                    Text(
                        "Default aman: data yang sudah ada dipertahankan (SKIP_EXISTING). Memilih \"Timpa\" akan menghapus tautan API key (credentialRef) dan cache model pada provider yang ditimpa.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = { viewModel.confirmImport(ImportConflictStrategy.REPLACE_EXISTING) }
                    ) {
                        Text("Timpa")
                    }
                    Button(
                        onClick = { viewModel.confirmImport(ImportConflictStrategy.SKIP_EXISTING) }
                    ) {
                        Text(stringResource(R.string.action_confirm))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissImportPreview) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showClearLogsConfirm) {
        ConfirmActionDialog(
            title = stringResource(R.string.settings_clear_logs_btn),
            message = "Log event lebih dari 30 hari akan dihapus permanen.",
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                showClearLogsConfirm = false
                viewModel.clearOldEventLogs(30)
            },
            onDismiss = { showClearLogsConfirm = false }
        )
    }
}
