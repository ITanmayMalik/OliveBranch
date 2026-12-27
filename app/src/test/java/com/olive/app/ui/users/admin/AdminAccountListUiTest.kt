// Admin account list: search and filters, protected accounts, row actions and create-form validation.
package com.olive.app.ui.users.admin

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.AdminAccountSummary
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.SessionScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h3000dp")
class AdminAccountListUiTest {
    @get:Rule val compose = createComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()
    private fun text(id: Int) = context.getString(id)

    private val user = AdminAccountSummary("u-1", "alex_user", AccountRole.USER, "Alex Rivera", "alex@example.test",
        "", profileComplete = true, protected = false)
    private val staff = AdminAccountSummary("s-1", "sam_staff", AccountRole.STAFF, "Sam Helper", "sam@example.test",
        "", profileComplete = false, protected = false)
    private val admin = AdminAccountSummary("a-1", "pat_admin", AccountRole.ADMIN, "Pat Boss", "pat@example.test",
        "", profileComplete = true, protected = true)

    private fun row(username: String) = compose.onNodeWithContentDescription("$username, ", substring = true)

    private fun show(onDelete: (AdminAccountSummary) -> Unit = {}, block: () -> Unit) {
        // Safe screen keeps the preloader from asking the repository, so the seeded list is shown.
        createUiTestSession(role = AccountRole.ADMIN, screen = SessionScreen.Safe).use { handle ->
            handle.session.runtime.state.adminAccounts = listOf(user, staff, admin)
            compose.setContent { OliveUiTestHost { AdminAccounts(handle.session, {}, {}, onDelete) } }
            block()
        }
    }

    @Test
    fun searchMatchesNameAndEmailAndGivesOneAnswerWhenNothingMatches() = show {
        val search = compose.onNode(hasSetTextAction())
        search.performTextInput("  RIVERA ")
        row("alex_user").assertExists()
        row("sam_staff").assertDoesNotExist()

        search.performTextReplacement("sam@example")
        row("sam_staff").assertExists()
        row("alex_user").assertDoesNotExist()

        search.performTextReplacement("nobody")
        compose.onNodeWithText(text(R.string.ui_no_accounts_found)).assertExists()
        compose.onNodeWithText("${text(R.string.user)} (0)").assertDoesNotExist()

        compose.onNodeWithContentDescription(text(R.string.clear_search)).performClick()
        row("alex_user").assertExists()
        row("pat_admin").assertExists()
    }

    @Test
    fun roleAndSetupFiltersCombineAndAGroupCanBeCollapsed() = show {
        compose.onNodeWithText(text(R.string.ui_setup_required)).performClick()
        row("sam_staff").assertExists()
        row("alex_user").assertDoesNotExist()

        compose.onNodeWithText(text(R.string.user)).performClick()
        row("sam_staff").assertDoesNotExist()
        compose.onNodeWithText(text(R.string.admin_no_accounts_in_category)).assertExists()

        compose.onNodeWithText(text(R.string.admin_all_account_statuses)).performClick()
        row("alex_user").assertExists()
        compose.onNodeWithText("${text(R.string.user)} (1)").performClick()
        row("alex_user").assertDoesNotExist()
        compose.onNodeWithText("${text(R.string.user)} (1)").assertExists()
    }

    @Test
    fun protectedAccountsCannotBeDeletedAndOnlyUsersGetPrivateNotes() {
        val deleted = mutableListOf<AdminAccountSummary>()
        show(onDelete = { deleted += it }) {
            compose.onAllNodesWithText(text(R.string.private_note)).assertCountEquals(1)
            // The protected admin has no delete button.
            compose.onAllNodesWithText(text(R.string.ui_delete)).assertCountEquals(2)
            compose.onAllNodesWithText(text(R.string.ui_delete))[1].performClick()
            compose.runOnIdle { assertEquals(listOf(staff), deleted) }
        }
    }
}
