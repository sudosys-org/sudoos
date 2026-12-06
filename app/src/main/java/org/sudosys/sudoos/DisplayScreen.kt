package org.sudosys.sudoos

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.sudosys.sudoos.desktop.DesktopActivity
import org.sudosys.sudoos.desktop.DesktopSettings
import org.sudosys.sudoos.terminal.TerminalActivity

/** "Display" tab: monitors, TV mirroring, scaling, Wi-Fi display and touch controls. */
@Composable
fun DisplayScreen(
    desktopInstalled: Boolean,
    webAccessInstalled: Boolean,
    installDesktop: () -> Unit,
    installWebAccess: () -> Unit,
) {
    if (!desktopInstalled) {
        ScreenColumn {
            Column(
                Modifier.fillMaxWidth().padding(top = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconBadge(Icons.Default.DesktopWindows, size = 72.dp)
                Text("No desktop yet", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Set up the XFCE desktop to use monitors, TV mirroring and Wi-Fi display.",
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
                Button(onClick = installDesktop) { Text("Set up desktop") }
            }
        }
        return
    }

    val context = LocalContext.current
    val settings = remember { DesktopSettings(context) }
    var scale by remember { mutableStateOf(settings.scale) }
    var fps by remember { mutableIntStateOf(settings.maxFps) }
    var phoneWidth by remember { mutableIntStateOf(settings.phoneWidth) }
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

    ScreenColumn {
        SectionHeader("Monitor & TV")
        SettingsGroup {
            SettingRow(
                Icons.Default.DesktopWindows,
                if (monitor != null) "Connected: ${monitor.name}" else "No monitor connected",
                if (monitor != null) null else "Plug in a USB-C/HDMI monitor, or use TV mirroring below.",
            )
            if (monitor != null && canLaunchOn(context)) {
                Row(
                    Modifier.padding(start = 56.dp, end = 16.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(onClick = { launchOn(context, monitor, DesktopActivity::class.java) }) {
                        Text("Desktop window")
                    }
                    OutlinedButton(onClick = { launchOn(context, monitor, TerminalActivity::class.java) }) {
                        Text("Terminal window")
                    }
                }
            }
            GroupDivider()
            SwitchRow(
                Icons.Default.Computer,
                "Use external monitor",
                "Desktop full-screen on the monitor; this phone becomes the touchpad.",
                monitorMode,
            ) { monitorMode = it; settings.monitorMode = it }
            GroupDivider()
            SwitchRow(
                Icons.Default.Cast,
                "TV mirroring (16:9)",
                "Keeps the desktop at 1920×1080 for Smart View, Miracast or mirror cables.",
                tvMirror,
            ) { tvMirror = it; settings.tvMirror = it }
        }

        SectionHeader("Scaling")
        SettingsGroup {
            SettingRow(Icons.Default.ZoomIn, "Desktop scale on big screens", "Text and icon size on monitors and TVs.")
            Row(
                Modifier
                    .padding(start = 56.dp, end = 16.dp, bottom = 12.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(0f to "Auto", 1f to "100%", 1.25f to "125%", 1.5f to "150%", 2f to "200%").forEach { (v, label) ->
                    FilterChip(
                        selected = scale == v,
                        onClick = { scale = v; settings.scale = v },
                        label = { Text(label, maxLines = 1, softWrap = false) },
                    )
                }
            }
        }

        SectionHeader("Performance")
        SettingsGroup {
            SettingRow(
                Icons.Default.Speed,
                "Screen updates",
                "30 per second leaves more power for your apps and battery. 60 is smoother on fast phones.",
            )
            Row(
                Modifier.padding(start = 56.dp, end = 16.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(30 to "30 fps · lighter", 60 to "60 fps · smoother").forEach { (v, label) ->
                    FilterChip(
                        selected = fps == v,
                        onClick = { fps = v; settings.maxFps = v },
                        label = { Text(label, maxLines = 1, softWrap = false) },
                    )
                }
            }
            GroupDivider()
            SettingRow(
                Icons.Default.AspectRatio,
                "Desktop size on the phone",
                "Fewer pixels: bigger text and less to draw.",
            )
            Row(
                Modifier.padding(start = 56.dp, end = 16.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(1600 to "Sharp · 1600", 1280 to "Faster · 1280").forEach { (v, label) ->
                    FilterChip(
                        selected = phoneWidth == v,
                        onClick = { phoneWidth = v; settings.phoneWidth = v },
                        label = { Text(label, maxLines = 1, softWrap = false) },
                    )
                }
            }
        }

        if (BuildConfig.FULL_ACCESS) {
            SectionHeader("Wi-Fi display")
            SettingsGroup {
                SwitchRow(
                    Icons.Default.Wifi,
                    "Wi-Fi display",
                    "View the desktop on a TV, laptop or PC on the same Wi-Fi with a VNC viewer. Password protected.",
                    wifi,
                ) { wifi = it; settings.wifiDisplay = it; restartDesktop() }

                if (wifi) {
                    val ips = remember { DesktopSettings.localAddresses() }
                    SelectionContainer {
                        Column(
                            Modifier.padding(start = 56.dp, end = 16.dp, bottom = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (ips.isEmpty()) {
                                Text(
                                    "Connect to Wi-Fi (or turn on the hotspot) to get an address.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            ips.forEach { ip ->
                                Text("VNC  $ip:${DesktopSettings.VNC_PORT}", fontFamily = FontFamily.Monospace)
                                if (browser && webAccessInstalled) {
                                    Text(
                                        "Web  http://$ip:${DesktopSettings.WEB_PORT}/vnc.html",
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                            }
                            Text("Password  $password", fontFamily = FontFamily.Monospace)
                        }
                    }
                    Row(
                        Modifier.padding(start = 48.dp, end = 8.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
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
                    GroupDivider()
                    SwitchRow(
                        Icons.Default.Language,
                        "Browser access",
                        "Also open the desktop in any web browser (noVNC).",
                        browser,
                    ) { browser = it; settings.browserAccess = it; restartDesktop() }
                    if (browser && !webAccessInstalled) {
                        OutlinedButton(
                            onClick = installWebAccess,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 56.dp, end = 16.dp, bottom = 12.dp),
                        ) { Text("Install browser access (about 5 MB)") }
                    }
                }
            }
        }

        SectionHeader("Controls")
        SettingsGroup {
            SettingRow(
                Icons.Default.TouchApp,
                "Touch",
                "Tap to click · long-press or two-finger tap to right-click · two-finger drag to scroll · pinch to zoom",
            )
            GroupDivider()
            SettingRow(
                Icons.Default.Keyboard,
                "Keyboard",
                "USB or Bluetooth keyboards work in the terminal and the desktop.",
            )
            GroupDivider()
            SettingRow(
                Icons.Default.Mouse,
                "Mouse",
                "Right button right-clicks · Ctrl+Alt releases a captured mouse.",
            )
        }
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
