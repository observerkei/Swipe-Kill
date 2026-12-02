package com.observerkei.swipekill.core

import com.observerkei.swipekill.util.Logger
import java.util.concurrent.ConcurrentHashMap

/**
 * APK-side in-memory kill counts for UI only.
 * No disk file. Cleared when the app process dies.
 * Populated by KillStatsProvider (hook reports) or pull-to-refresh snapshot.
 */
object KillStatsStore {

    private val memory = ConcurrentHashMap<String, Int>()

    fun getCount(packageName: String): Int = memory[packageName] ?: 0

    fun getAll(): Map<String, Int> = memory.toMap()

    fun setCount(packageName: String, count: Int) {
        if (count <= 0) memory.remove(packageName)
        else memory[packageName] = count
    }

    fun replaceAll(counts: Map<String, Int>) {
        memory.clear()
        counts.forEach { (k, v) -> if (v > 0) memory[k] = v }
        Logger.info("KillStatsStore", "UI counts replaced size=${memory.size}")
    }

    fun increment(packageName: String): Int {
        val next = (memory[packageName] ?: 0) + 1
        memory[packageName] = next
        Logger.info("KillStatsStore", "UI count package=$packageName count=$next (memory)")
        return next
    }

    fun clearAll() {
        memory.clear()
        Logger.info("KillStatsStore", "UI counts cleared")
    }

    /** No-op: kept so callers that used attach still compile. */
    fun attach(context: android.content.Context) {
        // intentionally empty — memory only
    }
}
