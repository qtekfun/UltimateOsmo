package dev.konraditurbe.osmosis.compose

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BatteryStd
import androidx.compose.material.icons.outlined.Power
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import dev.konraditurbe.osmosis.R
import dev.konraditurbe.osmosis.compose.theme.StatusColors
import dev.konraditurbe.osmosis.core.CameraStatus

/**
 * Battery, storage and (Nano only) power as compact chips. upstream: ui.StatusPillView — same thresholds,
 * one chip per store the camera has, and the voltage / current / dock line when [showPower].
 */
@Composable
fun StatusChips(s: CameraStatus, modifier: Modifier = Modifier, showPower: Boolean = false) {
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (s.batteryPercent in 0..100) {
            val color = when {
                s.charging -> StatusColors.good
                s.batteryPercent <= 15 -> StatusColors.live
                s.batteryPercent <= 35 -> StatusColors.warn
                else -> StatusColors.good
            }
            Chip(if (s.charging) Icons.Outlined.BatteryChargingFull else Icons.Outlined.BatteryStd, "${s.batteryPercent}%", color)
        }
        val stores = buildList {
            if (s.sdInserted) add(Triple(R.string.sd_card, s.sdFreeMb, s.sdTotalMb))
            if (s.internalTotalMb > 0) add(Triple(R.string.internal_storage, s.internalFreeMb, s.internalTotalMb))
            if (isEmpty() && (s.storageTotalMb > 0 || s.storageFreeMb >= 0)) add(Triple(R.string.storage, s.storageFreeMb, s.storageTotalMb))
        }
        for ((label, free, total) in stores) {
            val described = storeLabel(stringResource(label), free, total)
            Chip(
                if (label == R.string.sd_card) Icons.Outlined.SdCard else Icons.Outlined.Storage,
                storageText(free, total),
                storageColor(free, total),
                Modifier.semantics { contentDescription = described },
            )
        }
        if (showPower && s.hasPowerInfo) {
            Chip(Icons.Outlined.Power, powerLabel(s), if (s.charging) StatusColors.good else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun storageText(freeMb: Int, totalMb: Int) = when {
    freeMb < 0 -> "—"
    totalMb > 0 -> "%.1f / %.0f GB".format(freeMb / 1024f, totalMb / 1024f)
    else -> "%.1f GB".format(freeMb / 1024f)
}

@Composable
private fun storeLabel(store: String, freeMb: Int, totalMb: Int): String = when {
    freeMb < 0 -> stringResource(R.string.storage_line_unknown, store)
    totalMb > 0 -> stringResource(R.string.storage_line_total, store, freeMb / 1024f, totalMb / 1024f)
    else -> stringResource(R.string.storage_line_free, store, freeMb / 1024f)
}

/**
 * upstream: StatusPillView.powerLabel — pack voltage plus charge/draw current, and the dock whenever it is
 * attached (a docked camera with a full pack reads "idle"; the dock's own level is never reported).
 */
@Composable
private fun powerLabel(s: CameraStatus): String {
    val volts = "%.2f V".format(s.batteryMilliVolts / 1000f)
    val ma = s.batteryMilliAmps
    val flow = when {
        ma > 0 -> stringResource(R.string.power_charging, ma)
        ma < 0 -> stringResource(R.string.power_drawing, -ma)
        else -> stringResource(R.string.power_idle)
    }
    val dock = if (s.docked) stringResource(R.string.power_docked_suffix) else ""
    return "$volts · $flow$dock"
}

@Composable
private fun storageColor(freeMb: Int, totalMb: Int): Color {
    if (freeMb < 0 || totalMb <= 0) return MaterialTheme.colorScheme.onSurfaceVariant
    val f = freeMb.toFloat() / totalMb
    return when {
        f < 0.08f -> StatusColors.live
        f < 0.20f -> StatusColors.warn
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

@Composable
private fun Chip(icon: ImageVector, text: String, tint: Color, modifier: Modifier = Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(text, style = MaterialTheme.typography.labelMedium)
        }
    }
}
