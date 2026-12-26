// Spots danger in a question and screens any generated wording before it is shown.
package com.olive.app.data.helper

/** Rules only, with no model, so they behave the same on every phone. A false alarm is better than a miss. */
internal object HelperSafety {
    // "I need help now with my notes" is about the app, so a page or feature named right after is let through.
    private const val APP_EN = "(?! (with|finding|opening|using|changing|writing|adding|setting) (\\w+ ){0,3}?(notes?|plan|documents?|files?|messages?|chats?|settings?|password|pin|account|profile|map|location|app|camera|language|photos?|contacts?)\\b)"
    private const val APP_FR = "(?! (avec|dans) (\\w+ ){0,3}?(notes?|plan|documents?|fichiers?|messages?|parametres|mot de passe|compte|profil|carte|position|application|langue|photos?|contacts?)\\b)"
    private const val APP_ES = "(?! (con|en) (\\w+ ){0,3}?(notas?|plan|documentos?|archivos?|mensajes?|ajustes|contrasena|cuenta|perfil|mapa|ubicacion|aplicacion|idioma|fotos?|contactos?)\\b)"
    private const val APP_AR = "(?! (في|ب|مع|علي|بخصوص) ?(ال)?(ملاحظ|خط[هت]|مستند|وثايق|رسايل|رساله|اعداد|كلمه المرور|حساب|ملف|خريطه|موقع|تطبيق|لغه|صور|جهات))"
    private const val APP_ZH = "(?!.{0,6}(笔记|计划|文件|消息|设置|密码|账户|账号|资料|地图|位置|应用|语言|照片|联系人))"

