"""The parsers that have no column: who waits for a run, and who is archived for which reason."""

import pathlib
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import archive  # noqa: E402
import wiki_list  # noqa: E402
from common import Refused  # noqa: E402


def line(name="Old", reason="unmaintained", **other):
    one = {"name": name, "url": "https://example.org/old", "language": "C", "changed": "2012-05-01",
           "gives": "HTML", "reason": reason, "facts": "Puts no templates in",
           "looked": "2026-12-31", **other}
    return [one[field] for field in archive.Entry._fields]


def read(*lines, compared=("Sweble",)):
    return archive.read(list(lines), compared)


class TheLines(unittest.TestCase):
    def test_a_line_with_all_it_needs_is_taken(self):
        self.assertEqual("Old", read(line())[0].name)

    def test_a_reason_that_is_none_of_ours_is_refused(self):
        with self.assertRaisesRegex(Refused, "Old: few users is no reason"):
            read(line(reason="few users"))

    def test_a_line_without_facts_is_refused(self):
        with self.assertRaisesRegex(Refused, "Old needs"):
            read(line(facts=""))

    def test_unmaintained_is_three_years_without_a_change(self):
        read(line(changed="2023-12-31"))
        with self.assertRaisesRegex(Refused, "Old was changed on 2024-01-01"):
            read(line(changed="2024-01-01"))

    def test_unmaintained_needs_the_day_of_the_last_change(self):
        with self.assertRaisesRegex(Refused, "Old needs the day"):
            read(line(changed="unknown"))

    def test_another_reason_does_not_ask_how_old_a_parser_is(self):
        read(line(reason="one-purpose", changed="2026-12-01"),
             line("Newer", "other-input", changed="unknown"))

    def test_uses_names_a_parser_that_is_compared(self):
        read(line(reason="uses", facts="Reads by Sweble (`pom.xml`)"))
        with self.assertRaisesRegex(Refused, "Old: no parser that is compared"):
            read(line(reason="uses", facts="Reads by another one"))

    def test_gone_tells_of_a_web_archive(self):
        read(line(reason="gone", facts="404; the web archive has nothing"))
        with self.assertRaisesRegex(Refused, "Old: the facts tell of no web archive"):
            read(line(reason="gone", facts="404"))

    def test_below_the_bar_tells_of_both_tables_whatever_the_age(self):
        told = "For a page: puts no templates in. For a change: writes no wikitext"
        read(line(reason="below-the-bar", facts=told, changed="2026-12-01"))
        for one in told.split(". "):
            with self.assertRaisesRegex(Refused, "Old: the facts do not tell of both tables"):
                read(line(reason="below-the-bar", facts=one))

    def test_a_date_is_a_day(self):
        with self.assertRaisesRegex(Refused, "Old needs the day"):
            read(line(looked="December"))

    def test_nobody_is_there_twice_nor_among_those_that_were_run(self):
        with self.assertRaisesRegex(Refused, "Old is there twice"):
            read(line(), line())
        with self.assertRaisesRegex(Refused, "Sweble was run"):
            read(line("Sweble"))


class TheWikisList(unittest.TestCase):
    def test_an_entry_that_is_nowhere_is_refused(self):
        listed = [wiki_list.Line("Free", "Old one", "", "Old"),
                  wiki_list.Line("Free", "Lost", "", "Lost"),
                  wiki_list.Line("Free", "Sweble", "", "Sweble")]
        with self.assertRaisesRegex(Refused, "Lost of the wiki's list is neither"):
            archive.check_all_there(read(line()), listed, ["Sweble"])
        archive.check_all_there(read(line(), line("Lost")), listed, ["Sweble"])


class ThePage(unittest.TestCase):
    entries = read(line(), line("Young", "candidate", changed="2026-12-01", gives="a | b"),
                   line("Other", "other-input", changed="unknown"))

    def test_the_comparison_names_the_candidates_and_leads_to_the_others(self):
        told = archive.short(self.entries)
        self.assertIn("not run yet: Young", told)
        self.assertNotIn("Old", told)
        self.assertIn("(parser-archive.md)", told)
        self.assertIn("2 others", told)

    def test_without_candidates_the_archive_alone_is_told(self):
        self.assertNotIn("not run yet", archive.short(read(line())))

    def test_each_reason_has_a_table_of_its_own_with_the_month_of_the_last_change(self):
        page = archive.page(self.entries, "revision 1 of 2026-12-15")
        self.assertIn("| [Old](https://example.org/old) | HTML | C | 2012-05 | Puts no templates "
                      "in | 2026-12-31 |", page)
        self.assertIn("| [Young](https://example.org/old) | a \\| b | C | 2026-12 |", page)
        self.assertIn("| C | unknown |", page)
        self.assertNotIn("Its program is not to be had", page)
        self.assertLess(page.index("Young"), page.index("[Old]"))


if __name__ == "__main__":
    unittest.main()
