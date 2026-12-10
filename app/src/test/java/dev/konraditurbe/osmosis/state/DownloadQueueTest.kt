package dev.konraditurbe.osmosis.state

import dev.konraditurbe.osmosis.core.CameraFile
import dev.konraditurbe.osmosis.core.TrimRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class QueueRulesTest {
    private val ids = AtomicLong()
    private fun file(name: String, size: Long = 100) = CameraFile("DCIM/DJI_001/$name", "MISC/THM/DJI_001/$name.scr", sizeBytes = size)
    private fun item(name: String, trim: TrimRange? = null) = Triple("DCIM/DJI_001/$name", file(name), trim)
    private fun enqueue(s: DownloadsState, vararg items: Triple<String, CameraFile, TrimRange?>) = QueueRules.enqueue(s, items.toList(), ids::incrementAndGet).first

    @Test
    fun enqueueSkipsFilesAlreadyWaiting() {
        val s = enqueue(DownloadsState(), item("a.MP4"), item("b.MP4"))
        val again = enqueue(s, item("a.MP4"), item("c.MP4"))
        assertEquals(listOf("a.MP4", "b.MP4", "c.MP4"), again.jobs.map { it.file.name })
    }

    @Test
    fun theSameFileWithAnotherTrimIsAnotherJob() {
        val s = enqueue(DownloadsState(), item("a.MP4"), item("a.MP4", TrimRange(0, 5000)))
        assertEquals(2, s.jobs.size)
        assertEquals(100, s.jobs[0].bytesTotal)
        assertEquals("a trimmed job's size is unknown until the engine reports it", 0, s.jobs[1].bytesTotal)
    }

    @Test
    fun enqueueAfterADrainedRunDropsTheOldJobs() {
        val done = enqueue(DownloadsState(), item("a.MP4")).let { s -> s.copy(jobs = s.jobs.map { it.copy(status = JobStatus.SAVED) }, summary = DownloadSummary(1, 0, 0)) }
        val next = enqueue(done, item("b.MP4"))
        assertEquals(listOf("b.MP4"), next.jobs.map { it.file.name })
        assertNull(next.summary)
    }

    @Test
    fun enqueueWhileRunningKeepsFinishedJobsAndUnpauses() {
        val s = enqueue(DownloadsState(), item("a.MP4"), item("b.MP4")).let { s ->
            s.copy(paused = true, jobs = listOf(s.jobs[0].copy(status = JobStatus.SAVED), s.jobs[1]))
        }
        val next = enqueue(s, item("a.MP4"))
        assertEquals("a finished file can be queued again", 3, next.jobs.size)
        assertFalse(next.paused)
    }

    @Test
    fun cancelOnlyTouchesWaitingJobs() {
        val s = enqueue(DownloadsState(), item("a.MP4"), item("b.MP4")).let { s ->
            s.copy(jobs = listOf(s.jobs[0].copy(status = JobStatus.RUNNING), s.jobs[1]))
        }
        val c = QueueRules.cancel(QueueRules.cancel(s, s.jobs[0].id), s.jobs[1].id)
        assertEquals(listOf(JobStatus.RUNNING, JobStatus.CANCELLED), c.jobs.map { it.status })
        val all = QueueRules.cancelAll(s.copy(paused = true))
        assertEquals(listOf(JobStatus.RUNNING, JobStatus.CANCELLED), all.jobs.map { it.status })
        assertFalse(all.paused)
    }

    @Test
    fun retryRequeuesFailedOrCancelledAndResetsProgress() {
        val s = enqueue(DownloadsState(), item("a.MP4"), item("b.MP4"), item("c.MP4")).let { s ->
            s.copy(jobs = listOf(
                s.jobs[0].copy(status = JobStatus.FAILED, bytesDone = 40),
                s.jobs[1].copy(status = JobStatus.CANCELLED),
                s.jobs[2].copy(status = JobStatus.SAVED),
            ), summary = DownloadSummary(1, 0, 1))
        }
        val one = QueueRules.retry(s, s.jobs[1].id)
        assertEquals(listOf(JobStatus.FAILED, JobStatus.QUEUED, JobStatus.SAVED), one.jobs.map { it.status })
        assertNull(one.summary)
        assertEquals("a saved file is not retried", JobStatus.SAVED, QueueRules.retry(s, s.jobs[2].id).jobs[2].status)
        val failed = QueueRules.retryFailed(s)
        assertEquals(listOf(JobStatus.QUEUED, JobStatus.CANCELLED, JobStatus.SAVED), failed.jobs.map { it.status })
        assertEquals(0, failed.jobs[0].bytesDone)
    }

    @Test
    fun sessionClosedFailsWhatIsWaitingAndRejoinRequeuesIt() {
        val s = enqueue(DownloadsState(), item("a.MP4"), item("b.MP4")).let { s ->
            s.copy(paused = true, waitingForNetwork = true, jobs = listOf(s.jobs[0].copy(status = JobStatus.SAVED), s.jobs[1]))
        }
        val closed = QueueRules.sessionClosed(s)
        assertEquals(listOf(JobStatus.SAVED, JobStatus.FAILED), closed.jobs.map { it.status })
        assertFalse(closed.paused || closed.waitingForNetwork)
        val back = QueueRules.wifiRejoined(closed.copy(waitingForNetwork = true))
        assertEquals(listOf(JobStatus.SAVED, JobStatus.QUEUED), back.jobs.map { it.status })
        assertFalse(back.waitingForNetwork)
    }

    @Test
    fun clearFinishedKeepsWhatIsLeft() {
        val s = enqueue(DownloadsState(), item("a.MP4"), item("b.MP4")).let { s ->
            s.copy(jobs = listOf(s.jobs[0].copy(status = JobStatus.SKIPPED), s.jobs[1]), summary = DownloadSummary(0, 1, 0))
        }
        val c = QueueRules.clearFinished(s)
        assertEquals(listOf("b.MP4"), c.jobs.map { it.file.name })
        assertNull(c.summary)
    }

    @Test
    fun nextWaitsWhilePausedOrOffline() {
        val s = enqueue(DownloadsState(), item("a.MP4"))
        assertEquals("a.MP4", QueueRules.next(s)?.file?.name)
        assertNull(QueueRules.next(s.copy(paused = true)))
        assertNull(QueueRules.next(s.copy(waitingForNetwork = true)))
    }

    @Test
    fun resultAndSummary() {
        assertEquals(JobStatus.SAVED, QueueRules.result(1, 0))
        assertEquals(JobStatus.SKIPPED, QueueRules.result(0, 1))
        assertEquals(JobStatus.FAILED, QueueRules.result(0, 0))
        val s = enqueue(DownloadsState(), item("a.MP4"), item("b.MP4"), item("c.MP4"))
        assertNull("no summary while a job waits", QueueRules.summary(s))
        val done = s.copy(jobs = listOf(s.jobs[0].copy(status = JobStatus.SAVED), s.jobs[1].copy(status = JobStatus.FAILED), s.jobs[2].copy(status = JobStatus.CANCELLED)))
        assertEquals(DownloadSummary(1, 0, 1), QueueRules.summary(done))
        assertNull(QueueRules.summary(DownloadsState()))
    }

    @Test
    fun totalsIgnoreCancelledJobs() {
        val s = enqueue(DownloadsState(), item("a.MP4"), item("b.MP4"), item("c.MP4")).let { s ->
            s.copy(jobs = listOf(s.jobs[0].copy(status = JobStatus.SAVED, bytesDone = 0), s.jobs[1].copy(status = JobStatus.RUNNING, bytesDone = 30), s.jobs[2].copy(status = JobStatus.CANCELLED)))
        }
        assertEquals(200, s.totalBytes)
        assertEquals(130, s.doneBytes)
        assertEquals(1, s.active)
    }

    @Test
    fun speedIsSmoothed() {
        assertEquals(1000, QueueRules.smoothRate(0, 1000))
        assertEquals(1300, QueueRules.smoothRate(1000, 2000))
    }
}

