// The buttons, compass and filter chips that sit on the map.
package com.olive.app.ui.users.user.location

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveGreen
import com.olive.app.ui.shared.OliveOutline
import com.olive.app.ui.shared.OlivePill
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.RaisedPaper
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.walkthroughTarget

/**
 * Stacks the map buttons. Leaving full screen stays possible while the map loads or fails to load.
 *
 * @param ready Whether the map can take commands.
 * @param guiding Whether route guidance is running.
 * @param following Whether the camera follows the current position.
 * @param fullScreen Whether the map is in full screen.
 * @param onToggleFullScreen Enters or leaves full screen, or null to leave the button out.
 * @param compass Compass button that switches north up on and off.
 */
@Composable
internal fun LocationMapControls(
    ready: Boolean,
    guiding: Boolean,
    following: Boolean,
    fullScreen: Boolean,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onRecenter: () -> Unit,
    onToggleFullScreen: (() -> Unit)?,
    modifier: Modifier = Modifier,
    compass: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    Column(
        modifier.walkthroughTarget("location_map_card"),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        if (ready) {
            compass?.invoke()
            MapControl(Icons.Outlined.Add, stringResource(R.string.location_zoom_in), "map_zoom_in", onClick = onZoomIn)
            MapControl(Icons.Outlined.Remove, stringResource(R.string.location_zoom_out), "map_zoom_out", onClick = onZoomOut)
        }
        if (onToggleFullScreen != null) MapControl(
            if (fullScreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
            stringResource(if (fullScreen) R.string.map4_exit_full_screen else R.string.location_expand_map),
            if (fullScreen) "exit_full_screen_navigation" else "location_expand_map",
            onClick = onToggleFullScreen,
        )
        if (ready) {
            if (!guiding) MapControl(
                Icons.Outlined.MyLocation, stringResource(R.string.recenter_map), "recenter_map",
                selected = following, onClick = onRecenter,
            )
            // Guidance keeps itself centred, so the button only appears after the map was moved by hand.
            AnimatedVisibility(
                visible = guiding && !following,
                enter = if (motion) fadeIn(tween(180)) else EnterTransition.None,
                exit = if (motion) fadeOut(tween(150)) else ExitTransition.None,
            ) {
                Surface(
                    onClick = onRecenter,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("recenter_map"),
                    shape = OlivePill,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shadowElevation = MapShadow,
                    border = mapBorder(),
                ) {
                    Row(
                        Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    ) {
                        Icon(Icons.Outlined.Navigation, null, Modifier.size(24.dp))
                        Text(
                            stringResource(R.string.map4_recenter),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

/**
 * The compass button that is always on the main map. On keeps north up; off turns the map the way the user
 * is heading, or along the route during guidance.
 *
 * @param northUp Whether north stays at the top.
 * @param bearingDegrees Current map bearing for the needle.
 * @param onClick Switches north up on or off.
 */
@Composable
internal fun MapCompassToggle(northUp: Boolean, bearingDegrees: Float, onClick: () -> Unit) {
    Surface(
        checked = northUp,
        onCheckedChange = { onClick() },
        modifier = Modifier.size(48.dp).testTag("map_compass_mode"),
        shape = OlivePill,
        color = if (northUp) MaterialTheme.colorScheme.primary else RaisedPaper,
        contentColor = if (northUp) MaterialTheme.colorScheme.onPrimary else Ink,
        shadowElevation = MapShadow,
        border = mapBorder(),
    ) {
        Box(contentAlignment = Alignment.Center) {
            // The needle sits on its own light disc, so it stays readable on the green button.
            Surface(shape = OlivePill, color = RaisedPaper) {
                CompassNeedleIcon(bearingDegrees, stringResource(R.string.location_compass_north_up))
            }
        }
    }
}

/** Shadow that lifts cards and buttons off a white map. */
internal val MapShadow = 6.dp

/** Outline that keeps cards and buttons visible against a white map. */
@Composable
internal fun mapBorder() = BorderStroke(1.5.dp, OliveOutline)

/** One 48dp round button: white, or solid green while switched on. */
@Composable
private fun MapControl(
    icon: ImageVector,
    description: String,
    tag: String,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(48.dp).testTag(tag),
        shape = OlivePill,
        color = if (selected) MaterialTheme.colorScheme.primary else RaisedPaper,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else Ink,
        shadowElevation = MapShadow,
        border = mapBorder(),
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, description, Modifier.size(26.dp)) }
    }
}

/**
 * Draws a rotating compass dial with a red north-pointing needle at [bearingDegrees].
 *
 * @param bearingDegrees The direction of travel expressed in degrees.
 * @param contentDescription The accessibility label for the icon or control.
 */
@Composable
internal fun CompassNeedleIcon(bearingDegrees: Float, contentDescription: String) {
    Box(
        modifier = Modifier.size(26.dp).semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        val needleShade = Muted
        val needleNorth = MaterialTheme.colorScheme.error
        val dialOutline = MaterialTheme.colorScheme.outline
        Canvas(Modifier.fillMaxSize().graphicsLayer { rotationZ = -bearingDegrees }) {
            val cx = size.width / 2f; val cy = size.height / 2f
            val dialRadius = size.minDimension * 0.44f; val needleLength = size.minDimension * 0.36f; val halfWidth = size.minDimension * 0.14f
            drawCircle(dialOutline, dialRadius, Offset(cx, cy), style = Stroke(width = 1.5.dp.toPx()))
            drawPath(Path().apply { moveTo(cx, cy - needleLength); lineTo(cx + halfWidth, cy); lineTo(cx - halfWidth, cy); close() }, needleNorth)
            drawPath(Path().apply { moveTo(cx, cy + needleLength); lineTo(cx + halfWidth, cy); lineTo(cx - halfWidth, cy); close() }, needleShade.copy(alpha = 0.72f))
            drawCircle(ComposeColor.White, 2.dp.toPx(), Offset(cx, cy))
            drawCircle(OliveGreen, 1.dp.toPx(), Offset(cx, cy))
        }
    }
}

/**
 * Filter chips over the map for saved-only directory markers, compass rotation mode, and place list.
 *
 * @param visibleCount The number of items currently visible in the list.
 * @param savedMappedCount The number of saved places with coordinates.
 * @param showSavedOnly Whether the list is filtered to saved items.
 * @param headingUp Whether the map rotates to keep the current heading at the top.
 * @param onToggleSavedOnly Runs when the user changes the saved-only filter.
 * @param onToggleHeadingUp Called when the user taps the compass to switch heading mode.
 * @param onOpenDirectoryList Runs when the user opens the support service list.
 */
@Composable
internal fun DirectoryMapFilterRow(
    visibleCount: Int,
    savedMappedCount: Int,
    showSavedOnly: Boolean,
    headingUp: Boolean,
    onToggleSavedOnly: () -> Unit,
    onToggleHeadingUp: () -> Unit,
    onOpenDirectoryList: () -> Unit,
) {
    val filterColors = FilterChipDefaults.filterChipColors(
        containerColor = RaisedPaper,
        labelColor = Ink,
        iconColor = MaterialTheme.colorScheme.primary,
        selectedContainerColor = MaterialTheme.colorScheme.primary,
        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = showSavedOnly,
                onClick = onToggleSavedOnly,
                label = {
                    Text(
                        stringResource(R.string.support_map_filter_saved_only, savedMappedCount),
                        maxLines = 2,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = if (showSavedOnly) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                shape = OlivePill,
                colors = filterColors,
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = showSavedOnly,
                    borderColor = OliveOutline,
                    selectedBorderColor = MaterialTheme.colorScheme.primary,
                ),
                elevation = FilterChipDefaults.filterChipElevation(elevation = MapShadow),
                modifier = Modifier.testTag("map_filter_saved_only"),
            )
            if (visibleCount > 0) {
                AssistChip(
                    onClick = onOpenDirectoryList,
                    label = {
                        Text(
                            stringResource(
                                if (showSavedOnly) R.string.support_saved_map_locations
                                else R.string.support_directory_map_locations,
                                visibleCount,
                            ),
                            maxLines = 2,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.LocationOn,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = RaisedPaper,
                        labelColor = Ink,
                        leadingIconContentColor = MaterialTheme.colorScheme.primary,
                    ),
                    border = AssistChipDefaults.assistChipBorder(
                        enabled = true,
                        borderColor = OliveOutline,
                    ),
                    elevation = AssistChipDefaults.assistChipElevation(elevation = MapShadow),
                    modifier = Modifier.testTag("nearby_support_list"),
                )
            }
        }
        if (showSavedOnly && visibleCount == 0) {
            Surface(shape = OlivePill, color = RaisedPaper, contentColor = Ink) {
                Text(
                    stringResource(R.string.support_map_saved_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = OliveSpace.md, vertical = OliveSpace.sm)
                        .testTag("map_saved_empty_hint"),
                )
            }
        }
    }
}
