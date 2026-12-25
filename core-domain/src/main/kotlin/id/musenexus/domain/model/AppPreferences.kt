package id.musenexus.domain.model

import id.musenexus.domain.resource.ResourceBudgetConfig
import id.musenexus.domain.taskchain.TaskChainConstants

enum class ThemePreference {
    SYSTEM,
    LIGHT,
    DARK
}

enum class LocalePreference {
    SYSTEM,
    INDONESIAN,
    ENGLISH
}

/**
 * Non-secret application preferences persisted in DataStore.
 */
data class AppPreferences(
    val defaultMaxConcurrency: Int = ResourceBudgetConfig.DEFAULT_CONCURRENCY,
    val preferredTheme: ThemePreference = ThemePreference.SYSTEM,
    val preferredLocale: LocalePreference = LocalePreference.INDONESIAN,
    val redactDebugLogs: Boolean = true,
    val defaultMaxHandoffChars: Int = TaskChainConstants.DEFAULT_MAX_HANDOFF_CHARS,
    val hasCompletedOnboarding: Boolean = false
) {
    init {
        require(defaultMaxConcurrency in ResourceBudgetConfig.MIN_CONCURRENCY..ResourceBudgetConfig.MAX_CONCURRENCY) {
            "defaultMaxConcurrency must be within ${ResourceBudgetConfig.MIN_CONCURRENCY}..${ResourceBudgetConfig.MAX_CONCURRENCY}"
        }
        require(defaultMaxHandoffChars >= 1) { "defaultMaxHandoffChars must be >= 1" }
    }
}
