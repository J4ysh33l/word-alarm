"""Build dataset/words.db: the bundled offline word list for the app.

Sources (downloaded separately, see dataset/README.md):
  - Wiktionary via kaikki.org JSONL (meaning, origin, IPA, forms, example, synonyms)
  - WordNet via nltk (extra synonyms)
  - wordfreq (Zipf frequency -> rarity tier)

Usage: python build_words.py <kaikki-English.jsonl.gz> [out.db]
"""
import difflib
import gzip
import json
import random
import re
import sqlite3
import sys

POS_MAP = {"noun": "n", "verb": "v", "adj": "a", "adv": "r"}  # wiktionary pos -> wordnet pos
# Only slurs are dropped. Vulgar/derogatory words stay: they are useful for describing something negative.
SLUR_TAGS = {"slur", "ethnic"}
SKIP_SENSE_TAGS = {"obsolete", "archaic", "dated", "rare", "slang", "dialectal", "nonstandard", "form-of", "alt-of", "abbreviation", "misspelling"}
# Senses in these fields are jargon, not vocabulary for everyday expression.
JARGON_TOPICS = {"chemistry", "biology", "medicine", "anatomy", "zoology", "botany", "physics", "mathematics", "computing",
                 "programming", "sciences", "natural-sciences", "geology", "mineralogy", "pharmacology", "pathology",
                 "biochemistry", "genetics", "engineering", "electronics", "electrical-engineering", "physical-sciences",
                 "organic-chemistry", "cytology", "mycology", "entomology", "ichthyology", "ornithology", "astronomy"}
# WordNet noun categories that are concrete things (car, port, sunlight): no expressive value, dropped.
CONCRETE_NOUNS = {"noun.artifact", "noun.animal", "noun.plant", "noun.food", "noun.body", "noun.object",
                  "noun.substance", "noun.location", "noun.quantity", "noun.time", "noun.shape"}
ARCHAIC_TEXT = re.compile(r"ſ|\b(?i:thee|thou|thy|hath|doth|ye|quoth|methinks|'tis)\b")  # not global re.I: it case-folds ſ to s
FORM_TAGS = {"plural", "past", "participle", "present", "third-person", "comparative", "superlative"}
BAD_FORM_TAGS = {"alternative", "obsolete", "nonstandard", "colloquial", "dialectal", "archaic", "rare", "table-tags", "inflection-template"}
# Zipf lower bounds for tiers 1..5 (1 = useful but under-used, 5 = rare/hard). Below the last bound: too obscure.
TIER_BOUNDS = [(4.0, 1), (3.4, 2), (2.8, 3), (2.2, 4), (1.6, 5)]
MAX_ZIPF = 4.6  # above this the word is everyday vocabulary (sad, beautiful): nothing to learn
TIER1_CAP = 500
MIN_SYNONYMS = 2  # up to 3 are kept; 2 allowed so harder words with few listed synonyms still qualify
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


def is_slur(entry):
    for s in entry.get("senses", []):
        if SLUR_TAGS & set(s.get("tags", [])):
            return True
    names = [(c.get("name", "") if isinstance(c, dict) else str(c)).lower() for c in entry.get("categories", [])]
    return any("slur" in n for n in names)


def pick_example(sense):
    """Editor-written usage example, else a modern (1950+) quotation without archaic spelling."""
    best = None
    for e in sense.get("examples", []):
        t = e.get("text", "").strip()
        if not 15 <= len(t) <= 200 or "\n" in t or " / " in t or ARCHAIC_TEXT.search(t):  # \n, " / ": verse
            continue
        if e.get("type") == "example":
            return t
        year = re.match(r"\s*(\d{4})", e.get("ref", ""))
        if best is None and year and int(year.group(1)) >= 1950:
            best = t
    return best


def main_sense(entry):
    """A common sense with a real definition and its own example, so meaning and example match."""
    good = [s for s in entry.get("senses", [])
            if s.get("glosses") and len(s["glosses"][-1].split()) >= 3
            and not (SKIP_SENSE_TAGS & set(s.get("tags", []))) and not (JARGON_TOPICS & set(s.get("topics", [])))
            and "form_of" not in s and "alt_of" not in s]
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


def is_spelling_variant(a, b):
    """endeavor/endeavour, furor/furore, consistency/consistence: same word, not a synonym."""
    return difflib.SequenceMatcher(None, a, b).ratio() >= 0.8


def collect_synonyms(word, entry, sense, wordnet_lookup, zipf_of, blocked, same_pos=lambda w, p: True):
    # Only the chosen sense's synonyms and WordNet's closest senses: other senses give wrong ones (bleeding -> "curse").
    p = POS_MAP[entry["pos"]]
    cands = [x.get("word", "") for x in sense.get("synonyms", [])] + wordnet_lookup(word, p)
    out = []
    for c in cands:
        c = c.strip().lower()
        if (WORD_RE.match(c) and c != word and c not in blocked and c not in out and zipf_of(c) > 1.5
                and same_pos(c, p) and not is_spelling_variant(word, c)):
            out.append(c)
    return out  # trimmed to 3 after offensive words are known (see finalize_synonyms)


