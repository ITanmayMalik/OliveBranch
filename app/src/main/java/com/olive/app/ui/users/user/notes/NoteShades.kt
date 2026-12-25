// The two entry colours: mint for notes, sun for incidents, each with its own icon. Stored values are unchanged.
package com.olive.app.ui.users.user.notes

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.ui.shared.OliveTint

/** Soft fill of one kind: mint for notes, sun for incidents. Dark mode comes with the tint. */
@Composable
internal fun noteShade(kind: PrivateEntryKind): Color = when (kind) {
    PrivateEntryKind.Note -> OliveTint.Mint.soft
    PrivateEntryKind.Incident -> OliveTint.Sun.soft
}

/** Strong colour for the label, icon, outline and buttons of one kind. Readable on [noteShade]. */
@Composable
internal fun noteAccent(kind: PrivateEntryKind): Color = when (kind) {
    PrivateEntryKind.Note -> OliveTint.Mint.solid
    PrivateEntryKind.Incident -> OliveTint.Sun.solid
}

/** Symbol shown beside the kind's name, so the two never differ by colour alone. */
internal fun noteKindIcon(kind: PrivateEntryKind): ImageVector = when (kind) {
    PrivateEntryKind.Note -> Icons.Outlined.EditNote
    PrivateEntryKind.Incident -> Icons.Outlined.GppMaybe
}
