// The raised feature tiles and tool rows of Home. Settings uses the same rows.
package com.olive.app.ui.users.user.dashboard

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.ui.shared.*

/** Size of the solid icon badge on every tile and tool row. */
internal val HomeIconSize = OliveSpace.chapter

private val TileCorner = 22.dp

/** Outer and inner corners of joined tool rows. */
private val RowOuterCorner = 22.dp
private val RowInnerCorner = 8.dp

internal class HomeTile(
    val title: String,
    val icon: ImageVector,
    val tint: OliveTint,
    val tag: String,
    val detail: String?,
    val onClick: () -> Unit,
)

/**
 * One feature on Home. The whole card is the button. It sinks under the finger and its badge gives a little.
 *
 * @param wide Puts the words beside the icon, for enlarged text.
 */
@Composable
internal fun HomeTileCard(tile: HomeTile, wide: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val source = rememberOliveInteraction()
    val pressed by source.collectIsPressedAsState()
    val give by animateFloatAsState(
        if (pressed) 1f else 0f,
        if (motion) spring(dampingRatio = .5f, stiffness = 600f) else snap(),
        label = "home tile badge",
    )
    val shape = oliveCorners(TileCorner)
    val badge: @Composable () -> Unit = {
        OliveShapeIcon(
            tile.icon, tile.tint, size = HomeIconSize, solid = true,
            modifier = Modifier.graphicsLayer {
                scaleX = 1f - .08f * give
                scaleY = scaleX
                rotationZ = -6f * give
            },
        )
    }
    val words: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
            Text(tile.title, style = MaterialTheme.typography.titleSmall)
            tile.detail?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Surface(
        onClick = tile.onClick,
        modifier = modifier.testTag(tile.tag).semantics { role = Role.Button }
            .olivePress(source, depth = .04f).oliveLayer(OliveLevel.Card, shape, pressed),
        shape = shape, color = tile.tint.soft, contentColor = Ink, interactionSource = source,
    ) {
        if (wide) Row(
            Modifier.fillMaxWidth().oliveWash(tile.tint).padding(OliveSpace.lg),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            badge()
            words()
        } else Column(
            Modifier.fillMaxSize().oliveWash(tile.tint).padding(horizontal = OliveSpace.sm, vertical = OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            badge()
            words()
        }
    }
}

/** Bold heading over a stack of [HomeToolRow]s. */
@Composable
internal fun HomeToolGroup(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        Text(
            title,
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
        )
        Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm), content = content)
    }
}

/**
 * Raised white row that opens one tool. The solid badge carries its colour.
 *
 * @param first Rounds the top of the stack.
 * @param last Rounds the bottom of the stack.
 */
@Composable
internal fun HomeToolRow(
    title: String,
    icon: ImageVector,
    tint: OliveTint,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    first: Boolean = false,
    last: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val source = rememberOliveInteraction()
    val pressed by source.collectIsPressedAsState()
    val top = if (first) RowOuterCorner else RowInnerCorner
    val bottom = if (last) RowOuterCorner else RowInnerCorner
    val shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
    val paper = ElevatedPaper
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().semantics { role = Role.Button }
            .olivePress(source, enabled, depth = .02f).oliveLayer(OliveLevel.Group, shape, pressed),
        enabled = enabled, shape = shape, color = paper, contentColor = scheme.onSurface, interactionSource = source,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = OliveSpace.section * 2)
                .padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            if (enabled) OliveShapeIcon(icon, tint, size = HomeIconSize, solid = true)
            else OliveIconBadge(icon, scheme.onSurfaceVariant, HomeIconSize)
            Column(Modifier.weight(1f)) {
                Text(
                    title, style = MaterialTheme.typography.titleMedium,
                    color = if (enabled) scheme.onSurface else scheme.onSurfaceVariant,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
            if (enabled) Box(Modifier.size(OliveSpace.section).background(tint.soft, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(OliveSpace.lg), tint = tint.solid)
            }
        }
    }
}
