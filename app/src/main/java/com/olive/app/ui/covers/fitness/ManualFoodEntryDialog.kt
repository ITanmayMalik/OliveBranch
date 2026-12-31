// Manual food entry and the label reader: a full-height page for typing a food, or filling it in from a label photo.
package com.olive.app.ui.covers.fitness

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.olive.app.R
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LoadingSkeleton
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.SkeletonLayout
import com.olive.app.ui.shared.oliveErrorShake
import com.olive.app.ui.shared.rememberFieldErrorShakeTrigger
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.CancellationException

/** Key for the serving field in the set of fields that a label photo filled in. */
private const val MANUAL_SERVING_KEY = "serving"

/** The dark camera panel of the label reader. It stays dark in both themes, like a camera view. */
private val LabelCameraFill = Color(0xFF17241C)

/** Text on the dark camera panel. */
private val LabelCameraInk = Color(0xFFEAF4EC)

/**
 * A full-height page for entering a food by hand. The top is the label reader: a camera panel that fills the
 * fields from a photo, and each value it filled says so. The main button stays above the keyboard.
 * Validation and the error shake are unchanged.
 *
 * @param onDismiss Runs when the page is closed.
 * @param onContinue Called with the finished food so the user can choose a portion.
 * @param initialFood Food to edit, or null to start empty.
 */
