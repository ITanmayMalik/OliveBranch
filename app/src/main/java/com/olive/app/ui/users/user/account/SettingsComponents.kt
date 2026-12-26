// Building blocks shared by the settings pages of every role.
package com.olive.app.ui.users.user.account

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.CoverType
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.rememberResourceText
import com.olive.app.ui.shared.walkthroughTarget

/** Room kept free at the top end of the Settings page for the light and dark pull chain (its fob plus margin). */
internal val SettingsChainReserve = 68.dp

internal enum class SettingsCategory(val label: Int, val tag: String) {
    Profile(R.string.ui_profile, "settings_tab_profile"),
    Password(R.string.password, "settings_tab_password"),
    Privacy(R.string.settings_category_privacy, "settings_tab_privacy"),
    Permissions(R.string.app_permissions_tab, "settings_tab_permissions"),
}

internal val accountSettingsTabs = listOf(SettingsCategory.Profile, SettingsCategory.Password, SettingsCategory.Permissions)

/**
 * Composes the settings heading UI element.
 *
 * @param modifier Compose modifier applied to the root layout.
 */
@Composable
internal fun SettingsHeading(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.settings),
        modifier = modifier.semantics { heading() },
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
    )
}

/**
 * Composes the settings section UI element.
 *
 * @param title Heading text for the section.
 * @param content Composable content lambda rendered inside this container.
 * @param targetId Walkthrough target ID for the section body, or null to skip.
 * @param headerTargetId The ID used to associate the header with its walkthrough target.
 */
@Composable
internal fun SettingsSection(
    title: String,
    targetId: String? = null,
    headerTargetId: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier.fillMaxWidth()
            .then(if (targetId != null) Modifier.walkthroughTarget(targetId) else Modifier),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = OliveSpace.xs)
                .then(if (headerTargetId != null) Modifier.walkthroughTarget(headerTargetId) else Modifier)
                .semantics { heading() },
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = ElevatedPaper,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = null,
        ) {
            Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.md), content = content)
        }
    }
}

/**
 * Draws the thin line used between items inside a settings group.
 *
 * @param modifier Compose modifier applied to the line.
 */
@Composable
internal fun SettingsDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier, thickness = 0.5.dp, color = OliveHairline)
}

/** Remembers which tab another page asked for, once, so a check-up line can open the right settings. */
internal object SettingsTabRequest {
    private var requested: SettingsCategory? = null

    /** Stores the tab to show the next time Settings opens. */
    fun set(tab: SettingsCategory) {
        requested = tab
    }

    /** Returns the requested tab and forgets it. */
    fun take(): SettingsCategory? = requested.also { requested = null }
}

/**
 * UI sizing/text, cover choices fill the form width and show each cover's real launcher icon, so the
 * person can recognise it on the Home screen.
 *
 * @param enabled Whether the cover options can be selected.
 * @param onSelect Called with the cover type the user selects.
 */
@Composable
internal fun CoverPicker(selected: CoverType, enabled: Boolean, onSelect: (CoverType) -> Unit) {
    val uiText = rememberResourceText()
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
        Text(
            stringResource(R.string.choose_your_cover_app),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() })
        Text(
            stringResource(R.string.the_app_stays_open_its_icon_and_name_update_after_you_return_to_the_home_screen),
            style = MaterialTheme.typography.bodySmall,
            color = Muted
        )
    }
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        CoverType.entries.forEach { type ->
            val (title, launcherIcon) = when (type) {
                CoverType.NEWS -> uiText(R.string.news_app_daily_digest) to R.mipmap.ic_launcher_news
                CoverType.FITNESS -> uiText(R.string.olive_fitness) to R.mipmap.ic_launcher_fitness
                CoverType.ZEN -> uiText(R.string.zen_app_name) to R.mipmap.ic_launcher_zen
            }
            // painterResource cannot read adaptive icons, so the launcher drawable is drawn to a bitmap.
            val icon = remember(context, launcherIcon) {
                val drawable = checkNotNull(context.getDrawable(launcherIcon))
                Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888).also {
                    drawable.setBounds(0, 0, it.width, it.height)
                    drawable.draw(Canvas(it))
                }.asImageBitmap()
            }
            val chosen = selected == type
            Surface(
                Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = ElevatedPaper,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = if (chosen) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 72.dp)
                        .selectable(chosen, enabled = enabled, role = Role.RadioButton) { onSelect(type) }
                        .testTag("cover_choice_${type.name.lowercase()}")
                        .alpha(if (enabled) 1f else .6f)
                        .padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Image(
                        icon,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp).testTag("cover_choice_icon_${type.name.lowercase()}"),
                    )
                    Text(
                        title,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                    )
                    Icon(
                        if (chosen) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                        null,
                        Modifier.size(26.dp),
                        tint = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    )
                }
            }
        }
    }
}
