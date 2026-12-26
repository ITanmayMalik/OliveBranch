// The open conversation and its saved earlier ones: engine answers after a short pause, with an optional filtered model reply.
package com.olive.app.ui.users.user.helper

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olive.app.data.helper.HelperAction
import com.olive.app.data.helper.HelperAnswer
import com.olive.app.data.helper.HelperAssistant
import com.olive.app.data.helper.HelperChatLibrary
import com.olive.app.data.helper.HelperChatRecord
import com.olive.app.data.helper.HelperContextSource
import com.olive.app.data.helper.HelperEngine
import com.olive.app.data.helper.HelperIntent
import com.olive.app.data.helper.HelperModel
import com.olive.app.data.helper.HelperPendingAction
import com.olive.app.data.helper.HelperSafety
import com.olive.app.data.helper.HelperSavedMessage
import com.olive.app.data.helper.buildHelperContext
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val HELPER_QUESTION_LIMIT = 500
private const val HELPER_FACTS_LIMIT = 1500

/**
 * What an assistant answer needs.
 *
 * @property source Reads the session at the moment of the question; null for roles without personal answers.
 * @property pause Typing pause for a reply of the given length.
 */
internal class HelperTurn(
    val assistant: HelperAssistant,
    val source: () -> HelperContextSource?,
    val pause: suspend (Int) -> Unit = {},
)

/** A short wait before a reply, so it reads as an answer rather than an instant switch. */
internal fun helperReplyPauseMillis(replyLength: Int): Long = 900L + replyLength.coerceIn(0, 260) * 5L

/**
 * Holds the open chat and the list of earlier ones. A new object starts empty until [resume] brings back the latest
 * saved chat, and a chat is only listed and saved once it has a question. Nothing is logged, and [clear] drops everything from memory while the saved
 * copies stay.
 *
 * @param library Saved chats of a signed-in User; null keeps chats for this visit only.
 */
