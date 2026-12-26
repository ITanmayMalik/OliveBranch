// Turns a caught failure into one plain sentence that says what went wrong and what to do.
package com.olive.app.data.errors

import android.content.Context
import android.database.sqlite.SQLiteFullException
import androidx.annotation.StringRes
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.functions.FirebaseFunctionsException
import com.google.firebase.storage.StorageException
import com.olive.app.R
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.UnknownHostException
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLException
import kotlinx.coroutines.TimeoutCancellationException

/** How many nested causes are inspected before giving up. */
private const val MAX_CAUSES = 8

/**
 * Returns the sentence that explains [error].
 *
 * Every sentence is neutral: none names the app, the private area or whether an account exists, so all of them are
 * safe on a cover app. The exception text itself is never shown. Do not use this for a wrong PIN or a trigger.
 *
 * @param error Failure caught by the caller, or null when none was reported.
 * @return String resource with the reason and the next step.
 */
@StringRes
fun errorReasonRes(error: Throwable?): Int =
    generateSequence(error) { it.cause }.take(MAX_CAUSES)
        .firstNotNullOfOrNull(::specificReason)
        ?: R.string.error_reason_unknown

/**
 * Joins what failed with why it failed, such as "Your PIN was not saved. Your phone is out of space. ...".
 *
 * @param what Short sentence naming the action that failed.
 * @param error Failure caught by the caller.
 */
fun Context.errorWithReason(@StringRes what: Int, error: Throwable?): String =
    withReason(what, errorReasonRes(error))

/**
 * Joins two sentences. Chinese sentences already end with a wide full stop, so they need no space.
 *
 * @param what Short sentence naming the action that failed.
 * @param reason Sentence with the reason and the next step.
 */
fun Context.withReason(@StringRes what: Int, @StringRes reason: Int): String {
    val first = getString(what)
    return first + (if (first.endsWith('\u3002')) "" else " ") + getString(reason)
}

/** Reads one failure. Null means it says nothing useful, so its cause is tried next. */
@StringRes
private fun specificReason(error: Throwable): Int? = when (error) {
    is FirebaseNetworkException -> R.string.error_reason_offline
    is FirebaseTooManyRequestsException -> R.string.error_reason_too_many
    is FirebaseAuthException -> authReason(error)
    is FirebaseFirestoreException -> firestoreReason(error.code)
    is FirebaseFunctionsException -> functionsReason(error.code)
    is StorageException -> storageReason(error.errorCode)
    is TimeoutCancellationException, is TimeoutException -> R.string.error_reason_timeout
    is IOException -> ioReason(error)
    is SQLiteFullException -> R.string.error_reason_storage_full
    is OutOfMemoryError -> R.string.error_reason_too_large
    is SecurityException -> R.string.error_reason_phone_permission
    is IllegalStateException, is IllegalArgumentException -> ownCheckReason(error.message.orEmpty())
    else -> if (isStorageFull(error)) R.string.error_reason_storage_full else null
}

@StringRes
private fun authReason(error: FirebaseAuthException): Int? = when (error) {
    is FirebaseAuthRecentLoginRequiredException -> R.string.error_reason_signed_out
    // Also a subclass of the invalid credentials type, so it must be checked first.
    is FirebaseAuthWeakPasswordException -> R.string.error_reason_weak_password
    is FirebaseAuthInvalidCredentialsException -> R.string.error_reason_credentials
    // A missing or disabled account reads the same as an ended session, so nobody can test for accounts.
    is FirebaseAuthInvalidUserException -> R.string.error_reason_signed_out
    is FirebaseAuthUserCollisionException -> R.string.error_reason_exists
    else -> null
}

