// Cards and buttons under an assistant answer: people, plan steps, notes, actions and the confirmation.
package com.olive.app.ui.users.user.helper

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.olive.app.R
import com.olive.app.data.helper.HelperAction
import com.olive.app.data.helper.HelperLook
import com.olive.app.data.helper.HelperNote
import com.olive.app.data.helper.HelperPerson
import com.olive.app.data.helper.HelperPlanStep
import com.olive.app.data.helper.HelperProfileField
import com.olive.app.data.helper.HelperProgress
import com.olive.app.data.helper.HelperReply
import com.olive.app.data.helper.HelperStrings
import com.olive.app.data.helper.helperChat
import com.olive.app.data.helper.helperDial
import com.olive.app.data.helper.helperDistanceText
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveAvatar
import com.olive.app.ui.shared.OliveChip
import com.olive.app.ui.shared.OliveIconBadge
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveReplyReveal
import com.olive.app.ui.shared.OliveRichReply
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.oliveGlass
import com.olive.app.ui.users.shared.safetyplan.safetySectionIcon
import com.olive.app.ui.users.shared.safetyplan.safetySectionLabel
import com.olive.app.ui.users.shared.safetyplan.safetySectionTint
import com.olive.app.ui.users.shared.walkthrough.allWalkthroughTopics
import java.text.DateFormat
import java.util.Date
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveTextButton as TextButton

private const val SHORT_REPLY_LENGTH = 160

/** An everyday answer. The words appear one after another, and the staff line stands out at the end. */
@Composable
internal fun HelperReplyBubble(text: String, closing: String?, latest: Boolean) {
    val whole = listOfNotNull(text, closing).joinToString("\n")
    Row(
        Modifier.fillMaxWidth().testTag("helper_reply"),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        verticalAlignment = Alignment.Bottom,
    ) {
        HelperLeafAvatar(32.dp)
        // One short fact stays a light line of text; longer answers keep their raised bubble and layout.
        val short = closing == null && '\n' !in text && text.length <= SHORT_REPLY_LENGTH
        val shape = RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp)
        Column(
            Modifier.weight(1f, fill = false).widthIn(max = 420.dp)
                .semantics(mergeDescendants = true) { if (latest) liveRegion = LiveRegionMode.Polite }
                .then(
                    if (short) Modifier.background(ElevatedPaper, shape).border(0.5.dp, OliveHairline, shape)
                    else Modifier.oliveGlass(shape, 4.dp),
                )
                .padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
        ) {
            OliveReplyReveal(whole, animate = latest) { shown ->
                if (short) Text(shown.replace("**", ""), style = MaterialTheme.typography.bodyLarge)
                else OliveRichReply(
                    shown,
                    highlightLabel = if (closing == null) null else stringResource(R.string.assist_closing_label),
                    finalText = whole,
                )
            }
        }
    }
}

/** Everything under the words, in the order it is useful. Urgent answers show no praise or progress. */
@Composable
internal fun HelperReplyCards(reply: HelperReply, onAction: (HelperAction) -> Unit) {
    val urgent = reply.answer.urgent
    // A main button below already covers these, so the card does not repeat them.
    val covered = reply.actions.toSet()
    if (reply.people.isNotEmpty()) {
        if (urgent) CardHeading(R.string.assist_heading_people)
        reply.people.forEach { HelperPersonCard(it, covered, onAction) }
    }
    if (reply.steps.isNotEmpty() || reply.progress != null) {
        if (urgent) CardHeading(R.string.assist_heading_steps)
        HelperStepsCard(reply.steps, reply.progress)
    }
    if (!urgent) reply.cheer?.let { OliveNotice(it, icon = Icons.Outlined.Star) }
    reply.notes.forEach { HelperNoteCard(it) }
    if (urgent) reply.closing?.let { OliveNotice(it, icon = Icons.Outlined.Person) }
    reply.actions.forEachIndexed { index, action ->
        // Calling comes first in an emergency, so nothing else is the filled button there.
        HelperActionButton(action, primary = index == 0 && !urgent) { onAction(action) }
    }
}

