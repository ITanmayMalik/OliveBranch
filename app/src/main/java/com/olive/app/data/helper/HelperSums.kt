// Exact answers that need no model: sums, percentages, unit conversions, dates and the time.
package com.olive.app.data.helper

import com.olive.app.R
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.Normalizer
import java.text.NumberFormat
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** A sentence and the exact values that go into it. */
internal data class HelperSum(val text: Int, val values: List<String>)

/**
 * Works things out on the phone. Anything unclear gives null rather than a guess.
 *
 * @param locale Language of the numbers and dates shown.
 * @param now The time on this phone.
 */
internal class HelperSums(private val locale: Locale, private val now: () -> LocalDateTime) {
    fun answer(question: String): HelperSum? {
        if (question.length > 200) return null
        val text = fold(question)
        return convert(text) ?: calculate(text) ?: time(text) ?: date(text)
    }

    private fun show(value: BigDecimal, digits: Int): String = NumberFormat.getNumberInstance(locale).apply {
        maximumFractionDigits = digits
        roundingMode = RoundingMode.HALF_UP
    }.format(value)

    // Sums

    private fun number(raw: String): BigDecimal? {
        val value = raw.trim().replace(Regex("[ \\u00a0\\u202f']"), "").trimEnd('.', ',')
        val grouped = Regex("\\d{1,3}(,\\d{3})+(\\.\\d+)?")
        val dotted = Regex("\\d{1,3}(\\.\\d{3})+(,\\d+)?")
        val plain = when {
            grouped.matches(value) && !(locale.language in commaDecimals && value.count { it == ',' } == 1) -> value.replace(",", "")
            dotted.matches(value) && locale.language in commaDecimals -> value.replace(".", "").replace(',', '.')
            else -> value.replace(',', '.')
        }
        return plain.toBigDecimalOrNull()?.takeIf { it.precision() <= 15 }
    }

    private fun calculate(text: String): HelperSum? {
        percent.find(text)?.let { match ->
            if (!onlyQuestionWords(text.removeRange(match.range))) return@let
            // Chinese writes the whole first: "340的12%".
            val whole = number(match.groupValues[2].ifEmpty { match.groupValues[3] }) ?: return@let
            val part = number(match.groupValues[1].ifEmpty { match.groupValues[4] }) ?: return@let
            val result = whole.multiply(part).divide(HUNDRED, MathContext.DECIMAL64)
            return HelperSum(R.string.assist2_sum, listOf("${show(part, 6)}% × ${show(whole, 6)}", show(result, 6)))
        }
        var spelled = text
        spokenOperators.forEach { (words, sign) -> spelled = spelled.replace(words, " $sign ") }
        spelled = spelled.replace(Regex("(?<=\\d) ?[x×✕] ?(?=\\d)"), " * ").replace('÷', '/').replace('−', '-').replace('（', '(').replace('）', ')')
        val match = expression.findAll(spelled).maxByOrNull { it.value.length } ?: return null
        val sum = match.value.trim()
        if (!onlyQuestionWords(spelled.removeRange(match.range))) return null
        // Phone numbers, dates and scores such as 416-555-0100 or 24/12/2026 are not sums.
        if (Regex("\\d-\\d").containsMatchIn(sum) && !Regex("[+*/]").containsMatchIn(sum)) return null
        if (Regex("^\\d{1,4}/\\d{1,2}/\\d{1,4}$").matches(sum)) return null
        val result = Parser(sum).result() ?: return null
        val written = sum.replace(Regex(" *([+*/-]) *"), " $1 ").replace("*", "×").replace("/", "÷").trim()
        return HelperSum(R.string.assist2_sum, listOf(written, show(result, 6)))
    }

    private fun onlyQuestionWords(rest: String) =
        rest.split(Regex("[^\\p{L}]+")).filter(String::isNotEmpty).all { word -> word in sumWords || (isHan(word) && hanSumWords.matches(word)) }

    private fun isHan(word: String) = Character.UnicodeScript.of(word.codePointAt(0)) == Character.UnicodeScript.HAN

