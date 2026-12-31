// Says why a call could not start or continue, without showing what the call service wrote.
package com.olive.app.ui.users.shared.navigation

import android.content.Context
import com.olive.app.R
import com.olive.app.data.errors.errorWithReason
import com.olive.app.data.messaging.VoipApiException
import com.olive.app.data.messaging.VoipEncryptionException

/** One sentence for a failed call, with the next step. */
internal fun Context.callFailureText(error: Throwable): String {
    val known = when {
        error is VoipEncryptionException || (error as? VoipApiException)?.errorCode == "call_not_encrypted" ->
            R.string.call_not_protected
        error is VoipApiException -> when (error.statusCode) {
            401 -> R.string.voip_sign_in_again
            403 -> R.string.fb_errchat_call_denied
            404, 410 -> R.string.fb_errchat_call_gone
            409 -> R.string.fb_errchat_call_busy
            426 -> R.string.call_update_app
            429 -> R.string.fb_errchat_call_limit
            in 500..599 -> R.string.fb_errchat_call_server
            else -> null
        }
        error is java.net.SocketTimeoutException -> R.string.voip_timeout
        error.message.orEmpty().contains("Microphone permission") -> R.string.fb_errchat_call_mic
        else -> null
    }
    return known?.let(::getString) ?: errorWithReason(R.string.fb_errchat_call_failed, error)
}
