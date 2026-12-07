package com.termuxbar.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast

class VoiceProxyActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        BarPrefs.ensureLoaded(this)
        val langTag = BarPrefs.settings.value.voiceLanguage.tag

        fun buildSpeechIntent(packageName: String? = null): Intent =
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                if (!packageName.isNullOrBlank()) {
                    setPackage(packageName)
                }
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                if (langTag.isNotBlank()) {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, langTag)
                    putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, langTag)
                }
                // Force accurate online cloud recognition
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2200L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak in English...")
            }

        // Prefer Google Online Voice Search when installed, otherwise system default
        val launched = runCatching {
            @Suppress("DEPRECATION")
            startActivityForResult(buildSpeechIntent("com.google.android.googlequicksearchbox"), REQ_SPEECH)
            true
        }.getOrDefault(false) || runCatching {
            @Suppress("DEPRECATION")
            startActivityForResult(buildSpeechIntent(null), REQ_SPEECH)
            true
        }.getOrDefault(false)

        if (!launched) {
            Toast.makeText(this, "Online voice recognizer unavailable — add a Groq/OpenAI key in TermuxBar", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_SPEECH && resultCode == RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                val push = Intent(this, FloatingBarService::class.java).apply {
                    action = FloatingBarService.ACTION_APPEND_VOICE
                    putExtra(FloatingBarService.EXTRA_TEXT, spoken)
                }
                startService(push)
            }
        } else {
            // Re-focus typing window cleanly on cancel
            runCatching {
                startService(
                    Intent(this, FloatingBarService::class.java)
                        .setAction(FloatingBarService.ACTION_REFOCUS)
                )
            }
        }
        finish()
    }

    companion object {
        private const val REQ_SPEECH = 8192
    }
}
