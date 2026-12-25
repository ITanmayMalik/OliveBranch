// The private helper: a chat page with its earlier chats at the side. It answers on this phone and saves nothing.
package com.olive.app.ui.users.user.helper

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.helper.HelperAction
import com.olive.app.data.helper.HelperAssistant
import com.olive.app.data.helper.HelperEngine
import com.olive.app.data.helper.HelperModel
import com.olive.app.data.helper.HelperModelState
import com.olive.app.data.helper.HelperPendingAction
import com.olive.app.data.helper.HelperSafety
import com.olive.app.data.helper.HelperStrings
import com.olive.app.data.helper.HelperTexts
import com.olive.app.data.helper.buildHelperContext
import com.olive.app.data.helper.curatedHelperTopics
import com.olive.app.data.helper.helperPageAction
import com.olive.app.data.helper.helperStarters
import com.olive.app.data.helper.loadHelperHotlines
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.LocalBottomEndReserve
import com.olive.app.ui.shared.LocalPrivateFrame
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveOutline
import com.olive.app.ui.shared.OlivePrivateLayout
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTopBar
import com.olive.app.ui.shared.OliveTypingBubble
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.oliveTypingPause
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.olive.app.ui.shared.OliveFilledIconButton as FilledIconButton
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveTextButton as TextButton

private const val PANEL_MS = 200
private val WideLayout = 600.dp
private val WidePanelWidth = 260.dp
private val MinPanelWidth = 200.dp
private val MaxPanelWidth = 300.dp
private val PanelGap = 72.dp

/**
 * Chat page for questions about the app and where to get help. Nothing typed is saved or sent,
 * and every chat is dropped when the page closes.
 *
 * @param role Account type, which decides the suggestions and topics.
 * @param onOpenPage Receives the name of the Safe App page to open.
 * @param onBack Leaves the helper.
 * @param region Optional province code used to prefer local hotlines.
 * @param session Personal answers and actions for a signed-in User; null keeps the helper general.
 */
