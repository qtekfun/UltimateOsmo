package dev.konraditurbe.osmosis.compose

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.BluetoothSearching
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FlightTakeoff
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.SatelliteAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.konraditurbe.osmosis.R
import dev.konraditurbe.osmosis.compose.theme.StatusColors
import dev.konraditurbe.osmosis.state.CameraEntry
import dev.konraditurbe.osmosis.state.CamerasEffect
import dev.konraditurbe.osmosis.state.CamerasViewModel
import dev.konraditurbe.osmosis.state.ConnectionIssue
import dev.konraditurbe.osmosis.state.LastStatus
import dev.konraditurbe.osmosis.state.LockState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CamerasScreen(
    shortcutMac: String?,
    onOpenConnection: () -> Unit,
    onOpenSettings: () -> Unit,
    vm: CamerasViewModel = viewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val snackbar = remember { SnackbarHostState() }
    var confirmUnrecognized by remember { mutableStateOf<CameraEntry?>(null) }
    var confirmForget by remember { mutableStateOf<CameraEntry?>(null) }
    var pendingGps by remember { mutableStateOf<CameraEntry?>(null) }
    var askBluetooth by remember { mutableStateOf(false) }
    var confirmStopStream by remember { mutableStateOf<CameraEntry?>(null) }
    var rtmpForm by remember { mutableStateOf<CamerasEffect.ShowRtmpForm?>(null) }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val gps = pendingGps
        pendingGps = null
        if (result.values.all { it }) {
            if (gps != null) vm.startGps(gps) else vm.scan()
        }
    }
    val enableBt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (vm.bluetoothOn()) vm.scan()
    }

    LaunchedEffect(Unit) {
        vm.effects.collect { e ->
            when (e) {
                is CamerasEffect.Message -> snackbar.showSnackbar(
                    if (e.arg != null) resources.getString(e.text, e.arg) else resources.getString(e.text)
                )
                is CamerasEffect.RequestPermissions -> {
                    pendingGps = e.forGps
                    permissions.launch(e.permissions.toTypedArray())
                }
                CamerasEffect.EnableBluetooth -> askBluetooth = true
                is CamerasEffect.ConfirmUnrecognized -> confirmUnrecognized = e.entry
                CamerasEffect.OpenConnection -> onOpenConnection()
                is CamerasEffect.ConfirmStopStreamForGps -> confirmStopStream = e.entry
                is CamerasEffect.ShowRtmpForm -> rtmpForm = e
            }
        }
    }
    // upstream: onCreate scans straight away, and so does every return to the selector.
    LaunchedEffect(state.connection.active) {
        if (!state.connection.active) vm.scan()
    }
    LaunchedEffect(shortcutMac) {
        if (shortcutMac != null) vm.scan(autoPick = shortcutMac)
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.uo_cameras)) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.uo_settings))
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.scanning,
            onRefresh = { vm.scan() },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.lock?.let { lock -> item(key = "lock") { LockBanner(lock, onStop = vm::stopLock) } }
                if (state.connection.issue == ConnectionIssue.LinkLost) {
                    item(key = "lost") {
                        InfoCard(
                            icon = Icons.Outlined.LinkOff,
                            title = stringResource(R.string.uo_err_link_lost_title),
                            body = stringResource(R.string.uo_err_link_lost_body),
                        )
                    }
                }
                if (state.scanning) {
                    item(key = "scanning") {
                        Column {
                            Text(
                                stringResource(R.string.uo_searching),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    }
                }
                if (state.cameras.isEmpty() && !state.scanning) {
                    item(key = "empty") { EmptyCameras(onSearch = { vm.scan() }) }
                }
                items(state.cameras, key = { it.mac }) { entry ->
                    CameraCard(
                        entry = entry,
                        live = when (val l = state.lock) {
                            is LockState.Gps -> l.cameraName != null && l.cameraName == entry.name
                            is LockState.Rtmp -> l.mac == entry.mac
                            null -> false
                        },
                        locked = state.lock != null,
                        onConnect = { vm.connect(entry, confirmed = false) },
                        last = state.lastStatus[entry.mac],
                        onGps = { vm.startGps(entry) },
                        onStream = { vm.openRtmp(entry) },
                        onForget = { confirmForget = entry },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }

    confirmUnrecognized?.let { entry ->
        AlertDialog(
            onDismissRequest = { confirmUnrecognized = null },
            title = { Text(stringResource(R.string.uo_unrecognized_title)) },
            text = { Text(stringResource(R.string.uo_unrecognized_body, entry.name ?: entry.mac)) },
            confirmButton = {
                TextButton(onClick = { confirmUnrecognized = null; vm.connect(entry, confirmed = true) }) {
                    Text(stringResource(R.string.uo_connect_anyway))
                }
            },
            dismissButton = { TextButton(onClick = { confirmUnrecognized = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    confirmStopStream?.let { entry ->
        AlertDialog(
            onDismissRequest = { confirmStopStream = null },
            title = { Text(stringResource(R.string.rtmp_stop_for_gps_title)) },
            text = { Text(stringResource(R.string.rtmp_stop_for_gps_message)) },
            confirmButton = {
                TextButton(onClick = { confirmStopStream = null; vm.startGps(entry, stopStream = true) }) {
                    Text(stringResource(R.string.rtmp_stop_button))
                }
            },
            dismissButton = { TextButton(onClick = { confirmStopStream = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    rtmpForm?.let { f ->
        RtmpDialog(
            cameraName = f.entry.name ?: f.entry.mac,
            initial = f.form,
            eisSupported = f.eisSupported,
            onDismiss = { rtmpForm = null },
            onStart = { form -> if (vm.startRtmp(f.entry, form)) rtmpForm = null },
        )
    }
    confirmForget?.let { entry ->
        AlertDialog(
            onDismissRequest = { confirmForget = null },
            icon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
            title = { Text(stringResource(R.string.delete_camera_title, entry.model.name)) },
            text = { Text(stringResource(R.string.delete_camera_message)) },
            confirmButton = {
                TextButton(onClick = { confirmForget = null; vm.forget(entry) }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmForget = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (askBluetooth) {
        AlertDialog(
            onDismissRequest = { askBluetooth = false },
            title = { Text(stringResource(R.string.uo_bluetooth_off_title)) },
            text = { Text(stringResource(R.string.uo_bluetooth_off_body)) },
            confirmButton = {
                TextButton(onClick = {
                    askBluetooth = false
                    runCatching { enableBt.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
                        .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) } }
                }) { Text(stringResource(R.string.uo_turn_on)) }
            },
            dismissButton = { TextButton(onClick = { askBluetooth = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun LockBanner(lock: LockState, onStop: () -> Unit) {
    val (text, color) = when (lock) {
        is LockState.Gps -> {
            val who = lock.cameraName ?: stringResource(R.string.the_camera)
            if (lock.active) stringResource(R.string.gps_sync_active_banner, who) to StatusColors.live
            else stringResource(R.string.gps_sync_connecting_banner, who) to StatusColors.warn
        }
        is LockState.Rtmp -> {
            if (lock.streaming) {
                stringResource(R.string.uo_rtmp_live, lock.cameraName, lock.host) +
                    (if (lock.battery in 0..100) "\n" + stringResource(R.string.rtmp_battery, lock.battery) else "") to StatusColors.live
            } else stringResource(R.string.uo_rtmp_starting, lock.cameraName, lock.step) to StatusColors.warn
        }
    }
    Card(colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.16f))) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (lock is LockState.Rtmp) Icons.Outlined.LiveTv else Icons.Outlined.SatelliteAlt, contentDescription = null, tint = color)
            Spacer(Modifier.width(12.dp))
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onStop) { Text(stringResource(R.string.uo_stop)) }
        }
    }
}

@Composable
fun InfoCard(icon: ImageVector, title: String, body: String, action: (@Composable () -> Unit)? = null) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Row(Modifier.fillMaxWidth().padding(16.dp)) {
            Icon(icon, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(body, style = MaterialTheme.typography.bodyMedium)
                action?.let { Spacer(Modifier.height(8.dp)); it() }
            }
        }
    }
}

@Composable
private fun EmptyCameras(onSearch: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = 48.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(96.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.AutoMirrored.Filled.BluetoothSearching, contentDescription = null,
                    modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
        Spacer(Modifier.height(24.dp))
        Text(stringResource(R.string.uo_no_cameras_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.uo_no_cameras_body), style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onSearch) { Text(stringResource(R.string.uo_search)) }
    }
}

@Composable
private fun CameraCard(
    entry: CameraEntry,
    live: Boolean,
    locked: Boolean,
    onConnect: () -> Unit,
    last: LastStatus?,
    onGps: () -> Unit,
    onStream: () -> Unit,
    onForget: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    ElevatedCard(modifier.fillMaxWidth().animateContentSize()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = if (entry.inRange) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.size(56.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            if (entry.model.isDrone) Icons.Outlined.FlightTakeoff else Icons.Outlined.PhotoCamera,
                            contentDescription = null, modifier = Modifier.size(28.dp),
                        )
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            entry.name ?: entry.model.name, style = MaterialTheme.typography.titleMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        )
                        if (!entry.saved) { Spacer(Modifier.width(8.dp)); Tag(stringResource(R.string.uo_new), MaterialTheme.colorScheme.tertiary) }
                        if (live) { Spacer(Modifier.width(8.dp)); Tag("LIVE", StatusColors.live) }
                    }
                    Text(entry.model.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(8.dp).background(
                                if (entry.inRange) StatusColors.good else MaterialTheme.colorScheme.outline, CircleShape,
                            )
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(if (entry.inRange) R.string.uo_in_range else R.string.uo_not_in_range),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!entry.model.verified) {
                            Spacer(Modifier.width(12.dp))
                            Icon(Icons.Outlined.Science, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.uo_untested_model), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                val hasMenu = entry.model.gpsSync || entry.model.livestream || entry.saved
                if (hasMenu) Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.uo_more_actions))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (entry.model.gpsSync) DropdownMenuItem(
                            text = { Text(stringResource(R.string.uo_action_gps)) },
                            leadingIcon = { Icon(Icons.Outlined.SatelliteAlt, null) },
                            onClick = { menu = false; onGps() },
                        )
                        if (entry.model.livestream) DropdownMenuItem(
                            text = { Text(stringResource(R.string.uo_action_stream)) },
                            leadingIcon = { Icon(Icons.Outlined.LiveTv, null) },
                            onClick = { menu = false; onStream() },
                        )
                        if (entry.saved) DropdownMenuItem(
                            text = { Text(stringResource(R.string.uo_action_forget)) },
                            leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                            onClick = { menu = false; onForget() },
                        )
                    }
                }
            }
            // What the camera said last time; D23.
            if (last != null) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusChips(last.status, Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        android.text.format.DateUtils.getRelativeTimeSpanString(last.atMillis).toString(),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            FilledTonalButton(
                onClick = onConnect,
                enabled = entry.inRange && !locked,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text(stringResource(R.string.uo_connect)) }
        }
    }
}

@Composable
private fun Tag(text: String, color: androidx.compose.ui.graphics.Color) {
    Surface(shape = MaterialTheme.shapes.small, color = color) {
        Text(
            text.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}
