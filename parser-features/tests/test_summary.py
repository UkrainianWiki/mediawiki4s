"""Tests of summary.py on made-up results. No network."""

import pathlib
import sys
import unittest
import unittest.mock

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import summary  # noqa: E402


def case(number, name, expected="a", language="uk", control=False):
    return {"id": f"names/call-{name}-{language}{number}", "name": name, "text": f"{{{{{name}}}}}",
            "expected": expected, "language": language, "control": control}


def some(name, number=4, **more):
    return [case(n, name, **more) for n in range(number)]


def parser(name, right, cases, lacks=()):
    """One that is right in the first `right` cases of each name."""
    seen, cells = {}, {}
    for one in cases:
        key = one["name"], one["language"]
        seen[key] = seen.get(key, 0) + 1
        is_right = seen[key] <= right.get(one["name"], 0)
        cells[one["id"]] = ("same" if is_right else "other",
                            "yes" if one["name"] in lacks else "")
    return {"name": name, "version": "1", "cells": cells}


CASES = [*some("lc"), *some("time"), *some("invoke")]
GROUPS = {"lc": "Text", "time": "Dates", "invoke": "Lua modules"}
PARSER = parser("P", {"lc": 4, "time": 1}, CASES, lacks=["invoke"])


def used(pages, **names):
    return {"pages": pages,
            "names": {("call", name): {"all": all_} for name, all_ in names.items()}}


class ByArea(unittest.TestCase):
    def areas(self, cases, one, language="uk"):
        return summary.by_area(cases, lambda case: GROUPS[case["name"]], [one], language)

    def test_the_share_of_cases_that_are_right(self):
        self.assertEqual(self.areas(CASES, PARSER), [
            ("Text", 4, [1.0]), ("Dates", 4, [0.25]), ("Lua modules", 4, [0.0])])

    def test_controls_and_answers_that_tell_nothing_are_left_out(self):
        cases = [*some("lc"), *some("time", expected="0"), case(9, "lc", control=True)]
        one = parser("P", {"lc": 1, "time": 4}, cases)
        self.assertEqual(self.areas(cases, one), [("Text", 4, [0.25])])

    def test_the_areas_stand_in_one_order_for_every_language(self):
        cases = [*some("lc"), *some("time"), *some("time", language="en"),
                 *some("lc", language="en")]
        for language in ("uk", "en"):
            areas = self.areas(cases, parser("P", {}, cases), language)
            self.assertEqual([area for area, *_ in areas], ["Text", "Dates"])

    def test_what_a_parser_says_it_lacks_is_not_right(self):
        one = parser("P", {"invoke": 4}, CASES, lacks=["invoke"])
        self.assertEqual(self.areas(CASES, one)[-1], ("Lua modules", 4, [0.0]))

    def test_each_language_by_itself(self):
        cases = [*some("lc"), *some("lc", 5, language="en")]
        self.assertEqual(self.areas(cases, parser("P", {"lc": 2}, cases), "en"),
                         [("Text", 5, [0.4])])

    def test_a_case_at_which_the_adapter_failed_is_left_out(self):
        cases = some("lc")
        cells = {case["id"]: ("same" if at < 2 else "adapter", "")
                 for at, case in enumerate(cases)}
        self.assertEqual(summary.share_right(cases, {"cells": cells}), 1)
        self.assertIsNone(summary.share_right(cases[2:], {"cells": cells}))

    def test_a_parser_without_a_result(self):
        self.assertEqual(self.areas(CASES, {**PARSER, "cells": None})[0], ("Text", 4, [None]))


class ByUse(unittest.TestCase):
    def test_a_name_counts_by_the_pages_that_use_it(self):
        counts = {"a": used(100, lc=30, time=10), "b": used(1000, lc=100, time=100)}
        found = summary.by_use(CASES, [PARSER], counts, {"a": "P1", "b": "P2"}, "uk")
        self.assertEqual([(one["project"], one["wikis"]) for one in found], [("P1", 1), ("P2", 1)])
        self.assertAlmostEqual(found[0]["shares"][0][0], (30 * 1 + 10 * 0.25) / 40)
        self.assertAlmostEqual(found[1]["shares"][0][0], (1 + 0.25) / 2)

    def test_the_wikis_of_a_project_each_count_the_same_with_the_lowest_and_highest(self):
        counts = {"a": used(10, lc=1), "b": used(1000, time=1)}
        found, = summary.by_use(CASES, [PARSER], counts, {"a": "P", "b": "P"}, "uk")
        self.assertEqual(found["shares"], [(0.625, 0.25, 1.0)])

    def test_modules_and_names_without_enough_cases_are_left_out_and_told(self):
        cases = [*CASES, *some("few", 2)]
        counts = {"a": used(100, lc=30, invoke=100, few=10)}
        found, = summary.by_use(cases, [parser("P", {"lc": 4}, cases)], counts, {"a": "P"}, "uk")
        self.assertEqual(found["shares"], [(1.0, 1.0, 1.0)])
        self.assertAlmostEqual(found["covered"], 0.75)

    def test_a_name_at_which_only_the_adapter_failed_has_no_share(self):
        cells = {id_: ("adapter", "") if "-time-" in id_ else cell
                 for id_, cell in PARSER["cells"].items()}
        counts = {"a": used(100, lc=30, time=10), "b": used(100, lc=1)}
        found = summary.by_use(CASES, [{**PARSER, "cells": cells}], counts,
                               {"a": "P1", "b": "P2"}, "uk")
        self.assertEqual([one["shares"] for one in found], [[None], [(1.0, 1.0, 1.0)]])

    def test_a_name_that_no_counted_page_uses_takes_no_share_away(self):
        cells = {id_: ("adapter", "") if "-time-" in id_ else cell
                 for id_, cell in PARSER["cells"].items()}
        found = summary.by_use(CASES, [{**PARSER, "cells": cells}], {
            "a": used(100, lc=30, time=0), "b": used(100, time=0)}, {"a": "P1", "b": "P2"}, "uk")
        self.assertEqual([(one["project"], one["shares"]) for one in found],
                         [("P1", [(1.0, 1.0, 1.0)])])

    def test_a_wiki_whose_uses_no_case_covers_counts_for_the_coverage_alone(self):
        cases = [*CASES, *some("few", 1)]
        counts = {"a": used(10, lc=10), "b": used(10, few=10)}
        found, = summary.by_use(cases, [parser("P", {"lc": 4}, cases)], counts,
                                {"a": "P", "b": "P"}, "uk")
        self.assertEqual((found["covered"], found["shares"]), (0.0, [(1.0, 1.0, 1.0)]))

    def test_the_sums_are_the_same_on_every_python(self):
        # Python adds floats exactly since 3.12, and one by one before.
        names = [f"n{at}" for at in range(10)]
        cases = [one for name in names for one in some(name, 10)]
        one = parser("P", {name: 1 for name in names}, cases)
        counts = {"a": used(10, **{name: 1 for name in names})}
        with unittest.mock.patch("builtins.sum", one_by_one):
            found, = summary.by_use(cases, [one], counts, {"a": "P"}, "uk")
        self.assertEqual(found["shares"], [(0.1, 0.1, 0.1)])


