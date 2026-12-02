package com.observerkei.swipekill.config

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import com.observerkei.swipekill.core.KillStatsStore
import com.observerkei.swipekill.util.Logger

/**
 * ContentProvider for cross-process configuration access.
 * Hook process (system_server) reads config via this provider.
 * Caller verification is performed to limit access.
 */
class ConfigProvider : ContentProvider() {

    private lateinit var store: ConfigStore

    override fun onCreate(): Boolean {
        val ctx = context ?: return false
        store = ConfigStore(ctx)
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        if (!verifyCaller()) {
            Logger.warn("ConfigProvider", "Unauthorized query from uid=${Binder.getCallingUid()}")
            return null
        }
        return when (matcher.match(uri)) {
            CODE_CONFIG -> {
                val config = store.readApplied()
                Logger.info("ConfigProvider", "query applied mode=${config.workMode} selected=${config.selectedPackages.size} ver=${config.configVersion}")
                val countsJson = org.json.JSONObject().apply {
                    KillStatsStore.getAll().forEach { (k, v) -> put(k, v) }
                }.toString()
                val cursor = MatrixCursor(
                    arrayOf(
                        "enabled", "workMode", "selectedPackages",
                        "killDelayMs", "loggingEnabled", "configVersion", "killCounts"
                    )
                )
                cursor.addRow(
                    arrayOf(
                        if (config.enabled) 1 else 0,
                        config.workMode.name,
                        config.selectedPackages.joinToString(","),
                        config.killDelayMs,
                        if (config.loggingEnabled) 1 else 0,
                        config.configVersion,
                        countsJson
                    )
                )
                cursor
            }
            else -> null
        }
    }

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int {
        if (!verifyCaller()) {
            Logger.warn("ConfigProvider", "Unauthorized update from uid=${Binder.getCallingUid()}")
            return 0
        }
        // Updates are performed by the module UI process via ConfigRepository.
        // Hook side is read-only.
        return 0
    }

    private fun verifyCaller(): Boolean {
        val uid = Binder.getCallingUid()
        // Allow system (uid 1000) and our own package
        if (uid == 1000) return true
        val ctx = context ?: return false
        return try {
            val packages = ctx.packageManager.getPackagesForUid(uid)
            packages?.any { it == ctx.packageName } == true
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        const val AUTHORITY = "com.observerkei.swipekill.config"
        val CONTENT_URI: Uri = Uri.parse("content://$AUTHORITY/config")

        private const val CODE_CONFIG = 1
        private val matcher = UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(AUTHORITY, "config", CODE_CONFIG)
        }
    }
}
