"""Tests of shown.py on made-up HTML. No network."""

import pathlib
import sys
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
from shown import DIFFERS, SAME, SAME_TEXT, compared  # noqa: E402


class Compared(unittest.TestCase):
    def test_what_parsoid_writes_for_editors_does_not_count(self):
        self.assertEqual(SAME, compared(
            "<p>а б\n</p>",
            '<section data-mw-section-id="0" id="mwAQ"><p id="mwAg">а <span about="#mwt1" '
            'typeof="mw:Transclusion" id="mwAw" data-mw=\'{"wt":"<b>"}\'>б</span></p></section>'))

    def test_a_mark_without_an_end_closes_nothing(self):
        self.assertEqual(SAME, compared(
            "<p>а  б\n</p>", '<p>а <meta property="mw:PageProp/index" id="mwAw"/> б</p>'))

    def test_an_address_counts_by_what_it_leads_to(self):
        self.assertEqual(SAME, compared(
            '<a href="/wiki/%D0%91_%D0%B2">б</a>',
            '<a rel="mw:WikiLink" href="https://wiki.example.org/wiki/Б_в">б</a>'))
        self.assertEqual(SAME, compared(
            '<a href="/w/index.php?title=%D0%91&amp;action=edit&amp;redlink=1" class="new">б</a>',
            '<a href="https://wiki.example.org/wiki/Б?action=edit&amp;redlink=1" class="new">б</a>'
        ))
        self.assertEqual(SAME_TEXT, compared('<a href="/wiki/A">б</a>', '<a href="/wiki/B">б</a>'))

    def test_other_elements_with_the_same_text(self):
        self.assertEqual(SAME_TEXT, compared(
            "<p>аhttps://example.org</p>",
            '<p>а<a href="https://example.org">https://example.org</a></p>'))
        self.assertEqual(SAME_TEXT, compared("<p>а</p>", "<div>а</div>"))
        self.assertEqual(SAME_TEXT, compared('<p class="error">а</p>', "<p>а</p>"))

    def test_a_style_may_end_in_a_semicolon(self):
        self.assertEqual(SAME, compared('<p style="width: 1px">а</p>',
                                        '<p style="width: 1px;">а</p>'))

    def test_an_id_of_the_page_itself_counts(self):
        self.assertEqual(SAME_TEXT, compared('<p id="A">а</p>', '<p id="mwAg">а</p>'))

    def test_another_text(self):
        self.assertEqual(DIFFERS, compared("<p>16</p>", "<p>0</p>"))

    def test_styles_are_no_text(self):
        self.assertEqual(SAME_TEXT, compared("<style>a</style>б", "<style>b</style>б"))


if __name__ == "__main__":
    unittest.main()
