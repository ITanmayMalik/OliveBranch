// The staggered notes board: search, filters, pinned and other cards.
package com.olive.app.ui.users.user.notes

import com.olive.app.ui.shared.oliveAppear
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.olive.app.R
import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.data.safety.SharedPrivateEntry
import com.olive.app.ui.shared.AccessibleMessage
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LoadingSkeleton
import com.olive.app.ui.shared.LocalPrivateBottomClearance
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveEmptyState
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveTopBar
import com.olive.app.ui.shared.SkeletonLayout
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.oliveBump
import com.olive.app.ui.shared.oliveEaseIn
import com.olive.app.ui.shared.oliveFreshen
import com.olive.app.ui.shared.walkthroughTarget
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.shared.navigation.Status
import java.time.format.DateTimeFormatter

/** Search, filter and view choices for the board. */
internal data class NoteBoardFilter(
    val search: String,
    val kind: PrivateEntryKind?,
    val newestFirst: Boolean,
    val gridView: Boolean,
) {
    val active get() = search.isNotBlank() || kind != null

    fun accepts(entry: PrivateEntry): Boolean =
        entry.deletedAt == null && (kind == null || entry.kind == kind) &&
            (search.isBlank() || entry.title.contains(search, ignoreCase = true) ||
                entry.body.contains(search, ignoreCase = true))
}

/** What the board can ask its page to do. */
internal class NoteBoardActions(
    val onFilter: (NoteBoardFilter) -> Unit,
    val onOpen: (PrivateEntry) -> Unit,
    val onOpenLog: (String) -> Unit,
    val onOpenTrash: () -> Unit,
    val onSelect: (String) -> Unit,
    val onClearSelection: () -> Unit,
    val onPinSelected: (List<PrivateEntry>) -> Unit,
    val onTrashSelected: (List<PrivateEntry>) -> Unit,
    val onShare: (PrivateEntry) -> Unit,
    val onNewNote: () -> Unit,
    val onNewIncident: () -> Unit,
)

/** One card per row once text is large, so titles are not squeezed. Wide screens get extra columns. */
@Composable
private fun boardColumns(gridView: Boolean): Int {
    val width = LocalConfiguration.current.screenWidthDp
    return when {
        !gridView || LocalDensity.current.fontScale >= LARGE_TEXT_SCALE -> 1
        width >= 840 -> 4
        width >= 600 -> 3
        else -> 2
    }
}

/**
 * Keep-style board of the user's own entries and those shared with them.
 *
 * @param trashedCount Entries waiting in the trash, shown on its button.
 */
