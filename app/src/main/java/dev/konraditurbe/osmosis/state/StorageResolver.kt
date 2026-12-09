package dev.konraditurbe.osmosis.state

import dev.konraditurbe.osmosis.ble.CameraModel
import dev.konraditurbe.osmosis.camera.PathAddressing
import dev.konraditurbe.osmosis.core.CameraFile
import dev.konraditurbe.osmosis.core.StorageRules
import dev.konraditurbe.osmosis.net.HttpClient
import java.util.concurrent.ConcurrentHashMap

/**
 * Which `/v2?storage=N` mount each file lives on, and the gallery's sort order.
 * upstream: MainActivity.applyStorageAndSort, resolveStorage, probeStorage (see their comments there).
 * Blocking (HEAD probes): call off the main thread.
 */
class StorageResolver(private val http: HttpClient) {
    private val storageForBit = ConcurrentHashMap<Int, Int>()

    fun reset() = storageForBit.clear()

    fun applyStorageAndSort(files: List<CameraFile>, model: CameraModel): List<CameraFile> {
        if (files.any { it.isIndexed }) return files.sortedWith(
            compareByDescending<CameraFile> { it.mtimeEpoch }.thenByDescending { it.fileIndex }
        )
        val out = files.map { f -> f.copy(storage = resolveStorage(f, model)) }
        return out.sortedWith(compareByDescending<CameraFile> { it.timestamp }.thenByDescending { it.seq })
    }

    private fun resolveStorage(f: CameraFile, model: CameraModel): Int {
        if (model.singleSdStorage) return 0
        if (f.storageKnown) return f.storage
        val bit = StorageRules.mountGuess(false, f.handle, f.cmdHandle) ?: return probeStorage(f)
        return storageForBit.getOrPut(bit) {
            val other = 1 - bit
            when {
                http.headCode(PathAddressing.byPath(bit, f.path)) == 200 -> bit
                http.headCode(PathAddressing.byPath(other, f.path)) == 200 -> other
                else -> bit
            }
        }
    }

    private fun probeStorage(f: CameraFile): Int {
        for (s in intArrayOf(1, 0)) if (http.headCode(PathAddressing.byPath(s, f.path)) == 200) return s
        return 0
    }
}
