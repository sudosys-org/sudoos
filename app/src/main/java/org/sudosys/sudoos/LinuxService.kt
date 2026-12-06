package org.sudosys.sudoos

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import org.sudosys.sudoos.desktop.DesktopSettings
import org.sudosys.sudoos.desktop.SoundBridge
import org.sudosys.sudoos.desktop.VncDes
import org.sudosys.sudoos.linux.LinuxEnv
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Keeps Linux running while the UI is in the background: owns all terminal sessions and the
 * desktop (Xvnc + XFCE) process. Activities bind to it.
 */
class LinuxService : Service() {

    inner class LocalBinder : Binder() {
        val service: LinuxService get() = this@LinuxService
    }

    private val binder = LocalBinder()
    private lateinit var env: LinuxEnv
    private var wakeLock: PowerManager.WakeLock? = null

    val sessions = mutableListOf<TerminalSession>()

    /** Activity currently showing sessions; receives callbacks forwarded from [sessionClient]. */
    var uiClient: TerminalSessionClient? = null

    private var desktopProcess: Process? = null
    private val sound = SoundBridge(DesktopSettings.SOUND_PORT)
    private val _desktopRunning = MutableStateFlow(false)
    val desktopRunning: StateFlow<Boolean> = _desktopRunning

    override fun onCreate() {
        super.onCreate()
        env = LinuxEnv(this)
        createChannel(this)
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, buildNotification(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_EXIT -> {
                shutdown()
                return START_NOT_STICKY
            }
            ACTION_START_DESKTOP -> startDesktop(
                intent.getIntExtra("width", 1920), intent.getIntExtra("height", 1080),
                intent.getIntExtra("dpi", 96),
            )
            ACTION_RESTART_DESKTOP -> if (desktopProcess != null) restartDesktop()
            ACTION_STOP_DESKTOP -> stopDesktop()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        sessions.toList().forEach { it.finishIfRunning() }
        sessions.clear()
        stopDesktop()
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    // ---------------------------------------------------------------- terminal sessions

    fun createSession(argv: List<String> = env.loginShell()): TerminalSession {
        val session = TerminalSession(
            argv[0], filesDir.absolutePath, argv.toTypedArray(), env.hostEnv(), 5000, sessionClient,
        )
        session.mSessionName = "ubuntu ${sessions.size + 1}"
        sessions += session
        updateNotification()
        return session
    }

    fun removeSession(session: TerminalSession) {
        session.finishIfRunning()
        sessions.remove(session)
        updateNotification()
    }

    private val sessionClient = object : TerminalSessionClient {
        override fun onTextChanged(s: TerminalSession) { uiClient?.onTextChanged(s) }
        override fun onTitleChanged(s: TerminalSession) { uiClient?.onTitleChanged(s) }
        override fun onSessionFinished(s: TerminalSession) {
            val ui = uiClient
            if (ui != null) ui.onSessionFinished(s) else removeSession(s)
        }
        override fun onCopyTextToClipboard(s: TerminalSession, text: String?) { uiClient?.onCopyTextToClipboard(s, text) }
        override fun onPasteTextFromClipboard(s: TerminalSession?) { uiClient?.onPasteTextFromClipboard(s) }
        override fun onBell(s: TerminalSession) { uiClient?.onBell(s) }
        override fun onColorsChanged(s: TerminalSession) { uiClient?.onColorsChanged(s) }
        override fun onTerminalCursorStateChange(state: Boolean) { uiClient?.onTerminalCursorStateChange(state) }
        override fun getTerminalCursorStyle(): Int? = uiClient?.terminalCursorStyle
        override fun logError(tag: String?, message: String?) { Log.e(tag, message.orEmpty()) }
        override fun logWarn(tag: String?, message: String?) { Log.w(tag, message.orEmpty()) }
        override fun logInfo(tag: String?, message: String?) { Log.i(tag, message.orEmpty()) }
        override fun logDebug(tag: String?, message: String?) { Log.d(tag, message.orEmpty()) }
        override fun logVerbose(tag: String?, message: String?) { Log.v(tag, message.orEmpty()) }
        override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) { Log.e(tag, message, e) }
        override fun logStackTrace(tag: String?, e: Exception?) { Log.e(tag, "error", e) }
    }

    // ---------------------------------------------------------------- desktop

    /** How the desktop was started; Wi-Fi display changes need a restart to apply. */
    data class DesktopOptions(val lan: Boolean, val web: Boolean, val password: String?)

    @Volatile var desktopOptions: DesktopOptions? = null
        private set

    fun currentDesktopOptions(): DesktopOptions {
        val s = DesktopSettings(this)
        return if (s.wifiDisplay) DesktopOptions(true, s.browserAccess, s.wifiPassword)
        else DesktopOptions(false, false, null)
    }

    /** Starts Xvnc + XFCE inside Ubuntu at [width]x[height]. No-op if already running. */
    @Synchronized
    fun startDesktop(width: Int, height: Int, dpi: Int = 96) {
        if (desktopProcess?.isAlive == true) return
        desktopGeometry = Triple(width, height, dpi)
        val opts = currentDesktopOptions()
        if (opts.lan && opts.password != null) {
            val dir = File(env.rootfs, "etc/sudoos").apply { mkdirs() }
            File(dir, "vnc-passwd").apply {
                writeBytes(VncDes.passwordFile(opts.password))
                setReadable(false, false); setReadable(true, true)
            }
        }
        val argv = env.userCommand(
            listOf("/bin/bash", "/usr/local/bin/sudoos-desktop", "${width}x$height"),
            mapOf(
                "SUDOOS_LAN" to if (opts.lan) "1" else "0",
                "SUDOOS_WEB" to if (opts.web) "1" else "0",
                "SUDOOS_DPI" to dpi.toString(),
                "SUDOOS_VNC_PORT" to DesktopSettings.VNC_PORT.toString(),
                "SUDOOS_WEB_PORT" to DesktopSettings.WEB_PORT.toString(),
                "SUDOOS_SOUND_PORT" to DesktopSettings.SOUND_PORT.toString(),
            ),
        )
        val process = hostProcess(argv).redirectOutput(ProcessBuilder.Redirect.to(env.desktopLog)).start()
        desktopProcess = process
        desktopOptions = opts
        _desktopRunning.value = true
        sound.start()
        updateNotification()
        Thread({
            process.waitFor()
            synchronized(this) {
                if (desktopProcess === process) {
                    sound.stop()
                    desktopProcess = null
                    desktopOptions = null
                    _desktopRunning.value = false
                }
            }
            updateNotification()
        }, "desktop-watch").start()
    }

    fun stopDesktop(then: (() -> Unit)? = null) {
        val process = desktopProcess
        if (process == null) { then?.invoke(); return }
        Thread({
            // Ask the guest to shut down cleanly, then make sure proot is gone.
            runGuest("/usr/local/bin/sudoos-desktop stop", 5)
            if (!process.waitFor(3, TimeUnit.SECONDS)) process.destroyForcibly()
            process.waitFor(3, TimeUnit.SECONDS)
            then?.invoke()
        }, "desktop-stop").start()
    }

    /** Size and DPI the desktop was last started with (kept up to date by live resizes). */
    @Volatile var desktopGeometry = Triple(1920, 1080, 96)

    /** True while [restartDesktop] is stopping and starting the desktop; viewers should keep retrying. */
    @Volatile var desktopRestarting = false
        private set

    /** Restarts the desktop with the current settings (e.g. after turning Wi-Fi display on). */
    fun restartDesktop() {
        val (w, h, dpi) = desktopGeometry
        desktopRestarting = true
        stopDesktop {
            android.os.Handler(mainLooper).post {
                try { startDesktop(w, h, dpi) } finally { desktopRestarting = false }
            }
        }
    }

    /** Runs a short shell command inside Ubuntu and waits up to [timeoutSec]. */
    fun runGuest(command: String, timeoutSec: Long = 10, asUser: Boolean = false): Boolean = runCatching {
        val argv = listOf("/bin/bash", "-c", command)
        hostProcess(if (asUser) env.userCommand(argv) else env.prootCommand(argv))
            .redirectOutput(ProcessBuilder.Redirect.appendTo(env.desktopLog))
            .start()
            .waitFor(timeoutSec, TimeUnit.SECONDS)
    }.getOrDefault(false)

    /** Sets the desktop's font/UI DPI (96 = 100%) without restarting it. */
    fun setDesktopDpi(dpi: Int) {
        Thread({ runGuest("/usr/local/bin/sudoos-desktop dpi $dpi", asUser = true) }, "desktop-dpi").start()
    }

    private fun hostProcess(argv: List<String>): ProcessBuilder {
        val pb = ProcessBuilder(argv).directory(filesDir).redirectErrorStream(true)
        pb.environment().apply {
            clear()
            env.hostEnv().forEach { kv -> kv.split("=", limit = 2).let { put(it[0], it[1]) } }
        }
        return pb
    }

    val desktopLog: File get() = env.desktopLog

    // ---------------------------------------------------------------- wake lock / lifecycle

    fun setWakeLock(enabled: Boolean) {
        if (enabled) {
            if (wakeLock == null) {
                wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sudoos:linux")
            }
            wakeLock?.takeIf { !it.isHeld }?.acquire()
        } else {
            wakeLock?.takeIf { it.isHeld }?.release()
        }
        updateNotification()
    }

    val isWakeLockHeld get() = wakeLock?.isHeld == true

    private fun shutdown() {
        sessions.toList().forEach { it.finishIfRunning() }
        sessions.clear()
        stopDesktop()
        uiClient = null
        sendBroadcast(Intent(ACTION_EXITED).setPackage(packageName))
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // ---------------------------------------------------------------- notification

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val exit = PendingIntent.getService(
            this, 1, Intent(this, LinuxService::class.java).setAction(ACTION_EXIT), PendingIntent.FLAG_IMMUTABLE,
        )
        val parts = mutableListOf<String>()
        val n = sessions.size
        parts += if (n == 1) "1 terminal" else "$n terminals"
        if (_desktopRunning.value) {
            parts += if (desktopOptions?.lan == true) "desktop on Wi-Fi" else "desktop running"
        }
        if (isWakeLockHeld) parts += "wake lock held"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sudoos)
            .setContentTitle("Ubuntu is running")
            .setContentText(parts.joinToString(" · "))
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, "Exit", exit)
            .build()
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
    }

    companion object {
        private const val CHANNEL_ID = "linux"
        private const val NOTIFICATION_ID = 1
        const val ACTION_EXIT = "org.sudosys.sudoos.EXIT"
        const val ACTION_EXITED = "org.sudosys.sudoos.EXITED"
        const val ACTION_START_DESKTOP = "org.sudosys.sudoos.START_DESKTOP"
        const val ACTION_RESTART_DESKTOP = "org.sudosys.sudoos.RESTART_DESKTOP"
        const val ACTION_STOP_DESKTOP = "org.sudosys.sudoos.STOP_DESKTOP"

        /**
         * Closes [activity] when Linux is stopped (notification Exit, backup, restore, reset), so
         * no terminal or desktop window is left showing sessions that no longer exist.
         */
        fun closeOnExit(activity: androidx.activity.ComponentActivity) {
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = activity.finish()
            }
            androidx.core.content.ContextCompat.registerReceiver(
                activity, receiver, android.content.IntentFilter(ACTION_EXITED),
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            activity.lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
                override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
                    runCatching { activity.unregisterReceiver(receiver) }
                }
            })
        }

        fun createChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Linux session", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shown while Ubuntu is running"
                },
            )
        }
    }
}
