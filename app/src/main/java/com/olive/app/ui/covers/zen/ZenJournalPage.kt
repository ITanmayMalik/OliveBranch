// The Journal page of the Zen cover: one question a day and the notes saved on this phone.
package com.olive.app.ui.covers.zen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Asks one small question and lists earlier answers. A draft stays in memory until it is saved.
 *
 * @param notes Saved notes, newest first.
 * @param onSave Saves the draft.
 * @param onDelete Deletes one note.
 * @param onRestore Puts a note that was just deleted back.
 */
@Composable
internal fun ZenJournalPage(
    today: LocalDate,
    notes: List<ZenNote>,
    active: Boolean,
    onSave: (String) -> Unit,
    onDelete: (ZenNote) -> Unit,
    onRestore: (ZenNote) -> Unit,
) {
    val focus = LocalFocusManager.current
    var draft by remember { mutableStateOf("") }
    var turn by remember { mutableIntStateOf(0) }
    var removed by remember { mutableStateOf<ZenNote?>(null) }
    val prompt = zenPrompts[(zenReflectionIndex(today, zenPrompts.size) + turn) % zenPrompts.size]
    ZenPage("zen_journal") {
        ZenCard(Modifier.zenArrive(0), color = MaterialTheme.colorScheme.primaryContainer, padding = OliveSpace.xl) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    stringResource(prompt),
                    Modifier.weight(1f).testTag("zen_journal_prompt").semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                IconButton({ turn++ }, Modifier.size(48.dp).testTag("zen_journal_shuffle"), active) {
                    Icon(Icons.Outlined.Shuffle, stringResource(R.string.zen_prompt_other), Modifier.size(24.dp))
                }
            }
            OutlinedTextField(
                draft,
                { draft = it.take(ZEN_NOTE_LENGTH) },
                enabled = active,
                placeholder = { Text(stringResource(R.string.zen_journal_hint)) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                minLines = 4,
                textStyle = MaterialTheme.typography.bodyLarge,
                shape = ZenPetalSmall,
                modifier = Modifier.fillMaxWidth().testTag("zen_journal_field").keepVisibleWhileTyping(),
                colors = zenFieldColors(),
            )
            ZenButton(
                text = stringResource(R.string.zen_journal_save),
                onClick = {
                    onSave(draft)
                    draft = ""
                    removed = null
                    focus.clearFocus()
                },
                modifier = Modifier.align(Alignment.End).testTag("zen_journal_save"),
                enabled = active && draft.isNotBlank(),
            )
        }
        Column(Modifier.zenArrive(1), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            ZenHeading(stringResource(R.string.zen_journal_notes))
            removed?.let { note ->
                Row(
                    Modifier.fillMaxWidth().clip(ZenPetalSmall).background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = OliveSpace.lg).semantics { liveRegion = LiveRegionMode.Polite },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.zen_journal_deleted),
                        Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OliveTextButton(
                        onClick = {
                            onRestore(note)
                            removed = null
                        },
                        enabled = active,
                        modifier = Modifier.testTag("zen_journal_undo"),
                    ) { Text(stringResource(R.string.zen_journal_undo)) }
                }
            }
            if (notes.isEmpty()) Text(
                stringResource(R.string.zen_journal_empty),
                Modifier.testTag("zen_journal_empty"),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            notes.forEach { note ->
                ZenNoteRow(note, active) {
                    onDelete(note)
                    removed = note
                }
            }
        }
    }
}

/** One note as a soft card, with its date on a small tile like a page from a diary. */
@Composable
private fun ZenNoteRow(note: ZenNote, active: Boolean, onDelete: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val locale = LocalConfiguration.current.locales[0]
    val date = remember(note.id) { Instant.ofEpochMilli(note.id).atZone(ZoneId.systemDefault()).toLocalDate() }
    Row(
        Modifier.fillMaxWidth().clip(ZenPetalSmall).background(colors.surfaceContainer)
            .testTag("zen_journal_note").padding(OliveSpace.lg),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.widthIn(min = 52.dp).clip(ZenPetalSmall).background(colors.primaryContainer)
                .padding(vertical = OliveSpace.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                DateTimeFormatter.ofPattern("d", locale).format(date),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = colors.onPrimaryContainer,
            )
            Text(
                DateTimeFormatter.ofPattern("MMM", locale).format(date),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onPrimaryContainer,
            )
        }
        Text(note.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        IconButton(onDelete, Modifier.size(48.dp).testTag("zen_journal_delete"), active) {
            Icon(
                Icons.Outlined.DeleteOutline, stringResource(R.string.zen_journal_delete), Modifier.size(24.dp),
                tint = colors.onSurfaceVariant,
            )
        }
    }
}
