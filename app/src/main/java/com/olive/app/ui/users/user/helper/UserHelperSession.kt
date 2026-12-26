// Links the helper to the signed-in User's session: what it may read, and how confirmed actions are carried out.
package com.olive.app.ui.users.user.helper

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.data.account.SafeContact
import com.olive.app.data.helper.HelperAction
import com.olive.app.data.helper.HelperActionProblem
import com.olive.app.data.helper.HelperChatLibrary
import com.olive.app.data.helper.FirebaseHelperChatRemote
import com.olive.app.data.helper.SyncedHelperChats
import com.olive.app.data.helper.helperChatVault
import com.olive.app.security.AccountRecoveryKeyDeviceProtector
import com.olive.app.security.AccountRecoveryKeyDeviceRecord
import com.olive.app.security.UnlockedAccountKeyset
import com.olive.app.data.helper.HELPER_NOTE_BODY_LIMIT
import com.olive.app.data.helper.HelperContextSource
import com.olive.app.data.helper.HelperPendingAction
import com.olive.app.data.helper.HelperPlanEdit
import com.olive.app.data.helper.HelperProfileField
import com.olive.app.data.helper.helperActionProblem
import com.olive.app.data.helper.helperPlanEdit
import com.olive.app.data.helper.helperPlanTick
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.messaging.Friend
import com.olive.app.location.LiveLocationController
import com.olive.app.ui.session.SessionRuntime
import com.olive.app.ui.shared.AppearanceMode
import com.olive.app.ui.shared.saveAppearanceMode
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.shared.safetyplan.contactDetailsValid
import com.olive.app.ui.users.shared.safetyplan.partialSafeContact
import com.olive.app.ui.users.shared.safetyplan.safetyDefaults
import com.olive.app.ui.users.user.dashboard.LocalLocationPermissionRequest
import com.olive.app.ui.users.user.location.LocationMapConfiguration
import com.olive.app.ui.users.user.location.ShareDurationPolicy
import com.olive.app.ui.users.user.notes.PrivateNoteDraft
import com.olive.app.ui.users.user.notes.hasChecklist
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What the helper screen may ask of a signed-in account. Roles without personal answers have none. */
internal interface HelperSession {
    /** Reads the session as it is now. The result is used for one question and dropped. */
    fun source(): HelperContextSource

    /** Saved chats of the signed-in account, or null when chats only last for this visit. */
    fun chats(): HelperChatLibrary? = null

    /** Registers what must be forgotten on Quick Exit, lock, sign-out or a change of account. */
    fun onClear(clear: (() -> Unit)?)

    /**
     * Checks the action again and carries it out.
     *
     * @return A sentence to show, or null when the result is already visible.
     */
    suspend fun perform(pending: HelperPendingAction): Int?
}

/** Opens the plan while the helper is on screen and builds its session link. */
@Composable
internal fun rememberUserHelperSession(session: SessionViewModel): HelperSession {
    val context = LocalContext.current
    val uid = session.coverAccountId.orEmpty()
    val askForLocation by rememberUpdatedState(LocalLocationPermissionRequest.current)
    // The same lease rule as the plan page, so leaving here never closes a plan another page has opened.
    val lease = remember(uid) { Any() }
    DisposableEffect(lease) { onDispose { session.safetyPlans.close(lease) } }
    LaunchedEffect(lease) {
        val profile = session.profile ?: return@LaunchedEffect
        val defaults = safetyDefaults(context, !profile.affectedNames.isNullOrBlank(), profile.safetyIntake)
        session.safetyPlans.open(uid, session.coverUsername, defaults, lease)
    }
    return remember(session, uid, context) { UserHelperSession(session, context) { askForLocation() } }
}

private const val PLAN_SAVE_TIMEOUT_MS = 5_000L
private const val CONTACT_SAVE_TIMEOUT_MS = 5_000L
private const val SHARE_TIMEOUT_MS = 60_000L
private const val CHAT_OPEN_TIMEOUT_MS = 20_000L
private const val CHAT_POLL_MS = 150L

