// What the helper can do in the app when asked, and the checks made again when the person confirms it.
package com.olive.app.data.helper

import com.olive.app.data.account.AccountRole
import com.olive.app.data.safety.SAFETY_CHECKLIST_SECTIONS
import com.olive.app.data.safety.SafetyChecklistItem
import com.olive.app.data.safety.SafetyPlan
import com.olive.app.data.safety.readSafetyChecklist
import com.olive.app.data.safety.writeSafetyChecklist
import java.util.UUID

/** Opening this page sends a staff request at once, so it is never a plain page link. */
internal const val STAFF_HELP_PAGE = "StaffHelp"

/**
 * Something the helper offers to do. Actions come only from fixed rules, never from model wording.
 *
 * @property needsConfirmation Whether the person must agree after reading what will happen.
 */
internal sealed interface HelperAction {
    val needsConfirmation: Boolean

    data class OpenPage(val page: String) : HelperAction {
        override val needsConfirmation get() = page == STAFF_HELP_PAGE
    }

    data class StartNote(val incident: Boolean) : HelperAction {
        override val needsConfirmation get() = false
    }

    /** Opens a saved note in the editor. Nothing changes until the person saves it there. */
    data class OpenNote(val noteId: String) : HelperAction {
        override val needsConfirmation get() = false
    }

    /** Shows the settings of the optional on-phone model. The download has its own agreement there. */
    data object GetModel : HelperAction {
        override val needsConfirmation get() = false
    }

    /** Sends [text] to an accepted friend, exactly as shown in the confirmation. */
    data class SendMessage(val friendUid: String, val name: String, val text: String) : HelperAction {
        override val needsConfirmation get() = true
    }

    data class SaveNote(val title: String, val body: String, val incident: Boolean = false) : HelperAction {
        override val needsConfirmation get() = true
    }

    /** Adds [lines] at the end of a note, as checkboxes when the note is a checklist. */
    data class AddToNote(val noteId: String, val title: String, val lines: List<String>) : HelperAction {
        override val needsConfirmation get() = true
    }

    data class PinNote(val noteId: String, val title: String, val pinned: Boolean) : HelperAction {
        override val needsConfirmation get() = true
    }

    /** Moves a note to Trash, where it can still be restored for a while. */
    data class TrashNote(val noteId: String, val title: String) : HelperAction {
        override val needsConfirmation get() = true
    }

    /** Ticks or unticks one row of the main plan. */
    data class TickPlanItem(val section: String, val itemId: String, val text: String, val done: Boolean) : HelperAction {
        override val needsConfirmation get() = true
    }

    data class AddContact(
        val name: String, val details: String, val safeToStay: Boolean, val relationship: String = "",
    ) : HelperAction {
        override val needsConfirmation get() = true
    }

    /** Saves one private detail. [previous] is what was there when it was offered, so a later edit is never lost. */
    data class EditProfile(val field: HelperProfileField, val value: String, val previous: String) : HelperAction {
        override val needsConfirmation get() = true
    }

    /** Changes a saved contact. Values left null stay as they are. */
    data class EditContact(
        val contactId: String, val name: String, val details: String? = null, val safeToStay: Boolean? = null,
    ) : HelperAction {
        override val needsConfirmation get() = true
    }

    data class SetAppearance(val look: HelperLook) : HelperAction {
        override val needsConfirmation get() = true
    }

    data class SetIdleMinutes(val minutes: Int) : HelperAction {
        override val needsConfirmation get() = true
    }

    data class ShareLocation(val friendUid: String, val name: String, val hours: Int) : HelperAction {
        override val needsConfirmation get() = true
    }

    data object StopSharing : HelperAction {
        override val needsConfirmation get() = true
    }

    /** Adds one row to a section of the main plan. */
    data class AddPlanItem(val section: String, val text: String) : HelperAction {
        override val needsConfirmation get() = true
    }

