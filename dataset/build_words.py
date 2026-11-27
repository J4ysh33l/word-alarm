"""Build dataset/words.db: the bundled offline word list for the app.

Sources (downloaded separately, see dataset/README.md):
  - Wiktionary via kaikki.org JSONL (meaning, origin, IPA, forms, example, synonyms)
  - WordNet via nltk (extra synonyms)
  - wordfreq (Zipf frequency -> rarity tier)

Usage: python build_words.py <kaikki-English.jsonl.gz> [out.db] [--per-tier N]
"""
import gzip
import json
import random
import re
import sqlite3
import sys

POS_MAP = {"noun": "n", "verb": "v", "adj": "a", "adv": "r"}  # wiktionary pos -> wordnet pos
BAD_TAGS = {"vulgar", "offensive", "derogatory", "slur", "ethnic", "pejorative"}
SKIP_SENSE_TAGS = {"obsolete", "archaic", "dated", "rare", "slang", "dialectal", "nonstandard", "form-of", "alt-of", "abbreviation", "misspelling"}
FORM_TAGS = {"plural", "past", "participle", "present", "third-person", "comparative", "superlative"}
BAD_FORM_TAGS = {"alternative", "obsolete", "nonstandard", "colloquial", "dialectal", "archaic", "rare", "table-tags", "inflection-template"}
# Zipf lower bounds for tiers 1..5 (1 = common/easy, 5 = rare/hard). Below the last bound: too obscure.
TIER_BOUNDS = [(4.5, 1), (3.8, 2), (3.2, 3), (2.6, 4), (1.8, 5)]
MAX_ZIPF = 5.5  # above this the word is too basic to teach
WORD_RE = re.compile(r"^[a-z]{3,}$")


def tier_for(zipf):
    if zipf >= MAX_ZIPF:
        return None
    for bound, tier in TIER_BOUNDS:
        if zipf >= bound:
            return tier
    return None


def clean_etymology(text):
    """Drop kaikki's 'Etymology tree' preamble and keep the prose explanation."""
    if not text:
        return None
    lines = [l.strip() for l in text.split("\n") if l.strip()]
    if lines and lines[0] == "Etymology tree":
        prose = [l for l in lines if len(l.split()) >= 5]
        lines = prose
    out = " ".join(lines).strip()
    if len(out) < 15:
        return None
    return out if len(out) <= 600 else out[:597].rsplit(" ", 1)[0] + "..."


def is_offensive(entry):
    for s in entry.get("senses", []):
        if BAD_TAGS & set(s.get("tags", [])):
            return True
    names = [(c.get("name", "") if isinstance(c, dict) else str(c)).lower() for c in entry.get("categories", [])]
    return any(w in n for n in names for w in ("offensive", "vulgar", "slur", "swear"))


def pick_example(sense):
    # Editor-written usage examples only: quotations are often archaic ("ſ", old spelling).
    exs = [e["text"].strip() for e in sense.get("examples", [])
           if e.get("type") == "example" and 15 <= len(e.get("text", "").strip()) <= 200]
    return exs[0] if exs else None


def main_sense(entry):
    """A common sense with a real definition and its own example, so meaning and example match."""
    good = [s for s in entry.get("senses", [])
            if s.get("glosses") and len(s["glosses"][-1].split()) >= 3
            and not (SKIP_SENSE_TAGS & set(s.get("tags", []))) and "form_of" not in s and "alt_of" not in s]
    for s in good[:3]:  # later senses tend to be niche or regional
        if pick_example(s):
            return s
    return None


def pick_forms(entry, word):
    seen, out = set(), []
    for f in entry.get("forms", []):
        tags, form = set(f.get("tags", [])), f.get("form", "")
        if not WORD_RE.match(form) or form == word or form in seen:
            continue
        if tags & FORM_TAGS and not tags & BAD_FORM_TAGS:
            seen.add(form)
            out.append({"form": form, "tags": sorted(tags)})
    return out


def pick_ipa(entry):
    for s in entry.get("sounds", []):
        if s.get("ipa"):
            return s["ipa"]
    return None


def collect_synonyms(word, entry, sense, wordnet_lookup, zipf_of, blocked):
    cands = [x.get("word", "") for x in sense.get("synonyms", [])]
    cands += [x.get("word", "") for x in entry.get("synonyms", [])]
    cands += wordnet_lookup(word, POS_MAP[entry["pos"]])
    out = []
    for c in cands:
        c = c.strip().lower()
        if WORD_RE.match(c) and c != word and c not in blocked and c not in out and zipf_of(c) > 1.5:
            out.append(c)
    return out  # trimmed to 3 after offensive words are known (see finalize_synonyms)


