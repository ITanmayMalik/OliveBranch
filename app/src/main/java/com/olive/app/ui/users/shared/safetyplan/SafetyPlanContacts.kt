// Trusted contact selection and explicit account linking controls for safety plans.
package com.olive.app.ui.users.shared.safetyplan

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.SafeContact
import com.olive.app.data.messaging.Friend
import com.olive.app.data.safety.SafetyChecklistItem
import com.olive.app.data.safety.readSafetyPlanContact
import com.olive.app.data.safety.safetyPlanContactItem
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveAvatar
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.users.shared.navigation.Field
import java.util.UUID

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
        Text(
            stringResource(R.string.safety_contact_picker_help),
            style = MaterialTheme.typography.bodySmall,
            color = Muted,
        )
        if (contacts.isEmpty()) Text(
            stringResource(R.string.no_contacts_yet_adding_one_is_optional),
            style = MaterialTheme.typography.bodyMedium,
            color = Muted,
        )
        contacts.forEach { contact ->
            key(contact.id) {
                val selectionDescription =
                    stringResource(R.string.safety_include_contact, contact.name)
                val safeStayDescription = stringResource(R.string.safe_to_stay_for, contact.name)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = ElevatedPaper,
                    border = BorderStroke(0.5.dp, OliveHairline),
                ) {
                    Column(
                        Modifier.padding(horizontal = OliveSpace.md, vertical = OliveSpace.sm),
                        verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                        ) {
                            Checkbox(
                                checked = contact.id in selectedIds,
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
                            Spacer(Modifier.width(OliveSpace.xs))
                            Column(Modifier.weight(1f)) {
                                Text(contact.name, style = MaterialTheme.typography.titleSmall)
                                if (contact.relationship.isNotBlank()) {
                                    Text(
                                        contact.relationship,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Muted,
                                    )
                                }
                                Text(
                                    contact.details,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Muted,
                                )
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = OliveHairline)
                        Row(
                            Modifier.fillMaxWidth().padding(start = OliveSpace.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.safe_to_stay),
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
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
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.add_a_contact))
        } else Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = ElevatedPaper,
            border = BorderStroke(0.5.dp, OliveHairline),
        ) {
            var showContactErrors by remember { mutableStateOf(false) }
            var contactShake by remember { mutableIntStateOf(0) }
            Column(Modifier.padding(OliveSpace.md), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                Text(
                    stringResource(R.string.add_a_contact),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                Field(
                    stringResource(R.string.contact_name),
                    name,
                    "safety_contact_name",
                    error = if (showContactErrors && name.isBlank()) stringResource(R.string.ui_name_required) else null,
                    shakeTrigger = contactShake,
                ) {
                    name = it.take(120)
                    showContactErrors = false
                }
                Field(
                    stringResource(R.string.contact_relationship),
                    relationship,
                    "safety_contact_relationship",
                ) { relationship = it.take(120) }
                Field(
                    stringResource(R.string.phone_or_email),
                    details,
                    "safety_contact_details",
                    error = if (showContactErrors && details.isBlank()) stringResource(R.string.enter_a_name_and_a_phone_number_or_email) else null,
                    shakeTrigger = contactShake,
                ) {
                    details = it.take(200)
                    showContactErrors = false
                }
                Button(
                    onClick = {
                        if (name.isBlank() || details.isBlank()) {
                            showContactErrors = true
                            contactShake += 1
                        } else {
                            val contact = SafeContact(
                                UUID.randomUUID().toString(),
                                name.trim(),
                                details.trim(),
                                relationship = relationship.trim(),
                            )
                            onContactsChange?.invoke(contacts + contact)
                            onItemsChange(items + safetyPlanContactItem(contact))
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
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = ElevatedPaper,
            border = BorderStroke(0.5.dp, OliveHairline),
        ) {
            Row(
                Modifier.padding(OliveSpace.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                OliveAvatar(contact.name, size = 34.dp)
                Column {
                    Text(contact.name, style = MaterialTheme.typography.titleSmall)
                    Text(contact.details, style = MaterialTheme.typography.bodySmall, color = Muted)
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
        Text(
            stringResource(R.string.trusted_link_help),
            style = MaterialTheme.typography.bodySmall,
            color = Muted,
        )
        if (friends.isEmpty()) Text(
            stringResource(R.string.trusted_link_no_friends),
            style = MaterialTheme.typography.bodySmall,
            color = Muted,
        )
        else Box(Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                enabled = enabled && choices.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().testTag(tag),
            ) {
                Icon(Icons.Outlined.Link, null)
                Spacer(Modifier.width(8.dp))
                Text(
                    when {
                        selected != null -> stringResource(R.string.trusted_link_to, selected.username)
                        selectedUid.isNotBlank() -> stringResource(R.string.trusted_link_unavailable)
                        else -> stringResource(R.string.trusted_link_none)
                    },
                    Modifier.weight(1f),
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
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.trusted_unlink))
        }
    }
}
