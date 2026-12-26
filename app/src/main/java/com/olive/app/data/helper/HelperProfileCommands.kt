// Explicit changes to the person's own private details. The words are used as typed and shown again before saving.
package com.olive.app.data.helper

import com.olive.app.R
import com.olive.app.data.account.UserProfile
import com.olive.app.security.InputPolicy

/** A private detail the helper may change. [limit] matches the settings form. */
internal enum class HelperProfileField(val limit: Int) {
    NAME(120), PEOPLE(500), CONCERN(120), SITUATION(2_000), EMAIL(254), BIRTHDAY(10);

    fun read(profile: UserProfile): String = when (this) {
        NAME -> profile.fullName
        PEOPLE -> profile.affectedNames
        CONCERN -> profile.abuserName
        SITUATION -> profile.situation
        EMAIL -> profile.email
        BIRTHDAY -> profile.dob
    }
}

/** The settings form refuses to save without these, so the helper checks them first. */
internal fun helperProfileSavable(profile: UserProfile, field: HelperProfileField, value: String): Boolean =
    (if (field == HelperProfileField.NAME) value else profile.fullName).isNotBlank() &&
        InputPolicy.validDob(if (field == HelperProfileField.BIRTHDAY) value else profile.dob) &&
        profile.address.locationValid

internal object HelperProfileCommands {
    private fun rules(vararg patterns: String) = patterns.map { Regex(it, RegexOption.IGNORE_CASE) }
    private fun List<Regex>.value(text: String): String? = firstNotNullOfOrNull { it.find(text) }
        ?.groupValues?.drop(1)?.firstOrNull(String::isNotBlank)
        ?.trim()?.trim('.', '!', '"', '“', '”', '。', '！', ':', '：', ',', '，')?.trim()

    private val polite = Regex(
        "^(?:(?:please|pls|can you|could you|would you|i want you to|i need you to|i(?:'|’)d like to|i want to|s(?:'|’)il (?:te|vous) pla[iî]t|peux-tu|pouvez-vous|je veux|je voudrais|por favor|puedes|quiero|من فضلك|请|帮我)[\\s,،，]*)+",
        RegexOption.IGNORE_CASE,
    )

    private val addPeople = rules(
        "^add (.+?) (?:to|as|in|into) (?:the |my |our )?(?:list of )?(?:people experiencing (?:the )?abuse|people being abused|dependants?|dependents?|household|victims?|private details)\\b.*$",
        "^(?:ajoute|ajoutez|ajouter) (.+?) (?:aux|à la|à mes|dans les|dans mes|dans) (?:mes |les )?(?:personnes à charge|personnes victimes|victimes|détails privés|foyer)\\b.*$",
        "^(?:añade|añadir|anade|agrega|agregar) (.+?) (?:a|en) (?:las |mis |los )?(?:personas que sufren|dependientes|víctimas|victimas|datos privados|hogar)\\b.*$",
        "^(?:أضف|اضف|أضيفي|اضيفي) (.+?) (?:إلى|الى) (?:المعالين|الضحايا|التفاصيل الخاصة|الأشخاص المتعرضين).*$",
        "^(?:把)(.+?)(?:添加到|加到|加入)(?:我的)?(?:受害者|受虐人员|家属|私人信息|私人资料).*$",
    )
    private val addAnother = rules(
        "^(?:i (?:want|need) to )?add (?:another|a new|an?) (?:victim|dependant|dependent|person experiencing abuse|person being abused)[.!]*$",
        "^(?:ajoute|ajoutez|ajouter) (?:une autre |une nouvelle |une )(?:victime|personne à charge)[.!]*$",
        "^(?:añade|añadir|agrega|agregar) (?:otra |una nueva |una )(?:víctima|victima|persona a cargo)[.!]*$",
        "^(?:أضف|اضف) (?:ضحية|معال)(?:ا|ًا)?(?: آخر| أخرى)?[.!]*$",
        "^(?:添加|增加)(?:另一个|一个|一位)?(?:受害者|家属)[。！]*$",
    )
    private val addOwn = rules(
        "^add (?:my |our )(dog|cat|puppy|kitten|pet|rabbit|bird|son|daughter|child|baby|mom|mum|mother|dad|father|sister|brother)(?: too| as well)?[.!]*$",
    )

