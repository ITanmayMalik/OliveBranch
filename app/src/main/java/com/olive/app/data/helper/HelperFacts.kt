// Recognises questions about one saved fact, so the answer holds that fact and nothing else.
package com.olive.app.data.helper

/** One thing a person can ask for by itself. */
internal enum class HelperFact {
    NAME, FIRST_NAME, LAST_NAME, USERNAME, EMAIL, PHONE, BIRTHDAY, AGE, ADDRESS, CITY, POSTAL_CODE,
    SITUATION, AFFECTED, CONCERN, SECRET, PROFILE,
    NOTE_COUNT, INCIDENT_COUNT, LATEST_NOTE, DOCUMENT_COUNT, CONTACT_COUNT, FRIEND_COUNT, UNREAD,
    PLAN_PROGRESS, PLAN_LEFT, PLAN_NEXT, SHARING, WHERE, PIN_TRIES, APPOINTMENT,
    RELATION, DISTANCE, SAFE_TO_STAY,
}

/**
 * What an answer was about, so a short follow-up such as "and hers?" can be understood.
 *
 * @property person Id of the contact or friend talked about last, never the name or details.
 */
internal data class HelperAsked(val fact: HelperFact?, val person: String? = null)

/**
 * A question about one or more facts.
 *
 * @property person Whose fact is meant, or null for the person asking.
 * @property unclear Whether somebody is meant but nothing says who.
 */
internal data class HelperFactQuestion(
    val facts: List<HelperFact>, val person: HelperPerson? = null, val unclear: Boolean = false,
)

/** Stays the same between questions, unlike the position in a list. */
internal val HelperPerson.key: String? get() = contactId ?: friendUid

/**
 * Fixed word lists only. After everyday openings and endings are taken off, the rest must match a rule completely,
 * so "how do I change my name" or "who can see my address" is never taken for a question about the fact itself.
 */
internal object HelperFacts {
    private const val LENGTH_LIMIT = 120

    private fun rule(vararg patterns: String) = Regex(patterns.joinToString("|", "(?:", ")"))

    // Openings, one at a time. Arabic also joins "and" to the next word.
    private val opening = Regex(
        "^(?:hey|hi|hello|ok|okay|so|and|also|now|please|pls|olive|helper|can you|could you|would you|will you|can i (?:see|get|have)|" +
            "do you (?:know|remember|have)|remind me(?: of)?|i forgot|i forget|i don t (?:know|remember)|tell me|show me|show|list|give me|say|read me|let me see|" +
            "just|what about|how about|about|what(?: is| s| are| was)?|whats|which(?: is)?|when(?: is| s| was)?|the|i (?:want|need|would like) to (?:know|see)|is it true that|" +
            "bonjour|salut|et|alors|dis moi|dites moi|donne moi|donnez moi|montre moi|montrez moi|montre|montrez|affiche|affichez|rappelle moi|rappelez moi|" +
            "peux tu|pouvez vous|pourrais tu|pourriez vous|me (?:dire|donner|montrer|rappeler)|tu (?:connais|sais)|connais tu|connaissez vous|sais tu|savez vous|" +
            "s il (?:te|vous) plait|quel(?:le)?s?(?: est| sont)?|c est quoi|est ce que|qu en est il de|pour|j ai oublie|je ne sais plus|le|la|l|les|quand est|" +
            "hola|y|entonces|dime|digame|dame|deme|muestrame|muestra|ensename|recuerdame|puedes|podrias|puede|decirme|darme|mostrarme|recordarme|sabes|por favor|" +
            "cual(?:es)?(?: es| son)?|que hay de|que tal|que|cuando es|olvide|no recuerdo|el|los|las|" +
            "مرحبا|من فضلك|لو سمحت|قل لي|قولي لي|اخبرني|اخبريني|ذكرني|ذكريني|اعطني|اعطيني|اعرض(?: لي)?|اظهر(?: لي)?|ارني|هل (?:يمكنك|تعرف|تعرفين)|تعرف|" +
            "ان تخبرني|اريد ان اعرف|نسيت|ما ?(?:هو|هي)?|وماذا(?: عن)?|ماذا(?: عن)?|متي|هل)(?: |$)|" +
            "^و(?=[\\u0600-\\u06FF]{2})|" +
            "^(?:请问|请|麻烦|(?:你)?(?:能不能|可以|能)?告诉我|帮我(?:看看|看一下|查一下|查)|看看|看一下|查一下|显示|列出|给我看|你知道|你记得|我忘了|那么|那|还有|提醒我)"
    )
    private val ending = Regex(
        "(?:^| )(?:is|please|pls|again|for me|on file|saved|right now|now|here|in here|in the app|(?:in|on) my profile|(?:that )?you have|do you have|do i have|have i got|i have|" +
            "are there|thanks|thank you|exactly|olive|" +
            "s il (?:te|vous) plait|svp|stp|deja|maintenant|enregistree?s?|merci|ai je|est ce que j ai|j ai|dans mon profil|" +
            "por favor|ahora|guardad[oa]s?|otra vez|gracias|tengo|en mi perfil|hay|" +
            "من فضلك|لو سمحت|الان|المحفوظه?|شكرا|لدي|عندي)$|" +
            "(?:是什么时候|是什么|是多少|是啥|是几号|是哪天|是哪里|是谁|叫什么|什么|多少|在哪里|在哪|呢|吗|吧|啊|谢谢)$"
    )

