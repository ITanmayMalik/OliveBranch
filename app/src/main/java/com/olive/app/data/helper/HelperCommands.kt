// Turns explicit requests in five languages into offers. Nothing here acts; every change waits for a yes.
package com.olive.app.data.helper

import com.olive.app.R

/**
 * What to offer for a request.
 *
 * @property text Sentence to show, or null for the usual "ready" or "you will see it first" line.
 * @property people Contact cards that belong to the request.
 */
internal data class HelperCommand(
    val actions: List<HelperAction> = emptyList(),
    val text: Int? = null,
    val values: List<String> = emptyList(),
    val people: List<HelperPerson> = emptyList(),
    /** Set when the sentence is a question whose answer is needed before anything can be offered. */
    val asking: HelperAsking? = null,
)

/** Fixed rules only. The words a person typed are used exactly as typed and shown again before anything happens. */
internal object HelperCommands {
    private const val MESSAGE_LIMIT = 1_000
    private const val LINE_LIMIT = 200
    private const val MAX_LINES = 50

    private fun rules(vararg patterns: String) = patterns.map { Regex(it, setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)) }
    private fun words(value: String) = value.split('|').map(HelperMatching::normalize).filter(String::isNotEmpty)
    private fun has(folded: String, list: List<String>) = list.any { HelperMatching.contains(folded, it) }
    private fun List<Regex>.first(text: String) = firstNotNullOfOrNull { it.find(text) }

    private val polite = Regex(
        "^(?:please|pls|can you|could you|would you|will you|i want you to|i need you to|i(?:'|’)d like to|i want to|" +
            "s(?:'|’)il (?:te|vous) pla[iî]t|peux-tu|pouvez-vous|pourrais-tu|pourriez-vous|je veux|je voudrais|" +
            "por favor|puedes|podrías|podrias|quiero|من فضلك|لو سمحت|هل يمكنك(?: أن)?|أريد(?: أن)?|请你?|能不能|可以|麻烦你?|帮我)[\\s,،，]*",
        RegexOption.IGNORE_CASE,
    )

    /** The request without its polite opening. */
    private fun plain(question: String): String {
        var text = question.trim()
        repeat(3) { text = text.replaceFirst(polite, "") }
        return text.trim()
    }

    private val edges = Regex("^[\\s\"'“”«»„「」:：,，、;；.。-]+|[\\s\"'“”«»„「」:：,，、;；-]+$")
    private fun clean(value: String, limit: Int) = value.replace(edges, "").replace(Regex("[ \\t]+"), " ").take(limit).trim()

    // Messages

    private val sendRules = listOf(
        "^(?:text|message|tell|msg) %N[\\s,:]+(?:that |saying |to say |and say )?(.+)$",
        "^(?:send|write)(?: an?| the)?(?: quick| short)?(?: message| text| chat)? to %N[\\s,:]+(?:that says |saying |that |to say |and say )?(.+)$",
        "^send [\"“](.+?)[\"”] to %N[\\s.!]*$",
        "^send %N(?: an?(?: quick| short)? (?:message|text))?[\\s,:]+(?:that says |saying |that |to say )?(.+)$",
        "^let %N know[\\s,:]+(?:that )?(.+)$",
        "^(?:écris|écrivez|écrire|ecris|envoie|envoyez|envoyer|dis|dites)(?: un(?: petit)? message)? à %N[\\s,:]+(?:que |pour dire (?:que )?|disant (?:que )?|: ?)?(.+)$",
        "^(?:préviens|prévenez|previens|avertis) %N[\\s,:]+(?:que )?(.+)$",
        "^(?:escribe|escríbele|escribele|envía|envia|envíale|enviale|manda|mándale|mandale|dile|di)(?: un mensaje)? a %N[\\s,:]+(?:que |diciendo (?:que )?|: ?)?(.+)$",
        "^avisa a %N[\\s,:]+(?:de )?(?:que )?(.+)$",
        "^(?:أرسل|ارسل|أرسلي|ارسلي|اكتب|اكتبي|راسل|راسلي|قل|قولي|أخبر|اخبر|أخبري|اخبري)(?: رسالة)? ?(?:إلى |الى |ل ?)?%N[\\s،:,]+(?:أن |ان |بأن |تقول |: ?)?(.+)$",
        "^给%N发送?(?:一?条)?(?:消息|信息|短信)?(?:说)?[：:，,\\s]*(.+)$",
        "^(?:告诉|通知)%N[，,：:\\s]*(.+)$",
    )

    // Left over when a request names no words to send, as in "send Ana a message".
    private val emptyMessage = Regex(
        "^(?:an? )?(?:quick |short )?(?:message|text|chat|please|now|for me|today)$|^(?:un )?message$|^(?:un )?mensaje$|^رساله$|^(?:一?条)?(?:消息|信息|短信)$|" +
            "^(?:my |ma |mi )?(?:live |current )?(?:location|position|localisation|ubicacion)(?: .*)?$|^موقعي.*$|^(?:我的)?位置.*$"
    )

    /** A message with its exact words, or null when no person or no words were given. */
    fun send(question: String, people: List<HelperPerson>): HelperAction.SendMessage? {
        val person = HelperIntents.namedPerson(question, HelperMatching.normalize(question), people) ?: return null
        val uid = person.friendUid ?: return null
        val body = clean(named(sendRules, plain(question), person) ?: return null, MESSAGE_LIMIT)
        if (body.isEmpty() || emptyMessage.matches(HelperMatching.normalize(body))) return null
        return HelperAction.SendMessage(uid, person.name, body)
    }

    /** First captured words of a rule that names [person], by full or first name. */
    private fun named(rules: List<String>, text: String, person: HelperPerson): String? {
        val names = listOf(person.name, person.name.substringBefore(' ')).distinct()
            // Atomic, so a full name is never cut short to make its surname look like the message.
            .joinToString("|", "(?>", ")") { Regex.escape(it) }
        return rules(*rules.map { it.replace("%N", names) }.toTypedArray()).first(text)?.groupValues?.get(1)
    }

    // Notes and checklists

    private val listRules = rules(
        "^(?:make|create|write|start|add|save)(?: me)?(?: an?| my)?(?: new)? ([^:]{0,30}?(?:check ?list|to-?do list|list)[^:]{0,40}?)(?:\\s*:| with| containing)\\s*(.+)$",
        "^([^:]{0,20}?(?:check ?list|to-?do list|list))\\s*:\\s*(.+)$",
        "^(?:fais|faites|crée|créez|écris|prépare|ajoute)(?:-moi)?(?: une| ma)?(?: nouvelle)? ((?:check-?)?liste[^:]{0,50}?)(?:\\s*:| avec)\\s*(.+)$",
        "^(?:haz|hazme|crea|créame|escribe|prepara|añade)(?: una| mi)?(?: nueva)? (lista[^:]{0,50}?)(?:\\s*:| con)\\s*(.+)$",
        "^(?:اكتب|اكتبي|أنشئ|انشئ|أعد|اصنع|جهز|جهزي)(?: لي)? (قائمة[^:]{0,50}?)(?:\\s*:| فيها| تضم)\\s*(.+)$",
        "^(?:写|列|做|创建|新建|列出)一?(?:个|份|张)?([^：:，,]{0,12}?(?:清单|列表))[：:，,\\s]+(.+)$",
    )
    private val noteRules = rules(
        "^(?:(?:write|make|create|add|take|save|start|jot down|record|log) )?(?:me )?(?:an? )?(?:new |quick )?(note|incident)(?: note)?(?: that says| saying| that| to say|\\s*:|,)\\s*(.+)$",
        "^(?:(?:jot down|note down)(?! what)(?: that)?|remember (?:that|to))[\\s:,]+()(.+)$",
        "^(?:(?:écris|écrivez|crée|créez|créer|ajoute|fais|prends|enregistre) )?(?:une? )?(?:nouvelle |nouvel )?(note|incident)(?: qui dit(?: que)?| disant(?: que)?| que|\\s*:|,)\\s*(.+)$",
        "^(?:(?:escribe|crea|añade|anade|haz|toma|guarda|registra) )?(?:una? )?(?:nueva |nuevo )?(nota|incidente)(?: que diga(?: que)?| diciendo(?: que)?|\\s*:|,)\\s*(.+)$",
        "^(?:anota|apunta)(?: que)?[\\s:,]+()(.+)$",
        "^(?:(?:اكتب|اكتبي|أنشئ|انشئ|أضف|اضف|احفظ|احفظي|سجل|سجلي) )?(?:لي )?(ملاحظة|حادثة)(?: جديدة)?(?: تقول| بأن| أن|\\s*[:،])\\s*(.+)$",
        "^(?:写|记|新建|创建|添加)?一?(?:条|个|篇)?(笔记|事件)(?:说|[：:，,])\\s*(.+)$",
        "^记下(?:来)?[：:，,\\s]*()(.+)$",
    )
    private val appendRules = rules(
        "^(?:add|put) (.+?) (?:to|on|in) (?:my |the )?(.+)$",
        "^(?:ajoute|ajoutez|ajouter|mets|mettez) (.+?) (?:à|au|dans|sur) (?:ma |mon |la |le )?(.+)$",
        "^(?:añade|anade|agrega|agregar|pon) (.+?) (?:a|al|en) (?:mi |la |el )?(.+)$",
        "^(?:أضف|اضف|أضيفي|اضيفي|ضع|ضعي) (.+?) (?:إلى|الى|في) (.+)$",
        "^把(.+?)(?:加到|添加到|加入|写进)(?:我的)?(.+)$",
    )

    private fun lines(value: String): List<String> {
        val parts = value.split(Regex("[,،、，;；\\n]+")).map(String::trim).filter(String::isNotEmpty)
        val rows = if (parts.size > 1) parts.map { it.replace(Regex("^(?:and|et|y|و|和)\\s+", RegexOption.IGNORE_CASE), "") }
        else value.split(Regex("\\s+(?:and|et|y|و)\\s+|和", RegexOption.IGNORE_CASE))
        return rows.map { clean(it, LINE_LIMIT) }.filter(String::isNotEmpty).take(MAX_LINES)
    }

    /** Checkbox text as the notes page stores it. */
    fun checklist(rows: List<String>): String = rows.joinToString("\n") { "[ ] $it" }

    private fun newNote(text: String): HelperCommand? {
        listRules.first(text)?.let { match ->
            val rows = lines(match.groupValues[2])
            val title = clean(match.groupValues[1], HELPER_NOTE_TITLE_LIMIT).replaceFirstChar { it.uppercase() }
            if (rows.isNotEmpty()) return HelperCommand(listOf(HelperAction.SaveNote(title, checklist(rows))))
        }
        val match = noteRules.first(text) ?: return null
        val body = clean(match.groupValues[2], HELPER_NOTE_BODY_LIMIT)
        val incident = HelperMatching.normalize(match.groupValues[1]) in incidentWords
        return if (body.isEmpty()) null else HelperCommand(listOf(HelperAction.SaveNote("", body, incident)))
    }

    /** A new note with its exact words, or null when none were given. */
    fun note(question: String): HelperAction.SaveNote? =
        newNote(plain(question))?.actions?.firstOrNull() as? HelperAction.SaveNote

    private val incidentWords = words("incident|incidente|حادثة|事件").toSet()
    private val noteNouns = words("note|incident|checklist|list|liste|nota|incidente|lista|ملاحظة|ملاحظات|حادثة|قائمة|笔记|事件|清单|列表")
    private val newest = words("latest|last|newest|recent|dernière|dernier|récente|última|último|reciente|الأخيرة|آخر|أحدث|最新|最近|最后")
    private val unpinVerbs = words("unpin|désépingle|désépingler|desfija|desfijar|desancla|ألغ تثبيت|إلغاء تثبيت|取消置顶|取消固定")
    private val pinVerbs = words("pin|épingle|épingler|fija|fijar|ancla|ثبت|ثبتي|تثبيت|置顶|固定")
    private val trashVerbs = words("delete|trash|remove|bin|throw away|supprime|supprimer|efface|effacer|jette|borra|borrar|elimina|eliminar|احذف|احذفي|حذف|امسح|删除|删掉")
    private val openVerbs = words("open|edit|change|update|rename|ouvre|ouvrir|modifie|modifier|change|renomme|abre|abrir|edita|editar|modifica|cambia|افتح|افتحي|عدل|عدلي|غير|打开|编辑|修改")
    private val filler = words(
        "my|the|a|an|to|in|about|called|named|titled|from|please|move|it|for|ma|mon|la|le|les|sur|appelée|à|dans|mi|el|sobre|llamada|a|" +
            "عن|بعنوان|اسمها|我的|关于|名为|叫|那条|这条|的"
    )

    private fun noteAction(folded: String, known: HelperContext): HelperCommand? {
        if (!has(folded, noteNouns)) return null
        val verb = listOf(unpinVerbs, pinVerbs, trashVerbs, openVerbs).firstOrNull { starts(folded, it) } ?: return null
        val wanted = without(folded, verb + noteNouns + filler + newest)
        val note = findNote(wanted, known) ?: known.notes.firstOrNull().takeIf { wanted.isEmpty() && has(folded, newest) }
        if (note == null) return when {
            wanted.isNotEmpty() && verb !== openVerbs -> HelperCommand(listOf(HelperAction.OpenPage("Notes")), R.string.assist2_note_missing)
            wanted.isEmpty() && verb !== openVerbs -> HelperCommand(listOf(HelperAction.OpenPage("Notes")), R.string.assist2_note_which)
            else -> null
        }
        return HelperCommand(
            listOf(
                when {
                    verb === unpinVerbs -> HelperAction.PinNote(note.id, note.title, pinned = false)
                    verb === pinVerbs -> HelperAction.PinNote(note.id, note.title, pinned = true)
                    verb === trashVerbs -> HelperAction.TrashNote(note.id, note.title)
                    else -> HelperAction.OpenNote(note.id)
                }
            )
        )
    }

    /** Whether a request opens with one of these verbs. Chinese often puts the verb last. */
    private fun starts(folded: String, verbs: List<String>) = verbs.any {
        folded.startsWith("$it ") || (it.first() > '\u0600' && folded.startsWith(it)) || (it.first() > '\u2E80' && it in folded)
    }

    /** What is left of a request once its known words are taken out. */
    private fun without(folded: String, known: List<String>): Set<String> {
        var rest = " $folded "
        known.sortedByDescending(String::length).forEach { word ->
            rest = if (word.first() > '\u2E80') rest.replace(word, " ")
            else rest.replace(" $word ", "  ").replace(" ${word}s ", "  ")
        }
        return HelperMatching.tokens(rest.trim().replace(Regex(" +"), " "))
    }

    private fun matches(wanted: Set<String>, name: String): Boolean {
        val written = HelperMatching.tokens(HelperMatching.normalize(name))
        return wanted.isNotEmpty() && wanted.all { word -> written.any { HelperMatching.similar(word, it) } }
    }

    /** The newest note whose title holds every word. */
    private fun findNote(wanted: Set<String>, known: HelperContext) = known.notes.firstOrNull { matches(wanted, it.title) }

    private val listNouns = words("checklist|list|liste|lista|قائمة|清单|列表")

    private fun append(text: String, known: HelperContext): HelperCommand? {
        val match = appendRules.first(text) ?: return null
        val target = HelperMatching.normalize(match.groupValues[2])
        val wanted = without(target, noteNouns + filler)
        val note = findNote(wanted, known)
            ?: known.notes.firstOrNull().takeIf { has(target, newest) && has(target, noteNouns) }
        // Only a list is split at commas. A sentence for an ordinary note stays whole.
        val rows = if (has(target, listNouns)) lines(match.groupValues[1])
        else listOf(clean(match.groupValues[1], HELPER_NOTE_BODY_LIMIT)).filter(String::isNotEmpty)
        return when {
            note != null && rows.isNotEmpty() -> HelperCommand(listOf(HelperAction.AddToNote(note.id, note.title, rows)))
            has(target, noteNouns) -> HelperCommand(listOf(HelperAction.OpenPage("Notes")), R.string.assist2_note_missing)
            else -> null
        }
    }

    // Safety plan

    private val destinationRules = rules(
        "^(?:set|make|change)(?: my| the)?(?: safe)? destination (?:to |as |: ?)(.+)$",
        "^(?:définis|définir|mets|change|choisis)(?: ma| la)? destination(?: sûre)? (?:à |sur |comme |: ?)(.+)$",
        "^(?:pon|cambia|establece|define)(?: mi| el)? destino(?: seguro)? (?:a |en |como |: ?)(.+)$",
        "^(?:حدد|حددي|اجعل|غير|غيري) (?:وجهتي|الوجهة)(?: الآمنة)? ?(?:إلى |الى |: ?)?(.+)$",
        "^把?(?:我的)?(?:安全)?目的地(?:设为|设成|改成|改为)[：:\\s]*(.+)$",
    )
    private val untick = words("untick|uncheck|unmark|décoche|décocher|desmarca|desmarcar|ألغ تحديد|إلغاء تحديد|取消勾选")
    private val tick = words("tick|tick off|check off|cross off|coche|cocher|tacha|marca|marcar|اشطب|اشطبي|علم على|勾选|勾掉|划掉")
    private val mark = words("mark|i packed|i finished|done with|marque|marquer|j'ai fini|terminé|ya hice|hecho|انتهيت من|أنهيت|标记|完成了|做完了")
    private val planNoise = words(
        "off|as|done|complete|completed|finished|plan|step|item|safety|fait|faite|terminée|étape|como|hecho|hecha|paso|منجز|منجزة|تم|خطوة|خطتي|في|完成|已完成|步骤|计划|计划里|里|为"
    )

    private fun tickStep(folded: String, known: HelperContext): HelperCommand? {
        val off = starts(folded, untick)
        val strong = off || starts(folded, tick)
        if (!strong && !has(folded, mark)) return null
        val wanted = without(folded, untick + tick + mark + planNoise + filler)
        if (wanted.isEmpty()) return null
        val steps = known.planSteps ?: return if (strong) HelperCommand(text = R.string.assist_plan_loading) else null
        val step = steps.filter { it.id.isNotEmpty() && matches(wanted, it.text) }.minByOrNull { if (it.done == off) 0 else 1 }
        return when {
            step != null -> HelperCommand(listOf(HelperAction.TickPlanItem(step.section, step.id, step.text, done = !off)))
            strong -> HelperCommand(listOf(HelperAction.OpenPage("SafetyPlan")), R.string.assist2_step_missing)
            else -> null
        }
    }

    // Contacts

    private val addContactRules = rules(
        "^(?:add|save|create)(?: an?| my)?(?: new)?(?: safe| trusted| emergency)? contact(?: named| called)?[\\s:,]+(.+)$",
        "^(?:add|save) (.+?) (?:as|to) (?:an? |my )?(?:safe |trusted |emergency )?contacts?\\b(.*)$",
        "^(?:ajoute|ajoutez|enregistre)(?: un| mon)?(?: nouveau)? contact(?: sûr| de confiance| d(?:'|’)urgence)?(?: nommé)?[\\s:,]+(.+)$",
        "^(?:ajoute|ajoutez|enregistre) (.+?) (?:à|dans|comme) (?:mes |un )?contacts?\\b(.*)$",
        "^(?:añade|anade|agrega|guarda)(?: un| mi)?(?: nuevo)? contacto(?: seguro| de confianza| de emergencia)?(?: llamado)?[\\s:,]+(.+)$",
        "^(?:añade|anade|agrega|guarda)(?: a)? (.+?) (?:a|como|en) (?:mis |un )?contactos?\\b(.*)$",
        "^(?:أضف|اضف|أضيفي|احفظ) جهة اتصال(?: جديدة)?(?: آمنة| للطوارئ)?(?: باسم)?[\\s:،]+(.+)$",
        "^(?:أضف|اضف|أضيفي|احفظ) (.+?) (?:إلى|الى) جهات (?:الاتصال|اتصالي)(.*)$",
        "^(?:添加|新增|保存)(?:一个)?(?:安全|信任)?联系人[：:，,\\s]*(.+)$",
        "^把(.+?)(?:加到|添加到|加入|设为)(?:我的)?(?:安全)?联系人(.*)$",
    )
    private val phone = Regex("\\+?\\(?\\p{Nd}(?:[ \\u00a0().\\-\\u2011]{0,3}\\p{Nd}){6,}")
    private val email = Regex("[\\p{L}\\p{N}._%+-]+@[\\p{L}\\p{N}-]+(?:\\.[\\p{L}\\p{N}-]+)+")
    private val connectors = Regex(
        "(?:[\\s,،，:：;-]*(?:(?:\\b(?:and|with|at|on|whose|her|his|their|phone|number|cell|mobile|email|is|avec|au|son|le|téléphone|numéro|courriel|est|con|su|el|teléfono|número|correo|es)\\b)|رقمها|رقمه|رقم|هاتف|على|电话号码|电话|号码|手机号?|邮箱|是))+[\\s,،，:：;-]*$",
        RegexOption.IGNORE_CASE,
    )
    private val stayWords = Regex(
        "[\\s,،，(]*(?:(?:who|she|he|they)(?: is|(?:'|’)s| are) )?(?:as |and |is )?safe to stay(?: with)?\\)?|[\\s,(]*(?:sûre? pour rester|je peux rester chez (?:lui|elle))\\)?|" +
            "[\\s,(]*(?:segur[oa] para quedar(?:me|se)|puedo quedarme con (?:él|ella))\\)?|[\\s،(]*(?:الإقامة عند(?:ه|ها) آمنة|يمكنني البقاء عند(?:ه|ها))\\)?|[\\s，(（]*可以(?:安全)?借住[)）]?",
        RegexOption.IGNORE_CASE,
    )
    private val stayMark = rules(
        "^(?:mark|set|make) .*safe to stay", "^(?:unmark|don(?:'|’)t mark) .*safe to stay", "\\bnot safe to stay\\b|no longer safe to stay",
        "^(?:marque|marquer) .*(?:sûre? pour rester|rester chez)", "^(?:marca|marcar) .*(?:segur[oa] para quedar|quedarme con)",
        "^(?:حدد|حددي|ضع علامة).*(?:الإقامة عند|البقاء عند)", "^(?:把|标记).*借住",
    )
    private val stayOff = rules("^(?:unmark|don(?:'|’)t)|\\bnot\\b|no longer|\\bpas\\b|\\bplus\\b|^marcar? .*\\bno\\b|\\bno (?:es )?segur[oa]\\b|ليست?|لم تعد|غير|不|取消")
    private val numberRules = listOf(
        "^(?:change|update|set) %N(?:(?:'|’)s?)? (?:phone number|phone|number|cell|email|details) (?:to |: ?)(.+)$",
        "^(?:change|modifie|modifiez|mets à jour) (?:le |l(?:'|’))(?:numéro|téléphone|courriel|email|e-mail) (?:de |d(?:'|’))%N (?:à |en |pour |par |: ?)(.+)$",
        "^(?:cambia|actualiza) el (?:número|teléfono|correo|email) de %N (?:a |por |: ?)(.+)$",
        "^(?:غيّر|غير|غيري|حدّث|حدث) (?:رقم|هاتف|بريد) %N (?:إلى |الى |: ?)(.+)$",
        "^把?%N的?(?:电话号码|电话|号码|手机号?|邮箱)(?:改成|改为|换成)[：:\\s]*(.+)$",
    )
    private val removeContact = rules(
        "^(?:delete|remove) .*\\bcontacts?\\b", "^(?:supprime|retire) .*\\bcontacts?\\b", "^(?:borra|elimina|quita) .*\\bcontactos?\\b",
        "^(?:احذف|احذفي|أزل) .*(?:جهة|جهات)", "^(?:删除|移除).*联系人",
    )

    private fun reachable(text: String) = email.find(text) ?: phone.find(text)

    /** Swaps only the number or email being changed, so an address or a second way to reach them is kept. */
    private fun replaceReachable(saved: String, given: String): String {
        val kind = if (email.containsMatchIn(given)) email else phone
        val old = kind.findAll(saved).toList()
        return when {
            saved.isBlank() -> given
            old.size == 1 -> saved.replaceRange(old.single().range, given)
            // Which of several to change is unclear, or there was none, so nothing already saved is dropped.
            else -> "$saved, $given"
        }
    }

    private fun contact(question: String, text: String, folded: String, known: HelperContext): HelperCommand? {
        val person = HelperIntents.namedPerson(question, folded, known.contacts)
        val id = person?.contactId
        if (person != null && id != null) {
            named(numberRules, text, person)?.let { value ->
                val given = clean(value, LINE_LIMIT)
                val details = replaceReachable(person.details, given)
                // Too long to keep everything, so the person decides on the page itself.
                if (details.length > LINE_LIMIT) {
                    return HelperCommand(listOf(HelperAction.OpenPage("Contacts")), people = listOf(person))
                }
                return if (reachable(given) == null) needs() else
                    HelperCommand(listOf(HelperAction.EditContact(id, person.name, details = details)), people = listOf(person))
            }
            if (stayMark.any { it.containsMatchIn(text) }) {
                val safe = stayOff.none { it.containsMatchIn(text) }
                return HelperCommand(listOf(HelperAction.EditContact(id, person.name, safeToStay = safe)), people = listOf(person))
            }
        }
        if (removeContact.any { it.containsMatchIn(text) }) {
            return HelperCommand(listOf(HelperAction.OpenPage("Contacts")), R.string.assist2_contact_remove)
        }
        if (HelperFlows.isBareContact(text)) return HelperFlows.contact(HelperAsking(HelperAskKind.CONTACT_NAME))
        val match = addContactRules.first(text) ?: return null
        val rest = match.groupValues.drop(1).joinToString(" ").trim()
        // "Not safe to stay with" also holds the words "safe to stay with".
        val safe = stayWords.containsMatchIn(rest) && stayOff.none { it.containsMatchIn(rest) }
        val plain = rest.replace(stayWords, " ").trim()
        val reach = reachable(plain)
        var name = clean((if (reach == null) plain else plain.substring(0, reach.range.first)).replace(connectors, ""), HELPER_NOTE_TITLE_LIMIT)
        // "Add my sister" gives the relationship, not the name.
        val relation = relative.find(name)?.groupValues?.get(1).orEmpty()
        if (relation.isNotEmpty()) name = ""
        val details = reach?.value?.trim().orEmpty()
        return when {
            name.none(Char::isLetter) -> HelperFlows.contact(
                HelperAsking(HelperAskKind.CONTACT_NAME, relationship = relation, details = details, safeToStay = safe),
            )
            reach == null -> HelperFlows.contact(HelperAsking(HelperAskKind.CONTACT_RELATIONSHIP, name, safeToStay = safe))
            else -> HelperCommand(listOf(HelperAction.AddContact(name, details, safe)))
        }
    }

    private val relative = Regex(
        "^(?:my|ma|mon|mi) (mom|mum|mother|dad|father|sister|brother|friend|neighbou?r|aunt|uncle|cousin|grandma|grandpa|counsell?or|doctor|sœur|frère|mère|père|amie?|hermana|hermano|madre|padre|amig[oa])$",
        RegexOption.IGNORE_CASE,
    )

    private fun needs() = HelperCommand(listOf(HelperAction.OpenPage("Contacts")), R.string.assist2_contact_needs)

    // Settings, location and documents, read from folded text

    private val protectedChange = Regex(
        "\\b(change|reset|set|remove|turn off|disable|switch|update)\\b.{0,30}\\b(pin|password|passcode|trigger|cover|disguise|screenshots?|screen capture|quick exit)\\b|" +
            "^(please )?(sign|log) ?(me )?out\\b|" +
            "\\b(change|changer|modifie|modifier|supprime|desactive|desactiver|reinitialise)\\b.{0,30}\\b(pin|mot de passe|mot declencheur|couverture|captures?)\\b|\\b(deconnecte|deconnexion|deconnecter)\\b|" +
            "\\b(cambia|cambiar|quita|desactiva|desactivar|restablece)\\b.{0,30}\\b(pin|contrasena|palabra clave|cubierta|tapadera|capturas?)\\b|\\bcerrar? sesion\\b|\\bcierra (la |mi )?sesion\\b|" +
            "(غير|غيري|تغيير|عطل|اوقف|احذف).{0,20}(الرمز|رمزي|رمز|كلمه المرور|كلمه السر|التمويه|لقطات|لقطه)|تسجيل الخروج|سجل خروجي|" +
            "(修改|更改|改|重置|关闭|取消|换).{0,8}(密码|触发词|伪装|截屏|截图)|退出登录|登出|注销"
    )
    private val dark = words("dark mode|dark theme|dark appearance|night mode|mode sombre|thème sombre|modo oscuro|tema oscuro|الوضع الداكن|الوضع المظلم|الوضع الليلي|深色模式|深色|夜间模式|黑暗模式")
    private val light = words("light mode|light theme|light appearance|white mode|day mode|mode clair|thème clair|modo claro|tema claro|الوضع الفاتح|浅色模式|浅色|白天模式|亮色")
    private val system = words("system theme|system mode|phone theme|match my phone|follow my phone|follow the system|thème du téléphone|suivre le système|tema del sistema|tema del teléfono|مظهر النظام|اتبع النظام|跟随系统")
    private val turnOff = words("turn off|disable|stop|désactive|désactiver|desactiva|desactivar|quita|أوقف|عطل|ألغ|关闭|关掉|取消")
    private val asking = Regex("^(what|why|is|does|do|which|qu est|pourquoi|est ce|que es|por que|ما|لماذا|هل)\\b|什么|为什么|吗$")
    private val idle = Regex(
        "\\b(lock|locks|locking|timeout|time out|idle|inactivity|verrouill\\w*|inactivite|bloque\\w*|inactividad)\\b.{0,40}?\\b(\\d{1,3}) ?min|" +
            "(قفل|يقفل|الخمول|النشاط).{0,40}?(\\d{1,3}) ?دق|(锁定|锁屏|闲置|空闲|自动锁).{0,20}?(\\d{1,3}) ?分|(\\d{1,3}) ?分钟?.{0,10}(锁定|锁屏|自动锁)"
    )
    private val language = Regex(
        "\\b(change|switch|set)\\b.{0,20}\\blanguage\\b|\\b(change|changer|modifie)\\b.{0,20}\\blangue\\b|\\b(cambia|cambiar)\\b.{0,20}\\bidioma\\b|(غير|غيري|تغيير).{0,10}لغه|(更改|切换|修改|换).{0,6}语言"
    )
    private val stopSharing = Regex(
        "\\b(stop|end|turn off|quit)\\b.{0,15}\\b(sharing|location)\\b|\\b(arrete|arreter|cesse)\\b.{0,20}\\b(partage|partager|position|localisation)\\b|" +
            "\\b(deja de|para de|detén|deten|parar)\\b.{0,20}\\b(compartir|ubicacion)\\b|(اوقف|توقف عن|انه).{0,12}(مشاركه|الموقع|موقعي)|(停止|关闭|结束).{0,6}(共享|分享|位置)"
    )
    private val shareLocation = Regex(
        "^(share|send)\\b.{0,20}\\b(location|position)\\b|^(partage|partager|partagez|envoie)\\b.{0,15}\\b(position|localisation)\\b|" +
            "^(comparte|compartir|envia|manda)\\b.{0,15}\\bubicacion\\b|^(شارك|شاركي|ارسل|ارسلي).{0,12}(موقع)|^(分享|共享|发送|把).{0,8}位置|^(给|和|跟|与).{1,12}(分享|共享|发).{0,6}位置"
    )
    private val hours = Regex("(\\d{1,3}) ?(?:hours?|hrs?|heures?|horas?|h\\b|ساع|个?小时)")
    private val documentVerb = Regex(
        "^(open|find|show|where is|where are|rename|look for|search for|ouvre|ouvrir|trouve|cherche|ou est|ou sont|renomme|abre|busca|encuentra|donde esta|donde estan|renombra)\\b|" +
            "^(افتح|افتحي|ابحث عن|اين|اعد تسميه)|^(打开|查找|找|重命名)|在哪"
    )
    private val renameVerb = Regex("\\b(rename|renomme|renombra)\\b|تسميه|重命名")
    private val documentNoise = words(
        "open|find|show|where|is|are|rename|look|search|document|file|paper|scan|to|ouvre|ouvrir|trouve|cherche|ou|est|sont|renomme|fichier|papier|en|abre|busca|encuentra|donde|esta|estan|renombra|" +
            "documento|archivo|papeles|افتح|افتحي|ابحث|عن|أين|أعد|تسمية|مستند|مستندي|وثيقة|وثيقتي|ملف|打开|查找|找|重命名|文件|证件|在哪里|在哪|page|صفحة|页面|saved|all|tous|todos|كل|所有|全部"
    ) + newest

    private fun settings(folded: String): HelperCommand? {
        if (asking.containsMatchIn(folded)) return null
        fun look(value: HelperLook) = HelperCommand(listOf(HelperAction.SetAppearance(value)))
        val off = has(folded, turnOff)
        when {
            has(folded, system) -> return look(HelperLook.SYSTEM)
            has(folded, dark) -> return look(if (off) HelperLook.LIGHT else HelperLook.DARK)
            has(folded, light) -> return look(if (off) HelperLook.DARK else HelperLook.LIGHT)
            language.containsMatchIn(folded) -> return HelperCommand(listOf(HelperAction.OpenPage("Settings")), R.string.assist2_language)
        }
        val minutes = idle.find(folded)?.groupValues?.drop(1)?.firstNotNullOfOrNull { it.toIntOrNull() } ?: return null
        return if (minutes in 1..HELPER_MAX_IDLE_MINUTES) HelperCommand(listOf(HelperAction.SetIdleMinutes(minutes)))
        else HelperCommand(listOf(HelperAction.OpenPage("Settings")), R.string.assist2_idle_range)
    }

    private fun location(question: String, folded: String, known: HelperContext): HelperCommand? {
        if (stopSharing.containsMatchIn(folded)) return when (known.sharingLocation) {
            true -> HelperCommand(listOf(HelperAction.StopSharing))
            false -> HelperCommand(listOf(HelperAction.OpenPage("Location")), R.string.assist_location_off)
            null -> HelperCommand(listOf(HelperAction.OpenPage("Location")), R.string.assist_location_unknown)
        }
        if (!shareLocation.containsMatchIn(folded)) return null
        val person = HelperIntents.namedPerson(question, folded, known.contacts + known.friends)
        val uid = person?.friendUid ?: return HelperCommand(listOf(HelperAction.OpenPage("Location")), R.string.assist2_share_who)
        val time = hours.find(folded)?.groupValues?.get(1)?.toIntOrNull() ?: 1
        return HelperCommand(listOf(HelperAction.ShareLocation(uid, person.name, time.coerceIn(1, 72))), people = listOf(person))
    }

    private fun documents(folded: String, known: HelperContext): HelperCommand? {
        if (HelperConcept.DOCUMENTS !in HelperConcept.of(folded) || !documentVerb.containsMatchIn(folded)) return null
        val wanted = without(folded, documentNoise + filler)
        if (wanted.isEmpty()) return null
        val page = listOf(HelperAction.OpenPage("Documents"))
        val found = known.documentNames.filter { matches(wanted, it) }.take(5)
        return when {
            found.isEmpty() -> HelperCommand(page, R.string.assist2_doc_none)
            renameVerb.containsMatchIn(folded) -> HelperCommand(page, R.string.assist2_doc_rename, listOf(found.joinToString("\n") { "• $it" }))
            else -> HelperCommand(page, R.string.assist2_doc_found, listOf(found.joinToString("\n") { "• $it" }))
        }
    }

    /**
     * Reads a request.
     *
     * @param question What the person typed.
     * @param folded The same words after [HelperMatching.normalize].
     * @return Null when this is not a request the app can prepare.
     */
    fun parse(question: String, folded: String, known: HelperContext): HelperCommand? {
        val people = known.contacts + known.friends
        send(question, people)?.let { return HelperCommand(listOf(it)) }
        // Staff are only reached in writing or by voice message, so a request to call them says so.
        val calling = HelperIntents.asksToCall(folded)
        if (calling && HelperIntents.mentionsStaff(folded) && note(question) == null && HelperIntents.planItem(question) == null) {
            return HelperCommand(listOf(HelperAction.RequestStaff), R.string.helper_fb_staff_no_call)
        }
        if (HelperIntents.asksForStaff(folded)) return HelperCommand(listOf(HelperAction.RequestStaff))
        // Asking how something works gets the steps instead.
        if (HelperIntents.isHowTo(folded)) return null
        val text = plain(question)
        val request = HelperMatching.normalize(text)
        HelperIntents.planItem(question)?.let { item ->
            return if (item.isBlank()) HelperCommand(text = R.string.assist_plan_what, asking = HelperAsking(HelperAskKind.PLAN_STEP))
            else HelperCommand(listOf(HelperAction.AddPlanItem(HelperIntents.planSection(item), item)))
        }
        destinationRules.first(text)?.let { match ->
            val place = clean(match.groupValues[1], LINE_LIMIT)
            if (place.isNotEmpty()) return HelperCommand(listOf(HelperAction.AddPlanItem("destination", place)))
        }
        newNote(text)?.let { return it }
        if (protectedChange.containsMatchIn(request)) {
            return HelperCommand(listOf(HelperAction.OpenPage("Settings")), R.string.assist2_protected)
        }
        location(question, request, known)?.let { return it }
        contact(question, text, folded, known)?.let { return it }
        append(text, known)?.let { return it }
        tickStep(request, known)?.let { return it }
        noteAction(request, known)?.let { return it }
        documents(request, known)?.let { return it }
        settings(request)?.let { return it }
        HelperIntents.newNote(folded)?.let { return HelperCommand(listOf(HelperAction.StartNote(it))) }
        if (!calling && !HelperIntents.asksToMessage(folded)) return null
        val person = HelperIntents.namedPerson(question, folded, people) ?: return null
        val chat = helperChat(person)
        val dial = if (calling) helperDial(person) else null
        return when {
            dial != null -> HelperCommand(listOf(dial), people = listOf(person))
            calling && chat != null -> HelperCommand(listOf(chat), R.string.assist2_call_in_chat, listOf(person.name), listOf(person))
            chat != null -> HelperCommand(listOf(chat), people = listOf(person))
            else -> HelperCommand(
                text = if (calling) R.string.assist_no_phone else R.string.assist_no_chat,
                values = listOf(person.name), people = listOf(person),
            )
        }
    }
}
