package dev.konraditurbe.osmosis.compose

import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.BurstMode
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Panorama
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.konraditurbe.osmosis.R
import dev.konraditurbe.osmosis.core.CameraFile
import dev.konraditurbe.osmosis.core.VideoFormats
import dev.konraditurbe.osmosis.core.thumbUrlPath
import dev.konraditurbe.osmosis.state.DaySection
import dev.konraditurbe.osmosis.state.GalleryEffect
import dev.konraditurbe.osmosis.state.GalleryUiState
import dev.konraditurbe.osmosis.state.GalleryViewModel
import dev.konraditurbe.osmosis.state.MediaFilter
import dev.konraditurbe.osmosis.state.ThumbnailLoader

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    onDisconnect: () -> Unit,
    onOpen: (CameraFile) -> Unit,
    vm: GalleryViewModel = viewModel(),
) {
    val askNotifications = rememberAskNotifications()
    val state by vm.state.collectAsStateWithLifecycle()
    val downloads by vm.downloads.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    val haptics = LocalHapticFeedback.current
    var showDownloads by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    BackHandler(enabled = state.selecting) { vm.clearSelection() }
    BackHandler(enabled = !state.selecting, onBack = onDisconnect)

    LaunchedEffect(Unit) {
        vm.effects.collect { e ->
            when (e) {
                is GalleryEffect.Message -> snackbar.showSnackbar(
                    if (e.arg != null) resources.getString(e.text, e.arg) else resources.getString(e.text)
                )
                GalleryEffect.Haptic -> haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
        }
    }
    // Haptic when a download run finishes.
    LaunchedEffect(downloads.summary) {
        if (downloads.summary != null) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
    }

    Scaffold(
        topBar = {
            if (state.selecting) {
                TopAppBar(
                    title = { Text(pluralStringResource(R.plurals.uo_selected, state.selection.size, state.selection.size)) },
                    navigationIcon = { IconButton(onClick = vm::clearSelection) { Icon(Icons.Filled.Close, stringResource(R.string.cancel)) } },
                    actions = { IconButton(onClick = vm::selectAllVisible) { Icon(Icons.Outlined.SelectAll, stringResource(R.string.uo_select_all)) } },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                )
            } else {
                TopAppBar(
                    title = {
                        Column {
                            Text(state.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            StatusChips(state.status, showPower = state.showPower)
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onDisconnect) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.uo_disconnect)) }
                    },
                    actions = {
                        IconButton(onClick = { showDownloads = true }) {
                            BadgedBox(badge = { if (downloads.active > 0) Badge { Text("${downloads.active}") } }) {
                                if (downloads.running) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                                else Icon(Icons.Outlined.Download, stringResource(R.string.uo_downloads))
                            }
                        }
                    },
                )
            }
        },
        bottomBar = {
            AnimatedVisibility(state.selecting, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it }) {
                // Expressive floating toolbar: the secondary actions, and downloading as its FAB.
                Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp), contentAlignment = Alignment.Center) {
                    HorizontalFloatingToolbar(
                        expanded = true,
                        floatingActionButton = {
                            FloatingToolbarDefaults.VibrantFloatingActionButton(onClick = { askNotifications(); vm.downloadSelected(); showDownloads = true }) {
                                Icon(Icons.Outlined.Download, stringResource(R.string.uo_download_n, state.selection.size))
                            }
                        },
                        colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
                    ) {
                        IconButton(onClick = vm::favoriteSelected) { Icon(Icons.Outlined.FavoriteBorder, stringResource(R.string.favorite)) }
                        IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, stringResource(R.string.delete)) }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            FilterRow(state.filter, vm::setFilter)
            if (state.totalFiles == 0) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.uo_gallery_empty), style = MaterialTheme.typography.bodyLarge)
                }
            } else {
                MediaGrid(state, vm, onOpen)
            }
        }
    }

    if (showDownloads) DownloadsSheet(vm.downloads, onDismiss = { showDownloads = false })

    if (confirmDelete) {
        val (targets, skipped) = remember(state.selection) { vm.deletePlan() }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { Icon(Icons.Outlined.Delete, null) },
            title = { Text(stringResource(R.string.bulk_delete_title, targets.size)) },
            text = {
                val names = targets.take(6).joinToString("\n") { it.name }
                val more = targets.size - 6
                Text(buildString {
                    append(names)
                    if (more > 0) append("\n").append(stringResource(R.string.bulk_delete_and_more, more))
                    if (skipped > 0) append("\n\n").append(stringResource(R.string.bulk_delete_skipping, skipped))
                })
            },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; vm.delete(targets) }, enabled = targets.isNotEmpty()) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun FilterRow(current: MediaFilter, onSelect: (MediaFilter) -> Unit) {
    val items = listOf(
        MediaFilter.ALL to R.string.uo_filter_all,
        MediaFilter.PHOTOS to R.string.uo_filter_photos,
        MediaFilter.VIDEOS to R.string.uo_filter_videos,
        MediaFilter.FAVORITES to R.string.uo_filter_favorites,
    )
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items.forEach { (f, label) ->
            FilterChip(selected = current == f, onClick = { onSelect(f) }, label = { Text(stringResource(label)) })
        }
    }
}