    private fun cut(text: String, part: Regex): String? = part.find(text)?.let { match ->
        text.removeRange(match.range).trim().takeIf { it.isNotEmpty() && it != text }
    }

    /** The question as typed, and what is left after each opening and ending is taken off. */
    private fun stages(text: String): List<String> =
        generateSequence(text) { cut(it, opening) }.take(12).toList()
            .flatMap { front -> generateSequence(front) { cut(it, ending) }.take(6).toList() }.distinct()

    private fun find(rules: List<Pair<HelperFact, Regex>>, text: String): HelperFact? =
        if (text.length > LENGTH_LIMIT) null
        else stages(text).let { parts -> rules.firstOrNull { (_, rule) -> parts.any(rule::matches) }?.first }

    /** How many of something there are, in every supported word order. */
    private fun count(latin: String, arabic: String, chinese: String) = rule(
        "how many (?:saved |private |trusted |safe )?(?:$latin)", "(?:number|amount) of (?:my )?(?:$latin)",
        "combien (?:ai je )?(?:de |d )(?:$latin)", "(?:j ai|nombre) (?:combien )?(?:de |d )(?:mes )?(?:$latin)",
        "cuant[oa]s (?:$latin)(?: hay| tengo)?", "numero de (?:$latin)",
        "كم (?:عدد |لدي |عندي )?(?:من )?(?:$arabic)", "عدد (?:$arabic)",
        "(?:我)?(?:一共|总共)?有?(?:多少|几)(?:条|个|份|篇|位)?(?:$chinese)", "(?:我的?)?(?:$chinese)有?(?:多少|几)(?:条|个|份|篇|位)?",
    )

