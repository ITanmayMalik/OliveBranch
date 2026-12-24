// Checks that checklist editing never rewrites or drops text the person typed.
package com.olive.app.ui.users.user.notes

import org.junit.Assert.assertEquals
import org.junit.Test

class NoteChecklistTest {
    @Test
    fun everyBodyRoundTripsExactly() {
        listOf(
            "", "Plain words", "[X] Capital mark\n[x] small mark\n[ ] open", "Intro\n\n[ ] one\n[ ] \nOutro",
            "Words with [ ] in the middle", "[ ]no space", "\n\n[x] \n",
        ).forEach { assertEquals(it, noteBody(noteBlocks(it))) }
    }

    @Test
    fun onlyEmptyRowsAtTheEndAreDropped() {
        assertEquals("[ ] Date\n[ ] \n[ ] Time", withoutTrailingBlankChecks("[ ] Date\n[ ] \n[ ] Time\n[ ] \n[ ] "))
        assertEquals("Plain words\n", withoutTrailingBlankChecks("Plain words\n"))
        assertEquals("", withoutTrailingBlankChecks("[ ] "))
    }
}
