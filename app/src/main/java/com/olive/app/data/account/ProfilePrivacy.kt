// Encrypted private profile fields (issue #32). Same rules as web ProfilePrivacy.ts.
//
// Stored form: encryptedPrivate = {version: 1, sealed}. `sealed` is a SafetyPlanSeal envelope with
// the section name "profile", readable only by the owner. The private fields are never uploaded readable.
package com.olive.app.data.account

import com.olive.app.data.network.decodeJsonObject
import com.olive.app.data.network.encodeToJsonObject
import com.olive.app.security.SafetyPlanSeal
import com.olive.app.security.SealReader
import com.olive.app.security.UnlockedAccountKeyset
import java.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** The mark the storage rules see. They cannot read the file. */
internal const val MARK_CLEAN = "clean"
internal const val MARK_LOCKED = "locked"

internal const val LOCKED_PROFILE_MESSAGE = "Some profile details are encrypted and cannot be opened on this phone. " +
    "Nothing was saved. Sign in again with your password, then try again."

@Serializable
internal data class PrivateParts(
    val abuserName: String = "",
    val situation: String = "",
    val affectedNames: String = "",
    val line1: String = "",
    val line2: String = "",
    val postalCode: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val contacts: List<SafeContact> = emptyList(),
    val safetyIntake: SafetyPlanIntake? = null,
)

/** City, province and country stay readable. */
internal fun UserProfile.privateParts() = PrivateParts(
    abuserName, situation, affectedNames, address.line1, address.line2, address.postalCode,
    address.latitude, address.longitude, contacts, safetyIntake,
)

internal fun UserProfile.withParts(parts: PrivateParts) = copy(
    abuserName = parts.abuserName, situation = parts.situation, affectedNames = parts.affectedNames,
    address = address.copy(
        line1 = parts.line1, line2 = parts.line2, postalCode = parts.postalCode,
        latitude = parts.latitude, longitude = parts.longitude,
    ),
    contacts = parts.contacts, safetyIntake = parts.safetyIntake ?: SafetyPlanIntake(),
)

private val blankParts = UserProfile().withParts(PrivateParts()).privateParts()

/** `over` wins wherever it holds something. */
private fun overlay(base: PrivateParts, over: PrivateParts) = PrivateParts(
    over.abuserName.ifEmpty { base.abuserName }, over.situation.ifEmpty { base.situation },
    over.affectedNames.ifEmpty { base.affectedNames }, over.line1.ifEmpty { base.line1 },
    over.line2.ifEmpty { base.line2 }, over.postalCode.ifEmpty { base.postalCode },
    over.latitude ?: base.latitude, over.longitude ?: base.longitude,
    over.contacts.ifEmpty { base.contacts },
    if (over.safetyIntake?.completed == true || base.safetyIntake == null) over.safetyIntake else base.safetyIntake,
)

/** Keeps the details a phone already opened when a newer copy of the profile could not be opened here. */
internal fun UserProfile.keepingPrivate(previous: UserProfile?) =
    if (!privateLocked || previous == null) this
    else withParts(overlay(previous.privateParts(), privateParts())).copy(privateLocked = previous.privateLocked)

/** Shows what this phone already knew, but stays locked, so an upload still merges with the details in the account. */
internal fun UserProfile.withPrivateFrom(previous: UserProfile?) =
    if (!privateLocked || previous == null) this else keepingPrivate(previous).copy(privateLocked = true)

/** Fills in a locked profile from an opened copy. What was typed on this phone while it was locked wins. */
internal fun UserProfile.openedWith(opened: UserProfile?) =
    if (!privateLocked || opened == null || opened.privateLocked) this
    else withParts(overlay(opened.privateParts(), privateParts())).copy(privateLocked = false)

private fun envelope(value: JsonObject?): String? = runCatching {
    val saved = requireNotNull(value)
    require(saved["version"]?.jsonPrimitive?.intOrNull == 1)
    requireNotNull(saved["sealed"]?.jsonPrimitive?.contentOrNull).also { require(SafetyPlanSeal.isSealed(it)) }
}.getOrNull()

private fun envelopeJson(sealed: String) = buildJsonObject {
    put("version", 1)
    put("sealed", sealed)
}

private fun openParts(sealed: String, uid: String, keyset: UnlockedAccountKeyset?): PrivateParts? = keyset?.let {
    SafetyPlanSeal.open(sealed, uid, "profile", it)?.let { text ->
        runCatching { org.json.JSONObject(text).decodeJsonObject<PrivateParts>() }.getOrNull()
    }
}

private fun sealParts(parts: PrivateParts, uid: String, keyset: UnlockedAccountKeyset) = SafetyPlanSeal.seal(
    parts.encodeToJsonObject().toString(), uid, "profile",
    listOf(SealReader(uid, keyset.keyId, keyset.epoch, Base64.getEncoder().encodeToString(keyset.publicKey.encoded))),
)

/** The stored profile with its private fields filled in, or marked locked when they cannot be opened. */
internal fun openProfile(stored: UserProfile, uid: String, keyset: UnlockedAccountKeyset?): UserProfile {
    val sealed = envelope(stored.encryptedPrivate) ?: return stored.copy(privateLocked = false)
    val parts = openParts(sealed, uid, keyset) ?: return stored.copy(privateLocked = true)
    return stored.withParts(overlay(parts, stored.privateParts())).copy(privateLocked = false)
}

/**
 * What to upload for [next], given what the account holds now. Without the account key, private details cannot be
 * uploaded: this fails, and they stay on the phone until the key opens.
 *
 * @param current The stored profile as it is, or null for a new account.
 * @return The profile to store and the mark for the storage rules.
 */
internal fun prepareProfile(
    next: UserProfile, current: UserProfile?, uid: String, keyset: UnlockedAccountKeyset?,
): Pair<UserProfile, String> {
    val saved = envelope(current?.encryptedPrivate)
    val opened = saved?.let { openParts(it, uid, keyset) }
    // Never write over details that cannot be read here.
    check(keyset == null || saved == null || opened != null) { LOCKED_PROFILE_MESSAGE }
    // A form filled while the details were locked has blanks that must not erase them.
    var parts = next.privateParts()
    if (next.privateLocked && opened != null) parts = overlay(opened, parts)
    val public = next.withParts(blankParts).copy(privateLocked = false)
    if (keyset == null) {
        check(parts == blankParts) { LOCKED_PROFILE_MESSAGE }
        val kept = current?.encryptedPrivate
        return public.copy(encryptedPrivate = kept) to if (kept == null) MARK_CLEAN else MARK_LOCKED
    }
    if (parts == blankParts) {
        // A newer format this build does not know is kept.
        return public.copy(encryptedPrivate = current?.encryptedPrivate?.takeIf { saved == null }) to MARK_CLEAN
    }
    val sealed = if (saved != null && opened == parts) saved else sealParts(parts, uid, keyset)
    // Opened here before anything is uploaded, so a copy that cannot be read never replaces one that can.
    check(openParts(sealed, uid, keyset) == parts) { LOCKED_PROFILE_MESSAGE }
    return public.copy(encryptedPrivate = envelopeJson(sealed)) to MARK_LOCKED
}
