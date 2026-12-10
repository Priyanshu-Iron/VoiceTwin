# VoiceTwin P3 Implementation Plan: Speak (ZipVoice-EN + DhVaani-HI)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** pick a saved voice, type Hindi or English text, and hear it spoken in that voice, sentence by sentence, with Cancel. Both engines run offline through sherpa-onnx.

**Architecture:**
- **`:text`** (new, JVM): the basic sentence splitter, the DhVaani character tokenizer, and a word-level aligner.
- **`:engine:zipvoice`** (new): one `ZipVoiceEngine` with two variants, EN and HI, over a small `TtsBackend` seam. The real backend is sherpa `OfflineTts`; tests use a fake.
- **`EngineHost`** (`:engine:api`): keeps at most one large engine loaded.
- **`StreamPlayer`** (`:core:audio`): streams chunks to AudioTrack.
- **Prompt crop** (P0 finding): each take also stores a 3–6 s prompt clip, which the engines use instead of the whole take.
- **`:app`:** the Speak screen and the `Synthesizer` that joins these together.

**Tech Stack:** Kotlin 2.4.21, Compose + Material 3, Hilt, Room 2.8.5 (auto-migration), sherpa-onnx 2.0.4 `OfflineTts` / `GenerationConfig` / `generateWithConfigAndCallback`, AudioTrack `MODE_STREAM` float, JUnit4, Compose UI test.

**Spec:**
- `docs/superpowers/specs/2026-12-10-voicetwin-design.md`: §5 (sherpa API), §6 (interfaces, routing, `EngineHost`), §8.4 (Speak), §11 (P3), §12.
- `docs/spikes/2026-12-p0-findings.md`.
- Builds on the P2 plan.

## Global Constraints

- Everything in the P0–P1 and P2 Global Constraints still applies, including the commit trailer `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` and `ANDROID_SERIAL=emulator-5554` for every instrumented run.
- **Engine output:** 24 kHz mono float. Emit one chunk per sentence. Cancelling collection stops native generation: the callback returns 0.
- **Packs:** EN = `zipvoice-en` + `vocos-24k`. HI = `dhvaani-hi` + `vocos-24k`. The file paths are those in `core/models/src/main/resources/manifest.json`.
- **EN config:** `lexicon` = `"<zipvoice dir>/lexicon.txt,<pack>/lexicon-en-us.txt"`; `tokens` = null.
- **HI config:** `lexicon` = `""`; `GenerationConfig.tokens = arrayOf(promptTokens, sentenceTokens)` (char symbols).
- **ZipVoice model config:** `featScale 0.1`, `tShift 0.5`, `targetRms 0.1`, `guidanceScale 1.0`; `numThreads 4`.
- **Steps presets:** Fast 4 / Balanced 8 / Quality 16. Defaults: EN 4, HI 8. Speed 0.7–1.3, default 1.0.
- **Sentence split:** on `। ॥ ? ! .` and newlines, keeping the end punctuation. A full splitter comes in P4.
- **Prompt crop:** the longest contiguous run of VAD segments lasting **3–6 s**, with 100 ms margins. If none fits, use the whole take. Prompt text = the window of the user-confirmed reference text that aligns to the crop's ASR text.
- **Instrumented model files:** `/data/local/tmp/voicetwin/<pack>/<file>`, pushed by `tools/push_test_models.py`. DhVaani reaches the emulator only this way, from the local cache; it is never committed.
- **Logs:** never log the text being spoken or any audio.

## Review Focus

1. **Cancel mid-sentence:** returns within about one flow step. AudioTrack stops at once and no stale audio plays on the next Speak. Covered by `ZipVoiceEngineTest.cancel_stopsBackend`, `StreamPlayerTest.cancel_stopsQuickly` and `SpeakViewModelTest.cancel_returnsToIdle`.
2. **Text with no speakable characters** (emoji or symbols only), or a chosen language that doesn't match the script (Devanagari under EN): DhVaani drops unknown chars, and EN with Devanagari would speak nothing. The Speak button picks the language from the script and shows "Nothing to speak" instead of crashing. Covered by `SpeakViewModelTest.emojiOnly_showsNothingToSpeak` and `ScriptGuessTest`.
3. **Missing engine pack** (DhVaani is import-only): show the missing packs with a link to Models, not a crash. Covered by `SpeakViewModelTest.missingPacks_showsMissing`.
4. **Profiles saved before the prompt crop** (no prompt row): fall back to the full take. Covered by `VoiceRepositoryTest.profileWithoutPrompt_fallsBackToRef` and the migration test.
5. **Switching language between Speaks:** `EngineHost` unloads the other engine first, so only one is ever loaded. Covered by `EngineHostTest.switch_unloadsPrevious`.

