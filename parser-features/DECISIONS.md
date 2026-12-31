# Decisions and known gaps of the comparison of parsers

How the page is made, with its rules, stands in the [README](README.md).

- **What a parser keeps as one text is not given to it again.** Sweble and MwParserFromScratch both have the inside of a `<ref>` as one text. Until 2026-12-31 the adapter and the program of MwParserFromScratch asked it to read that text too, those of Sweble did not. Now neither does: a tree is what the parser gives, and which texts are wikitext would be our knowledge. MwParserFromScratch lost six trees by it (`tree/calls-8`, `tree/links-12`, `tree/tags-11`, `tree/nowiki-7`, `run/tree-6`, `run/tree-15`). A remark on the page tells that a program can have the text read again, for both.
- **A right answer that a parser without the name may give too tells nothing** (`is_telling` in `expansion.py`): nothing, 0, a word like `nil`, and since 2026-12-31 a call that stays as it is written, as the second half of `{{NAMESPACE:}}|{{NAMESPACE:[[}}`. It counts for a name only where another right answer shows that the parser has it, for all parsers alike.
