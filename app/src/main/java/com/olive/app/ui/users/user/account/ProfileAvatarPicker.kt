// Lets a person choose a colour and symbol for their own profile. There is no photo option on purpose.
package com.olive.app.ui.users.user.account

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Eco
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.LocalFlorist
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.ProfileAvatar
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveAvatar
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveSheet
import com.olive.app.ui.shared.oliveAvatarPalette

/** Symbols are saved by [key], so renaming an entry here does not lose anyone's choice. */
internal enum class AvatarSymbol(val key: String, val label: Int, val icon: ImageVector) {
    Leaf("leaf", R.string.profile_symbol_leaf, Icons.Outlined.Eco),
    Flower("flower", R.string.profile_symbol_flower, Icons.Outlined.LocalFlorist),
    Sun("sun", R.string.profile_symbol_sun, Icons.Outlined.WbSunny),
    Star("star", R.string.profile_symbol_star, Icons.Outlined.StarOutline),
    Heart("heart", R.string.profile_symbol_heart, Icons.Outlined.FavoriteBorder),
    Paw("paw", R.string.profile_symbol_paw, Icons.Outlined.Pets),
    Music("music", R.string.profile_symbol_music, Icons.Outlined.MusicNote),
    Book("book", R.string.profile_symbol_book, Icons.AutoMirrored.Outlined.MenuBook);

    companion object {
        /** Finds a saved symbol, or null for initials and for symbols this version does not know. */
        fun fromKey(key: String?): AvatarSymbol? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Shows a preview with colour and symbol choices. Nothing changes until Save is pressed.
 *
 * @param name Name used for the initials.
 * @param saved Avatar currently in use.
 * @param failed Whether the last save did not work.
 * @param saving Whether a save is running.
 * @param onSave Receives the chosen avatar.
 * @param onDismiss Called when the sheet closes without saving.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileAvatarPicker(
    name: String,
    saved: ProfileAvatar,
    failed: Boolean,
    saving: Boolean,
    onSave: (ProfileAvatar) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(saved) { mutableStateOf(saved) }
    val draftSymbol = AvatarSymbol.fromKey(draft.symbol)
    OliveSheet(onDismiss = onDismiss, title = stringResource(R.string.profile_avatar_title)) {
        // The sheet does not scroll by itself, and enlarged text needs more room than a small phone has.
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Text(
                stringResource(R.string.profile_avatar_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = Muted,
            )
            Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                OliveAvatar(name, size = 96.dp, paletteIndex = draft.colour, symbol = draftSymbol?.icon)
            }
            PickerHeading(R.string.profile_avatar_colour)
            FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (listOf<Int?>(null) + oliveAvatarPalette.indices).forEach { colour ->
                    AvatarChoice(
                        label = if (colour == null) stringResource(R.string.profile_avatar_colour_auto)
                        else stringResource(R.string.profile_avatar_colour_number, colour + 1),
                        tag = "profile_avatar_colour_${colour ?: "auto"}",
                        selected = draft.colour == colour,
                        onSelect = { draft = draft.copy(colour = colour) },
                    ) { OliveAvatar(name, size = 44.dp, paletteIndex = colour, symbol = draftSymbol?.icon) }
                }
            }
            PickerHeading(R.string.profile_avatar_symbol)
            FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (listOf<AvatarSymbol?>(null) + AvatarSymbol.entries).forEach { symbol ->
                    AvatarChoice(
                        label = stringResource(symbol?.label ?: R.string.profile_symbol_initials),
                        tag = "profile_avatar_symbol_${symbol?.key ?: "initials"}",
                        selected = draftSymbol == symbol,
                        onSelect = { draft = draft.copy(symbol = symbol?.key) },
                    ) { OliveAvatar(name, size = 44.dp, paletteIndex = draft.colour, symbol = symbol?.icon) }
                }
            }
            if (failed) Text(
                stringResource(R.string.profile_avatar_failed),
                modifier = Modifier.padding(top = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
            )
            OliveButton(
                onClick = { onSave(draft) },
                enabled = !saving,
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp).testTag("profile_avatar_save"),
            ) { Text(stringResource(R.string.profile_avatar_save)) }
        }
    }
}

/**
 * Titles one group of choices in the picker.
 *
 * @param label Text resource for the group.
 */
@Composable
private fun PickerHeading(label: Int) {
    Text(
        stringResource(label),
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
    )
}

/**
 * Draws one round choice with a ring when selected and a full-size touch target.
 *
 * @param label Spoken name of the choice.
 * @param tag Test tag for the choice.
 * @param selected Whether this choice is active.
 * @param onSelect Called when the choice is tapped.
 * @param content Picture of the choice.
 */
@Composable
private fun AvatarChoice(
    label: String,
    tag: String,
    selected: Boolean,
    onSelect: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier.size(56.dp).clip(CircleShape)
            .border(3.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .semantics { contentDescription = label }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) { content() }
}
