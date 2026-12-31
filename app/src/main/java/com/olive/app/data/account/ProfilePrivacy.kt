// Encrypted private profile fields (issue #32). Same rules as web ProfilePrivacy.ts.
//
// Stored form: encryptedPrivate = {version: 1, sealed, verifiedAt?, cleaned?}. `sealed` is a SafetyPlanSeal
// envelope with the section name "profile", readable only by the owner. Until `cleaned`, the readable fields are
// kept and are the authority, so an older app's edit is never lost. After it, the envelope is the authority and a
// readable value an older app typed still wins over it.
package com.olive.app.data.account

import com.olive.app.data.network.decodeJsonObject
import com.olive.app.data.network.encodeToJsonObject
import com.olive.app.security.SafetyPlanSeal
import com.olive.app.security.SealReader
import com.olive.app.security.UnlockedAccountKeyset
import java.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Which parts of the encryption rollout the server has switched on. */
internal data class EncryptionSwitches(
    val encryptProfiles: Boolean = false,
    val encryptPlans: Boolean = false,
    val cleanupReadable: Boolean = false,
    val refuseReadable: Boolean = false,
    /** Server time when asked. */
    val now: Long = 0L,
)

/** The mark the storage rules see. They cannot read the file. */
internal const val MARK_COPY = "copy"
internal const val MARK_CLEAN = "clean"
internal const val MARK_LOCKED = "locked"

internal const val CLEANUP_WAIT_MS = 30L * 24 * 60 * 60 * 1000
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

private data class Envelope(val sealed: String, val verifiedAt: Long?, val cleaned: Boolean)

private fun envelope(value: JsonObject?): Envelope? = runCatching {
    val saved = requireNotNull(value)
    require(saved["version"]?.jsonPrimitive?.intOrNull == 1)
    val sealed = requireNotNull(saved["sealed"]?.jsonPrimitive?.contentOrNull)
    require(SafetyPlanSeal.isSealed(sealed))
    Envelope(
        sealed, saved["verifiedAt"]?.jsonPrimitive?.longOrNull,
        saved["cleaned"]?.jsonPrimitive?.booleanOrNull == true,
    )
}.getOrNull()

private fun envelopeJson(sealed: String, verifiedAt: Long?, cleaned: Boolean) = buildJsonObject {
    put("version", 1)
    put("sealed", sealed)
    verifiedAt?.let { put("verifiedAt", it) }
    if (cleaned) put("cleaned", true)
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

/** Whether the stored profile has readable fields removed, so keys are needed to show it. */
internal fun UserProfile.privateCleaned() = envelope(encryptedPrivate)?.cleaned == true

/** The stored profile with its private fields filled in, or marked locked when they cannot be opened. */
internal fun openProfile(stored: UserProfile, uid: String, keyset: UnlockedAccountKeyset?): UserProfile {
    val saved = envelope(stored.encryptedPrivate)?.takeIf { it.cleaned } ?: return stored.copy(privateLocked = false)
    val parts = openParts(saved.sealed, uid, keyset) ?: return stored.copy(privateLocked = true)
    return stored.withParts(overlay(parts, stored.privateParts())).copy(privateLocked = false)
}

/**
 * What to upload for [next], given what the account holds now.
 *
 * @param current The stored profile as it is, or null for a new account.
 * @param switches Null when the server could not be asked. The stored form is then kept.
 * @return The profile to store and the mark for the storage rules.
 */
internal fun prepareProfile(
    next: UserProfile, current: UserProfile?, currentMark: String?, uid: String,
    switches: EncryptionSwitches?, keyset: UnlockedAccountKeyset?,
): Pair<UserProfile, String?> {
    val saved = envelope(current?.encryptedPrivate)
    val unknown = current?.encryptedPrivate?.takeIf { saved == null }
    val opened = saved?.let { openParts(it.sealed, uid, keyset) }
    // Never write over details that cannot be read here.
    check(!(saved?.cleaned == true && opened == null)) { LOCKED_PROFILE_MESSAGE }
    // A form filled while the details were locked has blanks that must not erase them.
    var parts = next.privateParts()
    if (next.privateLocked && opened != null) parts = overlay(opened, parts)
    val readable = next.withParts(parts).copy(privateLocked = false, encryptedPrivate = unknown)
    val encrypt = switches?.encryptProfiles ?: (saved != null)
    if (!encrypt) return readable to if (currentMark == MARK_LOCKED) MARK_CLEAN else null
    // Not ready on this phone. An older envelope stays, and the readable fields are the authority.
    if (keyset == null) {
        return if (saved == null) readable to null
        else readable.copy(encryptedPrivate = current?.encryptedPrivate) to MARK_COPY
    }
    val unchanged = opened == parts
    val sealed = if (unchanged && saved != null) saved.sealed else sealParts(parts, uid, keyset)
    // Opened here before anything is uploaded, so a copy that cannot be read never replaces one that can.
    check(unchanged || openParts(sealed, uid, keyset) == parts) { LOCKED_PROFILE_MESSAGE }
    // Only an envelope this phone has downloaded and opened counts towards removing the readable fields.
    val verifiedAt = if (opened != null) saved?.verifiedAt else null
    // Never without the refusal: a build from before encryption would erase the only copy left in the account.
    val due = switches?.cleanupReadable == true && switches.refuseReadable && unchanged && verifiedAt != null &&
        switches.now - verifiedAt >= CLEANUP_WAIT_MS
    val cleaned = saved?.cleaned == true || due
    val stored = (if (cleaned) readable.withParts(blankParts) else readable)
        .copy(encryptedPrivate = envelopeJson(sealed, verifiedAt, cleaned))
    val locked = switches?.refuseReadable ?: (currentMark == MARK_LOCKED)
    return stored to when {
        !cleaned -> MARK_COPY
        locked -> MARK_LOCKED
        else -> MARK_CLEAN
    }
}

/** The stored profile with the verification time, when its envelope opens to what was meant to be saved. */
internal fun verifiedCopy(
    uploaded: UserProfile, intended: UserProfile, uid: String, keyset: UnlockedAccountKeyset, now: Long,
): UserProfile? {
    val saved = envelope(uploaded.encryptedPrivate) ?: return null
    if (openParts(saved.sealed, uid, keyset) != intended.privateParts()) return null
    return uploaded.copy(encryptedPrivate = envelopeJson(saved.sealed, now, saved.cleaned))
}

/** Whether this stored profile still lacks a verified time although it has an envelope. */
internal fun UserProfile.awaitsVerification() = envelope(encryptedPrivate)?.let { it.verifiedAt == null } == true

/** Whether the account needs converting, re-encrypting, verifying or cleaning. */
internal fun needsUpkeep(
    stored: UserProfile, mark: String?, uid: String, switches: EncryptionSwitches, keyset: UnlockedAccountKeyset?,
): Boolean {
    val saved = envelope(stored.encryptedPrivate)
    if (!switches.encryptProfiles || keyset == null || (stored.encryptedPrivate != null && saved == null)) return false
    if (saved == null) return true
    val parts = openParts(saved.sealed, uid, keyset) ?: return false
    // An older app typed something readable, or the refusal switch changed.
    if (saved.cleaned) return stored.privateParts() != blankParts || (mark == MARK_LOCKED) != switches.refuseReadable
    if (parts != stored.privateParts() || saved.verifiedAt == null) return true
    return switches.cleanupReadable && switches.refuseReadable && switches.now - saved.verifiedAt >= CLEANUP_WAIT_MS
}
