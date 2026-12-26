package id.musenexus.app.ui.chat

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
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import id.musenexus.app.R
import id.musenexus.app.ui.components.ConfirmActionDialog
import id.musenexus.app.ui.components.EmptyState
import id.musenexus.app.ui.components.ErrorBanner
import id.musenexus.app.ui.components.LoadingState
import id.musenexus.app.ui.components.StatusChip
import id.musenexus.app.ui.components.StatusTone
import id.musenexus.domain.model.AgentProfile
import id.musenexus.domain.model.ConversationId
import id.musenexus.domain.model.ExecutionRunStatus

/**
 * SCR-02: Chat List & Local Search.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatListScreen(
    uiState: ChatListUiState,
    onQueryChange: (String) -> Unit,
    onOpenConversation: (String) -> Unit,
    onCreateConversation: (AgentProfile) -> Unit,
    onDeleteConversation: (ConversationId) -> Unit,
    onNavigateToAgents: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showAgentPicker by remember { mutableStateOf(false) }
    var pendingDeleteId by remember { mutableStateOf<ConversationId?>(null) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.chat_list_title)) })
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAgentPicker = true }) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.chat_new_btn)
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            OutlinedTextField(
                value = uiState.query,
                onValueChange = onQueryChange,
                placeholder = { Text(stringResource(R.string.chat_search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )

            when {
                uiState.isLoading -> LoadingState()
                uiState.errorMessage != null -> ErrorBanner(
                    title = stringResource(R.string.chat_list_title),
                    message = uiState.errorMessage,
                    modifier = Modifier.padding(16.dp)
                )
                uiState.filteredItems.isEmpty() -> EmptyState(
                    title = stringResource(R.string.chat_empty_title),
                    description = stringResource(R.string.chat_empty_desc),
                    actionLabel = if (uiState.availableAgents.isNotEmpty()) {
                        stringResource(R.string.chat_new_btn)
                    } else {
                        stringResource(R.string.nav_agents)
                    },
                    onAction = {
                        if (uiState.availableAgents.isNotEmpty()) showAgentPicker = true
                        else onNavigateToAgents()
                    }
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(uiState.filteredItems, key = { it.conversation.id.value }) { item ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenConversation(item.conversation.id.value) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = item.conversation.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = listOfNotNull(item.agentName, item.providerName, item.modelId)
                                            .joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    item.lastRunStatus?.let { status ->
                                        val tone = when (status) {
                                            ExecutionRunStatus.SUCCEEDED -> StatusTone.SUCCESS
                                            ExecutionRunStatus.FAILED -> StatusTone.ERROR
                                            ExecutionRunStatus.INTERRUPTED,
                                            ExecutionRunStatus.CANCELED -> StatusTone.WARNING
                                            else -> StatusTone.INFO
                                        }
                                        StatusChip(label = status.name, tone = tone)
                                    }
                                }
                                IconButton(onClick = { pendingDeleteId = item.conversation.id }) {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = stringResource(R.string.action_delete)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAgentPicker) {
        AlertDialog(
            onDismissRequest = { showAgentPicker = false },
            title = { Text(stringResource(R.string.chat_pick_agent_title)) },
            text = {
                if (uiState.availableAgents.isEmpty()) {
                    Text(stringResource(R.string.chat_no_agent_notice))
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        uiState.availableAgents.forEach { agent ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showAgentPicker = false
                                        onCreateConversation(agent)
                                    }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(agent.name, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = "${agent.providerId.value} · ${agent.modelId.value}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                if (uiState.availableAgents.isEmpty()) {
                    TextButton(onClick = {
                        showAgentPicker = false
                        onNavigateToAgents()
                    }) {
                        Text(stringResource(R.string.nav_agents))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showAgentPicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    pendingDeleteId?.let { idToDelete ->
        ConfirmActionDialog(
            title = stringResource(R.string.chat_delete_title),
            message = stringResource(R.string.chat_delete_msg),
            confirmLabel = stringResource(R.string.action_delete),
            destructive = true,
            onConfirm = {
                pendingDeleteId = null
                onDeleteConversation(idToDelete)
            },
            onDismiss = { pendingDeleteId = null }
        )
    }
}
