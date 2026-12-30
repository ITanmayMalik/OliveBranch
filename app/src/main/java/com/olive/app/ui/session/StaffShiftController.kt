// Staff shifts, and what happens to a chat when its staff member clocks out.
package com.olive.app.ui.session

import com.olive.app.data.errors.errorReasonRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.STAFF_HANDOVER_WAIT
import com.olive.app.data.messaging.StaffShift
import com.olive.app.data.messaging.StaffShiftRefusedException
import com.olive.app.data.messaging.StaffShiftRepository
import com.olive.app.ui.users.shared.navigation.SessionScreen
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal const val CLOCK_OUT_WINDOW_MILLIS = 10 * 60 * 1000L
private const val MAX_SHIFT_MILLIS = 16 * 60 * 60 * 1000L

internal data class StaffShiftUiState(
    val loaded: Boolean = false,
    val available: Boolean = true,
    val shiftEndsAt: Long = 0L,
    val clockedOutAt: Long = 0L,
    val openChats: Int = 0,
    val saving: Boolean = false,
    val error: Int? = null,
    val errorReason: Int? = null,
) {
    /** A shift that ran past its end still counts until the staff member clocks out. */
    val onShift: Boolean get() = shiftEndsAt > 0L && clockedOutAt == 0L

    /**
     * Matches the server's rule so the button is only offered when it can work.
     *
     * @param now Current time in epoch milliseconds.
     * @return True from ten minutes before the shift ends.
     */
    fun canClockOut(now: Long): Boolean = onShift && now >= shiftEndsAt - CLOCK_OUT_WINDOW_MILLIS
}

/** Identifies one clock-out, so a later one in the same chat is treated as new. */
internal data class StaffClockOut(val conversationId: String, val clockedOutAt: Long)

internal data class StaffHandoverUiState(
    val savingConversationId: String? = null,
    val error: Int? = null,
    val errorConversationId: String? = null,
    // Hides the old notice between the server's answer and the updated chat arriving.
    val replaced: StaffClockOut? = null,
)

