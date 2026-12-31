// Location sharing for one contact at a time, without an end or for a time that this contact asked for.
package com.olive.app.location

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.google.firebase.firestore.FirebaseFirestore
import com.olive.app.data.location.LocationDatabase
import com.olive.app.data.location.ServerClock
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.SecretKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One contact on the server who gets the location on their own, as the owner sees it.
 *
 * @param shareId Names this share, so an old removal can never end a newer one.
 * @param updatedAt When the last place was measured, on the server's clock. Zero before the first place.
 * @param expiresAt When it ends on the server's clock. Zero for a share without an end.
 */
internal data class AlwaysShareRow(
    val contactUid: String, val shareId: String, val updatedAt: Long, val expiresAt: Long = 0L,
)

/** A share that was just put on the server: the key for its places, and its end or zero. */
internal class OpenedShare(val key: SecretKey, val expiresAt: Long = 0L)

/** What is true for one contact right now. */
internal enum class AlwaysStatus {
    /** Places are arriving. */
    ON,

    /** This phone follows its location, but nothing has arrived lately. */
    SILENT,

    /** Turned on, but this phone does not follow its location now. */
    PAUSED,

    /** Started on another phone, or before the app was installed again. The last place is still readable. */
    ELSEWHERE,

    /** The time ran out. The last place stays readable until the person removes it or shares again. */
    ENDED,

    /** Turned off here, but the server has not confirmed the removal yet. */
    REMOVING,
}

/** @param until When it ends or ended on the server's clock. Zero for a share without an end. */
internal data class AlwaysShare(
    val contactUid: String, val status: AlwaysStatus, val updatedAt: Long, val shareId: String, val until: Long = 0L,
)

/**
 * Every contact has an own place on the server with an own key. Taking that place away ends the share for this
 * contact alone, and the server keeps only one position for it, never a trail.
 */
internal object AlwaysLocationSharing {
    const val PATH = "liveLocationAlways"
    private const val PREFS = "olive_location_sharing"
    private const val OPEN_TIMEOUT_MILLIS = 15_000L

    /** The slowest upload is every three minutes, so more silence than this means that something is wrong. */
    const val SILENCE_MILLIS = 5 * 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val revision = MutableStateFlow(0)

    /** Counts sign-outs, so a contact who is still being turned on is not left on after one. */
    private val signOuts = AtomicInteger()

    /** Changes each time a contact is turned on or off, or a removal is confirmed. */
    val changes = revision.asStateFlow()

    /** The contacts who are turned on here, each with the id of the share. */
    fun on(context: Context, uid: String): Map<String, String> = read(context, "always_on_$uid").toMap()

    /** The ends of the shares that have one, by the id of the share. */
    fun ends(context: Context, uid: String): Map<String, Long> =
        read(context, "always_ends_$uid").associate { (id, end) -> id to (end.toLongOrNull() ?: 0L) }

    private fun running(context: Context, uid: String, id: String) =
        ends(context, uid)[id].let { it == null || it > ServerClock.now() }

    /** The next moment when a contact stops getting new places, or zero. */
    fun nextEnd(context: Context, uid: String): Long {
        val on = on(context, uid).values
        return ends(context, uid).filterKeys { it in on }.values.filter { it > ServerClock.now() }.minOrNull() ?: 0L
    }

    /** The contacts who are turned off here but may still see the last place. */
    fun removing(context: Context, uid: String): Set<String> =
        read(context, "always_off_$uid").mapTo(mutableSetOf()) { it.first } + dropped(context, uid)

    /** The name that contacts see. */
    fun name(context: Context, uid: String): String = preferences(context).getString("always_name_$uid", null).orEmpty()

    /** The shares this phone must serve now, only for the account that is signed in. */
    fun grants(context: Context): Map<String, Pair<String, SecretKey>> {
        val uid = owner() ?: return emptyMap()
        val on = on(context, uid).filterValues { running(context, uid, it) }
        if (on.isEmpty()) return emptyMap()
        val keys = LiveLocationKeyStore(context)
        return on.mapNotNull { (contact, id) -> keys.load(keyName(uid, contact))?.let { contact to (id to it) } }.toMap()
    }

