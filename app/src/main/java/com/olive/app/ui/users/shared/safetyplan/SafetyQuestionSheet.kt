// Large question sheets and short help lines used by the safety plan and its questionnaire.
package com.olive.app.ui.users.shared.safetyplan

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.olive.app.R
import com.olive.app.data.safety.SafetyChecklistItem
import com.olive.app.ui.shared.AccessibleMessage
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveIconBadge
import com.olive.app.ui.shared.OliveIconButton
import com.olive.app.ui.shared.OliveOutlinedIconButton
import com.olive.app.ui.shared.OlivePill
import com.olive.app.ui.shared.OliveSheet
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.keepVisibleWhileTyping
import com.olive.app.ui.shared.oliveScrollbar
import com.olive.app.ui.shared.oliveTextFieldColors
import com.olive.app.ui.shared.rememberEntryFocus
import com.olive.app.ui.users.shared.navigation.LocalQuickExit

private const val MAX_SUGGESTIONS = 6

/**
 * Near full-screen sheet for one question. Only the middle scrolls, so Save stays above the keyboard.
 *
 * @param label Small name of the group the question belongs to.
 * @param question Question shown as the sheet title.
 * @param step One-based position of the question.
 * @param total Number of questions in the group.
 * @param onDismiss Called when the user closes the sheet without pressing Save.
 * @param onPrevious Opens the question before this one, or null on the first.
 * @param onNext Opens the question after this one, or null on the last.
 */
@Composable
internal fun SafetyQuestionSheet(
    label: String,
    question: String,
    step: Int,
    total: Int,
    icon: ImageVector,
    tint: Color,
    saveLabel: String,
    saveTag: String,
    onDismiss: () -> Unit,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    onSave: () -> Unit,
    enabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    // The sheet covers the page's own Quick Exit, so it carries one too.
    val quickExit = LocalQuickExit.current
    OliveSheet(onDismiss = onDismiss) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(.94f).imePadding().testTag("safety_question_sheet")
                .semantics { paneTitle = question },
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
            ) {
                OliveIconBadge(icon, tint, 42.dp)
                Column(Modifier.weight(1f).padding(start = OliveSpace.sm)) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = Ink)
                    Text(
                        stringResource(R.string.plan4_step, step, total),
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                }
                OliveIconButton(onClick = onDismiss, modifier = Modifier.testTag("safety_question_close")) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.close))
                }
            }
            key(step) {
                val fade = remember { Animatable(if (motion) 0f else 1f) }
                val questionScroll = rememberScrollState()
                LaunchedEffect(Unit) { fade.animateTo(1f, if (motion) tween(180) else snap()) }
                Column(
                    Modifier.weight(1f).fillMaxWidth().graphicsLayer { alpha = fade.value }
                        .oliveScrollbar(questionScroll)
                        .verticalScroll(questionScroll),
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
                ) {
                    Text(
                        question,
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                    content()
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                OliveOutlinedIconButton(
                    onClick = { onPrevious?.invoke() },
                    enabled = enabled && onPrevious != null,
                    modifier = Modifier.size(52.dp).testTag("safety_question_previous"),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.plan4_previous))
                }
                OliveButton(
                    onClick = onSave,
                    enabled = enabled,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag(saveTag),
                ) { Text(saveLabel) }
                OliveOutlinedIconButton(
                    onClick = { onNext?.invoke() },
                    enabled = enabled && onNext != null,
                    modifier = Modifier.size(52.dp).testTag("safety_question_next"),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowForward, stringResource(R.string.plan4_next))
                }
            }
            // Quick Exit sits on its own row at the bottom end, so it never covers Save or the answer field.
            if (quickExit != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                SheetQuickExit(onClick = quickExit)
            }
        }
    }
}

