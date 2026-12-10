package dev.konraditurbe.osmosis.state

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.konraditurbe.osmosis.R
import dev.konraditurbe.osmosis.ble.CameraModel
import dev.konraditurbe.osmosis.core.CameraFile
import dev.konraditurbe.osmosis.core.CameraStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

enum class MediaFilter { ALL, PHOTOS, VIDEOS, FAVORITES }

/** A day of the gallery: `ymd` is `YYYYMMDD`, or "" when unknown. */
data class DaySection(val ymd: String, val files: List<CameraFile>)

data class GalleryUiState(
    val name: String = "",
    val status: CameraStatus = CameraStatus(),
    val filter: MediaFilter = MediaFilter.ALL,
    val sections: List<DaySection> = emptyList(),
    val totalFiles: Int = 0,
    val selection: Set<String> = emptySet(),
    val downloaded: Set<String> = emptySet(),
    val queued: Set<String> = emptySet(),
    val loadingMore: Boolean = false,
    val moreAvailable: Boolean = false,
    val busy: Boolean = false,
    /** Voltage, current and dock line: only the Nano's battery frame layout is known. upstream: isNano() */
    val showPower: Boolean = false,
) {
    val selecting get() = selection.isNotEmpty()
    val visible: List<CameraFile> get() = sections.flatMap { it.files }
}

sealed interface GalleryEffect {
    data class Message(val text: Int, val arg: Any? = null) : GalleryEffect
    data object Haptic : GalleryEffect
}

/**
 * The gallery of the connected camera. upstream: MainActivity.showGrid, wireGalleryChips,
 * loadMorePages, toggleFavorite, confirmDelete, runBulkDelete, removeFromGrid; MediaGridAdapter.
 */
class GalleryViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = AppGraph.get(app)
    private val connection = graph.connection
    val thumbnails = graph.thumbnails
    val downloads = graph.downloads

    private val _effects = Channel<GalleryEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    /** EVERY camera write goes through one worker, as upstream's cmdExec: two at once fight over the socket. */
    private val cmdExec = Executors.newSingleThreadExecutor()

    private val files = MutableStateFlow<List<CameraFile>>(emptyList())
    private val local = MutableStateFlow(GalleryUiState())
    private var sessionGen = -1

    val state: StateFlow<GalleryUiState> = combine(local, files, connection.status, downloads.state) { l, all, status, dls ->
        val filtered = all.filter { f ->
            when (l.filter) {
                MediaFilter.ALL -> true
                MediaFilter.PHOTOS -> !f.isVideo
                MediaFilter.VIDEOS -> f.isVideo
                MediaFilter.FAVORITES -> f.starred
            }
        }
        l.copy(
            status = status,
            totalFiles = all.size,
            sections = filtered.groupBy { it.ymd }.map { (ymd, list) -> DaySection(ymd, list) },
            queued = dls.jobs.filter { !it.finished }.mapTo(HashSet()) { it.key },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), GalleryUiState())

    init {
        viewModelScope.launch {
            connection.session.collect { s ->
                if (s == null) { downloads.onSessionClosed(); return@collect }
                if (s.generation == sessionGen) return@collect
                sessionGen = s.generation
                thumbnails.clear()
                files.value = s.files
                local.value = GalleryUiState(
                    name = s.name, moreAvailable = s.datalink.moreAvailable,
                    showPower = s.modelId == CameraModel.ID_OSMO_NANO,
                )
                refreshDownloaded()
                if (TestHooks.pageAuto) loadMore()
            }
        }
        downloads.onSaved = { job -> local.update { it.copy(downloaded = it.downloaded + job.file.path) } }
    }

    private fun send(e: GalleryEffect) { _effects.trySend(e) }

    private fun refreshDownloaded() {
        viewModelScope.launch(Dispatchers.IO) {
            val index = DownloadedIndex.load(getApplication())
            val done = files.value.filter { DownloadedIndex.isIn(index, it) }.mapTo(HashSet()) { it.path }
            local.update { it.copy(downloaded = done) }
        }
    }

    fun setFilter(f: MediaFilter) = local.update { it.copy(filter = f) }

    // ---- Selection ---------------------------------------------------------------------------

    fun toggle(path: String) {
        local.update { it.copy(selection = if (path in it.selection) it.selection - path else it.selection + path) }
        send(GalleryEffect.Haptic)
    }

    fun select(paths: Collection<String>, on: Boolean) =
        local.update { it.copy(selection = if (on) it.selection + paths else it.selection - paths.toSet()) }

    /** Select a whole day, or clear it if it is already fully selected. */
    fun toggleDay(section: DaySection) {
        val paths = section.files.map { it.path }
        val all = local.value.selection.containsAll(paths)
        select(paths, !all)
        send(GalleryEffect.Haptic)
    }

    fun selectAllVisible() = select(state.value.visible.map { it.path }, true)

    fun clearSelection() = local.update { it.copy(selection = emptySet()) }

    private fun selectedFiles(): List<CameraFile> {
        val sel = local.value.selection
        return files.value.filter { it.path in sel }
    }

    // ---- Actions -----------------------------------------------------------------------------

    fun downloadSelected() {
        val picked = selectedFiles()
        if (picked.isEmpty()) return
        downloads.enqueue(picked.map { Triple(it.path, it, null) })
        clearSelection()
    }

    fun download(file: CameraFile, trim: dev.konraditurbe.osmosis.core.TrimRange? = null, member: CameraFile? = null) {
        downloads.enqueue(listOf(Triple(file.path, member ?: file, trim)))
    }

    /** Favorite on when any selected file is not one yet; otherwise off. upstream: toggleFavorite */
    fun favoriteSelected() {
        val picked = selectedFiles()
        if (picked.isEmpty()) return
        val on = picked.any { !it.starred }
        picked.filter { it.starred != on }.forEach { setFavorite(it, on) }
        clearSelection()
    }

    fun setFavorite(f: CameraFile, on: Boolean) {
        val dl = connection.session.value?.datalink ?: run { send(GalleryEffect.Message(R.string.not_connected)); return }
        val favHandle = if (f.opHandle != 0L) f.opHandle else f.cmdHandle
        if (favHandle == 0L) { send(GalleryEffect.Message(R.string.favorite_no_handle, f.name)); return }
        setStarred(f.path, on)
        cmdExec.execute {
            val ok = runCatching { dl.setFavorite(favHandle, on) }.getOrDefault(false)
            if (!ok) { setStarred(f.path, !on); send(GalleryEffect.Message(R.string.favorite_failed)) }
        }
    }

    private fun setStarred(path: String, on: Boolean) =
        files.update { list -> list.map { if (it.path == path) it.copy(starred = on) else it } }

    /** What a delete of the selection would do: the files with a delete handle, and how many are skipped. */
    fun deletePlan(): Pair<List<CameraFile>, Int> {
        val (deletable, skipped) = selectedFiles().partition { it.deletable }
        return deletable to skipped.size
    }

    /** One 0x00/0x28 with every handle, as upstream (see runBulkDelete). */
    fun delete(targets: List<CameraFile>) {
        if (targets.isEmpty()) { send(GalleryEffect.Message(R.string.bulk_delete_none)); return }
        val dl = connection.session.value?.datalink ?: run { send(GalleryEffect.Message(R.string.not_connected)); return }
        val handles = targets.map { it.opHandle }
        Logs.line("DELETE requested: ${targets.size} files, handles " + handles.joinToString(" ") { "0x%08x".format(it) })
        local.update { it.copy(busy = true) }
        cmdExec.execute {
            val status = runCatching { dl.deleteFiles(handles) }.getOrNull()
            local.update { it.copy(busy = false) }
            when (status) {
                0 -> {
                    Logs.line("DELETE OK (status 0x0000): ${targets.size} files")
                    val paths = targets.mapTo(HashSet()) { it.path }
                    files.update { list -> list.filter { it.path !in paths } }
                    local.update { it.copy(selection = it.selection - paths) }
                    send(GalleryEffect.Message(R.string.bulk_deleted, targets.size))
                }
                null -> { Logs.line("DELETE: no response (timeout / no session)."); send(GalleryEffect.Message(R.string.delete_no_response)) }
                else -> {
                    Logs.line("DELETE failed: status 0x%04x for %d files".format(status, targets.size))
                    send(GalleryEffect.Message(R.string.delete_failed, status))
                }
            }
        }
    }

    /** upstream: MainActivity.loadMorePages */
    fun loadMore() {
        val s = connection.session.value ?: return
        val l = local.value
        if (l.loadingMore || !s.datalink.moreAvailable) return
        local.update { it.copy(loadingMore = true) }
        viewModelScope.launch(Dispatchers.IO) {
            val more = connection.fetchNextPage(s.datalink, s.model)
            if (more.isNotEmpty()) Logs.line("Loaded ${more.size} older (${files.value.size + more.size} total)")
            else Logs.line("No more media to load.")
            files.update { list ->
                (list + more).sortedWith(
                    if (list.any { it.isIndexed }) compareByDescending<CameraFile> { it.mtimeEpoch }.thenByDescending { it.fileIndex }
                    else compareByDescending<CameraFile> { it.timestamp }.thenByDescending { it.seq }
                )
            }
            local.update { it.copy(loadingMore = false, moreAvailable = s.datalink.moreAvailable) }
            refreshDownloaded()
            if (TestHooks.pageAuto && s.datalink.moreAvailable) { kotlinx.coroutines.delay(400); loadMore() }
        }
    }

    /** Frames of a burst, interval or looping-recording group. Blocking: call off the main thread. */
    fun expandGroup(f: CameraFile): List<CameraFile> {
        val dl = connection.session.value?.datalink ?: return listOf(f)
        return runCatching { dl.expandBurstGroup(f) }.getOrElse { listOf(f) }
    }

    override fun onCleared() {
        cmdExec.shutdown()
    }
}
