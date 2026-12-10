package dev.konraditurbe.osmosis.state

import dev.konraditurbe.osmosis.core.CameraStatus
import dev.konraditurbe.osmosis.duml.DjiMessage
import dev.konraditurbe.osmosis.duml.OsmoCommands
import dev.konraditurbe.osmosis.net.BindFailure
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionRulesTest {
    // type is the 24-bit LE field: flags | cmdSet << 8 | cmdId << 16
    private fun req(cmdSet: Int, cmdId: Int, payload: ByteArray) = DjiMessage(0x0207, 0x1234, (cmdId shl 16) or (cmdSet shl 8) or 0x40, payload)

    @Test
    fun responseSwapsTheTargetAndMarksItAReply() {
        val r = ConnectionRules.responseTo(req(0x07, 0x46, byteArrayOf(1, 2)))
        assertEquals(0x0702, r.target)
        assertEquals(0x1234, r.id)
        assertEquals(0xC0, r.flags)
        assertEquals(0x07, r.cmdSet)
        assertEquals(0x46, r.cmdId)
        assertArrayEquals(byteArrayOf(1, 2), r.payload)
    }

    @Test
    fun deviceInfoQueryGetsTheAppsOwnInfo() {
        val r = ConnectionRules.responseTo(req(0x00, 0x81, byteArrayOf(9)))
        assertArrayEquals(OsmoCommands.APP_DEVICE_INFO, r.payload)
    }

    @Test
    fun responseSurvivesEncoding() {
        val r = ConnectionRules.responseTo(req(0x07, 0x46, byteArrayOf(5)))
        val back = DjiMessage.fromBytes(r.encode())
        assertEquals(r.target, back.target)
        assertEquals(r.type, back.type)
        assertArrayEquals(r.payload, back.payload)
    }

    @Test
    fun statusPackString() {
        assertEquals("OsmoNano-C2D8", ConnectionRules.statusPackString(byteArrayOf(0, 13) + "OsmoNano-C2D8".toByteArray()))
        assertEquals("", ConnectionRules.statusPackString(byteArrayOf(0, 0)))
        assertNull("length past the end", ConnectionRules.statusPackString(byteArrayOf(0, 5, 0x41)))
        assertNull(ConnectionRules.statusPackString(byteArrayOf(0)))
    }

    @Test
    fun pairStatus() {
        assertEquals(0x01, ConnectionRules.pairStatus(byteArrayOf(0, 1)))
        assertEquals(0x02, ConnectionRules.pairStatus(byteArrayOf(0, 2, 7)))
        assertEquals(-1, ConnectionRules.pairStatus(byteArrayOf(0)))
    }

    @Test
    fun activationState() {
        val frame = ByteArray(21).also { it[0] = 0x33; it[1] = 0x33; it[20] = 2 }
        assertEquals(2, ConnectionRules.activationState(frame))
        assertNull("other 0x00/0x32 frames", ConnectionRules.activationState(ByteArray(21)))
        assertNull("too short", ConnectionRules.activationState(byteArrayOf(0x33, 0x33)))
        assertTrue(ConnectionRules.saysNotActivated(0))
        assertTrue(ConnectionRules.saysNotActivated(2))
        assertFalse(ConnectionRules.saysNotActivated(1))
        assertFalse("unknown until the camera says", ConnectionRules.saysNotActivated(-1))
        assertEquals("uninitialized", ConnectionRules.activateStateName(2))
        assertEquals("unknown (9)", ConnectionRules.activateStateName(9))
    }

    @Test
    fun displayNameUsesTheSsidSuffix() {
        assertEquals("Osmo Nano C2D8", ConnectionRules.displayName("Osmo Nano", "OsmoNano-C2D8"))
        assertEquals("Osmo Nano", ConnectionRules.displayName("Osmo Nano", ""))
        assertEquals("Osmo Nano", ConnectionRules.displayName("Osmo Nano", "NoDash"))
    }

    @Test
    fun usedSpaceIgnoresUnknownStores() {
        assertEquals(1500, ConnectionRules.usedMb(CameraStatus(sdTotalMb = 2000, sdFreeMb = 1000, internalTotalMb = 1000, internalFreeMb = 500)))
        assertEquals(0, ConnectionRules.usedMb(CameraStatus()))
    }

    @Test
    fun unreachableIssue() {
        assertEquals(ConnectionIssue.Unreachable, ConnectionRules.unreachableIssue("Cam", null))
        val blocked = ConnectionRules.unreachableIssue("Cam", BindFailure(vpnActive = true, socketBindError = "EPERM"))
        assertTrue(blocked is ConnectionIssue.NetworkBlocked)
        blocked as ConnectionIssue.NetworkBlocked
        assertEquals("Cam", blocked.ssid)
        assertTrue(blocked.vpnActive)
        assertTrue(blocked.detail.contains("EPERM"))
    }
}
