# Word dataset

`words.db` is the offline word list the app bundles (SQLite, `PRAGMA user_version = 1`, ~3 MB).
It holds one row per word with meaning, example sentence, origin, IPA, inflected forms,
3 synonyms, Zipf frequency and a rarity `tier` (1 = common/easy … 5 = rare/hard).
The tier is the points multiplier.

Current build: 4,383 words (tier 1: 941, tier 2: 1000, tier 3: 1000, tier 4: 925, tier 5: 517).

## Rules the builder applies
- Single lowercase English words (noun, verb, adjective, adverb), no proper nouns.
- Tier from `wordfreq` Zipf: ≥4.5 → 1, ≥3.8 → 2, ≥3.2 → 3, ≥2.6 → 4, ≥1.8 → 5. Words that are too basic (≥5.5) or too obscure (<1.8) are left out.
- The meaning and the example come from the same sense, taken from the word's first 3 main senses. Only editor-written usage examples are used, not old quotations.
- Must have IPA, an origin and ≥3 synonyms (Wiktionary first, then WordNet).
- Words or synonyms tagged vulgar/offensive/derogatory/slur anywhere in Wiktionary are dropped.
- At most 1,000 words per tier, sampled with a fixed seed so rebuilds are stable.

## Rebuild
```powershell
python -m venv .venv
.venv\Scripts\python -m pip install wordfreq nltk
.venv\Scripts\python -c "import nltk; nltk.download('wordnet')"
curl.exe -L -o kaikki-en.jsonl.gz https://kaikki.org/dictionary/English/kaikki.org-dictionary-English.jsonl.gz   # ~509 MB
.venv\Scripts\python build_words.py kaikki-en.jsonl.gz words.db --per-tier 1000
.venv\Scripts\python -m unittest test_build_words
```

## Schema
```sql
CREATE TABLE words (
  id INTEGER PRIMARY KEY NOT NULL,
  word TEXT NOT NULL UNIQUE, pos TEXT NOT NULL, ipa TEXT NOT NULL,
  meaning TEXT NOT NULL, example TEXT NOT NULL, etymology TEXT NOT NULL,
  synonyms TEXT NOT NULL,  -- JSON array of 3 strings
  forms TEXT NOT NULL,     -- JSON array of {form, tags}
  zipf REAL NOT NULL, tier INTEGER NOT NULL
);
```
To ship it, copy `words.db` to `app/src/main/assets/` and open it with Room's `createFromAsset("words.db")`. The Room entity must match this schema exactly.

## Attribution
- Wiktionary content via [kaikki.org](https://kaikki.org) / wiktextract: CC BY-SA 4.0.
- [WordNet 3.0](https://wordnet.princeton.edu/license-and-commercial-use), Princeton University: WordNet License.
- [wordfreq](https://github.com/rspeer/wordfreq) frequency data: CC BY-SA 4.0.
