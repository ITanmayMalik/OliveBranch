// Follow-up questions, private detail changes and staff requests: nothing is saved without a yes or invented.
package com.olive.app.data.helper

import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.DeliveryAddress
import com.olive.app.data.account.UserProfile
import com.olive.app.data.messaging.ChatConversation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class HelperFlowsTest {
    private val strings = HelperStrings { id, values -> RuntimeEnvironment.getApplication().getString(id, *values) }
    private val engine = HelperEngine(emptyList(), emptyList(), emptyList(), null, HelperTexts("URGENT", "LINES", "TOPIC", "UNKNOWN"))
    private val profile = UserProfile(
        username = "fixture", fullName = "Sam Doe", dob = "1990-03-14", affectedNames = "Sam",
        address = DeliveryAddress(line1 = "1 Main", city = "Toronto", province = "ON", postalCode = "M5V 2T6"),
    )

    private fun source(saved: UserProfile = profile, conversations: List<ChatConversation> = emptyList()) = HelperContextSource(
        role = AccountRole.USER, enrolledRole = AccountRole.USER, signedInUid = "owner", profile = saved,
        conversations = conversations,
    )

    private fun talk(vararg said: String, source: HelperContextSource = source()): HelperReply {
        val assistant = HelperAssistant(engine, AccountRole.USER, strings)
        var reply: HelperReply? = null
        said.forEach { reply = assistant.reply(it, buildHelperContext(source, it), reply) }
        return reply!!
    }

    @Test
    fun aContactIsAskedForOneDetailAtATime() {
        assertEquals(strings.get(R.string.helper_fb_ask_name), talk("add a safe contact").answer.text)
        assertEquals(strings.get(R.string.helper_fb_ask_name), talk("save contact").answer.text)
        assertEquals(
            listOf(HelperAction.AddContact("Mia", "416 555 0111", false, "sister")),
            talk("I want to add a contact", "Mia", "she is my sister", "416 555 0111").actions,
        )
        assertEquals(
            listOf(HelperAction.AddContact("Mia", "", false)),
            talk("add a contact", "Mia", "skip", "skip").actions,
        )
        val unclear = talk("add a contact", "Mia", "friend", "next door")
        assertTrue(unclear.actions.isEmpty())
        assertEquals(strings.get(R.string.helper_fb_reach_again), unclear.answer.text)
        assertEquals(strings.get(R.string.helper_fb_cancelled), talk("add a contact", "cancel").answer.text)
        assertNull(talk("add a contact", "show my notes").asking)
        // A plea for advice is never saved as a name, also in Chinese, which has no spaces.
        assertNull(talk("add a contact", "我想离开他但不知道怎么办").asking)
        assertEquals("小明", talk("add a contact", "小明").asking?.name)
        listOf("Ajoute un contact d'urgence", "Añade un contacto de emergencia", "أضف جهة اتصال للطوارئ").forEach {
            assertEquals(it, strings.get(R.string.helper_fb_ask_name), talk(it).answer.text)
        }
    }

    @Test
    fun peopleAndDetailsAreOnlyAddedToAfterAYes() {
        val dog = HelperAction.EditProfile(HelperProfileField.PEOPLE, "Sam, dog", "Sam")
        assertEquals(listOf(dog), talk("I just got a dog and I need to escape with it too").actions)
        assertEquals(listOf(dog), talk("add another victim", "dog").actions)
        assertEquals(
            listOf(HelperAction.EditProfile(HelperProfileField.EMAIL, "sam@example.org", "")),
            talk("change my email to Sam@example.org").actions,
        )
        assertTrue(dog.needsConfirmation)
        assertNull(helperActionProblem(HelperPendingAction(dog, "owner", AccountRole.USER), source()))
        assertEquals(
            HelperActionProblem.CHANGED,
            helperActionProblem(HelperPendingAction(dog, "owner", AccountRole.USER), source(profile.copy(affectedNames = "Other"))),
        )
        // The settings form would refuse an unfinished profile, so the helper says so instead.
        assertEquals(
            strings.get(R.string.helper_fb_profile_first),
            talk("add another victim", "dog", source = source(profile.copy(dob = ""))).answer.text,
        )
    }

    @Test
    fun staffAreNeverCalledAndAnOpenStaffChatIsUsedAgain() {
        val call = talk("I want to call staff")
        assertEquals(strings.get(R.string.helper_fb_staff_no_call), call.answer.text)
        assertEquals(listOf(HelperAction.RequestStaff), call.actions)
        val open = ChatConversation("s", "", listOf("owner", "staff"), emptyMap(), type = "SUPPORT")
        assertEquals(
            listOf(HelperAction.OpenPage("Messages")),
            talk("I want to talk to staff", source = source(conversations = listOf(open))).actions,
        )
    }
}
