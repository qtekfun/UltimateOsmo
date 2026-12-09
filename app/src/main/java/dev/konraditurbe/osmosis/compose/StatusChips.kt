package dev.konraditurbe.osmosis.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BatteryStd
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
import androidx.compose.ui.unit.dp
import dev.konraditurbe.osmosis.compose.theme.StatusColors
import dev.konraditurbe.osmosis.core.CameraStatus

/** Battery and storage as compact chips. upstream: ui.StatusPillView (same thresholds). */
@Composable
fun StatusChips(s: CameraStatus, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (s.batteryPercent in 0..100) {
            val color = when {
                s.charging -> StatusColors.good
                s.batteryPercent <= 15 -> StatusColors.live
                s.batteryPercent <= 35 -> StatusColors.warn
                else -> StatusColors.good
            }
            Chip(if (s.charging) Icons.Outlined.BatteryChargingFull else Icons.Outlined.BatteryStd, "${s.batteryPercent}%", color)
        }
        if (s.sdTotalMb > 0) Chip(Icons.Outlined.SdCard, storageText(s.sdFreeMb, s.sdTotalMb), storageColor(s.sdFreeMb, s.sdTotalMb))
        if (s.internalTotalMb > 0) Chip(Icons.Outlined.Storage, storageText(s.internalFreeMb, s.internalTotalMb), storageColor(s.internalFreeMb, s.internalTotalMb))
        if (s.sdTotalMb <= 0 && s.internalTotalMb <= 0 && s.storageTotalMb > 0) {
            Chip(Icons.Outlined.Storage, storageText(s.storageFreeMb, s.storageTotalMb), storageColor(s.storageFreeMb, s.storageTotalMb))
        }
    }
}

private fun storageText(freeMb: Int, totalMb: Int) = "%.1f / %.0f GB".format(freeMb / 1024f, totalMb / 1024f)

@Composable
private fun storageColor(freeMb: Int, totalMb: Int): Color {
    val f = if (totalMb > 0) freeMb.toFloat() / totalMb else 1f
    return when {
        f < 0.08f -> StatusColors.live
        f < 0.20f -> StatusColors.warn
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

@Composable
private fun Chip(icon: ImageVector, text: String, tint: Color) {
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(text, style = MaterialTheme.typography.labelMedium)
        }
    }
}
