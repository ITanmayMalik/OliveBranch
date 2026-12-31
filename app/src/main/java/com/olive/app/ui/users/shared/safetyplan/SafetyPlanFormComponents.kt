// All safe app roles, draws editable safety plan fields and expandable checklist sections.
package com.olive.app.ui.users.shared.safetyplan

import com.olive.app.ui.shared.oliveCardFace
import com.olive.app.ui.shared.LocalOliveInset
import androidx.compose.runtime.CompositionLocalProvider
import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.olive.app.ui.shared.OliveArrive
import com.olive.app.ui.shared.OliveFilledTonalButton
import com.olive.app.ui.shared.OliveLeave
import com.olive.app.ui.shared.OliveLevel
import com.olive.app.ui.shared.oliveFreshen
import com.olive.app.ui.shared.oliveLayer
import com.olive.app.ui.shared.olivePopIn
import com.olive.app.ui.shared.rememberOliveMotion
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Attachment
import androidx.compose.material.icons.outlined.Backpack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FamilyRestroom
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.SafeContact
import com.olive.app.data.account.SafetyPlanIntake
import com.olive.app.data.safety.SAFETY_CHECKLIST_SECTIONS
import com.olive.app.data.safety.SafetyChecklistItem
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.data.safety.SafetyPlan
import com.olive.app.data.safety.mergeTailoredChecklistItems
import com.olive.app.data.safety.readSafetyChecklist
import com.olive.app.data.safety.safetyChecklistAttachments
import com.olive.app.data.safety.safetyPlanDefaultsFromIntake
import com.olive.app.data.safety.safetyPlanManagedSectionPrompts
import com.olive.app.data.safety.safetyPlanSectionPrompts
import com.olive.app.data.safety.writeSafetyChecklist
import com.olive.app.ui.session.SessionSafetyPlans
import com.olive.app.ui.shared.AccessibleMessage
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveShapeIcon
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveTint
import java.util.UUID

/** Icon representing each safety plan checklist section. */
internal fun safetySectionIcon(section: String): ImageVector = when (section) {
    "destination" -> Icons.Outlined.Home
    "travel" -> Icons.Outlined.DirectionsCar
    "contacts" -> Icons.Outlined.Group
    "documents" -> Icons.Outlined.Description
    "grab" -> Icons.Outlined.Backpack
    "finances" -> Icons.Outlined.AccountBalanceWallet
    "essentials" -> Icons.Outlined.Inventory2
    "dependants" -> Icons.Outlined.FamilyRestroom
    else -> Icons.Outlined.FavoriteBorder
}

/** Accent tint representing each safety plan checklist section. */
internal fun safetySectionTint(section: String): Color = when (section) {
    "destination" -> OliveTileColor.Sky
    "travel" -> OliveTileColor.Teal
    "contacts" -> OliveTileColor.Plum
    "documents" -> OliveTileColor.Honey
    "grab" -> OliveTileColor.Rose
    "finances" -> OliveTileColor.Leaf
    "essentials" -> OliveTileColor.Honey
    "dependants" -> OliveTileColor.Plum
    else -> OliveTileColor.Rose
}

/** Icon colour for each checklist section, in turn. */
internal fun safetySectionBlockTint(section: String): OliveTint {
    val order = listOf(OliveTint.Gold, OliveTint.Clay, OliveTint.Sky, OliveTint.Olive, OliveTint.Plum)
    val index = SAFETY_CHECKLIST_SECTIONS.indexOf(section)
    return order[if (index >= 0) index % order.size else ((section.hashCode() % order.size) + order.size) % order.size]
}

/**
 * Composes the safety checklist progress bar and summary count.
 *
 * @param prepared Number of checked items.
 * @param total Total number of items.
 * @param summary Whether this is the top-level plan summary bar.
 */
@Composable
internal fun SafetyChecklistProgress(prepared: Int, total: Int, summary: Boolean = false) {
    val fraction = if (total > 0) prepared.toFloat() / total else 0f
    val count = stringResource(R.string.safety_prepared_count, prepared, total)
    val progressLabel = stringResource(R.string.a11y_safety_progress, prepared, total)
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = OliveSpace.xs)
            .then(if (summary) Modifier.testTag("safety_checklist_progress") else Modifier)
            .clearAndSetSemantics {
                contentDescription = progressLabel
                stateDescription = "${(fraction * 100).toInt()}%"
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
            },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (summary) {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.safety_checklist_progress),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    count,
                    style = MaterialTheme.typography.labelLarge,
                    color = Muted,
                )
            }
        } else {
            Text(count, style = MaterialTheme.typography.labelMedium, color = Ink)
        }
        if (summary || total > 0) SafetyProgressBar(fraction, if (summary) 12.dp else 8.dp)
    }
}