    fun owner(): String? = runCatching { LiveLocationCleanup.signedInUid() }.getOrNull()

    fun isOn(context: Context, uid: String, contact: String, id: String) = on(context, uid)[contact] == id

    /** True while new places of this share may still be sent. */
    fun maySend(context: Context, uid: String, contact: String, id: String) =
        isOn(context, uid, contact, id) && running(context, uid, id)

    /**
     * Turns sharing on for one contact.
     *
     * @param replace False keeps a share with this contact that is already running, so a time never shortens it.
     * @param write Puts the empty share with the given id on the server.
     */
    suspend fun start(
        context: Context, uid: String, name: String, contact: String, replace: Boolean = true,
        write: suspend (String) -> OpenedShare,
    ) {
        require(contact.isNotBlank() && contact != uid)
        try {
            open(context, uid, name, contact, replace, write)
        } catch (failure: Throwable) {
            // The server may have the empty share although no answer came back.
            LiveLocationCleanup.retry(context, uid)
            throw failure
        }
        ContextCompat.startForegroundService(
            context, Intent(context, LiveLocationService::class.java).putExtra(LiveLocationService.SEND_NOW, true),
        )
    }

    private suspend fun open(
        context: Context, uid: String, name: String, contact: String, replace: Boolean, write: suspend (String) -> OpenedShare,
    ) =
        LiveLocationCleanup.exclusive {
            if (!replace && on(context, uid)[contact]?.let { running(context, uid, it) } == true) return@exclusive
            val id = UUID.randomUUID().toString()
            val signOutsBefore = signOuts.get()
            // Noted as something to remove first, so a crash in between can never leave an unknown share behind.
            change(context) { save(it, "always_off_$uid", read(context, "always_off_$uid") + (contact to id)) }
            val opened = withTimeoutOrNull(OPEN_TIMEOUT_MILLIS) { write(id) } ?: throw IOException("Live location is unavailable")
            if (signOuts.get() != signOutsBefore) throw IOException("Signed out while starting")
            LiveLocationKeyStore(context).save(keyName(uid, contact), opened.key)
            change(context) {
                it.putString("always_name_$uid", name)
                val replaced = on(context, uid)[contact]
                val ends = read(context, "always_ends_$uid").filterTo(mutableSetOf()) { end -> end.first != replaced }
                if (opened.expiresAt > 0L) ends += id to opened.expiresAt.toString()
                save(it, "always_ends_$uid", ends)
                save(it, "always_on_$uid", (on(context, uid) + (contact to id)).toList().toSet())
                // The new share replaced everything this contact had before.
                save(it, "always_off_$uid", read(context, "always_off_$uid").filterTo(mutableSetOf()) { off -> off.first != contact })
                it.putStringSet("always_drop_$uid", dropped(context, uid) - contact)
            }
        }

    /** Turns sharing off for one contact, also a timed share or a kept last place that this contact can read. */
    fun stop(context: Context, uid: String, contact: String, shareId: String) {
        forget(context, uid, contact, setOf(contact to shareId), drop = true)
        LiveLocationController.leave(context, uid, contact)
        refreshService(context)
        LiveLocationCleanup.retry(context, uid)
    }

    /** Takes away a share that ended before it had a place. There is nothing that the person needs to know or remove. */
    fun discard(context: Context, uid: String, contact: String, shareId: String) {
        forget(context, uid, contact, setOf(contact to shareId), drop = false)
        LiveLocationCleanup.retry(context, uid)
    }

    /** Turns sharing off for everyone, for signing out. */
    fun stopAll(context: Context, uid: String) {
        signOuts.incrementAndGet()
        val on = on(context, uid)
        if (on.isEmpty()) return
        on.forEach { (contact, id) -> forget(context, uid, contact, setOf(contact to id), drop = false) }
        refreshService(context)
        LiveLocationCleanup.retry(context, uid)
    }

