package dev.konraditurbe.osmosis.state

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import dev.konraditurbe.osmosis.camera.PathAddressing
import dev.konraditurbe.osmosis.core.CameraFile
import dev.konraditurbe.osmosis.core.VideoFormats
import dev.konraditurbe.osmosis.core.previewCandidates
import dev.konraditurbe.osmosis.core.thumbUrlPath
import dev.konraditurbe.osmosis.core.urlPath
import dev.konraditurbe.osmosis.net.FrameCapture
import dev.konraditurbe.osmosis.net.MediaDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the full-screen viewer needs from the engine. upstream: ui.MediaPreviewActivity (loadPhoto,
 * startStream, loadHighlights, captureFrame, refreshQueueButton, offerSidecar, groupMember).
 */
class ViewerViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = AppGraph.get(app)
    private val http = graph.http
    val thumbnails = graph.thumbnails
    private val frameCapture by lazy { FrameCapture(app, http, Logs::line) }

    /** Low-res proxy first, then the full file. upstream: CameraFile.previewCandidates */
    fun streamUrls(f: CameraFile): List<String> = f.previewCandidates().map { "http://${ConnectionController.CAMERA_IP}$it" }

    fun thumbPath(f: CameraFile): String = f.thumbUrlPath()

    fun groupThumbPath(lead: CameraFile, member: CameraFile): String = PathAddressing.byPath(lead.storage, member.thumbPath)

    fun resolutionLabel(f: CameraFile): String? = f.resolution?.let { VideoFormats.label(it) }

    /** A photo scaled to fit [maxW]×[maxH]. upstream: MediaPreviewActivity.loadPhoto */
    suspend fun loadPhoto(f: CameraFile, isGroupMember: Boolean, maxW: Int, maxH: Int): Bitmap? = withContext(Dispatchers.IO) {
        val urls = if (!isGroupMember && f.isIndexed) f.previewCandidates() else listOf(f.urlPath())
        val bytes = urls.firstNotNullOfOrNull { runCatching { http.getBytes(it) }.getOrNull() } ?: return@withContext null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > maxW || bounds.outHeight / sample > maxH) sample *= 2
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) }.getOrNull()
    }

    /** Highlight marks in ms. upstream: Highlights.provider → MediaSession.getHighlights */
    suspend fun highlights(f: CameraFile): List<Int> = withContext(Dispatchers.IO) {
        val dl = graph.connection.session.value?.datalink ?: return@withContext emptyList()
        if (!f.isVideo || f.handle == 0L) return@withContext emptyList()
        runCatching { dl.getHighlights(f.handle) }.getOrDefault(emptyList())
    }

    /** Saves the frame at [ms] of the full-res clip to Pictures/Osmosis. Null on failure. */
    suspend fun capture(f: CameraFile, ms: Long): Pair<Uri, String>? = withContext(Dispatchers.IO) {
        frameCapture.capture(f, ms)?.let { it to FrameCapture.captureName(f, ms) }
    }

    /** The saved copy in the gallery, for share and edit. */
    suspend fun savedUri(f: CameraFile): Uri? = withContext(Dispatchers.IO) { MediaDownloader.downloadedUri(getApplication(), f) }

    fun mimeOf(f: CameraFile): String = MediaDownloader.mimeOf(f)

    /** A RAW (.DNG) beside a photo or a .WAV beside a clip, if the camera has one, with its size. */
    suspend fun sidecar(f: CameraFile): CameraFile? = withContext(Dispatchers.IO) {
        val sc = f.sidecarCandidate() ?: return@withContext null
        val len = http.head(PathAddressing.byPath(f.storage, sc.path))
        if (len < 0) null else sc.copy(sizeBytes = len)
    }

    /**
     * Group member as a file of its own. upstream: MediaPreviewActivity.groupMember — the lead's record
     * with the member's path, thumb, size and duration; a member other than the lead drops the proxy.
     */
    fun member(lead: CameraFile, m: CameraFile, index: Int): CameraFile = lead.copy(
        path = m.path,
        thumbPath = m.thumbPath.ifEmpty { lead.thumbPath },
        sizeBytes = m.sizeBytes.takeIf { it > 0 } ?: if (index == 0) lead.sizeBytes else 0L,
        durationSec = m.durationSec.takeIf { it > 0 } ?: lead.durationSec,
        proxyPath = if (m.path == lead.path) lead.proxyPath else null,
    )
}
