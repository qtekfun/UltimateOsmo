package dev.konraditurbe.osmosis.state

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import dev.konraditurbe.osmosis.core.CameraFile
import dev.konraditurbe.osmosis.core.EmbeddedJpeg
import dev.konraditurbe.osmosis.net.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext

/**
 * Thumbnails as bitmaps, for Compose. Same fetch rules as upstream's net.ImageLoader (embedded EXIF
 * thumbnail by range request, `.scr` → `.thm` fallback), without its ImageView.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ThumbnailLoader(private val http: HttpClient) {
    private val cache = LruCache<String, Bitmap>(160)
    private val io = Dispatchers.IO.limitedParallelism(4)
    @Volatile private var loggedFailure = false

    fun cached(path: String): Bitmap? = if (path.isEmpty()) null else cache.get(path)

    suspend fun load(thumbUrlPath: String): Bitmap? {
        if (thumbUrlPath.isEmpty()) return null
        cache.get(thumbUrlPath)?.let { return it }
        return withContext(io) {
            cache.get(thumbUrlPath) ?: fetch(thumbUrlPath)?.also { cache.put(thumbUrlPath, it) }
        }
    }

    private fun fetch(path: String): Bitmap? {
        val exif = CameraFile.EXIF_THUMB
        var bytes = if (path.startsWith(exif)) {
            http.getRange(path.removePrefix(exif), 0, (EmbeddedJpeg.HEAD_BYTES - 1).toLong())?.let { EmbeddedJpeg.fromHeader(it) }
        } else {
            http.getBytes(path)
        }
        if (bytes == null && path.endsWith(".scr")) bytes = http.getBytes(path.removeSuffix(".scr") + ".thm")
        val bmp = bytes?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
        if (bmp == null && bytes != null && !loggedFailure) {
            loggedFailure = true
            Logs.line("thumb: ${bytes.size}B did not decode; head=${bytes.take(16).joinToString("") { "%02x".format(it) }} (path=$path)")
        }
        return bmp
    }

    fun clear() = cache.evictAll()
}