    // "I got a dog and need to get it out too": a pet, said as their own, with a wish to bring or protect it.
    private val pet = rules(
        "\\b(?:i|we)(?:'ve| have| just| recently| now| also)* (?:got|have|adopted) (?:a |an )(?:new |little )?(puppy|kitten|dog|cat|rabbit|bird|hamster|pet)\\b(?: (?:named|called) (\\p{L}+))?",
        "\\b(?:j'ai|nous avons|j'ai adopté) (?:un |une )(?:nouveau |nouvelle |petit |petite )?(chien|chienne|chat|chatte|chiot|chaton|lapin|oiseau)\\b(?: (?:qui s'appelle|nommée?) (\\p{L}+))?",
        "\\b(?:tengo|tenemos|adopté|adoptamos) (?:un |una )(?:nuevo |nueva )?(perro|perra|gato|gata|cachorro|conejo|pájaro)\\b(?: (?:llamado|llamada|que se llama) (\\p{L}+))?",
        "(?:لدي|عندي|تبنيت) (كلب|قطة|قط|جرو)(?:ا|ًا)?",
        "我(?:刚|新|刚刚)?(?:养|有|领养)了?(?:一[只条个])?(小狗|小猫|狗|猫|兔子|宠物)",
    )
    private val bringAlong = Regex(
        "\\b(too|as well|also|escape|get (?:it|him|her|them) out|take|bring|leave|protect|save)\\b|aussi|emmener|sortir|protéger|también|llevar|sacar|proteger|أيضا|أيضًا|معي|أخرج|也|带",
        RegexOption.IGNORE_CASE,
    )

    private val vague = Regex(
        "^(?:(?:another|a new|an?|one more) )?(?:victim|person|dependant|dependent|someone|somebody)$|^(?:une )?(?:autre )?(?:victime|personne)$|^(?:otra )?(?:víctima|persona)$|^(?:ضحية|شخص)$|^(?:另一个|一个)?(?:人|受害者)$",
        RegexOption.IGNORE_CASE,
    )

    private val name = rules(
        "^(?:change|update|set|correct) my (?:full |legal )?name (?:to|is|:)\\s*(.+)$", "^my (?:full |legal )?name is (?!(?:on|in|at|not|the|a|an|still|also)\\b)(.+)$",
        "^(?:change|modifie|modifiez|mets) mon nom (?:en|à|pour|:) (.+)$", "^(?:cambia|actualiza|pon) mi nombre (?:a|por|:) (.+)$",
        "^(?:غيّر|غير|غيري|حدّث|حدث) اسمي (?:إلى|الى) (.+)$", "^(?:把)?我的名字(?:改成|改为|换成)(.+)$",
    )
    private val email = rules(
        "^(?:change|update|set|add) my (?:new )?e-?mail(?: address)?(?: to| is|:)?\\s+(.+)$", "^my (?:new )?e-?mail(?: address)? is (\\S+@\\S+)$",
        "^(?:change|modifie|modifiez|mets|ajoute) mon (?:adresse )?(?:e-?mail|courriel) (?:en|à|pour|:)?\\s*(.+)$",
        "^(?:cambia|actualiza|añade) mi (?:correo|email)(?: electrónico)? (?:a|por|:)?\\s*(.+)$",
        "^(?:غيّر|غير|غيري|حدث|أضف) بريدي(?: الإلكتروني)? (?:إلى |الى )?(.+)$", "^(?:把)?我的(?:电子)?邮箱(?:改成|改为|换成|是(?!什么|啥|多少|谁|哪))(.+)$",
    )
    private val birthday = rules(
        "^(?:change|update|set|add) my (?:birthday|birth date|date of birth)(?: to| is|:)?\\s+(.+)$",
        "^my (?:birthday|birth date|date of birth) is (.*\\d.*)$",
        "^(?:change|modifie|mets) ma date de naissance (?:en|à|:)?\\s*(.+)$",
        "^(?:cambia|actualiza) mi (?:fecha de nacimiento|cumpleaños) (?:a|por|:)?\\s*(.+)$",
        "^(?:غيّر|غير|حدث) تاريخ ميلادي (?:إلى |الى )?(.+)$", "^(?:把)?我的(?:生日|出生日期)(?:改成|改为|是(?!什么|啥|多少|谁|哪))(.+)$",
    )
    private val concern = rules(
        "^(?:change|update|set|add) (?:the |my )?(?:abuser(?:'|’)?s? name|person of concern|name of (?:the abuser|the person hurting me))(?: to| is|:)?\\s+(.+)$",
        "^(?:my abuser(?:'|’)?s name|the abuser(?:'|’)?s name|the name of (?:my abuser|the person hurting me)) is (.+)$",
        "^(?:my abuser|the person (?:hurting|abusing) me) is (?:called|named) (.+)$",
        "^le nom de (?:mon agresseur|la personne qui me fait du mal) est (.+)$",
        "^(?:mi agresor|la persona que me hace daño) se llama (.+)$", "^اسم (?:المعتدي|من يؤذيني) (?:هو )?(.+)$",
        "^施暴者(?:的名字)?(?:叫|是(?!什么|啥|多少|谁|哪))(.+)$",
    )
    private val addSituation = rules(
        "^(?:add (?:this )?to my situation|add to my situation)[\\s:,]+(.+)$", "^ajoute (?:à|dans) ma situation[\\s:,]+(.+)$",
        "^(?:añade|agrega) a mi situación[\\s:,]+(.+)$", "^(?:أضف|اضف) (?:إلى|الى) وضعي[\\s:،,]+(.+)$", "^(?:在我的情况里?添加|补充我的情况)[\\s:：,，]+(.+)$",
    )
    private val setSituation = rules(
        "^(?:change|update|set) my situation(?: to| with)?[\\s:]+(.+)$", "^(?:change|modifie|mets à jour) ma situation (?:en|à|:)?\\s*(.+)$",
        "^(?:cambia|actualiza) mi situación (?:a|por|:)?\\s*(.+)$", "^(?:غير|حدث) وضعي (?:إلى |الى |: ?)(.+)$", "^(?:把)?我的情况(?:改成|改为)(.+)$",
    )
    private val settingsOnly = rules(
        "^(?:change|update|set|add) my (?:new )?(?:phone(?: number)?|number|address|home address|postal code|city)\\b",
        "^(?:change|modifie|mets à jour) (?:mon (?:numéro|téléphone)|mon adresse)\\b",
        "^(?:cambia|actualiza) mi (?:número|teléfono|dirección)\\b",
    )

