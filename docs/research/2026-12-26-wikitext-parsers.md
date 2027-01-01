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

Links, headings and comments were not compared in this run; "Whole wikis, with links" below has the same wikis with them, read by the parser of stage 1.

The table in "Whole wikis, with links" counts fewer calls than the one above, since the prototype's run also counted those in the text of an `<includeonly>`, which is one node for the parser of stage 1, those in a `<gallery>`,
whose content is text for it, and those in a few tags that the wiki of the prototype's run did not have: 116,479, 8,932 and 5 on the Ukrainian Wikipedia, 3,154, 0 and 2 on Wikisource, 14,397, 547
and 22 on the seven small wikis. Counted on every page, they are the whole difference. The one page more of the Ukrainian Wikipedia in the table above has no text in the dump,
which gives its length and an empty text; the prototype's run counted it as a page with an empty text and the later one left it out.

## 8. What was not tested

Tables, bold and italic and tags have no prototype. Links were judged on text without templates: of the 10,000 pages, the prototype differs
from MediaWiki on 10, mwparserfromhell on 12, wikitextparser on 13. Sweble (344) and wikiparser-node (341) ran with English namespaces,
which explains most of theirs.

## 9. The parser of stage 1

`mediawiki4s-wikitext` was compared with MediaWiki 1.47.1 with `scripts/wikitext-truth.sh` on 2026-12-26
([CONTRIBUTING.md](../../CONTRIBUTING.md#the-wikitext-parser)).

**Trees** of the preprocessor, links left as text: no difference on 30,000 texts of the tests' generator, on the
13,781 texts of section 2 (the 10,000 real pages and the inputs of the three suites, 2,698 of them of
`parserTests`) and on the 30,000 random texts.

**Links.** Here MediaWiki's recorded links, files and categories of a text are compared, as a set, with the pages
that the parser's links name. The texts are those of section 2, template calls replaced by `x`; comments and
ignored marks stay. 11 of the 10,000 real pages differ, 23 of the 3,781 inputs of the suites, and 497 of 540,000
made-up texts of links (half token soup, half nested links broken in up to three places). Every one is of a kind
below.

| Kind | A made-up example | Why | Stage that removes it | Pages / suites / made-up |
| --- | --- | --- | --- | --- |
| `link=` of a file | `[[File:a.jpg\|link=b]]` | MediaWiki records it as a link; it is a parameter of the file, not link markup | stays | 9 / 13 / 0 |
| a name the codec writes otherwise | `[[ა]]`, `[[User:2001:db8::a]]`, `[[meatball::a]]`, `[[&#xFB2E;]]` | `TitleCodec`: Java capitalizes a Georgian letter that MediaWiki leaves; an IPv6 address of a user page, the Unicode normal form and a second `:` after an interwiki prefix are left to the server | stays in the parser; the codec's | 2 / 2 / 0 |
| a made-up entity name | `[[a&b;c]]` | MediaWiki knows the names of HTML and refuses any other; the parser has those that decide something and takes any other for a character it does not know | 2 | 0 / 2 / 410 |
| a heading's line | `[[a\|\n== h]] ==` | a link neither into nor out of a heading's line, as decided for this parser; MediaWiki reads headings after the preprocessor and links through them | stays | 0 / 0 / 81 |
| a tag in a section's name | `[[a#<bar>]]` | `<` before a letter ended the target, as a tag would; MediaWiki keeps as text what is no tag of HTML | none: mended since ("Whole wikis" below) | 0 / 2 / 1 |
| markup in an HTML attribute | `<span title="[[a]]">b</span>` | MediaWiki takes the attribute before it looks for links | 2 | 0 / 3 / 0 |
| a link on a table's own line, or over two cells | `{\|\n\|- [[a]]\n\|}`, `\| [[a\|\|b]]` | what follows `\|-` is the row's attributes, and `\|\|` begins a cell | 3 | 0 / 1 / 0 |
| microdata in a target | `[[a#<meta itemprop="b" content="c">]]`, `[[a#<link itemprop="b" href="c">]]` | with these attributes MediaWiki keeps both as tags (`Sanitizer::validateTag`), so it makes no link; the parser takes them for text since it knows the tags of HTML | 2 | not counted: found in MediaWiki's code and checked by hand |
| a web link in a caption | `[[File:a.jpg\|[//example.org b]] ]]` | MediaWiki reads it before the links, so its `]` is not the caption's | 2 | 0 / 0 / 2 |
| a comment that a mark splits | `[[File:a\|<!<noinclude>--c-->]]` | MediaWiki takes the mark out first, and what is left is a comment | stays | 0 / 0 / 2 |
| a relative link | `[[/&#58;//]]` | what it names depends on the page it stands on, which the parser does not know; the comparison names it as MediaWiki would, but for such odd ones | stays | 0 / 0 / 1 |
| behaviour switches | `[[a\|__NOTOC__]]`, `[[__NOTOC__b]]`, `[__NOTOC__[c]]` | MediaWiki takes `__NOTOC__` and its like out before it looks for links: the first is then no link, the second names `b`, the third is a link to `c` | stays: no stage names them | none among these texts; checked by hand |
| a heading of the page alone, or of the preprocessor alone | `<noinclude>== a ==</noinclude>`, `== a ==<noinclude></noinclude>`, `==a[[b\|c==\nd]]` (the page has a heading, the preprocessor none); `=h[[t\|a\nb]]h=`, `==e[[f\|g\n]]==` (the preprocessor has one, the page none) | the preprocessor reads a heading at the start of a line of the source, and over a link's line end; the page's come from lines (`Parser::handleHeadings`), after the marks are gone and before links are read. The parser gives the preprocessor's, which are the page's sections: a heading of the page alone has no edit link | stays | headings are not in this comparison; 3 cases of Sweble's suite; rendered by hand with MediaWiki 1.47's `parse` |

The 10 differing pages that are articles or templates are those with the ids 967922, 1596454, 2754388, 2782907,
4687494, 4876382, 5001200 and 5095951 (`link=`, also the template 1798183) and 1720497 (the Georgian letter);
the eleventh has an IPv6 address in a link to a user page.

This comparison does not see labels and the parts of a file. The experiment behind the parser's link reader, which
patched MediaWiki's parser to record each link as written, found no difference on the 10,000 pages, and on made-up
texts one more large kind: a `|` in the label of a link that stands in a file's caption, where MediaWiki sometimes
parts the caption.

### The monument lists

The 1,650 pages of section 6, as fetched on 2026-12-26, read and changed with the module's classes. MediaWiki 1.47 read
the pages before and after each change, and scalawiki's changed pages: none of these 13,200 texts has another tree.

**Reading.** 125,398 rows with 1,860,126 parameters: 0 rows differ from MediaWiki in a name, a value or their order.
That is 3 rows more than in section 6, where a row with a comment beside the template's name was not counted.
scalawiki's rows differ from MediaWiki's in these ways, and in each MediaWiki reads as the module does:

| Kind | A made-up example | Rows |
| --- | --- | ---: |
| a comment is kept in the value | `\| a = 1 <!-- b -->` | 204 |
| a parameter without a name is numbered among all, and loses its blanks | `\| a = 1 \|b` | 8 |
| the row is not found, since a comment stands beside its name | `{{t <!-- a --> \| b = 1}}` | 3 |

The comments and the 3 rows are kinds that section 6 does not have: it compared values with their comments, and names
only as written.

**The update** of scalawiki's list updater, a photo in every row without one, sets 77,455 values and adds 100
parameters. Its pages differ from ours on 51:

| Kind | Places | Pages | Which is right |
| --- | ---: | ---: | --- |
| a missing parameter is added with other blanks | 100 | 14 | both read the same; ours is laid out as the row's last parameter, scalawiki's always as `\| a = 1` |
| scalawiki also changes rows that are commented out | 33 | 32 | ours, as decided in the design |
| scalawiki does not find the row with a comment beside its name | 3 | 3 | ours |
| an empty value of two blanks: ours keeps both, scalawiki one | 2 | 2 | both read the same |
| the photo is named twice: scalawiki sets the first, the wiki shows the last | 1 | 1 | ours |
| the photo is only a comment: scalawiki takes it for a photo | 1 | 1 | ours |

With a new parameter in every row the first three kinds are all there is: 24,522 places on 274 pages, 56 on 53, and 3
on 3.

**What a change leaves alone.** Five changes were made in every row: the photo where there is none, a new parameter,
another name of the monument, `remove` of the photo and `remove` of the last parameter. None of the 579,147 changes was
refused. The page read again by the module has the change and nothing else, and a page without a change comes back as it
was. MediaWiki's trees of the page before and after were compared piece by piece, to the character:

- the text outside the rows, each row's name and each other argument are the same;
- a changed argument is its old source with only the value replaced: the longest runs of blanks and comments on both
  sides stay whole. In a value of blanks and comments only, the new one stands after the first blanks of its first line;
- a new parameter adds blanks, its name and its value before the `}}` and nothing else;
- of a removed one, all arguments of its name are gone and the others are the same.

The kinds of scalawiki's changed pages are checked to the character too: the rest of the row, its name included, is the
old one, and what scalawiki set stands exactly where and as its kind says, in a commented row as well. Only the kind
"added with other blanks" leaves open which blanks. No difference is left without a kind. The script first gives each of
these checks made-up wrong pages, 138 cases in all with the right ones, and stops when one is judged wrongly.

**Time**, for all 1,650 pages in one thread, each step on the pages' texts anew. The two programs ran in turn, twice,
three rounds each: CPU time from the least to the most of the rounds after the first of each run, OpenJDK 21.0.13,
Intel Core i7-8700K (12 threads), load average 3 to 8 from other programs. The shares hold; the seconds are good to some 30 %.

| | Module | scalawiki (Sweble 3.1.9, everything parsed) |
| --- | ---: | ---: |
| every parameter of every row | 1.9 to 2.8 s, 4.4 GB allocated | 9.0 to 12.2 s, 20.7 GB |
| the update | 2.4 to 3.4 s, 5.3 GB | 9.8 to 13.1 s, 19.4 GB |

### The metrics bot's authors

The bot reads the author of a photo from its file page with this parser in place of Sweble's. On the 41,857 file pages of its kept answers both give the same
author on every page. No wiki was asked what it calls its user pages: four names stood in for that, `User`, `Benutzer`, `Користувач` and `Участник`. By these 41,574 of the
pages hold one plain link in the author field and 283 one template that names nobody, so this says nothing about other forms.

### Whole wikis, with links

On 2026-12-26 every page of the wikis below was read by the parser and by MediaWiki 1.47, none left out but what is no wikitext or empty. Compared
were the whole trees (calls, parameters, arguments, headings, comments, tags with the trees of what is in `<ref>` and its like, ignored marks); the
links, files and categories with their sort keys, as sets, on the text with its calls cut out; and that the nodes give the source back whole. The
dumps were read with `mediawiki4s-dumps-pages`.

**Links inside calls were not compared with MediaWiki.** Each call is replaced by `x` before the links are compared, so a link in a template's argument is
not in the compared text. The page with its calls in place was read by the parser alone and checked only one way: each link of the cut text has to be among those of the page.
That check passes over names with an `x` in them, since the `x` may stand for a call. MediaWiki was asked about the page as it is only where links differed (below).

| | Pages | Calls | Links | Files | Categories | Headings | Comments | Tags | Pages whose links differ |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Ukrainian Wikibooks | 3,563 | 13,525 | 17,138 | 1,831 | 2,049 | 7,893 | 1,432 | 20,657 | 4 |
| Ukrainian Wikinews | 6,596 | 32,503 | 50,871 | 1,834 | 9,308 | 3,600 | 808 | 1,651 | 4 |
| Ukrainian Wikivoyage | 3,399 | 24,648 | 30,882 | 2,740 | 918 | 29,965 | 1,306 | 968 | 5 |
| Ukrainian Wikiquote | 42,456 | 185,172 | 163,535 | 2,991 | 64,597 | 44,732 | 2,329 | 62,938 | 5 |
| Wikimedia Ukraine's wiki | 9,818 | 32,871 | 380,380 | 4,843 | 4,103 | 30,638 | 7,509 | 3,407 | 15 |
| Crimean Tatar Wikipedia | 58,903 | 119,495 | 252,350 | 1,221 | 139 | 32,426 | 2,770 | 14,855 | 13 |
| Ukrainian Wiktionary | 81,037 | 1,090,508 | 719,482 | 767 | 39,492 | 859,798 | 21,286 | 2,467 | 12 |
| Ukrainian Wikisource | 568,862 | 1,210,434 | 1,203,229 | 105,993 | 197,268 | 70,917 | 39,496 | 635,812 | 103 |
| Ukrainian Wikipedia | 5,404,910 | 39,674,821 | 49,135,230 | 1,431,876 | 5,852,418 | 7,876,086 | 1,515,451 | 8,181,665 | 3,878 |
| File pages of Commons at hand | 45,679 | 429,300 | 98,918 | 0 | 98,917 | 91,371 | 6 | 0 | 0 |
| English Wikipedia, chosen pages | 1,854 | 530,433 | 357,049 | 13,927 | 5,316 | 35,867 | 13,948 | 236,440 | 40 |
| German Wikipedia, chosen pages | 1,343 | 322,210 | 430,390 | 175 | 0 | 18,190 | 57,582 | 144,638 | 5 |
| French Wikipedia, chosen pages | 2,880 | 686,435 | 490,352 | 5,925 | 0 | 89,187 | 30,800 | 164,057 | 137 |
| Polish Wikipedia, chosen pages | 1,949 | 304,988 | 319,515 | 426 | 4 | 48,370 | 5,740 | 176,622 | 5 |
| Russian Wikipedia, chosen pages | 3,718 | 381,108 | 418,244 | 27,659 | 8,358 | 62,280 | 11,702 | 155,519 | 58 |
| Chinese Wikipedia, chosen pages | 3,931 | 417,644 | 538,001 | 15,725 | 6,356 | 59,598 | 16,258 | 146,197 | 63 |
| Arabic Wikipedia, chosen pages | 3,947 | 471,903 | 317,249 | 824 | 0 | 41,691 | 16,659 | 213,934 | 5 |
| English Wiktionary, chosen pages | 2,646 | 337,679 | 220,053 | 1,062 | 178 | 82,288 | 2,673 | 14,309 | 50 |
| **All** | 6,247,491 | 46,265,677 | 55,142,868 | 1,619,819 | 6,289,421 | 9,484,897 | 1,747,755 | 10,176,136 | **4,402** |

**Trees and sources: no difference on any page**, with 139,259,065 arguments, 544,600 parameters and 1,013,032 ignored marks in 13.4 thousand million
characters. The longest page has 2,089,318 characters, the most calls on one are 22,162, the deepest nesting is 53; 1,607 pages have a `{{` that does not
close, 9,399 a `[[` and 140 a comment. Links count files and categories in.

Three faults of the parser showed in the links and were mended, each with a test that failed first:

| Fault | A made-up example | Pages |
| --- | --- | ---: |
| MediaWiki begins its own marks with U+007F and so reads one of the page as `?`; the parser took the name for impossible | `[[a` U+007F `]]` is a link to `A?` | 1 |
| MediaWiki makes tags of the marks of italic and bold in a file's caption before it looks for links there | `[[File:a.jpg\|[[''b'']]]]` has no link to `''b''` | 2 |
| only the tags of HTML that MediaWiki knows end a target | `[[a#<maplink>]]` is a link | 9 |

The mended parser was not run over all pages against MediaWiki again. Instead the parser before and after the last two was run over all 6,247,491 pages: it gives
other links, parts, categories or called pages on 24, and nothing of a tree is touched. 24 pages hold U+007F, for the first. All these, and 829 pages with a link to a name
in italic, were compared with MediaWiki again, the first two groups also line by line: every change is towards its answer, and none is worse. Of these pages, 872 in all, 13 still
differ, each by a kind of the table below.

What still differs, all of it in links, files, categories or sort keys (a page may be in more than one row):

| Kind | Whose | Pages |
| --- | --- | ---: |
| the page of `link=` of a file, `[[File:a.jpg\|link=b]]` | the parser's, by decision: it is a parameter of the file | 3,678 |
| the first letter: `[[ა]]`, `[[ﬁ]]`, `[[ß]]` | `TitleCodec`'s: MediaWiki writes a title's first letter in title case, or leaves it; Java's upper case is another (mended since, but for `ß`) | 174 |
| an IPv6 address of a user page, `[[User:2001:db8::a]]` | `TitleCodec`'s: MediaWiki writes it out in capitals | 22 |
| a second `:` after an interwiki prefix, `[[meatball::a]]` | `TitleCodec`'s: MediaWiki drops it | 7 |
| a link on a table's own line, or over two cells, `\| [[a\|\|b]]` | the parser's, until stage 3 | 74 |
| a character by its name, `[[a&quot;b]]` | the parser's, until stage 2: it finds the link, but not what the name means | 59 |
| a link in an HTML tag, `<span title="[[a]]">` | the parser's, until stage 2 | 8 |
| made by cutting out calls and tags: a `<ref>` in a `<ref>`, a `{{` that finds its end | the comparison's | at most 360 |
| a category that MediaWiki gives pages by itself and that the page names too: `Truth.php` leaves it out | the comparison's: MediaWiki's saved answer is at fault | 27 |
| a link of the cut text that the page as it is does not have | the comparison's, looked at one by one | 15 |
| a sort key with `<`, `>`, or `''`, which MediaWiki records as `&lt;`, `&gt;` and `<i>` | the parser's, by decision: a key is given as it is written | 14 |
| a link in a heading's line | the comparison's: on both pages cutting out the calls or the tags changed how much of the rest reads, and MediaWiki has all 5 links on the page as it is | 2 |
| a comment that the preprocessor leaves as text, since a tag before it does not close: `<ref ⏎<!--[[a]]-->` | the parser's, until stage 2: MediaWiki takes it out later | 1 |
| a relative link that ends in a blank, `[[/a/ ]]` | the comparison's | 1 |

How the kinds are known. In each of the 4,388 pages with other links the cause was taken out, and MediaWiki and the
parser read them again: none differs (6 needed a second look, since the script had missed five ligatures and digraphs and a tag over several lines).
For many kinds the script took out more than the cause, everywhere on the page: every HTML tag for a link in one; every run of two or more braces for a call made by the
cutting; every tag of `<ref>` and ten other extensions for a tag made by it; the `=` at both ends of every line for a link in a heading's line; the rest of every line that begins with
`|-` or `{|` for a link on a table's own line; every run of hexadecimal digits and colons with two colons or more, a bare `::` too, for an IPv6 address; every letter of
the kind for a first letter; and every character by its name for one of them. There
the second reading shows only that the difference comes from something of that sort on the page, not from which place. Where cutting out calls and tags may have
made the difference, MediaWiki was asked about the page as it is, for all 729 pages whose links differ by more than `link=`: 72,139 links that only the parser found in the
cut text are links of the page for MediaWiki too, 7,851 stand in a tag such as `<ref>`, whose content the test wiki does not show, 6 have a call beside or in them whose
template that wiki lacks, one stands in a comment of the page, and two showed the comment after a tag that does not close; the other 726 are of the other rows of the table.

**Conditions.** MediaWiki 1.47 in a container without network, three processes at once; parser and reader on OpenJDK 21. Dumps of 2026-12-01: the content exports, for Wikinews `pages-articles`. Commons: the 45,679 file pages of the metrics bot's kept answers, not a whole wiki. Other languages, asked on
2026-12-26: 1,000 pages at random, the 250 longest, and up to 200 of each of the lists of Special:LintErrors that the wiki fills. Pages with the most calls,
the deepest nesting or brackets that do not close cannot be asked for, so they are what these pages hold (the figures above); the German Wikipedia gives only 1,343 since its lists are nearly empty.
The wiki of the test speaks Ukrainian: names of namespaces in English and Ukrainian are known to it, those of the other languages are not, to MediaWiki as to the parser. So for the
other languages `Datei:` or `Catégorie:` was read as a page of the main namespace, and files with links in their captions, categories and sort keys are checked there only where
they are written in English. HTML was not tidied, which comes after links are recorded; on the Ukrainian Wikivoyage the results with it are the same. In a page with more than one link to a name, a difference in only one of them does not show.
Before the run, answers of MediaWiki spoiled in ten ways (a changed tree, text, `<ref>`, link, sort key or source, a page or line missing, an empty and a too long answer) were each told.

**Time against Sweble's preprocessor**, measured on 2026-12-26 on the 5,000 pages of section 2 (17,650,173 characters): the three ran in turn in one program,
five rounds after one to warm up; CPU time of the one thread, from the least to the most of the rounds, and what a round allocated.

| | CPU time | Allocated |
| --- | ---: | ---: |
| the parser, links left as text | 167 to 213 ms | 367 MB |
| the parser, with links | 673 to 771 ms | 1,663 MB |
| Sweble 4.1.0, preprocessor | 984 to 1,310 ms | 2,304 MB |

The load average was 10.7 to 11.5 on a computer with 12 threads, so the times are good to some 20 to 30 %. The design's bound, no more CPU time than Sweble's preprocessor, holds:
with links left as text by a wide margin, with links at 0.6 to 0.7 of Sweble's time.

Scripts, results and the differing pages are in `$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-26-whole-wikis-stage-1/` (else `~/.cache/…`); the pages name accounts, so they stay there.

### Speed

Measured on 2026-12-26 before and after links were read only when asked for, a template's name resolved once for each
way it is written, a value made alone, and a change's checks made only as far as the value needs them. Both parsers
ran in turn in one program, on every page anew: CPU time of the one thread and what it allocated, the least of 3
rounds (lists) or 5 (Commons) after one to warm up. OpenJDK 21.0.13, Intel Core i7-8700K, other programs running
beside it, so the times are good to some 20 %; the allocation does not depend on them.

| What is asked of each page | Monument lists: 1,650 pages, 66.9 M characters | | Commons file pages: 45,679 pages, 28.1 M characters | |
| --- | --- | --- | --- | --- |
| all nodes, links included | 2,229 → 2,070 ms | 8,823 → 8,807 MB | 1,704 → 1,928 ms | 4,513 → 4,410 MB |
| `templates(name)` | 5,388 → 1,422 ms | 12,692 → 2,987 MB | 3,338 → 2,061 ms | 6,886 → 3,327 MB |
| and one value of each call | 7,196 → 1,947 ms | 19,382 → 3,847 MB | 3,828 → 1,997 ms | 8,225 → 3,433 MB |
| and ten values | 7,137 → 2,000 ms | 19,436 → 4,026 MB | 3,826 → 2,102 ms | 8,236 → 3,519 MB |
| and all values | 8,729 → 2,496 ms | 19,378 → 4,519 MB | 3,904 → 2,137 ms | 8,224 → 3,750 MB |
| the title of every call | 4,214 → 1,712 ms | 10,748 → 2,970 MB | 3,142 → 1,788 ms | 6,742 → 3,177 MB |
| all nodes and one value | 8,495 → 3,997 ms | 19,383 → 12,611 MB | 3,756 → 4,370 ms | 8,225 → 7,828 MB |
| a value set in the first call | 11,346 → 1,885 ms | 17,848 → 3,488 MB | 6,921 → 2,431 ms | 11,092 → 4,030 MB |
| a value set in every call | 18,533 → 3,475 ms | 23,824 → 5,225 MB | 6,927 → 2,576 ms | 11,092 → 4,031 MB |
| a link set in every call | 15,854 → 5,837 ms | 26,891 → 7,663 MB | 9,159 → 4,119 ms | 12,141 → 4,954 MB |

A page asked for its nodes and for its calls too is read twice, once with links and once without: on short pages that
takes away what is won elsewhere. A value set in each of 4,900 calls in one another, in a page with a `<noinclude>`,
took 28 s and takes 0.6 s.

Both gave the same answers on 931,110 texts (the real pages, lists and suites' inputs above, the Commons pages, and
870,000 made-up texts): names, titles, values, nodes and links, and of 18.5 million values set, several in
each call, the change or the message of the refusal.

**Removing a parameter** was tried on 600,000 made-up texts, alone and beside other changes, and the page read again
as it is viewed and as it is transcluded: 292,291 were changed, 194,955 refused, and none reads otherwise than promised.

**Categories.** The names that `Document.categories` gives are MediaWiki's on the 10,000 real pages, 11,420 Commons
pages and 60,000 made-up texts, and on the real ones so are the sort keys. On the made-up ones 3,093 of 39,387 keys
differ, each with markup or a new line in it: MediaWiki records what it makes of them, the parser gives them as they are written.

The scripts, texts and results are in `$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-26-parser-comparison/` and `…/2026-12-26-monument-lists/` and `…/2026-12-26-whole-wikis/`
(else `~/.cache/…`). They hold texts that name accounts, so they stay out of the repository. Those of section 9 are in `…/2026-12-26-wikitext-truth/`,
`…/2026-12-26-monument-lists-stage-1/` and `…/2026-12-26-only-what-is-asked/`.

## 10. Pages as they are transcluded

Measured on 2026-12-27 with `Wikitext.parseTranscluded` and MediaWiki 1.47.1's preprocessor (`DOM_FOR_INCLUSION`), whole trees compared:

| texts | trees | differ |
| --- | --- | --- |
| made-up texts with marks such as `<noinclude>` at random places | 30,000 | 0 |
| every template page of the Ukrainian Wikipedia, content of 2026-12-01 | 186,617 | 0 |
| every template page of the seven small wikis of section 7 and of the Ukrainian Wikisource | 26,615 | 0 |

**Functions and their `#`.** Each word of each function that ten of Wikimedia's wikis list was expanded there with `#` and without it, on 2026-12-26: no
function answered to both, and the ten agreed. In the templates of the Ukrainian Wikipedia, read with that wiki's own words, 152,627 calls are of functions.
In 16 of them the word is not among the wiki's: typing errors after a `#`, which the wiki shows as text. Of the words of functions that need a `#`,
19 stand in a call without it: 18 are special pages (`{{Special:…}}`) and one is `{{if:…}}`, a template for the wiki too.

**Speed.** Reading 5,000 templates (11 million characters) as they are viewed took 259 ms before the change and 259 ms after it: the middle of five runs
each, in turn, each the median of 15 rounds; 249 to 261 ms and 250 to 284 ms.

The scripts are beside the others in `$XDG_CACHE_HOME/mediawiki4s/perf/`: `2026-12-26-transcluded-templates/` and
`2026-12-26-functions-without-hash/`. The texts name accounts and stay out of the repository.
