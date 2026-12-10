package dev.konraditurbe.osmosis.state

import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.SharedPreferences
import android.net.LinkProperties
import android.net.Network
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import dev.konraditurbe.osmosis.ble.Brand
import dev.konraditurbe.osmosis.ble.CameraModel
import dev.konraditurbe.osmosis.ble.GattClient
import dev.konraditurbe.osmosis.camera.CameraSession
import dev.konraditurbe.osmosis.core.CameraFile
import dev.konraditurbe.osmosis.core.CameraStatus
import dev.konraditurbe.osmosis.core.MediaSession
import dev.konraditurbe.osmosis.core.SavedCameras
import dev.konraditurbe.osmosis.drone.DronePairing
import dev.konraditurbe.osmosis.drone.DroneSerial
import dev.konraditurbe.osmosis.drone.DroneSession
import dev.konraditurbe.osmosis.duml.DjiMessage
import dev.konraditurbe.osmosis.duml.DjiPairMessagePayload
import dev.konraditurbe.osmosis.duml.OsmoCommands
import dev.konraditurbe.osmosis.net.ApJoiner
import dev.konraditurbe.osmosis.net.BindFailure
import dev.konraditurbe.osmosis.net.HttpClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicInteger

/** The visible steps of a connection, in order. */
enum class ConnectionStep { IDLE, BLUETOOTH, PAIRING, WIFI, READING, CONNECTED }

/** Something the user has to see or act on. Each one maps to an error card with its own action. */
sealed interface ConnectionIssue {
    /** The camera never answered over BLE, or dropped before pairing finished. */
    data object BleFailed : ConnectionIssue

    /** The camera has never been activated: it keeps its Wi‑Fi off. Only DJI Mimo can activate it. */
    data object NotActivated : ConnectionIssue

    /** The camera did not hand out its Wi‑Fi password over BLE and none is saved. */
    data class NeedPassword(val ssid: String) : ConnectionIssue

    /** Android could not join the camera's Wi‑Fi. [bothSecuritiesTried]: WPA3 then WPA2 both failed. */
    data class JoinFailed(val ssid: String, val bothSecuritiesTried: Boolean, val savedPassword: String) : ConnectionIssue

    /** The phone's Wi‑Fi is off, so the join would fail silently. */
    data object WifiOff : ConnectionIssue

    /**
     * Joined, but Android would not route this app over the camera's network: a VPN, a firewall, or
     * the Network permission of GrapheneOS turned off. See [BindFailure].
     */
    data class NetworkBlocked(val ssid: String, val vpnActive: Boolean, val detail: String) : ConnectionIssue

    /** Joined and bound, but nothing answered the datalink on either port. */
    data object Unreachable : ConnectionIssue

    /** The camera dropped the link while the gallery was open. */
    data object LinkLost : ConnectionIssue
}

data class ConnectionState(
    val step: ConnectionStep = ConnectionStep.IDLE,
    /** 0..100, the same milestones as upstream's connect bar. */
    val progress: Int = 0,
    val mac: String? = null,
    val name: String = "",
    val model: CameraModel = CameraModel.DEFAULT,
    val modelId: Int? = null,
    /** The camera (or drone) asks the user to approve the pairing on the device. */
    val awaitingApproval: Boolean = false,
    val issue: ConnectionIssue? = null,
) {
    val active: Boolean get() = step != ConnectionStep.IDLE
}

/** A camera whose datalink is open. Consumed by the gallery. */
data class LiveSession(
    val mac: String,
    val name: String,
    val model: CameraModel,
    val modelId: Int?,
    val datalink: MediaSession,
    val files: List<CameraFile>,
    val generation: Int,
)

/**
 * Pairing, Wi‑Fi credentials, Wi‑Fi join and datalink start, ported from upstream's MainActivity
 * almost line by line so upstream fixes can be carried over by hand (see RELEASING.md). Every
 * `// upstream:` comment names the function the code below it comes from.
 *
 * Threading is kept as upstream has it: all state lives on the main thread, callbacks from BLE,
 * ConnectivityManager and the datalink worker hop to it with [main]. The flows are only views of it.
 */