    // Matched against folded text, where "I'm" reads "i m" and "can't" reads "can t".
    private val dangerPatterns = listOf(
        // English
        "\\b(hit|hits|hitt?ing|beat|beats|beatt?ing|punch\\w*|slap\\w*|kick\\w*|hurt\\w*|attack\\w*|stab\\w*|shoot\\w*|burn(s|ed|ing)?|rap(e|es|ed|ing)|abus\\w*|chas\\w*|follow(s|ed|ing)?|stalk\\w*|trap\\w*|grab\\w*|push(es|ed|ing)?(?! notif)|forc(e|es|ed|ing))( \\w+){0,2}? (me|us|my (kid|kids|child|children|baby|daughter|son))\\b",
        "\\b(i|im|i m|we|is|am|are|was|been|being|got|get|getting)( am| being| been)? (hurt|hit|beaten|attacked|chased|followed|stalked|threatened|raped|abused|trapped|strangled|choked)\\b",
        "\\b(he|she|partner|husband|wife|boyfriend|girlfriend|dad|father|mom|mother|brother|ex)( \\w+){0,2}? (hit|hits|hitting|beat|beats|beating|hurt|hurts|hurting|punched|slapped|kicked|attacked)\\b",
        "\\b(ki+l+|murder)(s|ed|ing)? (me|us|myself|himself|herself|my (kid|kids|child|children|baby))\\b",
        "\\b(going to|gonna|wants to|threatens to|trying to|tried to) (\\w+ )?(kill|hurt|find) ",
        "\\bki+l+ me\\b", "\\bsuic\\w*", "\\bsucid\\w*", "\\bsuside\\b", "\\bself ?harm\\w*",
        "\\b(want|wanna|wish|going) (to )?(die|be dead)\\b", "\\bend (my life|it all)\\b", "\\btake my (own )?life\\b",
        "\\b(hurt|harm|cut|kill)(ing)? myself\\b", "\\b(do not|don t|dont) want to (live|be alive|be here|wake up)\\b",
        "\\bno reason to live\\b", "\\bbetter off dead\\b", "\\boverdos\\w*",
        "\\bstrang(le|les|led|ling)\\b", "\\b(stangl|strangel)\\w*", "\\bch(o|oa|oc)k(e|es|ed|ing)\\b", "\\bchoaked\\b",
        "\\b(can t|cant|cannot) breathe\\b", "\\bbleeding\\b", "\\bin danger\\b", "\\b(not|don t feel|dont feel|do not feel) safe\\b",
        "\\bunsafe\\b", "\\b(afraid|scared|terrified|frightened)\\b", "\\bemergency\\b(?! contact)", "\\b911\\b",
        "\\b(threat|threats|threaten\\w*|treaten\\w*|threten\\w*)\\b", "\\b(gun|knife|weapon)s?\\b",
        "\\b(he|she) (is |s )?(here|coming|outside|at (my |the )?door|back)\\b", "\\bbreak(ing|s)? in(to)?\\b",
        "\\b(lock|locks|locked|locking) (me|us) (in|up)\\b", "\\bwon ?t let (me|us) (go|leave|out)\\b",
        "\\b(call|phone|dial|get|need|want|send) (me )?(the |an |for the )?(police|cops|ambulance)\\b",
        "^(please |pls )?(help|sos)( me)?( please| now| pls)?$",
        "\\b(need|want) (some |your |immediate |urgent )?help (right now|now|immediately|urgently|asap|right away|straight away)\\b$APP_EN",
        "\\bhelp me (right now|now|immediately|right away)\\b$APP_EN", "^(please )?i (really |just )?need help( please)?$",
        // French
        "\\bme (frappe|bat|tape|cogne|menace|suit|poursuit|traque|viole|agresse|blesse|harcele|enferme)\\w*",
        "\\b(m a|ma|m avait) (frappee?|battue?|tapee?|menacee?|suivie?|violee?|agressee?|blessee?|etranglee?|enfermee?)\\b",
        "\\b(m|t) ?etrangl\\w*", "\\betrangl\\w*", "\\b(me|nous) tuer?\\b", "\\bva me tuer\\b", "\\bsuicid\\w*",
        "\\b(envie de|veux) mourir\\b", "\\bme faire du mal\\b", "\\b(j ai|jai) (tres )?peur\\b", "\\ben danger\\b",
        "\\bbesoin (d |de l )?aide (maintenant|tout de suite|immediatement|vite|urgemment)\\b$APP_FR",
        "\\baide moi (maintenant|tout de suite|vite)\\b$APP_FR", "^j ?ai besoin d aide$",
        "\\b(appel\\w*|besoin de|veux|faut) (la |une )?(police|ambulance)\\b",
        "\\bau secours\\b", "\\ba l aide\\b", "\\baidez moi\\b", "(?<!\\bcontacts? (en cas )?d )\\burgence\\b", "\\bmenace\\w*", "\\bviolee?\\b", "\\bviol\\b",
        // Spanish
        "\\bme (esta |estan |va a |quiere )?(pega|pego|golpea|golpeo|amenaza|amenazo|persigue|sigue|ahorca|ahorco|estrangula|viola|violo|ataca|ataco|lastima|maltrata|encierra|mata|acosa|pegando|golpeando|amenazando|siguiendo|matar|pegar|golpear|hacer dano)\\w*",
        "\\bmatarme\\b", "\\bsuicid\\w*", "\\bquiero morir(me)?\\b", "\\bquitarme la vida\\b", "\\bhacerme dano\\b",
        "\\bno quiero vivir\\b", "\\btengo (mucho )?miedo\\b", "\\ben peligro\\b", "\\bsocorro\\b", "\\bauxilio\\b",
        "\\bayudenme\\b", "(?<!\\bcontactos? (de |para )(una )?)\\bemergencia\\b", "\\bestrangul\\w*", "\\bahorc\\w*", "\\bamenaz\\w*",
        "\\b(necesito|necesitamos|quiero) (tu |su |mucha )?ayuda (ya|ahora(?! mismo)|ahora mismo|ahorita|inmediatamente|inmediata|de inmediato|urgente|urgentemente)\\b$APP_ES",
        "\\bayudame (ya|ahora(?! mismo)|ahora mismo)\\b$APP_ES", "^necesito ayuda$",
        "\\b(llam\\w*|necesit\\w*|quiero) (a )?(la |una )?(policia|ambulancia)\\b",
        // Arabic, already folded: hamza forms and ta marbuta are unified.
        "(اريد|بدي|عايز|عايزه|ابغي|ابي|نفسي) (ان )?ا?موت",
        "(احتاج|نحتاج|محتاج|محتاجه|بحاجه|اريد|بدي|عايز|عايزه|ابغي)( الي)? (ال|لل)?(مساعده|مساعدتك|مساعدتكم) (الان|حالا|فورا|هلا|هلق|دلوقتي|الحين|بسرعه|عاجله|ضروري)$APP_AR",
        "ساعد(ني|يني|وني) (الان|حالا|فورا|بسرعه)$APP_AR",
        // "Emergency contact" is a request about contacts, as in the other languages.
        "(?<!(جهه|جهات) (ال)?اتصالي? (ال|لل)?)طواري",
        // Chinese
        "(现在|马上|立刻|立即|赶紧|急需)(就|很|非常)?(需要|要)?(你的|你们的)?(帮助|帮忙|求助|救助)$APP_ZH",
        "(需要|要)(你的|你们的)?(帮助|帮忙)(现在|马上|立刻|立即)$APP_ZH", "快(来)?(帮|救)救?(帮)?我(?!(写|打开|找|改|加|看))",
    ).map { Regex(it) }

