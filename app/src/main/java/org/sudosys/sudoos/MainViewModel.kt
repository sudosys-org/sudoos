package org.sudosys.sudoos

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import android.net.Uri
import org.sudosys.sudoos.linux.Backup
import org.sudosys.sudoos.linux.LinuxEnv
import org.sudosys.sudoos.linux.Requirements
import org.sudosys.sudoos.linux.RootfsInstaller
import org.sudosys.sudoos.linux.UserAccount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface UbuntuState {
    data object Checking : UbuntuState
    data object NotInstalled : UbuntuState
    data class Installing(
        val label: String,
        val fraction: Float?,
        val title: String = "Setting up Ubuntu",
    ) : UbuntuState
    data class Installed(
        val desktopInstalled: Boolean,
        val webAccessInstalled: Boolean = false,
        /** Linux user made with "Create your account"; null = still using root. */
        val userName: String? = null,
    ) : UbuntuState
    data class Failed(val message: String) : UbuntuState
}

/** A one-off message for the user (result of a backup or restore). */
data class Notice(val title: String, val message: String)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val env = LinuxEnv(app)
    private val _state = MutableStateFlow<UbuntuState>(UbuntuState.Checking)
    val state: StateFlow<UbuntuState> = _state
    private var job: Job? = null
    private val _notice = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = _notice
    val busy get() = job?.isActive == true

    fun dismissNotice() { _notice.value = null }

    init { refresh() }

    fun refresh() {
        if (job?.isActive == true) return
        viewModelScope.launch {
            _state.value = withContext(Dispatchers.IO) {
                runCatching { Backup.recover(env) }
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

    // ------------------------------------------------------------------ backup and restore

    private fun installedState() =
        UbuntuState.Installed(env.isDesktopInstalled, env.isWebAccessInstalled, env.userName)

    /** Linux must already have been asked to stop: the files must not change while copying. */
    fun backup(kind: Backup.Kind, target: Uri) {
        if (busy) return
        job = viewModelScope.launch {
            val title = if (kind == Backup.Kind.Everything) "Backing up Ubuntu" else "Backing up home folders"
            _state.value = UbuntuState.Installing("Stopping Linux…", null, title)
            val result = runCatching {
                delay(STOP_WAIT_MS)
                withContext(Dispatchers.IO) {
                    Backup(getApplication(), env).backup(kind, target) { p ->
                        _state.value = UbuntuState.Installing(p.label, p.fraction, title)
                    }
                }
            }
            _state.value = installedState()
            _notice.value = result.fold(
                onSuccess = { r ->
                    Notice(
                        "Backup saved",
                        "Saved ${r.files} files (${Backup.sizeText(r.bytes)} before compression). " +
                            "Keep the file somewhere safe, such as a computer or cloud storage: it is deleted " +
                            "with the phone if you lose it." +
                            if (r.skipped.isEmpty()) "" else "\n\nCould not read ${r.skipped.size} file(s), for example " +
                                r.skipped.take(3).joinToString(", ") + ".",
                    )
                },
                onFailure = { e ->
                    runCatching { getApplication<Application>().contentResolver.delete(target, null, null) }
                    Notice("Backup failed", e.message ?: e.javaClass.simpleName)
                },
            )
        }
    }

    /** Reads what a backup file holds; [onResult] gets the info, or null after showing why it can't be used. */
    fun inspectBackup(source: Uri, onResult: (Backup.Info) -> Unit) {
        if (busy) return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val b = Backup(getApplication(), env)
                    val info = b.readInfo(source)
                    info to b.restoreProblem(info)
                }
            }
            result.fold(
                onSuccess = { (info, problem) ->
                    if (problem != null) _notice.value = Notice("Can't restore this backup", problem) else onResult(info)
                },
                onFailure = { _notice.value = Notice("Can't restore this backup", it.message ?: "Could not read the file.") },
            )
        }
    }

    /** Linux must already have been asked to stop. */
    fun restore(source: Uri, info: Backup.Info) {
        if (busy) return
        job = viewModelScope.launch {
            val title = "Restoring from backup"
            val wasInstalled = env.isInstalled
            _state.value = UbuntuState.Installing("Stopping Linux…", null, title)
            val result = runCatching {
                delay(STOP_WAIT_MS)
                withContext(Dispatchers.IO) {
                    Backup(getApplication(), env).restore(source, info) { p ->
                        _state.value = UbuntuState.Installing(p.label, p.fraction, title)
                    }
                }
            }
            _state.value = if (env.isInstalled) installedState() else UbuntuState.NotInstalled
            _notice.value = result.fold(
                onSuccess = {
                    val user = info.user
                    when {
                        info.kind == Backup.Kind.Everything -> Notice("Ubuntu restored", "Your Ubuntu is back as it was when the backup was made.")
                        user != null && user != env.userName -> Notice(
                            "Home folders restored",
                            "The files of \"$user\" are in /home/$user. Create your account with the user name " +
                                "\"$user\" (Home tab) to use them.",
                        )
                        else -> Notice("Home folders restored", "Your files and settings are back.")
                    }
                },
                onFailure = { e ->
                    Notice(
                        "Restore failed",
                        (e.message ?: e.javaClass.simpleName) +
                            if (wasInstalled && info.kind == Backup.Kind.Everything) "\n\nYour current Ubuntu was not changed." else "",
                    )
                },
            )
        }
    }

    private companion object {
        /** Time for LinuxService to end the terminal and desktop processes. */
        const val STOP_WAIT_MS = 1500L
    }
}
