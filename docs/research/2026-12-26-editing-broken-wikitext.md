# Editing wikitext that is already broken

Wikitext has no errors: MediaWiki reads any text and shows something. A program that edits a page therefore cannot ask MediaWiki whether
the page is broken, and an edit that is right by MediaWiki's reading can still lose what people wrote. This note keeps what VisualEditor
and Parsoid learned about it, what a comparison of two editors of ours showed, and the rules that follow. Read on 2026-12-26.

## What happened to VisualEditor and Parsoid

No single analysis of the damage was found; this is from changelogs, tickets, the vote of 2013 and a report of the parsing team.

| What went wrong | What was done | Source |
|---|---|---|
| The page was written back from its tree. In October 2012 a little over 75 % of 100,000 articles of the English Wikipedia came back the same. | The source of what nobody edited is kept ("selective serialization"). | [Parsoid/status](https://www.mediawiki.org/wiki/Parsoid/status) |
| Wikitext that people typed was escaped with `<nowiki>` in silence, a frequent complaint in the vote. | A notice while typing; a request that filters can tell such edits. | [Vote of 2013](https://en.wikipedia.org/wiki/Wikipedia:VisualEditor/Default_State_RFC), [T53421](https://phabricator.wikimedia.org/T53421), [MediaWiki 1.22](https://www.mediawiki.org/wiki/VisualEditor/changelog/Archive/MediaWiki_1.22) |
| A table's `colspan` or `rowspan` that is no number was normalised or became `NaN`. | The original value is put back. | [T75430](https://phabricator.wikimedia.org/T75430) |
| The blanks inside template calls were lost. | They are kept with the call. | [T53150](https://phabricator.wikimedia.org/T53150) |
| Text after an invalid link was garbled. | Fixed one by one. | [T69768](https://phabricator.wikimedia.org/T69768) |
| Damage was noticed late. | A warning before the save, and a bot that watched the edits tagged `visualeditor-needcheck`. | [MediaWiki 1.24](https://www.mediawiki.org/wiki/VisualEditor/changelog/Archive/MediaWiki_1.24) |

In [June 2015](https://www.mail-archive.com/wikitech-l@lists.wikimedia.org/msg81569.html) 99.95 % of about 158,000 pages came back without a change of
meaning, and a trivial simulated edit touched other text on 23 of them. Most of the rest was broken markup: links in links, content that HTML
moves out of tables, unmatched quotes in attributes. An edit of the broken part itself would "very likely" normalise it, dropping
duplicate parameters for example.

## What our own comparison showed

Two programs made the same edits on lists of monuments: the parser `mediawiki4s-wikitext` and the reader of an editor for these lists, written in TypeScript.
The lists were today's 1,650 of Ukraine, 709 pages of 107 other sources and 2,510 old versions known to be broken. MediaWiki 1.47 read the results,
and the editor's own finder of broken markup judged what MediaWiki cannot.

- On today's lists both took all of about 580,000 simple edits, and the results differed in layout only.
- **Swallowed rows.** `<ref name="x">` without its slash, or without its `>`, makes everything up to the next `</ref>` a part of one value. Setting
  that value took the rows in it away: 1 to 435 in each of 21 edits, first by both programs and past the editor's check before a save, since the
  rows were part of the old value. Only old versions had it. The parser now refuses all of them unless it is told to drop the rows.
- A row that is swallowed often only begins in the tag and ends after it, when the very next row has the `</ref>`. So looking for whole calls in
  the old value is not enough: a beginning has to count.
- **`-{` in a value** opens language conversion, the call is not closed any more, and the next row is lost. The parser refuses it; the editor took it.
- A parameter given twice, or a value without a name where none belongs, can be edited without a loss.

## Edits on ordinary pages

As Parsoid's team did, one edit was made on each of many ordinary pages: a parameter of a call, both chosen by chance, was set, emptied, added or removed.
MediaWiki 1.47 read the page before and after, and only that parameter of that call might differ. Results spoiled on purpose in four ways were all told.

| | Edits | Refused | Something else changed |
| --- | ---: | ---: | ---: |
| Ukrainian Wikipedia, every 20th page | 189,336 | 281 | 0 |
| Ukrainian Wikisource, every 10th page | 50,418 | 2 | 0 |
| Ukrainian Wikivoyage, every 10th page | 186 | 0 | 0 |
| pages of seven other Wikipedias (ar, de, en, fr, pl, ru, zh) and the English Wiktionary | 20,864 | 95 | 0 |

That is 260,804 edits. Most refusals are for a parameter without a name that would lose its blanks, a tag that is open before the value, or a `<noinclude>` in the
call. Values came from other pages, so some were not fit for the place. A second count, by the letters alone, looked for calls of the same template
that went away; its one hit was its own fault, a parameter `{{{anchor|}}}` taken for a call of `anchor`.

## The rules

1. Change only the source of what is edited; never write a page back from a tree.
2. A page broken elsewhere can be edited; the broken place stays as it is.
3. A call that is odd but clear (a parameter given twice, a stray value) can be edited, and the oddity is reported.
4. A value that holds other calls of the same template is not replaced or removed unless the caller asks for it.
5. A value that would read otherwise than given is refused with a reason, never escaped or tidied.
6. A repair is a step of its own that a person sees, never a side effect of an edit.
7. A check before the save counts what the old value held, on its own, and not by the code that made the change.
8. Edits are tried on many ordinary pages, not only reading: only the value meant may change.

The parser keeps rules 1, 2, 4, 5 and 6, and the trial above is rule 8. Of rule 3 `Document.faults` reports the parameters given twice since
2027-01-01 ([what it finds](2027-01-01-broken-markup.md)). Two things are missing: the report of a stray value without a name, which is told only when
it takes the number of another parameter, and needs the parameters that a template knows; and a guard for rule 4 at a call whose name holds a template
or names a page of another wiki.
