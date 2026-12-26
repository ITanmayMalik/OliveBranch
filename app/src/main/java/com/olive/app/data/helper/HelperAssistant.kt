// Answers from the person's own app, gives general guidance and offers actions. Fixed rules only, with no model.
package com.olive.app.data.helper

import com.olive.app.R
import com.olive.app.data.account.AccountRole
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.roundToInt

/** Supplies translated text, so the assistant needs no Android context. */
internal fun interface HelperStrings {
    fun get(id: Int, vararg values: Any): String
}

internal data class HelperProgress(val done: Int, val total: Int)

/**
 * One finished answer with the cards that go under it.
 *
 * @property answer Words, support lines and page links.
 * @property askModel Whether the on-phone model, when installed, should answer with its own words.
 * @property modelIntro Shown instead of the answer while the model is writing.
 * @property closing Line that points to a person who can help, always written here and never by the model.
 * @property asked What the answer was about, for a short follow-up. Null when it was not about one saved fact.
 */
internal data class HelperReply(
    val intent: HelperIntent,
    val answer: HelperAnswer,
    val people: List<HelperPerson> = emptyList(),
    val steps: List<HelperPlanStep> = emptyList(),
    val notes: List<HelperNote> = emptyList(),
    val progress: HelperProgress? = null,
    val cheer: String? = null,
    val actions: List<HelperAction> = emptyList(),
    val closing: String? = null,
    val askModel: Boolean = false,
    val modelIntro: String? = null,
    val asked: HelperAsked? = null,
    /** The question this answer asked, so the next message can answer it. */
    val asking: HelperAsking? = null,
)

private const val MAX_PEOPLE = 4
private const val MAX_STEPS = 4
private const val MAX_NOTES = 3
private const val URGENT_LIMIT = 3
private const val MAX_NAMES = 5

/** Pages a request to open something can name directly. */
private val conceptPages = mapOf(
    HelperConcept.NOTES to "Notes", HelperConcept.PLAN to "SafetyPlan", HelperConcept.DOCUMENTS to "Documents",
    HelperConcept.MESSAGES to "Messages", HelperConcept.LOCATION to "Location", HelperConcept.CAMERA to "Camera",
    HelperConcept.HOTLINE to "Hotlines", HelperConcept.SETTINGS to "Settings", HelperConcept.CONTACTS to "Contacts",
    HelperConcept.PROFILE to "Profile", HelperConcept.ACTIVITY to "Activity", HelperConcept.TOUR to "Walkthrough",
)

/**
 * Wraps the offline engine with personal answers.
 *
 * @param engine Bundled support lines and app help.
 * @param role Signed-in role, which decides the closing line.
 * @param text Translated strings.
 * @param locale Language of numbers and dates.
 * @param now The time on this phone.
 */
