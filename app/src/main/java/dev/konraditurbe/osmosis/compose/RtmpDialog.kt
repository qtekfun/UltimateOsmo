package dev.konraditurbe.osmosis.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.konraditurbe.osmosis.R
import dev.konraditurbe.osmosis.duml.OsmoCommands
import dev.konraditurbe.osmosis.state.LiveServicesRepository
import dev.konraditurbe.osmosis.state.RtmpForm

/** The RTMP form. upstream: MainActivity.promptRtmp (layout dialog_rtmp). Choices come from the protocol tables. */
@Composable
fun RtmpDialog(cameraName: String, initial: RtmpForm, eisSupported: Boolean, onDismiss: () -> Unit, onStart: (RtmpForm) -> Unit) {
    var url by rememberSaveable { mutableStateOf(initial.url) }
    var ssid by rememberSaveable { mutableStateOf(initial.ssid) }
    var psk by rememberSaveable { mutableStateOf(initial.psk) }
    var showPsk by rememberSaveable { mutableStateOf(false) }
    var res by rememberSaveable { mutableStateOf(initial.resolution) }
    var quality by rememberSaveable { mutableStateOf(initial.quality) }
    var eis by rememberSaveable { mutableStateOf(initial.eis) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.LiveTv, null) },
        title = { Text(stringResource(R.string.rtmp_title, cameraName)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    url, { url = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.uo_rtmp_url)) },
                    placeholder = { Text(stringResource(R.string.rtmp_url_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                OutlinedTextField(
                    ssid, { ssid = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.rtmp_ssid_hint)) },
                )
                OutlinedTextField(
                    psk, { psk = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.rtmp_psk_hint)) },
                    visualTransformation = if (showPsk) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { showPsk = !showPsk }) {
                            Icon(if (showPsk) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, null)
                        }
                    },
                )
                Choice(stringResource(R.string.rtmp_resolution), res, OsmoCommands.STREAM_RESOLUTIONS.keys.toList()) { res = it }
                Choice(stringResource(R.string.rtmp_quality), quality, LiveServicesRepository.QUALITIES.keys.toList()) { quality = it }
                // Only Action 4 / Action 5 Pro get SetImageStabilization; elsewhere the camera keeps its own.
                Choice(
                    stringResource(R.string.rtmp_eis), if (eisSupported) eis else stringResource(R.string.rtmp_eis_unsupported),
                    OsmoCommands.STREAM_EIS.keys.toList(), enabled = eisSupported,
                ) { eis = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { onStart(RtmpForm(url, ssid, psk, res, quality, eis)) }) { Text(stringResource(R.string.rtmp_start_button)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Choice(label: String, value: String, options: List<String>, enabled: Boolean = true, onPick: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open && enabled, onExpandedChange = { if (enabled) open = it }) {
        OutlinedTextField(
            value, {}, readOnly = true, enabled = enabled, singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled),
        )
        ExposedDropdownMenu(expanded = open && enabled, onDismissRequest = { open = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(o) }, onClick = { onPick(o); open = false }) }
        }
    }
}