class DownloadQueueTest {
    private class FakeLink : DownloadLink {
        @Volatile override var wifiUp = true
        @Volatile override var sessionOpen = true
        var running: () -> Boolean = { false }
        var onRejoin: () -> Unit = {}
        override fun bind(running: () -> Boolean, onRejoin: () -> Unit) { this.running = running; this.onRejoin = onRejoin }
    }

    private fun file(name: String) = CameraFile("DCIM/DJI_001/$name", "MISC/THM/DJI_001/$name.scr", sizeBytes = 100)
    private fun items(vararg names: String) = names.map { Triple("DCIM/DJI_001/$it", file(it), null as TrimRange?) }

    @Test
    fun runsEveryJobOneAtATimeAndSummarises() {
        val link = FakeLink()
        val outcome = mapOf("a.MP4" to JobStatus.SAVED, "b.MP4" to JobStatus.SKIPPED, "c.MP4" to JobStatus.FAILED)
        val order = mutableListOf<String>()
        val q = DownloadQueue(link, { job, onTotal, onBytes ->
            synchronized(order) { order += job.file.name }
            onTotal(100); onBytes(50); onBytes(100)
            outcome.getValue(job.file.name)
        }, { 0L })
        val saved = mutableListOf<String>()
        q.onSaved = { synchronized(saved) { saved += it.file.name } }
        q.enqueue(items("a.MP4", "b.MP4", "c.MP4"))
        q.awaitIdle()
        val s = q.state.value
        assertEquals(listOf("a.MP4", "b.MP4", "c.MP4"), order)
        assertEquals(listOf(JobStatus.SAVED, JobStatus.SKIPPED, JobStatus.FAILED), s.jobs.map { it.status })
        assertEquals("a failed file is not reported as saved", listOf("a.MP4", "b.MP4"), saved)
        assertEquals(DownloadSummary(1, 1, 1), s.summary)
        assertFalse(s.running)
        assertFalse(link.running())
    }

