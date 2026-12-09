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
 * The download queue. Runs net.MediaDownloader one job at a time, so the queue can pause, cancel and
 * retry between files without changing the engine (see docs/fase0.md, D8). Pause and cancel act
 * when the file in flight finishes; the engine keeps a partial file resumable either way.
 *
 * upstream: MainActivity.onDownloadClicked and maybeResumeAfterRejoin; MediaGridAdapter's queue.
 */
class DownloadQueue(
    private val context: Context,
    private val http: HttpClient,
    private val connection: ConnectionController,
) {
    private val _state = MutableStateFlow(DownloadsState())
    val state: StateFlow<DownloadsState> = _state.asStateFlow()

    /** Called (worker thread) after each file lands in the gallery. */
    var onSaved: ((DownloadJob) -> Unit)? = null

    private val ids = AtomicLong(0)
    private val lock = Object()
    @Volatile private var worker: Thread? = null

    init {
        connection.downloadRunning = { _state.value.running }
        connection.onWifiRejoined = {
            Logs.line("resuming interrupted download after the WiFi rejoin")
            _state.update { s ->
                s.copy(waitingForNetwork = false, jobs = s.jobs.map { if (it.status == JobStatus.FAILED) it.copy(status = JobStatus.QUEUED) else it })
            }
            kick()
        }
    }

    fun isQueued(key: String) = _state.value.jobs.any { it.key == key && !it.finished }

    /** Add files (skipping ones already waiting) and start. */
    fun enqueue(items: List<Triple<String, CameraFile, TrimRange?>>) {
        _state.update { s ->
            val keep = if (s.active == 0) s.jobs.filter { !it.finished } else s.jobs
            val waiting = keep.filter { !it.finished }.map { it.key to it.trim }.toSet()
            val added = items.filter { (k, _, t) -> (k to t) !in waiting }.map { (k, f, t) ->
                DownloadJob(ids.incrementAndGet(), k, f, t, bytesTotal = if (t == null) f.sizeBytes else 0)
            }
            if (added.isNotEmpty()) Logs.line("Downloading ${added.size} item(s)${added.count { it.trim != null }.let { if (it > 0) " ($it trimmed)" else "" }} to gallery...")
            s.copy(jobs = keep + added, summary = null, paused = false)
        }
        kick()
    }

    fun pause() = _state.update { it.copy(paused = true) }

    fun resume() { _state.update { it.copy(paused = false, waitingForNetwork = false) }; kick() }

    fun cancel(id: Long) = _state.update { s ->
        s.copy(jobs = s.jobs.map { if (it.id == id && it.status == JobStatus.QUEUED) it.copy(status = JobStatus.CANCELLED) else it })
    }

    fun cancelAll() = _state.update { s ->
        s.copy(paused = false, jobs = s.jobs.map { if (it.status == JobStatus.QUEUED) it.copy(status = JobStatus.CANCELLED) else it })
    }

    fun retry(id: Long) {
        _state.update { s -> s.copy(summary = null, jobs = s.jobs.map { if (it.id == id && (it.status == JobStatus.FAILED || it.status == JobStatus.CANCELLED)) it.copy(status = JobStatus.QUEUED, bytesDone = 0) else it }) }
        kick()
    }

    fun retryFailed() {
        _state.update { s -> s.copy(summary = null, jobs = s.jobs.map { if (it.status == JobStatus.FAILED) it.copy(status = JobStatus.QUEUED, bytesDone = 0) else it }) }
        kick()
    }

    fun clearFinished() = _state.update { s -> s.copy(jobs = s.jobs.filter { !it.finished }, summary = null) }

    /** The camera went away: what is left stays in the list as failed, to retry with the next camera session. */
    fun onSessionClosed() = _state.update { s ->
        s.copy(paused = false, waitingForNetwork = false, jobs = s.jobs.map { if (it.status == JobStatus.QUEUED) it.copy(status = JobStatus.FAILED) else it })
    }

    private fun kick() {
        synchronized(lock) {
            if (worker?.isAlive == true) return
            val t = Thread({ runLoop() }, "uo-downloads")
            worker = t
            t.start()
        }
    }

    private fun next(): DownloadJob? {
        val s = _state.value
        if (s.paused || s.waitingForNetwork) return null
        return s.jobs.firstOrNull { it.status == JobStatus.QUEUED }
    }

    private fun setJob(id: Long, f: (DownloadJob) -> DownloadJob) = _state.update { s -> s.copy(jobs = s.jobs.map { if (it.id == id) f(it) else it }) }

    private fun runLoop() {
        _state.update { it.copy(running = true, summary = null) }
        val downloader = MediaDownloader(context, http, Logs::line)
        var saved = 0; var skipped = 0; var failed = 0
        try {
            while (true) {
                val job = next() ?: break
                if (!connection.isWifiUp && connection.session.value != null) {
                    Logs.line("downloads: camera Wi‑Fi is down — waiting for the rejoin")
                    _state.update { it.copy(waitingForNetwork = true) }
                    break
                }
                setJob(job.id) { it.copy(status = JobStatus.RUNNING, bytesDone = 0) }
                var lastTime = SystemClock.elapsedRealtime()
                var lastBytes = 0L
                var result = JobStatus.FAILED
                downloader.run(listOf(MediaDownloader.Job(job.file, job.trim)), object : MediaDownloader.Progress {
                    override fun onStart(totalFiles: Int, totalBytes: Long) { setJob(job.id) { it.copy(bytesTotal = totalBytes) } }
                    override fun onFileStart(index: Int, name: String, fileBytes: Long) { setJob(job.id) { it.copy(bytesTotal = fileBytes) } }
                    override fun onTick(fileDone: Long, overallDone: Long) {
                        val now = SystemClock.elapsedRealtime()
                        val dt = now - lastTime
                        if (dt >= 500) {
                            val rate = (fileDone - lastBytes).coerceAtLeast(0) * 1000 / dt
                            lastTime = now; lastBytes = fileDone
                            _state.update { s ->
                                val smooth = if (s.bytesPerSecond == 0L) rate else (s.bytesPerSecond * 7 + rate * 3) / 10
                                s.copy(bytesPerSecond = smooth, jobs = s.jobs.map { if (it.id == job.id) it.copy(bytesDone = fileDone) else it })
                            }
                        }
                    }
                    override fun onFileDone(index: Int, done: Boolean) {}
                    override fun onComplete(saved: Int, skipped: Int, failed: Int) {
                        result = when {
                            saved > 0 -> JobStatus.SAVED
                            skipped > 0 -> JobStatus.SKIPPED
                            else -> JobStatus.FAILED
                        }
                    }
                })
                when (result) {
                    JobStatus.SAVED -> saved++
                    JobStatus.SKIPPED -> skipped++
                    else -> failed++
                }
                setJob(job.id) { it.copy(status = result, bytesDone = it.bytesTotal) }
                if (result != JobStatus.FAILED) onSaved?.invoke(job)
            }
        } finally {
            val s = _state.value
            val finished = s.active == 0
            Logs.line("DONE: $saved saved, $skipped skipped, $failed failed")
            _state.update {
                it.copy(
                    running = false, bytesPerSecond = 0,
                    summary = if (finished && it.jobs.isNotEmpty()) DownloadSummary(
                        it.jobs.count { j -> j.status == JobStatus.SAVED },
                        it.jobs.count { j -> j.status == JobStatus.SKIPPED },
                        it.jobs.count { j -> j.status == JobStatus.FAILED },
                    ) else null,
                )
            }
            synchronized(lock) { worker = null }
            // A job queued while this loop was finishing would otherwise wait for the next enqueue.
            if (next() != null) kick()
        }
    }
}
