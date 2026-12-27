// Checks messages that wait for their chat's key: order, failures, retry, discard and signing out.
package com.olive.app.ui.session

import androidx.work.impl.WorkManagerImpl
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.HeldMessage
import com.olive.app.data.messaging.MessageDeliveryStatus
import com.olive.app.security.EncryptionUtils
import com.olive.app.support.SessionRuntimeFixture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
class SessionHeldSendsTest {
    private val chat = ChatConversation(
        "chat", "pair", listOf("owner", "friend"), mapOf("owner" to "fixture_owner", "friend" to "friend_fixture"),
    )

    private fun test(block: suspend (SessionRuntimeFixture) -> Unit) = runBlocking<Unit> {
        WorkManagerImpl.setDelegate(mock(WorkManagerImpl::class.java))
        try {
            SessionRuntimeFixture().use { fixture ->
                `when`(fixture.messaging.searchUsers("friend_fixture", "owner")).thenReturn(emptyList())
                fixture.runtime.state.conversations = listOf(chat)
                block(fixture)
            }
        } finally {
            WorkManagerImpl.setDelegate(null)
        }
    }

    private fun hold(fixture: SessionRuntimeFixture, id: String, at: Long) =
        fixture.runtime.messageOutbox.hold("owner", HeldMessage(id, "chat", "Text $id", at))

    @Test
    fun aFailedMessageHoldsBackLaterOnesAndRetrySendsAllInTheTypedOrder() = test { fixture ->
        val runtime = fixture.runtime
        val key = EncryptionUtils.generateSymmetricKey()
        val published = CopyOnWriteArrayList<String>()
        val sends = SessionHeldSends(runtime, { null }) { id, _ -> published += id }
        hold(fixture, "second", 2)
        hold(fixture, "first", 1)
        `when`(fixture.secureChat.existingRoomKey("chat", "owner")).thenReturn(null)
        sends.flush("chat")
        fixture.await { published.isNotEmpty() }
        assertEquals(
            listOf("first" to MessageDeliveryStatus.FAILED_RETRYABLE, "second" to MessageDeliveryStatus.QUEUED),
            sends.messages("chat", "owner").map { it.id to it.deliveryStatus },
        )
        assertTrue(runtime.state.message.orEmpty().startsWith("fb_errchat_send"))
        assertTrue(runtime.messageOutbox.all("owner").isEmpty())

        `when`(fixture.secureChat.existingRoomKey("chat", "owner")).thenReturn(key)
        assertTrue(sends.retry("first"))
        fixture.await { runtime.messageOutbox.held("owner").isEmpty() }
        val queued = runtime.messageOutbox.all("owner")
        assertEquals(listOf("first", "second"), queued.map { it.id })
        assertEquals(listOf("Text first", "Text second"), queued.map { EncryptionUtils.decryptText(it.ciphertext, key) })
    }

    @Test
    fun aMessageForAClosedChatFailsForGoodAndCanBeThrownAway() = test { fixture ->
        val runtime = fixture.runtime
        val published = CopyOnWriteArrayList<String>()
        val sends = SessionHeldSends(runtime, { null }) { id, _ -> published += id }
        runtime.state.conversations = listOf(chat.copy(closedAt = 10L))
        hold(fixture, "late", 1)
        sends.flush("chat")
        fixture.await { published.isNotEmpty() }
        assertEquals(MessageDeliveryStatus.FAILED_PERMANENT, sends.messages("chat", "owner").single().deliveryStatus)
        assertTrue(runtime.messageOutbox.all("owner").isEmpty())
        assertTrue(sends.discard("late"))
        assertTrue(sends.messages("chat", "owner").isEmpty())
    }

    @Test
    fun retryAndDiscardLeaveOrdinaryMessagesToTheOutbox() = test { fixture ->
        val sends = SessionHeldSends(fixture.runtime, { null }) { _, _ -> }
        hold(fixture, "mine", 1)
        assertFalse(sends.retry("other"))
        assertFalse(sends.discard("other"))
        fixture.runtime.enrollment = null
        assertFalse(sends.retry("mine"))
        assertFalse(sends.discard("mine"))
        assertEquals("mine", fixture.runtime.messageOutbox.held("owner").single().id)
    }

    @Test
    fun aSecondTapWhileTheFirstIsBeingSavedSendsTheWordsOnce() = test { fixture ->
        val runtime = fixture.runtime
        val drawn = CompletableDeferred<Unit>()
        val sent = AtomicInteger()
        val sends = SessionHeldSends(runtime, { null }) { _, _ -> drawn.await() }
        runtime.state.activeConversation = chat
        runtime.activeRoomKey = EncryptionUtils.generateSymmetricKey()
        sends.send("Hello") { sent.incrementAndGet() }
        sends.send("Hello") { sent.incrementAndGet() }
        fixture.await { sent.get() == 1 }
        sends.send("Hello") { sent.incrementAndGet() }
        drawn.complete(Unit)
        assertEquals(1, runtime.messageOutbox.all("owner").size)
        assertEquals(1, sent.get())
        assertTrue(runtime.messageOutbox.held("owner").isEmpty())
    }

    @Test
    fun aClosedChatTakesNoNewMessages() = test { fixture ->
        val runtime = fixture.runtime
        val sends = SessionHeldSends(runtime, { null }) { _, _ -> }
        runtime.state.activeConversation = chat.copy(closedAt = 10L)
        runtime.activeRoomKey = EncryptionUtils.generateSymmetricKey()
        val before = fixture.scope.coroutineContext.job.children.toSet()
        sends.send("Too late") { error("A closed chat accepted a message") }
        assertTrue((fixture.scope.coroutineContext.job.children.toSet() - before).isEmpty())
        assertTrue(runtime.messageOutbox.all("owner").isEmpty())
        assertTrue(runtime.messageOutbox.held("owner").isEmpty())
    }

    @Test
    fun leavingTheAccountWhileTheKeyLoadsKeepsTheMessageLockedAndUnsent() = test { fixture ->
        val runtime = fixture.runtime
        val key = EncryptionUtils.generateSymmetricKey()
        val asked = CountDownLatch(1)
        val answer = CountDownLatch(1)
        `when`(fixture.secureChat.existingRoomKey("chat", "owner")).thenAnswer {
            asked.countDown()
            answer.await(10, TimeUnit.SECONDS)
            key
        }
        val sends = SessionHeldSends(runtime, { null }) { _, _ -> }
        hold(fixture, "waiting", 1)
        val before = fixture.scope.coroutineContext.job.children.toSet()
        sends.flush("chat")
        val sending = (fixture.scope.coroutineContext.job.children.toSet() - before).first()
        try {
            assertTrue(asked.await(10, TimeUnit.SECONDS))
            runtime.epoch++
        } finally {
            answer.countDown()
        }
        withTimeout(10_000) { sending.join() }
        assertEquals("waiting", runtime.messageOutbox.held("owner").single().id)
        assertTrue(runtime.messageOutbox.all("owner").isEmpty())
        assertNull(runtime.state.message)
    }
}