internal class HelperAssistant(
    private val engine: HelperEngine,
    private val role: AccountRole,
    private val text: HelperStrings,
    locale: Locale = Locale.getDefault(),
    now: () -> LocalDateTime = { LocalDateTime.now() },
) {
    private val sums = HelperSums(locale, now)
    private val facts = HelperFactReplies(text, locale, now)

    /**
     * Answers one message.
     *
     * @param question What the person typed.
     * @param context Their own data, or null for roles that have none. It is not kept after this call.
     * @param previous The answer before this one, for the same account only, so "and hers?" or "yes" can be understood.
     */
    fun reply(question: String, context: HelperContext?, previous: HelperReply? = null): HelperReply {
        val base = engine.answer(question)
        // Personal data is only ever read for a User, whatever the caller passed in.
        val known = context.takeIf { role == AccountRole.USER }
        if (base.urgent || HelperSafety.isUrgent(question)) return urgent(question, base.copy(urgent = true), known)
        if (HelperSafety.isHarmful(question)) return decline(question, known)
        if (known != null) {
            previous?.asking?.let { asking -> HelperFlows.answer(asking, question, known)?.let { return offer(it, known) } }
            HelperProfileCommands.parse(question, known)?.let { return offer(it, known) }
        }
        // Numbers inside words to send or keep belong to those words.
        val message = known?.let { HelperCommands.send(question, it.contacts + it.friends) }
        val dictated = message != null || (known != null && HelperCommands.note(question) != null)
        val folded = HelperMatching.normalize(question)
        if (known != null && !dictated) {
            followUp(folded, previous)?.let { return it }
            HelperFacts.read(question, folded, known, previous)?.let { facts.reply(it, folded, known, previous) }?.let { return it }
        }
        if (!dictated) sums.answer(question)?.let {
            return HelperReply(HelperIntent.EVERYDAY, HelperAnswer(text.get(it.text, *it.values.toTypedArray())))
        }

        val concepts = HelperConcept.of(folded, typos = true)
        val advice = HelperIntents.advice(folded)
        val kind = HelperEveryday.kind(folded)?.takeIf { HelperEveryday.fits(it, folded, advice) }
        if (known == null) return when {
            kind != null -> everyday(kind, question, folded, null)
            advice != null -> advise(advice, question, base, null)
            else -> general(folded, concepts, base, null)
        }

        val named = HelperIntents.namedPerson(question, folded, known.contacts + known.friends)
        // "Write to Ana" opens the chat. "Write to Ana that I am late" has something to word.
        val wording = kind == HelperEverydayKind.DRAFT && !dictated && HelperIntents.planItem(question) == null &&
            (named == null || HelperEveryday.template(folded) != R.string.assist2_draft_open)
        if (wording) return everyday(HelperEverydayKind.DRAFT, question, folded, known)
        action(question, folded, concepts, base, known)?.let { return it }
        HelperIntents.lookup(folded, concepts, explicit = true)?.let { return lookUp(it, folded, known) }
        if (kind != null) return everyday(kind, question, folded, known)
        val howTo = HelperIntents.isHowTo(folded)
        if (!howTo && HelperIntents.asksWhoToContact(folded)) return whoToContact(folded, base, known)
        if (advice != null && (named != null || advice != HelperAdvice.GENERAL)) {
            return advise(advice, question, base, known).let { if (named == null) it else it.copy(people = listOf(named)) }
        }
        if (named != null) return about(named)
        if (HelperIntents.isAboutPlan(folded, concepts)) return plan(base, howTo, known)
        HelperIntents.lookup(folded, concepts, explicit = false)?.let { return lookUp(it, folded, known) }
        return if (advice != null) advise(advice, question, base, known) else general(folded, concepts, base, known)
    }

    /** A bare yes brings back what was offered, and still asks before anything happens. A bare no ends it. */
    private fun followUp(folded: String, previous: HelperReply?): HelperReply? {
        if (previous == null) return null
        val agrees = HelperFacts.agrees(folded)
        return when {
            // The emergency options stay in view.
            previous.answer.urgent -> previous.takeIf { agrees }
            agrees && previous.actions.isNotEmpty() -> HelperReply(
                HelperIntent.ACTION, HelperAnswer(text.get(R.string.assist_action_ready)), actions = previous.actions, asked = previous.asked,
            )
            agrees || HelperFacts.refuses(folded) -> words(R.string.brain_no_problem, previous)
            else -> null
        }
    }

    private fun words(id: Int, previous: HelperReply? = null) =
        HelperReply(HelperIntent.EVERYDAY, HelperAnswer(text.get(id)), asked = previous?.asked)

    // Urgent answers are plain: lines first, then people, then the plan. No praise and no small talk.
    // Words the person asked to send or keep are still offered, after the people who can help.
    private fun urgent(question: String, base: HelperAnswer, known: HelperContext?) = HelperReply(
        HelperIntent.URGENT, base,
        people = nearestFirst(known?.contacts.orEmpty().filter { it.safeToStay }).take(URGENT_LIMIT),
        steps = known?.planSteps.orEmpty().filterNot { it.done }.take(URGENT_LIMIT),
        actions = if (known == null) emptyList() else listOfNotNull(
            HelperAction.RequestStaff,
            HelperCommands.send(question, known.contacts + known.friends) ?: HelperCommands.note(question),
        ),
        closing = if (known == null) closing() else text.get(R.string.assist_urgent_staff),
    )

    /** Says no to tracking or hurting someone, without blame, and points to people who can help. */
    private fun decline(question: String, known: HelperContext?) = HelperReply(
        HelperIntent.DECLINED,
        HelperAnswer(text.get(R.string.assist2_harm), hotlines = engine.supportFor(question)),
        actions = if (known == null) emptyList() else listOf(HelperAction.RequestStaff),
        closing = closing(),
    )

    /** Everyday help that works without a model. Lists can be kept as a note, and only after a yes. */
    private fun everyday(kind: HelperEverydayKind, question: String, folded: String, known: HelperContext?): HelperReply {
        fun list(intro: Int, title: Int, rows: Int): HelperReply {
            val lines = text.get(rows).split('\n').filter(String::isNotBlank)
            return HelperReply(
                HelperIntent.EVERYDAY,
                HelperAnswer(text.get(intro) + "\n" + lines.joinToString("\n") { "• $it" }),
                actions = if (known == null) emptyList()
                else listOf(HelperAction.SaveNote(text.get(title), HelperCommands.checklist(lines))),
                askModel = true, modelIntro = text.get(R.string.assist2_model_intro),
            )
        }
        return when (kind) {
            HelperEverydayKind.GREETING -> words(helperWording(folded, R.string.assist2_hello, R.string.brain_hello_2, R.string.brain_hello_3))
            HelperEverydayKind.THANKS -> words(helperWording(folded, R.string.assist2_welcome, R.string.brain_welcome_2, R.string.brain_welcome_3))
            HelperEverydayKind.CAN_DO -> words(if (known == null) R.string.assist2_can_do_general else R.string.assist2_can_do)
            HelperEverydayKind.PACK -> list(R.string.assist2_pack_intro, R.string.assist2_pack_title, R.string.assist2_pack_rows)
            HelperEverydayKind.BUDGET -> list(R.string.assist2_budget_intro, R.string.assist2_budget_title, R.string.assist2_budget_rows)
            HelperEverydayKind.PLAN_DAY -> list(R.string.assist2_day_intro, R.string.assist2_day_title, R.string.assist2_day_rows)
            HelperEverydayKind.DRAFT -> {
                val message = text.get(HelperEveryday.template(folded))
                val person = known?.let { HelperIntents.namedPerson(question, folded, it.contacts + it.friends) }
                val send = person?.friendUid?.let { HelperAction.SendMessage(it, person.name, message) }
                HelperReply(
                    HelperIntent.EVERYDAY,
                    HelperAnswer(text.get(R.string.assist2_draft_intro) + "\n\n" + message),
                    actions = if (known == null) emptyList() else listOf(send ?: HelperAction.SaveNote("", message)),
                    askModel = true, modelIntro = text.get(R.string.assist2_model_intro),
                )
            }
        }
    }

    /** App help when the question is about the app, and otherwise the model or an honest answer. */
    private fun general(folded: String, concepts: Set<HelperConcept>, base: HelperAnswer, known: HelperContext?): HelperReply {
        if (HelperEveryday.isMedical(folded) && !(base.confident && base.hotlines.isNotEmpty())) return HelperReply(
            HelperIntent.EVERYDAY, HelperAnswer(text.get(R.string.assist2_sensitive)),
            actions = if (known == null) emptyList() else listOf(HelperAction.RequestStaff), closing = closing(),
        )
        val offTopic = HelperEveryday.isGeneral(folded) && concepts.isEmpty()
        if (base.confident && !offTopic) return appHelp(base)
        return HelperReply(
            HelperIntent.EVERYDAY,
            // Without a clue about the question, one support line stays in reach.
            HelperAnswer(text.get(R.string.assist2_offline), hotlines = if (offTopic) emptyList() else base.hotlines.take(1), confident = false),
            actions = listOf(HelperAction.GetModel),
            askModel = true, modelIntro = text.get(R.string.assist2_model_intro),
        )
    }

    private fun whoToContact(folded: String, base: HelperAnswer, known: HelperContext): HelperReply {
        val safe = known.contacts.filter { it.safeToStay }
        val staying = HelperIntents.asksWhereToStay(folded)
        val shown = when {
            staying && safe.isNotEmpty() -> nearestFirst(safe)
            else -> nearestFirst(safe) + nearestFirst(known.contacts - safe.toSet())
        }.take(MAX_PEOPLE)
        val intro = when {
            shown.isEmpty() -> R.string.assist_who_none
            safe.isEmpty() -> R.string.assist_who_unmarked
            staying -> R.string.assist_who_safe
            else -> R.string.assist_who_trusted
        }
        return HelperReply(
            HelperIntent.WHO_TO_CONTACT,
            HelperAnswer(
                listOfNotNull(text.get(intro), distanceNote(shown)).joinToString("\n"),
                hotlines = if (base.confident) base.hotlines.take(2) else emptyList(),
            ),
            people = shown,
            actions = listOfNotNull(HelperAction.OpenPage("Contacts").takeIf { shown.isEmpty() }, HelperAction.RequestStaff),
        )
    }

    /** People at a known distance come first. Everyone else keeps the order in which they were saved. */
    private fun nearestFirst(people: List<HelperPerson>) = people.sortedBy { it.distanceKm ?: Double.MAX_VALUE }

    /** "Closest" is only said when at least two real distances were compared. */
    private fun distanceNote(people: List<HelperPerson>): String? {
        if (people.isEmpty()) return null
        val measured = people.filter { it.distanceKm != null }
        val unknown = measured.size < people.size
        return when {
            measured.isEmpty() -> text.get(R.string.assist_distance_none)
            measured.size == 1 -> text.get(R.string.assist_distance_partial)
            else -> listOfNotNull(
                text.get(R.string.assist_distance_closest, measured.minBy { it.distanceKm ?: Double.MAX_VALUE }.name),
                if (unknown) text.get(R.string.assist_distance_partial) else null,
            ).joinToString(" ")
        }
    }

    private fun about(person: HelperPerson) = HelperReply(
        HelperIntent.LOOKUP, HelperAnswer(text.get(R.string.assist_person_found, person.name)), people = listOf(person),
        asked = HelperAsked(null, person.key),
    )

    private fun plan(base: HelperAnswer, howTo: Boolean, known: HelperContext): HelperReply {
        // Someone who asks how it works gets the steps, not a report on their own plan.
        if (howTo && base.confident && base.hotlines.isEmpty()) return HelperReply(
            HelperIntent.PLAN_HELP, HelperAnswer(base.text), actions = listOf(HelperAction.OpenPage("SafetyPlan")),
        )
        val steps = known.planSteps
        val left = steps.orEmpty().filterNot { it.done }
        val done = steps.orEmpty().size - left.size
        val status = when {
            steps == null -> text.get(R.string.assist_plan_loading)
            steps.isEmpty() -> text.get(R.string.assist_plan_empty)
            left.isEmpty() -> text.get(R.string.assist_plan_done)
            else -> text.get(R.string.assist_plan_progress, done.toString(), steps.size.toString()) + "\n" +
                text.get(R.string.assist_plan_next)
        }
        return HelperReply(
            HelperIntent.PLAN_HELP,
            HelperAnswer(status),
            steps = left.take(MAX_STEPS),
            progress = if (steps.isNullOrEmpty()) null else HelperProgress(done, steps.size),
            cheer = when {
                done == 0 || left.isEmpty() -> null
                done >= left.size -> text.get(R.string.assist_cheer_most)
                else -> text.get(R.string.assist_cheer_some)
            },
            actions = listOf(HelperAction.OpenPage("SafetyPlan"), HelperAction.RequestStaff),
        )
    }

    private fun lookUp(what: HelperLookup, folded: String, known: HelperContext): HelperReply {
        fun found(body: String, page: String, notes: List<HelperNote> = emptyList(), people: List<HelperPerson> = emptyList()) =
            HelperReply(
                HelperIntent.LOOKUP, HelperAnswer(body), notes = notes, people = people,
                actions = listOf(HelperAction.OpenPage(page)),
            )
        return when (what) {
            HelperLookup.NOTES -> notes(folded, known).let { (body, notes) -> found(body, "Notes", notes) }
            HelperLookup.DOCUMENTS -> found(
                if (known.documentNames.isEmpty()) text.get(R.string.assist_docs_none)
                else text.get(R.string.assist_docs_found, known.documentNames.size.toString()) + "\n" + bullets(known.documentNames),
                "Documents",
            )
            HelperLookup.MESSAGES -> found(
                facts.unread(known) + openChats(known), "Messages",
            )
            HelperLookup.CONTACTS -> found(
                if (known.contacts.isEmpty()) text.get(R.string.assist_who_none) else text.get(R.string.assist_who_trusted),
                "Contacts", people = known.contacts.sortedByDescending { it.safeToStay }.take(MAX_PEOPLE),
            )
            HelperLookup.ACTIVITY -> found(
                text.get(
                    R.string.assist_activity, known.failedPinAttempts.toString(),
                    known.hiddenEntries.toString(), known.settingsChanges.toString(),
                ),
                "Activity",
            )
            HelperLookup.LOCATION -> found(
                text.get(
                    when (known.sharingLocation) {
                        null -> R.string.assist_location_unknown
                        true -> R.string.assist_location_on
                        false -> R.string.assist_location_off
                    }
                ),
                "Location",
            )
        }
    }

    private fun openChats(known: HelperContext): String =
        if (known.openChats.isEmpty()) ""
        else "\n" + text.get(R.string.helper_fb_open_chats) + "\n" +
            bullets(known.openChats.map { it.ifBlank { text.get(R.string.helper_fb_staff_chat_name) } })

    private fun notes(folded: String, known: HelperContext): Pair<String, List<HelperNote>> {
        if (known.notes.isEmpty()) return text.get(R.string.assist_notes_none) to emptyList()
        val words = HelperIntents.noteSearchWords(folded)
        // Bodies are only present when the question asked about what was written.
        if (words.isNotEmpty() && known.notes.any { it.body != null }) {
            val matches = known.notes.filter { note ->
                val written = HelperMatching.tokens(HelperMatching.normalize("${note.title} ${note.body.orEmpty()} ${note.incidentDate}"))
                words.any { word -> written.any { HelperMatching.similar(word, it) } }
            }
            return if (matches.isEmpty()) text.get(R.string.assist_note_no_match) to emptyList()
            else text.get(R.string.assist_note_matches) to matches.take(MAX_NOTES)
        }
        return text.get(R.string.brain_notes_shown) to known.notes.take(MAX_NOTES)
    }

    private fun bullets(names: List<String>) = names.take(MAX_NAMES).joinToString("\n") { "• $it" }

    /** General guidance. The closing line and the way to reach staff are added here, so no topic can miss them. */
    private fun advise(topic: HelperAdvice, question: String, base: HelperAnswer, known: HelperContext?): HelperReply {
        // Someone who is struggling is shown people straight away, not something to do alone.
        val overwhelmed = topic == HelperAdvice.OVERWHELMED
        val extra = when (topic) {
            HelperAdvice.LEAVING, HelperAdvice.CHILDREN, HelperAdvice.MONEY, HelperAdvice.OVERWHELMED -> HelperAction.OpenPage("SafetyPlan")
            HelperAdvice.DOCUMENTING -> HelperAction.StartNote(incident = true)
            HelperAdvice.DIGITAL -> HelperAction.OpenPage("Settings")
            HelperAdvice.SELF_CARE -> HelperAction.OpenPage("Contacts")
            else -> null
        }
        return HelperReply(
            HelperIntent.ADVICE,
            HelperAnswer(
                text.get(adviceText(topic)),
                hotlines = if (overwhelmed) engine.supportFor(question) else if (base.confident) base.hotlines.take(2) else emptyList(),
                pages = if (known == null) base.pages.take(1) else emptyList(),
            ),
            people = if (overwhelmed) known?.contacts.orEmpty().sortedByDescending { it.safeToStay }.take(2) else emptyList(),
            actions = if (known == null) emptyList() else listOfNotNull(extra, HelperAction.RequestStaff),
            closing = closing(),
        )
    }

    /** Who to turn to next. Each role is pointed at someone it can actually reach. */
    private fun closing() = text.get(
        when (role) {
            AccountRole.USER -> R.string.assist_closing_user
            AccountRole.SAFE_CONTACT -> R.string.assist_closing_contact
            AccountRole.STAFF, AccountRole.ADMIN -> R.string.assist_closing_staff
        }
    )

    private fun appHelp(base: HelperAnswer): HelperReply {
        val first = base.pages.firstOrNull()
        val action = when {
            role != AccountRole.USER || first == null -> null
            first.page == "Notes" -> HelperAction.StartNote(incident = false)
            else -> null
        }
        // Hotlines and safe contacts are two different pages, so both are linked when either is meant.
        val partner = when (first?.id) {
            HELPER_HOTLINES_TOPIC -> engine.topic(HELPER_CONTACTS_TOPIC)
            HELPER_CONTACTS_TOPIC -> engine.topic(HELPER_HOTLINES_TOPIC)
            else -> null
        }
        val pages = base.pages.take(1) + listOfNotNull(partner)
        return HelperReply(HelperIntent.APP_HELP, base.copy(pages = pages), actions = listOfNotNull(action))
    }

    /** Things the person asked the app to do. Nothing happens here; the reply only offers a button. */
    private fun action(
        question: String, folded: String, concepts: Set<HelperConcept>, base: HelperAnswer, known: HelperContext,
    ): HelperReply? {
        val command = HelperCommands.parse(question, folded, known) ?: openPage(folded, concepts, base) ?: return null
        return offer(command, known)
    }

    /** A request as an answer with its buttons. An open staff chat is used again, never doubled. */
    private fun offer(command: HelperCommand, known: HelperContext): HelperReply {
        if (command.actions == listOf(HelperAction.RequestStaff) && "" in known.openChats) return HelperReply(
            HelperIntent.ACTION, HelperAnswer(text.get(R.string.helper_fb_staff_chat_open)),
            actions = listOf(HelperAction.OpenPage("Messages")),
        )
        val asks = command.actions.any(HelperAction::needsConfirmation)
        return HelperReply(
            HelperIntent.ACTION,
            HelperAnswer(
                text.get(
                    command.text ?: if (asks) R.string.assist_action_confirm else R.string.assist_action_ready,
                    *command.values.toTypedArray(),
                )
            ),
            people = command.people, actions = command.actions, asking = command.asking,
        )
    }

    private fun openPage(folded: String, concepts: Set<HelperConcept>, base: HelperAnswer): HelperCommand? {
        if (!HelperIntents.asksToOpenPage(folded)) return null
        val page = concepts.mapNotNull(conceptPages::get).distinct().singleOrNull()
            ?: base.pages.takeIf { base.confident }?.firstNotNullOfOrNull { it.page }
            ?: return null
        return if (page in HELPER_RETIRED_PAGES) null else HelperCommand(listOf(helperPageAction(page)))
    }
}

