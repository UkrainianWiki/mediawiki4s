# Which wikitext parser supports what: a table made by running them

Status: approved by the owner, 2026-12-29, with [the decisions](#decided) at the end. Step 1 is done ([the page](../../parser-features.md)); no other parser was run yet. It had
[its plan](../plans/2026-12-29-parser-features-gaps.md).

The counts below were made on 2026-12-29 from the image `mediawiki:1.47` (1.47.1) and from `meta=siteinfo` of eleven Wikimedia wikis (MediaWiki 1.48.0-wmf.9): the Wikipedias in
English, Ukrainian, German, Japanese and Arabic, the English Wiktionary, Wikisource and Wikivoyage, Commons, Wikidata and mediawiki.org.

## Why

[Alternative parsers](https://www.mediawiki.org/wiki/Alternative_parsers) on mediawiki.org lists over 60 parsers. Its column "Complete implementation" says "almost" for
Parsoid, mwparserfromhell, wtf_wikipedia and wikitext2html alike, and does not say of what, in which version, or how anybody knows.

This table would say, for each feature, what a named version of a parser did when it was run, with MediaWiki as the judge. It also answers a question of our own:
which features do we lack, and which of them matter most?

## Goals

- **Rows come from MediaWiki**, never from what a parser, ours included, happens to do.
- **Every cell comes from a run** and leads to the cases behind it.
- **A parser is judged only on what it sets out to do.**
- **A script updates it.** A person reviews a pull request and writes no cell by hand.
- **Our own gaps, ranked by use**, come from the same data.
- **No single score** for a parser: it would add up things that cannot be compared. Shares in percent by area and by use stand before the tables of other parsers since 2026-12-29 (the owner's wish), each with what it leaves out.

## What it would look like

The numbers here are **invented**, to show the form only.

**HTML**

| Feature | Used on (uk / en / de) | MediaWiki 1.47, classic | MediaWiki 1.47, Parsoid | wikiparser-node 2.x, as classic | ours, as classic | mwparserfromhell 0.7 |
| --- | --- | --- | --- | --- | --- | --- |
| Tables | 41 / 38 / 45 % | judge | yes 79/79 | partly 60/79 | partly 77/79 | not its aim |
| `<ref>` | 62 / 71 / 80 % | judge | yes 12/12 | partly 7/12 | yes 12/12 | not its aim |
| `<score>` | 0.1 / 0.1 / 0.1 % | no judge | not measured | not measured | not measured | not its aim |

**Tree**

| Feature | mwparserfromhell 0.7 | Sweble 4.1 | wikitextparser 4.0 | ours |
| --- | --- | --- | --- | --- |
| Names and values of templates | partly 37/40 | yes 40/40 | yes 40/40 | yes 40/40 |
| Tables, their cells | partly 18/20 | yes 20/20 | not measured since 4.0.7 (adapter broken) | no 0/20 |

## 1. The rows

Three sources, all of them MediaWiki's own.

**Names that wikis report.** Together the eleven wikis report:

| Kind, field of `siteinfo` | On any of them | On all | Called in the tests of MediaWiki and its bundled extensions |
| --- | ---: | ---: | ---: |
| Extension tags, `extensiontags` | 36 | 28 | 17 |
| Parser functions, `functionhooks` | 123 | 107 | with the variables: 118 of 168 |
| Variables, `variables` | 89 | 87 | see above |
| Switches such as `__NOTOC__`, `doubleunderscores` | 23 | 22 | 12 |

44 names are both a function and a variable, so there are **227 name rows**. The last column is a search for each name, in English, in the test files: it says how many
names have some test to start from, not how well they are tested. The 80 others (19 tags, 50 functions and variables, 11 switches) need cases of our own. They include `plural`, `gender`
and `#property`.

MediaWiki 1.47 itself, without extensions, has 84 variables and 16 switches, and lets 61 HTML elements through.

**Syntax**, from MediaWiki's [parser tests](https://www.mediawiki.org/wiki/Parser_tests) at 1.47.1:

| Where | Files | Tests | With a result of the classic parser |
| --- | ---: | ---: | ---: |
| MediaWiki, `tests/parser` | 30 | 2,299 | 2,010 |
| 13 bundled extensions | 21 | 473 | 380 |
| Files that only Parsoid has | 16 | 395 | used for Parsoid's column alone |

Many of these files are about one thing already (`tables.txt` 93 tests, `quotes.txt` 51, `media.txt` 267). `parserTests.txt` is a mixture of 645. So a small file, `rows.tsv`, gives each test
file its row, and the mixed file is split by patterns on the test's name. What no pattern catches goes to a row "Other syntax", in plain sight, and the script tells how many are there.
About 25 syntax rows come of it.

**The API**: the parameters and prop values that MediaWiki describes in `paraminfo`. In 1.47 `parse` has 30 parameters and 28 prop values, `expandtemplates` 7 and 9.

**For reading** the rows stand in groups, each closed at first with a line that sums it up ("dates and times: 31 of 38 names"):
templates and parameters; links; text and headings; lists and tables; HTML and what is filtered; pictures; footnotes, styles and other tags; conditions and text functions;
dates; page and site variables; languages; Lua; switches; bad and hostile input.

**The order is by use.** For each wiki: the share of its pages that hold the feature in their own text or in a template or module page that they transclude. It is counted over a whole dump, with
the dump readers that we have (`mediawiki4s-dumps`, `mediawiki4s-dumps-pages`), and `templatelinks`. Three rules:

- The wikis stand side by side and are never added up, or the English Wikipedia would decide everything. Our gaps are known mostly from the Ukrainian Wikipedia, which is the bias to mend.
- It is an upper bound: a function in a branch that is never taken counts. The page says so.
- Use orders the rows. It never changes a cell.

**The wikis that order the rows** are 30: fifteen Wikipedias (Ukrainian, English, German; Hebrew, Arabic and Persian, written from right to left; Japanese and Chinese, without spaces, Chinese with language variants; Hindi and Bengali, with
other digits or groups of digits; Thai, without spaces; Serbian, Turkish, Georgian and Crimean Tatar, with two scripts or capital letters of their own), seven Wiktionaries (Ukrainian, Polish, Japanese, German, Chinese, French, English) and seven Wikisources (Ukrainian, Arabic, Bengali, Hebrew, German, French, English) and the English Wikivoyage (maps and listings).

**The rule for choosing them** (the owner's): a wiki is in only if it covers something that the others do not, and the smallest wiki that covers it is taken. Its reason is written before it is counted, one line on the page. The count tests the reason:
the page shows which names are used noticeably only there or ranked much higher there, by thresholds chosen before counting. A wiki that changes nothing is marked redundant and left out of the next update; one kept because our own tools work there
says so. A name that no wiki uses much is a reason to look for a wiki that does, not for more large ones.

[The plan](../plans/2026-12-29-parser-features-gaps.md#dumps-sizes-and-times) has their sizes, reasons and thresholds, and what each script tests. A row shows the largest share for each project and where it is, and on how many wikis the name is used; every
figure is in the JSON.

**Our gaps, ranked,** are the same rows filtered to those where our column is not "yes", by the largest share on any one of these wikis. A name that none of them uses stays, at the end.

## 2. The columns

A column is a parser at one version. "Supports" means another thing for each kind of output, so there is **a table for each kind** and a parser stands only where it has that output:

| Table | "Supports" means | Judge |
| --- | --- | --- |
| **Tree** | finds the same elements with the same names, targets and values; gives the source back unchanged; for those that edit, changes nothing else | MediaWiki's preprocessor tree, and the links, categories and addresses that it records |
| **Expansion** | gives the same text with templates, functions and Lua expanded | `expandtemplates` |
| **HTML** | gives the same HTML, after the normalising that MediaWiki's own tests do | the classic parser; Parsoid's results for whoever aims at those |
| **Plain text** | keeps the words that a reader sees, and no markup | the text of the judge's HTML. MediaWiki has no rule for plain text, so only lost words and markup left behind are told |
| **API** | gives the same JSON to the same request; the same error codes | MediaWiki's `api.php` |

A tree parser cannot know what a template brings. So its cases have no template that changes the markup around it, and it is not in the HTML table at all.

**MediaWiki has two columns, classic and Parsoid** (the owner's decision, 2026-12-29), since they make other HTML and most readers of Wikimedia's wikis [get Parsoid's](https://www.mediawiki.org/wiki/Parsoid/Parser_Unification/Updates). Every
other column of the HTML table says in its heading which of the two it is measured against: the one that the parser aims at. Parsoid's own column is measured against the classic parser, without what Parsoid writes for editors. A parser that
aims at both would have two columns. In the tree and expansion tables there is one judge, since both parsers expand templates with the same code.

**Proposed columns.** What each gives was read in its documentation or source, not tried. Versions are the newest on 2026-12-29.

| Parser | Newest | Tables | Notes |
| --- | --- | --- | --- |
| Ours | not released: a commit | tree, expansion, HTML, API | the answers of the API are there, a server for them is coming |
| [Parsoid](https://www.mediawiki.org/wiki/Parsoid) | the one in MediaWiki 1.47.1 | HTML, API | expands templates through MediaWiki (`DataAccess::preprocessWikitext`), so not in the expansion table |
| [mwparserfromhell](https://pypi.org/project/mwparserfromhell/) | 0.7.3, 2026-12 | tree, text | [says itself](https://mwparserfromhell.readthedocs.io/en/latest/limitations.html) that it does not know localised namespaces or link endings |
| [wikitextparser](https://pypi.org/project/wikitextparser/) | 4.0.7, 2026-12 | tree, text | says that functions are not evaluated |
| [Sweble](https://central.sonatype.com/artifact/io.github.rzo1.org.sweble.wikitext/swc-parser-lazy) | 4.1.0, 2026-09 | tree, expansion, HTML | a maintained fork; the [original](https://central.sonatype.com/artifact/org.sweble.wikitext/swc-parser-lazy) ended with 3.1.9 in 2018 |
| [wikiparser-node](https://www.npmjs.com/package/wikiparser-node) | 2.4.0, 2026-12 | tree, HTML | names `#time`, `#formatdate` and `#invoke` as not supported; already publishes its own page of MediaWiki's parser tests |
| [wikitextprocessor](https://pypi.org/project/wikitextprocessor/) | a commit; PyPI has 0.4.96 of 2022 | tree, expansion, text | runs Lua. Its `to_html` leaves the wikitext markup as it is, by a comment in its source, so not in the HTML table |
| [wtf_wikipedia](https://www.npmjs.com/package/wtf_wikipedia) | 10.4.2, 2026-05 | text, and the facts of the tree that it gives | HTML is a plugin: a column when somebody asks |
| [Pandoc](https://pandoc.org/MANUAL.html) | 3.15 | HTML, text | keeps a template as raw text |

Second round: [mwlib](https://pypi.org/project/mwlib/) (0.19.0, 2026-10), [wikitext2html](https://www.npmjs.com/package/wikitext2html) (1.1.7, 2026-12), [wikrs](https://crates.io/crates/wikrs) (0.4.0, 2026-07).

**Who gets a column:** a release or a commit within two years, an open licence, and a way to run it in a container without a wiki and without a screen. By this rule are out, for example, the
[Bliki engine](https://central.sonatype.com/artifact/info.bliki.wiki/bliki-core) (last release 2016), [parse_wiki_text](https://crates.io/crates/parse_wiki_text) (2019),
[smc.mw](https://pypi.org/project/smc.mw/) (2013) and all that the list calls abandoned. The page names them with their last release, so that nobody has to ask.

## 3. How a cell is decided

**An adapter for each parser**, some tens of lines in the parser's own language: JSON lines in (a page, the other pages of its wiki, the wiki's settings), JSON lines out (elements, text or
HTML). It may translate names, and must not repair an answer. Ours goes through the same door, as a jar, with nothing that others do not get.

**Cases** come from four places, and each result keeps its case's origin:

1. MediaWiki's parser tests;
2. made-up cases for the names without a test: at least three for each name (usual, empty or missing values, odd values), and our saved cases in `wikitext/*/src/test/resources`;
3. the suites of mwparserfromhell (580 cases) and Sweble, their **inputs only**: MediaWiki decides, not the suite;
4. real pages at random, for "How close" below.

**The judge** is MediaWiki 1.47 in the throw-away container of `scripts/wikitext-truth.sh`, whose answers are kept for each version. The comparing runs in that container too, with the normalising of
MediaWiki's own tests (`TestUtils::normalizeOut` of Parsoid), so that no line of ours decides what counts as equal.

| State | When |
| --- | --- |
| **yes** | every case passes, and there are at least three |
| **partly** *n/m* | some pass. The cell leads to those that do not |
| **no** | none passes; also a crash, or over 10 s for one case, with that said; also a parser that itself says that it does not have the name, for which no judge is needed |
| **not its aim** | the parser's documentation promises no such output, or says that it leaves this out. The cell links to the place |
| **not measured** | no adapter yet, or a broken one ("since 4.0.7"), or **no judge**: the container lacks the extension. It never reads as "no" |

"Not its aim" is the only state that a person sets, in the adapter's folder, with the address that supports it. It was given up on 2026-12-31: parsers are judged by what they do ([the overview's design](2026-12-30-parser-overview-design.md#a-cell)).

**A disputed cell** has a note in `disputes.tsv`: case, parser, what each side says, one address. A parser may differ on purpose; the cell stays as measured and shows the note. A wrong adapter or case is
mended, and then all columns run again.

**Fair, although we judge ourselves:**

- Rows, judge and the rule of equality are MediaWiki's. Our column is not first and not coloured in another way.
- **A case that we fail is never removed.** Removing any case needs a reason in the same pull request, and the script tells how many were removed.
- We have worked against MediaWiki's parser tests for days, others perhaps never. So results are shown by origin too, and the random pages are drawn anew for each edition.
- Before the first publication each parser's authors are asked to look at their adapter. The owner does that, not an agent.

**How close to MediaWiki** is a number of its own beside each table: of, say, 1,000 random pages of each of several wikis, how many come out the same. It catches silent differences
that no list of names shows. It is one number for one wiki and date, not a sum of cells.

**Where the two parsers are known to differ, Wikimedia lists it** ([known issues](https://www.mediawiki.org/wiki/Parsoid/Parser_Unification/Known_Issues), [instructions for editors](https://www.mediawiki.org/wiki/Parsoid/Parser_Unification/Instructions_for_editors)). Each of these becomes a row of the syntax step with made-up cases, shown by both
parsers as the names are; the list says where to look, and the cell is what our image of 1.47 does:

- a heading's line that ends in `__NOTOC__` or the like, a heading that a template begins inside a line, and `<includeonly>=</includeonly>` around a heading;
- what a template gives at the beginning of a line ([T2529](https://phabricator.wikimedia.org/T2529)), and blanks at a template's edges ([T368719](https://phabricator.wikimedia.org/T368719));
- a row of a table that goes from `<td>` to `|`, which is two rows in the classic page and one in Parsoid's ([T417705](https://phabricator.wikimedia.org/T417705));
- HTML tags where a table's attributes stand, which Parsoid drops with what they hold;
- quotes for bold and italic without an end ([T374727](https://phabricator.wikimedia.org/T374727)), and links to other wikis, whose titles Parsoid does not normalise ([T379645](https://phabricator.wikimedia.org/T379645));
- errors of footnotes ([T398402](https://phabricator.wikimedia.org/T398402)) and of `DEFAULTSORT` ([T386731](https://phabricator.wikimedia.org/T386731), measured already).

**Which of the two matters for whom** ([overview](https://www.mediawiki.org/wiki/Parsoid/Parser_Unification)). Wikimedia means to take the classic parser out of MediaWiki in the end, without a date there. Kiwix is named among those who use Parsoid's HTML, so an offline copy that is to be like Kiwix's needs
Parsoid's form, not the classic one that ours makes. The classic parser still expands the templates and functions for Parsoid, so the tables of trees and expansion, and our expander, are right for both.

**Wikimedia's own measure can be used here** (the owner's idea, 2026-12-29). For its [Confidence Framework](https://www.mediawiki.org/wiki/Parsoid/Parser_Unification/Confidence_Framework) Wikimedia renders thousands of pages of a wiki with both
parsers and compares [pictures of them](https://www.mediawiki.org/wiki/Parsing/Visual_Diff_Testing). A page is the same to the pixel, or differs only in vertical space, or may have a fault.

- **Classic beside Parsoid is measured already**, with [results for each wiki](https://www.mediawiki.org/wiki/Parsoid/Parser_Unification/Confidence_Framework/Reports/Wikipedia): of 6,506 pages of the Ukrainian Wikipedia in May 2026 49.19% were the same to the pixel,
  98.36% but for vertical space, and 1.64% may have a fault; of 38,948 of the English one in June 75.27%, 98.78% and 1.22%. We cite these with their dates and do not measure them again.
- **For ours, and for others that make HTML,** the same tools ([visualdiff](https://github.com/wikimedia/integration-visualdiff), which drives a browser, and [uprightdiff](https://github.com/wikimedia/integration-uprightdiff), which compares the pictures)
  and the same three classes, so that our numbers can stand beside Wikimedia's. Each is compared with both, classic and Parsoid.
- **What it does not tell:** which feature is at fault, so it fills no cell; nor what no picture shows, such as addresses of links, titles and categories. The comparing of the HTML stays beside it.
- **Noise that they hide first** (site notices, category boxes, collapsed tables, charts) is listed in their settings, which we would take over as they are and name each change.
- **Not checked:** neither tool was run here; how long a page takes; and their licences, since GitHub recognises none for them. They would be downloaded at a pinned commit and run, never copied.

**Kiwix's files as a source of real pages** (the owner's idea, 2026-12-29). A [ZIM file](https://download.kiwix.org/zim/wikipedia/) of Kiwix holds the pages of a whole wiki as MediaWiki rendered them,
so very many pages can be compared without asking a wiki for one.

- **Only pages where nothing changed** between the start of Kiwix's build and our dump. That holds for the page and for every template, module and style that it uses, which our renderer lists
  (`Rendered.used`). The start counts and not the date of the file, since a build takes days. With a build older than the dump the dump alone tells it: each of these
  pages has its last edit before the start. A template that is used and not in the dump counts as changed. With a newer build the wiki must be asked for the changes since the dump.
- **The same clean-up on both sides:** [mwoffliner](https://github.com/openzim/mwoffliner), which makes these files, rewrites links and pictures and drops parts of the page.
- **Left out or counted apart:** pages that depend on the date, on Wikidata, or on files of Commons that changed.
- **A difference is a question, not a verdict.** The wiki ran another version of MediaWiki, and perhaps Parsoid. MediaWiki 1.47 in the container stays the judge.
- **Begin small and without pictures:** the Crimean Tatar Wikipedia's `nopic` file of September 2026 has 56 MB.
- **Not checked:** whether a ZIM tells the revisions of its pages and the start of its build, and which reader to use ([libzim](https://pypi.org/project/libzim/) is openZIM's own for Python).

## 4. Speed

A table of its own, since a fast wrong answer is no gain: beside each time stands the share of pages that came out right.

- **Like with like:** a tree against MediaWiki's preprocessor; expansion against `expandtemplates`' work; HTML against the whole parser, once for the classic one and once for Parsoid.
- **What is timed:** the work inside a running process, from a text in memory to a result in memory. Not the start of the program (a line of its own), not reading files, not JSON.
- **Pages:** a made-up set that anybody can have (short, long, many templates, big table, much Lua, hostile), in the repository; and public pages named by wiki, page id and revision, never copied.
- **Conditions:** one named computer with nothing else running, one core, templates in memory, five rounds or more; median and slowest tenth, cold and warm apart, peak memory beside them.
- **MediaWiki** with LuaSandbox and opcache (the image has it off on the command line, `opcache.enable_cli`), its parser cache off, called in PHP and not over HTTP. It is "MediaWiki's software on this computer", never "Wikipedia".

**What would mislead,** and so is said on the page or avoided:

- a parser that reads only templates against one that reads everything;
- MediaWiki reading templates from its database while others have them in memory: they are put into its cache first;
- a warm JVM against a new PHP process, or a C part against its slow Python stand-in;
- a mean over pages, which one long page decides;
- numbers from CI's shared computers, or of two dates in one row.

Speed is measured by hand, for a release of ours or a new edition, and always dated.

## 5. How it is run

| | Who and when | Limit |
| --- | --- | --- |
| Look for new releases (PyPI, npm, Maven Central, Packagist) | CI, weekly | minutes |
| Run what changed: one parser, all cases | the same job, which opens a pull request | 30 minutes in all, else the job fails |
| New MediaWiki: its answers, then every parser | by hand, once for each version | none; one evening is the aim |
| Real pages, use of features, speed | by hand, for an edition | none |

The limits are aims, not measurements. [`snapshot-refresh.yml`](../../../.github/workflows/snapshot-refresh.yml) already opens a pull request in this way, started by hand today; no merge without a person.

**Containers.** One image for each parser: the base image by its digest, the parser by exact version, its dependencies by a lock file. Building needs the network; **running has none**, no secrets, a read-only
disk, and limits of time and memory, since it is other people's code on hostile input. The job's token exists only in the last step, which opens the pull request.

**In the repository:** adapters, lock files, `rows.tsv`, made-up cases with MediaWiki's answers, results as one TSV for each parser and version (case id, state), the notes, the page. Old
versions' results stay, and give "since version".

**Never in the repository:** pages of real wikis, other projects' test suites and what parsers made of them, since they name accounts. They are downloaded at a pinned commit, checked by SHA-256 and kept
under `~/.cache/mediawiki4s/`. A result names such a case by suite and number, a real page by wiki, id and revision.

## 6. Where it is published

- **`docs/parser-features.md`**, written by the script: the tables above, the date, the versions, how to run it again.
- **`docs/parser-features.json`** beside it: every row, cell, count, origin and use. Others can build on it without reading Markdown.
- **Later, perhaps, a page on mediawiki.org** beside the present list. The script writes its wikitext and the owner posts it; no agent posts anything.

**Licences.** MediaWiki's tests are under the GPL (the head of `parserTests.txt` says so), mwparserfromhell's under MIT, Sweble's under Apache 2.0. We run them and publish numbers and
names of tests, no copies. Each parser keeps its licence: the images are built where they run and are never published. Data and page could be CC0, so that a wiki may take them.

## Approaches

| | For | Against |
| --- | --- | --- |
| **A. A folder here, outside the sbt build**, written so that it can move (recommended to begin with) | `wikitext-truth.sh`, its container and the saved answers are here; nothing new to set up | Python, Node, PHP and Java in one more corner of a Scala project; a table about others that stands in our house |
| **B. A repository of its own** (recommended before it is announced) | neutral; others can send adapters; weekly data does not fill our history; our parser is taken as a release, like any other | the owner has to create and look after it; the judge's script is needed in both places |
| C. Only our own gaps: a script over `siteinfo` and our tests | small, and useful at once | tells nobody how parsers compare |

**Decided: C as the first step of A, then B** once there are three or four columns and before authors are asked. It is no sbt module in any case: nothing would depend on it. Until the move the folder
`parser-features/` uses our code only through a jar and the judge only through its script, so moving is a copy of the folder.

Not taken: gathering what each parser says of itself. It is quick, and it is the page that exists today.

## 7. Steps

Each lands by itself.

1. **Our gaps, ranked** ([plan](../plans/2026-12-29-parser-features-gaps.md)), before Wikidata. Scripts read `siteinfo` of the wikis above and of the eleven, make the name rows (227 or a few more), ask MediaWiki
   about a person's made-up cases for them, run our parser, and count use on the 30 wikis: the small ones and the Ukrainian first, then the German and the English. Answers that depend on the language get a table of their own. Out comes one page: name, use, our
   state. It needs no other parser, and tells what to build next.
2. **Syntax rows and Parsoid**, both from the image that we have: `rows.tsv` over the parser tests, the comparing in the container. The first real table, HTML.
3. **Trees:** mwparserfromhell, wikitextparser, Sweble, wikiparser-node. The trial of 2026-12-26 ran all four on templates ([note](../../research/2026-12-26-wikitext-parsers.md)).
4. **Expansion and text:** wikitextprocessor, wtf_wikipedia, Pandoc. Then the weekly job, and the move to a repository of its own.
5. **Speed,** and "how close" on random pages.
6. **The API table,** when our server is merged. Its rows are requests, forms of answers, errors, and which tools work when only the address is changed. A library without a server is "not its aim". The
   saved answers of `wikitext/api` are its first cases. Parsoid's own address (`transform`) is a row of its own.

**Left out:** wikitext made from HTML, visual editors, linters, proprietary parsers, versions of MediaWiki other than one at a time, and a single score.

## Risks

- **Work that never ends.** Each column can break every month. A broken adapter shows "not measured since", and nothing else waits for it.
- **Half of the tags have no judge.** The image holds the extensions of 18 of the 36 tags, and `<math>` also needs a service. The others stay "no judge" until somebody adds the extension.
- **The wikis run a newer MediaWiki than the judge** (1.48 against 1.47). A name that 1.47 lacks is "no judge" too.
- **Parsoid replaces the classic parser**: it is [the default of 1.47](https://www.mediawiki.org/wiki/Release_notes/1.47), and Wikimedia wants [all its wikis on it by the end of June 2027](https://www.mediawiki.org/wiki/Parsoid/Parser_Unification/Updates).
  Parsoid's column then becomes the judge. So the judge is a field of each result, not an assumption.

## Not checked

- No parser was installed or run for this design. What Sweble's engine and mwlib expand and render was not read in depth.
- The use of features was not counted, so nothing here says which gap is the largest. Nor is it known how long a full run takes.
- Whether wikitextprocessor, Pandoc and wtf_wikipedia can be given a wiki's own namespaces and pages in the form that a case needs.

## Decided

By the owner, 2026-12-29:

1. **Where:** a folder here first (`parser-features/`), then a repository of its own, which the owner creates before the table is announced.
2. **When:** step 1 comes before Wikidata, since it shows whether Wikidata is the largest gap.
3. **The order of rows** goes by 30 wikis, [listed above](#1-the-rows) and chosen by the rule there: fifteen Wikipedias, seven Wiktionaries, seven Wikisources and the English Wikivoyage.
4. **Classic and Parsoid** have a column each, and every other column of HTML names the one that it is measured against.
5. **The parsers' authors** are written to by the owner. They get two weeks to answer, and then the table is published in any case.
