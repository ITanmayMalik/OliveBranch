// Users and approved supporters, shares a user location while sharing is enabled.
package com.olive.app.location

import android.Manifest
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.google.android.gms.location.*
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.ValueEventListener
import com.olive.app.R
import com.olive.app.data.location.DeviceCoordinates
import com.olive.app.data.location.LocationDatabase
import com.olive.app.data.location.LocationFilterOutcome
import com.olive.app.data.location.LocationStabilityFilter
import com.olive.app.data.location.LocationTrailPoint
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.data.location.ServerClock
import com.olive.app.data.location.toDeviceCoordinates
import com.olive.app.notification.CoverNotificationIdentity
import com.olive.app.notification.OliveNotificationManager
import com.olive.app.security.EncryptedVault
import com.olive.app.security.EncryptionUtils
import java.lang.ref.WeakReference
import javax.crypto.SecretKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

// Foreground tracking adapts network uploads while Android continues sampling for renewed movement.
class LiveLocationService : Service() {
    private lateinit var fused: FusedLocationProviderClient
    private var session: LiveLocationSession? = null

    /** Contacts who always get the location, each with the id and the key of the share. */
    private var always = emptyMap<String, Pair<String, SecretKey>>()
    private var alwaysOwner = ""
    private var connected = false

    /** When the next contact stops getting places, on the server's clock. Zero if nobody does. */
    private var nextContactEnd = 0L
    private val endContact = Runnable { followContactEnds() }

