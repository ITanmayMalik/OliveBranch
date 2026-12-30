// Sends the points that staff and admins see, and knows whether the server has accepted one.
package com.olive.app.location

import android.content.Context
import com.google.firebase.database.DatabaseReference
import com.olive.app.data.location.DeviceCoordinates
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** During an SOS the server refuses a point until the alert is saved, so the newest one is tried again until then. */
internal class StaffLocationFeed(
    private val context: Context, private val uid: String, val reference: DatabaseReference,
) {
    private val scope = MainScope()
    private var following: Job? = null
    private var retry: Job? = null
    private var latest: Map<String, Any>? = null
    private var sending = false
    private var refusals = 0
    private var closed = false

    // True once this feed has put a point on the server, so there is one to take away.
    private var wrote = false

    /** Follows consent and any open SOS while the feed runs. */
    fun follow(onNotAllowed: () -> Unit) {
        following?.cancel()
        following = scope.launch {
            StaffLocationSharing.follow(context, uid).collect { state ->
                // The server may accept a point from now on, so a refused one is not kept waiting.
                if (!state.mayTrack) onNotAllowed() else if (!acceptedFlow.value && !sending) send()
            }
        }
    }

    fun publish(name: String, coordinates: DeviceCoordinates, now: Long) {
        latest = mapOf(
            "name" to name.ifBlank { uid },
            "latitude" to coordinates.latitude,
            "longitude" to coordinates.longitude,
            "accuracy" to (coordinates.accuracy ?: 0f).toDouble(),
            "updatedAt" to now,
            "active" to true,
        )
        // Until the server accepts one point, only one is under way and the newest waits for the next try.
        if (acceptedFlow.value || (!sending && retry == null)) send()
    }

    private fun send() {
        val point = latest ?: return
        val first = !acceptedFlow.value
        retry?.cancel()
        retry = null
        sending = true
        reference.setValue(point).addOnCompleteListener { result ->
            if (closed) return@addOnCompleteListener
            sending = false
            acceptedFlow.value = result.isSuccessful
            if (result.isSuccessful) {
                wrote = true
                refusals = 0
                if (first && latest !== point) send()
            } else {
                retry?.cancel()
                retry = scope.launch {
                    delay(RETRY_MILLIS[refusals.coerceAtMost(RETRY_MILLIS.lastIndex)])
                    refusals++
                    retry = null
                    send()
                }
            }
        }
    }

    /** Marks the last point as old, or deletes it when staff and admins may not see it any more. */
    fun takeOffline() {
        val state = StaffLocationSharing.state(context, uid)
        if (state.mayTrack || state.choice == StaffLocationChoice.UNKNOWN) {
            reference.updateChildren(mapOf("active" to false, "updatedAt" to System.currentTimeMillis()))
        } else if (wrote) reference.removeValue()
    }

    fun close() {
        closed = true
        scope.cancel()
        acceptedFlow.value = false
    }

    companion object {
        private val RETRY_MILLIS = longArrayOf(2_000L, 4_000L, 8_000L, 15_000L)
        private val acceptedFlow = MutableStateFlow(false)

        /** True once the server has accepted a point of the feed that runs now. Before that nothing is shared. */
        val accepted = acceptedFlow.asStateFlow()
    }
}