    data class OpenChat(val friendUid: String, val name: String) : HelperAction {
        override val needsConfirmation get() = true
    }

    data object RequestStaff : HelperAction {
        override val needsConfirmation get() = true
    }

    data class Dial(val contactId: String, val name: String, val number: String) : HelperAction {
        override val needsConfirmation get() = true
    }
}

/** Looks the person can ask for. The names match the saved appearance setting. */
internal enum class HelperLook { SYSTEM, LIGHT, DARK }

/** Old grouping pages that no longer exist as places of their own. */
internal val HELPER_RETIRED_PAGES = setOf("Safety", "Vault", "More")

/** Longest time the private area can stay open without a touch. */
internal const val HELPER_MAX_IDLE_MINUTES = 7

internal const val HELPER_NOTE_TITLE_LIMIT = 120
internal const val HELPER_NOTE_BODY_LIMIT = 10_000
internal const val HELPER_CONTACT_LIMIT = 100

/** Page links to staff help become the confirmed staff request. */
internal fun helperPageAction(page: String): HelperAction =
    if (page == STAFF_HELP_PAGE) HelperAction.RequestStaff else HelperAction.OpenPage(page)

/** An action waiting for a yes, tied to the account and role that asked for it. */
internal data class HelperPendingAction(val action: HelperAction, val ownerUid: String?, val role: AccountRole)

/** Why nothing was done. */
internal enum class HelperActionProblem {
    CHANGED, PLAN_NOT_LOADED, PLAN_FULL, PLAN_CONFLICT, PLAN_DUPLICATE, NOT_SAVED, NO_DIALER,
    BUSY, NOTE_FULL, CONTACTS_FULL, ALREADY_SHARING, SHARE_FAILED, PROFILE_INCOMPLETE,
}

/**
 * Checks a confirmed action against the session as it is now, not as it was when the answer was written.
 *
 * @return Null when the action may go ahead.
 */
internal fun helperActionProblem(pending: HelperPendingAction, current: HelperContextSource): HelperActionProblem? {
    if (current.role != AccountRole.USER || current.enrolledRole != AccountRole.USER || pending.role != current.role ||
        current.signedInUid.isBlank() || pending.ownerUid != current.signedInUid
    ) return HelperActionProblem.CHANGED
    fun friend(uid: String) = current.friends.any { it.uid == uid }
    fun note(id: String) = current.entries.any { it.id == id && it.deletedAt == null && it.purgedAt == null }
    val targetStillThere = when (val action = pending.action) {
        is HelperAction.OpenChat -> friend(action.friendUid)
        is HelperAction.SendMessage -> friend(action.friendUid) && action.text.isNotBlank()
        is HelperAction.ShareLocation -> friend(action.friendUid)
        is HelperAction.OpenNote -> note(action.noteId)
        is HelperAction.AddToNote -> note(action.noteId)
        is HelperAction.PinNote -> note(action.noteId)
        is HelperAction.TrashNote -> note(action.noteId)
        is HelperAction.EditContact -> current.profile?.contacts.orEmpty().any { it.id == action.contactId }
        is HelperAction.AddContact ->
            if (current.profile?.contacts.orEmpty().size >= HELPER_CONTACT_LIMIT) return HelperActionProblem.CONTACTS_FULL
            else true
        is HelperAction.EditProfile -> {
            val profile = current.profile ?: return HelperActionProblem.CHANGED
            if (action.field.read(profile) != action.previous) return HelperActionProblem.CHANGED
            if (!helperProfileSavable(profile, action.field, action.value)) return HelperActionProblem.PROFILE_INCOMPLETE
            true
        }
        is HelperAction.TickPlanItem -> return (helperPlanTick(current.plan, current.signedInUid, action) as? HelperPlanEdit.Refused)?.problem
        is HelperAction.Dial -> current.profile?.contacts.orEmpty()
            .any { it.id == action.contactId && helperPhone(it.details) == action.number }
        is HelperAction.AddPlanItem -> return (helperPlanEdit(current.plan, current.signedInUid, action) as? HelperPlanEdit.Refused)?.problem
        else -> true
    }
    return if (targetStillThere) null else HelperActionProblem.CHANGED
}

