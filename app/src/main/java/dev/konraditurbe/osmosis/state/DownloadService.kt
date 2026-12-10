package dev.konraditurbe.osmosis.state

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.konraditurbe.osmosis.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch

/** What the downloads notification says, worked out from the queue alone so it can be tested. */
internal data class DownloadNotice(
    val kind: Kind,
    val current: Int = 0,
    val total: Int = 0,
    val progress: Int = 0,
    val doneBytes: Long = 0,
    val totalBytes: Long = 0,
    val bytesPerSecond: Long = 0,
    val summary: DownloadSummary? = null,
) {
    enum class Kind { RUNNING, PAUSED, WAITING, DONE, NONE }

    companion object {
        fun of(s: DownloadsState): DownloadNotice {
            val counted = s.jobs.filter { it.status != JobStatus.CANCELLED }
            val left = s.active
            if (left == 0) return if (s.summary != null) DownloadNotice(Kind.DONE, summary = s.summary) else DownloadNotice(Kind.NONE)
            val kind = when {
                s.waitingForNetwork -> Kind.WAITING
                s.paused -> Kind.PAUSED
                else -> Kind.RUNNING
            }
            val total = counted.size
            val progress = if (s.totalBytes > 0) (s.doneBytes * 100 / s.totalBytes).toInt().coerceIn(0, 100) else 0
            return DownloadNotice(kind, current = total - left + 1, total = total, progress = progress,
                doneBytes = s.doneBytes, totalBytes = s.totalBytes, bytesPerSecond = s.bytesPerSecond)
        }
    }
}

/**
 * Keeps the process alive while the download queue has work, so a long batch survives leaving the app
 * or turning the screen off, and shows its progress with pause, resume and cancel. The queue itself
 * still runs in [DownloadQueue]; this only watches it. Started by [DownloadService.watch].
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watcher: Job? = null
    private val queue get() = AppGraph.get(this).downloads
    private val manager get() = getSystemService(NotificationManager::class.java)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> queue.pause()
            ACTION_RESUME -> queue.resume()
            ACTION_CANCEL -> queue.cancelAll()
        }
        createChannel()
        // startForegroundService needs startForeground on every start, even one that only carries an action.
        ServiceCompat.startForeground(
            this, ONGOING_ID, build(DownloadNotice.of(queue.state.value)),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        if (watcher == null) {
            watcher = scope.launch {
                @OptIn(kotlinx.coroutines.FlowPreview::class)
                queue.state.sample(500).map(DownloadNotice::of).distinctUntilChanged().collect { n ->
                    if (n.kind == DownloadNotice.Kind.DONE || n.kind == DownloadNotice.Kind.NONE) {
                        finish(n)
                    } else {
                        manager.notify(ONGOING_ID, build(n))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun finish(n: DownloadNotice) {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (n.kind == DownloadNotice.Kind.DONE) manager.notify(DONE_ID, build(n))
        watcher?.cancel(); watcher = null
        stopSelf()
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun createChannel() {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.uo_downloads), NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun action(action: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, DownloadService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun build(n: DownloadNotice): Notification {
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        if (n.kind == DownloadNotice.Kind.DONE || n.kind == DownloadNotice.Kind.NONE) {
            val s = n.summary ?: DownloadSummary(0, 0, 0)
            return b.setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(getString(R.string.uo_notif_done))
                .setContentText(getString(R.string.uo_summary, s.saved, s.skipped, s.failed))
                .setAutoCancel(true)
                .build()
        }
        val bytes = "${fmtBytes(n.doneBytes)} / ${fmtBytes(n.totalBytes)}"
        b.setOngoing(true)
            .setContentTitle(getString(R.string.uo_notif_progress, n.current, n.total))
            .setProgress(100, n.progress, n.totalBytes == 0L)
        when (n.kind) {
            DownloadNotice.Kind.WAITING -> b.setContentText(getString(R.string.uo_waiting_network))
                .addAction(0, getString(R.string.uo_cancel_all), action(ACTION_CANCEL, 3))
            DownloadNotice.Kind.PAUSED -> b.setContentText(getString(R.string.uo_notif_paused, bytes))
                .addAction(0, getString(R.string.uo_resume), action(ACTION_RESUME, 2))
                .addAction(0, getString(R.string.uo_cancel_all), action(ACTION_CANCEL, 3))
            else -> b.setContentText(if (n.bytesPerSecond > 0) "$bytes · ${getString(R.string.uo_speed, fmtBytes(n.bytesPerSecond))}" else bytes)
                .addAction(0, getString(R.string.uo_pause), action(ACTION_PAUSE, 1))
                .addAction(0, getString(R.string.uo_cancel_all), action(ACTION_CANCEL, 3))
        }
        return b.build()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val ONGOING_ID = 43
        private const val DONE_ID = 44
        private const val ACTION_PAUSE = "pause"
        private const val ACTION_RESUME = "resume"
        private const val ACTION_CANCEL = "cancel"

        /**
         * Start the service whenever the queue gets work. Downloads are queued from the app, in the
         * foreground, which is when Android allows starting a foreground service.
         */
        fun watch(context: Context, queue: DownloadQueue, scope: CoroutineScope) {
            scope.launch {
                queue.state.map { it.active > 0 }.distinctUntilChanged().collect { busy ->
                    if (busy) runCatching { ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java)) }
                        .onFailure { Logs.line("downloads: could not start the background service: ${it.message}") }
                }
            }
        }
    }
}
