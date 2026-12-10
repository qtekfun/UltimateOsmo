package dev.konraditurbe.osmosis.state

import android.annotation.SuppressLint
import android.content.Context
import dev.konraditurbe.osmosis.core.SavedCameras
import dev.konraditurbe.osmosis.net.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * The objects that live as long as the process: the BLE scan, the connection and its session.
 * Plain manual injection; ViewModels take what they need from here.
 */
class AppGraph private constructor(val context: Context) {
    /** Same preferences file as upstream, so a camera paired there keeps its password and settings. */
    val prefs = context.getSharedPreferences("osmosis", Context.MODE_PRIVATE)
    val savedCameras = SavedCameras(prefs)
    val http = HttpClient(ConnectionController.CAMERA_IP) { s -> Logs.line(s) }
    val scan = ScanRepository(savedCameras)
    val connection = ConnectionController(context, prefs, savedCameras, http)
    val settings = SettingsRepository(context, prefs)
    val live = LiveServicesRepository(context, prefs)
    val thumbnails = ThumbnailLoader(http)
    val downloads = DownloadQueue(context, http, connection)
    val lastStatus = LastStatusStore(prefs)

    /** Work that lasts as long as the process (watchers, not jobs). */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    init {
        connection.onStatusFor = lastStatus::save
        DownloadService.watch(context, downloads, scope)
    }

    companion object {
        @SuppressLint("StaticFieldLeak") // application context only
        @Volatile private var instance: AppGraph? = null

        fun get(context: Context): AppGraph =
            instance ?: synchronized(this) {
                instance ?: AppGraph(context.applicationContext).also { instance = it }
            }
    }
}