@Composable
private fun MediaGrid(state: GalleryUiState, vm: GalleryViewModel, onOpen: (CameraFile) -> Unit) {
    val grid = rememberLazyGridState()
    // Load the next page when the end comes into view. upstream: pull-up-to-load-more.
    val nearEnd by remember {
        derivedStateOf {
            val info = grid.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 6
        }
    }
    LaunchedEffect(nearEnd, state.moreAvailable) { if (nearEnd && state.moreAvailable) vm.loadMore() }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 112.dp),
        state = grid,
        contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxSize().dragToSelect(grid, state, vm),
    ) {
        state.sections.forEach { section ->
            stickyHeader(key = "h_${section.ymd}", contentType = "header") {
                DayHeader(section, state.selection, onToggle = { vm.toggleDay(section) })
            }
            items(section.files, key = { it.path }, contentType = { "media" }) { f ->
                MediaCell(
                    file = f,
                    thumbnails = vm.thumbnails,
                    selected = f.path in state.selection,
                    selecting = state.selecting,
                    downloaded = f.path in state.downloaded,
                    queued = f.path in state.queued,
                    onClick = { if (state.selecting) vm.toggle(f.path) else onOpen(f) },
                    onLongClick = { vm.toggle(f.path) },
                )
            }
        }
        if (state.loadingMore) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "more") {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { UoLoading() }
            }
        }
    }
}

/** Long-press then drag across cells to select a range. Keys of grid items are file paths. */
private fun Modifier.dragToSelect(grid: LazyGridState, state: GalleryUiState, vm: GalleryViewModel): Modifier =
    pointerInput(state.sections) {
        var anchor: Int? = null
        var lastIndex: Int? = null
        var adding = true
        val paths = state.visible.map { it.path }
        fun indexAt(p: Offset): Int? {
            val hit = grid.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                p.x >= info.offset.x && p.x < info.offset.x + info.size.width &&
                    p.y >= info.offset.y && p.y < info.offset.y + info.size.height
            } ?: return null
            return (hit.key as? String)?.let { k -> paths.indexOf(k).takeIf { it >= 0 } }
        }
        detectDragGesturesAfterLongPress(
            onDragStart = { p ->
                indexAt(p)?.let { i ->
                    anchor = i; lastIndex = i
                    adding = paths[i] !in vm.state.value.selection
                    vm.select(listOf(paths[i]), adding)
                }
            },
            onDrag = { change, _ ->
                val a = anchor ?: return@detectDragGesturesAfterLongPress
                val i = indexAt(change.position) ?: return@detectDragGesturesAfterLongPress
                if (i != lastIndex) {
                    val range = if (a <= i) a..i else i..a
                    vm.select(range.map { paths[it] }, adding)
                    lastIndex = i
                }
            },
            onDragEnd = { anchor = null },
            onDragCancel = { anchor = null },
        )
    }

