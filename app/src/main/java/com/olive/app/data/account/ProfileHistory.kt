// Encrypts the old and new values of private fields in the activity history kept in the account (issue #32).
// The copy in the phone's vault stays as it is, which the vault already encrypts.
package com.olive.app.data.account

import com.olive.app.security.SafetyPlanSeal
import com.olive.app.security.SealReader
import com.olive.app.security.UnlockedAccountKeyset
import java.util.Base64
import org.json.JSONObject

private val privateHistoryFields = setOf(
    "People experiencing abuse", "Abuser's name", "Situation", "Street address", "Apartment / unit",
    "Postal / ZIP", "Safe contacts",
)

/** Changes each old and new value of a private field, or returns null when nothing changed. */
private fun mapPrivateValues(json: String, change: (String) -> String): String? {
    val record = JSONObject(json)
    val changes = record.optJSONArray("changes") ?: return null
    var changed = false
    for (index in 0 until changes.length()) {
        val row = changes.optJSONObject(index) ?: continue
        if (row.optString("field") !in privateHistoryFields) continue
        listOf("before", "after").forEach { key ->
            val value = row.optString(key)
            if (value.isEmpty()) return@forEach
            val next = change(value)
            if (next != value) {
                row.put(key, next)
                changed = true
            }
        }
    }
    return if (changed) record.toString(2) else null
}

/** Whether the record holds values that must be sealed before it leaves the phone. */
internal fun hasPrivateValues(json: String) =
    mapPrivateValues(json) { if (SafetyPlanSeal.isSealed(it)) it else "" } != null

/** The record with readable private values sealed for its owner, or null when there are none. */
internal fun sealHistory(json: String, uid: String, keyset: UnlockedAccountKeyset): String? = mapPrivateValues(json) {
    if (SafetyPlanSeal.isSealed(it)) return@mapPrivateValues it
    val reader = SealReader(
        uid, keyset.keyId, keyset.epoch, Base64.getEncoder().encodeToString(keyset.publicKey.encoded),
    )
    val sealed = SafetyPlanSeal.seal(it, uid, "history", listOf(reader))
    // Opened before it is used, so a value that cannot be read never replaces one that can.
    check(SafetyPlanSeal.open(sealed, uid, "history", keyset) == it) { LOCKED_PROFILE_MESSAGE }
    sealed
}

/** The record with sealed values opened. One that cannot be opened reads as encrypted, never as empty. */
internal fun openHistory(json: String, uid: String, keyset: UnlockedAccountKeyset?): String = mapPrivateValues(json) {
    if (!SafetyPlanSeal.isSealed(it)) it
    else keyset?.let { keys -> SafetyPlanSeal.open(it, uid, "history", keys) } ?: "Encrypted"
} ?: json

internal fun hasSealedHistory(json: String) = json.contains("oliveSealed")