---

### Task 3.1: `:text` module (splitter, DhVaani tokenizer, word aligner)

**Files:**
- Create: `text/build.gradle.kts` (`voicetwin.jvm.library`); add `include(":text")` to `settings.gradle.kts`.
- Create: `text/src/main/kotlin/com/voicetwin/text/Sentences.kt`, `DhVaaniTokenizer.kt`, `WordAlign.kt`, `ScriptGuess.kt`.
- Create: `tools/make_text_vectors.py`, which writes `text/src/test/resources/dhvaani_vectors.json`. Use `dhvaani_tokenize` from `tools/spike/dhvaani_ort.py`. The JSON holds `{vocab: [chars used], cases: [{text, tokens}]}`: only the characters the cases need, never the full gated `tokens.txt`.
- Test: `text/src/test/kotlin/com/voicetwin/text/{SentencesTest,DhVaaniTokenizerTest,WordAlignTest,ScriptGuessTest}.kt`.

**Interfaces (Produces):**
- `object Sentences { fun split(text: String): List<String> }`: trimmed, non-blank sentences, each keeping its end punctuation.
- `class DhVaaniTokenizer(vocab: Set<String>) { fun tokens(text: String): Array<String>; companion object { fun load(tokensTxt: File): DhVaaniTokenizer } }`:
  - NFC, then one token per code point. Unknown code points are dropped; spaces map to `" "` when the vocab has it, else `"_"` when it has that (match `dhvaani_tokenize`).
  - Appends `"."` when the text doesn't end with a char in `;:,.!?；：，。！？`.
  - Empty text gives `["."]`.
- `object WordAlign { fun window(reference: String, query: String): String }`:
  - The span of original `reference` words whose normalised form best matches `query`, by semi-global word-level edit distance. Normalisation is `ConsentText`-style but local to `:text` (NFC, lowercase, strip P*/S*).
  - Returns `reference` when `query` is blank.
- `enum class Script { DEVANAGARI, LATIN, NONE }` and `object ScriptGuess { fun of(text: String): Script }`: the majority of letter code points; NONE when there are no letters.

- [ ] **Step 1: Write failing tests.**
  - `SentencesTest`:
    - `"नमस्ते। आप कैसे हैं? ठीक!"` gives 3 sentences, the first `"नमस्ते।"`;
    - `"Hi. How are you?\nFine"` gives 3;
    - `"  "` gives `[]`;
    - `"No end"` gives `["No end"]`;
    - `"Mr. Rao"` gives 2. Known and accepted; P4 fixes abbreviations.
  - `DhVaaniTokenizerTest`:
    - every vector case equals the Python output;
    - `tokens("")` gives `["."]`;
    - an unknown emoji is dropped;
    - `"राम"` gives `["र","ा","म","."]`.
  - `WordAlignTest`:
    - `window("मेरी सहमति है कि इस ऐप में मेरी आवाज़", "सहमति है कि इस एप")` returns `"सहमति है कि इस ऐप"`;
    - `window("Hello there my friend", "there my")` returns `"there my"`;
    - a blank query returns the whole reference.
  - `ScriptGuessTest`:
    - `"नमस्ते"` gives DEVANAGARI; `"hello"` gives LATIN;
    - `"🙂 123"` gives NONE;
    - `"मेरा phone"` gives DEVANAGARI.
