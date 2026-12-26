package id.musenexus.app.ui.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import id.musenexus.app.R
import id.musenexus.app.di.AppContainer
import id.musenexus.app.di.viewModelFactory
import id.musenexus.app.ui.agents.AgentEditorScreen
import id.musenexus.app.ui.agents.AgentEditorViewModel
import id.musenexus.app.ui.agents.AgentsPresetsScreen
import id.musenexus.app.ui.agents.AgentsPresetsViewModel
import id.musenexus.app.ui.chat.ChatDetailScreen
import id.musenexus.app.ui.chat.ChatDetailViewModel
import id.musenexus.app.ui.chat.ChatListScreen
import id.musenexus.app.ui.chat.ChatListViewModel
import id.musenexus.app.ui.components.LoadingState
import id.musenexus.app.ui.components.OfflineBanner
import id.musenexus.app.ui.multirun.BroadcastScreen
import id.musenexus.app.ui.multirun.BroadcastViewModel
import id.musenexus.app.ui.multirun.MultiRunHubScreen
import id.musenexus.app.ui.multirun.MultiRunHubViewModel
import id.musenexus.app.ui.multirun.TaskChainScreen
import id.musenexus.app.ui.multirun.TaskChainViewModel
import id.musenexus.app.ui.onboarding.OnboardingScreen
import id.musenexus.app.ui.providers.ProviderEditorScreen
import id.musenexus.app.ui.providers.ProviderEditorViewModel
import id.musenexus.app.ui.providers.ProviderRegistryScreen
import id.musenexus.app.ui.providers.ProviderRegistryViewModel
import id.musenexus.app.ui.settings.AnalyticsScreen
import id.musenexus.app.ui.settings.AnalyticsViewModel
import id.musenexus.app.ui.settings.SettingsScreen
import id.musenexus.app.ui.settings.SettingsViewModel
import id.musenexus.domain.model.AppPreferences
import kotlinx.coroutines.launch

private data class BottomNavTab(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector
)

private val bottomNavTabs = listOf(
    BottomNavTab(AppRoutes.CHAT_LIST, R.string.nav_chat, Icons.Filled.Email),
    BottomNavTab(AppRoutes.MULTI_RUN_HUB, R.string.nav_multirun, Icons.Filled.PlayArrow),
    BottomNavTab(AppRoutes.AGENTS_PRESETS, R.string.nav_agents, Icons.Filled.Person),
    BottomNavTab(AppRoutes.SETTINGS, R.string.nav_settings, Icons.Filled.Settings)
)

