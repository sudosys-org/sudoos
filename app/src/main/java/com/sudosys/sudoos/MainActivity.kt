package com.sudosys.sudoos

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.sudosys.sudoos.about.AboutActivity
import com.sudosys.sudoos.desktop.DesktopActivity
import com.sudosys.sudoos.linux.Ubuntu
import com.sudosys.sudoos.terminal.TerminalActivity
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.refresh() }
        }
        setContent {
            SudoTheme {
                HomeScreen(
                    vm = vm,
                    openTerminal = { startActivity(Intent(this, TerminalActivity::class.java)) },
                    installDesktop = {
                        startActivity(
                            Intent(this, TerminalActivity::class.java)
                                .putExtra(TerminalActivity.EXTRA_RUN, "sudoos-install-desktop"),
                        )
                    },
                    openDesktop = { startActivity(Intent(this, DesktopActivity::class.java)) },
                    installWebAccess = {
                        startActivity(
                            Intent(this, TerminalActivity::class.java)
                                .putExtra(TerminalActivity.EXTRA_RUN, "sudoos-install-webaccess"),
                        )
                    },
                    openAbout = { startActivity(Intent(this, AboutActivity::class.java)) },
                    onStopLinux = {
                        startService(Intent(this, LinuxService::class.java).setAction(LinuxService.ACTION_EXIT))
                    },
                )
            }
        }
    }

    // ------------------------------------------------------------------ full-channel extras

    val hasAllFilesAccess: Boolean
        get() = Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()

    @SuppressLint("InlinedApi")
    fun requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            startActivity(
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")),
            )
        } else {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
        }
    }

    val ignoresBatteryOptimizations: Boolean
        get() = (getSystemService(POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)

    @SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimizations() {
        startActivity(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")),
        )
    }
}

@Composable
fun SudoTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = sudoColors, content = content)

private val sudoColors = darkColorScheme(
    primary = Color(Brand.ORANGE), // SudoSys brand orange
    onPrimary = Color.White,
    secondary = Color(0xFFFFA24D),
    background = Color(0xFF121214),
    surface = Color(0xFF1B1B1F),
    surfaceVariant = Color(0xFF26262B),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(
    vm: MainViewModel,
    openTerminal: () -> Unit,
    installDesktop: () -> Unit,
    openDesktop: () -> Unit,
    installWebAccess: () -> Unit,
    openAbout: () -> Unit,
    onStopLinux: () -> Unit,
) {
    val state by vm.state.collectAsState()
    var confirmReset by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("SudoOS", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text(Ubuntu.NAME, style = MaterialTheme.typography.bodySmall)
                    }
                },
                actions = {
                    IconButton(onClick = openAbout) {
                        Icon(Icons.Outlined.Info, contentDescription = "About and open-source licenses")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (val s = state) {
                UbuntuState.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth())

                UbuntuState.NotInstalled -> ActionCard(
                    icon = Icons.Default.Download,
                    title = "Install Ubuntu",
                    body = "Downloads Ubuntu ${Ubuntu.VERSION} (about 30 MB) and sets it up on this " +
                        "device. No root needed: it runs inside the app using proot.",
                    action = "Install",
                    onClick = vm::install,
                )

                is UbuntuState.Installing -> Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Setting up Ubuntu", style = MaterialTheme.typography.titleMedium)
                        Text(s.label, style = MaterialTheme.typography.bodyMedium)
                        if (s.fraction != null) {
                            LinearProgressIndicator(progress = { s.fraction }, modifier = Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        Text(
                            "Keep the app open until this finishes.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }

                is UbuntuState.Failed -> ActionCard(
                    icon = Icons.Default.Download,
                    title = "Installation failed",
                    body = s.message,
                    action = "Try again",
                    onClick = vm::install,
                )

                is UbuntuState.Installed -> {
                    ActionCard(
                        icon = Icons.Default.Terminal,
                        title = "Terminal",
                        body = "A bash shell in Ubuntu. You are root here: use apt to install anything.",
                        action = "Open terminal",
                        onClick = openTerminal,
                    )
                    if (s.desktopInstalled) {
                        ActionCard(
                            icon = Icons.Default.Computer,
                            title = "Desktop",
                            body = "XFCE desktop. Tap to click, long-press or two-finger tap to right-click, " +
                                "two-finger drag to scroll, pinch to zoom. A keyboard, mouse and " +
                                "monitor work too.",
                            action = "Start desktop",
                            onClick = openDesktop,
                        )
                    } else {
                        ActionCard(
                            icon = Icons.Default.Computer,
                            title = "Desktop",
                            body = "Install the lightweight XFCE desktop (about 400 MB download). " +
                                "This runs in a terminal so you can watch the progress.",
                            action = "Set up desktop",
                            onClick = installDesktop,
                        )
                    }
                    if (s.desktopInstalled) DisplaySettingsCard(s.webAccessInstalled, installWebAccess)
                    SettingsCard(onReset = { confirmReset = true })
                }
            }
            Text(
                "Android 12+ may stop busy Linux sessions (\"phantom process killer\"). If that happens, " +
                    "see the README to turn it off with adb.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
            TextButton(onClick = openAbout, modifier = Modifier.fillMaxWidth()) {
                Text(
                    "© ${Brand.COPYRIGHT_YEAR} ${Brand.COMPANY} · About & open-source licenses",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset Ubuntu?") },
            text = { Text("This deletes Ubuntu and everything you installed or saved inside it. Files in /sdcard are kept.") },
            confirmButton = {
                TextButton(onClick = { confirmReset = false; onStopLinux(); vm.uninstall {} }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ActionCard(icon: ImageVector, title: String, body: String, action: String, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(12.dp))
                Text(title, style = MaterialTheme.typography.titleLarge)
            }
            Text(body, style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(action) }
        }
    }
}

@Composable
private fun SettingsCard(onReset: () -> Unit) {
    val activity = LocalContext.current as MainActivity
    // Re-read permission state every time the screen is resumed (user may return from Settings)
    var tick by remember { mutableStateOf(0) }
    LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose { }
    }
    val hasFiles = remember(tick) { activity.hasAllFilesAccess }
    val noBatteryLimits = remember(tick) { activity.ignoresBatteryOptimizations }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Settings", style = MaterialTheme.typography.titleMedium)
            if (BuildConfig.FULL_ACCESS) {
                if (!hasFiles) {
                    OutlinedButton(onClick = activity::requestAllFilesAccess, modifier = Modifier.fillMaxWidth()) {
                        Text("Allow access to all files (/sdcard)")
                    }
                }
                if (!noBatteryLimits) {
                    OutlinedButton(
                        onClick = activity::requestIgnoreBatteryOptimizations,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Keep running in background") }
                }
            } else {
                Text(
                    "Inside Ubuntu, /sdcard is this app's folder in Android/data.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(4.dp))
            OutlinedButton(onClick = onReset, modifier = Modifier.fillMaxWidth()) { Text("Reset Ubuntu") }
        }
    }
}
