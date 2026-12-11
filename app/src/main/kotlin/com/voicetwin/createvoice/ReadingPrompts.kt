package com.voicetwin.createvoice

import com.voicetwin.engine.api.Lang
import kotlin.random.Random

/**
 * Everyday sentences shown after the consent sentence, so a take is read rather than improvised:
 * easier for the speaker, a cleaner transcript for the reference text. Short, common words and a
 * spread of sounds; Hindi ones are pure Devanagari so the Hindi reference stays Hindi.
 */
object ReadingPrompts {
    val HI = listOf(
        "आज सुबह मैंने गरम चाय के साथ नाश्ता किया।",
        "मेरे घर के पास एक छोटा सा बगीचा है।",
        "बारिश के बाद हवा बहुत ठंडी हो जाती है।",
        "हम रविवार को अपने दोस्तों से मिलने जाएंगे।",
        "माँ ने खाने में दाल, चावल और सब्ज़ी बनाई।",
        "ट्रेन ठीक आठ बजे स्टेशन से निकलती है।",
        "बच्चे मैदान में फुटबॉल खेल रहे हैं।",
        "कल शाम आसमान में बहुत सारे तारे दिख रहे थे।",
        "मुझे पुराने गाने सुनना अच्छा लगता है।",
        "पुस्तकालय में आज बहुत शांति थी।",
    )

    val EN = listOf(
        "I usually take a short walk after dinner.",
        "The library was quiet this morning.",
        "Please bring an umbrella, it might rain later.",
        "My favourite food is warm rice with lentils.",
        "We watched the sunset from the top of the hill.",
        "The train leaves the station at eight o'clock.",
        "She painted the old wooden door bright blue.",
        "Could you turn the music down a little?",
        "The children were laughing in the park.",
        "There are seven days in a week and twelve months in a year.",
    )

    /** [count] different prompts in [lang], avoiding [exclude] while enough are left. */
    fun pick(lang: Lang, random: Random, count: Int = 2, exclude: Set<String> = emptySet()): List<String> {
        val all = if (lang == Lang.HI) HI else EN
        val fresh = all - exclude
        val from = if (fresh.size >= count) fresh else all
        return from.shuffled(random).take(count)
    }
}
