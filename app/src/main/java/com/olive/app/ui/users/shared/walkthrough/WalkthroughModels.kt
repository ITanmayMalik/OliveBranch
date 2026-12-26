package com.olive.app.ui.users.shared.walkthrough

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PhoneInTalk
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.network.sha256Hex
import com.olive.app.ui.users.shared.navigation.SafePage

/**
 * Top level Table of Contents groupings for walkthrough features.
 *
 * @property labelRes Localized section heading resource ID.
 */
internal enum class WalkthroughCategory(@param:StringRes val labelRes: Int) {
    PRIVACY(R.string.walkthrough_cat_privacy),
    TOOLS(R.string.walkthrough_cat_tools),
    SUPPORT(R.string.walkthrough_cat_support),
    ACCOUNT(R.string.walkthrough_cat_account),
}

/**
 * High-level topic card shown in the Walkthrough Table of Contents.
 *
 * @property category Grouping section in the Table of Contents.
 * @property id Stable topic identifier linked to one or more [WalkthroughTourStep] items.
 * @property titleRes Localized feature title resource ID.
 * @property summaryRes Localized short summary shown in Table of Contents cards.
 * @property stepResIds Legacy three-step summary resource list preserved for catalog parity tests.
 * @property targetPage Primary [SafePage] associated with this topic.
 * @property targetLabelRes Localized name of [targetPage].
 * @property icon Vector icon representing the feature.
 * @property userOnly Whether the topic is hidden from safe contact accounts.
 */
internal data class WalkthroughTopic(
    val category: WalkthroughCategory,
    val id: String,
    @param:StringRes val titleRes: Int,
    @param:StringRes val summaryRes: Int,
    val stepResIds: List<Int>,
    val targetPage: SafePage,
    @param:StringRes val targetLabelRes: Int,
    val icon: ImageVector,
    val userOnly: Boolean = false,
)

/**
 * Individual step rendered as a non-overlapping coachmark popup paired with a red target highlight.
 *
 * @property id Stable step identifier.
 * @property topicId Parent [WalkthroughTopic.id] in the Table of Contents.
 * @property titleRes Localized popup heading resource ID.
 * @property bodyRes Localized popup instruction resource ID.
 * @property tourPage Live [SafePage] displayed behind this coachmark step.
 * @property targetId Registered `walkthroughTarget` ID highlighted in red on screen.
 * @property avoidId Optional larger `walkthroughTarget` bounds to stay clear of (e.g., open `+` menu).
 * @property openSupportMenu Whether the `+` Support menu must stay expanded during this step.
 * @property settingsTabTag Optional `SettingsCategory.tag` selected automatically when on Settings.
 * @property opensPopup Whether this step automatically opens a popup sheet or dialog in window.
 * @property action Optional screen-level action identifier consumed via `LocalWalkthroughDirective`.
 * @property userOnly Whether this step is restricted to primary user accounts.
 */
internal data class WalkthroughTourStep(
    val id: String,
    val topicId: String,
    @param:StringRes val titleRes: Int,
    @param:StringRes val bodyRes: Int,
    val tourPage: SafePage,
    val targetId: String? = null,
    val avoidId: String? = null,
    val openSupportMenu: Boolean = false,
    val settingsTabTag: String? = null,
    val opensPopup: Boolean = false,
    val action: String? = null,
    val userOnly: Boolean = false,
)

/**
 * Grouped section returned for rendering the Table of Contents.
 *
 * @property category Section category metadata.
 * @property topics Ordered topics within [category] available to the active role.
 */
internal data class WalkthroughTopicGroup(
    val category: WalkthroughCategory,
    val topics: List<WalkthroughTopic>,
)

