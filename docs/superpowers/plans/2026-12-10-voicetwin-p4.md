# VoiceTwin P4 Implementation Plan: Text pipeline and routing

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** typed text of any kind gets spoken correctly in the right engine:
- Hindi, English, Hinglish (Roman-script Hindi) and mixed text;
- numbers, ₹, dates, times and abbreviations.

**Architecture:** all text logic lives in `:text` (pure JVM, ≥100 unit tests). `TextPlanner` turns raw text into a list of `Utterance(lang, text)`:
1. Split into sentences.
2. Normalise each sentence for its language: numbers and symbols become words.
3. Transliterate Hinglish to Devanagari.
4. Route each sentence by script.
5. Merge neighbouring sentences in the same language to avoid engine swaps.

`Synthesizer` speaks the plan, acquiring one engine per run.

**Tech Stack:** Kotlin JVM, JUnit4. No new dependencies.

**Spec:**
- `docs/superpowers/specs/2026-12-10-voicetwin-design.md`: §6 (engine routing), §9 (text), §11 P4.
- `docs/spikes/2026-12-p0-findings.md`.

## Global Constraints

- Everything in the earlier plans' Global Constraints still applies.
- **Sentence split:** on `। ॥ ? ! .` and newlines. No split on dots in known abbreviations, decimals (`3.5`), initials (`A.`) or URLs/emails.
- **Number words:**
  - Hindi uses the Indian system: हज़ार, लाख, करोड़, with irregular forms 0–99 from a table.
  - English uses the international system: thousand, million, billion.
  - Supported range 0–999,999,999,999. Beyond that, read digit by digit.
- **₹ / Rs / INR:**
  - `₹1,500` → HI `एक हज़ार पाँच सौ रुपये`; EN `one thousand five hundred rupees`.
  - Paise after a decimal point: `₹10.50` → `दस रुपये पचास पैसे` / `ten rupees fifty paise`.
- **Time `H:MM`:**
  - HI: `सात बजकर तीस मिनट`; `7:00` → `सात बजे`.
  - EN: `seven thirty`; `7:05` → `seven oh five`; `7:00` → `seven o'clock`.
- **Date `D/M/YYYY` or `D-M-YYYY`** (Indian order):
  - HI: `दस दिसंबर दो हज़ार छब्बीस`.
  - EN: `the tenth of December, twenty twenty six`. Years 2000–2009 read as `two thousand X`.
- **% →** `प्रतिशत` / `percent`.
- **Decimals →** `दशमलव` / `point`, followed by the digits.
- **Hinglish:** a Latin-script sentence is Hinglish when at least 50 % of its words (and at least 2 words) are in the romanised-Hindi lexicon, or match a strong suffix heuristic (`-iye`, `-enge`, `-unga`, `-oge`, `-wala/-wali`). It is then transliterated word by word, ITRANS-style, to Devanagari. English words inside it stay Latin.
- **Mixed sentences:** the majority script decides the engine. English words inside a Hindi sentence stay in Latin and go to DhVaani; its vocabulary covers Latin. This is the builder's call, informed by the measurement in Task 4.4.
- **Pluggable transliteration:** `interface Transliterator { fun toDevanagari(word: String): String }`.
- **Text never appears in logs.**

## Review Focus

1. **Numbers with commas in either grouping** (`1,50,000` Indian and `150,000` international) must parse to the same value. Covered by `NumberParseTest.indianAndInternationalGrouping`.
2. **A sentence that normalises to nothing** (`"!!!"`, emoji only) must produce no utterance rather than an empty engine call. Covered by `TextPlannerTest.symbolsOnly_noUtterance`.
3. **Very long input without punctuation** (a pasted paragraph): split at about 25 words on commas or spaces, so one generation never runs for minutes. Covered by `SentencesTest.longRun_isChunked`.
4. **Hinglish false positives:** English words like "to", "the" or "is" must not flip an English sentence into Hinglish. Covered by `HinglishTest.englishSentence_notHinglish` with 10 English sentences.
5. **The ₹ sign glued to text** (`₹500ka`) and negative numbers (`-5`). Covered by `HindiNormalizerTest.currencyGlued` and `negative`.

---

### Task 4.1: Number words (HI + EN) and number parsing

**Files:**
- Create: `text/src/main/kotlin/com/voicetwin/text/NumberWords.kt`.
- Test: `text/src/test/kotlin/com/voicetwin/text/NumberWordsTest.kt`, `NumberParseTest.kt`.

**Interfaces (Produces):**
- `object NumberWords`:
  - `fun hi(n: Long): String`;
  - `fun en(n: Long): String`;
  - `fun hiDigits(s: String): String` and `fun enDigits(s: String): String` (digit by digit);
  - `fun enOrdinal(n: Int): String` (1..31);
  - `fun enYear(y: Int): String`.
