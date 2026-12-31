// The account owner's Home page: greeting, gold plan card, support, feature tiles and account rows.
package com.olive.app.ui.users.user.dashboard

import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.UserProfile
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.messaging.newestStaffTicket
import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.ui.users.shared.safetyplan.EmergencyReadNotice
import com.olive.app.ui.users.shared.safetyplan.safetyDefaults
import java.time.LocalTime

/** The emergency number the dialer opens with. Nothing is called until the user presses call there. */
private const val EMERGENCY_NUMBER = "911"

/** Plans with more steps than this show one bar, because single segments would be too thin to count. */
private const val MAX_PLAN_SEGMENTS = 12

/**
 * The one hub of the private area. Greeting first, the safety plan card, a waiting staff request, support,
 * six feature tiles and account rows. Chats show only a count, so a glance never shows who the user talks to.
 * Profile and Settings sit in the bar above.
 *
 * @param session Shared session view model owning application state and actions.
 * @param profile Profile used for the greeting and contact count.
 */
@Composable
internal fun SafeHomeScreen(session: SessionViewModel, profile: UserProfile) {
    val scroll = rememberScrollState()
    val open = session.navigation::openSafePage
    val uiText = rememberResourceText()
    val context = LocalContext.current
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val compact = LocalConfiguration.current.screenWidthDp < 360
    val tileColumns = if (LocalConfiguration.current.screenWidthDp < 340) 2 else 3
    val requested = session.staffSupport.requested
    val messaging by session.messages.state.collectAsState()
    val unread = session.messages.unreadCountForChatTab(false) + session.messages.unreadCountForChatTab(true)
    val plan by session.safetyPlans.uiState.collectAsState()
    val uid = session.coverAccountId.orEmpty()
    // Follows the plan while Home is open, so its progress is right on arrival and after a change elsewhere.
    val planLease = remember(uid) { Any() }
    DisposableEffect(planLease) { onDispose { session.safetyPlans.close(planLease) } }
    LaunchedEffect(planLease) {
        val defaults = safetyDefaults(context, !profile.affectedNames.isNullOrBlank(), profile.safetyIntake)
        session.safetyPlans.open(uid, profile.fullName.ifBlank { profile.username }, defaults, planLease, watchOnly = true)
    }
    val greetingHour = remember { LocalTime.now().hour }
    val firstName = remember(profile.fullName) { homeFirstName(profile.fullName) }
    val greetingText = if (firstName.isNotBlank()) {
        uiText(homeGreetingWithName(greetingHour), firstName)
    } else {
        uiText(homeGreeting(greetingHour))
    }
    val ticket = newestStaffTicket(messaging.conversations, uid)?.takeIf { requested && it.staffUid.isNotBlank() }
    val requestTitle = if (ticket == null && session.staffSupport.staffUid.isBlank()) R.string.support_looking_for_staff
        else R.string.chat_staff_assigned
    // A total that has not loaded yet shows nothing rather than zero.
    val notesCount = session.privateEntries.size
        .takeIf { it > 0 && !session.loadingHistory && !session.historyLoadFailed }
    val vault = session.documents.state
    val filesCount = vault.files.count { it.ownerUid == uid }
        .takeIf { it > 0 && vault.ownerUid == uid && !vault.loading && vault.error == null }
    var dialFailed by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }
    if (confirmSignOut) SignOutConfirmDialog(session::signOut) { confirmSignOut = false }
    Column(
        Modifier.fillMaxSize().testTag("safe_home_content").oliveScrollbar(scroll)
            .verticalScroll(scroll).padding(horizontal = OliveSpace.lg)
            .padding(top = OliveSpace.sm, bottom = LocalPrivateBottomClearance.current),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
    ) {
        Text(
            greetingText,
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
        SafeAppUpdateError()
        EmergencyReadNotice(session)
        HomePlanCard(plan.ownProgress, Modifier.oliveAppear(0).testTag("safe_safety_plan")) { open(SafePage.SafetyPlan) }
        // Only shown while a staff request is open.
        if (requested) HomeCard(Modifier.testTag("home_priority")) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                OliveShapeIcon(Icons.Outlined.SupportAgent, SafePage.StaffHelp.featureTint(), size = HomeIconSize)
                Text(uiText(requestTitle), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            }
            OliveOutlinedButton(
                onClick = {
                    if (ticket == null) open(SafePage.StaffHelp) else {
                        open(SafePage.Messages)
                        session.messages.openConversation(ticket)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (ticket != null) uiText(R.string.chat_open_ticket, ticket.ticketNumber())
                    else uiText(R.string.home_support_staff),
                )
            }
        }
        session.staffSupport.error?.let { OliveNotice(uiText(it), icon = Icons.Outlined.Info) }
        val requestBackground = LocalBackgroundLocationPermissionRequest.current
        var stepOpen by remember { mutableStateOf(!emergencyLocationStepSeen(context)) }
        // Only while Android does not allow location all the time, which is when there is a request.
        val step = requestBackground?.takeIf {
            stepOpen && !session.localMode && session.accountRole == AccountRole.USER &&
                LocalWalkthroughDirective.current == null
        }
        if (step != null) EmergencyLocationStep(step) { stepOpen = false }
        // The step asks for location all the time itself, so the card does not ask a second time next to it.
        session.coverAccountId?.let { EmergencyReadinessCard(it, session.localMode, askBackground = step == null) }
        HomeCard(Modifier.oliveAppear(1)) {
            val staff = SafePage.StaffHelp.featureTint()
            OliveButton(
                onClick = { open(SafePage.StaffHelp) },
                colors = ButtonDefaults.buttonColors(containerColor = staff.solid, contentColor = staff.onSolid),
                modifier = Modifier.fillMaxWidth().heightIn(min = OliveSpace.control)
                    .testTag("home_talk_to_staff").walkthroughTarget("support_staff_help"),
            ) { HomeButtonLabel(uiText(R.string.home_support_staff), Icons.Outlined.HeadsetMic) }
            val secondaryActions: @Composable (Modifier) -> Unit = { buttonModifier ->
                val scheme = MaterialTheme.colorScheme
                HomeTintButton(
                    uiText(R.string.home_call_911), Icons.Outlined.Call,
                    scheme.errorContainer, scheme.onErrorContainer, scheme.error,
                    buttonModifier.testTag("home_call_911"),
                ) { dialFailed = !openDialer(context, EMERGENCY_NUMBER) }
                val hotlines = SafePage.Hotlines.featureTint()
                HomeTintButton(
                    uiText(R.string.support_hotlines), Icons.Outlined.Support,
                    hotlines.soft, hotlines.solid, hotlines.solid,
                    buttonModifier.testTag("support_hotlines"),
                ) { open(SafePage.Hotlines) }
            }
            if (largeText || compact) {
                Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                    secondaryActions(Modifier.fillMaxWidth())
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                ) {
                    secondaryActions(Modifier.weight(1f).fillMaxHeight())
                }
            }
            if (dialFailed) Text(uiText(R.string.home_call_failed), style = MaterialTheme.typography.bodySmall)
        }
        val saved: @Composable (Int?) -> String? = { count ->
            count?.let { pluralStringResource(R.plurals.nav2_saved_count, it, it) }
        }
        val tiles = listOf(
            HomeTile(uiText(R.string.home_chats), Icons.Outlined.ChatBubbleOutline, SafePage.Messages.featureTint(), "safe_messages",
                if (unread > 0) uiText(R.string.home_unread_count, unread) else null) { open(SafePage.Messages) },
            HomeTile(uiText(R.string.ui_notes), Icons.Outlined.EditNote, SafePage.Notes.featureTint(), "safe_notes",
                saved(notesCount)) { open(SafePage.Notes) },
            HomeTile(uiText(R.string.support_documents), Icons.Outlined.FolderOpen, SafePage.Documents.featureTint(), "safe_documents",
                saved(filesCount)) { open(SafePage.Documents) },
            HomeTile(uiText(R.string.nav_map), Icons.Outlined.LocationOn, SafePage.Location.featureTint(), "support_location",
                null) { open(SafePage.Location) },
            HomeTile(uiText(R.string.fb_checkin_title), Icons.Outlined.Timer, SafePage.CheckIn.featureTint(), "safe_check_in",
                null) { open(SafePage.CheckIn) },
            HomeTile(uiText(R.string.fb_fakecall_title), Icons.Outlined.RingVolume, SafePage.FakeCall.featureTint(), "safe_fake_call",
                null) { open(SafePage.FakeCall) },
        )
        Column(
            Modifier.fillMaxWidth().walkthroughTarget("home_feature_grid"),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            if (largeText) tiles.forEachIndexed { index, tile ->
                HomeTileCard(tile, wide = true, Modifier.oliveAppear(2 + index).fillMaxWidth())
            }
            else tiles.chunked(tileColumns).forEachIndexed { line, row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                    row.forEachIndexed { index, tile ->
                        HomeTileCard(tile, wide = false, Modifier.weight(1f).fillMaxHeight().oliveAppear(2 + line * tileColumns + index))
                    }
                }
            }
        }
        OliveSection(
            Modifier.oliveAppear(7).walkthroughTarget("home_profile_activity"),
            title = uiText(R.string.nav2_account),
            footer = uiText(R.string.leaving_the_app_locks_this_area_a_cover_app_does_not_make_olive_branch_impossible_to_discover),
        ) {
            OliveRow(uiText(R.string.ui_contacts), Modifier.testTag("support_contacts"),
                subtitle = saved(profile.contacts.size.takeIf { it > 0 }),
                icon = Icons.Outlined.PeopleOutline,
                iconTint = SafePage.Contacts.featureColor()) { open(SafePage.Contacts) }
            OliveRow(uiText(R.string.account_activity), Modifier.testTag("safe_activity"),
                icon = Icons.Outlined.History,
                iconTint = SafePage.Activity.featureColor()) { open(SafePage.Activity) }
            OliveRow(uiText(R.string.support_walkthrough), Modifier.testTag("support_walkthrough"),
                icon = Icons.AutoMirrored.Outlined.MenuBook,
                iconTint = SafePage.Walkthrough.featureColor()) { open(SafePage.Walkthrough) }
            OliveRow(uiText(R.string.sign_out_on_this_device), Modifier.testTag("sign_out"),
                icon = Icons.AutoMirrored.Outlined.Logout, enabled = !session.busy, divider = false,
                showChevron = false) { confirmSignOut = true }
        }
        Status(session)
    }
}

