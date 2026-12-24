// Loads the bundled support directory and the written answers for each account role.
package com.olive.app.data.helper

import android.content.Context
import androidx.annotation.StringRes
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.safety.HotlineDirectory
import com.olive.app.data.safety.HotlineResourceKind

/** Reads the offline directory. Call away from the main thread on first use. */
internal fun loadHelperHotlines(context: Context): List<HelperHotline> =
    HotlineDirectory.readBundled(context).resources.map { resource ->
        HelperHotline(
            name = resource.name,
            phone = resource.phone,
            detail = listOf(resource.city, resource.hours, resource.description).joinToString(" · "),
            region = resource.region,
            crisis = resource.is247 &&
                (resource.kind == HotlineResourceKind.Hotline || resource.kind == HotlineResourceKind.CrisisService),
            city = resource.city,
            kind = resource.kind,
        )
    }

/** One written answer before translation. */
private class CuratedEntry(
    val id: String,
    @StringRes val title: Int,
    @StringRes val summary: Int,
    val steps: List<Int>,
    val page: String?,
    vararg val roles: AccountRole,
)

private val privateRoles = arrayOf(AccountRole.USER, AccountRole.SAFE_CONTACT)

private val curatedEntries = listOf(
    CuratedEntry(
        "video_calls", R.string.helperfacts_calls_title, R.string.helperfacts_calls_summary,
        listOf(R.string.helperfacts_calls_step_1, R.string.helperfacts_calls_step_2, R.string.helperfacts_calls_step_3),
        "Messages", *privateRoles,
    ),
    CuratedEntry(
        "quick_exit", R.string.helperfacts_exit_title, R.string.helperfacts_exit_summary,
        listOf(R.string.helperfacts_exit_step_1, R.string.helperfacts_exit_step_2),
        null, AccountRole.USER,
    ),
    CuratedEntry(
        "support_now", R.string.assist2_support_title, R.string.assist2_support_summary,
        listOf(R.string.assist2_support_step_1, R.string.assist2_support_step_2, R.string.assist2_support_step_3),
        "Hotlines", AccountRole.USER,
    ),
    CuratedEntry(
        "helper_privacy", R.string.helperfacts_privacy_title, R.string.helperfacts_privacy_summary,
        listOf(R.string.helperfacts_privacy_step_1, R.string.helperfacts_privacy_step_2),
        null, *AccountRole.entries.toTypedArray(),
    ),
    CuratedEntry(
        "staff_away", R.string.helperfacts_away_title, R.string.helperfacts_away_summary,
        listOf(R.string.helperfacts_away_step_1, R.string.helperfacts_away_step_2, R.string.helperfacts_away_step_3),
        "Messages", AccountRole.USER,
    ),
    CuratedEntry(
        "staff_shift", R.string.helperfacts_shift_title, R.string.helperfacts_shift_summary,
        listOf(R.string.helperfacts_shift_step_1, R.string.helperfacts_shift_step_2, R.string.helperfacts_shift_step_3),
        null, AccountRole.STAFF,
    ),
    CuratedEntry(
        "staff_handover", R.string.helperfacts_handover_title, R.string.helperfacts_handover_summary,
        listOf(R.string.helperfacts_handover_step_1, R.string.helperfacts_handover_step_2),
        null, AccountRole.STAFF,
    ),
    CuratedEntry(
        "team_shifts", R.string.helperfacts_team_title, R.string.helperfacts_team_summary,
        listOf(R.string.helperfacts_team_step_1, R.string.helperfacts_team_step_2),
        null, AccountRole.ADMIN,
    ),
)

/**
 * Translated answers that apply to this role.
 *
 * @param context Context in the language to answer in.
 * @param role Signed in account role.
 */
internal fun curatedHelperTopics(context: Context, role: AccountRole): List<HelperTopic> =
    curatedEntries.filter { role in it.roles }.map { entry ->
        HelperTopic(
            entry.id,
            context.getString(entry.title),
            context.getString(entry.summary),
            entry.steps.map(context::getString),
            entry.page,
        )
    }