@Composable
internal fun ManualFoodEntryDialog(onDismiss: () -> Unit, onContinue: (NutritionFood) -> Unit, initialFood: NutritionFood? = null) {
    val draftSaver = remember {
        listSaver<ManualNutritionDraft, String>(
            save = { listOf(it.name, it.serving) + LabelNutrient.entries.map { field -> it.nutrients[field].orEmpty() } },
            restore = { values -> ManualNutritionDraft(values[0], values[1], LabelNutrient.entries.associateWith { values.getOrNull(it.ordinal + 2).orEmpty() }) },
        )
    }
    val filledSaver = remember { listSaver<Set<String>, String>(save = { it.toList() }, restore = { it.toSet() }) }
    var draft by rememberSaveable(stateSaver = draftSaver) { mutableStateOf(initialFood?.let(::manualDraftFromFood) ?: ManualNutritionDraft()) }
    var extras by rememberSaveable { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var scanMessage by remember { mutableStateOf<Int?>(null) }
    // The fields a label photo filled in, so each one can say so until the user changes the page.
    var filled by rememberSaveable(stateSaver = filledSaver) { mutableStateOf(emptySet<String>()) }
    // Empty labels stay visually lighter than entered values. The outline marks missing inputs once the user tries to continue.
    val hintColor = FitColors.subtle
    val fieldColors = OutlinedTextFieldDefaults.colors(
        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
        unfocusedLabelColor = hintColor,
        focusedLabelColor = hintColor,
        errorLabelColor = hintColor,
        unfocusedPlaceholderColor = hintColor,
        focusedPlaceholderColor = hintColor,
        errorPlaceholderColor = hintColor,
        disabledTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
        disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
        disabledBorderColor = MaterialTheme.colorScheme.outline,
        disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        disabledPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
        disabledSupportingTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val context = LocalContext.current
    val camera = rememberNutritionCamera(onPhoto = { bytes ->
        scanning = true
        try {
            val reading = parseNutritionLabel(readNutritionPhoto(context, bytes))
            val fresh = reading.nutrients.keys.filter { draft.nutrients[it].isNullOrBlank() }.map { it.name }
            val servingFresh = draft.serving.isBlank() && !reading.serving.isNullOrBlank()
            draft = draft.copy(serving = draft.serving.ifBlank { reading.serving.orEmpty() },
                nutrients = draft.nutrients + reading.nutrients.filterKeys { draft.nutrients[it].isNullOrBlank() })
            filled = filled + fresh + (if (servingFresh) listOf(MANUAL_SERVING_KEY) else emptyList())
            if (reading.nutrients.keys.any { !it.required }) extras = true
            scanMessage = if (reading.nutrients.isEmpty()) R.string.nutrition_scan_failed else R.string.nutrition_scan_review
        } finally { scanning = false }
    }, onError = { scanning = false; scanMessage = R.string.nutrition_scan_failed })
    val large = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    var manualShake by remember { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val checkCoverText = LocalCoverTextCheck.current
    val submit = {
        val food = draft.food()
        if (food == null) { manualShake += 1 }
        else if (!checking) {
            checking = true
            scope.launch {
                try {
                    // A food named with the private phrase opens private entry and is never saved or synced.
                    if (checkCoverText(food.name) || checkCoverText(food.servingDescription)) onDismiss() else onContinue(food)
                } finally { checking = false }
            }
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().testTag("manual_food_dialog"), color = FitColors.page, contentColor = FitColors.ink) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = FitSpace.sm, vertical = FitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, stringResource(R.string.close))
                    }
                    Text(
                        stringResource(R.string.nutrition_manual_short),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = FitColors.ink,
                        modifier = Modifier.weight(1f).padding(start = FitSpace.xs).semantics { heading() },
                    )
                }
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = FitSpace.lg),
                    verticalArrangement = Arrangement.spacedBy(FitSpace.md),
                ) {
                    LabelTile(scanning = scanning, filled = filled.size, onClick = camera)
                    if (scanning) LoadingSkeleton(SkeletonLayout.Form, rows = 2)
                    scanMessage?.let { OliveNotice(stringResource(it)) }
                    FitCard(padding = FitSpace.lg, spacing = FitSpace.md) {
                        Text(stringResource(R.string.fitfood_details), style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold, color = FitColors.subtle)
                        val nameShake = rememberFieldErrorShakeTrigger(if (draft.name.isBlank()) "name" else null, manualShake)
                        OutlinedTextField(draft.name, { draft = draft.copy(name = it.take(160)) },
                            label = { Text(stringResource(R.string.nutrition_food_name)) }, singleLine = true,
                            shape = FitShape.field, colors = fieldColors, isError = manualShake > 0 && draft.name.isBlank(),
                            enabled = !scanning, modifier = Modifier.fillMaxWidth().testTag("manual_food_name").oliveErrorShake(nameShake))
                        val servingShake = rememberFieldErrorShakeTrigger(if (draft.serving.isBlank()) "serving" else null, manualShake)
                        OutlinedTextField(draft.serving, { draft = draft.copy(serving = it.take(120)); filled = filled - MANUAL_SERVING_KEY },
                            label = { Text(stringResource(R.string.nutrition_serving_short)) },
                            placeholder = { Text("1 bar (40 g)") }, singleLine = true,
                            shape = FitShape.field, colors = fieldColors, isError = manualShake > 0 && draft.serving.isBlank(),
                            supportingText = fromLabelMarker(MANUAL_SERVING_KEY in filled),
                            enabled = !scanning, modifier = Modifier.fillMaxWidth().testTag("manual_food_serving").oliveErrorShake(servingShake))
                    }
                    FitCard(padding = FitSpace.lg, spacing = FitSpace.md) {
                        Text(stringResource(R.string.fitfood_nutrients), style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold, color = FitColors.subtle)
                        Text(stringResource(R.string.nutrition_label_short), style = MaterialTheme.typography.bodyMedium, color = FitColors.subtle)
                        val columns = if (large) 1 else 2
                        val fields = LabelNutrient.entries.filter { it.required || extras }
                        fields.chunked(columns).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
                                pair.forEach { field ->
                                    val value = draft.nutrients[field].orEmpty()
                                    val fieldInvalid = draft.amount(field) == null
                                    val fieldShake = rememberFieldErrorShakeTrigger(if (fieldInvalid) field.name else null, manualShake)
                                    OutlinedTextField(value, { draft = draft.copy(nutrients = draft.nutrients + (field to it.take(24))); filled = filled - field.name },
                                        label = { Text(stringResource(field.label), style = MaterialTheme.typography.bodySmall) },
                                        suffix = { Text(field.unit) }, singleLine = true, enabled = !scanning,
                                        shape = FitShape.field, colors = fieldColors, isError = fieldInvalid && (manualShake > 0 || value.isNotBlank()),
                                        supportingText = fromLabelMarker(field.name in filled),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        modifier = Modifier.weight(1f).testTag("manual_${field.name}").oliveErrorShake(fieldShake))
                                }
                                if (pair.size < columns) Spacer(Modifier.weight(1f))
                            }
                        }
                        TextButton(onClick = { extras = !extras }, enabled = !scanning) {
                            Text(stringResource(if (extras) R.string.nutrition_fewer_nutrients else R.string.nutrition_more_nutrients))
                        }
                    }
                }
                // The buttons sit below the scrolling part, so they are always in reach and clear the keyboard.
                Row(
                    Modifier.fillMaxWidth().padding(FitSpace.lg).imePadding().navigationBarsPadding(),
                    horizontalArrangement = Arrangement.spacedBy(FitSpace.sm),
                ) {
                    if (filled.isNotEmpty()) OutlinedButton(
                        onClick = camera, enabled = !scanning,
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                    ) { Text(stringResource(R.string.nutrition_scan_label)) }
                    FitButton(
                        onClick = submit,
                        enabled = !scanning,
                        modifier = Modifier.weight(1f).testTag("manual_food_continue"),
                    ) { Text(stringResource(R.string.nutrition_choose_portion)) }
                }
            }
        }
    }
}