@Composable
internal fun NoteBoard(
    session: SessionViewModel,
    gridState: LazyStaggeredGridState,
    formatter: DateTimeFormatter,
    filter: NoteBoardFilter,
    selectedIds: Set<String>,
    trashedCount: Int,
    actions: NoteBoardActions,
) {
    val ready = !session.loadingHistory && !session.historyLoadFailed
    val filtered = session.privateEntries.filter(filter::accepts).let { list ->
        if (filter.newestFirst) list.sortedByDescending { it.updatedAt } else list.sortedBy { it.updatedAt }
    }
    val (pinned, others) = filtered.partition { it.pinned }
    val shared = session.sharedPrivateEntries.filter { filter.accepts(it.entry) }.let { list ->
        if (filter.newestFirst) list.sortedByDescending { it.entry.updatedAt } else list.sortedBy { it.entry.updatedAt }
    }
    // Only cards that are still listed count, so an action never touches one hidden by a filter.
    val selected = filtered.filter { it.id in selectedIds }
    val selecting = selected.isNotEmpty()
    val scrolled by remember(gridState) {
        derivedStateOf { gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0 }
    }
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val columns = boardColumns(filter.gridView)
    val card: @Composable (PrivateEntry, Modifier) -> Unit = { entry, modifier ->
        PrivateNoteCard(
            entry = entry,
            formatter = formatter,
            open = { actions.onOpen(entry) },
            pin = { session.togglePrivateEntryPin(entry.id) },
            openLog = { actions.onOpenLog(entry.id) },
            modifier = modifier,
            viewerUid = session.coverAccountId,
            documentsController = session.documents,
            compact = columns > 1,
            selecting = selecting,
            chosen = entry.id in selectedIds,
            onSelect = { actions.onSelect(entry.id) },
        )
    }
    Column(Modifier.fillMaxSize()) {
        if (selecting) {
            NoteSelectionBar(
                count = selected.size,
                allPinned = selected.all { it.pinned },
                enabled = !session.busy,
                onClear = actions.onClearSelection,
                onPin = { actions.onPinSelected(selected) },
                onShare = selected.singleOrNull()?.takeIf { !session.localMode }?.let { entry -> { actions.onShare(entry) } },
                onTrash = { actions.onTrashSelected(selected) },
            )
            com.olive.app.ui.shared.LocalPrivateBarFooter.current?.invoke()
        } else {
            BoardTopBar(session, scrolled, ready, trashedCount, actions.onOpenTrash)
            NewEntryButtons(enabled = !session.busy, onNote = actions.onNewNote, onIncident = actions.onNewIncident)
        }
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(columns),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            state = gridState,
            contentPadding = PaddingValues(
                start = OliveSpace.lg, end = OliveSpace.lg, top = OliveSpace.xs,
                bottom = maxOf(OliveSpace.xxl, LocalPrivateBottomClearance.current),
            ),
            verticalItemSpacing = OliveSpace.md,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            val wide = StaggeredGridItemSpan.FullLine
            if (session.loadingHistory) {
                items(3, key = { "loading_note_$it" }, span = { wide }) { LoadingSkeleton(SkeletonLayout.Notes, rows = 1) }
                return@LazyVerticalStaggeredGrid
            }
            if (session.historyLoadFailed) {
                item(key = "failed", span = wide) {
                    OliveNotice(
                        text = stringResource(R.string.ft_notes_load_failed),
                        icon = Icons.Outlined.ErrorOutline,
                        tint = OliveTileColor.Rose,
                        modifier = Modifier.oliveEaseIn().semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                return@LazyVerticalStaggeredGrid
            }
            item(key = "controls", span = wide) {
                NoteBoardControls(
                    search = filter.search,
                    kind = filter.kind,
                    newestFirst = filter.newestFirst,
                    gridView = filter.gridView,
                    onSearchChange = { actions.onFilter(filter.copy(search = it)) },
                    onKindChange = { actions.onFilter(filter.copy(kind = it)) },
                    onOrderChange = { actions.onFilter(filter.copy(newestFirst = it)) },
                    onToggleGridView = { actions.onFilter(filter.copy(gridView = !filter.gridView)) },
                )
            }
            if (session.message != null || session.busy) item(key = "status", span = wide) { Status(session) }
            if (filter.active) item(key = "matches", span = wide) {
                val total = filtered.size + shared.size
                AccessibleMessage(
                    pluralStringResource(R.plurals.note_search_results_count, total, total),
                    modifier = Modifier.oliveFreshen(total),
                )
            }
            if (filtered.isEmpty() && shared.isEmpty()) item(key = "empty", span = wide) {
                OliveEmptyState(
                    icon = Icons.Outlined.EditNote,
                    title = stringResource(
                        if (filter.active) R.string.notes_board_no_matching_entries else R.string.no_private_entries_yet,
                    ),
                    message = stringResource(
                        if (filter.active) R.string.plan_notes_search_help else R.string.notes_keep_empty_help,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (pinned.isNotEmpty()) {
                item(key = "pinned_header", span = wide) { NoteGroupHeader(stringResource(R.string.pinned)) }
                itemsIndexed(pinned, key = { _, it -> it.id }) { index, entry ->
                    val rise = Modifier.oliveAppear(minOf(index, 4))
                    card(entry, if (motion) Modifier.animateItem().then(rise) else Modifier)
                }
                if (others.isNotEmpty()) item(key = "others_header", span = wide) {
                    NoteGroupHeader(stringResource(R.string.notes_keep_others))
                }
            }
            itemsIndexed(others, key = { _, it -> it.id }) { index, entry ->
                val rise = Modifier.oliveAppear(minOf(index, 4))
                card(entry, if (motion) Modifier.animateItem().then(rise) else Modifier)
            }
            if (shared.isNotEmpty()) item(key = "shared_header", span = wide) {
                NoteGroupHeader(stringResource(R.string.notes_shared_with_you))
            }
            itemsIndexed(shared, key = { _, it -> "shared_${it.entry.id}" }) { index, item ->
                val rise = Modifier.oliveAppear(minOf(index, 4))
                SharedCard(session, item, formatter, if (motion) Modifier.animateItem().then(rise) else Modifier)
            }
            // A hint for a blank board only, so it goes once any note exists.
            val blank = session.privateEntries.none { it.deletedAt == null } && session.sharedPrivateEntries.isEmpty()
            if (blank && !filter.active) item(key = "ideas", span = wide) { WorthWritingDown() }
        }
    }
}

@Composable
private fun BoardTopBar(
    session: SessionViewModel,
    scrolled: Boolean,
    ready: Boolean,
    trashedCount: Int,
    onOpenTrash: () -> Unit,
) {
    OliveTopBar(
        title = {
            Text(
                stringResource(R.string.notes_incidents),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )
        },
        scrolled = scrolled,
        leading = {
            IconButton(onClick = session.navigation::back, modifier = Modifier.testTag("safe_home")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.ui_previous_safe_page))
            }
        },
        actions = {
            IconButton(
                onClick = onOpenTrash,
                enabled = ready,
                modifier = Modifier.walkthroughTarget("open_scratchpad").testTag("open_scratchpad"),
            ) {
                BadgedBox(badge = { if (ready && trashedCount > 0) TrashCount(trashedCount) }) {
                    Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.ui_trash))
                }
            }
        },
    )
}

@Composable
private fun SharedCard(
    session: SessionViewModel,
    item: SharedPrivateEntry,
    formatter: DateTimeFormatter,
    modifier: Modifier,
) {
    SharedPrivateNoteCard(
        item = item,
        ownerDisplayName = session.messages.friends.firstOrNull { it.uid == item.ownerUid }?.username
            ?: stringResource(R.string.account),
        formatter = formatter,
        onOpen = { session.messages.openSharedPrivateEntry(item.entry.id) },
        modifier = modifier,
        viewerUid = session.coverAccountId,
        documentsController = session.documents,
    )
}

/** Green, because a count of deleted notes is not a warning. */
@Composable
private fun TrashCount(count: Int) {
    Badge(
        modifier = Modifier.oliveBump(count),
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
    ) { Text(count.toString()) }
}
