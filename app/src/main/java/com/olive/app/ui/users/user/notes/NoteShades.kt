// The two entry colours: green for notes, orange for incidents, each with its own icon.
package com.olive.app.ui.users.user.notes

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.ui.shared.IncidentAccent
import com.olive.app.ui.shared.IncidentPaper
import com.olive.app.ui.shared.NotePaperCream

/** Opaque paper colour, the same for every entry of one kind. */
@Composable
internal fun noteShade(kind: PrivateEntryKind): Color = when (kind) {
    PrivateEntryKind.Note -> NotePaperCream
    PrivateEntryKind.Incident -> IncidentPaper
}

/** Strong colour for the label, icon and edge of one kind. */
@Composable
internal fun noteAccent(kind: PrivateEntryKind): Color = when (kind) {
    PrivateEntryKind.Note -> MaterialTheme.colorScheme.primary
    PrivateEntryKind.Incident -> IncidentAccent
}

/** Symbol shown beside the kind's name, so the two never differ by colour alone. */
internal fun noteKindIcon(kind: PrivateEntryKind): ImageVector = when (kind) {
    PrivateEntryKind.Note -> Icons.Outlined.EditNote
    PrivateEntryKind.Incident -> Icons.Outlined.GppMaybe
}
