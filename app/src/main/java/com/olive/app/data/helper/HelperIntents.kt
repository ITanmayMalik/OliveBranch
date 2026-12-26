// Works out what someone is asking the assistant for, in five languages, with fixed word lists only.
package com.olive.app.data.helper

/** What kind of answer a message needs. */
internal enum class HelperIntent { URGENT, DECLINED, WHO_TO_CONTACT, PLAN_HELP, LOOKUP, ACTION, ADVICE, APP_HELP, EVERYDAY }

/** Lists and pages that can be looked up. Single facts, such as a name, are read by [HelperFacts]. */
internal enum class HelperLookup { NOTES, DOCUMENTS, MESSAGES, CONTACTS, ACTIVITY, LOCATION }

/**
 * Situations with general guidance.
 *
 * Phrases are separated by a bar. Latin phrases match whole words; Arabic and Chinese match inside longer text.
 */
internal enum class HelperAdvice(phrases: String) {
    LEAVING(
        "leave him|leave her|leave them|leave my husband|leave my wife|leave my partner|leave my boyfriend|leave my girlfriend|leave home|leave the house|leave my house|leave safely|leaving|want to leave|plan to leave|ready to leave|move out|escape|get away|run away|" +
            "le quitter|la quitter|quitter mon|quitter ma|quitter la maison|quitter le domicile|partir de chez|songe à partir|pense à partir|veux partir|m'enfuir|fuir|" +
            "dejarlo|dejarla|dejar a mi|irme de casa|pensando en irme|quiero irme|salir de casa|escapar|huir|" +
            "اترك زوجي|ترك زوجي|ترك شريكي|مغادرة البيت|مغادرة المنزل|أفكر في المغادرة|أريد المغادرة|الهروب|أهرب|" +
            "离开他|离开她|离开家|离开丈夫|离开妻子|想离开|考虑离开|逃走|逃离|搬出去|离家"
    ),
    DOCUMENTING(
        "document the abuse|document abuse|document incidents|document what|evidence|proof|record what happened|write down what happened|keep a record|" +
            "preuves|preuve|documenter|noter ce qui|" +
            "pruebas|evidencia|documentar|anoto lo que|" +
            "أدلة|توثيق|أوثق|أسجل ما حدث|إثبات|" +
            "证据|取证|记录发生|留证"
    ),
    DIGITAL(
        "track my phone|tracking my phone|tracking me|spying|spyware|stalkerware|phone safety|phone safe|check my phone|checks my phone|checking my phone|goes through my phone|reads my messages|knows my password|has my password|hacked|account safety|online safety|" +
            "espion|espionne|surveille mon téléphone|fouille mon téléphone|lit mes messages|connaît mon mot de passe|piraté|sécurité du téléphone|" +
            "espía|me espía|vigila mi teléfono|revisa mi teléfono|lee mis mensajes|sabe mi contraseña|hackeado|seguridad del teléfono|" +
            "يتجسس|تجسس|يراقب هاتفي|مراقبة هاتفي|يفتش هاتفي|يقرأ رسائلي|اختراق|أمان الهاتف|" +
            "监视|监控我|查我手机|翻我手机|看我手机|间谍软件|被黑|手机安全|知道我的密码"
    ),
    CHILDREN(
        "my kid|my child|my children|the kids|the children|my son|my daughter|my baby|" +
            "mes enfants|mon enfant|mon fils|ma fille|les enfants|" +
            "mis hijos|mis hijas|mi hijo|mi hija|mis niños|los niños|" +
            "أطفالي|أولادي|طفلي|ابني|ابنتي|الأطفال|" +
            "孩子|小孩|儿子|女儿"
    ),
    WORK(
        "my job|at work|my work|my boss|my workplace|my employer|my coworker|my manager|" +
            "mon travail|au travail|mon patron|mon emploi|mon employeur|" +
            "mi trabajo|en el trabajo|mi jefe|mi jefa|mi empleo|" +
            "في العمل|في عملي|وظيفتي|مديري|مكان عملي|" +
            "我的工作|上班|老板|公司|单位"
    ),
    MONEY(
        "money|bank account|debt|savings|rent|finances|afford|" +
            "argent|compte bancaire|dettes|dette|loyer|finances|" +
            "dinero|cuenta bancaria|deudas|deuda|alquiler|finanzas|" +
            "المال|أموال|نقود|فلوس|حساب بنكي|ديون|الإيجار|" +
            "钱|银行|债|房租|存款|经济"
    ),
    OVERWHELMED(
        "overwhelmed|stressed|stress|anxious|anxiety|panic|sad|depressed|crying|cannot sleep|can't sleep|exhausted|lonely|alone|numb|hopeless|calm down|calm me|help me breathe|breathing exercise|" +
            "submergé|submergée|débordé|débordée|dépassé|dépassée|stressé|stressée|anxieux|anxieuse|angoisse|anxiété|panique|triste|épuisé|épuisée|seule|me calmer|calme moi|exercice de respiration|" +
            "abrumado|abrumada|agobiado|agobiada|estresado|estresada|estrés|ansiedad|pánico|agotado|agotada|sola|calmarme|cálmame|ejercicio de respiración|" +
            "مرهق|متعب|حزين|ضغط نفسي|قلق|توتر|وحيد|منهك|أهدأ|تمرين التنفس|تمرين تنفس|" +
            "崩溃|压力|焦虑|难过|伤心|好累|疲惫|孤独|睡不着|不堪重负|撑不住|冷静下来|呼吸练习"
    ),
    SELF_CARE(
        "support myself|take care of myself|look after myself|self care|my fault|heal|feel better|feel like myself|confidence|" +
            "prendre soin de moi|ma faute|aller mieux|me reconstruire|confiance en moi|" +
            "cuidarme|cuidar de mí|mi culpa|sentirme mejor|confianza en mí|" +
            "أعتني بنفسي|ذنبي|غلطتي|أتحسن|ثقتي بنفسي|" +
            "照顾自己|我的错|怪我|好起来|自信"
    ),
    SUPPORTING_OTHERS(
        "support someone|support a friend|support them|support her|support him|help a friend|help my friend|help someone|" +
            "soutenir quelqu'un|aider quelqu'un|soutenir une amie|aider une amie|aider un ami|" +
            "apoyo a alguien|apoyar a alguien|ayudar a alguien|ayudar a una amiga|ayudar a un amigo|" +
            "أدعم شخصا|أدعم شخصًا|أساعد شخصا|أساعد صديقتي|أساعد صديقي|" +
            "支持对方|帮助别人|帮助朋友|支持朋友"
    ),
    GENERAL(
        "what should i do|what do i do|what can i do|should i|advice|not sure what to do|don't know what to do|" +
            "que faire|que dois je faire|conseil|conseils|je ne sais pas quoi faire|" +
            "qué debo hacer|qué hago|qué puedo hacer|consejo|consejos|no sé qué hacer|" +
            "ماذا أفعل|ماذا يجب|نصيحة|لا أعرف ماذا|" +
            "怎么办|该怎么做|建议|不知道该"
    );

