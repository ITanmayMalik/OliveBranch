// Checklists kept as plain "[ ] item" lines inside the note body, drawn as real checkboxes.
package com.olive.app.ui.users.user.notes

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import com.olive.app.ui.shared.isMotionEnabled
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.keepVisibleWhileTyping
import com.olive.app.ui.shared.oliveTextFieldColors
import com.olive.app.ui.shared.requestFocusSafely

internal const val NOTE_BODY_LIMIT = 10_000
private const val OPEN_BOX = "[ ] "
private const val DONE_BOX = "[x] "

/** One run of ordinary text, or one checklist line. */
internal sealed interface NoteBlock {
    data class Words(val text: String) : NoteBlock
    data class Check(val text: String, val done: Boolean, val doneBox: String = DONE_BOX) : NoteBlock
}

private fun checkLine(line: String): NoteBlock.Check? = when {
    line.startsWith(OPEN_BOX) -> NoteBlock.Check(line.drop(OPEN_BOX.length), done = false)
    line.startsWith(DONE_BOX, ignoreCase = true) -> NoteBlock.Check(line.drop(DONE_BOX.length), true, line.take(DONE_BOX.length))
    else -> null
}

/** Splits a body into checklist lines and the text between them. */
internal fun noteBlocks(body: String): List<NoteBlock> = buildList {
    val words = mutableListOf<String>()
    fun flush() {
        if (words.isNotEmpty()) add(NoteBlock.Words(words.joinToString("\n")))
        words.clear()
    }
    body.split('\n').forEach { line ->
        val check = checkLine(line)
        if (check == null) {
            words += line
        } else {
            flush()
            add(check)
        }
    }
    flush()
}

/** Writes blocks back to the plain text that is stored. */
internal fun noteBody(blocks: List<NoteBlock>): String = blocks.joinToString("\n") { block ->
    when (block) {
        is NoteBlock.Words -> block.text
        is NoteBlock.Check -> (if (block.done) block.doneBox else OPEN_BOX) + block.text
    }
}

internal fun hasChecklist(body: String): Boolean = body.split('\n').any { checkLine(it) != null }

/** Turns every written line into a checklist line. */
internal fun toChecklist(body: String): String {
    val lines = body.split('\n').filter(String::isNotBlank)
    if (lines.isEmpty()) return OPEN_BOX
    return lines.joinToString("\n") { if (checkLine(it) == null) OPEN_BOX + it else it }
}

/** Removes the checkboxes and keeps the words. */
internal fun withoutCheckboxes(body: String): String = body.split('\n').joinToString("\n") { checkLine(it)?.text ?: it }

/** Drops checklist lines that were never filled in, so an untouched checklist still counts as empty. */
internal fun withoutBlankChecks(body: String): String =
    body.split('\n').filterNot { checkLine(it)?.text?.isBlank() == true }.joinToString("\n")

/** Drops only the empty rows left at the end of a list. Blank rows inside a note are kept as written. */
internal fun withoutTrailingBlankChecks(body: String): String =
    body.split('\n').dropLastWhile { checkLine(it)?.text?.isBlank() == true }.joinToString("\n")

