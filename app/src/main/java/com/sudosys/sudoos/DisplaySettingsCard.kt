package com.sudosys.sudoos

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.sudosys.sudoos.desktop.DesktopActivity
import com.sudosys.sudoos.desktop.DesktopSettings
import com.sudosys.sudoos.terminal.TerminalActivity

/** Settings for external monitors, desktop scaling and Wi-Fi display. */
@Composable
fun DisplaySettingsCard(webAccessInstalled: Boolean, installWebAccess: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { DesktopSettings(context) }
    var scale by remember { mutableStateOf(settings.scale) }
    var monitorMode by remember { mutableStateOf(settings.monitorMode) }
    var tvMirror by remember { mutableStateOf(settings.tvMirror) }
    var wifi by remember { mutableStateOf(settings.wifiDisplay) }
    var browser by remember { mutableStateOf(settings.browserAccess) }
    var password by remember { mutableStateOf(settings.wifiPassword) }

    // Track connected external displays so the "open on monitor" buttons appear when one is plugged in
    var displaysTick by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val dm = context.getSystemService(DisplayManager::class.java)
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(id: Int) { displaysTick++ }
            override fun onDisplayRemoved(id: Int) { displaysTick++ }
            override fun onDisplayChanged(id: Int) {}
        }
        dm.registerDisplayListener(listener, null)
        onDispose { dm.unregisterDisplayListener(listener) }
    }
    val monitor = remember(displaysTick) { externalDisplay(context) }

    fun restartDesktop() {
        context.startService(
            Intent(context, LinuxService::class.java).setAction(LinuxService.ACTION_RESTART_DESKTOP),
        )
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Keyboard, mouse & monitor", style = MaterialTheme.typography.titleMedium)
            Text(
                "Plug in or pair a keyboard and mouse: they work in the terminal and the desktop. " +
                    "Right mouse button right-clicks; Ctrl+Alt releases a captured mouse.",
                style = MaterialTheme.typography.bodySmall,
            )

            if (monitor != null) {
                Text("Monitor connected: ${monitor.name}", color = MaterialTheme.colorScheme.primary)
                if (canLaunchOn(context)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { launchOn(context, monitor, DesktopActivity::class.java) }) {
                            Text("Desktop window")
                        }
                        OutlinedButton(onClick = { launchOn(context, monitor, TerminalActivity::class.java) }) {
                            Text("Terminal window")
                        }
                    }
                }
            }

            ToggleRow(
                "Use external monitor",
                "Show the desktop full-screen on a connected monitor; this phone becomes the touchpad.",
                monitorMode,
            ) { monitorMode = it; settings.monitorMode = it }

            ToggleRow(
                "TV mirroring (16:9)",
                "For screen mirroring (Smart View, Miracast dongles, USB mirror cables): the desktop " +
                    "stays 1920×1080 so the TV shows it full-screen. Also on the desktop toolbar (TV 16:9).",
                tvMirror,
            ) { tvMirror = it; settings.tvMirror = it }

            Text("Desktop scale on big screens", style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0f to "Auto", 1f to "100%", 1.25f to "125%", 1.5f to "150%", 2f to "200%").forEach { (v, label) ->
                    FilterChip(
                        selected = scale == v,
                        onClick = { scale = v; settings.scale = v },
                        label = { Text(label, maxLines = 1, softWrap = false) },
                    )
                }
            }

            if (BuildConfig.FULL_ACCESS) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                ToggleRow(
                    "Wi-Fi display",
                    "Show the desktop on a TV, laptop or PC on the same Wi-Fi with a VNC viewer " +
                        "(e.g. TigerVNC, RealVNC) or a web browser. Password protected.",
                    wifi,
                ) { wifi = it; settings.wifiDisplay = it; restartDesktop() }

                if (wifi) {
                    val ips = remember { DesktopSettings.localAddresses() }
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (ips.isEmpty()) {
                                Text("Connect to Wi-Fi (or turn on the hotspot) to get an address.")
                            }
                            ips.forEach { ip ->
                                Text("VNC viewer:  $ip:${DesktopSettings.VNC_PORT}", fontFamily = FontFamily.Monospace)
                                if (browser && webAccessInstalled) {
                                    Text(
                                        "Browser:  http://$ip:${DesktopSettings.WEB_PORT}/vnc.html",
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                            }
                            Text("Password:  $password", fontFamily = FontFamily.Monospace)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { password = settings.regeneratePassword(); restartDesktop() }) {
                            Text("New password")
                        }
                        TextButton(onClick = {
                            context.startService(
                                Intent(context, LinuxService::class.java)
                                    .setAction(LinuxService.ACTION_START_DESKTOP)
                                    .putExtra("width", 1920).putExtra("height", 1080),
                            )
                            Toast.makeText(context, "Desktop started at 1920×1080", Toast.LENGTH_SHORT).show()
                        }) { Text("Start desktop") }
                    }
                    ToggleRow(
                        "Browser access",
                        "Also open the desktop in any web browser (noVNC).",
                        browser,
                    ) { browser = it; settings.browserAccess = it; restartDesktop() }
                    if (browser && !webAccessInstalled) {
                        OutlinedButton(onClick = installWebAccess, modifier = Modifier.fillMaxWidth()) {
                            Text("Install browser access (about 5 MB)")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(body, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun externalDisplay(context: Context): Display? =
    context.getSystemService(DisplayManager::class.java)
        .getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
        .firstOrNull()

private fun canLaunchOn(context: Context) =
    context.packageManager.hasSystemFeature(PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS)

/** Open [cls] as its own window on [display] (desktop mode / DeX style). */
private fun launchOn(context: Context, display: Display, cls: Class<*>) {
    val options = ActivityOptions.makeBasic().setLaunchDisplayId(display.displayId)
    val intent = Intent(context, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent, options.toBundle())
    } catch (e: SecurityException) {
        Toast.makeText(context, "This phone can't open windows on that display", Toast.LENGTH_LONG).show()
    }
}
