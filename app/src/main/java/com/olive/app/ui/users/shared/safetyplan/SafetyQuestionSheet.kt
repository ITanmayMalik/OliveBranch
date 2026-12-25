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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.safety.SafetyChecklistItem
import com.olive.app.ui.shared.AccessibleMessage
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveIconBadge
import com.olive.app.ui.shared.OliveIconButton
import com.olive.app.ui.shared.OliveOutlinedIconButton
import com.olive.app.ui.shared.OlivePill
import com.olive.app.ui.shared.OliveSheet
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.keepVisibleWhileTyping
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
                LaunchedEffect(Unit) { fade.animateTo(1f, if (motion) tween(180) else snap()) }
                Column(
                    Modifier.weight(1f).fillMaxWidth().graphicsLayer { alpha = fade.value }
                        .verticalScroll(rememberScrollState()),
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

/** Quick Exit for a question sheet. Its own pill, so the page's Quick Exit tag stays unique. */
@Composable
private fun SheetQuickExit(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = OlivePill,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier.heightIn(min = 48.dp).testTag("safety_question_quick_exit"),
    ) {
        Row(
            Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            Icon(Icons.AutoMirrored.Outlined.ExitToApp, null, Modifier.size(22.dp))
            Text(stringResource(R.string.quick_exit), style = MaterialTheme.typography.labelLarge)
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
 * @param suggestions Existing prompts for this section that can be added with one tap.
 * @param onText Called with the new text of [item].
 * @param onMove Called with the ID of the answer to show next.
 * @param onDone Called when the user saves or closes the sheet.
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
) {
    val index = items.indexOfFirst { it.id == item.id }
    val previous = items.getOrNull(index - 1)
    val next = items.getOrNull(index + 1)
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
        val offered = suggestions.filter { it.trim() !in used && it !in item.text }.take(MAX_SUGGESTIONS)
        if (offered.isNotEmpty()) {
            Text(
                stringResource(R.string.plan4_suggestions),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() },
            )
            offered.forEach { suggestion ->
                Surface(
                    onClick = {
                        // Starter prompts are replaced. The user's own words are always kept.
                        val replace = item.text.isBlank() || item.text.trim() in suggestions
                        onText(if (replace) suggestion else item.text.trimEnd() + "\n" + suggestion)
                    },
                    shape = MaterialTheme.shapes.large,
                    color = ElevatedPaper,
                    contentColor = Ink,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Row(
                        Modifier.padding(horizontal = OliveSpace.md, vertical = OliveSpace.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    ) {
                        Icon(Icons.Outlined.Add, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(suggestion, style = MaterialTheme.typography.bodyMedium)
                    }
                }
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