    /** Uploads hold the same lock, so none can follow. */
    private fun forget(context: Context, uid: String, contact: String, off: Set<Pair<String, String>>, drop: Boolean) =
        synchronized(LiveLocationController) {
            change(context) {
                val current = on(context, uid)
                val known = current[contact]?.let { id -> setOf(contact to id) }.orEmpty()
                if (off.isNotEmpty()) save(it, "always_off_$uid", read(context, "always_off_$uid") + off + known)
                save(it, "always_on_$uid", (current - contact).toList().toSet())
                save(it, "always_ends_$uid", read(context, "always_ends_$uid").filterTo(mutableSetOf()) { end -> end.first != current[contact] })
                if (drop) it.putStringSet("always_drop_$uid", dropped(context, uid) + contact)
            }
            runCatching { LiveLocationKeyStore(context).remove(keyName(uid, contact)) }
        }

    private fun refreshService(context: Context) {
        // The service stops by itself when nobody is left.
        if (LiveLocationService.isRunning()) runCatching {
            context.startService(Intent(context, LiveLocationService::class.java))
        }
    }

    /** A new timed share was opened, so its contacts are the ones the person has just chosen. */
    fun timedShareOpened(context: Context, uid: String) {
        if (dropped(context, uid).isNotEmpty()) change(context) { it.remove("always_drop_$uid") }
    }

    fun needed(context: Context, uid: String) =
        read(context, "always_off_$uid").isNotEmpty() || dropped(context, uid).isNotEmpty()

    /** Removes what was turned off. The caller holds the clean-up lock and has checked who is signed in. */
    suspend fun clean(context: Context, uid: String) {
        val contacts = LocationDatabase.instance().reference.child(PATH).child(uid)
        for (entry in read(context, "always_off_$uid")) {
            val (contact, id) = entry
            val share = contacts.child(contact)
            // Another id means that it was turned on again on another phone.
            if (share.get().await().child("shareId").value == id) share.removeValue().await()
            change(context) { save(it, "always_off_$uid", read(context, "always_off_$uid") - entry) }
        }
        for (contact in dropped(context, uid)) {
            dropFromTimedShare(context, uid, contact)
            change(context) { it.putStringSet("always_drop_$uid", dropped(context, uid) - contact) }
        }
    }

    private suspend fun dropFromTimedShare(context: Context, uid: String, contact: String) {
        val root = LocationDatabase.instance().reference
        ServerClock.watch(LocationDatabase.instance())
        val location = root.child("liveLocations").child(uid).get().await()
        val readers = (location.child("authorized").value as? Map<*, *>).orEmpty().keys
        if (contact in readers) {
            if (readers.size == 1) {
                root.updateChildren(mapOf<String, Any?>("liveLocations/$uid" to null, "liveLocationTrails/$uid" to null)).await()
            } else {
                val changes = mutableMapOf<String, Any?>("liveLocations/$uid/authorized/$contact" to null)
                val end = (location.child("expiresAt").value as? Number)?.toLong()
                // The server accepts a change after the end only when the share is also marked as ended.
                if (end != null && end <= ServerClock.now()) changes["liveLocations/$uid/active"] = false
                root.updateChildren(changes).await()
            }
        }
        FirebaseFirestore.getInstance().collection("liveLocationShares").document(uid)
            .collection("recipients").document(contact).delete().await()
        if (contact in readers && readers.size == 1) LiveLocationCleanup.refresh(context, uid)
    }

    /**
     * The server refused a position. If the share is gone or was replaced, it was turned off or on from another phone,
     * so this phone stops as well.
     */
    fun refused(context: Context, uid: String, contact: String, id: String) {
        val application = context.applicationContext
        scope.launch {
            runCatching {
                // The account left this phone without the usual sign-out, so nothing may be followed for it any more.
                if (owner() != uid) return@launch stopAll(application, uid)
                val share = LocationDatabase.instance().reference.child(PATH).child(uid).child(contact).get().await()
                if (share.child("shareId").value == id || !isOn(application, uid, contact, id)) return@launch
                forget(application, uid, contact, emptySet(), drop = false)
                refreshService(application)
            }
        }
    }