/**
 * Expandable safety plan checklist section defaulting to expanded so items remain immediately accessible.
 *
 * @param plan Safety plan data model.
 * @param fieldKey Plan field key (e.g. `primary_documents`).
 * @param onEdit Called with the updated encoded field value after any change.
 * @param onSyncNow Called when the user requests an immediate sync.
 * @param contacts Collection of saved contact records.
 * @param contactsEditable Whether the contacts section may be edited.
 * @param onContactsChange Called with the updated contact list after an edit.
 * @param editable Whether checklist rows may be edited.
 * @param attachmentsEditable Whether document attachments may be added or removed.
 * @param onUploadDocument Called when the user starts uploading a document for an item.
 * @param documents Vault documents available for linking.
 * @param onOpenDocument Called when the user opens an attached document.
 * @param suggestions Existing prompts for this section, offered as one-tap answers.
 */
@Composable
internal fun SafetyChecklistSection(
    plan: SafetyPlan,
    fieldKey: String,
    onEdit: (String, String) -> Unit,
    onSyncNow: () -> Unit = {},
    contacts: List<SafeContact> = emptyList(),
    contactsEditable: Boolean = false,
    onContactsChange: ((List<SafeContact>) -> Unit)? = null,
    editable: Boolean = true,
    attachmentsEditable: Boolean = editable,
    onUploadDocument: ((String) -> Unit)? = null,
    documents: List<SafetyDocument> = emptyList(),
    onOpenDocument: ((SafetyDocument) -> Unit)? = null,
    suggestions: List<String> = emptyList(),
) {
    val field = plan.fields[fieldKey] ?: return
    // Encrypted sections can be read here but not changed yet.
    val canEdit = editable && !field.sealed
    val canAttach = attachmentsEditable && !field.sealed
    val items = remember(field.value) { readSafetyChecklist(field.value) }
    val section = fieldKey.substringAfter('_')
    val title = stringResource(safetySectionLabel(section))
    val icon = safetySectionIcon(section)
    val tint = safetySectionTint(section)
    val block = safetySectionBlockTint(section)
    val motion = rememberOliveMotion()
    val expandedLabel = stringResource(R.string.support_expanded)
    val collapsedLabel = stringResource(R.string.support_collapsed)
    var expanded by rememberSaveable(plan.ownerUid, fieldKey) { mutableStateOf(true) }
    var full by remember(fieldKey) { mutableStateOf(false) }
    var openItemId by remember(plan.ownerUid, fieldKey) { mutableStateOf<String?>(null) }
    var sectionSuggestions by remember(plan.ownerUid, fieldKey, suggestions) { mutableStateOf(suggestions) }
    val prepared = items.count { it.checked }
    val update: (List<SafetyChecklistItem>) -> Unit = { changed ->
        val encoded = writeSafetyChecklist(changed)
        full = encoded.length > 4000 || changed.size > 80
        if (!full) onEdit(fieldKey, encoded)
    }
    // Each section is one card; its step rows are quieter cards inside it.
    val face = Modifier.oliveCardFace()
    CompositionLocalProvider(LocalOliveInset provides true) { Column(Modifier.fillMaxWidth().then(face)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .testTag("safety_heading_$fieldKey")
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs)
                .semantics { stateDescription = if (expanded) expandedLabel else collapsedLabel },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            OliveShapeIcon(icon, block, size = 40.dp)
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (section != "contacts" && items.isNotEmpty()) {
                Text(
                    stringResource(R.string.safety_prepared_count, prepared, items.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = Ink,
                    modifier = Modifier.oliveFreshen(prepared),
                )
            }
            if (items.isNotEmpty() && prepared == items.size && section != "contacts") {
                // Spoken as text so the section title and count are still read.
                val complete = stringResource(R.string.safety_conflict_complete)
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp).olivePopIn().semantics { text = AnnotatedString(complete) },
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            val turn by animateFloatAsState(
                if (expanded) 180f else 0f,
                if (motion) tween(280, easing = OliveArrive) else snap(),
                label = "Safety section arrow",
            )
            Icon(
                Icons.Outlined.ExpandMore,
                contentDescription = null,
                modifier = Modifier.graphicsLayer { rotationZ = turn },
                tint = Ink,
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = if (motion) fadeIn(tween(240)) + expandVertically(tween(300, easing = OliveArrive)) else fadeIn(snap()),
            exit = if (motion) fadeOut(tween(150)) + shrinkVertically(tween(220, easing = OliveLeave)) else fadeOut(snap()),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(start = OliveSpace.md, end = OliveSpace.md, bottom = OliveSpace.md),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                // The prompt is only for an unanswered section.
                if (field.sealed) Text(
                    stringResource(if (field.locked) R.string.safety_section_locked else R.string.safety_section_read_only),
                    style = MaterialTheme.typography.bodySmall,
                    color = Ink,
                )
                safetySectionHint(section)?.takeIf { !field.locked && items.none { item -> item.text.isNotBlank() } }?.let {
                    Text(
                        stringResource(it),
                        style = MaterialTheme.typography.bodySmall,
                        color = Ink,
                    )
                }
                if (section == "contacts") SafetyPlanContactPicker(
                    items,
                    contacts,
                    contactsEditable && !field.sealed,
                    update,
                    onContactsChange,
                )
                if (section == "documents") {
                    val hint = stringResource(R.string.safety_document_hint)
                    val upload = stringResource(R.string.safety_document_upload_hint)
                    SafetyHelpLine(
                        text = stringResource(R.string.plan4_documents_hint),
                        detail = if (canAttach) "$hint\n$upload" else hint,
                    )
                }
                if (section != "contacts") items.forEachIndexed { index, item ->
                    key(item.id) {
                        ChecklistRow(
                            item = item,
                            sectionKey = fieldKey,
                            index = index,
                            editable = canEdit,
                            onChecked = { checked ->
                                update(items.map { if (it.id == item.id) it.copy(checked = checked) else it })
                                onSyncNow()
                            },
                            onOpen = {
                                full = false
                                openItemId = item.id
                            },
                            onRemove = {
                                update(items.filterNot { it.id == item.id })
                                onSyncNow()
                            },
                            attachments = safetyChecklistAttachments(fieldKey, item, documents),
                            attachmentsEditable = canAttach,
                            onOpenAttachment = onOpenDocument,
                            onRemoveAttachment = { document ->
                                update(
                                    items.map {
                                        if (it.id == item.id) it.copy(
                                            attachmentIds = it.attachmentIds - document.id,
                                            excludedAttachmentIds =
                                                (it.excludedAttachmentIds + document.id).distinct().takeLast(80),
                                        ) else it
                                    },
                                )
                                onSyncNow()
                            },
                            onUploadDocument = onUploadDocument?.let { upload -> { upload(item.id) } },
                        )
                    }
                }
                if (section != "contacts" && canEdit) {
                    val addDescription = stringResource(R.string.safety_add_to_section, title)
                    OliveFilledTonalButton(
                        onClick = {
                            val added = SafetyChecklistItem(UUID.randomUUID().toString(), "")
                            update(items + added)
                            openItemId = added.id
                            onSyncNow()
                        },
                        border = null,
                        contentPadding = PaddingValues(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("safety_add_$fieldKey")
                            .semantics { contentDescription = addDescription },
                    ) {
                        Icon(Icons.Outlined.Add, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(OliveSpace.xs))
                        Text(
                            stringResource(R.string.safety_add_item),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
                if (full) AccessibleMessage(stringResource(R.string.safety_checklist_full))
            }
        }
    } }
    val openItem = items.firstOrNull { it.id == openItemId }
    if (canEdit && openItem != null) SafetyAnswerSheet(
        section = title,
        question = safetySectionHint(section)?.let { stringResource(it) } ?: title,
        icon = icon,
        tint = tint,
        items = items,
        item = openItem,
        full = full,
        suggestions = sectionSuggestions,
        onText = { value -> update(items.map { if (it.id == openItem.id) it.copy(text = value) else it }) },
        onMove = { id ->
            full = false
            openItemId = id
            onSyncNow()
        },
        onDone = {
            full = false
            openItemId = null
            onSyncNow()
        },
        onEditSuggestion = { old, updated ->
            sectionSuggestions = sectionSuggestions.map { if (it == old) updated else it }.distinct()
        },
        onRemoveSuggestion = { target ->
            sectionSuggestions = sectionSuggestions.filterNot { it == target }
        },
    )
}

/**
 * Round Reminders-style check mark. Read-only viewers get a plain mark with no click action.
 *
 * @param onCheckedChange Called with the new state, or null when the mark cannot be changed.
 */
@Composable
private fun ReminderCheck(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier) {
    val motion = rememberOliveMotion()
    val haptics = LocalHapticFeedback.current
    val pop = remember { Animatable(1f) }
    var last by remember { mutableStateOf(checked) }
    // A small bounce when a step becomes ready, not when the list first opens.
    LaunchedEffect(checked) {
        val ticked = checked && !last
        last = checked
        if (ticked && motion) {
            pop.snapTo(.5f)
            pop.animateTo(1f, spring(dampingRatio = .38f, stiffness = 500f))
        } else pop.snapTo(1f)
    }
    Box(
        modifier.size(48.dp).then(
            if (onCheckedChange != null) Modifier.toggleable(
                value = checked,
                role = Role.Checkbox,
                onValueChange = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onCheckedChange(it)
                },
            ) else Modifier,
        ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (checked) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            contentDescription = null,
            modifier = Modifier.size(32.dp).graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            },
            tint = if (checked) MaterialTheme.colorScheme.primary else Muted,
        )
    }
}

/**
 * Editable checklist row with optional document attachment controls.
 */
@Composable
private fun ChecklistRow(
    item: SafetyChecklistItem,
    sectionKey: String,
    index: Int,
    editable: Boolean,
    onChecked: (Boolean) -> Unit,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    attachments: List<SafetyDocument>,
    onRemoveAttachment: (SafetyDocument) -> Unit,
    attachmentsEditable: Boolean,
    onOpenAttachment: ((SafetyDocument) -> Unit)?,
    onUploadDocument: (() -> Unit)?,
) {
    val empty = stringResource(R.string.safety_empty_item)
    val name = item.text.ifBlank { empty }
    // One line per step on its own raised card: check, text, then attach and delete. A ready step turns faintly green.
    val shape = MaterialTheme.shapes.medium
    val motion = rememberOliveMotion()
    val fill by animateColorAsState(
        if (item.checked) MaterialTheme.colorScheme.primary.copy(alpha = .07f).compositeOver(ElevatedPaper) else ElevatedPaper,
        if (motion) tween(240) else snap(),
        label = "Safety step",
    )
    Column(Modifier.fillMaxWidth().oliveLayer(OliveLevel.Group, shape).clip(shape).background(fill)) {
        // Editable document rows offer an attach button beside delete.
        val canUpload = sectionKey.substringAfter('_') == "documents" && attachmentsEditable && onUploadDocument != null
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ReminderCheck(
                checked = item.checked,
                onCheckedChange = if (editable) onChecked else null,
                modifier = Modifier.testTag("safety_check_${sectionKey}_$index")
                    .semantics { contentDescription = name },
            )
            val open = if (editable) Modifier.clip(MaterialTheme.shapes.small)
                .clickable(
                    onClickLabel = stringResource(R.string.plan4_edit),
                    role = Role.Button,
                    onClick = onOpen,
                ) else Modifier.semantics(mergeDescendants = true) {}
            Row(
                Modifier.weight(1f)
                    .testTag(if (index == 0) "safety_$sectionKey" else "safety_${sectionKey}_${item.id}")
                    .then(open)
                    .heightIn(min = 56.dp)
                    .padding(horizontal = OliveSpace.xs, vertical = OliveSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
            ) {
                // Read-only viewers cannot open the answer, so their text is never cut off.
                Text(
                    name,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (item.checked || item.text.isBlank()) Muted else Ink,
                    textDecoration = if (item.checked) TextDecoration.LineThrough else null,
                    maxLines = if (editable) 2 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (editable && !canUpload) Icon(
                    Icons.Outlined.Edit,
                    null,
                    Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            if (canUpload) {
                val uploadDescription = stringResource(R.string.safety_upload_for, name)
                IconButton(
                    onClick = { onUploadDocument?.invoke() },
                    modifier = Modifier.testTag("safety_upload_${sectionKey}_$index")
                        .semantics { contentDescription = uploadDescription },
                ) {
                    Icon(Icons.Outlined.Attachment, null, Modifier.size(24.dp), tint = Ink)
                }
            }
            // Editing controls are hidden from read-only safety plan viewers.
            if (editable) {
                val removeLabel = stringResource(R.string.safety_remove_item, name)
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.testTag("safety_remove_${sectionKey}_$index"),
                ) {
                    Icon(Icons.Outlined.DeleteOutline, removeLabel, Modifier.size(24.dp), tint = Muted)
                }
            }
        }
        attachments.forEach { document ->
            Row(
                Modifier.fillMaxWidth().padding(start = 48.dp, end = OliveSpace.xs, bottom = OliveSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { onOpenAttachment?.invoke(document) },
                    enabled = onOpenAttachment != null,
                    contentPadding = PaddingValues(horizontal = OliveSpace.sm, vertical = OliveSpace.xs),
                    modifier = Modifier.weight(1f)
                        .testTag("safety_attachment_${item.id}_${document.id}"),
                ) {
                    Icon(Icons.Outlined.Attachment, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(OliveSpace.xs))
                    Text(
                        document.name,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (attachmentsEditable) IconButton(
                    onClick = { onRemoveAttachment(document) },
                    modifier = Modifier.testTag("safety_remove_attachment_${document.id}"),
                ) {
                    Icon(
                        Icons.Outlined.Close,
                        stringResource(R.string.safety_remove_attachment, document.name),
                        Modifier.size(24.dp),
                        tint = Muted,
                    )
                }
            }
        }
    }
}

/**
 * Adaptable prompts informed by PHAC safety-planning guidance and the user's onboarding questionnaire.
 */
internal fun safetyDefaults(
    context: Context,
    hasAffectedPeople: Boolean = false,
    intake: SafetyPlanIntake = SafetyPlanIntake(),
): Map<String, String> = safetyPlanDefaultsFromIntake(context, intake, hasAffectedPeople)

/**
 * Updates both primary and backup plans from updated questionnaire selections while preserving user edits.
 */
internal fun applySafetyIntakeToPlan(
    context: Context,
    controller: SessionSafetyPlans,
    intake: SafetyPlanIntake,
    hasAffectedPeople: Boolean,
    documents: List<SafetyDocument> = emptyList(),
) {
    val activePlan = controller.plan ?: return
    var changed = false
    listOf("primary", "backup").forEach { planPrefix ->
        SAFETY_CHECKLIST_SECTIONS.filterNot { it == "contacts" }.forEach { section ->
            val key = "${planPrefix}_$section"
            val existing = activePlan.fields[key]?.value ?: return@forEach
            val tailored = safetyPlanSectionPrompts(context, section, intake, hasAffectedPeople)
            val removable = safetyPlanManagedSectionPrompts(context, section)
            val protectedIds = if (section == "documents" && documents.isNotEmpty()) {
                readSafetyChecklist(existing)
                    .filter { safetyChecklistAttachments(key, it, documents).isNotEmpty() }
                    .mapTo(mutableSetOf()) { it.id }
            } else {
                emptySet()
            }
            val updated = mergeTailoredChecklistItems(existing, tailored, removable, protectedIds)
            if (updated != existing) {
                controller.edit(key, updated)
                changed = true
            }
        }
    }
    if (changed) controller.flushEdits()
}

/**
 * Formats the safety section label shown by the safety plan.
 */
internal fun safetySectionLabel(section: String) = when (section) {
    "destination" -> R.string.safety_destination
    "travel" -> R.string.safety_travel
    "contacts" -> R.string.safety_contacts
    "documents" -> R.string.safety_documents_heading
    "grab" -> R.string.safety_grab_heading
    "finances" -> R.string.safety_finances_heading
    "essentials" -> R.string.safety_essentials
    "dependants" -> R.string.safety_dependants
    else -> R.string.safety_aftercare
}

/**
 * Returns the safety section hint used by the safety plan.
 */
internal fun safetySectionHint(section: String) = when (section) {
    "destination" -> R.string.safety_destination_hint
    "travel" -> R.string.safety_travel_hint
    "contacts" -> R.string.safety_contacts_hint
    "aftercare" -> R.string.safety_aftercare_hint
    else -> null
}

/**
 * Match the arrow-only navigation used by Notes and Messages while retaining a localized TalkBack label.
 */
@Composable
internal fun SafetyBackButton(onClick: () -> Unit, tag: String) {
    IconButton(onClick = onClick, modifier = Modifier.testTag(tag)) {
        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.ui_previous_safe_page))
    }
}