- `object NumberParse { fun parse(s: String): Long? }`: accepts plain digits and either comma grouping; null for anything else.

- [ ] **Step 1: Write failing tests (at least 30).**
  - HI:
    - 0 `शून्य`, 7 `सात`, 11 `ग्यारह`, 19 `उन्नीस`;
    - 21 `इक्कीस`, 35 `पैंतीस`, 49 `उनचास`, 99 `निन्यानवे`;
    - 100 `एक सौ`, 105 `एक सौ पाँच`;
    - 1000 `एक हज़ार`, 1500 `एक हज़ार पाँच सौ`;
    - 100000 `एक लाख`, 150000 `एक लाख पचास हज़ार`;
    - 10000000 `एक करोड़`, 123456789 `बारह करोड़ चौंतीस लाख छप्पन हज़ार सात सौ नवासी`.
  - EN:
    - 0 `zero`, 13 `thirteen`, 21 `twenty one`;
    - 100 `one hundred`, 101 `one hundred one`;
    - 1500 `one thousand five hundred`, 1000000 `one million`;
    - 123456789 `one hundred twenty three million four hundred fifty six thousand seven hundred eighty nine`.
  - Ordinals: 1 `first`, 2 `second`, 3 `third`, 12 `twelfth`, 21 `twenty first`, 30 `thirtieth`.
  - Years: 2026 `twenty twenty six`, 2005 `two thousand five`, 1999 `nineteen ninety nine`, 1900 `nineteen hundred`.
  - Parse: `1,50,000` and `150,000` give 150000; `12,34` gives null; `007` gives 7; `""` gives null.
- [ ] **Step 2:** Run `./gradlew :text:test`. Expected: FAIL.
- [ ] **Step 3:** Implement. Hindi 0–99 comes from a 100-entry table; the forms are irregular.
- [ ] **Step 4:** Run `./gradlew :text:test`. Expected: PASS.
- [ ] **Step 5:** Commit `feat(p4): hindi and english number words`.

### Task 4.2: Normalisers and the better splitter

**Files:**
- Create: `text/src/main/kotlin/com/voicetwin/text/Normalizer.kt`, holding:
  - `interface TextNormalizer { fun normalize(sentence: String): String }`;
  - `HindiNormalizer`;
  - `EnglishNormalizer`.
- Modify: `Sentences.kt`: abbreviations, decimals, initials, long-run chunking.
- Test: `HindiNormalizerTest.kt`, `EnglishNormalizerTest.kt`, extend `SentencesTest.kt`.

**Interfaces:** `HindiNormalizer.normalize` and `EnglishNormalizer.normalize` replace, in this order:
1. URLs and emails become `लिंक` / `link`.
2. Currency.
3. Dates.
4. Times.
5. Percent.
6. Decimals.
7. Grouped and plain integers.
8. Negative sign.
9. Abbreviations: EN `Mr. Mrs. Dr. St. vs. etc. e.g. i.e.` → `Mister Missus Doctor Saint versus etcetera for example that is`; HI `डॉ.` → `डॉक्टर`, `श्री.` → `श्री`.
10. Collapse whitespace.

`Sentences.split(text, maxWords = 25)`.

- [ ] **Step 1: Write failing tests (at least 40).**
  - Per normaliser: currency ×4 (₹, Rs., INR, paise), `currencyGlued`, date ×3, time ×4 (`:00`, `:05`, `:30`, 24h `18:45` → HI `अठारह बजकर पैंतालीस मिनट` / EN `eighteen forty five`), percent, decimal, grouped integers, `negative`, abbreviations ×3, URL, and passthrough of plain text.
  - Sentences:
    - `"Dr. Rao is here. Hi."` gives 2;
    - `"Pi is 3.14 today."` gives 1;
    - `"A. P. J. Abdul Kalam was great."` gives 1;
    - `"visit example.com now. ok"` gives 2;
    - `longRun_isChunked`: 60 words with no punctuation give 3 chunks, each ≤ 25 words, split at commas when present.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement with ordered regex passes; each pass converts matched tokens via `NumberWords`.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit `feat(p4): text normalisers and sentence splitter`.

### Task 4.3: Hinglish detection and ITRANS-style transliteration