/**
 * The label reader's camera panel: a dark rounded panel with green corner marks. Tapping it opens the camera.
 * Once values are filled in, it says how many and shows a check.
 *
 * @param scanning Whether a photo is being read; the panel is off meanwhile.
 * @param filled How many values the last photo filled in.
 * @param onClick Opens the camera.
 */
@Composable
private fun LabelTile(scanning: Boolean, filled: Int, onClick: () -> Unit) {
    val label = stringResource(R.string.nutrition_scan_label)
    val hint = if (filled > 0) stringResource(R.string.fitfood_label_filled, filled) else stringResource(R.string.fitfood_label_tile)
    val mark = FitTone.Leaf.vivid
    Box(
        Modifier.fillMaxWidth().height(200.dp).background(LabelCameraFill, RoundedCornerShape(24.dp))
            .clickable(enabled = !scanning, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val inset = 22.dp.toPx()
            val length = 28.dp.toPx()
            val width = 4.dp.toPx()
            val right = size.width - inset
            val bottom = size.height - inset
            fun bracket(x: Float, y: Float, dx: Float, dy: Float) {
                drawLine(mark, Offset(x, y), Offset(x + dx * length, y), width, StrokeCap.Round)
                drawLine(mark, Offset(x, y), Offset(x, y + dy * length), width, StrokeCap.Round)
            }
            bracket(inset, inset, 1f, 1f)
            bracket(right, inset, -1f, 1f)
            bracket(inset, bottom, 1f, -1f)
            bracket(right, bottom, -1f, -1f)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
            Box(Modifier.size(56.dp).background(FitTone.Leaf.fill, CircleShape), contentAlignment = Alignment.Center) {
                Icon(if (filled > 0) Icons.Outlined.Check else Icons.Outlined.PhotoCamera, null, Modifier.size(28.dp), tint = FitTone.Leaf.onFill)
            }
            Text(hint, Modifier.padding(horizontal = 56.dp), style = MaterialTheme.typography.bodyMedium, color = LabelCameraInk, textAlign = TextAlign.Center)
        }
    }
}

/**
 * The small note under a field that a label photo filled in, or nothing when the user typed it.
 *
 * @param shown Whether the field came from the label.
 */
@Composable
private fun fromLabelMarker(shown: Boolean): (@Composable () -> Unit)? {
    if (!shown) return null
    val note = stringResource(R.string.fitfood_from_label)
    return { Text(note, color = FitTone.Leaf.solid) }
}



internal enum class LabelNutrient(val label: Int, val unit: String, val required: Boolean = false) {
    CALORIES(R.string.calories, "kcal", true),
    PROTEIN(R.string.protein, "g", true),
    CARBS(R.string.carbohydrates, "g", true),
    FAT(R.string.fat, "g", true),
    SATURATED_FAT(R.string.saturated_fat, "g"),
    TRANS_FAT(R.string.trans_fat, "g"),
    FIBER(R.string.fiber, "g"),
    SUGAR(R.string.sugar, "g"),
    SODIUM(R.string.sodium, "mg"),
    CHOLESTEROL(R.string.cholesterol, "mg"),
    POTASSIUM(R.string.potassium, "mg"),
}

