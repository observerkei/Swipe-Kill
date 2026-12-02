package com.observerkei.swipekill.core

import com.observerkei.swipekill.config.ModuleConfig
import com.observerkei.swipekill.util.Logger

/**
 * Single package list + work-mode switch:
 * - WHITELIST: selected packages are protected (do NOT kill)
 * - BLACKLIST: selected packages are targets (DO kill)
 */
object KillPolicy {

    fun shouldKill(
        packageName: String?,
        config: ModuleConfig,
        isSystemApplication: Boolean = false
    ): Boolean {
        if (!config.enabled) {
            Logger.info("KillPolicy", "Module disabled, skip kill")
            return false
        }
        if (packageName.isNullOrBlank()) {
            Logger.info("KillPolicy", "Empty package, skip kill")
            return false
        }
        if (isSystemApplication) {
            Logger.info("KillPolicy", "System app protected: $packageName")
            return false
        }

        val inList = packageName in config.selectedPackages
        val kill = when (config.workMode) {
            ModuleConfig.WorkMode.WHITELIST -> !inList
            ModuleConfig.WorkMode.BLACKLIST -> inList
        }
        Logger.info(
            "KillPolicy",
            "mode=${config.workMode} package=$packageName inList=$inList " +
                "selectedCount=${config.selectedPackages.size} version=${config.configVersion} → kill=$kill"
        )
        return kill
    }
}
