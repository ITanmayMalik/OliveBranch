package com.olive.app.ui.session

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.data.account.*
import com.olive.app.support.SessionRuntimeFixture
import com.olive.app.ui.users.shared.navigation.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AccountSignInControllerTest {
    private val identity=AccountIdentity("new-owner","fixture_owner")
    private val profile=UserProfile("fixture_owner","Synthetic owner","","","2000-01-01","English","","Edmonton","",address=DeliveryAddress(city="Edmonton"))
    private fun fixture(role:AccountRole=AccountRole.USER)=SessionRuntimeFixture(role,dispatcher=Dispatchers.Default).also {
        it.runtime.enrollment=null
        it.runtime.state.screen=SessionScreen.ReturningCredentials
    }
    @Test
    fun missingCredentialsAndStaleFormsCannotCallAuthentication() {
        fixture().use { f ->
            f.runtime.accountSignIn.authenticate("","password",false)
            assertEquals(CredentialFieldError.InvalidUsername,f.runtime.state.credentialFieldError)
            f.runtime.accountSignIn.authenticate("fixture_owner","",false)
            assertEquals(CredentialFieldError.IncorrectPassword,f.runtime.state.credentialFieldError)
            f.runtime.state.screen=SessionScreen.Cover
            f.runtime.accountSignIn.authenticate("fixture_owner","Secret!1234",false)
            runBlocking { verify(f.accounts,never()).authenticate(anyString(),anyString(),any<AccountRole>() ?: AccountRole.USER) }
        }
    }
    @Test
    fun missingProfileReturnsToSetupAndCompleteUserProfileAsksForItsPrivateEntryMethod()=runBlocking<Unit> {
        fixture().use { f ->
            `when`(f.accounts.authenticate("fixture_owner","Secret!1234",AccountRole.USER)).thenAnswer { Thread.sleep(20);identity }
            `when`(f.accounts.profile(identity)).thenReturn(null)
            f.runtime.accountSignIn.authenticate("fixture_owner","Secret!1234",false)
            f.await { !f.runtime.state.busy }
            assertEquals(SessionScreen.ProfileSetup,f.runtime.state.screen)
            assertEquals(identity,f.runtime.pendingIdentity)
            f.runtime.state.screen=SessionScreen.ReturningCredentials
            `when`(f.accounts.profile(identity)).thenReturn(profile)
            f.runtime.accountSignIn.authenticate("fixture_owner","Secret!1234",false)
            f.await { !f.runtime.state.busy }
            assertEquals(SessionScreen.TriggerSetup,f.runtime.state.screen)
            f.runtime.state.screen=SessionScreen.ReturningCredentials
            `when`(f.accounts.profile(identity)).thenReturn(profile.copy(triggerHash="saved-trigger-hash"))
            f.runtime.accountSignIn.authenticate("fixture_owner","Secret!1234",false)
            f.await { !f.runtime.state.busy }
            assertEquals(SessionScreen.DevicePin,f.runtime.state.screen)
        }
    }
    @Test
    fun wrongPasswordAndTakenUsernameHaveFieldSpecificErrorsAndReleaseBusyState()=runBlocking<Unit> {
        fixture().use { f ->
            `when`(f.accounts.authenticate("fixture_owner","wrong",AccountRole.USER)).thenAnswer { Thread.sleep(20);throw FirebaseAuthInvalidCredentialsException("ERROR_INVALID_CREDENTIAL","Incorrect password") }
            f.runtime.accountSignIn.authenticate("fixture_owner","wrong",false)
            f.await { !f.runtime.state.busy }
            assertEquals(CredentialFieldError.IncorrectPassword,f.runtime.state.credentialFieldError)
            f.runtime.state.screen=SessionScreen.NewCredentials
            `when`(f.accounts.create("fixture_owner","Secret!1234",AccountRole.USER)).thenAnswer { Thread.sleep(20);error("Username unavailable") }
            f.runtime.accountSignIn.authenticate("fixture_owner","Secret!1234",true)
            f.await { !f.runtime.state.busy }
            assertEquals(CredentialFieldError.UsernameTaken,f.runtime.state.credentialFieldError)
        }
    }
    @Test
    fun genericRegistrationRejectionStillHighlightsTheUsername() = runBlocking<Unit> {
        fixture().use { f ->
            f.runtime.state.screen = SessionScreen.NewCredentials
            val failure = mock(FirebaseFunctionsException::class.java)
            `when`(failure.code).thenReturn(FirebaseFunctionsException.Code.INVALID_ARGUMENT)
            `when`(failure.message).thenReturn("Choose another username.")
            `when`(f.accounts.create("fixture_owner", "Secret!1234", AccountRole.USER)).thenAnswer { throw failure }
            f.runtime.accountSignIn.authenticate("fixture_owner", "Secret!1234", true)
            f.await { f.runtime.state.credentialFieldError == CredentialFieldError.UsernameTaken }
            assertEquals(CredentialFieldError.UsernameTaken, f.runtime.state.credentialFieldError)
        }
    }
    @Test
    fun everyLoginThatDoesNotMatchReadsTheSameSoAccountsCannotBeDiscovered()=runBlocking<Unit> {
        fun denied(code:FirebaseFunctionsException.Code)=mock(FirebaseFunctionsException::class.java).also { `when`(it.code).thenReturn(code) }
        val failures=listOf(
            FirebaseAuthInvalidCredentialsException("ERROR_WRONG_PASSWORD","Synthetic wrong password"),
            FirebaseAuthInvalidUserException("ERROR_USER_NOT_FOUND","Synthetic missing user"),
            FirebaseAuthInvalidUserException("ERROR_USER_DISABLED","Synthetic disabled user"),
            denied(FirebaseFunctionsException.Code.NOT_FOUND),
            denied(FirebaseFunctionsException.Code.PERMISSION_DENIED),
        )
        fixture(AccountRole.STAFF).use { f ->
            for(failure in failures) {
                doAnswer { throw failure }.`when`(f.accounts).authenticate("fixture_owner","wrong",AccountRole.STAFF)
                f.runtime.accountSignIn.authenticate("fixture_owner","wrong",false)
                f.await { !f.runtime.state.busy }
                assertEquals("err_login_mismatch",f.runtime.state.message)
                assertEquals(CredentialFieldError.IncorrectPassword,f.runtime.state.credentialFieldError)
            }
        }
    }
    @Test
    fun otherSignInFailuresNameTheirCauseWithoutBlamingThePasswordOrShowingRawText()=runBlocking<Unit> {
        fixture().use { f ->
            for((failure,expected) in listOf(
                FirebaseNetworkException("Synthetic detail") to "err_sign_in error_reason_offline",
                FirebaseTooManyRequestsException("Synthetic detail") to "err_sign_in error_reason_too_many",
                IllegalStateException("This account is registered under a different account type.") to "err_account_type",
                RuntimeException("Synthetic detail") to "err_sign_in error_reason_unknown",
            )) {
                doAnswer { throw failure }.`when`(f.accounts).authenticate("fixture_owner","Secret!1234",AccountRole.USER)
                f.runtime.accountSignIn.authenticate("fixture_owner","Secret!1234",false)
                f.await { !f.runtime.state.busy }
                assertEquals(expected,f.runtime.state.message)
                assertNull(f.runtime.state.credentialFieldError)
            }
            f.runtime.state.screen=SessionScreen.NewCredentials
            val refused=mock(FirebaseFunctionsException::class.java)
            `when`(refused.code).thenReturn(FirebaseFunctionsException.Code.RESOURCE_EXHAUSTED)
            `when`(refused.message).thenReturn("Synthetic server detail")
            `when`(f.accounts.create("fixture_owner","Secret!1234",AccountRole.USER)).thenAnswer { throw refused }
            f.runtime.accountSignIn.authenticate("fixture_owner","Secret!1234",true)
            f.await { !f.runtime.state.busy }
            assertEquals("err_create_account error_reason_too_many",f.runtime.state.message)
            // A server that is down must not read as a taken username.
            `when`(refused.code).thenReturn(FirebaseFunctionsException.Code.UNAVAILABLE)
            `when`(refused.message).thenReturn("UNAVAILABLE")
            f.runtime.accountSignIn.authenticate("fixture_owner","Secret!1234",true)
            f.await { !f.runtime.state.busy }
            assertEquals("err_create_account error_reason_unavailable",f.runtime.state.message)
            assertNull(f.runtime.state.credentialFieldError)
        }
    }
    @Test
    fun unprovisionedOrganizationAccountsAndRoleMismatchesAreSignedOut()=runBlocking<Unit> {
        fixture(AccountRole.STAFF).use { f ->
            `when`(f.accounts.authenticate("fixture_owner","Secret!1234",AccountRole.STAFF)).thenAnswer { Thread.sleep(20);identity }
            `when`(f.accounts.profile(identity)).thenReturn(null)
            f.runtime.accountSignIn.authenticate("fixture_owner","Secret!1234",false)
            f.await { !f.runtime.state.busy }
            assertNull(f.runtime.pendingIdentity)
            verify(f.accounts).signOut()
            assertTrue(f.runtime.state.message.orEmpty().contains("not_been_provisioned"))
            `when`(f.accounts.profile(identity)).thenReturn(profile)
            f.runtime.accountSignIn.authenticate("fixture_owner","Secret!1234",false)
            f.await { !f.runtime.state.busy }
            verify(f.accounts,times(2)).signOut()
            assertTrue(f.runtime.state.message.orEmpty().contains("registered_as"))
        }
    }

    @Test
    fun completedSafeContactAndStaffProfilesReturnToTheirOwnWorkspaces() = runBlocking<Unit> {
        SessionRuntimeFixture(dispatcher = Dispatchers.Default, localMode = true).use { fixture ->
            for ((role, screen) in listOf(AccountRole.SAFE_CONTACT to SessionScreen.Safe, AccountRole.STAFF to SessionScreen.Portal)) {
                val session = fixture.runtime
                val password = "Synthetic!123"
                val restored = profile.copy(role = role, email = "fixture@example.test")
                val account = identity.copy(uid = "fixture-${role.name.lowercase()}")
                session.enrollment = null
                session.state.accountRole = role
                session.state.screen = SessionScreen.ReturningCredentials
                session.safePageHistory.add(SafePage.Messages)
                `when`(fixture.accounts.authenticate(account.username, password, role)).thenReturn(account)
                `when`(fixture.accounts.profile(account)).thenReturn(restored)

                session.accountSignIn.authenticate(account.username, password, false)
                fixture.await { !session.state.busy }
                assertEquals(AppLockStage.Setup, session.appLock.stage)
                session.appLock.savePin("4826", "4826")
                fixture.await { !session.appLock.busy }
                assertEquals("Role $role returned ${session.state.message}", screen, session.state.screen)
                assertEquals(account.uid, session.enrollment?.uid)
                assertEquals(role, session.enrollment?.role)
                assertEquals(restored, session.state.profile)
                assertTrue(session.safePageHistory.isEmpty())
                if (role == AccountRole.SAFE_CONTACT) assertEquals(SafePage.Home, session.state.page)
            }
        }
    }
}