/** The signed-in User's saved chats. Other roles keep none. */
internal fun savedHelperChats(session: SessionViewModel, context: Context): SyncedHelperChats? {
    val uid = session.coverAccountId?.takeIf(String::isNotBlank) ?: return null
    if (session.accountRole != AccountRole.USER) return null
    val runtime = session.runtime
    val documents = runtime.secureDocumentRepository?.takeUnless { runtime.localMode }
    return SyncedHelperChats(
        uid, helperChatVault(context),
        documents?.let { FirebaseHelperChatRemote(it) { owner -> quietKeyset(runtime, owner) } },
        runtime.scope,
    )
}

private class UserHelperSession(
    private val session: SessionViewModel,
    private val context: Context,
    private val requestLocation: suspend () -> Boolean,
) : HelperSession {
    private var registered: (() -> Unit)? = null

    override fun chats(): HelperChatLibrary? = savedHelperChats(session, context)

    override fun source(): HelperContextSource {
        val documents = session.documents.state
        val location = session.locationMap.state
        return HelperContextSource(
            role = session.accountRole,
            enrolledRole = session.runtime.enrollment?.role,
            signedInUid = session.coverAccountId.orEmpty(),
            username = session.coverUsername,
            profile = session.profile,
            plan = session.safetyPlans.plan,
            entries = session.privateEntries,
            documentsOwner = documents.ownerUid,
            documents = documents.files,
            conversations = session.messages.conversations,
            archivedIds = session.messages.archivedConversationIds,
            unreadIds = session.messages.conversations.filter(session.messages::isUnread).mapTo(mutableSetOf()) { it.id },
            friends = session.messages.friends,
            locationOwner = location.ownerUid,
            ownPoint = location.ownPoint ?: location.livePoint,
            contactPoints = location.contacts,
            sharingLocation = location.liveActive,
            failedPinAttempts = session.attempts.size,
            hiddenEntries = session.triggerHistory.size,
            settingsChanges = session.settingsHistory.size,
        )
    }

    override fun onClear(clear: (() -> Unit)?) {
        // A newer helper may already have registered while this one was closing.
        if (clear != null || session.runtime.clearHelper === registered) session.runtime.clearHelper = clear
        registered = clear
    }

    override suspend fun perform(pending: HelperPendingAction): Int? {
        helperActionProblem(pending, source())?.let { return problemText(it) }
        when (val action = pending.action) {
            is HelperAction.OpenPage -> SafePage.entries.firstOrNull { it.name == action.page }?.let(::open)
            is HelperAction.StartNote -> startNote(action.incident)
            is HelperAction.OpenNote -> entry(action.noteId)?.let(::editNote)
                ?: return problemText(HelperActionProblem.CHANGED)
            // Shown by the helper page itself.
            HelperAction.GetModel -> Unit
            // The page itself sends the request, which is why this action is always confirmed first.
            HelperAction.RequestStaff -> open(SafePage.StaffHelp)
            is HelperAction.OpenChat -> {
                val friend = session.messages.friends.firstOrNull { it.uid == action.friendUid }
                    ?: return problemText(HelperActionProblem.CHANGED)
                // The chat only opens while Messages is the current page.
                open(SafePage.Messages)
                session.messages.startConversation(friend)
            }
            is HelperAction.Dial ->
                if (!openHelperDialer(context, action.number)) return problemText(HelperActionProblem.NO_DIALER)
            is HelperAction.AddPlanItem -> return savePlan(
                helperPlanEdit(session.safetyPlans.plan, session.coverAccountId.orEmpty(), action), R.string.assist_done_plan,
            )
            is HelperAction.TickPlanItem -> return savePlan(
                helperPlanTick(session.safetyPlans.plan, session.coverAccountId.orEmpty(), action), R.string.assist2_done_step,
            )
            is HelperAction.SendMessage -> {
                val friend = session.messages.friends.firstOrNull { it.uid == action.friendUid }
                    ?: return problemText(HelperActionProblem.CHANGED)
                send(friend, action.text)
            }
            is HelperAction.SaveNote, is HelperAction.AddToNote, is HelperAction.PinNote, is HelperAction.TrashNote ->
                return changeNote(action)
            is HelperAction.AddContact -> {
                // The same rules as the contacts form.
                val contact = partialSafeContact(UUID.randomUUID().toString(), action.name, action.relationship, action.details)
                    ?.takeIf { contactDetailsValid(action.details) }
                    ?: return problemText(HelperActionProblem.CHANGED)
                return saveContacts { it + contact.copy(safeToStay = action.safeToStay) }
            }
            is HelperAction.EditProfile -> return saveDetail(action)
            is HelperAction.EditContact -> return saveContacts { contacts ->
                contacts.map {
                    if (it.id != action.contactId) it
                    else it.copy(details = action.details ?: it.details, safeToStay = action.safeToStay ?: it.safeToStay)
                }
            }
            is HelperAction.SetAppearance -> {
                saveAppearanceMode(context, AppearanceMode.valueOf(action.look.name))
                return R.string.assist2_done_setting
            }
            is HelperAction.SetIdleMinutes -> {
                session.setIdleTimeoutSeconds(action.minutes * 60)
                val kept = session.idleTimeoutSeconds() == action.minutes * 60
                return if (kept) R.string.assist2_done_setting else R.string.assist2_fail_unsure
            }
            is HelperAction.ShareLocation -> return shareLocation(action)
            HelperAction.StopSharing -> {
                session.locationMap.stopSharing()
                return R.string.assist2_done_stop_share
            }
        }
        return null
    }

    private fun entry(id: String) = session.privateEntries.firstOrNull { it.id == id && it.deletedAt == null && it.purgedAt == null }

    /**
     * Opens the chat and sends the confirmed words once it is ready.
     *
     * Leaving for Messages closes the helper, so the wait belongs to the session. It ends without sending as soon as
     * the page, the chat or the account is not the one that was confirmed.
     */
    private fun send(friend: Friend, text: String) {
        val runtime = session.runtime
        val epoch = runtime.epoch
        val people = setOf(session.coverAccountId.orEmpty(), friend.uid)
        open(SafePage.Messages)
        session.messages.startConversation(friend)
        runtime.scope.launch {
            val sent = withTimeoutOrNull(CHAT_OPEN_TIMEOUT_MS) {
                while (true) {
                    delay(CHAT_POLL_MS)
                    // Nothing can change between these checks and sending, because all of it runs on the main thread.
                    if (runtime.epoch != epoch || session.page != SafePage.Messages) break
                    val chat = session.messages.activeConversation ?: continue
                    // An earlier chat may still be open while the confirmed one loads.
                    if (chat.type != "DIRECT" || chat.participantIds.toSet() != people || session.messages.busy) continue
                    session.messages.sendMessage(text)
                    return@withTimeoutOrNull true
                }
                false
            } ?: false
            // Told on any page, because someone who left Messages early would otherwise believe it was sent.
            if (!sent && runtime.epoch == epoch) {
                runtime.state.message = context.getString(R.string.assist2_not_sent)
            }
        }
    }

    /** Notes are changed on their own page, where the result shows at once. */
    private fun changeNote(action: HelperAction): Int? {
        if (session.busy) return problemText(HelperActionProblem.BUSY)
        when (action) {
            is HelperAction.SaveNote -> {
                val kind = if (action.incident) PrivateEntryKind.Incident else PrivateEntryKind.Note
                open(SafePage.Notes)
                // Words that could not be saved stay in the editor instead of being lost.
                if (!session.savePrivateEntry(null, kind, action.title, action.body)) newDraft(kind, action.title, action.body)
            }
            is HelperAction.AddToNote -> {
                val note = entry(action.noteId) ?: return problemText(HelperActionProblem.CHANGED)
                val list = hasChecklist(note.body)
                val body = note.body.trimEnd() + "\n" + action.lines.joinToString("\n") { if (list) "[ ] $it" else it }
                if (body.length > HELPER_NOTE_BODY_LIMIT) return problemText(HelperActionProblem.NOTE_FULL)
                open(SafePage.Notes)
                val saved = session.savePrivateEntry(
                    note.id, note.kind, note.title, body, note.incidentDate, note.incidentTime, note.incidentLocation,
                    note.incidentLatitude, note.incidentLongitude, note.attachmentIds,
                )
                if (!saved) draft(note, body)
            }
            is HelperAction.PinNote -> {
                val note = entry(action.noteId) ?: return problemText(HelperActionProblem.CHANGED)
                open(SafePage.Notes)
                if (note.pinned != action.pinned) session.togglePrivateEntryPin(note.id)
            }
            is HelperAction.TrashNote -> {
                open(SafePage.Notes)
                session.trashPrivateEntry(action.noteId)
            }
            else -> Unit
        }
        return null
    }

    /** Saves the changed list and reports success only once the account on this phone holds it. */
    private suspend fun saveContacts(change: (List<SafeContact>) -> List<SafeContact>): Int {
        if (session.busy) return problemText(HelperActionProblem.BUSY)
        val before = session.profile?.contacts ?: return problemText(HelperActionProblem.CHANGED)
        val after = change(before)
        if (after == before) return R.string.assist2_done_contact
        session.saveContacts(after)
        val saved = withTimeoutOrNull(CONTACT_SAVE_TIMEOUT_MS) { snapshotFlow { session.profile?.contacts }.first { it == after } }
        return if (saved == null) R.string.assist2_fail_unsure else R.string.assist2_done_contact
    }

    /** Saves through the settings form's own path and reports success only once the phone holds the value. */
    private suspend fun saveDetail(action: HelperAction.EditProfile): Int {
        if (session.busy) return problemText(HelperActionProblem.BUSY)
        val profile = session.profile ?: return problemText(HelperActionProblem.CHANGED)
        fun value(field: HelperProfileField) = if (action.field == field) action.value else field.read(profile)
        session.saveSettings(
            value(HelperProfileField.NAME), value(HelperProfileField.PEOPLE), value(HelperProfileField.CONCERN),
            value(HelperProfileField.BIRTHDAY), value(HelperProfileField.SITUATION), profile.address,
            email = value(HelperProfileField.EMAIL),
        )
        val saved = withTimeoutOrNull(CONTACT_SAVE_TIMEOUT_MS) {
            snapshotFlow { session.profile }.first { it != null && action.field.read(it) == action.value.trim() }
        }
        return if (saved == null) R.string.helper_fb_save_unsure else R.string.helper_fb_done_profile
    }

    /** Starts sharing with one person. A running share is never replaced, because it may be with someone else. */
    private suspend fun shareLocation(action: HelperAction.ShareLocation): Int {
        val controller = session.locationMap
        val uid = session.coverAccountId ?: return problemText(HelperActionProblem.CHANGED)
        val profile = session.profile ?: return problemText(HelperActionProblem.CHANGED)
        val friend = session.messages.friends.firstOrNull { it.uid == action.friendUid }
            ?: return problemText(HelperActionProblem.CHANGED)
        if (controller.state.liveActive || controller.state.working || LiveLocationController.active(context)) {
            return problemText(HelperActionProblem.ALREADY_SHARING)
        }
        val duration = ShareDurationPolicy.millisecondsForHours(action.hours.toLong())
        if (duration == null || session.localMode) return problemText(HelperActionProblem.SHARE_FAILED)
        val result = CompletableDeferred<Boolean>()
        controller.startSharingWith(
            LocationMapConfiguration(
                AccountIdentity(uid, session.coverUsername), profile, listOf(friend), session.localMode,
                context.getString(R.string.you), context.getString(R.string.your_saved_location),
            ),
            listOf(friend), duration, requestLocation,
            context.getString(R.string.location_permission_required), context.getString(R.string.location_start_failed),
            onError = { result.complete(false) },
            onStarted = { result.complete(true) },
        )
        val started = withTimeoutOrNull(SHARE_TIMEOUT_MS) { result.await() }
        return if (started == true) R.string.assist2_done_share else problemText(HelperActionProblem.SHARE_FAILED)
    }

    private fun open(page: SafePage) = session.navigation.openSafePage(page)

    /** Opens the Notes editor empty. The person writes and saves the note there. */
    private fun startNote(incident: Boolean) {
        newDraft(if (incident) PrivateEntryKind.Incident else PrivateEntryKind.Note, "", "")
        open(SafePage.Notes)
    }

    private fun editNote(note: PrivateEntry) {
        draft(note, note.body)
        open(SafePage.Notes)
    }

    private fun newDraft(kind: PrivateEntryKind, title: String, body: String) =
        draft(PrivateEntry(id = "", timestamp = 0L, kind = kind, title = title, body = body), body)

    /** Hands words to the Notes editor. A blank id starts a new note. */
    private fun draft(note: PrivateEntry, body: String) {
        session.runtime.state.noteDraft = PrivateNoteDraft(
            ownerUid = session.coverAccountId, editingId = note.id.ifBlank { null }, newEntryId = UUID.randomUUID().toString(),
            kind = note.kind, title = note.title, body = body,
            incidentDate = note.incidentDate, incidentTime = note.incidentTime, incidentLocation = note.incidentLocation,
            incidentLatitude = note.incidentLatitude, incidentLongitude = note.incidentLongitude,
            selectedAttachments = note.attachmentIds.toSet(),
        )
    }

    /** Saves the step and only reports success once the write on this phone has finished without an error. */
    private suspend fun savePlan(result: HelperPlanEdit, @StringRes done: Int): Int {
        val plans = session.safetyPlans
        val edit = when (result) {
            is HelperPlanEdit.Refused -> return problemText(result.problem)
            is HelperPlanEdit.Ready -> result
        }
        plans.edit(edit.key, edit.value)
        // The editor drops changes it does not allow without a word, so look at what is really there.
        if (plans.plan?.fields?.get(edit.key)?.value != edit.value) return problemText(HelperActionProblem.NOT_SAVED)
        val finished = withTimeoutOrNull(PLAN_SAVE_TIMEOUT_MS) { snapshotFlow { plans.saving }.first { it == 0 } }
        if (finished == null || plans.plan == null || plans.error == R.string.safety_storage_error) {
            return problemText(HelperActionProblem.NOT_SAVED)
        }
        plans.flushEdits()
        return done
    }
}

