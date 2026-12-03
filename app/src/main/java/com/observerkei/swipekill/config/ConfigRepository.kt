package com.observerkei.swipekill.config

import android.content.Context
import com.observerkei.swipekill.core.KillStatsStore
import com.observerkei.swipekill.util.Logger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

class ConfigRepository(context: Context) {

    private val appContext = context.applicationContext
    private val store = ConfigStore(appContext)
    private val _config = MutableStateFlow(store.read())
    val config: StateFlow<ModuleConfig> = _config.asStateFlow()

    private val _needsApply = MutableStateFlow(store.isDraftDifferentFromApplied())
    val needsApply: StateFlow<Boolean> = _needsApply.asStateFlow()

    fun loadConfig(): ModuleConfig {
        val current = store.read()
        _config.value = current
        _needsApply.value = store.isDraftDifferentFromApplied()
        return current
    }

    /**
     * Pull-to-refresh: the hook side wins.
     * The hook always runs the last Apply snapshot, so that snapshot overwrites
     * the APK-side draft. Draft and applied end up identical (needsApply = false).
     * Kill counts stay in memory (updated by hook notifies); also merge
     * last Apply count snapshot if present (does not mark needsApply).
     */
    fun pullAppliedIntoDraft(): ModuleConfig {
        val hadApplied = store.hasApplied()
        val applied = store.readApplied()
        // Overwrite the APK-side draft with what the hook is using
        store.write(applied)
        // Nothing applied yet: the draft is what the hook sees, so mark it as applied
        if (!hadApplied) {
            store.applyToHook(applied, readAppliedCountsFromPrefs())
        }
        val synced = store.read()
        // Ask the hook for its latest kill counts; they arrive through KillStatsProvider
        HookSync.request(appContext)
        _config.value = synced
        _needsApply.value = store.isDraftDifferentFromApplied()
        // Merge applied count snapshot into UI memory (hook live counts may already be higher)
        val snapshot = readAppliedCountsFromPrefs()
        if (snapshot.isNotEmpty()) {
            val merged = KillStatsStore.getAll().toMutableMap()
            snapshot.forEach { (k, v) ->
                merged[k] = maxOf(merged[k] ?: 0, v)
            }
            KillStatsStore.replaceAll(merged)
        }
        Logger.info(
            "ConfigUI",
            "Refresh pulled hook config mode=${synced.workMode} " +
                "selected=${synced.selectedPackages.size} logging=${synced.loggingEnabled}"
        )
        return synced
    }

    private fun readAppliedCountsFromPrefs(): Map<String, Int> {
        return try {
            val prefs = appContext.getSharedPreferences(ConfigStore.PREFS_NAME, Context.MODE_PRIVATE)
            val json = prefs.getString("applied_kill_counts", null) ?: return emptyMap()
            val obj = JSONObject(json)
            val map = mutableMapOf<String, Int>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optInt(k, 0)
                if (v > 0) map[k] = v
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun saveConfig(config: ModuleConfig): ModuleConfig {
        val saved = store.write(config)
        _config.value = saved
        _needsApply.value = store.isDraftDifferentFromApplied()
        return saved
    }

    fun updateWorkMode(mode: ModuleConfig.WorkMode): ModuleConfig {
        return saveConfig(_config.value.copy(workMode = mode))
    }

    fun updateLoggingEnabled(enabled: Boolean): ModuleConfig {
        return saveConfig(_config.value.copy(loggingEnabled = enabled))
    }

    fun updateSelectedPackages(packages: Set<String>): ModuleConfig {
        return saveConfig(_config.value.copy(selectedPackages = packages))
    }

    fun getAppliedSelected(): Set<String> = store.readApplied().selectedPackages

    fun applyToHook(config: ModuleConfig = _config.value): Boolean {
        val counts = KillStatsStore.getAll()
        Logger.info(
            "ConfigUI",
            "Apply push mode=${config.workMode} selected=${config.selectedPackages} counts=${counts.size}"
        )
        val ok = store.applyToHook(config, counts)
        if (ok) {
            _config.value = store.read()
            _needsApply.value = false
            HookSync.request(appContext)
            Logger.info("ConfigUI", "Apply push OK")
        } else {
            Logger.error("ConfigUI", "Apply push FAILED")
        }
        return ok
    }
}
