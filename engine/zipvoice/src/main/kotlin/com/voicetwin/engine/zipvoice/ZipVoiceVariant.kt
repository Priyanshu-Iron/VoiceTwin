package com.voicetwin.engine.zipvoice

import com.voicetwin.engine.api.Lang

private const val ZV_DIR = "sherpa-onnx-zipvoice-distill-int8-zh-en-emilia"
internal const val VOCOS_PACK = "vocos-24k"
internal const val VOCOS_FILE = "vocos_24khz.onnx"

/** Key of the pseudo-word lexicon [UnknownWords] writes for English; not part of any pack. */
internal const val UNKNOWN_SOUNDS = "app/unknown-sounds.txt"

/** The two ZipVoice-family models; file paths match `core/models/src/main/resources/manifest.json`. */
enum class ZipVoiceVariant(val engineId: String, val lang: Lang, val packs: List<String>) {
    EN("zipvoice-en", Lang.EN, listOf("zipvoice-en", VOCOS_PACK)),
    HI("dhvaani-hi", Lang.HI, listOf("dhvaani-hi", VOCOS_PACK));

    internal val encoder: String get() = if (this == EN) "zipvoice-en/$ZV_DIR/encoder.int8.onnx" else "dhvaani-hi/text_encoder_int8.onnx"
    internal val decoder: String get() = if (this == EN) "zipvoice-en/$ZV_DIR/decoder.int8.onnx" else "dhvaani-hi/fm_decoder_int8.onnx"
    internal val tokens: String get() = if (this == EN) "zipvoice-en/$ZV_DIR/tokens.txt" else "dhvaani-hi/tokens.txt"
    internal val lexicons: List<String> get() = if (this == EN) listOf("zipvoice-en/$ZV_DIR/lexicon.txt", "zipvoice-en/lexicon-en-us.txt") else emptyList()
    internal val vocoder: String get() = "$VOCOS_PACK/$VOCOS_FILE"

    /**
     * How strongly the model follows the reference voice. English: 3, measured on the user's own
     * voice (5 sentences, 3-6 s cut): voice match 0.55 at 1 -> 0.66 at 3, word errors unchanged
     * (0.11 -> 0.05), same speed: the distilled model takes it as an input, not a second pass.
     * DhVaani keeps sherpa-onnx's default.
     */
    internal val guidance: Float get() = if (this == EN) 3.0f else 1.0f

    /** Every required file as `"<pack>/<file>"`. */
    fun files(): List<String> = listOf(encoder, decoder, tokens) + lexicons + vocoder
}
