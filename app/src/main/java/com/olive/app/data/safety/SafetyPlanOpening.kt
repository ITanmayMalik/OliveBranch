// Safe app users and support staff, opens encrypted safety plan sections on this phone.
package com.olive.app.data.safety

import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.olive.app.data.account.AccountKeysetRepository
import com.olive.app.data.account.privateEntryKeys
import com.olive.app.security.AccountKeysetLocalStore
import com.olive.app.security.EncryptedVault
import com.olive.app.security.SafetyPlanSeal
import com.olive.app.security.UnlockedAccountKeyset

/** The signed in account and its keys, or null when this phone cannot open them without asking. */
internal suspend fun signedInKeys(): UnlockedAccountKeyset? {
    val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return null
    val vault = EncryptedVault(FirebaseApp.getInstance().applicationContext, "firebase")
    return privateEntryKeys(AccountKeysetLocalStore(vault), AccountKeysetRepository())(uid)
}

/**
 * Decrypts the encrypted sections of a plan. A plan without any is returned at once, without looking for keys.
 * A section that cannot be opened is marked locked, so it is never taken for an empty one or written over.
 *
 * @param plan Plan as the server holds it.
 * @param keys Finds the keys of the signed in account.
 */
internal suspend fun openSafetyPlan(
    plan: SafetyPlan,
    keys: suspend () -> UnlockedAccountKeyset? = ::signedInKeys,
): SafetyPlan {
    if (plan.fields.values.none { SafetyPlanSeal.isSealed(it.value) } &&
        plan.pendingConflicts.values.none { SafetyPlanSeal.isSealed(it.value) }
    ) return plan
    val keyset = keys()
    fun open(key: String, value: String) = keyset?.let { SafetyPlanSeal.open(value, plan.ownerUid, key, it) }
    return plan.copy(
        fields = plan.fields.mapValues { (key, field) ->
            if (!SafetyPlanSeal.isSealed(field.value)) field
            else {
                val text = open(key, field.value)
                field.copy(
                    value = text.orEmpty(), sealed = true, locked = text == null,
                    sealedFor = sealedForNames(field.value),
                )
            }
        },
        pendingConflicts = plan.pendingConflicts.mapValues { (key, proposal) ->
            if (!SafetyPlanSeal.isSealed(proposal.value)) proposal
            else {
                val text = open(key, proposal.value)
                proposal.copy(value = text.orEmpty(), locked = text == null)
            }
        },
    )
}
