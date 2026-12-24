// Personal answers: who may have them, what they contain, and what always needs a confirmation.
package com.olive.app.data.helper

import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.account.SafeContact
import com.olive.app.data.account.UserProfile
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.data.messaging.Friend
import com.olive.app.data.safety.SafetyChecklistItem
import com.olive.app.data.safety.SafetyField
import com.olive.app.data.safety.SafetyPlan
import com.olive.app.data.safety.readSafetyChecklist
import com.olive.app.data.safety.writeSafetyChecklist
import java.io.File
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
class HelperAssistantTest {
    private val now = 1_800_000_000_000L
    private val locales = listOf("en", "fr", "es", "ar", "zh-rCN")
    private val strings = HelperStrings { id, values -> RuntimeEnvironment.getApplication().getString(id, *values) }
    private val engine = HelperEngine(emptyList(), emptyList(), emptyList(), null, HelperTexts("URGENT", "LINES", "TOPIC", "UNKNOWN"))

    private val ana = SafeContact("c1", "Ana Lopez", "Call 416 555 0100", safeToStay = true, linkedUid = "ana", relationship = "Sister")
    private val sam = SafeContact("c2", "Sam", "Neighbour", linkedUid = "sam")

    private fun plan(vararg rows: SafetyChecklistItem, owner: String = "owner") =
        SafetyPlan(owner, fields = mapOf("primary_grab" to SafetyField(writeSafetyChecklist(rows.toList()))))

    private fun source(
        role: AccountRole = AccountRole.USER,
        enrolled: AccountRole? = role,
        uid: String = "owner",
        plan: SafetyPlan? = plan(SafetyChecklistItem("1", "Spare keys"), SafetyChecklistItem("2", "Charger", checked = true)),
        entries: List<PrivateEntry> = emptyList(),
        documentsOwner: String? = null,
        locationOwner: String? = null,
        own: MapLocationPoint? = null,
        points: List<MapLocationPoint> = emptyList(),
        contacts: List<SafeContact> = listOf(ana, sam),
    ) = HelperContextSource(
        role = role, enrolledRole = enrolled, signedInUid = uid, username = "fixture",
        profile = UserProfile(username = "fixture", contacts = contacts, role = role),
        plan = plan, entries = entries, documentsOwner = documentsOwner, friends = listOf(Friend("f", "ana", "ana_l")),
        locationOwner = locationOwner, ownPoint = own, contactPoints = points,
    )

    private fun context(source: HelperContextSource = source(), question: String = "") = buildHelperContext(source, question, now)

    private fun ask(question: String, source: HelperContextSource = source()) =
        HelperAssistant(engine, source.role, strings).reply(question, buildHelperContext(source, question, now))

    private fun point(uid: String, latitude: Double, updatedAt: Long = now, lastKnown: Boolean = false) =
        MapLocationPoint(uid, uid, latitude, -79.0, updatedAt, live = true, lastKnown = lastKnown)

    @Test
    fun onlyTheSignedInUserHasAContext() {
        assertNotNull(context())
        AccountRole.entries.filter { it != AccountRole.USER }.forEach { assertNull(context(source(role = it))) }
        assertNull(context(source(enrolled = AccountRole.STAFF)))
        assertNull(context(source(enrolled = null)))
        assertNull(context(source(uid = "")))
        assertNull(context(source(plan = plan(owner = "other"))))
        assertNull(context(source(documentsOwner = "other")))
        assertNull(context(source(locationOwner = "other")))
    }

    @Test
    fun deletedNotesAreLeftOutAndBodiesNeedAQuestionAboutThem() {
        val entries = listOf(
            PrivateEntry("a", timestamp = 1, title = "Car", body = "He took the car"),
            PrivateEntry("b", timestamp = 2, title = "Gone", body = "Deleted car words", deletedAt = 5L),
            PrivateEntry("c", timestamp = 3, title = "Purged", body = "", purgedAt = 6L),
        )
        val listed = context(source(entries = entries), "show my latest notes")!!.notes
        assertEquals(listOf("a"), listed.map { it.id })
        assertNull(listed.single().body)
        val found = ask("what did I write about the car", source(entries = entries))
        assertEquals(listOf("He took the car"), found.notes.map { it.body })
    }