class ConnectionController(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val savedCameras: SavedCameras,
    private val http: HttpClient,
) : GattClient.Listener {
    private val main = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(ConnectionState())
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    private val _session = MutableStateFlow<LiveSession?>(null)
    val session: StateFlow<LiveSession?> = _session.asStateFlow()

    private val _status = MutableStateFlow(CameraStatus())
    val status: StateFlow<CameraStatus> = _status.asStateFlow()

    /** Every status push, with the camera's address (to remember it for the camera card). */
    var onStatusFor: ((String, CameraStatus) -> Unit)? = null

    /** Called on the main thread after a camera connected and was saved (refresh shortcuts, the list…). */
    var onCameraSaved: (() -> Unit)? = null

    /** Lets the download queue know the Wi‑Fi came back, so it can resume. upstream: maybeResumeAfterRejoin */
    var onWifiRejoined: (() -> Unit)? = null

    /** True while a download runs: a lost AP then asks for a resume on rejoin. */
    var downloadRunning: () -> Boolean = { false }

    private var gattClient: GattClient? = null
    private var apJoiner: ApJoiner? = null

    private var wifiUp = false
    private var datalinkStarted = false
    private var cameraBindFailure: BindFailure? = null
    private var cameraUnreachable = false
    private var wifiRejoins = 0
    var resumeDownloadOnRejoin = false
        private set

    private val datalinkGen = AtomicInteger(0)
    @Volatile private var pendingSession: MediaSession? = null
    private var datalink: MediaSession? = null

    // upstream: MainActivity fields — pairing and offload state.
    private var pairPin = "osmo"
    var pinOverride: String? = null
        private set
    private var noJoin = false
    private var bleDroneSerial: Pair<ByteArray, Int>? = null
    private var offloadMode = false
    private var offloadSsid = ""
    private var offloadPass = ""
    private var offloadTriggered = false
    private var currentBrand = Brand.UNKNOWN
    private var currentModel = CameraModel.DEFAULT
    private var currentModelId: Int? = null
    private var currentAddress: String? = null
    private var credsRequested = false
    private var activateState = -1
    private var wpa3FallbackDone = false
    private val typeCounts = HashMap<Int, Int>()
    private val reqSeen = HashSet<Int>()
    private var keepaliveOn = false
    private var lastPairStatus = -99

    private val storage = StorageResolver(http)

    /** Test hooks, as upstream's `am start` extras: `pin`, `nojoin`. */
    /** Test hook `--ez wifi true --es ssid X --es pass P`: the AP is already awake, join it directly. */
    fun startWifiOnly(ssid: String, pass: String) {
        main.postDelayed({
            offloadSsid = ssid
            _state.value = ConnectionState(step = ConnectionStep.WIFI, progress = 35, name = ssid)
            startWifiFlow(ssid, pass)
        }, 500)
    }

    fun setTestHooks(pin: String?, noJoin: Boolean) {
        pinOverride = pin
        this.noJoin = noJoin
    }

    private fun saysNotActivated() = ConnectionRules.saysNotActivated(activateState)

    // upstream: MainActivity.keepalive
    private val keepalive = object : Runnable {
        override fun run() {
            gattClient?.writeCommand(OsmoCommands.sessionPing(OsmoCommands.SESSION_KEEPALIVE))
            main.postDelayed(this, 1000)
        }
    }

    private fun startKeepalive() {
        if (keepaliveOn) return
        keepaliveOn = true
        Logs.line("keepalive: started (0x00/0x2b every 1s, Mimo-style)")
        main.postDelayed(keepalive, 1000)
    }

    private fun stopKeepalive() {
        if (!keepaliveOn) return
        keepaliveOn = false
        main.removeCallbacks(keepalive)
    }

    private fun setProgress(pct: Int, step: ConnectionStep? = null) = main.post {
        _state.update { it.copy(progress = pct.coerceIn(0, 100), step = step ?: it.step) }
    }

    private fun setIssue(issue: ConnectionIssue?) = _state.update { it.copy(issue = issue) }

    // ---- Public API ------------------------------------------------------------------------------

    /**
     * Connect to [device]. The caller has already handled the unrecognized-model warning and the GPS
     * lock. upstream: MainActivity.onCameraChosen
     */
    fun connect(device: BluetoothDevice, discovered: Discovered?, fallbackName: String?) {
        val brand = Brand.of(device.address, discovered?.name ?: fallbackName, djiCid = discovered?.modelId != null)
        val model = discovered?.model ?: CameraModel.resolve(null, fallbackName, brand)
        currentBrand = brand
        currentModel = model
        currentModelId = discovered?.modelId
        currentAddress = device.address
        offloadSsid = discovered?.name ?: fallbackName ?: "camera"
        pairPin = pinOverride ?: currentModel.pairingToken
        connectAndOffload(device)
    }

    /** Stop everything and go back to idle. upstream: MainActivity.switchToSelector */
    fun disconnect() {
        teardownOffload()
        _state.value = ConnectionState()
    }

    /** The user typed a Wi‑Fi password on an error card. upstream: promptPasswordFor's onSaved */
    fun submitPassword(password: String) {
        val p = password.trim()
        val addr = currentAddress ?: return
        if (p.isEmpty()) { Logs.line("Password empty — not saved."); return }
        prefs.edit().putString("pass_$addr", p).apply()
        offloadPass = p
        setIssue(null)
        if (offloadTriggered) {
            Logs.line("Retrying Wi-Fi join with the updated password…")
            startWifiFlow(offloadSsid, offloadPass)
        } else {
            maybeStartOffload()
        }
    }

    /** Try the Wi‑Fi join again, e.g. after turning Wi‑Fi on. upstream: wifiPanelLauncher result */
    fun retryWifi() {
        setIssue(null)
        promptWifiConsent(offloadSsid, offloadPass)
    }

    /** The user dismissed a card that only informs (e.g. link lost). */
    fun clearIssue() = setIssue(null)

    fun pillName() = ConnectionRules.displayName(currentModel.name, offloadSsid)

    // ---- Connection flow -------------------------------------------------------------------------

    // upstream: MainActivity.teardownOffload
    fun teardownOffload() {
        stopKeepalive()
        datalinkGen.incrementAndGet()
        runCatching { pendingSession?.close() }; pendingSession = null
        datalink?.close(); datalink = null
        _session.value = null
        apJoiner?.release(); apJoiner = null
        gattClient?.disconnect(); gattClient?.close(); gattClient = null
        offloadMode = false; offloadTriggered = false
        wifiUp = false; datalinkStarted = false; wifiRejoins = 0; resumeDownloadOnRejoin = false
        lastPairStatus = -99; credsRequested = false; activateState = -1; reqSeen.clear()
        main.removeCallbacksAndMessages(null)
    }

    // upstream: MainActivity.connectAndOffload
    private fun connectAndOffload(device: BluetoothDevice) {
        teardownOffload()
        offloadPass = savedPassFor(device.address)
        offloadMode = true
        offloadTriggered = false
        credsRequested = false
        activateState = -1
        wpa3FallbackDone = false
        bleDroneSerial = null
        _state.value = ConnectionState(
            step = ConnectionStep.BLUETOOTH, progress = 3, mac = device.address,
            name = pillName(), model = currentModel, modelId = currentModelId,
        )
        Logs.line("OFFLOAD [$currentBrand] $offloadSsid (${device.address})")
        val gc = GattClient(context, this)
        gattClient = gc
        gc.connect(device)
    }

    // upstream: MainActivity.savedPassFor
    private fun savedPassFor(addr: String): String = prefs.getString("pass_$addr", "") ?: ""

    // upstream: MainActivity.pairIdentity
    private fun pairIdentity(): String =
        if (currentModel.isDrone) DronePairing.identifier(prefs)
        else DjiPairMessagePayload.DEFAULT_IDENTIFIER

    // upstream: MainActivity.onPaired
    private fun onPaired() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Logs.line("onPaired: hopping to main from \"${Thread.currentThread().name}\"")
            main.post { onPaired() }
            return
        }
        _state.update { it.copy(awaitingApproval = false) }
        if (!offloadMode || credsRequested) return
        credsRequested = true
        Logs.line("Paired — running Mimo's post-pair sequence, then reading WiFi creds…")
        val c = OsmoCommands
        main.postDelayed({ gattClient?.writeCommand(c.session5310()); Logs.line("sent 0x53/0x10 (wake)") }, 100)
        if (currentModel.isDrone) DronePairing.sendBleSetup(
            write = { f -> gattClient?.writeCommand(f) },
            schedule = { delay, action -> main.postDelayed(action, delay) },
            log = Logs::line,
        )
        main.postDelayed({ gattClient?.writeCommand(c.wifiQuery(0x07, id = 0x8007)) }, 900)
        main.postDelayed({ gattClient?.writeCommand(c.wifiQuery(0x0E, id = 0x800E)) }, 1400)
        main.postDelayed({
            if (offloadTriggered) return@postDelayed
            if (saysNotActivated()) {
                Logs.line("Camera is ${ConnectionRules.activateStateName(activateState)} — it has never been activated, so it has no WiFi AP to join.")
                setIssue(ConnectionIssue.NotActivated)
                return@postDelayed
            }
            when {
                offloadPass.isNotEmpty() -> { Logs.line("No BLE creds — using the saved password."); maybeStartOffload() }
                currentAddress != null -> {
                    Logs.line("No BLE creds — asking for the password.")
                    setIssue(ConnectionIssue.NeedPassword(offloadSsid))
                }
            }
        }, 4500)
    }

    // upstream: MainActivity.maybeStartOffload
    private fun maybeStartOffload() {
        if (!offloadMode || offloadTriggered) return
        offloadTriggered = true
        setProgress(28, ConnectionStep.WIFI)
        if (offloadPass.isEmpty()) {
            Logs.line("OFFLOAD: no BLE creds — falling back to ConnectToWiFi(0x07/47)")
            gattClient?.writeCommand(OsmoCommands.connectWifi(offloadSsid, offloadPass))
        } else {
            Logs.line("OFFLOAD: paired -> AP up via the session sequence (0x00/0x2b + 0x53/0x10)")
        }
        if (noJoin) {
            Logs.line("OFFLOAD: --ez nojoin — skipping the WiFi join, using the current default network")
            main.postDelayed({ startDatalink() }, 1500)
            return
        }
        main.postDelayed({ promptWifiConsent(offloadSsid, offloadPass) }, 3000)
    }

    // upstream: MainActivity.promptWifiConsent
    private fun promptWifiConsent(ssid: String, pass: String) {
        if (!offloadMode) return
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        if (wifi != null && !wifi.isWifiEnabled) {
            Logs.line("Wi-Fi is OFF — prompting to enable before the camera join.")
            setIssue(ConnectionIssue.WifiOff)
            return
        }
        startWifiFlow(ssid, pass)
    }

    // upstream: MainActivity.startWifiFlow
    private fun startWifiFlow(ssid: String, pass: String) {
        apJoiner?.release()
        setProgress(35, ConnectionStep.WIFI)
        Logs.line("WiFi flow: ssid=\"$ssid\" passLen=${pass.length}")
        datalinkStarted = false; wifiRejoins = 0; resumeDownloadOnRejoin = false
        cameraBindFailure = null; cameraUnreachable = false
        val joiner = ApJoiner(context, object : ApJoiner.Listener {
            override fun onLog(s: String) = Logs.line(s)
            override fun onFailed(reason: String) { Logs.line(reason); main.post { onWifiJoinFailed() } }
            override fun onNetwork(network: Network, link: LinkProperties?, bindFailure: BindFailure?) {
                val ip4 = link?.linkAddresses?.map { it.address }?.firstOrNull { it is java.net.Inet4Address }
                val gateway = link?.routes
                    ?.firstOrNull { it.isDefaultRoute && it.gateway is java.net.Inet4Address }
                    ?.gateway?.hostAddress
                main.post {
                    wifiUp = true
                    cameraBindFailure = bindFailure
                    if (datalinkStarted) {
                        Logs.line("WiFi: rejoined (ip=${ip4?.hostAddress}) — grid kept; " +
                            "list/delete/paging may need a fresh Offload")
                        maybeResumeAfterRejoin()
                        return@post
                    }
                    datalinkStarted = true
                    setProgress(58, ConnectionStep.READING)
                    Logs.line("WiFi link: ip=${ip4?.hostAddress} gateway=$gateway")
                    startDatalink()
                }
            }
            override fun onLost() {
                main.post {
                    wifiUp = false
                    if (!offloadMode) return@post
                    if (cameraUnreachable) {
                        Logs.line("WiFi: AP gone — not rejoining, the camera never answered over it")
                        return@post
                    }
                    if (downloadRunning()) resumeDownloadOnRejoin = true
                    if (wifiRejoins >= MAX_WIFI_REJOINS) {
                        Logs.line("WiFi: AP gone and $MAX_WIFI_REJOINS rejoin attempts used — " +
                            "giving up, tap Offload to restart")
                        return@post
                    }
                    wifiRejoins++
                    Logs.line("WiFi: AP gone — rejoining (attempt $wifiRejoins/$MAX_WIFI_REJOINS)")
                    if (apJoiner?.rejoin() != true) Logs.line("WiFi: nothing to rejoin")
                }
            }
        })
        apJoiner = joiner
        val useWpa3 = currentModel.wpa3 && !wpa3FallbackDone
        joiner.join(ssid, pass, useWpa3)
    }

    /** The download queue asks whether to resume after a rejoin. upstream: maybeResumeAfterRejoin */
    private fun maybeResumeAfterRejoin() {
        if (!resumeDownloadOnRejoin || !wifiUp) return
        resumeDownloadOnRejoin = false
        onWifiRejoined?.invoke()
    }

    val isWifiUp: Boolean get() = wifiUp

    // upstream: MainActivity.startDatalink
    private fun startDatalink() {
        val gen = datalinkGen.incrementAndGet()
        val model = currentModel
        Thread {
            fun open(m: CameraModel): Pair<MediaSession, List<CameraFile>> {
                Logs.line("=== media list [${m.name}] via udp/${m.datalinkPort} (poke=${m.tcpPoke}) ===")
                val c: MediaSession =
                    if (m.isDrone) DroneSession(Logs::line, m.datalinkPort, bleDroneSerial)
                    else CameraSession(Logs::line, m.datalinkPort, m.tcpPoke)
                c.onStatus = { s -> _status.value = s; onStatusFor?.invoke(currentAddress.orEmpty(), s) }
                c.onFetchProgress = { fp -> setProgress(60 + fp * 38 / 100) }
                pendingSession = c
                val f = runCatching { c.fetchFileList(CAMERA_IP) }
                    .getOrElse { Logs.line("datalink error: ${it.message}"); emptyList() }
                return c to f
            }

            fun superseded(dl: MediaSession): Boolean {
                if (gen == datalinkGen.get()) return false
                Logs.line("datalink: this connect was superseded by a newer one — dropping its session")
                runCatching { dl.close() }
                return true
            }

            datalink?.close()
            var (dl, files) = open(model)
            if (superseded(dl)) return@Thread
            if (!dl.handshakeOk) {
                val alt = model.alternate()
                Logs.line("datalink: nothing answered on udp/${model.datalinkPort} — trying udp/${alt.datalinkPort}")
                runCatching { dl.close() }
                val retry = open(alt)
                dl = retry.first; files = retry.second
                if (dl.handshakeOk) Logs.line(
                    "datalink: *** ${model.name} actually speaks udp/${alt.datalinkPort} " +
                        "(poke=${alt.tcpPoke}) — please report so the model table can be fixed ***"
                )
            }
            if (superseded(dl)) return@Thread
            pendingSession = null
            val reached = dl.handshakeOk
            if (reached) dl.startKeepAlive()
            storage.reset()
            val fixed = storage.applyStorageAndSort(files, model)
            Logs.line("MANIFEST: ${fixed.size} files — " +
                fixed.groupBy { it.storage }.entries.sortedBy { it.key }
                    .joinToString(", ") { (s, list) -> "storage=$s (${list.size} files)" } +
                (if (dl.moreAvailable) " · more on scroll" else ""))
            main.post {
                if (gen != datalinkGen.get()) { runCatching { dl.close() }; return@post }
                datalink = dl
                onDatalinkResult(dl, fixed, reached, gen)
            }
        }.start()
    }

    /** upstream: MainActivity.showGrid (the part that is not UI) and reportUnreachable */
    private fun onDatalinkResult(dl: MediaSession, files: List<CameraFile>, reached: Boolean, gen: Int) {
        if (files.isEmpty() && !reached) {
            cameraUnreachable = true
            val bind = cameraBindFailure
            if (bind == null) {
                Logs.line("No media listed: the camera never answered over Wi-Fi, so this says nothing about its card.")
            } else {
                Logs.line("No media listed: nothing reached the camera, because Android would not route this app " +
                    "over its network (${bind.describe()}).")
            }
            setIssue(ConnectionRules.unreachableIssue(offloadSsid, bind))
            return
        }
        currentAddress?.let { savedCameras.save(it, offloadSsid, currentModelId) }
        onCameraSaved?.invoke()
        if (files.isEmpty()) {
            val usedMb = ConnectionRules.usedMb(_status.value)
            if (usedMb > EMPTY_LIST_USED_MB) {
                Logs.line("No media listed, yet the camera reports ${usedMb / 1024} GB in use — the " +
                    "card may have been written by another camera, or may need formatting in this one.")
            } else {
                Logs.line("No media found on camera.")
            }
        }
        _state.update { it.copy(step = ConnectionStep.CONNECTED, progress = 100, name = pillName(), issue = null) }
        _session.value = LiveSession(currentAddress ?: "", pillName(), currentModel, currentModelId, dl, files, gen)
    }

    /** Older files, for the gallery's "load more". Blocking: call off the main thread. */
    fun fetchNextPage(dl: MediaSession, model: CameraModel): List<CameraFile> =
        runCatching { storage.applyStorageAndSort(dl.fetchNextPage(), model) }.getOrElse { emptyList() }

    // upstream: MainActivity.onWifiJoinFailed
    private fun onWifiJoinFailed() {
        if (!offloadMode) return
        if (currentModel.wpa3 && !wpa3FallbackDone) {
            wpa3FallbackDone = true
            Logs.line("WiFi: WPA3 join failed — retrying \"$offloadSsid\" as WPA2")
            startWifiFlow(offloadSsid, offloadPass)
            return
        }
        val addr = currentAddress ?: return
        val bothSecuritiesTried = currentModel.wpa3 && wpa3FallbackDone
        // Upstream stays silent without a saved password; here the card always appears, so the user
        // can type the password or go back, instead of a connection that simply stops.
        setIssue(ConnectionIssue.JoinFailed(offloadSsid, bothSecuritiesTried, savedPassFor(addr)))
    }

    // ---- GattClient.Listener ---------------------------------------------------------------------

    // upstream: MainActivity.onReady
    override fun onReady(gatt: GattClient) {
        if (offloadMode) setProgress(15, ConnectionStep.PAIRING)
        val woke = gatt.writeCommand(OsmoCommands.sessionPing(OsmoCommands.SESSION_WAKE))
        Logs.line("READY — sent session wake 0x00/0x2b[04 00] ok=$woke")
        main.postDelayed({
            val frame = OsmoCommands.setPairingPin(pairPin, identifier = pairIdentity())
            val ok = gattClient?.writeCommand(frame) ?: false
            Logs.line("sent SetPairingPIN(pin=\"$pairPin\" id=\"${pairIdentity().take(8)}…\") ok=$ok")
        }, 120)
        for (delay in longArrayOf(2500, 5000)) {
            main.postDelayed({
                if (!credsRequested && lastPairStatus == -99 && gattClient != null) {
                    Logs.line("pairing: no reply yet — re-sending SetPairingPIN")
                    gattClient?.writeCommand(OsmoCommands.setPairingPin(pairPin, identifier = pairIdentity()))
                }
            }, delay)
        }
    }

    // upstream: MainActivity.onNotification
    override fun onNotification(sourceChar: java.util.UUID, raw: ByteArray, parsed: DjiMessage?) {
        if (parsed != null && parsed.flags == 0x40) {
            val resp = ConnectionRules.responseTo(parsed).encode()
            val ok = gattClient?.writeCommand(resp) ?: false
            val rk = (parsed.cmdSet shl 8) or parsed.cmdId
            if (synchronized(reqSeen) { reqSeen.add(rk) }) {
                Logs.line("REQ <- 0x%02x/%02x (flags40) -> responded ok=%s".format(parsed.cmdSet, parsed.cmdId, ok))
            }
            if (parsed.cmdSet == 0x07 && parsed.cmdId == 0x46) {
                Logs.line("PAIRING <- 0x07/46 APPROVED (req)  [${parsed.payload.toHex()}]")
                onPaired()
            }
            return
        }

        if (parsed != null && parsed.cmdSet == 0x07) {
            val p = parsed.payload
            when (parsed.cmdId) {
                0x45 -> {
                    val status = ConnectionRules.pairStatus(p)
                    if (status != lastPairStatus) {
                        lastPairStatus = status
                        val meaning = when (status) {
                            0x01 -> "ALREADY PAIRED"
                            0x02 -> "APPROVAL REQUIRED — approve on the camera / press the drone button 2s"
                            else -> "status=0x%02x".format(status)
                        }
                        Logs.line("PAIRING <- 0x07/45 $meaning  [${p.toHex()}]")
                        if (status == 0x02) main.post { _state.update { it.copy(awaitingApproval = true) } }
                    }
                    if (status == 0x01) onPaired()
                }
                0x46 -> {
                    Logs.line("PAIRING <- 0x07/46 APPROVED  [${p.toHex()}]")
                    onPaired()
                }
                0x47 -> Logs.line("WIFI <- 0x07/47 result  [${p.toHex()}]")
                0x07 -> ConnectionRules.statusPackString(p)?.takeIf { it.isNotEmpty() }?.let {
                    main.post { offloadSsid = it }
                    Logs.line("WIFI <- 0x07/07 SSID = \"$it\"")
                }
                0x0E -> {
                    val pass = ConnectionRules.statusPackString(p)
                    if (!pass.isNullOrEmpty()) {
                        Logs.line("WIFI <- 0x07/0e password retrieved over BLE (${pass.length} chars)")
                        main.post {
                            offloadPass = pass
                            currentAddress?.let { prefs.edit().putString("pass_$it", pass).apply() }
                            maybeStartOffload()
                        }
                    } else Logs.line("WIFI <- 0x07/0e no password in reply")
                }
                else -> Logs.line("CMD07 <- 0x07/%02x  [%s]".format(parsed.cmdId, p.toHex()))
            }
            return
        }

        if (parsed != null && parsed.cmdSet == 0x00 && parsed.cmdId == 0x32) {
            val st = ConnectionRules.activationState(parsed.payload)
            if (st != null && st != activateState) {
                activateState = st
                Logs.line("Activation state: ${ConnectionRules.activateStateName(st)}")
            }
        }

        if (parsed != null && parsed.cmdSet == 0x51 && parsed.cmdId == 0x01 && bleDroneSerial == null) {
            DroneSerial.inTunnelFrame(parsed.payload)?.let { (s, tag) ->
                bleDroneSerial = s to tag
                Logs.line("drone serial over BLE: ${String(s, Charsets.US_ASCII)} (${s.size} chars, tag 0x%02x)".format(tag))
            }
        }

        val key = parsed?.let { (it.flags shl 16) or (it.cmdSet shl 8) or it.cmdId } ?: -1
        val n = synchronized(typeCounts) { ((typeCounts[key] ?: 0) + 1).also { typeCounts[key] = it } }
        if (n == 1) {
            if (parsed != null) Logs.line("NOTIFY ${parsed.format().truncatePayload()}")
            else Logs.line("NOTIFY[${sourceChar.toString().substring(4, 8)}] raw ${raw.toHex()}")
        } else if (n % 25 == 0) {
            val label = if (parsed != null) "set=0x%02x cmd=0x%02x".format(parsed.cmdSet, parsed.cmdId) else "unparsed"
            Logs.line("NOTIFY $label x$n")
        }
    }

    // upstream: MainActivity.onDisconnected
    override fun onDisconnected() {
        main.post {
            stopKeepalive()
            lastPairStatus = -99
            _state.update { it.copy(awaitingApproval = false) }
            if (_session.value != null) {
                Logs.line("Camera link lost — returning to camera list.")
                teardownOffload()
                _state.value = ConnectionState(issue = ConnectionIssue.LinkLost)
            } else {
                Logs.line("Disconnected.")
                // A drop after pairing is the normal BLE → Wi‑Fi handoff; before it, the connect failed.
                if (!offloadTriggered && offloadMode) setIssue(ConnectionIssue.BleFailed)
            }
        }
    }

    override fun onLog(s: String) = Logs.line(s)

    companion object {
        const val CAMERA_IP = "192.168.2.1"
        private const val MAX_WIFI_REJOINS = 3
        private const val EMPTY_LIST_USED_MB = 2_000
    }
}

