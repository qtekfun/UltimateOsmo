package dev.konraditurbe.osmosis.state

import android.content.Intent
import dev.konraditurbe.osmosis.camera.CameraSession

/**
 * The `adb shell am start` test hooks, with upstream's names (see MainActivity.onCreate). Dormant
 * unless an extra is given.
 */
object TestHooks {
    /** `--es pick <name|brand>` with `--ez offload true`: connect to the first camera that matches after a scan. */
    @Volatile var pick: String? = null
    /** `--ez pageauto true`: keep loading older pages until there are none. */
    @Volatile var pageAuto = false

    fun read(intent: Intent, graph: AppGraph) {
        graph.connection.setTestHooks(pin = intent.getStringExtra("pin"), noJoin = intent.getBooleanExtra("nojoin", false))
        intent.getStringExtra("pin")?.let { Logs.line("pairPin set to \"$it\"") }
        if (intent.getBooleanExtra("nojoin", false)) Logs.line("nojoin: will use the current default network, no WiFi join")
        if (intent.getBooleanExtra("nowriterefresh", false)) {
            CameraSession.debugNoWriteRefresh = true
            Logs.line("nowriterefresh: writes will go out on old sessions, no re-registration")
        }
        if (intent.getBooleanExtra("pageforce", false)) {
            CameraSession.debugPageForce = true
            Logs.line("pageforce: paging ignores the short-page end test")
        }
        intent.getIntExtra("pagesize", 0).takeIf { it > 0 }?.let {
            CameraSession.debugPageSize = it
            Logs.line("pagesize: asking for $it records per list query")
        }
        if (intent.getBooleanExtra("pageauto", false)) {
            pageAuto = true
            Logs.line("pageauto: older pages load automatically")
        }
        if (intent.getBooleanExtra("offload", false)) {
            Logs.line("OFFLOAD (intent)")
            pick = intent.getStringExtra("pick") ?: ""
        }
        // `autoscan`: the camera screen scans on start anyway.
        if (intent.getBooleanExtra("wifi", false)) {
            graph.connection.startWifiOnly(intent.getStringExtra("ssid") ?: "OsmoNano-C2D8", intent.getStringExtra("pass") ?: "")
        }
    }
}
