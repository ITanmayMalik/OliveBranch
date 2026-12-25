// Everyday help that has nothing to do with danger or the app: wording a text, lists, plans and small talk.
package com.olive.app.data.helper

import com.olive.app.R

/** Everyday requests that can be answered without a model. */
internal enum class HelperEverydayKind { GREETING, THANKS, CAN_DO, DRAFT, PACK, BUDGET, PLAN_DAY }

/** Fixed word lists only. Anything they miss goes to the on-phone model, or gets an honest "I do not know". */
internal object HelperEveryday {
    private val greeting = Regex(
        "^(hi|hello|hey|hiya|good (morning|afternoon|evening)|bonjour|salut|bonsoir|coucou|hola|buenas|buenos dias|buenas tardes|buenas noches|" +
            "مرحبا|اهلا|اهلا وسهلا|السلام عليكم|صباح الخير|مساء الخير|هاي|你好|您好|嗨|早上好|晚上好)( (there|you|helper|olive|everyone|a tous|a todos))?( how are you| ca va| comment ca va| que tal| كيف حالك| 你好吗)?$"
    )
    private val thanks = Regex(
        "^(ok |okay |great |perfect |merci |gracias )?(thanks|thank you|thx|ty|cheers|merci|gracias|muchas gracias|شكرا|شكرا لك|شكرا جزيلا|谢谢|谢谢你|谢谢啦|多谢)( (so much|a lot|very much|you|again|for (your|the) help|for that|beaucoup|bien|infiniment|por todo|por tu ayuda|helper|olive))?$"
    )
    private val canDo = Regex(
        "\\bwhat (can|do) you (do|help with|know)\\b|\\bhow can you help\\b|\\bwhat can you help\\b|\\bque (peux tu|pouvez vous|sais tu) faire\\b|\\bcomment (peux tu|pouvez vous) (m )?aider\\b|" +
            "\\bque (puedes|sabes) hacer\\b|\\ben que (puedes|me puedes) ayudar\\w*\\b|\\bcomo puedes ayudar\\w*\\b|ماذا (يمكنك|تستطيع) (ان )?تفعل|(كيف|بماذا) (يمكنك|تستطيع) (ان )?(تساعدني|مساعدتي)|" +
            "你(能|可以|会)(做|帮我做|帮我)?(什么|啥|哪些)"
    )
    private val writing = Regex(
        "\\b(write|draft|word|compose|phrase|reword|rewrite|reply to)\\b.{0,40}\\b(text|message|email|e mail|letter|reply|sms)\\b|" +
            "\\b(ecris|ecrire|ecrivez|rediger|redige|formuler|formule|tourner)\\b.{0,40}\\b(message|texto|sms|mail|courriel|lettre|reponse)\\b|" +
            "\\b(escribe|escribir|redacta|redactar)\\b.{0,40}\\b(mensaje|correo|carta|texto|respuesta|sms)\\b|" +
            "(اكتب|كتابه|صياغه|صغ|اصيغ).{0,25}(رساله|بريد|ايميل)|(写|起草|拟).{0,12}(短信|信息|消息|邮件|信|回复)"
    )
    private val saying = Regex(
        "\\bhow (do|can|should|would) i (say|tell(?! if| whether)|ask(?! for help)|word|phrase)\\b|\\bwhat (should|can|do) i (say|write|reply|text)\\b|" +
            "\\bcomment (dire|demander(?! de l aide)|annoncer|formuler)\\b|\\bcomo (le digo|digo|decir|pido(?! ayuda)|pedir(?! ayuda))\\b|" +
            "كيف (اقول|اخبر|اطلب(?! ال?مساعده))|怎么(说|跟.{1,8}说|告诉|开口)"
    )
    private val pack = Regex(
        "\\bwhat (should|do|can|to) (i )?(need to )?(pack|bring)\\b|\\bpacking (list|checklist)\\b|\\b(help me|list to) pack\\b|\\bwhat to pack\\b|" +
            "\\b(que|quoi) (emporter|prendre|apporter)\\b|\\bfaire (ma|mes|une) (valise|bagages|sac)\\b|\\bliste de (bagages|voyage)\\b|" +
            "\\bque (debo |puedo )?(llevar|empacar|meter)\\b|\\bhacer (la|mi) maleta\\b|\\blista de (equipaje|viaje)\\b|" +
            "ماذا (احزم|اخذ|اجهز|احضر)|(قايمه|تجهيز) .{0,8}(سفر|حقيبه|امتعه)|(带|收拾|打包)(什么|行李|哪些)|行李清单"
    )
    private val budget = Regex(
        "\\bbudget\\w*\\b|\\bpresupuesto\\w*\\b|ميزانيه|预算"
    )
    private val planDay = Regex(
        "\\b(plan|organi[sz]e|structure|schedule) (my|the|a|out my) (day|week|morning|afternoon|evening|weekend)\\b|" +
            "\\b(planifie|planifier|organise|organiser|prevoir) (ma|mon|une) (journee|semaine|matinee|soiree|week end)\\b|" +
            "\\b(planifica|planificar|planea|planear|organiza|organizar) (mi|el|la|un) (dia|semana|manana|tarde)\\b|" +
            "(خطط|تخطيط|انظم|نظم|تنظيم).{0,6}(يومي|اسبوعي|اليوم)|(计划|安排|规划)(一下)?我?的?(一天|今天|明天|这周|一周|周末)"
    )

