// Replies travel inside the encrypted body as readable quoted text, so older apps can still show them.
package com.olive.app.data.messaging

/** Invisible mark that separates a reply header from ordinary typed text. */
private const val MARK = '\u2063'
private const val QUOTE_START = "$MARK> "
private const val QUOTE_LIMIT = 100

// Invisible "tag" characters carry the quoted message id without showing it.
private const val TAG_BASE = 0xE0000

/** A message body split into the message it answers and what was typed. */
data class MessageReply(val replyToId: String, val quote: String, val text: String)

/** Longest message the composer and server accept. */
const val MAX_MESSAGE_LENGTH = 2_000

/** The lines put in front of a reply to [messageId] quoting [quote]. */
fun replyHeader(messageId: String, quote: String): String {
    val line = quote.replace(Regex("\\s+"), " ").trim()
    var short = line.take(QUOTE_LIMIT)
    // Never cut an emoji in half.
    if (short.lastOrNull()?.isHighSurrogate() == true) short = short.dropLast(1)
    if (short.length < line.length) short += "..."
    val tag = StringBuilder()
    messageId.filter { it.code in 0x20..0x7E }.forEach { tag.appendCodePoint(TAG_BASE + it.code) }
    return "$QUOTE_START$short\n$MARK$tag\n"
}

/** Splits a body made with [replyHeader]. Any other body comes back unchanged with no reply. */
fun parseReply(body: String): MessageReply {
    val plain = MessageReply("", "", body)
    if (!body.startsWith(QUOTE_START)) return plain
    val quoteEnd = body.indexOf('\n')
    if (quoteEnd < 0 || body.getOrNull(quoteEnd + 1) != MARK) return plain
    val tagEnd = body.indexOf('\n', quoteEnd + 2)
    if (tagEnd < 0) return plain
    val id = StringBuilder()
    body.substring(quoteEnd + 2, tagEnd).codePoints().forEach { point ->
        if (point - TAG_BASE in 0x20..0x7E) id.append((point - TAG_BASE).toChar())
    }
    return MessageReply(id.toString(), body.substring(QUOTE_START.length, quoteEnd), body.substring(tagEnd + 1))
}