internal val allWalkthroughTopics: List<WalkthroughTopic> = listOf(
    WalkthroughTopic(
        category = WalkthroughCategory.PRIVACY,
        id = "quick_exit",
        titleRes = R.string.walkthrough_topic_exit_title,
        summaryRes = R.string.v4_wt_sum_exit,
        stepResIds = listOf(
            R.string.wt4_quick_exit_fab,
            R.string.walkthrough_topic_exit_step_2,
            R.string.walkthrough_topic_exit_step_3,
        ),
        targetPage = SafePage.Home,
        targetLabelRes = R.string.home,
        icon = Icons.AutoMirrored.Outlined.ExitToApp,
        userOnly = true,
    ),
    WalkthroughTopic(
        category = WalkthroughCategory.SUPPORT,
        id = "staff_help",
        titleRes = R.string.walkthrough_topic_staff_title,
        summaryRes = R.string.v4_wt_sum_staff,
        stepResIds = listOf(
            R.string.walkthrough_topic_staff_step_1,
            R.string.walkthrough_topic_staff_step_2,
            R.string.walkthrough_topic_staff_step_3,
        ),
        targetPage = SafePage.StaffHelp,
        targetLabelRes = R.string.support_staff_help,
        icon = Icons.Outlined.SupportAgent,
        userOnly = true,
    ),
    WalkthroughTopic(
        category = WalkthroughCategory.SUPPORT,
        id = "new_staff",
        titleRes = R.string.maps_topic_newstaff_title,
        summaryRes = R.string.v4_wt_sum_newstaff,
        stepResIds = listOf(
            R.string.maps_topic_newstaff_step_1,
            R.string.maps_topic_newstaff_step_2,
            R.string.maps_topic_newstaff_step_3,
        ),
        targetPage = SafePage.Messages,
        targetLabelRes = R.string.messages,
        icon = Icons.Outlined.PersonAdd,
        userOnly = true,
    ),
    WalkthroughTopic(
        category = WalkthroughCategory.SUPPORT,
        id = "private_helper",
        titleRes = R.string.maps_topic_helper_title,
        summaryRes = R.string.v4_wt_sum_helper,
        stepResIds = listOf(
            R.string.maps_topic_helper_step_1,
            R.string.maps_topic_helper_step_2,
            R.string.maps_topic_helper_step_3,
        ),
        targetPage = SafePage.Home,
        targetLabelRes = R.string.home,
        icon = Icons.Outlined.AutoAwesome,
        userOnly = true,
    ),
    WalkthroughTopic(
        category = WalkthroughCategory.SUPPORT,
        id = "emergency_report",
        titleRes = R.string.walkthrough_topic_emergency_title,
        summaryRes = R.string.v4_wt_sum_emergency,
        stepResIds = listOf(
            R.string.walkthrough_topic_emergency_step_1,
            R.string.walkthrough_topic_emergency_step_2,
            R.string.walkthrough_topic_emergency_step_3,
        ),
        targetPage = SafePage.Documents,
        targetLabelRes = R.string.support_documents,
        icon = Icons.Outlined.WarningAmber,
        userOnly = true,
    ),
    WalkthroughTopic(
        category = WalkthroughCategory.TOOLS,
        id = "safety_plan",
        titleRes = R.string.walkthrough_topic_plan_title,
        summaryRes = R.string.v4_wt_sum_plan,
        stepResIds = listOf(
            R.string.walkthrough_topic_plan_step_1,
            R.string.walkthrough_topic_plan_step_2,
            R.string.walkthrough_topic_plan_step_3,
        ),
        targetPage = SafePage.SafetyPlan,
        targetLabelRes = R.string.support_safety_plan,
        icon = Icons.Outlined.HealthAndSafety,
    ),
    WalkthroughTopic(
        category = WalkthroughCategory.TOOLS,
        id = "notes_incidents",
        titleRes = R.string.walkthrough_topic_notes_title,
        summaryRes = R.string.v4_wt_sum_notes,
        stepResIds = listOf(
            R.string.walkthrough_topic_notes_step_1,
            R.string.walkthrough_topic_notes_step_2,
            R.string.walkthrough_topic_notes_step_3,
        ),
        targetPage = SafePage.Notes,
        targetLabelRes = R.string.notes_incidents,
        icon = Icons.Outlined.Description,
    ),
    WalkthroughTopic(
        category = WalkthroughCategory.TOOLS,
        id = "documents_ocr",
        titleRes = R.string.v4_wt_docs_title,
        summaryRes = R.string.v4_wt_sum_docs,
        stepResIds = listOf(
            R.string.walkthrough_topic_docs_step_1,
            R.string.walkthrough_topic_docs_step_2,
            R.string.walkthrough_topic_docs_step_3,
        ),
        targetPage = SafePage.Documents,
        targetLabelRes = R.string.support_documents,
        icon = Icons.Outlined.FolderOpen,
    ),
    WalkthroughTopic(
        category = WalkthroughCategory.TOOLS,
        id = "messaging_calls",
        titleRes = R.string.walkthrough_topic_chat_title,
        summaryRes = R.string.v4_wt_sum_chat,
        stepResIds = listOf(
            R.string.walkthrough_topic_chat_step_1,
            R.string.walkthrough_topic_chat_step_2,
            R.string.walkthrough_topic_chat_step_3,
        ),
        targetPage = SafePage.Messages,
        targetLabelRes = R.string.messages,
        icon = Icons.Outlined.ChatBubbleOutline,
    ),
    WalkthroughTopic(
        category = WalkthroughCategory.TOOLS,
        id = "video_calls",
        titleRes = R.string.maps_topic_video_title,
        summaryRes = R.string.v4_wt_sum_video,
        stepResIds = listOf(
            R.string.maps_topic_video_step_1,
            R.string.maps_topic_video_step_2,
            R.string.maps_topic_video_step_3,
        ),
        targetPage = SafePage.Messages,
        targetLabelRes = R.string.messages,
        icon = Icons.Outlined.Videocam,
    ),
    WalkthroughTopic(
        category = WalkthroughCategory.TOOLS,
        id = "location_map",
        titleRes = R.string.walkthrough_topic_location_title,
        summaryRes = R.string.v4_wt_sum_location,
        stepResIds = listOf(
            R.string.walkthrough_topic_location_step_1,
            R.string.walkthrough_topic_location_step_2,
            R.string.walkthrough_topic_location_step_3,
        ),
        targetPage = SafePage.Location,
        targetLabelRes = R.string.location_map,
        icon = Icons.Outlined.LocationOn,
    ),
    WalkthroughTopic(
        category = WalkthroughCategory.SUPPORT,
        id = "hotlines_contacts",
        titleRes = R.string.walkthrough_topic_hotlines_title,
        summaryRes = R.string.v4_wt_sum_hotlines,
        stepResIds = listOf(
            R.string.walkthrough_topic_hotlines_step_1,
            R.string.walkthrough_topic_hotlines_step_2,
            R.string.walkthrough_topic_hotlines_step_3,
        ),
        targetPage = SafePage.Hotlines,
        targetLabelRes = R.string.support_hotlines,
        icon = Icons.Outlined.PhoneInTalk,
        userOnly = true,
    ),
    WalkthroughTopic(
        category = WalkthroughCategory.ACCOUNT,
        id = "activity_settings",
        titleRes = R.string.walkthrough_topic_activity_title,
        summaryRes = R.string.v4_wt_sum_activity,
        stepResIds = listOf(
            R.string.walkthrough_topic_activity_step_1,
            R.string.walkthrough_topic_activity_step_2,
            R.string.walkthrough_topic_activity_step_3,
        ),
        targetPage = SafePage.Activity,
        targetLabelRes = R.string.account_activity,
        icon = Icons.Outlined.History,
        userOnly = true,
    ),
    WalkthroughTopic(
        category = WalkthroughCategory.ACCOUNT,
        id = "security_checkup",
        titleRes = R.string.maps_topic_security_title,
        summaryRes = R.string.v4_wt_sum_security,
        stepResIds = listOf(
            R.string.maps_topic_security_step_1,
            R.string.maps_topic_security_step_2,
            R.string.maps_topic_security_step_3,
        ),
        targetPage = SafePage.Profile,
        targetLabelRes = R.string.my_profile,
        icon = Icons.Outlined.VerifiedUser,
        userOnly = true,
    ),
    WalkthroughTopic(
        category = WalkthroughCategory.PRIVACY,
        id = "cover_entry",
        titleRes = R.string.walkthrough_topic_cover_title,
        summaryRes = R.string.v4_wt_sum_cover,
        stepResIds = listOf(
            R.string.walkthrough_topic_cover_step_1,
            R.string.walkthrough_topic_cover_step_2,
            R.string.walkthrough_topic_cover_step_3,
        ),
        targetPage = SafePage.Settings,
        targetLabelRes = R.string.settings,
        icon = Icons.Outlined.Lock,
        userOnly = false,
    ),
)