    internal val terms: List<String> = phrases.split('|').map(HelperMatching::normalize).distinct()
}

/** Pure matching over folded text. Nothing here is logged or stored. */
internal object HelperIntents {
    private fun terms(value: String) = value.split('|').map(HelperMatching::normalize).filter(String::isNotEmpty)
    private fun has(folded: String, list: List<String>) = list.any { HelperMatching.contains(folded, it) }

    private val howTo = Regex(
        "\\bhow (do|can|to|should|would|could)\\b|\\bwhere (do|can) i (find|change|turn|set)\\b|\\bcomment\\b|\\bcomo\\b(?! (no )?(es )?segur[oa]\\b)|كيف|怎么|如何|怎样"
    )

    /** Asks for the steps to do something, rather than for the thing itself. */
    fun isHowTo(folded: String) = howTo.containsMatchIn(folded)

    private val leavingSomethingElse = terms(
        "leave the app|leave the chat|leave a chat|leave the group|leave a group|leaving the group|leaving the chat|leaving the app|" +
            "quitter l'application|quitter la discussion|quitter le groupe|离开应用|离开群|离开聊天"
    )

    // Somebody having the person's address or number is a worry, not a question about the address.
    private val found = Regex(
        "\\b(he|she|they|someone|somebody|my (ex|husband|wife|partner|boyfriend|girlfriend))\\b( \\w+){0,2} (know|knows|knew|found|find|finds|has|have|got)( out)? " +
            "(my (new |home |phone |cell )?(address|number)|where i (live|am|work))\\b|" +
            "\\b(il|elle|ils|on|quelqu un|mon ex|mon mari|ma femme)\\b( \\w+){0,2} (sait|savent|connait|connaissent|trouve|decouvert|a) (mon (adresse|numero)|ou (j habite|je (vis|suis|travaille)))\\b|" +
            "\\b(el|ella|ellos|alguien|mi ex|mi marido|mi esposo|mi pareja)\\b( \\w+){0,2} (sabe|saben|conoce|encontro|descubrio|tiene) (mi (direccion|numero)|donde (vivo|estoy|trabajo))\\b|" +
            "(يعرف|تعرف|يعرفون|عرف|عرفت|وجد|اكتشف|لديه|لديها) (زوجي |شخص |احد )?(عنواني|رقمي|رقم هاتفي|مكاني|اين (اسكن|اعيش|اعمل))|" +
            "(他|她|他们|有人|前夫|前任|丈夫|老公)(已经)?(知道|发现|找到|拿到|有)了?我(的?(新)?(地址|住址|电话|号码|手机号)|住在?(哪里|哪儿|哪))"
    )

