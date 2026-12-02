package com.observerkei.swipekill.config

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.Process
import com.observerkei.swipekill.core.KillStatsStore
import com.observerkei.swipekill.util.Logger

/**
 * IPC for kill counts UI mirror (memory only in the app process).
 */
class KillStatsProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? {
        if (!verifyCaller()) return null
        return when (matcher.match(uri)) {
            CODE_ALL -> {
                val cursor = MatrixCursor(arrayOf("package", "count"))
                for ((pkg, count) in KillStatsStore.getAll()) {
                    if (count > 0) cursor.addRow(arrayOf(pkg, count))
                }
                cursor
            }
            CODE_ONE -> {
                val pkg = uri.lastPathSegment ?: return null
                val cursor = MatrixCursor(arrayOf("package", "count"))
                cursor.addRow(arrayOf(pkg, KillStatsStore.getCount(pkg)))
                cursor
            }
            else -> null
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        if (!verifyCaller()) {
            Logger.warn("KillStatsProvider", "Unauthorized insert uid=${Binder.getCallingUid()}")
            return null
        }
        val pkg = values?.getAsString("package") ?: return null
        if (pkg.isBlank()) return null
        val absolute = values.getAsInteger("count")
        if (absolute != null) {
            KillStatsStore.setCount(pkg, absolute)
            Logger.info("KillStatsProvider", "Set UI count package=$pkg count=$absolute")
        } else {
            KillStatsStore.increment(pkg)
            Logger.info(
                "KillStatsProvider",
                "Increment UI count package=$pkg count=${KillStatsStore.getCount(pkg)}"
            )
        }
        return Uri.withAppendedPath(CONTENT_URI, pkg)
    }

    override fun getType(uri: Uri): String? = "vnd.android.cursor.dir/kill_stats"
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    private fun verifyCaller(): Boolean {
        val uid = Binder.getCallingUid()
        return uid == Process.SYSTEM_UID || uid == 0 || uid == Process.myUid()
    }

    companion object {
        const val AUTHORITY = "com.observerkei.swipekill.stats"
        val CONTENT_URI: Uri = Uri.parse("content://$AUTHORITY/kill")
        private const val CODE_ALL = 1
        private const val CODE_ONE = 2
        private val matcher = UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(AUTHORITY, "kill", CODE_ALL)
            addURI(AUTHORITY, "kill/*", CODE_ONE)
        }
    }
}
