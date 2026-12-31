// Shows account records and controls for admins.
package com.olive.app.ui.users.admin

import com.olive.app.ui.users.staff.reasonedText
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveIconButton as IconButton
import androidx.compose.ui.platform.testTag
import com.olive.app.data.account.DeliveryAddress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.security.InputPolicy
import com.olive.app.data.account.AccountCounts
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.AdminAccountDraft
import com.olive.app.data.account.AdminAccountSummary
import com.olive.app.data.messaging.DirectoryUser
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.users.shared.messaging.PrivateContactNoteDialog
import com.olive.app.ui.users.shared.navigation.*


/**
 * Admin account management shows this admin accounts view so the user can view its details and use its actions.
 *
 * @param session Shared session view model owning application state and actions.
 * @param onBack Callback invoked when the user navigates back.
 * @param onCreate Called when the user starts creating a new account.
 * @param onDelete Called with the account the user asks to delete.
 */
@Composable
internal fun AdminAccounts(
    session: SessionViewModel,
    onBack: () -> Unit,
    onCreate: () -> Unit,
    onDelete: (AdminAccountSummary) -> Unit
) {
    val uiText = rememberResourceText()
    LaunchedEffect(session.coverAccountId) { session.ensureAdminAccounts() }
    var noteTarget by remember { mutableStateOf<DirectoryUser?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    var status by rememberSaveable { mutableIntStateOf(0) }
    // Saved by name so the choice survives recreation; null means every role.
    var roleFilter by rememberSaveable { mutableStateOf<String?>(null) }
    val expandedRoles = remember {
        mutableStateMapOf<AccountRole, Boolean>().apply {
            AccountRole.entries.forEach { role -> put(role, true) }
        }
    }
    val listState = rememberLazyListState()
    var lastStatus by remember { mutableIntStateOf(status) }
    LaunchedEffect(status) {
        if (status != lastStatus) {
            lastStatus = status
            listState.scrollToItem(0)
        }
    }
    Column(Modifier.fillMaxSize()) {
        AdminTopBar(
            backDescription = uiText(R.string.ui_back),
            onBack = onBack,
            scrolled = listState.canScrollBackward,
            actions = {
                OutlinedButton(onClick = session::refreshAdminAccounts, enabled = !session.busy) {
                    Text(stringResource(R.string.refresh))
                }
            },
        )
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = OliveSpace.lg),
            state = listState,
            contentPadding = PaddingValues(bottom = 96.dp),
        ) {
            item("account_header") {
                OliveLargeTitle(title = stringResource(R.string.accounts))
            }
            item("account_actions") {
                Button(
                    onClick = onCreate,
                    enabled = !session.busy,
                    modifier = Modifier.fillMaxWidth().padding(top = OliveSpace.lg).heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Outlined.PersonAdd, contentDescription = null, Modifier.size(24.dp))
                    Spacer(Modifier.width(OliveSpace.sm))
                    Text(stringResource(R.string.create_account))
                }
            }
            item("account_filters") {
                OliveSection(Modifier.padding(top = OliveSpace.lg)) {
                    Column(Modifier.fillMaxWidth().padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                        OutlinedTextField(
                            value = search,
                            onValueChange = { search = it },
                            label = { Text(uiText(R.string.admin_search_accounts)) },
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            trailingIcon = if (search.isEmpty()) null else ({
                                IconButton(onClick = { search = "" }) {
                                    Icon(Icons.Outlined.Close, stringResource(R.string.clear_search))
                                }
                            }),
                            singleLine = true,
                            shape = OlivePill,
                            colors = oliveTextFieldColors(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                            verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                        ) {
                            listOf(R.string.admin_all_account_statuses, R.string.ui_setup_complete, R.string.ui_setup_required)
                                .forEachIndexed { index, label ->
                                    val full = uiText(label)
                                    OliveFilterChip(
                                        selected = status == index,
                                        onClick = { status = index },
                                        // The setup labels carry a leading separator; hide it on screen only.
                                        label = {
                                            Text(
                                                full.withoutSeparator(),
                                                modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(full) },
                                            )
                                        },
                                    )
                                }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = OliveHairline)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                            verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                        ) {
                            OliveFilterChip(
                                selected = roleFilter == null,
                                onClick = { roleFilter = null },
                                label = { Text(stringResource(R.string.admin_all_roles)) },
                            )
                            AccountRole.entries.forEach { role ->
                                OliveFilterChip(
                                    selected = roleFilter == role.name,
                                    onClick = { roleFilter = role.name },
                                    label = { Text(role.localizedTitle(uiText)) },
                                )
                            }
                        }
                    }
                }
            }
            if (session.showAdminAccountsSkeleton) {
                item("loading_accounts") {
                    LoadingSkeleton(SkeletonLayout.Accounts, Modifier.fillMaxWidth().padding(top = OliveSpace.lg), rows = 3)
                }
                return@LazyColumn
            }
            if (session.adminAccounts.isEmpty() && session.adminAccountsError == null) item("no_accounts") {
                OliveEmptyState(Icons.Outlined.People, uiText(R.string.ui_no_accounts_found), "")
            }
            val matches = session.adminAccounts.filter {
                (roleFilter == null || it.role.name == roleFilter) &&
                    (status == 0 || it.profileComplete == (status == 1)) &&
                    listOf(it.username, it.fullName, it.email).any { value -> value.contains(search.trim(), ignoreCase = true) }
            }
            // One clear answer for a search with no hits, instead of a row of empty groups.
            val noHits = search.isNotBlank() && matches.isEmpty() && session.adminAccounts.isNotEmpty()
            if (noHits) item("no_matches") {
                OliveEmptyState(Icons.Outlined.Search, uiText(R.string.ui_no_accounts_found), "")
            }
            AccountRole.entries.filter { !noHits && (roleFilter == null || it.name == roleFilter) }.forEach { role ->
                val accounts = matches.filter { it.role == role }
                item("role_${role.name}") {
                    AccountRoleHeader(
                        role = role,
                        accountCount = accounts.size,
                        expanded = expandedRoles[role] != false,
                        onExpandedChange = { expandedRoles[role] = it },
                        modifier = Modifier.animateItem(),
                    )
                }
                if (expandedRoles[role] != false && accounts.isEmpty()) item("empty_${role.name}") {
                    Text(
                        stringResource(R.string.admin_no_accounts_in_category),
                        modifier = Modifier.animateItem().padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Muted,
                    )
                }
                if (expandedRoles[role] != false) itemsIndexed(accounts, key = { _, account -> account.uid }) { index, account ->
                    AccountRow(
                        modifier = Modifier.animateItem(),
                        account = account,
                        first = index == 0,
                        last = index == accounts.lastIndex,
                        enabled = !session.busy,
                        onNote = if (role == AccountRole.USER) ({
                            noteTarget = DirectoryUser(account.uid, account.username)
                        }) else null,
                        onDelete = { onDelete(account) },
                        onRestore = { session.restoreManagedAccount(account) },
                    )
                }
            }
            item("account_status") {
                session.adminAccountsError?.let {
                    AccessibleMessage(
                        reasonedText(it, session.runtime.adminPreloader.accountsErrorReason),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Status(session)
            }
        }
    }
    noteTarget?.let { target ->
        PrivateContactNoteDialog(session, listOf(target), onDismiss = { noteTarget = null })
    }
}

