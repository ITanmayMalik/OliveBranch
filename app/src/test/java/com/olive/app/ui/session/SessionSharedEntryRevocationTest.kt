// Removing access closes a shared entry that is open.
package com.olive.app.ui.session

import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.safety.PrivateEntriesSnapshot
import com.olive.app.data.safety.SharedPrivateEntry
import com.olive.app.support.SessionRuntimeFixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.any
import org.mockito.Mockito.eq
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SessionSharedEntryRevocationTest {
    @Test
    fun openEntryClosesOnlyAfterItLeavesTheSharedList() {
        SessionRuntimeFixture(role = AccountRole.SAFE_CONTACT).use { f ->
            var update: ((PrivateEntriesSnapshot) -> Unit)? = null
            doAnswer { inv ->
                update = inv.getArgument(1)
                com.google.firebase.firestore.ListenerRegistration {}
            }.`when`(f.secureDocuments).observeUserSharedEntries(
                eq("owner") ?: "owner",
                any<(PrivateEntriesSnapshot) -> Unit>() ?: {},
                any<(String) -> Unit>() ?: {},
            )
            val entry = PrivateEntry(id = "entry", title = "Shared", body = "Synthetic body")
            val empty = PrivateEntriesSnapshot(emptyList(), emptyMap())
            val listed = PrivateEntriesSnapshot(listOf(SharedPrivateEntry(entry, "peer")), emptyMap())
            f.runtime.secureSharing.observeSharedEntries()
            val send = requireNotNull(update)

            // Nothing has been listed yet, so an empty first result closes nothing.
            f.runtime.state.viewedSharedEntry = entry
            send(empty)
            assertEquals(entry, f.runtime.state.viewedSharedEntry)

            send(listed)
            assertEquals(entry, f.runtime.state.viewedSharedEntry)

            send(empty)
            assertNull(f.runtime.state.viewedSharedEntry)
        }
    }
}
