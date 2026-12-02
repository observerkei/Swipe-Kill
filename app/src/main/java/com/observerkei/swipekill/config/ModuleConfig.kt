package com.observerkei.swipekill.config

/**
 * In-memory representation of module configuration.
 */
data class ModuleConfig(
    val enabled: Boolean = true,
    val workMode: WorkMode = WorkMode.WHITELIST,
    val selectedPackages: Set<String> = emptySet(),
    val killDelayMs: Long = 3000L,
    val loggingEnabled: Boolean = false,
    val configVersion: Long = 0L
) {
    enum class WorkMode {
        WHITELIST,
        BLACKLIST
    }

    companion object {
        const val SCHEMA_VERSION = 1
        const val MODULE_NAME = "Swipe-Kill"
        const val DEFAULT_DELAY_MS = 3000L
    }
}
