package com.olive.app.data.emergency

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.appcheck.AppCheckToken
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GetTokenResult
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import com.google.firebase.functions.HttpsCallableReference
import com.google.firebase.functions.HttpsCallableResult
import org.mockito.Mockito.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

/** A server stub that records every id it is asked to start. No Firebase project is contacted. */
internal class EmergencyAlertFixture(context: Context) {
    val store = EmergencyAlertStore(context)
    val sentIds = mutableListOf<String>()
    var clock = 1_800_000_000_000L
    var signedIn: String? = "owner"
    var appCheckFailure: Exception? = null
    var duringCall: () -> Unit = {}
    var answer: () -> Task<HttpsCallableResult> = { success(mapOf("adminCount" to 2)) }

    private val functions = mock(FirebaseFunctions::class.java)
    private val auth = mock(FirebaseAuth::class.java)
    private val appCheck = mock(FirebaseAppCheck::class.java)
    val sender = EmergencyAlertSender(context, { functions }, { auth }, { appCheck }, { clock })

    init {
        val callable = mock(HttpsCallableReference::class.java)
        `when`(functions.getHttpsCallable("emergencyStart")).thenReturn(callable)
        `when`(callable.call(any())).thenAnswer { call ->
            sentIds += (call.arguments[0] as Map<*, *>)["id"] as String
            duringCall()
            answer()
        }
        `when`(auth.currentUser).thenAnswer {
            signedIn?.let { uid ->
                val user = mock(FirebaseUser::class.java)
                org.mockito.Mockito.doReturn(uid).`when`(user).uid
                org.mockito.Mockito.doReturn(Tasks.forResult(mock(GetTokenResult::class.java))).`when`(user).getIdToken(false)
                user
            }
        }
        `when`(appCheck.getAppCheckToken(false)).thenAnswer {
            appCheckFailure?.let { failure -> Tasks.forException<AppCheckToken>(failure) }
                ?: Tasks.forResult(mock(AppCheckToken::class.java))
        }
    }

    companion object {
        fun success(data: Any?): Task<HttpsCallableResult> = Tasks.forResult(
            HttpsCallableResult::class.java.getConstructor(Any::class.java).newInstance(data),
        )

        fun failure(code: FirebaseFunctionsException.Code, cause: Throwable? = null): Task<HttpsCallableResult> {
            val error = mock(FirebaseFunctionsException::class.java)
            org.mockito.Mockito.doReturn(code).`when`(error).code
            org.mockito.Mockito.doReturn(cause).`when`(error).cause
            return Tasks.forException(error)
        }
    }
}
