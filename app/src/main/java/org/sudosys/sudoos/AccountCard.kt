package org.sudosys.sudoos

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import org.sudosys.sudoos.linux.UserAccount

/** "Create your account": a normal Linux user with sudo, instead of working as root. */
@Composable
fun AccountCard(vm: MainViewModel) {
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf("") }
    // Passwords are deliberately not saveable: they are never written to the saved-state bundle
    var password by androidx.compose.runtime.remember { mutableStateOf("") }
    var confirm by androidx.compose.runtime.remember { mutableStateOf("") }
    var tried by rememberSaveable { mutableStateOf(false) }
    var busy by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    val nameProblem = UserAccount.nameProblem(name)
    val passwordProblem = UserAccount.passwordProblem(password, confirm)

    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Person, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(12.dp))
                Text("Create your account", style = MaterialTheme.typography.titleMedium)
            }
            Text(
                "Work as your own user instead of root. Admin commands use sudo and this password.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.lowercase().filterNot(Char::isWhitespace).take(32) },
                label = { Text("User name") },
                singleLine = true,
                enabled = !busy,
                isError = tried && nameProblem != null,
                supportingText = { if (tried && nameProblem != null) Text(nameProblem) },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password") },
                singleLine = true,
                enabled = !busy,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = confirm,
                onValueChange = { confirm = it },
                label = { Text("Confirm password") },
                singleLine = true,
                enabled = !busy,
                isError = tried && passwordProblem != null,
                supportingText = { if (tried && passwordProblem != null) Text(passwordProblem) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth(),
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Button(
                onClick = {
                    tried = true
                    if (nameProblem != null || passwordProblem != null) return@Button
                    busy = true
                    error = null
                    vm.createUser(name, password) { result ->
                        busy = false
                        error = result
                        if (result == null) {
                            password = ""; confirm = ""
                            // A running desktop restarts as the new user
                            context.startService(
                                Intent(context, LinuxService::class.java).setAction(LinuxService.ACTION_RESTART_DESKTOP),
                            )
                        }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Setting up (installs sudo)…")
                } else {
                    Text("Create account")
                }
            }
        }
    }
}
