package dev.konraditurbe.osmosis.state

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.konraditurbe.osmosis.R
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn

data class CamerasUiState(
    val cameras: List<CameraEntry> = emptyList(),
    val scanning: Boolean = false,
    val lock: LockState? = null,
    val connection: ConnectionState = ConnectionState(),
)

/** One-shot things the camera screen has to do. */
sealed interface CamerasEffect {
    data class Message(val text: Int, val arg: String? = null) : CamerasEffect
    data class RequestPermissions(val permissions: List<String>, val forGps: CameraEntry? = null) : CamerasEffect
    data object EnableBluetooth : CamerasEffect
    data class ConfirmUnrecognized(val entry: CameraEntry) : CamerasEffect
    data object OpenConnection : CamerasEffect
}

/** The camera list (home). upstream: MainActivity's selector, its row actions and the lock banner. */
class CamerasViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = AppGraph.get(app)
    private val scan = graph.scan
    private val connection = graph.connection
    private val live = graph.live

    private val _effects = Channel<CamerasEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    /** A shortcut asked for this camera: connect as soon as the scan sees it. upstream: autoPickMac */
    private var autoPickMac: String? = null

    val state: StateFlow<CamerasUiState> = combine(scan.state, live.lock, connection.state) { s, lock, conn ->
        CamerasUiState(s.cameras, s.scanning, lock, conn)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CamerasUiState())

    init {
        scan.onNewCamera = { d ->
            if (autoPickMac != null && d.device.address.equals(autoPickMac, ignoreCase = true) && !connection.state.value.active) {
                autoPickMac = null
                scan.state.value.cameras.firstOrNull { it.mac == d.device.address }?.let { connect(it, confirmed = false) }
            }
        }
        connection.onCameraSaved = { scan.rebuild(); Shortcuts.refresh(app) }
    }

    private fun send(e: CamerasEffect) { _effects.trySend(e) }

    private val adapter get() = getApplication<Application>().getSystemService(BluetoothManager::class.java)?.adapter

    /** upstream: MainActivity.requiredPerms */
    fun requiredPermissions(): List<String> =
        if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else listOf(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun missing(perms: List<String>) = perms.filter {
        ContextCompat.checkSelfPermission(getApplication(), it) != PackageManager.PERMISSION_GRANTED
    }

    /** upstream: MainActivity.startCameraScan */
    fun scan(autoPick: String? = null) {
        if (autoPick != null) autoPickMac = autoPick
        val a = adapter ?: run { Logs.line("No Bluetooth adapter."); send(CamerasEffect.Message(R.string.no_bluetooth)); return }
        if (!a.isEnabled) { Logs.line("Bluetooth is OFF — prompting to enable."); send(CamerasEffect.EnableBluetooth); return }
        val need = missing(requiredPermissions())
        if (need.isNotEmpty()) { send(CamerasEffect.RequestPermissions(need)); return }
        if (connection.state.value.active) return
        scan.start(a)
    }

    fun bluetoothOn(): Boolean = adapter?.isEnabled == true

    /** upstream: MainActivity.onCamRowClick + onCameraChosen's checks */
    fun connect(entry: CameraEntry, confirmed: Boolean) {
        if (live.gpsLocked) { send(CamerasEffect.Message(R.string.gps_active_select_blocked)); return }
        val device = entry.device ?: run {
            send(CamerasEffect.Message(R.string.camera_not_in_range, entry.name ?: entry.mac)); return
        }
        if (!entry.model.recognized && !confirmed) {
            val label = entry.name ?: entry.mac
            Logs.line("unrecognized model: $label (${entry.mac}) — asking before connecting")
            send(CamerasEffect.ConfirmUnrecognized(entry)); return
        }
        if (!entry.model.recognized) Logs.line("unrecognized model: connecting anyway with the generic camera defaults")
        scan.stop()
        connection.connect(device, scan.discovered(entry.mac), entry.name)
        send(CamerasEffect.OpenConnection)
    }

    /** upstream: MainActivity.forgetCamera */
    fun forget(entry: CameraEntry) {
        graph.savedCameras.remove(entry.mac)
        graph.prefs.edit().remove("pass_${entry.mac}").apply()
        Logs.line("Forgot ${entry.name ?: entry.mac}")
        Shortcuts.refresh(getApplication())
        scan.rebuild()
    }

    /** upstream: MainActivity.onCamRowGps + startGpsMode */
    fun startGps(entry: CameraEntry) {
        if (!entry.model.gpsSync) return
        if (live.gpsLocked) { send(CamerasEffect.Message(R.string.gps_active_select_blocked)); return }
        if (entry.device == null && !entry.saved) {
            send(CamerasEffect.Message(R.string.camera_not_in_range, entry.name ?: entry.mac)); return
        }
        val need = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS)
        val miss = missing(need)
        if (miss.isNotEmpty()) { send(CamerasEffect.RequestPermissions(miss, forGps = entry)); return }
        // Free the camera's single BLE link first, as upstream does.
        connection.disconnect()
        live.startGps(entry.mac, entry.name ?: entry.mac)
        send(CamerasEffect.Message(R.string.gps_sync_starting, entry.name ?: entry.mac))
    }

    fun stopLock() = live.stop()

    override fun onCleared() {
        scan.stop()
        scan.onNewCamera = null
    }
}
