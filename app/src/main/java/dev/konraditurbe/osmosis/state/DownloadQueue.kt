package dev.konraditurbe.osmosis.state

import android.content.Context
import android.os.SystemClock
import dev.konraditurbe.osmosis.core.CameraFile
import dev.konraditurbe.osmosis.core.TrimRange
import dev.konraditurbe.osmosis.net.HttpClient
import dev.konraditurbe.osmosis.net.MediaDownloader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

enum class JobStatus { QUEUED, RUNNING, SAVED, SKIPPED, FAILED, CANCELLED }

data class DownloadJob(
    val id: Long,
    /** Queue key: the grid cell's path (a burst is queued under its lead frame). */
    val key: String,
    val file: CameraFile,
    val trim: TrimRange?,
    val status: JobStatus = JobStatus.QUEUED,
    val bytesDone: Long = 0,
    val bytesTotal: Long = 0,
) {
    val finished get() = status == JobStatus.SAVED || status == JobStatus.SKIPPED || status == JobStatus.FAILED || status == JobStatus.CANCELLED
}

data class DownloadSummary(val saved: Int, val skipped: Int, val failed: Int)

data class DownloadsState(
    val jobs: List<DownloadJob> = emptyList(),
    val running: Boolean = false,
    val paused: Boolean = false,
    /** Paused by itself because the camera's Wi‑Fi dropped; resumes on rejoin. */
    val waitingForNetwork: Boolean = false,
    val bytesPerSecond: Long = 0,
    /** Shown once the queue has drained. */
    val summary: DownloadSummary? = null,
) {
    val active get() = jobs.count { !it.finished }
    val totalBytes get() = jobs.filter { it.status != JobStatus.CANCELLED }.sumOf { it.bytesTotal }
    val doneBytes get() = jobs.filter { it.status != JobStatus.CANCELLED }.sumOf {
        if (it.status == JobStatus.SAVED || it.status == JobStatus.SKIPPED) it.bytesTotal else it.bytesDone
    }
}

/**
 * The queue's state changes, as pure functions so they can be tested without a camera.
 * [DownloadQueue] applies them to its StateFlow.
 */
internal object QueueRules {
    /**
     * Add files and clear the last summary. A file already waiting with the same trim is not added
     * twice. When nothing is active, the finished jobs of the last run are dropped first.
     */
    fun enqueue(s: DownloadsState, items: List<Triple<String, CameraFile, TrimRange?>>, newId: () -> Long): Pair<DownloadsState, List<DownloadJob>> {
        val keep = if (s.active == 0) s.jobs.filter { !it.finished } else s.jobs
        val waiting = keep.filter { !it.finished }.map { it.key to it.trim }.toSet()
        val added = items.filter { (k, _, t) -> (k to t) !in waiting }.map { (k, f, t) ->
            DownloadJob(newId(), k, f, t, bytesTotal = if (t == null) f.sizeBytes else 0)
        }
        return s.copy(jobs = keep + added, summary = null, paused = false) to added
    }

    /** Only a job still waiting can be cancelled: the one in flight finishes. */
    fun cancel(s: DownloadsState, id: Long) =
        s.copy(jobs = s.jobs.map { if (it.id == id && it.status == JobStatus.QUEUED) it.copy(status = JobStatus.CANCELLED) else it })

    fun cancelAll(s: DownloadsState) =
        s.copy(paused = false, jobs = s.jobs.map { if (it.status == JobStatus.QUEUED) it.copy(status = JobStatus.CANCELLED) else it })

    fun retry(s: DownloadsState, id: Long) = s.copy(summary = null, jobs = s.jobs.map {
        if (it.id == id && (it.status == JobStatus.FAILED || it.status == JobStatus.CANCELLED)) it.copy(status = JobStatus.QUEUED, bytesDone = 0) else it
    })

    fun retryFailed(s: DownloadsState) = s.copy(summary = null, jobs = s.jobs.map {
        if (it.status == JobStatus.FAILED) it.copy(status = JobStatus.QUEUED, bytesDone = 0) else it
    })

    fun clearFinished(s: DownloadsState) = s.copy(jobs = s.jobs.filter { !it.finished }, summary = null)

