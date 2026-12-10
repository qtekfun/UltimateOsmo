package dev.konraditurbe.osmosis.state

import dev.konraditurbe.osmosis.ble.CameraModel
import dev.konraditurbe.osmosis.state.LiveServicesRepository.Companion.hostOf
import dev.konraditurbe.osmosis.state.LiveServicesRepository.Companion.loadForm
import dev.konraditurbe.osmosis.state.LiveServicesRepository.Companion.saveForm
import dev.konraditurbe.osmosis.state.LiveServicesRepository.Companion.streamSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RtmpSettingsTest {
    private val form = RtmpForm("rtmp://live.example:1935/app/key", "Home", "secret", "720p", "Max — 10000 kbps", "RockSteady")
    private val pocket = CameraModel("Osmo Pocket 3", livestream = true)
    private val action4 = CameraModel("Osmo Action 4", djiStreamType = CameraModel.DJI_TYPE_ACTION4, livestream = true)
    private val action5Pro = CameraModel("Osmo Action 5 Pro", djiStreamType = CameraModel.DJI_TYPE_ACTION5_PRO, livestream = true)
    private val drone = CameraModel("DJI Mini", isDrone = true)

    @Test
    fun formRoundTripsThroughUpstreamKeys() {
        val prefs = FakePrefs()
        saveForm(prefs, form)
        assertEquals("rtmp://live.example:1935/app/key", prefs.map["rtmp_url"])
        assertEquals("720p", prefs.map["rtmp_res"])
        assertEquals(form, loadForm(prefs, "Other"))
    }

    @Test
    fun emptyFormUsesTheDefaultsAndTheCurrentNetwork() {
        val f = loadForm(FakePrefs(), "Phone Wi-Fi")
        assertEquals(RtmpForm("", "Phone Wi-Fi", "", "1080p", "High — 6000 kbps", "Off"), f)
    }

    @Test
    fun settingsMapTheChoicesToProtocolBytes() {
        val s = streamSettings(form, pocket, null, "id")
        assertEquals(0x04, s.resolutionByte)
        assertEquals(10000, s.bitrateKbps)
        assertEquals(0x03, s.fpsByte)
        assertNull("only the Action 4 and 5 Pro get stabilization", s.eisByte)
        assertFalse(s.action5Pro)
        assertEquals("osmo", s.pin)
        assertEquals("id", s.identifier)
    }

    @Test
    fun stabilizationAndDeviceByteFollowTheModel() {
        assertEquals(0x01, streamSettings(form, action4, null, "id").eisByte)
        val pro = streamSettings(form, action5Pro, null, "id")
        assertEquals(0x01, pro.eisByte)
        assertTrue(pro.action5Pro)
    }

    @Test
    fun unknownChoicesFallBackTo1080pAt6000() {
        val s = streamSettings(form.copy(resolution = "4K", quality = "?"), pocket, null, "id")
        assertEquals(0x0A, s.resolutionByte)
        assertEquals(6000, s.bitrateKbps)
    }

    @Test
    fun pinOverrideAndDroneToken() {
        assertEquals("1234", streamSettings(form, pocket, "1234", "id").pin)
        assertEquals("DJI FLY", streamSettings(form, drone, null, "id").pin)
    }

    @Test
    fun hostForTheBanner() {
        assertEquals("live.example:1935", hostOf(form.url))
        assertEquals("a.b", hostOf("rtmps://a.b/live"))
    }
}
