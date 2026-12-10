package dev.konraditurbe.osmosis.compose

import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.konraditurbe.osmosis.R
import dev.konraditurbe.osmosis.compose.theme.StatusColors
import dev.konraditurbe.osmosis.state.DownloadJob
import dev.konraditurbe.osmosis.state.DownloadQueue
import dev.konraditurbe.osmosis.state.JobStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsSheet(queue: DownloadQueue, onDismiss: () -> Unit) {
    val state by queue.state.collectAsStateWithLifecycle()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Text(stringResource(R.string.uo_downloads), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            if (state.jobs.isEmpty()) {
                Text(stringResource(R.string.uo_downloads_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(32.dp))
                return@Column
            }
            val total = state.totalBytes
            val done = state.doneBytes
            LinearProgressIndicator(
                progress = { if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Row {
                Text("${fmtBytes(done)} / ${fmtBytes(total)}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                if (state.running && state.bytesPerSecond > 0) {
                    Text(stringResource(R.string.uo_speed, fmtBytes(state.bytesPerSecond)), style = MaterialTheme.typography.labelLarge)
                }
            }
            if (state.waitingForNetwork) {
                Text(stringResource(R.string.uo_waiting_network), color = StatusColors.warn, style = MaterialTheme.typography.bodyMedium)
            }
            state.summary?.let { s ->
                Card(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    colors = CardDefaults.cardColors(containerColor = if (s.failed > 0) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Text(
                        stringResource(R.string.uo_summary, s.saved, s.skipped, s.failed),
                        modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.titleSmall,
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.active > 0) {
                    if (state.paused || state.waitingForNetwork) {
                        FilledTonalButton(onClick = queue::resume) { Icon(Icons.Filled.PlayArrow, null); Text(stringResource(R.string.uo_resume)) }
                    } else {
                        FilledTonalButton(onClick = queue::pause) { Icon(Icons.Filled.Pause, null); Text(stringResource(R.string.uo_pause)) }
                    }
                    OutlinedButton(onClick = queue::cancelAll) { Text(stringResource(R.string.uo_cancel_all)) }
                }
                if (state.jobs.any { it.status == JobStatus.FAILED }) {
                    OutlinedButton(onClick = queue::retryFailed) { Icon(Icons.Filled.Refresh, null); Text(stringResource(R.string.uo_retry_failed)) }
                }
                if (state.active == 0) OutlinedButton(onClick = queue::clearFinished) { Text(stringResource(R.string.uo_clear_finished)) }
            }
            LazyColumn(Modifier.heightIn(max = 480.dp)) {
                items(state.jobs, key = { it.id }) { job -> JobRow(job, queue) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun JobRow(job: DownloadJob, queue: DownloadQueue) {
    ListItem(
        content = { Text(job.file.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Column {
                Text(statusText(job), style = MaterialTheme.typography.bodySmall)
                if (job.status == JobStatus.RUNNING) {
                    LinearProgressIndicator(
                        progress = { if (job.bytesTotal > 0) (job.bytesDone.toFloat() / job.bytesTotal).coerceIn(0f, 1f) else 0f },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                }
            }
        },
        leadingContent = {
            when (job.status) {
                JobStatus.RUNNING -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                JobStatus.SAVED, JobStatus.SKIPPED -> Icon(Icons.Filled.CheckCircle, null, tint = StatusColors.good)
                JobStatus.FAILED -> Icon(Icons.Outlined.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                JobStatus.CANCELLED -> Icon(Icons.Outlined.Remove, null)
                JobStatus.QUEUED -> Icon(Icons.Outlined.Schedule, null)
            }
        },
        trailingContent = {
            when (job.status) {
                JobStatus.QUEUED -> IconButton(onClick = { queue.cancel(job.id) }) { Icon(Icons.Filled.Close, stringResource(R.string.cancel)) }
                JobStatus.FAILED, JobStatus.CANCELLED -> IconButton(onClick = { queue.retry(job.id) }) { Icon(Icons.Filled.Refresh, stringResource(R.string.uo_try_again)) }
                else -> {}
            }
        },
    )
}

@Composable
private fun statusText(job: DownloadJob): String = when (job.status) {
    JobStatus.QUEUED -> stringResource(R.string.uo_job_queued)
    JobStatus.RUNNING -> "${fmtBytes(job.bytesDone)} / ${fmtBytes(job.bytesTotal)}"
    JobStatus.SAVED -> stringResource(R.string.uo_job_saved)
    JobStatus.SKIPPED -> stringResource(R.string.uo_job_skipped)
    JobStatus.FAILED -> stringResource(R.string.uo_job_failed)
    JobStatus.CANCELLED -> stringResource(R.string.uo_job_cancelled)
} + if (job.trim != null) " · ✂" else ""

fun fmtBytes(b: Long): String = when {
    b >= 1_000_000_000 -> "%.2f GB".format(b / 1e9)
    b >= 1_000_000 -> "%.1f MB".format(b / 1e6)
    b >= 1_000 -> "%.0f KB".format(b / 1e3)
    else -> "$b B"
}

