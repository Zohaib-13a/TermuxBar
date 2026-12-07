package com.termuxbar.app

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class VoiceLanguage(val tag: String, val label: String) {
    EN_US("en-US", "English (US)"),
    EN_GB("en-GB", "English (UK)"),
    EN_IN("en-IN", "English (IN/PK)"),
    AUTO("", "Device Default")
}

data class BarSettings(
    val autoEnterOnSend: Boolean = true,
    val keepBarOpenAfterSend: Boolean = true,
    val autoSendAfterVoice: Boolean = false,
    val voiceLanguage: VoiceLanguage = VoiceLanguage.EN_US,
    val groqApiKey: String = ""
)

object BarPrefs {
    private const val PREF_NAME = "termuxbar_prefs"
    private const val KEY_AUTO_ENTER = "auto_enter"
    private const val KEY_KEEP_OPEN = "keep_open"
    private const val KEY_AUTO_SEND_VOICE = "auto_send_voice"
    private const val KEY_VOICE_LANG = "voice_language"
    private const val KEY_GROQ_KEY = "groq_whisper_key"
    private const val KEY_BUBBLE_Y = "bubble_y"

    private var loaded = false
    private val _settings = MutableStateFlow(BarSettings())
    val settings: StateFlow<BarSettings> = _settings.asStateFlow()

    fun ensureLoaded(context: Context) {
        if (loaded) return
        val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val langName = p.getString(KEY_VOICE_LANG, VoiceLanguage.EN_US.name) ?: VoiceLanguage.EN_US.name
        val lang = runCatching { VoiceLanguage.valueOf(langName) }.getOrDefault(VoiceLanguage.EN_US)
        _settings.value = BarSettings(
            autoEnterOnSend = p.getBoolean(KEY_AUTO_ENTER, true),
            keepBarOpenAfterSend = p.getBoolean(KEY_KEEP_OPEN, true),
            autoSendAfterVoice = p.getBoolean(KEY_AUTO_SEND_VOICE, false),
            voiceLanguage = lang,
            groqApiKey = p.getString(KEY_GROQ_KEY, "").orEmpty()
        )
        loaded = true
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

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

    fun setAutoSendAfterVoice(context: Context, value: Boolean) {
        ensureLoaded(context)
        prefs(context).edit().putBoolean(KEY_AUTO_SEND_VOICE, value).apply()
        _settings.value = _settings.value.copy(autoSendAfterVoice = value)
    }

    fun setVoiceLanguage(context: Context, lang: VoiceLanguage) {
        ensureLoaded(context)
        prefs(context).edit().putString(KEY_VOICE_LANG, lang.name).apply()
        _settings.value = _settings.value.copy(voiceLanguage = lang)
    }

    fun setGroqApiKey(context: Context, key: String) {
        ensureLoaded(context)
        val trimmed = key.trim()
        prefs(context).edit().putString(KEY_GROQ_KEY, trimmed).apply()
        _settings.value = _settings.value.copy(groqApiKey = trimmed)
    }

    fun getBubbleY(context: Context): Int =
        prefs(context).getInt(KEY_BUBBLE_Y, 420)

    fun setBubbleY(context: Context, y: Int) {
        prefs(context).edit().putInt(KEY_BUBBLE_Y, y).apply()
    }
}
