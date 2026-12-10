package com.voicetwin.text

/** Rewrites numbers, symbols and abbreviations in one sentence as words of the target language. */
interface TextNormalizer {
    fun normalize(sentence: String): String
}

/** Shared ordered regex passes; each language supplies the words. */
abstract class RegexNormalizer : TextNormalizer {
    protected abstract val link: String
    protected abstract fun currency(amount: Long, paise: Int, symbol: String): String
    protected abstract fun date(d: Int, m: Int, y: Int): String
    protected abstract fun time(h: Int, m: Int): String
    protected abstract fun number(digits: String): String
    protected abstract fun decimal(intPart: String, frac: String): String
    protected abstract val percentWord: String
    protected abstract val minusWord: String
    protected abstract val abbreviations: List<Pair<Regex, String>>
    protected open fun ordinals(s: String): String = s

    override fun normalize(sentence: String): String {
        var s = sentence
        s = EMAIL.replace(s, " $link ")
        s = URL.replace(s, " $link ")
        s = CURRENCY.replace(s) { m ->
            val amount = NumberParse.parse(m.groupValues[2]) ?: return@replace m.value
            val paise = m.groupValues[3].takeIf { it.isNotEmpty() }?.padEnd(2, '0')?.toInt() ?: 0
            " ${currency(amount, paise, m.groupValues[1])} "
        }
        s = DATE.replace(s) { m ->
            val (d, mo, y) = m.destructured
            val di = d.toInt(); val mi = mo.toInt()
            if (di in 1..31 && mi in 1..12) " ${date(di, mi, y.toInt())} " else m.value
        }
        s = TIME.replace(s) { m ->
            val h = m.groupValues[1].toInt(); val mi = m.groupValues[2].toInt()
            if (h in 0..23 && mi in 0..59) " ${time(h, mi)} " else m.value
        }
        s = PERCENT.replace(s) { m -> " ${numberOrDecimal(m.groupValues[1])} $percentWord " }
        s = ordinals(s)
        s = NEGATIVE.replace(s) { "$minusWord " }
        s = DECIMAL.replace(s) { m -> " ${decimal(m.groupValues[1], m.groupValues[2])} " }
        s = INTEGER.replace(s) { m -> " ${number(m.value.replace(",", "").trimStart('0').ifEmpty { "0" })} " }
        for ((re, word) in abbreviations) s = re.replace(s, word)
        s = WS.replace(s, " ").trim()
        return SPACE_BEFORE_PUNCT.replace(s, "$1")
    }

    private fun numberOrDecimal(v: String): String =
        if ('.' in v) decimal(v.substringBefore('.'), v.substringAfter('.')) else number(v)

    companion object {
        private val URL = Regex("""(?i)\b(?:https?://\S+|www\.\S+|[a-z0-9-]+(?:\.[a-z0-9-]+)*\.(?:com|in|org|net|io|co|edu|gov|ai|app|dev)(?:/\S*)?)""")
        private val EMAIL = Regex("""[\w.+-]+@[\w-]+(?:\.[\w-]+)+""")
        private val CURRENCY = Regex("""(₹|\$|\bRs\.?|\bINR)\s?(\d[\d,]*)(?:\.(\d{1,2}))?(?!\d)""")
        private val DATE = Regex("""(?<!\d)(\d{1,2})[/-](\d{1,2})[/-](\d{4})(?!\d)""")
        private val TIME = Regex("""(?<![\d:])(\d{1,2}):(\d{2})(?![\d:])""")
        private val PERCENT = Regex("""(?<![\d.])(\d+(?:\.\d+)?)\s?%""")
        private val NEGATIVE = Regex("""(?<=^|\s)-(?=\d)""")
        private val DECIMAL = Regex("""(?<![\d.,])(\d+)\.(\d+)(?![\d.])""")
        private val INTEGER = Regex("""(?<![\d,])\d{1,3}(?:,\d{2,3})+(?![\d,])|\d+""")
        private val WS = Regex("""\s+""")
        private val SPACE_BEFORE_PUNCT = Regex("""\s+([।॥.,!?;:])""")
    }
}

