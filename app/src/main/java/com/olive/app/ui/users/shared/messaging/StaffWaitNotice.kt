// Ticket owners, shows phone lines when nobody has answered a support chat for a while.
package com.olive.app.ui.users.shared.messaging

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.DeliveryAddress
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.safety.HotlineDirectory
import com.olive.app.data.safety.HotlineResource
import com.olive.app.data.safety.HotlineResourceKind
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.user.dashboard.openHotlineDestination
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * How long someone waits before phone lines are shown. The server looks for free staff every minute, so after two
 * minutes at least one full search found nobody. A longer silence would leave a person in danger without another choice.
 */
internal const val HOTLINE_WAIT_MILLIS = 2 * 60_000L

/**
 * Finds since when nobody has answered an open ticket.
 *
 * @param conversation The ticket.
 * @param messages Sender and time of each loaded message, oldest first.
 * @return Start of the wait, or 0 when staff answered last.
 */
internal fun unansweredSince(conversation: ChatConversation, messages: List<Pair<String, Long>>): Long {
    if (conversation.type != "SUPPORT" || conversation.closedAt > 0L) return 0L
    val support = setOf(conversation.staffUid, conversation.adminUid).filterTo(mutableSetOf(), String::isNotBlank)
    messages.takeLastWhile { it.first !in support }.firstOrNull()?.let { return it.second }
    val opened = conversation.createdAt.takeIf { it > 0L } ?: conversation.updatedAt
    return when {
        // An empty list next to a saved last message means that the messages are still loading.
        messages.isEmpty() && conversation.lastMessageId.isBlank() -> opened
        // Nothing new to answer, but the staff member has left since then.
        conversation.staffClockedOutAt > 0L -> conversation.staffClockedOutAt
        conversation.staffUid.isBlank() -> conversation.updatedAt
        else -> 0L
    }
}

/**
 * Picks two phone lines of the person's own province or territory, with their own city first.
 */
internal fun nearbyLines(directory: HotlineDirectory, address: DeliveryAddress): List<HotlineResource> {
    val region = directory.regionFor(address) ?: return emptyList()
    return directory.matching(region, "", kind = HotlineResourceKind.Hotline)
        .filter { it.phone.isNotBlank() }
        .sortedBy { HotlineDirectory.normalize(it.city) != HotlineDirectory.normalize(address.city) }
        .take(2)
}

/**
 * Shows phone lines once the wait gets long. Nothing here promises an answer or says that help is coming.
 *
 * @param session The active session supplying the address, the role and the hotline page.
 * @param since Start of the wait, or 0 to show nothing.
 * @param modifier Layout modifier for the notice.
 * @param scrolls Whether the notice scrolls itself, for places that limit its height.
 */
@Composable
internal fun StaffWaitNotice(
    session: SessionViewModel, since: Long, modifier: Modifier = Modifier, scrolls: Boolean = false,
) {
    if (since <= 0L) return
    var due by remember(since) { mutableStateOf(System.currentTimeMillis() - since >= HOTLINE_WAIT_MILLIS) }
    LaunchedEffect(since) {
        // Counted from now at the longest, so a wrong clock on either side cannot hide the lines.
        if (!due) delay((since + HOTLINE_WAIT_MILLIS - System.currentTimeMillis()).coerceIn(0L, HOTLINE_WAIT_MILLIS))
        due = true
    }
    if (!due) return
    val context = LocalContext.current
    val address = session.profile?.address
    val lines by produceState(emptyList<HotlineResource>(), address) {
        value = withContext(Dispatchers.IO) {
            address?.let { runCatching { nearbyLines(HotlineDirectory.readBundled(context), it) }.getOrNull() }.orEmpty()
        }
    }
    var callFailed by remember { mutableStateOf(false) }
    val call = { phoneUri: String ->
        session.noteInteraction()
        callFailed = !openHotlineDestination(context, phoneUri, dial = true)
    }
    Surface(
        modifier = modifier.fillMaxWidth().testTag("staff_wait_notice"),
        shape = MaterialTheme.shapes.large,
        color = OliveTint.Sky.soft,
        contentColor = Ink,
    ) {
        Column(
            (if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            Column(
                Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
            ) {
                Text(stringResource(R.string.support_wait_title), style = MaterialTheme.typography.titleLarge, color = Ink)
                Text(stringResource(R.string.support_wait_body), style = MaterialTheme.typography.bodyLarge, color = Ink)
            }
            for (line in lines) LineButton(
                stringResource(R.string.support_wait_line, line.name, line.phone),
            ) { call(line.phoneUri) }
            if (lines.isEmpty()) LineButton(stringResource(R.string.support_wait_general_line)) { call("tel:211") }
            if (callFailed) Text(
                stringResource(R.string.support_wait_call_failed),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            // Only the User's own Safe App has the hotline page.
            if (session.accountRole == AccountRole.USER) TextButton(
                onClick = { session.navigation.openSafePage(SafePage.Hotlines) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("staff_wait_hotlines"),
            ) { Text(stringResource(R.string.handover_open_hotlines)) }
            Text(stringResource(R.string.support_wait_danger), style = MaterialTheme.typography.bodyLarge, color = Ink)
        }
    }
}

/**
 * Opens the dialer with one number. Nothing is called until the person presses call there.
 */
@Composable
private fun LineButton(label: String, onClick: () -> Unit) = OutlinedButton(
    onClick = onClick,
    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("staff_wait_line"),
) { Text(label, textAlign = TextAlign.Center) }
