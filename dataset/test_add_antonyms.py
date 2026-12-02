import json
import sqlite3
import unittest

from add_antonyms import apply, clean
from build_words import SCHEMA


def db():
    con = sqlite3.connect(":memory:")
    con.executescript(SCHEMA)
    for w, syns in [("fallible", ["imperfect", "erring"]), ("accelerate", ["speed", "quicken"]), ("abridged", ["cut", "shortened"])]:
        con.execute("INSERT INTO words (word,pos,ipa,meaning,example,etymology,synonyms,forms,zipf,tier) VALUES (?,?,?,?,?,?,?,?,?,?)",
                    (w, "adj", None, "m", "e", "x", json.dumps(syns), "[]", 3.0, 2))
    return con


class TestAddAntonyms(unittest.TestCase):
    def test_clean_drops_synonyms_self_and_variants(self):
        self.assertEqual(clean("fallible", [], ["imperfect"], ["imperfect", "fallible", "Infallible", "unerring", "x y"]), ["infallible", "unerring"])
        self.assertEqual(clean("endeavor", [], [], ["endeavour", "abstain"]), ["abstain"])  # spelling variant
        self.assertEqual(clean("abridged", ["abridge"], [], ["abridge", "full", "whole", "complete"]), ["full", "whole"])  # form, max 2

    def test_negating_prefix_is_a_real_antonym(self):
        self.assertEqual(clean("accelerate", [], [], ["decelerate"]), ["decelerate"])

    def test_apply_adds_column_and_version(self):
        con = db()
        stats = apply(con, {"fallible": ["infallible"], "abridged": [], "missing": ["x"]})
        rows = dict(con.execute("SELECT word, antonyms FROM words"))
        self.assertEqual(json.loads(rows["fallible"]), ["infallible"])
        self.assertEqual(json.loads(rows["abridged"]), [])
        self.assertEqual(json.loads(rows["accelerate"]), [])  # default
        self.assertEqual(stats["unknown"], ["missing"])
        self.assertEqual(con.execute("PRAGMA user_version").fetchone()[0], 2)
        apply(con, {"fallible": ["infallible"]})  # re-runnable

    def test_bundled_data_is_consistent(self):
        data = json.load(open("antonyms.json", encoding="utf-8"))
        con = sqlite3.connect("assets/words.db")
        words = {w for (w,) in con.execute("SELECT word FROM words")}
        self.assertEqual(set(data), words)
        for w, a in data.items():
            self.assertLessEqual(len(a), 2)
            self.assertEqual(clean(w, [], [], a), a)


if __name__ == "__main__":
    unittest.main()