private fun ByteArray.toHex(): String = joinToString(" ") { "%02X".format(it) }

private fun String.truncatePayload(): String {
    val idx = indexOf("payload=")
    if (idx < 0) return this
    val head = substring(0, idx)
    val hex = substring(idx + 8)
    val shown = if (hex.length > 64) hex.substring(0, 64) + "…(${hex.length / 2}B)" else hex
    return head + "payload=" + shown
}

/**
 * The connection's protocol decisions, as pure functions so they can be tested without a camera.
 * Each one is a piece of upstream's MainActivity, named in its comment.
 */
internal object ConnectionRules {
    /**
     * The answer to a request the camera sends (flags 0x40): target bytes swapped, same id, flags 0xC0,
     * and the payload echoed, except the device-info query, which gets the app's own. upstream: onNotification
     */
    fun responseTo(req: DjiMessage): DjiMessage {
        val target = ((req.target and 0xFF) shl 8) or ((req.target shr 8) and 0xFF)
        val type = (req.type and 0xFFFF00) or 0xC0
        val payload = if (req.cmdSet == 0x00 && req.cmdId == 0x81) OsmoCommands.APP_DEVICE_INFO else req.payload
        return DjiMessage(target, req.id, type, payload)
    }

    /** A length-prefixed ASCII string (SSID, password) at byte 1. upstream: parseStatusPackString */
    fun statusPackString(p: ByteArray): String? {
        if (p.size < 2) return null
        val len = p[1].toInt() and 0xFF
        if (2 + len > p.size) return null
        return String(p, 2, len, Charsets.US_ASCII)
    }