    /** The newest trusted position and when it was measured, for contacts who are always on. */
    private var newest: Pair<DeviceCoordinates, Long>? = null
    private var lastStartId = 0
    private var sessionKey: SecretKey? = null
    private val expiryHandler = Handler(Looper.getMainLooper())
    private val expireSharing = Runnable { endSharing() }
    private var rootReference: DatabaseReference? = null
    private var liveReference: DatabaseReference? = null
    private var connectedReference: DatabaseReference? = null
    private val connection = object : ValueEventListener {
        /** The server drops the disconnect request each time it is used, so every new connection sends it again. */
        override fun onDataChange(snapshot: DataSnapshot) {
            connected = snapshot.value == true
            if (!connected) return
            if (session != null) liveReference?.onDisconnect()?.updateChildren(mapOf("active" to false))
            for (contact in always.keys) alwaysReference(contact)?.onDisconnect()?.updateChildren(mapOf("active" to false))
            // Nothing is queued while offline, so contacts get only the newest place, with its real age.
            sendAlways()
        }

        override fun onCancelled(error: DatabaseError) = Unit
    }
    private var trailReference: DatabaseReference? = null
    private val stabilityFilter = LocationStabilityFilter()
    private var lastUploadAt = 0L
    private var lastMotionAt = 0L
    private var lastTrailPruneAt = 0L
    private val callback = object : LocationCallback() {
        /**
         * Publishes each fresh GPS point while live sharing is active.
         *
         * @param result Location batch delivered by the fused location provider.
         */
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let(::handleLocation)
        }
    }

    /**
     * Prepares the foreground notification and GPS client for live sharing.
     */
    override fun onCreate() {
        super.onCreate()
        fused =
            LocationServices.getFusedLocationProviderClient(this)
        OliveNotificationManager.createNotificationChannels(this)
    }

    /**
     * This foreground location service is command-based, so screens do not bind to it.
     *
     * @param intent Intent used to bind. It is ignored because this service returns no binder.
     */
    override fun onBind(intent: Intent?): IBinder? = null
    /**
     * Starts or stops GPS updates from the action sent to the foreground service.
     *
     * @param intent Command intent carrying the stop or ping action. The session itself is read from this phone.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        // A newer share may already be saved when an older stop arrives. Only this service's own share ends here.
        if (intent?.action == STOP) {
            retireOwnShare()
            if (AlwaysLocationSharing.grants(this).isEmpty()) {
                halt()
                return START_NOT_STICKY
            }
            // The timed share is over, and the service goes on below for the contacts who are always on.
        }
        if (intent?.action == PING && session?.let { LiveLocationController.isCurrent(this, it) } == true) {
            lastMotionAt = System.currentTimeMillis()
            lastUploadAt = 0L
            requestImmediateLocation()
            return START_REDELIVER_INTENT
        }
        // The saved session is the only source, so a repeated start command cannot bring a stopped share back.
        val saved = LiveLocationController.saved(this)
        val key = saved?.let { LiveLocationKeyStore(this).load(it.ownerUid) }
        val timed = saved?.takeIf { key != null && it.running() }
        always = AlwaysLocationSharing.grants(this)
        alwaysOwner = AlwaysLocationSharing.owner().orEmpty()
        watchContactEnd()
        if (timed == null) {
            LiveLocationController.expire(this)
            LiveLocationController.retire(this)
        }
        if (timed == null && always.isEmpty()) {
            // A stop can win the race with this start. Android still requires the notification before the service ends.
            promote()
            halt()
            return START_NOT_STICKY
        }
        session = timed
        sessionKey = key.takeIf { timed != null }
        expiryHandler.removeCallbacks(expireSharing)
        if (timed != null) {
            LiveLocationCleanup.remember(this, timed.ownerUid, timed.serverExpiresAt)
            expiryHandler.postDelayed(
                expireSharing,
                (timed.expiresAt - System.currentTimeMillis()).coerceAtLeast(1L)
            )
        }
        rootReference = runCatching {
            LocationDatabase.instance().also(ServerClock::watch).reference
        }.getOrNull()
        val owner = timed?.ownerUid ?: alwaysOwner
        liveReference = rootReference?.child("liveLocations")?.child(owner)
        trailReference = rootReference?.child("liveLocationTrails")?.child(owner)
        if (intent?.getBooleanExtra(RESET_TRAIL, false) == true) {
            trailReference?.removeValue()
            LiveLocationState.update(null)
            stabilityFilter.reset()
            lastUploadAt = 0L
            lastMotionAt = 0L
        }
        if (intent?.getBooleanExtra(SEND_NOW, false) == true) lastUploadAt = 0L
        if (timed != null) liveReference?.onDisconnect()?.updateChildren(mapOf("active" to false))
        connectedReference?.removeEventListener(connection)
        connectedReference = rootReference?.child(".info/connected")?.also { it.addValueEventListener(connection) }
        if (!hasPermission()) {
            promote()
            retireOwnShare()
            pauseAlways()
            halt()
            return START_NOT_STICKY
        }
        if (!promote()) {
            // Android can refuse a restart while the app is closed. Opening the app starts this again.
            pauseAlways()
            halt()
            return START_NOT_STICKY
        }
        activeService = WeakReference(this)
        following.value = true
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, MOVING_SAMPLE_MILLIS)
            .setMinUpdateIntervalMillis(1_000L).setMaxUpdateDelayMillis(MAX_DELAY_MILLIS)
            .setMinUpdateDistanceMeters(0f)
            .setGranularity(Granularity.GRANULARITY_FINE)
            .setWaitForAccurateLocation(true).build()
        fused.removeLocationUpdates(callback)
        // Use the fallback when on start command is unavailable.
        try {
            fused.requestLocationUpdates(request, callback, mainLooper)
        } catch (_: SecurityException) {
            retireOwnShare()
            pauseAlways()
            halt()
            return START_NOT_STICKY
        }
        // Redeliver the encrypted session configuration if Android reclaims this process. The service is
        // independent of the activity task, so swiping the app away does not end an active timed share.
        return START_REDELIVER_INTENT
    }

    /**
     * Stops expired shares, tracks movement, and uploads a fresh encrypted location when needed.
     */
    private fun handleLocation(location: Location) {
        val now = System.currentTimeMillis()
        // The timer can be late while the phone sleeps.
        if (nextContactEnd in 1..ServerClock.now()) followContactEnds()
        if (session?.running() != true) {
            if (session != null || always.isEmpty()) endSharing()
            if (always.isEmpty()) return
        }
        val outcome = stabilityFilter.evaluate(location.toDeviceCoordinates(now), now)
        when (outcome) {
            LocationFilterOutcome.Rejected -> null
            is LocationFilterOutcome.Initial -> outcome.coordinates
            is LocationFilterOutcome.AnchorRefined -> outcome.coordinates
            is LocationFilterOutcome.Stationary -> outcome.anchor
            is LocationFilterOutcome.Moving -> outcome.coordinates
        }?.let { newest = it to SystemClock.elapsedRealtime() }
        val (coords, appendTrail) = when (outcome) {
            LocationFilterOutcome.Rejected -> return
            is LocationFilterOutcome.Initial -> {
                lastMotionAt = now
                outcome.coordinates to true
            }
            is LocationFilterOutcome.AnchorRefined -> outcome.coordinates to false
            is LocationFilterOutcome.Stationary -> {
                if (lastMotionAt == 0L) lastMotionAt = now
                val stationary = now - lastMotionAt >= 120_000L
                val interval = if (stationary) STATIONARY_UPLOAD_MILLIS else MOVING_UPLOAD_MILLIS
                if (lastUploadAt > 0L && now - lastUploadAt < interval) return
                outcome.anchor to false
            }
            is LocationFilterOutcome.Moving -> {
                lastMotionAt = now
                if (lastUploadAt > 0L && outcome.distanceMeters < IMMEDIATE_UPLOAD_DISTANCE_METERS &&
                    now - lastUploadAt < MOVING_UPLOAD_MILLIS
                ) {
                    return
                }
                outcome.coordinates to true
            }
        }
        lastUploadAt = now
        uploadLocationFix(coords, appendTrail, now)
        sendAlways()
    }

    private fun watchContactEnd() {
        expiryHandler.removeCallbacks(endContact)
        nextContactEnd = AlwaysLocationSharing.nextEnd(this, alwaysOwner)
        if (nextContactEnd > 0L) expiryHandler.postDelayed(
            endContact, (nextContactEnd - ServerClock.now()).coerceAtLeast(0L) + EARLY_TIMER_MILLIS,
        )
    }

    /** Leaves out each contact whose time is over. Their last place stays, and everyone else goes on. */
    private fun followContactEnds() {
        always = AlwaysLocationSharing.grants(this)
        if (session == null && always.isEmpty()) halt() else watchContactEnd()
    }

    private fun alwaysReference(contact: String) =
        rootReference?.child(AlwaysLocationSharing.PATH)?.child(alwaysOwner)?.child(contact)

    /** Sends the newest place to each contact who is always on. Every contact has an own place and an own key. */
    private fun sendAlways() {
        val (coords, measuredAt) = newest ?: return
        if (!connected) return
        val owner = alwaysOwner
        val place = JSONObject().put("name", AlwaysLocationSharing.name(this, owner)).put("latitude", coords.latitude)
            .put("longitude", coords.longitude).put("accuracy", (coords.accuracy ?: 0f).toDouble()).toString()
        for ((contact, grant) in always) {
            val (id, key) = grant
            val update = mapOf(
                "shareId" to id,
                "ciphertext" to EncryptionUtils.encryptText(place, key),
                // The server's clock, because contacts judge by this time if the place is still live.
                "updatedAt" to ServerClock.now() - (SystemClock.elapsedRealtime() - measuredAt),
                "active" to true,
            )
            // Turning a contact off holds the same lock, so nothing can be sent to them after it.
            val sent = synchronized(LiveLocationController) {
                if (AlwaysLocationSharing.maySend(this, owner, contact, id)) alwaysReference(contact)?.updateChildren(update) else null
            }
            sent?.addOnFailureListener { AlwaysLocationSharing.refused(this, owner, contact, id) }
        }
    }

    /** Tells contacts that the place is no longer live. They stay turned on, and sharing continues when it can. */
    private fun pauseAlways() {
        for (contact in always.keys) alwaysReference(contact)?.updateChildren(mapOf("active" to false))
    }

    /**
     * Encrypts and uploads a stabilized location coordinate fix to Firebase RTDB.
     *
     * @param coords Stabilized GPS coordinate fix.
     * @param appendTrail Whether to record the coordinate in the recent location trail history.
     * @param now Current timestamp in epoch milliseconds.
     */
    private fun uploadLocationFix(coords: DeviceCoordinates, appendTrail: Boolean, now: Long) {
        val session = session ?: return
        val ownerUid = session.ownerUid
        val accuracy = coords.accuracy ?: 0f
        val point = MapLocationPoint(
            ownerUid,
            session.name,
            coords.latitude,
            coords.longitude,
            now,
            true,
            coords.accuracy
        )
        val key = sessionKey ?: return
        val locationPayload =
            JSONObject().put("name", session.name).put("latitude", coords.latitude)
                .put("longitude", coords.longitude).put("accuracy", accuracy.toDouble())
                .toString()
        val updates = mutableMapOf<String, Any>(
            "liveLocations/$ownerUid" to mapOf(
                "ciphertext" to EncryptionUtils.encryptText(locationPayload, key),
                "updatedAt" to now,
                "active" to true,
                "expiresAt" to session.serverExpiresAt,
                "trailExpiresAt" to session.serverExpiresAt,
                // Read again, because one contact can be taken out while the share runs.
                "authorized" to LiveLocationController.selected(this).associateWith { true }
            )
        )
        if (appendTrail) {
            val trailPayload =
                JSONObject().put("latitude", coords.latitude).put("longitude", coords.longitude)
                    .toString()
            updates["liveLocationTrails/$ownerUid/$now"] = mapOf(
                "ciphertext" to EncryptionUtils.encryptText(trailPayload, key),
                "updatedAt" to now
            )
        }
        // A stop holds the same lock, so nothing can be sent after the removal it sends.
        val sent = synchronized(LiveLocationController) {
            if (LiveLocationController.isCurrent(this, session)) rootReference?.updateChildren(updates) else null
        } ?: return
        sent.addOnSuccessListener {
            if (LiveLocationController.isCurrent(this, session)) LiveLocationState.update(point, appendTrail = appendTrail)
        }
        if (appendTrail) pruneExpiredTrail(now)
    }

    /**
     * Removes expired trail from location sharing.
     *
     * @param now Time used as the reference point for the trail cutoff.
     */
    private fun pruneExpiredTrail(now: Long) {
        if (now - lastTrailPruneAt < TRAIL_PRUNE_INTERVAL_MILLIS) return
        lastTrailPruneAt = now
        trailReference?.orderByKey()?.endAt((now - TRAIL_WINDOW_MILLIS).toString())?.get()
            ?.addOnSuccessListener { snapshot ->
                val removals = snapshot.children.associate { it.key.orEmpty() to null }
                if (removals.isNotEmpty()) trailReference?.updateChildren(removals)
            }
    }

    /**
     * Ends the share because its time is over. The last place stays for the contacts.
     */
    private fun endSharing() {
        session?.takeIf { it.running() && LiveLocationController.isCurrent(this, it) }?.let {
            // The timer can be early, because it does not follow changes of the phone's clock.
            expiryHandler.postDelayed(expireSharing, (it.expiresAt - System.currentTimeMillis()).coerceAtLeast(EARLY_TIMER_MILLIS))
            return
        }
        LiveLocationController.expire(this)
        always = AlwaysLocationSharing.grants(this)
        if (always.isEmpty()) {
            halt()
            return
        }
        // Contacts who are always on keep getting the location.
        session = null
        sessionKey = null
        expiryHandler.removeCallbacks(expireSharing)
    }

    /**
     * Ends this service's own timed share when it is stopped, and removes it from the server.
     */
    private fun retireOwnShare() = synchronized(LiveLocationController) {
        session?.takeIf { LiveLocationController.isCurrent(this, it) }
            ?.let { LiveLocationController.retire(this, it.ownerUid) }
    }

    /** Shows the notification that Android requires. False when Android does not allow it now. */
    private fun promote() = runCatching { startForeground(NOTIFICATION_ID, notification()) }.isSuccess

    /**
     * Stops GPS and the service, unless a newer start command is still waiting.
     */
    private fun halt() {
        session = null
        sessionKey = null
        always = emptyMap()
        newest = null
        connected = false
        nextContactEnd = 0L
        expiryHandler.removeCallbacks(endContact)
        expiryHandler.removeCallbacks(expireSharing)
        connectedReference?.removeEventListener(connection)
        connectedReference = null
        stabilityFilter.reset()
        lastUploadAt = 0L
        lastMotionAt = 0L
        if (::fused.isInitialized) fused.removeLocationUpdates(callback)
        LiveLocationState.update(null)
        clearActive()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(lastStartId)
    }

    private fun clearActive() {
        if (activeService?.get() !== this) return
        activeService = null
        following.value = false
    }

    /**
     * Requests immediate location for live location service.
     */
    private fun requestImmediateLocation() {
        if (!hasPermission()) return
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 0L)
            .setMaxUpdates(1).setWaitForAccurateLocation(true).build()
        try {
            fused.requestLocationUpdates(request, callback, mainLooper)
        } catch (_: SecurityException) {
        }
    }

    /**
     * Stops GPS callbacks when Android destroys the live location service.
     */
    override fun onDestroy() {
        clearActive()
        expiryHandler.removeCallbacks(endContact)
        expiryHandler.removeCallbacks(expireSharing)
        connectedReference?.removeEventListener(connection)
        if (::fused.isInitialized) fused.removeLocationUpdates(callback)
        super.onDestroy()
    }

    /**
     * Checks whether Android still allows this service to read location.
     *
     * @return True when has permission.
     */
    private fun hasPermission() = ContextCompat.checkSelfPermission(
        this,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

    /**
     * Builds the notification shown while location sharing is running.
     */
    internal fun notification(): Notification {
        return NotificationCompat.Builder(this, OliveNotificationManager.CHANNEL_LOCATION)
            .setSmallIcon(CoverNotificationIdentity.smallIcon(this))
            .setContentTitle(if (CoverNotificationIdentity.isDisguised(this)) CoverNotificationIdentity.title(this) else getString(R.string.location_notification_title))
            .setContentText(CoverNotificationIdentity.locationText(this))
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        @Volatile
        private var activeService: WeakReference<LiveLocationService>? = null

        /**
         * Refreshes the ongoing foreground notification if [LiveLocationService] is active.
         */
        internal fun refreshNotificationIfRunning() {
            val service = activeService?.get() ?: return
            try {
                NotificationManagerCompat.from(service).notify(NOTIFICATION_ID, service.notification())
            } catch (_: SecurityException) {
                // Notification permission was revoked while the service was running.
            }
        }
        const val STOP = "stop"
        const val PING = "ping"
        const val RESET_TRAIL = "reset_trail"
        /** Sends the next position at once, for a contact who was just turned on. */
        const val SEND_NOW = "send_now"
        private val following = MutableStateFlow(false)
        /** True while this phone follows its location for contacts. */
        internal val running = following.asStateFlow()
        /** True while this service follows a share. */
        internal fun isRunning() = activeService?.get() != null
        private const val EARLY_TIMER_MILLIS = 250L
        private const val NOTIFICATION_ID = 4102
        private const val MOVING_SAMPLE_MILLIS = 1_000L
        private const val MOVING_UPLOAD_MILLIS = 1_000L
        private const val MAX_DELAY_MILLIS = 1_500L
        private const val IMMEDIATE_UPLOAD_DISTANCE_METERS = 15f
        private const val STATIONARY_UPLOAD_MILLIS = 180_000L
        private const val TRAIL_WINDOW_MILLIS = 30 * 60_000L
        private const val TRAIL_PRUNE_INTERVAL_MILLIS = 60_000L
    }
}