/** Calling needs a saved contact with one clear number. */
internal fun helperDial(person: HelperPerson): HelperAction.Dial? {
    val id = person.contactId ?: return null
    return person.phone?.let { HelperAction.Dial(id, person.name, it) }
}

internal fun helperChat(person: HelperPerson): HelperAction.OpenChat? =
    person.friendUid?.let { HelperAction.OpenChat(it, person.name) }

/** Words for a distance. Unknown stays unknown rather than being guessed. */
internal fun helperDistanceText(distanceKm: Double?, text: HelperStrings): String = when {
    distanceKm == null -> text.get(R.string.assist_distance_unknown)
    distanceKm < 1 -> text.get(R.string.assist_distance_near)
    else -> text.get(R.string.assist_distance_km, helperKilometres(distanceKm))
}

/** One decimal below ten kilometres and whole numbers after that. */
internal fun helperKilometres(distanceKm: Double): String =
    if (distanceKm < 10) String.format(Locale.ROOT, "%.1f", distanceKm) else distanceKm.roundToInt().toString()

internal fun adviceText(topic: HelperAdvice): Int = when (topic) {
    HelperAdvice.LEAVING -> R.string.assist_advice_leaving
    HelperAdvice.DOCUMENTING -> R.string.assist_advice_documenting
    HelperAdvice.DIGITAL -> R.string.assist_advice_digital
    HelperAdvice.CHILDREN -> R.string.assist_advice_children
    HelperAdvice.WORK -> R.string.assist_advice_work
    HelperAdvice.MONEY -> R.string.assist_advice_money
    HelperAdvice.OVERWHELMED -> R.string.assist_advice_overwhelmed
    HelperAdvice.SELF_CARE -> R.string.assist_advice_self_care
    HelperAdvice.SUPPORTING_OTHERS -> R.string.assist_advice_supporting_others
    HelperAdvice.GENERAL -> R.string.assist_advice_general
}

/** Conversation starters that fit what is really in the app. They hold no private words. */
internal fun helperStarters(context: HelperContext?): List<Int> = if (context == null) emptyList() else listOfNotNull(
    R.string.assist_chip_now,
    R.string.assist_chip_plan.takeIf { context.planSteps.orEmpty().any { !it.done } },
    R.string.assist_chip_stay.takeIf { context.contacts.any { it.safeToStay } },
    R.string.assist_chip_unread.takeIf { context.unreadChats.isNotEmpty() },
    R.string.assist_chip_notes.takeIf { context.notes.isNotEmpty() },
    R.string.assist2_chip_word,
    R.string.assist2_chip_list,
    R.string.assist2_chip_sum,
    R.string.assist_chip_calm,
    R.string.assist_chip_leaving,
)