    /** The camera went away: what is left stays in the list as failed, to retry with the next session. */
    fun sessionClosed(s: DownloadsState) = s.copy(
        paused = false, waitingForNetwork = false,
        jobs = s.jobs.map { if (it.status == JobStatus.QUEUED) it.copy(status = JobStatus.FAILED) else it },
    )

    /** The camera Wi‑Fi is back: failed jobs go back in the queue. */
    fun wifiRejoined(s: DownloadsState) = s.copy(
        waitingForNetwork = false,
        jobs = s.jobs.map { if (it.status == JobStatus.FAILED) it.copy(status = JobStatus.QUEUED) else it },
    )

    /** The next job to run, or null while paused or waiting for the network. */
    fun next(s: DownloadsState): DownloadJob? =
        if (s.paused || s.waitingForNetwork) null else s.jobs.firstOrNull { it.status == JobStatus.QUEUED }

    /** What one engine run reported, as the job's final status. */
    fun result(saved: Int, skipped: Int): JobStatus = when {
        saved > 0 -> JobStatus.SAVED
        skipped > 0 -> JobStatus.SKIPPED
        else -> JobStatus.FAILED
    }

    /** Speed shown in the sheet: 70 % previous, 30 % new sample, so it does not jump every tick. */
    fun smoothRate(previous: Long, sample: Long) = if (previous == 0L) sample else (previous * 7 + sample * 3) / 10

    /** The summary once the queue has drained, null while anything is still waiting. */
    fun summary(s: DownloadsState): DownloadSummary? =
        if (s.active == 0 && s.jobs.isNotEmpty()) DownloadSummary(
            s.jobs.count { it.status == JobStatus.SAVED },
            s.jobs.count { it.status == JobStatus.SKIPPED },
            s.jobs.count { it.status == JobStatus.FAILED },
        ) else null
}

/** What the queue needs from the connection. [ConnectionController] in the app, a fake in tests. */
internal interface DownloadLink {
    val wifiUp: Boolean
    val sessionOpen: Boolean
    /** [running] tells the connection a download is in flight; [onRejoin] is called when its Wi‑Fi is back. */
    fun bind(running: () -> Boolean, onRejoin: () -> Unit)
}

/** Downloads one job and returns its final status, reporting bytes through [onBytes] (total, done). */
internal fun interface JobRunner {
    fun run(job: DownloadJob, onTotal: (Long) -> Unit, onBytes: (Long) -> Unit): JobStatus
}

/**
 * The download queue. Runs net.MediaDownloader one job at a time, so the queue can pause, cancel and
 * retry between files without changing the engine (see docs/fase0.md, D8). Pause and cancel act
 * when the file in flight finishes; the engine keeps a partial file resumable either way.
 *
 * upstream: MainActivity.onDownloadClicked and maybeResumeAfterRejoin; MediaGridAdapter's queue.
 */