// Publishes a live location feed that Firebase allows staff and administrator accounts to read.

/**
 * Runs the user location feed even when the cover app is not on screen. It runs only with the person's consent or
 * during an SOS, and checks that itself, because Android can restart it without any screen.
 */
class AdminLocationService : Service() {
    private val fusedDelegate = lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val fused by fusedDelegate
    private var ownerUid = ""
    private var displayName = ""
    private var feed: StaffLocationFeed? = null
    private val stabilityFilter = LocationStabilityFilter()
    private var lastUploadAt = 0L
    private val callback = object : LocationCallback() {
        /**
         * Processes updated device coordinates delivered by the location provider.
         *
         * @param result Location batch delivered by the fused location provider.
         */
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let(::publish)
        }
    }

    /**
     * Creates the notification channels used by the admin location feed.
     */
    override fun onCreate() {
        super.onCreate()
        OliveNotificationManager.createNotificationChannels(this)
    }

    /**
     * Returns the binder interface for clients connecting to this service.
     *
     * @param intent Intent used to bind. It is ignored because this service returns no binder.
     */
    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * Restores the signed in user and begins high-accuracy updates for the admin map.
     *
     * @param intent Command intent carrying the stop action, or the saved uid and name extras.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTracking()
            return START_NOT_STICKY
        }
        val preferences = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        val previousUid = ownerUid
        ownerUid = intent?.getStringExtra(EXTRA_UID)
            ?: preferences.getString(KEY_UID, null).orEmpty()
        if (ownerUid != previousUid) closeFeed()
        displayName = intent?.getStringExtra(EXTRA_NAME)
            ?: preferences.getString(KEY_NAME, null).orEmpty()
        if (ownerUid.isBlank() || !hasLocationPermission()) {
            stopTracking()
            return START_NOT_STICKY
        }
        feed = feed ?: runCatching {
            StaffLocationFeed(this, ownerUid, LocationDatabase.instance().reference.child(ADMIN_LOCATION_PATH).child(ownerUid))
        }.getOrNull()
        // Android refuses this when only use while the app is open is allowed and the app is not on screen.
        val promoted = runCatching { startForeground(NOTIFICATION_ID, notification()) }.isSuccess
        if (!promoted || !StaffLocationSharing.state(this, ownerUid).mayTrack) {
            stopTracking()
            return START_NOT_STICKY
        }
        activeService = WeakReference(this)
        preferences.edit {
            putBoolean(KEY_ACTIVE, true)
            putString(KEY_UID, ownerUid)
            putString(KEY_NAME, displayName)
        }
        feed?.reference?.onDisconnect()?.updateChildren(mapOf("active" to false))
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, SAMPLE_MILLIS)
            .setMinUpdateIntervalMillis(MIN_SAMPLE_MILLIS)
            .setMaxUpdateDelayMillis(MAX_DELAY_MILLIS)
            .setMinUpdateDistanceMeters(0f)
            .setGranularity(Granularity.GRANULARITY_FINE)
            .setWaitForAccurateLocation(true)
            .build()
        fused.removeLocationUpdates(callback)
        try {
            fused.requestLocationUpdates(request, callback, mainLooper)
        } catch (_: SecurityException) { // Android can revoke location access while this service is starting.
            stopTracking()
            return START_NOT_STICKY
        }
        feed?.follow(onNotAllowed = ::stopTracking)
        return START_STICKY
    }

    /**
     * Publishes movement immediately and refreshes stationary locations once per minute.
     */
    private fun publish(location: Location) {
        val now = System.currentTimeMillis()
        val coords = when (val outcome = stabilityFilter.evaluate(location.toDeviceCoordinates(now), now)) {
            LocationFilterOutcome.Rejected -> return
            is LocationFilterOutcome.Initial -> outcome.coordinates
            is LocationFilterOutcome.AnchorRefined -> outcome.coordinates
            is LocationFilterOutcome.Stationary -> {
                if (lastUploadAt > 0L && now - lastUploadAt < STATIONARY_UPLOAD_MILLIS) return
                outcome.anchor
            }
            is LocationFilterOutcome.Moving -> {
                if (lastUploadAt > 0L && outcome.distanceMeters < IMMEDIATE_UPLOAD_DISTANCE_METERS &&
                    now - lastUploadAt < MOVING_UPLOAD_MILLIS
                ) {
                    return
                }
                outcome.coordinates
            }
        }
        lastUploadAt = now
        feed?.publish(displayName, coords.copy(accuracy = coords.accuracy ?: location.accuracy), now)
    }

    private fun closeFeed() {
        feed?.close()
        feed = null
    }

    /**
     * Marks the last point offline, or deletes it when nobody may see it any more, removes GPS callbacks, and clears
     * the saved session.
     */
    private fun stopTracking() {
        stabilityFilter.reset()
        lastUploadAt = 0L
        if (fusedDelegate.isInitialized()) fused.removeLocationUpdates(callback)
        feed?.reference?.onDisconnect()?.cancel()
        feed?.takeOffline()
        closeFeed()
        getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit {
            putBoolean(KEY_ACTIVE, false)
            remove(KEY_UID)
            remove(KEY_NAME)
        }
        if (activeService?.get() === this) activeService = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * Cleans up listeners and allocated resources before the component is destroyed.
     */
    override fun onDestroy() {
        if (activeService?.get() === this) activeService = null
        if (fusedDelegate.isInitialized()) fused.removeLocationUpdates(callback)
        closeFeed()
        super.onDestroy()
    }

    /**
     * Checks whether location permission.
     *
     * @return True when has location permission.
     */
    private fun hasLocationPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Returns the notification.
     */
    internal fun notification(): Notification = NotificationCompat.Builder(this, OliveNotificationManager.CHANNEL_LOCATION)
        .setSmallIcon(CoverNotificationIdentity.smallIcon(this))
        .setContentTitle(if (CoverNotificationIdentity.isDisguised(this)) CoverNotificationIdentity.title(this) else getString(R.string.location_notification_title))
        .setContentText(CoverNotificationIdentity.locationText(this))
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .build()

    companion object {
        @Volatile
        private var activeService: WeakReference<AdminLocationService>? = null

        /**
         * Refreshes the ongoing foreground notification if [AdminLocationService] is active.
         */
        internal fun refreshNotificationIfRunning() {
            val service = activeService?.get() ?: return
            try {
                NotificationManagerCompat.from(service).notify(NOTIFICATION_ID, service.notification())
            } catch (_: SecurityException) {
                // Notification permission was revoked while the service was running.
            }
        }
        private const val PREFERENCES = "olive_admin_location"
        private const val KEY_ACTIVE = "active"
        private const val KEY_UID = "uid"
        private const val KEY_NAME = "name"
        private const val EXTRA_UID = "uid"
        private const val EXTRA_NAME = "name"
        private const val ACTION_STOP = "com.olive.app.location.STOP_ADMIN_LOCATION"
        private const val ADMIN_LOCATION_PATH = "adminLiveLocations"
        private const val NOTIFICATION_ID = 4103
        private const val SAMPLE_MILLIS = 1_000L
        private const val MIN_SAMPLE_MILLIS = 1_000L
        private const val MAX_DELAY_MILLIS = 1_500L
        private const val MOVING_UPLOAD_MILLIS = 1_000L
        private const val IMMEDIATE_UPLOAD_DISTANCE_METERS = 15f
        private const val STATIONARY_UPLOAD_MILLIS = 60_000L

        /** Name last used for this account's feed, for a start that has no open screen. */
        internal fun savedName(context: Context, uid: String): String {
            val saved = context.getSharedPreferences(PREFERENCES, MODE_PRIVATE)
            return if (saved.getString(KEY_UID, null) == uid) saved.getString(KEY_NAME, null).orEmpty() else ""
        }

        /**
         * Starts or refreshes tracking for the currently signed in user account.
         *
         * @param context Context used to read preferences and start the service.
         * @param uid Firebase UID of the account whose location is tracked.
         * @param name Name shown to staff and admins for this location feed.
         * @param emergency True when the person has just asked for help, which needs no consent.
         */
        fun start(context: Context, uid: String, name: String, emergency: Boolean = false) {
            if (emergency && uid.isNotBlank()) StaffLocationSharing.emergencyPressed(context, uid)
            // Reject before requesting a foreground service. Stopping an unpromoted request can
            // cause ForegroundServiceDidNotStartInTimeException on newer Android versions.
            if (uid.isBlank()) return
            val state = StaffLocationSharing.state(context, uid)
            if (!state.mayTrack || !canStart(context, state.emergency)) return
            context.getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit {
                putString(KEY_UID, uid)
                putString(KEY_NAME, name)
            }
            ContextCompat.startForegroundService(
                context,
                Intent(context, AdminLocationService::class.java)
                    .putExtra(EXTRA_UID, uid)
                    .putExtra(EXTRA_NAME, name),
            )
        }

        /**
         * Checks whether the caller can start.
         *
         * @param context Context used to check location permissions.
         * @param emergency During an SOS location while the app is in use is enough, because it starts from an open app.
         * @return True when can start.
         */
        internal fun canStart(context: Context, emergency: Boolean = false): Boolean {
            val foreground = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
            val background = Build.VERSION.SDK_INT < 29 || ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_BACKGROUND_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
            return foreground && (background || emergency)
        }

        /**
         * Continues a feed that was running, if the person's choice and Android still allow it.
         *
         * @param inBackground True when no screen is open, as after a restart. Android then needs "Allow all the
         * time", also during an SOS.
         */
        internal fun resume(context: Context, inBackground: Boolean = false) {
            if (!active(context)) return
            val uid = context.getSharedPreferences(PREFERENCES, MODE_PRIVATE).getString(KEY_UID, null) ?: return
            val state = StaffLocationSharing.state(context, uid)
            if (!state.mayTrack || !canStart(context, state.emergency)) return
            // The account can have left this phone without the usual sign-out.
            if (inBackground && (StaffLocationSharing.signedInUid() != uid || !AlwaysLocationSharing.mayStart(context, true))) return
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, AdminLocationService::class.java))
            }
        }

        /**
         * Stops the admin location feed when the user signs out of this phone.
         *
         * @param context Context used to send the stop command to the service.
         */
        fun stop(context: Context) {
            context.startService(
                Intent(context, AdminLocationService::class.java).setAction(ACTION_STOP)
            )
        }

        /**
         * Returns true when this phone has a user location feed to restore.
         *
         * @param context Context used to read the saved tracking state.
         */
        fun active(context: Context) = context.getSharedPreferences(PREFERENCES, MODE_PRIVATE)
            .getBoolean(KEY_ACTIVE, false)
    }
}

