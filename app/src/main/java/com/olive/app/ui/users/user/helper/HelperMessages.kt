// Bubbles and the hotline and page cards that sit under a helper answer.
package com.olive.app.ui.users.user.helper

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.helper.HelperAction
import com.olive.app.data.helper.HelperHotline
import com.olive.app.data.helper.HelperTopic
import com.olive.app.ui.shared.AccessibleMessage
import com.olive.app.ui.shared.OliveIconBadge
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton

/** One speech bubble, on the sender's side of the page. */
@Composable
internal fun HelperBubble(
    text: String,
    fromUser: Boolean,
    modifier: Modifier = Modifier,
    urgent: Boolean = false,
    announce: LiveRegionMode? = null,
    note: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val shape = if (fromUser) RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)
    else RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp)
    val border = when {
        urgent -> BorderStroke(1.dp, colors.error.copy(alpha = 0.35f))
        else -> null
    }
    Box(
        modifier.fillMaxWidth(),
        contentAlignment = if (fromUser) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Surface(
            shape = shape,
            color = when {
                urgent -> colors.errorContainer
                fromUser -> colors.primary
                else -> OliveTint.Lilac.soft
            },
            contentColor = when {
                urgent -> colors.onErrorContainer
                fromUser -> colors.onPrimary
                else -> colors.onSurface
            },
            border = border,
            modifier = Modifier.widthIn(max = 340.dp),
        ) {
            Column(
                Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md)
                    .semantics(mergeDescendants = true) { announce?.let { liveRegion = it } },
                verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
            ) {
                Text(text, style = MaterialTheme.typography.bodyLarge)
                note?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (fromUser) colors.onPrimary.copy(alpha = 0.85f) else colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** A question, or an answer with its cards. Urgent answers lead with numbers to call. */
@Composable
internal fun HelperMessageItem(
    message: HelperMessage,
    role: AccountRole,
    latest: Boolean,
    onOpenPage: (String) -> Unit,
    onAction: (HelperAction) -> Unit = {},
    modelAvailable: Boolean = true,
) {
    val answer = message.answer
    if (answer == null) {
        HelperBubble(
            message.text, fromUser = message.fromUser,
            announce = LiveRegionMode.Polite.takeIf { latest && !message.fromUser },
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        val reply = message.reply
        if (reply != null && !answer.urgent) HelperReplyBubble(message.text, reply.closing, latest)
        else HelperBubble(
            message.text,
            fromUser = false,
            urgent = answer.urgent,
            announce = when {
                !latest -> null
                answer.urgent -> LiveRegionMode.Assertive
                else -> LiveRegionMode.Polite
            },
        )
        // Crisis lines go first whenever the question sounds urgent.
        val hotlines = if (answer.urgent) answer.hotlines.sortedByDescending { it.crisis } else answer.hotlines
        if (answer.urgent) HelperHotlineCard(emergencyServices(), urgent = true)
        hotlines.filterNot { helperDialNumber(it.phone) == EMERGENCY_NUMBER }
            .forEach { HelperHotlineCard(it, answer.urgent) }
        answer.pages.forEach { topic ->
            helperOpenablePage(role, topic.page)?.let { HelperPageCard(topic, it, onOpenPage) }
        }
        reply?.let {
            // A phone that cannot run the model is not offered the download.
            HelperReplyCards(if (modelAvailable) it else it.copy(actions = it.actions - HelperAction.GetModel), onAction)
        }
        message.modelText?.let { reply ->
            HelperBubble(
                reply,
                fromUser = false,
                // Announced once it is complete, not sentence by sentence.
                announce = if (latest && message.done) LiveRegionMode.Polite else null,
                note = stringResource(R.string.helper_model_note),
                modifier = Modifier.testTag("helper_model_reply"),
            )
        }
    }
}

private const val EMERGENCY_NUMBER = "911"

/** The bundled directory lists support lines only, so emergency services are added here. */
@Composable
private fun emergencyServices() = HelperHotline(
    name = stringResource(R.string.helper_emergency_name),
    phone = EMERGENCY_NUMBER,
    detail = stringResource(R.string.helper_emergency_detail),
    region = "CA",
    crisis = true,
)

/** Name, number and a button that opens the dialer. The person still has to press call there. */
@Composable
private fun HelperHotlineCard(hotline: HelperHotline, urgent: Boolean) {
    val context = LocalContext.current
    var failed by remember(hotline) { mutableStateOf(false) }
    val number = helperDialNumber(hotline.phone)
    OliveSection(Modifier.fillMaxWidth().testTag("helper_hotline")) {
        Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                OliveIconBadge(
                    Icons.Outlined.Phone,
                    if (urgent) MaterialTheme.colorScheme.error else OliveTileColor.Teal,
                    36.dp,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        hotline.name,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        hotline.phone,
                        style = MaterialTheme.typography.headlineSmall.copy(textDirection = TextDirection.Ltr),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (hotline.detail.isNotBlank()) {
                Text(
                    hotline.detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (number != null) {
                val label = stringResource(R.string.support_dial_label, hotline.name, hotline.phone)
                val buttonModifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .semantics { contentDescription = label }
                val call = { failed = !openHelperDialer(context, number) }
                if (urgent) Button(onClick = call, modifier = buttonModifier) { CallLabel() }
                else OutlinedButton(onClick = call, modifier = buttonModifier) { CallLabel() }
            }
            if (failed) AccessibleMessage(stringResource(R.string.helper_call_failed))
        }
    }
}

@Composable
private fun CallLabel() {
    Icon(Icons.Outlined.Phone, null, Modifier.padding(end = OliveSpace.sm))
    Text(stringResource(R.string.support_open_dialer))
}

/** A way to the suggested page. The answer above already explains the steps. */
@Composable
private fun HelperPageCard(topic: HelperTopic, page: String, onOpenPage: (String) -> Unit) {
    OliveSection(Modifier.fillMaxWidth().testTag("helper_topic_${topic.id}")) {
        Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                OliveIconBadge(Icons.AutoMirrored.Outlined.OpenInNew, OliveTileColor.Leaf, 36.dp)
                Text(
                    topic.title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
            }
            val label = stringResource(R.string.helper_open_page_for, topic.title)
            OutlinedButton(
                onClick = { onOpenPage(page) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .semantics { contentDescription = label },
            ) { Text(stringResource(R.string.helper_open_page)) }
        }
    }
}

/** Opens the dialer with the number filled in; never places the call itself. */
internal fun openHelperDialer(context: Context, number: String): Boolean = try {
    context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}
