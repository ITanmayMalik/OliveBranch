// Trusted contacts: a compact card per person with map actions, a hint while the list is empty, and the add form.
package com.olive.app.ui.users.user.account

import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.OliveLevel
import com.olive.app.ui.shared.oliveLayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import com.olive.app.ui.shared.OlivePill
import com.olive.app.R
import com.olive.app.data.account.SafeContact
import com.olive.app.data.account.UserProfile
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.OliveAvatar
import com.olive.app.ui.shared.OliveDestructiveButton
import com.olive.app.ui.shared.OliveEmptyState
import com.olive.app.ui.shared.OliveFilledTonalButton
import com.olive.app.ui.shared.OliveOutlinedButton
import com.olive.app.ui.shared.oliveAppear
import androidx.compose.material.icons.outlined.People
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.rememberResourceText
import com.olive.app.ui.shared.walkthroughTarget
import com.olive.app.ui.users.shared.navigation.Field
import com.olive.app.ui.users.user.dashboard.PrivateFormPage
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.shared.navigation.Status
import com.olive.app.ui.users.shared.safetyplan.TrustedContactLinkPicker
import com.olive.app.ui.users.shared.safetyplan.contactDetailsValid
import com.olive.app.ui.users.shared.safetyplan.partialSafeContact
import com.olive.app.ui.users.user.location.ContactPlaceRequest
import java.util.UUID

/** Accent colours for the contacts, used in turn. */
private val contactTints = listOf(OliveTint.Gold, OliveTint.Sky, OliveTint.Clay, OliveTint.Olive)

