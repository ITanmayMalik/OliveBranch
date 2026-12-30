// Users and safe contacts: asks the server to remove, block or unblock a person.
package com.olive.app.data.messaging

import com.google.firebase.functions.FirebaseFunctions
import com.olive.app.data.safety.callJsonObject
import org.json.JSONArray
import org.json.JSONObject

/** Someone this account is or was connected with. */
internal data class ConnectionPerson(val uid: String, val name: String)

/** What happened to this account's own check-in timer. */
internal enum class CheckInAfterRemoval { UNCHANGED, FEWER_PEOPLE, NOBODY_LEFT }

/** @param groups The member names of each open group that both people are still in. */
internal data class ConnectionEnd(val groups: List<List<String>>, val checkIn: CheckInAfterRemoval)

/** Everything ends on the server. An error means that it is not certain that everything ended. */
internal interface ConnectionGateway {
    suspend fun end(uid: String, block: Boolean): ConnectionEnd
    suspend fun unblock(uid: String)
    suspend fun blocked(): List<ConnectionPerson>
}

internal class ConnectionRepository(
    private val functions: () -> FirebaseFunctions = { FirebaseFunctions.getInstance("northamerica-northeast1") },
) : ConnectionGateway {
    override suspend fun end(uid: String, block: Boolean) = connectionEnd(
        functions().callJsonObject(if (block) "connectionBlock" else "connectionRemove", mapOf("uid" to uid)),
    )

    override suspend fun unblock(uid: String) {
        functions().callJsonObject("connectionUnblock", mapOf("uid" to uid))
    }

    override suspend fun blocked() = blockedPeople(functions().callJsonObject("connectionBlockedPeople"))
}

private inline fun <T> JSONArray?.rows(read: (Int) -> T): List<T> = (0 until (this?.length() ?: 0)).map(read)

/** Only a clear "done" counts as finished. */
internal fun connectionEnd(answer: JSONObject): ConnectionEnd {
    check(answer.optBoolean("done")) { "Not finished" }
    val groups = answer.optJSONArray("groups")
    return ConnectionEnd(
        groups.rows { index ->
            val names = groups?.optJSONObject(index)?.optJSONArray("names")
            names.rows { names?.optString(it).orEmpty() }.filter(String::isNotBlank)
        },
        when (answer.optString("checkIn")) {
            "nobody" -> CheckInAfterRemoval.NOBODY_LEFT
            "fewer" -> CheckInAfterRemoval.FEWER_PEOPLE
            else -> CheckInAfterRemoval.UNCHANGED
        },
    )
}

internal fun blockedPeople(answer: JSONObject): List<ConnectionPerson> {
    val people = answer.getJSONArray("people")
    return people.rows { people.getJSONObject(it) }.map { ConnectionPerson(it.getString("uid"), it.optString("username")) }
}
