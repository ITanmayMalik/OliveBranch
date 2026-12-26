package com.olive.app.data.messaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageReplyTest {
    @Test
    fun replyRoundTripsAndStaysReadableForOlderApps() {
        val id = "0f8fad5b-d9cb-469f-a165-70867728950e"
        val body = replyHeader(id, "See you\nat noon") + "Yes\nthere"

        assertEquals(MessageReply(id, "See you at noon", "Yes\nthere"), parseReply(body))
        assertTrue(body.startsWith("\u2063> See you at noon\n"))
        // Sending keeps the header intact.
        assertEquals(body, sanitizedMessageBody(body))
    }

    @Test
    fun longQuotesAreCutWithoutSplittingAnEmoji() {
        val quote = "a".repeat(99) + "\uD83C\uDF3F" + "b".repeat(50)
        assertEquals("a".repeat(99) + "...", parseReply(replyHeader("id", quote) + "ok").quote)
    }

    @Test
    fun ordinaryAndBrokenBodiesAreLeftAlone() {
        listOf("hello", "> typed quote\nmine", "SHARED_NOTE:1:Title", "\u2063> only one line").forEach {
            assertEquals(MessageReply("", "", it), parseReply(it))
        }
    }

    @Test
    fun encryptedReactionsSurviveTheOfflineCache() {
        val message = EncryptedChatMessage("m", "u", "name", "cipher", 5L, reactions = mapOf("u" to "sealed"))
        assertEquals(message, encryptedMessageFromCacheJson(message.toCacheJson()))
        val plain = message.copy(reactions = emptyMap())
        assertEquals(plain, encryptedMessageFromCacheJson(plain.toCacheJson()))
    }
}
