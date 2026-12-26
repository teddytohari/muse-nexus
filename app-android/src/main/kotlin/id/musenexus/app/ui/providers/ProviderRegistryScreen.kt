package id.musenexus.app.ui.providers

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import id.musenexus.app.R
import id.musenexus.app.ui.components.CapabilityBadge
import id.musenexus.app.ui.components.EmptyState
import id.musenexus.app.ui.components.ErrorBanner
import id.musenexus.app.ui.components.LoadingState
import id.musenexus.app.ui.components.StatusChip
import id.musenexus.app.ui.components.StatusTone
import id.musenexus.domain.model.ProviderStatus
import id.musenexus.domain.provider.CapabilityQualificationStatus

/**
 * SCR-09: Provider & Capability Registry.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProviderRegistryScreen(
    uiState: ProviderRegistryUiState,
    onBack: () -> Unit,
    onAddProvider: () -> Unit,
    onEditProvider: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.providers_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAddProvider) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.provider_editor_new)
                )
            }
        }
    ) { innerPadding ->
        when {
            uiState.isLoading -> LoadingState(modifier = Modifier.padding(innerPadding))
            uiState.errorMessage != null -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp)
            ) {
                ErrorBanner(
                    title = stringResource(R.string.providers_title),
                    message = uiState.errorMessage
                )
            }
            uiState.items.isEmpty() -> EmptyState(
                title = stringResource(R.string.providers_empty_title),
                description = stringResource(R.string.providers_empty_desc),
                actionLabel = stringResource(R.string.provider_editor_new),
                onAction = onAddProvider,
                modifier = Modifier.padding(innerPadding)
            )
            else -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(uiState.items, key = { it.config.id.value }) { item ->
                    val cfg = item.config
                    val (statusLabel, statusTone) = when {
                        cfg.needsApiKey -> stringResource(R.string.providers_status_needs_key) to StatusTone.WARNING
                        cfg.status == ProviderStatus.AUTH_INVALID -> stringResource(R.string.providers_status_auth_invalid) to StatusTone.ERROR
                        item.qualificationStatus == CapabilityQualificationStatus.VERIFIED_LIVE ->
                            stringResource(R.string.providers_status_verified_live) to StatusTone.SUCCESS
                        cfg.status == ProviderStatus.VERIFIED ->
                            stringResource(R.string.providers_status_live_not_run) to StatusTone.INFO
                        else -> stringResource(R.string.providers_status_unqualified) to StatusTone.NEUTRAL
                    }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onEditProvider(cfg.id.value) }
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = cfg.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "${cfg.adapterType.name} · ${cfg.baseUrl}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                StatusChip(label = statusLabel, tone = statusTone)
                            }

                            Text(
                                text = if (item.maskedFingerprint != null) {
                                    stringResource(R.string.provider_apikey_stored, item.maskedFingerprint)
                                } else {
                                    stringResource(R.string.provider_apikey_missing)
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CapabilityBadge("Stream", cfg.declaredCapabilities.supportsStreaming)
                                CapabilityBadge("Models", cfg.declaredCapabilities.supportsModelListing)
                                CapabilityBadge("Usage", cfg.declaredCapabilities.reportsUsageMetadata)
                                CapabilityBadge("Temp", cfg.declaredCapabilities.supportsTemperature)
                                CapabilityBadge(
                                    label = "Catalog: ${item.cachedModelsCount}",
                                    supported = item.cachedModelsCount > 0
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
