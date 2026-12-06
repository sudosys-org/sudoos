package org.sudosys.sudoos.update

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import org.sudosys.sudoos.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Sideloaded build: reads [VERSION_URL] on the SudoSys website, and if it names a newer
 * versionCode, offers to open the download. Android then installs the new APK over this one
 * (same signing key), keeping Ubuntu.
 *
 * version.json: {"versionCode": 2, "versionName": "0.2.0", "url": "https://sudosys.org/...apk", "notes": "..."}
 */
class Updater(private val activity: ComponentActivity) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.None)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private var downloadUrl: String? = null
    private var checked = false

    fun check() {
        if (checked) return // once per app start is plenty
        checked = true
        activity.lifecycleScope.launch {
            val json = withContext(Dispatchers.IO) { runCatching { fetch() }.getOrNull() } ?: return@launch
            val code = json.optInt("versionCode", 0)
            val url = json.optString("url")
            // Only ever send people to our own site
            if (code > BuildConfig.VERSION_CODE && url.startsWith(TRUSTED_PREFIX)) {
                downloadUrl = url
                _state.value = UpdateState.Available(
                    json.optString("versionName").ifBlank { null },
                    json.optString("notes").ifBlank { null },
                )
            }
        }
    }

    private fun fetch(): JSONObject {
        val c = URL(VERSION_URL).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 10_000
            c.setRequestProperty("Cache-Control", "no-cache")
            if (c.responseCode != 200) error("HTTP ${c.responseCode}")
            return JSONObject(c.inputStream.bufferedReader().use { it.readText().take(16_384) })
        } finally {
            c.disconnect()
        }
    }

    /** Opens the download in the browser; Android's installer does the rest. */
    fun startUpdate() {
        val url = downloadUrl ?: return
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    fun completeUpdate() = Unit

    companion object {
        const val VERSION_URL = "https://sudosys.org/sudoos/version.json"
        private const val TRUSTED_PREFIX = "https://sudosys.org/"
    }
}
