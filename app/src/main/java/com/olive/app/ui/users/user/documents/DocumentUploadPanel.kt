// The upload controls shared with the upload sheet: the Add files button and the large source tiles.
package com.olive.app.ui.users.user.documents

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.PermMedia
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.*

/**
 * One large, clearly tappable upload choice.
 *
 * @param label Visible name of the source.
 * @param tint Shade of green that sets this source apart.
 */
@Composable
internal fun DocumentSourceTile(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val shape = oliveCorners(18.dp)
    val wash = oliveTintWash(tint, ElevatedPaper, if (LocalOliveDark.current) .22f else .12f)
    Column(
        modifier.oliveLayer(OliveLevel.Card, shape).clip(shape).background(wash)
            .border(1.5.dp, oliveReadableTint(tint, wash).copy(alpha = .55f), shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 80.dp).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        OliveIconBadge(icon, tint, 36.dp)
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = Ink,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Lays tiles out in equal rows, stacking them when text is enlarged.
 *
 * @param tiles Each tile receives the modifier that sizes it.
 * @param perRow Number of tiles in a row at normal text size.
 */
@Composable
internal fun DocumentSourceTiles(tiles: List<@Composable (Modifier) -> Unit>, perRow: Int = 2) {
    val columns = if (LocalDensity.current.fontScale >= 1.3f) 1 else perRow
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        tiles.chunked(columns).forEach { row ->
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                row.forEach { tile -> tile(Modifier.weight(1f).fillMaxHeight()) }
            }
        }
    }
}

/**
 * The Add files button, with the one-tap source tiles beneath it for online accounts.
 *
 * @param enabled Whether uploading is possible right now.
 * @param showQuickChoices Whether to offer the one-tap source tiles.
 * @param sources The pickers and camera the tiles open.
 * @param onAdd Opens the full source sheet.
 */
@Composable
internal fun DocumentUploadPanel(
    enabled: Boolean,
    showQuickChoices: Boolean,
    sources: DocumentUploadSources,
    onAdd: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        OliveButton(
            onClick = onAdd,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().walkthroughTarget("documents_upload").testTag("documents_upload"),
        ) {
            Icon(Icons.Outlined.UploadFile, null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.files_upload_add_files))
        }
        if (showQuickChoices) DocumentSourceTiles(
            listOf<@Composable (Modifier) -> Unit>(
                { size ->
                    DocumentSourceTile(
                        stringResource(R.string.files_upload_photos_videos), Icons.Outlined.PermMedia,
                        OliveTileColor.Sky, sources.media, size.testTag("documents_quick_media"), enabled,
                    )
                },
                { size ->
                    DocumentSourceTile(
                        stringResource(R.string.files_upload_documents), Icons.Outlined.Description,
                        OliveTileColor.Honey, sources.document, size.testTag("documents_quick_document"), enabled,
                    )
                },
                { size ->
                    DocumentSourceTile(
                        stringResource(R.string.files_upload_camera), Icons.Outlined.PhotoCamera,
                        OliveTileColor.Leaf, sources.camera, size.testTag("documents_quick_camera"), enabled,
                    )
                },
            ),
            perRow = 3,
        )
    }
}
