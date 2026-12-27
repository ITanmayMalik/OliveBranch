package com.olive.app.ui.users.user.dashboard

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.olive.app.R
import com.olive.app.data.network.sha256Hex
import com.olive.app.ui.shared.OliveQuickMenuItem
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.users.shared.navigation.SafePage

internal fun SafePage.featureTint(): OliveTint = when (this) {
    SafePage.Messages, SafePage.FakeCall -> OliveTint.Olive
    SafePage.Documents, SafePage.Hotlines -> OliveTint.Sky
    SafePage.Notes, SafePage.Activity, SafePage.SafetyPlan -> OliveTint.Gold
    SafePage.Location, SafePage.StaffHelp, SafePage.Walkthrough -> OliveTint.Teal
    SafePage.CheckIn -> OliveTint.Clay
    SafePage.Contacts -> OliveTint.Plum
    else -> OliveTint.Olive
}

internal fun SafePage.featureColor(): Color = when (featureTint()) {
    OliveTint.Olive -> OliveTileColor.Leaf
    OliveTint.Sky -> OliveTileColor.Sky
    OliveTint.Gold -> OliveTileColor.Honey
    OliveTint.Teal -> OliveTileColor.Teal
    OliveTint.Clay -> OliveTileColor.Rose
    OliveTint.Plum -> OliveTileColor.Plum
}

internal data class QuickMenuChoice(
    val page: SafePage,
    val label: Int,
    val icon: ImageVector,
    val tag: String = "quick_menu_${page.name.lowercase()}",
)

internal val quickMenuChoices = listOf(
    QuickMenuChoice(SafePage.Documents, R.string.support_documents, Icons.Outlined.FolderOpen),
    QuickMenuChoice(SafePage.Location, R.string.location_map, Icons.Outlined.LocationOn, "support_location"),
    QuickMenuChoice(SafePage.Hotlines, R.string.support_hotlines, Icons.Outlined.PhoneInTalk, "support_hotlines"),
    QuickMenuChoice(SafePage.Contacts, R.string.safe_contacts, Icons.Outlined.Contacts, "support_contacts"),
    QuickMenuChoice(SafePage.Walkthrough, R.string.support_walkthrough, Icons.AutoMirrored.Outlined.MenuBook, "support_walkthrough"),
    QuickMenuChoice(SafePage.Messages, R.string.home_chats, Icons.Outlined.ChatBubbleOutline),
    QuickMenuChoice(SafePage.Notes, R.string.ui_notes, Icons.Outlined.EditNote),
    QuickMenuChoice(SafePage.SafetyPlan, R.string.support_safety_plan, Icons.Outlined.Checklist),
    QuickMenuChoice(SafePage.CheckIn, R.string.fb_checkin_title, Icons.Outlined.Timer),
    QuickMenuChoice(SafePage.FakeCall, R.string.fb_fakecall_title, Icons.Outlined.RingVolume),
)

internal class QuickMenuChoices(context: Context, accountId: String) {
    private val preferences = context.getSharedPreferences("olive_quick_menu", Context.MODE_PRIVATE)
    private val key = sha256Hex("quick_menu:$accountId")

    fun read(): Set<SafePage> {
        val names = preferences.getStringSet(key, null)
        val choices = if (names == null) quickMenuChoices.take(5) else quickMenuChoices.filter { it.page.name in names }
        return choices.mapTo(linkedSetOf()) { it.page }
    }

    fun save(pages: Set<SafePage>) {
        preferences.edit().putStringSet(key, pages.mapTo(mutableSetOf()) { it.name }).apply()
    }
}

internal fun quickMenuItems(
    pages: Set<SafePage>,
    busy: Boolean,
    errorColor: Color,
    onEmergency: () -> Unit,
    open: (SafePage) -> Unit,
): List<OliveQuickMenuItem> = buildList {
    add(OliveQuickMenuItem(
        if (busy) R.string.emergency_report_creating else R.string.support_emergency,
        Icons.Outlined.WarningAmber, "support_emergency", errorColor,
        emergency = true, enabled = !busy, onClick = onEmergency,
    ))
    quickMenuChoices.filter { it.page in pages }.forEach { choice ->
        add(OliveQuickMenuItem(choice.label, choice.icon, choice.tag, choice.page.featureColor()) { open(choice.page) })
    }
}