    /** The pairing status in a 0x07/0x45 reply: 0x01 already paired, 0x02 approval needed, -1 none. */
    fun pairStatus(p: ByteArray) = if (p.size >= 2) p[1].toInt() and 0xFF else -1

    /** The activation state in a 0x00/0x32 frame that starts with `33 33`, else null. */
    fun activationState(p: ByteArray): Int? =
        if (p.size >= 21 && p[0].toInt() == 0x33 && p[1].toInt() == 0x33) p[20].toInt() and 0xFF else null

    // upstream: MainActivity.activateStateName
    fun activateStateName(s: Int) = when (s) {
        0 -> "not activated"; 1 -> "activated"; 2 -> "uninitialized"; 3 -> "factory activated"
        0xFFFE -> "not supported"; else -> "unknown ($s)"
    }

    /** A camera that still needs DJI's activation: no Wi‑Fi credentials until it is done. */
    fun saysNotActivated(state: Int) = state == 0 || state == 2

    /** "Osmo Nano C2D8": the model and the SSID's suffix, which tells two cameras apart. upstream: pillName */
    fun displayName(model: String, ssid: String) = "$model ${ssid.substringAfterLast('-', "")}".trim()

    /** Space in use on the camera's stores, to tell an empty card from an unreadable one. */
    fun usedMb(s: CameraStatus) = maxOf(s.sdTotalMb - s.sdFreeMb, 0) + maxOf(s.internalTotalMb - s.internalFreeMb, 0)

    /** No answer over Wi‑Fi: Android refusing to route the app (a VPN, the Network permission) or the camera silent. upstream: reportUnreachable */
    fun unreachableIssue(ssid: String, bind: BindFailure?): ConnectionIssue =
        if (bind == null) ConnectionIssue.Unreachable else ConnectionIssue.NetworkBlocked(ssid, bind.vpnActive, bind.describe())
}
