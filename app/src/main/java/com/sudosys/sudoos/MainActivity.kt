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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.sudosys.sudoos.about.AboutActivity
import com.sudosys.sudoos.desktop.DesktopActivity
import com.sudosys.sudoos.linux.Requirements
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
                        val blocker = Requirements.blocker(this, Requirements.Target.Desktop)
                        if (blocker != null) {
                            android.app.AlertDialog.Builder(this)
                                .setTitle("Can't set up the desktop")
                                .setMessage(blocker)
                                .setPositiveButton("OK", null)
                                .show()
                            return@HomeScreen
                        }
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
    // Tab highlight and tonal buttons in a dark brand tint instead of Material's default purple
    secondaryContainer = Color(0xFF4A2A12),
    onSecondaryContainer = Color(0xFFFFB77A),
)

private enum class Tab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Default.Home),
    Display("Display", Icons.Default.DesktopWindows),
    Settings("Settings", Icons.Default.Settings),
}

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
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    val installed = state as? UbuntuState.Installed

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (installed == null || tab == Tab.Home) {
                        Column {
                            Text("SudoOS", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Text(Ubuntu.NAME, style = MaterialTheme.typography.bodySmall)
                        }
                    } else {
                        Text(tab.label, fontWeight = FontWeight.SemiBold)
                    }
                },
                actions = {
                    if (installed == null) {
                        IconButton(onClick = openAbout) {
                            Icon(Icons.Outlined.Info, contentDescription = "About and open-source licenses")
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (installed != null) {
                NavigationBar {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t,
                            onClick = { tab = t },
                            icon = { Icon(t.icon, contentDescription = null) },
                            label = { Text(t.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (val s = state) {
                is UbuntuState.Installed -> when (tab) {
                    Tab.Home -> HomeTab(s, vm, openTerminal, openDesktop, installDesktop)
                    Tab.Display -> DisplayScreen(s.desktopInstalled, s.webAccessInstalled, installDesktop, installWebAccess)
                    Tab.Settings -> SettingsScreen(
                        userName = s.userName,
                        onCreateAccount = { tab = Tab.Home },
                        onReset = { confirmReset = true },
                        openAbout = openAbout,
                    )
                }
                else -> SetupScreen(s, vm)
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            icon = { Icon(Icons.Default.DeleteForever, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Reset Ubuntu?") },
            text = { Text("This deletes Ubuntu and everything you installed or saved inside it. Files in /sdcard are kept.") },
            confirmButton = {
                TextButton(onClick = { confirmReset = false; tab = Tab.Home; onStopLinux(); vm.uninstall {} }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
        )
    }
}

/** First run: install Ubuntu, show progress or the failure. */
@Composable
private fun SetupScreen(state: UbuntuState, vm: MainViewModel) {
    ScreenColumn {
        Column(
            Modifier.fillMaxWidth().padding(top = 32.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IconBadge(Icons.Default.Terminal, size = 80.dp)
            Text("Ubuntu in your pocket", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(
                "A full ${Ubuntu.NAME} with terminal and desktop. No root needed: it runs inside the app.",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
            )
        }
        when (state) {
            UbuntuState.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth())
            UbuntuState.NotInstalled -> {
                val context = LocalContext.current
                val items = remember { Requirements.check(context, Requirements.Target.Ubuntu) }
                val blocker = remember { Requirements.blocker(context, Requirements.Target.Ubuntu) }
                SettingsGroup {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Install Ubuntu", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Downloads Ubuntu ${Ubuntu.VERSION} (about 30 MB) and sets it up on this device.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (blocker != null) {
                            Text(blocker, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        }
                        Button(onClick = vm::install, enabled = blocker == null, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Download, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Install")
                        }
                    }
                }
                SectionHeader("This phone")
                SettingsGroup { RequirementRows(items) }
            }
            is UbuntuState.Installing -> SettingsGroup {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Setting up Ubuntu", style = MaterialTheme.typography.titleMedium)
                    Text(state.label, style = MaterialTheme.typography.bodyMedium)
                    if (state.fraction != null) {
                        LinearProgressIndicator(progress = { state.fraction }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    Text("Keep the app open until this finishes.", style = MaterialTheme.typography.bodySmall)
                }
            }
            is UbuntuState.Failed -> SettingsGroup {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Installation failed", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                    Text(state.message, style = MaterialTheme.typography.bodyMedium)
                    Button(onClick = vm::install, modifier = Modifier.fillMaxWidth()) { Text("Try again") }
                }
            }
            is UbuntuState.Installed -> Unit
        }
    }
}

@Composable
private fun HomeTab(
    s: UbuntuState.Installed,
    vm: MainViewModel,
    openTerminal: () -> Unit,
    openDesktop: () -> Unit,
    installDesktop: () -> Unit,
) {
    ScreenColumn {
        // Status
        SettingsGroup {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Default.CheckCircle)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(Ubuntu.NAME, style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (s.userName != null) "Ready · signed in as ${s.userName}" else "Ready · running as root",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    )
                }
            }
        }

        SectionHeader("Launch")
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LaunchTile(
                Modifier.weight(1f).fillMaxHeight(),
                Icons.Default.Terminal,
                "Terminal",
                if (s.userName != null) "Bash as ${s.userName}. Use sudo for admin tasks." else "Bash shell as root.",
                "Open",
                openTerminal,
            )
            if (s.desktopInstalled) {
                LaunchTile(
                    Modifier.weight(1f).fillMaxHeight(),
                    Icons.Default.Computer,
                    "Desktop",
                    "XFCE desktop with Firefox, files and apps.",
                    "Start",
                    openDesktop,
                )
            } else {
                LaunchTile(
                    Modifier.weight(1f).fillMaxHeight(),
                    Icons.Default.Download,
                    "Desktop",
                    "Install XFCE (about 400 MB download).",
                    "Set up",
                    installDesktop,
                )
            }
        }
        if (s.userName == null) {
            SectionHeader("Recommended")
            AccountCard(vm)
        }
    }
}

@Composable
private fun LaunchTile(
    modifier: Modifier,
    icon: ImageVector,
    title: String,
    body: String,
    action: String,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(16.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            IconBadge(icon)
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                modifier = Modifier.weight(1f),
            )
            FilledTonalButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(action) }
        }
    }
}
