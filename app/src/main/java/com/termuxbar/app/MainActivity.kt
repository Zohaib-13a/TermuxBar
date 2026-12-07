package com.termuxbar.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.termuxbar.app.shizuku.ShizukuBridge
import com.termuxbar.app.shizuku.ShizukuStatus

private val BgDark = Color(0xFF0A0C10)
private val CardDark = Color(0xFF131720)
private val CardBorder = Color(0xFF252E3F)
private val AccentCyan = Color(0xFF38BDF8)
private val AccentGreen = Color(0xFF22C55E)
private val AccentAmber = Color(0xFFF59E0B)
private val AccentRed = Color(0xFFEF4444)
private val TextMain = Color(0xFFF8FAFC)
private val TextSub = Color(0xFF94A3B8)

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        BarPrefs.ensureLoaded(this)
        ShizukuBridge.init()

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = AccentCyan,
                    background = BgDark,
                    surface = CardDark,
                    onBackground = TextMain,
                    onSurface = TextMain
                )
            ) {
                TermuxBarHomeScreen()
            }
        }
    }
}

@Composable
private fun TermuxBarHomeScreen() {
    val context = LocalContext.current
    val settings by BarPrefs.settings.collectAsState()
    val shizukuStatus by ShizukuBridge.status.collectAsState()
    val isRunning by FloatingBarService.isRunning.collectAsState()
    var hasOverlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    DisposableEffect(context) {
        val activity = context as? ComponentActivity
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlay = Settings.canDrawOverlays(context)
                ShizukuBridge.refreshStatus()
                ShizukuBridge.ensureBound()
            }
        }
        activity?.lifecycle?.addObserver(obs)
        onDispose { activity?.lifecycle?.removeObserver(obs) }
    }

    fun notifyServiceSettings() {
        if (isRunning) {
            runCatching {
                context.startService(
                    Intent(context, FloatingBarService::class.java)
                        .setAction(FloatingBarService.ACTION_REFRESH_SETTINGS)
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(AccentCyan.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Terminal, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(26.dp))
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text("TermuxBar", color = TextMain, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                Text(
                    "SwiftKey voice, predictions & top row + Extra Keys",
                    color = TextSub,
                    fontSize = 13.sp
                )
            }
        }

        // Primary Start / Stop CTA
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    if (!hasOverlay) {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        )
                        runCatching { context.startActivity(intent) }
                        Toast.makeText(context, "Allow 'Display over other apps' for TermuxBar", Toast.LENGTH_LONG).show()
                        return@clickable
                    }
                    if (isRunning) {
                        context.startService(
                            Intent(context, FloatingBarService::class.java)
                                .setAction(FloatingBarService.ACTION_STOP)
                        )
                    } else {
                        ContextCompat.startForegroundService(
                            context,
                            Intent(context, FloatingBarService::class.java)
                                .setAction(FloatingBarService.ACTION_START_EXPANDED)
                        )
                        // Jump straight to Termux so user can start typing immediately!
                        context.packageManager.getLaunchIntentForPackage("com.termux")?.let { termuxIntent ->
                            termuxIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            runCatching { context.startActivity(termuxIntent) }
                        }
                    }
                },
            shape = RoundedCornerShape(20.dp),
            color = if (isRunning) AccentRed.copy(alpha = 0.16f) else AccentGreen,
            border = BorderStroke(1.dp, if (isRunning) AccentRed.copy(alpha = 0.55f) else AccentGreen)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = if (isRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = if (isRunning) AccentRed else Color(0xFF041B09),
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isRunning) "Stop Floating Bar" else "Start Floating Bar & Open Termux",
                    color = if (isRunning) AccentRed else Color(0xFF041B09),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Open Termux Shortcut
        if (isRunning) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        val termuxIntent = context.packageManager.getLaunchIntentForPackage("com.termux")
                        if (termuxIntent != null) {
                            termuxIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            runCatching { context.startActivity(termuxIntent) }
                        } else {
                            Toast.makeText(context, "Termux not found", Toast.LENGTH_SHORT).show()
                        }
                    },
                shape = RoundedCornerShape(16.dp),
                color = CardDark,
                border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Switch to Termux", color = AccentCyan, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Setup & Permissions Checklist
        Text("Permissions & Bridge", color = TextSub, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)

        SetupCardRow(
            icon = Icons.Rounded.Layers,
            title = "Display over other apps",
            subtitle = if (hasOverlay) "Granted — floating bar can appear above Termux" else "Tap to allow overlay permission",
            ok = hasOverlay,
            onClick = {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
                runCatching { context.startActivity(intent) }
            }
        )

        SetupCardRow(
            icon = Icons.Rounded.Security,
            title = "Shizuku Direct Injection",
            subtitle = shizukuStatus.label,
            ok = shizukuStatus == ShizukuStatus.READY,
            onClick = {
                when (shizukuStatus) {
                    ShizukuStatus.PERMISSION_REQUIRED -> ShizukuBridge.requestPermission()
                    ShizukuStatus.UNAVAILABLE -> {
                        Toast.makeText(context, "Make sure Shizuku service is running", Toast.LENGTH_SHORT).show()
                        context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")?.let {
                            runCatching { context.startActivity(it) }
                        }
                    }
                    else -> ShizukuBridge.ensureBound()
                }
            }
        )

        // Bar Preferences
        Text("Input Bar Behavior", color = TextSub, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)

        ToggleCardRow(
            icon = Icons.Rounded.Keyboard,
            title = "Show Termux Extra Keys row",
            subtitle = "Keep ESC, TAB, ^C, arrows, /, -, | visible right above SwiftKey",
            checked = settings.showExtraKeys,
            onCheckedChange = {
                BarPrefs.setShowExtraKeys(context, it)
                notifyServiceSettings()
            }
        )

        ToggleCardRow(
            icon = Icons.Rounded.Terminal,
            title = "Auto-Enter on Send",
            subtitle = "Press Enter automatically after pasting text into Termux",
            checked = settings.autoEnterOnSend,
            onCheckedChange = {
                BarPrefs.setAutoEnter(context, it)
                notifyServiceSettings()
            }
        )

        ToggleCardRow(
            icon = Icons.Rounded.Layers,
            title = "Keep Bar & SwiftKey open after Send",
            subtitle = "Stay ready for continuous voice & predictive typing",
            checked = settings.keepBarOpenAfterSend,
            onCheckedChange = {
                BarPrefs.setKeepOpen(context, it)
                notifyServiceSettings()
            }
        )

        // Tip card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = CardDark,
            border = BorderStroke(1.dp, CardBorder)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Pro Tip", color = AccentCyan, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "• Tap ⌄ on the bar to collapse it into a draggable >_ edge bubble.\n" +
                        "• Add the 'TermuxBar' Quick Settings tile from your notification shade to toggle the bar anytime.\n" +
                        "• Both SwiftKey's voice mic AND the bar's 🎙 button work directly.",
                    color = TextSub,
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
            }
        }
    }
}

@Composable
private fun SetupCardRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    ok: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = CardDark,
        border = BorderStroke(1.dp, if (ok) AccentGreen.copy(alpha = 0.45f) else AccentAmber.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background((if (ok) AccentGreen else AccentAmber).copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = if (ok) AccentGreen else AccentAmber, modifier = Modifier.size(20.dp))
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = TextSub, fontSize = 12.sp)
            }
            Icon(
                imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = if (ok) AccentGreen else AccentAmber,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun ToggleCardRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) },
        shape = RoundedCornerShape(16.dp),
        color = CardDark,
        border = BorderStroke(1.dp, CardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(subtitle, color = TextSub, fontSize = 12.sp)
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color(0xFF04141D),
                    checkedTrackColor = AccentCyan,
                    uncheckedThumbColor = TextSub,
                    uncheckedTrackColor = Color(0xFF1E2634)
                )
            )
        }
    }
}