    /** The situation a question is about, or null. General requests for advice come last. */
    fun advice(folded: String): HelperAdvice? = HelperAdvice.entries.firstOrNull { topic ->
        has(folded, topic.terms) && !(topic == HelperAdvice.LEAVING && has(folded, leavingSomethingElse))
    } ?: HelperAdvice.GENERAL.takeIf { found.containsMatchIn(folded) }

    private val whoToContact = Regex(
        "\\bwho (can|do|should|could|would|to|might) (i )?(\\w+ ){0,2}?(call|text|contact|message|talk|turn|tell|ask|stay|go|reach|trust|help)\\b|" +
            "\\bwho (can|will|could) help\\b|\\btalk to someone\\b|\\bsomeone to talk\\b|\\bneed someone\\b|" +
            "\\b(closest|nearest) (\\w+ )?(contact|person|friend|people)\\b|\\bwhere (can|could|should|do) i (stay|go|sleep)\\b|" +
            "\\b(somewhere|place) to (stay|sleep|go)\\b|\\bsafe to stay\\b|\\b(my|trusted|safe) contacts?\\b|" +
            "\\bqui (puis je|appeler|contacter|joindre|peut|pourrait)\\b|\\b(a|avec|chez) qui\\b|\\bparler a quelqu un\\b|" +
            "\\bou (puis je |pourrais je )?(aller|dormir|rester|loger)\\b|\\b(contact|personne) (le |la )?plus proche\\b|\\bmes contacts\\b|" +
            "\\b(a|con) quien\\b|\\bquien (puede|podria) ayudar\\w*\\b|\\bhablar con alguien\\b|" +
            "\\bdonde (puedo |podria )?(ir|quedarme|dormir)\\b|\\b(contacto|persona) mas cercan[oa]\\b|\\bmis contactos\\b|" +
            "بمن (يمكنني |استطيع )?(ان )?(اتصل|اتواصل)|من (يمكنني|استطيع|يمكنه|يستطيع|يساعدني)|مع من|عند من|الي من|" +
            "(التحدث|اتحدث|اتكلم|التكلم) (مع|الي) (شخص|احد)|اين (يمكنني |استطيع )?(ان )?(ابقي|اقيم|اذهب|انام)|اقرب (شخص|جهه)|جهات اتصالي|" +
            "(联系|找|打给|告诉|求助)谁|谁(能|可以|会)帮|(和|跟|给|在)谁|(去哪|住哪|能去哪|睡哪)|最近的(联系人|人|朋友)|(找人|和人|跟人)(聊|说)|我的联系人"
    )
    private val stay = Regex(
        "\\b(stay|sleep|where (can|could|should|do) i go|place to go)\\b|\\b(chez qui|dormir|rester|loger|ou aller|ou puis je aller)\\b|" +
            "\\b(quedarme|dormir|donde ir|donde puedo ir)\\b|ابقي|اقيم|انام|اين .{0,12}اذهب|住|去哪|睡"
    )

