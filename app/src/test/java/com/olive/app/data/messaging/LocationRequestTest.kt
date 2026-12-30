// A location request counts only from the connected person in that chat, once, and for one day.
package com.olive.app.data.messaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationRequestTest {
    private val hour = 60 * 60_000L
    private val now = 1_000 * hour
    private val text = "Can you share your location with me?"

    private fun message(id: String, sender: String, sentAt: Long, body: String = locationRequestBody(text), unsent: Boolean = false) =
        ChatMessage(id = id, senderUid = sender, senderUsername = sender, body = body, sentAt = sentAt, unsent = unsent)

    @Test
    fun olderAppsAndTheWebsiteReadPlainText() {
        val body = locationRequestBody(text)
        assertTrue(body.startsWith(text))
        assertTrue(isLocationRequest(body))
        assertFalse(isLocationRequest(text))
        assertFalse(isLocationRequest(locationRequestBody("")))
        assertFalse(isLocationRequest("$body more"))
        // A quote or a copy is only text.
        assertFalse(isLocationRequest(replyHeader("m1", text) + body))
        assertEquals(text, withoutRequestMark(body))
    }

    @Test
    fun onlyTheNewestRequestOfTheRealSenderIsOpenAndOnlyForADay() {
        val old = message("old", "contact", now - 2 * hour)
        val newest = message("new", "contact", now - hour)
        val other = message("other", "someone", now)
        val reply = message("text", "contact", now, body = text)
        assertEquals("new", openLocationRequest(listOf(old, newest, other, reply), "contact", now)?.id)
        assertNull(openLocationRequest(listOf(old, newest), "owner", now))
        assertNull(openLocationRequest(listOf(message("late", "contact", now - 24 * hour)), "contact", now))
        assertNull(openLocationRequest(listOf(message("future", "contact", now + hour)), "contact", now))
        assertNull(openLocationRequest(listOf(message("gone", "contact", now, unsent = true)), "contact", now))
    }

    @Test
    fun onlyAChatBetweenTwoConnectedPeopleCounts() {
        val friend = Friend("a--b", "b", "Sam")
        fun chat(type: String = "DIRECT", people: List<String> = listOf("a", "b"), closedAt: Long = 0L) = ChatConversation(
            id = "a--b", friendshipId = "a--b", participantIds = people, participantUsernames = emptyMap(), type = type, closedAt = closedAt,
        )
        assertEquals(friend, directFriend(chat(), listOf(friend), "a"))
        assertNull(directFriend(chat(), emptyList(), "a"))
        assertNull(directFriend(chat(closedAt = 1L), listOf(friend), "a"))
        assertNull(directFriend(chat(type = "GROUP"), listOf(friend), "a"))
        assertNull(directFriend(chat(people = listOf("a", "b", "c")), listOf(friend), "a"))
        assertNull(directFriend(chat(), listOf(friend.copy(friendshipId = "x")), "a"))
    }
}
