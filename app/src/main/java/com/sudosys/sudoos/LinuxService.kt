package com.sudosys.sudoos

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
import com.sudosys.sudoos.linux.LinuxEnv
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
        if (intent?.action == ACTION_EXIT) {
            shutdown()
            return START_NOT_STICKY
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

    /** Starts Xvnc + XFCE inside Ubuntu at [width]x[height]. No-op if already running. */
    @Synchronized
    fun startDesktop(width: Int, height: Int) {
        if (desktopProcess?.isAlive == true) return
        val argv = env.prootCommand(
            listOf("/bin/bash", "/usr/local/bin/sudoos-desktop", "${width}x$height"),
        )
        val pb = ProcessBuilder(argv)
            .directory(filesDir)
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.to(env.desktopLog))
        pb.environment().apply {
            clear()
            env.hostEnv().forEach { kv -> kv.split("=", limit = 2).let { put(it[0], it[1]) } }
        }
        val process = pb.start()
        desktopProcess = process
        _desktopRunning.value = true
        updateNotification()
        Thread({
            process.waitFor()
            synchronized(this) {
                if (desktopProcess === process) desktopProcess = null
            }
            _desktopRunning.value = false
            updateNotification()
        }, "desktop-watch").start()
    }

    fun stopDesktop() {
        val process = desktopProcess ?: return
        Thread({
            // Ask the guest to shut down cleanly, then make sure proot is gone.
            runCatching {
                ProcessBuilder(env.prootCommand(listOf("/bin/bash", "/usr/local/bin/sudoos-desktop", "stop")))
                    .directory(filesDir)
                    .also { pb ->
                        pb.environment().clear()
                        env.hostEnv().forEach { kv -> kv.split("=", limit = 2).let { pb.environment()[it[0]] = it[1] } }
                    }
                    .redirectErrorStream(true)
                    .start()
                    .waitFor(5, TimeUnit.SECONDS)
            }
            if (!process.waitFor(3, TimeUnit.SECONDS)) process.destroyForcibly()
        }, "desktop-stop").start()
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
        if (_desktopRunning.value) parts += "desktop running"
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
        const val ACTION_EXIT = "com.sudosys.sudoos.EXIT"
        const val ACTION_EXITED = "com.sudosys.sudoos.EXITED"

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
