// The Add a file button and the large choices shown in the sheet it opens.
package com.olive.app.ui.users.user.documents

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.*

/**
 * One large, clearly tappable upload choice that fills the width of the sheet.
 *
 * @param label Visible name of the source.
 * @param tint Accent that sets this source apart.
 */
@Composable
internal fun DocumentSourceTile(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OliveActionSurface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = oliveCorners(18.dp),
        color = ElevatedPaper,
        contentColor = Ink,
        border = BorderStroke(1.dp, OliveOutline),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        ) {
            OliveIconBadge(icon, tint, 48.dp)
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(24.dp), tint = Muted)
        }
    }
}

/**
 * The page's only upload control. It opens the sheet with every source.
 *
 * @param enabled Whether uploading is possible right now.
 * @param onAdd Opens the source sheet.
 */
@Composable
internal fun DocumentUploadPanel(enabled: Boolean, onAdd: () -> Unit) {
    OliveButton(
        onClick = onAdd,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .walkthroughTarget("documents_upload").testTag("documents_upload"),
    ) {
        Icon(Icons.Outlined.Add, null, Modifier.size(24.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.docs_v4_add_file), style = MaterialTheme.typography.titleMedium)
    }
}
