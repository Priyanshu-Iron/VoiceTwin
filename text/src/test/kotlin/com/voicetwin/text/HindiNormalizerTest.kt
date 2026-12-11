package com.voicetwin.text

import org.junit.Assert.assertEquals
import org.junit.Test

class HindiNormalizerTest {
    private fun n(s: String) = HindiNormalizer.normalize(s)

    @Test fun rupeeSign() = assertEquals("एक हज़ार पाँच सौ रुपये", n("₹1,500"))
    @Test fun rsAbbrev() = assertEquals("दो सौ रुपये दीजिए", n("Rs. 200 दीजिए"))
    @Test fun inr() = assertEquals("दो सौ रुपये", n("INR 200"))
    @Test fun paise() = assertEquals("दस रुपये पचास पैसे", n("₹10.50"))
    @Test fun currencyGlued() = assertEquals("पाँच सौ रुपये का खाना", n("₹500का खाना"))
    @Test fun date() = assertEquals("दस दिसंबर दो हज़ार छब्बीस", n("10/12/2026"))
    @Test fun dateDashes() = assertEquals("एक जनवरी दो हज़ार पच्चीस", n("1-1-2025"))
    @Test fun dateInSentence() = assertEquals("पाँच अगस्त दो हज़ार छब्बीस को मिलेंगे।", n("5/8/2026 को मिलेंगे।"))
    @Test fun timeHalf() = assertEquals("सात बजकर तीस मिनट", n("7:30"))
    @Test fun timeOClock() = assertEquals("सात बजे", n("7:00"))
    @Test fun timeFive() = assertEquals("सात बजकर पाँच मिनट", n("7:05"))
    @Test fun time24h() = assertEquals("अठारह बजकर पैंतालीस मिनट", n("18:45"))
    @Test fun percent() = assertEquals("पचास प्रतिशत", n("50%"))
    @Test fun decimal() = assertEquals("तीन दशमलव पाँच", n("3.5"))
    @Test fun decimalDigits() = assertEquals("दो दशमलव दो पाँच", n("2.25"))
    @Test fun groupedIndian() = assertEquals("एक लाख पचास हज़ार लोग", n("1,50,000 लोग"))
    @Test fun plainInteger() = assertEquals("मेरे पास तीन किताबें हैं", n("मेरे पास 3 किताबें हैं"))
    @Test fun negative() = assertEquals("माइनस पाँच डिग्री", n("-5 डिग्री"))
    @Test fun doctor() = assertEquals("डॉक्टर शर्मा आए।", n("डॉ. शर्मा आए।"))
    @Test fun url() = assertEquals("लिंक देखें", n("example.com देखें"))
    @Test fun email() = assertEquals("लिंक पर लिखें", n("a.b@mail.com पर लिखें"))
    @Test fun passthrough() = assertEquals("नमस्ते दोस्तों!", n("नमस्ते   दोस्तों!"))
    @Test fun noSpaceBeforePunctuation() = assertEquals("कीमत पाँच सौ रुपये।", n("कीमत ₹500।"))
}
