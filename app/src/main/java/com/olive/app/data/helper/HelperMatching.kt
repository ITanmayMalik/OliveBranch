// Offline text matching for the private helper: script folding, tokens, and typo tolerance.
package com.olive.app.data.helper

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/** Pure functions, so questions are compared in memory and never logged or stored. */
internal object HelperMatching {
    private val marks = Regex("\\p{M}+")
    private val separators = Regex("[^\\p{L}\\p{N}]+")
    private val hanGap = Regex("(?<=\\p{IsHan}) +(?=\\p{IsHan})")
    private val scriptRun = Regex("\\p{IsHan}+|[^\\p{IsHan} ]+")

    // Words too common to say anything about what was asked, written already folded.
    private val stopWords = (
        "a an and are am at be can do does for from how i in is it m me my of on or s t the this to what where with you your " +
            "want need please find get there have has " +
            "au aux ce comment de des du elle en est et il je la le les ma mes mon ou pour que qui sur tu un une vous veux " +
            "como con de del donde el en es la las lo los me mi mis para por que se un una y yo quiero puedo necesito " +
            "في من الي علي عن ما هو هي كيف اين انا هل ان اريد يمكن مع او"
        ).split(' ').toSet()

    private val chineseStopPairs = setOf(
        "怎么", "如何", "什么", "我想", "可以", "哪里", "这个", "一下", "一个", "我的", "么办", "想要", "请问",
    )

    /**
     * Folds case, accents, Arabic letter variants and full width forms so both sides compare alike.
     *
     * @param value Raw text in any supported language.
     */
    fun normalize(value: String): String {
        val folded = Normalizer.normalize(value, Normalizer.Form.NFKD).replace(marks, "").lowercase(Locale.ROOT)
        val mapped = buildString(folded.length) {
            for (char in folded) {
                when (char) {
                    'ة' -> append('ه')
                    'ى' -> append('ي')
                    'ـ' -> Unit
                    in '٠'..'٩' -> append('0' + (char - '٠'))
                    in '۰'..'۹' -> append('0' + (char - '۰'))
                    else -> append(char)
                }
            }
        }
        return mapped.replace(separators, " ").trim().replace(hanGap, "")
    }

    /**
     * Splits folded text into comparable words. Chinese has no spaces, so it becomes overlapping pairs.
     *
     * @param normalized Text already passed through [normalize].
     */
    fun tokens(normalized: String): Set<String> {
        val result = LinkedHashSet<String>()
        scriptRun.findAll(normalized).forEach { match ->
            val run = match.value
            when {
                isHan(run) -> if (run.length == 1) result += run else run.windowed(2).forEach {
                    if (it !in chineseStopPairs) result += it
                }
                run !in stopWords -> result += stem(run)
            }
        }
        return result
    }

    /** Removes Arabic article prefixes and simple plurals. */
    private fun stem(word: String): String {
        if (isArabic(word)) {
            val prefix = listOf("وال", "بال", "لل", "ال").firstOrNull { word.startsWith(it) && word.length > it.length + 1 }
            return if (prefix == null) word else word.substring(prefix.length)
        }
        return if (word.length > 3 && word.endsWith('s') && !word.endsWith("ss")) word.dropLast(1) else word
    }

    /**
     * Whether a folded phrase appears in folded text. Latin phrases must match whole words.
     *
     * @param text Folded text to search.
     * @param term Folded phrase.
     */
    fun contains(text: String, term: String): Boolean {
        if (term.isEmpty()) return false
        // Arabic attaches prefixes to words and Chinese has no spaces.
        if (isHan(term) || isArabic(term)) return term in text
        val padded = " $text "
        return " $term " in padded || " ${term}s " in padded
    }

    /**
     * Whether two words are the same apart from a small typing mistake.
     *
     * @param a First folded word.
     * @param b Second folded word.
     */
    fun similar(a: String, b: String): Boolean {
        if (a == b) return true
        val shorter = min(a.length, b.length)
        if (shorter < 5 || isHan(a) || isHan(b)) return false
        val allowed = if (shorter >= 8) 2 else 1
        return abs(a.length - b.length) <= allowed && distance(a, b) <= allowed
    }

    /** Edit distance counting a swap of neighbouring letters as one mistake. */
    private fun distance(a: String, b: String): Int {
        val rows = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) rows[i][0] = i
        for (j in 0..b.length) rows[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var best = min(min(rows[i - 1][j] + 1, rows[i][j - 1] + 1), rows[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    best = min(best, rows[i - 2][j - 2] + 1)
                }
                rows[i][j] = best
            }
        }
        return rows[a.length][b.length]
    }

    /** True when the text starts with a Chinese character. */
    private fun isHan(value: String) =
        value.isNotEmpty() && Character.UnicodeScript.of(value.codePointAt(0)) == Character.UnicodeScript.HAN

    /** True when the text starts with an Arabic letter. */
    private fun isArabic(value: String) =
        value.isNotEmpty() && Character.UnicodeScript.of(value.codePointAt(0)) == Character.UnicodeScript.ARABIC
}
