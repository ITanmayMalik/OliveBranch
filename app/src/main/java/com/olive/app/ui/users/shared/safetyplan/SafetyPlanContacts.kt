// Trusted contact selection and explicit account linking controls for safety plans.
package com.olive.app.ui.users.shared.safetyplan

import com.olive.app.ui.users.user.dashboard.OliveHint
import android.util.Patterns
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.SafeContact
import com.olive.app.data.messaging.Friend
import com.olive.app.data.safety.SafetyChecklistItem
import com.olive.app.data.safety.readSafetyPlanContact
import com.olive.app.data.safety.safetyPlanContactItem
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveAvatar
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveLevel
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveSwitch
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.oliveEaseIn
import com.olive.app.ui.shared.oliveLayer
import com.olive.app.ui.shared.rememberOliveMotion
import com.olive.app.ui.users.shared.navigation.Field
import java.util.UUID

/**
 * Builds a contact from whatever the user gave, or null when every field is empty.
 *
 * A missing name falls back to the best value given, so no list shows a blank row. Missing details stay
 * empty, so nothing is ever shown as a phone number that the user did not type.
 */
internal fun partialSafeContact(id: String, name: String, relationship: String, details: String): SafeContact? {
    val given = listOf(name, details, relationship).map(String::trim).firstOrNull(String::isNotEmpty) ?: return null
    return SafeContact(
        id,
        name.trim().ifEmpty { given }.take(120),
        details.trim().take(200),
        relationship = relationship.trim().take(120),
    )
}

/** Checks a phone number or email only when something was typed. */
internal fun contactDetailsValid(details: String): Boolean {
    val value = details.trim()
    return when {
        value.isEmpty() -> true
        '@' in value -> Patterns.EMAIL_ADDRESS.matcher(value).matches()
        else -> value.count(Char::isDigit) >= 3
    }
}

/** Second line of a contact: relationship and details, without repeating the name. */
internal fun safeContactSummary(name: String, relationship: String, details: String): String =
    listOf(relationship, details).filter { it.isNotBlank() && it != name }.distinct().joinToString(" · ")

/**
 * Lets the user choose which trusted contacts may view this safety plan.
 *
 * @param items Current checklist items backing this contacts section.
 * @param contacts Saved trusted contacts from the user's profile.
 * @param editable Whether the plan owner can change selected contacts.
 * @param onItemsChange Called with the updated item list when the selection changes.
 * @param onContactsChange Called with the updated contact list when a contact is added or edited.
 */