object HindiNormalizer : RegexNormalizer() {
    private val MONTHS = "जनवरी फ़रवरी मार्च अप्रैल मई जून जुलाई अगस्त सितंबर अक्टूबर नवंबर दिसंबर".split(' ')

    override val link = "लिंक"
    override val percentWord = "प्रतिशत"
    override val minusWord = "माइनस"
    override val abbreviations = listOf(
        Regex("""डॉ\.""") to "डॉक्टर",
        Regex("""श्री\.""") to "श्री",
        Regex("""श्रीमती\.""") to "श्रीमती",
    )

    override fun currency(amount: Long, paise: Int, symbol: String): String {
        val unit = if (symbol == "$") "डॉलर" else "रुपये"
        val sub = if (symbol == "$") "सेंट" else "पैसे"
        return buildString {
            append("${NumberWords.hi(amount)} $unit")
            if (paise > 0) append(" ${NumberWords.hi(paise.toLong())} $sub")
        }
    }

    override fun date(d: Int, m: Int, y: Int) = "${NumberWords.hi(d.toLong())} ${MONTHS[m - 1]} ${NumberWords.hi(y.toLong())}"

    override fun time(h: Int, m: Int) =
        if (m == 0) "${NumberWords.hi(h.toLong())} बजे" else "${NumberWords.hi(h.toLong())} बजकर ${NumberWords.hi(m.toLong())} मिनट"

    override fun number(digits: String) = NumberWords.hiNumber(digits)
    override fun decimal(intPart: String, frac: String) = "${NumberWords.hiNumber(intPart)} दशमलव ${NumberWords.hiDigits(frac)}"
}

object EnglishNormalizer : RegexNormalizer() {
    private val MONTHS = "January February March April May June July August September October November December".split(' ')
    private val ORDINAL = Regex("""(?<!\d)(\d{1,3})(st|nd|rd|th)\b""")

    override val link = "link"
    override val percentWord = "percent"
    override val minusWord = "minus"
    override val abbreviations = listOf(
        Regex("""\bMr\.""") to "Mister",
        Regex("""\bMrs\.""") to "Missus",
        Regex("""\bMs\.""") to "Miss",
        Regex("""\bDr\.""") to "Doctor",
        Regex("""\bSt\.""") to "Saint",
        Regex("""\bvs\.""") to "versus",
        Regex("""\be\.g\.""") to "for example",
        Regex("""\bi\.e\.""") to "that is",
        Regex("""\betc\.""") to "etcetera",
    )

    override fun currency(amount: Long, paise: Int, symbol: String): String {
        val dollar = symbol == "$"
        val unit = when {
            dollar -> if (amount == 1L) "dollar" else "dollars"
            else -> if (amount == 1L) "rupee" else "rupees"
        }
        return buildString {
            append("${NumberWords.en(amount)} $unit")
            if (paise > 0) append(" ${NumberWords.en(paise.toLong())} ${if (dollar) "cents" else "paise"}")
        }
    }

    override fun date(d: Int, m: Int, y: Int) = "the ${NumberWords.enOrdinal(d)} of ${MONTHS[m - 1]}, ${NumberWords.enYear(y)}"

    override fun time(h: Int, m: Int) = when {
        m == 0 -> "${NumberWords.en(h.toLong())} o'clock"
        m < 10 -> "${NumberWords.en(h.toLong())} oh ${NumberWords.en(m.toLong())}"
        else -> "${NumberWords.en(h.toLong())} ${NumberWords.en(m.toLong())}"
    }

    override fun number(digits: String) = NumberWords.enNumber(digits)
    override fun decimal(intPart: String, frac: String) = "${NumberWords.enNumber(intPart)} point ${NumberWords.enDigits(frac)}"

    override fun ordinals(s: String) = ORDINAL.replace(s) { m ->
        val n = m.groupValues[1].toInt()
        if (n >= 1) NumberWords.enOrdinal(n) else m.value
    }
}