    private val ownRules: List<Pair<HelperFact, Regex>> = listOf(
        HelperFact.NAME to rule(
            "my (?:full |real |whole |legal )?name", "(?:what )?am i called", "who am i", "(?:what )?do you call me",
            "mon nom(?: complet)?", "comment (?:est ce que )?je m appelle", "je m appelle comment", "comment m appelle je", "qui suis je",
            "mi nombre(?: completo)?", "como me llamo", "quien soy",
            "اسمي(?: الكامل)?", "من انا", "我的?(?:名字|姓名|全名)", "我叫(?:什么名字|什么|啥)?", "我是谁",
        ),
        HelperFact.FIRST_NAME to rule("my (?:first|given) name", "mon prenom", "mi (?:primer nombre|nombre de pila)", "اسمي الاول"),
        HelperFact.LAST_NAME to rule(
            "my (?:last|family) name", "my surname", "mon nom de famille", "mis? apellidos?", "اسم عائلتي|كنيتي", "我姓什么?|我的姓氏?",
        ),
        HelperFact.USERNAME to rule(
            "my (?:user ?name|login name|account name)", "mon (?:nom d utilisateur|pseudo|identifiant)", "mi (?:nombre de usuario|usuario)",
            "اسم (?:المستخدم|مستخدمي)(?: الخاص بي)?", "我的?用户名",
        ),
        HelperFact.EMAIL to rule(
            "my e ?mail(?: address)?", "mon (?:adresse )?(?:e ?mail|courriel|mail)", "mon adresse electronique",
            "mi (?:correo(?: electronico)?|e ?mail)", "بريدي(?: الالكتروني)?|ايميلي", "我的?(?:电子)?(?:邮箱|邮件)(?:地址)?",
        ),
        HelperFact.PHONE to rule(
            "my (?:own )?(?:(?:phone|cell|cell ?phone|mobile|telephone)(?: number)?|number)",
            "mon (?:numero(?: de (?:telephone|portable|cellulaire|mobile|tel))?|telephone|portable|cellulaire)",
            "mi (?:numero(?: de (?:telefono|celular|movil))?|telefono|celular|movil)",
            "رقمي|رقم (?:هاتفي|جوالي|تلفوني|موبايلي)|هاتفي|جوالي", "我的?(?:电话号码|电话|手机号码|手机号|手机|号码)",
        ),
        HelperFact.BIRTHDAY to rule(
            "my (?:birthday|birth ?date|date of birth|dob|bday)", "(?:when )?was i born",
            "mon anniversaire", "ma date de naissance", "(?:quand )?(?:suis je|je suis) nee?",
            "mi (?:cumpleanos|cumple|fecha de nacimiento)", "(?:cuando )?naci",
            "(?:عيد|يوم|تاريخ) (?:ميلادي|الميلاد)|(?:متي )?ولدت", "我的?(?:生日|出生日期)|我是?(?:什么时候|哪天|几号)(?:出生|生日|生)的?",
        ),
        HelperFact.AGE to rule(
            "how old am i", "my age", "(?:quel )?age ai je", "j ai quel age", "mon age", "cuantos anos tengo", "mi edad", "(?:que )?edad tengo",
            "كم عمري|عمري", "我(?:今年)?(?:多大|几岁)了?|我的?(?:年龄|岁数)",
        ),
        HelperFact.CITY to rule(
            "my city", "(?:what |which )?(?:city|town) (?:do i live|am i) in", "ma ville", "dans quelle ville (?:j habite|est ce que j habite|habite je)",
            "mi ciudad", "en que ciudad vivo", "مدينتي|في اي مدينه (?:اسكن|اعيش)", "我的?城市|我(?:住)?在(?:哪个|什么)城市",
        ),
        HelperFact.POSTAL_CODE to rule(
            "my (?:postal|zip|post) ?code", "mon code postal", "mi codigo postal", "رمزي البريدي|الرمز البريدي(?: الخاص بي)?", "我的?(?:邮编|邮政编码)",
        ),
        HelperFact.ADDRESS to rule(
            "my (?:home |street |full )?add?ress", "where do i live", "mon adresse(?: postale)?", "ou (?:est ce que )?j habite", "ou habite je", "j habite ou",
            "mi (?:direccion|domicilio)", "donde vivo", "عنواني|اين (?:اسكن|اعيش)", "我的?(?:家庭)?(?:地址|住址)|我家?住在?(?:哪里|哪儿|哪)",
        ),
        HelperFact.SITUATION to rule("my situation", "ma situation", "mi situacion", "وضعي", "我的?(?:情况|处境)"),
        HelperFact.AFFECTED to rule(
            "(?:my )?(?:people affected|affected people)", "who(?: is| s) affected", "personnes (?:touchees|concernees)", "personas afectadas",
            "(?:الاشخاص )?المتاثر(?:ون|ين)", "受影响的人",
        ),
        HelperFact.CONCERN to rule(
            "(?:who(?: is| s) )?(?:my |the )?person of concern", "(?:qui est )?(?:ma |la )?personne preoccupante", "(?:quien es )?(?:la )?persona que me preocupa",
            "(?:من هو )?الشخص المثير للقلق", "(?:谁是)?令?我?担心的人",
        ),
        HelperFact.SECRET to rule(
            "my (?:pin(?: code| number)?|password|pass ?code|secret code|trigger(?: word)?)", "mon (?:code )?(?:pin|nip|secret)", "mon mot de passe",
            "mi (?:pin|contrasena|clave|codigo secreto)", "رمزي(?: السري)?|رقمي السري|كلمه (?:المرور|السر|مروري)(?: الخاصه بي)?", "我的?(?:密码|pin码?)",
        ),
        HelperFact.PROFILE to rule(
            "(?:everything (?:in|on) )?(?:my |the )?(?:(?:whole|full|entire|complete) )?profile(?: say)?", "does my profile say",
            "(?:all )?(?:of )?my (?:personal )?(?:details|info|information)", "(?:what )?(?:all )?(?:do )?you (?:know|have) (?:about|on) me",
            "(?:everything|all) (?:that )?you (?:know|have) (?:about|on) me",
            "(?:tout )?mon profil(?: complet| entier| au complet)?", "(?:toutes )?mes (?:informations|infos|donnees)(?: personnelles)?",
            "(?:tout )?ce que (?:tu sais|vous savez) (?:de|sur) moi", "(?:que )?(?:sais tu|savez vous) (?:de|sur) moi",
            "(?:todo )?mi perfil(?: completo| entero)?", "(?:todos )?mis datos(?: personales)?", "mi informacion(?: personal)?", "(?:todo )?(?:lo )?(?:que )?sabes (?:de|sobre) mi",
            "(?:كل )?ملفي(?: الشخصي)?(?: كاملا| بالكامل| كله)?|(?:كل )?(?:بياناتي|معلوماتي)(?: الشخصيه)?|(?:ماذا )?تعرف عني|كل ما تعرفه عني",
            "我?的?(?:完整|全部|整个)?的?(?:个人资料|个人信息|资料|档案)|你?(?:知道|了解)我(?:什么|哪些|多少)",
        ),
        HelperFact.NOTE_COUNT to count("notes?|notas?", "ملاحظه|ملاحظات|ملاحظاتي", "笔记|日记|记录"),
        HelperFact.INCIDENT_COUNT to count("incidents?(?: notes)?|incidentes?", "حادثه|حادث|حوادث", "事件"),
        HelperFact.DOCUMENT_COUNT to count(
            "documents?|files?|fichiers?|documentos?|archivos?", "مستند|مستندا|مستندات|مستنداتي|وثيقه|وثايق|وثايقي", "文件|文档|证件",
        ),
        HelperFact.CONTACT_COUNT to count(
            "contacts?(?: de confiance)?|contactos?(?: de confianza)?", "(?:جهه|جهات) (?:اتصال|الاتصال|اتصالي)", "联系人",
        ),
        HelperFact.FRIEND_COUNT to count("friends?|amie?s?|amig[oa]s?", "صديق|صديقا|اصدقاء", "朋友|好友"),
        HelperFact.LATEST_NOTE to rule(
            "my (?:latest|last|newest|most recent) (?:note|incident)", "ma derniere note", "mon dernier incident", "mi (?:ultima nota|ultimo incidente)",
            "(?:اخر|احدث) (?:ملاحظه|حادثه)(?: لي| كتبتها)?", "我?(?:最新|最近|最后)的?一?(?:条|篇|个)(?:笔记|事件)",
        ),
        HelperFact.UNREAD to rule(
            "(?:do i have |how many |any )*(?:unread|new) (?:messages?|chats?|texts?)", "who (?:messaged|texted|wrote(?: to)?) me",
            "did (?:anyone|someone|anybody) (?:message|text|write(?: to)?) me", "(?:combien de |ai je |des |de )*(?:nouveaux messages|(?:messages|discussions) non lue?s)", "qui m a ecrit",
            "(?:cuantos |tengo )*(?:mensajes|chats) (?:sin leer|nuevos)", "quien me (?:escribio|ha escrito)",
            "(?:هل |كم |لدي |عندي )*(?:رساله|رسايل|محادثه|محادثات)(?: جديده| غير مقروءه)+|من راسلني",
            "我?(?:有没有|有多少|有几条|有)?(?:未读|新)的?(?:消息|信息|聊天|短信)|谁(?:给我)?发了?(?:消息|信息)(?:给我)?",
        ),
        HelperFact.PLAN_PROGRESS to rule(
            "(?:how(?: is| s) )?my (?:safety )?plan (?:going|doing|progress|coming along)", "my progress(?: in my plan)?",
            "how far (?:along )?am i(?: (?:in|with|through|on) my (?:safety )?plan)?", "how much of my (?:safety )?plan (?:is|have i) (?:done|finished)",
            "how many (?:plan )?steps (?:have i |did i |are |i have )(?:done|do|finished|finish|completed|complete|ticked)(?: in my (?:safety )?plan)?",
            "is my (?:safety )?plan (?:done|finished|complete)", "ou en est mon plan", "ou en suis je(?: (?:dans|avec) mon plan)?", "(?:avancement|progres) de mon plan",
            "combien d etapes (?:ai je|j ai) (?:faites|terminees|cochees)(?: dans mon plan)?",
            "como va mi plan(?: de seguridad)?", "mi progreso", "progreso de mi plan", "cuantos pasos (?:he hecho|llevo|he completado|he marcado)(?: en mi plan)?",
            "(?:مدي )?تقدم خطتي|تقدمي(?: في خطتي)?|كم خطوه (?:انجزت|اكملت|انهيت)(?: (?:في|من) خطتي)?|اين وصلت في خطتي",
            "我的?(?:安全)?计划(?:的)?(?:进度|进展|完成了?|怎么样了|进行得怎么样)(?:如何|怎么样)?|我?(?:已经)?完成了(?:多少|几)个?步骤?|我的?进度",
        ),
        HelperFact.PLAN_LEFT to rule(
            "how many (?:plan )?(?:steps|things|items) (?:are )?(?:left|remaining|to go)(?: do i have)?(?: in my (?:safety )?plan)?",
            "how many (?:steps )?do i have left(?: in my (?:safety )?plan)?", "combien d etapes (?:reste t il|il reste|me reste t il|restantes)(?: dans mon plan)?",
            "cuantos pasos (?:me )?(?:quedan|faltan)(?: en mi plan)?", "كم خطوه (?:بقيت|متبقيه|باقيه)(?: في خطتي)?",
            "(?:我的?(?:安全)?计划)?还(?:剩|有)(?:多少|几)个?步骤?(?:没完成)?",
        ),
        HelperFact.PLAN_NEXT to rule(
            "(?:my )?next (?:plan )?step(?: (?:in|of) my (?:safety )?plan)?", "(?:what )?should i do next in my (?:safety )?plan",
            "(?:ma )?prochaine etape(?: (?:de|dans) mon plan)?", "(?:mi )?(?:proximo|siguiente) paso(?: (?:de|en) mi plan)?",
            "(?:خطوتي|الخطوه) (?:التاليه|القادمه)(?: في خطتي)?", "(?:我的?(?:安全)?计划)?的?下一步骤?",
        ),
        HelperFact.SHARING to rule(
            "am i (?:currently |still )?sharing my (?:live )?location(?: with anyone)?", "is my location (?:being )?shared", "je partage (?:encore )?ma position", "ma position est elle partagee",
            "(?:estoy )?compartiendo mi ubicacion", "comparto mi ubicacion", "اشارك موقعي(?: مع احد)?", "我?(?:现在|正在|是不是|是否|有没有|在)*(?:共享|分享)我?的?(?:实时)?位置",
        ),
        HelperFact.WHERE to rule(
            "where am i", "my (?:current )?location", "ou suis je", "ma position(?: actuelle)?", "donde estoy", "mi ubicacion(?: actual)?", "اين انا|موقعي(?: الحالي)?",
            "我(?:现在)?在(?:哪里|哪儿|哪)|我的?(?:当前|现在的)?位置",
        ),
        HelperFact.PIN_TRIES to rule(
            "(?:how many |any )?(?:wrong|failed|incorrect|bad) pin (?:attempts?|tries|entries)", "(?:has|did) (?:anyone|someone|anybody) (?:tried|try|guessed|guess) my pin",
            "combien de (?:nip|pin) (?:errones|incorrects)", "(?:cuantos )?intentos (?:de pin )?(?:fallidos|incorrectos)(?: de pin)?",
            "كم (?:عدد )?(?:محاوله|محاولات) (?:ال)?رمز(?: ال)?(?: ?خاطيه)?", "(?:pin|密码)(?:输错|错误)了?(?:多少|几)?次?数?",
        ),
        HelperFact.APPOINTMENT to rule(
            "my (?:next |upcoming |first )?(?:appointments?|court date|meeting)", "do i have (?:any |an )?(?:upcoming )?appointments?(?: today| tomorrow| this week)?",
            "mon (?:prochain )?(?:rendez vous|rdv)", "ai je (?:un |des )?(?:rendez vous|rdv)(?: aujourd hui| demain)?",
            "mi (?:proxima )?(?:cita|reunion)", "tengo (?:alguna |una )?citas?(?: hoy| manana)?",
            "موعدي(?: القادم| التالي)?|(?:هل )?لدي (?:موعد|مواعيد)(?: اليوم| غدا)?", "我的?(?:下一?(?:个|次))?预约|我?(?:今天|明天)?有(?:没有)?预约",
        ),
    )

    // Rules about somebody else. "@" stands for the person.
    private const val EN_OWN = "@(?: s)? "
    private val personRules: List<Pair<HelperFact, Regex>> = listOf(
        HelperFact.PHONE to rule(
            "(?:do i have )?$EN_OWN(?:(?:phone|cell|mobile|telephone)(?: number)?|number)", "(?:phone |cell |mobile )?number (?:for|of) @",
            "(?:numero(?: de (?:telephone|portable|cellulaire))?|telephone|portable) (?:de |d )?@",
            "(?:numero(?: de (?:telefono|celular|movil))?|telefono|celular|movil) de @",
            "رقم (?:(?:هاتف|جوال|تلفون) )?@|(?:هاتف|جوال) @", "@的?(?:电话号码|电话|手机号码|手机号|手机|号码)",
        ),
        HelperFact.EMAIL to rule(
            "$EN_OWN(?:e ?mail)(?: address)?", "e ?mail (?:address )?(?:for|of) @", "(?:adresse )?(?:e ?mail|courriel|mail) (?:de |d )?@",
            "(?:correo(?: electronico)?|e ?mail) de @", "(?:بريد|ايميل) @(?: الالكتروني)?", "@的?(?:电子)?(?:邮箱|邮件)(?:地址)?",
        ),
        HelperFact.ADDRESS to rule(
            "${EN_OWN}add?ress", "where does @ live", "address (?:for|of) @", "adresse (?:de |d )?@", "ou (?:habite|vit) @", "direccion de @", "donde vive @",
            "عنوان @|اين (?:يسكن|تسكن|يعيش|تعيش) @", "@的?(?:地址|住址)|@住在?(?:哪里|哪儿|哪)",
        ),
        HelperFact.DISTANCE to rule(
            "how far(?: away)? is @(?: from (?:me|here))?", "how far @(?: is)?", "is @ (?:near|close|nearby|far)(?: by| away| to me| from me)?",
            "(?:a )?quelle distance (?:est|se trouve) @", "@ est (?:elle |il )?loin", "a (?:que )?distancia esta @", "(?:que tan )?lejos esta @", "esta lejos @",
            "(?:كم )?(?:يبعد|تبعد) @", "@离我(?:有)?多远|@有?多远",
        ),
        HelperFact.SAFE_TO_STAY to rule(
            "is @ safe to stay with", "is it safe to stay with @", "can i stay (?:with|at) @(?: s(?: place)?)?",
            "(?:puis je|je peux) (?:rester|dormir|loger) chez @", "puedo quedarme (?:con|en casa de) @",
            "(?:يمكنني |استطيع )(?:البقاء|الاقامه|ان ابقي) (?:عند|مع) @", "我?(?:可以|能不能|能)(?:安全)?(?:借住在|借住|住在|住)@(?:那里|那儿|家)?",
        ),
        HelperFact.RELATION to rule(
            "who(?: is| s) @", "whos @", "how do i know @", "is @ to me", "qui est @", "quien es @", "من (?:هو |هي )?@", "@是谁|谁是@",
        ),
    )

