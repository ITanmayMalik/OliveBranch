// Picks the message for a failed support ticket or chat member request.
package com.olive.app.ui.session

import android.content.Context
import androidx.annotation.StringRes
import com.olive.app.R
import com.olive.app.data.errors.errorReasonRes
import com.olive.app.data.errors.withReason

/** Sentences the support callables send, matched so the exact cause is shown in the user's language. */
private val serverReasons = mapOf(
    "Only an accepted contact can join." to R.string.fb_roles_srv_contact_only,
    "This conversation cannot add another person." to R.string.fb_roles_srv_cannot_add,
    "Only a conversation member can add someone." to R.string.fb_roles_srv_members_add,
    "Only the person who requested support can add a contact." to R.string.fb_roles_srv_requester_adds,
    "Only a personal or trusted-contact account can be added." to R.string.fb_roles_srv_personal_only,
    "Organization accounts cannot change personal group members." to R.string.fb_roles_srv_org_members,
    "Only an open group chat can remove a member." to R.string.fb_roles_srv_open_group_remove,
    "Only the group owner can remove a member." to R.string.fb_roles_srv_owner_removes,
    "This person is not in the group." to R.string.fb_roles_srv_not_in_group,
    "This person is not in the ticket." to R.string.fb_roles_srv_not_in_ticket,
    "A group chat must keep at least two people." to R.string.fb_roles_srv_two_people,
    "This ticket is closed." to R.string.fb_roles_srv_ticket_closed,
    "Only the ticket owner can remove friends." to R.string.fb_roles_srv_ticket_owner,
    "Staff and administrators stay in the ticket." to R.string.fb_roles_srv_staff_stay,
    "You can only remove friends you added to this ticket." to R.string.fb_roles_srv_own_friends,
    "Only an open personal group can be left." to R.string.fb_roles_srv_cannot_leave,
    "You are not a member of this group." to R.string.fb_roles_srv_not_member,
    "No staff member is available." to R.string.fb_roles_srv_no_staff,
    "Only an open personal chat can request staff." to R.string.fb_roles_srv_open_chat_only,
    "A staff chat needs at least two personal accounts." to R.string.fb_roles_srv_two_accounts,
    "This chat already contains an organization account." to R.string.fb_roles_srv_has_staff,
    "No administrator is available." to R.string.fb_roles_srv_no_admin,
    "Only the assigned staff member can request admin help." to R.string.fb_roles_srv_assigned_only,
    "Only the assigned staff member can complete the plans." to R.string.fb_roles_srv_assigned_only,
    "Only organization support in this chat can close it." to R.string.fb_roles_srv_cannot_close,
    "This consultation was already closed." to R.string.fb_roles_srv_consult_closed,
    "This consultation is no longer active." to R.string.fb_roles_srv_consult_closed,
)

/** The reason for [error], or null when nothing specific is known. */
@StringRes
private fun knownReason(error: Throwable): Int? =
    serverReasons[error.message] ?: errorReasonRes(error).takeIf { it != R.string.error_reason_unknown }

/** The known reason for [error] when there is one, otherwise what failed. */
@StringRes
internal fun reasonOr(error: Throwable, @StringRes what: Int): Int = knownReason(error) ?: what

/** What failed, followed by why when that is known. */
internal fun Context.chatActionError(error: Throwable, @StringRes what: Int): String =
    knownReason(error)?.let { withReason(what, it) } ?: getString(what)