class DownloadQueue internal constructor(
    private val link: DownloadLink,
    private val runner: JobRunner,
    private val clock: () -> Long,
) {
    constructor(context: Context, http: HttpClient, connection: ConnectionController) : this(
        connectionLink(connection), engineRunner(context, http), SystemClock::elapsedRealtime,
    )

    private val _state = MutableStateFlow(DownloadsState())
    val state: StateFlow<DownloadsState> = _state.asStateFlow()

    /** Called (worker thread) after each file lands in the gallery. */
    var onSaved: ((DownloadJob) -> Unit)? = null

    private val ids = AtomicLong(0)
    private val lock = Object()
    @Volatile private var worker: Thread? = null

    init {
        link.bind(running = { _state.value.running }) {
            Logs.line("resuming interrupted download after the WiFi rejoin")
            _state.update(QueueRules::wifiRejoined)
            kick()
        }
    }

    fun isQueued(key: String) = _state.value.jobs.any { it.key == key && !it.finished }

    /** Add files (skipping ones already waiting) and start. */
    fun enqueue(items: List<Triple<String, CameraFile, TrimRange?>>) {
        var added = emptyList<DownloadJob>()
        _state.update { s -> QueueRules.enqueue(s, items, ids::incrementAndGet).also { added = it.second }.first }
        if (added.isNotEmpty()) Logs.line("Downloading ${added.size} item(s)${added.count { it.trim != null }.let { if (it > 0) " ($it trimmed)" else "" }} to gallery...")
        kick()
    }

    fun pause() = _state.update { it.copy(paused = true) }

    fun resume() { _state.update { it.copy(paused = false, waitingForNetwork = false) }; kick() }

    fun cancel(id: Long) = _state.update { QueueRules.cancel(it, id) }

    fun cancelAll() = _state.update(QueueRules::cancelAll)

    fun retry(id: Long) { _state.update { QueueRules.retry(it, id) }; kick() }

    fun retryFailed() { _state.update(QueueRules::retryFailed); kick() }

    fun clearFinished() = _state.update(QueueRules::clearFinished)

    /** The camera went away: what is left stays in the list as failed, to retry with the next camera session. */
    fun onSessionClosed() = _state.update(QueueRules::sessionClosed)

    /** For tests: wait until the worker thread has stopped. */
    internal fun awaitIdle(timeoutMs: Long = 5000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val t = synchronized(lock) { worker } ?: return
            t.join(50)
        }
    }

    private fun kick() {
        synchronized(lock) {
            if (worker?.isAlive == true) return
            val t = Thread({ runLoop() }, "uo-downloads")
            worker = t
            t.start()
        }
    }

    private fun setJob(id: Long, f: (DownloadJob) -> DownloadJob) = _state.update { s -> s.copy(jobs = s.jobs.map { if (it.id == id) f(it) else it }) }

    private fun runLoop() {
        _state.update { it.copy(running = true, summary = null) }
        var saved = 0; var skipped = 0; var failed = 0
        try {
            while (true) {
                val job = QueueRules.next(_state.value) ?: break
                if (!link.wifiUp && link.sessionOpen) {
                    Logs.line("downloads: camera Wi‑Fi is down — waiting for the rejoin")
                    _state.update { it.copy(waitingForNetwork = true) }
                    break
                }
                setJob(job.id) { it.copy(status = JobStatus.RUNNING, bytesDone = 0) }
                var lastTime = clock()
                var lastBytes = 0L
                val result = runner.run(job, onTotal = { total -> setJob(job.id) { it.copy(bytesTotal = total) } }) { fileDone ->
                    val now = clock()
                    val dt = now - lastTime
                    if (dt >= 500) {
                        val rate = (fileDone - lastBytes).coerceAtLeast(0) * 1000 / dt
                        lastTime = now; lastBytes = fileDone
                        _state.update { s ->
                            s.copy(bytesPerSecond = QueueRules.smoothRate(s.bytesPerSecond, rate), jobs = s.jobs.map { if (it.id == job.id) it.copy(bytesDone = fileDone) else it })
                        }
                    }
                }
                when (result) {
                    JobStatus.SAVED -> saved++
                    JobStatus.SKIPPED -> skipped++
                    else -> failed++
                }
                setJob(job.id) { it.copy(status = result, bytesDone = it.bytesTotal) }
                if (result != JobStatus.FAILED) onSaved?.invoke(job)
            }
        } finally {
            Logs.line("DONE: $saved saved, $skipped skipped, $failed failed")
            _state.update { it.copy(running = false, bytesPerSecond = 0, summary = QueueRules.summary(it)) }
            synchronized(lock) { worker = null }
            // A job queued while this loop was finishing would otherwise wait for the next enqueue.
            if (QueueRules.next(_state.value) != null) kick()
        }
    }

    private companion object {
        fun connectionLink(c: ConnectionController) = object : DownloadLink {
            override val wifiUp get() = c.isWifiUp
            override val sessionOpen get() = c.session.value != null
            override fun bind(running: () -> Boolean, onRejoin: () -> Unit) {
                c.downloadRunning = running
                c.onWifiRejoined = onRejoin
            }
        }

        fun engineRunner(context: Context, http: HttpClient) = JobRunner { job, onTotal, onBytes ->
            var result = JobStatus.FAILED
            MediaDownloader(context, http, Logs::line).run(listOf(MediaDownloader.Job(job.file, job.trim)), object : MediaDownloader.Progress {
                override fun onStart(totalFiles: Int, totalBytes: Long) = onTotal(totalBytes)
                override fun onFileStart(index: Int, name: String, fileBytes: Long) = onTotal(fileBytes)
                override fun onTick(fileDone: Long, overallDone: Long) = onBytes(fileDone)
                override fun onFileDone(index: Int, done: Boolean) {}
                override fun onComplete(saved: Int, skipped: Int, failed: Int) { result = QueueRules.result(saved, skipped) }
            })
            result
        }
    }
}