/**
 * Admin account management groups accounts by role so a large organization list stays easy to scan.
 *
 * @param role Account role determining workspace permissions.
 * @param expanded Whether the expandable section is currently open.
 * @param onExpandedChange Called when expanded change is triggered.
 */
@Composable
private fun AccountRoleHeader(
    role: AccountRole,
    accountCount: Int,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiText = rememberResourceText()
    // A white group card with a coloured shape icon for the role.
    val family = oliveTintOf(role.chipTint())
    OliveActionSurface(
        onClick = { onExpandedChange(!expanded) },
        modifier = modifier.fillMaxWidth().padding(top = OliveSpace.xl, bottom = OliveSpace.sm).semantics { heading() },
        shape = MaterialTheme.shapes.large,
        color = ElevatedPaper,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            if (family != null) OliveShapeIcon(role.icon(), family, size = 48.dp)
            Text("${role.localizedTitle(uiText)} ($accountCount)", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            Icon(
                if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
            )
        }
    }
}

/**
 * Shows user, trusted contact, staff, and admin totals as accessible cards.
 */
@Composable
internal fun AccountCountGrid(counts: AccountCounts) {
    val uiText = rememberResourceText()
    val values = listOf(
        uiText(R.string.ui_users) to counts.users,
        uiText(R.string.ui_safe_contacts) to counts.safeContacts,
        uiText(R.string.staff) to counts.staff,
        uiText(R.string.ui_admins) to counts.admins
    )
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        // Each total keeps its role's icon colour.
        val blocks = listOf(OliveTileColor.Leaf, OliveTileColor.Teal, OliveTileColor.Sky, OliveTileColor.Plum)
        values.chunked(2).zip(listOf(AccountRole.USER, AccountRole.SAFE_CONTACT, AccountRole.STAFF, AccountRole.ADMIN)
            .mapIndexed { index, role -> role.icon() to blocks[index] }.chunked(2)).forEach { (row, styles) -> AdminStatRow(row, styles) }
    }
}

