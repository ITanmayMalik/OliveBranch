// The picture shown for a file that has no preview. It never draws anything from the file itself.
package com.olive.app.ui.users.user.documents

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.olive.app.ui.shared.OliveShapeIcon
import com.olive.app.ui.shared.OliveTint

/** A shaped badge per type: photo, video, audio, PDF or any other file. */
@Composable
internal fun DocumentPlaceholder(mimeType: String, name: String) {
    val (icon, tint) = when {
        mimeType.startsWith("image/") -> Icons.Outlined.Image to OliveTint.Sky
        mimeType.startsWith("video/") -> Icons.Outlined.PlayArrow to OliveTint.Clay
        mimeType.startsWith("audio/") -> Icons.Outlined.Audiotrack to OliveTint.Teal
        mimeType == "application/pdf" || name.endsWith(".pdf", true) -> Icons.Outlined.PictureAsPdf to OliveTint.Plum
        else -> Icons.Outlined.Description to OliveTint.Gold
    }
    OliveShapeIcon(icon, tint, size = 68.dp)
}
