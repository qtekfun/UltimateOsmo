package dev.konraditurbe.osmosis.compose

import dev.konraditurbe.osmosis.state.fmtBytes
import androidx.compose.material3.rememberSliderState
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Forward5
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay5
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.konraditurbe.osmosis.R
import dev.konraditurbe.osmosis.compose.theme.StatusColors
import dev.konraditurbe.osmosis.core.CameraFile
import dev.konraditurbe.osmosis.core.TrimRange
import dev.konraditurbe.osmosis.state.GalleryViewModel
import dev.konraditurbe.osmosis.state.Logs
import dev.konraditurbe.osmosis.ui.ScrubFrames
import dev.konraditurbe.osmosis.state.ViewerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(gallery: GalleryViewModel, startPath: String, onBack: () -> Unit, vm: ViewerViewModel = viewModel()) {
    val galleryState by gallery.state.collectAsStateWithLifecycle()
    // The list the viewer swipes through is the filtered gallery at the moment it opened.
    val items = remember { galleryState.visible }
    if (items.isEmpty()) { LaunchedEffect(Unit) { onBack() }; return }
    val start = remember { items.indexOfFirst { it.path == startPath }.coerceAtLeast(0) }
    val pager = rememberPagerState(initialPage = start) { items.size }
    var controls by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    BackHandler(onBack = onBack)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(state = pager, userScrollEnabled = !zoomed, beyondViewportPageCount = 0, key = { items[it].path }) { page ->
            MediaPage(
                lead = items[page],
                current = pager.currentPage == page,
                controls = controls,
                onToggleControls = { controls = !controls },
                onZoomChanged = { zoomed = it },
                gallery = gallery,
                vm = vm,
                snackbar = snackbar,
                onBack = onBack,
                position = "${page + 1}/${items.size}",
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 180.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaPage(
    lead: CameraFile,
    current: Boolean,
    controls: Boolean,
    onToggleControls: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
    gallery: GalleryViewModel,
    vm: ViewerViewModel,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    position: String,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    // Burst, interval and looping-recording groups: the frames, expanded once the page is shown.
    val group by produceState(emptyList<CameraFile>(), lead, current) {
        if (current && lead.isBurst) {
            value = withContext(Dispatchers.IO) { gallery.expandGroup(lead) }.mapIndexed { i, m -> vm.member(lead, m, i) }
        }
    }
    var selected by remember(lead) { mutableIntStateOf(0) }
    val shown = group.getOrNull(selected) ?: lead
    val isMember = group.size > 1

    var trimStart by remember(shown.path) { mutableLongStateOf(-1L) }
    var trimEnd by remember(shown.path) { mutableLongStateOf(-1L) }
    val trim = if (trimStart >= 0 && trimEnd > trimStart) TrimRange(trimStart, trimEnd) else null
    var player by remember(shown.path) { mutableStateOf(PlayerState()) }
    var videoView by remember(shown.path) { mutableStateOf<VideoView?>(null) }
    var savedUri by remember(shown.path) { mutableStateOf<Uri?>(null) }
    var details by remember { mutableStateOf(false) }
    var sidecarOffer by remember { mutableStateOf<CameraFile?>(null) }
    var capturing by remember { mutableStateOf(false) }
    val galleryState by gallery.state.collectAsStateWithLifecycle()
    val downloaded = shown.path in galleryState.downloaded || savedUri != null

    LaunchedEffect(shown.path, current, galleryState.downloaded) { if (current) savedUri = vm.savedUri(shown) }

    Box(Modifier.fillMaxSize()) {
        if (!shown.isVideo && !shown.isImage) {
            Thumb(vm, vm.thumbPath(shown))
            Text(
                stringResource(R.string.no_preview, shown.ext), color = Color.White,
                modifier = Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.6f), MaterialTheme.shapes.small).padding(12.dp),
            )
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { onToggleControls() }) })
        } else if (shown.isVideo) {
            if (current) {
                VideoSurface(vm.streamUrls(shown), onReady = { videoView = it }, onState = { player = it })
            } else {
                Thumb(vm, vm.thumbPath(shown))
            }
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures(onTap = { onToggleControls() }) })
        } else {
            Photo(shown, isMember, current, vm, onToggleControls, onZoomChanged)
        }

        AnimatedVisibility(controls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            Row(
                Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.45f)).statusBarsPadding().padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.uo_back), tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(
                        "%04d".format(shown.seq) + (if (isMember) "  (${selected + 1}/${group.size})" else "") + "  ·  " + position,
                        color = Color.White, style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        listOfNotNull(shown.dateTaken.ifEmpty { null }, vm.resolutionLabel(shown), shown.resLabel).joinToString(" · "),
                        color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { details = true }) { Icon(Icons.Outlined.Info, stringResource(R.string.uo_details), tint = Color.White) }
            }
        }

        AnimatedVisibility(controls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            Column(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).navigationBarsPadding().padding(12.dp)) {
                if (isMember) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                        itemsIndexed(group, key = { _, m -> m.path }) { i, m ->
                            val bmp by produceState<Bitmap?>(null, m.path) { value = vm.thumbnails.load(vm.groupThumbPath(lead, m)) }
                            Box(
                                Modifier.size(54.dp).border(
                                    2.dp, if (i == selected) MaterialTheme.colorScheme.primary else Color.Transparent, MaterialTheme.shapes.extraSmall,
                                ).clickable { selected = i },
                            ) { bmp?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) } }
                        }
                    }
                }
                if (shown.isVideo) {
                    val marks by produceState(emptyList<Int>(), shown.path, current) {
                        if (current) { delay(400); value = vm.highlights(shown) }
                    }
                    // Preview frames while dragging the bar. upstream: MediaPreviewActivity.startScrubFrames
                    val scrub = remember(shown.path) { ScrubFrames(Logs::line) }
                    var scrubAt by remember(shown.path) { mutableStateOf<Long?>(null) }
                    var scrubBmp by remember(shown.path) { mutableStateOf<Bitmap?>(null) }
                    val cellPx = with(LocalDensity.current) { SCRUB_W.roundToPx() to SCRUB_H.roundToPx() }
                    DisposableEffect(scrub) { onDispose { scrub.close() } }
                    LaunchedEffect(scrub, player.ready, player.url) {
                        val url = player.url
                        if (!player.ready || url == null || player.durationMs < MIN_SCRUB_MS) return@LaunchedEffect
                        delay(600)
                        scrub.open(url, cellPx.first, cellPx.second) { ms, bmp -> if (ms == scrubAt) scrubBmp = bmp }
                        scrub.prefetch(player.durationMs, SCRUB_GRID_CELLS)
                    }
                    LaunchedEffect(scrubAt) {
                        val at = scrubAt ?: return@LaunchedEffect
                        scrubBmp = scrub.nearest(at)
                        delay(140)
                        scrub.request(at)
                    }
                    VideoControls(
                        player = player, marks = marks, trimStart = trimStart, trimEnd = trimEnd,
                        scrubFrame = scrubBmp.takeIf { scrubAt != null },
                        onScrub = { scrubAt = it },
                        onPlayPause = { videoView?.let { v -> if (v.isPlaying) v.pause() else v.start() } },
                        onSeek = { ms -> videoView?.seekTo(ms.toInt()) },
                        onSeekBy = { d -> videoView?.let { v -> v.seekTo((v.currentPosition + d).coerceIn(0, v.duration.coerceAtLeast(0))) } },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        AssistChip(
                            onClick = {
                                trimStart = player.positionMs
                                if (trimEnd in 0..trimStart) trimEnd = -1L
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            },
                            label = { Text(stringResource(R.string.uo_trim_start) + if (trimStart >= 0) " " + mmss(trimStart) else "", color = Color.White) },
                            leadingIcon = { Icon(Icons.Outlined.ContentCut, null, tint = Color.White) },
                        )
                        AssistChip(
                            onClick = {
                                val pos = player.positionMs
                                when {
                                    trimStart < 0 -> scope.launch { snackbar.showSnackbar(resources.getString(R.string.set_start_first)) }
                                    pos <= trimStart -> scope.launch { snackbar.showSnackbar(resources.getString(R.string.end_after_start)) }
                                    else -> { trimEnd = pos; haptics.performHapticFeedback(HapticFeedbackType.SegmentTick) }
                                }
                            },
                            label = { Text(stringResource(R.string.uo_trim_end) + if (trimEnd >= 0) " " + mmss(trimEnd) else "", color = Color.White) },
                        )
                        if (trimStart >= 0 || trimEnd >= 0) {
                            TextButton(onClick = { trimStart = -1L; trimEnd = -1L }) { Text(stringResource(R.string.uo_clear), color = Color.White) }
                        }
                        Spacer(Modifier.weight(1f))
                        if (capturing) CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp)
                        else IconButton(onClick = {
                            val v = videoView ?: return@IconButton
                            v.pause()
                            capturing = true
                            scope.launch {
                                val r = vm.capture(shown, v.currentPosition.toLong())
                                capturing = false
                                snackbar.showSnackbar(
                                    if (r != null) resources.getString(R.string.capture_saved, r.second) else resources.getString(R.string.capture_failed)
                                )
                                if (r != null) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            }
                        }) { Icon(Icons.Outlined.CameraAlt, stringResource(R.string.uo_capture_frame), tint = Color.White) }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val alreadySaved = downloaded && trim == null
                    val queued = lead.path in galleryState.queued
                    val askNotifications = rememberAskNotifications()
                    Button(
                        onClick = {
                            askNotifications()
                            gallery.download(lead, trim, if (isMember) shown else null)
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            scope.launch {
                                snackbar.showSnackbar(resources.getString(R.string.uo_added_to_queue))
                            }
                            scope.launch { vm.sidecar(shown)?.let { sidecarOffer = it } }
                        },
                        enabled = !alreadySaved && !queued,
                    ) {
                        Icon(if (alreadySaved) Icons.Outlined.DownloadDone else Icons.Outlined.Download, null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                alreadySaved -> stringResource(R.string.already_downloaded)
                                queued -> stringResource(R.string.uo_queued)
                                trim != null -> stringResource(R.string.uo_download_trimmed)
                                else -> stringResource(R.string.download)
                            }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    savedUri?.let { uri ->
                        FilledIconButton(
                            onClick = { send(context, Intent.ACTION_SEND, uri, vm.mimeOf(shown), resources.getString(R.string.share), resources.getString(R.string.no_app_available_share)) },
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White.copy(alpha = 0.2f)),
                        ) { Icon(Icons.Outlined.Share, stringResource(R.string.share), tint = Color.White) }
                        FilledIconButton(
                            onClick = { send(context, Intent.ACTION_EDIT, uri, vm.mimeOf(shown), resources.getString(R.string.edit_with), resources.getString(R.string.no_app_available_edit)) },
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color.White.copy(alpha = 0.2f)),
                        ) { Icon(Icons.Outlined.Edit, stringResource(R.string.edit_with), tint = Color.White) }
                    }
                }
            }
        }
    }

    sidecarOffer?.let { sc ->
        AlertDialog(
            onDismissRequest = { sidecarOffer = null },
            title = { Text(stringResource(R.string.sidecar_title)) },
            text = { Text(stringResource(R.string.sidecar_msg, sc.ext, fmtBytes(sc.sizeBytes))) },
            confirmButton = {
                TextButton(onClick = {
                    gallery.downloads.enqueue(listOf(Triple(sc.path, sc, null)))
                    sidecarOffer = null
                    scope.launch { snackbar.showSnackbar(resources.getString(R.string.sidecar_added, sc.ext)) }
                }) { Text(stringResource(R.string.uo_yes)) }
            },
            dismissButton = { TextButton(onClick = { sidecarOffer = null }) { Text(stringResource(R.string.uo_no)) } },
        )
    }
    if (details) {
        ModalBottomSheet(onDismissRequest = { details = false }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Detail(stringResource(R.string.uo_detail_name), shown.name)
                if (shown.dateTaken.isNotEmpty()) Detail(stringResource(R.string.uo_detail_date), shown.dateTaken)
                vm.resolutionLabel(shown)?.let { Detail(stringResource(R.string.uo_detail_resolution), it + (shown.resolution?.let { r -> " ($r)" } ?: "")) }
                shown.resLabel?.let { Detail(stringResource(R.string.uo_detail_fps), it) }
                if (shown.isVideo && shown.durationSec > 0) Detail(stringResource(R.string.uo_detail_duration), mmss(shown.durationSec * 1000L))
                if (shown.sizeBytes > 0) Detail(stringResource(R.string.uo_detail_size), fmtBytes(shown.sizeBytes))
                Detail(stringResource(R.string.uo_detail_path), shown.path)
                if (shown.starred) Detail(stringResource(R.string.favorite), "♥")
                Detail(stringResource(R.string.uo_downloaded), stringResource(if (downloaded) R.string.uo_yes else R.string.uo_no))
            }
        }
    }
}