// Users and approved supporters, stores live location key state.

/** Keeps an active location-session key encrypted by Android Keystore across service restarts. */
internal class LiveLocationKeyStore(context: Context) {
    private val vault = EncryptedVault(context.applicationContext, "live-location")

    /**
     * Saves the live location encryption key in protected local storage.
     *
     * @param ownerUid Firebase UID of the account that owns the key.
     * @param key Session key to save for this account.
     */
    fun save(ownerUid: String, key: SecretKey) =
        vault.update { it.put(ownerUid, EncryptionUtils.encodeKeyToString(key)) }

    /**
     * Loads the live location encryption key from protected local storage.
     *
     * @param ownerUid Firebase UID of the account whose key is loaded.
     */
    fun load(ownerUid: String): SecretKey? =
        vault.read().optString(ownerUid).takeIf(String::isNotBlank)
            ?.let(EncryptionUtils::decodeStringToKey)

    /**
     * Live location key store. Removes the selected item.
     *
     * @param ownerUid Firebase UID of the account whose key is removed.
     */
    fun remove(ownerUid: String) = vault.update { it.remove(ownerUid) }
}

internal object LiveLocationState {
    private val mutable = MutableStateFlow<MapLocationPoint?>(null)
    val current = mutable.asStateFlow()
    /**
     * Updates the visible live-sharing status, active coordinate, and recent trail points.
     *
     * @param value Latest [MapLocationPoint] fix, or `null` to clear active sharing state.
     * @param appendTrail Whether to append [value] onto the bounded trail history for this user.
     */
    internal fun update(value: MapLocationPoint?, appendTrail: Boolean = true) {
        if (value == null) {
            mutable.value = null
            return
        }
        val cutoff = value.updatedAt - TRAIL_WINDOW_MILLIS
        val prior = mutable.value?.takeIf { it.uid == value.uid }?.trail.orEmpty()
            .filter { it.updatedAt >= cutoff }
        val nextTrail = if (!appendTrail && prior.isNotEmpty()) {
            prior.takeLast(MAX_TRAIL_POINTS)
        } else {
            val next = LocationTrailPoint(value.latitude, value.longitude, value.updatedAt)
            (prior + next).distinctBy { it.updatedAt }.takeLast(MAX_TRAIL_POINTS)
        }
        mutable.value = value.copy(trail = nextTrail)
    }

