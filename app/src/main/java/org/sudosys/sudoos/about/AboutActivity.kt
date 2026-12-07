package org.sudosys.sudoos.about

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.sudosys.sudoos.Brand
import org.sudosys.sudoos.BuildConfig
import org.sudosys.sudoos.SudoTheme

/** About SudoOS: company, version, and credits/licenses for the open-source software used. */
class AboutActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { SudoTheme { AboutScreen(onBack = ::finish) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AboutScreen(onBack: () -> Unit) {
    var showing by remember { mutableStateOf<Pair<Credit, String>?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("About") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("SudoOS", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary)
            Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
            Text("© ${Brand.COPYRIGHT_YEAR} ${Brand.COMPANY}", style = MaterialTheme.typography.bodyMedium)

            SourceCard(onLicense = { showing = SUDOOS_CREDIT to "Apache-2.0.txt" })

            SectionTitle("Open-source acknowledgements")
            Text(
                "SudoOS is built on the work of the open-source projects below. Our thanks go to " +
                    "their authors and contributors. Tap a project to read its license.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Credits.bundled.forEach { CreditCard(it) { file -> showing = it to file } }

            SectionTitle("Downloaded when you choose to install them")
            Text(
                "These are not included in the app. SudoOS downloads them from their official " +
                    "sources when you set up Ubuntu and the desktop.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Credits.downloaded.forEach { CreditCard(it) { file -> showing = it to file } }

            Text(
                "Ubuntu is a registered trademark of Canonical Ltd. SudoOS is an independent product of " +
                    "${Brand.COMPANY} and is not affiliated with or endorsed by Canonical, the Xfce " +
                    "project, the TigerVNC project or Termux.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            )
            Text(
                "Source code for the GPL-licensed PRoot binary in this app: " +
                    "https://github.com/termux/proot (or ask ${Brand.COMPANY} for a copy).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            )
        }
    }

    showing?.let { (credit, file) -> LicenseDialog(credit, file) { showing = null } }
}

private val SUDOOS_CREDIT = Credit(
    name = "SudoOS",
    usedFor = "This app",
    copyright = "© ${Brand.COPYRIGHT_YEAR} ${Brand.COMPANY}",
    license = "Apache License 2.0",
    url = Brand.SOURCE_URL,
    licenseFiles = listOf("Apache-2.0.txt"),
)

/** SudoOS is open source: link to its repository and license. */
@Composable
private fun SourceCard(onLicense: () -> Unit) {
    val context = LocalContext.current
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Open source", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                "SudoOS is open source under the Apache License 2.0. Read the code, report a bug " +
                    "or contribute on GitHub.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("github.com/sudosys-org/sudoos", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary)
            Row {
                TextButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Brand.SOURCE_URL)))
                }) { Text("Source code") }
                TextButton(onClick = onLicense) { Text("View license") }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 12.dp))
}

@Composable
private fun CreditCard(credit: Credit, onLicense: (String) -> Unit) {
    val context = LocalContext.current
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(credit.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(credit.usedFor, style = MaterialTheme.typography.bodySmall)
            Text(credit.copyright, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
            Text(credit.license, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary)
            Row {
                credit.licenseFiles.forEach { file ->
                    TextButton(onClick = { onLicense(file) }) {
                        Text(if (credit.licenseFiles.size > 1) file.removeSuffix(".txt") else "View license")
                    }
                }
                TextButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(credit.url)))
                }) { Text("Website") }
            }
        }
    }
}

@Composable
private fun LicenseDialog(credit: Credit, file: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val text = remember(file) {
        runCatching { context.assets.open("licenses/$file").bufferedReader().use { it.readText() } }
            .getOrElse { "License text not found: $file" }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(credit.name) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState())) {
                Text(text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
