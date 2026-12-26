// What the helper may read about the signed-in person, gathered for one question and then dropped.
package com.olive.app.data.helper

import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.data.account.SafeContact
import com.olive.app.data.account.UserProfile
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.Friend
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.data.safety.SafetyPlan
import com.olive.app.data.safety.readSafetyChecklist
import com.olive.app.data.safety.readSafetyPlanContact
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Location fixes older than this say little about where someone is now. */
internal const val HELPER_LOCATION_WINDOW_MS = 15 * 60 * 1000L
private const val CLOCK_SKEW_MS = 60_000L

/** Order in which unfinished plan steps are offered: where to go comes first. */
internal val HELPER_PLAN_SECTIONS =
    listOf("destination", "travel", "contacts", "documents", "grab", "finances", "aftercare")

/**
 * Raw session values handed over for one question. Not a data class, so nothing private can be printed by accident.
 *
 * @property role Role shown by the session.
 * @property enrolledRole Role of the account joined to this phone.
 * @property unreadIds Conversations with unread messages.
 */
internal class HelperContextSource(
    val role: AccountRole,
    val enrolledRole: AccountRole?,
    val signedInUid: String,
    val username: String = "",
    val profile: UserProfile? = null,
    val plan: SafetyPlan? = null,
    val entries: List<PrivateEntry> = emptyList(),
    val documentsOwner: String? = null,
    val documents: List<SafetyDocument> = emptyList(),
    val conversations: List<ChatConversation> = emptyList(),
    val archivedIds: Set<String> = emptySet(),
    val unreadIds: Set<String> = emptySet(),
    val friends: List<Friend> = emptyList(),
    val locationOwner: String? = null,
    val ownPoint: MapLocationPoint? = null,
    val contactPoints: List<MapLocationPoint> = emptyList(),
    val sharingLocation: Boolean = false,
    val failedPinAttempts: Int = 0,
    val hiddenEntries: Int = 0,
    val settingsChanges: Int = 0,
)

/**
 * A trusted contact, or a friend from Messages when [contactId] is null.
 *
 * @property details Free text the person saved. Shown as plain text only.
 * @property phone The one clear phone number inside [details], or null.
 * @property friendUid Set only when a chat can be opened.
 * @property distanceKm Straight-line distance, or null when it is not known.
 */
internal data class HelperPerson(
    val contactId: String?,
    val name: String,
    val details: String = "",
    val relationship: String = "",
    val safeToStay: Boolean = false,
    val phone: String? = null,
    val friendUid: String? = null,
    val distanceKm: Double? = null,
)

internal data class HelperPlanStep(val section: String, val text: String, val done: Boolean, val id: String = "")

/** [body] stays null unless the question asked about what was written. */
internal data class HelperNote(
    val id: String,
    val title: String,
    val incident: Boolean,
    val timestamp: Long,
    val incidentDate: String = "",
    val body: String? = null,
)

/** Everything the assistant may use for one answer. Built per question and never kept in a field. */
internal class HelperContext(
    val ownerUid: String,
    val username: String,
    val fullName: String,
    val email: String,
    val situation: String,
    val affectedNames: String,
    val personOfConcern: String,
    val address: String,
    val phone: String,
    /** Year, month and day as saved, such as 1990-03-14. */
    val birthday: String,
    val city: String,
    val postalCode: String,
    val contacts: List<HelperPerson>,
    val friends: List<HelperPerson>,
    /** Null means the plan is not loaded, which is not the same as an empty plan. */
    val planSteps: List<HelperPlanStep>?,
    val notes: List<HelperNote>,
    val documentNames: List<String>,
    /** One name per unread chat. A blank name is a staff support chat. */
    val unreadChats: List<String>,
    /** Null when the location page has not been opened, so the answer is not known here. */
    val sharingLocation: Boolean?,
    val failedPinAttempts: Int,
    val hiddenEntries: Int,
    val settingsChanges: Int,
    /** The saved details as they are, needed to add to one without losing any of it. */
    val profile: UserProfile = UserProfile(),
    /** Chats that are still open, by name. A blank name is a staff support chat. Messages are never read. */
    val openChats: List<String> = emptyList(),
)

/**
 * Gathers what the signed-in person's own account holds.
 *
 * @param question Decides whether note bodies are included.
 * @param now Current time, for judging how fresh a location is.
 * @return Null for every role but User, and whenever any part belongs to another account.
 */