- [ ] **Step 2:** Run `./gradlew :text:test`. Expected: FAIL (unresolved references).
- [ ] **Step 3:** Implement. Run `python -I tools/make_text_vectors.py` to write the vectors.
- [ ] **Step 4:** Run `./gradlew :text:test`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(p3): text module — sentences, dhvaani tokenizer, word align`.

### Task 3.2: `:engine:zipvoice` (EN + HI variants)

**Files:**
- Move `PackPaths` and `MissingModelException` from `:asr` to `engine/api/src/main/kotlin/com/voicetwin/engine/api/Packs.kt`, and update the `:asr` imports.
- Create: `engine/zipvoice/build.gradle.kts` (android library + hilt). Depends on `:engine:api`, `:text`, `:core:audio`, `:core:native`, `:core:models`. androidTest adds `:asr`.
- Create: `engine/zipvoice/src/main/kotlin/com/voicetwin/engine/zipvoice/`:
  - `ZipVoiceVariant.kt`;
  - `TtsBackend.kt`;
  - `SherpaTtsBackend.kt`;
  - `ZipVoiceEngine.kt`.
- Modify: `tools/push_test_models.py`. Also push `zipvoice-en`, `vocos-24k` and `dhvaani-hi` (from `tools/.cache/models/dhvaani-onnx`: the `text_encoder_int8.onnx`, `fm_decoder_int8.onnx` and `tokens.txt` names, the same as the pack).
- Test: `engine/zipvoice/src/test/.../ZipVoiceEngineTest.kt` (JVM, fake backend) and `src/androidTest/.../ZipVoiceRealTest.kt`.

**Interfaces (Produces):**
- `enum class ZipVoiceVariant(val engineId: String, val lang: Lang, val packs: List<String>)`:
  - `EN("zipvoice-en", Lang.EN, listOf("zipvoice-en","vocos-24k"))`;
  - `HI("dhvaani-hi", Lang.HI, listOf("dhvaani-hi","vocos-24k"))`.
  - `fun files(): Map<String /*pack*/, List<String>>`, with the manifest paths.
- `class TtsRequest(val text: String, val refAudio: FloatArray, val refSampleRate: Int, val refText: String, val numSteps: Int, val speed: Float, val tokens: Array<Array<String>>?)`.
- `interface TtsBackend { fun generate(req: TtsRequest, keepGoing: () -> Boolean): FloatArray; fun release() }`. Returns an empty array when stopped.
- `fun interface TtsBackendFactory { fun create(variant: ZipVoiceVariant, files: Map<String, File>): TtsBackend }`. Files are keyed `"<pack>/<file>"`.
- `class ZipVoiceEngine(variant: ZipVoiceVariant, paths: PackPaths, factory: TtsBackendFactory, readRef: (String) -> Pair<FloatArray, Int> = { Wav.read(File(it)).let { p -> p.samples to p.sampleRate } }) : VoiceCloneEngine`:
  - `fun missing(): List<String>`;
  - `id = variant.engineId`, `sampleRate = 24000`, `languages = setOf(variant.lang)`;
  - `load()` throws `MissingModelException` when packs are missing;
  - `synthesize` loads lazily, reads the reference once per call, and emits per `Sentences.split(text)` under a `Mutex`, `flowOn(Dispatchers.Default)`;
  - HI builds `tokens = arrayOf(tok.tokens(ref.text), tok.tokens(sentence))`, with the tokenizer loaded from `dhvaani-hi/tokens.txt`;
  - empty generated chunks are skipped.

- [ ] **Step 1: Write failing JVM tests** (`ZipVoiceEngineTest`, with a fake backend that records requests):
  - `emitsOneChunkPerSentence_inOrder`;
  - `en_passesNullTokens_hi_passesPromptAndSentenceTokens`;
  - `passesStepsAndSpeed`;
  - `cancel_stopsBackend`: the fake loops while `keepGoing()`; cancelling the collector makes `keepGoing()` false and collection finishes within 1 s;
  - `missingPacks_loadThrows`;
  - `unload_releasesBackend_andNextSynthesizeReloads`.
- [ ] **Step 2:** Run `./gradlew :engine:zipvoice:testDebugUnitTest`. Expected: FAIL.
- [ ] **Step 3: Implement.**
  - `SherpaTtsBackend` builds `OfflineTts(null, OfflineTtsConfig(model = OfflineTtsModelConfig(zipvoice = OfflineTtsZipVoiceModelConfig(tokens, encoder, decoder, vocoder, "", lexicon, 0.1f, 0.5f, 0.1f, 1.0f), numThreads = 4)))`.
  - `generate` builds `GenerationConfig(referenceAudio, referenceSampleRate, referenceText, numSteps, speed, tokens)` and calls `generateWithConfigAndCallback(text, cfg) { if (keepGoing()) 1 else 0 }`. It returns `.samples`, or an empty array if `!keepGoing()` afterwards.
  - EN file names: `encoder.int8.onnx`, `decoder.int8.onnx`, `tokens.txt` and `lexicon.txt` from the zipvoice dir, plus `lexicon-en-us.txt`.
  - HI file names: `text_encoder_int8.onnx`, `fm_decoder_int8.onnx`, `tokens.txt`.
- [ ] **Step 4:** Run the JVM tests. Expected: PASS.
- [ ] **Step 5: Instrumented `ZipVoiceRealTest`** (skip with `assumeTrue` when a pack dir is missing under `/data/local/tmp/voicetwin`). Use `PackPaths { p, f -> File("/data/local/tmp/voicetwin/$p/$f").takeIf { it.isFile } }`.
  - `en_speaksInClonedVoice`: reference `test/en.wav` (16 kHz) resampled to a 24 kHz temp WAV, text from `test/en.txt`. Synthesize `"The quick brown fox jumps over the lazy dog."` at 4 steps. Assert:
    - Omnilingual transcript CER < 0.35 (`ConsentText.normalize` on both sides; plain Levenshtein / length);
    - WeSpeaker cosine(output@16k, ref@16k) ≥ 0.5.
  - `hi_speaksInClonedVoice`: same, with `test/hi.wav`/`hi.txt` and `"भारत एक विशाल देश है जहाँ अनेक भाषाएँ बोली जाती हैं।"` at 8 steps.
  - Log the generation ms and RTF to the test output (no text).
  - Run `python -I tools/push_test_models.py --serial emulator-5554`, then `./gradlew :engine:zipvoice:connectedDebugAndroidTest`. Expected: PASS.
- [ ] **Step 6:** Commit `feat(p3): zipvoice engine — EN and DhVaani-HI variants`.

### Task 3.3: `EngineHost` and `StreamPlayer`

**Files:**
- Create: `engine/api/src/main/kotlin/com/voicetwin/engine/api/EngineHost.kt`.
- Create: `core/audio/src/main/kotlin/com/voicetwin/audio/StreamPlayer.kt`.
- Test: `engine/api/src/test/.../EngineHostTest.kt`, `core/audio/src/androidTest/.../StreamPlayerTest.kt`.

**Interfaces (Produces):**
- `class EngineHost(private val factories: Map<String, () -> VoiceCloneEngine>)`:
  - `suspend fun acquire(engineId: String): VoiceCloneEngine`. Mutex. If a different engine is loaded, `unload()` it first, then create (cached per id) and `load()`.
  - `fun trim()` unloads the current engine.
  - `val loadedId: String?`.
- `class StreamPlayer @Inject constructor()`:
  - `suspend fun play(chunks: Flow<FloatArray>, sampleRate: Int, onChunk: (index: Int) -> Unit = {})`.
  - AudioTrack `MODE_STREAM`, float, mono. `WRITE_BLOCKING` on IO; `onChunk(i)` before writing chunk `i`.
  - After the last chunk, waits until `playbackHeadPosition` reaches the total frame count.
  - Cancellation: `pause()`, `flush()`, `release()` in `finally`.

- [ ] **Step 1: Write failing tests.**
  - `EngineHostTest`:
    - `acquire_loadsOnce`;
    - `switch_unloadsPrevious`: acquire "a", then "b"; "a" is unloaded before "b" loads; `loadedId == "b"`;
    - `trim_unloads`;
    - `unknownId_throws`.
  - `StreamPlayerTest` (instrumented):
    - `playsAllChunks`: 3 × 0.3 s sine at 24 kHz. Completes in 0.8–3 s; `onChunk` called with 0, 1, 2.
    - `cancel_stopsQuickly`: a 5 s chunk, cancelled after 300 ms, returns within 500 ms.
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement both.
- [ ] **Step 4:** Run `./gradlew :engine:api:test :core:audio:connectedDebugAndroidTest`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(p3): engine host and streaming player`.

