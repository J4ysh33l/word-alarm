import json
import sqlite3
import unittest

from apply_review import apply, example_ok, retier
from build_words import SCHEMA


def db():
    con = sqlite3.connect(":memory:")
    con.executescript(SCHEMA)
    for w, syns, forms in [("compare", ["liken", "equate"], []),
                           ("endeavor", ["endeavour", "strive", "attempt"], ["endeavored", "endeavoring"]),
                           ("doctrinaire", ["instructive", "dogmatic"], [])]:
        con.execute("INSERT INTO words (word,pos,ipa,meaning,example,etymology,synonyms,forms,zipf,tier) VALUES (?,?,?,?,?,?,?,?,?,?)",
                    (w, "verb", None, "m m m", "old example", "From x.", json.dumps(syns),
                     json.dumps([{"form": f, "tags": []} for f in forms]), 3.0, 2))
    return con


class TestApplyReview(unittest.TestCase):
    def test_apply(self):
        con = db()
        stats = apply(con, {"remove": {"compare": "everyday"},
                            "drop_synonyms": {"endeavor": ["endeavour"], "doctrinaire": ["instructive"]},
                            "replace_example": {"endeavor": "She endeavored to finish the marathon despite her injury.",
                                                "doctrinaire": "This sentence never uses the word."}})
        words = {r[0]: r for r in con.execute("SELECT word, synonyms, example FROM words")}
        self.assertNotIn("compare", words)
        self.assertNotIn("doctrinaire", words)  # 1 synonym left -> removed
        self.assertEqual(json.loads(words["endeavor"][1]), ["strive", "attempt"])
        self.assertTrue(words["endeavor"][2].startswith("She endeavored"))
        self.assertEqual(stats["removed_too_few_synonyms"], 1)

    def test_set_synonyms_supersedes_drops(self):
        con = db()
        apply(con, {"set_synonyms": {"doctrinaire": ["dogmatic", "rigid", "Inflexible", "doctrinair"]},
                    "drop_synonyms": {"doctrinaire": ["instructive", "dogmatic"]}})
        syns = json.loads(con.execute("SELECT synonyms FROM words WHERE word='doctrinaire'").fetchone()[0])
        self.assertEqual(syns, ["dogmatic", "rigid", "inflexible"])  # variant dropped, drops ignored

    def test_retier(self):
        con = db()
        for i in range(10):
            con.execute("INSERT INTO words (word,pos,meaning,example,etymology,synonyms,forms,zipf,tier) VALUES (?,?,?,?,?,?,?,?,?)",
                        (f"w{i}", "adj", "m", "e", "x", "[]", "[]", 4.0 - i * 0.2, 1))
        retier(con, tier1_size=2)
        tiers = [t for (t,) in con.execute("SELECT tier FROM words ORDER BY zipf DESC")]
        self.assertEqual(tiers[:2], [1, 1])
        self.assertEqual(sorted(set(tiers)), [1, 2, 3, 4, 5])
        self.assertEqual(tiers, sorted(tiers))  # rarer never gets an easier tier

    def test_example_ok(self):
        self.assertTrue(example_ok("ostracize", [], "The club ostracized him after the scandal."))
        self.assertFalse(example_ok("ostracize", [], "The club ignored him."))
        self.assertFalse(example_ok("swoon", [], "line one\nswoon"))


if __name__ == "__main__":
    unittest.main()
