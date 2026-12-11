package com.voicetwin.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NumberWordsTest {
    @Test fun hi_zero() = assertEquals("शून्य", NumberWords.hi(0))
    @Test fun hi_units() = assertEquals(listOf("एक", "सात", "नौ"), listOf(1L, 7L, 9L).map(NumberWords::hi))
    @Test fun hi_teens() = assertEquals(listOf("ग्यारह", "पंद्रह", "उन्नीस"), listOf(11L, 15L, 19L).map(NumberWords::hi))
    @Test fun hi_irregularTwenties() = assertEquals(listOf("इक्कीस", "पच्चीस", "उनतीस"), listOf(21L, 25L, 29L).map(NumberWords::hi))
    @Test fun hi_irregularHigh() = assertEquals(listOf("पैंतीस", "उनचास", "निन्यानवे"), listOf(35L, 49L, 99L).map(NumberWords::hi))
    @Test fun hi_hundreds() = assertEquals(listOf("एक सौ", "एक सौ पाँच", "नौ सौ निन्यानवे"), listOf(100L, 105L, 999L).map(NumberWords::hi))
    @Test fun hi_thousands() = assertEquals(listOf("एक हज़ार", "एक हज़ार पाँच सौ", "बारह हज़ार"), listOf(1000L, 1500L, 12000L).map(NumberWords::hi))
    @Test fun hi_lakh() = assertEquals(listOf("एक लाख", "एक लाख पचास हज़ार"), listOf(100000L, 150000L).map(NumberWords::hi))
    @Test fun hi_crore() = assertEquals("एक करोड़", NumberWords.hi(10_000_000))
    @Test fun hi_large() = assertEquals("बारह करोड़ चौंतीस लाख छप्पन हज़ार सात सौ नवासी", NumberWords.hi(123_456_789))
    @Test fun hi_thousandsOfCrore() = assertEquals("एक हज़ार करोड़", NumberWords.hi(10_000_000_000))
    @Test fun hi_year() = assertEquals("दो हज़ार छब्बीस", NumberWords.hi(2026))
    @Test fun hi_tableIsComplete() {
        for (n in 0L..99L) assert(NumberWords.hi(n).isNotBlank()) { "missing $n" }
        assertEquals(100, (0L..99L).map(NumberWords::hi).toSet().size)
    }

    @Test fun en_zero() = assertEquals("zero", NumberWords.en(0))
    @Test fun en_teens() = assertEquals(listOf("thirteen", "nineteen"), listOf(13L, 19L).map(NumberWords::en))
    @Test fun en_tens() = assertEquals(listOf("twenty one", "forty", "ninety nine"), listOf(21L, 40L, 99L).map(NumberWords::en))
    @Test fun en_hundreds() = assertEquals(listOf("one hundred", "one hundred one", "nine hundred ninety"), listOf(100L, 101L, 990L).map(NumberWords::en))
    @Test fun en_thousands() = assertEquals("one thousand five hundred", NumberWords.en(1500))
    @Test fun en_million() = assertEquals("one million", NumberWords.en(1_000_000))
    @Test fun en_large() = assertEquals(
        "one hundred twenty three million four hundred fifty six thousand seven hundred eighty nine",
        NumberWords.en(123_456_789),
    )
    @Test fun en_billion() = assertEquals("two billion five", NumberWords.en(2_000_000_005))

    @Test fun ordinals() = assertEquals(
        listOf("first", "second", "third", "twelfth", "twenty first", "thirtieth", "thirty first"),
        listOf(1, 2, 3, 12, 21, 30, 31).map(NumberWords::enOrdinal),
    )

    @Test fun years() = assertEquals(
        listOf("twenty twenty six", "two thousand five", "two thousand", "nineteen ninety nine", "nineteen hundred", "nineteen oh five", "twenty ten"),
        listOf(2026, 2005, 2000, 1999, 1900, 1905, 2010).map(NumberWords::enYear),
    )

    @Test fun digits() {
        assertEquals("दो शून्य दो छह", NumberWords.hiDigits("2026"))
        assertEquals("one two three", NumberWords.enDigits("123"))
    }

    @Test fun beyondRange_readsDigits() {
        assertEquals("one two three four five six seven eight nine zero one two three", NumberWords.enNumber("1234567890123"))
        assertEquals("one hundred", NumberWords.enNumber("100"))
        assertEquals("एक सौ", NumberWords.hiNumber("100"))
    }
}

class NumberParseTest {
    @Test fun plain() = assertEquals(150000L, NumberParse.parse("150000"))
    @Test fun indianAndInternationalGrouping() {
        assertEquals(150000L, NumberParse.parse("1,50,000"))
        assertEquals(150000L, NumberParse.parse("150,000"))
        assertEquals(12345678L, NumberParse.parse("1,23,45,678"))
        assertEquals(12345678L, NumberParse.parse("12,345,678"))
    }
    @Test fun badGrouping_isNull() {
        assertNull(NumberParse.parse("12,34"))
        assertNull(NumberParse.parse("1,2345"))
    }
    @Test fun leadingZeros() = assertEquals(7L, NumberParse.parse("007"))
    @Test fun empty_isNull() = assertNull(NumberParse.parse(""))
    @Test fun nonDigits_isNull() = assertNull(NumberParse.parse("12a"))
}