internal fun buildHelperContext(
    source: HelperContextSource,
    question: String,
    now: Long = System.currentTimeMillis(),
): HelperContext? {
    val uid = source.signedInUid
    val profile = source.profile ?: return null
    if (uid.isBlank() || setOf(source.role, source.enrolledRole, profile.role) != setOf(AccountRole.USER)) return null
    if (listOfNotNull(source.plan?.ownerUid, source.documentsOwner, source.locationOwner).any { it != uid }) return null

    val friendUids = source.friends.mapTo(mutableSetOf()) { it.uid }
    val own = source.ownPoint?.takeIf { source.locationOwner == uid && it.uid == uid && fresh(it.updatedAt, now) }
    val contacts = profile.contacts.filter { it.name.isNotBlank() || it.details.isNotBlank() }.map { contact ->
        val point = source.contactPoints.firstOrNull { contact.linkedUid.isNotBlank() && it.uid == contact.linkedUid }
        contact.toPerson(friendUids, distance(own, point, now))
    }
    val linked = contacts.mapNotNullTo(mutableSetOf()) { it.friendUid }
    val withBodies = HelperIntents.asksForNoteContent(HelperMatching.normalize(question))
    return HelperContext(
        ownerUid = uid,
        username = source.username.oneLine(),
        fullName = profile.fullName.oneLine(),
        email = profile.email.oneLine(),
        situation = profile.situation.oneLine(300),
        affectedNames = profile.affectedNames.oneLine(),
        personOfConcern = profile.abuserName.oneLine(),
        address = with(profile.address) { listOf(line1, line2, city, province, postalCode) }
            .filter(String::isNotBlank).joinToString(", ").oneLine(200),
        phone = profile.phone.oneLine(),
        birthday = profile.dob.oneLine(),
        city = profile.address.city.oneLine(),
        postalCode = profile.address.postalCode.oneLine(),
        contacts = contacts,
        friends = source.friends.filter { it.uid !in linked && it.username.isNotBlank() }
            .map { HelperPerson(null, it.username.oneLine(), friendUid = it.uid) },
        planSteps = source.plan?.let(::planSteps),
        notes = source.entries.filter { it.deletedAt == null && it.purgedAt == null }
            .sortedByDescending { it.timestamp }
            .map {
                HelperNote(
                    it.id, it.title.oneLine(), it.kind == PrivateEntryKind.Incident, it.timestamp,
                    it.incidentDate.oneLine(), if (withBodies) it.body else null,
                )
            },
        documentNames = source.documents.filter { it.ownerUid == uid && !it.chatOnly }
            .sortedByDescending { it.createdAt }.map { it.name.oneLine() },
        unreadChats = source.conversations
            .filter { uid in it.participantIds && it.closedAt == 0L && it.id !in source.archivedIds && it.id in source.unreadIds }
            .map { chat ->
                if (chat.type == "SUPPORT") ""
                else (chat.participantUsernames - uid).values.joinToString(", ").oneLine()
            },
        sharingLocation = source.sharingLocation.takeIf { source.locationOwner == uid },
        failedPinAttempts = source.failedPinAttempts,
        hiddenEntries = source.hiddenEntries,
        settingsChanges = source.settingsChanges,
        profile = profile,
        openChats = source.conversations
            .filter { uid in it.participantIds && it.closedAt == 0L && it.id !in source.archivedIds }
            .map { chat ->
                if (chat.type == "SUPPORT") ""
                else (chat.participantUsernames - uid).values.joinToString(", ").oneLine()
            },
    )
}

/** Turns a saved contact into what the assistant shows. A chat needs an accepted friend. */
private fun SafeContact.toPerson(friendUids: Set<String>, distanceKm: Double?) = HelperPerson(
    contactId = id,
    name = name.oneLine(),
    details = details.trim().take(200),
    relationship = relationship.oneLine(),
    safeToStay = safeToStay,
    phone = helperPhone(details),
    friendUid = linkedUid.takeIf { it.isNotBlank() && it in friendUids },
    distanceKm = distanceKm,
)

/** Steps of the main plan. Trusted contact rows hold a person rather than a step, so they are left out. */
private fun planSteps(plan: SafetyPlan): List<HelperPlanStep> = HELPER_PLAN_SECTIONS.flatMap { section ->
    val value = plan.fields["primary_$section"]?.value.orEmpty()
    readSafetyChecklist(value)
        .filter { it.text.isNotBlank() && readSafetyPlanContact(it) == null && !it.text.trimStart().startsWith("{") }
        .map { HelperPlanStep(section, it.text.oneLine(200), it.checked, it.id) }
}

/** Seven or more digits, however they are spaced. */
internal val helperNumberShape = Regex("""\+?\(?\d(?:[ \u00a0().\-\u2011]{0,3}\d){6,}""")

private val northAmerican = Regex("""\+?(?:1[^\d]{0,3})?\(?[2-9]\d{2}[^\d]{0,3}\d{3}[^\d]{0,3}\d{4}""")

/**
 * Finds a phone number inside free text.
 *
 * @return Digits with an optional leading plus, or null unless exactly one clear number is present.
 */
internal fun helperPhone(details: String): String? {
    val ascii = details.map { if (it.isDigit()) '0' + Character.digit(it, 10) else it }.joinToString("")
    val found = helperNumberShape.findAll(ascii).map { it.value }.toList()
    val number = found.singleOrNull() ?: return null
    val digits = number.filter(Char::isDigit)
    if (northAmerican.matches(number)) return if (number.startsWith("+")) "+$digits" else digits
    // Any other shape must be one unbroken international number. A unit, floor or street number written
    // after a phone number would otherwise join it and dial a stranger.
    return "+$digits".takeIf { number == it && digits.length in 8..15 && !digits.startsWith("1") }
}

private fun fresh(updatedAt: Long, now: Long) = now - updatedAt in -CLOCK_SKEW_MS..HELPER_LOCATION_WINDOW_MS

/** Straight-line kilometres, or null unless both positions can be trusted right now. */
private fun distance(own: MapLocationPoint?, other: MapLocationPoint?, now: Long): Double? {
    if (own == null || other == null || other.lastKnown || (other.live && !fresh(other.updatedAt, now))) return null
    val lat = Math.toRadians(other.latitude - own.latitude)
    val lon = Math.toRadians(other.longitude - own.longitude)
    val a = sin(lat / 2).pow(2) +
        cos(Math.toRadians(own.latitude)) * cos(Math.toRadians(other.latitude)) * sin(lon / 2).pow(2)
    return 2 * 6371.0 * asin(min(1.0, sqrt(a)))
}

private val spaces = Regex("\\s+")

/** Saved names are untrusted text: one line and a sensible length keep them from reshaping an answer. */
private fun String.oneLine(limit: Int = 80) = trim().replace(spaces, " ").take(limit)
