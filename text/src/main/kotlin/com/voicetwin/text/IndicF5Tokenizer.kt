package com.voicetwin.text

import java.io.File

/** Frame counts for one IndicF5 generation (hop 256 at 24 kHz). */
data class F5Frames(val refFrames: Int, val condLen: Int, val total: Int)

/**
 * IndicF5's text handling (F5-TTS `utils_infer` + `convert_char_to_pinyin` as jieba segments non-Han text):
 * one token per code point, `;`→`,`, curly quotes straightened, and a " " before every ASCII run of
 * `[A-Za-z0-9]+(\.\d+)?%?` longer than one char unless the previous token is one of ` :'"`.
 * Ids are line numbers in `vocab.txt`; unknown → 0 (the space). Verified against jieba by
 * `tools/make_indicf5_vectors.py`.
 */
class IndicF5Tokenizer(private val vocab: Map<String, Int>) {

    /** F5's ref_text rule on the trimmed text: end with ". ", then add " " if the last char is 1 byte. */
    fun normalizeRef(refText: String): String {
        var t = refText.trim()
        if (!t.endsWith(". ") && !t.endsWith("。")) t = if (t.endsWith(".")) "$t " else "$t. "
        if (t.last().code < 0x80) t += " "
        return t
    }

    /** Token ids of `normalizeRef(refText) + genText`. */
    fun ids(refText: String, genText: String): LongArray =
        chars(normalizeRef(refText) + genText).map { idOf(it) }.toLongArray()

    fun idOf(token: String): Long = (vocab[token] ?: 0).toLong()

    fun chars(text: String): List<String> {
        val t = buildString {
            text.forEach { c ->
                append(
                    when (c) {
                        ';' -> ','
                        '“', '”' -> '"'
                        '‘', '’' -> '\''
                        else -> c
                    },
                )
            }
        }
        val out = ArrayList<String>(t.length + 8)
        var i = 0
        while (i < t.length) {
            val m = ASCII_RUN.matchAt(t, i)
            if (m != null) {
                if (out.isNotEmpty() && m.value.length > 1 && out.last() !in NO_SPACE_AFTER) out += " "
                m.value.forEach { out += it.toString() }
                i = m.range.last + 1
            } else {
                val cp = t.codePointAt(i)
                out += String(Character.toChars(cp))
                i += Character.charCount(cp)
            }
        }
        return out
    }

    companion object {
        private val ASCII_RUN = Regex("""[A-Za-z0-9]+(?:\.[0-9]+)?%?""")
        private val NO_SPACE_AFTER = setOf(" ", ":", "'", "\"")
        const val HOP = 256
        const val MAX_FRAMES = 4096

        /** `vocab.txt`: entry i is line i without its newline (F5 `get_tokenizer("custom")`). */
        fun load(file: File): IndicF5Tokenizer {
            val lines = file.readText(Charsets.UTF_8).split('\n')
            val entries = if (lines.last().isEmpty()) lines.dropLast(1) else lines
            return IndicF5Tokenizer(entries.withIndex().associate { (i, s) -> s to i })
        }

        /**
         * `refFrames = N/256`; `total = refFrames + int(refFrames / bytes(ref) * bytes(gen) / speed)`;
         * `condLen = max(N/256 + 1, tokenCount)`; `total = min(max(total, condLen + 1), 4096)`.
         * [normRef] is the output of [normalizeRef]; lengths are UTF-8 bytes.
         */
        fun duration(refSamples: Int, normRef: String, genText: String, speed: Float, tokenCount: Int): F5Frames {
            val refFrames = refSamples / HOP
            val refBytes = normRef.toByteArray(Charsets.UTF_8).size
            val genBytes = genText.toByteArray(Charsets.UTF_8).size
            val extra = (refFrames.toDouble() / refBytes * genBytes / speed.toDouble()).toInt()
            val condLen = maxOf(refSamples / HOP + 1, tokenCount)
            return F5Frames(refFrames, condLen, minOf(maxOf(refFrames + extra, condLen + 1), MAX_FRAMES))
        }
    }
}