@Composable
private fun Detail(label: String, value: String) {
    ListItem(content = { Text(value) }, overlineContent = { Text(label) })
}

private fun send(context: android.content.Context, action: String, uri: Uri, mime: String, title: String, noApp: String) {
    val intent = Intent(action).apply {
        if (action == Intent.ACTION_SEND) {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
    }
    runCatching { context.startActivity(Intent.createChooser(intent, title)) }
        .onFailure { android.widget.Toast.makeText(context, noApp, android.widget.Toast.LENGTH_SHORT).show() }
}

@Composable
private fun Thumb(vm: ViewerViewModel, path: String) {
    val bmp by produceState(vm.thumbnails.cached(path), path) { value = vm.thumbnails.load(path) }
    bmp?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
}

@Composable
private fun Photo(
    f: CameraFile,
    isMember: Boolean,
    current: Boolean,
    vm: ViewerViewModel,
    onTap: () -> Unit,
    onZoomChanged: (Boolean) -> Unit,
) {
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val maxW = with(density) { config.screenWidthDp.dp.roundToPx() }
    val maxH = with(density) { config.screenHeightDp.dp.roundToPx() }
    // null = loading; Result failure = no preview (upstream: preview_unavailable).
    val full by produceState<Result<Bitmap>?>(null, f.path, current) {
        if (current) value = vm.loadPhoto(f, isMember, maxW, maxH)?.let { Result.success(it) } ?: Result.failure(IllegalStateException())
    }
    var scale by remember(f.path) { mutableFloatStateOf(1f) }
    var offset by remember(f.path) { mutableStateOf(Offset.Zero) }
    LaunchedEffect(scale > 1f) { onZoomChanged(scale > 1f) }
    Box(
        Modifier.fillMaxSize()
            .pointerInput(f.path) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { p ->
                        if (scale > 1f) { scale = 1f; offset = Offset.Zero }
                        else { scale = 2.5f; offset = (Offset(size.width / 2f, size.height / 2f) - p) * 1.5f }
                    },
                )
            }
            .pointerInput(f.path) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 6f)
                    val maxX = size.width * (scale - 1) / 2
                    val maxY = size.height * (scale - 1) / 2
                    offset = if (scale == 1f) Offset.Zero else Offset(
                        (offset.x + pan.x).coerceIn(-maxX, maxX), (offset.y + pan.y).coerceIn(-maxY, maxY),
                    )
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val bmp = full?.getOrNull()
        if (bmp != null) {
            Image(
                bmp.asImageBitmap(), f.name, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
                },
            )
        } else {
            Thumb(vm, vm.thumbPath(f))
            if (full?.isFailure == true) {
                Text(
                    stringResource(R.string.preview_unavailable), color = Color.White,
                    modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), MaterialTheme.shapes.small).padding(12.dp),
                )
            } else if (current) UoLoading(color = Color.White)
        }
    }
}

