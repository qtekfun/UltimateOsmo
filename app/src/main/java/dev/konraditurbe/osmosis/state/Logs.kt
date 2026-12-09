package dev.konraditurbe.osmosis.state

import dev.konraditurbe.osmosis.core.FileLog

/** The app log: logcat always, and the log file when "Save logs" is on. Same tag and file as upstream. */
object Logs {
    // upstream: MainActivity.logLine
    fun line(s: String) {
        android.util.Log.i("Osmosis", s)
        FileLog.write(s)
    }
}
