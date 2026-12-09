package dev.konraditurbe.osmosis.compose

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.konraditurbe.osmosis.compose.theme.UltimateTheme
import dev.konraditurbe.osmosis.state.AppGraph
import dev.konraditurbe.osmosis.state.Logs
import dev.konraditurbe.osmosis.state.Shortcuts

/**
 * The only activity of the new interface. upstream: MainActivity (launcher), whose test hooks
 * (`pin`, `nojoin`, `autoscan`) and launcher shortcut extra are read here with the same names.
 */
class UltimateActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Android's Wi‑Fi consent sheet is dismissed if the screen sleeps (upstream does the same).
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val graph = AppGraph.get(this)
        if (savedInstanceState == null) {
            Logs.line("UltimateOsmo $packageName started")
            readTestHooks(intent)
            Shortcuts.refresh(this)
        }
        setContent {
            val settings by graph.settings.state.collectAsStateWithLifecycle()
            UltimateTheme(mode = settings.theme, dynamicColor = settings.dynamicColor) {
                UltimateNavHost(shortcutMac = pendingShortcut.consume())
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(Shortcuts.EXTRA_MAC)?.let { pendingShortcut.set(it) }
    }

    private val pendingShortcut = ShortcutRequest()

    private fun readTestHooks(intent: Intent) {
        AppGraph.get(this).connection.setTestHooks(
            pin = intent.getStringExtra("pin"),
            noJoin = intent.getBooleanExtra("nojoin", false),
        )
        intent.getStringExtra(Shortcuts.EXTRA_MAC)?.let { pendingShortcut.set(it) }
    }
}
