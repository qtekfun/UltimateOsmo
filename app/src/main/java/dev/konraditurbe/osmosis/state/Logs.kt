package dev.konraditurbe.osmosis.state

import dev.konraditurbe.osmosis.core.FileLog

/** The app log: logcat always, and the log file when "Save logs" is on. Same tag and file as upstream. */
object Logs {
    /** upstream: MainActivity.selfTestDuml — encode and decode one DUML frame and log the result. */
    fun selfTestDuml() {
        try {
            val payload = dev.konraditurbe.osmosis.duml.DjiPairMessagePayload("love").encode()
            val msg = dev.konraditurbe.osmosis.duml.DjiMessage(target = 0x0702, id = 0x8092, type = 0x450740, payload = payload)
            val bytes = msg.encode()
            val decoded = dev.konraditurbe.osmosis.duml.DjiMessage.fromBytes(bytes)
            line("DUML self-test ok (${bytes.size} B): ${decoded.format()}")
        } catch (t: Throwable) {
            line("DUML self-test FAILED: ${t.message}")
        }
    }

    // upstream: MainActivity.logLine
    fun line(s: String) {
        android.util.Log.i("Osmosis", s)
        FileLog.write(s)
    }
}
