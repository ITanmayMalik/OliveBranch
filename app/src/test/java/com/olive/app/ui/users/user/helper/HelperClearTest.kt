// Everything the helper holds must be gone after Quick Exit.
package com.olive.app.ui.users.user.helper

import com.olive.app.data.account.AccountRole
import com.olive.app.data.helper.HelperAction
import com.olive.app.data.helper.HelperAssistant
import com.olive.app.data.helper.HelperEngine
import com.olive.app.data.helper.HelperModel
import com.olive.app.data.helper.HelperPendingAction
import com.olive.app.data.helper.HelperStrings
import com.olive.app.data.helper.HelperTexts
import com.olive.app.support.SessionRuntimeFixture
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HelperClearTest {
    @Test
    fun quickExitForgetsMessagesTypedWordsAndTheWaitingAction() = runBlocking<Unit> {
        SessionRuntimeFixture().use { f ->
            `when`(f.accounts.authenticatedUid()).thenReturn(null)
            val engine = HelperEngine(emptyList(), emptyList(), emptyList(), null, HelperTexts("urgent", "lines", "topic", "unknown"))
            val chat = HelperConversation(f.scope, mock(HelperModel::class.java))
            val assistant = HelperAssistant(engine, AccountRole.USER, HelperStrings { id, _ -> id.toString() })
            f.runtime.clearHelper = chat::clear
            // The typing pause never ends, so the exit happens while a reply is on its way.
            assertTrue(chat.ask(engine, "How do notes work?", false, "en", HelperTurn(assistant, { null }) { awaitCancellation() }))
            chat.input = "half a question"
            chat.pending = HelperPendingAction(HelperAction.RequestStaff, "owner", AccountRole.USER)

            f.runtime.navigation.quickExit()

            assertTrue(chat.messages.isEmpty())
            assertEquals("", chat.input)
            assertNull(chat.pending)
            assertFalse(chat.busy)
        }
    }
}