    private const val TRAIL_WINDOW_MILLIS = 30 * 60_000L
    private const val MAX_TRAIL_POINTS = 1_000
}

/**
 * One saved share.
 *
 * @param expiresAt When it ends on this phone's clock.
 * @param serverExpiresAt The same moment on the server's clock. It also names the share.
 */
internal data class LiveLocationSession(
    val ownerUid: String, val name: String, val contacts: Set<String>, val expiresAt: Long, val serverExpiresAt: Long,
) {
    /** False once either clock has passed the end, so changing the phone's clock cannot extend a share. */
    fun running() = expiresAt > System.currentTimeMillis() && serverExpiresAt > ServerClock.now()
}

/** Persists and controls a live location session independently from the tracking service lifecycle. */
internal object LiveLocationController {
    private const val PREFS = "olive_location_sharing"

    /**
     * Returns true while the current live location session has not expired.
     *
     * @param context Context used to read the saved session state.
     * @return True when active.
     */
    fun active(context: Context): Boolean {
        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return preferences.getBoolean(
            "live_active",
            false
        ) && expiresAt(context) > System.currentTimeMillis()
    }

    /** Reads the saved share, also when its time is already over. */
    fun saved(context: Context): LiveLocationSession? {
        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val owner = preferences.getString("live_owner_uid", null)?.takeIf(String::isNotBlank)
        if (owner == null || !preferences.getBoolean("live_active", false)) return null
        val end = expiresAt(context)
        // A share started before an app update has no server time yet. It is saved once, because it names the share.
        val serverEnd = preferences.getLong("live_server_expires_at", 0L).takeIf { it > 0L }
            ?: (end + ServerClock.offsetMillis).also { preferences.edit { putLong("live_server_expires_at", it) } }
        return LiveLocationSession(
            owner, preferences.getString("live_owner_name", null).orEmpty(), selected(context).toSet(), end, serverEnd,
        )
    }

