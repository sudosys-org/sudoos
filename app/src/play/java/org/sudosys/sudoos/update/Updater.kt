package org.sudosys.sudoos.update

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Google Play build: Play's in-app updates, "flexible" flow. The update downloads in the
 * background while SudoOS keeps running; the user then chooses when to restart into it.
 * Create in onCreate (it registers an activity result launcher).
 */
class Updater(activity: ComponentActivity) {
    private val manager = AppUpdateManagerFactory.create(activity)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.None)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private var info: AppUpdateInfo? = null

    private val launcher = activity.registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result -> if (result.resultCode != Activity.RESULT_OK) check() } // declined or failed

    private val listener = InstallStateUpdatedListener { s ->
        when (s.installStatus()) {
            InstallStatus.PENDING, InstallStatus.DOWNLOADING -> _state.value = UpdateState.Downloading(
                if (s.totalBytesToDownload() > 0) s.bytesDownloaded().toFloat() / s.totalBytesToDownload() else null,
            )
            InstallStatus.DOWNLOADED -> _state.value = UpdateState.ReadyToInstall
            InstallStatus.FAILED, InstallStatus.CANCELED -> check()
            else -> Unit
        }
    }

    init {
        manager.registerListener(listener)
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) = manager.unregisterListener(listener)
        })
    }

    /** Asks Play whether an update exists (fails quietly when not installed from Play). */
    fun check() {
        manager.appUpdateInfo.addOnSuccessListener { i ->
            info = i
            _state.value = when {
                i.installStatus() == InstallStatus.DOWNLOADED -> UpdateState.ReadyToInstall
                i.installStatus() == InstallStatus.DOWNLOADING -> UpdateState.Downloading(null)
                i.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE &&
                    i.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) -> UpdateState.Available(null, null)
                else -> UpdateState.None
            }
        }.addOnFailureListener { _state.value = UpdateState.None }
    }

    /** Shows Play's update dialog; the download then runs in the background. */
    fun startUpdate() {
        val i = info ?: return check()
        runCatching {
            manager.startUpdateFlowForResult(i, launcher, AppUpdateOptions.newBuilder(AppUpdateType.FLEXIBLE).build())
        }.onFailure { check() }
    }

    /** Installs the downloaded update; Android restarts the app. */
    fun completeUpdate() {
        manager.completeUpdate()
    }
}
