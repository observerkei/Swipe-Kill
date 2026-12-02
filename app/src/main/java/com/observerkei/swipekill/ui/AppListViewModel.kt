package com.observerkei.swipekill.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.observerkei.swipekill.config.ConfigRepository
import com.observerkei.swipekill.config.ModuleConfig
import com.observerkei.swipekill.core.SystemAppGuard
import com.observerkei.swipekill.data.AppInfo
import com.observerkei.swipekill.data.AppRepository
import com.observerkei.swipekill.util.Logger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Draft edits stay local until Apply.
 * List order only re-sorts after successful Apply (using applied selection).
 */
class AppListViewModel(application: Application) : AndroidViewModel(application) {

    private val appRepository = AppRepository(application)
    private val configRepository = ConfigRepository(application)

    private val _loadedApplications = MutableStateFlow<List<AppInfo>>(emptyList())
    private val _searchQuery = MutableStateFlow("")
    private val _isLoading = MutableStateFlow(false)

    /** Checkbox state (draft) — updates immediately, does not re-sort the list. */
    private val _draftSelected = MutableStateFlow(
        configRepository.config.value.selectedPackages
    )

    /** Selection used only for sorting (last successfully applied). */
    private val _sortSelected = MutableStateFlow(
        configRepository.getAppliedSelected()
    )

    /** Bumped after a pull-to-refresh so the list re-reads checkbox state. */
    private val _selectionRefresh = MutableStateFlow(0)

    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()
    val needsApply = configRepository.needsApply
    val config: StateFlow<ModuleConfig> = configRepository.config
    val selectionRefresh: StateFlow<Int> = _selectionRefresh.asStateFlow()

    val filteredApps: StateFlow<List<AppInfo>> = combine(
        _loadedApplications,
        _searchQuery,
        _sortSelected
    ) { apps, query, sortSelected ->
        filterAndSort(apps, query, sortSelected)
    }.let { flow ->
        val state = MutableStateFlow<List<AppInfo>>(emptyList())
        viewModelScope.launch { flow.collect { state.value = it } }
        state.asStateFlow()
    }

    init {
        // Pull the hook-side config once at start; afterwards only pull-to-refresh pulls
        refresh()
        // Keep draft in sync when repository loads
        viewModelScope.launch {
            configRepository.config.collect { cfg ->
                Logger.enabled = cfg.loggingEnabled
                // Do not override draft while user is editing (needsApply)
                if (!configRepository.needsApply.value) {
                    _draftSelected.value = cfg.selectedPackages
                }
            }
        }
    }

    fun isDraftSelected(packageName: String): Boolean =
        packageName in _draftSelected.value

    fun loadApplications() {
        viewModelScope.launch {
            _isLoading.value = true
            try {
                val manual = _draftSelected.value
                val apps = appRepository.loadInstalledApplications(manual)
                _loadedApplications.value = apps
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun refresh() {
        // Hook-side config overwrites the APK side; kill counts from in-memory mirror
        val applied = configRepository.pullAppliedIntoDraft()
        Logger.enabled = applied.loggingEnabled
        _draftSelected.value = applied.selectedPackages
        _sortSelected.value = applied.selectedPackages
        _selectionRefresh.value += 1
        loadApplications()
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setWorkMode(mode: ModuleConfig.WorkMode) {
        if (configRepository.config.value.workMode == mode) return
        configRepository.updateWorkMode(mode)
        Logger.info("ConfigUI", "Draft workMode=$mode (not applied yet)")
    }

    fun setLoggingEnabled(enabled: Boolean) {
        if (configRepository.config.value.loggingEnabled == enabled) return
        configRepository.updateLoggingEnabled(enabled)
        Logger.enabled = enabled
        Logger.info("ConfigUI", "Draft logging=$enabled (not applied yet)")
    }

    fun togglePackage(packageName: String) {
        if (SystemAppGuard.isSystemApplication(getApplication(), packageName)) return
        val next = _draftSelected.value.toMutableSet()
        if (!next.add(packageName)) next.remove(packageName)
        _draftSelected.value = next
        // Persist draft only — do not re-sort list
        configRepository.updateSelectedPackages(next)
        Logger.info(
            "ConfigUI",
            "Draft toggle package=$packageName selected=${packageName in next}"
        )
    }

    fun addManualPackage(packageName: String): Boolean {
        if (!com.observerkei.swipekill.config.ConfigCodec.isValidPackageName(packageName)) return false
        if (SystemAppGuard.isSystemApplication(getApplication(), packageName)) return false
        val next = _draftSelected.value.toMutableSet().apply { add(packageName) }
        _draftSelected.value = next
        configRepository.updateSelectedPackages(next)
        loadApplications()
        return true
    }

    fun currentConfig(): ModuleConfig =
        configRepository.config.value.copy(selectedPackages = _draftSelected.value)

    fun applyConfigToHook(): Boolean {
        val draft = currentConfig()
        Logger.info(
            "ConfigUI",
            "Apply → hook mode=${draft.workMode} selected=${draft.selectedPackages.size} ${draft.selectedPackages}"
        )
        val ok = configRepository.applyToHook(draft)
        if (ok) {
            _sortSelected.value = draft.selectedPackages
            _draftSelected.value = draft.selectedPackages
            // Re-sort list after successful apply
            _loadedApplications.value = _loadedApplications.value.toList()
            Logger.info("ConfigUI", "Apply succeeded, list will re-sort by selection")
        } else {
            Logger.error("ConfigUI", "Apply failed")
        }
        return ok
    }

    fun importConfig(config: ModuleConfig) {
        val app = getApplication<Application>()
        val cleaned = config.selectedPackages.filterNot {
            SystemAppGuard.isSystemApplication(app, it)
        }.toSet()
        val cleanedConfig = config.copy(selectedPackages = cleaned)
        configRepository.saveConfig(cleanedConfig)
        _draftSelected.value = cleaned
        loadApplications()
    }

    private fun filterAndSort(
        apps: List<AppInfo>,
        query: String,
        sortSelected: Set<String>
    ): List<AppInfo> {
        var list = apps
        if (query.isNotBlank()) {
            val q = query.lowercase()
            list = list.filter {
                it.applicationName.lowercase().contains(q) ||
                    it.packageName.lowercase().contains(q)
            }
        }
        // Selected (applied) first — only when sortSelected is the applied set
        return list.sortedWith(
            compareBy<AppInfo> { it.packageName !in sortSelected }
                .thenBy { it.applicationName.lowercase() }
                .thenBy { it.packageName }
        )
    }
}