/**
 * Filters the walkthrough table of contents to the features supported by the given [role].
 *
 * @param role Account role viewing the walkthrough.
 * @return Ordered list of [WalkthroughTopic] items for that role.
 */
internal fun walkthroughTopicsForRole(role: AccountRole): List<WalkthroughTopic> =
    if (role == AccountRole.SAFE_CONTACT) allWalkthroughTopics.filterNot(WalkthroughTopic::userOnly)
        .map(WalkthroughTopic::forSafeContact)
    else allWalkthroughTopics

/** Safe contacts have no cover and only read shared plans, so those two topics are worded for them. */
private fun WalkthroughTopic.forSafeContact(): WalkthroughTopic = when (id) {
    "safety_plan" -> copy(
        summaryRes = R.string.fb_roles_wt_plan_summary,
        stepResIds = listOf(
            R.string.fb_roles_wt_plan_step_1,
            R.string.fb_roles_wt_plan_step_2,
            R.string.fb_roles_wt_plan_step_3,
        ),
    )
    "cover_entry" -> copy(
        titleRes = R.string.settings,
        summaryRes = R.string.fb_roles_wt_settings_summary,
        stepResIds = listOf(
            R.string.fb_roles_wt_settings_step_1,
            R.string.fb_roles_wt_settings_step_2,
            R.string.fb_roles_wt_settings_step_3,
        ),
    )
    else -> this
}

