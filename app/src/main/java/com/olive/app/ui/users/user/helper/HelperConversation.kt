// In-memory conversation: instant engine answers, with an optional filtered model reply.
package com.olive.app.ui.users.user.helper

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olive.app.data.helper.HelperAction
import com.olive.app.data.helper.HelperAssistant
import com.olive.app.data.helper.HelperContextSource
import com.olive.app.data.helper.HelperEngine
import com.olive.app.data.helper.HelperIntent
import com.olive.app.data.helper.HelperModel
import com.olive.app.data.helper.HelperPendingAction
import com.olive.app.data.helper.HelperSafety
import com.olive.app.data.helper.buildHelperContext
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

/**
 * Holds the chats for one visit: the open one and the earlier ones listed at the side. Nothing here is written to disk
 * or logged, and [clear] forgets all of them.
 */
internal class HelperConversation(private val scope: CoroutineScope, private val model: HelperModel) {
    val messages = mutableStateListOf<HelperMessage>()
    var busy by mutableStateOf(false)
        private set
    // Held here rather than in saved state, so one call to clear forgets it all.
    var input by mutableStateOf("")
    var pending by mutableStateOf<HelperPendingAction?>(null)
    private var job: Job? = null
    private var actionJob: Job? = null
    private var nextId = 0

    /** The open chat. It joins [chats] with its first question. */
    var current by mutableIntStateOf(0)
        private set
    private var lastChat = 0

    /** Chats with at least one question, newest first. */
    val chats = mutableStateListOf<Int>()
    // Messages of the chats that are not open.
    private val kept = mutableMapOf<Int, List<HelperMessage>>()

    /** The first question of a chat, used as its title. */
    fun title(chat: Int): String =
        (if (chat == current) messages else kept[chat].orEmpty()).firstOrNull { it.fromUser }?.text.orEmpty()

    /** Starts an empty chat and keeps the one that was open in the list. */
    fun newChat() {
        if (messages.isEmpty()) return
        leave()
        current = ++lastChat
    }

    /** Shows an earlier chat again. */
    fun open(chat: Int) {
        if (chat == current || chat !in chats) return
        leave()
        current = chat
        messages.addAll(kept.remove(chat).orEmpty())
    }

    fun delete(chat: Int) {
        if (chat == current) {
            leave()
            current = ++lastChat
        }
        chats.remove(chat)
        kept.remove(chat)
    }

    /** Puts the open chat away. A reply still being written stops, and nothing typed or waiting follows to the next one. */
    private fun leave() {
        stop()
        if (messages.isNotEmpty()) kept[current] = messages.toList()
        messages.clear()
        input = ""
        pending = null
    }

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
        if (current !in chats) chats.add(0, current)
        messages += HelperMessage(nextId++, fromUser = true, text = asked)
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
        val shown = if (modelReady) reply.copy(actions = reply.actions - HelperAction.GetModel) else reply
        val body = reply.modelIntro.takeIf { useModel && everyday } ?: reply.answer.text
        val id = nextId++
        messages += HelperMessage(
            id, fromUser = false, text = body, answer = reply.answer,
            done = !useModel, reply = shown, ownerUid = owner, fallback = reply.answer.text.takeIf { it != body },
        )
        if (useModel) streamReply(id, engine, asked, languageTag, everyday)
        busy = false
    }

    /** Runs one confirmed action at a time and adds its result, such as whether a plan step was saved. */
    fun act(perform: suspend () -> String?) {
        if (actionJob?.isActive == true) return
        val asked = current
        actionJob = scope.launch {
            perform()?.let {
                val result = HelperMessage(nextId++, fromUser = false, text = it)
                // The result belongs to the chat it was confirmed in, and is dropped if that chat was deleted.
                if (asked == current) messages += result
                else kept[asked]?.let { earlier -> kept[asked] = earlier + result }
            }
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
        copy(text = fallback?.takeIf { modelText == null } ?: text, done = true)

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
        busy = false
    }

    /** Forgets every chat, the typed words and any action waiting for a yes. */
    fun clear() {
        stop()
        actionJob?.cancel()
        actionJob = null
        messages.clear()
        chats.clear()
        kept.clear()
        input = ""
        pending = null
    }
}
