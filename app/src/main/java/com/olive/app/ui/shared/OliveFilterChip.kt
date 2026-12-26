// The one filter chip: raised off the page, with the shared press movement.
package com.olive.app.ui.shared

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.SelectableChipElevation
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

@Composable
internal fun OliveFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    shape: Shape = OlivePill,
    colors: SelectableChipColors = oliveFilterChipColors(selected),
    elevation: SelectableChipElevation? = if (LocalOliveDark.current) null
        else FilterChipDefaults.filterChipElevation(elevation = 3.dp, pressedElevation = 0.dp),
    border: BorderStroke? = oliveFilterChipBorder(selected),
) {
    val source = rememberOliveInteraction()
    FilterChip(
        selected = selected, onClick = onClick, label = label, modifier = modifier.olivePress(source, enabled).oliveBump(selected),
        enabled = enabled, leadingIcon = leadingIcon, trailingIcon = trailingIcon, shape = shape,
        colors = colors, elevation = elevation, border = border, interactionSource = source,
    )
}