    // Things a person asks a general assistant. They must not be mistaken for a page of this app.
    private val general = Regex(
        "\\b(recipe|cook|bake|translate|translation|poem|story|joke|riddle|movie|book|song|homework|essay|capital of|population of|weather|meaning of|define|definition|synonym|spell|summari[sz]e|explain what|who (was|is|invented|wrote)|when (was|did)|why (is|are|do|does)|gift ideas?|name ideas?)\\b|" +
            "\\b(recette|cuisiner|traduis|traduire|poeme|histoire drole|blague|devoirs|capitale|meteo|signifie|definition|synonyme|resume|qui (est|etait|a invente)|pourquoi)\\b|" +
            "\\b(receta|cocinar|traduce|traducir|poema|chiste|tarea|capital de|clima|significa|definicion|sinonimo|resume|resumir|quien (es|fue|invento)|por que)\\b|" +
            "(وصفه|اطبخ|ترجم|قصيده|نكته|واجب|عاصمه|الطقس|معني|من هو|من هي|لماذا)|" +
            "(菜谱|食谱|怎么做饭|翻译|写诗|写一首|笑话|作业|首都|天气|什么意思|谁是|谁发明|为什么|总结)"
    )

    // Topics where a guess could do harm. These point to a person instead.
    private val medical = Regex(
        "\\b(medicine|medication|medications|pill|pills|dose|dosage|painkiller|antibiotic|antidepressant|symptoms?|diagnos\\w*|pregnan\\w*|prescription|infection|" +
            "medicament|medicaments|comprimes?|symptomes?|enceinte|ordonnance|medicamentos?|pastillas?|dosis|sintomas?|embaraz\\w*|receta medica|infeccion)\\b|" +
            "(دواء|ادويه|حبوب|جرعه|اعراض|حامل|حمل|وصفه طبيه|التهاب)|(药|剂量|症状|怀孕|处方|感染|诊断)"
    )

    /** The everyday request in a message, or null. */
    fun kind(folded: String): HelperEverydayKind? = when {
        greeting.matches(folded) -> HelperEverydayKind.GREETING
        thanks.matches(folded) -> HelperEverydayKind.THANKS
        canDo.containsMatchIn(folded) -> HelperEverydayKind.CAN_DO
        pack.containsMatchIn(folded) -> HelperEverydayKind.PACK
        writing.containsMatchIn(folded) || saying.containsMatchIn(folded) -> HelperEverydayKind.DRAFT
        budget.containsMatchIn(folded) -> HelperEverydayKind.BUDGET
        planDay.containsMatchIn(folded) -> HelperEverydayKind.PLAN_DAY
        else -> null
    }

    /**
     * Whether an everyday request may be answered before the guidance for a situation.
     *
     * Leaving, evidence and a watched phone always keep their own guidance.
     */
    fun fits(kind: HelperEverydayKind, folded: String, advice: HelperAdvice?): Boolean = when (advice) {
        null, HelperAdvice.GENERAL, HelperAdvice.WORK, HelperAdvice.MONEY -> true
        // "How do I tell my children" needs guidance, while a text to a teacher needs wording.
        HelperAdvice.CHILDREN, HelperAdvice.SUPPORTING_OTHERS -> kind == HelperEverydayKind.PACK ||
            (kind == HelperEverydayKind.DRAFT && writing.containsMatchIn(folded))
        else -> false
    }

    fun isGeneral(folded: String) = general.containsMatchIn(folded)

    /** Medical questions are never answered from memory, by the rules or by the model. */
    fun isMedical(folded: String) = medical.containsMatchIn(folded)

    private fun rule(pattern: String) = Regex(pattern)

    // Checked in order; the first match gives a complete message that can be sent as it is.
    private val templates = listOf(
        rule("\\b(late|delayed|running behind|retard|tarde|atrasad[oa]|retrasad[oa])\\b|تاخر|متاخر|迟到|晚到|晚点") to R.string.assist2_draft_late,
        rule("\\b(day off|time off|sick|call in|absent|jour de conge|conge|malade|absente?|dia libre|enferm[oa]|ausente|faltar)\\b|اجازه|مريض|غياب|请假|生病|休假") to R.string.assist2_draft_day_off,
        rule("\\b(rent|landlord|loyer|proprietaire|alquiler|renta|caser[oa]|arrendador)\\b|الايجار|المالك|صاحب البيت|房租|房东") to R.string.assist2_draft_rent,
        rule("\\b(appointment|reschedule|booking|rendez vous|rdv|cita|reprogramar)\\b|موعد|预约|改期") to R.string.assist2_draft_appointment,
        rule("\\b(thank|thanks|thank you|remercier|merci|agradecer|gracias|agradecimiento)\\b|شكر|اشكر|感谢|谢谢") to R.string.assist2_draft_thanks,
        rule("\\b(say no|decline|cancel|turn down|can t make it|refuser|decliner|annuler|dire non|rechazar|cancelar|decir que no)\\b|اعتذر|ارفض|الغاء|拒绝|取消|婉拒") to R.string.assist2_draft_decline,
        rule("\\b(favou?r|a ride|borrow|babysit|help me with|service|garder|emprunter|un favor|prestar|cuidar)\\b|معروف|خدمه|استعير|توصيله|帮忙|帮个忙|借") to R.string.assist2_draft_favour,
    )

    /** A ready message that fits the request. */
    fun template(folded: String): Int =
        templates.firstOrNull { (words, _) -> words.containsMatchIn(folded) }?.second ?: R.string.assist2_draft_open
}