    /** Asks which people could help. */
    fun asksWhoToContact(folded: String) = whoToContact.containsMatchIn(folded)

    /** Asks where to stay, so only people marked safe to stay with fit. */
    fun asksWhereToStay(folded: String) = stay.containsMatchIn(folded)

    private val planWords = terms("خطتي|خطة الأمان|خطة السلامة")

    fun isAboutPlan(folded: String, concepts: Set<HelperConcept>) =
        HelperConcept.PLAN in concepts || has(folded, planWords)

    private val showWords = terms(
        "show|list|how many|latest|newest|last|recent|unread|did i write|did i say|read my|do i have|" +
            "montre|montrez|affiche|combien|dernier|dernière|dernières|derniers|non lu|non lus|qu'ai je écrit|ai je|" +
            "muestra|muéstrame|cuántos|cuántas|último|última|últimas|últimos|sin leer|escribí|" +
            "اعرض|أظهر|كم عدد|كم لدي|كم ملاحظة|كم رسالة|أحدث|آخر ملاحظ|آخر رسال|آخر حادث|غير مقروءة|ماذا كتبت|هل لدي|" +
            "显示|列出|多少|几条|几个|最新|最近|未读|我写了什么|有没有"
    )
    private val ownWords = terms(
        "my|i have|mes|mon|ma|mis|mi|tengo|我的|عنواني|ملاحظاتي|وثائقي|مستنداتي|رسائلي|موقعي|حسابي|ملفي|سجلي|نشاطي"
    )
    private val addressWords = terms("address|where do i live|adresse|dirección|عنواني|عنوان|地址")
    private val arabicOwn = mapOf(
        HelperLookup.NOTES to terms("ملاحظاتي"), HelperLookup.DOCUMENTS to terms("وثائقي|مستنداتي"),
        HelperLookup.MESSAGES to terms("رسائلي|رسائل"),
    )

    /**
     * What the person wants to see from their own account.
     *
     * @param explicit Whether only clear requests such as "show" or "how many" count.
     */
    fun lookup(folded: String, concepts: Set<HelperConcept>, explicit: Boolean): HelperLookup? {
        if (isHowTo(folded)) return null
        if (asksForNoteContent(folded)) return HelperLookup.NOTES
        if (!has(folded, showWords) && (explicit || !has(folded, ownWords))) return null
        arabicOwn.entries.firstOrNull { has(folded, it.value) }?.let { return it.key }
        return when {
            HelperConcept.NOTES in concepts -> HelperLookup.NOTES
            HelperConcept.DOCUMENTS in concepts -> HelperLookup.DOCUMENTS
            HelperConcept.MESSAGES in concepts -> HelperLookup.MESSAGES
            HelperConcept.CONTACTS in concepts -> HelperLookup.CONTACTS
            HelperConcept.LOCATION in concepts -> HelperLookup.LOCATION
            HelperConcept.ACTIVITY in concepts -> HelperLookup.ACTIVITY
            else -> null
        }
    }

    private val noteContent = Regex(
        "\\b(did i (write|say|note)|i wrote|read (me )?my (\\w+ )?(notes?|incidents?|journal)|read (the|that) (note|incident)|(note|notes|incident|incidents) (about|on|from|mentioning))\\b|" +
            "\\b(ai je (ecrit|note)|j ai ecrit|lis (moi )?(ma|mes) (\\w+ )?(notes?|incidents?)|(note|notes|incident|incidents) (sur|a propos))\\b|" +
            "\\b(escribi|lee(me)? (mi|mis) (\\w+ )?(notas?|incidentes?)|(nota|notas|incidente|incidentes) (sobre|de))\\b|" +
            "ماذا كتبت|ما كتبته|اقرا (لي )?ملاحظ|(ملاحظه|ملاحظات|ملاحظاتي) (عن|حول)|" +
            "写了什么|写过什么|读(一下)?我的(笔记|日记)|关于.{1,12}的?(笔记|记录|日记)"
    )

    /** Whether the question is about what was written, which is the only time note text is read. */
    fun asksForNoteContent(folded: String) = noteContent.containsMatchIn(folded)

