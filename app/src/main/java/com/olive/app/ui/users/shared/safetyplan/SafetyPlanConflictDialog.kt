// Asks the user which version of a safety plan field to keep after two devices changed it.
package com.olive.app.ui.users.shared.safetyplan

import android.content.Context
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.SafeContact
import com.olive.app.data.account.SafetyPlanIntake
import com.olive.app.data.messaging.Friend
import com.olive.app.data.safety.SAFETY_CHECKLIST_SECTIONS
import com.olive.app.data.safety.SafetyChecklistItem
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.data.safety.SafetyPlan
import com.olive.app.data.safety.mergeTailoredChecklistItems
import com.olive.app.data.safety.readSafetyChecklist
import com.olive.app.data.safety.readSafetyPlanContact
import com.olive.app.data.safety.safetyChecklistAttachments
import com.olive.app.data.safety.safetyChecklistConflictPreview
import com.olive.app.data.safety.safetyChecklistPreview
import com.olive.app.data.safety.safetyPlanContactItem
import com.olive.app.data.safety.safetyPlanDefaultsFromIntake
import com.olive.app.data.safety.safetyPlanManagedSectionPrompts
import com.olive.app.data.safety.safetyPlanSectionPrompts
import com.olive.app.data.safety.writeSafetyChecklist
import com.olive.app.ui.session.SessionSafetyPlans
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveOutlinedCard as OutlinedCard
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.users.shared.navigation.*
import java.util.UUID
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role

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
    AlertDialog(
        onDismissRequest = {},
        // A sun block with white choices, like the rest of the plan.
        containerColor = OliveTint.Sun.soft,
        shape = oliveBlockShape(),
        title = { Text(stringResource(R.string.safety_conflicts_title)) },
        text = {
            Column(
                Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(R.string.plan_conflict_help),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                )
                listOf(true to mine, false to incoming).forEach { (isMine, value) ->
                    // The whole version is one tap target so the choice is easy to make.
                    Surface(
                        Modifier.fillMaxWidth().selectable(
                            selected = keepMine == isMine,
                            role = Role.RadioButton,
                            onClick = { keepMine = isMine },
                        ),
                        shape = MaterialTheme.shapes.medium,
                        color = ElevatedPaper,
                        contentColor = Ink,
                        border = if (keepMine == isMine) androidx.compose.foundation.BorderStroke(
                            2.dp, MaterialTheme.colorScheme.primary,
                        ) else null,
                    ) {
                        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            RadioButton(selected = keepMine == isMine, onClick = null)
                            Column {
                                Text(
                                    stringResource(if (isMine) R.string.safety_your_change else R.string.safety_incoming_change),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                val conflicts = remember(mine, incoming, isMine) {
                                    safetyChecklistConflictPreview(mine, incoming, isMine)
                                }
                                if (conflicts == null) {
                                    Text(safetyChecklistPreview(value).ifBlank { stringResource(R.string.safety_empty_value) })
                                } else {
                                    conflicts.forEach { conflict ->
                                        Text(conflict.item, style = MaterialTheme.typography.labelLarge)
                                        Text("${safetyConflictPropertyLabel(conflict.property)}: ${safetyConflictValueLabel(conflict.value)}")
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