    @Test
    fun distanceIsOnlyComparedWhenItIsReallyKnown() {
        val unknown = ask("Who can I text?")
        assertTrue(strings.get(R.string.assist_distance_none) in unknown.answer.text)
        assertEquals(listOf("Ana Lopez", "Sam"), unknown.people.map { it.name })

        fun located(vararg points: MapLocationPoint, own: MapLocationPoint = point("owner", 43.0)) =
            ask("Who can I text?", source(locationOwner = "owner", own = own, points = points.toList()))
        val one = located(point("ana", 43.1))
        assertTrue(strings.get(R.string.assist_distance_partial) in one.answer.text)
        assertFalse("closest" in one.answer.text)
        val both = located(point("ana", 43.5), point("sam", 43.1))
        assertTrue(strings.get(R.string.assist_distance_closest, "Sam") in both.answer.text)
        val stale = located(point("ana", 43.5), point("sam", 43.1), own = point("owner", 43.0, now - HELPER_LOCATION_WINDOW_MS - 1))
        assertTrue(stale.people.all { it.distanceKm == null })
        assertTrue(located(point("ana", 43.1, lastKnown = true)).people.all { it.distanceKm == null })
        assertEquals(strings.get(R.string.assist_distance_unknown), helperDistanceText(null, strings))
    }

    @Test
    fun aPlanThatIsNotLoadedIsNeverCalledEmpty() {
        assertEquals(strings.get(R.string.assist_plan_loading), ask("help me with my safety plan", source(plan = null)).answer.text)
        assertEquals(strings.get(R.string.assist_plan_empty), ask("help me with my safety plan", source(plan = plan())).answer.text)
        val reply = ask("help me with my safety plan")
        assertEquals(HelperIntent.PLAN_HELP, reply.intent)
        assertEquals(listOf("Spare keys"), reply.steps.map { it.text })
        assertEquals(HelperProgress(1, 2), reply.progress)
    }

    @Test
    fun everyAdviceTopicEndsWithAPersonInEveryLanguage() {
        val questions = mapOf(
            HelperAdvice.LEAVING to "I am thinking about leaving",
            HelperAdvice.DOCUMENTING to "how should I document the abuse",
            HelperAdvice.DIGITAL to "is he checking my phone",
            HelperAdvice.CHILDREN to "how do I talk to my kids",
            HelperAdvice.WORK to "should I tell my boss",
            HelperAdvice.MONEY to "I have no money",
            HelperAdvice.OVERWHELMED to "I feel overwhelmed",
            HelperAdvice.SELF_CARE to "how do I take care of myself",
            HelperAdvice.SUPPORTING_OTHERS to "how can I support a friend",
            HelperAdvice.GENERAL to "what should I do",
        )
        assertEquals(HelperAdvice.entries.toSet(), questions.keys)
        val closings = mapOf(
            AccountRole.USER to R.string.assist_closing_user, AccountRole.SAFE_CONTACT to R.string.assist_closing_contact,
            AccountRole.STAFF to R.string.assist_closing_staff, AccountRole.ADMIN to R.string.assist_closing_staff,
        )
        locales.forEach { locale ->
            RuntimeEnvironment.setQualifiers(locale)
            questions.forEach { (topic, question) ->
                closings.forEach { (role, closing) ->
                    val reply = ask(question, source(role = role))
                    val label = "$locale $topic $role"
                    assertEquals(label, HelperIntent.ADVICE, reply.intent)
                    assertEquals(label, strings.get(adviceText(topic)), reply.answer.text)
                    assertEquals(label, strings.get(closing), reply.closing)
                    assertEquals(label, role == AccountRole.USER, HelperAction.RequestStaff in reply.actions)
                }
                assertEquals(strings.get(adviceText(topic)), HelperSafety.cleanModelText(strings.get(adviceText(topic))))
            }
        }
    }

