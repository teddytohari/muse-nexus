package id.musenexus.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import id.musenexus.app.di.AppContainer
import id.musenexus.data.export.ImportConflictStrategy
import id.musenexus.data.export.ImportResult
import id.musenexus.data.export.ImportSummary
import id.musenexus.domain.model.AppPreferences
import id.musenexus.domain.model.ExecutionRun
import id.musenexus.domain.model.ExecutionRunStatus
import id.musenexus.domain.model.LocalePreference
import id.musenexus.domain.model.ThemePreference
import id.musenexus.domain.model.UsageSource
import id.musenexus.domain.repository.ExecutionEventRecord
import id.musenexus.domain.resource.ResourceBudgetConfig
import id.musenexus.domain.security.RedactionPolicy
import id.musenexus.domain.taskchain.TaskChainConstants
import java.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject

data class AnalyticsUiState(
    val isLoading: Boolean = true,
    val periodDays: Int = 7,
    val errorsOnly: Boolean = false,
    val allRuns: List<ExecutionRun> = emptyList(),
    val filteredRuns: List<ExecutionRun> = emptyList(),
    val totalRuns: Int = 0,
    val succeededRuns: Int = 0,
    val failedRuns: Int = 0,
    val interruptedRuns: Int = 0,
    val avgLatencyMs: Long? = null,
    val reportedTotalTokens: Long? = null,
    val unavailableTokensCount: Int = 0,
    val selectedRun: ExecutionRun? = null,
    val selectedRunEvents: List<ExecutionEventRecord> = emptyList(),
    val statusNotice: String? = null,
    val errorMessage: String? = null
)

class AnalyticsViewModel(
    private val container: AppContainer,
    private val clockNowMs: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {

    private val _uiState = MutableStateFlow(AnalyticsUiState())
    val uiState: StateFlow<AnalyticsUiState> = _uiState.asStateFlow()

    private var eventsJob: Job? = null

    init {
        observeRuns()
    }

    private fun observeRuns() {
        viewModelScope.launch {
            container.executionRunRepository.observeRecent(limit = 200)
                .catch { ex ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal memuat analitik lokal.")
                        )
                    }
                }
                .collect { runs ->
                    _uiState.update { state ->
                        computeMetrics(
                            state.copy(isLoading = false, allRuns = runs, errorMessage = null)
                        )
                    }
                }
        }
    }

    fun onPeriodSelected(days: Int) {
        val safeDays = if (days == 30) 30 else 7
        _uiState.update { computeMetrics(it.copy(periodDays = safeDays)) }
    }

    fun onErrorsOnlyToggle(errorsOnly: Boolean) {
        _uiState.update { computeMetrics(it.copy(errorsOnly = errorsOnly)) }
    }

    fun selectRun(run: ExecutionRun?) {
        eventsJob?.cancel()
        if (run == null) {
            _uiState.update { it.copy(selectedRun = null, selectedRunEvents = emptyList()) }
            return
        }
        _uiState.update { it.copy(selectedRun = run, selectedRunEvents = emptyList()) }
        eventsJob = viewModelScope.launch {
            container.executionRunRepository.observeEvents(run.id)
                .catch { /* Ignore transient read errors safely */ }
                .collect { events ->
                    _uiState.update { it.copy(selectedRunEvents = events) }
                }
        }
    }

    fun clearOldEventLogs(olderThanDays: Int = 30) {
        viewModelScope.launch {
            try {
                val cutoff = clockNowMs() - olderThanDays * MILLIS_PER_DAY
                val deleted = container.executionRunRepository.deleteEventsOlderThan(cutoff)
                _uiState.update {
                    it.copy(statusNotice = "$deleted log event (> $olderThanDays hari) telah dibersihkan.")
                }
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal membersihkan log."))
                }
            }
        }
    }

    fun clearNotices() {
        _uiState.update { it.copy(statusNotice = null, errorMessage = null) }
    }

    private fun computeMetrics(state: AnalyticsUiState): AnalyticsUiState {
        val cutoff = clockNowMs() - state.periodDays * MILLIS_PER_DAY
        val inPeriod = state.allRuns.filter { it.startedAtEpochMs >= cutoff }
        val succeeded = inPeriod.count { it.status == ExecutionRunStatus.SUCCEEDED }
        val failed = inPeriod.count { it.status == ExecutionRunStatus.FAILED }
        val interrupted = inPeriod.count { it.status == ExecutionRunStatus.INTERRUPTED }

        val latencies = inPeriod.mapNotNull { it.latencyMs }
        val avgLatency = if (latencies.isNotEmpty()) latencies.average().toLong() else null

        // Honest token counting: NEVER invent or estimate tokens when unavailable.
        val reported = inPeriod.filter {
            it.usage.source == UsageSource.REPORTED_BY_PROVIDER && it.usage.totalTokens != null
        }
        val reportedSum: Long? = if (reported.isNotEmpty()) {
            reported.sumOf { it.usage.totalTokens!!.toLong() }
        } else {
            null
        }
        val unavailableCount = inPeriod.size - reported.size

        val filtered = if (state.errorsOnly) {
            inPeriod.filter {
                it.status == ExecutionRunStatus.FAILED || it.status == ExecutionRunStatus.INTERRUPTED
            }
        } else {
            inPeriod
        }

        return state.copy(
            filteredRuns = filtered,
            totalRuns = inPeriod.size,
            succeededRuns = succeeded,
            failedRuns = failed,
            interruptedRuns = interrupted,
            avgLatencyMs = avgLatency,
            reportedTotalTokens = reportedSum,
            unavailableTokensCount = unavailableCount
        )
    }

    private companion object {
        const val MILLIS_PER_DAY = 86_400_000L
    }
}