def one_by_one(values, start=0):
    for value in values:
        start = start + value
    return start


class Lua(unittest.TestCase):
    def test_the_pages_with_a_module_for_those_that_lack_it(self):
        counts = {"a": used(100, invoke=90), "b": used(100, invoke=70), "c": used(10, lc=1)}
        found = summary.lua(CASES, [PARSER, parser("Q", {"invoke": 1}, CASES)], counts,
                            {"a": "P1", "b": "P1", "c": "P2"})
        self.assertEqual(found, ([True, False], [("P1", 0.7, 0.9), ("P2", 0.0, 0.0)]))

    def test_nothing_is_known_where_the_adapter_failed(self):
        cells = {id_: ("adapter", "") for id_ in PARSER["cells"]}
        self.assertEqual(summary.lua(CASES, [{**PARSER, "cells": cells}], {}, {})[0], [None])

    def test_nothing_is_known_of_a_parser_without_a_result(self):
        lacking, _ = summary.lua(CASES, [{**PARSER, "cells": None}], {}, {})
        self.assertEqual(lacking, [None])


LUA = ("| Parser | Wikipedias |\n| --- | --- |\n| *Wikis* | 1 |\n| **MediaWiki, classic** | – |\n"
       "| **Parsoid** | – |\n| O 1 | {0} |\n| P 1 | {0} |")


class Page(unittest.TestCase):
    CASES = [*some("lc", 12), *some("time", 12), *some("invoke", 12), *some("lc", 9, language="en")]

    def text(self, counts=None, **more):
        one = {**parser("P", {"lc": 12, "time": 3}, self.CASES, lacks=["invoke"]), **more}
        other = {**one, "name": "O"}
        return "\n\n".join(summary.section(
            self.CASES, lambda case: GROUPS[case["name"]], [other, one],
            counts or {"a": used(100, lc=30, invoke=90)}, {"a": "Wikipedias"}, {"Text": (10, 9)}))

    def test_the_columns(self):
        self.assertEqual(["Parser", "*Cases*", "**MediaWiki, classic**", "**Parsoid**", "O 1",
                          "P 1"],
                         [line.split(" | ")[0].removeprefix("| ") for line in
                          self.text().split("| Parser |")[1].join(["| Parser |", ""]).splitlines()
                          if line.startswith("| ") and "---" not in line][:6])

    def test_what_is_measured_of_parsoid_and_what_follows_from_its_design(self):
        page = self.text()
        self.assertIn("\n".join([
            "| Parser | Text | Dates | Lua modules |", "| --- | --- | --- | --- |",
            "| *Cases* | 12 | 12 | 12 |"]), page)
        self.assertIn("| **Parsoid** | 90 % of 10 pages | by design | by design |", page)
        self.assertIn("| O 1 | 100 % | 25 % | ", page)

    def test_our_advantage_stands_above_the_figures(self):
        page = self.text()
        self.assertLess(page.index("written for mediawiki4s"), page.index("| Parser |"))

    def test_who_lacks_lua(self):
        self.assertIn(LUA.format("90 %"), self.text())

    def test_a_parser_without_a_result_is_not_said_to_run_modules(self):
        self.assertIn(LUA.format("not measured"),
                      self.text(cells=None))

    def test_an_area_with_few_cases_has_no_share(self):
        page = self.text()
        self.assertNotIn("| *Cases* | 9 |", page)
        self.assertIn("fewer than 10 cases: on the English wiki Text (9)", page)

    def test_a_table_of_few_uses_is_left_out(self):
        self.assertIn("| *Covered* | 100 % |", self.text())
        page = self.text({"a": used(100, lc=1, other=9)})
        self.assertNotIn("| *Covered* |", page)
        self.assertIn("Ukrainian wiki there is no such table", page)


if __name__ == "__main__":
    unittest.main()
