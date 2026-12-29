"""Tests of names.py on two small made-up wikis. No network."""

import json
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import names  # noqa: E402

FIRST = {
    "general": {"wikiid": "firstwiki", "lang": "uk", "case": "first-letter", "git-hash": "abc"},
    "namespaces": {"0": {"id": 0, "name": ""}},
    "namespacealiases": [],
    "magicwords": [{"name": "if", "aliases": ["якщо", "if"], "case-sensitive": False}],
    "extensiontags": ["<ref>", "<poem>"],
    "functionhooks": ["if", "pagename", "ref"],
    "variables": ["pagename"],
    "doubleunderscores": ["notoc"],
    "protocols": ["https://"],
}
SECOND = {
    "general": {"wikiid": "secondwiki", "lang": "en", "case": "first-letter"},
    "namespaces": {},
    "namespacealiases": [],
    "magicwords": [{"name": "if", "aliases": ["if"], "case-sensitive": False}],
    "extensiontags": ["<ref>"],
    "functionhooks": ["if", "rare"],
    "variables": [],
    "doubleunderscores": ["notoc", "index"],
    "protocols": [],
}


def wiki(name, project="Wikipedias"):
    return names.Wiki(name, f"{name}.example.org", project, "", counted=True, kept=False)


class Joined(unittest.TestCase):
    def setUp(self):
        self.rows = {
            (row["kind"], row["name"]): row
            for row in names.joined({"firstwiki": FIRST, "secondwiki": SECOND})
        }

    def test_a_name_of_one_wiki_alone(self):
        self.assertEqual(self.rows["call", "rare"]["wikis"], ["secondwiki"])
        self.assertEqual(self.rows["tag", "poem"]["wikis"], ["firstwiki"])

    def test_a_function_and_a_variable_of_one_name_are_one_row(self):
        self.assertEqual(self.rows["call", "pagename"]["as"], ["function", "variable"])

    def test_a_tag_and_a_function_of_one_name_are_two_rows(self):
        self.assertEqual(self.rows["tag", "ref"]["wikis"], ["firstwiki", "secondwiki"])
        self.assertEqual(self.rows["call", "ref"]["as"], ["function"])

    def test_words_that_differ_by_language_are_one_name(self):
        self.assertEqual(self.rows["call", "if"]["wikis"], ["firstwiki", "secondwiki"])
        self.assertNotIn(("call", "якщо"), self.rows)

    def test_every_name_is_there_once(self):
        self.assertEqual(len(self.rows), 8)

    def test_a_name_without_a_group_goes_to_other(self):
        self.assertEqual(self.rows["call", "rare"]["group"], names.OTHER)
        self.assertNotEqual(self.rows["call", "if"]["group"], names.OTHER)


class Update(unittest.TestCase):
    def setUp(self):
        self.folder = tempfile.TemporaryDirectory()
        self.root = pathlib.Path(self.folder.name)
        self.addCleanup(self.folder.cleanup)
        self.asked = []

    def answers(self, given):
        def ask(host, params):
            self.asked.append((host, params))
            return given[host.split(".")[0]]

        return ask

    def update(self, given, wikis):
        names.update(self.root, wikis, self.answers(given), pause=lambda: None, today="2026-01-02")

    def test_keeps_the_answers_and_joins_them(self):
        self.update(
            {"firstwiki": {"query": FIRST}, "secondwiki": {"query": SECOND}},
            [wiki("firstwiki"), wiki("secondwiki")],
        )
        kept = json.loads((self.root / "siteinfo/firstwiki.json").read_text())
        self.assertEqual(kept["query"]["magicwords"], FIRST["magicwords"])
        self.assertNotIn("git-hash", kept["query"]["general"])
        rows = json.loads((self.root / "names.json").read_text())["names"]
        self.assertEqual(rows, names.joined({"firstwiki": FIRST, "secondwiki": SECOND}))
        self.assertEqual((self.root / "asked.txt").read_text(), "2026-01-02\n")

    def test_a_wiki_that_answers_with_an_error_stops_it_and_nothing_is_written(self):
        with self.assertRaisesRegex(names.Refused, "secondwiki"):
            self.update(
                {"firstwiki": {"query": FIRST}, "secondwiki": {"error": {"code": "readonly"}}},
                [wiki("firstwiki"), wiki("secondwiki")],
            )
        self.assertEqual(list(self.root.iterdir()), [])

    def test_a_wiki_that_is_not_the_one_asked_for_is_refused(self):
        with self.assertRaisesRegex(names.Refused, "firstwiki"):
            self.update({"firstwiki": {"query": SECOND}}, [wiki("firstwiki")])

    def test_a_section_that_is_missing_is_refused(self):
        without = {key: value for key, value in FIRST.items() if key != "variables"}
        with self.assertRaisesRegex(names.Refused, "variables"):
            self.update({"firstwiki": {"query": without}}, [wiki("firstwiki")])

    def test_a_wikisource_tells_the_namespaces_of_its_scans(self):
        scans = {"page": {"id": 104}, "index": {"id": 106}}
        self.update(
            {"firstwiki": {"query": {**FIRST, "proofreadnamespaces": scans}}},
            [wiki("firstwiki", names.WIKISOURCES)],
        )
        self.assertIn("proofreadinfo", self.asked[0][1]["meta"])
        kept = json.loads((self.root / "siteinfo/firstwiki.json").read_text())
        self.assertEqual(kept["query"]["proofreadnamespaces"], scans)

    def test_check_tells_a_list_that_is_not_of_the_answers(self):
        self.update({"firstwiki": {"query": FIRST}}, [wiki("firstwiki")])
        self.assertTrue(names.is_current(self.root, [wiki("firstwiki")]))
        (self.root / "names.json").write_text("{}")
        self.assertFalse(names.is_current(self.root, [wiki("firstwiki")]))


class Wikis(unittest.TestCase):
    def test_the_list_has_a_reason_for_every_wiki_that_is_counted(self):
        wikis = names.wikis_of(names.HERE)
        self.assertEqual(len([one for one in wikis if one.counted]), 30)
        self.assertEqual(len(wikis), 33)
        self.assertEqual([one.name for one in wikis if not one.reason], [])
        self.assertEqual(len({one.name for one in wikis}), 33)


if __name__ == "__main__":
    unittest.main()