internal data class ManualNutritionDraft(
    val name: String = "",
    val serving: String = "",
    val nutrients: Map<LabelNutrient, String> = emptyMap(),
) {
    /**
     * Parses the entered nutrient amount, treating a blank optional field as zero.
     *
     * @return The computed amount number, or `null` if unavailable.
     */
    fun amount(field: LabelNutrient): Float? {
        val raw = nutrients[field].orEmpty().trim()
        if (raw.isEmpty()) return if (field.required) null else 0f
        if (!Regex("""(?:[0-9]+(?:[.,][0-9]*)?|[.,][0-9]+)""").matches(raw)) return null
        return raw.replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() && it in 0f..1_000_000f }
    }

    val valid: Boolean get() = name.isNotBlank() && serving.isNotBlank() &&
        LabelNutrient.entries.all { amount(it) != null }

    /**
     * Returns the food.
     */
    fun food(): NutritionFood? {
        if (!valid) return null
        return NutritionFood(
            id = "manual:${UUID.randomUUID()}", name = name.trim(), brand = "",
            servingDescription = serving.trim(), source = FoodDataSource.MANUAL,
            calories = amount(LabelNutrient.CALORIES)!!,
            proteinGrams = amount(LabelNutrient.PROTEIN)!!,
            carbohydrateGrams = amount(LabelNutrient.CARBS)!!,
            fatGrams = amount(LabelNutrient.FAT)!!,
            saturatedFatGrams = amount(LabelNutrient.SATURATED_FAT)!!,
            transFatGrams = amount(LabelNutrient.TRANS_FAT)!!,
            fiberGrams = amount(LabelNutrient.FIBER)!!,
            sugarGrams = amount(LabelNutrient.SUGAR)!!,
            sodiumMilligrams = amount(LabelNutrient.SODIUM)!!,
            cholesterolMilligrams = amount(LabelNutrient.CHOLESTEROL)!!,
            potassiumMilligrams = amount(LabelNutrient.POTASSIUM)!!,
        )
    }
}

internal data class NutritionLabelReading(
    val serving: String?,
    val nutrients: Map<LabelNutrient, String>,
)

/**
 * OCR only proposes values. Missing fields remain blank for the user to check against the label.
 *
 * @param text OCR text to parse into the form fields.
 */
