"""Add a short "word family" (up to 4 related forms, each with a label and an example) to words.db from the reviewed dataset/families.json.

families.json: {word: [{"form", "label", "example", "tip"}]} with 0-4 members per word (every word of the db is listed; [] = none).
Usage:
  python add_families.py words.db families.json            write the `family` column
  python add_families.py words.db --candidates out.txt     inflections + WordNet/rule-based derivations, the starting point for review
"""
import collections
import json
import re
import sqlite3
import sys

MAX_MEMBERS = 4
MAX_EXAMPLE_WORDS = 9
LABELS = ["past", "past with have", "-ing", "he/she/it", "plural", "more / most", "as a noun", "as a verb",
          "describes a thing", "how it's done", "opposite"]
FORM_RE = re.compile(r"^[a-z]{3,}$")


def clean(word, members):
    """Keep valid members only: known label, single lowercase form that is not the word, an example under 10 words that uses the form, at most 4."""
    out, seen = [], {word}
    for m in members:
        form = m.get("form", "").strip().lower()
        example = m.get("example", "").strip()
        tokens = re.findall(r"[a-z']+", example.lower())
        if (m.get("label") in LABELS and FORM_RE.match(form) and form not in seen
                and 3 <= len(tokens) <= MAX_EXAMPLE_WORDS and form in tokens):
            seen.add(form)
            out.append({"form": form, "label": m["label"], "example": example, "tip": (m.get("tip") or "").strip()})
    return out[:MAX_MEMBERS]


def apply(con, families):
    if "family" not in {r[1] for r in con.execute("PRAGMA table_info(words)")}:
        con.execute("ALTER TABLE words ADD COLUMN family TEXT NOT NULL DEFAULT '[]'")
    stats = {"words_set": 0, "unknown": [], "invalid_members": []}
    for word, members in families.items():
        if not con.execute("SELECT 1 FROM words WHERE word = ?", (word,)).fetchone():
            stats["unknown"].append(word)
            continue
        kept = clean(word, members)
        if len(kept) < min(len(members), MAX_MEMBERS):
            stats["invalid_members"].append(word)
        con.execute("UPDATE words SET family = ? WHERE word = ?", (json.dumps(kept, ensure_ascii=False), word))
        stats["words_set"] += 1
    con.execute("PRAGMA user_version = 3")
    return stats


POS = {"noun": "n", "verb": "v", "adj": "a", "adv": "r"}


def candidates(con):
    from nltk.corpus import wordnet as wn
    lines = []
    for word, pos, forms in con.execute("SELECT word, pos, forms FROM words ORDER BY word"):
        forms = json.loads(forms)
        infl = collections.OrderedDict()
        for f in forms:
            if set(f["tags"]) & {"uncommon", "proscribed", "UK"}:
                continue
            infl.setdefault("/".join(sorted(set(f["tags"]) - {"US", "especially"})), f["form"])
        found = collections.OrderedDict()
        for syn in wn.synsets(word, POS[pos])[:4]:
            for lemma in syn.lemmas():
                if lemma.name().lower() == word:
                    for d in lemma.derivationally_related_forms() + lemma.pertainyms():
                        n = d.name().lower()
                        if n.isalpha() and n != word:
                            found[n] = d.synset().pos().replace("s", "a")
        lines.append(f"{word}|{pos[0]}|{' '.join(f'{k}={v}' for k, v in infl.items())}|{' '.join(f'{k}:{v}' for k, v in found.items())}")
    return lines


if __name__ == "__main__":
    con = sqlite3.connect(sys.argv[1])
    if sys.argv[2] == "--candidates":
        open(sys.argv[3], "w", encoding="utf-8").write("\n".join(candidates(con)) + "\n")
    else:
        stats = apply(con, json.load(open(sys.argv[2], encoding="utf-8")))
        con.commit()
        con.execute("VACUUM")
        print(json.dumps(stats, indent=1))
