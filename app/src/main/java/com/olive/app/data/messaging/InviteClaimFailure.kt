// Says why an invite code was not accepted.
package com.olive.app.data.messaging

import android.content.Context
import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.R
import com.olive.app.data.errors.errorWithReason
import com.olive.app.ui.session.inviteLimitReached

/** The server's refusal codes each have one cause, so each gets its own sentence. */
internal fun Context.inviteClaimFailure(error: Exception): String {
    if (inviteLimitReached(error)) return getString(R.string.messages_v4_code_too_many)
    val server = error as? FirebaseFunctionsException
    val detail = server?.message.orEmpty()
    val reason = when (server?.code) {
        FirebaseFunctionsException.Code.FAILED_PRECONDITION ->
            if ("account" in detail) R.string.fb_errchat_invite_setup else R.string.fb_errchat_invite_used
        FirebaseFunctionsException.Code.INVALID_ARGUMENT ->
            if ("own" in detail) R.string.fb_errchat_invite_own else R.string.fb_errchat_invite_invalid
        FirebaseFunctionsException.Code.PERMISSION_DENIED -> R.string.fb_errchat_invite_role
        else -> null
    }
    return reason?.let(::getString) ?: errorWithReason(R.string.fb_errchat_invite_claim, error)
}
