// Answers helper questions from bundled information only. Nothing is sent, logged, or saved.
package com.olive.app.data.helper

import com.olive.app.data.safety.CanadianRegion
import com.olive.app.data.safety.HotlineResourceKind

/** A way to do something in the app. [page] is a safe page name, or null when there is nowhere to open. */
internal data class HelperTopic(val id: String, val title: String, val summary: String, val steps: List<String>, val page: String?)

/** A support line copied from the bundled directory. [crisis] marks lines that answer at any hour. */
internal data class HelperHotline(
    val name: String,
    val phone: String,
    val detail: String,
    val region: String,
    val crisis: Boolean,
    val city: String = "",
    val kind: HotlineResourceKind? = null,
)

/** What the helper shows. [confident] is false when the question was not understood. */
internal data class HelperAnswer(
    val text: String,
    val hotlines: List<HelperHotline> = emptyList(),
    val pages: List<HelperTopic> = emptyList(),
    val urgent: Boolean = false,
    val confident: Boolean = true,
)

/** Translated sentences the screen supplies, so the engine needs no Android resources. */
internal data class HelperTexts(val urgent: String, val hotlineIntro: String, val topicIntro: String, val unknown: String)

internal const val HELPER_HOTLINES_TOPIC = "hotlines_contacts"
internal const val HELPER_CONTACTS_TOPIC = "safe_contacts"

private const val MAX_HOTLINES = 4
private const val MAX_PAGES = 3
private const val MIN_SCORE = 3.0

// Other scripts for the largest cities; the directory itself uses Latin names.
private val cityAliases = mapOf(
    "Toronto" to listOf("تورنتو", "多伦多"),
    "Montreal" to listOf("مونتريال", "蒙特利尔"),
    "Vancouver" to listOf("فانكوفر", "温哥华"),
    "Ottawa" to listOf("اوتاوا", "渥太华"),
    "Calgary" to listOf("كالغاري", "卡尔加里"),
    "Edmonton" to listOf("ادمونتون", "埃德蒙顿"),
    "Winnipeg" to listOf("وينيبيغ", "温尼伯"),
    "Halifax" to listOf("هاليفاكس", "哈利法克斯"),
    "Hamilton" to listOf("هاميلتون", "汉密尔顿"),
    "Quebec City" to listOf("ville de quebec", "ciudad de quebec", "مدينه كيبيك", "魁北克市"),
)

// City names that are also everyday words would send people to the wrong place.
private val ambiguousCities = setOf("hope", "nelson", "duncan")

private val regionExtras = mapOf(
    "BC" to listOf("卑诗", "不列颠哥伦比亚"),
    "ON" to listOf("安省"),
)

/** A topic with its folded words, built once so each question is quick. */
private class IndexedTopic(val topic: HelperTopic, val curated: Boolean) {
    private val title = HelperMatching.normalize(topic.title)
    private val summary = HelperMatching.normalize(topic.summary)
    val titleTokens = HelperMatching.tokens(title)
    val summaryTokens = HelperMatching.tokens(summary)
    val stepTokens = HelperMatching.tokens(HelperMatching.normalize(topic.steps.joinToString(" ")))
    val mainConcepts = HelperConcept.of(title) + listOfNotNull(HelperConcept.forPage(topic.page))
    val otherConcepts = HelperConcept.of(summary)

    /** Higher when more of the question is about this topic. */
    fun score(tokens: Set<String>, concepts: Set<HelperConcept>): Double {
        var total = 0.0
        concepts.forEach {
            total += when (it) {
                in mainConcepts -> 4.0
                in otherConcepts -> 1.5
                else -> 0.0
            }
        }
        tokens.forEach { token ->
            total += when {
                titleTokens.any { HelperMatching.similar(token, it) } -> 3.0
                summaryTokens.any { HelperMatching.similar(token, it) } -> 1.5
                stepTokens.any { HelperMatching.similar(token, it) } -> 0.75
                else -> 0.0
            }
        }
        // A curated entry holds a fuller answer than a navigation topic about the same thing.
        return if (curated && total > 0.0) total + 0.5 else total
    }
}

/**
 * Finds the best answer for a question.
 *
 * @param topics Places in the app, supplied by the screen.
 * @param hotlines Bundled support lines; the only source of phone numbers.
 * @param curated Written answers for this account role.
 * @param region Saved province code or name, when known.
 * @param texts Translated sentences.
 */
