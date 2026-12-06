package org.sudosys.sudoos.update

/**
 * Whether a newer SudoOS is available. Each build channel has its own `Updater` (in the
 * `play` and `full` source sets) with the same API:
 *  - `state: StateFlow<UpdateState>`, `check()`, `startUpdate()`, `completeUpdate()`.
 *
 * Updating the app never touches Ubuntu: Android keeps the app's data (where Ubuntu lives)
 * when a newer version signed with the same key is installed.
 */
sealed interface UpdateState {
    data object None : UpdateState

    /** A newer version exists. [versionName]/[notes] when the channel provides them. */
    data class Available(val versionName: String?, val notes: String?) : UpdateState

    /** Downloading in the background (Play only). [fraction] null = unknown. */
    data class Downloading(val fraction: Float?) : UpdateState

    /** Downloaded: installing restarts the app (Play only). */
    data object ReadyToInstall : UpdateState
}