### Task 3.4: Prompt crop in Create Voice and voice profiles

**Files:**
- Modify: `app/src/main/kotlin/com/voicetwin/createvoice/TakeProcessor.kt`. After consent passes, compute the prompt.
- Create: `core/audio/src/main/kotlin/com/voicetwin/audio/PromptCrop.kt`.
- Modify: `core/voices/.../VoiceRepository.kt`, `VoiceDb.kt` (version 2, `AutoMigration(1, 2)`), `engine/api/.../Api.kt`.
- Test: `core/audio/src/test/.../PromptCropTest.kt`, `app/src/test/.../TakeProcessorTest.kt` (extend), `core/voices/src/androidTest/.../VoiceRepositoryTest.kt` (extend), plus `MigrationTest`.

**Interfaces:**
- `object PromptCrop { fun pick(speech: List<IntRange>, length16k: Int, minSec: Float = 3f, maxSec: Float = 6f, marginMs: Int = 100): IntRange? }`. Input is 16 kHz indices; returns the 16 kHz range with margins, clamped to the array. Pick the longest run in [min, max]; null if none.
- `NewTake` gains `val promptRange24k: IntRange?` (within `ref24k`) and `val promptAsr: String?`.
- `TakeEntity` gains `promptPath: String? = null` and `promptText: String? = null` (nullable, so the auto-migration needs no defaults).
- `VoiceProfile` gains `val prompts: Map<Lang, ReferenceClip> = emptyMap()` and `fun promptFor(lang: Lang): ReferenceClip? = prompts[lang] ?: refs[lang]`.
- **Repository `save`:** when `promptRange24k != null`, it writes `prompt_<l>_24k.wav` (`ref24k` slice) and stores `promptText = WordAlign.window(refText, promptAsr)`. Add `:text` as a dependency of `:core:voices`.
- **`TakeProcessor`:** maps the crop from the trimmed-16k coordinates to `ref24k` coordinates (`× 1.5`, using `span.first` as the origin). It transcribes the crop's 16 kHz slice for `promptAsr`.