/** The account keys already kept on this phone. It never shows a password prompt. */
private fun quietKeyset(runtime: SessionRuntime, uid: String): UnlockedAccountKeyset? {
    val saved = runtime.accountKeysets.read(uid) ?: return null
    if (saved.deviceRecord.version != AccountRecoveryKeyDeviceRecord.VERSION_APP_MANAGED) return null
    return saved.envelope.unlock(uid, AccountRecoveryKeyDeviceProtector().unlock(saved.deviceRecord))
}

@StringRes
internal fun problemText(problem: HelperActionProblem): Int = when (problem) {
    HelperActionProblem.CHANGED -> R.string.assist_fail_changed
    HelperActionProblem.PLAN_NOT_LOADED -> R.string.assist_plan_loading
    HelperActionProblem.PLAN_FULL -> R.string.assist_fail_full
    HelperActionProblem.PLAN_CONFLICT -> R.string.assist_fail_conflict
    HelperActionProblem.PLAN_DUPLICATE -> R.string.assist_fail_duplicate
    HelperActionProblem.NOT_SAVED -> R.string.assist_fail_save
    HelperActionProblem.NO_DIALER -> R.string.helper_call_failed
    HelperActionProblem.BUSY -> R.string.assist2_fail_busy
    HelperActionProblem.NOTE_FULL -> R.string.assist2_fail_note_full
    HelperActionProblem.CONTACTS_FULL -> R.string.assist2_fail_contacts_full
    HelperActionProblem.ALREADY_SHARING -> R.string.assist2_fail_sharing
    HelperActionProblem.SHARE_FAILED -> R.string.assist2_fail_share
    HelperActionProblem.PROFILE_INCOMPLETE -> R.string.helper_fb_profile_first
}

/** Typed helper questions belong to Users only; other roles keep the general helper. */
internal fun helperSourceFor(role: AccountRole, session: HelperSession?): HelperContextSource? =
    if (role == AccountRole.USER) session?.source() else null
