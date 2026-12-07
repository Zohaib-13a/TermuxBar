package com.termuxbar.app.voice

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

sealed interface VoiceEngineState {
    data object NotDownloaded : VoiceEngineState
    data class Downloading(val percent: Int) : VoiceEngineState
    data object Extracting : VoiceEngineState
    data object LoadingModel : VoiceEngineState
    data object Ready : VoiceEngineState
    data object Listening : VoiceEngineState
    data class Error(val message: String) : VoiceEngineState
}

object EnglishVoiceEngine {
    private const val MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
    private const val MODEL_FOLDER = "vosk-en-us-0.15"
    private const val SAMPLE_RATE = 16000.0f

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow<VoiceEngineState>(VoiceEngineState.NotDownloaded)
    val state: StateFlow<VoiceEngineState> = _state.asStateFlow()

    @Volatile
    private var loadedModel: Model? = null

    @Volatile
    private var speechService: SpeechService? = null

    @Volatile
    private var isDownloading = false

    fun modelDir(context: Context): File =
        File(context.applicationContext.filesDir, MODEL_FOLDER)

    fun isModelInstalled(context: Context): Boolean {
        val dir = modelDir(context)
        return File(dir, "conf/mfcc.conf").exists() && File(dir, "am/final.mdl").exists()
    }

    fun refreshState(context: Context) {
        if (speechService != null) {
            _state.value = VoiceEngineState.Listening
            return
        }
        if (isDownloading) return
        _state.value = if (isModelInstalled(context)) {
            VoiceEngineState.Ready
        } else {
            VoiceEngineState.NotDownloaded
        }
    }

    fun ensureModelDownloaded(
        context: Context,
        onReady: (() -> Unit)? = null
    ) {
        val appCtx = context.applicationContext
        if (isModelInstalled(appCtx)) {
            _state.value = VoiceEngineState.Ready
            onReady?.invoke()
            return
        }
        if (isDownloading) return
        isDownloading = true
        _state.value = VoiceEngineState.Downloading(0)

        scope.launch {
            val result = withContext(Dispatchers.IO) {
                downloadAndExtract(appCtx)
            }
            isDownloading = false
            if (result.isSuccess) {
                _state.value = VoiceEngineState.Ready
                onReady?.invoke()
            } else {
                val msg = result.exceptionOrNull()?.message ?: "Download failed"
                _state.value = VoiceEngineState.Error(msg)
            }
        }
    }

    fun startListening(
        context: Context,
        onPartial: (String) -> Unit,
        onFinalSegment: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        val appCtx = context.applicationContext
        if (!isModelInstalled(appCtx)) {
            ensureModelDownloaded(appCtx) {
                startListening(appCtx, onPartial, onFinalSegment, onError)
            }
            return
        }
        if (speechService != null) {
            stopListening(appCtx)
            return
        }

        scope.launch {
            try {
                val model = loadedModel ?: run {
                    _state.value = VoiceEngineState.LoadingModel
                    withContext(Dispatchers.IO) {
                        Model(modelDir(appCtx).absolutePath)
                    }.also { loadedModel = it }
                }

                val recognizer = Recognizer(model, SAMPLE_RATE)
                val svc = SpeechService(recognizer, SAMPLE_RATE)
                speechService = svc
                _state.value = VoiceEngineState.Listening

                svc.startListening(object : RecognitionListener {
                    override fun onPartialResult(hypothesis: String?) {
                        val text = parseJsonField(hypothesis, "partial")
                        if (text.isNotEmpty()) {
                            scope.launch { onPartial(text) }
                        }
                    }

                    override fun onResult(hypothesis: String?) {
                        val text = parseJsonField(hypothesis, "text")
                        if (text.isNotEmpty()) {
                            scope.launch { onFinalSegment(text) }
                        }
                    }

                    override fun onFinalResult(hypothesis: String?) {
                        val text = parseJsonField(hypothesis, "text")
                        if (text.isNotEmpty()) {
                            scope.launch { onFinalSegment(text) }
                        }
                    }

                    override fun onError(exception: Exception?) {
                        val msg = exception?.message ?: "Mic recognition error"
                        scope.launch {
                            stopListening(appCtx)
                            onError(msg)
                        }
                    }

                    override fun onTimeout() {
                        scope.launch { stopListening(appCtx) }
                    }
                })
            } catch (t: Throwable) {
                stopListening(appCtx)
                onError(t.message ?: "Could not start microphone")
            }
        }
    }

    fun stopListening(context: Context) {
        val svc = speechService
        speechService = null
        if (svc != null) {
            runCatching { svc.stop() }
            runCatching { svc.shutdown() }
        }
        refreshState(context)
    }

    fun deleteModel(context: Context) {
        stopListening(context)
        runCatching { loadedModel?.close() }
        loadedModel = null
        runCatching { modelDir(context).deleteRecursively() }
        _state.value = VoiceEngineState.NotDownloaded
    }

    private fun parseJsonField(raw: String?, key: String): String {
        if (raw.isNullOrBlank()) return ""
        return runCatching {
            JSONObject(raw).optString(key, "").trim()
        }.getOrDefault("")
    }

    private fun downloadAndExtract(context: Context): Result<Unit> {
        val tmpZip = File(context.cacheDir, "vosk-en-tmp.zip")
        val tmpDir = File(context.filesDir, "${MODEL_FOLDER}_extracting")
        val finalDir = modelDir(context)

        return runCatching {
            if (tmpZip.exists()) tmpZip.delete()
            if (tmpDir.exists()) tmpDir.deleteRecursively()

            val conn = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
            }
            conn.connect()
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${conn.responseCode} downloading English model")
            }

            val totalBytes = conn.contentLengthLong.coerceAtLeast(1L)
            var downloaded = 0L
            var lastPct = -1

            BufferedInputStream(conn.inputStream).use { input ->
                FileOutputStream(tmpZip).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        downloaded += read
                        val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                        if (pct != lastPct) {
                            lastPct = pct
                            _state.value = VoiceEngineState.Downloading(pct)
                        }
                    }
                }
            }
            conn.disconnect()

            _state.value = VoiceEngineState.Extracting
            tmpDir.mkdirs()
            val canonicalRoot = tmpDir.canonicalPath + File.separator

            ZipInputStream(BufferedInputStream(tmpZip.inputStream())).use { zis ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val cleanName = entry.name.substringAfter('/', missingDelimiterValue = "")
                    if (cleanName.isBlank()) {
                        zis.closeEntry()
                        continue
                    }
                    val target = File(tmpDir, cleanName)
                    if (!target.canonicalPath.startsWith(canonicalRoot)) {
                        throw SecurityException("Invalid zip entry path")
                    }
                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).use { out ->
                            while (true) {
                                val len = zis.read(buf)
                                if (len <= 0) break
                                out.write(buf, 0, len)
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }

            tmpZip.delete()
            if (finalDir.exists()) finalDir.deleteRecursively()
            if (!tmpDir.renameTo(finalDir)) {
                tmpDir.copyRecursively(finalDir, overwrite = true)
                tmpDir.deleteRecursively()
            }
            if (!isModelInstalled(context)) {
                throw IllegalStateException("Extracted English model is incomplete")
            }
        }.onFailure {
            runCatching { tmpZip.delete() }
            runCatching { tmpDir.deleteRecursively() }
        }
    }
}
