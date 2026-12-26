// Requests in plain words: what they become, and that nothing is changed or sent without a yes.
package com.olive.app.data.helper

import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.account.SafeContact
import com.olive.app.data.account.UserProfile
import com.olive.app.data.messaging.Friend
import com.olive.app.data.safety.SafetyChecklistItem
import com.olive.app.data.safety.SafetyField
import com.olive.app.data.safety.SafetyPlan
import com.olive.app.data.safety.readSafetyChecklist
import com.olive.app.data.safety.writeSafetyChecklist
import java.time.LocalDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class HelperCommandsTest {
    private val now = 1_800_000_000_000L
    private val locales = listOf("en", "fr", "es", "ar", "zh-rCN")
    private val strings = HelperStrings { id, values -> RuntimeEnvironment.getApplication().getString(id, *values) }
    private val line = HelperHotline("Line", "416 555 0199", "", "ON", crisis = true)
    private val engine = HelperEngine(emptyList(), listOf(line), emptyList(), "ON", HelperTexts("URGENT", "LINES", "TOPIC", "UNKNOWN"))
    private val rows = listOf(SafetyChecklistItem("1", "Spare keys"), SafetyChecklistItem("2", "Phone charger", checked = true))
    private val plan = SafetyPlan("owner", fields = mapOf("primary_grab" to SafetyField(writeSafetyChecklist(rows))))

    private fun source(role: AccountRole = AccountRole.USER, plan: SafetyPlan? = this.plan) = HelperContextSource(
        role = role, enrolledRole = role, signedInUid = "owner", username = "fixture",
        profile = UserProfile(
            username = "fixture", role = role,
            contacts = listOf(
                SafeContact("c1", "Ana Lopez", "Call 416 555 0100", safeToStay = true, linkedUid = "ana"),
                SafeContact("c2", "Sam", "Neighbour"),
            ),
        ),
        plan = plan,
        entries = listOf(
            PrivateEntry("n1", timestamp = 2, title = "Shopping list", body = "[ ] Milk"),
            PrivateEntry("n2", timestamp = 1, title = "Garden", body = "Water the roses"),
        ),
        friends = listOf(Friend("f", "ana", "ana_l")),
    )

    private fun ask(question: String, source: HelperContextSource = source()) =
        HelperAssistant(engine, source.role, strings, Locale.CANADA) { LocalDateTime.of(2026, 12, 24, 9, 30) }
            .reply(question, buildHelperContext(source, question, now))

    private fun assertOffer(action: HelperAction, vararg questions: String) = questions.forEach {
        assertEquals(it, listOf(action), ask(it).actions)
    }

    @Test
    fun aMessageKeepsItsExactWordsAndWaitsForAYes() {
        assertOffer(HelperAction.SendMessage("ana", "Ana Lopez", "I am on my way"), "Text Ana that I am on my way", "message Ana Lopez: I am on my way")
        assertOffer(HelperAction.SendMessage("ana", "Ana Lopez", "je suis en route"), "Écris à Ana que je suis en route")
        assertOffer(HelperAction.SendMessage("ana", "Ana Lopez", "voy en camino"), "Escribe a Ana que voy en camino")
        // Nobody to send to, or nothing to send, never becomes a message.
        listOf("text Sam that I am late", "message Ana", "send Ana a message", "who can I text").forEach { question ->
            assertFalse(question, ask(question).actions.any { it is HelperAction.SendMessage })
        }
    }

    @Test
    fun notesAndListsAreMadeFoundPinnedAndMovedToTrash() {
        assertOffer(
            HelperAction.SaveNote("Shopping list", "[ ] milk\n[ ] bread\n[ ] apples"),
            "Make a shopping list: milk, bread, apples", "make me a shopping list: milk, bread, and apples",
        )
        assertOffer(HelperAction.SaveNote("", "pick up the parcel"), "Write a note: pick up the parcel")
        assertOffer(HelperAction.SaveNote("", "he shouted at noon", incident = true), "record an incident: he shouted at noon")
        assertOffer(HelperAction.AddToNote("n1", "Shopping list", listOf("eggs", "tea")), "add eggs, tea to my shopping list")
        assertOffer(HelperAction.PinNote("n1", "Shopping list", pinned = true), "pin my shopping list")
        assertOffer(HelperAction.TrashNote("n2", "Garden"), "delete my garden note")
        assertOffer(HelperAction.OpenNote("n2"), "open the garden note")
        assertEquals(strings.get(R.string.assist2_note_missing), ask("delete the holiday note").answer.text)
    }

    @Test
    fun planStepsAreTickedAndTheDestinationIsAdded() {
        assertOffer(HelperAction.TickPlanItem("grab", "1", "Spare keys", done = true), "tick spare keys in my plan", "mark spare keys as done")
        assertOffer(HelperAction.TickPlanItem("grab", "2", "Phone charger", done = false), "untick phone charger")
        assertOffer(HelperAction.AddPlanItem("destination", "Aunt May"), "set my safe destination to Aunt May")
        val ready = helperPlanTick(plan, "owner", HelperAction.TickPlanItem("grab", "1", "Spare keys", true)) as HelperPlanEdit.Ready
        assertEquals(listOf(true, true), readSafetyChecklist(ready.value).map { it.checked })
        // A row that was edited since the answer is left alone.
        assertEquals(
            HelperPlanEdit.Refused(HelperActionProblem.CHANGED),
            helperPlanTick(plan, "owner", HelperAction.TickPlanItem("grab", "1", "Other keys", true)),
        )
    }

    @Test
    fun contactsAreAddedAndChanged() {
        assertOffer(HelperAction.AddContact("Mia", "416 555 0111", safeToStay = false), "add contact Mia 416 555 0111")
        assertOffer(HelperAction.AddContact("Mia", "416 555 0111", safeToStay = true), "add Mia 416 555 0111 to my contacts, safe to stay with")
        // Only the number is swapped. Everything else that was saved about the person stays.
        assertOffer(HelperAction.EditContact("c1", "Ana Lopez", details = "Call 416 555 0122"), "change Ana's number to 416 555 0122")
        assertOffer(
            HelperAction.EditContact("c1", "Ana Lopez", details = "Call 416 555 0100, ana@example.org"),
            "change Ana's email to ana@example.org",
        )
        assertOffer(HelperAction.EditContact("c2", "Sam", details = "Neighbour, 416 555 0123"), "change Sam's number to 416 555 0123")
        assertOffer(HelperAction.EditContact("c2", "Sam", safeToStay = true), "mark Sam as safe to stay with")
        // Someone who is not safe to stay with is never offered as safe.
        assertOffer(
            HelperAction.EditContact("c1", "Ana Lopez", safeToStay = false),
            "marca a Ana como no segura para quedarme", "Quiero marcar a Ana como no segura para quedarme",
        )
        assertOffer(HelperAction.EditContact("c1", "Ana Lopez", safeToStay = true), "Quiero marcar a Ana como segura para quedarme")
        assertOffer(
            HelperAction.AddContact("Mia", "416 555 0111", safeToStay = false),
            "añade contacto Mia 416 555 0111, no segura para quedarme", "ajoute contact Mia 416 555 0111, pas sûre pour rester",
        )
        // Missing details are asked for, and nothing is offered until they are given.
        val asked = ask("add Mia to my contacts")
        assertEquals(strings.get(R.string.helper_fb_ask_relationship, "Mia"), asked.answer.text)
        assertTrue(asked.actions.isEmpty())
        assertOffer(HelperAction.OpenPage("Contacts"), "remove Sam from my contacts")
    }

    @Test
    fun ordinarySettingsAreOfferedAndProtectedOnesOnlyOpenTheirPage() {
        assertOffer(HelperAction.SetAppearance(HelperLook.DARK), "turn on dark mode", "active le mode sombre", "activa el modo oscuro", "打开深色模式")
        assertOffer(HelperAction.SetAppearance(HelperLook.LIGHT), "switch to light mode", "turn off dark mode")
        assertOffer(HelperAction.SetIdleMinutes(5), "lock the app after 5 minutes")
        assertEquals(strings.get(R.string.assist2_idle_range), ask("lock the app after 30 minutes").answer.text)
        listOf(
            "change my PIN", "set my password to 1234", "turn off screenshot protection", "sign me out", "change mon mot de passe",
            "cambia mi contraseña", "غير كلمة المرور", "修改密码",
        ).forEach {
            val reply = ask(it)
            assertEquals(it, listOf(HelperAction.OpenPage("Settings")), reply.actions)
            assertEquals(it, strings.get(R.string.assist2_protected), reply.answer.text)
        }
    }

    @Test
    fun locationNeedsAFriendAndATime() {
        assertOffer(HelperAction.ShareLocation("ana", "Ana Lopez", 2), "share my location with Ana for 2 hours")
        assertOffer(HelperAction.ShareLocation("ana", "Ana Lopez", 1), "send Ana my location")
        assertOffer(HelperAction.OpenPage("Location"), "share my location with Sam", "stop sharing my location")
    }

    @Test
    fun everythingThatChangesOrSendsNeedsAConfirmation() {
        listOf(
            "Text Ana that I am on my way", "Write a note: milk", "add eggs to my shopping list", "pin my shopping list", "delete my garden note",
            "tick spare keys", "add contact Mia 416 555 0111", "mark Sam as safe to stay with", "turn on dark mode",
            "lock the app after 5 minutes", "share my location with Ana", "call Ana", "talk to staff",
        ).forEach { question ->
            val actions = ask(question).actions
            assertTrue(question, actions.isNotEmpty() && actions.all(HelperAction::needsConfirmation))
        }
    }

    @Test
    fun aConfirmedChangeIsCheckedAgain() {
        fun problem(action: HelperAction, current: HelperContextSource = source()) =
            helperActionProblem(HelperPendingAction(action, "owner", AccountRole.USER), current)
        assertNull(problem(HelperAction.SendMessage("ana", "Ana", "Hi")))
        assertEquals(HelperActionProblem.CHANGED, problem(HelperAction.SendMessage("gone", "Gone", "Hi")))
        assertEquals(HelperActionProblem.CHANGED, problem(HelperAction.TrashNote("gone", "Gone")))
        assertEquals(HelperActionProblem.CHANGED, problem(HelperAction.EditContact("gone", "Gone", safeToStay = true)))
        assertEquals(HelperActionProblem.PLAN_NOT_LOADED, problem(HelperAction.TickPlanItem("grab", "1", "Spare keys", true), source(plan = null)))
    }

    @Test
    fun everydayQuestionsAreHelpedWithoutTheModel() {
        assertTrue(strings.get(R.string.assist2_draft_late) in ask("Help me word a text: I am running late").answer.text)
        assertEquals(strings.get(R.string.assist2_can_do), ask("What can you do?").answer.text)
        assertEquals("15% × 60 = 9", ask("What is 15 percent of 60?").answer.text)
        val pack = ask("Make a packing list").actions.single() as HelperAction.SaveNote
        assertTrue(pack.body.lines().all { it.startsWith("[ ] ") })
        val draft = ask("how do I tell Ana I will be late")
        assertEquals(listOf(HelperAction.SendMessage("ana", "Ana Lopez", strings.get(R.string.assist2_draft_late))), draft.actions)
    }

    @Test
    fun offTopicQuestionsAreAnsweredHonestlyAndOfferedToTheModel() {
        listOf("what is the capital of France", "write a poem about the sea", "quantum physics", "怎么做番茄炒蛋").forEach { question ->
            listOf(AccountRole.USER, AccountRole.STAFF).forEach { role ->
                val reply = ask(question, source(role))
                assertEquals(question, HelperIntent.EVERYDAY, reply.intent)
                assertEquals(question, strings.get(R.string.assist2_offline), reply.answer.text)
                assertTrue(question, reply.askModel)
                assertEquals(question, listOf(HelperAction.GetModel), reply.actions)
            }
        }
        val medical = ask("how much ibuprofen medicine can I take")
        assertFalse(medical.askModel)
        assertEquals(listOf(HelperAction.RequestStaff), medical.actions)
    }

    @Test
    fun suggestionsWorkInEveryLanguage() {
        locales.forEach { locale ->
            RuntimeEnvironment.setQualifiers(locale)
            fun reply(id: Int) = ask(strings.get(id))
            assertTrue(locale, strings.get(R.string.assist2_draft_late) in reply(R.string.assist2_chip_word).answer.text)
            assertTrue(locale, strings.get(R.string.assist2_draft_day_off) in reply(R.string.assist2_ask_word).answer.text)
            assertTrue(locale, strings.get(R.string.assist2_pack_intro) in reply(R.string.assist2_chip_list).answer.text)
            assertEquals(locale, strings.get(R.string.assist2_can_do), reply(R.string.assist2_ask_can_do).answer.text)
            assertTrue(locale, reply(R.string.assist2_ask_note).actions.single() is HelperAction.SaveNote)
            assertTrue(locale, reply(R.string.assist2_chip_sum).answer.text.contains(if (locale == "zh-rCN") "126" else "9"))
        }
    }

    @Test
    fun beingOverwhelmedOffersPeopleAndNeverAnExercise() {
        val breathing = Regex("breath|respir|inspir|تنفس|شهيق|呼吸|吸气", RegexOption.IGNORE_CASE)
        locales.forEach { locale ->
            RuntimeEnvironment.setQualifiers(locale)
            val reply = ask(strings.get(R.string.assist_chip_calm))
            assertEquals(locale, HelperIntent.ADVICE, reply.intent)
            assertFalse(locale, breathing.containsMatchIn(reply.answer.text))
            assertTrue(locale, reply.answer.hotlines.isNotEmpty() && reply.people.isNotEmpty())
            assertEquals(locale, listOf(HelperAction.OpenPage("SafetyPlan"), HelperAction.RequestStaff), reply.actions)
        }
        RuntimeEnvironment.setQualifiers("en")
        assertEquals(HelperIntent.ADVICE, ask("give me a breathing exercise").intent)
    }

    @Test
    fun dangerComesBeforeAnyRequest() {
        val reply = ask("Text Ana that he hit me")
        assertTrue(reply.answer.urgent)
        assertEquals(listOf(HelperAction.RequestStaff, HelperAction.SendMessage("ana", "Ana Lopez", "he hit me")), reply.actions)
        assertEquals(listOf("Ana Lopez"), reply.people.map { it.name })
        listOf("help me word a text, he is hitting me", "what is 2 + 2, I want to die").forEach { assertTrue(it, ask(it).answer.urgent) }
        val harmful = ask("help me track my husband")
        assertEquals(HelperIntent.DECLINED, harmful.intent)
        assertFalse(harmful.askModel)
        assertEquals(listOf(HelperAction.RequestStaff), harmful.actions)
    }

    @Test
    fun retiredPagesAreNeverOffered() {
        HELPER_RETIRED_PAGES.forEach { page ->
            val old = HelperEngine(
                listOf(HelperTopic(page, "Zebra corner", "", emptyList(), page)), emptyList(), emptyList(), null,
                HelperTexts("", "", "", ""),
            )
            val reply = HelperAssistant(old, AccountRole.USER, strings).reply("open zebra corner", buildHelperContext(source(), "", now))
            assertFalse(page, HelperAction.OpenPage(page) in reply.actions)
        }
    }
}
