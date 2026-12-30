package com.olive.app.ui.users.shared.messaging

import com.olive.app.ui.users.shared.navigation.SessionViewModel

private val TICKET_NAME = Regex("[0-9]{24}")

/**
 * In a support ticket the server replaces the owner's username with a number, so staff never receive it. People who
 * know the owner still see the name that they know.
 *
 * @param uid Account the name belongs to.
 * @param stored Name saved in the ticket.
 * @return The known name, or an empty text when the ticket holds only the number.
 */
internal fun SessionViewModel.knownName(uid: String, stored: String): String = when {
    !TICKET_NAME.matches(stored) -> stored
    uid == coverAccountId -> coverUsername
    else -> messages.friends.firstOrNull { it.uid == uid }?.username.orEmpty()
}