/** Opens the dialer with the number filled in; never places the call itself. */
private fun openDialer(context: android.content.Context, number: String): Boolean = try {
    context.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.fromParts("tel", number, null)))
    true
} catch (_: android.content.ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

/** Extracts the person's first name from their full name, never falling back to a username. */
internal fun homeFirstName(fullName: String): String =
    fullName.trim().split(Regex("\\s+")).firstOrNull().orEmpty()

private fun homeGreeting(hour: Int): Int = when (hour) {
    in 4..11 -> R.string.home_good_morning
    in 12..17 -> R.string.home_good_afternoon
    else -> R.string.home_good_evening
}

private fun homeGreetingWithName(hour: Int): Int = when (hour) {
    in 4..11 -> R.string.list_homeplan_greeting_morning_name
    in 12..17 -> R.string.list_homeplan_greeting_afternoon_name
    else -> R.string.list_homeplan_greeting_evening_name
}

/** The safety plan as the gold line card: how many steps are ready, or an invitation to start, always with its progress. */
@Composable
private fun HomePlanCard(progress: Pair<Int, Int>?, modifier: Modifier, onClick: () -> Unit) {
    val uiText = rememberResourceText()
    val wideText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE || LocalConfiguration.current.screenWidthDp < 360
    val (prepared, total) = progress ?: (0 to 0)
    val percent = remember(prepared, total) {
        java.text.NumberFormat.getPercentInstance().format(if (total == 0) 0.0 else prepared.toDouble() / total)
    }
    OliveGoldCard(modifier.semantics { role = Role.Button }, onClick, faintBranch = wideText) {
        // The words keep to their side of the card, clear of the branch.
        Column(
            Modifier.fillMaxWidth(if (wideText) 1f else .56f).heightIn(min = OliveSpace.section * 4),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm, Alignment.CenterVertically),
        ) {
            Text(uiText(R.string.support_safety_plan), style = MaterialTheme.typography.titleLarge, color = OliveGold.text)
            Column {
                // Nothing is claimed about the plan until it has loaded.
                if (progress == null) Unit else if (total == 0) Text(
                    uiText(R.string.home_plan_start), style = MaterialTheme.typography.headlineLarge, color = OliveGold.text,
                ) else {
                    Text(
                        uiText(R.string.home_plan_count, prepared, total),
                        style = MaterialTheme.typography.displayMedium, color = OliveGold.text,
                    )
                    Text(uiText(R.string.home_plan_ready), style = MaterialTheme.typography.bodyLarge, color = OliveGold.body)
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = OliveSpace.sm),
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlanProgress(prepared, total, Modifier.weight(1f))
                    if (progress != null) Text(
                        percent, style = MaterialTheme.typography.titleMedium, color = OliveGold.text,
                    )
                }
            }
        }
    }
}