    private val searchNoise = terms(
        "note|notes|incident|incidents|write|wrote|written|say|said|read|show|about|did|latest|last|find|happened|mentioning|" +
            "écrit|noté|lis|sur|propos|escribi|nota|notas|incidente|incidentes|lee|sobre|qué|que|" +
            "ملاحظة|ملاحظات|ملاحظاتي|كتبت|ماذا|عن|حول|اقرأ|笔记|日记|记录|写了|什么|关于|了什|写过|过什|我的|我写|的笔|的记|的日"
    ).flatMapTo(mutableSetOf()) { HelperMatching.tokens(it) + it }

    /** The words that say which note is meant, without the words of the request itself. */
    fun noteSearchWords(folded: String): Set<String> = HelperMatching.tokens(folded) - searchNoise

    private val staff = Regex(
        "\\b(talk|speak|chat|contact|reach|ask|request|get|connect|call|message|need)\\b( \\w+){0,4}? (staff|support worker|case worker|advocate)\\b|" +
            "\\b(parler|contacter|joindre|demander|demande|appeler)\\b( \\w+){0,5}? (personnel|intervenante?|employee?)\\b|" +
            "\\b(hablar|contactar|pedir|pide|llamar)\\b( \\w+){0,5}? (personal|trabajadora?)\\b|" +
            "(تحدث|تواصل|اتصل|الاتصال|طلب|اطلب|كلم|اكلم).{0,20}(موظف|فريق الدعم)|" +
            "(联系|找|和|跟|请求|呼叫).{0,6}(工作人员|员工)"
    )

    fun asksForStaff(folded: String) = staff.containsMatchIn(folded)

    private val staffWord = Regex(
        "\\b(staff|support worker|case worker|advocate)\\b|\\b(le personnel|du personnel|intervenante?)\\b|\\b(el personal|al personal)\\b|موظف|فريق الدعم|工作人员|员工"
    )

    fun mentionsStaff(folded: String) = staffWord.containsMatchIn(folded)

    private val newNote = Regex(
        "\\b(write|start|take|make|create|new|add|begin|record|log)( \\w+){0,2}? (note|incident|journal entry)\\b|" +
            "\\b(ecris|ecrire|creer|cree|nouvelle?|nouvel|commence|commencer|ajoute|ajouter)( \\w+){0,2}? (note|incident)\\b|" +
            "\\b(escribe|escribir|crear|crea|nueva|nuevo|empezar|empieza|anade|anadir)( \\w+){0,2}? (nota|incidente)\\b|" +
            "(اكتب|ابدا|انشي|اضف|سجل) (لي )?(ملاحظه|حادثه|حادث)|ملاحظه جديده|حادثه جديده|" +
            "(写|新建|新增|开始|记)(一)?(条|个|篇)?新?的?(笔记|事件|日记)"
    )
    private val incident = Regex("\\b(incident|incidente)\\b|حادث|事件")

    /** Null when no new note is wanted; otherwise whether it should be an incident. */
    fun newNote(folded: String): Boolean? =
        if (newNote.containsMatchIn(folded)) incident.containsMatchIn(folded) else null

    private val openPage = Regex(
        "^(please |can you |could you )?(open|go to|take me to|bring up) |^(ouvre|ouvrez|ouvrir|va a|aller a|va dans) |" +
            "^(abre|abrir|ve a|ir a|llevame a) |^(افتح|افتحي|اذهب الي|خذني الي|انتقل الي) |^请?(打开|进入|带我去)"
    )

    fun asksToOpenPage(folded: String) = openPage.containsMatchIn(folded)

    private val callWords = terms("call|phone|ring|dial|appelle|appeler|téléphone à|téléphoner|llama|llamar|اتصل|كلم|打电话|打给|致电|呼叫")
    private val messageWords = terms(
        "message|text|chat|write to|écris|écrire|discuter|envoie|escribe|escribir|mensaje|chatear|راسل|رسالة|دردش|发消息|发信息|聊天|短信|发短信"
    )

    fun asksToCall(folded: String) = has(folded, callWords)
    fun asksToMessage(folded: String) = has(folded, messageWords)

