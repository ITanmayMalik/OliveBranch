// Deleting an account needs its typed username.
package com.olive.app.ui.users.admin

import android.app.Application
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.AdminAccountSummary
import com.olive.app.support.OliveUiTestHost
import com.olive.app.ui.session.confirmsUsername
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h1200dp")
class DeleteAccountDialogTest {
    @get:Rule val compose = createComposeRule()
    private val user = AdminAccountSummary("u-1", "alex_user", AccountRole.USER, "Alex", "", "", true, false)

    @Test
    fun theButtonWorksOnlyForTheTypedUsername() {
        val typed = mutableListOf<String>()
        compose.setContent {
            OliveUiTestHost { DeleteAccountDialog(user, onDismiss = {}, inWindow = true) { typed += it } }
        }
        val confirm = compose.onNodeWithTag("admin_delete_confirm")
        val field = compose.onNode(hasSetTextAction())
        confirm.assertIsNotEnabled()
        field.performTextReplacement("alex_use")
        confirm.assertIsNotEnabled()
        field.performTextReplacement(" @Alex_User ")
        confirm.assertIsEnabled().performClick()
        assertEquals(listOf("@Alex_User"), typed)
    }

    @Test
    fun anAccountWithoutANameCannotBeConfirmedWithNothing() {
        assertFalse(confirmsUsername("", ""))
        assertFalse(confirmsUsername("@", "alex_user"))
        assertTrue(confirmsUsername("ALEX_USER", "alex_user"))
    }
}
