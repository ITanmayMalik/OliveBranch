// Asks the user which version of a safety plan field to keep after two devices changed it.
package com.olive.app.ui.users.shared.safetyplan

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.safety.safetyChecklistConflictPreview
import com.olive.app.data.safety.safetyChecklistPreview
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveLevel
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.oliveBlockShape
import com.olive.app.ui.shared.oliveLayer
import com.olive.app.ui.shared.olivePress
import com.olive.app.ui.shared.rememberOliveInteraction
import com.olive.app.ui.shared.rememberOliveMotion

/**
 * Resolves the localized display label for a safety plan conflict field name.
 *
 * @param property Internal conflict property key (e.g. `"Step"`, `"Completion"`).
 * @return Localized field label shown in the conflict dialog.
 */
@Composable
private fun safetyConflictPropertyLabel(property: String) = stringResource(
    when (property) {
        "Step" -> R.string.safety_conflict_step
        "Completion" -> R.string.safety_conflict_completion
        "Attachments" -> R.string.safety_conflict_attachments
        "Excluded attachments" -> R.string.safety_conflict_excluded_attachments
        else -> R.string.safety_conflict_text
    },
)

/**
 * Composes the safety conflict value label UI element.
 */
@Composable
private fun safetyConflictValueLabel(value: String): String {
    val resource = when (value) {
        "Present" -> R.string.safety_conflict_present
        "Removed" -> R.string.safety_conflict_removed
        "Complete" -> R.string.safety_conflict_complete
        "Not complete" -> R.string.safety_conflict_not_complete
        "Changed" -> R.string.safety_conflict_changed
        else -> return value
    }
    return stringResource(resource)
}

/**
 * Displays the safety conflict dialog overlay.
 *
 * @param key Identifier of the safety plan field in conflict.
 * @param enabled Whether the conflict resolution choices are enabled.
 * @param resolve Called with the user's choice when the conflict is resolved.
 */
@Composable
internal fun SafetyConflictDialog(key: String, mine: String, incoming: String, enabled: Boolean, resolve: (Boolean) -> Unit) {
    var keepMine by remember(key, mine, incoming) { mutableStateOf(false) }
    val motion = rememberOliveMotion()
    val scheme = MaterialTheme.colorScheme
    val choiceShape = MaterialTheme.shapes.large
    AlertDialog(
        onDismissRequest = {},
        // A sun block with white choices, like the rest of the plan.
        containerColor = OliveTint.Gold.soft,
        titleContentColor = Ink,
        textContentColor = Ink,
        shape = oliveBlockShape(),
        title = {
            Text(
                stringResource(R.string.safety_conflicts_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
        },
        text = {
            Column(
                Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                Text(
                    stringResource(R.string.plan_conflict_help),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Ink,
                )
                listOf(true to mine, false to incoming).forEach { (isMine, value) ->
                    val selected = keepMine == isMine
                    val source = rememberOliveInteraction()
                    val fill by animateColorAsState(
                        if (selected) scheme.primary.copy(alpha = .08f).compositeOver(ElevatedPaper) else ElevatedPaper,
                        if (motion) tween(180) else snap(),
                        label = "Conflict choice fill",
                    )
                    // The whole version is one tap target so the choice is easy to make.
                    Surface(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .olivePress(source, enabled)
                            .oliveLayer(OliveLevel.Group, choiceShape, rim = !selected)
                            .selectable(
                                selected = selected,
                                enabled = enabled,
                                interactionSource = source,
                                indication = null,
                                role = Role.RadioButton,
                                onClick = { keepMine = isMine },
                            ),
                        shape = choiceShape,
                        color = fill,
                        contentColor = Ink,
                        border = if (selected) BorderStroke(2.dp, scheme.primary) else null,
                    ) {
                        Row(
                            Modifier.padding(OliveSpace.md),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = null,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                                Text(
                                    stringResource(if (isMine) R.string.safety_your_change else R.string.safety_incoming_change),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                val conflicts = remember(mine, incoming, isMine) {
                                    safetyChecklistConflictPreview(mine, incoming, isMine)
                                }
                                if (conflicts == null) {
                                    Text(
                                        safetyChecklistPreview(value).ifBlank { stringResource(R.string.safety_empty_value) },
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                } else {
                                    conflicts.forEach { conflict ->
                                        Text(conflict.item, style = MaterialTheme.typography.labelLarge)
                                        Text(
                                            "${safetyConflictPropertyLabel(conflict.property)}: ${safetyConflictValueLabel(conflict.value)}",
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { resolve(keepMine) }, enabled = enabled) {
                Text(stringResource(if (keepMine) R.string.safety_keep_mine else R.string.safety_use_synced))
            }
        },
    )
}
