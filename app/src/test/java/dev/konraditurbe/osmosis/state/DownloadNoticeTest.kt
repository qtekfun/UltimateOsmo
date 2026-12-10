package dev.konraditurbe.osmosis.state

import dev.konraditurbe.osmosis.core.CameraFile
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadNoticeTest {
    private fun job(id: Long, status: JobStatus, done: Long = 0, total: Long = 100) =
        DownloadJob(id, "k$id", CameraFile("DCIM/$id.MP4", ""), null, status, done, total)

    @Test
    fun runningShowsWhichFileAndTheByteProgress() {
        val s = DownloadsState(
            jobs = listOf(job(1, JobStatus.SAVED), job(2, JobStatus.RUNNING, done = 50), job(3, JobStatus.QUEUED), job(4, JobStatus.CANCELLED)),
            running = true, bytesPerSecond = 2000,
        )
        val n = DownloadNotice.of(s)
        assertEquals(DownloadNotice.Kind.RUNNING, n.kind)
        assertEquals("the second of three: cancelled jobs do not count", 2 to 3, n.current to n.total)
        assertEquals(50, n.progress) // 150 of 300 bytes
        assertEquals(2000, n.bytesPerSecond)
    }

    @Test
    fun pausedAndWaiting() {
        val jobs = listOf(job(1, JobStatus.QUEUED))
        assertEquals(DownloadNotice.Kind.PAUSED, DownloadNotice.of(DownloadsState(jobs, paused = true)).kind)
        assertEquals(DownloadNotice.Kind.WAITING, DownloadNotice.of(DownloadsState(jobs, paused = true, waitingForNetwork = true)).kind)
    }

    @Test
    fun doneCarriesTheSummaryAndAnEmptyQueueShowsNothing() {
        val summary = DownloadSummary(2, 1, 0)
        val done = DownloadNotice.of(DownloadsState(listOf(job(1, JobStatus.SAVED)), summary = summary))
        assertEquals(DownloadNotice.Kind.DONE, done.kind)
        assertEquals(summary, done.summary)
        assertEquals(DownloadNotice.Kind.NONE, DownloadNotice.of(DownloadsState()).kind)
    }

    @Test
    fun unknownSizesGiveNoPercentage() {
        val n = DownloadNotice.of(DownloadsState(listOf(job(1, JobStatus.RUNNING, total = 0))))
        assertEquals(0, n.progress)
        assertEquals(0, n.totalBytes)
    }
}
