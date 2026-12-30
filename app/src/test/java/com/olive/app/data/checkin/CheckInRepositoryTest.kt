package com.olive.app.data.checkin

import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.EventListener
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.SnapshotMetadata
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.HttpsCallableReference
import com.google.firebase.functions.HttpsCallableResult
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.any
import org.mockito.Mockito.anyMap
import org.mockito.Mockito.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CheckInRepositoryTest {
    private val functions = mock(FirebaseFunctions::class.java)
    private val firestore = mock(FirebaseFirestore::class.java)
    private val repository = CheckInRepository(functions, firestore)
    private val active = mapOf("id" to "timer", "state" to "ACTIVE", "dueAt" to 5_000L, "recipientUids" to listOf("ana"))

    private fun reply(answer: Any): HttpsCallableReference = mock(HttpsCallableReference::class.java).also { endpoint ->
        val result = HttpsCallableResult::class.java.getConstructor(Any::class.java).newInstance(answer)
        `when`(endpoint.call(anyMap<String, Any>())).thenReturn(Tasks.forResult(result))
        `when`(functions.getHttpsCallable("checkIn")).thenReturn(endpoint)
    }

    @Test
    fun startSendsLockedMessagesAndAnEmptyPlaceWhenNoneWasChosen() = runBlocking<Unit> {
        val endpoint = reply(active)
        val started = repository.start("timer", 60, listOf(
            CheckInRecipient("ana", "chat-a", "locked-a", "locked-place"), CheckInRecipient("ben", "chat-b", "locked-b", null),
        ))
        assertEquals(CheckIn("timer", CheckInState.ACTIVE, 5_000L, listOf("ana")), started)
        verify(endpoint).setTimeout(25L, TimeUnit.SECONDS)
        verify(endpoint).call(mapOf(
            "action" to "start", "id" to "timer", "minutes" to 60,
            "people" to listOf(
                mapOf("uid" to "ana", "conversationId" to "chat-a", "alert" to "locked-a", "place" to "locked-place"),
                mapOf("uid" to "ben", "conversationId" to "chat-b", "alert" to "locked-b", "place" to ""),
            ),
        ))
    }

    @Test
    fun endExtendAndPlaceNameTheTimerTheyChange() = runBlocking<Unit> {
        val endpoint = reply(active)
        repository.end("timer", CheckInState.CANCELLED)
        verify(endpoint).call(mapOf("action" to "end", "id" to "timer", "outcome" to "CANCELLED"))
        repository.extend("timer", 15, 5_000L)
        verify(endpoint).call(mapOf("action" to "extend", "id" to "timer", "minutes" to 15, "dueAt" to 5_000L))
        repository.updatePlaces("timer", mapOf("ana" to "locked"))
        verify(endpoint).call(mapOf(
            "action" to "place", "id" to "timer", "places" to listOf(mapOf("uid" to "ana", "place" to "locked")),
        ))
    }

    @Test
    fun anAnswerThisVersionDoesNotUnderstandIsAFailureNotASuccess() = runBlocking<Unit> {
        for (answer in listOf("ok", emptyMap<String, Any>(), active + ("state" to "PAUSED"))) {
            reply(answer)
            val failure = runCatching { repository.end("timer", CheckInState.OK) }.exceptionOrNull()
            assertTrue("Accepted $answer", failure is IllegalStateException)
        }
    }

    @Test
    fun reachNeedsAClearAnswerForEveryPerson() = runBlocking<Unit> {
        reply(mapOf("reach" to mapOf("ana" to true, "ben" to false)))
        assertEquals(mapOf("ana" to true, "ben" to false), repository.canReach(listOf("ana", "ben")))
        for (answer in listOf("ok", active, mapOf("reach" to mapOf("ana" to true)))) {
            reply(answer)
            val failure = runCatching { repository.canReach(listOf("ana", "ben")) }.exceptionOrNull()
            assertTrue("Accepted $answer", failure is IllegalStateException)
        }
    }

    @Test
    fun observingTellsCachedAndServerCopiesApartAndStopsWhenClosed() {
        val rows = mock(CollectionReference::class.java)
        val row = mock(DocumentReference::class.java)
        val registration = mock(ListenerRegistration::class.java)
        `when`(firestore.collection("checkIns")).thenReturn(rows)
        `when`(rows.document("owner")).thenReturn(row)
        `when`(row.addSnapshotListener(eq(MetadataChanges.INCLUDE), any<EventListener<DocumentSnapshot>>())).thenReturn(registration)
        val changes = mutableListOf<Pair<CheckIn?, Boolean>>()
        val errors = mutableListOf<Exception>()
        val subscription = repository.observe("owner", { value, cached -> changes += value to cached }, { errors += it })
        val captured = ArgumentCaptor.captor<EventListener<DocumentSnapshot>>()
        verify(row).addSnapshotListener(eq(MetadataChanges.INCLUDE), captured.capture())

        fun snapshot(data: Map<String, Any>?, cached: Boolean) = mock(DocumentSnapshot::class.java).also {
            val metadata = mock(SnapshotMetadata::class.java)
            `when`(metadata.isFromCache).thenReturn(cached)
            `when`(it.metadata).thenReturn(metadata)
            `when`(it.data).thenReturn(data)
        }
        captured.value.onEvent(snapshot(null, cached = true), null)
        captured.value.onEvent(snapshot(active, cached = false), null)
        assertEquals(listOf(null to true, CheckIn("timer", CheckInState.ACTIVE, 5_000L, listOf("ana")) to false), changes)

        val denied = FirebaseFirestoreException("Synthetic", FirebaseFirestoreException.Code.PERMISSION_DENIED)
        captured.value.onEvent(null, denied)
        assertEquals(listOf<Exception>(denied), errors)
        assertEquals(2, changes.size)
        verify(registration, never()).remove()
        subscription.close()
        verify(registration).remove()
    }
}
