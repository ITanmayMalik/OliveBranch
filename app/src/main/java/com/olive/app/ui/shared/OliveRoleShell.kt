// Shared role portal shell: hub tiles, page insets and the responsive top bar matching PrivateFrame.
package com.olive.app.ui.shared

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton

/**
 * One section that a portal hub opens in a single tap.
 *
 * @param badge Number of new items. Zero hides the badge.
 */
internal class RoleHubTile(
    val titleRes: Int,
    val icon: ImageVector,
    val tint: Color,
    val testTag: String,
    val badge: Int = 0,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/**
 * Lays out hub sections two across, or one per line when enlarged text needs the full width.
 *
 * @param tiles Sections in reading order. An odd last tile fills its line.
 * @param title Optional heading above the tiles.
 */
@Composable
internal fun OliveRoleTileGrid(tiles: List<RoleHubTile>, modifier: Modifier = Modifier, title: String? = null) {
    val columns = if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) 1 else 2
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
        if (title != null) Text(
            title,
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        tiles.chunked(columns).forEach { row ->
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                row.forEach { tile ->
                    OliveTile(
                        title = stringResource(tile.titleRes),
                        icon = tile.icon,
                        tint = tile.tint,
                        badge = tile.badge,
                        enabled = tile.enabled,
                        minHeight = 104.dp,
                        // White cards on a neutral page; only the icon tile carries the accent.
                        tintedSurface = false,
                        onClick = tile.onClick,
                        modifier = Modifier.weight(1f).fillMaxHeight().testTag(tile.testTag),
                    )
                }
            }
        }
    }
}

/** Keeps hub content above the system navigation bar. The hub top bar covers the status bar itself. */
@Composable
internal fun Modifier.roleHubInsets(): Modifier = windowInsetsPadding(
    WindowInsets.navigationBars.union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
)

/** Keeps a section page clear of the status bar, the system navigation bar, and side cutouts. */
@Composable
internal fun Modifier.roleSectionInsets(): Modifier = windowInsetsPadding(
    WindowInsets.statusBars.union(WindowInsets.navigationBars)
        .union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
)

@Composable
internal fun OliveRoleTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    showBack: Boolean = false,
    onBack: (() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val titleBelow = largeText && (showBack || actions != null)
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)))
                .padding(horizontal = OliveSpace.lg, vertical = OliveSpace.xs)
                .padding(end = LocalTopEndReserve.current),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
            ) {
                if (showBack && onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
                    }
                }
                if (titleBelow) {
                    Spacer(Modifier.weight(1f))
                } else {
                    Column(Modifier.weight(1f)) {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() },
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (actions != null) Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                    content = actions,
                )
            }
            if (titleBelow) {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Muted)
                    }
                }
            }
        }
    }
}
