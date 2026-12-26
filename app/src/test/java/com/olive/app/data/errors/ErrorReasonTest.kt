// Tests that each kind of failure is explained by its own sentence.
package com.olive.app.data.errors

import android.database.sqlite.SQLiteFullException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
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
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ErrorReasonTest {
    private fun functions(code: FirebaseFunctionsException.Code, cause: Throwable? = null) =
        mock(FirebaseFunctionsException::class.java).also {
            `when`(it.code).thenReturn(code)
            `when`(it.cause).thenReturn(cause)
        }

    private fun storage(code: Int, cause: Throwable? = null) = mock(StorageException::class.java).also {
        `when`(it.errorCode).thenReturn(code)
        `when`(it.cause).thenReturn(cause)
    }

    private fun check(expected: Int, error: Throwable?) =
        assertEquals("Wrong reason for $error", expected, errorReasonRes(error))

    @Test
    fun firestoreCodesHaveTheirOwnReason() {
        mapOf(
            FirebaseFirestoreException.Code.UNAVAILABLE to R.string.error_reason_unavailable,
            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED to R.string.error_reason_timeout,
            FirebaseFirestoreException.Code.PERMISSION_DENIED to R.string.error_reason_denied,
            FirebaseFirestoreException.Code.UNAUTHENTICATED to R.string.error_reason_signed_out,
            FirebaseFirestoreException.Code.NOT_FOUND to R.string.error_reason_not_found,
            FirebaseFirestoreException.Code.ALREADY_EXISTS to R.string.error_reason_exists,
            FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED to R.string.error_reason_too_many,
            FirebaseFirestoreException.Code.INVALID_ARGUMENT to R.string.error_reason_rejected,
            FirebaseFirestoreException.Code.FAILED_PRECONDITION to R.string.error_reason_changed,
            FirebaseFirestoreException.Code.INTERNAL to R.string.error_reason_unknown,
        ).forEach { (code, expected) -> check(expected, FirebaseFirestoreException("Synthetic", code)) }
    }

    @Test
    fun functionsCodesHaveTheirOwnReasonAndInternalUsesItsCause() {
        mapOf(
            FirebaseFunctionsException.Code.UNAVAILABLE to R.string.error_reason_unavailable,
            FirebaseFunctionsException.Code.DEADLINE_EXCEEDED to R.string.error_reason_timeout,
            FirebaseFunctionsException.Code.PERMISSION_DENIED to R.string.error_reason_denied,
            FirebaseFunctionsException.Code.UNAUTHENTICATED to R.string.error_reason_signed_out,
            FirebaseFunctionsException.Code.NOT_FOUND to R.string.error_reason_not_found,
            FirebaseFunctionsException.Code.ALREADY_EXISTS to R.string.error_reason_exists,
            FirebaseFunctionsException.Code.RESOURCE_EXHAUSTED to R.string.error_reason_too_many,
            FirebaseFunctionsException.Code.INVALID_ARGUMENT to R.string.error_reason_rejected,
            FirebaseFunctionsException.Code.ABORTED to R.string.error_reason_changed,
            FirebaseFunctionsException.Code.INTERNAL to R.string.error_reason_unknown,
        ).forEach { (code, expected) -> check(expected, functions(code)) }
        check(
            R.string.error_reason_offline,
            functions(FirebaseFunctionsException.Code.INTERNAL, UnknownHostException("host")),
        )
    }

    @Test
    fun storageCodesHaveTheirOwnReasonAndUnknownUsesItsCause() {
        mapOf(
            StorageException.ERROR_RETRY_LIMIT_EXCEEDED to R.string.error_reason_timeout,
            StorageException.ERROR_NOT_AUTHORIZED to R.string.error_reason_denied,
            StorageException.ERROR_NOT_AUTHENTICATED to R.string.error_reason_signed_out,
            StorageException.ERROR_OBJECT_NOT_FOUND to R.string.error_reason_not_found,
            StorageException.ERROR_QUOTA_EXCEEDED to R.string.error_reason_unavailable,
            StorageException.ERROR_UNKNOWN to R.string.error_reason_unknown,
        ).forEach { (code, expected) -> check(expected, storage(code)) }
        check(
            R.string.error_reason_offline,
            storage(StorageException.ERROR_UNKNOWN, ConnectException("refused")),
        )
    }

    @Test
    fun signInFailuresHaveAReasonWithoutRevealingWhetherAnAccountExists() {
        check(R.string.error_reason_offline, FirebaseNetworkException("Synthetic"))
        check(R.string.error_reason_too_many, FirebaseTooManyRequestsException("Synthetic"))
        check(R.string.error_reason_credentials, FirebaseAuthInvalidCredentialsException("ERROR_WRONG_PASSWORD", "x"))
        check(R.string.error_reason_weak_password, FirebaseAuthWeakPasswordException("ERROR_WEAK_PASSWORD", "x", "short"))
        check(R.string.error_reason_signed_out, FirebaseAuthRecentLoginRequiredException("ERROR_REQUIRES_RECENT_LOGIN", "x"))
        check(R.string.error_reason_exists, FirebaseAuthUserCollisionException("ERROR_EMAIL_ALREADY_IN_USE", "x"))
        // A missing, disabled and expired account must read the same.
        for (code in listOf("ERROR_USER_NOT_FOUND", "ERROR_USER_DISABLED", "ERROR_USER_TOKEN_EXPIRED")) {
            check(R.string.error_reason_signed_out, FirebaseAuthInvalidUserException(code, "x"))
        }
    }

    @Test
    fun phoneAndNetworkFailuresHaveTheirOwnReason() {
        check(R.string.error_reason_offline, UnknownHostException("host"))
        check(R.string.error_reason_offline, ConnectException("refused"))
        check(R.string.error_reason_offline, SSLHandshakeException("closed"))
        check(R.string.error_reason_offline, IOException("unexpected end of stream on https"))
        check(R.string.error_reason_timeout, SocketTimeoutException("slow"))
        check(R.string.error_reason_not_found, FileNotFoundException("gone"))
        check(R.string.error_reason_storage_full, IOException("write failed: ENOSPC (No space left on device)"))
        check(R.string.error_reason_storage_full, FileNotFoundException("open failed: ENOSPC"))
        check(R.string.error_reason_storage_full, SQLiteFullException("full"))
        check(R.string.error_reason_too_large, OutOfMemoryError())
        check(R.string.error_reason_phone_permission, SecurityException("denied"))
        check(R.string.error_reason_signed_out, IllegalStateException("Sign in again before syncing"))
        check(R.string.error_reason_signed_out, IllegalArgumentException("Sign in again before checking recovery"))
        check(R.string.error_reason_too_large, IllegalStateException("Profile is too large"))
        check(R.string.error_reason_offline, RuntimeException("wrapped", UnknownHostException("host")))
    }

    @Test
    fun coroutineTimeoutIsATimeout() {
        val timeout = runCatching { runBlocking { withTimeout(1) { delay(1_000) } } }.exceptionOrNull()
        assertTrue(timeout is TimeoutCancellationException)
        check(R.string.error_reason_timeout, timeout)
    }

    @Test
    fun unknownFailuresStillGiveANextStepAndNeverGuessOrShowRawText() {
        check(R.string.error_reason_unknown, null)
        check(R.string.error_reason_unknown, IOException("odd file"))
        check(R.string.error_reason_unknown, RuntimeException("Synthetic internal detail"))
        val context = RuntimeEnvironment.getApplication()
        val text = context.errorWithReason(R.string.err_pin_save, RuntimeException("Synthetic internal detail"))
        assertFalse(text.contains("Synthetic"))
        assertEquals(
            "${context.getString(R.string.err_pin_save)} ${context.getString(R.string.error_reason_unknown)}",
            text,
        )
    }

    @Test
    fun noReasonNamesThePrivateApp() {
        val context = RuntimeEnvironment.getApplication()
        val reasons = R.string::class.java.fields.filter { it.name.startsWith("error_reason_") }
        assertTrue(reasons.size >= 15)
        for (field in reasons) {
            val text = context.getString(field.getInt(null))
            for (word in listOf("olive", "branch", "private", "safe", "cover", "pin")) {
                assertFalse("${field.name} says $word", Regex("\\b$word\\b", RegexOption.IGNORE_CASE).containsMatchIn(text))
            }
        }
    }
}
