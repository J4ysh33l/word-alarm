import json
import sqlite3
import unittest

from add_families import LABELS, apply, clean
from build_words import SCHEMA


def member(form, label="past", example="She abetted the thief.", tip=""):
    return {"form": form, "label": label, "example": example, "tip": tip}


def db():
    con = sqlite3.connect(":memory:")
    con.executescript(SCHEMA)
    con.execute("INSERT INTO words (word,pos,ipa,meaning,example,etymology,synonyms,forms,zipf,tier) VALUES (?,?,?,?,?,?,?,?,?,?)",
                ("abet", "verb", None, "m", "e", "x", "[]", "[]", 3.0, 2))
    return con


class TestAddFamilies(unittest.TestCase):
    def test_clean_rejects_bad_members(self):
        good = member("abetted")
        bad = [member("abet"),                                           # the word itself
               member("abetted", "nonsense"),                            # unknown label
               member("abetter", example="She is a good abetter at all costs ok yes."),  # too long
               member("abettor", example="The thief had an accomplice."),  # example lacks the form
               member("ab")]                                             # not a word
        self.assertEqual(clean("abet", bad + [good, good]), [good])  # duplicate form dropped

    def test_max_four(self):
        ms = [member(f"abet{c}", example=f"She abet{c} it.") for c in "abcdef"]
        self.assertEqual(len(clean("abet", ms)), 4)

    def test_apply(self):
        con = db()
        stats = apply(con, {"abet": [member("abetted", tip=" The t doubles. ")], "ghost": []})
        fam = json.loads(con.execute("SELECT family FROM words").fetchone()[0])
        self.assertEqual(fam[0]["tip"], "The t doubles.")
        self.assertEqual(stats["unknown"], ["ghost"])
        self.assertEqual(con.execute("PRAGMA user_version").fetchone()[0], 3)

    def test_bundled_data_is_consistent(self):
        data = json.load(open("families.json", encoding="utf-8"))
        con = sqlite3.connect("assets/words.db")
        self.assertEqual(set(data), {w for (w,) in con.execute("SELECT word FROM words")})
        for w, ms in data.items():
            self.assertEqual(clean(w, ms), ms)
            self.assertTrue(all(m["label"] in LABELS for m in ms))


if __name__ == "__main__":
    unittest.main()
