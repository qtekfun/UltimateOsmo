package dev.konraditurbe.osmosis.state

import android.content.Context
import dev.konraditurbe.osmosis.rsdk.GpsService
import dev.konraditurbe.osmosis.rsdk.GpsSyncState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What holds the camera's BLE link outside a browse session. upstream: MainActivity.renderLock */
sealed interface LockState {
    data class Gps(val active: Boolean, val cameraName: String?) : LockState
}

/** GPS sync (and, later, the RTMP livestream): the services that lock the camera list while they run. */
class LiveServicesRepository(private val context: Context) {
    private val _lock = MutableStateFlow<LockState?>(null)
    val lock: StateFlow<LockState?> = _lock.asStateFlow()

    private val gpsListener = GpsSyncState.Listener { phase, name ->
        _lock.value = when (phase) {
            GpsSyncState.Phase.STOPPED -> null
            GpsSyncState.Phase.STARTING -> LockState.Gps(active = false, cameraName = name)
            GpsSyncState.Phase.ACTIVE -> LockState.Gps(active = true, cameraName = name)
        }
    }

    init { GpsSyncState.addListener(gpsListener) }

    val gpsLocked: Boolean get() = GpsSyncState.locked

    /** upstream: MainActivity.startGpsMode (after the permissions, which the screen asks for). */
    fun startGps(mac: String, name: String) {
        Logs.line("GPS sync: connecting R-SDK to $name ($mac)")
        GpsService.start(context, mac, name)
    }

    fun stop() {
        if (GpsSyncState.locked) GpsService.stop(context)
    }
}