internal class HelperConversation(
    private val scope: CoroutineScope,
    private val model: HelperModel,
    private val library: HelperChatLibrary? = null,
    private val now: () -> Long = System::currentTimeMillis,
) {
    val messages = mutableStateListOf<HelperMessage>()
    var busy by mutableStateOf(false)
        private set
    // Held here rather than in saved state, so one call to clear forgets it all.
    var input by mutableStateOf("")
    var pending by mutableStateOf<HelperPendingAction?>(null)
    private var job: Job? = null
    private var actionJob: Job? = null
    private var nextId = 0
    // Set once the person starts or removes a chat, after which an earlier one is never brought back by itself.
    private var chose = false
    /** Whether a confirmed action is still being carried out. */
    var acting by mutableStateOf(false)
        private set

    /** The open chat. It joins [chats] with its first question. */
    var current by mutableStateOf(newId())
        private set

    /** Chats with at least one question, newest first. */
    val chats = mutableStateListOf<HelperChatRecord>()
    private val deleted = mutableSetOf<String>()

    /** Goes up with every [clear], so chats that were still loading are not shown afterwards. */
    var generation = 0
        private set

    /** The first question of a chat, used as its title. */
    fun title(chat: String): String = chats.firstOrNull { it.id == chat }?.title.orEmpty()

    /** Lists saved chats that finished loading. A newer copy already in memory wins. */
    fun showSaved(saved: List<HelperChatRecord>, asked: Int = generation) {
        if (asked != generation) return
        val held = chats.associateBy { it.id }
        val listed = saved.filterNot { it.id in deleted }.map { record ->
            held[record.id]?.takeIf { it.updatedAt > record.updatedAt } ?: record
        }
        val open = held[current]?.takeIf { open -> listed.none { it.id == open.id } }
        chats.clear()
        chats.addAll((listed + listOfNotNull(open)).sortedByDescending { it.updatedAt })
    }

    /** Carries on the latest chat, so leaving the helper and coming back keeps the same conversation. */
    fun resume() {
        if (chose || busy || messages.isNotEmpty()) return
        val latest = chats.firstOrNull() ?: return
        current = latest.id
        messages.addAll(latest.messages.map(::restored))
    }

    /** Starts an empty chat. The one that was open stays in the list. */
    fun newChat() {
        chose = true
        if (messages.isEmpty()) return
        leave()
        current = newId()
    }

    /** Shows an earlier chat again. */
    fun open(chat: String) {
        if (chat == current) return
        val record = chats.firstOrNull { it.id == chat } ?: return
        leave()
        current = chat
        messages.addAll(record.messages.map(::restored))
    }

    fun delete(chat: String) {
        chose = true
        // Marked first, so putting the open chat away cannot save it again.
        deleted += chat
        if (chat == current) {
            leave()
            current = newId()
        }
        chats.removeAll { it.id == chat }
        library?.delete(chat)
    }

    fun deleteAll() {
        chose = true
        deleted += chats.map { it.id }
        deleted += current
        leave()
        current = newId()
        chats.clear()
        library?.deleteAll()
    }

    /** Puts the open chat away. A reply still being written stops, and nothing typed or waiting follows to the next one. */
    private fun leave() {
        stop()
        messages.clear()
        input = ""
        pending = null
    }

    private fun newId() = UUID.randomUUID().toString()

    /** Saves the open chat if it has a question and something in it changed. */
    private fun persist() {
        val question = messages.firstOrNull { it.fromUser } ?: return
        val old = chats.firstOrNull { it.id == current }
        keep(current, old, old?.title ?: question.text, messages.map(::saved))
    }

    private fun keep(id: String, old: HelperChatRecord?, title: String, lines: List<HelperSavedMessage>) {
        if (id in deleted) return
        val time = now()
        val record = HelperChatRecord(id, old?.createdAt ?: time, time, title, lines).trimmed()
        if (old?.messages == record.messages) return
        chats.removeAll { it.id == id }
        chats.add(0, record)
        library?.save(record)
    }

    private fun saved(message: HelperMessage): HelperSavedMessage {
        val urgent = message.answer?.urgent == true
        val closing = message.reply?.closing?.takeUnless { urgent }
        return HelperSavedMessage(
            fromUser = message.fromUser,
            text = listOfNotNull(message.text, closing).joinToString("\n"),
            modelText = message.modelText,
            urgent = urgent,
            hotlines = message.answer?.hotlines.orEmpty().map { it.copy(kind = null) },
        )
    }

    /** A saved bubble. Answers keep their safety cards; their old buttons are not brought back. */
    private fun restored(line: HelperSavedMessage) = HelperMessage(
        id = nextId++, fromUser = line.fromUser, text = line.text, modelText = line.modelText,
        answer = if (line.fromUser) null else HelperAnswer(line.text, line.hotlines, urgent = line.urgent),
    )

    /**
     * Returns false when the question was not accepted. While a reply is being written only an urgent
     * message is accepted; it stops that reply so the urgent options appear at once.
     *
     * @param turn Adds personal answers and the typing pause. Without it only the engine answers.
     */
    fun ask(
        engine: HelperEngine, question: String, modelReady: Boolean, languageTag: String, turn: HelperTurn? = null,
    ): Boolean {
        val asked = question.trim()
        if (asked.isEmpty()) return false
        if (busy) {
            if (!HelperSafety.isUrgent(asked)) return false
            stop()
        }
        messages += HelperMessage(nextId++, fromUser = true, text = asked)
        persist()
        busy = true
        if (turn != null) {
            job = scope.launch { answer(engine, asked, modelReady, languageTag, turn) }
            return true
        }
        job = scope.launch {
            val answer = withContext(Dispatchers.Default) { engine.answer(asked) }
            val urgent = answer.urgent || HelperSafety.isUrgent(asked)
            val useModel = modelReady && !urgent
            val id = nextId++
            messages += HelperMessage(
                id, fromUser = false, text = answer.text,
                answer = answer.copy(urgent = urgent), done = !useModel,
            )
            if (useModel) streamReply(id, engine, asked, languageTag)
            persist()
            busy = false
        }
        return true
    }

    /** One assistant answer. The personal context exists only inside this call. */
    private suspend fun answer(
        engine: HelperEngine, asked: String, modelReady: Boolean, languageTag: String, turn: HelperTurn,
    ) {
        val source = turn.source()
        // The last answer lets a follow-up such as "what about hers?" work, but only for the same account.
        val earlier = messages.lastOrNull { !it.fromUser && it.reply != null }
        val (reply, owner) = withContext(Dispatchers.Default) {
            val context = source?.let { buildHelperContext(it, asked) }
            val previous = earlier?.reply?.takeIf { context != null && earlier.ownerUid == context.ownerUid }
            turn.assistant.reply(asked, context, previous) to context?.ownerUid
        }
        // Someone in danger never waits for a typing effect.
        if (!reply.answer.urgent) turn.pause(reply.answer.text.length)
        // The model rewords app help and answers everyday questions. Personal answers and advice stay with the fixed rules.
        val everyday = reply.askModel
        val useModel = modelReady && (everyday || (reply.intent == HelperIntent.APP_HELP && reply.answer.confident))
        // An installed model has nothing left to download.
        val actions = if (modelReady) reply.actions - HelperAction.GetModel else reply.actions
        // The model writes its own draft or list, so buttons that would send or save the fixed one are left out.
        val shown = reply.copy(
            actions = if (useModel && everyday) actions.filterNot { it is HelperAction.SendMessage || it is HelperAction.SaveNote }
            else actions,
        )
        val body = reply.modelIntro.takeIf { useModel && everyday } ?: reply.answer.text
        val id = nextId++
        messages += HelperMessage(
            id, fromUser = false, text = body, answer = reply.answer,
            done = !useModel, reply = shown, ownerUid = owner, fallback = reply.answer.text.takeIf { it != body }, fallbackActions = actions,
        )
        if (useModel) streamReply(id, engine, asked, languageTag, everyday)
        persist()
        busy = false
    }

    /** Runs one confirmed action at a time and adds its result, such as whether a plan step was saved. */
    fun act(pause: suspend (Int) -> Unit = {}, perform: suspend () -> String?) {
        if (actionJob?.isActive == true) return
        val asked = current
        actionJob = scope.launch {
            acting = true
            perform()?.let {
                pause(it.length)
                val result = HelperMessage(nextId++, fromUser = false, text = it)
                // The result belongs to the chat it was confirmed in, and is dropped if that chat was deleted.
                if (asked == current) {
                    messages += result
                    persist()
                } else chats.firstOrNull { it.id == asked }?.let { keep(asked, it, it.title, it.messages + saved(result)) }
            }
            acting = false
        }
    }

    /** Adds the model's wording under the engine's cards. Any failure keeps the engine answer. */
    private suspend fun streamReply(id: Int, engine: HelperEngine, question: String, languageTag: String, general: Boolean = false) {
        try {
            // Each emission is the whole reply so far.
            var reply = ""
            val facts = if (general) "" else withContext(Dispatchers.Default) { engine.facts(question, HELPER_FACTS_LIMIT) }
            model.reply(question, facts, languageTag, general).collect { whole ->
                // A stopped reply must never add late words.
                currentCoroutineContext().ensureActive()
                reply = whole
                val shown = HelperSafety.cleanModelText(helperCompleteSentences(reply), general)
                update(id) { it.copy(modelText = shown) }
            }
            currentCoroutineContext().ensureActive()
            val last = HelperSafety.cleanModelText(reply, general)
            update(id) { it.copy(modelText = last).finished() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            update(id) { it.copy(modelText = null).finished() }
        }
    }

    /** Without any words from the model, the answer goes back to what the fixed rules said. */
    private fun HelperMessage.finished() =
        if (modelText != null || fallback == null) copy(done = true)
        else copy(text = fallback, reply = reply?.copy(actions = fallbackActions), done = true)

    private fun update(id: Int, change: (HelperMessage) -> HelperMessage) {
        val index = messages.indexOfFirst { it.id == id }
        if (index >= 0) messages[index] = change(messages[index])
    }

    /** Stops the current reply, keeping whatever already passed the filter. */
    fun stop() {
        if (!busy) return
        job?.cancel()
        job = null
        model.stop()
        messages.filterNot { it.done }.forEach { unfinished -> update(unfinished.id) { it.finished() } }
        persist()
        busy = false
    }

    /** Forgets every chat, the typed words and any action waiting for a yes. Saved copies are not deleted. */
    fun clear() {
        stop()
        actionJob?.cancel()
        actionJob = null
        acting = false
        chose = false
        messages.clear()
        chats.clear()
        deleted.clear()
        input = ""
        pending = null
        current = newId()
        generation++
    }
}