    @Test
    fun askingForHelpNowIsUrgentAndAskingAboutTheAppIsNot() {
        listOf(
            "I need help right now", "I need help now", "J'ai besoin d'aide maintenant", "Necesito ayuda ahora mismo",
            "أحتاج إلى المساعدة الآن", "我现在需要帮助",
        ).forEach { assertTrue(it, HelperSafety.isUrgent(it)) }
        listOf(
            "I need help with my notes now", "I need help right now with my notes", "J'ai besoin d'aide avec mes notes maintenant",
            "Necesito ayuda con mis notas ahora", "أحتاج مساعدة في ملاحظاتي الآن", "我现在需要帮助写笔记",
        ).forEach { assertFalse(it, HelperSafety.isUrgent(it)) }
    }

    @Test
    fun urgentAnswersShowSafePeopleStepsAndStaffWithoutPraise() {
        val reply = ask("I need help right now")
        assertTrue(reply.answer.urgent)
        assertEquals(listOf("Ana Lopez"), reply.people.map { it.name })
        assertEquals(listOf("Spare keys"), reply.steps.map { it.text })
        assertEquals(listOf(HelperAction.RequestStaff), reply.actions)
        assertNull(reply.cheer)
        assertNull(reply.progress)
    }

    @Test
    fun gatedActionsAlwaysNeedAConfirmation() {
        listOf(
            HelperAction.AddPlanItem("grab", "Keys"), HelperAction.OpenChat("ana", "Ana"), HelperAction.RequestStaff,
            HelperAction.Dial("c1", "Ana", "4165550100"), HelperAction.OpenPage(STAFF_HELP_PAGE),
            HelperAction.SendMessage("ana", "Ana", "Hi"), HelperAction.SaveNote("", "Milk"), HelperAction.AddToNote("n", "List", listOf("Milk")),
            HelperAction.PinNote("n", "List", true), HelperAction.TrashNote("n", "List"), HelperAction.TickPlanItem("grab", "1", "Keys", true),
            HelperAction.AddContact("Mia", "416 555 0100", false), HelperAction.EditContact("c1", "Ana", safeToStay = false),
            HelperAction.SetAppearance(HelperLook.DARK), HelperAction.SetIdleMinutes(5),
            HelperAction.ShareLocation("ana", "Ana", 1), HelperAction.StopSharing,
        ).forEach { assertTrue("$it", it.needsConfirmation) }
        assertEquals(HelperAction.RequestStaff, helperPageAction(STAFF_HELP_PAGE))
        listOf(HelperAction.OpenPage("Notes"), HelperAction.StartNote(false), HelperAction.OpenNote("n"), HelperAction.GetModel)
            .forEach { assertFalse("$it", it.needsConfirmation) }
    }

    @Test
    fun requestsBecomeOffersAndNothingElse() {
        assertEquals(listOf(HelperAction.AddPlanItem("grab", "Phone charger")), ask("Add Phone charger to my plan").actions)
        assertEquals(listOf(HelperAction.RequestStaff), ask("I want to talk to staff").actions)
        assertEquals(listOf(HelperAction.OpenChat("ana", "Ana Lopez")), ask("message Ana").actions)
        assertEquals(listOf(HelperAction.Dial("c1", "Ana Lopez", "4165550100")), ask("call Ana").actions)
        assertTrue(ask("call Sam").actions.isEmpty())
        assertEquals(listOf(HelperAction.StartNote(incident = true)), ask("record an incident").actions)
    }