    /** Facts that both the person asking and somebody else can have. */
    private val shared = setOf(HelperFact.PHONE, HelperFact.EMAIL, HelperFact.ADDRESS)
    private val aboutPeople = shared + setOf(HelperFact.DISTANCE, HelperFact.SAFE_TO_STAY, HelperFact.RELATION)
    private val somebody = Regex("@(?: s|的)?")
    private val myself = Regex("mine|me|my own|moi|mien|mienne|mio|mia|mi|yo|انا|عني|我的?")
    private val followsOn = Regex("^(?:and|what about|how about|et|y|e|que hay|que tal|وماذا|ماذا عن|那|还有)|^و|呢$")

    private val besideHan = Regex("(?<=[a-z0-9])(?=\\p{IsHan})|(?<=\\p{IsHan})(?=[a-z0-9])")

    /** Puts "@" where the person is named. */
    private fun mark(folded: String, names: List<String>): String {
        val name = names.filter(String::isNotEmpty).sortedByDescending(String::length)
        name.forEach { word ->
            val pattern = if (word.first() > '\u2E80') Regex(Regex.escape(word))
            // Chinese is written straight against a Latin name.
            else Regex("(?<![\\p{L}\\p{N}&&[^\\p{IsHan}]])${Regex.escape(word)}s?(?![\\p{L}\\p{N}&&[^\\p{IsHan}]])")
            pattern.find(folded)?.let { return folded.replaceRange(it.range, "@") }
        }
        return folded
    }

    private val things = "(?:numero|telephone|portable|courriel|adresse|telefono|celular|movil|correo|direccion|e ?mail)"

    /** Puts "@" where a word such as "her" or "his" points back at somebody. */
    private fun markPronoun(folded: String): String = folded
        .replace(Regex("\\b(?:her|his|their)\\b(?= \\w)"), "@ s")
        .replace(Regex("\\b(?:hers|his|theirs|her|him|them|she|he|they|elle|lui|ella|sienn?e?|suy[oa])\\b"), "@")
        .replace(Regex("\\b(?:son|sa|leur|su) ($things.*)$"), "$1 de @")
        .replace(Regex("(رقم|هاتف|جوال|بريد|ايميل|عنوان)(?:ها|هم|ه)(?= |$)"), "$1 @")
        .replace(Regex("(?<![\\u0600-\\u06FF])(?:هي|هو|عنها|عنه)(?![\\u0600-\\u06FF])"), "@")
        .replace(Regex("[她他]们?"), "@")

    /** "My sister" is the one contact saved with that relationship. */
    private fun related(folded: String, contacts: List<HelperPerson>): Pair<HelperPerson, String>? = contacts
        .map { it to HelperMatching.normalize(it.relationship) }
        .filter { (_, relation) -> relation.length >= 2 && (relation.first() > '\u2E80' || relation.length >= 3) && HelperMatching.contains(folded, relation) }
        .singleOrNull()?.let { (person, relation) ->
            person to (listOf("my ", "mon ", "ma ", "mi ", "我的", "我").map { it + relation }.firstOrNull { it in folded } ?: relation)
        }

