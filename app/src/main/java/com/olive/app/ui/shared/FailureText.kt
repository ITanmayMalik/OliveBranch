// Puts a feature's own failure sentence together with the known reason behind it.
package com.olive.app.ui.shared

import android.content.Context
import androidx.annotation.StringRes
import com.olive.app.R
import com.olive.app.data.errors.errorReasonRes

/**
 * Returns [what], followed by why it happened when the reason is known.
 * The raw exception text is never included.
 *
 * @param what Sentence that says what failed and what to do.
 * @param error Failure caught by the caller.
 */
internal fun Context.failureText(what: String, error: Throwable?): String {
    val reason = errorReasonRes(error)
    return if (reason == R.string.error_reason_unknown) what else "$what ${getString(reason)}"
}

/** Same as [failureText] for a string resource. */
internal fun Context.failureText(@StringRes what: Int, error: Throwable?): String = failureText(getString(what), error)
