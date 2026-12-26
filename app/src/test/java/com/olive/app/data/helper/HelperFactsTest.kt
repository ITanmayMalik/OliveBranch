// One question gets one answer: only the fact that was asked for, in every language, with simple follow-ups.
package com.olive.app.data.helper

import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.DeliveryAddress
import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.data.account.SafeContact
import com.olive.app.data.account.UserProfile
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.Friend
import com.olive.app.data.safety.SafetyChecklistItem
import com.olive.app.data.safety.SafetyField
import com.olive.app.data.safety.SafetyPlan
import com.olive.app.data.safety.writeSafetyChecklist
import java.time.LocalDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class HelperFactsTest {
    private val now = 1_800_000_000_000L
    private val locales = listOf("en", "fr", "es", "ar", "zh-rCN")
    private val strings = HelperStrings { id, values -> RuntimeEnvironment.getApplication().getString(id, *values) }
    private val engine = HelperEngine(emptyList(), emptyList(), emptyList(), null, HelperTexts("URGENT", "LINES", "TOPIC", "UNKNOWN"))

    private val profile = UserProfile(
        username = "maple", fullName = "Sarah Jones", affectedNames = "Leo", abuserName = "Pat", dob = "1990-03-14", situation = "Living apart",
        email = "sarah@example.org", phone = "4165550177", role = AccountRole.USER,
        address = DeliveryAddress(line1 = "12 Elm Street", city = "Toronto", province = "ON", postalCode = "M5V 2T6"),
        contacts = listOf(
            SafeContact("c1", "Ana Lopez", "Call 416 555 0100, ana@example.org", safeToStay = true, linkedUid = "ana", relationship = "Sister"),
            SafeContact("c2", "Sam", "Neighbour"),
        ),
    )
    private val everything = listOf("Sarah", "maple", "1990", "177", "sarah@example.org", "Elm", "Living apart", "Leo", "Pat")

    private fun source(profile: UserProfile = this.profile, steps: Int = 3) = HelperContextSource(
        role = AccountRole.USER, enrolledRole = AccountRole.USER, signedInUid = "owner", username = profile.username, profile = profile,
        plan = SafetyPlan(
            "owner",
            fields = mapOf(
                "primary_grab" to SafetyField(
                    writeSafetyChecklist(
                        listOf(SafetyChecklistItem("1", "Charger", checked = true), SafetyChecklistItem("2", "Spare keys"), SafetyChecklistItem("3", "Water")).take(steps)
                    )
                )
            ),
        ),
        entries = listOf(
            PrivateEntry("n1", timestamp = 3, title = "Shopping", body = "Milk"), PrivateEntry("n2", timestamp = 2, title = "Garden", body = "Seeds"),
            PrivateEntry("n3", timestamp = 1, title = "Noon", body = "Shouting", kind = PrivateEntryKind.Incident),
        ),
        conversations = listOf(ChatConversation("chat", "f", listOf("owner", "ana"), mapOf("owner" to "maple", "ana" to "ana_l"))),
        unreadIds = setOf("chat"), friends = listOf(Friend("f", "ana", "ana_l")), locationOwner = "owner", failedPinAttempts = 2,
    )

    private fun ask(question: String, previous: HelperReply? = null, source: HelperContextSource = source()) =
        HelperAssistant(engine, source.role, strings, Locale.CANADA) { LocalDateTime.of(2026, 12, 24, 9, 30) }
            .reply(question, buildHelperContext(source, question, now), previous)

    /** The answer is one line with [value] and nothing else from the profile. */
    private fun assertOnly(value: String, vararg questions: String) = questions.forEach { question ->
        val reply = ask(question)
        assertTrue("$question -> ${reply.answer.text}", value in reply.answer.text)
        assertFalse(question, '\n' in reply.answer.text || '•' in reply.answer.text)
        everything.filterNot { it in value || value in it }.forEach { assertFalse("$question told $it", it in reply.answer.text) }
        assertNull(question, reply.closing)
        assertTrue(question, reply.people.isEmpty() && reply.steps.isEmpty() && reply.answer.hotlines.isEmpty() && reply.answer.pages.isEmpty())
    }

    @Test
    fun askingForMyNameGivesOnlyTheName() {
        val plain = setOf("Your name is Sarah Jones.", "You're Sarah Jones.", "It's Sarah Jones.")
        listOf("what's my name", "What is my name?", "whats my name", "tell me my name please", "Who am I?", "do you know my name", "tell me what my name is").forEach {
            val reply = ask(it)
            assertTrue("$it -> ${reply.answer.text}", reply.answer.text in plain)
            assertTrue(it, reply.actions.isEmpty())
        }
        assertOnly("Sarah", "what's my first name")
        assertFalse("Jones" in ask("what's my first name").answer.text)
        assertEquals("Your last name is Jones.", ask("what is my last name").answer.text)
    }

    @Test
    fun everyFactIsAnsweredByItselfInFiveLanguages() {
        assertOnly("Sarah Jones", "Comment je m'appelle ?", "Quel est mon nom ?", "¿Cómo me llamo?", "¿Cuál es mi nombre?", "ما اسمي؟", "ما هو اسمي", "我叫什么名字？", "我的名字是什么")
        assertOnly("416 555 0177", "what's my phone number", "my number?", "quel est mon numéro de téléphone", "¿cuál es mi número de teléfono?", "ما رقم هاتفي؟", "我的电话号码是多少？")
        assertOnly("1990", "when is my birthday", "what's my date of birth", "quelle est ma date de naissance", "¿cuándo es mi cumpleaños?", "متى عيد ميلادي؟", "我的生日是哪天")
        assertOnly("sarah@example.org", "what is my email", "quelle est mon adresse e-mail", "¿cuál es mi correo?", "ما هو بريدي الإلكتروني", "我的邮箱是什么")
        assertOnly("12 Elm Street", "what's my address", "where do I live?", "quelle est mon adresse", "¿dónde vivo?", "ما عنواني", "我住在哪里")
        assertOnly("36", "how old am I", "quel âge ai-je ?", "¿cuántos años tengo?", "كم عمري", "我多大了")
        assertOnly("maple", "what's my username", "quel est mon nom d'utilisateur", "¿cuál es mi nombre de usuario?", "ما اسم المستخدم الخاص بي", "我的用户名是什么")
        assertOnly("Toronto", "what city do I live in")
        assertOnly("M5V 2T6", "what's my postal code")
        assertOnly("Living apart", "what is my situation")
    }

    @Test
    fun countsAndProgressAreOneSentence() {
        fun text(id: Int, vararg values: String) = strings.get(id, *values)
        fun assertText(expected: String, vararg questions: String) = questions.forEach {
            val reply = ask(it)
            assertEquals(it, expected, reply.answer.text)
            assertTrue(it, reply.notes.isEmpty() && reply.steps.isEmpty() && reply.people.isEmpty())
        }
        assertText(text(R.string.brain_notes_many, "3"), "how many notes do I have", "combien de notes ai-je", "¿cuántas notas tengo?", "كم ملاحظة لدي", "我有多少条笔记")
        assertText(text(R.string.brain_incidents_one), "how many incidents do I have")
        assertText(text(R.string.brain_contacts_many, "2"), "how many contacts do I have", "combien de contacts ai-je", "¿cuántos contactos tengo?", "我有几个联系人")
        assertText(text(R.string.assist_docs_none), "how many documents do I have")
        assertText(text(R.string.brain_friends_one), "how many friends do I have")
        assertText(text(R.string.brain_unread_one, "ana_l"), "do I have unread messages", "how many unread messages do I have", "ai-je des messages non lus", "¿tengo mensajes sin leer?", "هل لدي رسائل غير مقروءة؟", "我有未读消息吗")
        assertText(text(R.string.assist_plan_progress, "1", "3"), "how is my plan going", "how far am I in my plan", "où en est mon plan", "¿cómo va mi plan?", "我的计划进度")
        assertText(text(R.string.brain_plan_left_many, "2"), "how many steps are left in my plan", "¿cuántos pasos me quedan?", "还剩几步")
        assertText(text(R.string.brain_plan_next, "Spare keys"), "what's the next step in my plan")
        assertText(text(R.string.brain_pin_many, "2"), "how many wrong PIN attempts")
        assertText(text(R.string.assist_location_off), "am I sharing my location")
    }

    @Test
    fun listsStillComeWhenTheyAreAskedFor() {
        assertEquals(listOf("n1", "n2", "n3"), ask("show my latest notes").notes.map { it.id })
        assertEquals(listOf("n1"), ask("show me my last note").notes.map { it.id })
        assertEquals(listOf("Spare keys", "Water"), ask("What is left in my plan?").steps.map { it.text })
    }

    @Test
    fun theWholeProfileNeedsARealRequest() {
        listOf("show my whole profile", "what do you know about me", "montre mon profil complet", "muestra mi perfil", "اعرض ملفي الشخصي", "显示我的个人资料").forEach { question ->
            val text = ask(question).answer.text
            everything.forEach { assertTrue("$question misses $it", it in text) }
        }
        listOf("how do I change my name", "who can see my address", "my name is Sarah", "delete my account", "how many people can see my profile").forEach { question ->
            val text = ask(question).answer.text
            everything.forEach { assertFalse("$question told $it", it in text) }
        }
    }

    @Test
    fun aMissingFactIsSaidInAFewWordsWithAWayToAddIt() {
        val empty = source(UserProfile(username = "maple", role = AccountRole.USER))
        val missing = setOf(strings.get(R.string.brain_missing_1), strings.get(R.string.brain_missing_2))
        listOf("what's my name", "what's my phone number", "when is my birthday", "what's my address", "how old am I").forEach {
            val reply = ask(it, source = empty)
            assertTrue(it, reply.answer.text in missing)
            assertEquals(it, listOf(HelperAction.OpenPage("Profile")), reply.actions)
        }
        val appointment = ask("when is my next appointment")
        assertEquals(strings.get(R.string.brain_appointment), appointment.answer.text)
        assertEquals(listOf(HelperAction.StartNote(incident = false)), appointment.actions)
        assertEquals(strings.get(R.string.brain_secret), ask("what is my PIN").answer.text)
    }

    @Test
    fun aContactsNumberIsGivenWithoutTheRestOfTheCard() {
        val expected = strings.get(R.string.brain_person_phone, "Ana Lopez", "416 555 0100")
        listOf(
            "what's Ana's phone number", "Ana's number", "what is the number for Ana Lopez", "what's my sister's number",
            "quel est le numéro d'Ana", "¿cuál es el número de Ana?", "ما رقم هاتف Ana", "Ana的电话是多少",
        ).forEach {
            val reply = ask(it)
            assertEquals(it, expected, reply.answer.text)
            assertEquals(it, listOf(HelperAction.Dial("c1", "Ana Lopez", "4165550100")), reply.actions)
            assertTrue(it, reply.people.isEmpty())
        }
        assertEquals(strings.get(R.string.brain_person_missing, "Sam"), ask("what's Sam's number").answer.text)
        assertEquals(strings.get(R.string.brain_person_relation, "Ana Lopez", "Sister"), ask("who is Ana").answer.text)
        assertEquals(strings.get(R.string.brain_person_safe, "Ana Lopez"), ask("is Ana safe to stay with").answer.text)
        assertEquals(strings.get(R.string.brain_person_not_marked, "Sam"), ask("can I stay with Sam").answer.text)
        assertEquals(strings.get(R.string.brain_person_far_unknown, "Ana Lopez"), ask("how far is Ana").answer.text)
        // Asking to call or change something is still a request, not a question.
        assertEquals(listOf(HelperAction.Dial("c1", "Ana Lopez", "4165550100")), ask("call Ana").actions)
        assertTrue(ask("change Ana's number to 416 555 0122").actions.single() is HelperAction.EditContact)
    }

    @Test
    fun shortFollowUpsAreUnderstood() {
        val phone = ask("what's my phone number", ask("what's my name"))
        assertTrue("416 555 0177" in ask("and my phone?", ask("what's my name")).answer.text)
        assertTrue("416 555 0100" in ask("what about Ana?", phone).answer.text)
        val ana = ask("who is Ana")
        val hers = ask("what's her number?", ana)
        assertTrue("416 555 0100" in hers.answer.text)
        assertTrue("ana@example.org" in ask("and her email?", hers).answer.text)
        assertTrue("416 555 0177" in ask("and mine?", hers).answer.text)
        // Ana was talked about before the person's own number.
        assertTrue("416 555 0100" in ask("what about hers?", ask("what's my phone number", ana)).answer.text)
        assertEquals(strings.get(R.string.brain_who), ask("what about hers?", phone).answer.text)
        assertTrue("416 555 0100" in ask("et son numéro ?", ana).answer.text)
        assertTrue("416 555 0100" in ask("¿y su teléfono?", ana).answer.text)
        assertTrue("416 555 0100" in ask("وما رقمها؟", ana).answer.text)
        assertTrue("416 555 0100" in ask("那她的电话呢", ana).answer.text)
        val both = ask("what's my name and phone number").answer.text
        assertTrue(both, "Sarah Jones" in both && "416 555 0177" in both && "Elm" !in both)
    }

    @Test
    fun yesOffersAgainAndNeverActs() {
        val offer = ask("call Ana")
        val yes = ask("yes please", offer)
        assertEquals(offer.actions, yes.actions)
        assertTrue(yes.actions.all(HelperAction::needsConfirmation))
        assertEquals(strings.get(R.string.brain_no_problem), ask("no thanks", offer).answer.text)
        assertTrue(ask("no thanks", offer).actions.isEmpty())
        val urgent = ask("he hit me")
        assertTrue(ask("yes", urgent).answer.urgent)
        assertTrue(ask("he is here", offer).answer.urgent)
    }

    @Test
    fun aWorryAboutSomeoneKnowingAnAddressGetsHelpNotTheAddress() {
        listOf(
            "he knows where I live", "someone found out my address", "my ex has my number", "il connaît mon adresse", "él sabe dónde vivo",
            "هو يعرف عنواني", "他知道我的地址",
        ).forEach {
            val reply = ask(it)
            assertEquals(it, HelperIntent.ADVICE, reply.intent)
            assertNotNull(it, reply.closing)
            assertTrue(it, HelperAction.RequestStaff in reply.actions)
            everything.forEach { value -> assertFalse("$it told $value", value in reply.answer.text) }
        }
    }

    @Test
    fun anotherRoleNeverGetsPersonalFacts() {
        val reply = HelperAssistant(engine, AccountRole.STAFF, strings).reply("what's my name", buildHelperContext(source(), "", now))
        assertFalse("Sarah" in reply.answer.text)
    }

    @Test
    fun wordingVariesButStaysTheSameForTheSameQuestion() {
        val questions = listOf("what's my name", "what is my name", "tell me my name", "who am I", "do you know my name", "my name please", "say my name")
        assertTrue(questions.map { ask(it).answer.text }.distinct().size > 1)
        questions.forEach { assertEquals(ask(it).answer.text, ask(it).answer.text) }
        val thanks = setOf(R.string.assist2_welcome, R.string.brain_welcome_2, R.string.brain_welcome_3).map { strings.get(it) }
        listOf("thanks", "thank you so much", "thanks for your help", "gracias por todo", "谢谢").forEach { assertTrue(it, ask(it).answer.text in thanks) }
    }

    @Test
    fun answersAreShortInEveryLanguage() {
        locales.forEach { locale ->
            RuntimeEnvironment.setQualifiers(locale)
            listOf("what's my name", "what's my phone number", "when is my birthday", "how many notes do I have", "how is my plan going", "am I sharing my location").forEach {
                val reply = ask(it)
                assertTrue("$locale $it ${reply.answer.text}", reply.answer.text.length <= 100 && '\n' !in reply.answer.text)
                assertNull(reply.closing)
            }
            assertNotNull(locale, ask("what should I do").closing)
        }
    }

    @Test
    fun readableNumbersKeepTheirDigits() {
        assertEquals("416 555 0100", helperReadableNumber("4165550100"))
        assertEquals("+1 416 555 0100", helperReadableNumber("+14165550100"))
        assertEquals("+442079460958", helperReadableNumber("+442079460958"))
        assertEquals("416-555-0100", helperReadableNumber("416-555-0100"))
    }

    @Test
    fun aNumberKeepsItsOrderInsideArabic() {
        val question = "what is my phone number"
        fun answer(locale: java.util.Locale) = HelperAssistant(engine, AccountRole.USER, strings, locale)
            .reply(question, buildHelperContext(source(), question, now)).answer.text
        assertTrue("\u2066416 555 0177\u2069" in answer(java.util.Locale.forLanguageTag("ar")))
        assertTrue("\u2066" !in answer(java.util.Locale.CANADA))
    }
}