def finalize_synonyms(row, offensive):
    """Drop offensive synonyms and keep 3; None if fewer than 3 remain."""
    syns = [s for s in json.loads(row["synonyms"]) if s not in offensive][:3]
    if len(syns) < 3:
        return None
    return {**row, "synonyms": json.dumps(syns)}


def build_row(entry, zipf_of, wordnet_lookup):
    """Return a row dict for a usable entry, or None."""
    word = entry.get("word", "")
    if entry.get("lang_code") != "en" or entry.get("pos") not in POS_MAP or not WORD_RE.match(word):
        return None
    zipf = zipf_of(word)
    tier = tier_for(zipf)
    if tier is None or is_offensive(entry):
        return None
    sense = main_sense(entry)
    if sense is None:
        return None
    ipa, ety, example = pick_ipa(entry), clean_etymology(entry.get("etymology_text")), pick_example(sense)
    if not (ipa and ety):
        return None
    forms = pick_forms(entry, word)
    syns = collect_synonyms(word, entry, sense, wordnet_lookup, zipf_of, {f["form"] for f in forms})
    if len(syns) < 3:
        return None
    return {"word": word, "pos": entry["pos"], "ipa": ipa, "meaning": sense["glosses"][-1],
            "example": example, "etymology": ety, "synonyms": json.dumps(syns),
            "forms": json.dumps(forms), "zipf": round(zipf, 2), "tier": tier}


SCHEMA = """
CREATE TABLE words (
  id INTEGER PRIMARY KEY NOT NULL,
  word TEXT NOT NULL UNIQUE,
  pos TEXT NOT NULL,
  ipa TEXT NOT NULL,
  meaning TEXT NOT NULL,
  example TEXT NOT NULL,
  etymology TEXT NOT NULL,
  synonyms TEXT NOT NULL,  -- JSON array of 3 strings
  forms TEXT NOT NULL,     -- JSON array of {form, tags}
  zipf REAL NOT NULL,
  tier INTEGER NOT NULL    -- 1 (common) .. 5 (rare); points multiplier
);
CREATE INDEX idx_words_tier ON words(tier);
"""


def main(argv):
    from nltk.corpus import wordnet as wn
    from wordfreq import zipf_frequency

    src = argv[1]
    out = argv[2] if len(argv) > 2 and not argv[2].startswith("--") else "words.db"
    per_tier = int(argv[argv.index("--per-tier") + 1]) if "--per-tier" in argv else 1000

    zipf_of = lambda w: zipf_frequency(w, "en")
    def wordnet_lookup(w, p):
        return [l.name().replace("_", " ") for s in wn.synsets(w, pos=p)[:3] for l in s.lemmas()]

    rows, offensive = {}, set()
    with gzip.open(src, "rt", encoding="utf-8") as f:
        for line in f:
            entry = json.loads(line)
            if entry.get("lang_code") == "en" and is_offensive(entry):
                offensive.add(entry.get("word", "").lower())
            if entry.get("word") in rows:  # first (main) usable entry per word wins
                continue
            row = build_row(entry, zipf_of, wordnet_lookup)
            if row:
                rows[row["word"]] = row

    by_tier = {t: [] for _, t in TIER_BOUNDS}
    for word, row in rows.items():
        row = finalize_synonyms(row, offensive)
        if row and word not in offensive:  # word may be flagged by a later entry (other POS)
            by_tier[row["tier"]].append(row)

    rng = random.Random(42)  # deterministic sample so rebuilds are stable
    con = sqlite3.connect(out)
    con.executescript("DROP TABLE IF EXISTS words;" + SCHEMA)
    for tier, rows in by_tier.items():
        rows = rng.sample(rows, min(per_tier, len(rows)))
        con.executemany("INSERT INTO words (word,pos,ipa,meaning,example,etymology,synonyms,forms,zipf,tier) "
                        "VALUES (:word,:pos,:ipa,:meaning,:example,:etymology,:synonyms,:forms,:zipf,:tier)", rows)
        print(f"tier {tier}: {len(rows)} words (of {len(by_tier[tier])} usable)")
    con.execute("PRAGMA user_version = 1")
    con.commit()
    con.execute("VACUUM")
    con.close()


if __name__ == "__main__":
    main(sys.argv)