@Composable
fun MuseNexusApp(
    container: AppContainer,
    preferences: AppPreferences?,
    modifier: Modifier = Modifier
) {
    if (preferences == null) {
        LoadingState(modifier = modifier.fillMaxSize())
        return
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val isOnline by container.connectivityMonitor.isOnline.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()

    val initialHasCompletedOnboarding = remember { preferences.hasCompletedOnboarding }
    val startDestination = if (initialHasCompletedOnboarding) {
        AppRoutes.CHAT_LIST
    } else {
        AppRoutes.ONBOARDING
    }

    val showBottomBar = currentRoute in AppRoutes.topLevelTabRoutes

    Scaffold(
        modifier = modifier.fillMaxSize(),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    bottomNavTabs.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(stringResource(tab.labelRes)) }
                        )
                    }
                }
            }
        }
    ) { outerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(outerPadding)
        ) {
            if (!isOnline && currentRoute != AppRoutes.ONBOARDING) {
                OfflineBanner()
            }

            NavHost(
                navController = navController,
                startDestination = startDestination,
                modifier = Modifier.weight(1f)
            ) {
                // SCR-01: Onboarding Quick Setup
                composable(AppRoutes.ONBOARDING) {
                    OnboardingScreen(
                        onAddFirstProvider = {
                            coroutineScope.launch {
                                container.appPreferencesRepository.update {
                                    it.copy(hasCompletedOnboarding = true)
                                }
                            }
                            navController.navigate(AppRoutes.CHAT_LIST) {
                                popUpTo(AppRoutes.ONBOARDING) { inclusive = true }
                            }
                            navController.navigate(AppRoutes.providerEditor(null))
                        },
                        onSkipOffline = {
                            coroutineScope.launch {
                                container.appPreferencesRepository.update {
                                    it.copy(hasCompletedOnboarding = true)
                                }
                            }
                            navController.navigate(AppRoutes.CHAT_LIST) {
                                popUpTo(AppRoutes.ONBOARDING) { inclusive = true }
                            }
                        }
                    )
                }

                // SCR-02: Chat List & Search
                composable(AppRoutes.CHAT_LIST) {
                    val vm: ChatListViewModel = viewModel(
                        factory = viewModelFactory { ChatListViewModel(container) }
                    )
                    val uiState by vm.uiState.collectAsStateWithLifecycle()
                    ChatListScreen(
                        uiState = uiState,
                        onQueryChange = vm::onQueryChange,
                        onOpenConversation = { id -> navController.navigate(AppRoutes.chatDetail(id)) },
                        onCreateConversation = { agent ->
                            vm.createConversation(agent) { convId ->
                                navController.navigate(AppRoutes.chatDetail(convId))
                            }
                        },
                        onDeleteConversation = vm::deleteConversation,
                        onNavigateToAgents = { navController.navigate(AppRoutes.AGENTS_PRESETS) }
                    )
                }

                // SCR-03: Chat Detail (Streaming)
                composable(
                    route = AppRoutes.CHAT_DETAIL,
                    arguments = listOf(navArgument("conversationId") { type = NavType.StringType })
                ) { entry ->
                    val convId = entry.arguments?.getString("conversationId").orEmpty()
                    val vm: ChatDetailViewModel = viewModel(
                        key = "chat_$convId",
                        factory = viewModelFactory { ChatDetailViewModel(container, convId) }
                    )
                    val uiState by vm.uiState.collectAsStateWithLifecycle()
                    ChatDetailScreen(
                        uiState = uiState,
                        onBack = { navController.popBackStack() },
                        onSendMessage = vm::sendMessage,
                        onStopGeneration = vm::stopGeneration,
                        onRetryLastFailed = vm::retryLastFailed,
                        onSelectModel = vm::selectModel,
                        onOpenProviders = { navController.navigate(AppRoutes.PROVIDER_REGISTRY) },
                        onBuildMarkdownExport = vm::buildMarkdownExport
                    )
                }

                // SCR-04: Multi-Run Hub
                composable(AppRoutes.MULTI_RUN_HUB) {
                    val vm: MultiRunHubViewModel = viewModel(
                        factory = viewModelFactory { MultiRunHubViewModel(container) }
                    )
                    MultiRunHubScreen(
                        viewModel = vm,
                        onOpenBroadcast = { runId -> navController.navigate(AppRoutes.broadcast(runId)) },
                        onOpenTaskChain = { runId -> navController.navigate(AppRoutes.taskChain(runId)) },
                        onOpenAnalytics = { navController.navigate(AppRoutes.ANALYTICS) }
                    )
                }

                // SCR-05: Broadcast
                composable(
                    route = AppRoutes.BROADCAST,
                    arguments = listOf(
                        navArgument("runId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        }
                    )
                ) { entry ->
                    val runId = entry.arguments?.getString("runId")
                    val vm: BroadcastViewModel = viewModel(
                        key = "broadcast_${runId ?: "new"}",
                        factory = viewModelFactory { BroadcastViewModel(container, runId) }
                    )
                    BroadcastScreen(
                        viewModel = vm,
                        onNavigateBack = { navController.popBackStack() },
                        onOpenAgents = { navController.navigate(AppRoutes.AGENTS_PRESETS) }
                    )
                }

                // SCR-06: TaskChain Builder & Runner
                composable(
                    route = AppRoutes.TASK_CHAIN,
                    arguments = listOf(
                        navArgument("runId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        }
                    )
                ) { entry ->
                    val runId = entry.arguments?.getString("runId")
                    val vm: TaskChainViewModel = viewModel(
                        key = "chain_${runId ?: "new"}",
                        factory = viewModelFactory { TaskChainViewModel(container, runId) }
                    )
                    TaskChainScreen(
                        viewModel = vm,
                        onNavigateBack = { navController.popBackStack() },
                        onOpenAgents = { navController.navigate(AppRoutes.AGENTS_PRESETS) }
                    )
                }

                // SCR-07: Agents & Presets
                composable(AppRoutes.AGENTS_PRESETS) {
                    val vm: AgentsPresetsViewModel = viewModel(
                        factory = viewModelFactory { AgentsPresetsViewModel(container) }
                    )
                    AgentsPresetsScreen(
                        viewModel = vm,
                        onCreateAgent = { navController.navigate(AppRoutes.agentEditor(null)) },
                        onEditAgent = { id -> navController.navigate(AppRoutes.agentEditor(id)) },
                        onOpenChat = { convId -> navController.navigate(AppRoutes.chatDetail(convId)) }
                    )
                }

                // SCR-08: Agent Editor
                composable(
                    route = AppRoutes.AGENT_EDITOR,
                    arguments = listOf(
                        navArgument("agentId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        }
                    )
                ) { entry ->
                    val agentId = entry.arguments?.getString("agentId")
                    val vm: AgentEditorViewModel = viewModel(
                        key = "agent_${agentId ?: "new"}",
                        factory = viewModelFactory { AgentEditorViewModel(container, agentId) }
                    )
                    AgentEditorScreen(
                        viewModel = vm,
                        onNavigateBack = { navController.popBackStack() },
                        onOpenProviders = { navController.navigate(AppRoutes.PROVIDER_REGISTRY) }
                    )
                }

                // SCR-09: Provider Registry
                composable(AppRoutes.PROVIDER_REGISTRY) {
                    val vm: ProviderRegistryViewModel = viewModel(
                        factory = viewModelFactory { ProviderRegistryViewModel(container) }
                    )
                    val uiState by vm.uiState.collectAsStateWithLifecycle()
                    ProviderRegistryScreen(
                        uiState = uiState,
                        onBack = { navController.popBackStack() },
                        onAddProvider = { navController.navigate(AppRoutes.providerEditor(null)) },
                        onEditProvider = { id -> navController.navigate(AppRoutes.providerEditor(id)) }
                    )
                }

                // SCR-10: Add/Edit Provider & Vault Key
                composable(
                    route = AppRoutes.PROVIDER_EDITOR,
                    arguments = listOf(
                        navArgument("providerId") {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        }
                    )
                ) { entry ->
                    val providerId = entry.arguments?.getString("providerId")
                    val vm: ProviderEditorViewModel = viewModel(
                        key = "provider_${providerId ?: "new"}",
                        factory = viewModelFactory { ProviderEditorViewModel(container, providerId) }
                    )
                    val uiState by vm.uiState.collectAsStateWithLifecycle()
                    ProviderEditorScreen(
                        uiState = uiState,
                        onBack = { navController.popBackStack() },
                        onProviderIdChange = vm::onProviderIdChange,
                        onDisplayNameChange = vm::onDisplayNameChange,
                        onAdapterTypeSelected = vm::onAdapterTypeSelected,
                        onBaseUrlChange = vm::onBaseUrlChange,
                        onSave = { keyChars -> vm.save(keyChars, navigateBackOnSuccess = false) },
                        onTestConnection = vm::testConnection,
                        onFetchModels = vm::fetchModels,
                        onDeleteKey = vm::deleteKey,
                        onDeleteProvider = vm::deleteProvider
                    )
                }

                // SCR-11: Local Analytics & Execution Log
                composable(AppRoutes.ANALYTICS) {
                    val vm: AnalyticsViewModel = viewModel(
                        factory = viewModelFactory { AnalyticsViewModel(container) }
                    )
                    AnalyticsScreen(
                        viewModel = vm,
                        onNavigateBack = { navController.popBackStack() }
                    )
                }

                // SCR-12: Settings & Backup
                composable(AppRoutes.SETTINGS) {
                    val vm: SettingsViewModel = viewModel(
                        factory = viewModelFactory { SettingsViewModel(container) }
                    )
                    SettingsScreen(
                        viewModel = vm,
                        onOpenProviders = { navController.navigate(AppRoutes.PROVIDER_REGISTRY) },
                        onOpenAnalytics = { navController.navigate(AppRoutes.ANALYTICS) }
                    )
                }
            }
        }
    }
}