data class PlayerState(val positionMs: Long = 0, val durationMs: Long = 0, val playing: Boolean = false, val error: String? = null, val ready: Boolean = false, val url: String? = null)

/** The camera streams the proxy over HTTP; VideoView (MediaPlayer) as upstream, falling back through candidates. */
@Composable
private fun VideoSurface(urls: List<String>, onReady: (VideoView) -> Unit, onState: (PlayerState) -> Unit) {
    var index by remember(urls) { mutableIntStateOf(0) }
    var view by remember { mutableStateOf<VideoView?>(null) }
    var error by remember(urls) { mutableStateOf<String?>(null) }
    var ready by remember(urls) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { ctx -> VideoView(ctx).also { view = it; onReady(it) } },
            update = { v ->
                if (v.tag != urls.getOrNull(index)) {
                    val url = urls.getOrNull(index) ?: return@AndroidView
                    v.tag = url
                    ready = false
                    v.setOnPreparedListener { mp -> mp.isLooping = true; ready = true; v.start() }
                    v.setOnErrorListener { _, what, extra ->
                        if (index < urls.size - 1) index++ else error = "$what/$extra"
                        true
                    }
                    v.setVideoURI(Uri.parse(url))
                }
            },
            onRelease = { it.stopPlayback() },
            modifier = Modifier.fillMaxWidth(),
        )
        if (!ready && error == null) UoLoading(color = Color.White)
        error?.let { Text(stringResource(R.string.uo_cant_play), color = Color.White) }
    }
    LaunchedEffect(view, ready, error) {
        val v = view ?: return@LaunchedEffect
        while (true) {
            onState(PlayerState(v.currentPosition.toLong(), v.duration.toLong().coerceAtLeast(0), v.isPlaying, error, ready, urls.getOrNull(index)))
            delay(200)
        }
    }
}

