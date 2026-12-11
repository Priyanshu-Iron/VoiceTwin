package com.voicetwin.text

import org.junit.Assert.assertEquals
import org.junit.Test

class EnglishNormalizerTest {
    private fun n(s: String) = EnglishNormalizer.normalize(s)

    @Test fun rupeeSign() = assertEquals("one thousand five hundred rupees", n("₹1,500"))
    @Test fun oneRupee() = assertEquals("one rupee", n("₹1"))
    @Test fun rsAbbrev() = assertEquals("pay two hundred rupees", n("pay Rs. 200"))
    @Test fun paise() = assertEquals("ten rupees fifty paise", n("₹10.50"))
    @Test fun dollars() = assertEquals("five dollars", n("$5"))
    @Test fun currencyGlued() = assertEquals("five hundred rupees only", n("₹500only"))
    @Test fun date() = assertEquals("the tenth of December, twenty twenty six", n("10/12/2026"))
    @Test fun dateDashes() = assertEquals("the first of January, twenty twenty five", n("1-1-2025"))
    @Test fun timeHalf() = assertEquals("meet at seven thirty", n("meet at 7:30"))
    @Test fun timeOh() = assertEquals("seven oh five", n("7:05"))
    @Test fun timeOClock() = assertEquals("seven o'clock", n("7:00"))
    @Test fun time24h() = assertEquals("eighteen forty five", n("18:45"))
    @Test fun percent() = assertEquals("fifty percent", n("50%"))
    @Test fun percentDecimal() = assertEquals("twelve point five percent", n("12.5%"))
    @Test fun decimal() = assertEquals("three point one four", n("3.14"))
    @Test fun grouped() = assertEquals("one hundred fifty thousand", n("150,000"))
    @Test fun ordinal() = assertEquals("the twenty first floor", n("the 21st floor"))
    @Test fun negative() = assertEquals("minus five degrees", n("-5 degrees"))
    @Test fun mister() = assertEquals("Mister Rao", n("Mr. Rao"))
    @Test fun doctor() = assertEquals("Doctor Rao", n("Dr. Rao"))
    @Test fun eg() = assertEquals("for example this", n("e.g. this"))
    @Test fun etc() = assertEquals("apples, pears etcetera", n("apples, pears etc."))
    @Test fun url() = assertEquals("visit link now", n("visit https://example.com/a?b=1 now"))
    @Test fun bareDomain() = assertEquals("visit link now", n("visit example.com now"))
    @Test fun passthrough() = assertEquals("Hello there!", n("Hello   there!"))
    @Test fun bigNumberDigits() = assertEquals("one two three four five six seven eight nine zero one two three", n("1234567890123"))
}