/** The setup labels start with a separator meant for one-line text; chips show them without it. */
private fun String.withoutSeparator(): String = trim().removePrefix("\u00B7").trim()

/**
 * Shows one managed account and the actions allowed for it, as one row of its role's grouped card.
 *
 * @param first Whether this row opens the group.
 * @param last Whether this row closes the group.
 * @param enabled Whether this feature or control is currently enabled.
 * @param onNote Called when note is triggered.
 * @param onDelete Called with this account when the user asks to delete it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountRow(
    modifier: Modifier,
    account: AdminAccountSummary,
    first: Boolean,
    last: Boolean,
    enabled: Boolean,
    onNote: (() -> Unit)?,
    onDelete: () -> Unit,
    onRestore: () -> Unit,
) {
    val uiText = rememberResourceText()
    val pending = if (account.eraseAt <= 0L) null else stringResource(
        R.string.account_delete_pending,
        java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
            .format(java.util.Date(account.eraseAt)),
    )
    val setup = if (account.profileComplete) uiText(R.string.ui_setup_complete) else uiText(R.string.ui_setup_required)
    val roleStatus = account.role.localizedTitle(uiText) + setup
    val accountSummary = listOfNotNull(
        account.username,
        roleStatus,
        account.fullName.takeIf { it.isNotBlank() },
        if (account.role == AccountRole.STAFF) uiText(R.string.assigned_users_count, account.assignedUsers) else null,
        account.email.takeIf { it.isNotBlank() },
        uiText(R.string.ui_protected).takeIf { account.protected },
        pending,
    ).joinToString(", ")
    val card = MaterialTheme.shapes.large
    val flat = CornerSize(0.dp)
    val shape = card.copy(
        topStart = if (first) card.topStart else flat,
        topEnd = if (first) card.topEnd else flat,
        bottomEnd = if (last) card.bottomEnd else flat,
        bottomStart = if (last) card.bottomStart else flat,
    )
    Surface(
        modifier.fillMaxWidth().oliveLayer(OliveLevel.Group, shape, rim = false),
        shape = shape,
        color = ElevatedPaper,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column {
            Column(Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                ) {
                    OliveAvatar(account.username)
                    Column(
                        Modifier.weight(1f).clearAndSetSemantics { contentDescription = accountSummary },
                        verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                    ) {
                        Text(account.username, style = MaterialTheme.typography.titleMedium)
                        if (account.fullName.isNotBlank()) Text(account.fullName, style = MaterialTheme.typography.bodyMedium)
                        if (account.email.isNotBlank()) Text(
                            account.email,
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted
                        )
                        if (account.role == AccountRole.STAFF) Text(
                            uiText(R.string.assigned_users_count, account.assignedUsers),
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted,
                        )
                        if (pending != null) Text(
                            pending,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                            verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                        ) {
                            OliveChip(account.role.localizedTitle(uiText), tint = account.role.chipTint())
                            OliveChip(
                                setup.withoutSeparator(),
                                icon = if (account.profileComplete) Icons.Outlined.CheckCircle else Icons.Outlined.Schedule,
                                tint = if (account.profileComplete) OliveTileColor.Leaf else OliveTileColor.Honey,
                            )
                            if (account.protected) OliveChip(
                                uiText(R.string.ui_protected),
                                icon = Icons.Outlined.Lock,
                                tint = OliveTileColor.Rose,
                            )
                        }
                    }
                }
                if (onNote != null || !account.protected || pending != null) FlowRow(
                    Modifier.fillMaxWidth().padding(top = OliveSpace.sm),
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                ) {
                    if (onNote != null) OutlinedButton(
                        onClick = onNote,
                        enabled = enabled,
                    ) { Text(stringResource(R.string.private_note)) }
                    if (pending != null) OutlinedButton(
                        onClick = onRestore,
                        enabled = enabled,
                        modifier = Modifier.testTag("admin_restore_${account.username}"),
                    ) { Text(stringResource(R.string.account_restore)) }
                    else if (!account.protected) OliveDestructiveButton(
                        onClick = onDelete,
                        enabled = enabled,
                    ) { Text(uiText(R.string.ui_delete)) }
                }
            }
            if (!last) HorizontalDivider(Modifier.padding(start = OliveSpace.lg), thickness = 0.5.dp, color = OliveHairline)
        }
    }
}


/** Same role, same icon. */
private fun AccountRole.icon() = when (this) {
    AccountRole.USER -> Icons.Outlined.Person
    AccountRole.SAFE_CONTACT -> Icons.Outlined.People
    AccountRole.STAFF -> Icons.Outlined.Badge
    AccountRole.ADMIN -> Icons.Outlined.AdminPanelSettings
}