@Composable
private fun DayHeader(section: DaySection, selection: Set<String>, onToggle: () -> Unit) {
    val all = section.files.all { it.path in selection }
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(dayLabel(section.ymd), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            IconButton(onClick = onToggle) {
                Icon(
                    if (all) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                    contentDescription = stringResource(R.string.uo_select_day),
                    tint = if (all) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun dayLabel(ymd: String): String {
    if (ymd.length != 8) return stringResource(R.string.date_unknown)
    val cal = java.util.Calendar.getInstance()
    fun ymdOf(c: java.util.Calendar) = "%04d%02d%02d".format(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
    val today = ymdOf(cal)
    cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
    val yesterday = ymdOf(cal)
    return when (ymd) {
        today -> stringResource(R.string.uo_today)
        yesterday -> stringResource(R.string.uo_yesterday)
        else -> {
            val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
            val date = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).parse(ymd) ?: return ymd
            val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "EEEEdMMMMyyyy")
            java.text.SimpleDateFormat(pattern, locale).format(date).replaceFirstChar { it.titlecase(locale) }
        }
    }
}

@Composable
private fun MediaCell(
    file: CameraFile,
    thumbnails: ThumbnailLoader,
    selected: Boolean,
    selecting: Boolean,
    downloaded: Boolean,
    queued: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val path = file.thumbUrlPath()
    val bitmap by produceState<Bitmap?>(thumbnails.cached(path), path) { value = thumbnails.load(path) }
    Box(
        Modifier.aspectRatio(1f).clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(Modifier.fillMaxSize().padding(if (selected) 6.dp else 0.dp).clip(MaterialTheme.shapes.small)) {
            bitmap?.let {
                Image(it.asImageBitmap(), contentDescription = file.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        // Bottom scrim with duration and format.
        val meta = remember(file) { cellMeta(file) }
        if (meta.isNotEmpty()) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f))))
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            ) {
                Text(meta, color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // Top-left: kind.
        kindIcon(file)?.let { icon ->
            Icon(icon, null, tint = Color.White, modifier = Modifier.align(Alignment.TopStart).padding(6.dp).size(18.dp))
        }
        // Top-right: selection, else favorite.
        Row(Modifier.align(Alignment.TopEnd).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (file.starred) Icon(Icons.Filled.Favorite, stringResource(R.string.favorite), tint = Color(0xFFFF6B81), modifier = Modifier.size(18.dp))
            if (selecting) {
                Icon(
                    if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.primary else Color.White,
                    modifier = Modifier.size(22.dp).background(if (selected) Color.White else Color.Transparent, CircleShape),
                )
            }
        }
        // Bottom-right: downloaded / queued.
        if (downloaded || queued) {
            Icon(
                if (downloaded) Icons.Outlined.DownloadDone else Icons.Outlined.Download,
                contentDescription = stringResource(if (downloaded) R.string.uo_downloaded else R.string.uo_queued),
                tint = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).size(16.dp),
            )
        }
    }
}

private fun kindIcon(f: CameraFile) = when {
    f.isBurst -> Icons.Outlined.BurstMode
    f.isPanorama -> Icons.Outlined.Panorama
    f.isVideo -> Icons.Outlined.Videocam
    else -> null
}

/** "1:23 · 4K · 60fps" — what the manifest says; nothing invented. */
private fun cellMeta(f: CameraFile): String = buildList {
    if (f.isVideo && f.durationSec > 0) add("%d:%02d".format(f.durationSec / 60, f.durationSec % 60))
    if (VideoFormats.isNamed(f.resolution)) add(VideoFormats.label(f.resolution))
    f.resLabel?.takeIf { it.isNotBlank() }?.let { add(it) }
}.joinToString(" · ")
