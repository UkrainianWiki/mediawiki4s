# Our Gaps, Ranked by Use: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** One page, `docs/parser-features.md`, that lists every tag, parser function, variable and switch that Wikimedia's wikis report, with its use on 30 wikis and whether our modules have it, the most used gap first.

**Architecture:** Three parts that meet in files. **Names** come from `siteinfo`. **States** come from made-up cases that MediaWiki 1.47 and our renderer both answer. **Use** comes from dumps: which names a
page's own text has, and which the templates have that MediaWiki says it transcludes. A script joins them into the page. It judges and counts nothing itself.

Status: approved by the owner, 2026-12-29, with wikis in more scripts, a rule for choosing them, and the dumps on a disk of their own. The amendments are in.

**Tech Stack:** Python 3 without packages for `parser-features/`; Scala 3 for our side and for reading dumps; the container of `scripts/wikitext-truth.sh`. No new library.

**Spec:** [the design](../specs/2026-12-29-parser-features-design.md), step 1. No other parser, no speed, no syntax rows, no Kiwix here.

## Global Constraints

- MediaWiki 1.47.1 decides every state. Rows come from `siteinfo`, never from our tables.
- **A failing case is never removed.** A case goes only with a reason in the same pull request.
- Use orders the rows and never changes a state. Wikis stand side by side and are never added up.
- Nothing is sampled: a wiki is counted whole or has no column. What the count cannot see is said on the page.
- In the repository: names, words of wikis, made-up cases, answers to them, counts. Never a text, a title or an id of a wiki's page.
- Downloads go to a folder in the site's own layout on a disk with room, never to the home disk; one at a time, checked against the site's SHA-1, at least 100 GB left free, and the folder's README gets a line for each. They are read,
  never run. The small wikis come first, the German and the English Wikipedia wait for pull request 4.
- Requests name no person: `MEDIAWIKI4S_USER_AGENT` if set, else the project's page.
- CONTRIBUTING.md's code style; warnings are fatal. Four pull requests. Never merge without the owner's word.

## What there is already

| | Used for |
| --- | --- |
| `wiki.site.markupWords`, `SiteInfo.readMarkupWords` | a wiki's words for each name, `#` where a function needs it |
| `WikiSyntax.functionId`, `variableId` (private to `wikitext`) | from the word in a page to MediaWiki's name |
| `Wikitext.parse` and `parseTranscluded`, `Document.all` | calls and tags of a page as it is viewed, and as its callers get it |
| `Functions`, `Variables`, `Switches.Ids`, `Problem.Kind` | what we have, and how we say that we lack something: `NoFunction`, `NoVariable`, `NoTag`, `NoLuaLibrary` |
| `PageCase`, `Answers` in `wikitextExpand`'s tests, `ViewCase` in `wikitextHtml`'s | a case, its wiki, and running it |
| `scripts/wikitext-truth.sh expand`, `html` | MediaWiki's answers; the first line has the container's own `siteinfo` |
| `PageFile`, `TableFile` | a dump file read on several threads; `templatelinks` and `linktarget` as typed rows |

Counted for this plan on 2026-12-29, over the 227 names of the design:

| | Names |
| --- | ---: |
| The container can judge, once it loads the extensions that its image has | 172: 138 functions and variables, 18 tags, 16 switches |
| It has no judge for (3 of the switches would get one if DiscussionTools and MultimediaViewer load there) | 55: 30, 18 and 7 |
| Of the 80 names that MediaWiki's tests never call, with a judge | 26 |
| Names with a judge that no saved case of ours has | 56: 40, 10 and 6 |

**A trap:** `Truth.php` registers all tags of `WikiSyntax.wikimedia` with a function that gives nothing, so that the preprocessor knows them. For `<score>` it would so answer with an empty text. Only a tag that a
loaded extension brought may be judged.

## Decisions

**Where things live**

