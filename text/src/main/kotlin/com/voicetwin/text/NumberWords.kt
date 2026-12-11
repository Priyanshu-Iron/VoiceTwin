package com.voicetwin.text

/** Cardinal numbers as words: Hindi (Indian system: सौ, हज़ार, लाख, करोड़) and English (international). */
object NumberWords {
    /** Largest value read as a number; longer digit strings are read digit by digit. */
    const val MAX = 999_999_999_999L

    private val HI_0_99 = (
        "शून्य एक दो तीन चार पाँच छह सात आठ नौ " +
            "दस ग्यारह बारह तेरह चौदह पंद्रह सोलह सत्रह अठारह उन्नीस " +
            "बीस इक्कीस बाईस तेईस चौबीस पच्चीस छब्बीस सत्ताईस अट्ठाईस उनतीस " +
            "तीस इकतीस बत्तीस तैंतीस चौंतीस पैंतीस छत्तीस सैंतीस अड़तीस उनतालीस " +
            "चालीस इकतालीस बयालीस तैंतालीस चवालीस पैंतालीस छियालीस सैंतालीस अड़तालीस उनचास " +
            "पचास इक्यावन बावन तिरपन चौवन पचपन छप्पन सत्तावन अट्ठावन उनसठ " +
            "साठ इकसठ बासठ तिरसठ चौंसठ पैंसठ छियासठ सड़सठ अड़सठ उनहत्तर " +
            "सत्तर इकहत्तर बहत्तर तिहत्तर चौहत्तर पचहत्तर छिहत्तर सतहत्तर अठहत्तर उन्यासी " +
            "अस्सी इक्यासी बयासी तिरासी चौरासी पचासी छियासी सत्तासी अट्ठासी नवासी " +
            "नब्बे इक्यानवे बानवे तिरानवे चौरानवे पचानवे छियानवे सत्तानवे अट्ठानवे निन्यानवे"
        ).split(' ')

    private val EN_0_19 = (
        "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen " +
            "fifteen sixteen seventeen eighteen nineteen"
        ).split(' ')
    private val EN_TENS = "_ _ twenty thirty forty fifty sixty seventy eighty ninety".split(' ')

    fun hi(n: Long): String {
        require(n in 0..MAX) { "out of range" }
        if (n < 100) return HI_0_99[n.toInt()]
        val parts = mutableListOf<String>()
        var r = n
        val crore = r / 10_000_000; r %= 10_000_000
        val lakh = r / 100_000; r %= 100_000
        val thousand = r / 1000; r %= 1000
        val hundred = r / 100; r %= 100
        if (crore > 0) parts += "${hi(crore)} करोड़"
        if (lakh > 0) parts += "${HI_0_99[lakh.toInt()]} लाख"
        if (thousand > 0) parts += "${HI_0_99[thousand.toInt()]} हज़ार"
        if (hundred > 0) parts += "${HI_0_99[hundred.toInt()]} सौ"
        if (r > 0) parts += HI_0_99[r.toInt()]
        return parts.joinToString(" ")
    }

    fun en(n: Long): String {
        require(n in 0..MAX) { "out of range" }
        if (n == 0L) return "zero"
        val parts = mutableListOf<String>()
        var r = n
        for ((scale, name) in listOf(1_000_000_000L to "billion", 1_000_000L to "million", 1000L to "thousand")) {
            val q = r / scale
            if (q > 0) parts += "${enBelow1000(q.toInt())} $name"
            r %= scale
        }
        if (r > 0) parts += enBelow1000(r.toInt())
        return parts.joinToString(" ")
    }

    private fun enBelow1000(n: Int): String {
        val parts = mutableListOf<String>()
        if (n >= 100) parts += "${EN_0_19[n / 100]} hundred"
        val r = n % 100
        when {
            r == 0 -> Unit
            r < 20 -> parts += EN_0_19[r]
            r % 10 == 0 -> parts += EN_TENS[r / 10]
            else -> parts += "${EN_TENS[r / 10]} ${EN_0_19[r % 10]}"
        }
        return parts.joinToString(" ")
    }

    fun hiDigits(s: String): String = s.filter(Char::isDigit).map { HI_0_99[it - '0'] }.joinToString(" ")
    fun enDigits(s: String): String = s.filter(Char::isDigit).map { EN_0_19[it - '0'] }.joinToString(" ")

    /** A digit string as a number when it fits [MAX], else digit by digit. */
    fun hiNumber(digits: String): String = digits.toLongOrNull()?.takeIf { digits.length <= 12 }?.let(::hi) ?: hiDigits(digits)
    fun enNumber(digits: String): String = digits.toLongOrNull()?.takeIf { digits.length <= 12 }?.let(::en) ?: enDigits(digits)

    private val ORD_IRREGULAR = mapOf(
        "one" to "first", "two" to "second", "three" to "third", "five" to "fifth", "eight" to "eighth",
        "nine" to "ninth", "twelve" to "twelfth",
    )

    fun enOrdinal(n: Int): String {
        require(n in 1..999) { "ordinal out of range" }
        val words = en(n.toLong()).split(' ').toMutableList()
        val last = words.last()
        words[words.lastIndex] = ORD_IRREGULAR[last] ?: when {
            last.endsWith("y") -> last.dropLast(1) + "ieth"
            else -> last + "th"
        }
        return words.joinToString(" ")
    }

    /** Years the way they are spoken: 2026 "twenty twenty six", 2005 "two thousand five", 1905 "nineteen oh five". */
    fun enYear(y: Int): String {
        if (y !in 1000..9999) return en(y.toLong())
        if (y in 2000..2009) return en(y.toLong())
        val hi = y / 100
        val lo = y % 100
        return when {
            lo == 0 -> "${en(hi.toLong())} hundred"
            lo < 10 -> "${en(hi.toLong())} oh ${en(lo.toLong())}"
            else -> "${en(hi.toLong())} ${en(lo.toLong())}"
        }
    }
}

/** Parses digit strings with optional Indian (1,50,000) or international (150,000) grouping. */
object NumberParse {
    private val PLAIN = Regex("""\d+""")
    private val INDIAN = Regex("""\d{1,2}(,\d{2})*,\d{3}""")
    private val INTERNATIONAL = Regex("""\d{1,3}(,\d{3})+""")

    fun parse(s: String): Long? {
        if (!(PLAIN.matches(s) || INDIAN.matches(s) || INTERNATIONAL.matches(s))) return null
        return s.replace(",", "").toLongOrNull()
    }
}
