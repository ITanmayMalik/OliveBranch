// Safety plan tailoring questions, used in profile setup and when updating a plan.
package com.olive.app.ui.users.shared.onboarding

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.FamilyRestroom
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.olive.app.R
import com.olive.app.data.account.AbuseType
import com.olive.app.data.account.DependantNeed
import com.olive.app.data.account.FinancialSituation
import com.olive.app.data.account.ImmigrationStatus
import com.olive.app.data.account.SafetyCircumstance
import com.olive.app.data.account.SafetyPlanIntake
import com.olive.app.data.account.TransportSituation
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveIconBadge
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.WalkthroughInWindowDialog
import com.olive.app.ui.users.shared.safetyplan.SafetyHelpLine
import com.olive.app.ui.users.shared.safetyplan.SafetyQuestionSheet

/** One questionnaire page: short title, whether several answers fit, and optional detail for the info button. */
private enum class IntakeQuestion(
    val title: Int,
    val detail: Int,
    val multiple: Boolean,
    val icon: ImageVector,
    val tint: Color,
) {
    ABUSE(
        R.string.plan4_abuse, R.string.safety_intake_abuse_subtitle, true,
        Icons.Outlined.HealthAndSafety, OliveTileColor.Rose,
    ),
    IMMIGRATION(
        R.string.plan4_immigration, R.string.safety_intake_immigration_subtitle, false,
        Icons.Outlined.Public, OliveTileColor.Sky,
    ),
    DEPENDANTS(
        R.string.plan4_dependants, R.string.safety_intake_dependants_subtitle, true,
        Icons.Outlined.FamilyRestroom, OliveTileColor.Plum,
    ),
    MONEY(
        R.string.plan4_money, R.string.safety_intake_financial_subtitle, false,
        Icons.Outlined.AccountBalanceWallet, OliveTileColor.Leaf,
    ),
    TRANSPORT(
        R.string.safety_travel, R.string.safety_intake_transport_subtitle, false,
        Icons.Outlined.DirectionsCar, OliveTileColor.Teal,
    ),
    NEEDS(
        R.string.plan4_needs, R.string.safety_intake_circumstances_subtitle, true,
        Icons.Outlined.Description, OliveTileColor.Honey,
    ),
}

/**
 * Renders every tailoring question in one onboarding column.
 *
 * @param intake Current questionnaire answers.
 * @param enabled Whether the controls are interactive.
 * @param onChange Callback invoked whenever any selection changes.
 */
@Composable
internal fun SafetyPlanQuestionnaireForm(
    intake: SafetyPlanIntake,
    enabled: Boolean,
    onChange: (SafetyPlanIntake) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.xxl)) {
        Text(
            stringResource(R.string.plan4_intro),
            style = MaterialTheme.typography.bodyMedium,
            color = Muted,
        )
        IntakeQuestion.entries.forEach { question ->
            Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                ) {
                    OliveIconBadge(question.icon, question.tint, 42.dp)
                    Text(
                        stringResource(question.title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                }
                IntakeAnswers(question, intake, enabled, onChange)
            }
        }
    }
}

/** Short help line and the answers of one question. */
@Composable
private fun IntakeAnswers(
    question: IntakeQuestion,
    intake: SafetyPlanIntake,
    enabled: Boolean,
    onChange: (SafetyPlanIntake) -> Unit,
) {
    SafetyHelpLine(
        text = stringResource(if (question.multiple) R.string.plan4_pick_any else R.string.plan4_pick_one),
        detail = stringResource(question.detail),
    )
    FlowRow(
        modifier = Modifier.fillMaxWidth().then(if (question.multiple) Modifier else Modifier.selectableGroup()),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        when (question) {
            IntakeQuestion.ABUSE -> AbuseType.entries.forEach { option ->
                val checked = option in intake.abuseTypes
                IntakeOption(abuseTypeLabel(option), checked, true, enabled, "intake_abuse_${option.name}") {
                    onChange(intake.copy(abuseTypes = if (checked) intake.abuseTypes - option else intake.abuseTypes + option))
                }
            }
            IntakeQuestion.IMMIGRATION -> ImmigrationStatus.entries.forEach { option ->
                IntakeOption(
                    immigrationLabel(option), intake.immigrationStatus == option, false, enabled,
                    "intake_immigration_${option.name}",
                ) { onChange(intake.copy(immigrationStatus = option)) }
            }
            IntakeQuestion.DEPENDANTS -> DependantNeed.entries.forEach { option ->
                val checked = option in intake.dependants
                IntakeOption(dependantLabel(option), checked, true, enabled, "intake_dependant_${option.name}") {
                    onChange(intake.copy(dependants = if (checked) intake.dependants - option else intake.dependants + option))
                }
            }
            IntakeQuestion.MONEY -> FinancialSituation.entries.forEach { option ->
                IntakeOption(
                    financialLabel(option), intake.financialSituation == option, false, enabled,
                    "intake_financial_${option.name}",
                ) { onChange(intake.copy(financialSituation = option)) }
            }
            IntakeQuestion.TRANSPORT -> TransportSituation.entries.forEach { option ->
                IntakeOption(
                    transportLabel(option), intake.transportSituation == option, false, enabled,
                    "intake_transport_${option.name}",
                ) { onChange(intake.copy(transportSituation = option)) }
            }
            IntakeQuestion.NEEDS -> SafetyCircumstance.entries.forEach { option ->
                val checked = option in intake.circumstances
                IntakeOption(circumstanceLabel(option), checked, true, enabled, "intake_circumstance_${option.name}") {
                    onChange(
                        intake.copy(
                            circumstances = if (checked) intake.circumstances - option else intake.circumstances + option,
                        ),
                    )
                }
            }
        }
    }
}