    /** Continues after a restart, an update or a stop by Android. Does nothing when Android would refuse it. */
    fun resume(context: Context, inBackground: Boolean) {
        val uid = owner() ?: return
        // An open app continues a timed share on its own, so only a restart in the background is handled here.
        val timed = inBackground && LiveLocationController.saved(context)?.let { it.ownerUid == uid && it.running() } == true
        if (LiveLocationService.isRunning() || !mayStart(context, inBackground)) return
        if (!timed && on(context, uid).values.none { running(context, uid, it) }) return
        runCatching { ContextCompat.startForegroundService(context, Intent(context, LiveLocationService::class.java)) }
    }

    /** Starting while the app is not open needs the location permission "Allow all the time". */
    internal fun mayStart(context: Context, inBackground: Boolean): Boolean {
        fun granted(name: String) = ContextCompat.checkSelfPermission(context, name) == PackageManager.PERMISSION_GRANTED
        return (granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)) &&
            (!inBackground || Build.VERSION.SDK_INT < 29 || granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
    }

    /**
     * Works out what to show. It never says that sharing is on unless the server has a recent place.
     *
     * @param rows What the server has, or null while that is not known.
     * @param following Whether this phone follows its location now.
     * @param now The server's time.
     * @param ends The ends that this phone knows, by the id of the share.
     */
    fun describe(
        on: Map<String, String>, removing: Set<String>, rows: List<AlwaysShareRow>?, following: Boolean, now: Long,
        ends: Map<String, Long> = emptyMap(),
    ): List<AlwaysShare> {
        val server = rows.orEmpty().associateBy { it.contactUid }
        return (on.keys + removing + server.keys).sorted().map { contact ->
            val row = server[contact]
            val id = on[contact]
            val last = row?.updatedAt ?: 0L
            val until = if (id != null) ends[id] ?: 0L else row?.expiresAt ?: 0L
            val status = when {
                id == null && contact in removing -> AlwaysStatus.REMOVING
                until in 1..now -> AlwaysStatus.ENDED
                id == null -> AlwaysStatus.ELSEWHERE
                !following -> AlwaysStatus.PAUSED
                row?.shareId == id && now - last < SILENCE_MILLIS -> AlwaysStatus.ON
                else -> AlwaysStatus.SILENT
            }
            AlwaysShare(contact, status, last, id ?: row?.shareId.orEmpty(), until)
        }
    }

    private fun keyName(uid: String, contact: String) = "always/$uid/$contact"

    private fun preferences(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun dropped(context: Context, uid: String) =
        preferences(context).getStringSet("always_drop_$uid", emptySet()).orEmpty().toSet()

    private fun read(context: Context, name: String): Set<Pair<String, String>> =
        preferences(context).getStringSet(name, emptySet()).orEmpty()
            .mapTo(mutableSetOf()) { it.substringBefore('/') to it.substringAfter('/') }

    private fun save(editor: SharedPreferences.Editor, name: String, entries: Set<Pair<String, String>>) {
        if (entries.isEmpty()) editor.remove(name)
        else editor.putStringSet(name, entries.mapTo(mutableSetOf()) { "${it.first}/${it.second}" })
    }

    /** Saved at once, because the app can be closed at any moment. */
    @Synchronized
    private fun change(context: Context, write: (SharedPreferences.Editor) -> Unit) {
        preferences(context).edit(commit = true) { write(this) }
        revision.update { it + 1 }
    }
}

/**
 * Continues what was running after the phone restarts or the app is updated: live sharing with contacts and the
 * feed for staff, also during an SOS. Anything that was stopped is no longer saved, so it stays stopped.
 */
class LiveLocationRestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        AlwaysLocationSharing.resume(context, inBackground = true)
        AdminLocationService.resume(context, inBackground = true)
    }
}