data class ImportPreview(
    val rawJson: String,
    val providersCount: Int,
    val agentsCount: Int,
    val presetsCount: Int,
    val templatesCount: Int,
    val schemaVersion: Int
)

data class SettingsUiState(
    val preferences: AppPreferences = AppPreferences(),
    val handoffCharsText: String = TaskChainConstants.DEFAULT_MAX_HANDOFF_CHARS.toString(),
    val exportedJson: String? = null,
    val importInputText: String = "",
    val pendingImportPreview: ImportPreview? = null,
    val lastImportSummary: ImportSummary? = null,
    val statusNotice: String? = null,
    val errorMessage: String? = null
)

class SettingsViewModel(
    private val container: AppContainer,
    private val clockNowMs: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            container.appPreferencesRepository.preferences
                .catch { ex ->
                    _uiState.update {
                        it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal membaca preferensi."))
                    }
                }
                .collect { prefs ->
                    _uiState.update {
                        it.copy(
                            preferences = prefs,
                            handoffCharsText = prefs.defaultMaxHandoffChars.toString()
                        )
                    }
                }
        }
    }

    fun updateTheme(theme: ThemePreference) {
        updatePrefs { it.copy(preferredTheme = theme) }
    }

    fun updateLocale(locale: LocalePreference) {
        updatePrefs { it.copy(preferredLocale = locale) }
    }

    fun updateDefaultConcurrency(value: Int) {
        val bounded = value.coerceIn(ResourceBudgetConfig.MIN_CONCURRENCY, ResourceBudgetConfig.MAX_CONCURRENCY)
        viewModelScope.launch {
            container.appPreferencesRepository.update { it.copy(defaultMaxConcurrency = bounded) }
            container.resourceBudgetManager.updateConfig(ResourceBudgetConfig(userMaxConcurrency = bounded))
        }
    }

    fun onHandoffCharsInput(text: String) {
        _uiState.update { it.copy(handoffCharsText = text, errorMessage = null) }
    }

    fun saveDefaultHandoffChars() {
        val parsed = _uiState.value.handoffCharsText.trim().toIntOrNull()
        if (parsed == null || parsed < 500) {
            _uiState.update { it.copy(errorMessage = "Batas handoff default minimal 500 karakter.") }
            return
        }
        updatePrefs(successNotice = "Batas handoff disimpan ($parsed karakter).") {
            it.copy(defaultMaxHandoffChars = parsed)
        }
    }

    fun updateRedactLogs(enabled: Boolean) {
        updatePrefs { it.copy(redactDebugLogs = enabled) }
    }

    fun exportNonSecretJson() {
        viewModelScope.launch {
            try {
                val iso = Instant.ofEpochMilli(clockNowMs()).toString()
                val json = container.settingsBackupGateway.exportJson(iso)
                _uiState.update {
                    it.copy(
                        exportedJson = json,
                        statusNotice = "Export JSON non-secret siap. API key dan credentialRef TIDAK disertakan.",
                        errorMessage = null
                    )
                }
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal membuat export JSON."))
                }
            }
        }
    }

    fun dismissExportPreview() {
        _uiState.update { it.copy(exportedJson = null) }
    }

    fun onImportInputChange(raw: String) {
        _uiState.update { it.copy(importInputText = raw, errorMessage = null) }
    }

    fun previewImport() {
        val raw = _uiState.value.importInputText.trim()
        if (raw.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Tempel JSON konfigurasi terlebih dahulu.") }
            return
        }
        try {
            val obj = JSONObject(raw)
            val app = obj.optString("app", "")
            if (app != "muse-nexus") {
                _uiState.update { it.copy(errorMessage = "File bukan backup MUSE NEXUS yang valid (app='$app').") }
                return
            }
            val forbiddenKeys = listOf("apiKey", "api_key", "credentialRef", "secret", "password", "token")
            val foundForbidden = containsForbiddenKey(obj, forbiddenKeys)
            if (foundForbidden != null) {
                _uiState.update {
                    it.copy(errorMessage = "Import ditolak: ditemukan field rahasia '$foundForbidden'. Hapus secret sebelum import.")
                }
                return
            }
            val preview = ImportPreview(
                rawJson = raw,
                providersCount = obj.optJSONArray("providers")?.length() ?: 0,
                agentsCount = obj.optJSONArray("agents")?.length() ?: 0,
                presetsCount = obj.optJSONArray("presets")?.length() ?: 0,
                templatesCount = obj.optJSONArray("taskChainTemplates")?.length() ?: 0,
                schemaVersion = obj.optInt("schemaVersion", -1)
            )
            _uiState.update { it.copy(pendingImportPreview = preview, errorMessage = null) }
        } catch (ex: Exception) {
            _uiState.update {
                it.copy(errorMessage = "JSON tidak valid: ${RedactionPolicy.redact(ex.message ?: "format salah")}")
            }
        }
    }

    private fun containsForbiddenKey(element: Any?, forbidden: List<String>): String? {
        when (element) {
            is JSONObject -> {
                val keys = element.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (forbidden.any { it.equals(key, ignoreCase = true) }) {
                        return key
                    }
                    val nested = containsForbiddenKey(element.opt(key), forbidden)
                    if (nested != null) return nested
                }
            }
            is org.json.JSONArray -> {
                for (i in 0 until element.length()) {
                    val nested = containsForbiddenKey(element.opt(i), forbidden)
                    if (nested != null) return nested
                }
            }
        }
        return null
    }

    fun confirmImport(strategy: ImportConflictStrategy = ImportConflictStrategy.SKIP_EXISTING) {
        val preview = _uiState.value.pendingImportPreview ?: return
        viewModelScope.launch {
            try {
                when (val result = container.settingsBackupGateway.importJson(preview.rawJson, clockNowMs(), strategy)) {
                    is ImportResult.Success -> {
                        val s = result.summary
                        _uiState.update {
                            it.copy(
                                pendingImportPreview = null,
                                importInputText = "",
                                lastImportSummary = s,
                                statusNotice = "Import selesai: ${s.providersImported} provider, ${s.agentsImported} agent, ${s.presetsImported} preset, ${s.templatesImported} template ditambahkan.",
                                errorMessage = null
                            )
                        }
                    }
                    is ImportResult.Invalid -> {
                        _uiState.update {
                            it.copy(
                                pendingImportPreview = null,
                                errorMessage = "Import ditolak: ${RedactionPolicy.redact(result.reason)}"
                            )
                        }
                    }
                }
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(
                        pendingImportPreview = null,
                        errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal melakukan import.")
                    )
                }
            }
        }
    }

    fun dismissImportPreview() {
        _uiState.update { it.copy(pendingImportPreview = null) }
    }

    fun clearOldEventLogs(olderThanDays: Int = 30) {
        viewModelScope.launch {
            try {
                val cutoff = clockNowMs() - olderThanDays * 86_400_000L
                val deleted = container.executionRunRepository.deleteEventsOlderThan(cutoff)
                _uiState.update {
                    it.copy(statusNotice = "$deleted log event (> $olderThanDays hari) telah dihapus.", errorMessage = null)
                }
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal membersihkan log."))
                }
            }
        }
    }

    fun clearNotices() {
        _uiState.update { it.copy(statusNotice = null, errorMessage = null) }
    }

    private fun updatePrefs(
        successNotice: String? = null,
        transform: (AppPreferences) -> AppPreferences
    ) {
        viewModelScope.launch {
            try {
                container.appPreferencesRepository.update(transform)
                if (successNotice != null) {
                    _uiState.update { it.copy(statusNotice = successNotice, errorMessage = null) }
                }
            } catch (ex: Exception) {
                _uiState.update {
                    it.copy(errorMessage = RedactionPolicy.redact(ex.message ?: "Gagal memperbarui pengaturan."))
                }
            }
        }
    }
}
