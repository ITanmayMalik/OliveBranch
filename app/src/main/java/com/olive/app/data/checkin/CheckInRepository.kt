// Talks to the server that runs the check-in timer, so it keeps going when this phone is off.
package com.olive.app.data.checkin

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.functions.FirebaseFunctions
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.tasks.await

/** Messages locked for one person. The server can deliver them but cannot read them. */
internal data class CheckInRecipient(
    val uid: String,
    val conversationId: String,
    val alert: String,
    val place: String?,
)

internal interface CheckInGateway {
    suspend fun start(id: String, minutes: Int, people: List<CheckInRecipient>): CheckIn
    suspend fun end(id: String, outcome: CheckInState): CheckIn
    suspend fun extend(id: String, minutes: Int, dueAt: Long): CheckIn
    suspend fun updatePlaces(id: String, places: Map<String, String>): CheckIn

    /** Follows the timer. The second value is true while the phone is only repeating what it last knew. */
    fun observe(uid: String, onChange: (CheckIn?, Boolean) -> Unit, onError: (Exception) -> Unit): AutoCloseable
}

internal fun defaultCheckInGateway(): CheckInGateway = CheckInRepository()

internal class CheckInRepository(
    private val functions: FirebaseFunctions = FirebaseFunctions.getInstance("northamerica-northeast1"),
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance(),
) : CheckInGateway {
    override suspend fun start(id: String, minutes: Int, people: List<CheckInRecipient>) = call(
        "start", id, "minutes" to minutes,
        "people" to people.map {
            mapOf("uid" to it.uid, "conversationId" to it.conversationId, "alert" to it.alert, "place" to it.place.orEmpty())
        },
    )

    override suspend fun end(id: String, outcome: CheckInState) = call("end", id, "outcome" to outcome.name)

    override suspend fun extend(id: String, minutes: Int, dueAt: Long) =
        call("extend", id, "minutes" to minutes, "dueAt" to dueAt)

    override suspend fun updatePlaces(id: String, places: Map<String, String>) =
        call("place", id, "places" to places.map { (uid, place) -> mapOf("uid" to uid, "place" to place) })

    override fun observe(uid: String, onChange: (CheckIn?, Boolean) -> Unit, onError: (Exception) -> Unit): AutoCloseable {
        val registration = firestore.collection("checkIns").document(uid)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null) onError(error)
                else if (snapshot != null) onChange(checkInFrom(snapshot.data), snapshot.metadata.isFromCache)
            }
        return AutoCloseable { registration.remove() }
    }

    private suspend fun call(action: String, id: String, vararg values: Pair<String, Any>): CheckIn {
        val callable = functions.getHttpsCallable("checkIn")
        // The person is waiting for a clear answer.
        callable.setTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        val answer = callable.call(mapOf("action" to action, "id" to id) + values).await().data
        return checkNotNull(checkInFrom(answer as? Map<*, *>)) { "Unknown check-in answer" }
    }

    private companion object {
        const val TIMEOUT_SECONDS = 25L
    }
}
