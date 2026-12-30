// Follows the live locations that friends share with this account. After the end only the last known place stays.
package com.olive.app.data.location

import android.os.Handler
import android.os.Looper
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.Query
import com.google.firebase.database.ValueEventListener
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.olive.app.data.messaging.ChatSubscription
import com.olive.app.data.messaging.Friend
import com.olive.app.location.AlwaysLocationSharing
import com.olive.app.security.EncryptionUtils
import com.olive.app.security.KeyManager
import javax.crypto.SecretKey
import org.json.JSONObject

/**
 * Shows live points from friends. All callbacks arrive on the main thread.
 *
 * @param onUpdate Called with the visible map points each time one changes, starts or ends.
 */
internal class LiveFriendObserver(
    private val currentUid: String,
    friends: List<Friend>,
    private val firestore: FirebaseFirestore,
    private val database: FirebaseDatabase,
    private val onUpdate: (List<MapLocationPoint>) -> Unit,
) : ChatSubscription {
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = Runnable(::publish)
    private var closed = false
    private val feeds = friends.map(::FriendFeed)

    init {
        ServerClock.watch(database)
        feeds.forEach(FriendFeed::open)
    }

    override fun close() {
        closed = true
        handler.removeCallbacks(refresh)
        feeds.forEach(FriendFeed::close)
    }

    /** Sends the points that may still be shown, and comes back when the next one ends, even with no new event. */
    private fun publish() {
        if (closed) return
        val now = ServerClock.now()
        onUpdate(feeds.mapNotNull { it.visiblePoint(now) }.sortedBy { it.name })
        handler.removeCallbacks(refresh)
        feeds.mapNotNull { it.nextChange(now) }.minOrNull()?.let { handler.postDelayed(refresh, it - now) }
    }

    /** One friend's share: its key, its current point and its recent trail. */
    private inner class FriendFeed(private val friend: Friend) {
        private var share: ListenerRegistration? = null
        private var live: LiveSubscription? = null
        private var key: SecretKey? = null
        private var point: MapLocationPoint? = null
        private var expiresAt: Long? = null
        private val trail = mutableMapOf<String, LocationTrailPoint>()
        private var denials = 0
        private var trailDenied = false
        private val retry = Runnable(::attach)
        private val always = AlwaysFeed(friend)

        fun open() {
            always.attach()
            share = firestore.collection("liveLocationShares").document(friend.uid).collection("recipients")
                .document(currentUid)
                .addSnapshotListener { share, _ ->
                    detach()
                    denials = 0
                    key = if (share?.exists() != true) null
                    else runCatching { KeyManager.unwrapKey(checkNotNull(share.getString("wrappedKey"))) }.getOrNull()
                    publish()
                    if (key != null) attach()
                }
        }

        fun close() {
            share?.remove()
            always.close()
            detach()
        }

        /** A friend can share for a time and always. The live point counts most, and then the newest. */
        fun visiblePoint(now: Long): MapLocationPoint? =
            listOfNotNull(timedPoint(now), always.visiblePoint(now)).maxWithOrNull(compareBy({ it.live }, { it.updatedAt }))

        /** Returns the point as it may be shown now. It is live only while the share runs and its phone is heard. */
        private fun timedPoint(now: Long): MapLocationPoint? {
            val current = point ?: return null
            val end = expiresAt
            val fresh = now - current.updatedAt < FRESH_MILLIS
            if (end == null) {
                // Older versions send no end time, and their stop looks the same as a silent phone.
                if (current.live && fresh) return current.copy(trail = sortedTrail())
                clear()
                return null
            }
            if (end <= now) {
                live?.closeTrail()
                trail.clear()
                return current.copy(live = false, lastKnown = true, trail = emptyList())
            }
            return if (current.live && !fresh) current.copy(live = false, lastKnown = true, trail = sortedTrail())
            else current.copy(trail = sortedTrail())
        }

        /** The next moment when [visiblePoint] gives another answer without a new event. */
        fun nextChange(now: Long): Long? {
            val current = point
            return listOfNotNull(
                expiresAt.takeIf { current != null },
                current?.takeIf { it.live }?.let { it.updatedAt + FRESH_MILLIS },
                always.point?.takeIf { it.live }?.let { minOf(it.updatedAt + FRESH_MILLIS, always.expiresAt) },
            ).filter { it > now }.minOrNull()
        }

        private fun sortedTrail() = trail.values.sortedBy { it.updatedAt }

        private fun clear() {
            point = null
            expiresAt = null
            trail.clear()
        }

        private fun detach() {
            handler.removeCallbacks(retry)
            live?.close()
            live = null
            trailDenied = false
            clear()
        }

        private fun attach() {
            val key = key ?: return
            if (closed) return
            detach()
            val location = database.reference.child("liveLocations").child(friend.uid)
            val recent = database.reference.child("liveLocationTrails").child(friend.uid)
                .orderByChild("updatedAt")
                .startAt((System.currentTimeMillis() - TRAIL_WINDOW_MILLIS).toDouble())
            val subscription = LiveSubscription(location, PointListener(key), recent, TrailListener(key))
            live = subscription
            subscription.open()
        }

        /**
         * Tries again after the server refused a read. It refuses while no share is running, and an attached
         * listener never recovers by itself, so a share that starts later would otherwise stay invisible.
         */
        private fun retryLater() {
            detach()
            publish()
            if (closed || key == null) return
            handler.postDelayed(retry, RETRY_MILLIS[denials.coerceAtMost(RETRY_MILLIS.lastIndex)])
            denials++
        }

        private inner class PointListener(private val key: SecretKey) : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                denials = 0
                val updated = snapshot.child("updatedAt").getValue(Long::class.java) ?: 0L
                val active = snapshot.child("active").getValue(Boolean::class.java) == true
                val decoded = decrypt(snapshot, key)
                val allowed = snapshot.child("authorized").child(currentUid).getValue(Boolean::class.java) == true
                expiresAt = snapshot.child("expiresAt").getValue(Long::class.java)
                point = if (decoded == null || !allowed) null else MapLocationPoint(
                    friend.uid,
                    decoded.optString("name", friend.username),
                    decoded.getDouble("latitude"),
                    decoded.getDouble("longitude"),
                    updated,
                    active,
                    decoded.optDouble("accuracy").takeIf { !it.isNaN() }?.toFloat(),
                    !active,
                )
                if (trailDenied && (expiresAt ?: Long.MAX_VALUE) > ServerClock.now()) {
                    trailDenied = false
                    live?.openTrail()
                }
                publish()
            }

            override fun onCancelled(error: DatabaseError) {
                if (live?.locationListener === this) retryLater()
            }
        }

        private inner class TrailListener(private val key: SecretKey) : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) = update(snapshot)
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) = update(snapshot)
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) = Unit

            override fun onChildRemoved(snapshot: DataSnapshot) {
                trail.remove(snapshot.key)
                if (point != null) publish()
            }

            /** The trail is refused after the end, while the last place may still be read. */
            override fun onCancelled(error: DatabaseError) {
                if (live?.trailListener !== this) return
                trailDenied = true
                trail.clear()
                if (point != null) publish()
            }

            private fun update(snapshot: DataSnapshot) {
                val updated = snapshot.child("updatedAt").getValue(Long::class.java) ?: return
                if (updated < System.currentTimeMillis() - TRAIL_WINDOW_MILLIS) return
                val decoded = decrypt(snapshot, key) ?: return
                trail[snapshot.key.orEmpty()] =
                    LocationTrailPoint(decoded.getDouble("latitude"), decoded.getDouble("longitude"), updated)
                if (point != null) publish()
            }
        }
    }

    /**
     * One friend's share with this contact alone. The server keeps a single position and no trail, so the trail here holds
     * only what arrived while this screen was open.
     */
    private inner class AlwaysFeed(private val friend: Friend) : ValueEventListener {
        private val reference = database.reference.child(AlwaysLocationSharing.PATH).child(friend.uid).child(currentUid)
        private val retry = Runnable(::attach)
        private var denials = 0
        private var wrapped: String? = null
        private var key: SecretKey? = null
        private val trail = ArrayDeque<LocationTrailPoint>()
        var point: MapLocationPoint? = null
            private set

        /** Far away for a share without an end. */
        var expiresAt = Long.MAX_VALUE
            private set

        fun attach() {
            if (!closed) reference.addValueEventListener(this)
        }

        fun close() {
            handler.removeCallbacks(retry)
            reference.removeEventListener(this)
        }

        fun visiblePoint(now: Long): MapLocationPoint? {
            val current = point ?: return null
            if (current.live && now < expiresAt && now - current.updatedAt < FRESH_MILLIS) return current.copy(trail = trail.toList())
            trail.clear()
            return current.copy(live = false, lastKnown = true)
        }

        override fun onDataChange(snapshot: DataSnapshot) {
            denials = 0
            val envelope = snapshot.child("wrappedKey").getValue(String::class.java)
            if (envelope != wrapped) {
                wrapped = envelope
                key = envelope?.let { runCatching { KeyManager.unwrapKey(it) }.getOrNull() }
                trail.clear()
            }
            expiresAt = snapshot.child("expiresAt").getValue(Long::class.java) ?: Long.MAX_VALUE
            val decoded = key?.let { decrypt(snapshot, it) }
            val updated = snapshot.child("updatedAt").getValue(Long::class.java) ?: 0L
            point = decoded?.let {
                MapLocationPoint(
                    friend.uid,
                    it.optString("name").ifBlank { friend.username },
                    it.getDouble("latitude"),
                    it.getDouble("longitude"),
                    updated,
                    snapshot.child("active").getValue(Boolean::class.java) == true,
                    it.optDouble("accuracy").takeIf { value -> !value.isNaN() }?.toFloat(),
                )
            }
            point?.takeIf { it.live && it.updatedAt != trail.lastOrNull()?.updatedAt }?.let {
                trail.addLast(LocationTrailPoint(it.latitude, it.longitude, it.updatedAt))
                while (trail.first().updatedAt < updated - TRAIL_WINDOW_MILLIS) trail.removeFirst()
            }
            publish()
        }

        override fun onCancelled(error: DatabaseError) {
            point = null
            publish()
            if (closed) return
            handler.postDelayed(retry, RETRY_MILLIS[denials.coerceAtMost(RETRY_MILLIS.lastIndex)])
            denials++
        }
    }

    private fun decrypt(snapshot: DataSnapshot, key: SecretKey) = runCatching {
        JSONObject(EncryptionUtils.decryptText(checkNotNull(snapshot.child("ciphertext").getValue(String::class.java)), key))
    }.getOrNull()

    private class LiveSubscription(
        private val location: DatabaseReference, val locationListener: ValueEventListener,
        private val trail: Query, val trailListener: ChildEventListener,
    ) {
        fun open() {
            location.addValueEventListener(locationListener)
            openTrail()
        }

        fun openTrail() {
            trail.addChildEventListener(trailListener)
        }

        fun closeTrail() = trail.removeEventListener(trailListener)

        fun close() {
            location.removeEventListener(locationListener)
            closeTrail()
        }
    }

    private companion object {
        const val TRAIL_WINDOW_MILLIS = 30 * 60_000L

        /** The server uses the same limit for shares that carry no end time. */
        const val FRESH_MILLIS = 5 * 60_000L

        /** Waits between tries. The last one repeats while the friend's share record exists. */
        val RETRY_MILLIS = longArrayOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L, 30_000L)
    }
}
