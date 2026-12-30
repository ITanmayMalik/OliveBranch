// Checks refused and half-finished organization account changes, and private entry settings that must not change.
package com.olive.app.ui.session

import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.R
import com.olive.app.data.account.AccountCounts
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.AdminAccountDraft
import com.olive.app.data.account.AdminAccountSummary
import com.olive.app.data.account.UserProfile
import com.olive.app.security.InputPolicy
import com.olive.app.security.PinResult
import com.olive.app.security.SafeEntryMethod
import com.olive.app.support.SessionRuntimeFixture
import com.olive.app.ui.users.shared.navigation.SafePage
import java.net.UnknownHostException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SessionOrganizationAccountsFailureTest {
    private val draft = AdminAccountDraft("staff_fixture", "Secret!1234", AccountRole.STAFF)
    private val staff = AdminAccountSummary("staff", "staff_fixture", AccountRole.STAFF, "Fixture Staff", "staff@example.test", "", true, false)

    private fun userFixture() = SessionRuntimeFixture().also { fixture ->
        val runtime = fixture.runtime
        val profile = UserProfile("fixture_owner", "Synthetic owner", "", "", "2000-01-01", "English", "", "Edmonton",
            InputPolicy.triggerHash("moon garden"))
        runtime.enrollment = runtime.store.enroll(AccountIdentity("owner", "fixture_owner"), profile, "123456")
        runtime.state.profile = profile
        runtime.state.page = SafePage.Settings
    }

    @Test
    fun aCreatedAccountIsStillReportedWhenOnlyTheListCouldNotReload() = runBlocking<Unit> {
        SessionRuntimeFixture(AccountRole.ADMIN).use { fixture ->
            var created = 0
            `when`(fixture.admin.accounts()).thenAnswer { throw UnknownHostException("Synthetic") }
            `when`(fixture.admin.summary()).thenReturn(AccountCounts())
            fixture.runtime.organization.createManagedAccount(draft) { created++ }
            fixture.await { !fixture.runtime.state.busy }
            verify(fixture.admin).create(draft)
            assertEquals(1, created)
            assertEquals("ui_value_account_created fb_roles_list_not_refreshed", fixture.runtime.state.message)
        }
    }

    @Test
    fun aTakenUsernameIsNamedAndTheFormStaysOpen() = runBlocking<Unit> {
        SessionRuntimeFixture(AccountRole.ADMIN).use { fixture ->
            val taken = mock(FirebaseFunctionsException::class.java)
            `when`(taken.code).thenReturn(FirebaseFunctionsException.Code.ALREADY_EXISTS)
            doAnswer { throw taken }.`when`(fixture.admin).create(draft)
            var created = 0
            fixture.runtime.organization.createManagedAccount(draft) { created++ }
            fixture.await { !fixture.runtime.state.busy }
            assertEquals("err_username_taken", fixture.runtime.state.message)
            assertEquals(0, created)
            verify(fixture.admin, never()).accounts()
        }
    }

    @Test
    fun aRefusedDeletionSaysWhyAndNeverReportsSuccess() = runBlocking<Unit> {
        SessionRuntimeFixture(AccountRole.ADMIN).use { fixture ->
            val refusal = mock(FirebaseFunctionsException::class.java)
            `when`(refusal.code).thenReturn(FirebaseFunctionsException.Code.FAILED_PRECONDITION)
            for ((reason, expected) in mapOf(
                "open_emergency" to "account_delete_open_emergency",
                "incomplete" to "account_delete_incomplete",
                "last_admin" to "account_delete_last_admin",
                "new_reason" to "err_account_delete error_reason_changed",
            )) {
                `when`(refusal.details).thenReturn(mapOf("reason" to reason))
                doAnswer { throw refusal }.`when`(fixture.admin).delete(staff.uid, staff.username)
                fixture.runtime.organization.deleteManagedAccount(staff, staff.username)
                fixture.await { !fixture.runtime.state.busy }
                assertEquals(expected, fixture.runtime.state.message)
            }
        }
    }

    @Test
    fun staffCannotCreateOrDeleteAccounts() {
        SessionRuntimeFixture(AccountRole.STAFF).use { fixture ->
            fixture.runtime.organization.createManagedAccount(draft) { error("Staff created an account") }
            fixture.runtime.organization.deleteManagedAccount(staff, staff.username)
            assertFalse(fixture.runtime.state.busy)
            verifyNoInteractions(fixture.admin)
        }
    }

    @Test
    fun aFailedSummarySaysWhyAndKeepsTheEarlierCounts() = runBlocking<Unit> {
        SessionRuntimeFixture(AccountRole.ADMIN).use { fixture ->
            val counts = AccountCounts(users = 2, staff = 1)
            `when`(fixture.admin.summary()).thenReturn(counts)
            fixture.runtime.organization.refreshAdminSummary()
            fixture.await { fixture.runtime.state.adminCounts == counts }
            `when`(fixture.admin.summary()).thenAnswer { throw UnknownHostException("Synthetic") }
            fixture.runtime.organization.refreshAdminSummary()
            fixture.await { fixture.runtime.state.message != null }
            assertEquals("err_summary_load error_reason_offline", fixture.runtime.state.message)
            assertEquals(counts, fixture.runtime.state.adminCounts)
        }
    }

    @Test
    fun aWrongCurrentPinCannotReplaceTheBackupPin() = runBlocking<Unit> {
        userFixture().use { fixture ->
            val runtime = fixture.runtime
            val resources = fixture.application.resources
            `when`(resources.getQuantityString(R.plurals.ui_incorrect_pin_value_attempts_remaining, 4, 4)).thenReturn("4 left")
            runtime.entrySettings.savePin("999999", "987654", "987654", true)
            fixture.await { !runtime.state.busy }
            assertEquals("4 left", runtime.state.message)
            assertTrue(runtime.store.verify("owner", "987654") is PinResult.Rejected)
            assertEquals(PinResult.Accepted, runtime.store.verify("owner", "123456"))
        }
    }

    @Test
    fun anEntryMethodThePhoneCannotUseIsNeverSelected() {
        userFixture().use { fixture ->
            val runtime = fixture.runtime
            val before = checkNotNull(runtime.enrollment)
            runtime.entrySettings.select(SafeEntryMethod.DEVICE_LOCK, "123456")
            assertEquals("entry_device_unavailable", runtime.state.message)
            assertEquals(before, runtime.enrollment)

            val withoutPin = before.copy(entryMethod = SafeEntryMethod.DEVICE_LOCK, hasAppPin = false)
            runtime.enrollment = withoutPin
            runtime.entrySettings.select(SafeEntryMethod.APP_PIN, "123456")
            assertEquals("entry_set_pin_first", runtime.state.message)
            assertEquals(withoutPin, runtime.enrollment)
            assertFalse(runtime.state.busy)
        }
    }
}
