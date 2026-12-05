package com.sudosys.sudoos.desktop

import android.content.Context
import com.sudosys.sudoos.BuildConfig
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom

/** User settings for the Linux desktop. */
class DesktopSettings(context: Context) {
    private val prefs = context.getSharedPreferences("desktop", Context.MODE_PRIVATE)

    /** UI scale for large screens; 0 = automatic. */
    var scale: Float
        get() = prefs.getFloat("scale", 0f)
        set(v) = prefs.edit().putFloat("scale", v).apply()

    /** Most desktop updates per second: 30 is lighter for slower phones, 60 is smoother. */
    var maxFps: Int
        get() = prefs.getInt("max_fps", defaultFps)
        set(v) = prefs.edit().putInt("max_fps", v).apply()

    /**
     * Width of the desktop on the phone's own screen (landscape, long side). Fewer pixels means
     * less for Firefox, Xvnc and the app to draw (and bigger text); Android scales the picture up.
     */
    var phoneWidth: Int
        get() = prefs.getInt("phone_width", 1600)
        set(v) = prefs.edit().putInt("phone_width", v).apply()

    // Phones with 8 GB of RAM or more are fast enough for 60 by default
    private val defaultFps = run {
        val mi = android.app.ActivityManager.MemoryInfo()
        context.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(mi)
        if (mi.totalMem >= 7L * 1024 * 1024 * 1024) 60 else 30
    }

    /** Show the desktop on an external monitor (phone becomes a touchpad) when one is connected. */
    var monitorMode: Boolean
        get() = prefs.getBoolean("monitor_mode", true)
        set(v) = prefs.edit().putBoolean("monitor_mode", v).apply()

    /**
     * TV mirroring: keep the desktop at 1920x1080 (16:9) on the phone, letterboxed, so a TV that only
     * mirrors the phone screen (Smart View, Miracast dongles, USB "mirror" cables) shows a full desktop.
     */
    var tvMirror: Boolean
        get() = prefs.getBoolean("tv_mirror", false)
        set(v) = prefs.edit().putBoolean("tv_mirror", v).apply()

    /** Let other devices on the network view the desktop (sideload build only). */
    var wifiDisplay: Boolean
        get() = BuildConfig.FULL_ACCESS && prefs.getBoolean("wifi_display", false)
        set(v) = prefs.edit().putBoolean("wifi_display", v).apply()

    /** Also serve the desktop to web browsers (noVNC) while Wi-Fi display is on. */
    var browserAccess: Boolean
        get() = prefs.getBoolean("browser_access", true)
        set(v) = prefs.edit().putBoolean("browser_access", v).apply()

    /** Password for Wi-Fi display (VNC passwords are at most 8 characters). */
    val wifiPassword: String
        get() = prefs.getString("wifi_password", null) ?: newPassword().also {
            prefs.edit().putString("wifi_password", it).apply()
        }

    fun regeneratePassword(): String = newPassword().also { prefs.edit().putString("wifi_password", it).apply() }

    private fun newPassword(): String {
        val chars = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val rnd = SecureRandom()
        return String(CharArray(8) { chars[rnd.nextInt(chars.length)] })
    }

    companion object {
        const val VNC_PORT = 5901
        const val WEB_PORT = 6080
        /** Local-only PCM stream from PulseAudio (see SoundBridge). */
        const val SOUND_PORT = 4714

        /** Scale chosen automatically for an external display of [widthPx] pixels. */
        fun autoMonitorScale(widthPx: Int, heightPx: Int): Float {
            val long = maxOf(widthPx, heightPx)
            return when {
                long <= 2000 -> 1f
                long <= 2700 -> 1.25f
                long <= 4000 -> 1.5f
                else -> 2f
            }
        }

        /** IPv4 addresses other devices can reach this phone at (Wi-Fi, hotspot, Ethernet). */
        fun localAddresses(): List<String> = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .filter { n -> listOf("wlan", "ap", "swlan", "eth", "rndis", "softap").any { n.name.startsWith(it) } }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .map { it.hostAddress!! }
        }.getOrDefault(emptyList())
    }
}