/**
 * Opens the questionnaire as a large sheet with one question at a time, so an existing user can update the plan.
 *
 * @param initialIntake Existing saved questionnaire answers.
 * @param enabled Whether the controls are currently enabled.
 * @param onDismiss Callback invoked when the user closes without saving.
 * @param onSave Callback invoked with the updated completed [SafetyPlanIntake].
 * @param inWindow Whether the guided tour hosts the questionnaire inside the current window.
 */
@Composable
internal fun SafetyPlanQuestionnaireDialog(
    initialIntake: SafetyPlanIntake,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onSave: (SafetyPlanIntake) -> Unit,
    inWindow: Boolean = false,
) {
    var draft by remember(initialIntake) { mutableStateOf(initialIntake) }
    var page by remember { mutableIntStateOf(0) }
    var asking by remember { mutableStateOf(false) }
    val save = { onSave(draft.copy(completed = true)) }
    if (inWindow) {
        WalkthroughInWindowDialog(
            dialogTargetId = "safety_questionnaire_dialog",
            title = {
                Text(
                    stringResource(R.string.onboarding_safety_questionnaire),
                    modifier = Modifier.semantics { heading() },
                )
            },
            onDismiss = { if (enabled) onDismiss() },
            confirmButton = {
                Button(onClick = save, enabled = enabled, modifier = Modifier.testTag("safety_intake_dialog_save")) {
                    Text(stringResource(R.string.safety_intake_dialog_apply))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss, enabled = enabled) { Text(stringResource(R.string.cancel)) }
            },
            text = {
                Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
                    SafetyPlanQuestionnaireForm(draft, enabled) { draft = it }
                }
            },
        )
        return
    }
    // Closing with changed answers asks first, so a stray swipe or back press cannot lose them.
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text(stringResource(R.string.plan4_ask_title)) },
            confirmButton = {
                Button(onClick = save, enabled = enabled, modifier = Modifier.testTag("safety_intake_ask_save")) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss, modifier = Modifier.testTag("safety_intake_ask_discard")) {
                    Text(stringResource(R.string.plan4_discard))
                }
            },
        )
        return
    }
    val questions = IntakeQuestion.entries
    val question = questions[page]
    SafetyQuestionSheet(
        label = stringResource(R.string.onboarding_safety_questionnaire),
        question = stringResource(question.title),
        step = page + 1,
        total = questions.size,
        icon = question.icon,
        tint = question.tint,
        saveLabel = stringResource(R.string.save),
        saveTag = "safety_intake_dialog_save",
        onDismiss = {
            val changed = draft != initialIntake
            asking = changed
            if (!changed) onDismiss()
        },
        onPrevious = if (page > 0) ({ page -= 1 }) else null,
        onNext = if (page < questions.lastIndex) ({ page += 1 }) else null,
        onSave = save,
        enabled = enabled,
    ) { IntakeAnswers(question, draft, enabled) { draft = it } }
}

/**
 * One compact answer pill inside a 48dp touch area. Selected pills use the mint tint and a crisp border.
 *
 * @param label Text resource of the answer.
 * @param multiple Whether several answers of the question can be chosen together.
 */
@Composable
private fun IntakeOption(
    @StringRes label: Int,
    selected: Boolean,
    multiple: Boolean,
    enabled: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    val pillShape = RoundedCornerShape(16.dp)
    val fill = if (selected) OliveTint.Mint.soft else ElevatedPaper
    val stroke = if (selected) OliveTint.Mint.solid else OliveHairline
    val contentInk = if (selected) OliveTint.Mint.solid else Ink
    val choice = if (multiple) Modifier.toggleable(value = selected, enabled = enabled, role = Role.Checkbox, onValueChange = { onClick() })
    else Modifier.selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .then(choice)
            .testTag(tag),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            Modifier
                .clip(pillShape)
                .background(fill)
                .border(if (selected) 1.5.dp else 1.dp, stroke, pillShape)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                when {
                    multiple && selected -> Icons.Filled.CheckBox
                    multiple -> Icons.Outlined.CheckBoxOutlineBlank
                    selected -> Icons.Filled.CheckCircle
                    else -> Icons.Outlined.RadioButtonUnchecked
                },
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (selected) OliveTint.Mint.solid else Muted,
            )
            Text(
                stringResource(label),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = contentInk,
            )
        }
    }
}

