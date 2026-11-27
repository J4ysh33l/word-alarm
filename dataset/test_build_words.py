import json
import unittest

from build_words import build_row, clean_etymology, finalize_synonyms, is_spelling_variant, pick_forms, tier_for

ZIPF = {"ephemeral": 3.3, "fleeting": 3.4, "transient": 3.3, "brief": 4.6, "momentary": 2.9}


def entry(**kw):
    e = {"word": "ephemeral", "lang_code": "en", "pos": "adj",
         "sounds": [{"ipa": "/ɪˈfɛm(ə)ɹəl/"}],
         "etymology_text": "Etymology tree\nAncient Greek ἐφήμερος\nFrom Ancient Greek ἐφήμερος (ephḗmeros, “lasting a day”).",
         "senses": [{"glosses": ["Lasting for a short period of time."], "synonyms": [{"word": "fleeting"}, {"word": "transient"}],
                     "examples": [{"type": "example", "text": "Fame in the internet age is often ephemeral."}]}],
         "forms": [{"form": "more ephemeral", "tags": ["comparative"]}]}
    e.update(kw)
    return e


def build(e, wordnet=("brief", "momentary")):
    return build_row(e, lambda w: ZIPF.get(w, 0), lambda w, p: list(wordnet))


class TestBuildWords(unittest.TestCase):
    def test_tiers(self):
        self.assertEqual(tier_for(4.2), 1)
        self.assertEqual(tier_for(3.3), 3)
        self.assertEqual(tier_for(1.9), 5)
        self.assertIsNone(tier_for(1.0))   # too obscure
        self.assertIsNone(tier_for(5.0))   # everyday word (sad, beautiful)

    def test_etymology_drops_tree(self):
        self.assertEqual(clean_etymology(entry()["etymology_text"]),
                         "From Ancient Greek ἐφήμερος (ephḗmeros, “lasting a day”).")
        self.assertIsNone(clean_etymology(None))

    def test_forms_keep_inflections_only(self):
        e = {"forms": [{"form": "runs", "tags": ["present", "third-person"]}, {"form": "ran", "tags": ["past"]},
                       {"form": "rin", "tags": ["alternative", "dialectal"]}, {"form": "glossary", "tags": ["inflection-template"]}]}
        self.assertEqual([f["form"] for f in pick_forms(e, "run")], ["runs", "ran"])

    def test_full_row(self):
        row = build(entry())
        self.assertEqual(row["tier"], 3)
        self.assertEqual(json.loads(finalize_synonyms(row, set())["synonyms"]), ["fleeting", "transient", "brief"])
        self.assertEqual(row["meaning"], "Lasting for a short period of time.")

    def test_offensive_synonym_dropped(self):
        row = build(entry())
        self.assertEqual(json.loads(finalize_synonyms(row, {"brief"})["synonyms"]), ["fleeting", "transient", "momentary"])
        self.assertIsNone(finalize_synonyms(row, {"brief", "momentary", "transient"}))
        self.assertEqual(json.loads(finalize_synonyms(row, set())["synonyms"]), ["fleeting", "transient", "brief"])

    def test_example_must_match_meaning(self):
        e = entry()
        e["senses"] = [{"glosses": ["A monster or bogey figure."]},  # no example -> skipped
                       {"glosses": ["Dried nasal mucus, a bogey."], "examples": [{"type": "example", "text": "Don't pick boogers in public."}]}]
        self.assertEqual(build(e, wordnet=("brief", "momentary", "fleeting"))["meaning"],"Dried nasal mucus, a bogey.")

    def test_rejects(self):
        self.assertIsNone(build(entry(senses=[{"glosses": ["Damn."], "examples": [{"text": "It isn't worth a darn."}]}])))
        self.assertIsNotNone(build(entry(), wordnet=()))  # 2 synonyms is enough
        lone = entry()
        lone["senses"][0]["synonyms"] = [{"word": "fleeting"}]
        self.assertIsNone(build(lone, wordnet=()))  # 1 synonym is not
        self.assertIsNone(build(entry(etymology_text=None)))  # no origin
        self.assertIsNone(build(entry(sounds=[]))["ipa"])     # IPA optional
        self.assertIsNone(build(entry(pos="name")))    # proper noun
        bad = entry()
        bad["senses"][0]["tags"] = ["slur"]
        self.assertIsNone(build(bad))
        jargon = entry()
        jargon["senses"][0]["topics"] = ["chemistry"]
        self.assertIsNone(build(jargon))
        noun = entry(pos="noun")
        self.assertIsNone(build_row(noun, lambda w: ZIPF.get(w, 0), lambda w, p: ["brief", "momentary"], lambda w: "noun.artifact"))
        self.assertIsNotNone(build_row(noun, lambda w: ZIPF.get(w, 0), lambda w, p: ["brief", "momentary"], lambda w: "noun.feeling"))

    def test_spelling_variants_not_synonyms(self):
        self.assertTrue(is_spelling_variant("endeavor", "endeavour"))
        self.assertTrue(is_spelling_variant("consistency", "consistence"))
        self.assertFalse(is_spelling_variant("ephemeral", "fleeting"))

    def test_vulgar_kept(self):
        e = entry()
        e["senses"][0]["tags"] = ["vulgar", "derogatory"]
        self.assertIsNotNone(build(e))

    def test_quotations(self):
        q = lambda ref, text: entry(senses=[{"glosses": ["Lasting for a short period of time."],
                                             "synonyms": [{"word": "fleeting"}],
                                             "examples": [{"type": "quotation", "ref": ref, "text": text}]}])
        self.assertIsNotNone(build(q("1994, A. Writer, Book:", "Their friendship proved ephemeral.")))
        self.assertIsNone(build(q("1820, Old Writer, Book:", "Their friendship proved ephemeral.")))
        self.assertIsNone(build(q("1990, A. Writer, Book:", "Thy friendship proved ephemeral.")))


if __name__ == "__main__":
    unittest.main()
