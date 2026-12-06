package org.sudosys.sudoos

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
import androidx.compose.material.icons.filled.Restore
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
import org.sudosys.sudoos.about.AboutActivity
import org.sudosys.sudoos.desktop.DesktopActivity
import org.sudosys.sudoos.linux.Backup
import org.sudosys.sudoos.linux.Requirements
import org.sudosys.sudoos.linux.Ubuntu
import org.sudosys.sudoos.terminal.TerminalActivity
import org.sudosys.sudoos.update.Updater
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    // ------------------------------------------------------------------ backup and restore

    private var pendingBackupKind = Backup.Kind.Everything
    private val createBackupFile =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/gzip")) { uri ->
            if (uri != null) {
                stopLinux()
                vm.backup(pendingBackupKind, uri)
            }
        }
    private val openBackupFile =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) vm.inspectBackup(uri) { info -> confirmRestore(uri, info) }
        }

    private fun stopLinux() {
        startService(Intent(this, LinuxService::class.java).setAction(LinuxService.ACTION_EXIT))
    }

    fun chooseBackup() {
        if (vm.busy) return
        android.app.AlertDialog.Builder(this)
            .setTitle("Back up Ubuntu")
            .setItems(
                arrayOf(
                    "Everything: programs, settings and files (recommended)",
                    "Home folders only: your files and settings (smaller)",
                ),
            ) { _, which ->
                pendingBackupKind = if (which == 0) Backup.Kind.Everything else Backup.Kind.HomeOnly
                android.app.AlertDialog.Builder(this)
                    .setTitle("Linux will stop")
                    .setMessage(
                        "The terminal and desktop close while the backup is made, so nothing changes halfway. " +
                            "Next, choose where to save the backup file, for example Downloads.",
                    )
                    .setPositiveButton("Continue") { _, _ ->
                        createBackupFile.launch(Backup.suggestedName(pendingBackupKind))
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun chooseRestore() {
        if (vm.busy) return
        // Any type: file managers label .tar.gz differently; the file is checked after picking
        openBackupFile.launch(arrayOf("*/*"))
    }

    private fun confirmRestore(uri: android.net.Uri, info: Backup.Info) {
        val date = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
            .format(java.util.Date(info.created))
        val size = Backup.sizeText(info.bytes)
        val everything = info.kind == Backup.Kind.Everything
        val message = if (everything) {
            "Backup of all of Ubuntu from $date ($size).\n\n" +
                (if (vm.state.value is UbuntuState.Installed)
                    "This REPLACES the Ubuntu on this phone, including everything installed or saved since then. "
                else "") +
                "The terminal and desktop will close."
        } else {
            "Backup of the home folders from $date ($size).\n\nPuts back /home and /root. Files with the same " +
                "name are replaced; other files are kept. The terminal and desktop will close."
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Restore this backup?")
            .setMessage(message)
            .setPositiveButton("Restore") { _, _ ->
                stopLinux()
                vm.restore(uri, info)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        val updater = Updater(this)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                vm.refresh()
                updater.check()
            }
        }
        setContent {
            SudoTheme {
                HomeScreen(
                    vm = vm,
                    updater = updater,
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
                    onStopLinux = ::stopLinux,
                    onRestore = ::chooseRestore,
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
    updater: Updater,
    openTerminal: () -> Unit,
    installDesktop: () -> Unit,
    openDesktop: () -> Unit,
    installWebAccess: () -> Unit,
    openAbout: () -> Unit,
    onStopLinux: () -> Unit,
    onRestore: () -> Unit,
) {
    val state by vm.state.collectAsState()
    val notice by vm.notice.collectAsState()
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
                    Tab.Home -> HomeTab(s, vm, updater, openTerminal, openDesktop, installDesktop)
                    Tab.Display -> DisplayScreen(s.desktopInstalled, s.webAccessInstalled, installDesktop, installWebAccess)
                    Tab.Settings -> SettingsScreen(
                        userName = s.userName,
                        onCreateAccount = { tab = Tab.Home },
                        onReset = { confirmReset = true },
                        openAbout = openAbout,
                    )
                }
                else -> SetupScreen(s, vm, onRestore)
            }
        }
    }

    notice?.let { n ->
        AlertDialog(
            onDismissRequest = vm::dismissNotice,
            title = { Text(n.title) },
            text = { Text(n.message) },
            confirmButton = { TextButton(onClick = vm::dismissNotice) { Text("OK") } },
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            icon = { Icon(Icons.Default.DeleteForever, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Reset Ubuntu?") },
            text = {
                Text(
                    "This deletes Ubuntu and everything you installed or saved inside it. Files in /sdcard are " +
                        "kept. To keep a copy, use Settings → Back up Ubuntu first.",
                )
            },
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
private fun SetupScreen(state: UbuntuState, vm: MainViewModel, onRestore: () -> Unit) {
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
                SettingsGroup {
                    SettingRow(
                        Icons.Default.Restore,
                        "Restore from a backup",
                        "Moving from another phone, or reinstalling? Pick a SudoOS backup file.",
                        onClick = onRestore,
                    )
                }
                SectionHeader("This phone")
                SettingsGroup { RequirementRows(items) }
            }
            is UbuntuState.Installing -> SettingsGroup {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(state.title, style = MaterialTheme.typography.titleMedium)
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
    updater: Updater,
    openTerminal: () -> Unit,
    openDesktop: () -> Unit,
    installDesktop: () -> Unit,
) {
    ScreenColumn {
        UpdateCard(updater)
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
