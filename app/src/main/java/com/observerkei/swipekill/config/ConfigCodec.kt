package com.observerkei.swipekill.config

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.observerkei.swipekill.util.Logger

/**
 * JSON encode / decode for configuration import & export.
 */
object ConfigCodec {

    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    fun encodeJson(config: ModuleConfig): String {
        val obj = JsonObject().apply {
            addProperty("schemaVersion", ModuleConfig.SCHEMA_VERSION)
            addProperty("module", ModuleConfig.MODULE_NAME)
            addProperty("enabled", config.enabled)
            addProperty("workMode", config.workMode.name)
            addProperty("killDelayMs", config.killDelayMs)
            addProperty("loggingEnabled", config.loggingEnabled)
            add("selectedPackages", gson.toJsonTree(config.selectedPackages.toList()))
        }
        return gson.toJson(obj)
    }

    fun decodeJson(json: String): Result<ModuleConfig> {
        return try {
            val root = JsonParser.parseString(json).asJsonObject
            val schema = root.get("schemaVersion")?.asInt ?: 0
            if (schema != ModuleConfig.SCHEMA_VERSION) {
                return Result.failure(IllegalArgumentException("Unsupported schemaVersion: $schema"))
            }
            val module = root.get("module")?.asString
            if (module != ModuleConfig.MODULE_NAME) {
                return Result.failure(IllegalArgumentException("Invalid module name: $module"))
            }
            val enabled = root.get("enabled")?.asBoolean ?: true
            val modeStr = root.get("workMode")?.asString ?: ModuleConfig.WorkMode.WHITELIST.name
            val workMode = try {
                ModuleConfig.WorkMode.valueOf(modeStr)
            } catch (_: Exception) {
                ModuleConfig.WorkMode.WHITELIST
            }
            val delay = root.get("killDelayMs")?.asLong ?: ModuleConfig.DEFAULT_DELAY_MS
            val logging = root.get("loggingEnabled")?.asBoolean ?: false
            val packagesArray = root.getAsJsonArray("selectedPackages")
            val packages = mutableSetOf<String>()
            packagesArray?.forEach { el ->
                val pkg = el.asString?.trim()
                if (!pkg.isNullOrEmpty() && isValidPackageName(pkg)) {
                    packages.add(pkg)
                }
            }
            Result.success(
                ModuleConfig(
                    enabled = enabled,
                    workMode = workMode,
                    selectedPackages = packages,
                    killDelayMs = delay,
                    loggingEnabled = logging
                )
            )
        } catch (e: Exception) {
            Logger.error("ConfigCodec", "Failed to decode JSON", e)
            Result.failure(e)
        }
    }

    fun isValidPackageName(name: String): Boolean {
        if (name.isBlank() || name.length > 255) return false
        val parts = name.split('.')
        if (parts.size < 2) return false
        return parts.all { part ->
            part.isNotEmpty() &&
                part.first().isLetter() &&
                part.all { it.isLetterOrDigit() || it == '_' }
        }
    }
}