    private fun settings(text: Int) = HelperCommand(listOf(HelperAction.OpenPage("Settings")), text)

    /** A change that is ready to confirm, or what stops it. */
    private fun change(
        field: HelperProfileField, value: String, known: HelperContext, ask: Int? = null, shown: String = value,
    ): HelperCommand {
        val before = field.read(known.profile)
        return when {
            value == before -> HelperCommand(text = R.string.helper_fb_already)
            value.length > field.limit -> settings(R.string.helper_fb_too_long)
            !helperProfileSavable(known.profile, field, value) -> settings(R.string.helper_fb_profile_first)
            else -> HelperCommand(
                listOf(HelperAction.EditProfile(field, value, before)), ask, if (ask == null) emptyList() else listOf(shown),
            )
        }
    }

    /** Adds one person or pet to "people experiencing abuse", keeping everyone already there. */
    fun addPerson(person: String, known: HelperContext, ask: Int? = null): HelperCommand {
        val added = person.trim().take(120)
        if (added.none(Char::isLetter) || vague.matches(added)) {
            return HelperCommand(text = R.string.helper_fb_ask_person, asking = HelperAsking(HelperAskKind.PERSON))
        }
        val before = known.profile.affectedNames.trim()
        if (before.split(',', '،', '，', '\n').any { it.trim().equals(added, ignoreCase = true) }) {
            return HelperCommand(text = R.string.helper_fb_already)
        }
        return change(HelperProfileField.PEOPLE, if (before.isEmpty()) added else "$before, $added", known, ask, added)
    }

    /** Null when the words do not ask to change a private detail. */
    fun parse(question: String, known: HelperContext): HelperCommand? {
        val text = question.trim().replaceFirst(polite, "").trim()
        if (text.endsWith('?') || text.endsWith('？') || text.endsWith('؟') || HelperIntents.isHowTo(HelperMatching.normalize(text))) return null
        if (addAnother.any { it.containsMatchIn(text) || it.containsMatchIn(question.trim()) }) return addPerson("", known)
        addPeople.value(text)?.let { return addPerson(it.replace(Regex("^(?:my|our|ma|mon|mi)\\s+", RegexOption.IGNORE_CASE), ""), known) }
        addOwn.value(text)?.let { return addPerson(it, known) }
        // Words meant for someone else, or to keep as written, are left alone.
        val dictated = HelperCommands.send(question, known.contacts + known.friends) != null ||
            HelperCommands.note(question) != null || HelperIntents.planItem(question) != null
        if (!dictated && bringAlong.containsMatchIn(question)) pet.firstNotNullOfOrNull { it.find(question) }?.let { found ->
            val kind = found.groupValues[1]
            val called = found.groupValues.getOrNull(2).orEmpty()
            return addPerson(if (called.isEmpty()) kind else "$called ($kind)", known, R.string.helper_fb_ask_pet)
        }
        name.value(text)?.let { return change(HelperProfileField.NAME, it, known) }
        email.value(text)?.let {
            val value = InputPolicy.normalizedEmail(it)
            return if (InputPolicy.validEmail(value)) change(HelperProfileField.EMAIL, value, known) else settings(R.string.helper_fb_bad_email)
        }
        birthday.value(text)?.let {
            return if (InputPolicy.validDob(it)) change(HelperProfileField.BIRTHDAY, it, known) else settings(R.string.helper_fb_bad_birthday)
        }
        concern.value(text)?.let { return change(HelperProfileField.CONCERN, it, known) }
        addSituation.value(text)?.let {
            val before = known.profile.situation.trim()
            return change(HelperProfileField.SITUATION, if (before.isEmpty()) it else "$before\n$it", known)
        }
        setSituation.value(text)?.let { return change(HelperProfileField.SITUATION, it, known) }
        return if (settingsOnly.any { it.containsMatchIn(text) }) settings(R.string.helper_fb_settings_only) else null
    }
}
