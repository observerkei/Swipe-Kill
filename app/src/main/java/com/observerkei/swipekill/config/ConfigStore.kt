package com.observerkei.swipekill.config

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.observerkei.swipekill.util.Logger
import java.util.concurrent.atomic.AtomicLong

class ConfigStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val version = AtomicLong(0)

    init {
        version.set(prefs.getLong(KEY_VERSION, 0L))
    }

    fun read(): ModuleConfig = readKeys(
        KEY_ENABLED, KEY_WORK_MODE, KEY_SELECTED_PACKAGES,
        KEY_KILL_DELAY, KEY_LOGGING, KEY_VERSION
    )

    fun readApplied(): ModuleConfig {
        if (!prefs.contains(KEY_APPLIED_VERSION)) {
            return read()
        }
        return readKeys(
            KEY_APPLIED_ENABLED, KEY_APPLIED_WORK_MODE, KEY_APPLIED_SELECTED,
            KEY_APPLIED_DELAY, KEY_APPLIED_LOGGING, KEY_APPLIED_VERSION
        )
    }

    fun write(config: ModuleConfig): ModuleConfig {
        val newVersion = version.incrementAndGet()
        val updated = config.copy(configVersion = newVersion)
        prefs.edit()
            .putBoolean(KEY_ENABLED, updated.enabled)
            .putString(KEY_WORK_MODE, updated.workMode.name)
            .putString(KEY_SELECTED_PACKAGES, gson.toJson(updated.selectedPackages))
            .putLong(KEY_KILL_DELAY, updated.killDelayMs)
            .putBoolean(KEY_LOGGING, updated.loggingEnabled)
            .putLong(KEY_VERSION, newVersion)
            .commit()
        return updated
    }

    fun applyToHook(config: ModuleConfig, killCounts: Map<String, Int> = emptyMap()): Boolean {
        return try {
            val newVersion = version.incrementAndGet()
            val updated = config.copy(configVersion = newVersion)
            val packagesJson = gson.toJson(updated.selectedPackages)
            val ok = prefs.edit()
                .putBoolean(KEY_ENABLED, updated.enabled)
                .putString(KEY_WORK_MODE, updated.workMode.name)
                .putString(KEY_SELECTED_PACKAGES, packagesJson)
                .putLong(KEY_KILL_DELAY, updated.killDelayMs)
                .putBoolean(KEY_LOGGING, updated.loggingEnabled)
                .putLong(KEY_VERSION, newVersion)
                .putBoolean(KEY_APPLIED_ENABLED, updated.enabled)
                .putString(KEY_APPLIED_WORK_MODE, updated.workMode.name)
                .putString(KEY_APPLIED_SELECTED, packagesJson)
                .putLong(KEY_APPLIED_DELAY, updated.killDelayMs)
                .putBoolean(KEY_APPLIED_LOGGING, updated.loggingEnabled)
                .putLong(KEY_APPLIED_VERSION, newVersion)
                .putString(KEY_APPLIED_KILL_COUNTS, countsToJson(killCounts))
                .commit()
            Logger.info(
                "ConfigStore",
                "applyToHook ok=$ok version=$newVersion mode=${updated.workMode} selected=${updated.selectedPackages.size} counts=${killCounts.size}"
            )
            ok
        } catch (e: Exception) {
            Logger.error("ConfigStore", "applyToHook failed", e)
            false
        }
    }

    fun hasApplied(): Boolean = prefs.contains(KEY_APPLIED_VERSION)

    fun isDraftDifferentFromApplied(): Boolean {
        if (!prefs.contains(KEY_APPLIED_VERSION)) return true
        val draft = read()
        val applied = readApplied()
        return draft.workMode != applied.workMode ||
            draft.selectedPackages != applied.selectedPackages ||
            draft.enabled != applied.enabled ||
            draft.killDelayMs != applied.killDelayMs ||
            draft.loggingEnabled != applied.loggingEnabled
    }

    private fun readKeys(
        keyEnabled: String,
        keyMode: String,
        keyPackages: String,
        keyDelay: String,
        keyLogging: String,
        keyVersion: String
    ): ModuleConfig {
        return try {
            val modeName = prefs.getString(keyMode, ModuleConfig.WorkMode.WHITELIST.name)
                ?: ModuleConfig.WorkMode.WHITELIST.name
            val workMode = try {
                ModuleConfig.WorkMode.valueOf(modeName)
            } catch (_: Exception) {
                ModuleConfig.WorkMode.WHITELIST
            }
            val packagesJson = prefs.getString(keyPackages, "[]") ?: "[]"
            val type = object : TypeToken<Set<String>>() {}.type
            val selected: Set<String> = gson.fromJson(packagesJson, type) ?: emptySet()
            ModuleConfig(
                enabled = prefs.getBoolean(keyEnabled, true),
                workMode = workMode,
                selectedPackages = selected,
                killDelayMs = prefs.getLong(keyDelay, ModuleConfig.DEFAULT_DELAY_MS),
                loggingEnabled = prefs.getBoolean(keyLogging, false),
                configVersion = prefs.getLong(keyVersion, 0L)
            )
        } catch (e: Exception) {
            Logger.error("ConfigStore", "readKeys failed", e)
            ModuleConfig()
        }
    }

    private fun countsToJson(counts: Map<String, Int>): String {
        val obj = org.json.JSONObject()
        counts.forEach { (k, v) -> if (v > 0) obj.put(k, v) }
        return obj.toString()
    }

    companion object {
        const val PREFS_NAME = "swipe_kill_config"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_WORK_MODE = "work_mode"
        private const val KEY_SELECTED_PACKAGES = "selected_packages"
        private const val KEY_KILL_DELAY = "kill_delay_ms"
        private const val KEY_LOGGING = "logging_enabled"
        private const val KEY_VERSION = "config_version"

        private const val KEY_APPLIED_ENABLED = "applied_enabled"
        private const val KEY_APPLIED_WORK_MODE = "applied_work_mode"
        private const val KEY_APPLIED_SELECTED = "applied_selected_packages"
        private const val KEY_APPLIED_DELAY = "applied_kill_delay_ms"
        private const val KEY_APPLIED_LOGGING = "applied_logging_enabled"
        private const val KEY_APPLIED_VERSION = "applied_config_version"
        private const val KEY_APPLIED_KILL_COUNTS = "applied_kill_counts"
    }
}