internal sealed interface HelperPlanEdit {
    /** [value] is the whole encoded section, ready to save under [key]. */
    data class Ready(val key: String, val value: String) : HelperPlanEdit
    data class Refused(val problem: HelperActionProblem) : HelperPlanEdit
}

private const val PLAN_VALUE_LIMIT = 4000
private const val PLAN_ROW_LIMIT = 80

/**
 * Works out the new section text before anything is saved. The plan editor ignores values that are too long
 * without saying so, and longer lists cannot be read back, so both limits are checked here.
 */
internal fun helperPlanEdit(plan: SafetyPlan?, ownerUid: String, action: HelperAction.AddPlanItem): HelperPlanEdit {
    if (plan == null) return HelperPlanEdit.Refused(HelperActionProblem.PLAN_NOT_LOADED)
    val key = "primary_${action.section}"
    val field = plan.fields[key]
    val text = action.text.trim()
    if (plan.ownerUid != ownerUid || field == null || text.isEmpty() || action.section !in SAFETY_CHECKLIST_SECTIONS) {
        return HelperPlanEdit.Refused(HelperActionProblem.CHANGED)
    }
    if (field.conflictRevision != null || key in plan.pendingConflicts) {
        return HelperPlanEdit.Refused(HelperActionProblem.PLAN_CONFLICT)
    }
    val rows = if (field.value.isBlank()) emptyList() else readSafetyChecklist(field.value)
    // A list that is already too long reads back as one raw row. Saving over it would lose its structure.
    val unreadable = "\"oliveSafetyChecklist\"" in field.value && rows.singleOrNull()?.text == field.value
    if (rows.any { it.text.trim().equals(text, ignoreCase = true) }) {
        return HelperPlanEdit.Refused(HelperActionProblem.PLAN_DUPLICATE)
    }
    val value = writeSafetyChecklist(rows + SafetyChecklistItem(UUID.randomUUID().toString(), text))
    return if (unreadable || rows.size >= PLAN_ROW_LIMIT || value.length > PLAN_VALUE_LIMIT) {
        HelperPlanEdit.Refused(HelperActionProblem.PLAN_FULL)
    } else HelperPlanEdit.Ready(key, value)
}

/** Works out the section text with one row ticked or unticked. The row must still say what was confirmed. */
internal fun helperPlanTick(plan: SafetyPlan?, ownerUid: String, action: HelperAction.TickPlanItem): HelperPlanEdit {
    if (plan == null) return HelperPlanEdit.Refused(HelperActionProblem.PLAN_NOT_LOADED)
    val key = "primary_${action.section}"
    val field = plan.fields[key]
    if (plan.ownerUid != ownerUid || field == null || action.section !in SAFETY_CHECKLIST_SECTIONS) {
        return HelperPlanEdit.Refused(HelperActionProblem.CHANGED)
    }
    if (field.conflictRevision != null || key in plan.pendingConflicts) {
        return HelperPlanEdit.Refused(HelperActionProblem.PLAN_CONFLICT)
    }
    val rows = readSafetyChecklist(field.value)
    val row = rows.singleOrNull { it.id == action.itemId }
    if (row == null || row.text.trim().replace(Regex("\\s+"), " ").take(200) != action.text) {
        return HelperPlanEdit.Refused(HelperActionProblem.CHANGED)
    }
    val value = writeSafetyChecklist(rows.map { if (it.id == row.id) it.copy(checked = action.done) else it })
    return if (value.length > PLAN_VALUE_LIMIT) HelperPlanEdit.Refused(HelperActionProblem.PLAN_FULL)
    else HelperPlanEdit.Ready(key, value)
}