/**
 * Trusted people can be added or cleaned up here, but the app never auto-calls or auto-messages them. Each person
 * gets a colour card. Linking a chat account happens in the shared form.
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
    var address by remember { mutableStateOf("") }
    var linkedUid by remember { mutableStateOf("") }
    var showErrors by remember { mutableStateOf(false) }
    var shakeAttempt by remember { mutableIntStateOf(0) }
    val empty = listOf(name, details, relationship, address).all(String::isBlank)
    // Details saved under an earlier rule must not stop the name or relationship from being changed.
    val detailsValid = contactDetailsValid(details) ||
            (editing != null && details == profile.contacts.firstOrNull { it.id == editing }?.details)

    fun clearForm() {
        editing = null
        name = ""
        details = ""
        relationship = ""
        address = ""
        linkedUid = ""
        showErrors = false
    }
    PrivateFormPage(
        title = uiText(R.string.safe_contacts),
        onBack = session.navigation::back,
        backTag = "trusted_contacts_back",
        subtitle = uiText(R.string.save_trusted_people_here_olive_does_not_send_messages_or_make_calls),
    ) {
        profile.contacts.forEachIndexed { index, contact ->
            ContactCard(
                contact = contact,
                // Only the first few cards rise in; the rest appear at once.
                modifier = if (index < 3) Modifier.oliveAppear(index) else Modifier,
                tint = contactTints[index % contactTints.size],
                username = session.messages.friends.firstOrNull { it.uid == contact.linkedUid }?.username,
                busy = session.busy,
                onSafeToStay = { enabled ->
                    session.saveContacts(profile.contacts.map {
                        if (it.id == contact.id) it.copy(safeToStay = enabled) else it
                    })
                },
                onOpenMap = { directions ->
                    session.locationMap.requestContactPlace(
                        ContactPlaceRequest(contact.linkedUid, contact.address, directions)
                    )
                    session.navigation.openSafePage(SafePage.Location)
                },
                onEdit = {
                    session.recordSettingsInteraction(
                        "Olive Branch",
                        "Opened contact editor"
                    )
                    editing = contact.id
                    // A name that was only filled in for the user is left blank, as saving fills it in again.
                    name = contact.name.takeUnless {
                        it == partialSafeContact(contact.id, "", contact.relationship, contact.details)?.name ||
                            (contact.details.isBlank() && contact.relationship.isBlank() && it == contact.address.take(120))
                    }.orEmpty()
                    details = contact.details
                    address = contact.address
                    linkedUid = contact.linkedUid
                    relationship = contact.relationship
                    showErrors = false
                },
                onRemove = {
                    session.recordSettingsInteraction(
                        "Olive Branch",
                        "Selected remove contact"
                    )
                    session.saveContacts(profile.contacts.filterNot { it.id == contact.id })
                    // Clear the form when the removed contact was being edited.
                    if (editing == contact.id) clearForm()
                },
            )
        }
        // Only an empty list gets a hint, and the real add form follows it.
        if (profile.contacts.isEmpty()) OliveEmptyState(
            icon = Icons.Outlined.People,
            title = uiText(R.string.add_a_contact),
            message = uiText(R.string.fb_home_contacts_hint),
            modifier = Modifier.testTag("contacts_hint"),
        )
        Text(
            if (editing == null) uiText(R.string.add_a_contact) else uiText(R.string.edit_contact),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.walkthroughTarget("contacts_add_form"),
        )
        Text(
            stringResource(R.string.contact_save_no_alert),
            modifier = Modifier.testTag("contact_save_no_alert"),
            color = Muted,
            style = MaterialTheme.typography.bodySmall,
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
        Field(uiText(R.string.contacts_fb_address), address, "contact_address", enabled = !session.busy) {
            address = it.take(200)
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
                val id = editing ?: UUID.randomUUID().toString()
                val place = address.trim()
                // An address on its own is enough too; it then stands in for the name.
                val typed = partialSafeContact(id, name, relationship, details)
                    ?: place.takeIf { it.isNotEmpty() }?.let { SafeContact(id, it.take(120)) }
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
                        address = place,
                    )
                    session.saveContacts(if (editing == null) profile.contacts + contact else profile.contacts.map { if (it.id == editing) contact else it })
                    clearForm()
                }
            },
            enabled = !session.busy,
            modifier = Modifier.fillMaxWidth().testTag("save_contact")
        ) { Text(stringResource(R.string.save_contact)) }
        if (editing != null) TextButton(onClick = ::clearForm) { Text(stringResource(R.string.cancel_edit)) }
    }
}

/** One saved person: who they are with the safe-to-stay badge, how to reach them, then the actions. */
@Composable
private fun ContactCard(
    contact: SafeContact,
    tint: OliveTint,
    username: String?,
    busy: Boolean,
    onSafeToStay: (Boolean) -> Unit,
    onOpenMap: (directions: Boolean) -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier.fillMaxWidth().testTag("trusted_contact_${contact.id}").oliveLayer(OliveLevel.Card, MaterialTheme.shapes.large),
        shape = MaterialTheme.shapes.large,
        color = ElevatedPaper,
        contentColor = Ink,
    ) {
        Column(Modifier.padding(start = OliveSpace.md, end = OliveSpace.md, top = OliveSpace.md, bottom = OliveSpace.xs)) {
            Row(horizontalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                OliveAvatar(contact.name, size = 48.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                        Text(
                            contact.name,
                            Modifier.align(Alignment.CenterVertically),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        SafeToStayBadge(contact, tint, !busy, onSafeToStay)
                    }
                    // Fields that only repeat the name are not shown twice.
                    val relationship = listOf(contact.relationship, username?.let { "@$it" }.orEmpty())
                        .filter { it.isNotBlank() && it != contact.name }.joinToString(" · ")
                    if (relationship.isNotEmpty()) Text(relationship, style = MaterialTheme.typography.bodyMedium)
                    val details = contact.details.takeUnless { it.take(120) == contact.name }.orEmpty()
                    if (details.isNotBlank()) ContactLine(Icons.Outlined.Phone, details, tint)
                    if (contact.address.isNotBlank() && contact.address != contact.name) {
                        ContactLine(Icons.Outlined.LocationOn, contact.address, tint)
                    }
                }
            }
            HorizontalDivider(Modifier.padding(top = OliveSpace.sm), color = OliveHairline)
            FlowRow(
                Modifier.padding(vertical = OliveSpace.xs),
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                val shared = contact.safeToStay && contact.linkedUid.isNotBlank()
                if (contact.address.isNotBlank() || shared) OliveFilledTonalButton(
                    onClick = { onOpenMap(false) },
                    modifier = Modifier.testTag("contact_map_${contact.id}"),
                ) { Text(stringResource(R.string.contacts_fb_map)) }
                if (contact.address.isNotBlank()) OliveFilledTonalButton(
                    onClick = { onOpenMap(true) },
                    modifier = Modifier.testTag("contact_directions_${contact.id}"),
                ) { Text(stringResource(R.string.map4_directions)) }
                OliveOutlinedButton(onClick = onEdit, enabled = !busy) { Text(stringResource(R.string.edit)) }
                OliveDestructiveButton(onClick = onRemove, enabled = !busy) { Text(stringResource(R.string.remove)) }
            }
        }
    }
}

/**
 * The safe-to-stay badge beside a name, which is also its switch. It is filled with a tick while on, and an outlined
 * "Mark safe to stay" while off.
 */
@Composable
private fun SafeToStayBadge(contact: SafeContact, tint: OliveTint, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val description = stringResource(R.string.safe_to_stay_for, contact.name)
    val source = remember { MutableInteractionSource() }
    val on = contact.safeToStay
    val content = if (on) tint.soft else tint.solid
    Box(
        Modifier.heightIn(min = 48.dp)
            .testTag("safe_to_stay_${contact.id}")
            .toggleable(
                value = on, interactionSource = source, indication = null, enabled = enabled,
                role = Role.Switch, onValueChange = onChange,
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.clip(OlivePill)
                .background(if (on) tint.solid else Color.Transparent)
                .border(1.dp, tint.solid, OlivePill)
                .indication(source, LocalIndication.current)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        ) {
            Icon(if (on) Icons.Outlined.Check else Icons.Outlined.Add, null, Modifier.size(16.dp), content)
            Text(
                stringResource(if (on) R.string.safe_to_stay else R.string.fb_hotcontacts_mark_stay),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = content,
            )
        }
    }
}

/** A small icon with one way to reach the person. */
@Composable
private fun ContactLine(icon: ImageVector, text: String, tint: OliveTint) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.padding(top = 2.dp).size(16.dp), tint.solid)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
