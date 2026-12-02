package com.observerkei.swipekill.hook

import android.content.Context
import android.net.Uri
import com.observerkei.swipekill.config.ModuleConfig
import com.observerkei.swipekill.util.Logger
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicReference

/**
 * Loads the last Apply snapshot into [HookRuntimeState] (memory).
 * Kill decisions always use HookRuntimeState — APK does not need to be running.
 */
object HookConfigCache {

    private val CONFIG_URI: Uri =
        Uri.parse("content://com.observerkei.swipekill.config/config")

    fun get(): ModuleConfig {
        refresh()
        return HookRuntimeState.getConfig()
    }

    fun update(config: ModuleConfig) {
        HookRuntimeState.setConfig(config)
    }

    fun refresh() {
        try {
            val at = Class.forName("android.app.ActivityThread")
            val app = at.getMethod("currentApplication").invoke(null) as? Context ?: return

            val fromProvider = queryProvider(app)
            if (fromProvider != null) {
                HookRuntimeState.setConfig(fromProvider.first)
                if (fromProvider.second != null) {
                    HookRuntimeState.replaceKillCounts(fromProvider.second!!)
                }
                Logger.info(
                    "ConfigHook",
                    "Loaded Apply snapshot via Provider mode=${fromProvider.first.workMode} " +
                        "selected=${fromProvider.first.selectedPackages.size} " +
                        "counts=${fromProvider.second?.size ?: -1}"
                )
                return
            }

            val fromPrefs = readAppliedPrefs(app)
            if (fromPrefs != null) {
                HookRuntimeState.setConfig(fromPrefs.first)
                if (fromPrefs.second != null) {
                    HookRuntimeState.replaceKillCounts(fromPrefs.second!!)
                }
                Logger.info(
                    "ConfigHook",
                    "Loaded Apply snapshot via Prefs mode=${fromPrefs.first.workMode} " +
                        "selected=${fromPrefs.first.selectedPackages.size} " +
                        "counts=${fromPrefs.second?.size ?: -1}"
                )
            }
        } catch (t: Throwable) {
            Logger.warn("ConfigHook", "refresh failed: ${t.message}")
        }
    }

    private fun queryProvider(app: Context): Pair<ModuleConfig, Map<String, Int>?>? {
        return try {
            val cursor = app.contentResolver.query(CONFIG_URI, null, null, null, null)
                ?: return null
            cursor.use { c ->
                if (!c.moveToFirst()) return null
                val enabled = c.getInt(c.getColumnIndexOrThrow("enabled")) == 1
                val modeName = c.getString(c.getColumnIndexOrThrow("workMode"))
                val mode = try {
                    ModuleConfig.WorkMode.valueOf(modeName)
                } catch (_: Exception) {
                    ModuleConfig.WorkMode.WHITELIST
                }
                val packages = c.getString(c.getColumnIndexOrThrow("selectedPackages"))
                    ?.split(",")
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.toSet()
                    ?: emptySet()
                val delay = c.getLong(c.getColumnIndexOrThrow("killDelayMs"))
                val logging = c.getInt(c.getColumnIndexOrThrow("loggingEnabled")) == 1
                val ver = c.getLong(c.getColumnIndexOrThrow("configVersion"))
                val countsJson = try {
                    c.getString(c.getColumnIndexOrThrow("killCounts"))
                } catch (_: Exception) {
                    null
                }
                val counts = parseCounts(countsJson)
                val config = ModuleConfig(
                    enabled = enabled,
                    workMode = mode,
                    selectedPackages = packages,
                    killDelayMs = delay,
                    loggingEnabled = logging,
                    configVersion = ver
                )
                config to counts
            }
        } catch (t: Throwable) {
            Logger.debug("ConfigHook", "Provider query failed: ${t.message}")
            null
        }
    }

    private fun readAppliedPrefs(app: Context): Pair<ModuleConfig, Map<String, Int>?>? {
        return try {
            val ctx = app.createPackageContext(
                "com.observerkei.swipekill",
                Context.CONTEXT_IGNORE_SECURITY
            )
            val prefs = ctx.getSharedPreferences("swipe_kill_config", Context.MODE_PRIVATE)
            val hasApplied = prefs.contains("applied_config_version")
            val modeName = if (hasApplied) {
                prefs.getString("applied_work_mode", "WHITELIST")
            } else {
                prefs.getString("work_mode", "WHITELIST")
            } ?: "WHITELIST"
            val mode = try {
                ModuleConfig.WorkMode.valueOf(modeName)
            } catch (_: Exception) {
                ModuleConfig.WorkMode.WHITELIST
            }
            val packagesJson = if (hasApplied) {
                prefs.getString("applied_selected_packages", "[]")
            } else {
                prefs.getString("selected_packages", "[]")
            } ?: "[]"
            val selected = mutableSetOf<String>()
            try {
                val arr = JSONArray(packagesJson)
                for (i in 0 until arr.length()) selected.add(arr.getString(i))
            } catch (_: Exception) {
            }
            val countsJson = prefs.getString("applied_kill_counts", null)
            val config = ModuleConfig(
                enabled = if (hasApplied) prefs.getBoolean("applied_enabled", true)
                else prefs.getBoolean("enabled", true),
                workMode = mode,
                selectedPackages = selected,
                killDelayMs = if (hasApplied) {
                    prefs.getLong("applied_kill_delay_ms", ModuleConfig.DEFAULT_DELAY_MS)
                } else {
                    prefs.getLong("kill_delay_ms", ModuleConfig.DEFAULT_DELAY_MS)
                },
                loggingEnabled = if (hasApplied) {
                    prefs.getBoolean("applied_logging_enabled", false)
                } else {
                    prefs.getBoolean("logging_enabled", false)
                },
                configVersion = if (hasApplied) {
                    prefs.getLong("applied_config_version", 0L)
                } else {
                    prefs.getLong("config_version", 0L)
                }
            )
            config to parseCounts(countsJson)
        } catch (t: Throwable) {
            Logger.debug("ConfigHook", "Prefs read failed: ${t.message}")
            null
        }
    }

    private fun parseCounts(json: String?): Map<String, Int>? {
        if (json.isNullOrBlank()) return null
        return try {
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
            null
        }
    }
}