@Composable
internal fun OliveHelperScreen(
    role: AccountRole,
    onOpenPage: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    region: String? = null,
    session: HelperSession? = null,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val languageTag = LocalConfiguration.current.locales[0].toLanguageTag()
    val texts = HelperTexts(
        urgent = stringResource(R.string.helper_answer_urgent),
        hotlineIntro = stringResource(R.string.helper_answer_hotlines),
        topicIntro = stringResource(R.string.helper_answer_topic),
        unknown = stringResource(R.string.helper_answer_unknown),
    )
    val engine by produceState<HelperEngine?>(null, context, resources, role, region, texts) {
        value = withContext(Dispatchers.IO) {
            HelperEngine(
                topics = helperNavigationTopics(role, resources::getString),
                hotlines = loadHelperHotlines(context),
                curated = curatedHelperTopics(context, role),
                region = region,
                texts = texts,
            )
        }
    }
    val model = remember(context) { HelperModel(context) }
    val modelState by model.state.collectAsState()
    val scope = rememberCoroutineScope()
    val chat = remember(role, model) { HelperConversation(scope, model) }
    val strings = remember(resources) { HelperStrings { id, values -> resources.getString(id, *values) } }
    val motion = remember(context) { isMotionEnabled(context) }
    var showSettings by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    DisposableEffect(model) {
        onDispose {
            model.stop()
            model.close()
        }
    }
    DisposableEffect(chat, session) {
        session?.onClear(chat::clear)
        onDispose {
            session?.onClear(null)
            chat.clear()
        }
    }

    val listState = rememberLazyListState()
    val lastMessage = chat.messages.lastOrNull()
    LaunchedEffect(chat.current, chat.messages.size, chat.busy, lastMessage?.modelText) {
        // Bring the newest question to the top so its urgent options are the first thing seen.
        val question = chat.messages.indexOfLast { it.fromUser }
        if (question >= 0) listState.animateScrollToItem(question)
    }

    fun ask(question: String) {
        val ready = engine ?: return
        val turn = HelperTurn(
            assistant = HelperAssistant(ready, role, strings),
            source = { helperSourceFor(role, session) },
            pause = { length -> oliveTypingPause(length, motion) },
        )
        if (chat.ask(ready, question, modelState is HelperModelState.Ready, languageTag, turn)) {
            chat.input = ""
            keyboard?.hide()
        }
    }

    fun run(pending: HelperPendingAction) {
        chat.act { session?.perform(pending)?.let { resources.getString(it) } }
    }

    /** Runs simple actions at once and holds the others until the person has read what they do. */
    fun choose(message: HelperMessage, action: HelperAction) {
        if (action == HelperAction.GetModel) {
            showSettings = true
            return
        }
        val pending = HelperPendingAction(action, message.ownerUid, role)
        if (action.needsConfirmation) chat.pending = pending else run(pending)
    }

    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    // Quick Exit and the menu button float over the bottom corners. The private frame makes room for them by itself
    // while the keyboard is open.
    val floatingClearance =
        if ((LocalPrivateFrame.current || LocalQuickExit.current != null) && !imeVisible) com.olive.app.ui.shared.LocalPrivateBottomClearance.current
        else OliveSpace.sm

    val density = LocalDensity.current
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    var pageWidth by remember { mutableIntStateOf(with(density) { screenWidth.roundToPx() }) }
    val wide = with(density) { pageWidth.toDp() } >= WideLayout
    var wideOpen by remember { mutableStateOf(true) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    fun showPanel(open: Boolean) {
        val target = if (open) DrawerValue.Open else DrawerValue.Closed
        scope.launch {
            if (!motion) drawer.snapTo(target) else if (open) drawer.open() else drawer.close()
        }
    }

    val chatColumn: @Composable () -> Unit = {
        Column(Modifier.fillMaxSize()) {
            OliveTopBar(
                title = {},
                scrolled = listState.canScrollBackward,
                leading = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    ) {
                        TextButton(onClick = onBack, modifier = Modifier.testTag("helper_back")) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, null)
                            Text(stringResource(R.string.back))
                        }
                        HelperHistoryButton(open = if (wide) wideOpen else drawer.targetValue == DrawerValue.Open) {
                            if (wide) wideOpen = !wideOpen
                            else {
                                keyboard?.hide()
                                showPanel(true)
                            }
                        }
                    }
                },
                actions = {
                    if (modelState != HelperModelState.Unsupported) {
                        IconButton(onClick = { showSettings = true }, modifier = Modifier.testTag("helper_settings")) {
                            Icon(Icons.Outlined.Settings, stringResource(R.string.helper_settings_title))
                        }
                    }
                },
            )
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().testTag("helper_messages"),
                state = listState,
                contentPadding = PaddingValues(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
                // A new chat sits just above the text box.
                verticalArrangement = if (chat.messages.isEmpty()) Arrangement.spacedBy(OliveSpace.md, Alignment.Bottom)
                else Arrangement.spacedBy(OliveSpace.md),
            ) {
                if (chat.messages.isEmpty()) item(key = "start") {
                    // Only the ids of the questions are kept, never what they were based on.
                    val starters by remember(session, role) {
                        derivedStateOf {
                            helperStarters(helperSourceFor(role, session)?.let { buildHelperContext(it, "") })
                        }
                    }
                    HelperStart(starters, helperSuggestions(role), enabled = engine != null, onAsk = ::ask)
                }
                items(chat.messages, key = { it.id }) { message ->
                    HelperMessageItem(
                        message = message,
                        role = role,
                        latest = message.id == lastMessage?.id,
                        // Some pages act as soon as they open, so a User's page links follow the same rules as actions.
                        onOpenPage = { page -> if (session == null) onOpenPage(page) else choose(message, helperPageAction(page)) },
                        onAction = { choose(message, it) },
                        modelAvailable = modelState != HelperModelState.Unsupported,
                    )
                }
                if (chat.busy && lastMessage?.modelText == null) item(key = "typing") {
                    OliveTypingBubble(stringResource(R.string.helper_typing), Modifier.testTag("helper_typing")) {
                        HelperLeafAvatar(32.dp, swaying = true)
                    }
                }
            }
            HelperPrivateKeyboard {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Column {
                        HorizontalDivider(thickness = 0.5.dp, color = OliveHairline)
                        Row(
                            Modifier.fillMaxWidth().padding(
                                start = OliveSpace.lg,
                                // With the keyboard up, Quick Exit still floats at the bottom end, so Send stays clear of it.
                                end = if (imeVisible) maxOf(OliveSpace.lg, LocalBottomEndReserve.current) else OliveSpace.lg,
                                top = OliveSpace.sm, bottom = floatingClearance,
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                        ) {
                            val inputLabel = stringResource(R.string.helper_input_hint)
                            OutlinedTextField(
                                value = chat.input,
                                onValueChange = { chat.input = it.take(HELPER_QUESTION_LIMIT) },
                                placeholder = { Text(inputLabel) },
                                maxLines = 4,
                                shape = RoundedCornerShape(24.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = ElevatedPaper,
                                    unfocusedContainerColor = ElevatedPaper,
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                    unfocusedBorderColor = OliveOutline,
                                ),
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Sentences,
                                    autoCorrectEnabled = false,
                                    imeAction = ImeAction.Send,
                                ),
                                keyboardActions = KeyboardActions(onSend = { ask(chat.input) }),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("helper_input"),
                            )
                            // An urgent message can always be sent, even while a reply is being written.
                            val urgentInput = remember(chat.input) { HelperSafety.isUrgent(chat.input) }
                            if (chat.busy && !urgentInput) {
                                FilledIconButton(
                                    onClick = chat::stop,
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                    ),
                                    modifier = Modifier.size(48.dp).testTag("helper_stop"),
                                ) {
                                    Icon(Icons.Outlined.Stop, stringResource(R.string.helper_stop))
                                }
                            } else {
                                FilledIconButton(
                                    onClick = { ask(chat.input) },
                                    enabled = engine != null && chat.input.isNotBlank(),
                                    colors = IconButtonDefaults.filledIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                    ),
                                    modifier = Modifier.size(48.dp).testTag("helper_send"),
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.Send, stringResource(R.string.helper_send))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val panel: @Composable (Modifier) -> Unit = { panelModifier ->
        HelperHistoryPanel(
            chat,
            bottomClearance = floatingClearance,
            onNew = {
                chat.newChat()
                if (!wide) showPanel(false)
            },
            onOpen = {
                chat.open(it)
                if (!wide) showPanel(false)
            },
            modifier = panelModifier,
        )
    }

    Box(modifier.fillMaxSize().imePadding().testTag("helper_page").onSizeChanged { pageWidth = it.width }) {
        if (wide) Row(Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visible = wideOpen,
                enter = if (motion) expandHorizontally(tween(PANEL_MS)) else EnterTransition.None,
                exit = if (motion) shrinkHorizontally(tween(PANEL_MS)) else ExitTransition.None,
            ) {
                Row {
                    panel(Modifier.width(WidePanelWidth).fillMaxHeight())
                    VerticalDivider(thickness = 0.5.dp, color = OliveHairline)
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight()) { chatColumn() }
        } else ModalNavigationDrawer(
            drawerState = drawer,
            drawerContent = {
                ModalDrawerSheet(
                    // Room is left at the far side, where Quick Exit stays in reach.
                    modifier = Modifier.width(
                        with(density) { (pageWidth.toDp() - PanelGap).coerceIn(MinPanelWidth, MaxPanelWidth) },
                    ),
                    drawerContainerColor = MaterialTheme.colorScheme.background,
                    windowInsets = WindowInsets(0, 0, 0, 0),
                ) { panel(Modifier.fillMaxSize()) }
            },
        ) { chatColumn() }
    }

    // Back closes the side panel before it leaves the helper, which would forget the chats.
    BackHandler(enabled = !wide && drawer.isOpen) { showPanel(false) }

    chat.pending?.let { pending ->
        HelperActionDialog(
            pending.action,
            onConfirm = {
                chat.pending = null
                run(pending)
            },
            onDismiss = { chat.pending = null },
        )
    }

    if (showSettings) {
        HelperModelSheet(
            state = modelState,
            onDownload = model::download,
            onCancel = model::cancelDownload,
            onDelete = {
                chat.stop()
                model.delete()
            },
            onDismiss = { showSettings = false },
        )
    }
}