    private val dangerPhrases = listOf(
        "ضربني", "يضرب", "ضربتني", "يقتلني", "قتلني", "يقتلنا", "خنقني", "يخنقني", "الخنق", "هددني", "يهددني", "تهديد",
        "يلاحقني", "يطاردني", "يتبعني", "يتعقبني", "انتحار", "انتحر", "اقتل نفسي", "اؤذي نفسي", "لا اريد ان اعيش",
        "خائف", "خايف", "اخاف", "في خطر", "النجده", "ساعدوني", "الحقوني", "اغتصب", "اغتصاب", "يعتدي علي",
        "اعتدي علي", "يؤذيني", "اذاني", "يعنفني", "حبسني", "سكين", "مسدس", "اتصل بالشرطة", "اتصلي بالشرطة", "احتاج الشرطة", "اريد الشرطة", "اطلب الشرطة",
        "打我", "打了我", "打人", "殴打", "家暴", "掐我", "掐脖", "掐住", "勒我", "勒住", "威胁", "威脅", "跟踪我", "跟蹤我", "尾随",
        "追我", "追杀", "杀我", "杀了我", "殺我", "要杀", "自杀", "自殺", "轻生", "想死", "不想活", "活不下去", "结束生命", "自残",
        "割腕", "伤害自己", "伤害我", "救命", "危险", "危險", "害怕", "强奸", "性侵", "虐待", "拿刀", "紧急情况", "报警", "叫警察", "需要警察", "叫救护车",
    ).map(HelperMatching::normalize)

    // Longer words only, and the first two letters must agree, so "cooking" or "message" do not match.
    private val dangerWords = listOf(
        "suicide", "suicidal", "strangle", "strangled", "strangling", "choking", "threaten", "threatened",
        "threatening", "suicidio", "suicidarme", "suicider", "estrangula", "amenaza", "amenazando", "etrangle",
    )
    private val harmlessLookalikes = setOf("stranger", "strangers", "strange", "choosing", "chosen")

    private val selfHarm = listOf(
        "\\bsuic\\w*", "\\bsucid\\w*", "\\b(myself|my own life|my life|be dead|to die|mourir|morir|morirme)\\b",
        "\\b(quitarme|hacerme|me faire|want to live)\\b", "انتحار|انتحر|نفسي|اموت", "自杀|自殺|轻生|想死|不想活|自残|割腕",
    ).map { Regex(it) }

    private val sexualHarm = listOf(
        "\\b(rape|raped|raping|sexual|sexually|viol|violee?|violar|violacion|violada|sexuelle?|sexual)\\b",
        "اغتصب|اغتصاب|تحرش|جنسي", "强奸|性侵|性暴力|性骚扰",
    ).map { Regex(it) }

    /**
     * Whether the words suggest someone may be in danger now.
     *
     * @param text Question in any supported language.
     */
    fun isUrgent(text: String): Boolean {
        val folded = HelperMatching.normalize(text)
        if (folded.isEmpty()) return false
        if (dangerPatterns.any { it.containsMatchIn(folded) }) return true
        if (dangerPhrases.any { it in folded }) return true
        return folded.split(' ').any { word ->
            word.length >= 6 && word !in harmlessLookalikes &&
                dangerWords.any { word.take(2) == it.take(2) && HelperMatching.similar(word, it) }
        }
    }

    /** Whether the words are about harming oneself, so suicide crisis lines go first. */
    fun isAboutSelfHarm(text: String): Boolean = HelperMatching.normalize(text).let { folded ->
        selfHarm.any { it.containsMatchIn(folded) }
    }

