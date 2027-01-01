"""Tables with a row for each parser."""

import json
import pathlib
import re
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import overview  # noqa: E402
from common import by_parser, marked, percent  # noqa: E402

DOCS = pathlib.Path(__file__).resolve().parent.parent.parent / "docs"


class ATurnedTable(unittest.TestCase):
    def test_each_parser_has_a_row_and_what_is_told_of_a_feature_stands_above(self):
        self.assertEqual("\n".join([
            "| Parser | A | B |", "| --- | --- | --- |", "| *Cases* | 3 | 4 |",
            "| P | a-p | b-p |", "| Q | a-q | b-q |"]),
            by_parser(["Cases"], ["P", "Q"], [("A", ["3"], ["a-p", "a-q"]),
                                              ("B", ["4"], ["b-p", "b-q"])]))

    def test_mediawikis_own_are_marked_off(self):
        self.assertEqual("[**Parsoid**](https://example.org)",
                         marked("Parsoid", "https://example.org"))
        self.assertEqual("**MediaWiki, classic**", marked("MediaWiki, classic"))
        self.assertEqual("[P](https://example.org)", marked("P", "https://example.org"))
        self.assertEqual("wikitext&#8203;parser", marked("wikitextparser"))


class ThePage(unittest.TestCase):
    """The turned tables of docs/parser-features.md against the JSON beside it."""
    page = (DOCS / "parser-features.md").read_text(encoding="utf-8")
    told = json.loads((DOCS / "parser-features.json").read_text(encoding="utf-8"))

    def cells(self, after, number=0):
        """The cells of a table behind a text, by the first word of its row and by its column, both
        without links and marks."""
        def plain(text):
            text = re.sub(r"(?<!!)\[([^\]]*)\]\([^)]*\)", r"\1", text)
            return re.sub(r"&#8203;|&nbsp;|\*", "", text.split("<br>")[0]).strip()
        tables = re.findall(r"(?:^\|.*\n)+", self.page[self.page.index(after):], re.M)
        heads, _, *rows = [re.split(r"(?<!\\)\|", line)[1:-1] for line in
                           tables[number].splitlines()]
        return {(plain(row[0]), plain(head)): cell.strip() for row in rows
                for head, cell in zip(heads, row, strict=True)}

    def test_the_first_tables(self):
        for kind, heading in overview.HEADINGS.items():
            cells = self.cells(f"### {heading}\n")
            groups = [one for one in self.told["glance"] if one["kind"] == kind]
            names = self.told["tables"][kind]["parsers"]
            self.assertEqual(names, list(dict.fromkeys(name for name, _ in cells)))
            for group in groups:
                for name in names:
                    self.assertEqual(overview.picture(group["cells"][name]),
                                     cells[name, overview.SHORT.get(group["group"], group["group"])])

    def test_the_features_of_each_group(self):
        seen = 0
        for one in self.told["overview"]:
            cells = self.cells(f'<a name="{overview.group_anchor(one["group"])}"></a>')
            for (name, feature), cell in cells.items():
                if feature == one["row"]:
                    words = overview.NOT_YET if feature == overview.WIKTIONARY \
                        else overview.words(one["cells"][name])
                    self.assertTrue(cell == words or cell.startswith(f"[{words}]("),
                                    (name, feature, cell))
                    seen += 1
        self.assertGreater(seen, 500)

    def test_the_official_tests(self):
        cells = self.cells(f"### {overview.TESTS_HEADING}\n")
        for name, suites in self.told["official"].items():
            for suite, share in suites.items():
                cell = cells[name, overview.SUITES[suite]]
                self.assertTrue(cell == "runs no Lua" if isinstance(share, str) else
                                cell.endswith(f"{share['passed']} of {share['of']}"), (name, cell))

    def test_the_sums_in_percent(self):
        names = [parser["name"] for parser in self.told["parsers"]]
        for number, language in enumerate(self.told["summary"]["by_area"]):
            cells = self.cells("### Cases right, by area\n", number)
            areas = {area: shares for area, _, shares in
                     self.told["summary"]["by_area"][language]}
            shown = {area for _, area in cells} - {"Parser"}
            self.assertTrue(shown <= areas.keys())
            for area in shown:
                rows = [cell for (_, head), cell in cells.items() if head == area]
                # Above are the number of cases and MediaWiki's two.
                self.assertEqual(list(map(percent, areas[area])), rows[3:])
                self.assertEqual("100 %", rows[1])
        self.assertIn("mediawiki4s", names)

    def test_the_trees_by_the_sort_of_the_text(self):
        cells = self.cells("The same by the sort of the text")
        for at, one in enumerate(self.told["trees"]["sorts"]):
            heads = list(dict.fromkeys(head for _, head in cells))[1:]
            for name, share in one["shares"].items():
                [cell] = [cell for (row, head), cell in cells.items()
                          if row.split(" ")[0] == name and head == heads[at]]
                if isinstance(share, float):
                    self.assertEqual(percent(share), cell)


if __name__ == "__main__":
    unittest.main()
