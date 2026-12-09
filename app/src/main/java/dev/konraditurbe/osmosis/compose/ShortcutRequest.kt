package dev.konraditurbe.osmosis.compose

import androidx.compose.runtime.mutableStateOf

/** A launcher shortcut's camera, handed once to the camera screen. */
class ShortcutRequest {
    private val mac = mutableStateOf<String?>(null)
    fun set(value: String) { mac.value = value }
    /** Read inside composition: recomposes when a new shortcut arrives. */
    fun consume(): String? = mac.value?.also { mac.value = null }
}