- **The names that a text uses: in the library**, `mediawiki4s-wikitext`. A bot asks the same question before it renders a page ("does this need what we lack?"), and it needs the private word tables.
- **The count over dumps and our adapter: one unpublished project** `wikitextTools` (`wikitext/tools`), as `benchmarks` is, tested as everything else. Its jar is all that the folder sees of our code.
- **Cases, answers, counts and the script that joins them: `parser-features/`**, outside sbt, so that it can move.

**The page is `docs/parser-features.md`** from the start, with `docs/parser-features.json` beside it, though it has only our column now. The later table grows on the same page, so links to it stay right.

**How a name is found.** By the words of that wiki: `{{ЯКЩО:` is found because `siteinfo` gives the word for `if`. A `{{#tag:ref|…}}` counts for `ref` and for `tag`. A name that is both a function and a variable is one row.
Not found, and said on the page: a name put together by a template (`{{ {{{1}}} }}`), and one in the text of a tag that holds no wikitext for our parser (`<gallery>`, for example).

**Lua.** A module's text is not wikitext. Two things are read in it as they are written: the names in `callParserFunction`, `extensionTag` and `preprocess` when they stand there as a plain string, and the libraries `mw.wikibase`,
`mw.ext.…` and `mw.smw`. The libraries get **rows of their own**, in a group "Lua libraries", with the source "module texts" and not `siteinfo`. Without them Wikidata would show only as `#property`, and whether Wikidata is the
largest gap is what this step has to tell. Names made while a module runs are missed, so these figures are marked "at least".

**Which pages are counted.** Pages of the wiki's content namespaces (`siteinfo` marks them) that are no redirects. Talk and user pages are left out.

**On a Wikisource a work is counted, not its scans.** `siteinfo` of all seven marks `Page:` (one scanned page each) and `Index:` as content (asked on 2026-12-29). Counted as they are, one text would count twice, once as a scan and
once in the work that shows it, and the scans would drown the works. So `Page:` and `Index:`, whose numbers `meta=proofreadinfo` tells, are not counted as pages, and `Page:` is taken as a template is: a work that shows its scans
by `<pages>` takes over the names in their text. MediaWiki records that: of 40 random works each, 21 on the Ukrainian, 22 on the French, 12 on the Bengali and 8 on the German Wikisource have `Page:` pages in their `templatelinks`; 3 on
the English, 2 on the Arabic, none on the Hebrew, where many works are not made from scans. Two things follow, and the page says both: `<pages>` may show only a part of a scan, and scans that no work shows yet are left out. The
JSON has the figures of the `Page:` pages alone beside the others.

**Use through templates.** `templatelinks` tells for each page all templates and modules that it transcludes, those inside others too. So no chain is followed: a page uses what stands in its own text, and what stands in each page
that the table names for it, read as transcluded. Two figures for each name and wiki, both numbers of pages: **in its own text**, and **in all**. The second orders the rows. It is an upper bound, since a branch may
never be taken.

**A state** comes from cases only, at least three with a judge for each name:

| Our answer to a case | |
| --- | --- |
| the same text (expansion) or HTML, to the character | same |
| another, and we tell a problem | told |
| another, and we tell none | **silent** |

- `yes`: all are the same. `partly n/m`: some are. `no`: none is.
- `no, says so`: no judge, and our answer to a case tells that we have no such name.
- `not measured`: no judge, and we do not say that we lack it; or fewer than three cases.
- Never `yes` for a name for which we tell `NoFunction`, `NoVariable` or `NoTag` of that very name: such an answer counts as told, even where MediaWiki leaves the call as we do.
- A case in which MediaWiki does not run the name is a **control**, marked in the cases: it counts only when we differ.
- The cases by language count for the state on `uk` and `en`, the languages of our rules, and for no other.
- The page marks a name with any **silent** case, and lists those first of all: a gap that is told harms nobody unseen.

HTML is compared to the character here, which is harder than the design's rule. The normalising in the container comes with other parsers, in step 2.

**Cases for names.** A person writes them; MediaWiki answers. For each name with a judge: one usual, one with an empty or missing value, one odd (a wrong value, another name's word, the wiki's own word in Ukrainian). Our saved
cases count too, by a rule that no one has to apply by hand: one that calls exactly one name counts for that name. So a wrong answer is never put on the wrong row. For the 55 without a judge one case each is enough.
56 names with a judge have none of ours yet, so expect at least 220 new cases.

