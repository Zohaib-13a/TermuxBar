package com.termuxbar.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.termuxbar.app.shizuku.ShizukuBridge
import com.termuxbar.app.voice.CloudVoiceState
import com.termuxbar.app.voice.CloudWhisperRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

class FloatingBarService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var wm: WindowManager

    private var bubbleView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    private var dockView: View? = null
    private var dockParams: WindowManager.LayoutParams? = null
    private var inputField: EditText? = null
    private var micButton: TextView? = null
    private var enterToggleChip: TextView? = null

    private var isExpanded = false
    private var isSending = false

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WindowManager::class.java)
        BarPrefs.ensureLoaded(this)
        ShizukuBridge.init()
        startAsForeground()
        _isRunning.value = true

        serviceScope.launch {
            CloudWhisperRecorder.state.collect { st ->
                updateMicUi(st)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Grant 'Display over other apps' first", Toast.LENGTH_SHORT).show()
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_EXPANDED -> {
                if (isExpanded) showCollapsedBubble() else showExpandedDock()
            }
            ACTION_START_EXPANDED -> showExpandedDock()
            ACTION_REFRESH_SETTINGS -> syncDockSettings()
            ACTION_REFOCUS -> {
                if (isExpanded && dockView != null) {
                    focusInputWithKeyboard()
                }
            }
            ACTION_APPEND_VOICE -> {
                val spoken = intent.getStringExtra(EXTRA_TEXT).orEmpty().trim()
                if (spoken.isNotEmpty()) {
                    if (!isExpanded) showExpandedDock()
                    appendRecognizedText(spoken)
                }
            }
            else -> {
                if (bubbleView == null && dockView == null) {
                    showExpandedDock()
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        CloudWhisperRecorder.cancel()
        removeDockView()
        removeBubbleView()
        _isRunning.value = false
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        "TermuxBar Overlay",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "Keeps the floating SwiftKey typing window ready above Termux"
                    }
                )
            }
        }

        val openAppPi = PendingIntent.getActivity(
            this, 101,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val togglePi = PendingIntent.getService(
            this, 102,
            Intent(this, FloatingBarService::class.java).setAction(ACTION_TOGGLE_EXPANDED),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPi = PendingIntent.getService(
            this, 103,
            Intent(this, FloatingBarService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_bar)
            .setContentTitle("TermuxBar active")
            .setContentText("Tap to toggle floating typing window & online voice")
            .setOngoing(true)
            .setContentIntent(togglePi)
            .addAction(0, "Settings", openAppPi)
            .addAction(0, "Stop", stopPi)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val fgType = if (hasMicPermission()) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            startForeground(NOTIF_ID, notif, fgType)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun showCollapsedBubble() {
        CloudWhisperRecorder.cancel()
        hideKeyboard()
        removeDockView()
        isExpanded = false
        if (bubbleView != null) return

        val sizePx = dp(48)
        val pill = TextView(this).apply {
            text = ">_"
            setTextColor(Color.parseColor("#38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#E6101520"))
                setStroke(dp(1), Color.parseColor("#38BDF8"))
            }
            elevation = dp(8).toFloat()
        }

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(10)
            y = BarPrefs.getBubbleY(this@FloatingBarService)
        }

        var initialY = 0
        var downRawY = 0f
        var moved = false

        pill.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialY = params.y
                    downRawY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (event.rawY - downRawY).toInt()
                    if (abs(dy) > dp(6)) moved = true
                    params.y = (initialY + dy).coerceAtLeast(dp(64))
                    runCatching { wm.updateViewLayout(pill, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        BarPrefs.setBubbleY(this@FloatingBarService, params.y)
                    } else {
                        showExpandedDock()
                    }
                    true
                }
                else -> false
            }
        }

        runCatching {
            wm.addView(pill, params)
            bubbleView = pill
            bubbleParams = params
        }
    }

    /**
     * Clean, minimal single-row rich typing window only (no Termux extra keys).
     */
    private fun showExpandedDock() {
        removeBubbleView()
        isExpanded = true
        if (dockView != null) {
            focusInputWithKeyboard()
            return
        }

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F50D1117"))
                cornerRadii = floatArrayOf(
                    dp(18).toFloat(), dp(18).toFloat(),
                    dp(18).toFloat(), dp(18).toFloat(),
                    0f, 0f, 0f, 0f
                )
                setStroke(dp(1), Color.parseColor("#283446"))
            }
            elevation = dp(14).toFloat()
        }

        val micBtn = TextView(this).apply {
            text = "🎙"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = roundedRect("#17202E", "#2C3B52", 12)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(42)).apply {
                marginEnd = dp(6)
            }
            setOnClickListener { handleVoiceButtonTap() }
        }
        micButton = micBtn

        val editText = EditText(this).apply {
            hint = "Type or speak..."
            setHintTextColor(Color.parseColor("#7D8DA6"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            maxLines = 4
            isFocusable = true
            isFocusableInTouchMode = true
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_AUTO_CORRECT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = roundedRect("#141B26", "#38BDF8", 14)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                    sendCurrentInput()
                    true
                } else false
            }
        }
        inputField = editText

        val enterChip = TextView(this).apply {
            text = "↵"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(42)).apply {
                marginEnd = dp(6)
            }
            setOnClickListener {
                val next = !BarPrefs.settings.value.autoEnterOnSend
                BarPrefs.setAutoEnter(this@FloatingBarService, next)
                syncDockSettings()
                Toast.makeText(
                    this@FloatingBarService,
                    if (next) "Send + Enter ON" else "Send without Enter",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        enterToggleChip = enterChip

        val sendBtn = TextView(this).apply {
            text = "Send"
            setTextColor(Color.parseColor("#041B09"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12), 0, dp(12), 0)
            background = roundedRect("#22C55E", "#4ADE80", 12)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(42)).apply {
                marginEnd = dp(6)
            }
            setOnClickListener { sendCurrentInput() }
        }

        val hideBtn = TextView(this).apply {
            text = "⌄"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = roundedRect("#17202E", "#2C3B52", 12)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(42)).apply {
                marginEnd = dp(5)
            }
            setOnClickListener { showCollapsedBubble() }
        }

        val closeBtn = TextView(this).apply {
            text = "✕"
            setTextColor(Color.parseColor("#F87171"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = roundedRect("#2A1216", "#EF4444", 12)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(42))
            setOnClickListener {
                hideKeyboard()
                stopSelf()
            }
        }

        inputRow.addView(micBtn)
        inputRow.addView(editText)
        inputRow.addView(enterChip)
        inputRow.addView(sendBtn)
        inputRow.addView(hideBtn)
        inputRow.addView(closeBtn)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
        }

        runCatching {
            wm.addView(inputRow, params)
            dockView = inputRow
            dockParams = params
            syncDockSettings()
            updateMicUi(CloudWhisperRecorder.state.value)
            focusInputWithKeyboard()
        }
    }

    private fun handleVoiceButtonTap() {
        val cfg = BarPrefs.settings.value
        val apiKey = cfg.groqApiKey

        // Mode A: Optional Groq/OpenAI Whisper Turbo (in-bar live recording, zero popup)
        if (apiKey.isNotBlank()) {
            if (!hasMicPermission()) {
                Toast.makeText(this, "Grant Microphone permission in TermuxBar first", Toast.LENGTH_SHORT).show()
                val openApp = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(MainActivity.EXTRA_REQUEST_MIC, true)
                }
                runCatching { startActivity(openApp) }
                return
            }
            runCatching { startAsForeground() }
            when (CloudWhisperRecorder.state.value) {
                is CloudVoiceState.Idle -> {
                    CloudWhisperRecorder.startRecording { err ->
                        Toast.makeText(this, err, Toast.LENGTH_SHORT).show()
                    }
                }
                is CloudVoiceState.Recording -> {
                    CloudWhisperRecorder.stopAndTranscribe(
                        apiKey = apiKey,
                        languageTag = cfg.voiceLanguage.tag,
                        onResult = { spoken -> appendRecognizedText(spoken) },
                        onError = { err -> Toast.makeText(this, err, Toast.LENGTH_SHORT).show() }
                    )
                }
                is CloudVoiceState.Transcribing -> Unit
            }
            return
        }

        // Mode B (Default, Zero API key): Google Online Neural Voice Recognition
        setDockFocusable(false)
        val voice = Intent(this, VoiceProxyActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(voice) }
    }

    private fun appendRecognizedText(spoken: String) {
        val field = inputField ?: return
        val existing = field.text?.toString().orEmpty().trimEnd()
        val joined = if (existing.isBlank()) spoken else "$existing $spoken"
        field.setText(joined)
        field.setSelection(joined.length)

        if (BarPrefs.settings.value.autoSendAfterVoice) {
            sendCurrentInput()
        } else {
            focusInputWithKeyboard()
        }
    }

    private fun updateMicUi(state: CloudVoiceState) {
        val btn = micButton ?: return
        val field = inputField
        when (state) {
            is CloudVoiceState.Recording -> {
                btn.text = "⏹"
                btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                btn.setTextColor(Color.WHITE)
                btn.background = roundedRect("#DC2626", "#F87171", 12)
                field?.hint = "Recording (tap ⏹ to transcribe)..."
            }
            is CloudVoiceState.Transcribing -> {
                btn.text = "..."
                btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                btn.setTextColor(Color.parseColor("#38BDF8"))
                btn.background = roundedRect("#122B3E", "#38BDF8", 12)
                field?.hint = "Transcribing online..."
            }
            is CloudVoiceState.Idle -> {
                btn.text = "🎙"
                btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                btn.setTextColor(Color.WHITE)
                btn.background = roundedRect("#17202E", "#2C3B52", 12)
                field?.hint = "Type or speak..."
            }
        }
    }

    private fun syncDockSettings() {
        val cfg = BarPrefs.settings.value
        enterToggleChip?.apply {
            if (cfg.autoEnterOnSend) {
                setTextColor(Color.parseColor("#38BDF8"))
                background = roundedRect("#122B3E", "#38BDF8", 12)
            } else {
                setTextColor(Color.parseColor("#64748B"))
                background = roundedRect("#17202E", "#2C3B52", 12)
            }
        }
    }

    private fun focusInputWithKeyboard() {
        val field = inputField ?: return
        setDockFocusable(true)
        field.post {
            field.requestFocus()
            val imm = getSystemService(InputMethodManager::class.java)
            imm?.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun hideKeyboard() {
        val field = inputField ?: return
        val imm = getSystemService(InputMethodManager::class.java)
        imm?.hideSoftInputFromWindow(field.windowToken, 0)
    }

    private fun setDockFocusable(focusable: Boolean) {
        val view = dockView ?: return
        val params = dockParams ?: return
        params.flags = if (focusable) {
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        }
        runCatching { wm.updateViewLayout(view, params) }
    }

    private fun sendCurrentInput() {
        if (isSending) return
        val field = inputField ?: return
        val text = field.text?.toString().orEmpty()
        if (text.isEmpty()) {
            // Empty box + Send => send Enter directly to Termux
            isSending = true
            serviceScope.launch {
                try {
                    setDockFocusable(false)
                    delay(65L)
                    ShizukuBridge.runInput("keyevent", "66")
                    delay(45L)
                    if (isExpanded && dockView != null) focusInputWithKeyboard()
                } finally {
                    isSending = false
                }
            }
            return
        }

        isSending = true
        val autoEnter = BarPrefs.settings.value.autoEnterOnSend
        val keepOpen = BarPrefs.settings.value.keepBarOpenAfterSend

        val cm = getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText("TermuxBar", text))
        field.setText("")

        serviceScope.launch {
            try {
                setDockFocusable(false)
                delay(75L)
                val injected = ShizukuBridge.pasteIntoTermux(sendEnter = autoEnter)
                if (!injected) {
                    Toast.makeText(
                        this@FloatingBarService,
                        "Copied to clipboard — authorize Shizuku in TermuxBar for auto-paste",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                delay(55L)
                if (keepOpen && isExpanded && dockView != null) {
                    focusInputWithKeyboard()
                } else {
                    showCollapsedBubble()
                }
            } finally {
                isSending = false
            }
        }
    }

    private fun removeBubbleView() {
        bubbleView?.let { runCatching { wm.removeView(it) } }
        bubbleView = null
        bubbleParams = null
    }

    private fun removeDockView() {
        dockView?.let { runCatching { wm.removeView(it) } }
        dockView = null
        dockParams = null
        inputField = null
        micButton = null
        enterToggleChip = null
    }

    private fun roundedRect(fillHex: String, strokeHex: String, radiusDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), Color.parseColor(strokeHex))
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()

    companion object {
        private const val CHANNEL_ID = "termuxbar_overlay_channel"
        private const val NOTIF_ID = 9201
        const val ACTION_START_EXPANDED = "com.termuxbar.app.START_EXPANDED"
        const val ACTION_TOGGLE_EXPANDED = "com.termuxbar.app.TOGGLE_EXPANDED"
        const val ACTION_REFRESH_SETTINGS = "com.termuxbar.app.REFRESH_SETTINGS"
        const val ACTION_REFOCUS = "com.termuxbar.app.REFOCUS"
        const val ACTION_APPEND_VOICE = "com.termuxbar.app.APPEND_VOICE"
        const val ACTION_STOP = "com.termuxbar.app.STOP"
        const val EXTRA_TEXT = "extra_text"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()
    }
}
