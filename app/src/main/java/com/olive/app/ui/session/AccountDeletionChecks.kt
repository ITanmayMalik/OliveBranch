// Checks the typed username of an account deletion and explains why the server refused one.
package com.olive.app.ui.session

import android.content.Context
import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.R
import com.olive.app.data.errors.errorWithReason

/** True when the typed text is this username. Capitals, spaces around it and a leading @ do not matter. */
internal fun confirmsUsername(typed: String, username: String): Boolean =
    username.isNotBlank() && typed.trim().removePrefix("@").equals(username, ignoreCase = true)

/** The server says why it refused a deletion, so the admin does not read a general error. */
internal fun accountDeletionError(context: Context, error: Throwable): String {
    val refusal = generateSequence(error) { it.cause }.take(8).filterIsInstance<FirebaseFunctionsException>().firstOrNull()
    val text = when ((refusal?.details as? Map<*, *>)?.get("reason")) {
        "open_emergency" -> R.string.account_delete_open_emergency
        "last_admin" -> R.string.account_delete_last_admin
        "admin_busy" -> R.string.account_delete_admin_busy
        "username_mismatch" -> R.string.account_delete_mismatch
        "incomplete" -> R.string.account_delete_incomplete
        "gone" -> R.string.account_delete_gone
        "protected" -> R.string.account_delete_protected
        else -> return context.errorWithReason(R.string.err_account_delete, error)
    }
    return context.getString(text)
}