@StringRes
private fun firestoreReason(code: FirebaseFirestoreException.Code?): Int? = when (code) {
    FirebaseFirestoreException.Code.UNAVAILABLE -> R.string.error_reason_unavailable
    FirebaseFirestoreException.Code.DEADLINE_EXCEEDED -> R.string.error_reason_timeout
    FirebaseFirestoreException.Code.PERMISSION_DENIED -> R.string.error_reason_denied
    FirebaseFirestoreException.Code.UNAUTHENTICATED -> R.string.error_reason_signed_out
    FirebaseFirestoreException.Code.NOT_FOUND -> R.string.error_reason_not_found
    FirebaseFirestoreException.Code.ALREADY_EXISTS -> R.string.error_reason_exists
    FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED -> R.string.error_reason_too_many
    FirebaseFirestoreException.Code.INVALID_ARGUMENT,
    FirebaseFirestoreException.Code.OUT_OF_RANGE -> R.string.error_reason_rejected
    FirebaseFirestoreException.Code.FAILED_PRECONDITION,
    FirebaseFirestoreException.Code.ABORTED -> R.string.error_reason_changed
    else -> null
}

/** The Functions client reports a lost connection as INTERNAL, so that code is left to the cause. */
@StringRes
private fun functionsReason(code: FirebaseFunctionsException.Code?): Int? = when (code) {
    FirebaseFunctionsException.Code.UNAVAILABLE -> R.string.error_reason_unavailable
    FirebaseFunctionsException.Code.DEADLINE_EXCEEDED -> R.string.error_reason_timeout
    FirebaseFunctionsException.Code.PERMISSION_DENIED -> R.string.error_reason_denied
    FirebaseFunctionsException.Code.UNAUTHENTICATED -> R.string.error_reason_signed_out
    FirebaseFunctionsException.Code.NOT_FOUND -> R.string.error_reason_not_found
    FirebaseFunctionsException.Code.ALREADY_EXISTS -> R.string.error_reason_exists
    FirebaseFunctionsException.Code.RESOURCE_EXHAUSTED -> R.string.error_reason_too_many
    FirebaseFunctionsException.Code.INVALID_ARGUMENT,
    FirebaseFunctionsException.Code.OUT_OF_RANGE -> R.string.error_reason_rejected
    FirebaseFunctionsException.Code.FAILED_PRECONDITION,
    FirebaseFunctionsException.Code.ABORTED -> R.string.error_reason_changed
    else -> null
}

@StringRes
private fun storageReason(code: Int): Int? = when (code) {
    StorageException.ERROR_RETRY_LIMIT_EXCEEDED -> R.string.error_reason_timeout
    StorageException.ERROR_NOT_AUTHORIZED -> R.string.error_reason_denied
    StorageException.ERROR_NOT_AUTHENTICATED -> R.string.error_reason_signed_out
    StorageException.ERROR_OBJECT_NOT_FOUND -> R.string.error_reason_not_found
    StorageException.ERROR_QUOTA_EXCEEDED -> R.string.error_reason_unavailable
    else -> null
}

/** A plain IOException can come from a file or the network, so it is only named when the type or text is clear. */
@StringRes
private fun ioReason(error: IOException): Int? {
    val text = error.message.orEmpty()
    return when {
        isStorageFull(error) -> R.string.error_reason_storage_full
        error is InterruptedIOException -> R.string.error_reason_timeout
        error is UnknownHostException || error is SocketException || error is SSLException ->
            R.string.error_reason_offline
        error is FileNotFoundException -> R.string.error_reason_not_found
        listOf("unexpected end of stream", "stream was reset").any { text.contains(it, ignoreCase = true) } ->
            R.string.error_reason_offline
        else -> null
    }
}

/** Reads the few checks this app raises itself, such as "Sign in again before syncing". */
@StringRes
private fun ownCheckReason(text: String): Int? = when {
    text.contains("sign in again", ignoreCase = true) -> R.string.error_reason_signed_out
    text.contains("too large", ignoreCase = true) -> R.string.error_reason_too_large
    else -> null
}

private fun isStorageFull(error: Throwable): Boolean {
    val text = error.message.orEmpty()
    return text.contains("ENOSPC") || text.contains("No space left", ignoreCase = true)
}
