// A location request is a normal chat message with an invisible mark, so older apps and the website show its text.
package com.olive.app.data.messaging

private const val TAG_BASE = 0xE0000
private const val DAY_MILLIS = 24 * 60 * 60_000L

/** A sender's clock or a slow server can put a message slightly in the future. */
private const val CLOCK_ROOM_MILLIS = 5 * 60_000L

private val REQUEST_MARK = buildString {
    append('\u2063')
    "location-request-1".forEach { appendCodePoint(TAG_BASE + it.code) }
    append('\u2063')
}

/** Adds the mark to the readable [text] of a request. */
fun locationRequestBody(text: String) = text.trim() + REQUEST_MARK

fun isLocationRequest(body: String) =
    body.endsWith(REQUEST_MARK) && body.length > REQUEST_MARK.length && parseReply(body).replyToId.isEmpty()

/** The typed text without the mark, so a copy or a quote of a request never becomes one. */
fun withoutRequestMark(text: String) = text.replace(REQUEST_MARK, "")

/**
 * The newest request that [senderUid] made and that can still be answered.
 *
 * Only the sender that the server checked counts, and nothing older than a day.
 */
fun openLocationRequest(messages: List<ChatMessage>, senderUid: String, now: Long): ChatMessage? =
    messages.lastOrNull { it.senderUid == senderUid && !it.unsent && isLocationRequest(it.body) }
        ?.takeIf { it.sentAt <= 0L || now - it.sentAt in -CLOCK_ROOM_MILLIS until DAY_MILLIS }

/**
 * The friend at the other end of a chat between two connected people, or null for every other chat.
 */
fun directFriend(chat: ChatConversation, friends: List<Friend>, ownUid: String): Friend? {
    if (chat.type != "DIRECT" || chat.closedAt != 0L || chat.participantIds.toSet().size != 2 || ownUid !in chat.participantIds) return null
    return friends.firstOrNull { it.uid != ownUid && it.uid in chat.participantIds && it.friendshipId == chat.friendshipId }
}
