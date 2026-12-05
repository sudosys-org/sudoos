package com.sudosys.sudoos

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sudosys.sudoos.linux.LinuxEnv
import com.sudosys.sudoos.linux.Requirements
import com.sudosys.sudoos.linux.RootfsInstaller
import com.sudosys.sudoos.linux.UserAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface UbuntuState {
    data object Checking : UbuntuState
    data object NotInstalled : UbuntuState
    data class Installing(val label: String, val fraction: Float?) : UbuntuState
    data class Installed(
        val desktopInstalled: Boolean,
        val webAccessInstalled: Boolean = false,
        /** Linux user made with "Create your account"; null = still using root. */
        val userName: String? = null,
    ) : UbuntuState
    data class Failed(val message: String) : UbuntuState
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val env = LinuxEnv(app)
    private val _state = MutableStateFlow<UbuntuState>(UbuntuState.Checking)
    val state: StateFlow<UbuntuState> = _state
    private var job: Job? = null

    init { refresh() }

    fun refresh() {
        if (job?.isActive == true) return
        viewModelScope.launch {
            _state.value = withContext(Dispatchers.IO) {
                if (env.isInstalled) {
                    // Refresh helper scripts / config in case the app was updated
                    runCatching { RootfsInstaller.configure(getApplication(), env) }
                    UbuntuState.Installed(env.isDesktopInstalled, env.isWebAccessInstalled, env.userName)
                } else {
                    UbuntuState.NotInstalled
                }
            }
        }
    }

    fun install() {
        if (job?.isActive == true) return
        // Refuse on phones that can't run it, rather than let Android struggle (or fill the storage)
        Requirements.blocker(getApplication(), Requirements.Target.Ubuntu)?.let {
            _state.value = UbuntuState.Failed(it)
            return
        }
        job = viewModelScope.launch {
            _state.value = UbuntuState.Installing("Preparing…", null)
            try {
                RootfsInstaller(getApplication()).install { p ->
                    _state.value = when (p) {
                        is RootfsInstaller.Progress.Downloading -> UbuntuState.Installing(
                            "Downloading Ubuntu ${mb(p.bytes)} / ${mb(p.total)}", p.fraction,
                        )
                        RootfsInstaller.Progress.Verifying -> UbuntuState.Installing("Verifying download…", null)
                        is RootfsInstaller.Progress.Extracting -> UbuntuState.Installing("Unpacking…", p.fraction)
                        RootfsInstaller.Progress.Configuring -> UbuntuState.Installing("Configuring…", null)
                    }
                }
                _state.value = UbuntuState.Installed(env.isDesktopInstalled, env.isWebAccessInstalled, env.userName)
            } catch (e: Exception) {
                _state.value = UbuntuState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun uninstall(onDone: () -> Unit) {
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            _state.value = UbuntuState.Installing("Removing Ubuntu…", null)
            withContext(Dispatchers.IO) { RootfsInstaller.deleteTree(env.rootfs) }
            _state.value = UbuntuState.NotInstalled
            onDone()
        }
    }

    private fun mb(bytes: Long) = "%.1f MB".format(bytes / 1_048_576.0)

    /** Creates the Linux user account; [onDone] gets null on success or an error message. */
    fun createUser(name: String, password: String, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val error = withContext(Dispatchers.IO) {
                runCatching { UserAccount.create(env, name, password) }.getOrElse { it.message ?: "Failed." }
            }
            onDone(error)
            if (error == null) refresh()
        }
    }
}