/** Body text on a note card. */
@Composable
internal fun NoteBodyPreview(body: String, maxLines: Int, modifier: Modifier = Modifier) {
    val blocks = remember(body) { noteBlocks(body) }
    if (blocks.none { it is NoteBlock.Check }) {
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = Ink,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier.fillMaxWidth(),
        )
        return
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.take(maxLines).forEach { block ->
            when (block) {
                is NoteBlock.Words -> if (block.text.isNotBlank()) Text(
                    block.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Ink,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                is NoteBlock.Check -> Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    // Spoken as text so the card's words are still read.
                    val state = stringResource(
                        if (block.done) R.string.notes_keep_checked else R.string.notes_keep_unchecked,
                    )
                    Icon(
                        if (block.done) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                        null,
                        tint = if (block.done) MaterialTheme.colorScheme.primary else Muted,
                        modifier = Modifier.size(24.dp).semantics { text = AnnotatedString(state) },
                    )
                    Text(
                        block.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (block.done) Muted else Ink,
                        textDecoration = if (block.done) TextDecoration.LineThrough else null,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        val hidden = blocks.size - maxLines
        if (hidden > 0) Text(
            pluralStringResource(R.plurals.notes_keep_more_items, hidden, hidden),
            style = MaterialTheme.typography.labelMedium,
            color = Muted,
        )
    }
}

/**
 * Editable checklist. Every change is written straight back to the plain-text body.
 *
 * @param focusLast Whether the person just made this checklist, so typing should continue in its last line.
 */
@Composable
internal fun NoteChecklistEditor(
    body: String,
    enabled: Boolean,
    focusLast: Boolean,
    onBodyChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val blocks = remember(body) { noteBlocks(body) }
    var focusAt by remember { mutableStateOf(if (focusLast) blocks.indexOfLast { it is NoteBlock.Check } else null) }

    /** Refuses a change that would not fit, because cutting the end off would lose a later line. */
    fun update(next: List<NoteBlock>, focus: Int? = null) {
        val text = noteBody(next)
        if (text.length > NOTE_BODY_LIMIT) return
        onBodyChange(text)
        focusAt = focus
    }

    fun replace(index: Int, with: List<NoteBlock>): List<NoteBlock> =
        blocks.take(index) + with + blocks.drop(index + 1)

    Column(
        modifier.fillMaxWidth().testTag("private_checklist"),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        blocks.forEachIndexed { index, block ->
            key(index) {
                val requester = remember { FocusRequester() }
                LaunchedEffect(focusAt) {
                    if (focusAt == index) {
                        withFrameNanos { }
                        requester.requestFocusSafely()
                        focusAt = null
                    }
                }
                when (block) {
                    is NoteBlock.Words -> OutlinedTextField(
                        value = block.text,
                        onValueChange = { update(replace(index, listOf(NoteBlock.Words(it)))) },
                        placeholder = { Text(stringResource(R.string.note)) },
                        textStyle = MaterialTheme.typography.bodyLarge,
                        shape = MaterialTheme.shapes.medium,
                        colors = oliveTextFieldColors(),
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth().focusRequester(requester).keepVisibleWhileTyping(),
                    )
                    is NoteBlock.Check -> ChecklistRow(
                        block = block,
                        enabled = enabled,
                        requester = requester,
                        onToggle = { update(replace(index, listOf(block.copy(done = it)))) },
                        onText = { typed ->
                            // Enter, or pasted lines, start new items below this one.
                            val parts = typed.split('\n')
                            val items = parts.mapIndexed { part, text ->
                                NoteBlock.Check(text, done = part == 0 && block.done)
                            }
                            update(replace(index, items), if (parts.size > 1) index + parts.lastIndex else null)
                        },
                        onRemove = { update(replace(index, emptyList())) },
                    )
                }
            }
        }
        TextButton(
            onClick = { update(blocks + NoteBlock.Check("", done = false), blocks.size) },
            enabled = enabled,
            modifier = Modifier.testTag("private_check_add"),
        ) {
            Icon(Icons.Outlined.Add, null)
            Spacer(Modifier.width(OliveSpace.sm))
            Text(stringResource(R.string.notes_keep_add_item))
        }
    }
}

@Composable
private fun ChecklistRow(
    block: NoteBlock.Check,
    enabled: Boolean,
    requester: FocusRequester,
    onToggle: (Boolean) -> Unit,
    onText: (String) -> Unit,
    onRemove: () -> Unit,
) {
    val itemLabel = stringResource(R.string.notes_keep_item)
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val pop = remember { Animatable(1f) }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
    ) {
        Checkbox(
            checked = block.done,
            onCheckedChange = { done ->
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggle(done)
                // The box jumps a little when ticked.
                if (motion) scope.launch {
                    pop.snapTo(if (done) 1.35f else .85f)
                    pop.animateTo(1f, spring(dampingRatio = .4f, stiffness = 500f))
                }
            },
            enabled = enabled,
            modifier = Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }.testTag("private_check_box")
                .semantics { contentDescription = block.text.ifBlank { itemLabel } },
        )
        OutlinedTextField(
            value = block.text,
            onValueChange = onText,
            placeholder = { Text(itemLabel) },
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                textDecoration = if (block.done) TextDecoration.LineThrough else null,
                color = if (block.done) Muted else Ink,
            ),
            shape = MaterialTheme.shapes.medium,
            colors = oliveTextFieldColors(),
            enabled = enabled,
            modifier = Modifier.weight(1f).focusRequester(requester).testTag("private_check_text").keepVisibleWhileTyping(),
        )
        IconButton(onClick = onRemove, enabled = enabled, modifier = Modifier.testTag("private_check_remove")) {
            Icon(Icons.Outlined.Close, stringResource(R.string.notes_keep_remove_item), tint = Muted)
        }
    }
}
