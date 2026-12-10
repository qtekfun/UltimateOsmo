package dev.konraditurbe.osmosis.state

import dev.konraditurbe.osmosis.core.CameraStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LastStatusStoreTest {
    private val mac = "AA:BB:CC:DD:EE:FF"
    private val status = CameraStatus(batteryPercent = 80, charging = true, sdTotalMb = 60_000, sdFreeMb = 30_000, internalTotalMb = 1000, internalFreeMb = 500)

    @Test
    fun savesAndReloadsWhatTheCardShows() {
        val prefs = FakePrefs()
        LastStatusStore(prefs) { 1234L }.save(mac, status)
        val reloaded = LastStatusStore(prefs).all.value[mac]
        assertEquals(LastStatus(status, 1234L), reloaded)
    }

    @Test
    fun ignoresAStatusWithNothingToShowOrNoAddress() {
        val store = LastStatusStore(FakePrefs())
        store.save(mac, CameraStatus())
        store.save("", status)
        assertTrue(store.all.value.isEmpty())
    }

    @Test
    fun smallStorageChangesDoNotRewriteIt() {
        var t = 1L
        val store = LastStatusStore(FakePrefs()) { t }
        store.save(mac, status)
        t = 2L
        store.save(mac, status.copy(sdFreeMb = status.sdFreeMb + 50))
        assertEquals("under 100 MB of difference keeps the old entry", 1L, store.all.value[mac]?.atMillis)
        store.save(mac, status.copy(batteryPercent = 79))
        assertEquals(2L, store.all.value[mac]?.atMillis)
    }

    @Test
    fun removeForgetsIt() {
        val prefs = FakePrefs()
        val store = LastStatusStore(prefs)
        store.save(mac, status)
        store.remove(mac)
        assertNull(store.all.value[mac])
        assertTrue(LastStatusStore(prefs).all.value.isEmpty())
    }

    @Test
    fun ignoresCorruptOrForeignEntries() {
        val prefs = FakePrefs().apply {
            map["uo_last_X"] = "1,2,3"
            map["uo_last_Y"] = "a,b,c,d,e,f,g,h,i"
            map["rtmp_url"] = "rtmp://example"
        }
        assertTrue(LastStatusStore(prefs).all.value.isEmpty())
    }
}