internal class StaffShiftController(
    private val runtime: SessionRuntime,
    repositoryFactory: () -> StaffShiftRepository = { StaffShiftRepository() },
) {
    private val repository by lazy(repositoryFactory)
    private val uiStateFlow = MutableStateFlow(StaffShiftUiState())
    val uiState: StateFlow<StaffShiftUiState> = uiStateFlow.asStateFlow()
    private val handoverFlow = MutableStateFlow(StaffHandoverUiState())
    val handover: StateFlow<StaffHandoverUiState> = handoverFlow.asStateFlow()
    private var shiftJob: Job? = null
    private var handoverJob: Job? = null
    private var announcing by mutableStateOf<Pair<StaffClockOut, Long>?>(null)

    /**
     * Loads the shift for the signed in staff member. A change that is still saving is left alone.
     */
    fun refresh() {
        if (runtime.state.accountRole != AccountRole.STAFF || uiStateFlow.value.saving) return
        if (runtime.localMode) {
            uiStateFlow.update { it.copy(loaded = true) }
            return
        }
        val message = R.string.err_shift_load
        runShift(saving = false, refused = message, failed = message) { repository.status() }
    }

    /**
     * Starts, resumes, or extends the shift.
     *
     * @param endsAt When the shift ends, in epoch milliseconds. At most 16 hours ahead.
     */
    fun startShift(endsAt: Long) {
        val now = System.currentTimeMillis()
        if (endsAt <= now || endsAt > now + MAX_SHIFT_MILLIS) {
            uiStateFlow.update { it.copy(error = R.string.handover_shift_invalid_end, errorReason = null) }
            return
        }
        changeShift(
            refused = R.string.err_shift_save,
            local = {
                if (it.onShift && it.shiftEndsAt > now && endsAt < it.shiftEndsAt) {
                    it.copy(error = R.string.err_shift_extend_only, errorReason = null)
                } else it.copy(
                    loaded = true, available = true, shiftEndsAt = endsAt, clockedOutAt = 0L,
                    error = null, errorReason = null,
                )
            },
        ) { repository.start(endsAt) }
    }

    /**
     * Clocks out. The server decides whether it is close enough to the end of the shift.
     */
    fun clockOut() = changeShift(
        refused = R.string.handover_clock_out_early,
        local = {
            val now = System.currentTimeMillis()
            if (it.canClockOut(now)) it.copy(available = false, clockedOutAt = now, error = null, errorReason = null)
            else it.copy(error = R.string.handover_clock_out_early, errorReason = null)
        },
    ) { repository.clockOut() }

    /**
     * Runs one shift change unless another is still saving.
     *
     * @param refused Message shown when the server does not allow the change.
     * @param local Equivalent action for the offline test workspace.
     * @param action The change to send.
     */
    private fun changeShift(
        refused: Int,
        local: (StaffShiftUiState) -> StaffShiftUiState,
        action: suspend () -> StaffShift,
    ) {
        if (runtime.state.accountRole != AccountRole.STAFF || uiStateFlow.value.saving) return
        if (runtime.localMode) {
            uiStateFlow.update(local)
            return
        }
        runShift(saving = true, refused = refused, failed = R.string.err_shift_save, action = action)
    }

    /**
     * Applies a server confirmed shift only while the same staff session is active.
     *
     * @param saving Whether to block other changes while this runs.
     * @param refused Message for a server refusal.
     * @param failed Message for any other failure.
     * @param action The request to run.
     */
    private fun runShift(saving: Boolean, refused: Int, failed: Int, action: suspend () -> StaffShift) {
        if (runtime.state.accountRole != AccountRole.STAFF) return
        val actor = runtime.coverAccountId ?: return
        val token = runtime.epoch
        shiftJob?.cancel()
        uiStateFlow.update { it.copy(saving = saving, error = null, errorReason = null) }
        shiftJob = runtime.scope.launch {
            var error: Int? = null
            var reason: Int? = null
            var shift: StaffShift? = null
            try {
                shift = withTimeout(35.seconds) { withContext(Dispatchers.IO) { action() } }
            } catch (timeout: TimeoutCancellationException) {
                error = failed
                reason = errorReasonRes(timeout)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (refusal: StaffShiftRefusedException) {
                error = refusalMessage(refusal) ?: refused
            } catch (failure: Exception) { // Keep the last confirmed shift on screen.
                if (failure.message.orEmpty().startsWith("Some chats were not updated")) error = R.string.err_shift_chats
                else {
                    error = failed
                    reason = errorReasonRes(failure)
                }
            }
            if (runtime.coverAccountId != actor) return@launch
            val confirmed = shift?.takeIf { runtime.epoch == token }
            uiStateFlow.update { current ->
                if (confirmed == null) current.copy(saving = false, error = error, errorReason = reason)
                else StaffShiftUiState(
                    loaded = true,
                    available = confirmed.available,
                    shiftEndsAt = confirmed.shiftEndsAt,
                    clockedOutAt = confirmed.clockedOutAt,
                    openChats = confirmed.openChats,
                )
            }
        }
    }

    /**
     * Records that the ticket owner will wait for the same staff member.
     *
     * @param conversationId Support ticket whose staff member clocked out.
     */
    fun waitForStaff(conversationId: String) = choose(
        conversationId,
        refused = R.string.handover_action_failed,
        action = { repository.waitForStaff(conversationId) },
    )

    /**
     * Asks for a different staff member in the same chat, then gives them the chat's key.
     *
     * @param conversationId Support ticket that needs a new staff member.
     */
    fun requestNewStaff(conversationId: String) = choose(
        conversationId,
        refused = R.string.handover_nobody_available,
        action = {
            // Remembered first, so a new staff member still gets the key if the app closes before the answer.
            setKeyPending(conversationId, true)
            try {
                repository.requestNewStaff(conversationId)
            } catch (refusal: StaffShiftRefusedException) {
                setKeyPending(conversationId, false)
                throw refusal
            }
        },
        onSaved = { clockOut ->
            handoverFlow.update { it.copy(replaced = clockOut) }
            resumeKeySharing()
        },
    )

    /**
     * Names the server's refusal when it is one with its own message.
     */
    private fun refusalMessage(refusal: StaffShiftRefusedException): Int? {
        val text = refusal.cause?.message.orEmpty()
        return when {
            "can only be extended" in text -> R.string.err_shift_extend_only
            "Start a shift first" in text -> R.string.err_shift_start_first
            "ticket is closed" in text -> R.string.err_ticket_closed
            "no staff member to wait for" in text -> R.string.err_no_staff_to_wait
            else -> null
        }
    }

    /**
     * Says why a choice did not go through.
     */
    private fun handoverFailure(failure: Throwable): Int = errorReasonRes(failure)
        .takeIf { it != R.string.error_reason_unknown } ?: R.string.handover_action_failed

    /**
     * Sends the ticket owner's choice. The chat itself only changes when the server publishes it.
     *
     * @param conversationId Support ticket the choice is for.
     * @param refused Message shown when the server does not allow the choice.
     * @param action The request to run.
     * @param onSaved Runs after the server accepts the choice in the same session.
     */
    private fun choose(
        conversationId: String,
        refused: Int,
        action: suspend () -> Unit,
        onSaved: (StaffClockOut) -> Unit = {},
    ) {
        if (handoverFlow.value.savingConversationId != null) return
        val actor = runtime.coverAccountId ?: return
        val ticket = findConversation(conversationId)?.takeIf { it.ownerUid == actor && isStaffAway(it) } ?: return
        if (runtime.localMode) {
            handoverFlow.update {
                it.copy(error = R.string.handover_sign_in_required, errorConversationId = conversationId)
            }
            return
        }
        val token = runtime.epoch
        handoverFlow.update {
            it.copy(savingConversationId = conversationId, error = null, errorConversationId = null)
        }
        handoverJob = runtime.scope.launch {
            var error: Int? = null
            try {
                withTimeout(35.seconds) { withContext(Dispatchers.IO) { action() } }
            } catch (timeout: TimeoutCancellationException) {
                error = handoverFailure(timeout)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (refusal: StaffShiftRefusedException) {
                error = refusalMessage(refusal) ?: refused
            } catch (failure: Exception) { // The chat stays exactly as the server last confirmed it.
                error = handoverFailure(failure)
            }
            if (runtime.coverAccountId != actor) return@launch
            // A quick exit during the request must not leave a message waiting on the next unlock.
            val shownError = error.takeIf { runtime.epoch == token }
            handoverFlow.update {
                it.copy(
                    savingConversationId = null,
                    error = shownError,
                    errorConversationId = conversationId.takeIf { shownError != null },
                )
            }
            if (error == null && runtime.epoch == token) {
                announcing = null
                onSaved(ticket.clockOut())
            }
        }
    }

    /**
     * Checks whether this chat's staff member is away and nobody has replaced them yet.
     *
     * @param conversation Chat to check.
     * @return True while the clock-out still applies to an open support ticket.
     */
    fun isStaffAway(conversation: ChatConversation): Boolean =
        conversation.type == "SUPPORT" && conversation.closedAt == 0L && conversation.staffClockedOutAt > 0L &&
            handoverFlow.value.replaced != conversation.clockOut()

    /**
     * Finds the clock-out to show the ticket owner, keeping the one already on screen until it is answered.
     *
     * @return The chat to ask about, or null outside the unlocked private area.
     */
    fun clockOutToAnnounce(): ChatConversation? {
        val state = runtime.state
        val uid = runtime.coverAccountId ?: return null
        if (state.screen != SessionScreen.Safe || state.privacyBlackout) return null
        val shown = announcing?.takeIf { it.second == runtime.epoch }?.first
        val undecided = state.conversations.filter {
            it.ownerUid == uid && isStaffAway(it) && it.staffHandoverChoice != STAFF_HANDOVER_WAIT
        }
        return undecided.firstOrNull { it.clockOut() == shown } ?: undecided.firstOrNull {
            runtime.messageReadState.getLong(announcedKey(uid, it.id), 0L) != it.staffClockedOutAt
        }
    }

    /**
     * Remembers on this device that the owner has seen this clock-out, so it is never shown twice.
     *
     * @param conversation Chat whose clock-out is now on screen.
     */
    fun markAnnounced(conversation: ChatConversation) {
        val uid = runtime.coverAccountId ?: return
        val current = conversation.clockOut() to runtime.epoch
        if (announcing == current) return
        announcing = current
        clearError()
        runtime.messageReadState.edit { putLong(announcedKey(uid, conversation.id), conversation.staffClockedOutAt) }
    }

    /**
     * Closes the popup without making a choice.
     */
    fun dismissAnnouncement() {
        announcing = null
        clearError()
    }

    /**
     * Finishes giving new staff the chat key, including after an earlier attempt was interrupted.
     */
    fun resumeKeySharing() {
        if (runtime.localMode) return
        val uid = runtime.coverAccountId ?: return
        // Staff may join a waiting ticket at any time, and then need the key as well.
        runtime.state.conversations.filter {
            it.ownerUid == uid && it.type == "SUPPORT" && it.closedAt == 0L && it.staffUid.isBlank() &&
                !runtime.messageReadState.getBoolean(pendingKey(uid, it.id), false)
        }.forEach { setKeyPending(it.id, true) }
        runtime.state.conversations.filter {
            it.ownerUid == uid && it.staffUid.isNotBlank() &&
                runtime.messageReadState.getBoolean(pendingKey(uid, it.id), false)
        }.forEach { conversation ->
            runtime.scope.launch {
                val shared = runtime.conversationActions.shareRoomKeyWithMembers(conversation.id)
                // A request still in flight may add someone after this check, so keep its marker.
                if (shared && runtime.coverAccountId == uid &&
                    handoverFlow.value.savingConversationId != conversation.id
                ) setKeyPending(conversation.id, false)
            }
        }
    }

    /**
     * Drops everything that belonged to the previous account.
     */
    fun clear() {
        shiftJob?.cancel()
        handoverJob?.cancel()
        shiftJob = null
        handoverJob = null
        announcing = null
        uiStateFlow.value = StaffShiftUiState()
        handoverFlow.value = StaffHandoverUiState()
    }

    /**
     * Clears the last handover message.
     */
    private fun clearError() = handoverFlow.update { it.copy(error = null, errorConversationId = null) }

    /**
     * Finds a chat in the live list or on screen.
     *
     * @param id Conversation ID.
     */
    private fun findConversation(id: String): ChatConversation? =
        runtime.state.conversations.firstOrNull { it.id == id }
            ?: runtime.state.activeConversation?.takeIf { it.id == id }

    /**
     * Records whether new staff may still be missing this chat's key.
     *
     * @param conversationId Chat the key belongs to.
     * @param pending Whether sharing still has to be confirmed.
     */
    private fun setKeyPending(conversationId: String, pending: Boolean) {
        val uid = runtime.coverAccountId ?: return
        runtime.messageReadState.edit {
            if (pending) putBoolean(pendingKey(uid, conversationId), true) else remove(pendingKey(uid, conversationId))
        }
    }

    /**
     * Identifies the current clock-out in this chat.
     *
     * @receiver The chat whose staff member clocked out.
     */
    private fun ChatConversation.clockOut() = StaffClockOut(id, staffClockedOutAt)

    /**
     * Builds the preference key for the last clock-out shown in a chat.
     */
    private fun announcedKey(uid: String, conversationId: String) = "staff_clock_out_shown_${uid}_$conversationId"

    /**
     * Builds the preference key for a chat key that still has to reach new staff.
     */
    private fun pendingKey(uid: String, conversationId: String) = "staff_key_pending_${uid}_$conversationId"
}