@Composable
private fun VideoControls(
    player: PlayerState,
    marks: List<Int>,
    trimStart: Long,
    trimEnd: Long,
    scrubFrame: Bitmap?,
    onScrub: (Long?) -> Unit,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onSeekBy: (Int) -> Unit,
) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val dur = player.durationMs.coerceAtLeast(1)
    val trackColor = MaterialTheme.colorScheme.primary
    Column {
        val dragAt = dragging
        if (dragAt != null && scrubFrame != null) {
            Box(Modifier.fillMaxWidth()) {
                Image(
                    scrubFrame.asImageBitmap(), null, contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .align(BiasAlignment(dragAt * 2 - 1, 0f))
                        .size(SCRUB_W, SCRUB_H)
                        .border(2.dp, Color.White, MaterialTheme.shapes.small),
                )
            }
        }
        Box {
            // Highlights and the trim range, drawn under the slider track.
            Canvas(Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 10.dp)) {
                val y = size.height / 2
                if (trimStart >= 0) {
                    val x0 = size.width * trimStart / dur
                    val x1 = if (trimEnd > trimStart) size.width * trimEnd / dur else x0 + 4f
                    drawRect(trackColor.copy(alpha = 0.35f), topLeft = Offset(x0, y - 10f), size = androidx.compose.ui.geometry.Size(x1 - x0, 20f))
                }
                marks.forEach { m ->
                    val x = size.width * m / dur
                    drawCircle(StatusColors.warn, radius = 7f, center = Offset(x, y - 16f))
                }
            }
            val bar = rememberSliderState()
            bar.value = (dragging ?: (player.positionMs.toFloat() / dur)).coerceIn(0f, 1f)
            Slider(
                state = bar,
                onValueChange = { dragging = it; onScrub((it * dur).toLong()) },
                onValueChangeFinished = { dragging?.let { onSeek((it * dur).toLong()) }; dragging = null; onScrub(null) },
                colors = SliderDefaults.colors(inactiveTrackColor = Color.White.copy(alpha = 0.3f)),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(mmss(((dragging ?: (player.positionMs.toFloat() / dur)) * dur).toLong()), color = Color.White, style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { onSeekBy(-5000) }) { Icon(Icons.Filled.Replay5, null, tint = Color.White) }
            FilledIconButton(onClick = onPlayPause, modifier = Modifier.size(52.dp)) {
                Icon(if (player.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, stringResource(R.string.uo_play_pause))
            }
            IconButton(onClick = { onSeekBy(5000) }) { Icon(Icons.Filled.Forward5, null, tint = Color.White) }
            Spacer(Modifier.weight(1f))
            Text(mmss(player.durationMs), color = Color.White, style = MaterialTheme.typography.labelMedium)
        }
    }
}

private val SCRUB_W = 128.dp
private val SCRUB_H = 72.dp
private const val MIN_SCRUB_MS = 6_000L
private const val SCRUB_GRID_CELLS = 12

private fun mmss(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }
