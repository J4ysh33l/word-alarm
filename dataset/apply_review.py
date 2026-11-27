"""Apply hand/LLM review fixes (dataset/review.json) to words.db after build_words.py.

review.json: {"remove": {word: reason}, "set_synonyms": {word: [syn]}, "drop_synonyms": {word: [syn]},
              "replace_example": {word: sentence}}
Usage: python apply_review.py words.db review.json
"""
import json
import re
import sqlite3
import sys

from build_words import MIN_SYNONYMS, WORD_RE, is_spelling_variant


def example_ok(word, forms, sentence):
    """A replacement example must be one short line that actually uses the word or one of its forms."""
    if "\n" in sentence or len(sentence.split()) > 30:
        return False
    variants = {word, *forms}
    tokens = set(re.findall(r"[a-z]+", sentence.lower()))
    # also accept regular inflections the forms list may lack (endeavored, ostracizes)
    return bool(tokens & variants) or any(t.startswith(word[:-1]) and len(t) - len(word) <= 3 for t in tokens if len(word) > 4)


def apply(con, review):
    stats = {"removed": 0, "synonyms_dropped": 0, "removed_too_few_synonyms": 0, "examples_replaced": 0, "examples_rejected": []}
    for word in review.get("remove", {}):
        stats["removed"] += con.execute("DELETE FROM words WHERE word = ?", (word,)).rowcount
    replaced = review.get("set_synonyms", {})
    stats["synonyms_set"] = 0
    for word, syns in replaced.items():
        syns = [s for s in dict.fromkeys(s.strip().lower() for s in syns)
                if WORD_RE.match(s) and s != word and not is_spelling_variant(word, s)][:3]
        if len(syns) >= MIN_SYNONYMS:
            stats["synonyms_set"] += con.execute("UPDATE words SET synonyms = ? WHERE word = ?", (json.dumps(syns), word)).rowcount
    for word, drop in review.get("drop_synonyms", {}).items():
        row = con.execute("SELECT synonyms FROM words WHERE word = ?", (word,)).fetchone()
        if not row or word in replaced:  # a full replacement already supersedes the drops
            continue
        syns = [s for s in json.loads(row[0]) if s not in set(drop)]
        if len(syns) < MIN_SYNONYMS:
            con.execute("DELETE FROM words WHERE word = ?", (word,))
            stats["removed_too_few_synonyms"] += 1
        else:
            con.execute("UPDATE words SET synonyms = ? WHERE word = ?", (json.dumps(syns), word))
            stats["synonyms_dropped"] += 1
    for word, sentence in review.get("replace_example", {}).items():
        row = con.execute("SELECT forms FROM words WHERE word = ?", (word,)).fetchone()
        if not row:
            continue
        sentence = sentence.strip()
        if example_ok(word, [f["form"] for f in json.loads(row[0])], sentence):
            con.execute("UPDATE words SET example = ? WHERE word = ?", (sentence, word))
            stats["examples_replaced"] += 1
        else:
            stats["examples_rejected"].append(word)
    return stats


def retier(con, tier1_size=500):
    """Re-band survivors by rarity: the most common tier1_size words are tier 1, the rest split evenly into 2-5."""
    words = [w for (w,) in con.execute("SELECT word FROM words ORDER BY zipf DESC, word")]
    rest = words[tier1_size:]
    for i, w in enumerate(words):
        tier = 1 if i < tier1_size else 2 + min(3, (i - tier1_size) * 4 // max(1, len(rest)))
        con.execute("UPDATE words SET tier = ? WHERE word = ?", (tier, w))


if __name__ == "__main__":
    db, review_path = sys.argv[1], sys.argv[2]
    con = sqlite3.connect(db)
    stats = apply(con, json.load(open(review_path, encoding="utf-8")))
    retier(con)
    con.commit()
    con.execute("VACUUM")
    for t, n in con.execute("SELECT tier, COUNT(*) FROM words GROUP BY tier"):
        print(f"tier {t}: {n}")
    print(json.dumps(stats, indent=1))
