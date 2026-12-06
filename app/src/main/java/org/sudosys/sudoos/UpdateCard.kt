package org.sudosys.sudoos

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.sudosys.sudoos.update.UpdateState
import org.sudosys.sudoos.update.Updater

/** Shown on Home while a newer SudoOS is available, downloading or ready to install. */
@Composable
fun UpdateCard(updater: Updater) {
    val state by updater.state.collectAsState()
    if (state == UpdateState.None) return
    SettingsGroup {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(Icons.Default.SystemUpdate)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    when (val s = state) {
                        is UpdateState.Available -> {
                            Text(
                                "Update available" + (s.versionName?.let { " · $it" } ?: ""),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                s.notes ?: "A newer SudoOS is ready with fixes and improvements.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        is UpdateState.Downloading -> {
                            Text("Downloading update…", style = MaterialTheme.typography.titleMedium)
                            Text("You can keep using SudoOS.", style = MaterialTheme.typography.bodySmall)
                        }
                        UpdateState.ReadyToInstall -> {
                            Text("Update ready", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Restarting closes the terminal and desktop. Your Ubuntu files and apps stay.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        UpdateState.None -> Unit
                    }
                }
            }
            when (val s = state) {
                is UpdateState.Available -> Button(onClick = updater::startUpdate, modifier = Modifier.fillMaxWidth()) {
                    Text("Update")
                }
                is UpdateState.Downloading -> if (s.fraction != null) {
                    LinearProgressIndicator(progress = { s.fraction }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                UpdateState.ReadyToInstall -> Button(onClick = updater::completeUpdate, modifier = Modifier.fillMaxWidth()) {
                    Text("Restart and update")
                }
                UpdateState.None -> Unit
            }
        }
    }
}
