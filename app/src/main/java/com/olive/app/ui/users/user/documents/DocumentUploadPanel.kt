// The Add a file button and the large choices shown in the sheet it opens.
package com.olive.app.ui.users.user.documents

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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.*

/** Every upload choice is this tall at least, so the four cards match in size. */
private val DocumentSourceHeight = 84.dp

/**
 * One large, clearly tappable upload choice. Each source is a calm card with its own
 * icon colour. All four share one height and width, so none looks bigger than another.
 *
 * @param label Visible name of the source.
 * @param tint Colour family of the block.
 * @param shape Outline behind the icon.
 */
@Composable
internal fun DocumentSourceTile(
    label: String,
    icon: ImageVector,
    tint: OliveTint,
    shape: Shape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OliveActionSurface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = DocumentSourceHeight),
        shape = oliveBlockShape(),
        color = ElevatedPaper,
        contentColor = Ink,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = DocumentSourceHeight).padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        ) {
            OliveShapeIcon(icon, tint, shape, size = 48.dp)
            Text(
                label,
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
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
        Spacer(Modifier.width(OliveSpace.sm))
        Text(
            stringResource(R.string.docs_v4_add_file),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}
