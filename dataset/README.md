# Word dataset

`assets/words.db` is the offline word list the app bundles (SQLite, `PRAGMA user_version = 3`, ~1.8 MB).
Each row is one word with a meaning, an example sentence from the same sense, its origin, IPA (when Wiktionary has it),
inflected forms, 2–3 synonyms, 0–2 antonyms, a short word family (0–4 related forms with an example each), its Zipf frequency and a rarity `tier` (1 = useful but under-used … 5 = rare/hard).
The tier is the points multiplier.

Current build: **2,703 reviewed words** (tier 1: 500, tiers 2–4: 551 each, tier 5: 550), about 1.5 MB.

## How it's made
1. `build_words.py` filters Wiktionary down to about 6,400 candidate words (rules below).
2. `apply_review.py` applies `review.json`, which is the result of a word-by-word review by Claude Sonnet agents:
   - **remove**: 3,695 words that are everyday (*compare*, *climb*, *describe*), have a wrong or niche meaning shown, are plain derived forms (*puzzlement*, *bitterly*), or are slurs. Easy-word removals were checked twice: a second pass restored 961 useful words (*imminent*, *ample*, *vigilant*).
   - **set_synonyms**: hand-picked synonyms for 837 words whose dictionary synonyms were all wrong.
   - **drop_synonyms**: spelling variants and wrong-sense synonyms removed (*doctrinaire* → "instructive").
   - **replace_example**: about 1,400 examples rewritten. They had been archaic, song lyrics or verse, fragments, long citations, or used a different sense.
3. `add_antonyms.py` writes `antonyms.json` (word -> 0–2 antonyms) into the `antonyms` column (`user_version = 2`).
   Candidates came from WordNet antonyms (first 3 senses of the same part of speech, plus similar adjectives); every word was then reviewed against its meaning:
   639 words kept WordNet antonyms, 363 got hand-written standard opposites instead, 220 WordNet candidates were rejected (wrong sense), and words with no clear opposite have an empty list.
   Antonyms are single lowercase words of the same part of speech, never a synonym, the word itself, an inflection or a spelling variant. A negating prefix (*fallible* → *infallible*) is allowed.
4. `add_families.py` writes `families.json` (word -> up to 4 `{form, label, example, tip}`) into the `family` column (`user_version = 3`).
   Members mix inflections (irregular or spelling-changing ones, e.g. *withstood*, *abetted*) and common derivations (*-ly*, *-ity*, *-ation*, …) from the `forms` column, WordNet derivations and review. Labels: past, past with have, -ing, he/she/it, plural, more / most, as a noun, as a verb, describes a thing, how it's done, opposite.
   `tip` is only set when a form is tricky. Regular plurals and rare or technical derivations are left out, so many words have 0–2 members.
5. Tiers are then re-banded by rarity. The 500 most common survivors are tier 1, and the rest are split evenly into tiers 2–5.

## Rules the builder applies
- Single lowercase English words: nouns, verbs, adjectives and adverbs. No proper nouns.
- Tier comes from the `wordfreq` Zipf score: ≥4.0 → 1, ≥3.4 → 2, ≥2.8 → 3, ≥2.2 → 4, ≥1.6 → 5.
- Everyday words (Zipf ≥4.6: *sad*, *beautiful*) and very obscure words (<1.6) are left out.
- Tier 1 is capped at 500 words, sampled with a fixed seed. The other tiers keep every usable word.
- Concrete nouns are dropped: things, animals, food, places, body parts (WordNet categories, e.g. *car*, *port*).
  Abstract nouns and nouns for people are kept (*infamy*, *privation*, *dauber*).
- Jargon senses (chemistry, medicine, computing, …) are skipped. So are obsolete, archaic, dated, rare,
  slang and dialect senses.
- Vulgar and derogatory words are **kept**, since they are useful for describing something negative.
  Only slurs are dropped, both as words and as synonyms.
- The meaning and the example come from the same sense, taken from the word's first 3 main senses.
  The example is an editor-written usage example, or else a quotation from 1950 or later.
  Archaic spellings (ſ, thou, quoth…), verse and multi-line quotations are rejected.
- The word must have an origin and at least 2 synonyms (up to 3 are kept).
  Synonyms come only from the chosen sense (Wiktionary) and the first 3 WordNet senses plus similar adjectives.
  They must be the same part of speech and must not be spelling variants of the word (*endeavor*/*endeavour*).

Why there aren't more: the limit is how many words have complete data in Wiktionary, not file size.
Each row is under 1 KB. Most candidate words fail on synonyms or on having no usage example.

## Rebuild
```powershell
python -m venv .venv
.venv\Scripts\python -m pip install wordfreq nltk
.venv\Scripts\python -c "import nltk; nltk.download('wordnet')"
curl.exe -L -o kaikki-en.jsonl.gz https://kaikki.org/dictionary/English/kaikki.org-dictionary-English.jsonl.gz   # ~509 MB
.venv\Scripts\python build_words.py kaikki-en.jsonl.gz assets\words.db
.venv\Scripts\python apply_review.py assets\words.db review.json
.venv\Scripts\python add_antonyms.py assets\words.db antonyms.json
.venv\Scripts\python add_families.py assets\words.db families.json
.venv\Scripts\python -m unittest test_build_words test_apply_review test_add_antonyms test_add_families
```

## Schema
```sql
CREATE TABLE words (
  id INTEGER PRIMARY KEY NOT NULL,
  word TEXT NOT NULL UNIQUE, pos TEXT NOT NULL,
  ipa TEXT,                -- NULL when Wiktionary has no IPA
  meaning TEXT NOT NULL, example TEXT NOT NULL, etymology TEXT NOT NULL,
  synonyms TEXT NOT NULL,  -- JSON array of 2-3 strings
  antonyms TEXT NOT NULL DEFAULT '[]',  -- JSON array of 0-2 strings
  family TEXT NOT NULL DEFAULT '[]',    -- JSON array of 0-4 {form, label, example, tip}; tip is "" when not needed
  forms TEXT NOT NULL,     -- JSON array of {form, tags}
  zipf REAL NOT NULL, tier INTEGER NOT NULL
);
```
The app bundles `dataset/assets/words.db` directly (`app/build.gradle.kts` adds that folder as an assets source). `WordRepository` copies it to app storage after each install or update, and opens it read-only. A rebuild here is picked up by the next app build with no copying step.

## Attribution
- Wiktionary content via [kaikki.org](https://kaikki.org) / wiktextract: CC BY-SA 4.0.
- [WordNet 3.0](https://wordnet.princeton.edu/license-and-commercial-use), Princeton University: WordNet License.
- [wordfreq](https://github.com/rspeer/wordfreq) frequency data: CC BY-SA 4.0.
