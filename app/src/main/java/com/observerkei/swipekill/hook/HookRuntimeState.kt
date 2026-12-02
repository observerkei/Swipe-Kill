package com.observerkei.swipekill.hook

import com.observerkei.swipekill.config.ModuleConfig
import com.observerkei.swipekill.util.Logger
import java.util.concurrent.ConcurrentHashMap

/**
 * Authoritative in-memory state inside system_server.
 * Survives without the APK process; lost on reboot (expected for counts).
 * Config is periodically refreshed from the last Apply snapshot (SharedPreferences / Provider).
 */
object HookRuntimeState {

    @Volatile
    private var config: ModuleConfig = ModuleConfig(enabled = true)

    private val killCounts = ConcurrentHashMap<String, Int>()

    fun getConfig(): ModuleConfig = config

    fun setConfig(newConfig: ModuleConfig) {
        config = newConfig
        Logger.enabled = newConfig.loggingEnabled
        Logger.info(
            "ConfigHook",
            "Runtime config updated mode=${newConfig.workMode} " +
                "selected=${newConfig.selectedPackages.size} ver=${newConfig.configVersion}"
        )
    }

    fun getKillCount(packageName: String): Int = killCounts[packageName] ?: 0

    fun getAllKillCounts(): Map<String, Int> = killCounts.toMap()

    fun incrementKillCount(packageName: String): Int {
        val next = (killCounts[packageName] ?: 0) + 1
        killCounts[packageName] = next
        Logger.info("ConfigHook", "Kill count (memory) package=$packageName count=$next")
        return next
    }

    /** Replace entire count map (e.g. after Apply push from APK). */
    fun replaceKillCounts(counts: Map<String, Int>) {
        killCounts.clear()
        counts.forEach { (k, v) -> if (v > 0) killCounts[k] = v }
        Logger.info("ConfigHook", "Kill counts replaced size=${killCounts.size}")
    }
}
