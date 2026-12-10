package dev.konraditurbe.osmosis.compose

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Handshake
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.konraditurbe.osmosis.R
import dev.konraditurbe.osmosis.state.ConnectionIssue
import dev.konraditurbe.osmosis.state.ConnectionState
import dev.konraditurbe.osmosis.state.ConnectionStep
import dev.konraditurbe.osmosis.state.ConnectionViewModel

private data class StepUi(val step: ConnectionStep, val icon: ImageVector, val title: Int, val desc: Int)

private val Steps = listOf(
    StepUi(ConnectionStep.BLUETOOTH, Icons.Outlined.Bluetooth, R.string.uo_step_bluetooth, R.string.uo_step_bluetooth_desc),
    StepUi(ConnectionStep.PAIRING, Icons.Outlined.Handshake, R.string.uo_step_pairing, R.string.uo_step_pairing_desc),
    StepUi(ConnectionStep.WIFI, Icons.Outlined.Wifi, R.string.uo_step_wifi, R.string.uo_step_wifi_desc),
    StepUi(ConnectionStep.READING, Icons.Outlined.PermMedia, R.string.uo_step_reading, R.string.uo_step_reading_desc),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectionScreen(vm: ConnectionViewModel, onClose: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val haptics = LocalHapticFeedback.current
    BackHandler(onBack = onClose)
    LaunchedEffect(state.awaitingApproval) {
        if (state.awaitingApproval) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }
    LaunchedEffect(state.issue != null) {
        if (state.issue != null) haptics.performHapticFeedback(HapticFeedbackType.Reject)
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.uo_connecting_to, state.name.ifBlank { state.model.name })) },
                navigationIcon = {
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cancel)) }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        ) {
            val progress by animateFloatAsState(state.progress / 100f, label = "progress")
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
            Spacer(Modifier.height(16.dp))
            val current = state.step
            Steps.forEachIndexed { i, s ->
                val status = when {
                    current == ConnectionStep.CONNECTED || current.ordinal > s.step.ordinal -> StepStatus.DONE
                    current == s.step && state.issue != null -> StepStatus.FAILED
                    current == s.step -> StepStatus.ACTIVE
                    else -> StepStatus.PENDING
                }
                StepRow(s, status, last = i == Steps.lastIndex) {
                    if (s.step == ConnectionStep.PAIRING && status == StepStatus.ACTIVE && state.awaitingApproval) {
                        ApprovalCard(drone = state.model.isDrone)
                    }
                    if (status == StepStatus.FAILED) state.issue?.let { IssueCard(it, state, vm, onClose) }
                }
            }
            // Issues raised before any step started (none today) or after the last one.
            if (state.issue != null && Steps.none { it.step == current }) {
                IssueCard(state.issue!!, state, vm, onClose)
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

private enum class StepStatus { PENDING, ACTIVE, DONE, FAILED }

@Composable
private fun StepRow(step: StepUi, status: StepStatus, last: Boolean, extra: @Composable () -> Unit) {
    Row {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val (bg, fg) = when (status) {
                StepStatus.DONE -> MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.onPrimary
                StepStatus.ACTIVE -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                StepStatus.FAILED -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                StepStatus.PENDING -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
            }
            Surface(shape = CircleShape, color = bg, modifier = Modifier.size(44.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    when (status) {
                        StepStatus.DONE -> Icon(Icons.Filled.Check, contentDescription = null, tint = fg)
                        StepStatus.FAILED -> Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = fg)
                        StepStatus.ACTIVE -> {
                            CircularProgressIndicator(Modifier.size(44.dp), strokeWidth = 3.dp)
                            Icon(step.icon, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
                        }
                        StepStatus.PENDING -> Icon(step.icon, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
                    }
                }
            }
            if (!last) {
                Box(
                    Modifier.width(2.dp).height(28.dp).padding(vertical = 4.dp)
                        .then(Modifier),
                ) {
                    Surface(
                        color = if (status == StepStatus.DONE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.fillMaxSize(),
                    ) {}
                }
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f).padding(top = 10.dp, bottom = 12.dp)) {
            Text(
                stringResource(step.title), style = MaterialTheme.typography.titleMedium,
                color = if (status == StepStatus.PENDING) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
            if (status == StepStatus.ACTIVE) {
                Text(stringResource(step.desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AnimatedVisibility(visible = status == StepStatus.ACTIVE || status == StepStatus.FAILED, enter = fadeIn() + expandVertically()) {
                Column { extra() }
            }
        }
    }
}

@Composable
private fun ApprovalCard(drone: Boolean) {
    Card(
        Modifier.fillMaxWidth().padding(top = 12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        if (drone) DronePowerArt()
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.TouchApp, contentDescription = null, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(12.dp))
            Text(
                stringResource(if (drone) R.string.drone_approval_message else R.string.uo_step_approve),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

/**
 * The aircraft has no screen, so the picture says where to press. upstream: dialog_drone_approval and
 * MainActivity.startPowerBlink — the rear view on a white plate (the linework is near-black) with the
 * power button overlay pulsing like the aircraft's LEDs.
 */
@Composable
private fun DronePowerArt() {
    val blink by rememberInfiniteTransition(label = "power").animateFloat(
        initialValue = 1f,
        targetValue = 0.15f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "powerAlpha",
    )
    Box(Modifier.fillMaxWidth().background(Color.White).padding(vertical = 12.dp)) {
        Image(
            painterResource(R.drawable.mavic3_rear), contentDescription = null,
            modifier = Modifier.fillMaxWidth().height(200.dp), contentScale = ContentScale.Fit,
        )
        Image(
            painterResource(R.drawable.mavic3_power_face),
            contentDescription = stringResource(R.string.drone_power_button_desc),
            modifier = Modifier.fillMaxWidth().height(200.dp).alpha(blink), contentScale = ContentScale.Fit,
        )
    }
}

@Composable
private fun IssueCard(issue: ConnectionIssue, state: ConnectionState, vm: ConnectionViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val wifiPanel = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { vm.retryWifi() }
    val appSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}

    val title: String
    val body: String
    var password: String? = null
    when (issue) {
        ConnectionIssue.BleFailed -> { title = stringResource(R.string.uo_err_ble_title); body = stringResource(R.string.uo_err_ble_body) }
        ConnectionIssue.NotActivated -> { title = stringResource(R.string.uo_err_not_activated_title); body = stringResource(R.string.uo_err_not_activated_body) }
        is ConnectionIssue.NeedPassword -> {
            title = stringResource(R.string.uo_err_password_title)
            body = stringResource(R.string.uo_err_password_body, issue.ssid)
            password = ""
        }
        is ConnectionIssue.JoinFailed -> {
            title = stringResource(R.string.uo_err_join_title, issue.ssid)
            body = stringResource(if (issue.bothSecuritiesTried) R.string.uo_err_join_wpa_body else R.string.uo_err_join_body)
            password = issue.savedPassword
        }
        ConnectionIssue.WifiOff -> { title = stringResource(R.string.uo_err_wifi_off_title); body = stringResource(R.string.uo_err_wifi_off_body) }
        is ConnectionIssue.NetworkBlocked -> {
            title = stringResource(R.string.uo_err_blocked_title)
            body = stringResource(R.string.uo_err_blocked_body, issue.ssid) +
                if (issue.vpnActive) "\n\n" + stringResource(R.string.uo_err_blocked_vpn) else ""
        }
        ConnectionIssue.Unreachable -> { title = stringResource(R.string.uo_err_unreachable_title); body = stringResource(R.string.uo_err_unreachable_body) }
        ConnectionIssue.LinkLost -> { title = stringResource(R.string.uo_err_link_lost_title); body = stringResource(R.string.uo_err_link_lost_body) }
    }

    Card(
        Modifier.fillMaxWidth().padding(top = 12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onErrorContainer)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
            if (password != null) {
                PasswordField(initial = password, onSubmit = vm::submitPassword)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                when (issue) {
                    ConnectionIssue.WifiOff -> Button(onClick = {
                        val intent = Intent(Settings.Panel.ACTION_WIFI)
                        runCatching { wifiPanel.launch(intent) }
                            .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) } }
                    }) { Text(stringResource(R.string.uo_turn_on_wifi)) }
                    is ConnectionIssue.NetworkBlocked -> {
                        Button(onClick = {
                            appSettings.launch(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            )
                        }) { Text(stringResource(R.string.uo_open_app_settings)) }
                        OutlinedButton(onClick = vm::retryWifi) { Text(stringResource(R.string.uo_try_again)) }
                    }
                    is ConnectionIssue.JoinFailed, ConnectionIssue.Unreachable -> OutlinedButton(onClick = vm::retryWifi) { Text(stringResource(R.string.uo_try_again)) }
                    else -> {}
                }
                OutlinedButton(onClick = onClose) { Text(stringResource(R.string.uo_back_to_cameras)) }
            }
        }
    }
}

@Composable
private fun PasswordField(initial: String, onSubmit: (String) -> Unit) {
    var value by rememberSaveable { mutableStateOf(initial) }
    var visible by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = { value = it },
        label = { Text(stringResource(R.string.uo_password)) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { onSubmit(value) }),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = stringResource(if (visible) R.string.uo_hide_password else R.string.uo_show_password),
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
    Button(onClick = { onSubmit(value) }, enabled = value.isNotBlank()) { Text(stringResource(R.string.uo_connect)) }
}
