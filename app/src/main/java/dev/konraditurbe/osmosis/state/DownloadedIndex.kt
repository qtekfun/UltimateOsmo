package dev.konraditurbe.osmosis.state

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import dev.konraditurbe.osmosis.core.CameraFile

/**
 * Which camera files are already in the phone's gallery, in three queries instead of one per file.
 * Matches what net.MediaDownloader.downloadedUri checks: a completed row with the same name in its
 * Osmosis folder.
 */
object DownloadedIndex {
    private val folders = listOf(
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "Movies/Osmosis",
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "Pictures/Osmosis",
        MediaStore.Downloads.EXTERNAL_CONTENT_URI to "Download/Osmosis",
    )

    /** Names saved in each Osmosis folder, keyed by folder. Blocking. */
    fun load(context: Context): Map<String, Set<String>> = folders.associate { (uri, rel) -> rel to names(context, uri, rel) }

    private fun names(context: Context, uri: Uri, rel: String): Set<String> = runCatching {
        val out = HashSet<String>()
        context.contentResolver.query(
            uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
            "${MediaStore.MediaColumns.IS_PENDING}=0 AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
            arrayOf("$rel%"), null,
        )?.use { c -> while (c.moveToNext()) c.getString(0)?.let(out::add) }
        out
    }.getOrDefault(emptySet())

    fun folderOf(f: CameraFile) = when {
        f.isVideo -> "Movies/Osmosis"
        f.isImage -> "Pictures/Osmosis"
        else -> "Download/Osmosis"
    }

    fun isIn(index: Map<String, Set<String>>, f: CameraFile) = index[folderOf(f)]?.contains(f.name) == true
}