internal class HelperEngine(
    topics: List<HelperTopic>,
    private val hotlines: List<HelperHotline>,
    curated: List<HelperTopic>,
    region: String? = null,
    private val texts: HelperTexts,
) {
    private val index = curated.map { IndexedTopic(it, true) } + topics.map { IndexedTopic(it, false) }
    private val regionTerms: List<Pair<String, String>> = CanadianRegion.entries.flatMap { entry ->
        // Two letter codes are ordinary words ("on"), so they are only read when typed in capitals.
        val names = entry.aliases.filter { it.length > 2 }
        (names + names.filter { it.endsWith("省") }.map { it.dropLast(1) } + regionExtras[entry.code].orEmpty())
            .map { HelperMatching.normalize(it) to entry.code }
    }.sortedByDescending { it.first.length }

    private val cityTerms: List<Pair<String, HelperHotline>> = hotlines.filter { it.city.isNotBlank() }
        .distinctBy { it.city }
        .flatMap { line -> (listOf(line.city) + cityAliases[line.city].orEmpty()).map { HelperMatching.normalize(it) to line } }
        .filter { it.first !in ambiguousCities }
        .sortedByDescending { it.first.length }

    // Declared after the term lists it reads. A blank or unrecognised province means no region.
    private val homeRegion: String? = region?.trim()?.let { value ->
        CanadianRegion.entries.firstOrNull { it.code.equals(value, ignoreCase = true) }?.code ?: mentionedRegion(value)
    }

    /**
     * Answers one question.
     *
     * @param question What the person typed, in any supported language.
     */
    fun answer(question: String): HelperAnswer {
        val folded = HelperMatching.normalize(question)
        val urgent = HelperSafety.isUrgent(question)
        val city = cityTerms.firstOrNull { HelperMatching.contains(folded, it.first) }?.second
        val region = city?.region ?: mentionedRegion(question) ?: homeRegion
        val concepts = HelperConcept.of(folded, typos = true)
        val hotlinePages = index.filter { it.topic.page == "Hotlines" }.sortedBy { it.curated }.map { it.topic }.take(1)
        if (urgent) {
            return HelperAnswer(texts.urgent, urgentLines(question, region, city?.city), hotlinePages, urgent = true)
        }

        val kind = when {
            HelperConcept.SHELTER in concepts -> HotlineResourceKind.Shelter
            HelperConcept.LEGAL in concepts -> HotlineResourceKind.LegalAid
            HelperConcept.COUNSEL in concepts -> HotlineResourceKind.Counseling
            else -> null
        }
        val ranked = rank(folded, concepts)
        val namedPlace = city != null || mentionedRegion(question) != null
        val wantsLines = kind != null || HelperConcept.HOTLINE in concepts || (namedPlace && ranked.isEmpty()) ||
            HelperSafety.isAboutSexualHarm(question)
        if (wantsLines) {
            val lines = supportLines(question, region, city?.city, kind)
            val pages = (hotlinePages + ranked.map { it.topic }).distinctBy { it.page ?: it.id }.take(MAX_PAGES)
            if (lines.isNotEmpty()) return HelperAnswer(texts.hotlineIntro, lines, pages)
        }

        val best = ranked.firstOrNull()
            ?: return HelperAnswer(texts.unknown, supportLines(question, region, city?.city, null).take(1), confident = false)
        val pages = ranked.map { it.topic }.filter { it.page != null }.distinctBy { it.page }.take(MAX_PAGES)
        return HelperAnswer(describe(best.topic), pages = pages)
    }

    /**
     * Supplies matching app information for an on-device model, without any phone numbers.
     *
     * @param question What the person typed.
     * @param maxCharacters Longest text to return.
     */
    fun facts(question: String, maxCharacters: Int): String {
        if (maxCharacters <= 0) return ""
        val folded = HelperMatching.normalize(question)
        val result = StringBuilder()
        for (entry in rank(folded, HelperConcept.of(folded, typos = true)).take(MAX_PAGES)) {
            val block = "${entry.topic.title}: ${describe(entry.topic)}"
            val separator = if (result.isEmpty()) "" else "\n\n"
            if (result.length + separator.length + block.length > maxCharacters) {
                if (result.isEmpty()) result.append(block.take(maxCharacters))
                break
            }
            result.append(separator).append(block)
        }
        return result.toString()
    }

    /** The place in the app with this id, when this account has it. */
    fun topic(id: String): HelperTopic? = index.firstOrNull { it.topic.id == id }?.topic

    /** Up to two support lines for someone who needs a person, whatever words they used. */
    fun supportFor(question: String): List<HelperHotline> =
        supportLines(question, mentionedRegion(question) ?: homeRegion, null, null).take(2)

    /** Topics that match well enough, best first. Weak matches far behind the leader are dropped. */
    private fun rank(folded: String, concepts: Set<HelperConcept>): List<IndexedTopic> {
        val tokens = HelperMatching.tokens(folded)
        val scored = index.map { it to it.score(tokens, concepts) }.filter { it.second >= MIN_SCORE }
            .sortedByDescending { it.second }
        val top = scored.firstOrNull()?.second ?: return emptyList()
        return scored.filter { it.second >= top / 2 }.map { it.first }
    }

    /** The summary followed by numbered steps. */
    private fun describe(topic: HelperTopic): String =
        (listOf(topic.summary) + topic.steps.mapIndexed { number, step -> "${number + 1}. $step" })
            .filter(String::isNotBlank).joinToString("\n")

    /** Province named in the text, by full name in any language or a capitalised code. */
    private fun mentionedRegion(text: String): String? {
        val folded = HelperMatching.normalize(text)
        regionTerms.firstOrNull { HelperMatching.contains(folded, it.first) }?.let { return it.second }
        return CanadianRegion.entries.firstOrNull { Regex("(?<![\\p{L}])${it.code}(?![\\p{L}])").containsMatchIn(text) && it.code != "ON" }?.code
    }

    /** Lines for someone who may be in danger: round-the-clock crisis lines always come first. */
    private fun urgentLines(question: String, region: String?, city: String?): List<HelperHotline> {
        val selfHarm = HelperSafety.isAboutSelfHarm(question)
        val local = hotlines.filter {
            it.region == region && (it.kind == null || it.kind == HotlineResourceKind.Hotline || it.kind == HotlineResourceKind.CrisisService)
        }
        val national = hotlines.filter { isSuicideLine(it) }.take(1)
        val pool = (local + national).distinctBy { digits(it.phone) }
        val sorted = sort(pool, question, city)
        // Suicide lines lead for thoughts of self harm; abuse lines lead otherwise.
        val ordered = if (selfHarm) sorted.sortedByDescending { isSuicideLine(it) } else sorted
        val chosen = ordered.take(MAX_HOTLINES)
        val lifeline = ordered.firstOrNull { isSuicideLine(it) }
        return if (selfHarm && lifeline != null && lifeline !in chosen) listOf(lifeline) + chosen.dropLast(1) else chosen
    }

    /** Lines of the asked kind for the region, or general ones when the region is unknown. */
    private fun supportLines(question: String, region: String?, city: String?, kind: HotlineResourceKind?): List<HelperHotline> {
        val matching = hotlines.filter {
            it.region == region && (if (kind == null) it.kind != HotlineResourceKind.LegalAid &&
                it.kind != HotlineResourceKind.Counseling && it.kind != HotlineResourceKind.Shelter else it.kind == kind)
        }
        val pool = matching.ifEmpty { hotlines.filter { isSuicideLine(it) }.take(1) }
        return sort(pool.distinctBy { digits(it.phone) + it.name }, question, city).take(MAX_HOTLINES)
    }

    /** Orders by city, crisis availability, and how closely the line fits the question. */
    private fun sort(lines: List<HelperHotline>, question: String, city: String?): List<HelperHotline> {
        val sexual = HelperSafety.isAboutSexualHarm(question)
        return lines.sortedWith(
            compareByDescending<HelperHotline> { it.crisis }
                .thenByDescending { city != null && it.city == city }
                .thenByDescending { line ->
                    val about = HelperMatching.normalize("${line.name} ${line.detail}")
                    var fit = 0
                    if (sexual && "sexual" in about) fit += 8
                    if (listOf("abuse", "violence", "conjugale").any { it in about }) fit += 4
                    // Lines for one group should not be offered first to everyone.
                    if (!sexual && "sexual" in about) fit -= 2
                    if (listOf("senior", "youth", "kids", "2slgbtq", "indigenous").any { it in about }) fit -= 3
                    fit
                }
                .thenBy { it.name }
        )
    }

    /** The national suicide crisis number, recognised from the directory itself. */
    private fun isSuicideLine(line: HelperHotline) = digits(line.phone) == "988"

    /** Digits only, for comparing numbers. */
    private fun digits(phone: String) = phone.filter(Char::isDigit)
}
