// Trusted contacts: one colour block per person, short ideas for who to add, and the add form.
package com.olive.app.ui.users.user.account

import com.olive.app.ui.shared.ElevatedPaper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Hotel
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.UserProfile
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveBlock
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveChip
import com.olive.app.ui.shared.OliveCurve
import com.olive.app.ui.shared.OliveIdea
import com.olive.app.ui.shared.OliveIdeas
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveShapes
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.rememberResourceText
import com.olive.app.ui.shared.walkthroughTarget
import com.olive.app.ui.users.shared.navigation.Field
import com.olive.app.ui.users.shared.navigation.FormColumn
import com.olive.app.ui.users.shared.navigation.Heading
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.shared.navigation.Status
import com.olive.app.ui.users.shared.safetyplan.TrustedContactLinkPicker
import com.olive.app.ui.users.shared.safetyplan.contactDetailsValid
import com.olive.app.ui.users.shared.safetyplan.partialSafeContact
import java.util.UUID

/** Colour blocks for the contacts, used in turn. */
private val contactTints = listOf(OliveTint.Sun, OliveTint.Sky, OliveTint.Rose, OliveTint.Mint)

/**
 * Trusted people can be added or cleaned up here, but the app never auto-calls or auto-messages them. Each person
 * gets a colour block with a white shape holding their initial. Edits stay in shared full width fields.
 *
 * @param session Shared session view model owning application state and actions.
 * @param profile Profile whose trusted contacts are edited.
 */
