package dev.konraditurbe.osmosis.state

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import android.net.wifi.WifiManager
import dev.konraditurbe.osmosis.R
import dev.konraditurbe.osmosis.ble.CameraModel
import kotlinx.coroutines.launch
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
    val lastStatus: Map<String, LastStatus> = emptyMap(),
)

/** One-shot things the camera screen has to do. */
sealed interface CamerasEffect {
    data class Message(val text: Int, val arg: String? = null) : CamerasEffect
    data class RequestPermissions(val permissions: List<String>, val forGps: CameraEntry? = null) : CamerasEffect
    data object EnableBluetooth : CamerasEffect
    data class ConfirmUnrecognized(val entry: CameraEntry) : CamerasEffect
    data object OpenConnection : CamerasEffect
    data class ConfirmStopStreamForGps(val entry: CameraEntry) : CamerasEffect
    data class ShowRtmpForm(val entry: CameraEntry, val form: RtmpForm, val eisSupported: Boolean) : CamerasEffect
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

    val state: StateFlow<CamerasUiState> = combine(scan.state, live.lock, connection.state, graph.lastStatus.all) { s, lock, conn, last ->
        CamerasUiState(s.cameras, s.scanning, lock, conn, last)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CamerasUiState())

    init {
        scan.onNewCamera = { d ->
            if (autoPickMac != null && d.device.address.equals(autoPickMac, ignoreCase = true) && !connection.state.value.active) {
                autoPickMac = null
                scan.state.value.cameras.firstOrNull { it.mac == d.device.address }?.let { connect(it, confirmed = false) }
            }
        }
        connection.onCameraSaved = { scan.rebuild(); Shortcuts.refresh(app) }
        // Test hook `--ez offload true [--es pick <name|brand>]`: connect once the scan ends.
        viewModelScope.launch {
            var was = false
            scan.state.collect { s ->
                val pk = TestHooks.pick
                if (was && !s.scanning && pk != null && !connection.state.value.active) {
                    TestHooks.pick = null
                    s.cameras.firstOrNull { e ->
                        e.inRange && ((e.name ?: "").contains(pk, true) || scan.discovered(e.mac)?.brand?.name.equals(pk, true))
                    }?.let { connect(it, confirmed = true) }
                }
                was = s.scanning
            }
        }
        // The stream released the link: say how it ended and rescan so the camera shows in range again.
        viewModelScope.launch {
            live.rtmpEnded.collect { reason -> send(CamerasEffect.Message(R.string.uo_plain, reason)); scan() }
        }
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
        if (live.rtmpActive) { send(CamerasEffect.Message(R.string.rtmp_stop_first)); return }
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
        graph.lastStatus.remove(entry.mac)
        graph.prefs.edit().remove("pass_${entry.mac}").apply()
        Logs.line("Forgot ${entry.name ?: entry.mac}")
        Shortcuts.refresh(getApplication())
        scan.rebuild()
    }

    /** upstream: MainActivity.onCamRowGps + startGpsMode */
    fun startGps(entry: CameraEntry, stopStream: Boolean = false) {
        if (!entry.model.gpsSync) return
        if (live.gpsLocked) { send(CamerasEffect.Message(R.string.gps_active_select_blocked)); return }
        if (entry.device == null && !entry.saved) {
            send(CamerasEffect.Message(R.string.camera_not_in_range, entry.name ?: entry.mac)); return
        }
        // A livestream holds the BLE link GPS sync needs: starting GPS ends it, so ask first.
        if (live.rtmpActive && !stopStream) { send(CamerasEffect.ConfirmStopStreamForGps(entry)); return }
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

    /** upstream: MainActivity.onCamRowLivestream */
    fun openRtmp(entry: CameraEntry) {
        if (!entry.model.livestream) return
        if (live.gpsLocked) { send(CamerasEffect.Message(R.string.gps_active_select_blocked)); return }
        if (live.rtmpActive) { send(CamerasEffect.Message(R.string.rtmp_stop_first)); return }
        if (entry.device == null) { send(CamerasEffect.Message(R.string.camera_not_in_range, entry.name ?: entry.mac)); return }
        send(CamerasEffect.ShowRtmpForm(entry, live.savedForm(currentSsid()), entry.model.djiStreamType != CameraModel.DJI_TYPE_NONE))
    }

    /** Validates like upstream's dialog; false keeps the form open. upstream: promptRtmp + startRtmp */
    fun startRtmp(entry: CameraEntry, form: RtmpForm): Boolean {
        val f = form.copy(url = form.url.trim(), ssid = form.ssid.trim())
        if (f.url.isEmpty()) { send(CamerasEffect.Message(R.string.rtmp_need_url)); return false }
        if (f.ssid.isEmpty()) { send(CamerasEffect.Message(R.string.rtmp_need_ssid)); return false }
        val device = entry.device ?: run { send(CamerasEffect.Message(R.string.camera_not_in_range, entry.name ?: entry.mac)); return false }
        // The camera leaves its own AP to join the network, so any browse session goes first.
        scan.stop()
        connection.disconnect()
        val app = getApplication<Application>()
        live.startRtmp(device, entry.name ?: entry.mac, entry.model, f, connection.pinOverride, app.getString(R.string.rtmp_starting, f.ssid))
        return true
    }

    /** The phone's current SSID, to save typing. Blank when it can't be read. upstream: currentSsid */
    @Suppress("DEPRECATION")
    private fun currentSsid(): String = try {
        getApplication<Application>().getSystemService(WifiManager::class.java)?.connectionInfo?.ssid
            ?.removeSurrounding("\"")?.takeIf { it != "<unknown ssid>" }.orEmpty()
    } catch (_: SecurityException) { "" }

    override fun onCleared() {
        scan.stop()
        scan.onNewCamera = null
    }
}
