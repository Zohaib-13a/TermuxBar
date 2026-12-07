package com.termuxbar.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast

class VoiceProxyActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val speech = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak for TermuxBar")
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(speech, REQ_SPEECH)
        } catch (_: Throwable) {
            Toast.makeText(this, "No voice recognizer available", Toast.LENGTH_SHORT).show()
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
        }
        finish()
    }

    companion object {
        private const val REQ_SPEECH = 8192
    }
}
