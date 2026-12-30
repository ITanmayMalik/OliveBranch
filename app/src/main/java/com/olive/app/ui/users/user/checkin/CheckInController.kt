// Runs the check-in page: locks the messages on this phone, asks the server to act and says plainly what happened.
package com.olive.app.ui.users.user.checkin

import android.content.Context
import android.net.ConnectivityManager
import android.text.format.DateUtils
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olive.app.R
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.checkin.CHECK_IN_EXTRA_MINUTES
import com.olive.app.data.checkin.CHECK_IN_MAX_MINUTES
import com.olive.app.data.checkin.CheckIn
import com.olive.app.data.checkin.CheckInGateway
import com.olive.app.data.checkin.CheckInRecipient
import com.olive.app.data.checkin.CheckInReminders
import com.olive.app.data.checkin.CheckInResult
import com.olive.app.data.checkin.CheckInState
import com.olive.app.data.checkin.CheckInStore
import com.olive.app.data.checkin.CheckInWorker
import com.olive.app.data.checkin.checkInReason
import com.olive.app.data.checkin.defaultCheckInGateway
import com.olive.app.data.checkin.isCheckInRefusal
import com.olive.app.data.errors.withReason
import com.olive.app.data.location.DeviceLocation
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.Friend
import com.olive.app.security.EncryptionUtils
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.user.location.LocationMapConfiguration
import java.util.Locale
import java.util.UUID
import javax.crypto.SecretKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** What the person chose on the page. */
internal data class CheckInRequest(
    val minutes: Int,
    val people: List<Friend>,
    val note: String,
    val place: Boolean,
    val liveMap: Boolean,
)

/** Someone who can be chosen. A chat without messages has no lasting key, so nothing can be locked for it yet. */
internal data class CheckInPerson(val friend: Friend, val chat: ChatConversation?) {
    val ready get() = chat != null && chat.lastMessageId.isNotBlank()
}

internal fun checkInPeople(friends: List<Friend>, chats: List<ChatConversation>): List<CheckInPerson> = friends.map { friend ->
    CheckInPerson(friend, chats.firstOrNull { it.type == "DIRECT" && friend.uid in it.participantIds })
}.sortedWith(compareByDescending<CheckInPerson> { it.ready }.thenBy { it.friend.username.lowercase() })

