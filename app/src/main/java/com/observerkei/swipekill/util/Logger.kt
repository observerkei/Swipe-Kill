package com.observerkei.swipekill.util

import android.util.Log

/**
 * Centralized logging. Debug and info logs follow the logging switch;
 * warnings and errors always print.
 */
object Logger {

    @Volatile
    var enabled: Boolean = true

    private const val TAG_PREFIX = "SwipeKill/"

    fun debug(tag: String, message: String) {
        if (enabled) Log.d(TAG_PREFIX + tag, message)
    }

    fun info(tag: String, message: String) {
        if (enabled) Log.i(TAG_PREFIX + tag, message)
    }

    fun warn(tag: String, message: String, throwable: Throwable? = null) {
        if (throwable != null) Log.w(TAG_PREFIX + tag, message, throwable)
        else Log.w(TAG_PREFIX + tag, message)
    }

    fun error(tag: String, message: String, throwable: Throwable? = null) {
        if (throwable != null) Log.e(TAG_PREFIX + tag, message, throwable)
        else Log.e(TAG_PREFIX + tag, message)
    }
}