/**
 * Filters live coachmark tour steps to the features accessible by [role].
 *
 * @param role Account role running the tour.
 * @return Ordered list of [WalkthroughTourStep] items for that role.
 */
internal fun walkthroughTourStepsForRole(role: AccountRole): List<WalkthroughTourStep> =
    if (role == AccountRole.SAFE_CONTACT) allWalkthroughTourSteps.filterNot(WalkthroughTourStep::userOnly).map {
        if (it.id != "plan_primary_tab") it
        else it.copy(titleRes = R.string.fb_roles_wt_shared_title, bodyRes = R.string.fb_roles_wt_shared_body)
    }
    else allWalkthroughTourSteps

/**
 * Returns the first [WalkthroughTourStep] belonging to [topicId] for [role], or `null`.
 *
 * @param role Account role launching the tour.
 * @param topicId Table of Contents topic identifier.
 * @return Matching first step, or `null` if unavailable for [role].
 */
internal fun firstWalkthroughStepForTopic(role: AccountRole, topicId: String): WalkthroughTourStep? =
    walkthroughTourStepsForRole(role).firstOrNull { it.topicId == topicId }

/**
 * Counts how many live tour steps belong to [topicId] for [role].
 *
 * @param role Account role viewing the Table of Contents.
 * @param topicId Table of Contents topic identifier.
 * @return Number of coachmark steps under that topic.
 */
internal fun walkthroughStepCountForTopic(role: AccountRole, topicId: String): Int =
    walkthroughTourStepsForRole(role).count { it.topicId == topicId }

/**
 * Groups the given [topics] into ordered Table of Contents sections, omitting empty categories.
 *
 * @param topics Flat list of role-filtered walkthrough topics.
 * @return Ordered list of non empty [WalkthroughTopicGroup] sections.
 */
