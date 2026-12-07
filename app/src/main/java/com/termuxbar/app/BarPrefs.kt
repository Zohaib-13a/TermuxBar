package com.termuxbar.app

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class BarSettings(
    val showExtraKeys: Boolean = true,
    val autoEnterOnSend: Boolean = true,
    val keepBarOpenAfterSend: Boolean = true
)

object BarPrefs {
    private const val PREF_NAME = "termuxbar_prefs"
    private const val KEY_EXTRA_KEYS = "show_extra_keys"
    private const val KEY_AUTO_ENTER = "auto_enter"
    private const val KEY_KEEP_OPEN = "keep_open"
    private const val KEY_BUBBLE_Y = "bubble_y"

    private var loaded = false
    private val _settings = MutableStateFlow(BarSettings())
    val settings: StateFlow<BarSettings> = _settings.asStateFlow()

    fun ensureLoaded(context: Context) {
        if (loaded) return
        val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        _settings.value = BarSettings(
            showExtraKeys = p.getBoolean(KEY_EXTRA_KEYS, true),
            autoEnterOnSend = p.getBoolean(KEY_AUTO_ENTER, true),
            keepBarOpenAfterSend = p.getBoolean(KEY_KEEP_OPEN, true)
        )
        loaded = true
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun setShowExtraKeys(context: Context, value: Boolean) {
        ensureLoaded(context)
        prefs(context).edit().putBoolean(KEY_EXTRA_KEYS, value).apply()
        _settings.value = _settings.value.copy(showExtraKeys = value)
    }

    fun setAutoEnter(context: Context, value: Boolean) {
        ensureLoaded(context)
        prefs(context).edit().putBoolean(KEY_AUTO_ENTER, value).apply()
        _settings.value = _settings.value.copy(autoEnterOnSend = value)
    }

    fun setKeepOpen(context: Context, value: Boolean) {
        ensureLoaded(context)
        prefs(context).edit().putBoolean(KEY_KEEP_OPEN, value).apply()
        _settings.value = _settings.value.copy(keepBarOpenAfterSend = value)
    }

    fun getBubbleY(context: Context): Int =
        prefs(context).getInt(KEY_BUBBLE_Y, 420)

    fun setBubbleY(context: Context, y: Int) {
        prefs(context).edit().putInt(KEY_BUBBLE_Y, y).apply()
    }
}
