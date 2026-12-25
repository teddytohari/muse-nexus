package id.musenexus.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import id.musenexus.domain.model.AppPreferences
import id.musenexus.domain.model.LocalePreference
import id.musenexus.domain.model.ThemePreference
import id.musenexus.domain.repository.AppPreferencesRepository
import id.musenexus.domain.resource.ResourceBudgetConfig
import id.musenexus.domain.taskchain.TaskChainConstants
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

/**
 * Lightweight non-secret preferences repository backed by Jetpack DataStore.
 * Never stores API keys, credentials, or session tokens.
 */
class DataStoreAppPreferencesRepository(
    private val dataStore: DataStore<Preferences>
) : AppPreferencesRepository {

    override val preferences: Flow<AppPreferences> = dataStore.data
        .catch { cause ->
            if (cause is IOException) {
                emit(emptyPreferences())
            } else {
                throw cause
            }
        }
        .map { prefs -> prefs.toAppPreferences() }

    override suspend fun update(transform: (AppPreferences) -> AppPreferences) {
        dataStore.edit { mutablePrefs ->
            val current = mutablePrefs.toAppPreferences()
            val updated = transform(current)
            mutablePrefs[KEY_DEFAULT_MAX_CONCURRENCY] = updated.defaultMaxConcurrency
            mutablePrefs[KEY_PREFERRED_THEME] = updated.preferredTheme.name
            mutablePrefs[KEY_PREFERRED_LOCALE] = updated.preferredLocale.name
            mutablePrefs[KEY_REDACT_DEBUG_LOGS] = updated.redactDebugLogs
            mutablePrefs[KEY_DEFAULT_MAX_HANDOFF_CHARS] = updated.defaultMaxHandoffChars
            mutablePrefs[KEY_HAS_COMPLETED_ONBOARDING] = updated.hasCompletedOnboarding
        }
    }

    private fun Preferences.toAppPreferences(): AppPreferences {
        val rawConcurrency = this[KEY_DEFAULT_MAX_CONCURRENCY] ?: ResourceBudgetConfig.DEFAULT_CONCURRENCY
        val safeConcurrency = rawConcurrency.coerceIn(
            ResourceBudgetConfig.MIN_CONCURRENCY,
            ResourceBudgetConfig.MAX_CONCURRENCY
        )
        val theme = this[KEY_PREFERRED_THEME]
            ?.let { name -> ThemePreference.entries.firstOrNull { it.name == name } }
            ?: ThemePreference.SYSTEM
        val locale = this[KEY_PREFERRED_LOCALE]
            ?.let { name -> LocalePreference.entries.firstOrNull { it.name == name } }
            ?: LocalePreference.INDONESIAN
        val rawHandoff = this[KEY_DEFAULT_MAX_HANDOFF_CHARS] ?: TaskChainConstants.DEFAULT_MAX_HANDOFF_CHARS
        val safeHandoff = rawHandoff.coerceAtLeast(1)

        return AppPreferences(
            defaultMaxConcurrency = safeConcurrency,
            preferredTheme = theme,
            preferredLocale = locale,
            redactDebugLogs = this[KEY_REDACT_DEBUG_LOGS] ?: true,
            defaultMaxHandoffChars = safeHandoff,
            hasCompletedOnboarding = this[KEY_HAS_COMPLETED_ONBOARDING] ?: false
        )
    }

    companion object {
        val KEY_DEFAULT_MAX_CONCURRENCY = intPreferencesKey("default_max_concurrency")
        val KEY_PREFERRED_THEME = stringPreferencesKey("preferred_theme")
        val KEY_PREFERRED_LOCALE = stringPreferencesKey("preferred_locale")
        val KEY_REDACT_DEBUG_LOGS = booleanPreferencesKey("redact_debug_logs")
        val KEY_DEFAULT_MAX_HANDOFF_CHARS = intPreferencesKey("default_max_handoff_chars")
        val KEY_HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
    }
}
