// Reads and changes staff shifts, and records what a ticket owner wants while staff are away.
package com.olive.app.data.messaging

import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.data.safety.callJsonObject
import org.json.JSONObject

/** The signed in staff member's shift as confirmed by the server. */
internal data class StaffShift(
    val available: Boolean,
    val shiftEndsAt: Long,
    val clockedOutAt: Long,
    val openChats: Int,
)

/** The server understood the request but its current state does not allow it. */
internal class StaffShiftRefusedException(cause: Throwable? = null) :
    IllegalStateException("The server refused this change.", cause)

/** Callable Functions verify the role, ticket owner, and clock-out window on every request. */
internal class StaffShiftRepository(
    private val functions: FirebaseFunctions = FirebaseFunctions.getInstance("northamerica-northeast1"),
) {
    /**
     * Loads the signed in staff member's shift.
     */
    suspend fun status(): StaffShift = shift(mapOf("action" to "status"))

    /**
     * Starts, resumes, or extends the shift.
     *
     * @param endsAt When the shift ends, in epoch milliseconds.
     */
    suspend fun start(endsAt: Long): StaffShift = shift(mapOf("action" to "start", "endsAt" to endsAt))

    /**
     * Ends the shift for now. The server refuses this until shortly before the shift ends.
     */
    suspend fun clockOut(): StaffShift = shift(mapOf("action" to "clockOut"))

    /**
     * Records that the ticket owner wants to wait for the same staff member.
     *
     * @param conversationId Support ticket whose staff member clocked out.
     */
    suspend fun waitForStaff(conversationId: String) {
        call("conversationStaffChoice", mapOf("conversationId" to conversationId, "action" to "wait"))
    }

    /**
     * Replaces the clocked-out staff member in the same ticket.
     *
     * @param conversationId Support ticket that needs a new staff member.
     */
    suspend fun requestNewStaff(conversationId: String) {
        call("conversationStaffChoice", mapOf("conversationId" to conversationId, "action" to "request"))
    }

    /**
     * Runs one shift action and reads the returned shift.
     *
     * @param data Action name and its arguments.
     */
    private suspend fun shift(data: Map<String, Any>): StaffShift {
        val result = call("staffShift", data)
        return StaffShift(
            available = result.optBoolean("available"),
            shiftEndsAt = result.optLong("shiftEndsAt"),
            clockedOutAt = result.optLong("clockedOutAt"),
            openChats = result.optInt("openChats"),
        )
    }

    /**
     * Separates a refusal, which the user can understand, from connection problems.
     *
     * @param name Callable to run.
     * @param data Arguments forwarded to the callable.
     */
    private suspend fun call(name: String, data: Map<String, Any>): JSONObject = try {
        functions.callJsonObject(name, data)
    } catch (failure: FirebaseFunctionsException) {
        if (failure.code == FirebaseFunctionsException.Code.FAILED_PRECONDITION) throw StaffShiftRefusedException(failure)
        throw failure
    }
}