    /** Multiplication and division before addition, with brackets. Any leftover text makes it fail. */
    private inner class Parser(raw: String) {
        private val tokens = Regex("\\d[\\d.,]*|[+*/()-]").findAll(raw.replace(Regex("(?<=\\d) (?=\\d{3}(\\D|$))"), "")).map { it.value }.toList()
        private var at = 0

        fun result(): BigDecimal? = try {
            sum().takeIf { at == tokens.size && it.precision() - it.scale() <= 18 }
        } catch (_: ArithmeticException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

        private fun peek() = tokens.getOrNull(at)

        private fun sum(): BigDecimal {
            var left = product()
            while (peek() == "+" || peek() == "-") {
                val plus = tokens[at++] == "+"
                val right = product()
                left = if (plus) left.add(right, MathContext.DECIMAL64) else left.subtract(right, MathContext.DECIMAL64)
            }
            return left
        }

        private fun product(): BigDecimal {
            var left = value(0)
            while (peek() == "*" || peek() == "/") {
                val times = tokens[at++] == "*"
                val right = value(0)
                left = if (times) left.multiply(right, MathContext.DECIMAL64) else left.divide(right, MathContext.DECIMAL64)
            }
            return left
        }

        private fun value(depth: Int): BigDecimal {
            val token = peek()
            require(token != null && depth < 20)
            at++
            return when (token) {
                "-" -> value(depth + 1).negate()
                "(" -> sum().also { require(peek() == ")"); at++ }
                else -> requireNotNull(number(token.trimEnd('.', ',')))
            }
        }
    }

    // Units

    class Measure(val kind: String, val label: String, val factor: Double, names: String) {
        val names = names.split('|')
    }

    private fun convert(text: String): HelperSum? {
        // Longer names are tried first, so "km" is never read as "m".
        val found = mutableListOf<Pair<IntRange, Measure>>()
        measureNames.forEach { (pattern, measure) ->
            pattern.findAll(text).forEach { match ->
                if (found.none { it.first.first <= match.range.last && match.range.first <= it.first.last }) found += match.range to measure
            }
        }
        if (found.size != 2) return null
        val ordered = found.sortedBy { it.first.first }
        fun amountBefore(range: IntRange) = Regex("(-?\\d[\\d.,]*)\\s*(?:degrees?|degres?|grados?|°|درجه)?\\s*$").find(text.substring(0, range.first))
        val (fromIndex, amount) = ordered.indices.firstNotNullOfOrNull { index -> amountBefore(ordered[index].first)?.let { index to it } } ?: return null
        val from = ordered[fromIndex].second
        val to = ordered[1 - fromIndex].second
        if (from.kind != to.kind || from.label == to.label) return null
        val negative = amount.groupValues[1].startsWith('-')
        val size = number(amount.groupValues[1].removePrefix("-").trimEnd('.', ','))?.toDouble() ?: return null
        val value = if (negative) -size else size
        if (negative && from.kind != "heat") return null
        val result = when {
            from.kind != "heat" -> value * from.factor / to.factor
            from.label == "°C" -> value * 9 / 5 + 32
            else -> (value - 32) * 5 / 9
        }
        val digits = if (result != 0.0 && kotlin.math.abs(result) < 1) 4 else 2
        return HelperSum(
            R.string.assist2_sum,
            listOf("${show(value.toBigDecimal(), 6)} ${from.label}", "${show(result.toBigDecimal(), digits)} ${to.label}"),
        )
    }

    // Dates and time

    private fun time(text: String): HelperSum? =
        if (!asksTime.containsMatchIn(text)) null
        else HelperSum(R.string.assist2_time, listOf(now().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))))

    private fun written(date: LocalDate) = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale))

    private fun date(text: String): HelperSum? = try {
        val today = now().toLocalDate()
        val day = if (asksHowLong.containsMatchIn(text)) named(text, today) else null
        when {
            day != null -> {
                val days = ChronoUnit.DAYS.between(today, day)
                if (days >= 0) HelperSum(R.string.assist2_days_until, listOf(written(day), show(days.toBigDecimal(), 0)))
                else HelperSum(R.string.assist2_days_since, listOf(written(day), show((-days).toBigDecimal(), 0)))
            }
            !asksDate.containsMatchIn(text) -> null
            else -> shifted(text, today)?.let { HelperSum(R.string.assist2_date_is, listOf(written(it))) }
                ?: if (asksToday.containsMatchIn(text)) HelperSum(R.string.assist2_today, listOf(written(today))) else null
        }
    } catch (_: DateTimeException) {
        null
    } catch (_: ArithmeticException) {
        null
    }

    /** A day some time before or after today. */
    private fun shifted(text: String, today: LocalDate): LocalDate? {
        if (afterTomorrow.containsMatchIn(text)) return today.plusDays(2)
        if (beforeYesterday.containsMatchIn(text)) return today.minusDays(2)
        if (tomorrow.containsMatchIn(text)) return today.plusDays(1)
        if (yesterday.containsMatchIn(text)) return today.minusDays(1)
        val match = span.find(text) ?: return null
        val count = match.groupValues[1].toLongOrNull()?.takeIf { it <= 100_000 } ?: return null
        val signed = if (ago.containsMatchIn(text)) -count else count
        val unit = match.groupValues[2]
        return when {
            Regex("^(week|semaine|semana|اسبوع|اسابيع|周|个?星期)").containsMatchIn(unit) -> today.plusWeeks(signed)
            Regex("^(month|mois|mes|شهر|اشهر|个?月)").containsMatchIn(unit) -> today.plusMonths(signed)
            Regex("^(year|an|سنه|سنوات|年)").containsMatchIn(unit) -> today.plusYears(signed)
            else -> today.plusDays(signed)
        }
    }

    /** A date written out, or the next time a day and month come round when no year is given. */
    private fun named(text: String, today: LocalDate): LocalDate? {
        Regex("(?<!\\d)(\\d{4})[-/](\\d{1,2})[-/](\\d{1,2})(?!\\d)").find(text)?.let { match ->
            val (year, month, day) = match.destructured
            return LocalDate.of(year.toInt(), month.toInt(), day.toInt())
        }
        val chinese = Regex("(\\d{1,2})月(\\d{1,2})[日号]").find(text)
        val christmas = holiday.containsMatchIn(text)
        val year = Regex("(?<!\\d)(20\\d{2})(?!\\d)").find(text)?.value?.toInt()
        val (month, day) = when {
            christmas -> 12 to 25
            chinese != null -> chinese.groupValues[1].toInt() to chinese.groupValues[2].toInt()
            // The day has to stand next to the month, so "how long may I stay" is not read as a date.
            else -> monthNames.firstNotNullOfOrNull { (name, number) ->
                val written = Regex("(?<!\\d)(\\d{1,2})(?:st|nd|rd|th|er)? (?:of |de )?$name(?!\\p{L})|(?<!\\p{L})$name (?:the )?(\\d{1,2})(?!\\d)").find(text)
                written?.let { number to it.groupValues.drop(1).first(String::isNotEmpty).toInt() }
            } ?: return null
        }
        if (year != null) return LocalDate.of(year, month, day)
        val next = LocalDate.of(today.year, month, day)
        return if (next.isBefore(today)) LocalDate.of(today.year + 1, month, day) else next
    }

    private companion object {
        val HUNDRED: BigDecimal = BigDecimal(100)
        val commaDecimals = setOf("fr", "es")

        /** Folds case, accents and digits like [HelperMatching.normalize], but keeps the signs of a sum. */
        fun fold(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
            .let { Normalizer.normalize(it, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "") }
            .map { char ->
                when {
                    char.isDigit() -> '0' + Character.digit(char, 10)
                    char == 'ة' -> 'ه'
                    char == 'ى' -> 'ي'
                    char == '٪' -> '%'
                    char == '٫' -> '.'
                    char == '؟' || char == '？' -> '?'
                    else -> char
                }
            }.joinToString("").replace(Regex("\\s+"), " ").trim()

        const val NUMBER = "\\d[\\d.,]*"
        val percent = Regex(
            "($NUMBER) ?(?:%|percent|per cent|pour ?cent|por ciento|بالميه|بالمئه|في الميه) ?(?:tip |de pourboire |de propina )?(?:of|on|del|de|du|sur|sobre|من|×|\\*) ?[$€£¥]?($NUMBER)|" +
                "($NUMBER) ?(?:的|元的) ?($NUMBER) ?%"
        )
        val spokenOperators = listOf(
            Regex("\\bdivided by\\b|\\bdivise par\\b|\\bdividido (?:por|entre)\\b|مقسوم(?:ه|ا)? علي|تقسيم|除以") to "/",
            Regex("\\bmultiplied by\\b|\\btimes\\b|\\bfois\\b|\\bmultiplicado por\\b|(?<=\\d )por(?= \\d)|ضرب(?: في)?|乘以|乘") to "*",
            Regex("\\bplus\\b|\\bmas\\b|زايد|加上?") to "+",
            Regex("\\bminus\\b|\\bmoins\\b|\\bmenos\\b|ناقص|减去?") to "-",
        )
        val expression = Regex("[(\\-]*\\d[\\d.,]*(?:[ )]*[+*/-][ (\\-]*\\d[\\d.,]*)+[ )]*")
        val sumWords = (
            "what s is how much calculate compute work out the sum of equals equal to please can you tell me solve and a on answer dollar dollars bill tip " +
                "combien font fait calcule calculez quel est le resultat ca de c euros cuanto cuantos es son calcula el resultado da la " +
                "كم يساوي احسب احسبي ما هو ناتج حاصل"
            ).split(' ').toSet()
        val hanSumWords = Regex("(?:请问|请|帮我|计算|算|一下|等于|是|多少|几|的|结果|元|块|钱)+")

        private val measures = listOf(
            Measure("length", "km", 1000.0, "kilometers|kilometres|kilometer|kilometre|kilometros|kilometro|kms|km|كيلومترات|كيلومتر|كم|公里|千米"),
            Measure("length", "mi", 1609.344, "miles|mile|milles|mille|millas|milla|mi|اميال|ميل|英里"),
            Measure("length", "m", 1.0, "meters|metres|meter|metre|metros|metro|m|امتار|متر|米"),
            Measure("length", "ft", 0.3048, "feet|foot|ft|pieds|pied|pies|pie|اقدام|قدم|英尺"),
            Measure("length", "cm", 0.01, "centimeters|centimetres|centimeter|centimetre|centimetros|centimetro|cms|cm|سنتيمترات|سنتيمتر|سم|厘米"),
            Measure("length", "in", 0.0254, "inches|inch|pouces|pouce|pulgadas|pulgada|بوصات|بوصه|英寸"),
            Measure("weight", "kg", 1.0, "kilograms|kilogram|kilogrammes|kilogramme|kilogramos|kilogramo|kilos|kilo|kgs|kg|كيلوغرامات|كيلوغرام|كيلو|كغ|公斤|千克"),
            Measure("weight", "lb", 0.45359237, "pounds|pound|lbs|lb|livres|livre|libras|libra|ارطال|رطل|磅"),
            Measure("weight", "g", 0.001, "grams|gram|grammes|gramme|gramos|gramo|g|غرامات|غرام|克"),
            Measure("weight", "oz", 0.028349523125, "ounces|ounce|onces|once|onzas|onza|oz|اونصات|اونصه|盎司"),
            Measure("volume", "L", 1.0, "liters|litres|liter|litre|litros|litro|l|لترات|لتر|升"),
            Measure("volume", "mL", 0.001, "milliliters|millilitres|milliliter|millilitre|mililitros|mililitro|ml|مليلتر|毫升"),
            Measure("volume", "gal (US)", 3.785411784, "gallons|gallon|galones|galon|gal|غالونات|غالون|加仑"),
            Measure("heat", "°C", 1.0, "celsius|centigrade|centigrados|c|سيلسيوس|مئويه|ميويه|摄氏度|摄氏"),
            Measure("heat", "°F", 1.0, "fahrenheit|f|فهرنهايت|华氏度|华氏"),
        )
        // Also everyday words in some languages, so they only count beside a number or after "to".
        val shortNames = setOf("mi", "once", "pie", "c", "l", "m", "g", "f", "كم")

        val measureNames: List<Pair<Regex, Measure>> = measures.flatMap { measure -> measure.names.map { it to measure } }
            .sortedByDescending { it.first.length }
            .map { (name, measure) ->
                val pattern = when {
                    // Chinese words are not spaced, so only alphabets need edges.
                    name.first() > '\u2E80' -> name
                    // "in" is far more often a small word than an inch.
                    name == "in" -> "(?<=\\d ?)in(?!\\p{L})"
                    name in shortNames -> "(?<=(?:\\d|°|degrees|degres|grados|\\bto|\\bin|\\binto|\\ben|\\ba|الي) ?)(?<!\\p{L})$name(?!\\p{L})"
                    else -> "(?<!\\p{L})$name(?!\\p{L})"
                }
                Regex(pattern) to measure
            }

        val asksTime = Regex("\\bwhat time is it\\b|\\bwhat s the time\\b|\\bwhat('|’)s the time\\b|\\bwhat is the time\\b|\\bquelle heure (est il|est-il)\\b|\\bque hora es\\b|كم الساعه|الساعه كم|(现在)?几点了?\\??$")
        val asksDate = Regex(
            "\\b(what|which)\\b.{0,20}\\b(date|day)\\b|\\btoday(('|’)?s)? date\\b|\\bquel(le)?\\b.{0,20}\\b(date|jour)\\b|\\b(que|cual)\\b.{0,20}\\b(fecha|dia)\\b|" +
                "(ما|اي).{0,12}(تاريخ|يوم)|(几号|星期几|礼拜几|周几|哪天|什么日期|日期是)"
        )
        val asksToday = Regex("\\btoday\\b|\\bis it\\b|\\bthe date\\b|\\baujourd('|’)hui\\b|\\bla date\\b|\\bsommes(-| )nous\\b|\\bon est\\b|\\bhoy\\b|\\bes hoy\\b|اليوم|今天|现在|^几号")
        val afterTomorrow = Regex("\\bday after tomorrow\\b|\\bapres(-| )demain\\b|\\bpasado manana\\b|بعد غد|后天")
        val beforeYesterday = Regex("\\bday before yesterday\\b|\\bavant(-| )hier\\b|\\b(anteayer|antes de ayer)\\b|اول امس|前天")
        val tomorrow = Regex("\\btomorrow\\b|\\bdemain\\b|\\bmanana\\b|غدا|明天")
        val yesterday = Regex("\\byesterday\\b|\\bhier\\b|\\bayer\\b|امس|昨天")
        val span = Regex("(?<!\\d)(\\d{1,6}) ?(days?|weeks?|months?|years?|jours?|semaines?|mois|ans?|annees?|dias?|semanas?|mes(?:es)?|anos?|يوما?|ايام|اسبوعا?|اسابيع|شهرا?|اشهر|سنه|سنوات|天|个?星期|周|个?月|年)")
        val ago = Regex("\\bago\\b|\\bbefore\\b|\\bil y a\\b|\\bhace\\b|\\bantes\\b|قبل|منذ|前")
        val asksHowLong = Regex(
            "\\bhow (many days|long)\\b|\\bdays (until|till|to|since|left)\\b|\\bcombien de jours\\b|\\bcuantos dias\\b|كم (يوم|يوما|من الايام)|(多少天|几天)"
        )
        val holiday = Regex("\\bchristmas\\b(?! eve)|\\bnoel\\b|\\bnavidad\\b|圣诞节")
        val monthNames: List<Pair<String, Int>> = listOf("en", "fr", "es", "ar").flatMap { tag ->
            Month.entries.map { fold(it.getDisplayName(TextStyle.FULL, Locale.forLanguageTag(tag))) to it.value }
        }.distinctBy { it.first }.filter { it.first.length >= 3 }.sortedByDescending { it.first.length }
    }
}