- [ ] **Step 1: Write failing tests.**
  - `PromptCropTest`:
    - a single 4 s segment is picked, with margins;
    - segments of 2 s + 2 s with a 0.3 s gap give the run of both (4.3 s + margins);
    - a single 9 s segment gives null;
    - the longest valid run wins;
    - clamped at the array ends.
  - `TakeProcessorTest`:
    - `accepted_hasPromptRangeAndAsr`: fake VAD with segments of 2 s + 2 s; prompt range non-null; `promptAsr` comes from the fake transcriber's second call.
    - `noFittingRun_promptNull`.
  - `VoiceRepositoryTest`:
    - `savesPromptWavAndAlignedText`: `prompt_hi_24k.wav` exists; `promptFor(HI).text` is the aligned window.
    - `profileWithoutPrompt_fallsBackToRef`.
  - `MigrationTest`: v1 → v2 with Room `MigrationTestHelper`; existing take rows survive with null prompt fields.
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement. Bump the DB to version 2 and export `schemas/2.json`.
- [ ] **Step 4:** Run `./gradlew :core:audio:test :app:testDebugUnitTest :core:voices:connectedDebugAndroidTest`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(p3): short prompt crop for engine references`.

### Task 3.5: Speak screen

**Files:**
- Create: `app/src/main/kotlin/com/voicetwin/speak/Synthesizer.kt`, `SpeakViewModel.kt`, `SpeakScreen.kt`, `EngineModule.kt` (Hilt).
- Modify: `VoiceTwinNavHost.kt` (route `SPEAK/{voiceId}`), `voices/VoicesScreen.kt` (a "Speak" button per voice, tag `speak:<id>`).
- Modify: `app/build.gradle.kts`: add `:engine:zipvoice` and `:text`.
- Test: `app/src/test/.../SpeakViewModelTest.kt`, `app/src/androidTest/.../SpeakScreenTest.kt`.

**Interfaces:**
- `sealed interface SpeakEvent { data class Sentence(val index: Int, val count: Int) : SpeakEvent; data object Done : SpeakEvent }`.
- `interface Synthesizer`:
  - `fun missingPacks(lang: Lang): List<String>`;
  - `fun speak(voice: VoiceProfile, lang: Lang, text: String, params: SynthParams): Flow<SpeakEvent>`;
  - `fun release()`.
- `class RealSynthesizer @Inject constructor(host: EngineHost, player: StreamPlayer, variants: Map<Lang, ZipVoiceEngine>)`:
  - `speak` = `host.acquire(variant.engineId)`, then `player.play(engine.synthesize(...), 24000) { i -> emit(Sentence(i, n)) }`, then `Done`;
  - `n = Sentences.split(text).size`;
  - the reference is `voice.promptFor(lang)`.
- `EngineModule` provides:
  - `@Singleton EngineHost` with factories `{ "zipvoice-en" to { enEngine }, "dhvaani-hi" to { hiEngine } }`;
  - the `ZipVoiceEngine`s with `SherpaTtsBackend` factory;
  - `Synthesizer` bound to `RealSynthesizer`.
  - App `onTrimMemory(>= TRIM_MEMORY_BACKGROUND)` calls `host.trim()` (in `VoiceTwinApp`).
- `SpeakViewModel(savedState voiceId, repo voices flow, synth)`:
  - **States:**
    - `Loading`;
    - `NoVoice`;
    - `Idle(voice, text, lang, stepsPreset, speed, message: String?)`;
    - `MissingModels(packs)`;
    - `Speaking(sentence, count)`;
    - `Failed(msg)`.
  - **Methods:**
    - `setText`;
    - `setPreset(Fast|Balanced|Quality)`;
    - `setSpeed`;
    - `speak()`: guesses lang with `ScriptGuess`; NONE gives `Idle(message = "Nothing to speak")`;
    - `cancel()`.
  - The default preset follows the language: EN Fast 4, HI Balanced 8.
- **Test tags:** `text`, `speak`, `cancel`, `preset:<name>`, `speed`, `progress`, `missingPacks`, `setupModels`, `message`.

- [ ] **Step 1: Write failing tests.**
  - `SpeakViewModelTest` (fake `Synthesizer`):
    - `speak_devanagari_usesHi_balanced8`;
    - `speak_latin_usesEn_fast4`;
    - `emojiOnly_showsNothingToSpeak`;
    - `missingPacks_showsMissing`;
    - `progress_updatesPerSentence_thenIdle`;
    - `cancel_returnsToIdle`: the fake flow suspends forever; cancel gives Idle;
    - `synthError_showsFailed`;
    - `unknownVoice_showsNoVoice`.
  - `SpeakScreenTest`:
    - idle renders the text field and presets;
    - Speaking shows progress and cancel;
    - MissingModels shows the setup button;
    - the message is shown.
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run `./gradlew :app:testDebugUnitTest :app:connectedDebugAndroidTest`. Expected: PASS.
- [ ] **Step 5: Runtime check.** Run `installDebug` and open My voices. The Speak route opens for an existing voice; with no voices, the list shows the empty state. No crash in logcat.
- [ ] **Step 6:** Commit `feat(p3): speak screen with streaming playback and cancel`.

### Task 3.6: P3 wrap-up and acceptance

- [ ] **Step 1:** Run `./gradlew test connectedDebugAndroidTest assembleRelease` on the emulator. Everything passes.
- [ ] **Step 2: Acceptance (spec §11 P3).** `ZipVoiceRealTest` passes for EN and HI on the emulator (CER < 0.35, similarity ≥ 0.5), which is the automated stand-in for "both languages speak in the cloned voice". Record the emulator ms/RTF in the ledger.
- [ ] **Step 3: Phone (pending until connected; never automate the mic).**
  - Early phone gate: run `ZipVoiceRealTest` on the Moto Edge 70 and record the RTF.
  - If DhVaani's first sentence takes more than 6 s at 8 steps, try 4 steps and `numThreads` 6, and report.
- [ ] **Step 4:** Report to the user, then write the P4 plan.