@Composable
internal fun SafetyPlanContactPicker(
    items: List<SafetyChecklistItem>,
    contacts: List<SafeContact>,
    editable: Boolean,
    onItemsChange: (List<SafetyChecklistItem>) -> Unit,
    onContactsChange: ((List<SafeContact>) -> Unit)?,
) {
    val selected = items.mapNotNull(::readSafetyPlanContact)
    val selectedIds = selected.mapTo(mutableSetOf()) { it.id }
    var adding by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var details by remember { mutableStateOf("") }
    var relationship by remember { mutableStateOf("") }
    // Keeps a half-typed contact while its section is scrolled away, without saving the details anywhere.
    val pinnable = LocalPinnableContainer.current
    DisposableEffect(adding, pinnable) {
        val pin = if (adding) pinnable?.pin() else null
        onDispose { pin?.release() }
    }
    Text(
        stringResource(R.string.safety_selected_contacts, selected.size),
        style = MaterialTheme.typography.labelMedium,
        color = Muted,
    )
    // Only the plan owner can change linked trusted contacts.
    if (editable) {
        if (contacts.isEmpty()) OliveHint(stringResource(R.string.no_contacts_yet_adding_one_is_optional))
        val motion = rememberOliveMotion()
        val cardShape = MaterialTheme.shapes.large
        val scheme = MaterialTheme.colorScheme
        contacts.forEach { contact ->
            key(contact.id) {
                val isSelected = contact.id in selectedIds
                val fill by animateColorAsState(
                    if (isSelected) scheme.primary.copy(alpha = .07f).compositeOver(ElevatedPaper) else ElevatedPaper,
                    if (motion) tween(200) else snap(),
                    label = "Safety contact fill",
                )
                val selectionDescription =
                    stringResource(R.string.safety_include_contact, contact.name)
                val safeStayDescription = stringResource(R.string.safe_to_stay_for, contact.name)
                Surface(
                    modifier = Modifier.fillMaxWidth().oliveLayer(OliveLevel.Group, cardShape, rim = !isSelected),
                    shape = cardShape,
                    color = fill,
                    contentColor = Ink,
                    border = if (isSelected) BorderStroke(2.dp, scheme.primary) else null,
                ) {
                    Column(Modifier.padding(horizontal = OliveSpace.xs, vertical = OliveSpace.xs)) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                        ) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { checked ->
                                    val remaining =
                                        items.filterNot { readSafetyPlanContact(it)?.id == contact.id }
                                    onItemsChange(
                                        if (checked) remaining + safetyPlanContactItem(contact) else remaining,
                                    )
                                },
                                modifier = Modifier.testTag("safety_contact_${contact.id}")
                                    .semantics { contentDescription = selectionDescription },
                            )
                            OliveAvatar(contact.name, size = 34.dp)
                            Column(Modifier.weight(1f).padding(start = OliveSpace.xs, end = OliveSpace.sm)) {
                                Text(contact.name, style = MaterialTheme.typography.titleSmall)
                                val summary = safeContactSummary(contact.name, contact.relationship, contact.details)
                                if (summary.isNotBlank()) Text(
                                    summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Muted,
                                )
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 48.dp, end = OliveSpace.sm),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                        ) {
                            Text(
                                stringResource(R.string.safe_to_stay),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.weight(1f),
                            )
                            OliveSwitch(
                                checked = contact.safeToStay,
                                onCheckedChange = { enabled ->
                                    onContactsChange?.invoke(
                                        contacts.map {
                                            if (it.id == contact.id) it.copy(safeToStay = enabled) else it
                                        },
                                    )
                                },
                                modifier = Modifier.testTag("safety_contact_stay_${contact.id}")
                                    .semantics { contentDescription = safeStayDescription },
                            )
                        }
                    }
                }
            }
        }
        if (!adding) OutlinedButton(
            onClick = { adding = true },
            modifier = Modifier.fillMaxWidth().testTag("safety_add_contact"),
        ) {
            Icon(Icons.Outlined.Add, null)
            Spacer(Modifier.width(OliveSpace.sm))
            Text(stringResource(R.string.add_a_contact))
        } else Surface(
            modifier = Modifier.fillMaxWidth().oliveEaseIn().oliveLayer(OliveLevel.Group, cardShape),
            shape = cardShape,
            color = ElevatedPaper,
            contentColor = Ink,
        ) {
            var showContactErrors by remember { mutableStateOf(false) }
            var contactShake by remember { mutableIntStateOf(0) }
            Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                Text(
                    stringResource(R.string.add_a_contact),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                Field(
                    stringResource(R.string.ui_contact_name_optional),
                    name,
                    "safety_contact_name",
                ) { name = it.take(120) }
                Field(
                    stringResource(R.string.contact_relationship),
                    relationship,
                    "safety_contact_relationship",
                ) { relationship = it.take(120) }
                Field(
                    stringResource(R.string.ui_phone_or_email_optional),
                    details,
                    "safety_contact_details",
                    error = if (showContactErrors && !contactDetailsValid(details)) stringResource(R.string.plan4_contact_format) else null,
                    shakeTrigger = contactShake,
                ) {
                    details = it.take(200)
                    showContactErrors = false
                }
                Button(
                    onClick = {
                        if (!contactDetailsValid(details)) {
                            showContactErrors = true
                            contactShake += 1
                        } else {
                            // Nothing typed just closes the form. A contact is never required.
                            partialSafeContact(
                                UUID.randomUUID().toString(), name, relationship, details,
                            )?.let { contact ->
                                onContactsChange?.invoke(contacts + contact)
                                onItemsChange(items + safetyPlanContactItem(contact))
                            }
                            name = ""
                            details = ""
                            relationship = ""
                            showContactErrors = false
                            adding = false
                        }
                    },
                    enabled = true,
                    modifier = Modifier.fillMaxWidth().testTag("safety_save_contact"),
                ) {
                    Text(stringResource(R.string.safety_save_and_select_contact))
                }
                TextButton(
                    onClick = {
                        name = ""
                        details = ""
                        relationship = ""
                        adding = false
                    },
                    modifier = Modifier.testTag("safety_cancel_contact"),
                ) {
                    Text(stringResource(R.string.cancel_edit))
                }
            }
        }
    } else if (selected.isEmpty()) Text(
        stringResource(R.string.safety_no_contacts_selected),
        color = Muted,
    )
    else selected.forEach { contact ->
        val cardShape = MaterialTheme.shapes.large
        Surface(
            modifier = Modifier.fillMaxWidth().oliveLayer(OliveLevel.Group, cardShape),
            shape = cardShape,
            color = ElevatedPaper,
            contentColor = Ink,
        ) {
            Row(
                Modifier.padding(OliveSpace.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                OliveAvatar(contact.name, size = 42.dp)
                Column(Modifier.weight(1f)) {
                    Text(contact.name, style = MaterialTheme.typography.titleSmall)
                    val summary = safeContactSummary(contact.name, "", contact.details)
                    if (summary.isNotBlank()) Text(summary, style = MaterialTheme.typography.bodySmall, color = Muted)
                }
            }
        }
    }
}

