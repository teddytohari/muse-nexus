package id.musenexus.app.ui.navigation

import android.net.Uri

/**
 * Typed route definitions covering all 12 approved MVP screens (SCR-01 .. SCR-12).
 */
object AppRoutes {
    // SCR-01
    const val ONBOARDING = "onboarding"

    // Bottom Tab 1: Chat (SCR-02, SCR-03)
    const val CHAT_LIST = "chat_list"
    const val CHAT_DETAIL = "chat_detail/{conversationId}"
    fun chatDetail(conversationId: String): String = "chat_detail/${Uri.encode(conversationId)}"

    // Bottom Tab 2: Multi-Run (SCR-04, SCR-05, SCR-06)
    const val MULTI_RUN_HUB = "multi_run_hub"
    const val BROADCAST = "broadcast?runId={runId}"
    fun broadcast(runId: String? = null): String =
        if (runId.isNullOrBlank()) "broadcast" else "broadcast?runId=${Uri.encode(runId)}"

    const val TASK_CHAIN = "task_chain?runId={runId}"
    fun taskChain(runId: String? = null): String =
        if (runId.isNullOrBlank()) "task_chain" else "task_chain?runId=${Uri.encode(runId)}"

    // Bottom Tab 3: Agents & Presets (SCR-07, SCR-08)
    const val AGENTS_PRESETS = "agents_presets"
    const val AGENT_EDITOR = "agent_editor?agentId={agentId}"
    fun agentEditor(agentId: String? = null): String =
        if (agentId.isNullOrBlank()) "agent_editor" else "agent_editor?agentId=${Uri.encode(agentId)}"

    // Bottom Tab 4: Settings & Providers (SCR-09, SCR-10, SCR-11, SCR-12)
    const val SETTINGS = "settings"
    const val PROVIDER_REGISTRY = "provider_registry"
    const val PROVIDER_EDITOR = "provider_editor?providerId={providerId}"
    fun providerEditor(providerId: String? = null): String =
        if (providerId.isNullOrBlank()) "provider_editor" else "provider_editor?providerId=${Uri.encode(providerId)}"

    const val ANALYTICS = "analytics"

    val topLevelTabRoutes: Set<String> = setOf(
        CHAT_LIST,
        MULTI_RUN_HUB,
        AGENTS_PRESETS,
        SETTINGS
    )
}
