package dev.konraditurbe.osmosis.state

import android.content.Context
import android.content.SharedPreferences
import dev.konraditurbe.osmosis.core.FileLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class SettingsState(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val saveLogs: Boolean = false,
)

/** App settings. The log switch is upstream's `save_logs`; the rest use keys of their own (`uo_*`). */
class SettingsRepository(private val context: Context, private val prefs: SharedPreferences) {
    init { FileLog.startIfEnabled(context) }

    private val _state = MutableStateFlow(read())
    val state: StateFlow<SettingsState> = _state.asStateFlow()

    private fun read() = SettingsState(
        theme = runCatching { ThemeMode.valueOf(prefs.getString(KEY_THEME, null) ?: "SYSTEM") }.getOrDefault(ThemeMode.SYSTEM),
        dynamicColor = prefs.getBoolean(KEY_DYNAMIC, true),
        saveLogs = FileLog.isOn(),
    )

    fun setTheme(mode: ThemeMode) { prefs.edit().putString(KEY_THEME, mode.name).apply(); _state.value = read() }

    fun setDynamicColor(on: Boolean) { prefs.edit().putBoolean(KEY_DYNAMIC, on).apply(); _state.value = read() }

    /** upstream: MainActivity's "Save logs" toggle. Returns the file that was being written, if any. */
    fun setSaveLogs(on: Boolean): java.io.File? {
        val previous = FileLog.currentFile()
        prefs.edit().putBoolean("save_logs", on).apply()
        if (on) FileLog.start(context) else FileLog.stop()
        _state.value = read()
        return if (on) null else previous
    }

    companion object {
        private const val KEY_THEME = "uo_theme"
        private const val KEY_DYNAMIC = "uo_dynamic_color"
    }
}