internal fun parseNutritionLabel(text: String): NutritionLabelReading {
    val lines = text.take(30_000).lines().map(String::trim).filter(String::isNotEmpty)
    val labels = mapOf(
        LabelNutrient.CALORIES to "(?:calories|energy|énergie)",
        LabelNutrient.PROTEIN to "(?:protein|protéines?)",
        LabelNutrient.CARBS to "(?:(?:total )?carbohydrates?|glucides)",
        LabelNutrient.FAT to "(?:(?:total )?fat|lipides)",
        LabelNutrient.SATURATED_FAT to "(?:saturated(?: fat)?|saturés?)",
        LabelNutrient.TRANS_FAT to "(?:trans(?: fat)?)",
        LabelNutrient.FIBER to "(?:(?:dietary )?fib(?:er|re)|fibres)",
        LabelNutrient.SUGAR to "(?:(?:total )?sugars?|sucres)",
        LabelNutrient.SODIUM to "sodium",
        LabelNutrient.CHOLESTEROL to "(?:cholesterol|cholestérol)",
        LabelNutrient.POTASSIUM to "potassium",
    )
    val values = mutableMapOf<LabelNutrient, String>()
    for ((field, label) in labels) {
        val index = lines.indexOfFirst { Regex("""^$label\b""", RegexOption.IGNORE_CASE).containsMatchIn(it) }
        if (index < 0) continue
        val line = lines[index]
        val remainder = line.replaceFirst(Regex("""^$label\b""", RegexOption.IGNORE_CASE), "")
        // A following line is used only when it starts with a value, never another nutrient label.
        val next = lines.getOrNull(index + 1).orEmpty().takeIf {
            Regex("""^[0-9]""").containsMatchIn(it)
        }.orEmpty()
        val candidate = if (remainder.any(Char::isDigit)) remainder else next
        val number = if (field == LabelNutrient.CALORIES) {
            // Prefer kcal explicitly. Never interpret kJ as kcal or a daily-value percentage as energy.
            Regex("""(?<![0-9.,-])([0-9]+(?:[.,][0-9]+)?)\s*kcal""", RegexOption.IGNORE_CASE)
                .find(candidate)?.groupValues?.get(1)
                ?: Regex("""^\s*[:/]?\s*([0-9]+(?:[.,][0-9]+)?)(?![0-9.,])\s*(?:$|cal\b)""", RegexOption.IGNORE_CASE)
                    .find(candidate)?.groupValues?.get(1)
        } else {
            Regex("""(?<![0-9.,-])([0-9]+(?:[.,][0-9]+)?)\s*(mg|g)\b""", RegexOption.IGNORE_CASE)
                .find(candidate)?.let { match ->
                    val amount = match.groupValues[1].replace(',', '.').toFloatOrNull() ?: return@let null
                    val unit = match.groupValues[2].lowercase()
                    val converted = when {
                        field.unit == "mg" && unit == "g" -> amount * 1000f
                        field.unit == "g" && unit == "mg" -> amount / 1000f
                        else -> amount
                    }
                    converted.takeIf { it.isFinite() && it in 0f..1_000_000f }?.toString()
                }
        }
        number?.replace(',', '.')?.let { values[field] = it }
    }
    val serving = lines.firstNotNullOfOrNull { line ->
        Regex("""^(?:serving size|portion|per|pour)\s*[:/]?\s+(.+)$""", RegexOption.IGNORE_CASE)
            .find(line)?.groupValues?.get(1)?.trim()?.takeIf {
                it.any(Char::isDigit) && !it.contains('%') && !it.contains("container", ignoreCase = true)
            }
    }
    return NutritionLabelReading(serving, values)
}

/**
 * Copies a food's serving description and nutrient values into an editable manual draft.
 */
internal fun manualDraftFromFood(food: NutritionFood) = ManualNutritionDraft(food.name, food.servingDescription,
    listOf(food.calories, food.proteinGrams, food.carbohydrateGrams, food.fatGrams,
        food.saturatedFatGrams, food.transFatGrams, food.fiberGrams, food.sugarGrams,
        food.sodiumMilligrams, food.cholesterolMilligrams, food.potassiumMilligrams)
        .mapIndexed { index, value -> LabelNutrient.entries[index] to java.math.BigDecimal(value.toString()).stripTrailingZeros().toPlainString() }.toMap())

/**
 * Full-resolution camera input is private, bounded, and deleted after recognition or cancellation.
 *
 * @param onPhoto Called when photo is triggered.
 * @param onError Receives the error when capture fails.
 */
@Composable
internal fun rememberNutritionCamera(onPhoto: suspend (ByteArray) -> Unit, onError: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val consumer by rememberUpdatedState(onPhoto)
    val failure by rememberUpdatedState(onError)
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        val file = pending?.let(::File)
        pending = null
        if (file != null) scope.launch {
            try {
                if (captured) {
                    val bytes = withContext(Dispatchers.IO) {
                        require(file.length() in 1..(12L * 1024 * 1024))
                        file.readBytes()
                    }
                    consumer(bytes)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
              catch (_: Exception) { failure() }
            finally { withContext(NonCancellable + Dispatchers.IO) { file.delete() } }
        }
    }
    /**
     * Launches the target.
     */
    fun launch() {
        scope.launch {
            var prepared: File? = null
            try {
                val file = withContext(Dispatchers.IO) {
                    val directory = File(context.cacheDir, "fitness-scans").apply { mkdirs() }
                    directory.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000L }
                        ?.forEach(File::delete)
                    File.createTempFile("label-", ".jpg", directory).also { prepared = it }
                }
                pending = file.absolutePath
                camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.documents", file))
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable + Dispatchers.IO) { prepared?.delete() }
                pending = null
                throw cancelled
            } catch (_: Exception) {
                withContext(Dispatchers.IO) { prepared?.delete() }
                pending = null
                failure()
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launch() else failure()
    }
    return {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) launch()
        else permission.launch(Manifest.permission.CAMERA)
    }
}