    /** True while this exact share is the saved one. */
    fun isCurrent(context: Context, session: LiveLocationSession): Boolean =
        saved(context)?.let { it.ownerUid == session.ownerUid && it.serverExpiresAt == session.serverExpiresAt } == true

    /**
     * Reads the saved contact IDs that may receive this user's live location.
     *
     * @param context Context used to read the saved contact list.
     */
    fun selected(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getStringSet("live_contacts", emptySet()).orEmpty()

    /**
     * Calculates when the current live location sharing session must stop.
     *
     * @param context Context used to read the saved expiry time.
     */
    fun expiresAt(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getLong("live_expires_at", 0L)

    /**
     * Starts live location for the chosen duration and stores when it must stop.
     *
     * @param context Context used to save the session and start the service.
     * @param uid Firebase UID of the account sharing its location.
     * @param name Name shared with contacts for this session.
     * @param key Session key used to encrypt location updates.
     * @param serverExpiresAt End of the share in the server's time, as returned when it was opened there.
     */
    @Synchronized
    fun start(
        context: Context,
        uid: String,
        name: String,
        contactUids: Set<String>,
        expiresAt: Long,
        key: SecretKey,
        serverExpiresAt: Long = expiresAt + ServerClock.offsetMillis,
    ) {
        require(contactUids.isNotEmpty() && uid !in contactUids)
        require(expiresAt > System.currentTimeMillis())
        LiveLocationKeyStore(context).save(uid, key)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putBoolean("live_active", true).putString("live_owner_uid", uid)
                .putString("live_owner_name", name)
                .putStringSet("live_contacts", contactUids).putLong("live_expires_at", expiresAt)
                .putLong("live_server_expires_at", serverExpiresAt)
        }
        LiveLocationCleanup.remember(context, uid, serverExpiresAt)
        LiveLocationCleanup.started(uid)
        val intent = Intent(context, LiveLocationService::class.java)
            .putExtra(LiveLocationService.RESET_TRAIL, true)
        ContextCompat.startForegroundService(context, intent)
    }

    /**
     * Stops live sharing and removes it from the server.
     *
     * @param context Context used to clear the saved state and send the stop command.
     * @param uid Account whose share stops. It is needed for a share that is still starting and not saved yet.
     */
    fun stop(context: Context, uid: String? = null) {
        // The share ends here. Android may refuse the command below while the app is in the background.
        retire(context, uid)
        // A service that is only about to start finds nothing saved and ends by itself.
        if (LiveLocationService.isRunning()) runCatching {
            context.startService(
                Intent(context, LiveLocationService::class.java).setAction(LiveLocationService.STOP)
            )
        }
    }

    /**
     * Closes a saved share whose time is over. Contacts keep the last place, so nothing is removed from the server.
     */
    @Synchronized
    fun expire(context: Context) {
        val saved = saved(context)?.takeUnless { it.running() } ?: return
        LiveLocationCleanup.retain(context, saved.ownerUid, saved.serverExpiresAt)
        clear(context)
        runCatching { LiveLocationKeyStore(context).remove(saved.ownerUid) }
    }

    /** Takes one contact out of the running share. The share stops when nobody else is left. */
    @Synchronized
    fun leave(context: Context, uid: String, contact: String) {
        val saved = saved(context)?.takeIf { it.ownerUid == uid && contact in it.contacts } ?: return
        if (saved.contacts.size == 1) stop(context, uid)
        else context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit(commit = true) {
            putStringSet("live_contacts", saved.contacts - contact)
        }.also { LiveLocationCleanup.contactsChanged() }
    }

    private fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putBoolean("live_active", false).remove("live_owner_uid").remove("live_owner_name")
                .remove("live_contacts").remove("live_expires_at").remove("live_server_expires_at")
        }
        LiveLocationState.update(null)
    }

    /**
     * Forgets the saved share and removes it from the server. Uploads hold the same lock, so none can follow.
     */
    @Synchronized
    fun retire(context: Context, uid: String? = null) {
        val saved = saved(context)
        val owner = uid ?: saved?.ownerUid
        if (saved == null || saved.ownerUid == owner) {
            // Noted before the saved share is cleared, so a crash in between cannot lose the removal.
            saved?.let { LiveLocationCleanup.remember(context, it.ownerUid, it.serverExpiresAt) }
            clear(context)
        }
        owner ?: return
        // A stop after the time ran out also removes the last place.
        LiveLocationCleanup.release(context, owner)
        LiveLocationCleanup.revoke(context, owner)
        if (saved?.ownerUid == owner) runCatching { LiveLocationKeyStore(context).remove(owner) }
    }
}
