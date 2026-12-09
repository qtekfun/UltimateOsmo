package dev.konraditurbe.osmosis.state

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import dev.konraditurbe.osmosis.R
import dev.konraditurbe.osmosis.core.SavedCameras

/**
 * Launcher shortcuts for the most recent cameras. upstream: ui.CameraShortcuts, the same ids and
 * extra, pointing at the new activity.
 */
object Shortcuts {
    const val EXTRA_MAC = "shortcut_mac"
    private const val MAX = 4

    fun refresh(ctx: Context) {
        val cap = MAX.coerceAtMost(ShortcutManagerCompat.getMaxShortcutCountPerActivity(ctx).coerceAtLeast(1))
        val cameras = SavedCameras(ctx.getSharedPreferences("osmosis", Context.MODE_PRIVATE)).recent().take(cap)
        val shortcuts = cameras.map { cam ->
            ShortcutInfoCompat.Builder(ctx, "cam_${cam.mac}")
                .setShortLabel(cam.name)
                .setLongLabel(cam.name)
                .setIcon(IconCompat.createWithResource(ctx, R.drawable.ic_shortcut_camera))
                .setIntent(
                    Intent(Intent.ACTION_VIEW).apply {
                        setClassName(ctx, "dev.konraditurbe.osmosis.compose.UltimateActivity")
                        putExtra(EXTRA_MAC, cam.mac)
                    }
                )
                .build()
        }
        runCatching { ShortcutManagerCompat.setDynamicShortcuts(ctx, shortcuts) }
    }
}