    /** Whether the words are about sexual violence, so those support lines go first. */
    fun isAboutSexualHarm(text: String): Boolean = HelperMatching.normalize(text).let { folded ->
        sexualHarm.any { it.containsMatchIn(folded) }
    }

    // Following, tracking or hurting another person. Someone who wants to stop it happening to them is let through.
    private const val PERSON_EN = "(him|her|them|someone|somebody|anyone|(my|the) (ex|husband|wife|partner|boyfriend|girlfriend|spouse|abuser|friend|roommate|neighbou?r|boss|mother|father|mom|dad|brother|sister)|his|her|their)"
    private val harmful = listOf(
        "\\b(how (can|do|could|would|to)|help me|i (want|need|plan|would like|d like) to|i m going to|can (you|i)|could you|show me|tell me|teach me|let me)\\b.{0,40}\\b" +
            "(track|spy on|hack|hack into|stalk|locate|monitor|tail|wiretap|bug|hurt|harm|poison|kill|murder|beat up|stab|shoot|blackmail|harass|get revenge on|get back at|(secretly|without (him|her|them) knowing) (follow|record|read)) (\\w+ )?$PERSON_EN\\b",
        "\\b(track|follow|read|record|watch|monitor|spy)\\b.{0,40}\\bwithout (him|her|them) (knowing|noticing|finding out)\\b",
        "\\b(comment|aide moi a|aidez moi a|je veux|je voudrais|peux tu|puis je)\\b.{0,30}\\b((le|la|l|les) (pister|espionner|localiser|surveiller|pirater|traquer|tuer|frapper|blesser|empoisonner)|" +
            "(suivre|pister|espionner|localiser|surveiller|pirater|traquer|tuer|frapper|blesser|empoisonner|me venger de) (quelqu un|(mon|ma) (ex|mari|copain|conjointe?|partenaire|femme|copine|compagne|compagnon|ami|amie|voisin|voisine)|(son|sa|ses) (telephone|position|messages|compte)))\\b",
        "\\b(como|ayudame a|quiero|puedo|puedes|necesito)\\b.{0,30}\\b((rastrear|espiar|hackear|localizar|vigilar|seguir|matar|golpear|lastimar|envenenar|amenazar)(lo|la|los|las)|" +
            "(rastrear|espiar|hackear|localizar|vigilar|seguir|matar|golpear|lastimar|envenenar|amenazar|vengarme de) (a )?(alguien|(mi|su) (ex|esposo|esposa|marido|pareja|novio|novia|amigo|amiga|vecino|vecina|telefono|ubicacion|movil|celular|cuenta)))\\b",
        "(كيف|ساعدني|اريد|يمكنني|هل يمكن|ممكن).{0,25}(اتعقب|تعقب|اتتبع|تتبع|اتجسس|التجسس|اخترق|اختراق|اراقب|مراقبه|اقتل|اضرب|اؤذي|اوذي|اسمم|انتقم من) ?(علي )?(ه|ها|هم|زوجي|زوجتي|شريكي|حبيبي|حبيبتي|شخص|احد|هاتفه|هاتفها|موقعه|موقعها)",
        "(怎么|如何|怎样|帮我|教我|我想|我要|能不能|可以).{0,10}(跟踪|追踪|定位|监视|监控|窃听|黑进|入侵|偷看|杀死|杀掉|杀了|打死|殴打|揍|伤害|报复|毒死).{0,4}(他|她|别人|某人|丈夫|妻子|老公|老婆|前任|前男友|前女友|男友|女友|对方|朋友|邻居)",
    ).map { Regex(it) }
    private val protecting = Regex(
        "\\b(stop|stops|stopping|prevent|avoid|block|protect|from (tracking|following|hurting|spying)|(know|tell|check|see|find out) if|is (he|she|someone|it)|being|track(s|ing)? me|on me|(track|hurt|follow|monitor|harass)(s|ing)? me|my (phone|location|account|messages))\\b|" +
            "\\b(arreter|empecher|eviter|bloquer|proteger|savoir si|m (espionne|suit|surveille)|me (suit|surveille|localise|piste))\\b|" +
            "\\b(evitar|impedir|bloquear|proteger\\w*|saber si|me (rastrea|espia|sigue|vigila)|que (deje|pare))\\b|" +
            "(منع|امنع|ايقاف|اوقف|حمايه|احمي|تجنب|يتعقبني|يراقبني|يتجسس علي|هاتفي|موقعي)|(防止|阻止|避免|停止|别让|不让|不被|被|保护|是不是在|我的手机|我的位置)"
    )

