// Short answers to questions about one saved fact. Each holds what was asked and nothing more.
package com.olive.app.data.helper

import com.olive.app.R
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Picks one of several wordings. The same question always gets the same one, so answers vary but can be tested. */
internal fun helperWording(folded: String, vararg choices: Int): Int = choices[Math.floorMod(folded.hashCode(), choices.size)]

private val emailShape = Regex("[\\p{L}\\p{N}._%+-]+@[\\p{L}\\p{N}-]+(?:\\.[\\p{L}\\p{N}-]+)+")

/** Spaces out a North American number so it can be read and written down. Anything else stays as it was saved. */
internal fun helperReadableNumber(number: String): String {
    val digits = number.filter(Char::isDigit)
    val local = when {
        number.any { !it.isDigit() && it != '+' } -> return number
        digits.length == 10 && !number.startsWith("+") -> digits
        digits.length == 11 && digits.startsWith("1") -> digits.drop(1)
        else -> return number
    }
    val grouped = "${local.take(3)} ${local.substring(3, 6)} ${local.drop(6)}"
    return if (digits.length == 11) "+1 $grouped" else grouped
}

/**
 * Words the answers.
 *
 * @param text Translated strings.
 * @param locale Language of dates.
 * @param now The time on this phone.
 */
internal class HelperFactReplies(
    private val text: HelperStrings, private val locale: Locale, private val now: () -> LocalDateTime,
) {
    private class Fact(val words: String, val actions: List<HelperAction> = emptyList(), val notes: List<HelperNote> = emptyList())

    /**
     * Answers a question that [HelperFacts.read] understood.
     *
     * @param previous The answer before this one, which says who was talked about last.
     * @return Null when nothing short can be said, so the usual answer is given.
     */
    fun reply(asked: HelperFactQuestion, folded: String, known: HelperContext, previous: HelperReply?): HelperReply? {
        if (asked.unclear) return HelperReply(
            HelperIntent.LOOKUP, HelperAnswer(text.get(R.string.brain_who)), asked = HelperAsked(asked.facts.firstOrNull()),
        )
        val person = asked.person
        val facts = asked.facts.map { fact ->
            (if (person == null) own(fact, folded, known) else about(fact, person)) ?: return null
        }
        return HelperReply(
            HelperIntent.LOOKUP, HelperAnswer(facts.map { it.words }.distinct().joinToString("\n")),
            notes = facts.flatMap { it.notes }, actions = facts.flatMap { it.actions }.distinct(),
            asked = HelperAsked(asked.facts.last(), person?.key ?: previous?.asked?.person ?: previous?.people?.singleOrNull()?.key),
        )
    }

    private fun say(id: Int, vararg values: String) = Fact(text.get(id, *values))
    private fun open(id: Int, page: String, vararg values: String) = Fact(text.get(id, *values), listOf(HelperAction.OpenPage(page)))

    /** One saved value, or an offer to add it. */
    private fun saved(value: String, folded: String, vararg wordings: Int) =
        if (value.isBlank()) open(helperWording(folded, R.string.brain_missing_1, R.string.brain_missing_2), "Profile")
        else say(helperWording(folded, *wordings), value)

    private fun counted(size: Int, none: Int, one: Int, many: Int) = when (size) {
        0 -> say(none)
        1 -> say(one)
        else -> say(many, size.toString())
    }

    /** A spaced number keeps its order inside Arabic, which is written from right to left. */
    private fun readable(number: String): String = helperReadableNumber(number).let {
        if (it.isBlank() || locale.language != "ar") it else "\u2066$it\u2069"
    }

    private fun own(fact: HelperFact, folded: String, known: HelperContext): Fact? {
        val words = known.fullName.split(' ').filter(String::isNotBlank)
        return when (fact) {
            HelperFact.NAME -> saved(known.fullName, folded, R.string.brain_name_1, R.string.brain_name_2, R.string.brain_name_3)
            HelperFact.FIRST_NAME -> saved(words.firstOrNull().orEmpty(), folded, R.string.brain_first_name)
            // Which part is the family name is only certain when there are two.
            HelperFact.LAST_NAME ->
                if (words.size == 2) say(R.string.brain_last_name, words.last()) else saved(known.fullName, folded, R.string.brain_name_1)
            HelperFact.USERNAME -> saved(known.username, folded, R.string.brain_username)
            HelperFact.EMAIL -> saved(known.email, folded, R.string.brain_email)
            HelperFact.PHONE -> saved(readable(known.phone), folded, R.string.brain_phone_1, R.string.brain_phone_2)
            HelperFact.BIRTHDAY -> saved(birthday(known), folded, R.string.brain_birthday_1, R.string.brain_birthday_2)
            HelperFact.AGE -> saved(age(known), folded, R.string.brain_age)
            HelperFact.ADDRESS -> saved(known.address, folded, R.string.assist_address)
            HelperFact.CITY -> saved(known.city, folded, R.string.brain_city)
            HelperFact.POSTAL_CODE -> saved(known.postalCode, folded, R.string.brain_postal_code)
            HelperFact.SITUATION -> saved(known.situation, folded, R.string.brain_situation)
            HelperFact.AFFECTED -> saved(known.affectedNames, folded, R.string.brain_affected)
            HelperFact.CONCERN -> saved(known.personOfConcern, folded, R.string.brain_concern)
            HelperFact.SECRET -> say(R.string.brain_secret)
            HelperFact.PROFILE -> profile(known, folded)
            HelperFact.NOTE_COUNT -> counted(known.notes.size, R.string.assist_notes_none, R.string.brain_notes_one, R.string.brain_notes_many)
            HelperFact.INCIDENT_COUNT ->
                counted(known.notes.count { it.incident }, R.string.brain_incidents_none, R.string.brain_incidents_one, R.string.brain_incidents_many)
            HelperFact.LATEST_NOTE -> latest(folded, known)
            HelperFact.DOCUMENT_COUNT ->
                counted(known.documentNames.size, R.string.assist_docs_none, R.string.brain_docs_one, R.string.brain_docs_many)
            HelperFact.CONTACT_COUNT ->
                if (known.contacts.isEmpty()) open(R.string.assist_who_none, "Contacts")
                else counted(known.contacts.size, R.string.assist_who_none, R.string.brain_contacts_one, R.string.brain_contacts_many)
            HelperFact.FRIEND_COUNT -> counted(
                (known.contacts + known.friends).mapNotNull { it.friendUid }.distinct().size,
                R.string.brain_friends_none, R.string.brain_friends_one, R.string.brain_friends_many,
            )
            HelperFact.UNREAD -> Fact(
                unread(known), if (known.unreadChats.isEmpty()) emptyList() else listOf(HelperAction.OpenPage("Messages")),
            )
            HelperFact.PLAN_PROGRESS, HelperFact.PLAN_LEFT, HelperFact.PLAN_NEXT -> plan(fact, known)
            HelperFact.SHARING -> when (known.sharingLocation) {
                null -> open(R.string.assist_location_unknown, "Location")
                true -> open(R.string.assist_location_on, "Location")
                false -> say(R.string.assist_location_off)
            }
            HelperFact.WHERE -> open(R.string.brain_where, "Location")
            HelperFact.PIN_TRIES -> counted(known.failedPinAttempts, R.string.brain_pin_none, R.string.brain_pin_one, R.string.brain_pin_many)
            HelperFact.APPOINTMENT -> Fact(text.get(R.string.brain_appointment), listOf(HelperAction.StartNote(incident = false)))
            HelperFact.RELATION, HelperFact.DISTANCE, HelperFact.SAFE_TO_STAY -> null
        }
    }

    private fun born(known: HelperContext): LocalDate? = try {
        LocalDate.parse(known.birthday)
    } catch (_: DateTimeException) {
        null
    }

    private fun birthday(known: HelperContext): String =
        born(known)?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)) ?: known.birthday

    private fun age(known: HelperContext): String =
        born(known)?.let { ChronoUnit.YEARS.between(it, now().toLocalDate()) }?.takeIf { it >= 0 }?.toString().orEmpty()

    /** Everything in the profile, only for someone who asks for all of it. */
    private fun profile(known: HelperContext, folded: String): Fact {
        fun line(id: Int, value: String) = value.takeIf(String::isNotBlank)?.let { "• " + text.get(id, it) }
        val lines = listOfNotNull(
            line(R.string.assist_profile_name, known.fullName),
            line(R.string.assist_profile_username, known.username),
            line(R.string.brain_profile_birthday, birthday(known)),
            line(R.string.brain_profile_phone, readable(known.phone)),
            line(R.string.assist_profile_email, known.email),
            line(R.string.brain_profile_address, known.address),
            line(R.string.assist_profile_situation, known.situation),
            line(R.string.assist_profile_affected, known.affectedNames),
            line(R.string.assist_profile_concern, known.personOfConcern),
        )
        return if (lines.isEmpty()) saved("", folded)
        else Fact((listOf(text.get(R.string.assist_profile_intro)) + lines).joinToString("\n"), listOf(HelperAction.OpenPage("Profile")))
    }

    private val incidentWord = Regex("incident|حادث|事件")

    private fun latest(folded: String, known: HelperContext): Fact {
        val incident = incidentWord.containsMatchIn(folded)
        val note = known.notes.firstOrNull { !incident || it.incident }
            ?: return say(if (incident) R.string.brain_incidents_none else R.string.assist_notes_none)
        return Fact(text.get(R.string.brain_latest), notes = listOf(note))
    }

    /** Who wrote, or how many when there are too many to name. */
    fun unread(known: HelperContext): String {
        val names = known.unreadChats.map { it.ifBlank { text.get(R.string.support_chat_name) } }
        return when {
            names.isEmpty() -> text.get(R.string.assist_unread_none)
            names.size == 1 -> text.get(R.string.brain_unread_one, names.single())
            names.size > MAX_UNREAD_NAMES -> text.get(R.string.assist_unread_some, names.size.toString())
            else -> text.get(R.string.brain_unread_many, names.size.toString(), names.reduce { all, name -> text.get(R.string.brain_join, all, name) })
        }
    }

    private fun plan(fact: HelperFact, known: HelperContext): Fact {
        val steps = known.planSteps ?: return open(R.string.assist_plan_loading, "SafetyPlan")
        val left = steps.filterNot { it.done }
        return when {
            steps.isEmpty() -> open(R.string.assist_plan_empty, "SafetyPlan")
            left.isEmpty() -> say(R.string.assist_plan_done)
            fact == HelperFact.PLAN_NEXT -> say(R.string.brain_plan_next, left.first().text)
            fact == HelperFact.PLAN_PROGRESS -> say(R.string.assist_plan_progress, (steps.size - left.size).toString(), steps.size.toString())
            left.size == 1 -> say(R.string.brain_plan_left_one)
            else -> say(R.string.brain_plan_left_many, left.size.toString())
        }
    }

    private fun about(fact: HelperFact, person: HelperPerson): Fact? = when (fact) {
        HelperFact.PHONE -> {
            val number = person.phone?.let(::readable)
            if (number != null) Fact(text.get(R.string.brain_person_phone, person.name, number), listOfNotNull(helperDial(person)))
            // Two numbers, or one that is not clear, are shown as saved instead of guessing.
            else details(person) { it.count(Char::isDigit) >= 7 }
        }
        HelperFact.EMAIL -> emailShape.find(person.details)?.let { say(R.string.brain_person_email, person.name, it.value) } ?: details(person) { false }
        HelperFact.ADDRESS -> details(person) { value ->
            value.replace(emailShape, "").replace(helperNumberShape, "").count(Char::isLetterOrDigit) >= 6
        }
        HelperFact.RELATION -> person.relationship.takeIf(String::isNotBlank)?.let { say(R.string.brain_person_relation, person.name, it) }
        HelperFact.SAFE_TO_STAY ->
            if (person.contactId == null) null
            else say(if (person.safeToStay) R.string.brain_person_safe else R.string.brain_person_not_marked, person.name)
        HelperFact.DISTANCE -> person.distanceKm.let { distance ->
            when {
                distance == null -> say(R.string.brain_person_far_unknown, person.name)
                distance < 1 -> say(R.string.brain_person_near, person.name)
                else -> say(R.string.brain_person_far, person.name, helperKilometres(distance))
            }
        }
        else -> null
    }

    /** Contacts keep one free text field, so what is there is shown as it was written. */
    private fun details(person: HelperPerson, fits: (String) -> Boolean): Fact =
        if (person.details.isNotBlank() && fits(person.details)) say(R.string.brain_person_saved, person.name, person.details)
        else open(R.string.brain_person_missing, "Contacts", person.name)

    private companion object {
        const val MAX_UNREAD_NAMES = 5
    }
}
