// A small colour card for a hint. It has a shape icon and no click action, so it is not mistaken for a button.
package com.olive.app.ui.users.user.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.OliveShapeIcon
import com.olive.app.ui.shared.OliveShapes
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTint

/**
 * Compact coloured card that starts with "Hint:".
 *
 * @param text The hint without its label.
 * @param tint Colour block of the card and its icon.
 */
@Composable
internal fun OliveHint(text: String, modifier: Modifier = Modifier, tint: OliveTint = OliveTint.Sun) {
    Surface(
        modifier.fillMaxWidth().padding(vertical = OliveSpace.xs).semantics(mergeDescendants = true) {},
        shape = RoundedCornerShape(20.dp),
        color = tint.soft,
        contentColor = Ink,
    ) {
        Row(
            Modifier.padding(horizontal = OliveSpace.md, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveShapeIcon(Icons.Outlined.Lightbulb, tint, OliveShapes.Flower, size = 36.dp, solid = true)
            Text(
                stringResource(R.string.fb_home_hint, text),
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