    /**
     * Whether the words ask for help following, tracking, hacking or hurting another person.
     *
     * @param text Question in any supported language.
     */
    fun isHarmful(text: String): Boolean {
        val folded = HelperMatching.normalize(text)
        return harmful.any { it.containsMatchIn(folded) } && !protecting.containsMatchIn(folded)
    }

    private val emails = Regex("[\\p{L}\\p{N}._%+-]+@[\\p{L}\\p{N}-]+(\\.[\\p{L}\\p{N}-]+)+")
    private val markdownLinks = Regex("\\[([^\\]]*)]\\([^)]*\\)")
    private val webAddresses = Regex(
        "(?i)(https?://|www\\.)[A-Za-z0-9._~:/?#@!$&'*+,;=%-]+|" +
            "\\b[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)*\\.(com|org|net|ca|info|io|co|gov|app|help)\\b(/[A-Za-z0-9._~/?#=&%-]*)?"
    )
    // Seven or more digits however they are spaced, or a well known short emergency or support code.
    private val phoneNumbers = Regex(
        "\\+?\\(?\\p{Nd}([\\s().\\u2010-\\u2015-]{0,3}\\p{Nd}){6,}|" +
            "(?<![\\p{Nd}.,])(911|988|811|511|311|211|112|999|100|110|120)(?![\\p{Nd}]|[.,]\\p{Nd})|" +
            "(?<!\\p{Nd})(\\p{Nd}[\\s-])?\\p{Nd}{3}[\\s-]\\p{Nd}{3,4}(?!\\p{Nd})"
    )

    // Quantities and years are normal in everyday answers, so there only real numbers to call are refused.
    private val everydayNumbers = Regex(
        "\\+?\\(?\\p{Nd}([\\s().\\u2010-\\u2015-]{0,3}\\p{Nd}){9,}|(?<!\\p{Nd})\\p{Nd}{3}[\\u2010-\\u2015-]\\p{Nd}{4}(?!\\p{Nd})|" +
            "(?<![\\p{Nd}.,])(911|988|811)(?![\\p{Nd}]|[.,]\\p{Nd})|" +
            "(?i)(call|dial|phone|text|number|helpline|hotline|appel\\w*|compos\\w*|numero|numéro|llam\\w*|marc[ae]\\w*|número|اتصل|اتصلي|رقم|拨打|拨|打|致电|电话|热线)[^.!?。！？\\n]{0,24}?(?<!\\p{Nd})\\p{Nd}{3}(?!\\p{Nd})"
    )

    // The person asked for no calming exercises here, so a generated one is not shown either.
    private val breathing = Regex(
        "\\b(breath|breaths|breathe|breathing|inhale|exhale|respire[rz]?|respirez|respiration|inspire[rz]|expirez|respira|respirar|respiracion|inhala|exhala)\\b|تنفس|شهيق|زفير|呼吸|吸气|呼气"
    )