/**
 * Maps an [AbuseType] option to its localized label resource ID.
 *
 * @param type The selected option or category.
 * @return String resource ID for the label of this abuse type.
 */
private fun abuseTypeLabel(type: AbuseType): Int = when (type) {
    AbuseType.PHYSICAL -> R.string.safety_intake_abuse_physical
    AbuseType.EMOTIONAL_OR_PSYCHOLOGICAL -> R.string.safety_intake_abuse_emotional
    AbuseType.FINANCIAL -> R.string.safety_intake_abuse_financial
    AbuseType.DIGITAL_OR_STALKING -> R.string.safety_intake_abuse_digital
    AbuseType.SEXUAL -> R.string.safety_intake_abuse_sexual
    AbuseType.CULTURAL_OR_IMMIGRATION -> R.string.safety_intake_abuse_cultural
}

/**
 * Maps an [ImmigrationStatus] option to its localized label resource ID.
 *
 * @param status The option representing the user's immigration status.
 * @return String resource ID for the label of this immigration status.
 */
private fun immigrationLabel(status: ImmigrationStatus): Int = when (status) {
    ImmigrationStatus.PREFER_NOT_TO_SAY -> R.string.safety_intake_prefer_not_to_say
    ImmigrationStatus.CITIZEN -> R.string.safety_intake_immigration_citizen
    ImmigrationStatus.PERMANENT_RESIDENT -> R.string.safety_intake_immigration_pr
    ImmigrationStatus.TEMPORARY_OR_SPONSORED -> R.string.safety_intake_immigration_temporary
    ImmigrationStatus.REFUGEE_OR_CLAIMANT -> R.string.safety_intake_immigration_refugee
    ImmigrationStatus.UNDOCUMENTED_OR_UNCERTAIN -> R.string.safety_intake_immigration_uncertain
}

/**
 * Maps a [DependantNeed] option to its localized label resource ID.
 *
 * @param need The selected dependant-care need.
 * @return String resource ID for the label of this dependant need.
 */
private fun dependantLabel(need: DependantNeed): Int = when (need) {
    DependantNeed.CHILDREN -> R.string.safety_intake_dependant_children
    DependantNeed.ELDER_OR_ADULT_DEPENDANT -> R.string.safety_intake_dependant_adult
    DependantNeed.PETS -> R.string.safety_intake_dependant_pets
}

/**
 * Maps a [FinancialSituation] option to its localized label resource ID.
 *
 * @param situation The recorded situation described by the user.
 * @return String resource ID for the label of this financial situation.
 */
private fun financialLabel(situation: FinancialSituation): Int = when (situation) {
    FinancialSituation.PREFER_NOT_TO_SAY -> R.string.safety_intake_prefer_not_to_say
    FinancialSituation.INDEPENDENT -> R.string.safety_intake_financial_independent
    FinancialSituation.SHARED_OR_MONITORED -> R.string.safety_intake_financial_shared
    FinancialSituation.NO_INDEPENDENT_ACCESS -> R.string.safety_intake_financial_none
}

/**
 * Maps a [TransportSituation] option to its localized label resource ID.
 *
 * @param situation The recorded situation described by the user.
 * @return String resource ID for the label of this transport situation.
 */
private fun transportLabel(situation: TransportSituation): Int = when (situation) {
    TransportSituation.PREFER_NOT_TO_SAY -> R.string.safety_intake_prefer_not_to_say
    TransportSituation.OWN_VEHICLE -> R.string.safety_intake_transport_vehicle
    TransportSituation.PUBLIC_TRANSIT -> R.string.safety_intake_transport_transit
    TransportSituation.NEEDS_RIDE_SUPPORT -> R.string.safety_intake_transport_ride_support
}

/**
 * Maps a [SafetyCircumstance] option to its localized label resource ID.
 *
 * @param circumstance The selected safety circumstance.
 * @return String resource ID for the label of this safety circumstance.
 */
private fun circumstanceLabel(circumstance: SafetyCircumstance): Int = when (circumstance) {
    SafetyCircumstance.LEGAL_OR_COURT_ORDERS -> R.string.safety_intake_circumstance_legal
    SafetyCircumstance.MARRIAGE_OR_PARENTING -> R.string.safety_intake_circumstance_marriage
    SafetyCircumstance.PRESCRIPTIONS_OR_MEDICAL -> R.string.safety_intake_circumstance_medical
    SafetyCircumstance.SHARED_LEASE_OR_MORTGAGE -> R.string.safety_intake_circumstance_housing
}
