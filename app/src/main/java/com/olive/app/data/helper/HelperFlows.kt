// Short follow-up questions that collect what an action still needs. Only words the person typed are ever saved.
package com.olive.app.data.helper

import com.olive.app.R
import com.olive.app.ui.users.shared.safetyplan.contactDetailsValid

internal enum class HelperAskKind { CONTACT_NAME, CONTACT_RELATIONSHIP, CONTACT_REACH, PERSON, PLAN_STEP }

/** What the last answer asked for, with what has been given so far. It lives only in the open chat. */
internal data class HelperAsking(
    val kind: HelperAskKind,
    val name: String = "",
    val relationship: String = "",
    val details: String = "",
    val safeToStay: Boolean = false,
)

internal object HelperFlows {
    private fun rules(vararg patterns: String) = patterns.map { Regex(it, RegexOption.IGNORE_CASE) }

    /** A request to add a contact that names nobody yet. "Save contact" is how dictation hears "safe contact". */
    private val bareContact = rules(
        "^(?:add|save|create)(?: an?| my)?(?: new)?(?: safe| save| trusted| emergency)? contacts?(?: please| for me)?[.!]*$",
        "^(?:add|save) (?:someone|somebody|a person) (?:as|to) (?:an? |my )?(?:safe |trusted |emergency )?contacts?[.!]*$",
        "^(?:ajoute|ajoutez|ajouter|enregistre|enregistrer)(?: un| mon)?(?: nouveau)? contact(?: sûr| de confiance| d(?:'|’)urgence)?[.!]*$",
        "^(?:añade|añadir|anade|agrega|agregar|guarda|guardar)(?: un| mi)?(?: nuevo)? contacto(?: seguro| de confianza| de emergencia)?[.!]*$",
        "^(?:أضف|اضف|أضيفي|اضيفي|احفظ) جهة اتصال(?: جديدة)?(?: آمنة| للطوارئ)?[.!]*$",
        "^(?:添加|新增|保存)(?:一个)?(?:安全|信任)?联系人[。！!]*$",
    )
    private val cancel = rules(
        "^(?:cancel|stop|never ?mind|forget it|annule[rz]?|laisse tomber|cancelar?|olvídalo|olvidalo|إلغاء|الغاء|ألغ|取消|算了|不用了)[.!。！]*$",
    )
    private val skip = rules(
        "^(?:skip|no|none|no thanks|not now|passer|passe|non|omitir|saltar|ninguno|ninguna|تخط|تخطي|لا|跳过|不用|没有)[.!。！]*$",
    )
    private val namePrefix = Regex(
        "^(?:(?:her|his|their|the) name is|name is|it(?:'|’)?s|it is|called|son nom est|elle s'appelle|il s'appelle|se llama|su nombre es|اسمها|اسمه|(?:他|她)(?:的名字)?(?:叫|是)|叫)[\\s:：,，]*",
        RegexOption.IGNORE_CASE,
    )
    private val relationPrefix = Regex(
        "^(?:(?:(?:she|he)(?:'|’)s|(?:she|he) is|they(?:'|’)re|they are|it(?:'|’)s|c'est|es)\\s+)?(?:(?:my|our|ma|mon|mi)\\s+)?",
        RegexOption.IGNORE_CASE,
    )
    private val chineseRelationPrefix = Regex("^(?:(?:他|她)?是)?(?:我的)?")
    private val phoneShape = Regex("\\+?\\(?\\p{Nd}(?:[ \\u00a0().\\-\\u2011]{0,3}\\p{Nd}){6,}")
    private val emailShape = Regex("[\\p{L}\\p{N}._%+-]+@[\\p{L}\\p{N}-]+(?:\\.[\\p{L}\\p{N}-]+)+")

    private fun tidy(value: String) = value.trim().trim('.', ',', ';', ':', '!', '"', '“', '”', '。', '，', '！').trim()

    fun isBareContact(request: String) = bareContact.any { it.containsMatchIn(request) }

