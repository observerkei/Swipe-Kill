package com.observerkei.swipekill.util

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

/**
 * Theme mode helper: Day / Night / Follow system.
 * Persists choice in SharedPreferences.
 */
object ThemeHelper {

    enum class Mode {
        DAY,
        NIGHT,
        SYSTEM
    }

    private const val PREFS = "swipe_kill_theme"
    private const val KEY_MODE = "theme_mode"

    fun getMode(context: Context): Mode {
        val name = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_MODE, Mode.SYSTEM.name) ?: Mode.SYSTEM.name
        return try {
            Mode.valueOf(name)
        } catch (_: Exception) {
            Mode.SYSTEM
        }
    }

    fun setMode(context: Context, mode: Mode) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MODE, mode.name)
            .apply()
        apply(mode)
    }

    /** Cycle: DAY → NIGHT → SYSTEM → DAY */
    fun cycle(context: Context): Mode {
        val next = when (getMode(context)) {
            Mode.DAY -> Mode.NIGHT
            Mode.NIGHT -> Mode.SYSTEM
            Mode.SYSTEM -> Mode.DAY
        }
        setMode(context, next)
        return next
    }

    fun apply(mode: Mode) {
        val nightMode = when (mode) {
            Mode.DAY -> AppCompatDelegate.MODE_NIGHT_NO
            Mode.NIGHT -> AppCompatDelegate.MODE_NIGHT_YES
            Mode.SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(nightMode)
    }

    fun applySaved(context: Context) {
        apply(getMode(context))
    }
}
