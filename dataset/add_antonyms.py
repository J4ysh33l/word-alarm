"""Add antonyms to words.db from the reviewed map dataset/antonyms.json.

antonyms.json: {word: [antonym, ...]} with 0-2 antonyms per word (every word of the db is listed; [] = none).
Usage:
  python add_antonyms.py words.db antonyms.json            write the `antonyms` column
  python add_antonyms.py words.db --candidates out.json    WordNet antonym candidates, the starting point for review
"""
import json
import sqlite3
import sys

import difflib
import os

from build_words import WORD_RE

MAX_ANTONYMS = 2
POS = {"noun": "n", "verb": "v", "adj": "a", "adv": "r"}


def is_variant(word, other):
    """Spelling variant or inflection (endeavor/endeavour, abridged/abridge). A negating prefix (fallible/infallible) is a real antonym, not a variant."""
    same_start = len(os.path.commonprefix([word, other])) >= 4
    return same_start and difflib.SequenceMatcher(None, word, other).ratio() >= 0.8


def clean(word, forms, synonyms, antonyms):
    """Keep only single lowercase words that are not the word, a form of it, a spelling variant or a synonym."""
    bad = {word, *forms, *synonyms}
    out = [a for a in dict.fromkeys(a.strip().lower() for a in antonyms)
           if WORD_RE.match(a) and a not in bad and not is_variant(word, a)]
    return out[:MAX_ANTONYMS]


def apply(con, antonyms):
    if "antonyms" not in {r[1] for r in con.execute("PRAGMA table_info(words)")}:
        con.execute("ALTER TABLE words ADD COLUMN antonyms TEXT NOT NULL DEFAULT '[]'")
    stats = {"words_set": 0, "unknown": [], "dropped": []}
    for word, ants in antonyms.items():
        row = con.execute("SELECT forms, synonyms FROM words WHERE word = ?", (word,)).fetchone()
        if not row:
            stats["unknown"].append(word)
            continue
        kept = clean(word, [f["form"] for f in json.loads(row[0])], json.loads(row[1]), ants)
        if len(kept) < len(ants[:MAX_ANTONYMS]):
            stats["dropped"].append(word)
        con.execute("UPDATE words SET antonyms = ? WHERE word = ?", (json.dumps(kept), word))
        stats["words_set"] += 1
    con.execute("PRAGMA user_version = 2")
    return stats


def candidates(con):
    """WordNet antonyms of the word's lemma in its first 3 senses of the same pos, plus (adjectives) of similar adjectives."""
    from nltk.corpus import wordnet as wn
    out = {}
    for word, pos in con.execute("SELECT word, pos FROM words ORDER BY id"):
        found = []
        for syn in wn.synsets(word, POS[pos])[:3]:
            lemmas = [l for l in syn.lemmas() if l.name().lower() == word]
            for sim in ([syn] + (syn.similar_tos() if pos == "adj" else [])):
                for l in (lemmas if sim is syn else sim.lemmas()):
                    found += [a.name().lower() for a in l.antonyms()]
        out[word] = list(dict.fromkeys(found))
    return out


if __name__ == "__main__":
    con = sqlite3.connect(sys.argv[1])
    if sys.argv[2] == "--candidates":
        json.dump(candidates(con), open(sys.argv[3], "w", encoding="utf-8"), indent=0)
    else:
        stats = apply(con, json.load(open(sys.argv[2], encoding="utf-8")))
        con.commit()
        con.execute("VACUUM")
        print(json.dumps(stats, indent=1))