/** Compact Quick Exit for a question sheet. Keeps a 48dp touch area and its own unique tag. */
@Composable
private fun SheetQuickExit(onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("safety_question_quick_exit"),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = OlivePill,
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ) {
            Row(
                Modifier.padding(horizontal = OliveSpace.md, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.AutoMirrored.Outlined.ExitToApp, null, Modifier.size(18.dp))
                Text(stringResource(R.string.quick_exit), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/**
 * Edits one checklist answer. Text goes to the plan as it is typed, so closing the sheet never loses it.
 *
 * @param section Section name shown above the question.
 * @param items Every answer in the section, in order.
 * @param item Answer being edited.
 * @param full Whether the last change was refused because the section has no room left.
 * @param suggestions Existing prompts for this section that can be added, edited, or removed.
 * @param onText Called with the new text of [item].
 * @param onMove Called with the ID of the answer to show next.
 * @param onDone Called when the user saves or closes the sheet.
 * @param onEditSuggestion Optional callback persisting an edited suggestion for this section.
 * @param onRemoveSuggestion Optional callback persisting a removed suggestion for this section.
 */
@Composable
internal fun SafetyAnswerSheet(
    section: String,
    question: String,
    icon: ImageVector,
    tint: Color,
    items: List<SafetyChecklistItem>,
    item: SafetyChecklistItem,
    full: Boolean,
    suggestions: List<String>,
    onText: (String) -> Unit,
    onMove: (String) -> Unit,
    onDone: () -> Unit,
    onEditSuggestion: ((String, String) -> Unit)? = null,
    onRemoveSuggestion: ((String) -> Unit)? = null,
) {
    val index = items.indexOfFirst { it.id == item.id }
    val previous = items.getOrNull(index - 1)
    val next = items.getOrNull(index + 1)
    var localRemoved by remember(section) { mutableStateOf(emptySet<String>()) }
    var localEdited by remember(section) { mutableStateOf(emptyMap<String, String>()) }
    var editingTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var editingDraft by remember { mutableStateOf("") }
    SafetyQuestionSheet(
        label = section,
        question = question,
        step = index + 1,
        total = items.size,
        icon = icon,
        tint = tint,
        saveLabel = stringResource(R.string.save),
        saveTag = "safety_answer_save",
        onDismiss = onDone,
        onPrevious = previous?.let { { onMove(it.id) } },
        onNext = next?.let { { onMove(it.id) } },
        onSave = onDone,
    ) {
        // A new answer is ready to type into. An existing one opens without the keyboard, so it can be read first.
        val startsBlank = remember { item.text.isBlank() }
        val focus = rememberEntryFocus(item.id, ready = startsBlank)
        OutlinedTextField(
            value = item.text,
            onValueChange = onText,
            label = { Text(stringResource(R.string.plan4_answer)) },
            textStyle = MaterialTheme.typography.bodyLarge,
            minLines = 6,
            shape = MaterialTheme.shapes.medium,
            colors = oliveTextFieldColors(),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth().padding(top = OliveSpace.xs).focusRequester(focus)
                .testTag("safety_answer").keepVisibleWhileTyping(),
        )
        if (full) AccessibleMessage(
            stringResource(R.string.safety_checklist_full),
            color = MaterialTheme.colorScheme.error,
        )
        val used = items.mapTo(mutableSetOf()) { it.text.trim() }
        val activeEntries = suggestions
            .filterNot { it in localRemoved }
            .map { original -> original to (localEdited[original] ?: original) }
            .filter { (_, display) -> display.isNotBlank() && display.trim() !in used && display !in item.text }
            .distinctBy { it.second }
            .take(MAX_SUGGESTIONS)
        val allSuggestionTexts = suggestions.toSet() + localEdited.values
        if (activeEntries.isNotEmpty()) {
            Text(
                stringResource(R.string.plan4_suggestions),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() },
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                activeEntries.forEachIndexed { suggestionIndex, (original, display) ->
                    SafetySuggestionChip(
                        text = display,
                        index = suggestionIndex,
                        onApply = {
                            // Starter prompts are replaced. The user's own words are always kept.
                            val replace = item.text.isBlank() || item.text.trim() in allSuggestionTexts
                            onText(if (replace) display else item.text.trimEnd() + "\n" + display)
                        },
                        onEdit = {
                            editingTarget = original to display
                            editingDraft = display
                        },
                        onRemove = {
                            localRemoved = localRemoved + original
                            onRemoveSuggestion?.invoke(original)
                        },
                    )
                }
            }
        }
    }
    editingTarget?.let { (original, _) ->
        AlertDialog(
            onDismissRequest = { editingTarget = null },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text(stringResource(R.string.list_homeplan_edit_suggestion_title)) },
            text = {
                OutlinedTextField(
                    value = editingDraft,
                    onValueChange = { editingDraft = it.take(240) },
                    label = { Text(stringResource(R.string.list_homeplan_suggestion_field)) },
                    minLines = 2,
                    maxLines = 4,
                    colors = oliveTextFieldColors(),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth().testTag("safety_suggestion_edit_input"),
                )
            },
            confirmButton = {
                OliveButton(
                    onClick = {
                        val cleaned = editingDraft.trim()
                        if (cleaned.isEmpty()) {
                            localRemoved = localRemoved + original
                            onRemoveSuggestion?.invoke(original)
                        } else {
                            localEdited = localEdited + (original to cleaned)
                            onEditSuggestion?.invoke(original, cleaned)
                        }
                        editingTarget = null
                    },
                    modifier = Modifier.testTag("safety_suggestion_edit_save"),
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                OliveTextButton(onClick = { editingTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

/**
 * Compact suggestion pill with full 48dp touch targets for applying, editing (pencil), and removing.
 */
@Composable
private fun SafetySuggestionChip(
    text: String,
    index: Int,
    onApply: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    val editDescription = stringResource(R.string.list_homeplan_edit_suggestion, text)
    val removeDescription = stringResource(R.string.list_homeplan_remove_suggestion, text)
    val pillShape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().testTag("safety_suggestion_$index"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = onApply),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(
                Modifier
                    .clip(pillShape)
                    .background(ElevatedPaper)
                    .border(1.dp, OliveHairline, pillShape)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(Icons.Outlined.Add, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
                Text(text, style = MaterialTheme.typography.bodySmall, color = Ink)
            }
        }
        Box(
            Modifier
                .size(48.dp)
                .testTag("safety_suggestion_edit_$index")
                .clickable(role = Role.Button, onClick = onEdit)
                .semantics { contentDescription = editDescription },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(30.dp).clip(CircleShape).background(ElevatedPaper)
                    .border(1.dp, OliveHairline, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.Edit, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
        Box(
            Modifier
                .size(48.dp)
                .testTag("safety_suggestion_remove_$index")
                .clickable(role = Role.Button, onClick = onRemove)
                .semantics { contentDescription = removeDescription },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(30.dp).clip(CircleShape).background(ElevatedPaper)
                    .border(1.dp, OliveHairline, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(15.dp), tint = Muted)
            }
        }
    }
}

/** One short help line. Longer detail stays hidden until the user taps the info button. */
@Composable
internal fun SafetyHelpLine(text: String, detail: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    var open by remember { mutableStateOf(false) }
    val state = stringResource(if (open) R.string.support_expanded else R.string.support_collapsed)
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = Muted,
                modifier = Modifier.weight(1f),
            )
            OliveIconButton(
                onClick = { open = !open },
                modifier = Modifier.semantics { stateDescription = state },
            ) {
                Icon(Icons.Outlined.Info, stringResource(R.string.plan4_more_info), Modifier.size(24.dp), tint = Muted)
            }
        }
        AnimatedVisibility(
            visible = open,
            enter = if (motion) fadeIn(tween(150)) + expandVertically(tween(180)) else fadeIn(snap()),
            exit = if (motion) fadeOut(tween(120)) + shrinkVertically(tween(150)) else fadeOut(snap()),
        ) {
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
                modifier = Modifier.padding(bottom = OliveSpace.sm),
            )
        }
    }
}