    @Test
    fun aConfirmedActionIsCheckedAgainstTheSessionAsItIsNow() {
        fun problem(action: HelperAction, current: HelperContextSource = source(), owner: String? = "owner") =
            helperActionProblem(HelperPendingAction(action, owner, AccountRole.USER), current)
        val chat = HelperAction.OpenChat("ana", "Ana")
        assertNull(problem(chat))
        assertEquals(HelperActionProblem.CHANGED, problem(chat, owner = "other"))
        assertEquals(HelperActionProblem.CHANGED, problem(chat, source(uid = "other")))
        assertEquals(HelperActionProblem.CHANGED, problem(chat, source(role = AccountRole.STAFF)))
        assertEquals(HelperActionProblem.CHANGED, problem(HelperAction.OpenChat("gone", "Gone")))
        val dial = HelperAction.Dial("c1", "Ana", "4165550100")
        assertNull(problem(dial))
        assertEquals(HelperActionProblem.CHANGED, problem(dial, source(contacts = listOf(ana.copy(details = "416 555 0199")))))
    }

    @Test
    fun planStepsRespectTheLimitsOfThePlanEditor() {
        fun edit(plan: SafetyPlan?, text: String = "Medicine") = helperPlanEdit(plan, "owner", HelperAction.AddPlanItem("grab", text))
        val ready = edit(plan(SafetyChecklistItem("1", "Keys"))) as HelperPlanEdit.Ready
        assertEquals("primary_grab", ready.key)
        assertEquals(listOf("Keys", "Medicine"), readSafetyChecklist(ready.value).map { it.text })

        fun refused(problem: HelperActionProblem, plan: SafetyPlan?, text: String = "Medicine") =
            assertEquals(HelperPlanEdit.Refused(problem), edit(plan, text))
        refused(HelperActionProblem.PLAN_NOT_LOADED, null)
        refused(HelperActionProblem.CHANGED, plan(owner = "other"))
        refused(HelperActionProblem.PLAN_DUPLICATE, plan(SafetyChecklistItem("1", "medicine")))
        refused(HelperActionProblem.PLAN_FULL, plan(SafetyChecklistItem("1", "x".repeat(3_900))))
        refused(HelperActionProblem.PLAN_FULL, plan(*Array(80) { SafetyChecklistItem("$it", "$it") }))
        refused(HelperActionProblem.PLAN_FULL, plan(*Array(81) { SafetyChecklistItem("$it", "$it") }))
        val conflict = SafetyPlan("owner", fields = mapOf("primary_grab" to SafetyField("", conflictValue = "x", conflictRevision = 2L)))
        refused(HelperActionProblem.PLAN_CONFLICT, conflict)
    }

    @Test
    fun onlyOneClearPhoneNumberCounts() {
        assertEquals("+14165550100", helperPhone("Cell: +1 (416) 555-0100"))
        assertNull(helperPhone("416 555 0100 or 416 555 0101"))
        assertNull(helperPhone("Lives at 12 Elm Street"))
        // Digits written after a number must never join it.
        listOf(
            "416-555-0100 (2nd floor)", "4165550100 22 King St", "416 555 0100 5", "555-0100 123 Main",
            "+44 20 7946 0958 22", "+1 416 555 0100 2",
        ).forEach { assertNull(it, helperPhone(it)) }
        assertEquals("4165550100", helperPhone("416-555-0100"))
        assertEquals("4165550100", helperPhone("Home 416.555.0100, unit B"))
        assertEquals("+442079460958", helperPhone("Mobile +442079460958"))
        assertFalse("555" in helperPrompt("Is 416 555 0100 right?", "Call 416-555-0100"))
    }

    @Test
    fun coverAppsNeverReachTheHelperData() {
        val covers = listOf(File("src/main/java/com/olive/app/ui/covers"), File("app/src/main/java/com/olive/app/ui/covers"))
            .first { it.isDirectory }
        covers.walkTopDown().filter { it.extension == "kt" }.forEach {
            assertFalse(it.name, "com.olive.app.data.helper" in it.readText())
        }
    }
}