/** One gold segment for each step, or a single bar for a long plan. A plan without steps shows it empty. It fills once. */
@Composable
private fun PlanProgress(done: Int, total: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val target = (done.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f)
    var seen by rememberSaveable { mutableStateOf(false) }
    val filled = remember { Animatable(if (seen || !motion) target else 0f) }
    LaunchedEffect(target) {
        seen = true
        if (motion) filled.animateTo(target, tween(700, easing = OliveArrive)) else filled.snapTo(target)
    }
    val segments = if (total > MAX_PLAN_SEGMENTS) 1 else total.coerceAtLeast(1)
    Spacer(
        modifier.height(OliveSpace.sm).clearAndSetSemantics {}.drawBehind {
            val gap = minOf(5.dp.toPx(), size.width / (segments * 2))
            val width = (size.width - gap * (segments - 1)) / segments
            val round = CornerRadius(size.height / 2f)
            repeat(segments) { step ->
                val start = step * (width + gap)
                val part = (filled.value * segments - step).coerceIn(0f, 1f)
                // Fills from the reading side in every language.
                fun bar(length: Float, colour: Color) = drawRoundRect(
                    colour,
                    Offset(if (layoutDirection == LayoutDirection.Ltr) start else size.width - start - length, 0f),
                    Size(length, size.height), round,
                )
                bar(width, OliveGold.todo)
                if (part > .01f) bar((width * part).coerceAtLeast(size.height.coerceAtMost(width)), OliveGold.done)
            }
        },
    )
}

/** A plain raised card on Home. */
@Composable
private fun HomeCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    OliveCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm), content = content)
    }
}

/** Raised button in the soft colour of its topic. */
@Composable
private fun HomeTintButton(
    label: String, icon: ImageVector, background: Color, foreground: Color, border: Color,
    modifier: Modifier, onClick: () -> Unit,
) {
    OliveFilledTonalButton(
        onClick = onClick,
        modifier = modifier,
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = background, contentColor = foreground),
        border = BorderStroke(1.dp, border),
        contentPadding = PaddingValues(horizontal = OliveSpace.sm),
    ) { HomeButtonLabel(label, icon) }
}

@Composable
private fun RowScope.HomeButtonLabel(label: String, icon: ImageVector) {
    Icon(icon, null, Modifier.size(OliveSpace.xl))
    Spacer(Modifier.width(OliveSpace.sm))
    Text(
        label, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge,
        textAlign = TextAlign.Center,
    )
}
