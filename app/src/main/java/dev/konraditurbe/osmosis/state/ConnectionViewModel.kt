package dev.konraditurbe.osmosis.state

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.StateFlow

/** The connection steps and their error cards. Thin: the flow itself is [ConnectionController]. */
class ConnectionViewModel(app: Application) : AndroidViewModel(app) {
    private val connection = AppGraph.get(app).connection

    val state: StateFlow<ConnectionState> = connection.state
    val session: StateFlow<LiveSession?> = connection.session
    val status = connection.status

    fun submitPassword(password: String) = connection.submitPassword(password)
    fun retryWifi() = connection.retryWifi()
    fun cancel() = connection.disconnect()
    fun clearIssue() = connection.clearIssue()
}
