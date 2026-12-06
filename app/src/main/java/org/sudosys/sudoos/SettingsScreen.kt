package org.sudosys.sudoos

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import org.sudosys.sudoos.linux.Requirements

/** "Settings" tab: account, Android permissions, Ubuntu maintenance and about. */
@Composable
fun SettingsScreen(
    userName: String?,
    onCreateAccount: () -> Unit,
    onReset: () -> Unit,
    openAbout: () -> Unit,
) {
    val activity = LocalContext.current as MainActivity
    // Re-read permission state every time the screen is resumed (user may return from Settings)
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose { }
    }
    val hasFiles = remember(tick) { activity.hasAllFilesAccess }
    val noBatteryLimits = remember(tick) { activity.ignoresBatteryOptimizations }

    ScreenColumn {
        SectionHeader("Account")
        SettingsGroup {
            if (userName != null) {
                SettingRow(Icons.Default.Person, userName, "Administrator (sudo group) · sign-in user for terminal and desktop")
            } else {
                SettingRow(
                    Icons.Default.Person,
                    "Create your account",
                    "You are using root. Make your own user with sudo.",
                    onClick = onCreateAccount,
                    trailing = { Chevron() },
                )
            }
        }

        SectionHeader("Permissions")
        SettingsGroup {
            if (BuildConfig.FULL_ACCESS) {
                PermissionRow(
                    Icons.Default.Folder,
                    "Phone storage",
                    "Use /sdcard from Ubuntu",
                    granted = hasFiles,
                    onClick = activity::requestAllFilesAccess,
                )
                GroupDivider()
                PermissionRow(
                    Icons.Default.BatteryChargingFull,
                    "Run in background",
                    "Keep Linux running when the app is closed",
                    granted = noBatteryLimits,
                    onClick = activity::requestIgnoreBatteryOptimizations,
                )
            } else {
                SettingRow(Icons.Default.Folder, "Phone storage", "Inside Ubuntu, /sdcard is this app's folder in Android/data.")
            }
        }

        SectionHeader("Backup")
        SettingsGroup {
            SettingRow(
                Icons.Default.Backup,
                "Back up Ubuntu",
                "Save Ubuntu, or just your files, to a file you choose. Keep a copy off the phone.",
                onClick = activity::chooseBackup,
            )
            GroupDivider()
            SettingRow(
                Icons.Default.Restore,
                "Restore from backup",
                "Put back a backup made on this phone or another one",
                onClick = activity::chooseRestore,
            )
        }

        SectionHeader("Ubuntu")
        SettingsGroup {
            SettingRow(
                Icons.Default.Warning,
                "Apps or sound stopping by themselves?",
                "Android 12+ stops apps with more than 32 background processes. On Android 14+, turn on " +
                    "Developer options → \"Disable child process restrictions\". (Android 12–13: see the README.)",
                onClick = {
                    runCatching {
                        activity.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                    }.onFailure {
                        Toast.makeText(activity, "Turn on Developer options first", Toast.LENGTH_LONG).show()
                    }
                },
            )
            GroupDivider()
            SettingRow(
                Icons.Default.DeleteForever,
                "Reset Ubuntu",
                "Delete Ubuntu and everything installed in it",
                tint = MaterialTheme.colorScheme.error,
                onClick = onReset,
            )
        }

        SectionHeader("This phone")
        SettingsGroup {
            RequirementRows(remember(tick) { Requirements.check(activity, Requirements.Target.Desktop) })
        }

        SectionHeader("About")
        SettingsGroup {
            SettingRow(
                Icons.Default.Info,
                "About SudoOS",
                "Version ${BuildConfig.VERSION_NAME} · open-source licenses",
                onClick = openAbout,
                trailing = { Chevron() },
            )
        }

        TextButton(onClick = openAbout, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(
                "© ${Brand.COPYRIGHT_YEAR} ${Brand.COMPANY}",
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
        }
    }
}

@Composable
private fun PermissionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    onClick: () -> Unit,
) {
    SettingRow(icon, title, subtitle, onClick = if (granted) null else onClick) {
        if (granted) {
            Icon(Icons.Default.CheckCircle, contentDescription = "Allowed", tint = MaterialTheme.colorScheme.primary)
        } else {
            TextButton(onClick = onClick) { Text("Allow") }
        }
    }
}

@Composable
private fun Chevron() = Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