    // Read from the original words, so the step keeps its spelling and capitals.
    private val addToPlan = listOf(
        "^\\s*(?:please |can you |could you )?(?:add|put|include) (.*?)\\s*\\b(?:to|in|into|on) (?:my |the )?(?:safety |main |primary )?plan\\b",
        "^\\s*(?:s.il (?:te|vous) pla[iî]t,? )?(?:ajoutez|ajouter|ajoute|mets|mettez) (.*?)\\s*(?:à|au|a|dans) (?:mon |le )?plan(?![\\p{L}])",
        "^\\s*(?:por favor,? )?(?:añade|añadir|anade|agrega|agregar|pon) (.*?)\\s*\\b(?:a|al|en) (?:mi |el )?plan\\b",
        "^\\s*(?:من فضلك )?(?:أضف|اضف|أضيفي|اضيفي|ضع|ضعي) (.*?)\\s*(?:إلى|الى|في) ?(?:خطتي|خطة|خطه|الخطة)",
        "^\\s*请?把(.*?)(?:添加到|加入到|加到|放进|放到|加入|加进)(?:我的)?(?:安全)?计划",
        "^\\s*请?(?:添加|加入|加上|加)(.*?)到(?:我的)?(?:安全)?计划",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }
    private val edges = Regex("^[\\s\"'“”«»„「」:：,，.。-]+|[\\s\"'“”«»„「」:：,，.。-]+$")

    /** The step to add, blank when none was named, or null when this is not such a request. */
    fun planItem(question: String): String? = addToPlan.firstNotNullOfOrNull { it.find(question) }
        ?.groupValues?.get(1)?.replace(edges, "")?.replace(Regex("\\s+"), " ")?.take(200)

    private val travel = terms(
        "car|bus|taxi|ride|fuel|gas|train|fare|drive|voiture|essence|trajet|coche|carro|autobús|gasolina|viaje|سيارة|حافلة|وقود|تاكسي|车|公交|汽油|打车"
    )

    /** The plan section a new step fits best. Quick-grab items are the everyday default. */
    fun planSection(item: String): String {
        val folded = HelperMatching.normalize(item)
        val concepts = HelperConcept.of(folded)
        return when {
            HelperConcept.SHELTER in concepts || has(folded, addressWords) -> "destination"
            has(folded, travel) -> "travel"
            HelperConcept.DOCUMENTS in concepts || HelperConcept.LEGAL in concepts -> "documents"
            has(folded, HelperAdvice.MONEY.terms) -> "finances"
            else -> "grab"
        }
    }

    // First names that are also everyday words must appear exactly as saved, capital letter included.
    private val wordLikeNames = setOf("will", "may", "can", "mark", "hope", "grace", "joy", "bill", "rose", "art", "sol", "luz", "paz", "علي", "امل", "نور")

    // Contacts are often saved as "The neighbour" or "My sister", so these never count as a first name.
    private val notNames = setOf(
        "the", "and", "for", "our", "his", "her", "their", "your", "los", "las", "una", "mis", "les", "mes", "des", "une", "mon", "son",
    )

    // Arabic joins short words such as "to" and "and" to a name, and other names can sit inside longer words.
    private fun mentions(folded: String, name: String): Boolean =
        if (name.first() in '\u0600'..'\u06FF' && ' ' !in name) {
            folded.split(' ').any { it == name || (it.length == name.length + 1 && it.first() in "بلو" && it.endsWith(name)) }
        } else HelperMatching.contains(folded, name)

    /** The person named in a question, preferring the longest matching name. */
    fun namedPerson(question: String, folded: String, people: List<HelperPerson>): HelperPerson? {
        fun matched(person: HelperPerson): Int {
            val name = HelperMatching.normalize(person.name)
            if (name.length < 2) return 0
            val first = name.substringBefore(' ')
            return listOf(name, first).distinct().filter { it.length >= if (it == name) 2 else 3 }
                .filter { it == name || it !in notNames }
                .filter { mentions(folded, it) }
                .filter { it !in wordLikeNames || person.name.trim().substringBefore(' ') in question }
                .maxOfOrNull(String::length) ?: 0
        }
        return people.map { it to matched(it) }.filter { it.second > 0 }.maxByOrNull { it.second }?.first
    }
}
