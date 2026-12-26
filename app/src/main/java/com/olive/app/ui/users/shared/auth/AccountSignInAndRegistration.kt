// All safe app roles, shows sign in and registration for every account role.
package com.olive.app.ui.users.shared.auth

import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.ui.users.shared.onboarding.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Login
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.olive.app.R
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olive.app.security.InputPolicy
import com.olive.app.ui.users.user.account.*
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.runtime.saveable.rememberSaveable
import com.olive.app.data.account.AccountRole


/**
 * Returns the Material icon representing the given [AccountRole] on the Welcome screen.
 *
 * @param role Account role determining workspace permissions.
 * @return The Material [ImageVector] representing [role].
 */
private fun welcomeRoleIcon(role: AccountRole): ImageVector = when (role) {
    AccountRole.USER -> Icons.Outlined.PersonOutline
    AccountRole.SAFE_CONTACT -> Icons.Outlined.Group
    AccountRole.STAFF -> Icons.Outlined.SupportAgent
    AccountRole.ADMIN -> Icons.Outlined.Badge
}

/**
 * ALL ACCOUNT TYPES, role selection routes each person into the correct onboarding path. USER and SAFE CONTACT can create accounts here. STAFF and ADMIN use administrator-issued logins.
 *
 * @param session Shared session view model owning application state and actions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Welcome(session: SessionViewModel) {
    val uiText = rememberResourceText()
    var roleOpen by remember { mutableStateOf(false) }
    val role = session.account.role
    val isOrg = role in setOf(AccountRole.STAFF, AccountRole.ADMIN)
    val scrollState = rememberScrollState()
    val headingFocus = remember { FocusRequester() }
    // Moves TalkBack focus to the Welcome heading when the screen opens.
    LaunchedEffect(Unit) {
        withFrameNanos { }
        headingFocus.requestFocusSafely()
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val hasBoundedHeight = constraints.hasBoundedHeight
        val minContentHeight = (maxHeight - 120.dp).coerceAtLeast(0.dp)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .oliveScrollbar(scrollState)
                .verticalScroll(scrollState)
                .padding(horizontal = OliveSpace.lg)
                // The 76dp Quick exit strip under the page already keeps the last item clear of Quick exit.
                .padding(top = OliveSpace.xxl, bottom = OliveSpace.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .then(if (hasBoundedHeight) Modifier.heightIn(min = minContentHeight) else Modifier),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(OliveSpace.lg, Alignment.CenterVertically),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                ) {
                    // A soft Expressive shape with the olive logo, no shadow.
                    Box(
                        modifier = Modifier.size(104.dp).background(OliveTint.Mint.soft, OliveShapes.Flower),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painter = painterResource(R.drawable.welcome_olive_logo),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.size(60.dp),
                        )
                    }
                    Text(
                        text = if (isOrg) uiText(R.string.olive_tree) else uiText(R.string.olive_branch),
                        fontFamily = FontFamily.Serif,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = uiText(R.string.welcome),
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .focusRequester(headingFocus)
                            .focusable()
                            .semantics { heading() },
                    )
                    Text(
                        text = uiText(R.string.first_choose_what_kind_of_account_you_use),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Muted,
                        textAlign = TextAlign.Center,
                    )
                }
                ModeNotice(session)
                // Account choices sit on a colour block, as white cards on top of it.
                OliveBlock(OliveTint.Sky) {
                OliveSection {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(OliveSpace.lg),
                        verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
                    ) {
                        ExposedDropdownMenuBox(
                            expanded = roleOpen,
                            onExpandedChange = { roleOpen = !roleOpen },
                        ) {
                            OutlinedTextField(
                                value = role.localizedTitle(uiText),
                                onValueChange = {},
                                readOnly = true,
                                singleLine = true,
                                shape = oliveCorners(14.dp),
                                colors = oliveTextFieldColors(),
                                label = { Text(stringResource(R.string.account_type)) },
                                leadingIcon = {
                                    Icon(
                                        welcomeRoleIcon(role),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(roleOpen) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                    .semantics {
                                        stateDescription = uiText(
                                            if (roleOpen) R.string.role_picker_expanded else R.string.role_picker_collapsed
                                        )
                                    }
                                    .testTag("account_role"),
                            )
                            ExposedDropdownMenu(
                                expanded = roleOpen,
                                onDismissRequest = { roleOpen = false },
                            ) {
                                AccountRole.entries.forEach { option ->
                                    DropdownMenuItem(
                                        leadingIcon = {
                                            Icon(
                                                welcomeRoleIcon(option),
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        },
                                        trailingIcon = if (option == role) {
                                            {
                                                Icon(
                                                    Icons.Outlined.Check,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        } else null,
                                        text = {
                                            Column {
                                                Text(option.localizedTitle(uiText))
                                                Text(
                                                    option.localizedDescription(uiText),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = Muted,
                                                )
                                            }
                                        },
                                        onClick = {
                                            session.account.selectRole(option)
                                            roleOpen = false
                                        },
                                        modifier = Modifier.testTag("role_${option.name.lowercase()}"),
                                    )
                                }
                            }
                        }
                        Text(
                            text = role.localizedDescription(uiText),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Muted,
                        )
                        // Users and safe contacts can create accounts here. Organization accounts are created by an admin.
                        if (role == AccountRole.USER || role == AccountRole.SAFE_CONTACT) {
                            Button(
                                onClick = session.account::chooseNew,
                                enabled = !session.account.busy,
                                shape = oliveCorners(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .testTag("new_user"),
                            ) {
                                Icon(
                                    Icons.Outlined.PersonAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(R.string.create_a_new_account),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                )
                            }
                            OutlinedButton(
                                onClick = session.account::chooseReturning,
                                enabled = !session.account.busy,
                                shape = oliveCorners(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .testTag("returning_user"),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.Login,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(R.string.sign_in_to_an_existing_account),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                )
                            }
                        } else {
                            Text(
                                uiText(
                                    R.string.ui_value_accounts_are_created_by_an_administrator_sign_in_with_your_,
                                    role.localizedTitle(uiText),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = Muted,
                            )
                            Button(
                                onClick = session.account::chooseReturning,
                                enabled = !session.account.busy,
                                shape = oliveCorners(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .testTag("returning_user"),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.Login,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(R.string.sign_in),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                )
                            }
                        }
                        Status(session)
                    }
                }
                }
                if (role == AccountRole.USER) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            Icons.Outlined.Lock,
                            contentDescription = null,
                            tint = Muted,
                            modifier = Modifier.padding(top = 2.dp).size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.v4_exit_tip),
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted,
                            textAlign = TextAlign.Start,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * ALL ACCOUNT TYPES, username/password sign in. New-account creation is available only to USER and SAFE CONTACT. UI sizing/text, credential fields use the shared full width field size. Password guidance uses bodySmall and Muted.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
internal fun Credentials(session: SessionViewModel, create: Boolean) {
    val uiText = rememberResourceText()
    // Deliberately not rememberSaveable, passwords never enter Android saved-state bundles.
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf(false) }
    var shakeAttempt by rememberSaveable(create) { mutableIntStateOf(0) }
    val combinedShakeTrigger = shakeAttempt + session.account.inputErrorVersion
    val organizationLogin =
        !create && session.account.role in setOf(AccountRole.STAFF, AccountRole.ADMIN)
    val usernameValid =
        if (organizationLogin && '@' in username) android.util.Patterns.EMAIL_ADDRESS.matcher(
            username.trim()
        ).matches()
        else if (create) InputPolicy.validUsername(username) else InputPolicy.validExistingUsername(
            username
        )
    val passwordValid =
        if (create) InputPolicy.validAccountPassword(password, username) else password.isNotEmpty()
    val confirmationValid = !create || (confirm.isNotEmpty() && confirm == password)
    val completed =
        listOf(usernameValid, passwordValid, confirmationValid).take(if (create) 3 else 2)
            .count { it }
    val stages = when {
        create && session.account.role == AccountRole.USER -> 6
        create && session.account.role == AccountRole.SAFE_CONTACT -> 4
        !create && session.account.role == AccountRole.USER -> 2
        else -> 1
    }
    val totalRequired = when {
        create && session.account.role == AccountRole.USER -> 9
        create && session.account.role == AccountRole.SAFE_CONTACT -> 6
        !create && session.account.role == AccountRole.USER -> 4
        else -> 2
    }
    val usernameError = when {
        session.account.credentialFieldError == CredentialFieldError.UsernameTaken -> uiText(R.string.err_username_taken)
        submitted && create && !InputPolicy.usernameHasLetter(username) -> uiText(R.string.ui_at_least_1_letter)
        submitted && !usernameValid -> uiText(
            when {
                organizationLogin && '@' in username -> R.string.err_email_login
                create -> R.string.err_username_new
                else -> R.string.err_username_existing
            }
        )
        else -> null
    }
    val passwordError = when {
        session.account.credentialFieldError == CredentialFieldError.IncorrectPassword && password.isNotEmpty() ->
            uiText(R.string.err_login_mismatch)
        submitted && create && !InputPolicy.passwordExcludesUsername(
            password,
            username
        ) -> uiText(R.string.password_excludes_username)

        submitted && !passwordValid -> uiText(
            if (create) R.string.ui_use_8_24_characters_with_a_letter_number_and_special_character
            else R.string.err_password_missing
        )

        else -> null
    }
    val confirmError =
        if (create && submitted && !confirmationValid) uiText(R.string.ui_passwords_differ) else null
    FormColumn {
        OnboardingTitle(
            if (create) uiText(
                R.string.ui_create_your_value_account,
                session.account.role.localizedTitle(uiText)
            ) else uiText(R.string.ui_value_sign_in, session.account.role.localizedTitle(uiText)),
            if (organizationLogin) uiText(R.string.v4_org_sign_in) else "",
            if (session.account.role in setOf(
                    AccountRole.STAFF,
                    AccountRole.ADMIN
                )
            ) uiText(R.string.olive_tree) else uiText(R.string.olive_branch)
        )
        ModeNotice(session)
        if (stages > 1) OnboardingProgress(
            completed, totalRequired, 0, stages,
            List(stages) { index -> index == 0 && usernameValid && passwordValid && confirmationValid })
        if (!create) {
            OnboardingGroup {
                Field(
                    if (organizationLogin) uiText(R.string.ui_username_or_email) else uiText(R.string.username),
                    username,
                    "username",
                    enabled = !session.account.busy,
                    error = usernameError,
                    shakeTrigger = combinedShakeTrigger
                ) {
                    username = it.take(254)
                    submitted = false
                    session.account.clearCredentialError()
                }
                HorizontalDivider(color = OliveHairline, thickness = 0.5.dp)
                Field(
                    uiText(R.string.password),
                    password,
                    "password",
                    secret = true,
                    showSecretToggle = true,
                    enabled = !session.account.busy,
                    error = passwordError,
                    newPassword = false,
                    shakeTrigger = combinedShakeTrigger
                ) {
                    password = it.take(128)
                    submitted = false
                    session.account.clearCredentialError()
                }
            }
        } else {
            OnboardingGroup {
                Field(
                    uiText(R.string.username),
                    username,
                    "username",
                    enabled = !session.account.busy,
                    error = usernameError,
                    shakeTrigger = combinedShakeTrigger
                ) {
                    username = it.take(24)
                    submitted = false
                    session.account.clearCredentialError()
                }
                // UI spacing, keep related validation bullets close together below their input field.
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    RequirementBullet(
                        uiText(R.string.ui_8_24_characters),
                        username.length in 8..24,
                        username.isNotEmpty()
                    )
                    RequirementBullet(
                        uiText(R.string.ui_letters_numbers_or),
                        username.matches(Regex("[A-Za-z0-9_]+")),
                        username.isNotEmpty()
                    )
                    RequirementBullet(
                        uiText(R.string.ui_at_least_1_letter),
                        InputPolicy.usernameHasLetter(username),
                        username.isNotEmpty()
                    )
                }
            }
            OnboardingGroup {
                Field(
                    uiText(R.string.password),
                    password,
                    "password",
                    secret = true,
                    showSecretToggle = true,
                    enabled = !session.account.busy,
                    error = passwordError,
                    newPassword = true,
                    shakeTrigger = combinedShakeTrigger
                ) {
                    password = it.take(24)
                    submitted = false
                    session.account.clearCredentialError()
                }
                // UI spacing, password requirements read as one compact list.
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    RequirementBullet(
                        uiText(R.string.ui_8_24_characters),
                        InputPolicy.passwordHasValidLength(password),
                        password.isNotEmpty()
                    )
                    RequirementBullet(
                        uiText(R.string.ui_at_least_1_letter),
                        InputPolicy.passwordHasLetter(password),
                        password.isNotEmpty()
                    )
                    RequirementBullet(
                        uiText(R.string.ui_at_least_1_number),
                        InputPolicy.passwordHasNumber(password),
                        password.isNotEmpty()
                    )
                    RequirementBullet(
                        uiText(R.string.ui_at_least_1_special_character),
                        InputPolicy.passwordHasSpecialCharacter(password),
                        password.isNotEmpty()
                    )
                    RequirementBullet(
                        uiText(R.string.password_excludes_username),
                        InputPolicy.passwordExcludesUsername(password, username),
                        password.isNotEmpty()
                    )
                }
                HorizontalDivider(color = OliveHairline, thickness = 0.5.dp)
                Field(
                    uiText(R.string.confirm_password),
                    confirm,
                    "confirm_password",
                    secret = true,
                    showSecretToggle = true,
                    enabled = !session.account.busy,
                    error = confirmError,
                    shakeTrigger = combinedShakeTrigger
                ) {
                    confirm = it.take(24)
                    submitted = false
                    session.account.clearCredentialError()
                }
                RequirementBullet(
                    uiText(R.string.ui_passwords_match),
                    confirmationValid,
                    password.isNotEmpty() || confirm.isNotEmpty()
                )
            }
        }
        Status(session, showMessage = session.account.credentialFieldError == null)
        val focus = LocalFocusManager.current
        OnboardingNavigation(
            session.navigation::back, {
                submitted = true
                if (usernameValid && passwordValid && confirmationValid) {
                    // Close the keyboard so the progress under the form is visible at once.
                    focus.clearFocus()
                    session.account.authenticate(username, password, create)
                } else {
                    shakeAttempt += 1
                }
            }, nextTag = "credentials_submit", enabled = !session.account.busy,
            nextLabel = when {
                session.account.busy -> uiText(if (create) R.string.fb_branch_creating else R.string.fb_branch_signing_in)
                create -> uiText(R.string.create_account)
                else -> uiText(R.string.sign_in)
            }
        )
    }
}