**Files:**
- Create: `text/src/main/kotlin/com/voicetwin/text/Transliterator.kt` (`interface Transliterator`, `ItransTransliterator`).
- Create: `text/src/main/kotlin/com/voicetwin/text/Hinglish.kt` (`object Hinglish { fun isHinglish(sentence: String): Boolean; fun toDevanagari(sentence: String, t: Transliterator): String }`).
- Create: `text/src/main/resources/hinglish_lexicon.txt`. About 400 common romanised Hindi words, with their Devanagari form where the rules get them wrong (`word<TAB>devanagari?`).
- Test: `TransliteratorTest.kt`, `HinglishTest.kt`.

**Interfaces:** `ItransTransliterator` implements `Transliterator`. It uses a greedy longest-match over:
- consonant clusters: `kh gh ch chh jh th dh ph bh sh shh ng ny`;
- vowels: `a aa i ii ee u uu oo e ai o au`.
It emits matras after consonants, inherent `a` (no matra), halant between consonants, and anusvara for a final `n` before a consonant. Lexicon overrides win.

- [ ] **Step 1: Write failing tests (at least 25).**
  - Transliteration:
    - `namaste` → `नमस्ते`, `kaise` → `कैसे`, `aap` → `आप`;
    - `hai` → `है`, `nahi` → `नहीं` (lexicon), `bahut` → `बहुत`;
    - `accha` → `अच्छा` (lexicon), `pyaar` → `प्यार`, `ghar` → `घर`;
    - `shukriya` → `शुक्रिया`, `kal` → `कल`, `dhanyavaad` → `धन्यवाद`.
  - Detection:
    - `"kya haal hai"` → true; `"main ghar ja raha hoon"` → true; `"aap kaise ho?"` → true;
    - `englishSentence_notHinglish`: 10 plain English sentences → false;
    - `"I love chai"` → false (minority).
  - Conversion: `"kya haal hai bro"` → `"क्या हाल है bro"`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement.
- [ ] **Step 4:** Run. Expected: PASS.
- [ ] **Step 5:** Commit `feat(p4): hinglish detection and transliteration`.

### Task 4.4: `TextPlanner`, routing, and the Speak integration

**Files:**
- Create: `text/src/main/kotlin/com/voicetwin/text/TextPlanner.kt`.
- Modify: `app/.../speak/Synthesizer.kt`. Add `speakPlan(voice, plan: List<Utterance>, paramsFor: (Lang) -> SynthParams)`; `speak(...)` keeps working for a single language.
- Modify: `SpeakViewModel.kt`. It plans with `TextPlanner`, the progress counts total sentences, and missing packs are checked for every language in the plan.
- Test: `TextPlannerTest.kt` (≥ 12), plus extended `SpeakViewModelTest` and `SpeakPipelineRealTest`.
- Measure (desktop, logged in the ledger): DhVaani on a Hindi sentence with an English word, Latin vs Devanagari-transliterated, by Omnilingual CER on that word.

**Interfaces:**
- `data class Utterance(val lang: Lang, val text: String, val sentences: Int)`. `:text` gains `api(project(":engine:api"))` for `Lang`.
- `class TextPlanner(private val translit: Transliterator = ItransTransliterator.default()) { fun plan(text: String): List<Utterance> }`. For each sentence:
  1. If the script is LATIN and the sentence is Hinglish, convert it to Devanagari.
  2. Lang = majority script (NONE is dropped).
  3. Normalise with that language's normaliser; drop the sentence if it becomes blank.
  4. Merge into the previous utterance when the language matches.

- [ ] **Step 1: Write failing tests.** `TextPlannerTest`:
  - pure Hindi → one HI;
  - pure English → one EN;
  - alternating HI/EN/HI sentences → three utterances;
  - same-language neighbours merged, with the sentence count summed;
  - Hinglish → HI in Devanagari;
  - `₹500 दीजिए` → HI with `पाँच सौ रुपये`;
  - `Meeting at 7:30.` → EN `seven thirty`;
  - `symbolsOnly_noUtterance`;
  - a Hindi sentence with one English word stays a single HI utterance with Latin intact.
  - VM: a mixed plan calls `missingPacks` for both languages; the progress count equals the total sentences.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement. Run the desktop measurement and record it; if Devanagari-transliterated English clearly beats Latin (CER lower by ≥ 0.2), add a rule note for P7 polish.
- [ ] **Step 4:** Run `./gradlew :text:test :app:testDebugUnitTest`. Then run the instrumented `SpeakPipelineRealTest.mixedText_switchesEnginesInOrder` on the emulator. Expected: PASS.
- [ ] **Step 5:** Commit `feat(p4): text planner and mixed-language routing`.

### Task 4.5: P4 wrap-up

- [ ] **Step 1:** Run `./gradlew test connectedDebugAndroidTest assembleRelease` on the emulator. Everything passes. Count the `:text` tests: ≥ 100.
- [ ] **Step 2:** Report, then write the P5 plan.
