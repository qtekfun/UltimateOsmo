package dev.konraditurbe.osmosis.state

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.os.Handler
import android.os.Looper
import dev.konraditurbe.osmosis.ble.Brand
import dev.konraditurbe.osmosis.ble.CameraModel
import dev.konraditurbe.osmosis.ble.OsmoScanner
import dev.konraditurbe.osmosis.core.SavedCameras
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A camera seen by the last scan. upstream: MainActivity.Cam */
data class Discovered(
    val device: BluetoothDevice,
    val name: String?,
    val brand: Brand,
    val rssi: Int,
    val modelId: Int?,
    val model: CameraModel,
)

/** A row of the camera list: saved cameras first, then new ones. upstream: ui.CamRow */
data class CameraEntry(
    val mac: String,
    val name: String?,
    val model: CameraModel,
    val inRange: Boolean,
    val saved: Boolean,
    val device: BluetoothDevice?,
)

data class ScanState(
    val scanning: Boolean = false,
    val discovered: Map<String, Discovered> = emptyMap(),
    val cameras: List<CameraEntry> = emptyList(),
)

/**
 * BLE discovery and the merged list of saved + discovered cameras.
 *
 * upstream: MainActivity.startCameraScan, rebuildCameraList, onHit, forgetCamera. The scan runs for
 * the same 4 s; the caller has already checked the adapter is on and the permissions are granted.
 */
class ScanRepository(private val savedCameras: SavedCameras) {
    private val main = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(ScanState())
    val state: StateFlow<ScanState> = _state.asStateFlow()

    private var scanner: OsmoScanner? = null
    private var stopRunnable: Runnable? = null

    /** Called for every newly discovered camera (on the main thread), e.g. to auto-connect a shortcut. */
    var onNewCamera: ((Discovered) -> Unit)? = null

    init { rebuild() }

    fun start(adapter: BluetoothAdapter) {
        stop()
        _state.update { it.copy(scanning = true, discovered = emptyMap()) }
        rebuild()
        val s = OsmoScanner(adapter, object : OsmoScanner.Listener {
            override fun onLog(s: String) = Logs.line(s)
            override fun onHit(device: BluetoothDevice, rssi: Int, name: String?, modelGuess: String?, modelId: Int?) {
                val addr = device.address
                // upstream: MainActivity.onHit — the brand matters, not just the model id (Xtra rebrand).
                val brand = Brand.of(addr, name, djiCid = modelId != null)
                val model = CameraModel.resolve(modelId, name, brand)
                main.post {
                    if (_state.value.discovered.containsKey(addr)) return@post
                    val d = Discovered(device, name, brand, rssi, modelId, model)
                    _state.update { it.copy(discovered = it.discovered + (addr to d)) }
                    Logs.line("found ${model.name} [$brand] (${name ?: addr}) rssi=$rssi" + if (!model.verified) "  🧪" else "")
                    rebuild()
                    onNewCamera?.invoke(d)
                }
            }
        })
        scanner = s
        s.start()
        val r = Runnable { stop() }
        stopRunnable = r
        main.postDelayed(r, SCAN_MS)
    }

    fun stop() {
        stopRunnable?.let { main.removeCallbacks(it) }
        stopRunnable = null
        scanner?.stop()
        scanner = null
        if (_state.value.scanning) _state.update { it.copy(scanning = false) }
    }

    fun discovered(mac: String): Discovered? = _state.value.discovered[mac]

    /** Re-read the saved cameras, e.g. after a connect saved one or a camera was forgotten. */
    fun rebuild() {
        val scanned = _state.value.discovered.values.toList()
        val byMac = scanned.associateBy { it.device.address }
        val saved = savedCameras.recent()
        val savedMacs = saved.mapTo(HashSet()) { it.mac }
        val savedRows = saved.map { e ->
            val c = byMac[e.mac]
            CameraEntry(
                e.mac, c?.name ?: e.name,
                c?.model ?: CameraModel.resolve(e.modelId.takeIf { it >= 0 }, e.name, Brand.of(e.mac, e.name, djiCid = e.modelId >= 0)),
                inRange = c != null, saved = true, device = c?.device,
            )
        }
        val newRows = scanned.filter { it.device.address !in savedMacs }.map { c ->
            CameraEntry(c.device.address, c.name, c.model, inRange = true, saved = false, device = c.device)
        }
        _state.update { it.copy(cameras = savedRows + newRows) }
    }

    @SuppressLint("MissingPermission")
    fun nameOf(d: BluetoothDevice): String? = try { d.name } catch (_: SecurityException) { null }

    companion object {
        const val SCAN_MS = 4000L
    }
}