**Cases for languages.** Some answers depend on the wiki's language, not on the name: `formatnum`, `plural`, `grammar`, `#time` with names of months and other calendars, `{{DIRMARK}}`, the variants `-{…}-`. For these the same dozen
made-up cases are asked in each of the wikis' seventeen languages, from a container with that content language. They get a table of their own on the page, names by languages, and do not change the state of a name, which is judged
in Ukrainian and English. **A language that we lack is a finding** (`NoLanguage`, state "no, says so" in that column) and never fails the run. Today we have rules for `uk` and `en` alone, so nearly all of that table will say so.
The container uses MediaWiki's defaults, and a wiki may set others: see Hindi and Arabic below.

**Which wikis: the owner's rule.** A wiki is in only if it covers something that the others do not, and the smallest wiki that covers it is taken.

1. **The reason comes first:** one line a wiki, in `parser-features/wikis.tsv`, written before its count and shown on the page ([the reasons](#why-each-wiki)).
2. **The count tests it.** The page shows what each wiki changed, by thresholds chosen now, before any count. A name is **used noticeably** on a wiki when at least 1% of its counted pages have it, and at least 100 pages.
   It is **noticeable only there** when it is under 0.1% on every other wiki. It is **ranked much higher there** when it is among that wiki's 50 most used names and among the 100 most used of no other.
3. **A wiki that changes nothing is marked redundant** and left out of the next update. One that is kept because our own tools work there says so instead. Wikis are tried one at a time, the largest first, each against those still in: so of two that show the same the
   smaller stays.
4. **A name that no wiki uses noticeably** is a reason to look for a wiki that does, not for more large ones. The page lists these names.

Use cannot show a reason such as "digits of its own", since those are answers and not names. So a wiki whose reason is its language has a second test: does MediaWiki answer the cases for languages there as in no other language of the list, in what the reason names?
Names of months and days do not count, as every language has its own. Only a wiki that fails both tests is redundant.

**How the page shows 30 wikis.** A column for each is too wide to read. So a row has the largest share, and where it is, for each project: Wikipedias (15), Wiktionaries (7), Wikisources (7), Wikivoyage (1); on how many of the 30 the name is used at all;
and our state. A second, short table has a line for each wiki with its five most used gaps, so that no wiki is lost behind a large one, the Ukrainian ones first. The JSON has every figure of every wiki. Not chosen: a table for each project
(the same rows three times over) and a table to unfold in each row (does not show in every reader of Markdown, and cannot be compared).

**Making it again.** `python3 -I parser-features/make.py` joins the committed files into both documents, without network, in seconds. `--check` says whether they are up to date, and CI runs it. The slow parts have commands of their own,
run by hand: `names.py` (new names), `scripts/wikitext-truth.sh names` (a new MediaWiki or new cases), `use.sh` (a new dump). A change of the renderer changes our answers, which a spec notices.

## Dumps, sizes and times

Files of [2026-12-01](https://dumps.wikimedia.org/backup-index.html), in MB as the site's `dumpstatus.json` gives them. `pages-articles` has all pages but talk and user pages.

| | GB: `pages-articles` | GB: `templatelinks`, `linktarget`, `page`, `page_props` |
| --- | ---: | ---: |
| **Wikipedias:** Crimean Tatar | 0.01 | 0.01 |
| Hindi | 0.24 | 0.14 |
| Georgian | 0.26 | 0.10 |
| Thai | 0.52 | 0.16 |
| Bengali | 0.55 | 0.21 |
| Hebrew | 1.17 | 0.21 |
| Turkish | 1.08 | 0.49 |
| Serbian | 1.19 | 0.46 |
| Persian | 1.51 | 0.87 |
| Arabic | 2.05 | 1.87 |
| Chinese | 3.47 | 1.30 |
| Japanese | 4.81 | 0.61 |
| Ukrainian, at hand, as the [content export](https://dumps.wikimedia.org/other/mediawiki_content_current/) | 3.16 | 0.79 |
| German, three tables at hand | 8.04 | 1.04 |
| English, three tables at hand | 26.01 | 9.06 |
| **Wiktionaries:** Ukrainian | 0.02 | 0.01 |
| Japanese | 0.10 | 0.09 |
| Polish | 0.16 | 0.16 |
| German | 0.27 | 0.19 |
| Chinese | 0.30 | 1.05 |
| French | 0.90 | 0.92 |
| English | 1.70 | 5.13 |
| **Wikisources:** Ukrainian | 0.16 | 0.05 |
| Arabic | 0.27 | 0.02 |
| Bengali | 0.36 | 0.04 |
| Hebrew | 0.47 | 0.07 |
| German | 0.58 | 0.06 |
| French | 2.62 | 0.34 |
| English | 3.45 | 0.50 |
| **Wikivoyage:** English | 0.13 | 0.03 |

To download: **83 GB**, of it 44 before pull request 4. The order is by size, with the English Wiktionary after the other small ones, then the German and last the English Wikipedia. The Chinese Wikisource (13.6 GB) is left out.

`page` and `page_props` are not needed for the count: they check it (Task 7, step 2).

### Why each wiki

| Wikis | Reason |
| --- | --- |
| The three Ukrainian ones | our own tools work there |
| English and German Wikipedias | scale |
| Hebrew, Arabic and Persian Wikipedias | right to left |
| Persian and Bengali Wikipedias | digits of their own |
| Japanese, Chinese and Thai Wikipedias | no spaces between words |
| Chinese Wikipedia | conversion between scripts, with nine variants |
| Hindi Wikipedia | combining letters |
| Serbian Wikipedia | conversion between Cyrillic and Latin |
| Turkish Wikipedia | dotted and dotless i |
| Georgian Wikipedia | its capital letters: a title's first letter was a gap of our `TitleCodec`, since mended |
| Crimean Tatar Wikipedia | the owner's wish; the letters of Turkish and conversion between Cyrillic and Latin on a very small wiki, whose [Kiwix file](../specs/2026-12-29-parser-features-design.md#3-how-a-cell-is-decided) can be compared too |
| English Wikivoyage | maps and listings |
| The other Wiktionaries | much Lua |
| The other Wikisources | scanned pages, and texts transcluded from them |

**What is known before the count.** The Crimean Tatar Wikipedia covers what Turkish is there for: MediaWiki 1.47 has one class for both languages (`LanguageTr`: `{{ucfirst:istanbul}}` is `İstanbul`), and the same plural forms and separators. It
also converts between two scripts, by a converter of its own (`CrhConverter`; variants `crh`, `crh-cyrl`, `crh-latn`). So the Turkish Wikipedia stays only if its use of names differs, and the Serbian one if that does or its converter shows something else.
Georgian letters behave alike on every wiki (`{{ucfirst:აბგ}}` changes nothing, `{{uc:აბგ}}` gives `ᲐᲑᲒ`), so one made-up case in any language tests the rule; the Georgian Wikipedia tests it on many real titles.

**What each script or language tests that the others do not.** The first two columns are what each wiki answered on 2026-12-29 to `{{formatnum:1234567.89}}` and to `{{#time:j F Y|2026-12-29}}`; plural forms are those of
MediaWiki 1.47's `plurals.xml`.

| | `formatnum` | `#time` | Plural forms | Only here |
| --- | --- | --- | ---: | --- |
| Hebrew | 1,234,567.89 | 29 דצמבר 2026 | 4 | right to left with Latin digits; the Hebrew calendar (`xj`) |
| Arabic | 1٬234٬567٫89 | 29 ديسمبر 2026 | 6 | most plural forms; Arabic separators between Latin digits, though MediaWiki's default has Arabic digits |
| Persian | ۱٬۲۳۴٬۵۶۷٫۸۹ | ۲۹ دسامبر ۲۰۲۶ | 2 | right to left with digits of its own, in dates too; the Iranian calendar (`xi`) |
| Japanese | 1,234,567.89 | 29 12月 2026 | 1 | no spaces between words, so links without a trail; one plural form |
| Chinese | 1,234,567.89 | 29 12月 2026 | 1 | the variants `-{…}-`, which change text all over a page |
| Hindi | 12,34,567.89 | 29 दिसम्बर 2026 | 2 | groups of two digits with Latin digits, though MediaWiki's default has Devanagari digits |
| Bengali | ১২,৩৪,৫৬৭.৮৯ | ২৯ ডিসেম্বর ২০২৬ | 2 | groups of two digits with digits of its own |
| Thai | 1,234,567.89 | 29 ธันวาคม 2026 | 1 | no spaces between words; the Buddhist calendar (`xk`) |
| Serbian | 1.234.567,89 | 29 децембар 2026 | 3 | the variants `sr-ec` and `sr-el` |
| Turkish | 1.234.567,89 | 29 Aralık 2026 | 2 | `i` with the capital `İ` |
| Crimean Tatar | 1.234.567,89 | 29 dekabr 2026 | 2 | both of the lines above, with other variants |
| Georgian | 1 234 567,89 | 29 დეკემბერი 2026 | 2 | letters whose capitals no title begins with |

`{{DIRMARK}}` gives the right-to-left mark on the first three and the left-to-right one on the others.

**Two wikis differ from MediaWiki's defaults** (Arabic and Hindi digits), and `siteinfo` does not say so in any place that we know. Whether our `ExpansionSite` can learn it is a question for the languages' own plan.

**Times, measured** on 2026-12-29, 12 threads, beside other work: 1 h 52 min for the 30 wikis one after another, from 8 s (Ukrainian Wiktionary) to 36 min (English Wikipedia); the Ukrainian Wikipedia took 6 min, the German one 8. The estimates had been
10 min, half an hour for the German and up to two hours for the English one.

**Memory, measured:** 2 to 4 GB for most, 3.4 GB for the English Wikipedia, 7.3 GB at the most, for the English Wiktionary. The aim was 8 GB.

**What the count said of the wikis:** by the owner's rule 13 of the 30 are redundant ([the table](../../parser-features.md#why-these-wikis)).

## Review Focus

1. A tag of `Truth.php`'s stand-ins never passes for a judge.
2. A template that transcludes nothing itself but stands in a page: its names count for the page. One in its `<noinclude>` does not. The same for a scan on a Wikisource, which is never a page of its own.
3. A page that calls a template by a redirect: the template's names count. A template edited or deleted between the two dump files is counted as lacking and its number told.
4. A name in a comment, in `<nowiki>`, or in a parameter's name is not a use.
5. A case with a problem that is right by chance: the same text is "same", problem or not.
6. The page never adds wikis up and never shows a share without its number of pages.

---

## Pull request 1: which names a text uses

### Task 1: `MarkupUse`

**Files:** Create `wikitext/core/src/main/scala/…/wikitext/MarkupUse.scala`; modify `Document.scala`, `wikitext/core/DECISIONS.md`, `docs/compatibility.md`. Test: `MarkupUseSpec`.

**Interfaces — produces:**
- `final case class MarkupUse(tags: Set[String], functions: Set[String], variables: Set[String], switches: Set[String])`, each by MediaWiki's name (`if`, `pagename`, `notoc`), with `++` and `isEmpty`
- `Document.markupUsed(switches: Set[String]): MarkupUse`, the names of the switches given, since a wiki's words do not tell which are switches (`siteinfo`'s `doubleunderscores` does)

- [ ] **Step 1: Write the failing test,** each line with the words of an Ukrainian wiki:

| Text | Uses |
| --- | --- |
| `{{#if:{{PAGENAME}}\|a}}`, and the same in Ukrainian words | `if`, `pagename` |
| `{{PAGENAME:x}}` | the function `pagename`, not the variable |
| `{{if:x}}`, `{{#nosuch:x}}`, `{{{PAGENAME}}}` | nothing |
| `{{#tag:ref\|{{lc:A}}}}` | the tag `ref`, the functions `tag`, `lc` |
| `{{#tag:{{{1}}}\|x}}` | `tag` alone |
| `<ref>{{uc:a}}</ref><poem>x</poem>` | the tags, and `uc` |
| `<nowiki>{{lc:A}} __NOTOC__</nowiki>`, `<!-- <ref/> -->` | the tag `nowiki`; nothing |
| `__NOTOC__`, `__БЕЗ_ЗМІСТУ__`, `__notoc__`, `__NOSUCH__` | `notoc` for each but the last |
| `<noinclude>{{lc:A}}</noinclude>`, read as viewed and as transcluded | `lc`; nothing |
| 100,000 open `{{#if:` | ends within a second on a default stack |

- [ ] **Step 2: Run** `sbt "wikitextCore/testOnly *MarkupUseSpec"`. Expected: does not compile.
- [ ] **Step 3: Implement** over `Document.all` without links, with `WikiSyntax.functionId` and `variableId`. `html`'s `Switches` stays as it is: it takes switches out of a text that was expanded.
- [ ] **Step 4: Run** `sbt "wikitextCore/test" "wikitextHtml/test"`. Expected: all pass.
- [ ] **Step 5: Commit** "The names of a wiki's markup that a text uses". Pull request 1.

## Pull request 2: names, cases and our states

### Task 2: The names

**Files:** Create `parser-features/README.md`, `parser-features/wikis.tsv` (wiki, project, reason, whether it is kept for our tools), `parser-features/names.py`, `parser-features/siteinfo/{wiki}.json`, `parser-features/names.json`, `parser-features/tests/test_names.py`.

- [ ] **Step 1: Write the failing test** on two small made-up wikis: a name of one alone; a function and variable of one name; `<ref>` and `ref`; words that differ by language; a wiki that answers with an error stops the script and writes nothing.
- [ ] **Step 2: Implement.** `names.py` asks 33 wikis, one at a time with a pause of 5 s: the 30 and, of the design's eleven, Commons, Wikidata and mediawiki.org. It keeps of each answer the names, words, namespaces and version, and of a Wikisource what `meta=proofreadinfo` tells.
  `names.json` has for each name: its kinds, the wikis that have it, and its group for the page. The groups are a list in the script; a name in none goes to "Other", and the script tells it.
- [ ] **Step 3: Run** `python3 -I -m unittest discover parser-features/tests` and the script. Expected: 227 names or a few more, since 22 wikis are new. Read the diff for names of people. Commit.

### Task 3: The cases, and MediaWiki's answers

**Files:** Create `parser-features/cases/{names,languages}.jsonl`, `parser-features/answers/mediawiki-1.47.jsonl`, `parser-features/answers/languages/{language}.jsonl`. Modify `scripts/wikitext-truth.sh`, `docker/wikitext/Truth.php`, `CONTRIBUTING.md`.

**Interfaces — produces:** a mode `names {in.jsonl} {out.jsonl} [{language}]`, the content language `uk` when none is given. Lines in are `{"id","name","as":"text"|"html","title","text","pages"}`; lines out have `"given"` too. The first line has the container's `siteinfo` and `"judged"`, the names that it truly has.

- [ ] **Step 1: The mode.** It loads the other extensions of the image that bring a name: CategoryTree, ImageMap, InputBox, Math, Poem, TemplateData, and for three switches DiscussionTools and MultimediaViewer, if they load. It does so in this mode alone, so that no saved answer of another mode changes. `judged` leaves out
  the stand-ins of `Truth.php`. `<math>`, `<chem>` and `<ce>` may need a service that is not there: if their answer is an error, they have no judge.
- [ ] **Step 2: Check the trap:** a case `<score>c</score>` comes back without a judge, `<poem>a</poem>` with one.
- [ ] **Step 3: Write the cases** as decided above, the 56 names without one of ours first. Counts of a wiki (`NUMBEROFEDITS`) are asked in the container's empty wiki.
- [ ] **Step 4: The cases for languages:** one file, asked in `uk`, `en`, `de`, `fr`, `pl`, `he`, `ar`, `fa`, `ja`, `zh`, `hi`, `bn`, `th`, `sr`, `tr`, `ka`, `crh`. At least: `formatnum` of 1234, 1234567.891 and back with `R`; `plural` of 0, 1, 2, 3, 11, 100 with six forms; `#time` with the
  long and short month and weekday, and each of `xj`, `xi`, `xk`, `xt`; `DIRMARK`, `#dir`, `padleft` with digits; `-{…}-` plain and with variants; `ucfirst`, `lcfirst`, `uc` and `lc` of `istanbul`, `ISIK`, `ıi` and Georgian letters, and `PAGENAME` on pages whose titles begin so; `grammar` with a case the language has.
- [ ] **Step 5: Run** the mode twice. Expected: the same bytes, since its clock stands still. Commit.

### Task 4: Our answers

**Files:** Create the project `wikitextTools` in `build.sbt` (unpublished, on `wikitextHtml`, `wikitextLua`, `dumpsPages`, `core`), `wikitext/tools/src/main/scala/…/wikitext/tools/{Answers,Main}.scala`, `parser-features/answers/ours.jsonl`. Test: `OurAnswersSpec`.
Move what `PageCase` and `ViewCase` do to read a line into the project where the adapter needs it; the tests of `expand` and `html` keep theirs if moving would tie them to it.

**Interfaces — produces:** `Main answers {mediawiki.jsonl} {out.jsonl}`: for each case `{"id","given","problems":["NoFunction:property"]}`, by the public API of the modules alone.

- [ ] **Step 1: Write the failing test:** a case that agrees, one that tells a problem, one that throws (its line has `"failed"`, the rest go on), and that `ours.jsonl` is what the adapter gives today.
- [ ] **Step 2: Implement, run** `sbt "wikitextTools/test"`. Expected: pass. From now on a change of the renderer that changes an answer fails this spec until `ours.jsonl` is written again, as with other saved answers. Commit.

### Task 5: States and the page

**Files:** Create `parser-features/make.py`, `parser-features/tests/test_make.py`, `docs/parser-features.md`, `docs/parser-features.json`. Modify `.github/workflows/build.yml` (the unit tests and `make.py --check`), `README.md`, `CONTRIBUTING.md` and `CLAUDE.md` (a pointer each).

- [ ] **Step 1: Write the failing test:** each state of the table in "Decisions" from made-up answers, among them two cases only, a language that we lack beside one that we have, a silent one beside two that are the same, no judge with and without our problem; a saved case with two names counts for neither; `--check` fails when a document
  was changed by hand.
- [ ] **Step 2: Implement.** The page has: what it is and is not, the versions and dates; the names with a silent difference; the gaps; all names by group. Without use the gaps stand by the number of wikis that have them, and the page says that use is to come.
- [ ] **Step 3: Read every `silent` case.** A bug of ours is told to the owner and written in the `DECISIONS.md` of its module. It is not mended in this pull request, and its case stays.
- [ ] **Step 4: Run** `python3 -I parser-features/make.py --check`. Expected: nothing to do. Commit. Pull request 2.

## Pull request 3: use on 28 wikis

### Task 6: The count

**Files:** Create `wikitext/tools/src/main/scala/…/wikitext/tools/{MarkupCount,ModuleUse}.scala`. Test: `MarkupCountSpec`, `ModuleUseSpec`.

**Interfaces:**
- Consumes: `MarkupUse`; `PageFile.fold`; `TableFile.fold` over `LinkTargetTable` and `TemplateLinksTable`.
- Produces: `ModuleUse.of(source: String): ModuleUse(markup: MarkupUse, libraries: Set[String])`
- Produces: `MarkupCount.of(pages, templateLinks, linkTargets, site, names): Counted`, and `Main count {folder} {siteinfo} {names} {out.tsv}`. A line is `name`, `own`, `all`; the head has the wiki, the day, the pages counted and the targets that were not found

It works in three passes: the pages (names of each counted page's own text, and of each page as transcluded, but only of those that have any), then `linktarget` (which ids are those pages), then `templatelinks` (each page takes over the names of its targets).

- [ ] **Step 1: Write the failing test** on a made-up wiki of about ten pages (`MadeExport` of `dumps/pages` shows how to write one): the cases of "Review Focus" 2 to 4; a redirect and a talk page not counted; a Wikisource with a work, two scans and an index; a page that has a name itself and by two templates counts once; a target without a page is told;
  one thread and four give the same.
- [ ] **Step 2: Test modules:** `frame:extensionTag('ref', x)`, `frame:extensionTag{ name = "ref" }`, `frame:callParserFunction('#tag:ref', x)`, `frame:preprocess('{{#time:Y}}')`, `mw.wikibase.getEntity()`, `require('mw.ext.data')` is none; the same in a comment of Lua is none.
- [ ] **Step 3: Implement, run** `sbt "wikitextTools/test"`. Expected: pass. Commit.

### Task 7: 28 wikis

**Files:** Create `parser-features/use.sh`, `parser-features/use/{wiki}-{date}.tsv`. Modify `make.py` and its test, both documents, `parser-features/README.md`.

- [ ] **Step 1** (as built: the README's command by hand, without a script): **`use.sh {wiki} {date}`** looks for each file in the folder of dumps, downloads what is missing, checks it, runs the jar. Run it for all but the German and English Wikipedias, one after another, on a quiet machine. Write the time and memory of each into the README, in place of the estimates here.
- [ ] **Step 2: Check the count against MediaWiki's own.** `page_props` (at hand for the Ukrainian Wikipedia) lists the pages that have `notoc`, `noindex`, `displaytitle` and `defaultsort`. Each page there must be among ours, but for those changed between the two files and those whose name comes from Lua: explain
  each kind that is missing. The surplus tells how loose the upper bound is; it goes on the page.
- [ ] **Step 3: Rank.** By the largest share, `all` by pages counted, on any wiki; equal ones by name; both tables as decided above. Test: a name at 40% on a small wiki stands before one at 30% on a large one, and nothing is added up.
- [ ] **Step 4: Test the reasons** by the owner's rule in "Decisions": what each wiki changed, which are redundant, and which names no wiki uses noticeably. The thresholds stay as they are written there, whatever comes out. Test: of two made-up wikis that show the same the larger is
  redundant and the smaller is not; one kept for our tools says so; a wiki without a name of its own stays when its language answers as no other does.
- [ ] **Step 5:** Make both documents again. The report to the owner has the ten largest gaps and whether Wikidata (`#property`, `#statements`, `mw.wikibase`) is the largest. Commit. Pull request 3.

## Pull request 4: the German and the English Wikipedia

### Task 8: Two large wikis

- [ ] **Step 1:** German first; compare its time and memory with the estimate before the English download begins. Over 8 GB of heap or six hours for the English one: stop and tell the owner.
- [ ] **Step 2:** English. Make both documents again; tell in the pull request which gaps moved by more than ten places, since that is how far the Ukrainian Wikipedia alone misled us.
- [ ] **Step 3:** The design's step 1 gets "done" with a link to the page. Commit. Pull request 4, with data and documents only.

## Checks before each pull request

`sbt scalafmtCheckAll scalafmtSbtCheck "scalafixAll --check" test compatCheck`, the Python tests, `make.py --check` (from pull request 2 on), `git diff` read for names of people, one review.

## Not checked

- Which of the image's extensions load without a service or a table of their own, and so whether all 172 names get a judge.
- That `templatelinks` names both a redirect and the template behind it. Task 7's comparison with `page_props` would show it if not.
- Every time and all memory but the one measured figure above.

## Decided by the owner, 2026-12-29

1. The downloads are fine, on a disk of their own, the English Wikipedia last.
2. To the wikis proposed come the Arabic, Persian, Japanese, Chinese, Hindi, Bengali and Thai Wikipedias, six more Wikisources and six more Wiktionaries.
3. Then the rule for choosing wikis, and by it the English Wikivoyage and the Serbian, Turkish, Georgian and Crimean Tatar Wikipedias. The thresholds and the second test, by language, are the plan's.
