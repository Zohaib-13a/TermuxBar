package com.termuxbar.app.shizuku

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.termuxbar.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

enum class ShizukuStatus(val label: String) {
    UNAVAILABLE("Shizuku not running"),
    PERMISSION_REQUIRED("Shizuku needs approval"),
    CONNECTING("Connecting to Shizuku..."),
    READY("Shizuku active (Direct Injection)")
}

object ShizukuBridge {
    private val _status = MutableStateFlow(ShizukuStatus.UNAVAILABLE)
    val status: StateFlow<ShizukuStatus> = _status.asStateFlow()

    @Volatile
    private var injector: ITermuxInjector? = null

    @Volatile
    private var isBinding = false

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(BuildConfig.APPLICATION_ID, TermuxInjectorService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("injector")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            isBinding = false
            injector = if (service != null && service.pingBinder()) {
                ITermuxInjector.Stub.asInterface(service)
            } else null
            refreshStatus()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            isBinding = false
            injector = null
            refreshStatus()
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshStatus()
        ensureBound()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        injector = null
        isBinding = false
        _status.value = ShizukuStatus.UNAVAILABLE
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            ensureBound()
        }
        refreshStatus()
    }

    private var listenersRegistered = false

    fun init() {
        if (!listenersRegistered) {
            listenersRegistered = true
            runCatching {
                Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
                Shizuku.addBinderDeadListener(binderDeadListener)
                Shizuku.addRequestPermissionResultListener(permissionResultListener)
            }
        }
        refreshStatus()
        ensureBound()
    }

    fun refreshStatus(): ShizukuStatus {
        val st = try {
            when {
                !Shizuku.pingBinder() -> ShizukuStatus.UNAVAILABLE
                Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> ShizukuStatus.PERMISSION_REQUIRED
                injector?.asBinder()?.pingBinder() == true -> ShizukuStatus.READY
                else -> ShizukuStatus.CONNECTING
            }
        } catch (_: Throwable) {
            ShizukuStatus.UNAVAILABLE
        }
        _status.value = st
        return st
    }

    fun requestPermission(requestCode: Int = 7001) {
        try {
            if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Shizuku.requestPermission(requestCode)
            } else {
                ensureBound()
            }
        } catch (_: Throwable) {
            refreshStatus()
        }
    }

    fun ensureBound() {
        try {
            if (!Shizuku.pingBinder()) {
                _status.value = ShizukuStatus.UNAVAILABLE
                return
            }
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                _status.value = ShizukuStatus.PERMISSION_REQUIRED
                return
            }
            if (injector?.asBinder()?.pingBinder() == true) {
                _status.value = ShizukuStatus.READY
                return
            }
            if (!isBinding) {
                isBinding = true
                _status.value = ShizukuStatus.CONNECTING
                Shizuku.bindUserService(userServiceArgs, connection)
            }
        } catch (_: Throwable) {
            isBinding = false
            refreshStatus()
        }
    }

    suspend fun runInput(vararg args: String): Boolean = withContext(Dispatchers.IO) {
        if (injector?.asBinder()?.pingBinder() != true) {
            ensureBound()
            repeat(10) {
                if (injector?.asBinder()?.pingBinder() == true) return@repeat
                delay(60L)
            }
        }
        val svc = injector ?: return@withContext false
        try {
            svc.runInput(arrayOf(*args)) == 0
        } catch (_: Throwable) {
            injector = null
            refreshStatus()
            false
        }
    }

    /**
     * Triggers Termux's native Ctrl+Alt+V paste shortcut, and optionally Enter.
     */
    suspend fun pasteIntoTermux(sendEnter: Boolean): Boolean {
        val pasted = runInput("keycombination", "113", "57", "50")
        if (pasted && sendEnter) {
            delay(55L)
            runInput("keyevent", "66")
        }
        return pasted
    }
}
