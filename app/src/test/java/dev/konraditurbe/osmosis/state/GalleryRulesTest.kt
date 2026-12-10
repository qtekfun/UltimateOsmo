package dev.konraditurbe.osmosis.state

import dev.konraditurbe.osmosis.core.CameraFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryRulesTest {
    private fun f(name: String, starred: Boolean = false, handle: Long = 0, cmdHandle: Long = 0, shared: Boolean = false) =
        CameraFile("DCIM/DJI_001/$name", "MISC/THM/DJI_001/$name.scr", handle = handle, cmdHandle = cmdHandle, starred = starred, handleShared = shared)

    private val video1 = f("DJI_20260329115359_0211_D.MP4", starred = true)
    private val photo1 = f("DJI_20260329101500_0210_D.JPG")
    private val video2 = f("DJI_20260328090000_0209_D.MP4")
    private val all = listOf(video1, photo1, video2)

    @Test
    fun sectionsGroupByDayKeepingOrder() {
        val s = GalleryRules.sections(all, MediaFilter.ALL)
        assertEquals(listOf("20260329", "20260328"), s.map { it.ymd })
        assertEquals(listOf(video1, photo1), s[0].files)
    }

    @Test
    fun filters() {
        assertEquals(listOf(photo1), GalleryRules.sections(all, MediaFilter.PHOTOS).flatMap { it.files })
        assertEquals(listOf(video1, video2), GalleryRules.sections(all, MediaFilter.VIDEOS).flatMap { it.files })
        assertEquals(listOf(video1), GalleryRules.sections(all, MediaFilter.FAVORITES).flatMap { it.files })
        assertTrue(GalleryRules.sections(emptyList(), MediaFilter.ALL).isEmpty())
    }

    @Test
    fun toggleAddsAndRemoves() {
        val one = GalleryRules.toggle(emptySet(), video1.path)
        assertEquals(setOf(video1.path), one)
        assertTrue(GalleryRules.toggle(one, video1.path).isEmpty())
    }

    @Test
    fun toggleDaySelectsTheRestThenClearsIt() {
        val day = GalleryRules.sections(all, MediaFilter.ALL)[0]
        val other = video2.path
        val partly = setOf(video1.path, other)
        val full = GalleryRules.toggleDay(partly, day)
        assertEquals("a partly selected day is completed", setOf(video1.path, photo1.path, other), full)
        assertEquals("a fully selected day is cleared, the rest stays", setOf(other), GalleryRules.toggleDay(full, day))
    }

    @Test
    fun favoritePlanTurnsOnWhenAnyIsOffAndOnlyChangesThoseThatDiffer() {
        val (on, change) = GalleryRules.favoritePlan(listOf(video1, photo1))
        assertTrue(on)
        assertEquals(listOf(photo1), change)
        val (off, all) = GalleryRules.favoritePlan(listOf(video1, video1.copy(path = "x")))
        assertFalse(off)
        assertEquals(2, all.size)
    }

    @Test
    fun favoriteHandlePrefersTheDeleteHandle() {
        assertEquals(0x10L, GalleryRules.favoriteHandle(f("a.MP4", handle = 0x10, cmdHandle = 0x20)))
        assertEquals(0x20L, GalleryRules.favoriteHandle(f("a.JPG", cmdHandle = 0x20)))
        assertEquals(0L, GalleryRules.favoriteHandle(f("a.JPG")))
    }

    @Test
    fun deletePlanSkipsFilesWithoutOrWithASharedHandle() {
        val ok = f("a.MP4", handle = 0x10)
        val noHandle = f("b.JPG", cmdHandle = 0x20)
        val shared = f("c.MP4", handle = 0x11, shared = true)
        val (deletable, skipped) = GalleryRules.deletePlan(listOf(ok, noHandle, shared))
        assertEquals(listOf(ok), deletable)
        assertEquals(2, skipped)
    }

    @Test
    fun mergeSortsNewestFirstByTimestampThenSequence() {
        val older = f("DJI_20260327080000_0100_D.MP4")
        val merged = GalleryRules.merge(listOf(video2, video1), listOf(older, photo1))
        assertEquals(listOf(video1, photo1, video2, older), merged)
    }

    @Test
    fun mergeSortsIndexedCamerasByTimeThenIndex() {
        fun idx(name: String, mtime: Long, index: Long) = CameraFile("DCIM/100MEDIA/$name", "", mtimeEpoch = mtime, fileIndex = index)
        val a = idx("A.MP4", 2000, 5)
        val b = idx("B.MP4", 2000, 7)
        val c = idx("C.MP4", 1000, 9)
        assertEquals(listOf(b, a, c), GalleryRules.merge(listOf(a), listOf(c, b)))
    }
}
