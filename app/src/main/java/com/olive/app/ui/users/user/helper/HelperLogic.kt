// Pure rules behind the on-device helper screen: topics, suggestions, dialling and model text.
package com.olive.app.ui.users.user.helper

import androidx.annotation.StringRes
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.helper.HelperAction
import com.olive.app.data.helper.HELPER_CONTACTS_TOPIC
import com.olive.app.data.helper.HELPER_HOTLINES_TOPIC
import com.olive.app.data.helper.HELPER_RETIRED_PAGES
import com.olive.app.data.helper.HelperAnswer
import com.olive.app.data.helper.HelperReply
import com.olive.app.data.helper.HelperTopic
import com.olive.app.data.safety.hotlineDialNumber
import com.olive.app.ui.users.safecontact.safeContactPage
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.walkthrough.WalkthroughTopic
import com.olive.app.ui.users.shared.walkthrough.allWalkthroughTopics

/** One bubble in the conversation. */
internal data class HelperMessage(
    val id: Int,
    val fromUser: Boolean,
    val text: String,
    val answer: HelperAnswer? = null,
    val modelText: String? = null,
    val done: Boolean = true,
    /** Cards and actions of an assistant answer. */
    val reply: HelperReply? = null,
    /** Account the answer was written for, so its buttons stop working after a change of account. */
    val ownerUid: String? = null,
    /** Honest answer to go back to when the model wrote nothing that can be shown. */
    val fallback: String? = null,
    /** Buttons that belong to [fallback]. They carry its words, so they stay away from different words by the model. */
    val fallbackActions: List<HelperAction> = emptyList(),
)

/** Survivor-only features are never suggested to anyone else. */
internal fun helperWalkthroughTopics(role: AccountRole): List<WalkthroughTopic> =
    if (role == AccountRole.USER) allWalkthroughTopics else allWalkthroughTopics.filterNot(WalkthroughTopic::userOnly)

/** Maps the walkthrough catalogue into searchable helper topics for [role]. */
internal fun helperNavigationTopics(role: AccountRole, text: (Int) -> String): List<HelperTopic> =
    helperWalkthroughTopics(role).flatMap { topic ->
        val plain = HelperTopic(
            id = topic.id,
            title = text(topic.titleRes),
            summary = text(topic.summaryRes),
            steps = topic.stepResIds.map(text),
            page = helperOpenablePage(role, topic.targetPage.name),
        )
        // The tour covers hotlines and safe contacts together, but they are two pages.
        if (topic.id != HELPER_HOTLINES_TOPIC) listOf(plain)
        else listOf(
            plain.copy(
                title = text(R.string.helper_fb_hotlines_title), summary = text(R.string.helper_fb_hotlines_summary),
                steps = plain.steps.dropLast(1),
            ),
            HelperTopic(
                HELPER_CONTACTS_TOPIC, text(R.string.helper_fb_contacts_title), text(R.string.helper_fb_contacts_summary),
                plain.steps.takeLast(1), helperOpenablePage(role, SafePage.Contacts.name),
            ),
        )
    }

/** Resolves a destination from the helper within the signed-in role's workspace. */
internal fun helperOpenablePage(role: AccountRole, page: String?): String? {
    if (page == null || page == SafePage.Helper.name || page in HELPER_RETIRED_PAGES) return null
    return when (role) {
        AccountRole.USER -> SafePage.entries.firstOrNull { it.name == page }?.name
        AccountRole.SAFE_CONTACT -> safeContactPage(page)?.name
        AccountRole.STAFF, AccountRole.ADMIN -> null
    }
}

/** Starter questions shown before anything is typed. */
@StringRes
internal fun helperSuggestions(role: AccountRole): List<Int> = when (role) {
    AccountRole.USER -> listOf(
        R.string.helper_ask_user_plan,
        R.string.assist2_ask_note,
        R.string.assist2_ask_word,
        R.string.assist2_ask_can_do,
        R.string.helper_ask_user_talk,
    )
    AccountRole.SAFE_CONTACT -> listOf(
        R.string.helper_ask_contact_support,
        R.string.helper_ask_contact_message,
        R.string.helper_ask_contact_plan,
        R.string.assist2_ask_word,
    )
    AccountRole.STAFF -> listOf(
        R.string.helper_ask_staff_shift,
        R.string.helper_ask_staff_chat,
        R.string.helper_ask_staff_crisis,
        R.string.assist2_ask_word,
    )
    AccountRole.ADMIN -> listOf(
        R.string.helper_ask_admin_staff,
        R.string.helper_ask_admin_emergency,
        R.string.helper_ask_admin_accounts,
        R.string.assist2_ask_word,
    )
}

/** Turns a printed phone number into digits for the dialer. Words or odd characters are refused. */
internal fun helperDialNumber(phone: String): String? =
    hotlineDialNumber("tel:" + phone.filterNot { it.isWhitespace() || it in "-().\u00a0\u2011" })

private val sentenceEnds = charArrayOf('.', '!', '?', '\n', '。', '！', '？', '؟')

/**
 * The part of a still-streaming reply that is safe to check and show: whole sentences only,
 * so a half-written number or instruction never reaches the screen.
 */
internal fun helperCompleteSentences(text: String): String {
    var end = text.lastIndexOfAny(sentenceEnds)
    // A full stop between digits is a decimal or a dotted phone number, not the end of a sentence.
    while (end >= 0 && text[end] == '.' && text.getOrNull(end - 1)?.isDigit() == true &&
        text.getOrNull(end + 1).let { it == null || it.isDigit() }
    ) end = text.lastIndexOfAny(sentenceEnds, end - 1)
    return if (end < 0) "" else text.substring(0, end + 1)
}