/** Same role, same chip colour. */
private fun AccountRole.chipTint() = when (this) {
    AccountRole.USER -> OliveTileColor.Leaf
    AccountRole.SAFE_CONTACT -> OliveTileColor.Teal
    AccountRole.STAFF -> OliveTileColor.Sky
    AccountRole.ADMIN -> OliveTileColor.Plum
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
/**
 * Collects and validates the details an admin uses to create a managed staff or admin account.
 *
 * @param session Shared session view model owning application state and actions.
 * @param onDismiss Callback invoked when the dialog or sheet is dismissed.
 */
internal fun CreateAccountDialog(session: SessionViewModel, onDismiss: () -> Unit) {
    val uiText = rememberResourceText()
    var role by remember { mutableStateOf(AccountRole.USER) }
    var roleOpen by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var fullName by remember { mutableStateOf("") }
    var birthday by rememberBirthdayInput()
    var showBirthdayErrors by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var city by remember { mutableStateOf("") }
    var affected by remember { mutableStateOf("") }
    var abuser by remember { mutableStateOf("") }
    var situation by remember { mutableStateOf("") }
    var showErrors by remember { mutableStateOf(false) }
    var shakeAttempt by remember { mutableIntStateOf(0) }
    var submitted by remember { mutableStateOf(false) }
    val deviceOnly by produceState(false) { value = session.deviceOnlyProfileFields() }
    val orgRole = role in setOf(AccountRole.STAFF, AccountRole.ADMIN)
    // Only staff and admin usernames start with the organization prefix.
    val usernamePrefixValid = orgRole == InputPolicy.reservedUsername(username)
    val usernameError = when {
        !showErrors -> null
        !InputPolicy.validUsername(username) -> uiText(R.string.ui_invalid_username)
        !usernamePrefixValid -> uiText(
            if (orgRole) R.string.err_username_prefix_required else R.string.err_username_reserved
        )
        else -> null
    }
    val passwordError = when {
        !showErrors -> null
        !InputPolicy.passwordExcludesUsername(password, username) -> uiText(R.string.password_excludes_username)
        !InputPolicy.validAccountPassword(password, username) -> uiText(R.string.ui_invalid_password)
        else -> null
    }
    val emailError = if (showErrors && orgRole && email.isNotBlank() && !InputPolicy.validEmail(email.trim())) {
        uiText(R.string.email_invalid_message)
    } else null
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = RaisedPaper,
        shape = oliveBlockShape(),
        title = { Text(stringResource(R.string.create_account)) },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.lg)
            ) {
                DialogGroup {
                    ExposedDropdownMenuBox(
                        expanded = roleOpen,
                        onExpandedChange = { roleOpen = !roleOpen }) {
                        OutlinedTextField(
                            role.localizedTitle(uiText),
                            {},
                            readOnly = true,
                            label = { Text(stringResource(R.string.account_type)) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(roleOpen) },
                            colors = oliveTextFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        )
                        ExposedDropdownMenu(
                            expanded = roleOpen,
                            onDismissRequest = { roleOpen = false },
                            containerColor = RaisedPaper,
                        ) {
                            AccountRole.entries.forEach { item ->
                                DropdownMenuItem(text = {
                                    Text(
                                        item.localizedTitle(uiText)
                                    )
                                }, onClick = {
                                    role = item
                                    roleOpen = false
                                })
                            }
                        }
                    }
                    Field(
                        uiText(R.string.username),
                        username,
                        "admin_username",
                        error = usernameError,
                        shakeTrigger = shakeAttempt
                    ) {
                        username = it.take(24)
                        showErrors = false
                    }
                    // Hidden while the field already shows the same words as its error.
                    if (!showErrors || usernamePrefixValid || !InputPolicy.validUsername(username)) {
                        Text(
                            uiText(
                                if (orgRole) R.string.err_username_prefix_required else R.string.err_username_reserved
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted
                        )
                    }
                    Field(
                        uiText(R.string.ui_temporary_password),
                        password,
                        "admin_password",
                        secret = true,
                        showSecretToggle = true,
                        error = passwordError,
                        shakeTrigger = shakeAttempt
                    ) {
                        password = it.take(24)
                        showErrors = false
                    }
                    }
                    DialogGroup(uiText(R.string.ui_optional_onboarding_details)) {
                    Field(uiText(R.string.full_name), fullName, "admin_full_name") {
                        fullName = it.take(120)
                    }
                    BirthdayPicker(
                        birthday, "admin_dob", enabled = true,
                        showErrors = showBirthdayErrors && birthday.isNotEmpty(), required = false,
                        shakeTrigger = shakeAttempt
                    ) { birthday = it }
                    // Only staff and admin accounts can be protected from deletion.
                    if (role in setOf(AccountRole.STAFF, AccountRole.ADMIN)) {
                        Field(
                            uiText(R.string.ui_login_email_optional),
                            email,
                            "admin_email",
                            error = emailError,
                            shakeTrigger = shakeAttempt
                        ) {
                            email = it.take(254)
                            showErrors = false
                        }
                        Text(
                            uiText(R.string.ui_login_email_creation_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted
                        )
                        Field(uiText(R.string.ui_phone_optional), phone, "admin_phone") {
                            phone = it.take(40)
                        }
                    } else {
                        // Suggestions appear as the city is typed; only the city name is saved.
                        Column(Modifier.testTag("admin_city"), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                            AddressAutocomplete(
                                current = DeliveryAddress(city = city),
                                label = uiText(R.string.city),
                                cityOnly = true,
                                onChange = { city = it.city },
                            )
                        }
                        if (role == AccountRole.USER && !deviceOnly) {
                            Field(
                                uiText(R.string.names_of_people_experiencing_abuse_optional),
                                affected,
                                "admin_affected"
                            ) { affected = it.take(500) }
                            Field(
                                uiText(R.string.abuser_s_name_optional),
                                abuser,
                                "admin_abuser"
                            ) { abuser = it.take(120) }
                            Field(
                                uiText(R.string.ui_situation_optional),
                                situation,
                                "admin_situation",
                                multiline = true
                            ) { situation = it.take(2000) }
                            Text(
                                uiText(R.string.ui_the_user_sets_their_own_trigger_word_and_device_pin_on_first_sign),
                                style = MaterialTheme.typography.bodySmall,
                                color = Muted
                            )
                        }
                    }
                    }
                    // The form stays open until the server answers, so a refusal can be fixed and sent again.
                    if (submitted) {
                        if (session.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else session.message?.let {
                            AccessibleMessage(it, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {
                Button(enabled = !session.busy, onClick = create@{
                    showBirthdayErrors = birthday.isNotEmpty() && !InputPolicy.validDob(birthday)
                    val emailValid = !orgRole || email.isBlank() || InputPolicy.validEmail(email.trim())
                    val validCredentials = InputPolicy.validUsername(username) && usernamePrefixValid &&
                        InputPolicy.passwordExcludesUsername(password, username) &&
                        InputPolicy.validAccountPassword(password, username)
                    if (!validCredentials || !emailValid || showBirthdayErrors) {
                        showErrors = true
                        shakeAttempt += 1
                        return@create
                    }
                    submitted = true
                    session.createManagedAccount(
                        AdminAccountDraft(
                            username = username,
                            password = password,
                            role = role,
                            fullName = fullName,
                            dob = birthday,
                            email = email,
                            phone = phone,
                            city = city,
                            affectedNames = if (deviceOnly) "" else affected,
                            abuserName = if (deviceOnly) "" else abuser,
                            situation = if (deviceOnly) "" else situation
                        ),
                        onCreated = onDismiss,
                    )
                }) { Text(stringResource(R.string.create)) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}


/** One set of related fields in the create account form. */
@Composable
private fun DialogGroup(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    OliveSection(title = title) {
        Column(
            Modifier.fillMaxWidth().padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            content = content,
        )
    }
}