    private val joins = Regex(" (?:and|et|y|e) | و(?=[\\u0600-\\u06FF]{3})|和|跟|以及")

    /** "My name and phone number" asks for two facts. */
    private fun several(folded: String): List<HelperFact> {
        if (folded.length > LENGTH_LIMIT) return emptyList()
        val parts = folded.split(joins).filter(String::isNotBlank)
        if (parts.size !in 2..4) return emptyList()
        return parts.map { part ->
            find(ownRules, part) ?: listOf("my ", "mon ", "ma ", "mi ", "我的").firstNotNullOfOrNull { find(ownRules, it + part) }
                ?: return emptyList()
        }.distinct()
    }

    /**
     * Reads a question about saved facts.
     *
     * @param previous The answer before this one, for the same account, or null.
     * @return Null when the question is about something else.
     */
    fun read(question: String, folded: String, known: HelperContext, previous: HelperReply?): HelperFactQuestion? {
        find(ownRules, folded)?.let { return HelperFactQuestion(listOf(it)) }
        val people = known.contacts + known.friends
        val named = HelperIntents.namedPerson(question, folded.replace(besideHan, " "), people)
        val relation = if (named == null) related(folded, known.contacts) else null
        val lastKey = previous?.asked?.person ?: previous?.people?.singleOrNull()?.key
        val last = lastKey?.let { key -> people.firstOrNull { it.key == key } }
        val person = named ?: relation?.first ?: last
        val text = when {
            named != null -> HelperMatching.normalize(named.name).let { mark(folded, listOf(it, it.substringBefore(' '))) }
            relation != null -> mark(folded, listOf(relation.second))
            else -> markPronoun(folded)
        }
        val lastFact = previous?.asked?.fact
        if ('@' in text) {
            val fact = find(personRules, text)
                ?: lastFact?.takeIf { it in aboutPeople && followsOn.containsMatchIn(folded) && stages(text).any(somebody::matches) }
            if (fact != null) return HelperFactQuestion(listOf(fact), person, unclear = person == null)
        }
        if (lastFact in shared && stages(folded).any(myself::matches)) return HelperFactQuestion(listOfNotNull(lastFact))
        return several(folded).takeIf { it.isNotEmpty() }?.let { HelperFactQuestion(it) }
    }

    private val yes = Regex(
        "(?:yes|yeah|yep|yup|sure|ok|okay|go ahead|please do|do it|oui|d accord|vas y|allez y|bien sur|si|claro|vale|dale|adelante|" +
            "نعم|ايوه|اجل|حسنا|تمام|طيب|是的?|好的?|可以|行|嗯)(?: please| merci| por favor| من فضلك)?"
    )
    private val no = Regex("(?:no|nope|nah|not now|never mind|nevermind|non|pas maintenant|laisse tomber|ahora no|لا|ليس الان|不|不用了?|不要|算了)(?: thanks| thank you| merci| gracias| شكرا|谢谢)?")

    fun agrees(folded: String) = yes.matches(folded)
    fun refuses(folded: String) = no.matches(folded)
}