internal class CheckInController(
    private val session: SessionViewModel,
    private val context: Context,
    private val gateway: CheckInGateway = defaultCheckInGateway(),
) {
    var current by mutableStateOf<CheckIn?>(null)
        private set
    var loaded by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>(null)
        private set

    /** Whether each checked person can be notified. A null value means that it could not be checked. */
    private val reachable = mutableStateMapOf<String, Boolean?>()
    val reach: Map<String, Boolean?> get() = reachable

    private val runtime get() = session.runtime
    private val uid get() = runtime.enrollment?.uid
    private var listener: AutoCloseable? = null
    private var placeRefreshedFor: String? = null

    fun observe() {
        val owner = uid ?: return
        listener?.close()
        listener = gateway.observe(owner, onChange = { value, cached ->
            // An empty offline copy means "unknown", never "no timer".
            if (value != null || !cached) {
                loaded = true
                current = value
                value?.let { CheckInReminders.settle(context, owner, it) }
                if (value?.state == CheckInState.ACTIVE) refreshPlace(value)
            }
        }, onError = { problem = context.withReason(R.string.fb_checkin_error_load, checkInReason(it)) })
    }

    fun stopObserving() {
        listener?.close()
        listener = null
    }

    /** Asks at the moment someone is chosen, because this can change at any time. */
    fun checkReach(person: String) {
        reachable.remove(person)
        runtime.scope.launch {
            reachable[person] = try {
                gateway.canReach(listOf(person))[person]
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
    }

    fun start(request: CheckInRequest, askForLocation: suspend () -> Boolean) = launchOnce { owner ->
        if (context.getSystemService(ConnectivityManager::class.java)?.activeNetwork == null) {
            problem = context.withReason(R.string.fb_checkin_error_start, R.string.error_reason_offline)
            return@launchOnce
        }
        val id = UUID.randomUUID().toString()
        val people = try {
            val place = if (request.place) placeText(askForLocation) ?: return@launchOnce else null
            lockMessages(request, place)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            problem = context.withReason(R.string.fb_checkin_error_prepare, checkInReason(error))
            return@launchOnce
        }
        try {
            val result = gateway.start(id, request.minutes, people)
            CheckInReminders.settle(context, owner, result, sharesLocation = false)
            placeRefreshedFor = id
            loaded = true
            current = result
            if (request.liveMap) shareLiveMap(owner, result, request, askForLocation)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            problem = if (isCheckInRefusal(error)) context.withReason(R.string.fb_checkin_error_start, checkInReason(error))
            else {
                // The server may have it although no answer came back, so it is cancelled until that is certain.
                CheckInWorker.end(context, owner, id, CheckInState.CANCELLED, silent = true)
                context.getString(
                    R.string.fb_checkin_error_unconfirmed, clock(System.currentTimeMillis() + request.minutes * MINUTE),
                )
            }
        }
    }

    fun end(timer: CheckIn, outcome: CheckInState) = launchOnce { owner ->
        try {
            val result = gateway.end(timer.id, outcome)
            CheckInReminders.settle(context, owner, result)
            current = result
            if (result.state == CheckInState.OK) message = context.getString(R.string.fb_checkin_done_ok)
            if (result.state == CheckInState.CANCELLED) message = context.getString(R.string.fb_checkin_done_cancelled)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            problem = if (isCheckInRefusal(error)) context.withReason(R.string.fb_checkin_error_end, checkInReason(error))
            else {
                CheckInWorker.end(context, owner, timer.id, outcome)
                context.getString(R.string.fb_checkin_error_end_offline, clock(timer.dueAt))
            }
        }
    }

    fun extend(timer: CheckIn) = launchOnce { owner ->
        try {
            val result = gateway.extend(timer.id, CHECK_IN_EXTRA_MINUTES, timer.dueAt)
            CheckInReminders.settle(context, owner, result)
            current = result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            problem = context.withReason(R.string.fb_checkin_error_extend, checkInReason(error))
        }
    }

    /** Sends an ordinary chat message after the alert went out, so nobody keeps worrying. */
    fun tellEveryoneOk(timer: CheckIn) = launchOnce { owner ->
        val chat = runtime.secureChatRepository ?: return@launchOnce
        val text = context.getString(R.string.fb_checkin_message_ok)
        val failed = timer.inChat.filter { person ->
            try {
                val conversation = checkNotNull(chatWith(person)) { "Chat unavailable" }
                chat.send(conversation.id, AccountIdentity(owner, session.coverUsername), text, runtime.secureSharing.roomKey(conversation))
                false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                true
            }
        }
        if (failed.isEmpty()) {
            CheckInStore.markSeen(context, timer.id)
            message = context.getString(R.string.fb_checkin_ok_sent)
        } else problem = context.getString(R.string.fb_checkin_error_ok_message, names(failed))
    }

    fun close(timer: CheckIn) = CheckInStore.markSeen(context, timer.id)

    fun names(uids: List<String>): String = uids.joinToString(", ") { person ->
        session.messages.friends.firstOrNull { it.uid == person }?.username
            ?: context.getString(R.string.fb_checkin_removed_person)
    }

    /** The names of the people behind each result. */
    fun outcomes(timer: CheckIn): Map<CheckInResult, String> =
        timer.outcomes.entries.groupBy({ it.value }, { it.key }).mapValues { names(it.value) }

    /** Clock time, with the weekday when it is not today. */
    fun clock(time: Long): String = DateUtils.formatDateTime(
        context, time,
        DateUtils.FORMAT_SHOW_TIME or if (DateUtils.isToday(time)) 0 else DateUtils.FORMAT_SHOW_WEEKDAY,
    )

    /** One request at a time. It belongs to the session, so leaving the page or Quick Exit does not stop it. */
    private fun launchOnce(action: suspend (String) -> Unit) {
        val owner = uid ?: return
        if (busy) return
        busy = true
        problem = null
        message = null
        runtime.scope.launch {
            try { action(owner) } finally { busy = false }
        }
    }

    private fun chatWith(person: String) =
        session.messages.conversations.firstOrNull { it.type == "DIRECT" && person in it.participantIds }

    private suspend fun keyFor(person: String): Pair<ChatConversation, SecretKey> {
        val conversation = checkNotNull(chatWith(person)) { "Chat unavailable" }
        return conversation to runtime.secureSharing.roomKey(conversation)
    }

    private suspend fun lockMessages(request: CheckInRequest, place: String?): List<CheckInRecipient> {
        val note = request.note.trim()
        val alert = context.getString(R.string.fb_checkin_message_alert) + if (note.isEmpty()) "" else "\n\n$note"
        return coroutineScope {
            request.people.map { friend ->
                async {
                    val (conversation, key) = keyFor(friend.uid)
                    CheckInRecipient(
                        friend.uid, conversation.id, EncryptionUtils.encryptText(alert, key),
                        place?.let { EncryptionUtils.encryptText(it, key) },
                    )
                }
            }.awaitAll()
        }
    }

    /** The last known place as a message, or null after setting the exact problem. */
    private suspend fun placeText(askForLocation: suspend () -> Boolean): String? {
        if (!askForLocation()) {
            problem = context.getString(R.string.fb_checkin_error_place_permission)
            return null
        }
        return currentPlace().also { if (it == null) problem = context.getString(R.string.fb_checkin_error_place) }
    }

    private suspend fun currentPlace(): String? = DeviceLocation.currentCoordinates(context)?.let {
        val link = String.format(Locale.US, "https://www.google.com/maps?q=%.6f,%.6f", it.latitude, it.longitude)
        context.getString(R.string.fb_checkin_message_place, clock(it.timestamp), link)
    }

    /** Opening the page replaces the locked place once with a newer one. A failure keeps the earlier place. */
    private fun refreshPlace(timer: CheckIn) {
        if (placeRefreshedFor == timer.id) return
        placeRefreshedFor = timer.id
        runtime.scope.launch {
            try {
                val place = currentPlace() ?: return@launch
                gateway.updatePlaces(timer.id, timer.recipients.associateWith { EncryptionUtils.encryptText(place, keyFor(it).second) })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                placeRefreshedFor = null
            }
        }
    }

    /** Live sharing outlasts the timer by an hour, because that is when people would need it. */
    private fun shareLiveMap(owner: String, timer: CheckIn, request: CheckInRequest, askForLocation: suspend () -> Boolean) {
        val profile = session.profile ?: return
        val configuration = LocationMapConfiguration(
            AccountIdentity(owner, session.coverUsername), profile, request.people, session.localMode,
            context.getString(R.string.you), context.getString(R.string.your_saved_location),
        )
        val minutes = (request.minutes + EXTRA_MAP_MINUTES).coerceAtMost(CHECK_IN_MAX_MINUTES)
        session.locationMap.startSharingWith(
            configuration, request.people, minutes * MINUTE, askForLocation,
            context.getString(R.string.location_permission_required), context.getString(R.string.location_start_failed),
            onError = { problem = context.getString(R.string.fb_checkin_error_live, it) },
            onStarted = {
                val saved = CheckInStore.saved(context)
                // The person may already have checked in while the map was starting.
                if (saved?.id == timer.id) CheckInStore.save(context, saved.copy(sharesLocation = true))
                else session.locationMap.stopSharing()
            },
        )
    }

    private companion object {
        const val MINUTE = 60_000L
        const val EXTRA_MAP_MINUTES = 60
    }
}