    @Test
    fun pauseStopsBetweenFilesAndResumeContinues() {
        val link = FakeLink()
        val inFirst = CountDownLatch(1)
        val release = CountDownLatch(1)
        val q = DownloadQueue(link, { job, _, _ ->
            if (job.file.name == "a.MP4") { inFirst.countDown(); release.await(5, TimeUnit.SECONDS) }
            JobStatus.SAVED
        }, { 0L })
        q.enqueue(items("a.MP4", "b.MP4"))
        assertTrue(inFirst.await(5, TimeUnit.SECONDS))
        assertTrue("the connection sees a download in flight", link.running())
        q.pause()
        release.countDown()
        q.awaitIdle()
        assertEquals(listOf(JobStatus.SAVED, JobStatus.QUEUED), q.state.value.jobs.map { it.status })
        assertNull("no summary while paused with work left", q.state.value.summary)
        q.resume()
        q.awaitIdle()
        assertEquals(listOf(JobStatus.SAVED, JobStatus.SAVED), q.state.value.jobs.map { it.status })
    }

    @Test
    fun waitsForTheCameraWifiAndResumesOnRejoin() {
        val link = FakeLink().apply { wifiUp = false }
        val q = DownloadQueue(link, { _, _, _ -> JobStatus.SAVED }, { 0L })
        q.enqueue(items("a.MP4"))
        q.awaitIdle()
        assertTrue(q.state.value.waitingForNetwork)
        assertEquals(JobStatus.QUEUED, q.state.value.jobs.single().status)
        link.wifiUp = true
        link.onRejoin()
        q.awaitIdle()
        assertFalse(q.state.value.waitingForNetwork)
        assertEquals(JobStatus.SAVED, q.state.value.jobs.single().status)
    }

    @Test
    fun rejoinRetriesFilesThatFailedWhenTheWifiDropped() {
        val link = FakeLink()
        var fail = true
        val q = DownloadQueue(link, { _, _, _ -> if (fail) JobStatus.FAILED else JobStatus.SAVED }, { 0L })
        q.enqueue(items("a.MP4"))
        q.awaitIdle()
        assertEquals(JobStatus.FAILED, q.state.value.jobs.single().status)
        fail = false
        link.onRejoin()
        q.awaitIdle()
        assertEquals(JobStatus.SAVED, q.state.value.jobs.single().status)
    }

    @Test
    fun speedIsSampledEveryHalfSecond() {
        val link = FakeLink()
        val now = AtomicLong(0)
        val rates = mutableListOf<Long>()
        lateinit var q: DownloadQueue
        q = DownloadQueue(link, { _, onTotal, onBytes ->
            onTotal(10_000)
            now.set(250); onBytes(1_000); rates += q.state.value.bytesPerSecond   // too soon: no sample
            now.set(1000); onBytes(5_000); rates += q.state.value.bytesPerSecond  // 5000 B in 1 s
            now.set(2000); onBytes(7_000); rates += q.state.value.bytesPerSecond  // 2000 B in 1 s, smoothed
            JobStatus.SAVED
        }, now::get)
        q.enqueue(items("a.MP4"))
        q.awaitIdle()
        assertEquals(listOf(0L, 5000L, 4100L), rates)
        val s = q.state.value
        assertEquals("the speed is cleared when the queue stops", 0, s.bytesPerSecond)
        assertEquals("the finished job shows its full size", 10_000, s.jobs.single().bytesDone)
    }
}
