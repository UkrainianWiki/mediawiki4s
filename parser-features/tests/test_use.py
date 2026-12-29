"""Tests of use.py on made-up counts. No network."""

import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import use  # noqa: E402

NAMES = [{"kind": "call", "name": name, "wikis": ["smallwiki", "bigwiki"]} for name in "ab"]
WIKIS = {"smallwiki": "Wikipedias", "bigwiki": "Wikipedias", "xwiktionary": "Wiktionaries"}


def counted(wiki, pages, *names, date="20260102"):
    head = f"# wiki={wiki} date={date} pages={pages} scans=0 lacking=0"
    return "\n".join([head, "kind\tname\town\tall\tscans",
                      *("\t".join(map(str, one)) for one in names)]) + "\n"


def read(*texts, names=NAMES, wikis=WIKIS):
    with tempfile.TemporaryDirectory() as folder:
        for text in texts:
            head = dict(part.split("=") for part in text.split("\n")[0][2:].split())
            file = pathlib.Path(folder, f"{head['wiki']}-{head['date']}.tsv")
            file.write_text(text, encoding="utf-8")
        return use.read(pathlib.Path(folder), names, wikis)


SMALL = counted("smallwiki", 1000, ("call", "a", 10, 400, 0), ("call", "b", 0, 5, 0))
BIG = counted("bigwiki", 1000000, ("call", "a", 1, 9, 0), ("call", "b", 0, 300000, 0))


class Reading(unittest.TestCase):
    def test_the_pages_and_the_names_of_each_wiki(self):
        found = read(SMALL)["smallwiki"]
        self.assertEqual((found["pages"], found["date"]), (1000, "20260102"))
        self.assertEqual(found["names"]["call", "a"], {"own": 10, "all": 400, "scans": 0})

    def test_a_wiki_or_a_name_that_is_not_known_is_refused(self):
        with self.assertRaisesRegex(use.Refused, "otherwiki"):
            read(counted("otherwiki", 1))
        with self.assertRaisesRegex(use.Refused, "nosuch"):
            read(counted("smallwiki", 1, ("call", "nosuch", 1, 1, 0)))

    def test_two_counts_of_one_wiki_are_refused(self):
        with self.assertRaisesRegex(use.Refused, "twice"):
            read(SMALL, counted("smallwiki", 1000, date="20260201"))

    def test_a_library_needs_no_name(self):
        found = read(counted("smallwiki", 10, ("library", "mw.x", 0, 1, 0)))
        self.assertIn(("library", "mw.x"), found["smallwiki"]["names"])


class Ranking(unittest.TestCase):
    def test_the_largest_share_on_any_wiki_counts_and_nothing_is_added_up(self):
        counts = read(SMALL, BIG)
        self.assertEqual(use.largest(counts, ("call", "a")), (0.4, 400, "smallwiki"))
        self.assertEqual(use.largest(counts, ("call", "b")), (0.3, 300000, "bigwiki"))
        keys = [("call", "b"), ("call", "a"), ("call", "c")]
        self.assertEqual(use.ranked(counts, keys), [("call", "a"), ("call", "b"), ("call", "c")])

    def test_equal_ones_go_by_name(self):
        counts = read(counted("smallwiki", 10, ("call", "b", 1, 5, 0), ("call", "a", 1, 5, 0)))
        self.assertEqual(use.ranked(counts, [("call", "b"), ("call", "a")]),
                         [("call", "a"), ("call", "b")])

    def test_a_name_that_no_wiki_uses(self):
        self.assertIsNone(use.largest(read(SMALL), ("call", "c")))


class Cells(unittest.TestCase):
    def test_a_share_has_its_number_of_pages(self):
        counts = read(SMALL, BIG)
        self.assertEqual(use.cell(use.largest(counts, ("call", "a"))), "40% (400, smallwiki)")
        small = use.largest(read(BIG), ("call", "a"))
        self.assertEqual(use.cell(small), "<0.1% (9, bigwiki)")
        self.assertEqual(use.cell((0.0345, 3450, "bigwiki")), "3.5% (3,450, bigwiki)")
        self.assertEqual(use.cell(None), "–")

    def test_a_share_never_reads_as_all_when_some_lack_it(self):
        self.assertEqual(use.cell((0.9996, 9996, "bigwiki")), ">99.9% (9,996, bigwiki)")
        self.assertEqual(use.cell((1.0, 10, "smallwiki")), "100% (10, smallwiki)")

    def test_of_a_project_only_its_wikis_count(self):
        counts = read(SMALL, BIG)
        self.assertEqual(use.largest(counts, ("call", "a"), {"bigwiki"})[2], "bigwiki")


class Noticeable(unittest.TestCase):
    def test_one_page_in_a_hundred_and_at_least_a_hundred(self):
        def is_so(all_, pages):
            counts = read(counted("smallwiki", pages, ("call", "a", 0, all_, 0)))
            return use.is_noticeable(counts, ("call", "a"))
        self.assertTrue(is_so(100, 10000))
        self.assertFalse(is_so(99, 1000))
        self.assertFalse(is_so(100, 10001))
        self.assertFalse(use.is_noticeable(read(SMALL), ("call", "c")))


if __name__ == "__main__":
    unittest.main()