@Composable
private fun CardHeading(@StringRes text: Int) = Text(
    stringResource(text),
    style = MaterialTheme.typography.titleMedium,
    modifier = Modifier.semantics { heading() },
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HelperPersonCard(person: HelperPerson, covered: Set<HelperAction>, onAction: (HelperAction) -> Unit) {
    val resources = LocalResources.current
    val strings = remember(resources) { HelperStrings { id, values -> resources.getString(id, *values) } }
    OliveSection(Modifier.testTag("helper_person")) {
        Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                OliveAvatar(person.name)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        person.name,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    listOf(person.relationship, person.details).filter(String::isNotBlank).forEach {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (person.safeToStay) OliveChip(stringResource(R.string.safe_to_stay), icon = Icons.Outlined.Home)
            // Friends from Messages have no saved place, so a distance line would only add noise.
            if (person.contactId != null) Text(
                helperDistanceText(person.distanceKm, strings),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val actions = listOfNotNull(helperDial(person), helperChat(person)).filterNot { it in covered }
            if (actions.isNotEmpty()) FlowRow(
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                actions.forEach { action ->
                    val calls = action is HelperAction.Dial
                    val label = stringResource(
                        if (calls) R.string.assist_do_call_for else R.string.assist_do_chat_for, person.name,
                    )
                    OutlinedButton(
                        onClick = { onAction(action) },
                        modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = label },
                    ) {
                        Icon(
                            if (calls) Icons.Outlined.Phone else Icons.Outlined.Email, null,
                            Modifier.padding(end = OliveSpace.sm).size(20.dp),
                        )
                        Text(stringResource(if (calls) R.string.assist_do_call else R.string.assist_do_chat))
                    }
                }
            }
        }
    }
}

/** Open plan steps by section. They are ticked on the plan page, so nothing here looks tappable. */
@Composable
private fun HelperStepsCard(steps: List<HelperPlanStep>, progress: HelperProgress?) {
    OliveSection(Modifier.testTag("helper_plan_steps")) {
        Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            progress?.let {
                // The answer above gives the same numbers in words.
                LinearProgressIndicator(
                    progress = { it.done.toFloat() / it.total },
                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                )
            }
            steps.forEach { step ->
                Row(
                    Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                ) {
                    OliveIconBadge(
                        safetySectionIcon(step.section), safetySectionTint(step.section), 32.dp,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(step.text, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(safetySectionLabel(step.section)),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** A matching note. What was written stays covered until the person asks to see it. */
@Composable
private fun HelperNoteCard(note: HelperNote) {
    // Plain remember: an opened note is covered again whenever this page is rebuilt.
    var shown by remember(note.id) { mutableStateOf(false) }
    val title = note.title.ifBlank { stringResource(R.string.assist_note_untitled) }
    val day = note.incidentDate.ifBlank {
        remember(note.timestamp) { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(note.timestamp)) }
    }
    val kind = stringResource(if (note.incident) R.string.assist_incident_kind else R.string.assist_note_kind)
    OliveSection(Modifier.testTag("helper_note")) {
        Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Text(
                "$kind · $day",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val body = note.body
            if (!body.isNullOrBlank()) {
                if (shown) Text(body, style = MaterialTheme.typography.bodyLarge)
                val label = stringResource(
                    if (shown) R.string.assist_note_hide_for else R.string.assist_note_show_for, title,
                )
                TextButton(
                    onClick = { shown = !shown },
                    modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = label },
                ) { Text(stringResource(if (shown) R.string.assist_note_hide else R.string.assist_note_show)) }
            }
        }
    }
}

@Composable
private fun HelperActionButton(action: HelperAction, primary: Boolean, onClick: () -> Unit) {
    val modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("helper_action")
    if (primary) Button(onClick = onClick, modifier = modifier) { ActionLabel(action) }
    else OutlinedButton(onClick = onClick, modifier = modifier) { ActionLabel(action) }
}

@Composable
private fun ActionLabel(action: HelperAction) {
    Icon(actionIcon(action), null, Modifier.padding(end = OliveSpace.sm).size(20.dp))
    Text(actionLabel(action))
}

private fun actionIcon(action: HelperAction): ImageVector = when (action) {
    is HelperAction.OpenPage -> Icons.AutoMirrored.Outlined.OpenInNew
    is HelperAction.StartNote -> Icons.Outlined.Edit
    is HelperAction.OpenNote, is HelperAction.SaveNote -> Icons.Outlined.Edit
    is HelperAction.AddPlanItem, is HelperAction.AddToNote -> Icons.Outlined.Add
    is HelperAction.PinNote -> Icons.Outlined.Star
    is HelperAction.TrashNote -> Icons.Outlined.Delete
    is HelperAction.TickPlanItem -> Icons.Outlined.Check
    is HelperAction.OpenChat, is HelperAction.SendMessage -> Icons.Outlined.Email
    is HelperAction.AddContact, is HelperAction.EditContact, is HelperAction.EditProfile -> Icons.Outlined.Person
    is HelperAction.SetAppearance, is HelperAction.SetIdleMinutes -> Icons.Outlined.Settings
    is HelperAction.ShareLocation, HelperAction.StopSharing -> Icons.Outlined.LocationOn
    HelperAction.GetModel -> Icons.Outlined.AutoAwesome
    HelperAction.RequestStaff -> Icons.Outlined.Person
    is HelperAction.Dial -> Icons.Outlined.Phone
}

@Composable
private fun actionLabel(action: HelperAction): String = when (action) {
    is HelperAction.OpenPage -> {
        val name = allWalkthroughTopics.firstOrNull { it.targetPage.name == action.page }?.targetLabelRes
        when {
            action.page == "SafetyPlan" -> stringResource(R.string.assist_do_open_plan)
            action.page == "Contacts" -> stringResource(R.string.helper_fb_open_contacts)
            name == null -> stringResource(R.string.helper_open_page)
            else -> stringResource(R.string.helper_open_page_for, stringResource(name))
        }
    }
    is HelperAction.StartNote ->
        stringResource(if (action.incident) R.string.assist_do_incident else R.string.assist_do_note)
    is HelperAction.OpenNote -> stringResource(R.string.assist2_do_open_note)
    is HelperAction.SaveNote -> stringResource(R.string.assist2_do_save_note)
    is HelperAction.AddToNote -> stringResource(R.string.assist2_do_add_note)
    is HelperAction.PinNote -> stringResource(if (action.pinned) R.string.assist2_do_pin else R.string.assist2_do_unpin)
    is HelperAction.TrashNote -> stringResource(R.string.assist2_do_trash)
    is HelperAction.TickPlanItem -> stringResource(if (action.done) R.string.assist2_do_tick else R.string.assist2_do_untick)
    is HelperAction.SendMessage -> stringResource(R.string.assist2_do_send, action.name)
    is HelperAction.AddContact -> stringResource(R.string.assist2_do_add_contact)
    is HelperAction.EditContact -> stringResource(R.string.assist2_do_edit_contact)
    is HelperAction.SetAppearance -> stringResource(R.string.assist2_do_look)
    is HelperAction.SetIdleMinutes -> stringResource(R.string.assist2_do_idle)
    is HelperAction.ShareLocation -> stringResource(R.string.assist2_do_share, action.name)
    HelperAction.StopSharing -> stringResource(R.string.assist2_do_stop_share)
    HelperAction.GetModel -> stringResource(R.string.assist2_do_model)
    is HelperAction.AddPlanItem -> stringResource(R.string.assist_do_plan)
    is HelperAction.OpenChat -> stringResource(R.string.assist_do_chat_for, action.name)
    HelperAction.RequestStaff -> stringResource(R.string.helper_fb_do_staff)
    is HelperAction.EditProfile -> stringResource(R.string.helper_fb_do_profile)
    is HelperAction.Dial -> stringResource(R.string.assist_do_call_for, action.name)
}

/** The exact content and the person it reaches. The marks keep saved words in reading order inside other text. */
@Composable
private fun confirmDetail(action: HelperAction): String {
    fun isolated(value: String) = "\u2068$value\u2069"
    val untitled = stringResource(R.string.assist_note_untitled)
    fun title(value: String) = isolated(value.ifBlank { untitled })
    return when (action) {
        is HelperAction.AddPlanItem -> stringResource(
            R.string.assist_confirm_plan, action.text, stringResource(safetySectionLabel(action.section)),
        )
        is HelperAction.OpenChat -> stringResource(R.string.assist_confirm_chat, action.name)
        is HelperAction.Dial -> stringResource(R.string.assist_confirm_call, isolated(action.number))
        is HelperAction.SendMessage ->
            stringResource(R.string.assist2_confirm_send, isolated(action.name), isolated(action.text))
        is HelperAction.SaveNote -> stringResource(
            if (action.incident) R.string.assist2_confirm_incident else R.string.assist2_confirm_note,
            title(action.title), isolated(listItems(action.body)),
        )
        is HelperAction.AddToNote ->
            stringResource(R.string.assist2_confirm_add_note, title(action.title), isolated(action.lines.joinToString("\n") { "• $it" }))
        is HelperAction.PinNote -> stringResource(
            if (action.pinned) R.string.assist2_confirm_pin else R.string.assist2_confirm_unpin, title(action.title),
        )
        is HelperAction.TrashNote -> stringResource(R.string.assist2_confirm_trash, title(action.title))
        is HelperAction.TickPlanItem -> stringResource(
            if (action.done) R.string.assist2_confirm_tick else R.string.assist2_confirm_untick, isolated(action.text),
        )
        is HelperAction.AddContact -> {
            val base = stringResource(
                R.string.assist2_confirm_add_contact, isolated(action.name), isolated(action.details.ifBlank { "-" }),
            )
            val related = if (action.relationship.isBlank()) base
            else base + "\n" + stringResource(R.string.helper_fb_confirm_relationship, isolated(action.relationship))
            withStay(related, action.safeToStay.takeIf { it })
        }
        is HelperAction.EditProfile -> stringResource(
            R.string.helper_fb_confirm_profile, stringResource(profileLabel(action.field)), isolated(action.value),
        )
        is HelperAction.EditContact -> withStay(
            action.details?.let { stringResource(R.string.assist2_confirm_edit_contact, isolated(action.name), isolated(it)) }
                ?: stringResource(R.string.assist2_confirm_contact_stay, isolated(action.name)),
            action.safeToStay,
        )
        is HelperAction.SetAppearance -> stringResource(
            when (action.look) {
                HelperLook.SYSTEM -> R.string.assist2_confirm_look_system
                HelperLook.LIGHT -> R.string.assist2_confirm_look_light
                HelperLook.DARK -> R.string.assist2_confirm_look_dark
            }
        )
        is HelperAction.SetIdleMinutes -> stringResource(R.string.assist2_confirm_idle, action.minutes.toString())
        is HelperAction.ShareLocation ->
            stringResource(R.string.assist2_confirm_share, isolated(action.name), action.hours.toString())
        HelperAction.StopSharing -> stringResource(R.string.assist2_confirm_stop_share)
        else -> stringResource(R.string.helper_fb_confirm_staff)
    }
}

@Composable
private fun withStay(text: String, safeToStay: Boolean?): String = when (safeToStay) {
    null -> text
    true -> text + "\n" + stringResource(R.string.assist2_confirm_stay_on)
    false -> text + "\n" + stringResource(R.string.assist2_confirm_stay_off)
}

@StringRes
private fun profileLabel(field: HelperProfileField): Int = when (field) {
    HelperProfileField.NAME -> R.string.profile_field_name
    HelperProfileField.PEOPLE -> R.string.people_experiencing_abuse
    HelperProfileField.CONCERN -> R.string.abuser_s_name
    HelperProfileField.SITUATION -> R.string.situation
    HelperProfileField.EMAIL -> R.string.ui_email
    HelperProfileField.BIRTHDAY -> R.string.date_of_birth
}

/** Shows checkboxes as a plain list. */
private fun listItems(body: String) =
    body.lineSequence().joinToString("\n") { if (it.startsWith("[ ] ")) "• " + it.removePrefix("[ ] ") else it }

/** Says plainly what will happen, including who may notice, before a gated action runs. */
@Composable
internal fun HelperActionDialog(action: HelperAction, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val detail = confirmDetail(action)
    AlertDialog(
        modifier = Modifier.testTag("helper_action_confirm"),
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = onDismiss,
        title = { Text(actionLabel(action)) },
        text = { Text(detail, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            Button(onClick = onConfirm, modifier = Modifier.testTag("helper_action_yes")) {
                Text(stringResource(R.string.assist_confirm_yes))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
