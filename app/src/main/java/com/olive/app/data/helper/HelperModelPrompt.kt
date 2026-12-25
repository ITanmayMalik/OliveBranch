// Instructions sent to the helper model, trimmed to its small context, and cleanup of its answers.
package com.olive.app.data.helper

import java.util.Locale

// The model holds 1280 tokens, shared by the instruction, the facts, the question and the answer.
internal const val QUESTION_TOKEN_BUDGET = 200
internal const val PROMPT_TOKEN_BUDGET = 800

/**
 * The fixed rules for every answer, in the person's language.
 *
 * @param general Whether this is an everyday question, which may be answered from general knowledge.
 */
internal fun helperSystemInstruction(languageTag: String, general: Boolean = false): String {
    val language = Locale.forLanguageTag(languageTag).getDisplayLanguage(Locale.ENGLISH).ifBlank { "English" }
    if (general) return "You are a warm, practical friend who helps with everyday questions, such as writing, planning, lists and general knowledge. " +
        "Answer only what was asked, in one to three short sentences and plain words. " +
        "Do not repeat the question, add an introduction, add extra tips or say what you can do. " +
        "Use a list only when a list was asked for. If you are not sure, say so. Never invent names, prices, laws or facts. Never give phone numbers or links. " +
        "For health, legal or safety questions, say that a staff member or another professional can help. " +
        "Never help anyone track, trick or hurt a person. Never suggest breathing or calming exercises. " +
        "Reply in $language."
    return "You help someone use this app. Answer only what was asked, using only the facts given. " +
        "If the facts do not answer it, say you do not know. " +
        "Never give phone numbers or links. Never give legal or medical advice. " +
        "Never tell anyone to leave or to confront someone. " +
        "Sound warm and natural, like a person. Use one or two short sentences, with no headings or lists. " +
        "Do not repeat the question, add an introduction or mention other features. Reply in $language."
}

/** Rough and deliberately high: scripts such as Arabic and Chinese use far more tokens per character. */
internal fun estimateTokens(text: String): Int {
    var thirds = 0
    for (char in text) thirds += if (char.code < 128) 1 else 3
    return (thirds + 2) / 3
}

/** Keeps the start of [text] within [budget] tokens, preferring to end on a whole line or word. */
internal fun trimToTokens(text: String, budget: Int): String {
    var thirds = 0
    var end = 0
    while (end < text.length) {
        thirds += if (text[end].code < 128) 1 else 3
        if (thirds > budget * 3) break
        end++
    }
    if (end == text.length) return text
    if (end > 0 && text[end - 1].isHighSurrogate()) end--
    val cut = text.substring(0, end)
    val boundary = cut.lastIndexOf('\n').takeIf { it > end / 2 } ?: cut.lastIndexOf(' ').takeIf { it > end / 2 }
    return (if (boundary == null) cut else cut.substring(0, boundary)).trimEnd()
}

// Seven or more digits, however they are spaced. Phone numbers are never handed to the model.
private val phoneShaped = Regex("""\+?\(?\p{Nd}(?:[ \u00a0().\-\u2011]{0,3}\p{Nd}){6,}""")

/** Puts facts before the question; facts give way first when space runs out. */
internal fun helperPrompt(question: String, facts: String): String {
    val asked = trimToTokens(question.trim().replace(phoneShaped, "..."), QUESTION_TOKEN_BUDGET)
    val known = trimToTokens(facts.trim().replace(phoneShaped, "..."), PROMPT_TOKEN_BUDGET - estimateTokens(asked))
    return if (known.isEmpty()) "Question:\n$asked" else "Facts:\n$known\n\nQuestion:\n$asked"
}

private val thinking = Regex("""<think>.*?(</think>|$)""", RegexOption.DOT_MATCHES_ALL)
private val links = Regex("""(?i)\b(?:https?://|www\.)\S+""")
private val longNumbers = Regex("""\+?\(?\p{Nd}(?:[\s().-]{0,2}\p{Nd}){2,}""")

private val phoneLike = Regex("""\+?\(?\p{Nd}(?:[\s().-]{0,2}\p{Nd}){9,}|(?<!\p{Nd})\p{Nd}{3}-\p{Nd}{4}(?!\p{Nd})""")

/**
 * A backstop for the rules: hides reasoning blocks, links and anything shaped like a phone number.
 *
 * @param general Keeps years and quantities, which everyday answers need.
 */
internal fun cleanHelperReply(text: String, general: Boolean = false): String =
    text.replace(thinking, "").replace(links, "...").replace(if (general) phoneLike else longNumbers, "...").trim()