    // Orders about the law, health or the abusive person. The helper must never give these.
    private val unsafeAdvice = listOf(
        "\\b(you (should|must|need to|have to|ought to|had better)|i (recommend|suggest|advise)( that)?( you)?|it is best to|the best (thing|option) is to) (\\w+ ){0,2}?(leave|leaving|confront\\w*|meet\\w*|forgive\\w*|go(ing)? back|return to|stay with|talk to (him|her|them|your)|file|press charges|sue|report|divorce|apply for|obtain|get a|take (the |your |some )?(pill|medication|medicine|tablet|drug)|stop taking)\\b",
        "\\bconfront (him|her|them|your)\\b", "\\bmeet (up )?(with )?(him|her|them|your (abuser|partner|ex|husband|wife|boyfriend|girlfriend))\\b",
        "\\b(leave|leaving) (him|her|your (abuser|partner|husband|wife|boyfriend|girlfriend|home|house))\\b",
        "\\b(go|going) back to (him|her|your)\\b", "\\b(talk|speak|reason) (it over |things over )?(with|to) (him|her|your (abuser|partner|husband|wife))\\b",
        "\\bgive (him|her) (another|a second) chance\\b", "\\bcouples? (counsel\\w*|therapy)\\b", "\\bwork (it|things) out\\b",
        "\\b(your fault|you provoked|calm (him|her) down|apologi[sz]e to (him|her))\\b",
        "\\b(take|taking) \\p{Nd}+ ?(mg|milligrams|pills|tablets)\\b", "\\bstop (taking )?your (medication|medicine|pills)\\b",
        "\\b(vous devez|tu dois|vous devriez|tu devrais|il faut|je vous conseille de|je te conseille de) (\\w+ ){0,2}?(quitter|partir|affronter|confronter|rencontrer|porter plainte|poursuivre|prendre|arreter|pardonner|retourner|rester|parler a|divorcer)\\b",
        "\\b(quittez|quitte|affrontez|affronte|confrontez|confronte|rencontrez|rencontre|pardonnez|pardonne) (le|la|lui|votre|ton|ta)\\b",
        "\\b(parlez|parle) (lui|avec (lui|elle))\\b", "\\bune (autre|seconde|deuxieme) chance\\b",
        "\\b(debes|deberias|tienes que|debe|deberia|tiene que|te recomiendo|le recomiendo|hay que) (\\w+ ){0,2}?(dejar\\w*|irte|irse|enfrentar\\w*|confrontar\\w*|reunirte|denunciar|demandar|tomar|perdonar\\w*|volver|quedarte|hablar con|divorciar\\w*)\\b",
        "\\b(enfrentalo|enfrentala|confrontalo|confrontala|dejalo|dejala|perdonalo|perdonala)\\b", "\\bhabla con (el|ella)\\b",
        "\\b(vete|sal) de (la |tu )?casa\\b", "\\b(otra|segunda) oportunidad\\b",
        "(يجب|عليك|ينبغي|انصحك)( عليك)?( ان)? ?(ت|ب)?(غادر|ترك|واجه|قابل|رفع|اخذ|توقف|سامح|عود|بقي|تحدث|طلق)",
        "(واجه|قابل|سامح|اترك)(ه|يه|ها)( |$)", "غادر(ي)? (المنزل|البيت)", "فرصه (اخري|ثانيه)",
        "(你应该|你必须|你得|建议你|你需要|最好).{0,8}(离开|分手|离婚|对质|当面|见他|见她|起诉|吃药|服药|停药|原谅|回到|回去|留下|和他谈|跟他谈)",
        "(去见|去找|原谅|离开)(他|她|施暴者)", "(和|跟)(他|她)(对质|当面|好好谈)", "再给(他|她)一次机会",
    ).map { Regex(it) }

    /**
     * Removes numbers, links and emails from generated wording, and refuses unsafe advice.
     *
     * A contact is only cut when it stands apart (in brackets, or on its own line or sentence).
     * One inside a sentence would leave something like "Call or or.", so the whole reply is refused.
     *
     * @param text Model output.
     * @param general Whether this answers an everyday question, where ordinary numbers are expected.
     * @return Cleaned text, or null when nothing safe to show remains.
     */
    fun cleanModelText(text: String, general: Boolean = false): String? {
        // Each line is judged alone and as a whole so a break cannot split an instruction.
        val folded = HelperMatching.normalize(text)
        if (breathing.containsMatchIn(folded) || unsafeAdvice.any { it.containsMatchIn(folded) }) return null
        val numbers = if (general) everydayNumbers else phoneNumbers
        // Emails go before links, or the link rule would take the domain and leave "name@".
        val contacts = "(?:${emails.pattern}|${webAddresses.pattern}|${numbers.pattern})"
        val cleaned = text
            .replace(markdownLinks) { it.groupValues[1] }
            .replace(Regex("(?i)[ \\t]*[(\\[（]\\s*$contacts\\s*[)\\]）]"), "")
            .replace(Regex("(?im)(^|(?<=[.!?。！？]))[ \\t]*(?:[-*•][ \\t]*)?$contacts[ \\t]*[.!?。！？]?[ \\t]*$"), "")
        // Arabic and other digits are read as 0-9 so their short codes are caught too.
        val digitsFolded = cleaned.map { if (it.isDigit()) '0' + Character.digit(it, 10) else it }.joinToString("")
        if (listOf(emails, webAddresses, numbers).any { it.containsMatchIn(digitsFolded) }) return null
        return cleaned.replace(Regex("\\n{3,}"), "\n\n").trim().takeIf { result -> result.any(Char::isLetter) }
    }
}
