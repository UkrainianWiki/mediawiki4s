import pathlib
import sys
import tempfile
import unittest

HERE = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))

import wiki_list
from common import Refused
from wiki_list import Entry, Line

# A made-up page in the form of the wiki's: marks of translators, rows between lines of any length, a
# row that begins as a cell, not as a head, and two entries of one name.
PAGE = """<languages/>
<translate><!--T:1--> A list, with a [https://no.example.org link] of no table.</translate>

== Parsers with a tree == <!--T:5-->

<translate>
=== Free software === <!--T:67-->
</translate>
{| border=1 class="wikitable sortable"
! <translate><!--T:6--> Name and link</translate>
! <translate><!--T:7--> Principal author(s)</translate>
|-
! [[Tree|The Tree]]
| [[User:ExampleUser|Example]]
| {{partial|<translate><!--T:9--> almost</translate>}}
|-----------------------
![https://a.example.org/tree A Tree]
| ExampleUser || Java || markup
|-----------------------
! [https://b.example.org/ B] <translate><!--T:8--> parser</translate>{{dead link}} {{Webarchive|url=https://web.example.org/2006/ |date=2006-01-15 }}
| ExampleUser || Java
|------------------
|[https://c.example.org c2html]
|[https://people.example.org ExampleUser]
|}

=== Proprietary === <!--T:68-->
{|
! Name and link
|-
! C || Delphi
|}

== Other parsers == <!--T:70-->
{|
! Name and link
! License
|-
! [https://a.example.org/other A Tree]
| see [https://no.example.org there]
|-
|}

== Related topics ==
* [https://no.example.org No parser]
"""
TREE, OTHER = "Parsers with a tree", "Other parsers"
ENTRIES = [
    Entry(f"{TREE}, Free software", "The Tree", ""),
    Entry(f"{TREE}, Free software", "A Tree", "https://a.example.org/tree"),
    Entry(f"{TREE}, Free software", "B parser", "https://b.example.org/"),
    Entry(f"{TREE}, Free software", "c2html", "https://c.example.org"),
    Entry(f"{TREE}, Proprietary", "C", ""),
    Entry(OTHER, "A Tree", "https://a.example.org/other")]


class WikiList(unittest.TestCase):
    def test_each_row_of_the_tables_is_an_entry(self):
        self.assertEqual(wiki_list.entries(PAGE), ENTRIES)

    def test_a_page_without_entries_is_refused(self):
        with self.assertRaisesRegex(Refused, "no entry"):
            wiki_list.entries("== A ==\n{|\n! Name\n|}")

    def test_the_file_keeps_the_names_that_were_written_by_hand(self):
        before = [Line(*ENTRIES[1], "Tree of A"), Line(*ENTRIES[5], "Other A"),
                  Line("x", "Gone", "https://gone.example.org", "Gone")]
        after = wiki_list.with_ours(ENTRIES, before)
        self.assertEqual([one.ours for one in after], ["", "Tree of A", "", "", "", "Other A"])
        with tempfile.TemporaryDirectory() as folder:
            path = pathlib.Path(folder) / "list.tsv"
            wiki_list.write(path, "7 of 2026-12-15", after)
            self.assertEqual(wiki_list.read(path), after)
            self.assertEqual(wiki_list.revision(path), "7 of 2026-12-15")

    def test_what_changed_since(self):
        before = [Line(*one, "") for one in ENTRIES]
        self.assertEqual(wiki_list.changes(before, ENTRIES), [])
        now = [ENTRIES[0], ENTRIES[1]._replace(name="A Bush"),
               ENTRIES[2]._replace(address="https://moved.example.org"), *ENTRIES[4:],
               Entry(OTHER, "New", "https://new.example.org")]
        self.assertEqual(wiki_list.changes(before, now), [
            "renamed: A Tree is A Bush (https://a.example.org/tree)",
            "moved: B parser is at https://moved.example.org, was at https://b.example.org/",
            "new: New (https://new.example.org)",
            "gone: c2html (https://c.example.org)"])

    def test_the_saved_list(self):
        saved = wiki_list.read(wiki_list.FILE)
        self.assertEqual(len(saved), 68)
        self.assertEqual(len({(one.name, one.address) for one in saved}), 68)
        self.assertRegex(wiki_list.revision(wiki_list.FILE), r"^\d+ of \d{4}-\d\d-\d\d$")
        self.assertEqual([one.name for one in saved if not one.ours], [])


if __name__ == "__main__":
    unittest.main()
