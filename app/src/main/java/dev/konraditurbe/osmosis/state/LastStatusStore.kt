package dev.konraditurbe.osmosis.state

import android.content.SharedPreferences
import dev.konraditurbe.osmosis.core.CameraStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What a camera last reported (battery, storage), shown on its card while it is not connected. */
data class LastStatus(val status: CameraStatus, val atMillis: Long)

/** Kept in prefs as `uo_last_<mac>`; only the numbers the card shows. */
class LastStatusStore(private val prefs: SharedPreferences, private val now: () -> Long = System::currentTimeMillis) {
    private val _all = MutableStateFlow(load())
    val all: StateFlow<Map<String, LastStatus>> = _all.asStateFlow()

    private fun load(): Map<String, LastStatus> = prefs.all.keys.filter { it.startsWith(PREFIX) }.mapNotNull { k ->
        decode(prefs.getString(k, null))?.let { k.removePrefix(PREFIX) to it }
    }.toMap()

    fun save(mac: String, s: CameraStatus) {
        if (mac.isEmpty() || (s.batteryPercent < 0 && s.storageTotalMb <= 0 && s.sdTotalMb <= 0 && s.internalTotalMb <= 0)) return
        val prev = _all.value[mac]?.status
        if (prev != null && sameShown(prev, s)) return
        val v = LastStatus(s, now())
        prefs.edit().putString(PREFIX + mac, encode(v)).apply()
        _all.value = _all.value + (mac to v)
    }

    fun remove(mac: String) {
        prefs.edit().remove(PREFIX + mac).apply()
        _all.value = _all.value - mac
    }

    private fun sameShown(a: CameraStatus, b: CameraStatus) =
        a.batteryPercent == b.batteryPercent && a.charging == b.charging && a.sdFreeMb / 100 == b.sdFreeMb / 100 &&
            a.internalFreeMb / 100 == b.internalFreeMb / 100 && a.storageFreeMb / 100 == b.storageFreeMb / 100

    private fun encode(v: LastStatus) = with(v.status) {
        listOf(batteryPercent, if (charging) 1 else 0, sdTotalMb, sdFreeMb, internalTotalMb, internalFreeMb, storageTotalMb, storageFreeMb)
            .joinToString(",") + "," + v.atMillis
    }

    private fun decode(s: String?): LastStatus? {
        val p = s?.split(",")?.mapNotNull { it.toLongOrNull() } ?: return null
        if (p.size != 9) return null
        val i = p.map { it.toInt() }
        return LastStatus(
            CameraStatus(
                batteryPercent = i[0], charging = i[1] == 1, sdTotalMb = i[2], sdFreeMb = i[3],
                internalTotalMb = i[4], internalFreeMb = i[5], storageTotalMb = i[6], storageFreeMb = i[7],
            ),
            p[8],
        )
    }

    private companion object { const val PREFIX = "uo_last_" }
}
