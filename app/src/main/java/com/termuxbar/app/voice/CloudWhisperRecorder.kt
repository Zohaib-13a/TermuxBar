package com.termuxbar.app.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

sealed interface CloudVoiceState {
    data object Idle : CloudVoiceState
    data object Recording : CloudVoiceState
    data object Transcribing : CloudVoiceState
}

/**
 * Optional ultra-accurate online Whisper-Large-v3-Turbo engine (Groq / OpenAI compatible)
 * for instant in-bar recording with zero popup when an API key is configured.
 */
object CloudWhisperRecorder {
    private const val SAMPLE_RATE = 16000
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<CloudVoiceState>(CloudVoiceState.Idle)
    val state: StateFlow<CloudVoiceState> = _state.asStateFlow()

    private var recordJob: Job? = null
    private var pcmBuffer: ByteArrayOutputStream? = null
    @Volatile
    private var stopRequested = false

    @SuppressLint("MissingPermission")
    fun startRecording(onError: (String) -> Unit) {
        if (_state.value != CloudVoiceState.Idle) return
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
        } catch (t: Throwable) {
            onError(t.message ?: "Microphone unavailable")
            return
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            onError("Could not initialize microphone")
            return
        }

        val out = ByteArrayOutputStream()
        pcmBuffer = out
        stopRequested = false
        _state.value = CloudVoiceState.Recording

        recordJob = scope.launch(Dispatchers.IO) {
            try {
                recorder.startRecording()
                val chunk = ByteArray(minBuf)
                while (isActive && !stopRequested) {
                    val read = recorder.read(chunk, 0, chunk.size)
                    if (read > 0) {
                        out.write(chunk, 0, read)
                    }
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main.immediate) {
                    onError(t.message ?: "Recording interrupted")
                }
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
            }
        }
    }

    fun stopAndTranscribe(
        apiKey: String,
        languageTag: String,
        onResult: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (_state.value != CloudVoiceState.Recording) return
        stopRequested = true
        _state.value = CloudVoiceState.Transcribing

        scope.launch {
            recordJob?.join()
            recordJob = null
            val pcm = pcmBuffer?.toByteArray() ?: ByteArray(0)
            pcmBuffer = null

            if (pcm.size < 3200) {
                _state.value = CloudVoiceState.Idle
                onError("Recording too short")
                return@launch
            }

            val result = withContext(Dispatchers.IO) {
                uploadToWhisper(apiKey, languageTag, wrapAsWav(pcm))
            }
            _state.value = CloudVoiceState.Idle
            result.onSuccess { text ->
                if (text.isNotBlank()) onResult(text.trim())
                else onError("No speech detected")
            }.onFailure { err ->
                onError(err.message ?: "Transcription failed")
            }
        }
    }

    fun cancel() {
        stopRequested = true
        recordJob?.cancel()
        recordJob = null
        pcmBuffer = null
        _state.value = CloudVoiceState.Idle
    }

    private fun uploadToWhisper(apiKey: String, languageTag: String, wavBytes: ByteArray): Result<String> {
        return runCatching {
            val isGroq = apiKey.startsWith("gsk_")
            val endpoint = if (isGroq) {
                "https://api.groq.com/openai/v1/audio/transcriptions"
            } else {
                "https://api.openai.com/v1/audio/transcriptions"
            }
            val model = if (isGroq) "whisper-large-v3-turbo" else "whisper-1"
            val boundary = "----TermuxBar${System.currentTimeMillis()}"

            val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Authorization", "Bearer $apiKey")
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            }

            DataOutputStream(conn.outputStream).use { dos ->
                fun writeField(name: String, value: String) {
                    dos.writeBytes("--$boundary\r\n")
                    dos.writeBytes("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
                    dos.writeBytes("$value\r\n")
                }
                writeField("model", model)
                val langCode = languageTag.substringBefore('-').ifBlank { "en" }
                writeField("language", langCode)

                dos.writeBytes("--$boundary\r\n")
                dos.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"speech.wav\"\r\n")
                dos.writeBytes("Content-Type: audio/wav\r\n\r\n")
                dos.write(wavBytes)
                dos.writeBytes("\r\n--$boundary--\r\n")
                dos.flush()
            }

            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.readText().orEmpty()
            conn.disconnect()

            if (code !in 200..299) {
                throw IllegalStateException("Cloud voice HTTP $code")
            }
            JSONObject(body).optString("text", "")
        }
    }

    private fun wrapAsWav(pcmData: ByteArray): ByteArray {
        val totalDataLen = pcmData.size + 36
        val byteRate = SAMPLE_RATE * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(totalDataLen)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(SAMPLE_RATE)
            putInt(byteRate)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(pcmData.size)
        }.array()
        return header + pcmData
    }
}