internal fun walkthroughTopicGroups(topics: List<WalkthroughTopic>): List<WalkthroughTopicGroup> =
    WalkthroughCategory.entries.mapNotNull { category ->
        val groupTopics = topics.filter { it.category == category }
        if (groupTopics.isEmpty()) null else WalkthroughTopicGroup(category, groupTopics)
    }

/**
 * Clamps a requested step index into the valid step range `[0, totalSteps - 1]`.
 *
 * @param stepIndex Zero based step index requested by the user.
 * @param totalSteps Total number of steps in the topic.
 * @return Valid zero based step index.
 */
internal fun clampWalkthroughStep(stepIndex: Int, totalSteps: Int): Int =
    if (totalSteps <= 1) 0 else stepIndex.coerceIn(0, totalSteps - 1)

/**
 * Computes the next topic index when moving forward or backward through the table of contents.
 *
 * @param currentIndex Current zero based topic index.
 * @param totalTopics Total number of available topics.
 * @param delta Step direction (positive for next, negative for previous).
 * @return Clamped zero based topic index.
 */
internal fun nextWalkthroughTopicIndex(currentIndex: Int, totalTopics: Int, delta: Int): Int =
    if (totalTopics <= 1) 0 else (currentIndex + delta).coerceIn(0, totalTopics - 1)

/**
 * Returns the next tour step ID during a live in app walkthrough, or `null` when moving
 * past the last step or before the first step of [steps].
 *
 * @param steps Ordered list of role-filtered tour steps.
 * @param currentStepId Currently displayed coachmark step ID.
 * @param delta Direction to advance (`+1` for Next, `-1` for Back).
 * @return Target step ID, or `null` when out of bounds.
 */
internal fun nextWalkthroughTourStepId(
    steps: List<WalkthroughTourStep>,
    currentStepId: String,
    delta: Int,
): String? {
    val idx = steps.indexOfFirst { it.id == currentStepId }
    if (idx < 0) return null
    val next = idx + delta
    return if (next in steps.indices) steps[next].id else null
}

/**
 * Persists whether an account has already been shown the automatic full walkthrough upon its
 * initial login to the Safe App.
 *
 * @param context Android context owning app preferences.
 * @param accountId Account identifier scoped cleanly via SHA-256 hash.
 */
internal class WalkthroughVisits(context: Context, accountId: String) {
    private val preferences = context.getSharedPreferences("olive_walkthrough_visits", Context.MODE_PRIVATE)
    private val initialTourKey = sha256Hex("walkthrough:initial:$accountId")

    /**
     * Returns `true` if this account has already opened the automatic first login walkthrough.
     *
     * @return True when the account has already opened the automatic first login walkthrough.
     */
    fun hasSeenInitialTour(): Boolean = preferences.getBoolean(initialTourKey, false)

    /**
     * Records that the automatic first login walkthrough has been opened for this account.
     */
    fun markInitialTourSeen() {
        preferences.edit().putBoolean(initialTourKey, true).apply()
    }
}

internal data class WalkthroughCoachmarkColors(
    val container: Color,
    val content: Color,
    val outline: Color,
    val action: Color,
    val onAction: Color,
    val highlight: Color,
)

/**
 * Binds the walkthrough overlay surfaces and foregrounds as contrast-matched pairs.
 *
 * @param scheme Active Material 3 [ColorScheme].
 * @param dark Whether dark appearance mode is currently active.
 * @return Resolved [WalkthroughCoachmarkColors] palette for coachmark cards and scrim highlights.
 */
internal fun walkthroughCoachmarkColors(scheme: ColorScheme, dark: Boolean) = WalkthroughCoachmarkColors(
    container = if (dark) scheme.surfaceContainerHigh else scheme.primary,
    content = if (dark) scheme.onSurface else scheme.onPrimary,
    outline = if (dark) scheme.outline else scheme.onPrimary,
    action = if (dark) scheme.primary else scheme.onPrimary,
    onAction = if (dark) scheme.onPrimary else scheme.primary,
    // Always red, never the theme green, so the highlighted control stands out from the rest of the page.
    highlight = if (dark) Color(0xFFFF5449) else Color(0xFFC62828),
)