def finalize_synonyms(row, slurs):
    """Drop slur synonyms and keep up to 3; None if fewer than MIN_SYNONYMS remain."""
    syns = [s for s in json.loads(row["synonyms"]) if s not in slurs][:3]
    if len(syns) < MIN_SYNONYMS:
        return None
    return {**row, "synonyms": json.dumps(syns)}


def build_row(entry, zipf_of, wordnet_lookup, noun_kind=lambda w: None, same_pos=lambda w, p: True):
    """Return a row dict for a usable entry, or None. noun_kind(word) -> WordNet lexname of its main noun sense."""
    word = entry.get("word", "")
    if entry.get("lang_code") != "en" or entry.get("pos") not in POS_MAP or not WORD_RE.match(word):
        return None
    zipf = zipf_of(word)
    tier = tier_for(zipf)
    if tier is None or is_slur(entry):
        return None
    if entry["pos"] == "noun" and noun_kind(word) in CONCRETE_NOUNS:
        return None
    sense = main_sense(entry)
    if sense is None:
        return None
    ipa, ety, example = pick_ipa(entry), clean_etymology(entry.get("etymology_text")), pick_example(sense)
    if not ety:  # IPA is optional: the app's TTS can pronounce any word
        return None
    forms = pick_forms(entry, word)
    syns = collect_synonyms(word, entry, sense, wordnet_lookup, zipf_of, {f["form"] for f in forms}, same_pos)
    if len(syns) < MIN_SYNONYMS:
        return None
    return {"word": word, "pos": entry["pos"], "ipa": ipa, "meaning": sense["glosses"][-1],
            "example": example, "etymology": ety, "synonyms": json.dumps(syns),
            "forms": json.dumps(forms), "zipf": round(zipf, 2), "tier": tier}


SCHEMA = """
CREATE TABLE words (
  id INTEGER PRIMARY KEY NOT NULL,
  word TEXT NOT NULL UNIQUE,
  pos TEXT NOT NULL,
  ipa TEXT,                -- NULL when Wiktionary has no IPA
  meaning TEXT NOT NULL,
  example TEXT NOT NULL,
  etymology TEXT NOT NULL,
  synonyms TEXT NOT NULL,  -- JSON array of 2-3 strings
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
    zipf_of = lambda w: zipf_frequency(w, "en")
    def wordnet_lookup(w, p):
        sets = wn.synsets(w, pos=p)[:3]
        sets += [sim for s in sets[:2] for sim in s.similar_tos()]  # adjective near-synonyms
        return [l.name().replace("_", " ") for s in sets for l in s.lemmas()]
    def noun_kind(w):
        ss = wn.synsets(w, pos="n")
        return ss[0].lexname() if ss else None
    def same_pos(w, p):  # adjective satellites ("s") count as adjectives
        return bool(wn.synsets(w, pos=p)) or (p == "a" and bool(wn.synsets(w, pos="s")))

    rows, slurs = {}, set()
    with gzip.open(src, "rt", encoding="utf-8") as f:
        for line in f:
            entry = json.loads(line)
            if entry.get("lang_code") == "en" and is_slur(entry):
                slurs.add(entry.get("word", "").lower())
            if entry.get("word") in rows:  # first (main) usable entry per word wins
                continue
            row = build_row(entry, zipf_of, wordnet_lookup, noun_kind, same_pos)
            if row:
                rows[row["word"]] = row

    by_tier = {t: [] for _, t in TIER_BOUNDS}
    for word, row in rows.items():
        row = finalize_synonyms(row, slurs)
        if row and word not in slurs:  # word may be flagged by a later entry (other POS)
            by_tier[row["tier"]].append(row)

    rng = random.Random(42)  # deterministic sample so rebuilds are stable
    con = sqlite3.connect(out)
    con.executescript("DROP TABLE IF EXISTS words;" + SCHEMA)
    for tier, rows in by_tier.items():
        if tier == 1:  # tier 1 is capped; harder tiers keep every usable word
            rows = rng.sample(rows, min(TIER1_CAP, len(rows)))
        con.executemany("INSERT INTO words (word,pos,ipa,meaning,example,etymology,synonyms,forms,zipf,tier) "
                        "VALUES (:word,:pos,:ipa,:meaning,:example,:etymology,:synonyms,:forms,:zipf,:tier)", rows)
        print(f"tier {tier}: {len(rows)} words (of {len(by_tier[tier])} usable)")
    con.execute("PRAGMA user_version = 1")
    con.commit()
    con.execute("VACUUM")
    con.close()


if __name__ == "__main__":
    main(sys.argv)