@Composable
internal fun ContactEditor(session: SessionViewModel, profile: UserProfile) {
    val uiText = rememberResourceText()
    var editing by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var details by remember { mutableStateOf("") }
    var relationship by remember { mutableStateOf("") }
    var linkedUid by remember { mutableStateOf("") }
    var showErrors by remember { mutableStateOf(false) }
    var shakeAttempt by remember { mutableIntStateOf(0) }
    val empty = listOf(name, details, relationship).all(String::isBlank)
    // Details saved under an earlier rule must not stop the name or relationship from being changed.
    val detailsValid = contactDetailsValid(details) ||
            (editing != null && details == profile.contacts.firstOrNull { it.id == editing }?.details)
    FormColumn {
        IconButton(onClick = session.navigation::back, modifier = Modifier.testTag("trusted_contacts_back")) {
            Icon(
                Icons.AutoMirrored.Outlined.ArrowBack,
                stringResource(R.string.ui_previous_safe_page)
            )
        }
        Heading(
            uiText(R.string.safe_contacts),
            uiText(R.string.save_trusted_people_here_olive_does_not_send_messages_or_make_calls)
        )
        val safeToStay = profile.contacts.filter { it.safeToStay }
        if (safeToStay.isNotEmpty()) OliveBlock(tint = OliveTint.Mint, curve = OliveCurve.BottomEnd) {
            Text(
                stringResource(R.string.safe_to_stay),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() })
            safeToStay.forEach { Text("• ${it.name}") }
        }
        if (profile.contacts.isNotEmpty()) Text(
            stringResource(R.string.safe_to_stay_description),
            style = MaterialTheme.typography.bodySmall,
            color = Muted,
        )
        profile.contacts.forEachIndexed { index, contact ->
            val safeStayDescription = stringResource(R.string.safe_to_stay_for, contact.name)
            val initial = contact.name.ifBlank { contact.details }.trim().firstOrNull()?.uppercase() ?: "?"
            OliveBlock(
                tint = contactTints[index % contactTints.size],
                curve = OliveCurve.BottomEnd,
                modifier = Modifier.testTag("trusted_contact_${contact.id}"),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                ) {
                    Box(
                        Modifier.size(72.dp).background(ElevatedPaper, OliveShapes.Flower),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(initial, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Ink)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(contact.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        // A contact saved without a name uses its details as the name, so those are not repeated.
                        if (contact.details.isNotBlank() && contact.details.take(120) != contact.name) {
                            Text(contact.details, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (contact.relationship.isNotBlank() && contact.relationship != contact.name) Text(
                            contact.relationship,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (contact.safeToStay) OliveChip(
                            stringResource(R.string.safe_to_stay),
                            modifier = Modifier.padding(top = OliveSpace.xs),
                            tint = OliveTileColor.Leaf,
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                ) {
                    Text(stringResource(R.string.safe_to_stay), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(
                        checked = contact.safeToStay,
                        onCheckedChange = { enabled ->
                            session.saveContacts(profile.contacts.map {
                                if (it.id == contact.id) it.copy(
                                    safeToStay = enabled
                                ) else it
                            })
                        },
                        enabled = !session.busy,
                        modifier = Modifier.testTag("safe_to_stay_${contact.id}")
                            .semantics { contentDescription = safeStayDescription })
                }
                // Without friends there is nothing to link, and the form below already says so once.
                if (session.messages.friends.isNotEmpty() || contact.linkedUid.isNotBlank()) OliveSection {
                    Column(Modifier.padding(OliveSpace.lg)) {
                        TrustedContactLinkPicker(
                            session.messages.friends, contact.linkedUid,
                            profile.contacts.filterNot { it.id == contact.id }
                                .mapNotNull { it.linkedUid.takeIf(String::isNotBlank) }.toSet(),
                            !session.busy, "trusted_link_${contact.id}", showHelp = false,
                        ) { selectedUid ->
                            session.saveContacts(profile.contacts.map {
                                if (it.id == contact.id) it.copy(
                                    linkedUid = selectedUid
                                ) else it
                            })
                            if (editing == contact.id) linkedUid = selectedUid
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                    androidx.compose.material3.Button(
                        onClick = {
                            session.recordSettingsInteraction(
                                "Olive Branch",
                                "Opened contact editor"
                            )
                            editing = contact.id
                            // A name that was only filled in for the user is left blank, as saving fills it in again.
                            name = contact.name.takeUnless {
                                it == partialSafeContact(contact.id, "", contact.relationship, contact.details)?.name
                            }.orEmpty()
                            details = contact.details
                            linkedUid = contact.linkedUid
                            relationship = contact.relationship
                            showErrors = false
                        },
                        enabled = !session.busy,
                        colors = ButtonDefaults.buttonColors(containerColor = ElevatedPaper, contentColor = Ink),
                    ) { Text(stringResource(R.string.edit)) }
                    androidx.compose.material3.Button(
                        onClick = {
                            session.recordSettingsInteraction(
                                "Olive Branch",
                                "Selected remove contact"
                            )
                            session.saveContacts(profile.contacts.filterNot { it.id == contact.id })
                            // Clear the form when the removed contact was being edited.
                            if (editing == contact.id) {
                                editing = null
                                name = ""
                                details = ""
                                relationship = ""
                                linkedUid = ""
                                showErrors = false
                            }
                        },
                        enabled = !session.busy,
                        colors = ButtonDefaults.buttonColors(containerColor = ElevatedPaper, contentColor = Ink),
                    ) { Text(stringResource(R.string.remove)) }
                }
            }
        }
        if (profile.contacts.isEmpty()) Text(
            stringResource(R.string.no_contacts_yet_adding_one_is_optional),
            color = Muted
        )
        OliveIdeas(
            title = uiText(R.string.settings_ideas_title),
            ideas = listOf(
                OliveIdea(uiText(R.string.settings_idea_close), Icons.Outlined.Home, OliveTint.Sky, OliveShapes.Flower),
                OliveIdea(uiText(R.string.settings_idea_stay), Icons.Outlined.Hotel, OliveTint.Mint, OliveShapes.Cookie),
                OliveIdea(uiText(R.string.settings_idea_doctor), Icons.Outlined.LocalHospital, OliveTint.Rose, OliveShapes.Clover),
                OliveIdea(uiText(R.string.settings_idea_lawyer), Icons.Outlined.Gavel, OliveTint.Sun, OliveShapes.Burst),
            ),
        )
        Text(
            if (editing == null) uiText(R.string.add_a_contact) else uiText(R.string.edit_contact),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.walkthroughTarget("contacts_add_form"),
        )
        Field(
            uiText(R.string.ui_contact_name_optional),
            name,
            "contact_name",
            enabled = !session.busy,
            shakeTrigger = shakeAttempt,
            onFocus = {
                session.recordSettingsInteraction(
                    "Olive Branch",
                    "Focused contact name"
                )
            }) {
                name = it.take(120)
                showErrors = false
            }
        Field(
            uiText(R.string.ui_phone_or_email_optional),
            details,
            "contact_details",
            enabled = !session.busy,
            error = when {
                !showErrors -> null
                empty -> uiText(R.string.settings_contact_empty)
                !detailsValid -> uiText(R.string.plan4_contact_format)
                else -> null
            },
            shakeTrigger = shakeAttempt,
            onFocus = {
                session.recordSettingsInteraction(
                    "Olive Branch",
                    "Focused contact details"
                )
            }) {
                details = it.take(200)
                showErrors = false
            }
        Field(uiText(R.string.contact_relationship), relationship, "contact_relationship",
            enabled = !session.busy) {
            relationship = it.take(120)
            showErrors = false
        }
        TrustedContactLinkPicker(
            session.messages.friends, linkedUid,
            profile.contacts.filterNot { it.id == editing }
                .mapNotNull { it.linkedUid.takeIf(String::isNotBlank) }.toSet(),
            !session.busy, "contact_link_account"
        ) { linkedUid = it }
        Status(session)
        Button(
            onClick = {
                // Like in setup, any one of the name, relationship or phone and email is enough.
                val typed = partialSafeContact(editing ?: UUID.randomUUID().toString(), name, relationship, details)
                if (typed == null || !detailsValid) {
                    showErrors = true
                    shakeAttempt += 1
                    session.account.showError(
                        uiText(if (typed == null) R.string.settings_contact_empty else R.string.plan4_contact_format)
                    )
                } else if (editing == null && profile.contacts.size >= 100) {
                    session.account.showError(uiText(R.string.you_can_save_up_to_25_contacts))
                } else {
                    val contact = typed.copy(
                        safeToStay = profile.contacts.firstOrNull { it.id == editing }?.safeToStay ?: false,
                        linkedUid = linkedUid,
                    )
                    session.saveContacts(if (editing == null) profile.contacts + contact else profile.contacts.map { if (it.id == editing) contact else it })
                    editing = null
                    name = ""
                    details = ""
                    relationship = ""
                    linkedUid = ""
                    showErrors = false
                }
            },
            enabled = !session.busy,
            modifier = Modifier.fillMaxWidth().testTag("save_contact")
        ) { Text(stringResource(R.string.save_contact)) }
        if (editing != null) TextButton(onClick = {
            editing = null
            name = ""
            details = ""
            relationship = ""
            linkedUid = ""
            showErrors = false
        }) { Text(stringResource(R.string.cancel_edit)) }
    }
}
