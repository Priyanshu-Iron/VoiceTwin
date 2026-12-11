package com.voicetwin.voices

import com.voicetwin.audio.Wav
import com.voicetwin.engine.api.Lang
import com.voicetwin.engine.api.ReferenceClip
import com.voicetwin.engine.api.VoiceProfile
import com.voicetwin.text.WordAlign
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** One accepted take, ready to be saved (produced by the Create Voice pipeline). */
class NewTake(
    val lang: Lang,
    val ref24k: FloatArray,
    val raw48k: FloatArray,
    val refText: String,
    val asrText: String,
    val consentSentence: String,
    val consentCer: Float,
    val speakerSim: Float?,
    val snrDb: Float,
    val speechSec: Float,
    /** Engine prompt inside [ref24k] (3–6 s, see PromptCrop); null = use the whole take. */
    val promptRange24k: IntRange? = null,
    /** ASR transcript of the prompt slice; aligned to the final [refText] when saving. */
    val promptAsr: String? = null,
)

/**
 * Voice profiles: one row per voice plus one per take in Room, files under `voicesRoot/<id>/`.
 * A profile exists only if both its row and its files do (see [save] and [cleanup]).
 */
class VoiceRepository(
    db: VoiceDb,
    private val voicesRoot: File,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val dao = db.voiceDao()

    val voices: Flow<List<VoiceProfile>> = dao.observe().map { list -> list.map { it.toProfile() } }

    suspend fun save(name: String, takes: List<NewTake>): VoiceProfile = withContext(io) {
        val n = name.trim()
        require(n.length in 1..MAX_NAME) { "name must be 1..$MAX_NAME characters" }
        require(takes.map { it.lang }.sorted() == Lang.entries.sorted()) { "need exactly one Hindi and one English take" }
        require(takes.all { it.consentCer < CONSENT_MAX_CER }) { "consent not verified" }
        require(takes.all { it.refText.isNotBlank() }) { "reference text is blank" }
        val en = takes.first { it.lang == Lang.EN }
        require((en.speakerSim ?: 0f) >= SPEAKER_MIN_SIM) { "second take does not match the first speaker" }

        val id = UUID.randomUUID().toString()
        val tmp = File(voicesRoot, "$id.tmp")
        val dir = File(voicesRoot, id)
        try {
            check(tmp.mkdirs()) { "cannot create $tmp" }
            for (t in takes) {
                val l = t.lang.name.lowercase()
                Wav.write(File(tmp, "ref_${l}_24k.wav"), t.ref24k, 24000)
                Wav.write(File(tmp, "raw_${l}_48k.wav"), t.raw48k, 48000)
                File(tmp, "asr_$l.txt").writeText(t.asrText, Charsets.UTF_8)
                t.promptRange24k?.let { r -> Wav.write(File(tmp, "prompt_${l}_24k.wav"), t.ref24k.copyOfRange(r.first, r.last + 1), 24000) }
            }
            check(tmp.renameTo(dir)) { "cannot move $tmp to $dir" }
            val voice = VoiceEntity(id, n, System.currentTimeMillis(), consentVerified = true)
            val rows = takes.map { t ->
                val l = t.lang.name.lowercase()
                TakeEntity(
                    voiceId = id, lang = t.lang.name, refPath = File(dir, "ref_${l}_24k.wav").absolutePath,
                    refText = t.refText.trim(), asrText = t.asrText, consentSentence = t.consentSentence,
                    consentCer = t.consentCer, speakerSim = t.speakerSim, snrDb = t.snrDb, speechSec = t.speechSec,
                    rawPath = File(dir, "raw_${l}_48k.wav").absolutePath,
                    promptPath = t.promptRange24k?.let { File(dir, "prompt_${l}_24k.wav").absolutePath },
                    promptText = t.promptRange24k?.let { WordAlign.window(t.refText.trim(), t.promptAsr.orEmpty()) },
                )
            }
            dao.insert(voice, rows)
            VoiceWithTakes(voice, rows).toProfile()
        } catch (e: Throwable) {
            tmp.deleteRecursively()
            dir.deleteRecursively()
            throw e
        }
    }

    /**
     * Replaces voice [voiceId]'s take in [take]'s language (re-recording one language). The new
     * take must be consent-checked and match the voice's other take ([NewTake.speakerSim]). New
     * files get fresh names, so audio in use keeps playing; the old take's files go afterwards.
     */
    suspend fun replaceTake(voiceId: String, take: NewTake): Unit = withContext(io) {
        require(take.consentCer < CONSENT_MAX_CER) { "consent not verified" }
        require(take.refText.isNotBlank()) { "reference text is blank" }
        require((take.speakerSim ?: 0f) >= SPEAKER_MIN_SIM) { "take does not match this voice's speaker" }
        val dir = File(voicesRoot, voiceId)
        require(dir.isDirectory && dao.ids().contains(voiceId)) { "voice no longer exists" }
        val old = dao.take(voiceId, take.lang.name)
        val l = take.lang.name.lowercase()
        val stamp = System.currentTimeMillis()
        val ref = File(dir, "ref_${l}_24k_r$stamp.wav")
        val raw = File(dir, "raw_${l}_48k_r$stamp.wav")
        val prompt = take.promptRange24k?.let { File(dir, "prompt_${l}_24k_r$stamp.wav") }
        try {
            Wav.write(ref, take.ref24k, 24000)
            Wav.write(raw, take.raw48k, 48000)
            prompt?.let { Wav.write(it, take.ref24k.copyOfRange(take.promptRange24k.first, take.promptRange24k.last + 1), 24000) }
            File(dir, "asr_$l.txt").writeText(take.asrText, Charsets.UTF_8)
            dao.upsertTake(
                TakeEntity(
                    voiceId = voiceId, lang = take.lang.name, refPath = ref.absolutePath,
                    refText = take.refText.trim(), asrText = take.asrText, consentSentence = take.consentSentence,
                    consentCer = take.consentCer, speakerSim = take.speakerSim, snrDb = take.snrDb, speechSec = take.speechSec,
                    rawPath = raw.absolutePath, promptPath = prompt?.absolutePath,
                    promptText = prompt?.let { WordAlign.window(take.refText.trim(), take.promptAsr.orEmpty()) },
                )
            )
        } catch (e: Throwable) {
            listOfNotNull(ref, raw, prompt).forEach { it.delete() }
            throw e
        }
        old?.let { o -> listOfNotNull(o.refPath, o.rawPath, o.promptPath).map(::File).filter { it.parentFile == dir }.forEach { it.delete() } }
    }

    suspend fun delete(id: String) = withContext(io) {
        dao.delete(id)
        File(voicesRoot, id).deleteRecursively()
        Unit
    }

    /** Removes interrupted saves (`*.tmp`) and directories that have no profile row. */
    suspend fun cleanup() = withContext(io) {
        val ids = dao.ids().toSet()
        voicesRoot.listFiles()?.forEach { f -> if (f.name !in ids) f.deleteRecursively() }
        Unit
    }

    private fun VoiceWithTakes.toProfile() = VoiceProfile(
        id = voice.id,
        name = voice.name,
        refs = takes.associate { t -> Lang.valueOf(t.lang).let { it to ReferenceClip(it, t.refPath, t.refText) } },
        createdAt = voice.createdAt,
        consentVerified = voice.consentVerified,
        prompts = takes.mapNotNull { t ->
            val path = t.promptPath ?: return@mapNotNull null
            val text = t.promptText?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Lang.valueOf(t.lang).let { it to ReferenceClip(it, path, text) }
        }.toMap(),
    )

    companion object {
        const val MAX_NAME = 40
        // Mirrors safety's ConsentMatcher.MAX_CER and SpeakerCheck.MIN_SIM (design §8.3).
        const val CONSENT_MAX_CER = 0.25f
        const val SPEAKER_MIN_SIM = 0.5f
    }
}
