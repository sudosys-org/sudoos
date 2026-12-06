package org.sudosys.sudoos

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.core.content.ContextCompat

/** Starts [LinuxService] in the foreground (if needed) and binds to it. */
class ServiceBinding(
    private val context: Context,
    private val onConnected: (LinuxService) -> Unit,
) : ServiceConnection {
    var service: LinuxService? = null
        private set
    private var bound = false

    fun bind() {
        val intent = Intent(context, LinuxService::class.java)
        ContextCompat.startForegroundService(context, intent)
        bound = context.bindService(intent, this, Context.BIND_AUTO_CREATE)
    }

    fun unbind() {
        if (bound) context.unbindService(this)
        bound = false
        service = null
    }

    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
        val s = (binder as LinuxService.LocalBinder).service
        service = s
        onConnected(s)
    }

    override fun onServiceDisconnected(name: ComponentName?) {
        service = null
    }
}