    /** The next question for a contact, or the finished offer once everything has been asked. */
    fun contact(asking: HelperAsking): HelperCommand = HelperCommand(
        text = when (asking.kind) {
            HelperAskKind.CONTACT_NAME -> R.string.helper_fb_ask_name
            HelperAskKind.CONTACT_RELATIONSHIP -> R.string.helper_fb_ask_relationship
            else -> R.string.helper_fb_ask_reach
        },
        values = if (asking.kind == HelperAskKind.CONTACT_NAME) emptyList() else listOf(asking.name),
        asking = asking,
    )

    private fun offer(asking: HelperAsking, details: String) = HelperCommand(
        listOf(HelperAction.AddContact(asking.name, details, asking.safeToStay, asking.relationship)),
    )

    /**
     * Reads the answer to the last question.
     *
     * @return Null when the words are a different request, which then gets its own answer.
     */
    fun answer(asking: HelperAsking, question: String, known: HelperContext): HelperCommand? {
        val said = question.trim()
        if (cancel.any { it.containsMatchIn(said) }) return HelperCommand(text = R.string.helper_fb_cancelled)
        val folded = HelperMatching.normalize(said)
        if (said.endsWith('?') || said.endsWith('？') || said.endsWith('؟') || said.length > 200) return null
        if (isBareContact(said) || HelperIntents.asksToOpenPage(folded) ||
            HelperIntents.lookup(folded, HelperConcept.of(folded, typos = true), explicit = true) != null ||
            HelperProfileCommands.parse(said, known) != null || HelperCommands.parse(said, folded, known) != null
        ) return null
        // A sentence asking for advice is not a name or a number. Chinese has no spaces, so its word pairs are counted.
        if ((said.split(' ').size > 3 || HelperMatching.tokens(folded).size > 3) && HelperIntents.advice(folded) != null) return null
        val skipped = skip.any { it.containsMatchIn(said) }
        return when (asking.kind) {
            HelperAskKind.CONTACT_NAME -> {
                val reach = emailShape.find(said) ?: phoneShape.find(said)
                val name = tidy((if (reach == null) said else said.removeRange(reach.range)).replaceFirst(namePrefix, ""))
                    .take(HELPER_NOTE_TITLE_LIMIT)
                val details = reach?.value?.trim() ?: asking.details
                if (skipped || name.none(Char::isLetter)) contact(asking.copy(details = details))
                else contact(
                    asking.copy(
                        kind = if (asking.relationship.isBlank()) HelperAskKind.CONTACT_RELATIONSHIP else HelperAskKind.CONTACT_REACH,
                        name = name, details = details,
                    ),
                ).let { next ->
                    val ready = next.asking?.takeIf { it.kind == HelperAskKind.CONTACT_REACH && details.isNotBlank() }
                    if (ready == null) next else offer(ready, details)
                }
            }
            HelperAskKind.CONTACT_RELATIONSHIP -> {
                val relation = if (skipped) "" else tidy(said.replaceFirst(relationPrefix, "").replaceFirst(chineseRelationPrefix, "")).take(120)
                val next = asking.copy(kind = HelperAskKind.CONTACT_REACH, relationship = relation)
                if (next.details.isBlank()) contact(next) else offer(next, next.details)
            }
            HelperAskKind.CONTACT_REACH -> {
                val reach = (emailShape.find(said) ?: phoneShape.find(said))?.value?.trim()
                when {
                    skipped -> offer(asking, "")
                    reach != null && contactDetailsValid(reach) -> offer(asking, reach)
                    else -> HelperCommand(text = R.string.helper_fb_reach_again, asking = asking)
                }
            }
            HelperAskKind.PERSON ->
                if (skipped) HelperCommand(text = R.string.helper_fb_cancelled)
                else HelperProfileCommands.addPerson(tidy(said.replaceFirst(namePrefix, "")), known)
            HelperAskKind.PLAN_STEP -> {
                val item = tidy(said).take(200)
                if (skipped || item.isEmpty()) HelperCommand(text = R.string.helper_fb_cancelled)
                else HelperCommand(listOf(HelperAction.AddPlanItem(HelperIntents.planSection(item), item)))
            }
        }
    }
}
