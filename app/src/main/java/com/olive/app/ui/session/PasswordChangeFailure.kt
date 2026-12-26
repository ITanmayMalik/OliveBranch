// Explains why an account password was not changed.
package com.olive.app.ui.session

import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.olive.app.R
import com.olive.app.data.errors.errorWithReason
import com.olive.app.data.errors.withReason

/**
 * Says why the password stayed the same. The person is already signed in, so a wrong current password is named.
 *
 * @param failure Failure raised before the new password was accepted.
 */
internal fun SessionRuntime.passwordChangeFailure(failure: Exception): String {
    val wrongCurrent = generateSequence<Throwable>(failure) { it.cause }.take(8).any {
        (it is FirebaseAuthInvalidCredentialsException && it !is FirebaseAuthWeakPasswordException) ||
            it.message == "Current password is incorrect"
    }
    return when {
        wrongCurrent -> application.getString(R.string.err_current_password)
        failure is FirebaseAuthWeakPasswordException ->
            application.errorWithReason(R.string.err_password_change, failure)
        else -> application.withReason(
            R.string.err_password_change,
            passwordRecovery.passwordRecoveryFailureRes(failure, R.string.error_reason_unknown),
        )
    }
}
