// Fitness cover header and top navigation.
package com.olive.app.ui.covers.fitness

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.asImageBitmap
import android.graphics.Canvas
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LocalOliveDark
import com.olive.app.ui.shared.OliveTrack
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.rememberOliveInteraction
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton

private val FitnessTabBarShape = RoundedCornerShape(28.dp)
private val FitnessTabShape = RoundedCornerShape(24.dp)

/**
 * Draws the fitness title and top navigation.
 *
 * @param enabled Whether the title focus, tabs and settings button are active.
 * @param onPage Called with the page to open when a tab is tapped.
 * @param onSettings Called when the settings button is tapped.
 */
@Composable
internal fun FitnessHeader(
    page: FitnessPage,
    pageLabel: String,
    pageFocus: FocusRequester,
    enabled: Boolean,
    onPage: (FitnessPage) -> Unit,
    onSettings: () -> Unit,
) {
    val appLabel = stringResource(R.string.olive_fitness)
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FitnessMark()
            Text(
                appLabel,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).testTag("fitness_page_title").focusRequester(pageFocus).focusable(enabled).semantics {
                    heading()
                    paneTitle = pageLabel
                    contentDescription = "$pageLabel, $appLabel"
                },
            )
            Box(Modifier.size(48.dp).clip(CircleShape).background(ElevatedPaper), contentAlignment = Alignment.Center) {
                IconButton(onClick = onSettings, enabled = enabled, modifier = Modifier.testTag("fitness_account_settings")) {
                    Icon(Icons.Outlined.Settings, stringResource(R.string.settings), tint = Ink)
                }
            }
        }
        FitnessTabs(page, enabled, onPage)
    }
}

/** The launcher mark beside the app name, cropped the same way a launcher crops it. */
@Composable
private fun FitnessMark() {
    val context = LocalContext.current
    // painterResource cannot read adaptive icons, so the launcher icon is drawn to a bitmap.
    val icon = remember(context) {
        val drawable = checkNotNull(context.getDrawable(R.mipmap.ic_launcher_fitness))
        Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888).also {
            drawable.setBounds(0, 0, it.width, it.height)
            drawable.draw(Canvas(it))
        }.asImageBitmap()
    }
    Image(icon, contentDescription = null, modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)))
}

/** The page tabs under the app name. */
@Composable
private fun FitnessTabs(page: FitnessPage, enabled: Boolean, onPage: (FitnessPage) -> Unit) {
    val dark = LocalOliveDark.current
    // Five equal tabs cannot hold large words, so the bar scrolls sideways instead of splitting them.
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    Row(
        Modifier.fillMaxWidth().clip(FitnessTabBarShape)
            .background(if (dark) MaterialTheme.colorScheme.surfaceContainerLow else OliveTrack)
            .border(0.6.dp, OliveHairline, FitnessTabBarShape)
            .then(if (largeText) Modifier.horizontalScroll(rememberScrollState()) else Modifier)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        val tab = if (largeText) Modifier.widthIn(min = 72.dp) else Modifier.weight(1f)
        FitnessTab(tab, stringResource(R.string.home), Icons.Outlined.Home,
            page == FitnessPage.HOME, enabled) { onPage(FitnessPage.HOME) }
        FitnessTab(tab, stringResource(R.string.activity), Icons.AutoMirrored.Outlined.DirectionsWalk,
            page == FitnessPage.ACTIVITY, enabled) { onPage(FitnessPage.ACTIVITY) }
        FitnessTab(tab, stringResource(R.string.fitness_vitals), Icons.Outlined.FavoriteBorder,
            page == FitnessPage.VITALS, enabled) { onPage(FitnessPage.VITALS) }
        FitnessTab(tab, stringResource(R.string.nutrition), Icons.Outlined.Restaurant,
            page == FitnessPage.NUTRITION || page == FitnessPage.FOOD_SEARCH, enabled) { onPage(FitnessPage.NUTRITION) }
        FitnessTab(tab, stringResource(R.string.fitness_coach_tab), Icons.Outlined.AutoAwesome,
            page == FitnessPage.COACH, enabled) { onPage(FitnessPage.COACH) }
    }
}

/**
 * Draws one fitness navigation tab and marks it selected when active.
 *
 * @param label Accessible label and caption.
 * @param onClick Callback invoked when the tab is activated.
 */
@Composable
private fun FitnessTab(
    modifier: Modifier,
    label: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val source = rememberOliveInteraction()
    val intoView = remember { BringIntoViewRequester() }
    LaunchedEffect(selected) { if (selected) intoView.bringIntoView() }
    Column(
        modifier.bringIntoViewRequester(intoView)
            .shadow(if (selected && enabled) 2.dp else 0.dp, FitnessTabShape)
            .clip(FitnessTabShape)
            .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
            .selectable(
                selected = selected,
                interactionSource = source,
                indication = ripple(),
                enabled = enabled,
                role = Role.Tab,
                onClick = onClick,
            ).clearAndSetSemantics {
                contentDescription = label
                role = Role.Tab
                this.selected = selected
                onClick(label) {
                    onClick()
                    true
                }
            }.padding(horizontal = if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) 10.dp else 0.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val content = if (selected) MaterialTheme.colorScheme.onPrimary else Muted
        Icon(icon, null, tint = content)
        Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center, color = content)
    }
}
