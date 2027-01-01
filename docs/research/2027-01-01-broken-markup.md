# Broken markup on real pages

What `Document.faults` of `mediawiki4s-wikitext` finds on real pages, how often it is right and what it costs. The reasons for it are in
[the note on editing broken wikitext](2026-12-26-editing-broken-wikitext.md), what it tells and what not in
[the decisions of the module](../../wikitext/core/DECISIONS.md#pages-that-are-broken-already).

**Conditions:** measured on 2027-01-01 over the dumps of 2026-12-01, articles without redirects, with each wiki's own syntax; MediaWiki 1.47 where its
HTML is named; 12 processors shared with other work (a load of 10 to 35), so times are of the processor and the best of 30 rounds. No text of a page is
in this note: the examples are made up.

## How many pages

All articles of the Ukrainian Wikipedia, 1,444,946: **8,385 (0.58 %) have a fault.**

| Fault | Pages | Faults |
|---|---:|---:|
| A parameter given twice | 3,899 | 6,158 |
| … with another value | 2,474 | 3,584 |
| … with the same value | 1,597 | 2,574 |
| `]]` without a beginning | 1,701 | 1,951 |
| `-->` without a beginning | 952 | 996 |
| `}}` without a beginning | 760 | 928 |
| `[[` without an end | 648 | 736 |
| `{{` without an end | 248 | 328 |
| A tag without an end | 212 | 239 |
| The end of a tag without a beginning | 168 | 202 |
| `<!--` without an end | 2 | 2 |
| Calls swallowed by a tag | 1 | 1 |

A part of each of four wikis, 118,119 articles in all:

| Wiki | Articles | With a fault | Share |
|---|---:|---:|---:|
| Ukrainian Wikipedia | 24,012 | 132 | 0.55 % |
| English Wikipedia | 24,734 | 17 | 0.07 % |
| French Wikisource | 28,084 | 13 | 0.05 % |
| German Wikipedia | 41,289 | 3 | 0.01 % |

No parameter was given twice in the last three. The German share was checked from outside: a plain count of brackets, without comments and formulas, finds 2
of the 286,929 articles of that file with unequal numbers of `[[` and `]]`, and 27 with unequal numbers of `{{` and `}}`. The part of the English and the German Wikipedia is each seventh article of one file of the dump, that of
the French Wikisource each twentieth page, that of the Ukrainian Wikipedia each sixtieth article.

## How often it is right

100 faults of each kind, drawn at random from the whole Ukrainian Wikipedia, were read by hand, or all where there are fewer. A fault is false when
what is there is meant so. The limit was 1 in 10.

| Fault | Read | False | What the false ones are |
|---|---:|---:|---|
| `[[` without an end | 100 | 7 | an interval, `[[File:A.png\|thumb\|From [0, 1)]]`; a label that ends in `<nowiki>]</nowiki>`; brackets shown as such |
| A parameter given twice | 100 | 5 | `\|=` as the border of a chess board |
| `{{` without an end | 100 | 1 | a set of sets, `{{},{{}}}` |
| `-->` without a beginning | 100 | 1 | an arrow at the end of a cell |
| `]]` without a beginning | 100 | 1 | random characters, shown as an example of garbled text |
| `}}`, the end of a tag, a tag without an end | 100 each | 0 | |
| `<!--` without an end | 2 | 0 | |
| Calls swallowed by a tag | 1 | 0 | the only one in articles; see the lists of monuments |

- **One rule was changed by the reading.** In the first sample 24 of 100 `-->` were arrows, as in `a --> b`. Now one with something before and behind it
  in its line is not told. The table has a second sample, drawn with the changed rules. In the first the other kinds had 0 to 5 false.
- **Another was mended before it stayed:** a tag whose content has a `}}` that begins nowhere in it was first taken for one that had swallowed the calls
  behind it. 13 of the 14 that this gave were formulas, whose braces end as `}}`. Now only the calls in such a tag count.
- A review changed the rules for tags and for `]]` once more, so these two kinds and the swallowed calls are read from a third sample; the counts are of the
  last rules, and the other kinds kept theirs.
- **MediaWiki's HTML** of the 740 pages of the first count's sample was asked too. All 100 repeated parameters put the page in the category of duplicate
  arguments. For the marks there are two criteria, and neither is exact: a strict one, that the mark is text in the page beside the same letters as in the
  source, which misses a mark beside other markup, and a loose one, that such a mark is text anywhere in the page, which another one may meet.

  | Fault | Strict | Loose |
  |---|---:|---:|
  | `-->` without a beginning | 11 | 98 |
  | The end of a tag without a beginning | 41 | 98 |
  | `}}` without a beginning | 81 | 97 |
  | `]]` without a beginning | 83 | 92 |
  | `[[` without an end | 77 | 80 |
  | `{{` without an end | 72 | 73 |
  | A tag without an end | 60 | 60 |

  Most of the other `{{` begin a cell of a table, whose `|` makes them attributes, and MediaWiki drops those with the text. Most of the other `[[` are links that
  work and show a lonely `[`, as `[[Kyiv|[Kyiv]]`.
- **A page may look sound:** for 40 of the 100 tags without an end the HTML shows neither the tag nor an error. In `<ref name="a"<ref name="a">b</ref>`
  MediaWiki takes the `>` of the second tag for the first.
- On the other three wikis all 36 faults were read: 2 are false, `[[` before an inscription with brackets in the editor's way, and a sound link whose label
  ends in `<nowiki>]</nowiki>`.

## Against the finder of the monument lists editor

The editor of the monument lists has a finder of its own, which knows the rows of these lists. Both read the 2,510 old versions of the lists that are
known to be broken. Signs, and the versions that have them where one sign was counted:

| Sign | Both | Only the editor | Only `faults` |
|---|---:|---:|---:|
| A parameter given twice | 6,032 in 291 | | |
| Calls swallowed by a tag | 21 in 19 | | |
| `}}` without a beginning | 229 in 211 | 126 in 27 | 125 in 85 |
| `{{` without an end | 60 in 58 | 5 in 5 | 823 in 145 |
| `[[` without an end | 211 | | 11 in 7 |
| `]]` without a beginning | 105 in 55 | 1 in 1 | 439 in 95 |
| Tags and comments | 47 | | 7 |

- **Only the editor:** a single `}` on a line of its own after a row (126); rows that lost their `}}` and are closed by one too many further down (5),
  which is a call in a call for anybody who does not know that rows never hold rows.
- **Only `faults`:** the `{{` beside the `[[` that keeps it open, where the editor tells the link alone; names as `{{Row{{Row|…}}`; a `]]` behind a `|` in a
  value (`|photo=A.jpg|100px]]`), which is a text without a name; links in headings and ends outside of rows, where the editor does not look.
- **The comparison mended `faults`:** `[[a]b]`, `[a]]` and `[[[a]], b]]` were not told before it.

## What it costs

1,000 articles of the Ukrainian Wikipedia, 9.2 million characters, one thread:

| Step | Time | Of reading the page with its links |
|---|---:|---:|
| The page with its links | 356–420 ms | 100 % |
| The page with its calls only | 99–113 ms | 25–30 % |
| `faults`, when the calls were read before | 42–51 ms | 11–12 % |
| `faults` alone, with the reading of the calls | 142–157 ms | 36–41 % |
| The links, then `faults` | 509–598 ms | 142–145 % |

So `faults` costs about a tenth after the calls were read, and about four tenths for who only wants the links or the faults: these are found in the tree with
the links still text, which the links do not leave behind. The figures are of three runs on a busy machine; on a quieter one the first version of these
rules took 9 to 11 %, and side by side the last one takes about half a point more than that. One walk for both trees would need another way to read links,
and was not tried.

The very first version took 32 %: it went over the tree several times and looked at each text with regular expressions. The one here goes over the tree once
and over each text once, and compares names of parameters before it asks for anything else.

## To run it again

`wikitextTools`' `Main faults {siteinfo} {out} {sample} {every} {drawn} {seed} {file of pages}…` counts the pages of a dump and draws the sample
(`CountFaults`). The sample has text of pages, with what people wrote, so it stays out of the repository.
