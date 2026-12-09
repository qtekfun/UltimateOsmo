package dev.konraditurbe.osmosis.state

import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import dev.konraditurbe.osmosis.ble.CameraModel
import dev.konraditurbe.osmosis.drone.DronePairing
import dev.konraditurbe.osmosis.duml.DjiPairMessagePayload
import dev.konraditurbe.osmosis.duml.OsmoCommands
import dev.konraditurbe.osmosis.rsdk.GpsService
import dev.konraditurbe.osmosis.rsdk.GpsSyncState
import dev.konraditurbe.osmosis.stream.RtmpStreamer
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow

/** What holds the camera's BLE link outside a browse session. upstream: MainActivity.renderLock */
sealed interface LockState {
    data class Gps(val active: Boolean, val cameraName: String?) : LockState
    data class Rtmp(
        val streaming: Boolean,
        val cameraName: String,
        val mac: String,
        val host: String,
        val step: String,
        val battery: Int = -1,
    ) : LockState
}

/** The saved RTMP form. Keys and defaults as upstream (prefs "osmosis", rtmp_*). */
data class RtmpForm(
    val url: String,
    val ssid: String,
    val psk: String,
    val resolution: String,
    val quality: String,
    val eis: String,
)

/** GPS sync and the RTMP livestream: the services that lock the camera list while they run. */
class LiveServicesRepository(private val context: Context, private val prefs: SharedPreferences) {
    private val _lock = MutableStateFlow<LockState?>(null)
    val lock: StateFlow<LockState?> = _lock.asStateFlow()

    /** Why a livestream ended (a stop, or why it failed), for display. */
    private val _rtmpEnded = Channel<String>(Channel.BUFFERED)
    val rtmpEnded = _rtmpEnded.receiveAsFlow()

    private val main = Handler(Looper.getMainLooper())

    private val gpsListener = GpsSyncState.Listener { phase, name ->
        if (_lock.value is LockState.Rtmp) return@Listener
        _lock.value = when (phase) {
            GpsSyncState.Phase.STOPPED -> null
            GpsSyncState.Phase.STARTING -> LockState.Gps(active = false, cameraName = name)
            GpsSyncState.Phase.ACTIVE -> LockState.Gps(active = true, cameraName = name)
        }
    }

    init { GpsSyncState.addListener(gpsListener) }

    val gpsLocked: Boolean get() = GpsSyncState.locked
    val rtmpActive: Boolean get() = _lock.value is LockState.Rtmp

    /** upstream: MainActivity.startGpsMode (after the permissions, which the screen asks for). */
    fun startGps(mac: String, name: String) {
        stopRtmp()
        Logs.line("GPS sync: connecting R-SDK to $name ($mac)")
        GpsService.start(context, mac, name)
    }

    fun stop() {
        if (GpsSyncState.locked) {
            Logs.line("GPS sync: stop requested (banner tapped).")
            GpsService.stop(context)
        }
        if (rtmpActive) {
            Logs.line("RTMP: stop requested (banner tapped).")
            rtmp?.stop()
        }
    }

    // ---- RTMP livestream. upstream: MainActivity.promptRtmp, startRtmp, rtmpListenerFor ----------

    private var rtmp: RtmpStreamer? = null
    private var session = 0

    fun savedForm(currentSsid: String): RtmpForm = RtmpForm(
        url = prefs.getString("rtmp_url", "").orEmpty(),
        ssid = prefs.getString("rtmp_ssid", currentSsid).orEmpty(),
        psk = prefs.getString("rtmp_psk", "").orEmpty(),
        resolution = prefs.getString("rtmp_res", DEFAULT_RESOLUTION).orEmpty(),
        quality = prefs.getString("rtmp_quality", DEFAULT_QUALITY).orEmpty(),
        eis = prefs.getString("rtmp_eis", "Off").orEmpty(),
    )

    fun startRtmp(device: BluetoothDevice, name: String, model: CameraModel, form: RtmpForm, pinOverride: String?, startingStep: String) {
        prefs.edit()
            .putString("rtmp_url", form.url)
            .putString("rtmp_ssid", form.ssid)
            .putString("rtmp_psk", form.psk)
            .putString("rtmp_res", form.resolution)
            .putString("rtmp_quality", form.quality)
            .putString("rtmp_eis", form.eis)
            .apply()
        val resolutionByte = OsmoCommands.STREAM_RESOLUTIONS[form.resolution] ?: 0x0A
        val bitrateKbps = QUALITIES[form.quality] ?: 6000
        val eisByte = if (model.djiStreamType == CameraModel.DJI_TYPE_NONE) null else OsmoCommands.STREAM_EIS[form.eis]
        val host = form.url.substringAfter("//").substringBefore("/")
        rtmp?.stop()
        Logs.line("RTMP: $name -> \"${form.ssid}\", ${form.url.substringBefore('?')} @ ${bitrateKbps}kbps")
        val settings = RtmpStreamer.StreamSettings(
            ssid = form.ssid,
            psk = form.psk,
            url = form.url,
            resolutionByte = resolutionByte,
            bitrateKbps = bitrateKbps,
            // Mimo exposes no frame-rate setting; 30 is its default and djictl's.
            fpsByte = OsmoCommands.STREAM_FPS_30,
            eisByte = eisByte,
            action5Pro = model.djiStreamType == CameraModel.DJI_TYPE_ACTION5_PRO,
            pin = pinOverride ?: model.pairingToken,
            identifier = if (model.isDrone) DronePairing.identifier(prefs) else DjiPairMessagePayload.DEFAULT_IDENTIFIER,
        )
        _lock.value = LockState.Rtmp(streaming = false, cameraName = name, mac = device.address, host = host, step = startingStep)
        rtmp = RtmpStreamer(context, listenerFor(++session))
        Logs.line("RTMP: starting…")
        rtmp?.start(device, settings)
    }

    fun stopRtmp() { rtmp?.stop() }

    private fun update(f: (LockState.Rtmp) -> LockState.Rtmp) {
        (_lock.value as? LockState.Rtmp)?.let { _lock.value = f(it) }
    }

    /** A fresh listener per session, so a previous streamer's late callbacks can't drive the banner. */
    private fun listenerFor(s: Int) = object : RtmpStreamer.Listener {
        private fun live() = s == session
        override fun onLog(s: String) = Logs.line(s)
        override fun onStep(step: String) { main.post { if (live()) update { it.copy(step = step) } } }
        override fun onStreaming() { main.post { if (live()) update { it.copy(streaming = true) } } }
        override fun onBattery(pct: Int) { main.post { if (live()) update { it.copy(battery = pct) } } }
        override fun onDone(reason: String) {
            main.post {
                if (!live()) return@post
                _lock.value = if (GpsSyncState.locked) LockState.Gps(GpsSyncState.phase == GpsSyncState.Phase.ACTIVE, GpsSyncState.cameraName) else null
                rtmp = null
                _rtmpEnded.trySend(reason)
            }
        }
    }

    companion object {
        /** Mimo's "Streaming Quality" is a bitrate preset; the DJI app's own ballpark values. */
        val QUALITIES = linkedMapOf(
            "Smooth — 2500 kbps" to 2500,
            "HD — 4000 kbps" to 4000,
            "High — 6000 kbps" to 6000,
            "Max — 10000 kbps" to 10000,
        )
        const val DEFAULT_RESOLUTION = "1080p"
        const val DEFAULT_QUALITY = "High — 6000 kbps"
    }
}
