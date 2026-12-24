// Green paper shades for note cards, the note editor and the trash.
package com.olive.app.ui.users.user.notes

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.ui.shared.LocalOliveDark

private val lightNotes = listOf(
    Color(0xFFF7FAF2), Color(0xFFE6F2DB), Color(0xFFDDEFE2), Color(0xFFEAF1D4), Color(0xFFD5E8CC), Color(0xFFE0EBDD),
)
private val darkNotes = listOf(
    Color(0xFF1F261E), Color(0xFF243322), Color(0xFF1D3027), Color(0xFF2B3219), Color(0xFF25391F), Color(0xFF26302A),
)

// Incidents sit a step deeper than notes, so they stand apart without another hue.
private val lightIncidents = listOf(Color(0xFFC9DFBD), Color(0xFFC5DFCF), Color(0xFFD6E0B0))
private val darkIncidents = listOf(Color(0xFF2F4A29), Color(0xFF264537), Color(0xFF3B441F))

/** Picks a steady shade from the entry id, because entries have no colour of their own. */
internal fun noteShadeIndex(id: String?, count: Int): Int = if (id == null) 0 else Math.floorMod(id.hashCode(), count)

/** Opaque paper colour for one entry. A note that is not saved yet uses the first shade of its kind. */
@Composable
internal fun noteShade(id: String?, kind: PrivateEntryKind): Color {
    val dark = LocalOliveDark.current
    val shades = when (kind) {
        PrivateEntryKind.Note -> if (dark) darkNotes else lightNotes
        PrivateEntryKind.Incident -> if (dark) darkIncidents else lightIncidents
    }
    return shades[noteShadeIndex(id, shades.size)]
}
