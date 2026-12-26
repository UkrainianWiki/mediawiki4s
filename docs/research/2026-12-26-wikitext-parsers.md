# Wikitext parsers compared, and a parser of our own

An investigation, not a design. The design that came of it is
[a wikitext parser of our own](../superpowers/specs/2026-12-26-wikitext-parser-design.md).

Measured on 2026-12-26 with Scala 3.9.0, Java 21, Python 3.12 and Node. The judge is MediaWiki 1.47's own preprocessor
([`Preprocessor_Hash`](https://doc.wikimedia.org/mediawiki-core/master/php/classMediaWiki_1_1Parser_1_1Preprocessor__Hash.html)), run in a
local container. The computer was busy with other work, so times are CPU time and show the order of size.

"The prototype" is a throwaway parser of 239 lines of Scala, with 44 more for links: recursive descent, each node a span of the source.

## 1. Is there a grammar to follow?

No. MediaWiki's [description of its preprocessor](https://www.mediawiki.org/wiki/Preprocessor_ABNF) says that it is not authoritative, and the
[markup specification](https://www.mediawiki.org/wiki/Markup_spec) is out of date. MediaWiki's own `parserTests` expect HTML, not a tree.
So a parser is checked against MediaWiki, not against a text.

## 2. Templates

13,781 texts: 10,000 real pages (at random from the dump of the Ukrainian Wikipedia: 5,000 articles, 1,500 templates and 1,500
other pages; 2,000 file pages of Commons, at random from those the metrics bot had read), and the
inputs of three test suites. How many of the 10,000 real pages have a template, name or parameter that differs from MediaWiki's:

| Parser | Pages that differ | CPU time, 5,000 pages | What it reads in that time |
| --- | ---: | ---: | --- |
| Prototype | 0 | 0.3 to 0.5 s | templates, tags, headings |
| [Sweble](https://github.com/rzo1/sweble-wikitext) 4.1.0, preprocessor | 2 | 1.6 s | templates, tags |
| [wikitextparser](https://github.com/5j9/wikitextparser) | 6 | 3.0 s | templates |
| cats-parse 1.1.0, 38 lines | 10 | 1.4 s | templates only |
| Parsley 4.6.2, 38 lines | 10 | 3.1 s | templates only |
| [mwparserfromhell](https://github.com/earwig/mwparserfromhell), C tokenizer | 40 | 14 s | everything; it has no smaller mode |
| [wikiparser-node](https://github.com/bhsd-harry/wikiparser-node) | 41 | 8 s | templates |
| Sweble 4.1.0, full parse | not compared | 5.6 to 5.9 s | everything |

Beyond names and parameters, the whole trees of the prototype and of MediaWiki were compared over all 13,781 texts and 30,000 made-up ones
(brackets, tags and comments at random, of which only 3,326 hold a whole template): none differs. Pages of other languages were not tried. Some of the others' differences are deliberate, such as a refused name.

## 3. Hostile input

Openings that never close, repeated 10,000 times. The prototype, Sweble's preprocessor and wikiparser-node (312 ms at most) read them all.
mwparserfromhell needs over 3 s for `{{a|`, Parsley and cats-parse over 3 s for `<ref>`, and cats-parse overflows an 8 MB stack on `{{a|`.
FastParse needs over 3 s for 15 open `{{`, since it goes back at each. The prototype overflows at 100,000 `{{a|`, and on a default stack
before 5,000.

## 4. Parser libraries

FastParse, Parsley and cats-parse were tried; parboiled2, JavaCC, CookCC and ANTLR were only read about. The 38 lines leave out what makes
wikitext hard: a heading known only at its line's end, comments that take their line with them, a run of braces split by how many close it.
Those rules depend on what was read before, so they would be hand-written steps inside a library's grammar.

## 5. The other parsers' own tests

**mwparserfromhell** (`tests/tokenizer/`, 580 cases, 579 read). 317 use only what the prototype reads: 269 pass, and 292 when a template
that no page can be the target of (`{{}}`, `{{foo[bar}}`) is left out, as MediaWiki does when it shows the page. Of the 25 left:

- comments never closed, which MediaWiki reads to the end of the text and the suite as plain text;
- text after a heading (`== a == b`), and a heading's closing `=` on the next line;
- `[[]]` and `[[|]]`, links with no target, which a wiki shows as text;
- a parameter's name with an open `[[` or a template in it;
- comments inside a link's target or beside a template's name, which the prototype gets wrong, not the suite.

In all of them the templates of the preprocessor are the prototype's. The other 262 cases also need links to the web, tags, tables or styles.

**Sweble** (`swc-parser-lazy`, 242 expected trees whose input was found). Only the numbers of elements were compared: templates and
parameters agree in all 242, headings in 240, links in 222. The prototype finds links in a separate step that does not know `<nowiki>`.

## 6. The Ukrainian monument lists

Legacy scalawiki reads the lists of Wiki Loves Monuments and Wiki Loves Earth in Ukraine with Sweble 3.1.9, and its `ListUpdater` writes into
them. All 1,650 pages of uk.wikipedia that call `ВЛП-рядок` (1,560) or `ВЛЗ-рядок` (90) were read on 2026-12-26 with scalawiki's own
compiled classes, with the prototype and with MediaWiki's preprocessor.

| 125,395 rows, 1,860,085 parameters | Differ from MediaWiki |
| --- | ---: |
| Prototype, every template call of the pages (178,901) | 0 |
| scalawiki, rows | 8 |

The 8 rows hold a stray `|text`. scalawiki numbers a parameter without a name among all the parameters, MediaWiki among those without a name.
No field of a monument is affected.

Reading took the prototype 3.4 s, scalawiki 48 s in all (its full parse, four processes).

**Writing.** `ListUpdater`'s own code was run on every page three times, against the same change made by replacing spans of the source:

| Change | Pages where the two differ | Why |
| --- | ---: | --- |
| none | 0 | neither changes a character |
| a photo into each row without one | 33 | 32 pages: scalawiki also writes into rows that are commented out. One: a row has `фото` twice, scalawiki changes the first, the wiki uses the last |
| a new parameter in every row | 53 | scalawiki also writes into 56 rows that are commented out |

scalawiki turns `<!--` into a tag before it parses, so that the comments survive, and then finds the rows inside. 36 rows name a parameter
twice.

## 7. Whole wikis

The prototype and the preprocessor of MediaWiki 1.47 read every page whose content is wikitext, of all namespaces, from the content exports of
2026-12-01 (`ukwikinews`: `pages-articles` of the same date). Every call was compared: its name, its parameters' names and their values.

| | Pages | Calls | Pages that differ |
| --- | ---: | ---: | ---: |
| Ukrainian Wikipedia | 5,404,911 | 39,800,237 | 0 |
| Ukrainian Wikisource | 568,862 | 1,213,590 | 0 |
| Ukrainian Wikiquote, Wikivoyage, Wiktionary, Wikinews, Wikibooks, the Crimean Tatar Wikipedia, Wikimedia Ukraine's wiki | 205,772 | 1,513,688 | 0 |
| File pages of Commons in the metrics bot's kept answers | 45,679 | 429,300 | 0 |

Links, headings and comments were not compared in this run.

## 8. What was not tested

Tables, bold and italic and tags have no prototype. Links were judged on text without templates: of the 10,000 pages, the prototype differs
from MediaWiki on 10, mwparserfromhell on 12, wikitextparser on 13. Sweble (344) and wikiparser-node (341) ran with English namespaces,
which explains most of theirs.

The scripts, texts and results are in `$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-26-parser-comparison/` and `…/2026-12-26-monument-lists/` and `…/2026-12-26-whole-wikis/`
(else `~/.cache/…`). They hold texts that name accounts, so they stay out of the repository.