/**
 * Linking is always explicit. Names, phone numbers and email addresses are never used to infer an account.
 *
 * @param friends List of friend records.
 * @param selectedUid Currently linked friend UID, or empty if unlinked.
 * @param unavailableUids Friend UIDs already linked to another contact.
 * @param enabled Whether the trusted contact picker accepts selection.
 * @param tag Test tag applied to the picker trigger button.
 * @param onSelected Called with the selected friend UID, or an empty string to unlink.
 */
@Composable
internal fun TrustedContactLinkPicker(
    friends: List<Friend>,
    selectedUid: String,
    unavailableUids: Set<String>,
    enabled: Boolean,
    tag: String,
    showHelp: Boolean = true,
    onSelected: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = friends.firstOrNull { it.uid == selectedUid }
    val choices = friends.filter { it.uid == selectedUid || it.uid !in unavailableUids }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
        Text(
            stringResource(R.string.trusted_link_title),
            style = MaterialTheme.typography.labelLarge,
        )
        if (showHelp) Text(
            stringResource(R.string.trusted_link_help),
            style = MaterialTheme.typography.bodySmall,
            color = Muted,
        )
        if (friends.isEmpty()) OliveHint(stringResource(R.string.trusted_link_no_friends))
        else Box(Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                enabled = enabled && choices.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag),
            ) {
                Icon(Icons.Outlined.Link, null)
                Spacer(Modifier.width(OliveSpace.sm))
                Text(
                    when {
                        selected != null -> stringResource(R.string.trusted_link_to, selected.username)
                        selectedUid.isNotBlank() -> stringResource(R.string.trusted_link_unavailable)
                        else -> stringResource(R.string.trusted_link_none)
                    },
                    Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                choices.forEach { friend ->
                    DropdownMenuItem(
                        text = { Text("@${friend.username}") },
                        onClick = {
                            expanded = false
                            onSelected(friend.uid)
                        },
                        leadingIcon = { Icon(Icons.Outlined.Link, null) },
                    )
                }
            }
        }
        if (selectedUid.isNotBlank()) TextButton(
            onClick = { onSelected("") },
            enabled = enabled,
            modifier = Modifier.align(Alignment.End).testTag("${tag}_unlink"),
        ) {
            Icon(Icons.Outlined.LinkOff, null)
            Spacer(Modifier.width(OliveSpace.xs))
            Text(stringResource(R.string.trusted_unlink))
        }
    }
}
