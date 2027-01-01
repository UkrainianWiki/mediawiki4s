# What mediawiki4s and other parsers of wikitext support

Written by `parser-features/make.py`: change what it reads, not this page ([how](../parser-features/README.md)). Every figure is in [parser-features.json](parser-features.json).

Every tag, parser function, variable and behaviour switch that 33 of Wikimedia's wikis have, and whether `mediawiki4s-wikitext` and the modules on it give what MediaWiki gives, for made-up cases and for the pages that its own tests have. The [first tables](#at-a-glance) and [Other parsers](#other-parsers) compare it with MediaWiki itself and other parsers of wikitext; the rest goes through its names one by one.

## At a glance

- To make a page, or its text with the templates put in, look at the first table; to read or change wikitext, at the second. In both, those that did best stand first, behind MediaWiki's two.
- One word for each group of things a parser may do: it does **all**, **most**, **some**, **few** or **none** of them. Below a parser's name stand its language and the month of its last change.
- `*`: some of it by the parser's documentation or source, not by a run. `?`: some of it is unknown and counts as not there. **unknown**: not run, and we found no word of it. "All" has to be run wherever any parser was.
- Classic and Parsoid, in **bold**, are MediaWiki's two parsers and the measure for the others; Classic is the judge. Every [parser](#what-the-parsers-were-told) is judged by what it does, not by what its authors say of their aims: what it does not do is "no", for all alike, and what it does puts it into one table or both.
- mediawiki4s's authors write this page and chose the names and cases where there are no official tests. A group's name leads to its features and [their counts](#the-features-and-their-counts).

### Parsers that make a page

They put templates in or write HTML. The bar: "some" of Templates or more, and "most" of Output or of Basic markup in HTML. Hardly a page of a wiki is without templates. **We chose the bars of both tables with these results in view**; a program applies them, to mediawiki4s as to the others, and MediaWiki's two always have a row, as the measure. Behind these two the others stand by the mean of their shares of [four suites of official tests](#the-official-tests), which mediawiki4s was built with, and those with the same mean by their shares in this table. rWikiText was not asked these tests, since it gives no expanded text, and so it stands last, whatever the table shows.

| Parser | [Output](#group-output) | [Basic markup in HTML](#group-basic-markup-in-html) | [Templates](#group-templates) | [&nbsp;&nbsp;Lua&nbsp;&nbsp;](#group-lua) | [Wikidata](#group-wikidata) | [&nbsp;Tags&nbsp;](#group-tags-of-extensions) | [Languages and settings](#group-languages-and-settings) | [Families of wikis](#group-families-of-wikis) | [&nbsp;Data&nbsp;](#group-where-the-data-comes-from) |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| [**Classic**](https://github.com/wikimedia/mediawiki/blob/1.47.1/includes/Parser/Parser.php#L102-L106)<br>PHP, 2026&#8209;12 | ![some](parser-features/some.svg)&nbsp;\* | ![all](parser-features/all.svg) | ![all](parser-features/all.svg) | ![all](parser-features/all.svg) | ![all](parser-features/all.svg) | ![most](parser-features/most.svg)&nbsp;\* | ![all](parser-features/all.svg) | ![most](parser-features/most.svg)&nbsp;\* | ![all](parser-features/all.svg)&nbsp;\* |
| [**Parsoid**](https://www.mediawiki.org/w/index.php?oldid=8784388)<br>PHP, 2026&#8209;12 | ![most](parser-features/most.svg)&nbsp;? | ![all](parser-features/all.svg) | ![most](parser-features/most.svg) | ![all](parser-features/all.svg) | ![unknown](parser-features/unknown.svg) | ![some](parser-features/some.svg)&nbsp;? | ![all](parser-features/all.svg) | ![unknown](parser-features/unknown.svg) | ![some](parser-features/some.svg)&nbsp;\*? |
| [mediawiki4s](https://github.com/UkrainianWiki/mediawiki4s)<br>Scala, 2027&#8209;01 | ![most](parser-features/most.svg)&nbsp;\* | ![all](parser-features/all.svg) | ![most](parser-features/most.svg) | ![most](parser-features/most.svg) | ![most](parser-features/most.svg) | ![some](parser-features/some.svg) | ![some](parser-features/some.svg) | ![few](parser-features/few.svg) | ![most](parser-features/most.svg)&nbsp;\* |
| [XOWA](https://github.com/gnosygnu/xowa)<br>Java, 2021&#8209;03 | ![most](parser-features/most.svg)&nbsp;? | ![most](parser-features/most.svg) | ![some](parser-features/some.svg) | ![some](parser-features/some.svg) | ![some](parser-features/some.svg) | ![some](parser-features/some.svg)&nbsp;\*? | ![some](parser-features/some.svg) | ![some](parser-features/some.svg)&nbsp;\*? | ![some](parser-features/some.svg)&nbsp;\*? |
| [wikitext&#8203;processor](https://github.com/tatuylonen/wikitextprocessor)<br>Python, 2026&#8209;12 | ![most](parser-features/most.svg)&nbsp;\* | ![none](parser-features/none.svg) | ![some](parser-features/some.svg) | ![some](parser-features/some.svg) | ![few](parser-features/few.svg) | ![unknown](parser-features/unknown.svg) | ![few](parser-features/few.svg) | ![unknown](parser-features/unknown.svg) | ![some](parser-features/some.svg)&nbsp;\*? |
| [Bliki](https://github.com/axkr/info.bliki.wikipedia_parser)<br>Java, 2026&#8209;01 | ![most](parser-features/most.svg)&nbsp;\* | ![most](parser-features/most.svg) | ![some](parser-features/some.svg) | ![some](parser-features/some.svg) | ![few](parser-features/few.svg) | ![few](parser-features/few.svg)&nbsp;\*? | ![few](parser-features/few.svg) | ![unknown](parser-features/unknown.svg) | ![most](parser-features/most.svg)&nbsp;\*? |
| [Sweble](https://github.com/rzo1/sweble-wikitext)<br>Java, 2026&#8209;12 | ![most](parser-features/most.svg)&nbsp;\* | ![most](parser-features/most.svg) | ![some](parser-features/some.svg) | ![none](parser-features/none.svg) | ![none](parser-features/none.svg) | ![few](parser-features/few.svg)&nbsp;\*? | ![few](parser-features/few.svg) | ![unknown](parser-features/unknown.svg) | ![some](parser-features/some.svg)&nbsp;\*? |
| [wikiparser-node](https://github.com/bhsd-harry/wikiparser-node)<br>TypeScript, 2026&#8209;12 | ![all](parser-features/all.svg)&nbsp;\* | ![most](parser-features/most.svg) | ![some](parser-features/some.svg) | ![none](parser-features/none.svg) | ![none](parser-features/none.svg) | ![some](parser-features/some.svg)&nbsp;\* | ![most](parser-features/most.svg) | ![unknown](parser-features/unknown.svg) | ![some](parser-features/some.svg)&nbsp;\*? |
| [wikiapi](https://github.com/kanasimi/wikiapi)<br>JavaScript, 2026&#8209;10 | ![most](parser-features/most.svg)&nbsp;\* | ![none](parser-features/none.svg)&nbsp;\* | ![some](parser-features/some.svg) | ![none](parser-features/none.svg) | ![none](parser-features/none.svg) | ![none](parser-features/none.svg)&nbsp;\* | ![few](parser-features/few.svg)&nbsp;\* | ![unknown](parser-features/unknown.svg) | ![most](parser-features/most.svg)&nbsp;\*? |
| [mwlib](https://github.com/pediapress/mwlib)<br>Python, 2026&#8209;10 | ![most](parser-features/most.svg)&nbsp;\* | ![none](parser-features/none.svg)&nbsp;\* | ![some](parser-features/some.svg) | ![none](parser-features/none.svg) | ![none](parser-features/none.svg) | ![some](parser-features/some.svg)&nbsp;\*? | ![few](parser-features/few.svg)&nbsp;? | ![unknown](parser-features/unknown.svg) | ![some](parser-features/some.svg)&nbsp;\*? |
| [react-wikitext](https://github.com/BearBin1215/react-wikitext)<br>TypeScript, 2026&#8209;12 | ![all](parser-features/all.svg)&nbsp;\* | ![most](parser-features/most.svg) | ![some](parser-features/some.svg) | ![none](parser-features/none.svg) | ![none](parser-features/none.svg) | ![few](parser-features/few.svg)&nbsp;\* | ![few](parser-features/few.svg) | ![unknown](parser-features/unknown.svg) | ![few](parser-features/few.svg)&nbsp;\*? |
| [rWikiText](https://github.com/librewiki/rWikiText)<br>Rust, 2026&#8209;12 | ![some](parser-features/some.svg)&nbsp;\* | ![most](parser-features/most.svg) | ![some](parser-features/some.svg)&nbsp;\* | ![none](parser-features/none.svg) | ![none](parser-features/none.svg)&nbsp;\*? | ![none](parser-features/none.svg)&nbsp;\* | ![none](parser-features/none.svg) | ![unknown](parser-features/unknown.svg) | ![few](parser-features/few.svg)&nbsp;\*? |

*Tags*: tags of extensions; *Data*: where the data comes from.

Just over the bar, by less than 5 points in a share that decides: mwlib (Templates 36.2 %, with a bar of 33.3 %), rWikiText (Templates 35.1 %, with a bar of 33.3 %; Basic markup in HTML 66.7 %, with a bar of 66.7 %). The bars are compared unrounded.

Below the bar here, with the shares that decide: wikiparser-java (Templates 43 %, Output 29 %, Basic markup in HTML 50 %; [narrower](#narrower-parsers)), WikiExtractor (Templates 28 %, Output 55 %, Basic markup in HTML 33 %; [narrower](#narrower-parsers)), wikitexthtml (Templates 18 %, Output 96 %, Basic markup in HTML 58 %; in [the other table](#parsers-that-read-or-change-wikitext)), WikiCloth (Templates 30 %, Output 40 %, Basic markup in HTML 83 %; [narrower](#narrower-parsers)), wtf_wikipedia (Templates 16 %, Output 41 %, Basic markup in HTML 33 %; [narrower](#narrower-parsers)), WikiOxide (Templates 35 %, Output 45 %, Basic markup in HTML 0 %; [narrower](#narrower-parsers)), wikitext2html (Templates 0 %, Output 5 %, Basic markup in HTML 46 %; [narrower](#narrower-parsers)), scatter-wikitext-expand (Templates 10 %, Output 15 %, Basic markup in HTML 0 %; [narrower](#narrower-parsers)).

### Parsers that read or change wikitext

They change wikitext. The bar: "most" of Editing or more. No official tests are of that, so behind MediaWiki's two they stand by the mean of their shares in this table, without the group of where the data comes from, which says nothing of reading. What was run is by [small pages](#the-probes) that mediawiki4s's authors made, nearly all before they ran any parser, with right answers that MediaWiki confirms.

| Parser | [Output](#group-output) | [Editing](#group-editing) | [&nbsp;Data&nbsp;](#group-where-the-data-comes-from) |
| --- | --- | --- | --- |
| [**Classic**](https://github.com/wikimedia/mediawiki/blob/1.47.1/includes/Parser/Parser.php#L102-L106)<br>PHP, 2026&#8209;12 | ![some](parser-features/some.svg)&nbsp;\* | ![all](parser-features/all.svg) | ![all](parser-features/all.svg)&nbsp;\* |
| [**Parsoid**](https://www.mediawiki.org/w/index.php?oldid=8784388)<br>PHP, 2026&#8209;12 | ![most](parser-features/most.svg)&nbsp;? | ![most](parser-features/most.svg) | ![some](parser-features/some.svg)&nbsp;\*? |
| [wikiparser-node](https://github.com/bhsd-harry/wikiparser-node)<br>TypeScript, 2026&#8209;12 | ![most](parser-features/most.svg)&nbsp;\* | ![all](parser-features/all.svg) | ![some](parser-features/some.svg)&nbsp;\*? |
| [mediawiki4s](https://github.com/UkrainianWiki/mediawiki4s)<br>Scala, 2027&#8209;01 | ![most](parser-features/most.svg)&nbsp;\* | ![all](parser-features/all.svg) | ![most](parser-features/most.svg)&nbsp;\* |
| [Sweble](https://github.com/rzo1/sweble-wikitext)<br>Java, 2026&#8209;12 | ![most](parser-features/most.svg)&nbsp;\* | ![all](parser-features/all.svg) | ![some](parser-features/some.svg)&nbsp;\*? |
| [wikiapi](https://github.com/kanasimi/wikiapi)<br>JavaScript, 2026&#8209;10 | ![most](parser-features/most.svg)&nbsp;\* | ![all](parser-features/all.svg) | ![most](parser-features/most.svg)&nbsp;\*? |
| [wikitext&#8203;html](https://github.com/TrueBrain/wikitexthtml)<br>Python, 2026&#8209;12 | ![most](parser-features/most.svg)&nbsp;\* | ![most](parser-features/most.svg) | ![few](parser-features/few.svg)&nbsp;\*? |
| [wikitext&#8203;parser](https://github.com/5j9/wikitextparser)<br>Python, 2026&#8209;12 | ![most](parser-features/most.svg)&nbsp;\* | ![all](parser-features/all.svg) | ![few](parser-features/few.svg)&nbsp;\*? |
| [mwparserfromhell](https://github.com/earwig/mwparserfromhell)<br>Python, 2026&#8209;12 | ![most](parser-features/most.svg)&nbsp;\* | ![all](parser-features/all.svg) | ![few](parser-features/few.svg)&nbsp;\*? |
| [MwParserFromScratch](https://github.com/CXuesong/MwParserFromScratch)<br>C#, 2025&#8209;01 | ![some](parser-features/some.svg)&nbsp;\* | ![all](parser-features/all.svg) | ![few](parser-features/few.svg)&nbsp;\*? |

*Data*: where the data comes from.

Below the bar here, with the shares that decide: XOWA (Editing 65 %; in [the other table](#parsers-that-make-a-page)), wikitextprocessor (Editing 58 %; in [the other table](#parsers-that-make-a-page)), rWikiText (Editing 47 %; in [the other table](#parsers-that-make-a-page)).

### Narrower parsers

They were run too, and do something of use, but not the work of a table above on a page of a wiki. What each has right stands in [the features](#the-features-and-their-counts) and [the probes](#the-probes), all else in [parser-features.json](parser-features.json).

| Parser | What it is | Output | Templates | Editing |
| --- | --- | --- | --- | --- |
| [ParseWiki](https://github.com/wiki-connect/ParseWiki)<br>PHP, 2025&#8209;07 | a PHP library that finds the templates, links, footnotes and categories of a page, and changes the values of a call | ![few](parser-features/few.svg)&nbsp;\*<br>14 % | ![none](parser-features/none.svg)&nbsp;\* | ![none](parser-features/none.svg)&nbsp;\* |
| [scatter-wikitext-expand](https://github.com/scatterbase/triplespace/tree/bcba2e614df7ac3c656db954ab6262d7eb10206e/crates/scatter-wikitext-expand)<br>Rust, 2026&#8209;12 | a Rust library, a part of Triplespace, that puts templates into a page | ![few](parser-features/few.svg)&nbsp;\*<br>15 % | ![few](parser-features/few.svg)<br>10 % | ![none](parser-features/none.svg)&nbsp;\* |
| [WikiCloth](https://github.com/nricciar/wikicloth)<br>Ruby, 2026&#8209;12 | a Ruby library that writes a page as HTML, for programs that keep the pages themselves | ![some](parser-features/some.svg)&nbsp;\*<br>40 % | ![few](parser-features/few.svg)&nbsp;\*<br>30 % | ![none](parser-features/none.svg)&nbsp;\* |
| [WikiExtractor](https://github.com/WikiExtractor/wikiextractor)<br>Python, 2026&#8209;12 | a Python program that writes the pages of a dump as plain text or as simple HTML, with the templates of the dump put in | ![some](parser-features/some.svg)&nbsp;\*<br>55 % | ![few](parser-features/few.svg)<br>28 % | ![none](parser-features/none.svg)&nbsp;\* |
| [WikiOxide](https://github.com/Newmcpe/WikiOxide)<br>Rust, 2026&#8209;11 | a Rust library that puts templates in and lists a page's calls, links, categories and sections | ![some](parser-features/some.svg)&nbsp;\*<br>45 % | ![some](parser-features/some.svg)&nbsp;\*<br>35 % | ![none](parser-features/none.svg)&nbsp;\* |
| [wikiparser-java](https://github.com/javalc6/wikiparser-java)<br>Java, 2026&#8209;12 | a Java library that turns wikitext of Wiktionary into HTML | ![few](parser-features/few.svg)&nbsp;\*<br>29 % | ![some](parser-features/some.svg)<br>43 % | ![none](parser-features/none.svg)&nbsp;\* |
| [wikitext&#8203;2html](https://github.com/LesBoys43/wikitext2html)<br>TypeScript, 2026&#8209;12 | a small JavaScript program that writes titles, lists, bold, italics and links as HTML | ![few](parser-features/few.svg)&nbsp;\*<br>5 % | ![none](parser-features/none.svg)&nbsp;\* | ![none](parser-features/none.svg)&nbsp;\* |
| [wikrs](https://github.com/SFARL/wikrs)<br>Rust, 2026&#8209;08 | a Rust library and program that make plain text, Markdown and a tree of the pages of a dump | ![few](parser-features/few.svg)&nbsp;\*<br>24 % | ![none](parser-features/none.svg)&nbsp;\* | ![none](parser-features/none.svg)&nbsp;\* |
| [wtf_wikipedia](https://github.com/spencermountain/wtf_wikipedia)<br>TypeScript, 2026&#8209;12 | a JavaScript library that gives the text, links, tables, lists and values of templates of a page as data | ![some](parser-features/some.svg)&nbsp;\*<br>41 % | ![few](parser-features/few.svg)&nbsp;\*<br>16 % | ![none](parser-features/none.svg)&nbsp;\* |

No feature that decides of a table is "yes" or "partly" for these, so they have no row in the tables of the features either:

- **ParseWiki** has: in part: links to the web (6 of 12), read a value of a template call (13 of 15), tree (2 of 15).
- **wikrs** has: plain text, a dump; in part: bold and italic text (9 of 12), links to the web (7 of 12), items of lists (2 of 13), rows and cells of tables (5 of 13), tree (2 of 15).

**Candidates**, not run yet: JAMWiki, libmwparser, mediawiki2latex, Mylyn WikiText, smc.mw, TomeRaider export, WikiTaxi. [The archive](parser-archive.md) says why these, and why 49 others are not compared.

### The features and their counts

Open a group to see its features, the most widely supported first, with a row for each parser.

- **tests n %**: the share of [the official tests](#the-official-tests) of the feature that the parser passes, or their number where they are fewer than ten. Our own cases do not count there; they are [below](#cases-right-by-area). Who gives no expanded text, as Parsoid, was not asked these tests.
- **yes**, **partly, n of m**, **no**: we ran it, mostly as a Ukrainian wiki. A feature stands for some names (tags, functions, variables, areas of Lua) and probes (small pages made for these tables). Of the m that were measured n are right in every case. One that is right in some cases only is not among the n; it counts as "in part". So "0 of 7 (6 in part)" works for many pages: [the share of cases](#cases-right-by-area) tells how many, for an English wiki too. "Yes" is all m, "no" is none, not even in part.
- **not measured**: so many names and probes of the feature are not in m. MediaWiki or the parser was not asked for them, or for too few cases, or all that was right is what a parser without the name may give too, as 0 or nothing. A "yes" does not speak for them.
- **says yes**, **says partly**, **says no**: nobody ran it here; the parser's own documentation says so, at the link. **yes**, **partly** or **no, by its source**: its authors do not say it, we read it in its code, at the link. Where we tried something, a note below the table tells it. **n of m by its words**: such a parser gives no expanded text, so we compared the words of its pages: of the official tests, or of our cases of the feature's functions and variables.
- **unknown** does not mean "no". **only … was run**: the others were not asked, so they had no chance to show it.
- Classic's "yes" is so by definition, but in the features that [a program](#the-probes) was run for: there it was asked as the others were. Parsoid is compared by what a reader sees.
- **The word of a group** is the mean of its features, each feature counting the same: a feature gives its share of official tests, else n of m, and what is right in part [by its count](#how-partly-counts); a "yes" that nobody ran gives 1, "no", "unknown" and "not measured" nothing. The feature of Wiktionary, which nobody measured yet, is left out. "All" is every feature whole, and needs a run of each feature that any parser was run for: resting on documentation or source there, it is "most" at best. "Most" is two thirds and more, "some" one third and more, "few" less than that, "none" nothing at all.

#### How partly counts

Something that works in part counts by how much of it works, wherever we counted that: a function that is right in 3 of its 10 cases gives 30 % of a function, and a feature of which a parser shows 5 of 18 official tests right gives 28 % of a feature. This holds for every parser, mediawiki4s too. The official tests of a parser that gives an expanded text always counted so. Until 2026-12-31 a half was counted for a name that is right in part, and for a feature that a parser without an expanded text is said to have in part. **We changed that after we had seen the results**, since a half was more than some parsers show and less than others do. WikiCloth left the first table by it, and the order of the others stayed.

**Tags are not counted alike for all.** A tag that is right in part counts by its cases for mediawiki4s, from the tests of its own authors, who write this page, and by the compared pages for Parsoid. For the other parsers nobody counted the cases of tags, so what they have in part there keeps a half, which may be more or less than they do.

What differs by 3 points or more from a half for each, and which words:

- **Gained**: mediawiki4s (Tags of extensions 54 to 59 %, Languages and settings 38 to 41 %); XOWA (Languages and settings 59 to 62 %); wikiparser-node (Languages and settings 73 to 76 %).
- **Lost**: rWikiText (Templates 40 to 35 %); WikiCloth (Templates 50 to 30 %); WikiOxide (Templates 40 to 35 %); wtf_wikipedia (Templates 30 to 16 %); XOWA (Wikidata 42 to 35 %); wikitextprocessor (Wikidata 23 to 17 %).
- **Another word**: WikiCloth (Templates, few in the place of some).

A half is left only where nobody counted: wikitextprocessor (plain text); Sweble (plain text, highlighted code); wikiapi (plain text); wtf_wikipedia (footnotes, formulas); XOWA (highlighted code, timelines, music, Wikivoyage); react-wikitext (highlighted code, others); WikiCloth (highlighted code, formulas, others); Bliki (formulas); mwlib (formulas, image maps); wikiparser-node (others, a dump); mediawiki4s (a dump); wikiparser-java (a dump).

<a name="group-output"></a>

<details>
<summary><b>Output</b></summary>

| Parser | tags of HTML | bold and italic text | links to the web | read a value of a template call | expanded text | plain text | items of lists | rows and cells of tables | HTML | tree |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| **Classic** | [no, by its source](https://github.com/wikimedia/mediawiki/blob/1.47.1/includes/Parser/Sanitizer.php#L317-L319) | [no, by its source](https://github.com/wikimedia/mediawiki/blob/1.47.1/includes/Parser/Parser.php#L1908-L1926) | [partly, 11 of 12](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [says yes](https://www.mediawiki.org/w/index.php?oldid=8341926) | [no, by its source](https://github.com/wikimedia/mediawiki/blob/1.47.1/includes/Parser/BlockLevelPass.php#L189) | [no, by its source](https://github.com/wikimedia/mediawiki/blob/1.47.1/includes/Parser/Parser.php#L1285) | [yes](#the-probes) | [partly, 3 of 15](#the-probes) |
| **Parsoid** | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | unknown | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [partly, 12 of 15](#the-probes) |
| mediawiki4s | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [says yes](../wikitext/html/README.md#the-text-of-an-article) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [partly, 9 of 15](#the-probes) |
| XOWA | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | unknown | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [partly, 6 of 15](#the-probes) |
| wikitext&#8203;processor | [yes](#the-probes) | [yes](#the-probes) | [partly, 10 of 12](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [partly, by its source](https://github.com/tatuylonen/wikitextprocessor/blob/76598f8b5db371f2b7c87d438dc20924c3118717/src/wikitextprocessor/core.py#L2039-L2046) | [yes](#the-probes) | [partly, 12 of 13](#the-probes) | [no](#the-probes) | [partly, 13 of 15](#the-probes) |
| wikiparser-java | [no, by its source](https://github.com/javalc6/wikiparser-java/blob/feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c/src/wiki/TemplateParser.java#L51-L58) | [no, by its source](https://github.com/javalc6/wikiparser-java/blob/feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c/src/wiki/TemplateParser.java#L51-L58) | [no, by its source](https://github.com/javalc6/wikiparser-java/blob/feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c/src/wiki/TemplateParser.java#L51-L58) | [no, by its source](https://github.com/javalc6/wikiparser-java/blob/feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c/src/wiki/TemplateParser.java#L51-L58) | [yes](#the-probes) | [no, by its source](https://github.com/javalc6/wikiparser-java/blob/feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c/src/wiki/tools/WikiFormatter.java#L42) | [no, by its source](https://github.com/javalc6/wikiparser-java/blob/feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c/src/wiki/TemplateParser.java#L51-L58) | [no, by its source](https://github.com/javalc6/wikiparser-java/blob/feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c/src/wiki/TemplateParser.java#L51-L58) | [yes](#the-probes) | [no, by its source](https://github.com/javalc6/wikiparser-java/blob/feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c/src/wiki/TemplateParser.java#L51-L58) |
| Bliki | [yes](#the-probes) | [partly, 11 of 12](#the-probes) | [yes](#the-probes) | [partly, 14 of 15](#the-probes) | [yes](#the-probes) | [yes, by its source](https://github.com/axkr/info.bliki.wikipedia_parser/blob/05f830e4b157980b04141e83686ad27d1b3c4f55/bliki-core/src/main/java/info/bliki/wiki/filter/PlainTextConverter.java#L12-L16) | [yes](#the-probes) | [partly, 11 of 13](#the-probes) | [yes](#the-probes) | [partly, 3 of 15](#the-probes) |
| Sweble | [partly, 11 of 12](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [partly, by its source](https://github.com/rzo1/sweble-wikitext/blob/cb59f1523d39d2659846266fd9294453ceb5cab2/sweble-wikitext-components-parent/swc-example-basic/src/main/java/org/sweble/wikitext/example/TextConverter.java#L84-L86) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [partly, 11 of 15](#the-probes) |
| wikiparser-node | [yes](#the-probes) | [partly, 11 of 12](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes, by its source](https://github.com/bhsd-harry/wikiparser-node/blob/ce444d15e4f5cceabeff56a307f6865ba1709298/src/index.ts#L1361-L1371) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) |
| wikiapi | [yes](#the-probes) | [yes](#the-probes) | [partly, 11 of 12](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [partly, by its source](https://github.com/kanasimi/CeJS/blob/4adfeab094b93359cd60b0193218b21ab64f006d/application/net/wiki/parser/section.js#L447-L456) | [yes](#the-probes) | [partly, 12 of 13](#the-probes) | [no, by its source](https://github.com/kanasimi/CeJS/blob/4adfeab094b93359cd60b0193218b21ab64f006d/application/net/wiki/page.js#L1848-L1908) | [yes](#the-probes) |
| mwlib | [partly, 11 of 12](#the-probes) | [partly, 10 of 12](#the-probes) | [partly, 11 of 12](#the-probes) | [partly, 13 of 15](#the-probes) | [yes](#the-probes) | [yes, by its source](https://github.com/pediapress/mwlib/blob/29a0ff2e1d2a70afd49df645e3204717b22e49d7/src/mwlib/parser/nodes.py#L61-L66) | [yes](#the-probes) | [yes](#the-probes) | [no, by its source](https://github.com/pediapress/mwlib/blob/29a0ff2e1d2a70afd49df645e3204717b22e49d7/pyproject.toml#L69-L71) | [partly, 5 of 15](#the-probes) |
| react-wikitext | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes, by its source](https://github.com/BearBin1215/react-wikitext/blob/fd397a9d7090323939ba4942186e066a50d6cfb3/src/query/nodes.ts#L31-L57) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) |
| WikiExtractor | [no, by its source](https://github.com/WikiExtractor/wikiextractor/blob/eeaae048eaa3057c9cd5dfb992eb42104a7a5174/wikiextractor/extract.py#L464-L633) | [no, by its source](https://github.com/WikiExtractor/wikiextractor/blob/eeaae048eaa3057c9cd5dfb992eb42104a7a5174/wikiextractor/extract.py#L464-L633) | [no, by its source](https://github.com/WikiExtractor/wikiextractor/blob/eeaae048eaa3057c9cd5dfb992eb42104a7a5174/wikiextractor/extract.py#L464-L633) | [partly, 13 of 15](#the-probes) | [yes](#the-probes) | [yes, by its source](https://github.com/WikiExtractor/wikiextractor/blob/eeaae048eaa3057c9cd5dfb992eb42104a7a5174/wikiextractor/extract.py#L1977-L2012) | [no, by its source](https://github.com/WikiExtractor/wikiextractor/blob/eeaae048eaa3057c9cd5dfb992eb42104a7a5174/wikiextractor/extract.py#L464-L633) | [no, by its source](https://github.com/WikiExtractor/wikiextractor/blob/eeaae048eaa3057c9cd5dfb992eb42104a7a5174/wikiextractor/extract.py#L464-L633) | [yes](#the-probes) | [no, by its source](https://github.com/WikiExtractor/wikiextractor/blob/eeaae048eaa3057c9cd5dfb992eb42104a7a5174/wikiextractor/extract.py#L464-L633) |
| wikitext&#8203;html | [yes](#the-probes) | [yes](#the-probes) | [partly, 11 of 12](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes, by its source](https://github.com/TrueBrain/wikitexthtml/blob/f6621beea1c41ace59064b46b043a321ff41f422/wikitexthtml/page.py#L70) | [yes](#the-probes) | [partly, 12 of 13](#the-probes) | [yes](#the-probes) | [partly, 12 of 15](#the-probes) |
| WikiCloth | [partly, 8 of 12](#the-probes) | [says no](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/lib/wikicloth.rb#L60-L100) | [partly, 8 of 12](#the-probes) | [partly, 12 of 15](#the-probes) | [yes](#the-probes) | [says no](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/lib/wikicloth.rb#L60-L100) | [says no](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/lib/wikicloth.rb#L60-L100) | [says no](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/lib/wikicloth.rb#L60-L100) | [yes](#the-probes) | [says no](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/lib/wikicloth.rb#L60-L100) |
| rWikiText | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/lib.rs#L291-L298) | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/lib.rs#L291-L298) | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/lib.rs#L291-L298) | [yes](#the-probes) | [yes](#the-probes) | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/lib.rs#L291-L298) | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/lib.rs#L291-L298) | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/lib.rs#L291-L298) | [yes](#the-probes) | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/lib.rs#L291-L298) |
| wtf_wikipedia | [no, by its source](https://github.com/spencermountain/wtf_wikipedia/blob/9fc66628dbe546890310571750fe77c7815b3d79/src/parse/02-section/02-html-syntax/index.ts#L46-L51) | [partly, 10 of 12](#the-probes) | [partly, 8 of 12](#the-probes) | [partly, 12 of 15](#the-probes) | [no](#the-probes) | [yes, by its source](https://github.com/spencermountain/wtf_wikipedia/blob/9fc66628dbe546890310571750fe77c7815b3d79/src/API/01-document/Document.ts#L329-L339) | [partly, 2 of 13](#the-probes) | [partly, 6 of 13](#the-probes) | [partly, 1 of 3](#the-probes) | [partly, 2 of 15](#the-probes) |
| WikiOxide | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/model.rs#L370-L386) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/model.rs#L370-L386) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/doc.rs#L12-L34) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/model.rs#L370-L386) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/model.rs#L370-L386) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/doc.rs#L12-L34) | [partly, 2 of 15](#the-probes) |
| wikitext&#8203;2html | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/index.ts#L42-L45) | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/index.ts#L42-L45) | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/index.ts#L42-L45) | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/index.ts#L42-L45) | [no](#the-probes) | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/index.ts#L42-L45) | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/index.ts#L42-L45) | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/index.ts#L42-L45) | [partly, 1 of 3](#the-probes) | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/index.ts#L42-L45) |
| scatter-wikitext-expand | [no, by its source](https://github.com/scatterbase/triplespace/blob/bcba2e614df7ac3c656db954ab6262d7eb10206e/crates/scatter-wikitext-expand/src/lib.rs#L92-L138) | [no, by its source](https://github.com/scatterbase/triplespace/blob/bcba2e614df7ac3c656db954ab6262d7eb10206e/crates/scatter-wikitext-expand/src/lib.rs#L92-L138) | [no, by its source](https://github.com/scatterbase/triplespace/blob/bcba2e614df7ac3c656db954ab6262d7eb10206e/crates/scatter-wikitext-expand/src/lib.rs#L92-L138) | [no, by its source](https://github.com/scatterbase/triplespace/blob/bcba2e614df7ac3c656db954ab6262d7eb10206e/crates/scatter-wikitext-expand/src/lib.rs#L92-L138) | [yes](#the-probes) | [no, by its source](https://github.com/scatterbase/triplespace/blob/bcba2e614df7ac3c656db954ab6262d7eb10206e/crates/scatter-wikitext-expand/src/lib.rs#L92-L138) | [no, by its source](https://github.com/scatterbase/triplespace/blob/bcba2e614df7ac3c656db954ab6262d7eb10206e/crates/scatter-wikitext-expand/src/lib.rs#L92-L138) | [no, by its source](https://github.com/scatterbase/triplespace/blob/bcba2e614df7ac3c656db954ab6262d7eb10206e/crates/scatter-wikitext-expand/src/lib.rs#L92-L138) | [no, by its source](https://github.com/scatterbase/triplespace/blob/bcba2e614df7ac3c656db954ab6262d7eb10206e/crates/scatter-wikitext-expand/src/lib.rs#L92-L138) | [partly, 1 of 15](#the-probes) |
| wikitext&#8203;parser | [partly, 11 of 12](#the-probes) | [yes](#the-probes) | [partly, 10 of 12](#the-probes) | [yes](#the-probes) | [no, by its source](https://github.com/5j9/wikitextparser/blob/49fa452e802ca995b4df3e7869021413af26a12f/wikitextparser/__init__.py#L4-L33) | [yes, by its source](https://github.com/5j9/wikitextparser/blob/49fa452e802ca995b4df3e7869021413af26a12f/wikitextparser/_wikitext.py#L665-L681) | [yes](#the-probes) | [partly, 12 of 13](#the-probes) | [no, by its source](https://github.com/5j9/wikitextparser/blob/49fa452e802ca995b4df3e7869021413af26a12f/wikitextparser/__init__.py#L4-L33) | [yes](#the-probes) |
| mwparserfromhell | [partly, 11 of 12](#the-probes) | [partly, 11 of 12](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [no, by its source](https://github.com/earwig/mwparserfromhell/blob/be5ea8be9e56bf0b034e2003af49f3b6896ef9b3/src/mwparserfromhell/nodes/template.py#L71-L75) | [yes, by its source](https://github.com/earwig/mwparserfromhell/blob/be5ea8be9e56bf0b034e2003af49f3b6896ef9b3/src/mwparserfromhell/wikicode.py#L1018-L1040) | [partly, 1 of 13](#the-probes) | [partly, 10 of 13](#the-probes) | [no, by its source](https://github.com/earwig/mwparserfromhell/blob/be5ea8be9e56bf0b034e2003af49f3b6896ef9b3/src/mwparserfromhell/nodes/_base.py#L48-L65) | [yes](#the-probes) |
| MwParserFromScratch | [partly, 11 of 12](#the-probes) | [partly, 10 of 12](#the-probes) | [partly, 10 of 12](#the-probes) | [yes](#the-probes) | [says no](https://github.com/CXuesong/MwParserFromScratch/blob/43d4b979c0e3bbac2024dfd7fdd2767eac449164/README.md?plain=1#L3-L5) | [says yes](https://github.com/CXuesong/MwParserFromScratch/blob/43d4b979c0e3bbac2024dfd7fdd2767eac449164/MwParserFromScratch/Nodes/Node.cs#L377) | [partly, 11 of 13](#the-probes) | [no](#the-probes) | [says no](https://github.com/CXuesong/MwParserFromScratch/blob/43d4b979c0e3bbac2024dfd7fdd2767eac449164/README.md?plain=1#L3-L5) | [partly, 8 of 15](#the-probes) |

- **Classic**, tags of HTML: the function that reads tags is internal and writes HTML as one text. The right answers of these pages were confirmed with that HTML, so a mark for reading it there would be near to a given.
- **wikiparser-java**, tags of HTML: it writes text while it reads, keeps no tree and tells a program nothing of what it read.
- **WikiExtractor**, tags of HTML: it changes the text step by step, by patterns, and keeps no tree.
- **rWikiText**, tags of HTML: it gives the converted text, the categories and the like, and what was lost.
- **wtf_wikipedia**, tags of HTML: each tag, an end tag too, is a template `html` with its text in one piece, without a name or attributes.
- **wikitext2html**, tags of HTML: it takes a text and gives HTML, nothing else.
- **Classic**, bold and italic text: the functions for the marks write HTML as one text. The right answers of these pages were confirmed with that HTML, so a mark for reading it there would be near to a given.
- **wikiparser-java**, bold and italic text: it writes text while it reads, keeps no tree and tells a program nothing of what it read.
- **WikiExtractor**, bold and italic text: it changes the text step by step, by patterns, and keeps no tree.
- **WikiCloth**, bold and italic text: it writes HTML while it reads, and keeps no tree.
- **rWikiText**, bold and italic text: it gives the converted text, the categories and the like, and what was lost.
- **wikitext2html**, bold and italic text: it takes a text and gives HTML, nothing else.
- **wikiparser-java**, links to the web: it writes text while it reads, keeps no tree and tells a program nothing of what it read.
- **WikiExtractor**, links to the web: it changes the text step by step, by patterns, and keeps no tree.
- **rWikiText**, links to the web: it gives the converted text, the categories and the like, and what was lost.
- **wikitext2html**, links to the web: it takes a text and gives HTML, nothing else.
- **wikiparser-java**, read a value of a template call: it writes text while it reads, keeps no tree and tells a program nothing of what it read.
- **scatter-wikitext-expand**, read a value of a template call: it tells where the calls stand and what they are called.
- **wikitextparser**, expanded text: it finds the calls and puts nothing in their place.
- **mwparserfromhell**, expanded text: it finds the calls and puts nothing in their place.
- **MwParserFromScratch**, expanded text: it reads a page into a tree and writes it back, and puts no templates in.
- **Classic**, plain text: extracts of pages, by the extension TextExtracts.
- **wikitextprocessor**, plain text: it takes out tags and links, but on a page that we tried the marks of bold text, headings and tables stayed.
- **wikiparser-java**, plain text: it writes HTML.
- **Sweble**, plain text: an example beside the library.
- **wikiapi**, plain text: the marks of headings, footnotes with their tags, formulas and calls stay in it.
- **mwlib**, plain text: `as_text` of a node.
- **react-wikitext**, plain text: `toPlainText` of a node; a call that is not expanded gives its name.
- **WikiExtractor**, plain text: without tables and lists.
- **wikitexthtml**, plain text: by `plain_text` of the tree that `prepare` gives.
- **WikiCloth**, plain text: it writes HTML only.
- **wikitextparser**, plain text: `plain_text`; templates are left out unless the caller has a text for them.
- **mwparserfromhell**, plain text: `strip_code`; templates are left out.
- **MwParserFromScratch**, plain text: without what templates write.
- **Classic**, items of lists: the class that makes lists is internal and writes HTML as one text. The right answers of these pages were confirmed with that HTML, so a mark for reading it there would be near to a given.
- **wikiparser-java**, items of lists: it writes text while it reads, keeps no tree and tells a program nothing of what it read.
- **WikiExtractor**, items of lists: it changes the text step by step, by patterns, and keeps no tree.
- **WikiCloth**, items of lists: it writes HTML while it reads, and keeps no tree.
- **WikiOxide**, items of lists: it only counts tables, rows, cells and items (`stats`).
- **Classic**, rows and cells of tables: the function that cuts tables is private and writes HTML as one text. The right answers of these pages were confirmed with that HTML, so a mark for reading it there would be near to a given.
- **wikiparser-java**, rows and cells of tables: it writes text while it reads, keeps no tree and tells a program nothing of what it read.
- **WikiExtractor**, rows and cells of tables: it changes the text step by step, by patterns, and keeps no tree.
- **WikiCloth**, rows and cells of tables: it writes HTML while it reads, and keeps no tree.
- **WikiOxide**, rows and cells of tables: it only counts tables, rows, cells and items (`stats`).
- **wikiapi**, HTML: it writes no HTML of its own: for that it asks the wiki.
- **mwlib**, HTML: it writes PDF and OpenDocument.
- **WikiOxide**, HTML: it tells the words of a page, its links, categories and calls, and writes no HTML.
- **scatter-wikitext-expand**, HTML: it gives the expanded wikitext and where the calls stand.
- **wikitextparser**, HTML: none of what it offers writes HTML.
- **mwparserfromhell**, HTML: a node writes itself as wikitext, as plain text or as a drawing of the tree.
- **MwParserFromScratch**, HTML: it reads a page into a tree and writes it back, and puts no templates in.
- **wikiparser-java**, tree: it writes text while it reads, keeps no tree and tells a program nothing of what it read.
- **WikiExtractor**, tree: it changes the text step by step, by patterns, and keeps no tree.
- **WikiCloth**, tree: it writes HTML while it reads, and keeps no tree.
- **rWikiText**, tree: it gives the converted text, the categories and the like, and what was lost.
- **wikitext2html**, tree: it takes a text and gives HTML, nothing else.
- **wikiapi**, tags of HTML: without the attribute `/` that it has for `<br />`.
- **WikiCloth**, tags of HTML: an extension that a program adds with the names of the tags, as its own of `<poem>`. It is called when a tag ends, so one inside another comes first, and not for `<br>`.
- **Classic**, links to the web: its hook `LinkerMakeExternalLink`, which has a label as HTML.
- **WikiCloth**, links to the web: its `external_link`, which is called for links in brackets and not for bare addresses, though its HTML links them.
- **Bliki**, read a value of a template call: it gives the values of each call to a program that extends its model, with the calls in them expanded.
- **wikitexthtml**, read a value of a template call: `prepare` leaves a call in its tree when the wiki has no such template, so our program tells it of no templates.
- **Parsoid**, expanded text: it gives no expanded text, so the words of its page were compared.
- **WikiOxide**, expanded text: by the words of its plain text: it gives no expanded wikitext.
- **mwparserfromhell**, items of lists: it has the mark of an item (`*`, `#`) as a tag of its own, without what stands behind it; only a list written in HTML has its items.
- **wikiapi**, rows and cells of tables: a comment before the first cell is taken for a cell.
- **wikitextprocessor**, HTML: one lack is behind the "no": its `node_to_html` leaves the marks of wikitext (`'''`, `==`, `[[`, `{|`) as they are, as a comment in its code says. Its strength is the expansion of templates and modules.
- **Classic**, tree: the tree of its preprocessor has calls, parameters, tags, comments and headings; links are a list beside the page, and bold text and tables are only in its HTML.
- **Parsoid**, tree: a call in a value of another call, and a comment there, are only text in its HTML (`data-mw`); a program can have that text read again.
- **mediawiki4s**, tree: bold text and tables are no elements of its tree; tables, lists and bold text have functions of their own.
- **XOWA**, tree: it reads a page in two steps, first the calls and then the page that they were expanded in, so a page that asks for calls and links at once has no right tree.
- **Bliki**, tree: it expands the calls before it makes its tree, so only pages without a call are right.
- **Sweble**, tree: the inside of `<ref>` is one text for it; a program can have that text read again.
- **mwlib**, tree: it reads a page in two steps, first the calls and then the page that they were expanded in, so a page that asks for calls and links at once has no right tree.
- **wikitexthtml**, tree: `prepare`, the first half of its way to HTML, gives a tree of wikitextparser, the library that it is built on. It leaves out comments, reads `<nowiki>` as a mark of its own and puts in the default of a parameter.
- **WikiOxide**, tree: lists of calls, headings, links and categories. A link has no place, so it cannot be told what it stands in.
- **MwParserFromScratch**, tree: the inside of `<ref>` is one text for it; a program can have that text read again.

What each feature holds:

- **tags of HTML**: probes `run-tags-1` to `run-tags-12`. Asked since 2027-01-01, when mediawiki4s had got it, of all the parsers at once. They are the tags that open or stand alone, with their attributes.
- **bold and italic text**: probes `run-emphasis-1` to `run-emphasis-12`. Asked since 2027-01-01, when mediawiki4s had got it, of all the parsers at once. The trees have bold text too.
- **links to the web**: probes `run-weblinks-1` to `run-weblinks-12`. Asked since 2027-01-01, when mediawiki4s had got it, of all the parsers at once. Of a link with markup or entities in its label, and of some others, the label has to be right too.
- **read a value of a template call**: probes `run-read-1` to `run-read-15`.
- **expanded text**: probes `expanded-text-1`, `expanded-text-2`.
- **items of lists**: probes `run-lists-1` to `run-lists-13`.
- **rows and cells of tables**: probes `run-tables-1` to `run-tables-13`.
- **HTML**: probes `html-1`, `html-2`, `html-3`. Two of the three probes have a template in them, so who puts none in has a "partly" at best.
- **tree**: probes `run-tree-1` to `run-tree-15`. Pages by mediawiki4s's authors. The [section on trees](#trees) has more counts of some of the parsers, by short texts and against the tree of MediaWiki's own preprocessor.

</details>

<a name="group-editing"></a>

<details>
<summary><b>Editing</b></summary>

| Parser | change, add, remove a value of a template call | the rest stays as it was when a call is changed |
| --- | --- | --- |
| **Classic** | [yes](#the-probes) | [yes](#the-probes) |
| **Parsoid** | [yes](#the-probes) | [partly, 11 of 13](#the-probes) |
| wikiparser-node | [yes](#the-probes) | [yes](#the-probes) |
| mediawiki4s | [yes](#the-probes) | [yes](#the-probes) |
| Sweble | [yes](#the-probes) | [yes](#the-probes) |
| wikiapi | [yes](#the-probes) | [yes](#the-probes) |
| wikitext&#8203;html | [yes](#the-probes) | [partly, 9 of 13](#the-probes) |
| wikitext&#8203;parser | [yes](#the-probes) | [yes](#the-probes) |
| mwparserfromhell | [yes](#the-probes) | [yes](#the-probes) |
| MwParserFromScratch | [yes](#the-probes) | [yes](#the-probes) |
| XOWA | [yes](#the-probes) | [partly, 4 of 13](#the-probes) |
| wikitext&#8203;processor | [yes](#the-probes) | [partly, 2 of 13](#the-probes) |
| rWikiText | [partly, 14 of 15](#the-probes) | [no](#the-probes) |

- **Classic**, change, add, remove a value of a template call: the nodes of a page cannot be changed; our program gives a frame (`PPFrame`) the parts of the call with the new one among them, and the frame writes it.
- **wikitexthtml**, change, add, remove a value of a template call: `prepare` leaves a call in its tree when the wiki has no such template, so our program tells it of no templates.
- **wikitexthtml**, the rest stays as it was when a call is changed: `prepare` takes comments out, puts in functions and variables, and writes `<nowiki>` and lines that begin with a blank otherwise.
- **XOWA**, the rest stays as it was when a call is changed: it writes the tree of its first step, without comments and blanks around values, and some tags. Its tokens know their places in the page, so a program could put a value in there by itself, which we count for nobody.

What each feature holds:

- **change, add, remove a value of a template call**: probes `run-change-1` to `run-change-15`.
- **the rest stays as it was when a call is changed**: probes `run-stays-1` to `run-stays-13`. Putting a new text in the place of a whole section, as Classic can (`replaceSection`), is not among the features of Editing.

</details>

<a name="group-basic-markup-in-html"></a>

<details>
<summary><b>Basic markup in HTML</b></summary>

| Parser | text and headings | lists and tables | links | pictures and galleries |
| --- | --- | --- | --- | --- |
| **Classic** | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) |
| **Parsoid** | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) |
| mediawiki4s | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [yes](#the-probes) |
| XOWA | [yes (6 not measured)](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [no (1 not measured)](#the-probes) |
| wikitext&#8203;processor | [no (6 not measured)](#the-probes) | [no](#the-probes) | [no](#the-probes) | [no (1 not measured)](#the-probes) |
| wikiparser-java | [yes (6 not measured)](#the-probes) | [yes](#the-probes) | [no](#the-probes) | [no (1 not measured)](#the-probes) |
| Bliki | [yes (6 not measured)](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [partly, 2 of 3 (1 not measured)](#the-probes) |
| Sweble | [yes (6 not measured)](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [partly, 2 of 3 (1 not measured)](#the-probes) |
| wikiparser-node | [yes (6 not measured)](#the-probes) | [yes](#the-probes) | [partly, 2 of 3](#the-probes) | [yes (1 not measured)](#the-probes) |
| wikiapi | [no, by its source](https://github.com/kanasimi/CeJS/blob/4adfeab094b93359cd60b0193218b21ab64f006d/application/net/wiki/page.js#L1848-L1908) | [no, by its source](https://github.com/kanasimi/CeJS/blob/4adfeab094b93359cd60b0193218b21ab64f006d/application/net/wiki/page.js#L1848-L1908) | [no, by its source](https://github.com/kanasimi/CeJS/blob/4adfeab094b93359cd60b0193218b21ab64f006d/application/net/wiki/page.js#L1848-L1908) | [no, by its source](https://github.com/kanasimi/CeJS/blob/4adfeab094b93359cd60b0193218b21ab64f006d/application/net/wiki/page.js#L1848-L1908) |
| mwlib | [no, by its source](https://github.com/pediapress/mwlib/blob/29a0ff2e1d2a70afd49df645e3204717b22e49d7/pyproject.toml#L69-L71) | [no, by its source](https://github.com/pediapress/mwlib/blob/29a0ff2e1d2a70afd49df645e3204717b22e49d7/pyproject.toml#L69-L71) | [no, by its source](https://github.com/pediapress/mwlib/blob/29a0ff2e1d2a70afd49df645e3204717b22e49d7/pyproject.toml#L69-L71) | [no, by its source](https://github.com/pediapress/mwlib/blob/29a0ff2e1d2a70afd49df645e3204717b22e49d7/pyproject.toml#L69-L71) |
| react-wikitext | [yes (6 not measured)](#the-probes) | [yes](#the-probes) | [yes](#the-probes) | [partly, 2 of 3 (1 not measured)](#the-probes) |
| WikiExtractor | [yes (6 not measured)](#the-probes) | [no](#the-probes) | [partly, 1 of 3](#the-probes) | [no (1 not measured)](#the-probes) |
| wikitext&#8203;html | [yes (6 not measured)](#the-probes) | [yes](#the-probes) | [partly, 1 of 3](#the-probes) | [no (1 not measured)](#the-probes) |
| WikiCloth | [yes (6 not measured)](#the-probes) | [yes](#the-probes) | [partly, 2 of 3](#the-probes) | [partly, 2 of 3 (1 not measured)](#the-probes) |
| rWikiText | [yes (6 not measured)](#the-probes) | [yes](#the-probes) | [partly, 1 of 3](#the-probes) | [partly, 1 of 3 (1 not measured)](#the-probes) |
| wtf_wikipedia | [yes (6 not measured)](#the-probes) | [no](#the-probes) | [partly, 1 of 3](#the-probes) | [no (1 not measured)](#the-probes) |
| WikiOxide | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/doc.rs#L12-L34) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/doc.rs#L12-L34) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/doc.rs#L12-L34) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/doc.rs#L12-L34) |
| wikitext&#8203;2html | [yes (6 not measured)](#the-probes) | [partly, 1 of 2](#the-probes) | [partly, 1 of 3](#the-probes) | [no (1 not measured)](#the-probes) |
| scatter-wikitext-expand | [no, by its source](https://github.com/scatterbase/triplespace/blob/bcba2e614df7ac3c656db954ab6262d7eb10206e/crates/scatter-wikitext-expand/src/lib.rs#L92-L138) | [no, by its source](https://github.com/scatterbase/triplespace/blob/bcba2e614df7ac3c656db954ab6262d7eb10206e/crates/scatter-wikitext-expand/src/lib.rs#L92-L138) | [no, by its source](https://github.com/scatterbase/triplespace/blob/bcba2e614df7ac3c656db954ab6262d7eb10206e/crates/scatter-wikitext-expand/src/lib.rs#L92-L138) | [no, by its source](https://github.com/scatterbase/triplespace/blob/bcba2e614df7ac3c656db954ab6262d7eb10206e/crates/scatter-wikitext-expand/src/lib.rs#L92-L138) |

- **wikiapi**, text and headings: it writes no HTML of its own: for that it asks the wiki.
- **WikiOxide**, text and headings: it tells the words of a page, its links, categories and calls, and writes no HTML.
- **wikiapi**, lists and tables: it writes no HTML of its own: for that it asks the wiki.
- **WikiOxide**, lists and tables: it tells the words of a page, its links, categories and calls, and writes no HTML.
- **wikiapi**, links: it writes no HTML of its own: for that it asks the wiki.
- **WikiOxide**, links: it tells the words of a page, its links, categories and calls, and writes no HTML.
- **wikiapi**, pictures and galleries: it writes no HTML of its own: for that it asks the wiki.
- **WikiOxide**, pictures and galleries: it tells the words of a page, its links, categories and calls, and writes no HTML.
- **wikitextprocessor**, text and headings, lists and tables, links, pictures and galleries: one lack is behind the "no": its `node_to_html` leaves the marks of wikitext (`'''`, `==`, `[[`, `{|`) as they are, as a comment in its code says. Its strength is the expansion of templates and modules.
- **wikitext2html**, text and headings, links: it writes titles and simple links, but no paragraphs, and `<strong>` and `<em>` for bold and italics; the probes ask for the elements that MediaWiki writes.
- **rWikiText**, links: with letters after a link in a language other than its own list it leaves the links of the paragraph as they are written, and says so.
- **XOWA**, pictures and galleries: captions and frames are there, but its pictures have an empty address: it takes them from databases of pictures of its own, and we found no way to tell it of a file.
- **wikitexthtml**, pictures and galleries: it knows pictures as `File:` only, not by a wiki's own name of the namespace; the picture of the English probe is there with its caption, but the sign 🔍 beside it is one word too many.
- **rWikiText**, pictures and galleries: it knows pictures by the English names of the namespace only.

What each feature holds:

- **text and headings**: `forcetoc`, `noeditsection`, `notoc`, `<nowiki>`, `<pre>`, `toc`; probes `headings-1`, `headings-2`.
- **lists and tables**: probes `lists-tables-1`, `lists-tables-2`.
- **links**: probes `links-1`, `links-2`, `links-3`.
- **pictures and galleries**: `<gallery>`; probes `pictures-1`, `pictures-2`, `pictures-3`.

</details>

<a name="group-templates"></a>

<details>
<summary><b>Templates</b></summary>

| Parser | parameters | conditions and calculation | text functions | dates | variables of page and wiki |
| --- | --- | --- | --- | --- | --- |
| **Classic** | [yes](#the-probes) | [yes](#conditions-and-calculation) | [yes](#text) | [yes](#dates-and-times) | [yes (4 not measured)](#addresses-and-links) |
| **Parsoid** | [yes](#the-probes) | [yes](#conditions-and-calculation) | [yes](#text) | [yes](#dates-and-times) | [partly, 65 of 68 (3 in part, 6 not measured)](#the-page-and-its-revision) |
| mediawiki4s | [yes](#the-probes) | [tests 100 %](#the-official-tests) | [2 of 8 tests](#the-official-tests) | [tests 100 %](#the-official-tests) | [partly, 41 of 72 (16 in part, 2 not measured)](#expansion-titles-and-namespaces) |
| XOWA | [partly, 3 of 4](#expansion-text) | [tests 67 %](#the-official-tests) | [4 of 8 tests](#the-official-tests) | [tests 41 %](#the-official-tests) | [partly, 12 of 66 (30 in part, 8 not measured)](#expansion-addresses-and-links) |
| wikitext&#8203;processor | [yes](#the-probes) | [tests 78 %](#the-official-tests) | [5 of 8 tests](#the-official-tests) | [tests 35 %](#the-official-tests) | [partly, 0 of 68 (19 in part, 6 not measured)](#expansion-addresses-and-links) |
| wikiparser-java | [yes](#the-probes) | [tests 50 %](#the-official-tests) | [1 of 8 tests](#the-official-tests) | [tests 35 %](#the-official-tests) | [partly, 0 of 68 (26 in part, 6 not measured)](#expansion-addresses-and-links) |
| Bliki | [partly, 2 of 4 (1 in part)](#expansion-text) | [tests 72 %](#the-official-tests) | [1 of 8 tests](#the-official-tests) | [tests 29 %](#the-official-tests) | [partly, 0 of 68 (26 in part, 6 not measured)](#expansion-addresses-and-links) |
| Sweble | [yes](#the-probes) | [tests 100 %](#the-official-tests) | [2 of 8 tests](#the-official-tests) | [tests 59 %](#the-official-tests) | [partly, 2 of 68 (33 in part, 6 not measured)](#expansion-addresses-and-links) |
| wikiparser-node | [yes](#the-probes) | [tests 83 %](#the-official-tests) | [8 of 8 tests](#the-official-tests) | [tests 0 %](#the-official-tests) | [partly, 8 of 65 (22 in part, 9 not measured)](#expansion-addresses-and-links) |
| wikiapi | [partly, 3 of 4 (1 in part)](#expansion-text) | [tests 67 %](#the-official-tests) | [2 of 8 tests](#the-official-tests) | [tests 24 %](#the-official-tests) | [partly, 0 of 68 (24 in part, 6 not measured)](#expansion-addresses-and-links) |
| mwlib | [partly, 2 of 4](#expansion-text) | [tests 78 %](#the-official-tests) | [3 of 8 tests](#the-official-tests) | [tests 0 %](#the-official-tests) | [partly, 2 of 68 (19 in part, 6 not measured)](#expansion-addresses-and-links) |
| react-wikitext | [yes](#the-probes) | [tests 50 %](#the-official-tests) | [4 of 8 tests](#the-official-tests) | [tests 0 %](#the-official-tests) | [no (6 not measured)](#expansion-addresses-and-links) |
| WikiExtractor | [partly, 2 of 4 (1 in part)](#expansion-text) | [tests 22 %](#the-official-tests) | [4 of 8 tests](#the-official-tests) | [tests 0 %](#the-official-tests) | [partly, 0 of 65 (5 in part, 9 not measured)](#expansion-addresses-and-links) |
| wikitext&#8203;html | [partly, 2 of 4](#expansion-text) | [tests 39 %](#the-official-tests) | [0 of 8 tests](#the-official-tests) | [tests 0 %](#the-official-tests) | [partly, 0 of 68 (2 in part, 6 not measured)](#expansion-addresses-and-links) |
| WikiCloth | [yes (2 not measured)](#the-probes) | [says partly, 6 of 18 tests by its words](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/lib/wikicloth/wiki_buffer/var.rb#L74-L114) | [says partly, 1 of 8 tests by its words](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/lib/wikicloth/wiki_buffer/var.rb#L114-L136) | [says no](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/lib/wikicloth/wiki_buffer/var.rb#L72-L161) | [says partly, 0 of 65 (3 in part) by its words](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/README#L67) |
| rWikiText | [yes (2 not measured)](#the-probes) | [says partly, 12 of 18 tests by its words](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/docs/compatibility.md?plain=1#L37) | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/functions.rs#L631-L879) | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/functions.rs#L631-L879) | [says partly, 0 of 68 (14 in part) by its words](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/docs/compatibility.md?plain=1#L37) |
| wtf_wikipedia | [no (2 not measured)](#the-probes) | [partly, by its source, 7 of 18 tests by its words](https://github.com/spencermountain/wtf_wikipedia/blob/9fc66628dbe546890310571750fe77c7815b3d79/src/world/templates/inline-only/parser-functions.ts#L175-L276) | [partly, by its source, 1 of 8 tests by its words](https://github.com/spencermountain/wtf_wikipedia/blob/9fc66628dbe546890310571750fe77c7815b3d79/src/world/templates/inline-only/functions.ts#L630-L654) | [partly, by its source, 5 of 17 tests by its words](https://github.com/spencermountain/wtf_wikipedia/blob/9fc66628dbe546890310571750fe77c7815b3d79/src/world/templates/inline-only/parser-functions.ts#L269-L275) | [no, by its source](https://github.com/spencermountain/wtf_wikipedia/blob/9fc66628dbe546890310571750fe77c7815b3d79/src/world/templates/inline-only/index.ts) |
| WikiOxide | [yes (2 not measured)](#the-probes) | [partly, by its source, 12 of 18 tests by its words](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/engine/expand/dispatch.rs#L87-L148) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/engine/expand/dispatch.rs#L87-L148) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/engine/expand/dispatch.rs#L87-L148) | [partly, by its source, 1 of 66 (9 in part) by its words](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/engine/expand/dispatch.rs#L389-L433) |
| wikitext&#8203;2html | [no (2 not measured)](#the-probes) | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/transforms.ts#L13-L19) | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/transforms.ts#L13-L19) | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/transforms.ts#L13-L19) | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/transforms.ts#L13-L19) |
| scatter-wikitext-expand | [partly, 2 of 4](#expansion-text) | [tests 0 %](#the-official-tests) | [0 of 8 tests](#the-official-tests) | [tests 0 %](#the-official-tests) | [no (6 not measured)](#expansion-addresses-and-links) |

- **WikiCloth**, conditions and calculation: no `#ifexist`.
- **rWikiText**, conditions and calculation: `#if`, `#ifeq`, `#ifexist` and `#switch`, no `#ifexpr` or `#iferror`.
- **wtf_wikipedia**, conditions and calculation: no `#ifexist`.
- **WikiOxide**, conditions and calculation: all seven functions by its source.
- **WikiCloth**, text functions: `lc`, `uc`, `ucfirst`, `lcfirst`, `#len`, `#sub`, `anchorencode` and `urlencode`.
- **rWikiText**, text functions: the official tests of the feature are all of functions of extensions, which it leaves out. Asked for the pages of these tests, it left all 8 calls as they are written. The case of letters and padding work, but these tests, by which the feature goes, do not ask for them.
- **wtf_wikipedia**, text functions: `lc`, `uc`, `ucfirst`, `lcfirst`, `padleft` and `#titleparts`.
- **WikiOxide**, text functions: the official tests of the feature are of `#titleparts` and functions such as `#len`, which it leaves as they are written, all 8. Its README has "string functions" among those it supports. The case of letters and padding work, but these tests, by which the feature goes, do not ask for them.
- **WikiCloth**, dates: not among the functions that it knows.
- **rWikiText**, dates: `#time` is of an extension. Asked for the pages of the feature's 17 official tests, it left all calls as they are written.
- **wtf_wikipedia**, dates: `#time` with English names.
- **WikiOxide**, dates: `#time` works with its general settings only. With a wiki's own words, all 17 official tests of the feature are wrong.
- **WikiCloth**, variables of page and wiki: `PAGENAME`, whose value the program gives, and [`ns`](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/lib/wikicloth/wiki_buffer/var.rb#L145-L156) for the usual namespaces. `DEFAULTSORT` has cases right only because a call that it does not know leaves nothing, as `DEFAULTSORT` does in MediaWiki.
- **rWikiText**, variables of page and wiki: the title, the language and the time, under their English names.
- **wtf_wikipedia**, variables of page and wiki: none of `PAGENAME`, `NAMESPACE`, `SITENAME` and `FULLURL` is among its templates and functions.
- **WikiOxide**, variables of page and wiki: the title, the namespace and the time in UTC; of the wiki's numbers and addresses it writes nothing.
- **wikiapi**, dates: `#time` knows the letters Y, y, L, n, m, F, j, d, H, i, s, c and U.
- **mwlib**, dates: `#time` gives nothing on a wiki of MediaWiki 1.47: `#timef` has an option there that is called `time` too, and it takes the function's place in the parser's table of words. Without the words of `#timef` in the siteinfo it passes 5 of these 17 tests.
- **XOWA**, variables of page and wiki: it runs `NAMESPACEE`, `ROOTPAGENAMEE`, `SUBJECTSPACEE` and `TALKSPACEE`, but gives their names without the codes of an address (`%D0%91`), so they count as a "no".

What each feature holds:

- **parameters**: `!`, `=`; probes `parameters-1`, `parameters-2`.
- **conditions and calculation**: of the official tests of ParserFunctions funcsParserTests 20-37; for Parsoid `expr`, `if`, `ifeq`, `iferror`, `ifexist`, `ifexpr`, `switch`.
- **text functions**: of the official tests of ParserFunctions funcsParserTests 18-19, stringFunctionTests 1-6; for Parsoid `anchorencode`, `formal`, `isbn`, `lc`, `lcfirst`, `padleft`, `padright`, `rel2abs`, `tag`, `titleparts`, `uc`, `ucfirst`, `urlencode`. The official tests are of `#titleparts` and of the string functions, such as `#len` and `#pos`, that Wikimedia's wikis have switched off, and of none of the other names; how those did is [below](#expansion-text).
- **dates**: of the official tests of ParserFunctions funcsParserTests 1-17; for Parsoid `currentday`, `currentday2`, `currentdayname`, `currentdow`, `currenthour`, `currentmonth`, `currentmonth1`, `currentmonthabbrev`, `currentmonthname`, `currentmonthnamegen`, `currenttime`, `currenttimestamp`, `currentweek`, `currentyear`, `formatdate`, `localday`, `localday2`, `localdayname`, `localdow`, `localhour`, `localmonth`, `localmonth1`, `localmonthabbrev`, `localmonthname`, `localmonthnamegen`, `localtime`, `localtimestamp`, `localweek`, `localyear`, `time`, `timef`, `timefl`, `timel`. The official tests are of `#time`, `#timel`, `#timef` and `#timefl` alone; how the other names did is [below](#expansion-dates-and-times).
- **variables of page and wiki**: `articlepath`, `basepagename`, `basepagenamee`, `canonicalurl`, `canonicalurle`, `cascadingsources`, `categorysort`, `contentmodel`, `currentversion`, `defaultsort`, `displaytitle`, `filepath`, `fullpagename`, `fullpagenamee`, `fullurl`, `fullurle`, `interlanguagelink`, `interwikilink`, `localurl`, `localurle`, `namespace`, `namespacee`, `namespacenumber`, `noexternallanglinks`, `ns`, `nse`, `numberingroup`, `numberofactiveusers`, `numberofadmins`, `numberofarticles`, `numberofedits`, `numberoffiles`, `numberofpages`, `numberofusers`, `numberofwikis`, `pageid`, `pagename`, `pagenamee`, `pagesincategory`, `pagesize`, `pendingchangelevel`, `protectionexpiry`, `protectionlevel`, `revisionday`, `revisionday2`, `revisionid`, `revisionmonth`, `revisionmonth1`, `revisionsize`, `revisiontimestamp`, `revisionuser`, `revisionyear`, `rootpagename`, `rootpagenamee`, `scriptpath`, `server`, `servername`, `shortdesc`, `sitename`, `special`, `speciale`, `stylepath`, `subjectpagename`, `subjectpagenamee`, `subjectspace`, `subjectspacee`, `subpagename`, `subpagenamee`, `talkpagename`, `talkpagenamee`, `talkspace`, `talkspacee`, `translatablepage`, `translation`.

</details>

<a name="group-lua"></a>

<details>
<summary><b>Lua</b></summary>

| Parser | Scribunto's libraries | the language |
| --- | --- | --- |
| **Classic** | [yes](#the-probes) | [yes](#the-probes) |
| **Parsoid** | [yes (8 not measured)](#the-probes) | [yes (3 not measured)](#the-probes) |
| mediawiki4s | [tests 95 %](#the-official-tests) | [tests 75 %](#the-official-tests) |
| XOWA | [tests 71 %](#the-official-tests) | [tests 50 %](#the-official-tests) |
| wikitext&#8203;processor | [tests 36 %](#the-official-tests) | [tests 83 %](#the-official-tests) |
| wikiparser-java | [tests 69 %](#the-official-tests) | [tests 42 %](#the-official-tests) |
| Bliki | [tests 68 %](#the-official-tests) | [tests 33 %](#the-official-tests) |
| Sweble | [no](#the-official-tests) | [no](#the-official-tests) |
| wikiparser-node | [no](#the-official-tests) | [no](#the-official-tests) |
| wikiapi | [no](#the-official-tests) | [no](#the-official-tests) |
| mwlib | [no](#the-official-tests) | [no](#the-official-tests) |
| react-wikitext | [no](#the-official-tests) | [no](#the-official-tests) |
| WikiExtractor | [tests 0 %](#the-official-tests) | [tests 0 %](#the-official-tests) |
| wikitext&#8203;html | [no](#the-official-tests) | [no](#the-official-tests) |
| WikiCloth | [no (8 not measured)](#the-probes) | [no (3 not measured)](#the-probes) |
| rWikiText | [no (8 not measured)](#the-probes) | [no (3 not measured)](#the-probes) |
| wtf_wikipedia | [no (8 not measured)](#the-probes) | [no (3 not measured)](#the-probes) |
| WikiOxide | [no (8 not measured)](#the-probes) | [no (3 not measured)](#the-probes) |
| wikitext&#8203;2html | [no (8 not measured)](#the-probes) | [no (3 not measured)](#the-probes) |
| scatter-wikitext-expand | [no](#the-official-tests) | [no](#the-official-tests) |

- **mediawiki4s**, Scribunto's libraries: 29 of the 47 tests that it does not pass are all those of `mw.site`: it refuses on purpose to tell the wiki's numbers (`mw.site.stats`), which it is not given, and the file of these tests asks for them as it begins, so none of them runs.
- **XOWA**, Scribunto's libraries: 68 of the 270 tests that it does not pass ask for the text of an error, and all that it has otherwise there is the line before it and the list of calls behind it.
- **wikitextprocessor**, Scribunto's libraries: 272 of the 588 tests that it does not pass are of `mw.uri`, one library that has 30 % of Scribunto's tests: its `mw.uri.new` gives nothing back, and does not end for an address with a `?` (107 tests ran past our 10 seconds, alone too). 30 others ask for the text of an error, and all that it has otherwise there is how it writes the place of the error.
- **Bliki**, Scribunto's libraries: 78 of the 298 tests that it does not pass ask for the text of an error, and all that it has otherwise there is the place of the error, which it writes as `Module:A:5` without the colon that Lua puts after it.

What each feature holds:

- **Scribunto's libraries**: the official tests of Scribunto; for Parsoid mw.ext.data; mw.ext.ParserFunctions; mw.language; mw.message; mw.site; mw.svg; mw.title; mw.ustring and bytes; probes `lua-libraries-1`, `lua-libraries-2`, `lua-libraries-3`.
- **the language**: the official tests of Lua 5.1; for Parsoid #invoke: calls, arguments and frames; #invoke: environment, errors, limits; data of modules (mw.loadData, mw.loadJsonData, mw.clone); probes `lua-language-1`, `lua-language-2`.

</details>

<a name="group-wikidata"></a>

<details>
<summary><b>Wikidata</b></summary>

| Parser | items in modules | values in the text |
| --- | --- | --- |
| **Classic** | [yes](#expansion-modules-and-wikidata) | [yes](#modules-and-wikidata) |
| **Parsoid** | unknown | unknown |
| mediawiki4s | [tests 97 %](#the-official-tests) | [yes (1 not measured)](#expansion-modules-and-wikidata) |
| XOWA | [tests 60 %](#the-official-tests) | [partly, 0 of 2 (1 in part, 1 not measured)](#expansion-modules-and-wikidata) |
| wikitext&#8203;processor | [tests 21 %](#the-official-tests) | [partly, 0 of 2 (1 in part, 1 not measured)](#expansion-modules-and-wikidata) |
| wikiparser-java | [tests 3 %](#the-official-tests) | [no (1 not measured)](#expansion-modules-and-wikidata) |
| Bliki | [tests 1 %](#the-official-tests) | [no (1 not measured)](#expansion-modules-and-wikidata) |
| Sweble | [no](#the-official-tests) | [no (1 not measured)](#expansion-modules-and-wikidata) |
| wikiparser-node | [no](#the-official-tests) | [no (1 not measured)](#expansion-modules-and-wikidata) |
| wikiapi | [no](#the-official-tests) | [no (1 not measured)](#expansion-modules-and-wikidata) |
| mwlib | [no](#the-official-tests) | [no (1 not measured)](#expansion-modules-and-wikidata) |
| react-wikitext | [no](#the-official-tests) | [no (1 not measured)](#expansion-modules-and-wikidata) |
| WikiExtractor | [tests 0 %](#the-official-tests) | [no (1 not measured)](#expansion-modules-and-wikidata) |
| wikitext&#8203;html | [no](#the-official-tests) | [no (1 not measured)](#expansion-modules-and-wikidata) |
| WikiCloth | unknown | [says no](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/lib/wikicloth/wiki_buffer/var.rb#L72-L161) |
| rWikiText | unknown | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/functions.rs#L631-L879) |
| wtf_wikipedia | unknown | [no, by its source](https://github.com/spencermountain/wtf_wikipedia/blob/9fc66628dbe546890310571750fe77c7815b3d79/src/world/templates/inline-only/parser-functions.ts#L175-L276) |
| WikiOxide | unknown | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/engine/expand/dispatch.rs#L87-L148) |
| wikitext&#8203;2html | unknown | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/transforms.ts#L13-L19) |
| scatter-wikitext-expand | [no](#the-official-tests) | [no (1 not measured)](#expansion-modules-and-wikidata) |

- **WikiCloth**, values in the text: not among the functions that it knows.
- **rWikiText**, values in the text: not among the functions that it knows.
- **wtf_wikipedia**, values in the text: not among the functions that it has.
- **WikiOxide**, values in the text: not among the functions that it knows.
- **mediawiki4s**, items in modules: the 6 tests that it does not pass are those of a wiki whose pages may use no items but their own: it has no such switch, and answers where MediaWiki refuses.
- **XOWA**, items in modules: 39 of the 84 tests that it does not pass ask for the text of an error, and all that it has otherwise there is the line before it and the list of calls behind it.
- **wikiparser-java**, items in modules: its `mw.wikibase` is a stand-in without data, with no place to take items from, so it was given none.
- **Bliki**, items in modules: its `mw.wikibase` is a stand-in without data, with no place to take items from, so it was given none.

What each feature holds:

- **items in modules**: the official tests of Wikibase; for Parsoid mw.wikibase: errors, limits, the rest; mw.wikibase: ids, properties, references; mw.wikibase: items and their methods; mw.wikibase: labels and descriptions; mw.wikibase: pages and addresses of items; mw.wikibase: statements; mw.wikibase: values as plain text; mw.wikibase: values as wikitext.
- **values in the text**: `property`, `statements`, `wbreponame`. We found no official tests that a page can ask, so these are our own cases.

</details>

<a name="group-tags-of-extensions"></a>

<details>
<summary><b>Tags of extensions</b></summary>

| Parser | footnotes | highlighted code | formulas | image maps | styles of templates | others | timelines | maps | music |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| **Classic** | [yes](#tags) | [yes](#tags) | [yes](#tags) | [yes](#tags) | [yes](#tags) | [yes (26 not measured)](#other) | [says yes](https://www.mediawiki.org/w/index.php?oldid=8753666) | [yes](#tags) | [says yes](https://www.mediawiki.org/w/index.php?oldid=8756635) |
| **Parsoid** | [partly, 1 of 2 (1 in part)](#tags) | [yes](#tags) | [yes](#tags) | [yes](#tags) | [yes](#tags) | [yes (30 not measured)](#other) | unknown | unknown | unknown |
| mediawiki4s | [yes](#tags) | [no](#tags) | [yes](#tags) | [yes](#tags) | [yes](#tags) | [partly, 16 of 43 (1 in part, 5 not measured)](#other) | [no](#tags) | [partly, 0 of 2 (2 in part)](#tags) | [no](#tags) |
| XOWA | [yes, by its source](https://github.com/gnosygnu/xowa/blob/v4.6.15.2101/400_xowa/src/gplx/xowa/xtns/cites/References_nde.java) | [partly, by its source](https://github.com/gnosygnu/xowa/blob/v4.6.15.2101/400_xowa/src/gplx/xowa/xtns/syntax_highlights/Synh_xtn_nde.java) | [yes, by its source](https://github.com/gnosygnu/xowa/blob/v4.6.15.2101/400_xowa/src/gplx/xowa/xtns/math/Xomath_xnde.java) | [yes, by its source](https://github.com/gnosygnu/xowa/blob/v4.6.15.2101/400_xowa/src/gplx/xowa/xtns/imaps/Imap_xnde.java) | [yes, by its source](https://github.com/gnosygnu/xowa/blob/v4.6.15.2101/400_xowa/src/gplx/xowa/xtns/template_styles/Template_styles_nde.java) | unknown | [partly, by its source](https://github.com/gnosygnu/xowa/blob/v4.6.15.2101/400_xowa/src/gplx/xowa/htmls/heads/Xoh_head_itm__timeline.java) | [no, by its source](https://github.com/gnosygnu/xowa/blob/v4.6.15.2101/400_xowa/src/gplx/xowa/xtns/kartographers/Mapframe_xnde.java) | [partly, by its source](https://github.com/gnosygnu/xowa/blob/v4.6.15.2101/400_xowa/src/gplx/xowa/xtns/scores/Score_xnde.java) |
| wikitext&#8203;processor | unknown | unknown | unknown | unknown | unknown | unknown | unknown | unknown | unknown |
| wikiparser-java | [no, by its source](https://github.com/javalc6/wikiparser-java/blob/feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c/src/wiki/tools/WikiFormatter.java#L42-L417) | [no, by its source](https://github.com/javalc6/wikiparser-java/blob/feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c/src/wiki/tools/WikiFormatter.java#L42-L417) | [no, by its source](https://github.com/javalc6/wikiparser-java/blob/feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c/src/wiki/tools/WikiFormatter.java#L59-L74) | [no, by its source](https://github.com/javalc6/wikiparser-java/blob/feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c/src/wiki/tools/WikiFormatter.java#L42-L417) | [no, by its source](https://github.com/javalc6/wikiparser-java/blob/feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c/src/wiki/tools/WikiFormatter.java#L42-L417) | [no, by its source](https://github.com/javalc6/wikiparser-java/blob/feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c/src/wiki/tools/WikiFormatter.java#L42-L417) | [no, by its source](https://github.com/javalc6/wikiparser-java/blob/feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c/src/wiki/tools/WikiFormatter.java#L42-L417) | [no, by its source](https://github.com/javalc6/wikiparser-java/blob/feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c/src/wiki/tools/WikiFormatter.java#L42-L417) | [no, by its source](https://github.com/javalc6/wikiparser-java/blob/feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c/src/wiki/tools/WikiFormatter.java#L42-L417) |
| Bliki | [yes, by its source](https://github.com/axkr/info.bliki.wikipedia_parser/blob/05f830e4b157980b04141e83686ad27d1b3c4f55/bliki-core/src/main/java/info/bliki/wiki/tags/ReferencesTag.java#L12-L28) | [yes, by its source](https://github.com/axkr/info.bliki.wikipedia_parser/blob/05f830e4b157980b04141e83686ad27d1b3c4f55/bliki-core/src/main/java/info/bliki/wiki/tags/SourceTag.java#L12-L20) | [partly, by its source](https://github.com/axkr/info.bliki.wikipedia_parser/blob/05f830e4b157980b04141e83686ad27d1b3c4f55/bliki-core/src/main/java/info/bliki/wiki/tags/MathTag.java#L22-L54) | [no, by its source](https://github.com/axkr/info.bliki.wikipedia_parser/blob/05f830e4b157980b04141e83686ad27d1b3c4f55/bliki-core/src/main/java/info/bliki/wiki/model/Configuration.java#L262-L331) | [no, by its source](https://github.com/axkr/info.bliki.wikipedia_parser/blob/05f830e4b157980b04141e83686ad27d1b3c4f55/bliki-core/src/main/java/info/bliki/wiki/model/Configuration.java#L262-L331) | unknown | [no, by its source](https://github.com/axkr/info.bliki.wikipedia_parser/blob/05f830e4b157980b04141e83686ad27d1b3c4f55/bliki-core/src/main/java/info/bliki/wiki/model/Configuration.java#L262-L331) | [no, by its source](https://github.com/axkr/info.bliki.wikipedia_parser/blob/05f830e4b157980b04141e83686ad27d1b3c4f55/bliki-core/src/main/java/info/bliki/wiki/model/Configuration.java#L262-L331) | [no, by its source](https://github.com/axkr/info.bliki.wikipedia_parser/blob/05f830e4b157980b04141e83686ad27d1b3c4f55/bliki-core/src/main/java/info/bliki/wiki/model/Configuration.java#L262-L331) |
| Sweble | [no, by its source](https://github.com/rzo1/sweble-wikitext/blob/cb59f1523d39d2659846266fd9294453ceb5cab2/sweble-wikitext-components-parent/swc-engine/src/main/java/org/sweble/wikitext/engine/output/HtmlRendererBase.java#L170-L182) | [partly, by its source](https://github.com/rzo1/sweble-wikitext/blob/cb59f1523d39d2659846266fd9294453ceb5cab2/sweble-wikitext-components-parent/swc-engine/src/main/java/org/sweble/wikitext/engine/output/HtmlRenderer.java#L1243-L1262) | [no, by its source](https://github.com/rzo1/sweble-wikitext/blob/cb59f1523d39d2659846266fd9294453ceb5cab2/sweble-wikitext-components-parent/swc-engine/src/main/java/org/sweble/wikitext/engine/output/HtmlRenderer.java#L1220-L1278) | [no, by its source](https://github.com/rzo1/sweble-wikitext/blob/cb59f1523d39d2659846266fd9294453ceb5cab2/sweble-wikitext-components-parent/swc-engine/src/main/java/org/sweble/wikitext/engine/ext/generic/WikipediaTagExtensions.java#L24-L62) | [no, by its source](https://github.com/rzo1/sweble-wikitext/blob/cb59f1523d39d2659846266fd9294453ceb5cab2/sweble-wikitext-components-parent/swc-engine/src/main/java/org/sweble/wikitext/engine/ext/generic/WikipediaTagExtensions.java#L24-L62) | unknown | [no, by its source](https://github.com/rzo1/sweble-wikitext/blob/cb59f1523d39d2659846266fd9294453ceb5cab2/sweble-wikitext-components-parent/swc-engine/src/main/java/org/sweble/wikitext/engine/ext/generic/WikipediaTagExtensions.java#L24-L62) | [no, by its source](https://github.com/rzo1/sweble-wikitext/blob/cb59f1523d39d2659846266fd9294453ceb5cab2/sweble-wikitext-components-parent/swc-engine/src/main/java/org/sweble/wikitext/engine/ext/generic/WikipediaTagExtensions.java#L24-L62) | [no, by its source](https://github.com/rzo1/sweble-wikitext/blob/cb59f1523d39d2659846266fd9294453ceb5cab2/sweble-wikitext-components-parent/swc-engine/src/main/java/org/sweble/wikitext/engine/ext/generic/WikipediaTagExtensions.java#L24-L62) |
| wikiparser-node | [says yes](https://github.com/bhsd-harry/wikiparser-node/wiki/Extensions-%28EN%29/c592edfa8e35bca623ffce0f10cc238bc58e1a37) | [says yes](https://github.com/bhsd-harry/wikiparser-node/blob/ce444d15e4f5cceabeff56a307f6865ba1709298/README.md?plain=1#L141) | [says yes](https://github.com/bhsd-harry/wikiparser-node/blob/ce444d15e4f5cceabeff56a307f6865ba1709298/README.md?plain=1#L140) | [says no](https://github.com/bhsd-harry/wikiparser-node/wiki/Extensions-%28EN%29/c592edfa8e35bca623ffce0f10cc238bc58e1a37) | [says no](https://github.com/bhsd-harry/wikiparser-node/wiki/Extensions-%28EN%29/c592edfa8e35bca623ffce0f10cc238bc58e1a37) | [says partly](https://github.com/bhsd-harry/wikiparser-node/wiki/Extensions-%28EN%29/c592edfa8e35bca623ffce0f10cc238bc58e1a37) | [says no](https://github.com/bhsd-harry/wikiparser-node/wiki/Extensions-%28EN%29/c592edfa8e35bca623ffce0f10cc238bc58e1a37) | [says no](https://github.com/bhsd-harry/wikiparser-node/wiki/Extensions-%28EN%29/c592edfa8e35bca623ffce0f10cc238bc58e1a37) | [says no](https://github.com/bhsd-harry/wikiparser-node/wiki/Extensions-%28EN%29/c592edfa8e35bca623ffce0f10cc238bc58e1a37) |
| wikiapi | [no, by its source](https://github.com/kanasimi/CeJS/blob/4adfeab094b93359cd60b0193218b21ab64f006d/application/net/wiki/page.js#L1848-L1908) | [no, by its source](https://github.com/kanasimi/CeJS/blob/4adfeab094b93359cd60b0193218b21ab64f006d/application/net/wiki/page.js#L1848-L1908) | [no, by its source](https://github.com/kanasimi/CeJS/blob/4adfeab094b93359cd60b0193218b21ab64f006d/application/net/wiki/page.js#L1848-L1908) | [no, by its source](https://github.com/kanasimi/CeJS/blob/4adfeab094b93359cd60b0193218b21ab64f006d/application/net/wiki/page.js#L1848-L1908) | [no, by its source](https://github.com/kanasimi/CeJS/blob/4adfeab094b93359cd60b0193218b21ab64f006d/application/net/wiki/page.js#L1848-L1908) | [no, by its source](https://github.com/kanasimi/CeJS/blob/4adfeab094b93359cd60b0193218b21ab64f006d/application/net/wiki/parser/evaluate.js#L2241-L3195) | [no, by its source](https://github.com/kanasimi/CeJS/blob/4adfeab094b93359cd60b0193218b21ab64f006d/application/net/wiki/page.js#L1848-L1908) | [no, by its source](https://github.com/kanasimi/CeJS/blob/4adfeab094b93359cd60b0193218b21ab64f006d/application/net/wiki/page.js#L1848-L1908) | [no, by its source](https://github.com/kanasimi/CeJS/blob/4adfeab094b93359cd60b0193218b21ab64f006d/application/net/wiki/page.js#L1848-L1908) |
| mwlib | [yes, by its source](https://github.com/pediapress/mwlib/blob/29a0ff2e1d2a70afd49df645e3204717b22e49d7/src/mwlib/writers/rl/writer.py#L2102-L2126) | [yes, by its source](https://github.com/pediapress/mwlib/blob/29a0ff2e1d2a70afd49df645e3204717b22e49d7/src/mwlib/writers/rl/writer.py#L2042) | [partly, by its source](https://github.com/pediapress/mwlib/blob/29a0ff2e1d2a70afd49df645e3204717b22e49d7/src/mwlib/writers/rl/writer.py#L2592) | [partly, by its source](https://github.com/pediapress/mwlib/blob/29a0ff2e1d2a70afd49df645e3204717b22e49d7/src/mwlib/writers/rl/writer.py#L2180-L2184) | [no, by its source](https://github.com/pediapress/mwlib/blob/29a0ff2e1d2a70afd49df645e3204717b22e49d7/src/mwlib/parser/tagext.py#L96) | unknown | [yes, by its source](https://github.com/pediapress/mwlib/blob/29a0ff2e1d2a70afd49df645e3204717b22e49d7/src/mwlib/writers/rl/writer.py#L2659-L2661) | [no, by its source](https://github.com/pediapress/mwlib/blob/29a0ff2e1d2a70afd49df645e3204717b22e49d7/src/mwlib/extensions/mapframe.py#L15) | unknown |
| react-wikitext | [says yes](https://github.com/BearBin1215/react-wikitext/blob/fd397a9d7090323939ba4942186e066a50d6cfb3/website/docs/en/guide/syntax-support.mdx?plain=1#L87) | [says partly](https://github.com/BearBin1215/react-wikitext/blob/fd397a9d7090323939ba4942186e066a50d6cfb3/website/docs/en/guide/syntax-support.mdx?plain=1#L89) | [says no](https://github.com/BearBin1215/react-wikitext/blob/fd397a9d7090323939ba4942186e066a50d6cfb3/website/docs/en/guide/syntax-support.mdx?plain=1#L58) | [says no](https://github.com/BearBin1215/react-wikitext/blob/fd397a9d7090323939ba4942186e066a50d6cfb3/website/docs/en/guide/syntax-support.mdx?plain=1#L59) | [says no](https://github.com/BearBin1215/react-wikitext/blob/fd397a9d7090323939ba4942186e066a50d6cfb3/website/docs/en/guide/syntax-support.mdx?plain=1#L91) | [partly, by its source](https://github.com/BearBin1215/react-wikitext/blob/fd397a9d7090323939ba4942186e066a50d6cfb3/src/hast/extensions.ts#L49) | [says no](https://github.com/BearBin1215/react-wikitext/blob/fd397a9d7090323939ba4942186e066a50d6cfb3/website/docs/en/guide/syntax-support.mdx?plain=1#L91) | [says no](https://github.com/BearBin1215/react-wikitext/blob/fd397a9d7090323939ba4942186e066a50d6cfb3/website/docs/en/guide/syntax-support.mdx?plain=1#L91) | [says no](https://github.com/BearBin1215/react-wikitext/blob/fd397a9d7090323939ba4942186e066a50d6cfb3/website/docs/en/guide/syntax-support.mdx?plain=1#L91) |
| WikiExtractor | [no, by its source](https://github.com/WikiExtractor/wikiextractor/blob/eeaae048eaa3057c9cd5dfb992eb42104a7a5174/wikiextractor/extract.py#L280-L290) | [no, by its source](https://github.com/WikiExtractor/wikiextractor/blob/eeaae048eaa3057c9cd5dfb992eb42104a7a5174/wikiextractor/extract.py#L280-L290) | [no, by its source](https://github.com/WikiExtractor/wikiextractor/blob/eeaae048eaa3057c9cd5dfb992eb42104a7a5174/wikiextractor/extract.py#L280-L290) | [no, by its source](https://github.com/WikiExtractor/wikiextractor/blob/eeaae048eaa3057c9cd5dfb992eb42104a7a5174/wikiextractor/extract.py#L280-L290) | [no, by its source](https://github.com/WikiExtractor/wikiextractor/blob/eeaae048eaa3057c9cd5dfb992eb42104a7a5174/wikiextractor/extract.py#L280-L290) | [no, by its source](https://github.com/WikiExtractor/wikiextractor/blob/eeaae048eaa3057c9cd5dfb992eb42104a7a5174/wikiextractor/extract.py#L4004-L4085) | [no, by its source](https://github.com/WikiExtractor/wikiextractor/blob/eeaae048eaa3057c9cd5dfb992eb42104a7a5174/wikiextractor/extract.py#L280-L290) | [no, by its source](https://github.com/WikiExtractor/wikiextractor/blob/eeaae048eaa3057c9cd5dfb992eb42104a7a5174/wikiextractor/extract.py#L280-L290) | [no, by its source](https://github.com/WikiExtractor/wikiextractor/blob/eeaae048eaa3057c9cd5dfb992eb42104a7a5174/wikiextractor/extract.py#L280-L290) |
| wikitext&#8203;html | [no, by its source](https://github.com/TrueBrain/wikitexthtml/blob/f6621beea1c41ace59064b46b043a321ff41f422/wikitexthtml/render/tag.py#L6-L8) | [yes, by its source](https://github.com/TrueBrain/wikitexthtml/blob/f6621beea1c41ace59064b46b043a321ff41f422/wikitexthtml/render/preprocess.py#L90-L139) | [no, by its source](https://github.com/TrueBrain/wikitexthtml/blob/f6621beea1c41ace59064b46b043a321ff41f422/wikitexthtml/render/tag.py#L6-L8) | [no, by its source](https://github.com/TrueBrain/wikitexthtml/blob/f6621beea1c41ace59064b46b043a321ff41f422/wikitexthtml/render/tag.py#L6-L8) | [no, by its source](https://github.com/TrueBrain/wikitexthtml/blob/f6621beea1c41ace59064b46b043a321ff41f422/wikitexthtml/render/tag.py#L6-L8) | unknown | [no, by its source](https://github.com/TrueBrain/wikitexthtml/blob/f6621beea1c41ace59064b46b043a321ff41f422/wikitexthtml/render/tag.py#L6-L8) | [no, by its source](https://github.com/TrueBrain/wikitexthtml/blob/f6621beea1c41ace59064b46b043a321ff41f422/wikitexthtml/render/tag.py#L6-L8) | [no, by its source](https://github.com/TrueBrain/wikitexthtml/blob/f6621beea1c41ace59064b46b043a321ff41f422/wikitexthtml/render/tag.py#L6-L8) |
| WikiCloth | [says yes](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/lib/wikicloth/extensions/references.rb#L9-L46) | [says partly](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/lib/wikicloth/extensions/source.rb#L23) | [says partly](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/lib/wikicloth/extensions/math.rb#L9-L41) | [says no](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/lib/wikicloth/wiki_buffer/html_element.rb#L5-L7) | [says no](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/lib/wikicloth/wiki_buffer/html_element.rb#L5-L7) | [says partly](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/lib/wikicloth/extensions/poem.rb#L4-L15) | [says no](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/lib/wikicloth/wiki_buffer/html_element.rb#L5-L7) | [says no](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/lib/wikicloth/wiki_buffer/html_element.rb#L5-L7) | [says no](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/lib/wikicloth/wiki_buffer/html_element.rb#L5-L7) |
| rWikiText | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/html_policy.rs#L5-L67) | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/html_policy.rs#L5-L67) | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/html_policy.rs#L5-L67) | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/html_policy.rs#L5-L67) | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/html_policy.rs#L5-L67) | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/functions.rs#L631-L879) | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/html_policy.rs#L5-L67) | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/html_policy.rs#L5-L67) | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/html_policy.rs#L5-L67) |
| wtf_wikipedia | [partly, by its source](https://github.com/spencermountain/wtf_wikipedia/blob/9fc66628dbe546890310571750fe77c7815b3d79/plugins/html/src/01-doc.js#L55-L60) | [no, by its source](https://github.com/spencermountain/wtf_wikipedia/blob/9fc66628dbe546890310571750fe77c7815b3d79/src/parse/02-section/02-html-syntax/index.ts#L8-L22) | [partly, by its source](https://github.com/spencermountain/wtf_wikipedia/blob/9fc66628dbe546890310571750fe77c7815b3d79/src/parse/02-section/01-template-spans/math.ts#L12-L32) | [no, by its source](https://github.com/spencermountain/wtf_wikipedia/blob/9fc66628dbe546890310571750fe77c7815b3d79/src/parse/02-section/02-html-syntax/index.ts#L8-L22) | [no, by its source](https://github.com/spencermountain/wtf_wikipedia/blob/9fc66628dbe546890310571750fe77c7815b3d79/src/parse/02-section/02-html-syntax/index.ts#L30) | [no, by its source](https://github.com/spencermountain/wtf_wikipedia/blob/9fc66628dbe546890310571750fe77c7815b3d79/src/parse/02-section/02-html-syntax/index.ts#L8-L30) | [no, by its source](https://github.com/spencermountain/wtf_wikipedia/blob/9fc66628dbe546890310571750fe77c7815b3d79/src/parse/02-section/02-html-syntax/index.ts#L8-L22) | [no, by its source](https://github.com/spencermountain/wtf_wikipedia/blob/9fc66628dbe546890310571750fe77c7815b3d79/src/parse/02-section/02-html-syntax/index.ts#L30) | [no, by its source](https://github.com/spencermountain/wtf_wikipedia/blob/9fc66628dbe546890310571750fe77c7815b3d79/src/parse/02-section/02-html-syntax/index.ts#L8-L22) |
| WikiOxide | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/model.rs#L370-L386) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/model.rs#L370-L386) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/model.rs#L370-L386) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/model.rs#L370-L386) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/model.rs#L370-L386) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/engine/expand/dispatch.rs#L87-L148) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/model.rs#L370-L386) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/model.rs#L370-L386) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/model.rs#L370-L386) |
| wikitext&#8203;2html | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/transforms.ts#L13-L19) | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/transforms.ts#L13-L19) | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/transforms.ts#L13-L19) | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/transforms.ts#L13-L19) | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/transforms.ts#L13-L19) | unknown | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/transforms.ts#L13-L19) | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/transforms.ts#L13-L19) | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/transforms.ts#L13-L19) |
| scatter-wikitext-expand | unknown | unknown | unknown | unknown | unknown | unknown | unknown | unknown | unknown |

- **Only mediawiki4s was run** for: timelines; music.
- **wikiparser-java**, footnotes: the tag stays as it is written.
- **Sweble**, footnotes: its HTML leaves them out.
- **wikiapi**, footnotes: it writes no HTML; its tree has the tag with what stands in it.
- **mwlib**, footnotes: in a PDF.
- **rWikiText**, footnotes: not among the tags that it knows.
- **wtf_wikipedia**, footnotes: a list of them behind the page, when a program asks for it, without numbers in the text.
- **WikiOxide**, footnotes: it counts footnotes and tells nothing else of tags.
- **XOWA**, highlighted code: a block of code with numbers of lines, coloured by a script in the browser.
- **wikiparser-java**, highlighted code: the tag stays as it is written.
- **Sweble**, highlighted code: a `<pre>` with the classes of MediaWiki's, without colours.
- **wikiparser-node**, highlighted code: with the package `prismjs`.
- **wikiapi**, highlighted code: it writes no HTML; its tree has the tag with what stands in it.
- **mwlib**, highlighted code: in a PDF.
- **react-wikitext**, highlighted code: a `<pre>` with the language's name, without colours.
- **wikitexthtml**, highlighted code: when a program asks for it (`enable_syntax_highlight`).
- **WikiCloth**, highlighted code: `<source>` with the package `pygments.rb` or the program `highlight`; `<syntaxhighlight>` stays as it is written.
- **rWikiText**, highlighted code: not among the tags that it knows.
- **wtf_wikipedia**, highlighted code: the tag is left out with what stands in it.
- **WikiOxide**, highlighted code: it counts footnotes and tells nothing else of tags.
- **XOWA**, formulas: drawn by a script or by LaTeX.
- **wikiparser-java**, formulas: the TeX stays in its tag as it is written.
- **Bliki**, formulas: it passes the TeX on in a `<span>`, for a script in the browser; switched otherwise it makes pictures by the site mathtran.org, which we did not try.
- **Sweble**, formulas: it only passes the TeX on in a `<span>`.
- **wikiparser-node**, formulas: with the package `katex`.
- **wikiapi**, formulas: it writes no HTML; its tree has the tag with what stands in it.
- **mwlib**, formulas: `<math>` in a PDF; `<chem>` is left out.
- **react-wikitext**, formulas: it writes the TeX of `<math>` as code.
- **WikiCloth**, formulas: MathML or pictures with the program `blahtex`, else the TeX for a script in the browser; no `<chem>`.
- **rWikiText**, formulas: not among the tags that it knows.
- **wtf_wikipedia**, formulas: a short one stays as text, any other only as data.
- **WikiOxide**, formulas: it counts footnotes and tells nothing else of tags.
- **wikiparser-java**, image maps: the tag stays as it is written.
- **wikiapi**, image maps: it writes no HTML; its tree has the tag with what stands in it.
- **mwlib**, image maps: in a PDF, as a picture without its areas.
- **react-wikitext**, image maps: the tag stays as it is written, on a card.
- **WikiCloth**, image maps: the tag stays as it is written.
- **rWikiText**, image maps: not among the tags that it knows.
- **wtf_wikipedia**, image maps: the tag is left out with what stands in it.
- **WikiOxide**, image maps: it counts footnotes and tells nothing else of tags.
- **wikiparser-java**, styles of templates: the tag stays as it is written.
- **wikiapi**, styles of templates: it writes no HTML; its tree has the tag with what stands in it.
- **react-wikitext**, styles of templates: the tag stays as it is written, on a card.
- **WikiCloth**, styles of templates: the tag stays as it is written.
- **rWikiText**, styles of templates: not among the tags that it knows.
- **wtf_wikipedia**, styles of templates: the tag is not known and stays in the page as text.
- **WikiOxide**, styles of templates: it counts footnotes and tells nothing else of tags.
- **wikiparser-java**, others: the tag stays as it is written.
- **wikiparser-node**, others: of the feature's tags `charinsert`, `indicator`, `poem` and `templatedata`, and not `categorytree`, `dynamicpagelist`, `hiero`, `inputbox`, `phonos`, `quiz` and `rss`.
- **wikiapi**, others: not among the functions that it evaluates, and of tags and switches it writes nothing.
- **react-wikitext**, others: `poem`; the other tags stay as they are written.
- **WikiExtractor**, others: not among the functions that it has.
- **WikiCloth**, others: `<poem>`; other tags stay as they are written.
- **rWikiText**, others: not among the functions that it knows.
- **wtf_wikipedia**, others: tags are left out or stay as text, and `#tag`, `#lst` and `#coordinates` are not among its functions.
- **WikiOxide**, others: not among the functions that it knows.
- **XOWA**, timelines: left to a script in the reader's browser.
- **wikiparser-java**, timelines: the tag stays as it is written.
- **wikiapi**, timelines: it writes no HTML; its tree has the tag with what stands in it.
- **mwlib**, timelines: in a PDF, by the program Ploticus.
- **react-wikitext**, timelines: the tag stays as it is written, on a card.
- **WikiCloth**, timelines: the tag stays as it is written.
- **rWikiText**, timelines: not among the tags that it knows.
- **wtf_wikipedia**, timelines: the tag is left out with what stands in it.
- **WikiOxide**, timelines: it counts footnotes and tells nothing else of tags.
- **XOWA**, maps: it reads `<mapframe>` and writes nothing.
- **wikiparser-java**, maps: the tag stays as it is written.
- **wikiapi**, maps: it writes no HTML; its tree has the tag with what stands in it.
- **mwlib**, maps: it knows `<mapframe>` and fetches its picture, but nothing calls the function that draws it.
- **react-wikitext**, maps: the tag stays as it is written, on a card.
- **WikiCloth**, maps: the tag stays as it is written.
- **rWikiText**, maps: not among the tags that it knows.
- **wtf_wikipedia**, maps: the tag is not known and stays in the page as text.
- **WikiOxide**, maps: it counts footnotes and tells nothing else of tags.
- **XOWA**, music: with the program LilyPond; without it the notes stay as text.
- **wikiparser-java**, music: the tag stays as it is written.
- **wikiapi**, music: it writes no HTML; its tree has the tag with what stands in it.
- **react-wikitext**, music: the tag stays as it is written, on a card.
- **WikiCloth**, music: the tag stays as it is written.
- **rWikiText**, music: not among the tags that it knows.
- **wtf_wikipedia**, music: the tag is left out with what stands in it.
- **WikiOxide**, music: it counts footnotes and tells nothing else of tags.

What each feature holds:

- **footnotes**: `<ref>`, `<references>`.
- **highlighted code**: `<source>`, `<syntaxhighlight>`.
- **formulas**: `<ce>`, `<chem>`, `<math>`.
- **image maps**: `<imagemap>`.
- **styles of templates**: `<templatestyles>`.
- **others**: `<abschnitt>`, `archivedtalk`, `<article-guidance>`, `babel`, `categorytree`, `<categorytree>`, `<charinsert>`, `chart`, `coordinates`, `disambiguation`, `<dynamicpagelist>`, `expectedUnconnectedPage`, `expectshortpage`, `expectunusedcategory`, `expectunusedtemplate`, `<graph>`, `hiddencat`, `<hiero>`, `index`, `<indicator>`, `<inputbox>`, `lqtpagelimit`, `lst`, `lsth`, `lstx`, `mentor`, `newsectionlink`, `nocontentconvert`, `nogallery`, `noglobal`, `noindex`, `nomediaviewercarousel`, `nonewsectionlink`, `notalk`, `notitleconvert`, `<page-collection>`, `<phonos>`, `<poem>`, `<quiz>`, `related`, `<rss>`, `<section>`, `staticredirect`, `target`, `<templatedata>`, `uic`, `useliquidthreads`, `<קטע>`.
- **timelines**: `<timeline>`.
- **maps**: `<mapframe>`, `<maplink>`.
- **music**: `<score>`.

</details>

<a name="group-languages-and-settings"></a>

<details>
<summary><b>Languages and settings</b></summary>

| Parser | a wiki's own names and messages | numbers, dates, plurals and cases of a language | variants of a script | writing from right to left |
| --- | --- | --- | --- | --- |
| **Classic** | [yes](#the-probes) | [yes (1 not measured)](#the-probes) | [yes](#the-probes) | [yes](#the-probes) |
| **Parsoid** | [yes](#the-probes) | [yes (1 not measured)](#the-probes) | [yes](#the-probes) | [yes](#the-probes) |
| mediawiki4s | [partly, 2 of 3 (1 in part)](#expansion-languages) | [partly, 10 of 15 (1 in part)](#expansion-languages) | [no](#tags) | [no](#expansion-text) |
| XOWA | [partly, 2 of 3 (1 in part)](#expansion-languages) | [partly, 5 of 14 (5 in part, 1 not measured)](#expansion-languages) | [yes (1 not measured)](#the-probes) | [no](#expansion-text) |
| wikitext&#8203;processor | [partly, 1 of 3 (1 in part)](#expansion-languages) | [partly, 2 of 14 (2 in part, 1 not measured)](#expansion-languages) | [no (1 not measured)](#the-probes) | [no](#expansion-text) |
| wikiparser-java | [partly, 1 of 3 (1 in part)](#expansion-languages) | [partly, 3 of 14 (3 in part, 1 not measured)](#expansion-languages) | [no (1 not measured)](#the-probes) | [no](#expansion-text) |
| Bliki | [partly, 1 of 3](#expansion-languages) | [partly, 3 of 14 (2 in part, 1 not measured)](#expansion-languages) | [no (1 not measured)](#the-probes) | [no](#expansion-text) |
| Sweble | [partly, 1 of 3 (1 in part)](#expansion-languages) | [partly, 2 of 14 (3 in part, 1 not measured)](#expansion-languages) | [no (1 not measured)](#the-probes) | [no](#expansion-text) |
| wikiparser-node | [partly, 2 of 3 (1 in part)](#expansion-languages) | [partly, 3 of 14 (3 in part, 1 not measured)](#expansion-languages) | [yes (1 not measured)](#the-probes) | [partly, 3 of 4](#expansion-text) |
| wikiapi | [no](#expansion-languages) | [partly, 1 of 14 (3 in part, 1 not measured)](#expansion-languages) | [no, by its source](https://github.com/kanasimi/CeJS/blob/4adfeab094b93359cd60b0193218b21ab64f006d/application/net/wiki/page.js#L2022-L2071) | [no](#expansion-text) |
| mwlib | [no](#expansion-languages) | [partly, 0 of 14 (1 in part, 1 not measured)](#expansion-languages) | unknown | [no](#expansion-text) |
| react-wikitext | [partly, 1 of 3](#expansion-languages) | [no (1 not measured)](#expansion-languages) | [no (1 not measured)](#the-probes) | [no](#expansion-text) |
| WikiExtractor | [no](#expansion-languages) | [partly, 0 of 14 (1 in part, 1 not measured)](#expansion-languages) | [no (1 not measured)](#the-probes) | [no](#expansion-text) |
| wikitext&#8203;html | [no](#expansion-languages) | [no (1 not measured)](#expansion-languages) | [no (1 not measured)](#the-probes) | [no](#expansion-text) |
| WikiCloth | [no (1 not measured)](#the-probes) | [no (10 not measured)](#the-probes) | [no (1 not measured)](#the-probes) | [no (3 not measured)](#the-probes) |
| rWikiText | [no (1 not measured)](#the-probes) | [no (10 not measured)](#the-probes) | [no (1 not measured)](#the-probes) | [no (3 not measured)](#the-probes) |
| wtf_wikipedia | [no (1 not measured)](#the-probes) | [partly, 1 of 5 (10 not measured)](#the-probes) | [no (1 not measured)](#the-probes) | [no (3 not measured)](#the-probes) |
| WikiOxide | [partly, 1 of 2 (1 not measured)](#the-probes) | [no (10 not measured)](#the-probes) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/model.rs#L370-L386) | [no (3 not measured)](#the-probes) |
| wikitext&#8203;2html | [no (1 not measured)](#the-probes) | [no (10 not measured)](#the-probes) | [no (1 not measured)](#the-probes) | [no (3 not measured)](#the-probes) |
| scatter-wikitext-expand | [partly, 1 of 3 (1 in part)](#expansion-languages) | [no (1 not measured)](#expansion-languages) | unknown | [no](#expansion-text) |

- **wikiapi**, variants of a script: its tree has the parts between `-{` and `}-`; to change a page to another script it asks the wiki.
- **WikiOxide**, variants of a script: it counts footnotes and tells nothing else of tags.
- **wikiapi**, numbers, dates, plurals and cases of a language: numbers have the marks of some languages; months have English and Chinese names, and a number in other languages; plurals have two forms.
- **WikiCloth**, numbers, dates, plurals and cases of a language: `plural` with two forms, as in English.

What each feature holds:

- **a wiki's own names and messages**: `int`; probes `own-names-1`, `own-names-2`.
- **numbers, dates, plurals and cases of a language**: `bcp47`, `commaSeparatedList`, `contentlanguage`, `formatnum`, `gender`, `grammar`, `language`, `pagelanguage`, `plural`, `userlanguage`; probes `language-rules-1`, `language-rules-2`, `language-rules-3`, `language-rules-4`, `language-rules-5`. We found no official tests that a page can ask, so these are our own cases.
- **variants of a script**: `<langconvert>`; probes `variants-1`.
- **writing from right to left**: `bidi`, `dir`, `directionmark`; probes `right-to-left-1`.

</details>

<a name="group-families-of-wikis"></a>

<details>
<summary><b>Families of wikis</b></summary>

| Parser | Wikisource | Wikivoyage | Commons | Wiktionary |
| --- | --- | --- | --- | --- |
| **Classic** | [says yes](https://www.mediawiki.org/w/index.php?oldid=8757164) | [yes (4 not measured)](#other) | [says yes](https://www.mediawiki.org/w/index.php?oldid=8719946) | not measured yet |
| **Parsoid** | unknown | unknown | unknown | not measured yet |
| mediawiki4s | [no (1 not measured)](#tags) | [partly, 4 of 8](#dates-and-times) | [no](#the-page-and-its-revision) | not measured yet |
| XOWA | [yes, by its source](https://github.com/gnosygnu/xowa/blob/v4.6.15.2101/400_xowa/src/gplx/xowa/xtns/proofreadPage/Pp_pages_nde.java) | [partly, by its source](https://github.com/gnosygnu/xowa/blob/v4.6.15.2101/400_xowa/src/gplx/xowa/xtns/pagebanners/Pgbnr_func.java) | unknown | not measured yet |
| wikitext&#8203;processor | unknown | unknown | unknown | not measured yet |
| wikiparser-java | unknown | unknown | unknown | not measured yet |
| Bliki | unknown | unknown | unknown | not measured yet |
| Sweble | unknown | unknown | unknown | not measured yet |
| wikiparser-node | unknown | unknown | unknown | not measured yet |
| wikiapi | unknown | unknown | unknown | not measured yet |
| mwlib | unknown | unknown | unknown | not measured yet |
| react-wikitext | unknown | unknown | unknown | not measured yet |
| WikiExtractor | unknown | unknown | unknown | not measured yet |
| wikitext&#8203;html | unknown | unknown | unknown | not measured yet |
| WikiCloth | unknown | unknown | unknown | not measured yet |
| rWikiText | unknown | unknown | unknown | not measured yet |
| wtf_wikipedia | unknown | unknown | unknown | not measured yet |
| WikiOxide | unknown | unknown | unknown | not measured yet |
| wikitext&#8203;2html | unknown | unknown | unknown | not measured yet |
| scatter-wikitext-expand | unknown | unknown | unknown | not measured yet |

- **Only mediawiki4s was run** for: Wikisource; Commons.
- **Wiktionary** has no names of its own.
- **XOWA**, Wikivoyage: banners and listings; `<maplink>` and `<mapframe>` give nothing.
- **Classic**, Commons: by the extension Translate.

What each feature holds:

- **Wikisource**: `expectwithoutscans`, `<pagelist>`, `<pagequality>`, `<pages>`.
- **Wikivoyage**: `assessment`, `calendar`, `dd2dms`, `deg2dd`, `geoLink`, `insider`, `isin`, `PAGEBANNER`.
- **Commons**: `<languages>`, `translatablepage`, `translation`. Its pages in several languages (the extension Translate). Its pictures, galleries and messages are features of their own.

</details>

<a name="group-where-the-data-comes-from"></a>

<details>
<summary><b>Where the data comes from</b></summary>

| Parser | without a network | a dump | a live wiki | an API like MediaWiki's |
| --- | --- | --- | --- | --- |
| **Classic** | [yes](#the-probes) | [says yes](https://www.mediawiki.org/w/index.php?oldid=7886990) | [says yes](https://www.mediawiki.org/w/index.php?oldid=8352182) | [says yes](https://github.com/wikimedia/mediawiki/blob/1.47.1/includes/Api/i18n/en.json#L440) |
| **Parsoid** | [yes](#the-probes) | unknown | unknown | [says yes](https://github.com/wikimedia/mediawiki/blob/1.47.1/includes/Api/i18n/en.json#L438) |
| mediawiki4s | [yes](#the-probes) | [partly, by its source](../dumps/pages/src/main/scala/ua/org/wikimedia/mediawiki4s/dumps/pages/PageDumps.scala) | [says yes](../wikitext/api/DECISIONS.md#a-live-wiki-as-the-source-livewiki) | [says yes](../wikitext/api/README.md#answering-as-the-api) |
| XOWA | [yes](#the-probes) | [says yes](https://github.com/gnosygnu/xowa/blob/v4.6.15.2101/README.md) | unknown | unknown |
| wikitext&#8203;processor | [yes](#the-probes) | [says yes](https://github.com/tatuylonen/wikitextprocessor/blob/76598f8b5db371f2b7c87d438dc20924c3118717/README.md?plain=1#L3-L11) | unknown | unknown |
| wikiparser-java | [yes](#the-probes) | [says partly](https://github.com/javalc6/wikiparser-java/blob/feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c/README.md?plain=1#L14-L20) | [says no](https://github.com/javalc6/wikiparser-java/blob/feddeabc7fe53f4a23c040525c1cd3ad0fd4db2c/README.md?plain=1#L26-L29) | unknown |
| Bliki | [yes](#the-probes) | [yes, by its source](https://github.com/axkr/info.bliki.wikipedia_parser/blob/05f830e4b157980b04141e83686ad27d1b3c4f55/bliki-core/src/main/java/info/bliki/wiki/dump/WikiXMLParser.java#L23-L31) | [yes, by its source](https://github.com/axkr/info.bliki.wikipedia_parser/blob/05f830e4b157980b04141e83686ad27d1b3c4f55/bliki-core/src/main/java/info/bliki/api/User.java#L96-L105) | unknown |
| Sweble | [yes](#the-probes) | [says yes](https://github.com/rzo1/sweble-wikitext/blob/cb59f1523d39d2659846266fd9294453ceb5cab2/README.md?plain=1#L114-L125) | unknown | unknown |
| wikiparser-node | [yes](#the-probes) | [says partly](https://github.com/bhsd-harry/wikiparser-node/blob/ce444d15e4f5cceabeff56a307f6865ba1709298/README.md?plain=1#L216-L219) | [no, by its source](https://github.com/bhsd-harry/wikiparser-node/blob/ce444d15e4f5cceabeff56a307f6865ba1709298/render/expand.ts#L50-L99) | unknown |
| wikiapi | [yes](#the-probes) | [yes, by its source](https://github.com/kanasimi/CeJS/blob/4adfeab094b93359cd60b0193218b21ab64f006d/application/net/wiki/page.js#L3520-L3570) | [says yes](https://github.com/kanasimi/wikiapi/blob/55a77333f77845248e82b8623b1bf5485d00094c/README.md?plain=1#L18-L23) | unknown |
| mwlib | [yes](#the-probes) | [no, by its source](https://github.com/pediapress/mwlib/blob/29a0ff2e1d2a70afd49df645e3204717b22e49d7/src/mwlib/parser/dumpparser.py#L9) | [says yes](https://github.com/pediapress/mwlib/blob/29a0ff2e1d2a70afd49df645e3204717b22e49d7/docs/commands.rst?plain=1#L18-L38) | unknown |
| react-wikitext | [yes](#the-probes) | [says no](https://github.com/BearBin1215/react-wikitext/blob/fd397a9d7090323939ba4942186e066a50d6cfb3/website/docs/en/guide/templates.mdx?plain=1#L12) | [says no](https://github.com/BearBin1215/react-wikitext/blob/fd397a9d7090323939ba4942186e066a50d6cfb3/website/docs/en/guide/templates.mdx?plain=1#L12) | unknown |
| WikiExtractor | [yes](#the-probes) | [yes, by its source](https://github.com/WikiExtractor/wikiextractor/blob/eeaae048eaa3057c9cd5dfb992eb42104a7a5174/wikiextractor/WikiExtractor.py#L415) | [no, by its source](https://github.com/WikiExtractor/wikiextractor/blob/eeaae048eaa3057c9cd5dfb992eb42104a7a5174/wikiextractor/WikiExtractor.py#L415) | unknown |
| wikitext&#8203;html | [yes](#the-probes) | [no, by its source](https://github.com/TrueBrain/wikitexthtml/blob/f6621beea1c41ace59064b46b043a321ff41f422/wikitexthtml/prototype.py#L21-L31) | [no, by its source](https://github.com/TrueBrain/wikitexthtml/blob/f6621beea1c41ace59064b46b043a321ff41f422/wikitexthtml/prototype.py#L21-L31) | unknown |
| WikiCloth | [yes](#the-probes) | [says no](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/README#L54) | [says no](https://github.com/nricciar/wikicloth/blob/5073e2073b4af5da2a2740799d35524f127cb613/README#L54) | unknown |
| rWikiText | [yes](#the-probes) | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/wiki_data.rs#L14-L30) | [no, by its source](https://github.com/librewiki/rWikiText/blob/06475c9ca04383be5e2ffb3e017a25f48784ff95/src/wiki_data.rs#L14-L30) | unknown |
| wtf_wikipedia | [yes](#the-probes) | [says no](https://github.com/spencermountain/wtf_wikipedia/blob/9fc66628dbe546890310571750fe77c7815b3d79/README.md?plain=1#L165-L167) | [yes, by its source](https://github.com/spencermountain/wtf_wikipedia/blob/9fc66628dbe546890310571750fe77c7815b3d79/src/API/_fetch/index.ts#L1-L13) | unknown |
| WikiOxide | [yes](#the-probes) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/source.rs#L25-L32) | [no, by its source](https://github.com/Newmcpe/WikiOxide/blob/6eb002d36721383b35d9251b43e430d195e71d93/crates/wikioxide/src/source.rs#L25-L32) | unknown |
| wikitext&#8203;2html | [yes](#the-probes) | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/index.ts#L42-L45) | [no, by its source](https://github.com/LesBoys43/wikitext2html/blob/c5439839663fa908e6e90e7ee856449b271160c4/src/index.ts#L42-L45) | unknown |
| scatter-wikitext-expand | [yes](#the-probes) | [says no](https://github.com/scatterbase/triplespace/blob/bcba2e614df7ac3c656db954ab6262d7eb10206e/crates/scatter-wikitext-expand/README.md?plain=1#L6-L8) | [says no](https://github.com/scatterbase/triplespace/blob/bcba2e614df7ac3c656db954ab6262d7eb10206e/crates/scatter-wikitext-expand/README.md?plain=1#L6-L8) | unknown |
| wikitext&#8203;parser | [yes](#the-probes) | [no, by its source](https://github.com/5j9/wikitextparser/blob/49fa452e802ca995b4df3e7869021413af26a12f/wikitextparser/_wikitext.py#L221-L242) | [no, by its source](https://github.com/5j9/wikitextparser/blob/49fa452e802ca995b4df3e7869021413af26a12f/wikitextparser/_wikitext.py#L221-L242) | unknown |
| mwparserfromhell | [yes](#the-probes) | [no, by its source](https://github.com/earwig/mwparserfromhell/blob/be5ea8be9e56bf0b034e2003af49f3b6896ef9b3/src/mwparserfromhell/utils.py#L36-L79) | [no, by its source](https://github.com/earwig/mwparserfromhell/blob/be5ea8be9e56bf0b034e2003af49f3b6896ef9b3/src/mwparserfromhell/utils.py#L36-L79) | unknown |
| MwParserFromScratch | [yes](#the-probes) | [says no](https://github.com/CXuesong/MwParserFromScratch/blob/43d4b979c0e3bbac2024dfd7fdd2767eac449164/README.md?plain=1#L137-L139) | [says no](https://github.com/CXuesong/MwParserFromScratch/blob/43d4b979c0e3bbac2024dfd7fdd2767eac449164/README.md?plain=1#L137-L139) | unknown |

- **Classic**, a dump: imported into MediaWiki's database first.
- **mediawiki4s**, a dump: a module beside the renderer reads the texts; nothing in the repository joins the two yet.
- **wikiparser-java**, a dump: its own program, made for Wiktionary, takes articles, templates and modules out of a dump, but no article whose title has a digit or a comma, for example, or is longer than 127 characters.
- **wikiparser-node**, a dump: by the separate package lint-wiki-dumps, which looks for errors in pages.
- **wikiapi**, a dump: `CeL.wiki.read_dump` reads the pages of an unpacked XML file.
- **mwlib**, a dump: its reader of dumps knows an old form of them only (`export-0.3`).
- **react-wikitext**, a dump: a program gives it the pages, from where it likes.
- **wikitexthtml**, a dump: a program gives it the pages, from where it likes.
- **WikiCloth**, a dump: a program gives it the pages, from where it likes.
- **rWikiText**, a dump: a program gives it the pages, from where it likes.
- **wtf_wikipedia**, a dump: another package of its authors reads them.
- **WikiOxide**, a dump: a program gives it the pages, from where it likes.
- **wikitext2html**, a dump: it reads the text that a program gives it.
- **scatter-wikitext-expand**, a dump: a program gives it the pages, from where it likes.
- **wikitextparser**, a dump: it reads the text that a program gives it.
- **mwparserfromhell**, a dump: it reads the text or the file that a program gives it, as wikitext.
- **MwParserFromScratch**, a dump: a program gives it the text; another library of its author reads wikis.
- **Classic**, a live wiki: templates of another wiki, switched off unless a wiki wants it.
- **wikiparser-java**, a live wiki: a program gives it the pages.
- **wikiparser-node**, a live wiki: templates come from the program or from a folder; it can fetch the settings of a wiki, not its pages.
- **react-wikitext**, a live wiki: a program gives it the pages, from where it likes.
- **WikiExtractor**, a live wiki: it reads dumps.
- **wikitexthtml**, a live wiki: a program gives it the pages, from where it likes.
- **WikiCloth**, a live wiki: a program gives it the pages, from where it likes.
- **rWikiText**, a live wiki: a program gives it the pages, from where it likes.
- **WikiOxide**, a live wiki: a program gives it the pages, from where it likes.
- **wikitext2html**, a live wiki: it reads the text that a program gives it.
- **scatter-wikitext-expand**, a live wiki: a program gives it the pages, from where it likes.
- **wikitextparser**, a live wiki: it reads the text that a program gives it.
- **mwparserfromhell**, a live wiki: it reads the text or the file that a program gives it.
- **MwParserFromScratch**, a live wiki: a program gives it the text; another library of its author reads wikis.

What each feature holds:

- **without a network**: Every parser was run without one, so any right answer that it gave in a run is enough.

</details>

### The official tests

Lua's authors and MediaWiki's developers wrote these tests, for their own programs. We took them as they are, each at one commit, and ask every parser the same pages: those that MediaWiki 1.47 passes in our container, and no others.

| Parser | [Lua 5.1](https://www.lua.org/tests/) | [Scribunto](https://github.com/wikimedia/mediawiki-extensions-Scribunto/tree/dd9f03d3c410917c1c43b79efa830d8a4eb5135c/tests/phpunit/Engines/LuaCommon) | [Wikibase](https://github.com/wikimedia/mediawiki-extensions-Wikibase/tree/551f71f0ea5a44eb83663fe24cb13761ca9db330/client/tests/phpunit/integration/includes/DataAccess/Scribunto) | [ParserFunctions](https://github.com/wikimedia/mediawiki-extensions-ParserFunctions/tree/4564102029dd6a58d3cd3f4e036cde83ddced40b/tests/parser) |
| --- | --- | --- | --- | --- |
| *Features* | the language | Scribunto's libraries | items in modules | conditions and calculation, text functions, dates |
| *How many* | 12 | 923 | 208 | 43 |
| *Left out* | 1 | 19 | 0 | 0 |
| mediawiki4s | 75 %, 9 of 12 | 95 %, 876 of 923 | 97 %, 202 of 208 | 86 %, 37 of 43 |
| XOWA | 50 %, 6 of 12 | 71 %, 653 of 923 | 60 %, 124 of 208 | 53 %, 23 of 43 |
| wikitext&#8203;processor | 83 %, 10 of 12 | 36 %, 335 of 923 | 21 %, 44 of 208 | 58 %, 25 of 43 |
| wikiparser-java | 42 %, 5 of 12 | 69 %, 637 of 923 | 3 %, 7 of 208 | 37 %, 16 of 43 |
| Bliki | 33 %, 4 of 12 | 68 %, 625 of 923 | 1 %, 3 of 208 | 44 %, 19 of 43 |
| Sweble | runs no Lua | runs no Lua | runs no Lua | 70 %, 30 of 43 |
| wikiparser-node | runs no Lua | runs no Lua | runs no Lua | 53 %, 23 of 43 |
| wikiapi | runs no Lua | runs no Lua | runs no Lua | 42 %, 18 of 43 |
| mwlib | runs no Lua | runs no Lua | runs no Lua | 40 %, 17 of 43 |
| react-wikitext | runs no Lua | runs no Lua | runs no Lua | 30 %, 13 of 43 |
| WikiExtractor | 0 %, 0 of 12 | 0 %, 0 of 923 | 0 %, 0 of 208 | 19 %, 8 of 43 |
| wikitext&#8203;html | runs no Lua | runs no Lua | runs no Lua | 16 %, 7 of 43 |
| scatter-wikitext-expand | runs no Lua | runs no Lua | runs no Lua | 0 %, 0 of 43 |

**The order of the parsers**, here and in every table but that of [parsers that read or change wikitext](#parsers-that-read-or-change-wikitext), goes by each one's plain mean of its percentages in these 4 suites, the highest first. A suite that a parser cannot run counts 0. Every suite weighs the same, whatever its size: Lua 5.1's 12 tests weigh as much as Scribunto's 923. Not asked, and so with 0: rWikiText, WikiCloth, WikiOxide, wikitext2html, wikrs, wtf_wikipedia, which give no expanded text to compare.

<details>
<summary>Scribunto's tests by library</summary>

| Library | How many | mediawiki4s | XOWA | wikitext&#8203;processor | wikiparser-java | Bliki | WikiExtractor |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `mw.uri` | 280, 30 % of all | over 99 %, 279 | 97 %, 271 | 3 %, 8 | 99 %, 277 | 99 %, 277 | not loaded |
| `mw.ustring` | 186, 20 % of all | 100 %, 186 | 83 %, 155 | 91 %, 169 | 86 %, 160 | 86 %, 160 | not loaded |
| `mw.text` | 108, 12 % of all | 100 %, 108 | 57 %, 62 | 42 %, 45 | 44 %, 48 | 43 %, 46 | not loaded |
| the frame, `require` and the rest | 71, 8 % of all | 92 %, 65 | 39 %, 28 | 46 %, 33 | 42 %, 30 | 39 %, 28 | not loaded |
| `mw.title` | 69, 7 % of all | 90 %, 62 | 57 %, 39 | not loaded | 36 %, 25 | 25 %, 17 | not loaded |
| `mw.html` | 63, 7 % of all | 100 %, 63 | 63 %, 40 | 51 %, 32 | 63 %, 40 | 63 %, 40 | not loaded |
| `mw.language` | 57, 6 % of all | 96 %, 55 | 26 %, 15 | 14 %, 8 | 16 %, 9 | 16 %, 9 | not loaded |
| `libraryUtil` | 43, 5 % of all | 100 %, 43 | 40 %, 17 | 53 %, 23 | 40 %, 17 | 40 %, 17 | not loaded |
| `mw.site` | 29, 3 % of all | not loaded | 59 %, 17 | 41 %, 12 | 86 %, 25 | 86 %, 25 | not loaded |
| `mw.message` | 9, 1 % of all | 78 %, 7 | 67 %, 6 | 56 %, 5 | 67 %, 6 | 67 %, 6 | not loaded |
| `mw.hash` | 6, 1 % of all | 100 %, 6 | 50 %, 3 | 0 %, 0 | not loaded | not loaded | not loaded |
| `mw.svg` | 2, under 1 % of all | 100 %, 2 | 0 %, 0 | 0 %, 0 | 0 %, 0 | 0 %, 0 | not loaded |

</details>

- **mediawiki4s was built with these tests at hand**, and mended where it failed them. Whether another parser's authors used them is not known. So its share says more of that work than of pages that nobody has tried.
- A test counts when its whole answer is right. Lua's own tests are few and long: one mistake fails a whole file.
- **runs no Lua**: such a parser was not asked further; its cell is "no". **not loaded**: files of tests of which nothing ran, since something that they need as they begin is lacking; all their tests count as not passed. mediawiki4s: `SiteLibrary`; wikitextprocessor: `TitleLibrary`, `WikibaseEntityLibrary`; wikiparser-java: `HashLibrary`, `WikibaseEntityLibrary`; Bliki: `HashLibrary`, `WikibaseEntityLibrary`; WikiExtractor: `Common`, `HashLibrary`, `HtmlLibrary`, `LanguageLibrary`, `LibraryUtil`, `MessageLibrary`, `SiteLibrary`, `SvgLibrary`, `TextLibrary`, `TitleLibrary`, `UriLibrary`, `UstringLibrary`, `WikibaseLibrary`, `WikibaseEntityLibrary`, `WikibaseLibraryNoLinkedEntity`, `WikibaseLibraryInProcessEntityCache`, `WikibaseLibraryNoArbitraryAccess`, `WikibaseStats`.
- The tests ask for some things that Wikimedia's wikis have switched off, such as `setfenv` in modules and `{{#len:}}`.
- Lines of Lua's files that no wiki could run are [cut](../parser-features/official/lua-cuts.tsv), for all parsers alike.
- [How they are run](../parser-features/README.md#the-official-tests).

<details>
<summary>Tests that are left out, and files that are not run</summary>

- **Left out**, for all parsers, since MediaWiki does not pass them here:
  - Lua 5.1, `errors`: every test of the file needs `loadstring`, which no wiki has.
  - Scribunto, `Common` 8-11: they need a function that only the PHP of Scribunto's tests can hand to a module.
  - Scribunto, `Common` 33-44: `table.move` is not in LuaSandbox 4.1.4, which this MediaWiki runs.
  - Scribunto, `TextLibrary` 37: a page that is only expanded keeps its `<nowiki>`, where a page that is shown does not.
  - Scribunto, `TitleLibrary` 40-41: they need protected pages, which the PHP of Scribunto's tests makes up.
- **Not run**, for all parsers:
  - Lua 5.1, `all.lua`: it only runs the other files.
  - Lua 5.1, `api.lua`: it asks for a library in C that only a Lua built for these tests has, and ends without it.
  - Lua 5.1, `attrib.lua`: it tests `require` with files that it writes.
  - Lua 5.1, `big.lua`: it makes its strings with `loadstring`, which no wiki has.
  - Lua 5.1, `checktable.lua`: it has no test, but a help for the library in C.
  - Lua 5.1, `code.lua`: it asks for a library in C that only a Lua built for these tests has, and ends without it.
  - Lua 5.1, `db.lua`: it tests the library `debug`, of which a wiki has `traceback` alone.
  - Lua 5.1, `files.lua`: it tests the library `io`, which no wiki has.
  - Lua 5.1, `gc.lua`: it tests `collectgarbage`, which no wiki has.
  - Lua 5.1, `main.lua`: it tests the program `lua` and its options.
  - Lua 5.1, `verybig.lua`: it writes a program into a file and reads it with `dofile`.
  - Scribunto, `UstringLibraryNormalizationTests.lua`: it reads a file of Unicode that MediaWiki's developers leave out too, unless somebody puts it there.
  - What the suites test in PHP, which no page can ask.

</details>

**XOWA with its own Lua 5.1.** XOWA has a second engine for modules, which its user can choose in its settings: a program of Lua 5.1 that comes with it. All other tables are of Luaj, which it uses if nothing is chosen. Here everything was asked once more with the program. It waits for the program by the clock, so the clock was not held at the time of the cases, but went on from there. It is worse with tables of Commons (`mw.ext.data`): nearly all of them end in an error, since it cannot hand such a table to the program.

|  | XOWA as it comes, with Luaj | XOWA with its own Lua 5.1 |
| --- | --- | --- |
| Lua 5.1 | 50 %, 6 of 12 | 92 %, 11 of 12 |
| Scribunto | 71 %, 653 of 923 | 80 %, 736 of 923 |
| Wikibase | 60 %, 124 of 208 | 78 %, 163 of 208 |
| ParserFunctions | 53 %, 23 of 43 | 53 %, 23 of 43 |
| Our cases of Lua modules | 45 % | 43 % |
| Our cases of modules and Wikidata | 27 % | 29 % |

## How it was measured

- **The names** are those that 33 wikis told of themselves on 2026-12-29, with MediaWiki 1.48.0-wmf.9.
- **The judge** is MediaWiki 1.47.1 in a container without network, set up by [wikitext-truth.sh](../scripts/wikitext-truth.sh). It is older than the wikis' own, so a name may do something newer there.
- **MediaWiki has two parsers**, and each has its column. **Classic** is the judge: mediawiki4s makes its HTML, and the API's `parse` gives it on Wikimedia's wikis unless asked otherwise. **Parsoid** is the default for pages since 1.47, and what [most readers of Wikimedia's wikis](https://www.mediawiki.org/wiki/Parsoid/Parser_Unification/Updates) get. Its page of each made-up case is compared with the classic one, in the same wiki. mediawiki4s is not compared with Parsoid's.
- **Its extensions:** CategoryTree, Cite, cldr 4.17.0, ImageMap, InputBox 0.3.0, JsonConfig 1.2.0, Math, ParserFunctions 1.6.1, Poem, Scribunto, SyntaxHighlight 2.0, TemplateData 0.2.0, TemplateStyles 1.0. They are those of MediaWiki's image but for three, each at a commit of its branch REL1_47: cldr `a9b93c495`, JsonConfig `b75e25042`, Scribunto `dd9f03d3c`. The image has an older Scribunto, and no cldr and no JsonConfig.
- **Of Wikidata** (`property`, `statements`, `wbreponame`, the library `mw.wikibase`) the judge is the same MediaWiki with [Wikibase](../scripts/wikibase-source.sh) of the branch REL1_47 and made-up items, asked for the pages of our tests alone. mediawiki4s has these names when a caller gives it a source of items (`mediawiki4s-wikitext-wikidata`).
- **Its settings** are MediaWiki's defaults for a Ukrainian wiki, and for footnotes those of Cite itself: a list may stand in columns, and no note gives only a part of another. Most Wikipedias have both the other way round. Six groups of notes (`lower-alpha` and its like) have labels of their own. Some of the saved pages have a list as Wikipedias show it; none of the made-up cases has.

### The pages of our tests

The tests of mediawiki4s have 8986 pages with MediaWiki's answers. One counts for a name when it and the templates that it calls use this name and no other: 5593 do. The 3393 others use several names or none. How many of these differ from MediaWiki's: 3, of which 2 silently ([listed](#silent-differences)).

A made-up case is right when every character of the answer is MediaWiki's. The saved pages are compared as our tests do it, where some things may differ:

- in an expanded text, what `#tag` makes, where MediaWiki leaves a mark: only that it is the same tag at the same place;
- such marks that a page shows as text, or has in a sort key: they are left out;
- the number in the id of a Lua error's notice;
- the tracking categories for errors of footnotes and styles, for missing files, for sizes of pictures with letters too many and for links of RFC, PMID and ISBN: mediawiki4s does not tell them.

## Where MediaWiki's two parsers differ

**same**: the same elements with the same attributes, and the same text. **same text** *n/m*: in n of m cases only the elements or attributes are others. **differs** *n/m*: in n of m cases the text is. Left out are spaces and what Parsoid writes for editors and scripts (`data-mw`, `typeof`, `about`, `rel`, its own ids, sections and `<meta>`), and an address counts by the page that it leads to. So "same" does not mean that a script for the one HTML works with the other. The cases are about names: the parsers differ more in [syntax](https://www.mediawiki.org/wiki/Parsoid/Parser_Unification/Known_Issues), which this page does not have yet.

| Name | Parsoid | Cases | Why |
| --- | --- | --- | --- |
| `categorytree` | same text 1/3 | `tag-categorytree-2` | An empty paragraph where the classic page has nothing. |
| `imagemap` | same text 3/3 | `tag-imagemap-1`, `tag-imagemap-2`, `tag-imagemap-3` | Another name of the map, `shape` written out, and an error in a `<span>`. |
| `indicator` | same text 1/3 | `tag-indicator-2` | An error has its language and direction with it. |
| `ref` | differs 1/4 | `both-tag-ref-2`, `both-tag-ref-1`, `both-tag-ref-3`, `both-tag-ref-4` | Other classes. The ways back from a note that is used twice are `↑ 1,0 1,1` in the classic page and `1 2` in Parsoid's. |
| `references` | same text 3/3 | `both-tag-references-1`, `both-tag-references-2`, `both-tag-references-3` | A `<div>` around the list, and other classes. |
| `defaultsort` | differs 1/3 | `both-call-defaultsort-2` | The second `DEFAULTSORT` of a page is an error in the classic parser alone ([T386731](https://phabricator.wikimedia.org/T386731)). |
| `revisionsize` | differs 3/5 | `call-revisionsize-1`, `call-revisionsize-2`, `call-revisionsize-3` | The page of a case is not saved: Parsoid then says 0, the classic parser the size of the text. Nothing is known of a saved page. |
| `server` | differs 1/5 | `call-server-3`, `call-server-2` | Parsoid makes the address a link also between letters and beside a bar. |
| `toc` | same text 1/3 | `both-switch-toc-3` | The place of the contents box ends a paragraph in the classic page alone. |

## Silent differences

| Name | State | Cases | Why |
| --- | --- | --- | --- |
| `indicator` | partly 102/104, **silent** | `text-31`, `text-32` | MediaWiki leaves marks of its own around a heading in an indicator, and in the place of a contents box, which nobody sees. mediawiki4s finishes the heading and leaves no mark. |
| `maplink` | partly 255/275, **silent** | `counter-29` | An error in the data of a map stands without the list of what is wrong, which MediaWiki takes from its library of JSON schemas; that is told. In `counter-29` MediaWiki puts the last link of the page in the place of one in a title, which mediawiki4s does not. |
| `basepagename` | partly 10/11, **silent** | `call-basepagename-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and mediawiki4s does as they do. |
| `basepagenamee` | partly 8/9, **silent** | `call-basepagenamee-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and mediawiki4s does as they do. |
| `fullpagename` | partly 15/16, **silent** | `call-fullpagename-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and mediawiki4s does as they do. |
| `fullpagenamee` | partly 10/11, **silent** | `call-fullpagenamee-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and mediawiki4s does as they do. |
| `invoke` | partly 1092/1110, **silent** | `table-of-commons-88`, `table-of-commons-89` | Two pages read a table of Commons with comments in its JSON, which Commons does not keep when a table is saved: no wiki can have such a page. |
| `pagename` | partly 22/23, **silent** | `call-pagename-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and mediawiki4s does as they do. |
| `pagenamee` | partly 11/12, **silent** | `call-pagenamee-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and mediawiki4s does as they do. |
| `rootpagename` | partly 7/8, **silent** | `call-rootpagename-2` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and mediawiki4s does as they do. |
| `rootpagenamee` | partly 8/9, **silent** | `call-rootpagenamee-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and mediawiki4s does as they do. |
| `subjectpagename` | partly 10/11, **silent** | `call-subjectpagename-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and mediawiki4s does as they do. |
| `subjectpagenamee` | partly 8/9, **silent** | `call-subjectpagenamee-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and mediawiki4s does as they do. |
| `subpagename` | partly 12/13, **silent** | `call-subpagename-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and mediawiki4s does as they do. |
| `subpagenamee` | partly 9/10, **silent** | `call-subpagenamee-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and mediawiki4s does as they do. |
| `talkpagename` | partly 10/11, **silent** | `call-talkpagename-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and mediawiki4s does as they do. |
| `talkpagenamee` | partly 8/9, **silent** | `call-talkpagenamee-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and mediawiki4s does as they do. |
| `mw.wikibase` | partly 551/553, **silent** | `plain wrong snak-6`, `rich wrong snak-6` | A statement whose own datatype is not that of its property: mediawiki4s believes the statement, Wikibase asks the property. |

None by language.

Pages of our tests that use several names or none:

| Page | Of | Why |
| --- | --- | --- |
| `mark-4` | modules | MediaWiki numbers the marks of a page with modules from 1, which only a page that cuts a mark shows. |
| `text-34` | indicators | – |

## Gaps

Every name that is not a "yes" for mediawiki4s, and the libraries of Lua that it lacks, the most used first: by the largest share of pages on any wiki.

How much the names are used is counted over whole dumps, of the run 20261201: every page of a wiki's content namespaces that is no redirect. Counted are 30 of 30 wikis.

A page uses a name when its own text has it, or the text of a template or module that it transcludes, which the wiki's table `templatelinks` tells. **A share can be too high**: a template may never reach the branch in which the name stands. So it is with `source` on arwiki and `syntaxhighlight` on jawiktionary, which stand in helpers for finding faults of two modules that many pages take: none of 200 and of 2,000 random pages shows the tag. **It can be too low**: a template or a module may put a name together. Of a module's text only the names count that it calls by a plain string (`callParserFunction`, `extensionTag`, `preprocess`), and the libraries of extensions (`mw.wikibase`); a switch in the text that it returns does not. Nor does a name inside a tag that holds no wikitext for mediawiki4s (`<gallery>`).

On a Wikisource the works, authors and other content pages are counted and not the scanned pages, nor the pages that list them (`Index:`); a work uses what the scans have that it shows.

What a page transcludes but the files of pages do not have adds nothing: templates that were deleted or never written, and modules that a page only looked for. The most such links are on enwiktionary 4,822,177, zhwiktionary 671,089, frwikisource 161,445, enwiki 161,204, kawiki 102,636.

Each share stands with its number of pages and its wiki, and it is the largest of any wiki of the project. Shares are never added up.

MediaWiki keeps for each page whether some of the names took effect there (the table `page_props`). Its number of pages → the one counted here, on ten wikis:

| Wiki | `notoc` | `defaultsort` | `noeditsection` | `disambiguation` | `displaytitle` |
| --- | --- | --- | --- | --- | --- |
| arwikisource | 2,135 → 1,213 | 941 → 32 | 89,632 → 89,632 | – | – |
| bnwikisource | 58 → 58 | 1,631 → 3,146 | 58 → 58 | 671 → 671 | – |
| crhwiki | 2 → 2 | 869 → 869 | 2 → 2 | 56 → 56 | 1 → 2 |
| enwikivoyage | 1,016 → 1,016 | 134 → 134 | 3 → 3 | 2,268 → 2,268 | 9 → 9 |
| hewikisource | 32,981 → 33,969 | 82 → 83 | 86,681 → 86,682 | 172 → 172 | 6,211 → 6,209 |
| jawiktionary | – | 227,912 → 228,338 | 747 → 747 | – | 55,796 → 351,195 |
| kawiki | 116 → 116 | 32,243 → 32,256 | 2 → 2 | 5,735 → 5,735 | 14,293 → 14,294 |
| plwiktionary | 37 → 37 | – | 5 → 5 | – | – |
| thwiki | 1,422 → 1,434 | 10,139 → 20,517 | 3 → 2 | 5,066 → 5,113 | 19,014 → 19,817 |
| ukwiktionary | 19 → 19 | 619 → 619 | 2 → 2 | – | 1 → 1 |

So for a switch the count is near the truth, and for a function in a template it may be several times too high (`displaytitle` on jawiktionary). Too low is arwikisource: one module there returns the switch and the key of 922 author pages.

### Lacking or not measured

| Name | Kind | Wikipedias | Wiktionaries | Wikisources | Wikivoyage | Used on | State | What it tells |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `pages` | tag | – | – | 95% (533,506, frwikisource) | – | 7 | no, says so | `NoTag:pages` |
| `pagesincategory` | function or variable | 31% (452,287, ukwiki) | 0.3% (20,788, frwiktionary) | 11% (2,475, bnwikisource) | 92% (32,333, enwikivoyage) | 22 | no | `NoFunction:pagesincategory` |
| `source` | tag | 85% (1,137,919, arwiki) | 0.2% (18,073, enwiktionary) | 0.1% (102, arwikisource) | – | 9 | no | `NoTag:source` |
| `templatedata` | tag | 71% (292,538, hewiki) | – | <0.1% (251, hewikisource) | – | 14 | no | `NoTag:templatedata` |
| `section` | tag | 0.5% (37,156, enwiki) | <0.1% (526, enwiktionary) | 63% (355,147, frwikisource) | – | 23 | no, says so | `NoTag:section` |
| `קטע` | tag | <0.1% (3, hewiki) | – | 62% (171,641, hewikisource) | – | 2 | no, says so | `NoTag:קטע` |
| `lst` | function or variable | 1.6% (117,428, enwiki) | <0.1% (6, jawiktionary) | 50% (138,628, hewikisource) | – | 20 | no, says so | `NoFunction:lst` |
| `phonos` | tag | 1.2% (38,449, dewiki) | 39% (329,400, plwiktionary) | – | <0.1% (1, enwikivoyage) | 14 | no, says so | `NoTag:phonos` |
| `syntaxhighlight` | tag | 0.7% (1,269, thwiki) | 34% (177,236, jawiktionary) | <0.1% (21, enwikisource) | – | 21 | no | `NoTag:syntaxhighlight` |
| `isbn` | function or variable | <0.1% (1, ukwiki) | 24% (200,453, plwiktionary) | – | – | 4 | no | `NoFunction:isbn` |
| `graph` | tag | 5.8% (1,731, crhwiki) | – | – | – | 14 | no, says so | `NoTag:graph` |
| `timeline` | tag | 4.9% (70,394, ukwiki) | <0.1% (13, plwiktionary) | <0.1% (1, hewikisource) | – | 19 | no, says so | `TimelineNotSeen` |
| `score` | tag | 3.8% (51,169, arwiki) | <0.1% (66, jawiktionary) | 0.8% (4,262, frwikisource) | – | 25 | no, says so | `NoTag:score` |
| `inputbox` | tag | <0.1% (889, enwiki) | <0.1% (2,435, frwiktionary) | 3.0% (691, bnwikisource) | <0.1% (5, enwikivoyage) | 23 | no | `NoTag:inputbox` |
| `expectwithoutscans` | switch | – | – | 2.8% (8,831, dewikisource) | – | 4 | not measured | – |
| `categorytree` | function or variable | 0.4% (5,491, ukwiki) | 2.5% (13,113, jawiktionary) | <0.1% (27, ukwikisource) | – | 8 | no | `NoFunction:categorytree` |
| `lstx` | function or variable | <0.1% (4, fawiki) | – | 1.4% (3,955, hewikisource) | – | 6 | no, says so | `NoFunction:lstx` |
| `mw.ext.FlaggedRevs` | Lua library | 0.9% (13,932, jawiki) | – | – | – | 7 | no, says so | `NoLuaLibrary:mw.ext.FlaggedRevs` |
| `mw.ext.TitleBlacklist` | Lua library | 0.9% (13,932, jawiki) | – | – | – | 8 | no, says so | `NoLuaLibrary:mw.ext.TitleBlacklist` |
| `pageid` | function or variable | 0.8% (24,124, dewiki) | – | 0.6% (2,482, ukwikisource) | – | 6 | no | `NoFunction:pageid`, `NoVariable:pageid` |
| `dir` | function or variable | – | – | 0.6% (570, arwikisource) | – | 1 | no | `NoFunction:dir` |
| `categorytree` | tag | 0.1% (1,258, fawiki) | <0.1% (2, frwiktionary) | 0.5% (1,491, hewikisource) | <0.1% (24, enwikivoyage) | 17 | no | `NoTag:categorytree` |
| `hiero` | tag | 0.5% (864, thwiki) | <0.1% (90, jawiktionary) | <0.1% (38, enwikisource) | – | 23 | no, says so | `NoTag:hiero` |
| `pagelanguage` | function or variable | 0.4% (1,819, hewiki) | – | – | – | 3 | no | `NoVariable:pagelanguage` |
| `expectedUnconnectedPage` | switch | 0.2% (2,765, jawiki) | – | – | – | 5 | not measured | – |
| `lsth` | function or variable | 0.1% (8,554, enwiki) | 0.2% (16,851, enwiktionary) | <0.1% (118, hewikisource) | <0.1% (2, enwikivoyage) | 18 | no, says so | `NoFunction:lsth` |
| `chart` | function or variable | 0.1% (4,232, dewiki) | – | <0.1% (104, dewikisource) | – | 13 | no, says so | `NoFunction:chart` |
| `abschnitt` | tag | – | – | 0.1% (334, dewikisource) | – | 1 | no, says so | `NoTag:abschnitt` |
| `pendingchangelevel` | function or variable | <0.1% (60, hiwiki) | – | – | – | 2 | no, says so | `NoVariable:pendingchangelevel` |
| `nomediaviewercarousel` | switch | <0.1% (2,156, enwiki) | – | – | – | 3 | not measured | – |
| `interwikilink` | function or variable | <0.1% (839, dewiki) | – | – | – | 2 | no | `NoFunction:interwikilink` |
| `userlanguage` | function or variable | <0.1% (600, dewiki) | – | – | – | 1 | no | `NoVariable:userlanguage` |
| `mw.ext.proofreadPage` | Lua library | – | – | <0.1% (80, enwikisource) | – | 3 | no, says so | `NoLuaLibrary:mw.ext.proofreadPage` |
| `interlanguagelink` | function or variable | <0.1% (752, enwiki) | – | – | – | 4 | no | `NoFunction:interlanguagelink` |
| `notalk` | switch | – | <0.1% (2, ukwiktionary) | – | – | 1 | not measured | – |
| `special` | function or variable | <0.1% (8, zhwiki) | <0.1% (65, enwiktionary) | – | – | 2 | no | `NoFunction:special` |
| `currentversion` | function or variable | <0.1% (1, bnwiki) | – | – | – | 3 | no | `NoVariable:currentversion` |
| `uic` | function or variable | <0.1% (1, hewiki) | – | – | – | 2 | no, says so | `NoFunction:uic` |
| `dynamicpagelist` | tag | – | – | <0.1% (1, enwikisource) | – | 1 | no, says so | `NoTag:dynamicpagelist` |
| `directionmark` | function or variable | <0.1% (1, jawiki) | – | – | – | 1 | no | `NoVariable:directionmark` |
| `archivedtalk` | switch | – | – | – | – | – | not measured | – |
| `article-guidance` | tag | – | – | – | – | – | no, says so | `NoTag:article-guidance` |
| `babel` | function or variable | – | – | – | – | – | no, says so | `NoFunction:babel` |
| `bcp47` | function or variable | – | – | – | – | – | no | `NoFunction:bcp47` |
| `bidi` | function or variable | – | – | – | – | – | no | `NoFunction:bidi` |
| `calendar` | function or variable | – | – | – | – | – | no, says so | `NoFunction:calendar` |
| `cascadingsources` | function or variable | – | – | – | – | – | no | `NoFunction:cascadingsources`, `NoVariable:cascadingsources` |
| `categorysort` | function or variable | – | – | – | – | – | no | `NoFunction:categorysort` |
| `charinsert` | tag | – | – | – | – | – | no, says so | `NoTag:charinsert` |
| `commaSeparatedList` | function or variable | – | – | – | – | – | no, says so | `NoFunction:commaSeparatedList` |
| `contentmodel` | function or variable | – | – | – | – | – | no | `NoFunction:contentmodel` |
| `dd2dms` | function or variable | – | – | – | – | – | no, says so | `NoFunction:dd2dms` |
| `deg2dd` | function or variable | – | – | – | – | – | no, says so | `NoFunction:deg2dd` |
| `formal` | function or variable | – | – | – | – | – | no | `NoFunction:formal` |
| `geoLink` | function or variable | – | – | – | – | – | no, says so | `NoFunction:geoLink` |
| `langconvert` | tag | – | – | – | – | – | no | `NoTag:langconvert` |
| `languages` | tag | – | – | – | – | – | no, says so | `NoTag:languages` |
| `lqtpagelimit` | function or variable | – | – | – | – | – | no, says so | `NoFunction:lqtpagelimit` |
| `mentor` | function or variable | – | – | – | – | – | no, says so | `NoFunction:mentor` |
| `noglobal` | switch | – | – | – | – | – | not measured | – |
| `numberofwikis` | function or variable | – | – | – | – | – | no, says so | `NoVariable:numberofwikis` |
| `page-collection` | tag | – | – | – | – | – | no, says so | `NoTag:page-collection` |
| `pagelist` | tag | – | – | – | – | – | no, says so | `NoTag:pagelist` |
| `pagequality` | tag | – | – | – | – | – | no, says so | `NoTag:pagequality` |
| `quiz` | tag | – | – | – | – | – | no, says so | `NoTag:quiz` |
| `rss` | tag | – | – | – | – | – | no, says so | `NoTag:rss` |
| `speciale` | function or variable | – | – | – | – | – | no | `NoFunction:speciale` |
| `stylepath` | function or variable | – | – | – | – | – | no | `NoVariable:stylepath` |
| `target` | function or variable | – | – | – | – | – | no, says so | `NoFunction:target` |
| `translatablepage` | function or variable | – | – | – | – | – | no, says so | `NoVariable:translatablepage` |
| `translation` | function or variable | – | – | – | – | – | no, says so | `NoFunction:translation` |
| `useliquidthreads` | function or variable | – | – | – | – | – | no, says so | `NoFunction:useliquidthreads` |
| `wbreponame` | function or variable | – | – | – | – | – | not measured | – |

### Right in part

| Name | Kind | Wikipedias | Wiktionaries | Wikisources | Wikivoyage | Used on | State | What it tells |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `invoke` | function or variable | >99.9% (1,341,134, arwiki) | 100% (10,486,259, enwiktionary) | 100% (23,378, bnwikisource) | >99.9% (34,970, enwikivoyage) | 30 | partly 1092/1110, **silent** | `MessageNotKnown:x{{C}}`, `MessageNotKnown:zz-nothing`, `NoLanguage:en`, `NoLuaFunction:mw.language:formatDuration`, `NoLuaFunction:mw.title.new(id)`, `SpecialPage:Нема` |
| `pagename` | function or variable | >99.9% (711,668, srwiki) | >99.9% (1,277,125, dewiktionary) | 91% (363,701, ukwikisource) | 94% (32,795, enwikivoyage) | 30 | partly 22/23, **silent** | – |
| `int` | function or variable | 90% (1,201,733, arwiki) | >99.9% (846,716, plwiktionary) | 95% (88,763, arwikisource) | 83% (28,952, enwikivoyage) | 27 | partly 36/37 | `MessageNotKnown:немає_такого` |
| `mw.wikibase` | Lua library | 99.4% (7,231,437, enwiki) | >99.9% (1,276,778, dewiktionary) | 99.9% (703,657, enwikisource) | >99.9% (34,970, enwikivoyage) | 30 | partly 551/553, **silent** | – |
| `fullpagenamee` | function or variable | 38% (552,843, ukwiki) | 13% (942,102, frwiktionary) | <0.1% (20, hewikisource) | >99.9% (34,967, enwikivoyage) | 23 | partly 10/11, **silent** | – |
| `indicator` | tag | 71% (21,356, crhwiki) | <0.1% (4, plwiktionary) | 66% (15,333, bnwikisource) | >99.9% (34,967, enwikivoyage) | 22 | partly 102/104, **silent** | – |
| `subpagename` | function or variable | 78% (1,045,380, arwiki) | 18% (1,303,538, frwiktionary) | 99.8% (23,321, bnwikisource) | 67% (23,375, enwikivoyage) | 27 | partly 12/13, **silent** | – |
| `basepagename` | function or variable | 54% (381,451, srwiki) | 0.5% (36,479, frwiktionary) | 90% (357,453, ukwikisource) | 2.1% (733, enwikivoyage) | 27 | partly 10/11, **silent** | – |
| `maplink` | tag | 72% (2,296,619, dewiki) | – | 30% (94,820, dewikisource) | 84% (29,551, enwikivoyage) | 15 | partly 255/275, **silent** | `MapErrors`, `MessageNotKnown:kartographer-coord-lat-pos-lon-pos` |
| `fullpagename` | function or variable | 82% (1,095,847, arwiki) | 14% (175,874, dewiktionary) | 69% (487,090, enwikisource) | <0.1% (8, enwikivoyage) | 30 | partly 15/16, **silent** | – |
| `time` | function or variable | 68% (1,037,697, jawiki) | 1.8% (9,302, jawiktionary) | 13% (3,070, bnwikisource) | 2.9% (1,013, enwikivoyage) | 28 | partly 86/96 | `NoFunction:time` |
| `filepath` | function or variable | 39% (276,722, trwiki) | – | – | – | 14 | partly 196/207 | `NoFile:Book.pdf`, `NoFile:Empty.jpg`, `NoFile:Звук.ogg` |
| `rootpagename` | function or variable | 22% (710,906, dewiki) | <0.1% (2,418, frwiktionary) | 35% (138,552, ukwikisource) | – | 21 | partly 7/8, **silent** | – |
| `pagenamee` | function or variable | 29% (924,764, dewiki) | 0.3% (22,749, frwiktionary) | <0.1% (1, arwikisource) | – | 20 | partly 11/12, **silent** | – |
| `mapframe` | tag | 23% (163,816, trwiki) | <0.1% (377, enwiktionary) | 11% (2,475, bnwikisource) | 0.2% (53, enwikivoyage) | 21 | partly 473/484 | `MapErrors`, `MessageNotKnown:kartographer-static-mapframe-alt` |
| `talkpagename` | function or variable | 17% (30,516, hiwiki) | <0.1% (241, jawiktionary) | 0.9% (6,306, enwikisource) | – | 27 | partly 10/11, **silent** | – |
| `subjectpagenamee` | function or variable | <0.1% (212, enwiki) | – | 9.8% (30,763, dewikisource) | – | 5 | partly 8/9, **silent** | – |
| `subjectpagename` | function or variable | 5.7% (182,016, dewiki) | – | – | – | 14 | partly 10/11, **silent** | – |
| `revisionuser` | function or variable | 0.2% (308, bnwiki) | <0.1% (7, enwiktionary) | 0.1% (668, frwikisource) | – | 14 | partly 4/5 | `NoVariable:revisionuser` |
| `gender` | function or variable | <0.1% (966, ukwiki) | – | – | – | 5 | partly 40/72 | `NoFunction:gender` |
| `basepagenamee` | function or variable | <0.1% (289, jawiki) | – | – | – | 9 | partly 8/9, **silent** | – |
| `rootpagenamee` | function or variable | <0.1% (24, hiwiki) | – | – | – | 6 | partly 8/9, **silent** | – |
| `numberofarticles` | function or variable | <0.1% (142, fawiki) | <0.1% (2, ukwiktionary) | <0.1% (3, arwikisource) | <0.1% (1, enwikivoyage) | 21 | partly 13/16 | `NoVariable:numberofarticles` |
| `talkpagenamee` | function or variable | <0.1% (457, enwiki) | – | – | – | 6 | partly 8/9, **silent** | – |
| `subpagenamee` | function or variable | <0.1% (9, bnwiki) | – | – | – | 10 | partly 9/10, **silent** | – |

### The most used gaps of each wiki

Of what is lacking or not measured, the names that most pages of the wiki use.

| Wiki | Pages | Gaps |
| --- | --- | --- |
| ukwiki | 1,444,946 | `pagesincategory` 31%, `timeline` 4.9%, `categorytree` 0.4%, `syntaxhighlight` <0.1%, `lsth` <0.1% |
| enwiki | 7,272,048 | `lst` 1.6%, `pagesincategory` 1.4%, `timeline` 1.1%, `syntaxhighlight` 0.6%, `phonos` 0.5% |
| dewiki | 3,168,425 | `phonos` 1.2%, `pageid` 0.8%, `timeline` 0.4%, `lst` 0.4%, `syntaxhighlight` 0.1% |
| hewiki | 409,911 | `templatedata` 71%, `phonos` 0.4%, `pagelanguage` 0.4%, `timeline` 0.2%, `chart` 0.1% |
| arwiki | 1,341,135 | `source` 85%, `score` 3.8%, `timeline` 0.3%, `section` 0.1%, `hiero` <0.1% |
| fawiki | 1,116,964 | `timeline` 1.8%, `mw.ext.FlaggedRevs` 0.3%, `mw.ext.TitleBlacklist` 0.3%, `phonos` 0.1%, `section` 0.1% |
| jawiki | 1,530,470 | `mw.ext.FlaggedRevs` 0.9%, `mw.ext.TitleBlacklist` 0.9%, `timeline` 0.2%, `expectedUnconnectedPage` 0.2%, `section` 0.1% |
| zhwiki | 1,568,493 | `lst` 1.2%, `phonos` 0.9%, `timeline` 0.3%, `syntaxhighlight` 0.2%, `section` <0.1% |
| hiwiki | 176,320 | `syntaxhighlight` 0.4%, `templatedata` 0.4%, `phonos` 0.1%, `timeline` 0.1%, `mw.ext.FlaggedRevs` <0.1% |
| bnwiki | 193,381 | `phonos` 0.8%, `section` 0.2%, `lsth` 0.1%, `timeline` <0.1%, `syntaxhighlight` <0.1% |
| thwiki | 190,447 | `phonos` 0.8%, `syntaxhighlight` 0.7%, `lst` 0.5%, `mw.ext.FlaggedRevs` 0.5%, `mw.ext.TitleBlacklist` 0.5% |
| srwiki | 711,758 | `timeline` 2.4%, `section` 0.1%, `source` <0.1%, `phonos` <0.1%, `hiero` <0.1% |
| trwiki | 711,859 | `section` 0.2%, `timeline` 0.2%, `lst` 0.1%, `phonos` <0.1%, `syntaxhighlight` <0.1% |
| kawiki | 202,490 | `hiero` 0.2%, `lsth` <0.1%, `timeline` <0.1%, `source` <0.1%, `syntaxhighlight` <0.1% |
| crhwiki | 29,977 | `graph` 5.8%, `timeline` <0.1%, `inputbox` <0.1%, `score` <0.1% |
| ukwiktionary | 63,593 | `syntaxhighlight` <0.1%, `inputbox` <0.1%, `notalk` <0.1% |
| plwiktionary | 846,750 | `phonos` 39%, `isbn` 24%, `inputbox` <0.1%, `pagesincategory` <0.1%, `timeline` <0.1% |
| jawiktionary | 514,585 | `syntaxhighlight` 34%, `categorytree` 2.5%, `hiero` <0.1%, `score` <0.1%, `inputbox` <0.1% |
| dewiktionary | 1,277,130 | `isbn` 14%, `hiero` <0.1% |
| zhwiktionary | 2,949,176 | `syntaxhighlight` 13%, `categorytree` <0.1%, `hiero` <0.1%, `score` <0.1% |
| frwiktionary | 7,062,584 | `pagesincategory` 0.3%, `inputbox` <0.1%, `hiero` <0.1%, `score` <0.1%, `categorytree` <0.1% |
| enwiktionary | 10,486,259 | `syntaxhighlight` 4.5%, `source` 0.2%, `lsth` 0.2%, `categorytree` 0.2%, `pagesincategory` <0.1% |
| ukwikisource | 397,513 | `pages` 35%, `section` 34%, `pageid` 0.6%, `lst` 0.5%, `expectwithoutscans` 0.3% |
| arwikisource | 93,375 | `pages` 11%, `section` 9.6%, `dir` 0.6%, `source` 0.1%, `mw.ext.proofreadPage` <0.1% |
| bnwikisource | 23,378 | `pages` 87%, `section` 45%, `pagesincategory` 11%, `inputbox` 3.0%, `pageid` 0.2% |
| hewikisource | 277,841 | `קטע` 62%, `lst` 50%, `lstx` 1.4%, `pages` 1.1%, `categorytree` 0.5% |
| dewikisource | 312,742 | `lst` 33%, `section` 30%, `expectwithoutscans` 2.8%, `pages` 0.4%, `abschnitt` 0.1% |
| frwikisource | 561,665 | `pages` 95%, `section` 63%, `score` 0.8%, `lst` 0.7%, `inputbox` 0.6% |
| enwikisource | 704,429 | `pages` 68%, `section` 45%, `expectwithoutscans` 1.1%, `lst` 0.7%, `score` 0.3% |
| enwikivoyage | 34,980 | `pagesincategory` 92%, `categorytree` <0.1%, `inputbox` <0.1%, `lsth` <0.1%, `phonos` <0.1% |

### Why these wikis

Each wiki was chosen for a reason, written before its count. It earns its place by a name that is **noticeable there alone** (on at least 1% of its pages and 100 of them, and on under 0.1% of any other wiki's that is still in), by one that is **much higher there** (among its 50 most used and among the 100 most used of no other still in), or by its language, when MediaWiki answers the case that stands for the reason as in no other language here. The wikis are tried one at a time, the largest first, each against those still in: of two that show the same the smaller stays. So a redundant wiki is one whose names the others show as well, not one that nobody needs, and a name may be on redundant wikis too ("also").

By this rule 13 of 30 are redundant and can be left out of the next count.

| Wiki | Why it was chosen | Noticeable there alone | Much higher there |  |
| --- | --- | --- | --- | --- |
| ukwiki | our own tools work there | – | – | stays: our own tools work there |
| enwiki | scale | `shortdesc` | `shortdesc` | stays, by use |
| dewiki | scale | `expectunusedtemplate`, `timefl` | – | stays, by use |
| hewiki | right to left | – | – | **redundant** |
| arwiki | right to left | `fullurle` | – | stays, by use |
| fawiki | right to left, with digits of its own | – | – | stays, by language |
| jawiki | no spaces between words | – | – | **redundant** by use; no case tests its reason yet |
| zhwiki | no spaces between words; conversion between scripts, with many variants | – | – | stays, by language |
| hiwiki | combining letters | – | – | **redundant** by use; no case tests its reason yet |
| bnwiki | digits of its own | – | – | stays, by language |
| thwiki | no spaces between words | – | – | **redundant** by use; no case tests its reason yet |
| srwiki | conversion between Cyrillic and Latin | – | – | stays, by language |
| trwiki | dotted and dotless i | – | – | **redundant** |
| kawiki | capital letters that no title begins with | – | – | **redundant** |
| crhwiki | the owner's wish: the letters of Turkish, and conversion between Cyrillic and Latin, on a very small wiki | `graph` | – | stays, by use and language |
| ukwiktionary | our own tools work there | – | `mw.ext.TemplateStyles`, `notalk` | stays: our own tools work there |
| plwiktionary | much Lua | `isbn` (also dewiktionary) | `isbn` | stays, by use |
| jawiktionary | much Lua | – | – | **redundant** |
| dewiktionary | much Lua | – | – | **redundant** |
| zhwiktionary | much Lua | – | – | **redundant** |
| frwiktionary | much Lua | – | – | **redundant** |
| enwiktionary | much Lua | – | – | **redundant** |
| ukwikisource | our own tools work there | – | – | stays: our own tools work there |
| arwikisource | scanned pages, and texts transcluded from them | – | `dir`, `mw.ext.proofreadPage` | stays, by use |
| bnwikisource | scanned pages, and texts transcluded from them | `rel2abs` (also frwikisource) | – | stays, by use |
| hewikisource | scanned pages, and texts transcluded from them | `קטע`, `lstx` | `קטע`, `grammar` | stays, by use |
| dewikisource | scanned pages, and texts transcluded from them | `revisionyear` (also jawiki), `revisionday2`, `revisionmonth` (also frwikisource, jawiki), `currenttime`, `subjectpagenamee` | `revisionday2`, `currenttime`, `subjectpagenamee` | stays, by use |
| frwikisource | scanned pages, and texts transcluded from them | – | – | **redundant** |
| enwikisource | scanned pages, and texts transcluded from them | – | – | **redundant** |
| enwikivoyage | maps and listings | `isin`, `assessment`, `related` | `isin`, `assessment`, `related`, `insider` | stays, by use |

113 of 229 names are used noticeably on no wiki that is counted: `abschnitt`, `article-guidance`, `categorytree`, `ce`, `charinsert`, `chem`, `dynamicpagelist`, `hiero`, `langconvert`, `languages`, `page-collection`, `pagelist`, `pagequality`, `quiz`, `rss`, `PAGEBANNER`, `articlepath`, `babel`, `basepagenamee`, `bcp47`, `bidi`, `calendar`, `canonicalurle`, `cascadingsources`, `categorysort`, `chart`, `commaSeparatedList`, `contentmodel`, `currentdayname`, `currentdow`, `currenthour`, `currentmonth1`, `currentmonthabbrev`, `currentmonthnamegen`, `currentversion`, `currentweek`, `dd2dms`, `deg2dd`, `dir`, `directionmark`, `formal`, `gender`, `geoLink`, `grammar`, `insider`, `interlanguagelink`, `interwikilink`, `localdayname`, `localdow`, `localhour`, `localmonth1`, `localmonthabbrev`, `localmonthname`, `localmonthnamegen`, `localtime`, `localtimestamp`, `localurle`, `localweek`, `lqtpagelimit`, `lsth`, `mentor`, `noexternallanglinks`, `nse`, `numberingroup`, `numberofactiveusers`, `numberofadmins`, `numberofarticles`, `numberofedits`, `numberoffiles`, `numberofpages`, `numberofusers`, `numberofwikis`, `pageid`, `pagelanguage`, `pendingchangelevel`, `protectionexpiry`, `revisionday`, `revisionmonth1`, `revisiontimestamp`, `revisionuser`, `rootpagenamee`, `scriptpath`, `sitename`, `special`, `speciale`, `stylepath`, `subjectspacee`, `subpagenamee`, `talkpagenamee`, `talkspacee`, `target`, `timef`, `translatablepage`, `translation`, `uic`, `useliquidthreads`, `userlanguage`, `wbreponame`, `archivedtalk`, `expectedUnconnectedPage`, `expectunusedcategory`, `forcetoc`, `hiddencat`, `index`, `newsectionlink`, `nocontentconvert`, `nogallery`, `noglobal`, `noindex`, `nomediaviewercarousel`, `nonewsectionlink`, `notalk`, `staticredirect`.

## By language

The same cases on wikis of several content languages, with MediaWiki's defaults, which a wiki may have changed. In Serbian, Chinese and Crimean Tatar MediaWiki converts pages between scripts (`-{…}-`), which mediawiki4s does not: it tells the problem `ScriptConversion`. Only the cases in `uk` and `en` count for the states above (`uk/…`, `en/…`).

| Name | en | uk | ar | bn | crh | de | fa | fr | he | hi | ja | ka | pl | sr | th | tr | zh |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `formatnum` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `plural` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `time` | 6/11 | 6/11 | 6/11 | 6/11 | 6/11 | 6/11 | 6/11 | 6/11 | 6/11 | 6/11 | 6/11 | 6/11 | 6/11 | 6/11 | 6/11 | 6/11 | 6/11 |
| `currentmonthname` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `currentdayname` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `currentyear` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `currenttime` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `directionmark` | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `dir` | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `padleft` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `numberofarticles` | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `grammar` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `ucfirst` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `lcfirst` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `uc` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `lc` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `pagename` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `fullpagename` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `pagenamee` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `fullpagenamee` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `basepagename` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `rootpagename` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `subpagename` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `subjectpagename` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `talkpagename` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `localurl` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `ns` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `int` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `language` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `sitename` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `langconvert` | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `ref` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `nocontentconvert` | yes | yes | yes | yes | 2/4 | yes | yes | yes | yes | yes | yes | yes | yes | 2/4 | yes | yes | 2/4 |
| `notitleconvert` | yes | yes | yes | yes | no | yes | yes | yes | yes | yes | yes | yes | yes | no | yes | yes | no |

## Other parsers

What the parsers but MediaWiki's make of the cases above whose answer is an expanded text: functions, variables, modules of Lua and items of Wikidata. Tags and switches are not here: MediaWiki leaves them in an expanded text, so a parser that did nothing would be right. First the sums in percent, then the [tables by name](#how-to-read-the-tables-by-name). Nothing is said of speed.

**These cases were written for mediawiki4s, whose authors change it until they pass.** So its row says how far that work is, and little about pages in general; the others met the cases here for the first time, so theirs are not what they would have with such work. Compare the others with each other rather than with it.

**MediaWiki, classic** is the judge, so it has 100 % by definition. **Parsoid** was not asked these cases. *n % of m pages* is measured with others: m made-up pages of [its own comparison](#where-mediawikis-two-parsers-differ) have a name of the area, and n % of them the text of the classic parser. *By design* was not measured: Parsoid gives a page's templates to MediaWiki's own preprocessor, which is the judge here, unless a developer's option says otherwise.

### Cases right, by area

Of the cases of an area, how many a parser has right to the character. Left out are cases that a parser may have right without the name: those in which MediaWiki does not run the name, those in which a call at most gives nothing, 0 or a word like `nil`, or stays as it is written, and those whose answer is the same with the call taken out or left. An area counts what we chose to ask, a rare function as much as a common one.

On the Ukrainian wiki:

| Parser | Text | Addresses and links | Titles and namespaces | Languages | The page and its revision | Dates and times | The wiki | Conditions and calculation | Lua modules | Modules and Wikidata |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| *Cases* | 120 | 69 | 162 | 387 | 29 | 151 | 30 | 75 | 724 | 571 |
| **MediaWiki, classic** | 100 % | 100 % | 100 % | 100 % | 100 % | 100 % | 100 % | 100 % | 100 % | 100 % |
| **Parsoid** | 100 % of 59 pages | 99 % of 78 pages | 100 % of 168 pages | 100 % of 46 pages | 94 % of 65 pages | 100 % of 129 pages | 100 % of 35 pages | 100 % of 19 pages | by design | 100 % of 3 pages |
| mediawiki4s (this repository) | 89 % | 90 % | 91 % | 91 % | 83 % | 97 % | 90 % | 100 % | 98 % | over 99 % |
| XOWA 4.6.15.2101 | 58 % | 32 % | 63 % | 49 % | 31 % | 75 % | 83 % | 57 % | 38 % | 22 % |
| wikitext&#8203;processor 76598f8 | 55 % | 20 % | 31 % | 30 % | 7 % | 19 % | 0 % | 45 % | 20 % | 10 % |
| wikiparser-java 1.0.9-feddeab | 52 % | 12 % | 49 % | 14 % | 17 % | 34 % | 0 % | 45 % | 17 % | 0 % |
| Bliki 05f830e | 42 % | 1 % | 52 % | 24 % | 17 % | 38 % | 0 % | 44 % | 14 % | 0 % |
| Sweble 4.1.0 | 73 % | 57 % | 74 % | 43 % | 7 % | 64 % | 13 % | 67 % | 0 % | 0 % |
| wikiparser-node 2.4.0 | 69 % | 14 % | 60 % | 20 % | 10 % | 46 % | 0 % | 60 % | 0 % | 0 % |
| wikiapi 1.20.0-55a7733 | 57 % | 3 % | 43 % | 15 % | 0 % | 7 % | 7 % | 37 % | 0 % | 0 % |
| mwlib 0.19.0 | 48 % | 6 % | 35 % | 12 % | 7 % | 11 % | 0 % | 43 % | 0 % | 0 % |
| react-wikitext 0.12.0 | 53 % | 0 % | 0 % | 0 % | 0 % | 0 % | 0 % | 48 % | 0 % | 0 % |
| WikiExtractor 3.1.0-eeaae04 | 39 % | 0 % | 6 % | 13 % | 7 % | 12 % | 0 % | 24 % | 0 % | 0 % |
| wikitext&#8203;html 1.3.1 | 35 % | 0 % | 4 % | 0 % | 0 % | 1 % | 0 % | 35 % | 0 % | 0 % |
| scatter-wikitext-expand 0.2.0 | 0 % | 0 % | 0 % | 1 % | 0 % | 0 % | 0 % | 0 % | 0 % | 0 % |

On the English wiki:

| Parser | Text | Titles and namespaces | Languages | Dates and times |
| --- | --- | --- | --- | --- |
| *Cases* | 41 | 17 | 352 | 57 |
| **MediaWiki, classic** | 100 % | 100 % | 100 % | 100 % |
| **Parsoid** | 100 % of 59 pages | 100 % of 168 pages | 100 % of 46 pages | 100 % of 129 pages |
| mediawiki4s (this repository) | 100 % | 100 % | 94 % | 91 % |
| XOWA 4.6.15.2101 | 83 % | 100 % | 53 % | 54 % |
| wikitext&#8203;processor 76598f8 | 95 % | 41 % | 40 % | 60 % |
| wikiparser-java 1.0.9-feddeab | 95 % | 41 % | 27 % | 16 % |
| Bliki 05f830e | 95 % | 47 % | 31 % | 18 % |
| Sweble 4.1.0 | 95 % | 100 % | 86 % | 79 % |
| wikiparser-node 2.4.0 | 93 % | 47 % | 28 % | 7 % |
| wikiapi 1.20.0-55a7733 | 95 % | 47 % | 27 % | 11 % |
| mwlib 0.19.0 | 95 % | 47 % | 17 % | 7 % |
| react-wikitext 0.12.0 | 93 % | 0 % | 0 % | 0 % |
| WikiExtractor 3.1.0-eeaae04 | 95 % | 29 % | 20 % | 5 % |
| wikitext&#8203;html 1.3.1 | 93 % | 29 % | 0 % | 2 % |
| scatter-wikitext-expand 0.2.0 | 0 % | 0 % | under 1 % | 0 % |

Without a column, since they have fewer than 10 cases: on the Ukrainian wiki Other (2); on the English wiki Addresses and links (3), The wiki (1), Conditions and calculation (2).

### Functions and variables, by how many pages use them

The same share by name, where a name counts by how many pages of a wiki use it, their templates included ([how that is counted](#gaps)). Each cell has the mean of a project's wikis, and in brackets the lowest and the highest. It is no share of pages that come out right: a page needs all of its names, and real pages seldom ask for the edges that our cases do. Modules (`#invoke`) are left out. *Covered* is how much of all uses the names with enough cases make, on the wiki with the least.

By the cases of the Ukrainian wiki:

| Parser | Wikipedias | Wikisources | Wiktionaries | Wikivoyage |
| --- | --- | --- | --- | --- |
| *Wikis* | 15 | 7 | 7 | 1 |
| *Covered* | 74 % | 65 % | 53 % | 71 % |
| **MediaWiki, classic** | 100 % | 100 % | 100 % | 100 % |
| **Parsoid** | by design | by design | by design | by design |
| mediawiki4s (this repository) | 98 % (97 to 99 %) | 97 % (88 to 99 %) | 98 % (94 to over 99 %) | 98 % |
| XOWA 4.6.15.2101 | 64 % (60 to 68 %) | 62 % (56 to 65 %) | 64 % (52 to 69 %) | 63 % |
| wikitext&#8203;processor 76598f8 | 51 % (46 to 55 %) | 51 % (44 to 56 %) | 52 % (44 to 64 %) | 46 % |
| wikiparser-java 1.0.9-feddeab | 48 % (45 to 53 %) | 47 % (42 to 55 %) | 50 % (38 to 61 %) | 37 % |
| Bliki 05f830e | 48 % (42 to 52 %) | 41 % (23 to 49 %) | 47 % (33 to 60 %) | 40 % |
| Sweble 4.1.0 | 68 % (65 to 72 %) | 67 % (47 to 75 %) | 68 % (55 to 76 %) | 64 % |
| wikiparser-node 2.4.0 | 66 % (61 to 70 %) | 69 % (63 to 76 %) | 70 % (57 to 77 %) | 62 % |
| wikiapi 1.20.0-55a7733 | 44 % (39 to 47 %) | 36 % (18 to 45 %) | 41 % (22 to 57 %) | 30 % |
| mwlib 0.19.0 | 44 % (39 to 48 %) | 43 % (22 to 52 %) | 50 % (38 to 62 %) | 35 % |
| react-wikitext 0.12.0 | 31 % (28 to 37 %) | 34 % (21 to 42 %) | 35 % (29 to 46 %) | 27 % |
| WikiExtractor 3.1.0-eeaae04 | 22 % (19 to 25 %) | 21 % (8 to 32 %) | 28 % (16 to 35 %) | 13 % |
| wikitext&#8203;html 1.3.1 | 21 % (18 to 24 %) | 22 % (10 to 31 %) | 27 % (18 to 38 %) | 13 % |
| scatter-wikitext-expand 0.2.0 | 2 % (under 1 to 4 %) | 5 % (0 to 30 %) | 2 % (0 to 7 %) | 3 % |

By the cases of the English wiki there is no such table: the names with enough of its cases make as little as 1 % of all uses. The table by area has these cases.

### Pages that need Lua

The share of pages, on the wiki with the lowest and on that with the highest, that call a module, mostly through a template. A parser that runs none cannot give such a page whole. The share may be too high, since a template may not reach the call on every page. A dash: the parser runs modules, which does not mean that it runs all of them.

| Parser | Wikipedias | Wikisources | Wiktionaries | Wikivoyage |
| --- | --- | --- | --- | --- |
| *Wikis* | 15 | 7 | 7 | 1 |
| **MediaWiki, classic** | – | – | – | – |
| **Parsoid** | – | – | – | – |
| mediawiki4s (this repository) | – | – | – | – |
| XOWA 4.6.15.2101 | – | – | – | – |
| wikitext&#8203;processor 76598f8 | – | – | – | – |
| wikiparser-java 1.0.9-feddeab | – | – | – | – |
| Bliki 05f830e | – | – | – | – |
| Sweble 4.1.0 | 88 to over 99 % | 65 to 100 % | 79 to 100 % | over 99 % |
| wikiparser-node 2.4.0 | 88 to over 99 % | 65 to 100 % | 79 to 100 % | over 99 % |
| wikiapi 1.20.0-55a7733 | 88 to over 99 % | 65 to 100 % | 79 to 100 % | over 99 % |
| mwlib 0.19.0 | 88 to over 99 % | 65 to 100 % | 79 to 100 % | over 99 % |
| react-wikitext 0.12.0 | 88 to over 99 % | 65 to 100 % | 79 to 100 % | over 99 % |
| WikiExtractor 3.1.0-eeaae04 | 88 to over 99 % | 65 to 100 % | 79 to 100 % | over 99 % |
| wikitext&#8203;html 1.3.1 | 88 to over 99 % | 65 to 100 % | 79 to 100 % | over 99 % |
| scatter-wikitext-expand 0.2.0 | 88 to over 99 % | 65 to 100 % | 79 to 100 % | over 99 % |

### How to read the tables by name

**Read it with care.** Many of the 3,298 cases ask about edges that a page seldom has. The judge is MediaWiki, and an answer is right only when every character is the same, so a parser that is right for its own purpose may have a "partly" or a "no".

**Most cases, 2,808, are on a wiki in Ukrainian**, the others on one in English. A parser that knows only the English rules or names is wrong there, and may well serve an English wiki. A name with enough cases on both has a row for each (`uk`, `en`).

The wiki of most cases is small and new. It has no articles by its own count and most pages are asked as not saved yet, so for some numbers of the wiki and facts of a revision the right answer is 0 or nothing. A parser that always says so is right there without having the name: such a cell is marked **tells nothing**.

The cases that ask for the numbers of a wiki (`NUMBEROFARTICLES`) have a wiki with made-up ones, but for one in each language. They were told to all that have a place for them: mediawiki4s, wikiapi and XOWA. The others have none, which is their lack: [the notes on each](#what-the-parsers-were-told) tell what they do. scatter-wikitext-expand has no variables at all. In nine cases more (`REVISIONUSER`, `PROTECTIONLEVEL` and others of that kind, asked of another page) only mediawiki4s was told of the last revision or the protection of that page: no other has a place for it.

mediawiki4s is run by a program of this repository, each other parser in a container without network, all with the clock at the time at which MediaWiki answered, and all get the pages, templates and modules of a case. [How they are asked](../parser-features/parsers/README.md), with each adapter. An answer that is wrong through our adapter is our mistake: please tell us.

- **partly** *n/m*: n of m cases are right. A case in which MediaWiki leaves the call (a control) counts only when the parser does something else, so m may be other for another parser;
- **tells nothing**: a parser without the name may give every right answer of the cell too. It is empty, 0 or such a word as `nil`, `true` or `false`, or has a broken call that stays as it is written, or MediaWiki gives the same with the call taken out or left as it is written: `{{Eq|1{{=}}2}}` is `q` whatever `{{=}}` gives. When others are wrong, the cell is a "no", and says how many were right so;
- **no**: none is right; **no, says so**: none is, and the parser itself tells that it lacks the name. wikitextprocessor, wikiparser-node and wikitexthtml tell it by an error, Bliki, Sweble and mwlib by their lists of names (mwlib by its log too), scatter-wikitext-expand by its count of the calls that it left, mediawiki4s by a `Problem`: one that is in a list and does nothing is a "no". So a "no" of [all names](#all-names) may be a "no, says so" here;
- **failed**: the parser gave an error or ended; **slow**: no answer in 10 seconds, twice;
- **not measured**: fewer than 3 cases, or no result;
- the [first tables](#at-a-glance) leave the controls out, so a "partly" here may be a "yes" there;

Not held against any of them:

- the digits in the id of a Lua error (the texts of the errors are compared);
- how a tag made by `#tag` is written, where MediaWiki leaves a mark;
- in a control, how the call is left: as it was written, or as MediaWiki's link to a template that is not there;
- the order in which a module of a case writes what it walks over with `pairs()`, which Lua does not define. The order of a list counts.

What is not compared: the sort key that `DEFAULTSORT` sets and the title that `DISPLAYTITLE` shows, since neither is in the text. What may look worse than it is: in a case that is no control, a template that is not there has to be written as MediaWiki's link. The wiki's system messages were given to each parser that has a place for them: mediawiki4s, wikiparser-node, wikitextprocessor and scatter-wikitext-expand. Nobody was told the gender of an account.

### Expansion: Text

| Name | Wiki | Cases | mediawiki4s (this repository) | XOWA 4.6.15.2101 | wikitextprocessor 76598f8 | wikiparser-java 1.0.9-feddeab | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikiapi 1.20.0-55a7733 | mwlib 0.19.0 | react-wikitext 0.12.0 | WikiExtractor 3.1.0-eeaae04 | wikitexthtml 1.3.1 | scatter-wikitext-expand 0.2.0 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `=` | uk | 5 | yes | no, says so | partly 4/5 | partly 4/5 | no, says so | yes | yes | partly 4/5 | no, says so (1/5 right, tells nothing) | partly 4/5 | no (1/5 right, tells nothing) | no (1/4 right, tells nothing) | no, says so (1/4 right, tells nothing) |
| `bidi` | uk | 3 | no, says so | no, says so | no | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no (1/3 right, tells nothing) | no | no, says so |
| `formal` | uk | 5 | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | yes | no, says so | no, says so | no, says so | no (2/5 right, tells nothing) | no, says so | no, says so |
| `isbn` | uk | 5 | no, says so | no, says so | no | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so | no | no, says so | no, says so |
| `lcfirst` | uk | 14 | yes | partly 13/14 | partly 13/14 | yes | partly 13/14 | yes | yes | partly 13/14 | partly 13/14 | yes | partly 12/14 | partly 12/14 | no, says so |
| `lcfirst` | en | 10 | yes | partly 9/10 | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | no, says so |
| `padleft` | uk, en | 7 | yes | yes | partly 6/7 | partly 6/7 | partly 4/7 | yes | partly 5/7 | partly 6/7 | partly 6/7 | partly 4/7 | partly 6/7 | no, says so | no, says so |
| `special` | uk | 3 | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | partly 1/3 | no | no, says so | no, says so | no | no, says so | no, says so |
| `speciale` | uk | 3 | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no | no | no, says so | no, says so | no | no, says so | no, says so |
| `titleparts` | uk | 6 | yes | partly 2/6 | partly 1/6 | partly 1/6 | partly 1/6 | partly 2/6 | partly 3/6 | partly 1/6 | partly 1/6 | partly 4/6 | no | no, says so | no, says so |
| `uc` | uk | 13 | yes | partly 10/13 | partly 12/13 | yes | yes | yes | yes | partly 12/13 | partly 12/13 | yes | partly 12/13 | partly 12/13 | no, says so |
| `uc` | en | 10 | yes | partly 8/10 | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | no, says so |
| `ucfirst` | uk | 13 | yes | partly 11/13 | partly 10/13 | partly 10/13 | partly 10/13 | partly 10/13 | partly 10/13 | partly 10/13 | partly 10/13 | partly 10/13 | partly 10/13 | partly 10/13 | no, says so |
| `ucfirst` | en | 10 | yes | partly 9/10 | partly 8/10 | partly 8/10 | partly 8/10 | partly 8/10 | partly 8/10 | partly 8/10 | partly 8/10 | partly 8/10 | partly 8/10 | partly 8/10 | no, says so |
| `urlencode` | uk | 4 | yes | partly 2/4 | partly 3/4 | partly 2/4 | partly 2/4 | yes | yes | no, says so (1/4 right, tells nothing) | partly 2/4 | yes | no (1/4 right, tells nothing) | no (1/4 right, tells nothing) | no, says so |
| `lc` | uk | 17 | yes | partly 13/17 | partly 14/17 | partly 14/17 | partly 14/17 | partly 15/17 | partly 15/17 | partly 12/17 | partly 15/17 | partly 15/17 | partly 13/17 | partly 13/17 | no, says so |
| `lc` | en | 10 | yes | partly 7/10 | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | no, says so |
| `!` | uk | 3 | yes | yes | yes | yes | partly 2/3 | yes | yes | partly 2/3 | no, says so | yes | partly 2/3 | no | no, says so |
| `rel2abs` | uk | 8 | yes | partly 6/8 | partly 4/8 | no, says so | no, says so | partly 4/8 | partly 5/8 | partly 2/8 | partly 5/8 | no, says so | no | no, says so | no, says so |
| `anchorencode` | uk | 27 | yes | partly 12/27 | partly 4/27 | partly 5/27 | partly 2/27 | partly 21/27 | partly 12/27 | partly 14/27 | no (1/27 right, tells nothing) | no, says so | no (1/27 right, tells nothing) | no, says so | no, says so |
| `padright` | uk | 4 | yes | partly 3/4 | partly 3/4 | partly 1/4, 1 failed | no (1/4 right, tells nothing) | partly 2/4 | partly 2/4 | partly 1/4 | partly 1/4 | partly 2/4 | no | no | no, says so |

### Expansion: Addresses and links

| Name | Wiki | Cases | mediawiki4s (this repository) | XOWA 4.6.15.2101 | wikitextprocessor 76598f8 | wikiparser-java 1.0.9-feddeab | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikiapi 1.20.0-55a7733 | mwlib 0.19.0 | react-wikitext 0.12.0 | WikiExtractor 3.1.0-eeaae04 | wikitexthtml 1.3.1 | scatter-wikitext-expand 0.2.0 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `articlepath` | uk | 4 | yes | no | no | no, says so | no, says so | no, says so | partly 3/4 | no, says so | no, says so | no, says so | no | no | no, says so |
| `canonicalurl` | uk | 7 | yes | partly 3/7 | no, says so | no, says so | no, says so | partly 4/6 | no | no, says so | no, says so | no, says so | no | no | no, says so |
| `canonicalurle` | uk | 7 | yes | partly 3/7 | no | no, says so | no, says so | partly 4/6 | no | no, says so | no, says so | no, says so | no | no | no, says so |
| `filepath` | uk | 4 | yes | no (1/4 right, tells nothing) | no | no | no | partly 3/4 | no | no, says so | no, says so | no, says so | no (1/4 right, tells nothing) | no, says so | no, says so |
| `fullurl` | uk, en | 13 | yes | partly 3/13 | partly 4/13 | partly 2/13 | no | partly 5/12 | no | partly 2/13 | partly 1/13 | no, says so | no | no, says so | no, says so |
| `fullurle` | uk | 7 | yes | partly 3/7 | partly 4/7 | partly 2/7 | no | partly 4/6 | no | no, says so | no, says so | no, says so | no | no | no, says so |
| `interlanguagelink` | uk | 6 | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no (3/6 right, tells nothing) | no, says so | no, says so |
| `interwikilink` | uk | 5 | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `localurl` | uk, en | 11 | yes | partly 5/11 | partly 4/11 | partly 2/11 | partly 1/11 | partly 8/10 | partly 1/11 | no, says so | no | no, says so | no | no, says so | no, says so |
| `localurle` | uk | 7 | yes | partly 2/7 | no | partly 2/7 | no, says so | partly 4/6 | no | no, says so | partly 1/7 | no, says so | no | no | no, says so |
| `scriptpath` | uk | 4 | yes | no | no, says so | no | no | partly 3/4 | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `server` | uk | 5 | yes | partly 2/5 | partly 1/5 | no | no | partly 3/4 | partly 3/4 | no, says so | partly 1/5 | no, says so | no | no, says so | no, says so |
| `servername` | uk | 4 | yes | partly 2/4 | partly 1/4 | no | no | partly 3/4 | partly 3/4 | no, says so | partly 1/4 | no, says so | no | no, says so | no, says so |
| `stylepath` | uk | 4 | no, says so | no | no | no | no | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |

### Expansion: Titles and namespaces

| Name | Wiki | Cases | mediawiki4s (this repository) | XOWA 4.6.15.2101 | wikitextprocessor 76598f8 | wikiparser-java 1.0.9-feddeab | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikiapi 1.20.0-55a7733 | mwlib 0.19.0 | react-wikitext 0.12.0 | WikiExtractor 3.1.0-eeaae04 | wikitexthtml 1.3.1 | scatter-wikitext-expand 0.2.0 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `basepagename` | uk, en | 11 | partly 10/11 | partly 9/11 | partly 5/11 | partly 6/11 | partly 5/11 | partly 8/11 | partly 6/11 | partly 4/11 | partly 5/11 | no, says so | no | no | no, says so |
| `basepagenamee` | uk | 9 | partly 8/9 | partly 7/9 | no, says so | partly 6/9 | partly 5/9 | partly 6/9 | partly 6/9 | partly 4/9 | partly 5/9 | no, says so | no | no, says so | no, says so |
| `fullpagename` | uk | 13 | partly 12/13 | partly 8/13 | partly 5/13 | partly 6/13 | partly 5/13 | partly 7/13 | partly 8/13 | partly 4/13 | partly 6/13 | no, says so | partly 2/13 | partly 2/13 | no, says so |
| `fullpagename` | en | 3 | yes | yes | partly 2/3 | partly 2/3 | partly 2/3 | yes | partly 2/3 | partly 2/3 | partly 2/3 | no, says so | partly 1/3 | partly 1/3 | no, says so |
| `fullpagenamee` | uk, en | 11 | partly 10/11 | partly 9/11 | partly 5/11 | partly 6/11 | partly 5/11 | partly 8/11 | partly 4/11 | partly 2/11 | partly 3/11 | no, says so | partly 2/11 | no, says so | no, says so |
| `namespace` | uk | 6 | yes | yes | partly 4/6 | partly 5/6 | partly 4/6 | partly 5/6 | yes | partly 4/6 | yes | no, says so | no (2/6 right, tells nothing) | no (1/6 right, tells nothing) | no, says so |
| `namespacee` | uk | 6 | yes | no (3/6 right, tells nothing) | no, says so | partly 5/6 | partly 5/6 | partly 5/6 | yes | partly 4/6 | yes | no, says so | no (2/6 right, tells nothing) | no, says so | no, says so |
| `namespacenumber` | uk | 6 | yes | yes | no (2/6 right, tells nothing) | partly 3/6 | partly 5/6 | partly 5/6 | yes | partly 5/6 | no, says so | no, says so | no (2/6 right, tells nothing) | no, says so | no, says so |
| `nse` | uk | 3 | yes | no (1/3 right, tells nothing) | no | no, 1 failed | no, 1 failed | yes | yes | no, says so | no, says so | no, says so | no (1/3 right, tells nothing) | no, says so | no, says so |
| `pagename` | uk | 17 | partly 16/17 | partly 12/17 | partly 7/17 | partly 9/17 | partly 9/17 | partly 11/17 | partly 12/17 | partly 7/17 | partly 8/17 | no, says so | partly 5/17 | partly 5/17 | no, says so |
| `pagename` | en | 6 | yes | yes | partly 4/6 | partly 4/6 | partly 5/6 | yes | partly 5/6 | partly 5/6 | partly 5/6 | no, says so | partly 4/6 | partly 4/6 | no, says so |
| `pagenamee` | uk, en | 12 | partly 11/12 | partly 10/12 | partly 6/12 | partly 7/12 | partly 6/12 | partly 9/12 | partly 5/12 | partly 3/12 | partly 6/12 | no, says so | partly 1/12 | no, says so | no, says so |
| `rootpagename` | uk, en | 8 | partly 7/8 | partly 6/8 | partly 3/8 | partly 3/8 | no, says so | partly 6/8 | partly 3/8 | partly 3/8 | no, says so | no, says so | no | no, says so | no, says so |
| `rootpagenamee` | uk | 9 | partly 8/9 | no (1/9 right, tells nothing) | partly 6/9 | partly 6/9 | no, says so | partly 6/9 | partly 6/9 | partly 5/9 | no, says so | no, says so | no | no, says so | no, says so |
| `subjectpagename` | uk, en | 11 | partly 10/11 | partly 7/11 | no, says so | partly 4/11 | partly 3/11 | partly 6/11 | partly 6/11 | partly 2/11 | no | no, says so | no | no, says so | no, says so |
| `subjectpagenamee` | uk | 9 | partly 8/9 | partly 7/9 | no, says so | partly 5/9 | partly 5/9 | partly 6/9 | partly 4/9 | partly 2/9 | no | no, says so | no | no, says so | no, says so |
| `subjectspace` | uk | 6 | yes | yes | no, says so | no (2/6 right, tells nothing) | partly 5/6 | partly 5/6 | yes | partly 4/6 | partly 5/6 | no, says so | no (2/6 right, tells nothing) | no, says so | no, says so |
| `subjectspacee` | uk | 6 | yes | no (3/6 right, tells nothing) | no, says so | no (2/6 right, tells nothing) | partly 5/6 | partly 5/6 | yes | partly 4/6 | partly 5/6 | no, says so | no (2/6 right, tells nothing) | no, says so | no, says so |
| `subpagename` | uk, en | 13 | partly 12/13 | partly 9/13 | partly 5/13 | partly 6/13 | partly 5/13 | partly 8/13 | partly 8/13 | partly 4/13 | partly 5/13 | no, says so | no | no | no, says so |
| `subpagenamee` | uk | 10 | partly 9/10 | partly 8/10 | no, says so | partly 7/10 | partly 6/10 | partly 7/10 | partly 5/10 | partly 3/10 | partly 6/10 | no, says so | no | no, says so | no, says so |
| `talkpagename` | uk, en | 11 | partly 10/11 | partly 6/11 | partly 1/11 | no | partly 2/11 | partly 6/11 | partly 5/11 | partly 1/11 | partly 1/11 | no, says so | no (1/11 right, tells nothing) | no, says so | no, says so |
| `talkpagenamee` | uk | 9 | partly 8/9 | partly 6/9 | no, says so | partly 1/9 | partly 4/9 | partly 6/9 | partly 3/9 | partly 1/9, 1 failed | no | no, says so | no (1/9 right, tells nothing) | no, says so | no, says so |
| `talkspace` | uk | 7 | yes | partly 6/7 | partly 2/7 | no (1/7 right, tells nothing) | partly 3/7 | partly 6/7 | yes | partly 4/7 | partly 4/7 | no, says so | no (1/7 right, tells nothing) | no, says so | no, says so |
| `talkspacee` | uk | 6 | yes | no (1/6 right, tells nothing) | no, says so | no (1/6 right, tells nothing) | partly 4/6 | partly 5/6 | yes | partly 3/6, 1 failed | partly 3/6 | no, says so | no (1/6 right, tells nothing) | no, says so | no, says so |
| `ns` | uk, en | 7 | yes | partly 5/7 | partly 5/7 | partly 2/7 | partly 5/7, 1 failed | partly 5/7 | partly 5/7 | partly 3/7 | partly 4/7 | no, says so | no (1/7 right, tells nothing) | no, says so | no, says so |

### Expansion: Languages

| Name | Wiki | Cases | mediawiki4s (this repository) | XOWA 4.6.15.2101 | wikitextprocessor 76598f8 | wikiparser-java 1.0.9-feddeab | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikiapi 1.20.0-55a7733 | mwlib 0.19.0 | react-wikitext 0.12.0 | WikiExtractor 3.1.0-eeaae04 | wikitexthtml 1.3.1 | scatter-wikitext-expand 0.2.0 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `bcp47` | uk | 3 | no, says so | no, says so | no | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `contentlanguage` | uk | 4 | yes | partly 3/4 | no | no | no | partly 3/4 | yes | no, says so | no | no, says so | no | no, says so | no, says so |
| `dir` | uk, en | 7 | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | yes | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `directionmark` | uk, en | 10 | no, says so | no | no | no, says so | no, says so | no, says so | yes | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `int` | uk, en | 7 | partly 5/6 | partly 4/7 | partly 4/6 | partly 3/7 | no, says so | partly 1/6 | partly 5/7 | no, says so | no, says so | no, says so | no | no, says so | partly 4/6 |
| `language` | uk, en | 8 | yes | partly 3/8 | no, says so | partly 2/8 | no, says so | no, says so | partly 4/8 | partly 6/8 | no | no, says so | no | no, says so | no, says so |
| `pagelanguage` | uk | 6 | no, says so | partly 3/6 | partly 4/5 | no, says so | no, says so | no, says so | yes | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `userlanguage` | uk | 4 | no, says so | no, says so | no | no, says so | no, says so | no, says so | yes | no, says so | no, says so | no, says so | no | no | no, says so |
| `formatnum` | uk | 146 | yes | partly 102/146 | partly 99/146 | partly 29/146 | partly 68/146 | partly 82/146 | no, says so | partly 30/146 | partly 54/146 | no, says so | partly 58/146 | no, says so | no, says so |
| `formatnum` | en | 139 | yes | partly 99/139 | partly 91/139 | partly 32/139 | partly 73/139 | partly 131/139 | no, says so | partly 53/139 | partly 65/139 | no, says so | partly 77/139 | no, says so | no, says so |
| `plural` | uk | 86 | yes | partly 65/86 | partly 23/86, 3 failed | partly 32/86 | partly 34/86 | partly 43/86 | partly 34/86 | partly 27/86 | no, says so | no, says so | no (2/86 right, tells nothing) | no, says so | no, says so |
| `plural` | en | 84 | yes | partly 72/84 | partly 55/84, 3 failed | partly 71/84 | partly 45/84 | partly 83/84 | partly 73/84 | partly 44/84 | no, says so | no, says so | no (2/84 right, tells nothing) | no, says so | no, says so |
| `grammar` | uk | 104 | yes | no | no | no, says so | no, says so | partly 53/104 | no, says so | no, says so | no, says so | no, says so | no (6/104 right, tells nothing) | no, says so | no, says so |
| `grammar` | en | 103 | yes | no | no | no, says so | no, says so | yes | no, says so | no, says so | no, says so | no, says so | no (6/103 right, tells nothing) | no, says so | no, says so |
| `gender` | uk | 37 | partly 21/37 | partly 23/37 | no, says so | no, says so | no, says so | no, says so | partly 23/37 | no, says so | no, says so | no, says so | no (2/37 right, tells nothing) | no, says so | no, says so |
| `gender` | en | 35 | partly 19/35 | partly 22/35 | no, says so | no, says so | no, says so | no, says so | partly 22/35 | no, says so | no, says so | no, says so | no (2/35 right, tells nothing) | no, says so | no, says so |

### Expansion: The page and its revision

| Name | Wiki | Cases | mediawiki4s (this repository) | XOWA 4.6.15.2101 | wikitextprocessor 76598f8 | wikiparser-java 1.0.9-feddeab | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikiapi 1.20.0-55a7733 | mwlib 0.19.0 | react-wikitext 0.12.0 | WikiExtractor 3.1.0-eeaae04 | wikitexthtml 1.3.1 | scatter-wikitext-expand 0.2.0 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `cascadingsources` | uk | 3 | no, says so | yes, tells nothing | no | no | no | no, says so | no, says so | no, says so | no, says so | no, says so | yes, tells nothing | no, says so | no, says so |
| `categorysort` | uk | 3 | no, says so | no, says so | no | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no | no | no, says so |
| `contentmodel` | uk | 3 | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | partly 2/3 | no, says so | no, says so | no, says so | no (1/3 right, tells nothing) | no, says so | no, says so |
| `pageid` | uk | 3 | no, says so | no (2/3 right, tells nothing) | no, says so | no | no | no, says so | no (2/3 right, tells nothing) | no, says so | no, says so | no, says so | no (2/3 right, tells nothing) | no, says so | no, says so |
| `pagesize` | uk | 3 | yes | yes | partly 1/3 | no | no | no, says so | no (2/3 right, tells nothing) | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `protectionexpiry` | uk | 4 | yes | no | no, says so | no | no | no, says so | no, says so | no, says so | no, says so | no, says so | no (2/4 right, tells nothing) | no, says so | no, says so |
| `protectionlevel` | uk | 4 | yes | no (2/4 right, tells nothing) | no (1/4 right, tells nothing) | no | no | no (2/4 right, tells nothing) | no, says so | no, says so | no, says so | no, says so | no (2/4 right, tells nothing) | no, says so | no, says so |
| `revisionday` | uk | 4 | yes | partly 1/4 | no, says so | partly 1/4 | partly 1/4 | no, says so | no (1/4 right, tells nothing) | no, says so | no, says so | no, says so | no (1/4 right, tells nothing) | no, says so | no, says so |
| `revisionday2` | uk | 4 | yes | partly 1/4 | no, says so | partly 1/4 | partly 1/4 | no, says so | no (2/4 right, tells nothing) | no, says so | no, says so | no, says so | no (2/4 right, tells nothing) | no, says so | no, says so |
| `revisionid` | uk | 4 | yes, tells nothing | no | no | no | no | no, says so | yes, tells nothing | no, says so | no, 4 failed | no, says so | yes, tells nothing | no, says so | no, says so |
| `revisionmonth` | uk | 4 | yes | partly 1/4 | no, says so | partly 1/4 | partly 1/4 | no, says so | no (2/4 right, tells nothing) | no, says so | no, says so | no, says so | no (2/4 right, tells nothing) | no, says so | no, says so |
| `revisionmonth1` | uk | 4 | yes | partly 1/4 | no | partly 1/4 | partly 1/4 | no, says so | no (1/4 right, tells nothing) | no, says so | no, says so | no, says so | no (1/4 right, tells nothing) | no, says so | no, says so |
| `revisionsize` | uk | 5 | yes, tells nothing | no | no | no, says so | no, says so | no, says so | yes, tells nothing | no, says so | no, says so | no, says so | no | no | no, says so |
| `revisiontimestamp` | uk | 4 | yes | partly 1/4 | no, says so | no | no | no, says so | no (2/4 right, tells nothing) | no, says so | no, says so | no, says so | no (2/4 right, tells nothing) | no, says so | no, says so |
| `revisionuser` | uk | 4 | partly 3/4 | no (3/4 right, tells nothing) | no | no (3/4 right, tells nothing) | no (3/4 right, tells nothing) | no, says so | no (3/4 right, tells nothing) | no, says so | no, says so | no, says so | no (3/4 right, tells nothing) | no, says so | no, says so |
| `revisionyear` | uk | 4 | yes | partly 1/4 | no, says so | partly 1/4 | partly 1/4 | no, says so | no (2/4 right, tells nothing) | no, says so | no, says so | no, says so | no (2/4 right, tells nothing) | no, says so | no, says so |
| `defaultsort` | uk | 17 | yes | partly 12/17 | partly 7/17 | no | no | partly 12/17 | partly 11/17 | no, says so | partly 11/17 | no, says so | partly 9/17 | no, says so | no, says so |
| `displaytitle` | uk | 4 | yes | no (3/4 right, tells nothing) | no (3/4 right, tells nothing) | no | no | no (3/4 right, tells nothing) | no (3/4 right, tells nothing) | no, says so | no (3/4 right, tells nothing) | no, says so | no (3/4 right, tells nothing) | no, says so | no, says so |

### Expansion: Other

| Name | Wiki | Cases | mediawiki4s (this repository) | XOWA 4.6.15.2101 | wikitextprocessor 76598f8 | wikiparser-java 1.0.9-feddeab | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikiapi 1.20.0-55a7733 | mwlib 0.19.0 | react-wikitext 0.12.0 | WikiExtractor 3.1.0-eeaae04 | wikitexthtml 1.3.1 | scatter-wikitext-expand 0.2.0 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `categorytree` | uk | 3 | no, says so | no (1/3 right, tells nothing) | no (1/3 right, tells nothing) | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no (1/3 right, tells nothing) | no, says so | no, says so |

### Expansion: Dates and times

| Name | Wiki | Cases | mediawiki4s (this repository) | XOWA 4.6.15.2101 | wikitextprocessor 76598f8 | wikiparser-java 1.0.9-feddeab | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikiapi 1.20.0-55a7733 | mwlib 0.19.0 | react-wikitext 0.12.0 | WikiExtractor 3.1.0-eeaae04 | wikitexthtml 1.3.1 | scatter-wikitext-expand 0.2.0 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `currentday` | uk | 4 | yes | partly 3/4 | partly 1/3 | partly 3/4 | partly 3/4 | partly 3/4 | yes | partly 1/4 | partly 1/4 | no, says so | partly 1/4 | no, says so | no, says so |
| `currentday2` | uk | 4 | yes | partly 3/4 | partly 1/3 | partly 3/4 | partly 3/4 | partly 3/4 | yes | partly 1/4 | partly 1/4 | no, says so | partly 1/4 | no, says so | no, says so |
| `currentdayname` | uk, en | 6 | yes | partly 5/6 | partly 1/5 | partly 1/6 | partly 1/6 | partly 1/6 | partly 1/5 | partly 1/6 | partly 1/6 | no, says so | no | no, says so | no, says so |
| `currentdow` | uk | 4 | yes | partly 3/4 | partly 1/3 | no, says so | no | partly 3/4 | yes | partly 1/4 | partly 1/4 | no, says so | partly 1/4 | no, says so | no, says so |
| `currenthour` | uk | 4 | yes | partly 3/4 | partly 1/3 | partly 3/4 | partly 3/4 | partly 3/4 | yes | partly 1/4 | no, says so | no, says so | partly 1/4 | no, says so | no, says so |
| `currentmonth` | uk | 4 | yes | partly 3/4 | no | partly 3/4 | partly 3/4 | partly 3/4 | yes | no, says so | no | no, says so | no | no | no, says so |
| `currentmonth1` | uk | 4 | yes | partly 3/4 | partly 1/3 | no, says so | no, says so | partly 3/4 | yes | partly 1/4 | no, says so | no, says so | partly 1/4 | no, says so | no, says so |
| `currentmonthabbrev` | uk | 4 | yes | partly 3/4 | no | no, says so | partly 3/4 | no, says so | no | no, says so | no | no, says so | no | no, says so | no, says so |
| `currentmonthname` | uk, en | 6 | yes | partly 5/6 | partly 1/5 | partly 5/6 | partly 5/6 | partly 5/6 | yes | no, says so | partly 1/6 | no, says so | no | no, says so | no, says so |
| `currentmonthnamegen` | uk | 4 | yes | partly 3/4 | no | no, says so | no, says so | partly 3/4 | no | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `currenttime` | uk, en | 6 | yes | partly 5/6 | partly 3/5 | partly 5/6 | partly 5/6 | partly 5/6 | yes | partly 3/6 | partly 3/6 | no, says so | partly 3/6 | no, says so | no, says so |
| `currenttimestamp` | uk | 4 | yes | partly 3/4 | no | partly 3/4 | partly 3/4 | partly 3/4 | yes | partly 1/4 | partly 1/4 | no, says so | partly 1/4 | no, says so | no, says so |
| `currentweek` | uk | 4 | yes | partly 3/4 | no | partly 3/4 | partly 3/4 | partly 3/4 | yes | partly 1/4 | partly 1/4 | no, says so | partly 1/4 | no, says so | no, says so |
| `currentyear` | uk, en | 6 | yes | partly 5/6 | partly 3/5 | partly 5/6 | partly 5/6 | partly 5/6 | yes | partly 3/6 | partly 3/6 | no, says so | partly 3/6 | partly 3/5 | no, says so |
| `formatdate` | uk | 4 | yes | partly 2/4 | partly 1/4 | partly 3/4 | partly 3/4 | no, says so | no, says so | no (1/4 right, tells nothing) | no, says so | no | no (1/4 right, tells nothing) | no, says so | no, says so |
| `localday` | uk | 4 | yes | partly 3/4 | partly 1/3 | partly 3/4 | partly 3/4 | partly 3/4 | yes | no, says so | partly 1/4 | no, says so | partly 1/4 | no, says so | no, says so |
| `localday2` | uk | 4 | yes | partly 3/4 | partly 1/3 | partly 3/4 | partly 3/4 | partly 3/4 | yes | no, says so | partly 1/4 | no, says so | partly 1/4 | no, says so | no, says so |
| `localdayname` | uk | 4 | yes | partly 3/4 | no | no | no | no, says so | no | no, says so | no | no, says so | no | no, says so | no, says so |
| `localdow` | uk | 4 | yes | partly 3/4 | partly 1/3 | no, says so | no | partly 3/4 | yes | no, says so | partly 1/4 | no, says so | partly 1/4 | no, says so | no, says so |
| `localhour` | uk | 4 | yes | partly 3/4 | partly 1/3 | no | no | partly 3/4 | yes | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `localmonth` | uk | 4 | yes | partly 3/4 | no | partly 3/4 | partly 3/4 | partly 3/4 | yes | no, says so | no | no, says so | no | no | no, says so |
| `localmonth1` | uk | 4 | yes | partly 3/4 | no | no, says so | no, says so | partly 3/4 | yes | no, says so | no, says so | no, says so | partly 1/4 | no, says so | no, says so |
| `localmonthabbrev` | uk | 4 | yes | partly 3/4 | no | no, says so | partly 3/4 | no, says so | no | no, says so | no | no, says so | no | no, says so | no, says so |
| `localmonthname` | uk | 4 | yes | partly 3/4 | no | partly 3/4 | partly 3/4 | partly 3/4 | yes | no, says so | no | no, says so | no | no, says so | no, says so |
| `localmonthnamegen` | uk | 4 | yes | partly 3/4 | no | no, says so | no, says so | partly 3/4 | no | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `localtime` | uk | 4 | yes | partly 3/4 | partly 1/3 | no | no | partly 3/4 | yes | no, says so | partly 1/4 | no, says so | no | no, says so | no, says so |
| `localtimestamp` | uk | 4 | yes | partly 3/4 | partly 1/3 | no | no | partly 3/4 | yes | no, says so | partly 1/4 | no, says so | no | no, says so | no, says so |
| `localweek` | uk | 4 | yes | partly 3/4 | no | partly 3/4 | partly 3/4 | partly 3/4 | yes | no, says so | partly 1/4 | no, says so | partly 1/4 | no, says so | no, says so |
| `localyear` | uk | 4 | yes | partly 3/4 | partly 1/3 | partly 3/4 | partly 3/4 | partly 3/4 | yes | no, says so | partly 1/4 | no, says so | partly 1/4 | no, says so | no, says so |
| `timef` | uk, en | 8 | yes | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `timefl` | uk, en | 5 | yes | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `time` | uk | 48 | partly 43/48 | partly 24/48 | partly 11/48 | partly 2/48 | partly 2/48 | partly 22/48 | no, says so | no, says so | no | no, says so | partly 1/48 | no, says so | no, says so |
| `time` | en | 48 | partly 43/48 | partly 27/48 | partly 30/48 | partly 5/48 | partly 6/48 | partly 40/48 | no, says so | partly 3/48 | no | no, says so | partly 1/48 | no, says so | no, says so |
| `timel` | uk, en | 4 | yes | no | no | no | no | partly 1/4 | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |

### Expansion: The wiki

| Name | Wiki | Cases | mediawiki4s (this repository) | XOWA 4.6.15.2101 | wikitextprocessor 76598f8 | wikiparser-java 1.0.9-feddeab | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikiapi 1.20.0-55a7733 | mwlib 0.19.0 | react-wikitext 0.12.0 | WikiExtractor 3.1.0-eeaae04 | wikitexthtml 1.3.1 | scatter-wikitext-expand 0.2.0 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `currentversion` | uk | 4 | no, says so | no | no, says so | no | no | no, says so | no, says so | no, says so | no, 3 failed | no, says so | no | no, says so | no, says so |
| `numberingroup` | uk | 3 | yes | no, says so | no, says so | no, says so | no, says so | no, says so | no (1/3 right, tells nothing) | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `numberofactiveusers` | uk | 3 | yes | yes | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `numberofadmins` | uk | 3 | yes | yes | no, says so | no, says so | no | no, says so | no | partly 2/3 | no, says so | no, says so | no | no, says so | no, says so |
| `numberofarticles` | uk, en | 6 | partly 3/6 | yes | no (3/6 right, tells nothing) | no, says so | no | no, says so | no (3/6 right, tells nothing) | no, says so | no, 6 failed | no, says so | no | no, says so | no, says so |
| `numberofedits` | uk | 3 | yes | yes | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `numberoffiles` | uk | 3 | yes | yes | no, says so | no, says so | no | no, says so | no | no, says so | no, 3 failed | no, says so | no | no, says so | no, says so |
| `numberofpages` | uk | 3 | yes | yes | no | no, says so | no | no, says so | no | no, says so | no, 3 failed | no, says so | no | no, says so | no, says so |
| `numberofusers` | uk | 3 | yes | yes | no, says so | no, says so | no | no, says so | no | no, says so | no, 3 failed | no, says so | no | no, says so | no, says so |
| `pagesincategory` | uk | 3 | no, says so | yes, tells nothing | no, says so | no | no | no, says so | yes, tells nothing | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `sitename` | uk, en | 6 | yes | partly 5/6 | no, says so | no | no | partly 5/6 | no, says so | no, says so | no | no, says so | no | no, says so | no, says so |

### Expansion: Conditions and calculation

| Name | Wiki | Cases | mediawiki4s (this repository) | XOWA 4.6.15.2101 | wikitextprocessor 76598f8 | wikiparser-java 1.0.9-feddeab | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikiapi 1.20.0-55a7733 | mwlib 0.19.0 | react-wikitext 0.12.0 | WikiExtractor 3.1.0-eeaae04 | wikitexthtml 1.3.1 | scatter-wikitext-expand 0.2.0 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `ifexist` | uk, en | 11 | yes | yes | partly 5/11 | no (4/11 right, tells nothing) | partly 6/11 | partly 9/11 | partly 10/11 | partly 5/11, 1 slow | partly 4/11 | no, says so | no (4/11 right, tells nothing) | partly 4/11 | no, says so |
| `if` | uk | 15 | yes | partly 11/15 | partly 11/15 | partly 11/15 | partly 9/15 | partly 10/15 | partly 11/15 | partly 6/15, 1 slow | partly 9/15 | partly 8/15 | partly 6/15 | partly 7/15 | no, says so |
| `ifeq` | uk | 6 | yes | partly 2/6 | partly 2/6 | partly 3/6 | partly 3/6 | partly 5/6 | partly 4/6 | partly 2/6 | partly 3/6 | partly 5/6 | partly 2/6 | partly 1/6 | no, says so |
| `switch` | uk | 19 | yes | partly 14/19 | partly 12/19 | partly 13/19 | partly 12/19 | partly 15/19 | partly 16/19 | partly 11/19, 1 slow | partly 12/19 | partly 14/19 | partly 9/19 | partly 10/19 | no, says so |
| `expr` | uk | 33 | yes | partly 17/33 | partly 13/33, 6 failed | partly 14/33 | partly 13/33 | partly 21/33 | partly 15/33 | partly 12/33 | partly 13/33 | partly 16/33 | partly 7/33 | partly 11/33 | no, says so |
| `ifexpr` | uk | 9 | yes | partly 8/9 | partly 6/9, 1 failed | partly 6/9 | partly 7/9 | partly 7/9 | partly 7/9 | partly 7/9, 1 slow | partly 6/9 | partly 6/9 | no (4/9 right, tells nothing) | no (5/9 right, tells nothing) | no, says so |
| `iferror` | uk | 3 | yes | no (1/3 right, tells nothing) | no (1/3 right, tells nothing) | no (1/3 right, tells nothing) | no (1/3 right, tells nothing) | yes | partly 2/3 | partly 2/3, 1 slow | no (1/3 right, tells nothing) | no (1/3 right, tells nothing) | no (1/3 right, tells nothing) | no, says so | no, says so |

### Expansion: Lua modules

| Name | Wiki | Cases | mediawiki4s (this repository) | XOWA 4.6.15.2101 | wikitextprocessor 76598f8 | wikiparser-java 1.0.9-feddeab | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikiapi 1.20.0-55a7733 | mwlib 0.19.0 | react-wikitext 0.12.0 | WikiExtractor 3.1.0-eeaae04 | wikitexthtml 1.3.1 | scatter-wikitext-expand 0.2.0 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `#invoke`: calls, arguments and frames | uk | 143 | partly 139/143 | partly 72/143 | partly 52/143 | partly 51/143, 46 failed, 5 slow | partly 34/143, 20 failed, 7 slow | no, says so | no, says so | no, says so | no, says so | no, says so | no (1/143 right, tells nothing) | no, says so | no, says so |
| `mw.ext.ParserFunctions` | uk | 4 | yes | partly 2/4 | partly 2/4 | no, 4 failed | no, 4 failed | no, says so | no, says so | no, says so | no, says so | no, says so | no (1/4 right, tells nothing) | no, says so | no, says so |
| `#invoke`: environment, errors, limits | uk | 36 | yes | partly 15/36, 1 slow | partly 9/36, 1 failed | partly 14/36, 9 failed, 1 slow | partly 9/36, 9 failed, 2 slow | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| data of modules (`mw.loadData`, `mw.loadJsonData`, `mw.clone`) | uk | 51 | yes | partly 16/51 | partly 9/51 | partly 15/51, 31 failed | partly 14/51, 32 failed | no, says so | no, says so | no, says so | no, says so | no, says so | no (1/51 right, tells nothing) | no, says so | no, says so |
| `mw.ustring` and bytes | uk | 23 | yes | partly 6/23, 2 slow | partly 1/23 | partly 3/23, 2 failed, 13 slow | partly 3/23, 15 slow | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `mw.svg` | uk | 25 | yes | no | no | no, 25 failed | no, 25 failed | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `mw.site` | uk | 38 | yes | partly 11/38 | partly 13/38 | partly 5/38, 4 failed | partly 9/38, 4 failed | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `mw.language` | uk | 190 | partly 186/190 | partly 117/190 | partly 73/190 | partly 40/190 | partly 36/190 | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `mw.message` | uk | 32 | partly 29/32 | partly 16/32 | partly 14/32 | partly 13/32 | partly 12/32 | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `mw.title` | uk | 193 | partly 188/193 | partly 88/193 | partly 41/193 | partly 36/193, 1 failed | partly 10/193, 1 failed | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `mw.ext.data` | uk | 111 | partly 109/111 | partly 34/111 | no | no, 111 failed | no, 110 failed | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |

### Expansion: Modules and Wikidata

| Name | Wiki | Cases | mediawiki4s (this repository) | XOWA 4.6.15.2101 | wikitextprocessor 76598f8 | wikiparser-java 1.0.9-feddeab | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikiapi 1.20.0-55a7733 | mwlib 0.19.0 | react-wikitext 0.12.0 | WikiExtractor 3.1.0-eeaae04 | wikitexthtml 1.3.1 | scatter-wikitext-expand 0.2.0 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `mw.wikibase`: items and their methods | uk | 59 | yes | partly 32/59 | partly 36/59 | no, 38 failed (4/59 right, tells nothing) | no, 38 failed (4/59 right, tells nothing) | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `mw.wikibase`: statements | uk | 30 | yes | partly 11/30 | partly 14/30 | no, 13 failed (6/30 right, tells nothing) | no, 13 failed (6/30 right, tells nothing) | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `mw.wikibase`: labels and descriptions | uk | 77 | yes | partly 35/77 | partly 21/77 | no, 65 failed (1/77 right, tells nothing) | no, 77 failed | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `mw.wikibase`: pages and addresses of items | uk | 58 | yes | partly 16/58 | partly 27/58 | no, 54 failed (1/58 right, tells nothing) | no, 58 failed | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `mw.wikibase`: ids, properties, references | uk | 64 | yes | partly 40/64 | partly 22/64 | no, 53 failed (4/64 right, tells nothing) | no, 63 failed | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `mw.wikibase`: errors, limits, the rest | uk | 31 | yes | partly 6/31 | partly 1/31 | no, 20 failed | no, 20 failed | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `property` | uk | 87 | yes | partly 18/87 | partly 21/87 | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no (14/87 right, tells nothing) | no, says so | no, says so |
| `statements` | uk | 87 | yes | no (8/87 right, tells nothing) | no (12/87 right, tells nothing) | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no, says so | no (14/87 right, tells nothing) | no, says so | no, says so |
| `mw.wikibase`: values as plain text | uk | 117 | partly 116/117 | partly 29/117 | no | no, 78 failed | no, 78 failed | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |
| `mw.wikibase`: values as wikitext | uk | 117 | partly 116/117 | partly 5/117 | no | no, 78 failed | no, 78 failed | no, says so | no, says so | no, says so | no, says so | no, says so | no | no, says so | no, says so |

Without a row, since fewer than 3 cases count: `tag`, `wbreponame`.

### What the parsers were told

- **[mediawiki4s (this repository)](https://github.com/UkrainianWiki/mediawiki4s)**, its wikitext modules, as they are at the commit of this page.
  - It was told the wiki's siteinfo (names, namespaces, words of functions and variables, tags, other wikis), its own texts of some messages and the rules of its links; the pages of the case, and its files, through its `PageSource`; the items and properties of the case, through its `EntitySource`; the time.
  - The page is made by its authors, and it is changed until it passes these cases. The others are asked as they are.
  - It has the rules of numbers, plurals and dates of every language that MediaWiki knows, but the cases of `{{grammar:}}` not for the 17 languages whose rules are PHP code.
  - What it lacks it tells by a `Problem`. That counts as said to be lacking when the problem names the function or variable of the case.
  - It ran without the limit of 10 seconds that the others have.
- **[XOWA 4.6.15.2101](https://github.com/gnosygnu/xowa)**, of January 2021, its last release.
  - It was told the wiki's name, its names of namespaces, the prefixes of other wikis, the letters behind a link that belong to it, and the wiki's own names of the functions and variables that it has; the wiki's texts of messages, and the pages of the case, as pages of its own database; the items and properties as pages of a wiki `www.wikidata.org`, and pages of tables and the files of the official tests as those of `commons.wikimedia.org`, where it looks for them; the numbers of the wiki, where it keeps those of a dump (`Stats().Load_by_db`); the clock and the wiki's time zone, as those of the computer.
  - It is a program to read whole wikis offline, not a library. Its own class for programs that want its parser, `Xop_mediawiki_mgr`, was asked, without its window and without a dump.
  - It follows MediaWiki, Scribunto and Wikibase of about 2020 and is compared with those of 2026: a function that came later counts as wrong.
  - It knows Wikimedia's wikis only, so each wiki of the cases was given to it as the Wikipedia of its language. Its address is read as the wiki's, but not in the official tests, whose modules compare for themselves: three of them fail for that alone. Addresses of pages on other made-up wikis lack its `/wiki/`.
  - As it comes it runs modules in Luaj, a Lua written in Java, and all tables but one are of that. There the text of an error has the line of the module before it and the list of calls behind it, also when the module catches it, so it is never the same as MediaWiki's. With [its other Lua](#the-official-tests) it mostly is.
  - `{{#property:}}` and `{{#statements:}}` give one value of a property, the first or the preferred one, where MediaWiki gives all of the best rank.
  - Modules get their own title with the English name of the namespace (`Module:`) on every wiki.
- **[wikitextprocessor 76598f8](https://github.com/tatuylonen/wikitextprocessor)**, of 2026-12, the newest commit.
  - It was told the language of the wiki; the wiki's names of namespaces, tags of extensions and prefixes of other wikis; the wiki's names of functions with a `#`, as aliases; it takes none for other functions and for variables; the pages of the case, as from a dump; the wiki's own texts of some messages, as pages of the namespace MediaWiki; the items and properties of the case, in the tables where it keeps what Wikidata has answered.
  - It has the addresses of Wikimedia's wikis built in: `uk.wikipedia.org` in its answers is read as the address of our wiki.
  - It asks Wikidata over the network for what its tables lack. Here the network says at once that Wikidata has nothing.
  - Some 150 cases of the Ukrainian wiki call a function or a variable by a Ukrainian name without `#`, which it cannot be told. Nearly all of them are wrong.
  - A part of its `mw.wikibase` always gives the same: `isValidEntityId` true, `entityExists` false, `getBadges`, `getBestStatements` and `getPropertyOrder` an empty table, `getGlobalSiteId` `enwiktionary`, and `getEntityUrl`, `getLabelByLang`, `resolvePropertyId`, `getReferencedEntityId` and all that writes a value (`formatValue`, `renderSnak`) nil.
  - It makes the id of its own wiki of the language and the project, `ukwikipedia`, which is the id of no wiki, so `getSitelink` without a wiki finds nothing.
  - Its `node_to_html` was asked for the probes that want HTML. It expands the templates and leaves the marks of wikitext as they are, as a comment in its code says.
  - It has no place for the numbers of the wiki (`NUMBEROFARTICLES`): it [counts the pages that it was given](https://github.com/tatuylonen/wikitextprocessor/blob/76598f8b5db371f2b7c87d438dc20924c3118717/src/wikitextprocessor/parserfns.py#L1718-L1727), and has only pages and articles.
- **[wikiparser-java 1.0.9-feddeab](https://github.com/javalc6/wikiparser-java)**, of 2026-12, the newest commit after the release 1.0.9.
  - It was told the pages of the case, as the lists of templates and of modules that it takes; the wiki's language, and the names of namespaces, for those of its namespaces that take another name; the wiki's names of functions and variables, for those that it knows by any name; the wiki's messages and its words for a redirect, a template and a module, as the files from which it reads such words; the address of the wiki's pages, for the links of its HTML; to make its Lua anew for each module (`strict_Lua_invocation`), as its README says to do for right results.
  - It has lists of the functions and variables that it knows. One that both lack counts as said to be lacking.
  - Variables of the site (`SITENAME`, `SERVER`, `CURRENTVERSION`) are in its list, but it gives their names and not their values, and has no place to be told these.
  - It has one clock, in UTC, for the current time and for the local one.
  - It has the addresses of Wiktionary's wikis built in (`fullurl`); they are read as our wiki's.
  - It names a namespace in English in what it writes, whatever other names it was told. In HTML it knows categories and pictures by their English names only, and leaves out both, and the address of a link to another site.
  - It runs Lua with a part of Scribunto's functions, by classes that are partly copies of Bliki's. An error of a module is written into the page as `Module error:`, which counts as failed, also where MediaWiki writes an error of its own there.
- **[Bliki 05f830e](https://github.com/axkr/info.bliki.wikipedia_parser)**, of 2026-01, the newest commit after the release 3.1.0 of 2016.
  - It was told the wiki's language, address and prefixes of other wikis; the wiki's names of namespaces, functions and variables, for those that it knows by any name; an address for all files, the wiki's page `Special:FilePath`; the pages of the case, through its `getRawWikiContent`.
  - It has lists of the functions and variables that it knows. One that both lack counts as said to be lacking.
  - Variables of the site and its numbers (`SITENAME`, `SERVER`, `NUMBEROFARTICLES`) are in its list, but it [gives their names](https://github.com/axkr/info.bliki.wikipedia_parser/blob/05f830e4b157980b04141e83686ad27d1b3c4f55/bliki-core/src/main/java/info/bliki/wiki/filter/MagicWord.java#L420-L424) and not their values, and has no place to be told the numbers.
  - It has one clock, in UTC, for the current time and for the local one.
  - It runs Lua with a part of Scribunto's functions. An error of a module is written into the page as `TemplateParserError:LuaError`, which counts as failed, also where MediaWiki writes an error of its own there.
  - Its `mw.wikibase` is a stand-in without data, and it has no place to take items from, so it was told none.
- **[Sweble 4.1.0](https://github.com/rzo1/sweble-wikitext)**, of 2026-09, from Maven Central.
  - It was told the wiki's siteinfo (names, namespaces, words of functions and variables, tags, other wikis), read by its own `LanguageConfigGenerator`; the pages of the case, and the addresses of its file, through its `ExpansionCallback`.
  - It has a list of the functions and variables that it knows. One that the list lacks is taken for a template; here it counts as said to be lacking.
  - Its `formatnum`, `plural` and `grammar` follow the English rules whatever the wiki's language is, so they are right on the English wiki and often wrong on the Ukrainian one.
  - It has no place to take the wiki's messages from: `int` always answers as for one that is not there.
  - Its tree has what stands in a `<ref>` or another tag of an extension as plain text.
  - It has no place for the numbers of the wiki (`NUMBEROFARTICLES`): its [group for them](https://github.com/rzo1/sweble-wikitext/blob/cb59f1523d39d2659846266fd9294453ceb5cab2/sweble-wikitext-components-parent/swc-engine/src/main/java/org/sweble/wikitext/engine/ext/core/CorePfnVariablesStatistics.java) has no function yet.
- **[wikiparser-node 2.4.0](https://github.com/bhsd-harry/wikiparser-node)**, of 2026-12, from npm.
  - It was told the wiki's siteinfo, from which its own code makes its settings (names of namespaces, words of functions and variables, tags, protocols, addresses); beside them the wiki's own names of namespaces, for which its code keeps the English ones, and the prefixes of other wikis; the pages of the case, as `Parser.templates` and `Parser.redirects`, and the wiki's own texts of some messages, as pages of the namespace MediaWiki; the time, as `Parser.now`, and the wiki's language and time zone, as those of Node.
  - By its README it is best fit for reading, changing and checking the tree of a page. The cases ask its `Token.expand`, which puts templates in and works out a part of the functions. A program can add others by `Parser.setFunctionHook`; none was added.
  - Some of its answers are always the same: for `#ifexist` every page with a valid title is there; the numbers of the wiki (articles, edits, users, pages in a category) and `PAGEID`, `PAGESIZE` and `REVISIONSIZE` are [always 0](https://github.com/bhsd-harry/wikiparser-node/blob/ce444d15e4f5cceabeff56a307f6865ba1709298/render/magicWords.ts#L338-L350); `REVISIONID`, `REVISIONUSER` and the days and times of a revision are empty.
  - A function that it does not work out stays in the text as it is written. It counts as said to be lacking when the parser comes to its call and the parser's own table of functions gives the error "Unsupported magic word" for its name.
- **[wikiapi 1.20.0-55a7733](https://github.com/kanasimi/wikiapi)**, of October 2026, with its library CeJS of December 2026: the newest commits of both, since the releases of wikiapi on npm end in February 2024.
  - It was told the wiki's settings, its numbers and the pages of the case, by an API like MediaWiki's in its own container, where it asks for them itself; the language of the wiki, which it otherwise takes from an address like `uk.wikipedia.org`; the title of the page.
  - It puts templates in only with a wiki's API at hand. To read and change a page it needs none.
  - It knows functions and variables by their English names only, though the API tells it the others: a function by another name stays as it is written, and a call such as `{{ВР:а}}` is taken for a template that does not exist.
  - A template that the wiki does not have leaves nothing in the text, where MediaWiki writes a link to it.
  - It writes the numbers of the wiki (`NUMBEROFARTICLES`) with the marks of English, `1,234,567`, whatever the wiki's language is.
  - It runs no Lua. For some templates and modules of the Chinese and English Wikipedias it has functions of its own in JavaScript.
  - It tells no places in the text. In the tree they were counted from the texts of its parts, which stand one after another.
- **[mwlib 0.19.0](https://github.com/pediapress/mwlib)**, of October 2026, from PyPI.
  - It was told the wiki's siteinfo, in the form of the API that it takes from a wiki, and the pages of the case, by an object with the methods of its own `NuWiki`; the time and its zone, as those of the computer, and the wiki's language for its numbers, as its program `mw-render` sets it.
  - It writes PDF and OpenDocument and no HTML, so it was asked for expanded text only.
  - A function that it does not have leaves nothing in the text, nor does a template that is not there. It counts as said to be lacking when the parser looks for a template of that name and its own tables have no such function, or when it writes in its log that a word is a dummy.
  - The address of the wiki is that of the English Wikipedia, whatever wiki it is told of; it is read as our wiki's.
  - It has no place for the numbers of the wiki (`NUMBEROFARTICLES`): [the four that it has are 0 in its code](https://github.com/pediapress/mwlib/blob/29a0ff2e1d2a70afd49df645e3204717b22e49d7/src/mwlib/parser/templ/magics.py#L368-L386), and a call of one fails with a `TypeError`.
- **[react-wikitext 0.12.0](https://github.com/BearBin1215/react-wikitext)**, the release on npm, of December 2026.
  - It was told the names of the wiki: namespaces, functions, variables, tags, switches, options of pictures, protocols and variants, by its `createMediaWikiConfig`; templates and changed messages by a provider, and where a redirect leads, by the parser's own reading of it; addresses of pages and files, by its `resolveLink` and `resolveImage`; the title of the page, and limits of a page as large as MediaWiki's.
  - Of functions it has the conditions, the calculation and some of those of text. A call of any other, `{{PAGENAME}}` and `{{int:}}` too, stays in the text as it is written.
  - It writes the errors of `#expr` in English, in words of its own.
  - In its tree `<noinclude>` and `<onlyinclude>` are marks without what stands between them, and a link to another language is as any link.
  - It writes the pictures of a gallery side by side, each as a `<figure>`, where MediaWiki has a list.
- **[WikiExtractor 3.1.0-eeaae04](https://github.com/WikiExtractor/wikiextractor)**, the newest commit, of December 2026: the version 3.1.0 on PyPI is of August.
  - It was told the pages of the case as those of a dump, by its `define_template`; the wiki's names of namespaces and the time, as its program reads them from the head of a dump and from `--current-time`; the title of the page.
  - It is written for the text of a dump, where `<` is `&lt;`: the pages with templates and the page to write as HTML were given so. A text to expand was given as it is, which gave one right answer more.
  - Asked for HTML it was given what its options `--html`, `--namespaces` with all of them, and `--no-html-safe` set, and two settings that its class `Extractor` takes and its program does not offer: which tags it takes away (`ignored_tag_patterns`, without `b` and `i`) and `keepSections`. As its program runs it, it takes the bold and italics that it wrote away again, and writes a heading twice, as `<h2>` and as text. Tables and pictures it leaves out.
  - It knows functions and variables by their English names. One that it does not have leaves nothing in the text, as does a template that the wiki does not have.
  - In the place of Lua modules it has a few functions in Python, for the modules Convert and Lang of the English Wikipedia; it runs no other.
  - It takes every page for an article: `NAMESPACE` is empty and the names of the page's parts are the whole title.
- **[wikitexthtml 1.3.1](https://github.com/TrueBrain/wikitexthtml)**, of December 2026, from PyPI.
  - It was told the pages of the case and the one picture of the probes, by the methods that it asks a program to write (`template_exists`, `template_load`, `page_exists`, `file_exists` and those for addresses); these read a title with the wiki's own names of namespaces; the time and its zone, as those of the computer. It has no place for the wiki's language, its names of functions or its messages.
  - For expanded text it was asked `prepare`, the first step of its `render`, which puts in values, functions and templates; the marks that this step leaves for `<nowiki>` and `<pre>` were read by its own `resolve_snippets`. Its README speaks of HTML only.
  - It knows functions and the namespace of pictures by their English names. A program can add a namespace to its links by `register_namespace`; none was added, so a link to a category stays as it is written.
  - A function that it does not have stays in the text as it is written, and is told as an error.
  - It has no place for the numbers of the wiki (`NUMBEROFARTICLES`): they are not among [its functions](https://github.com/TrueBrain/wikitexthtml/blob/f6621beea1c41ace59064b46b043a321ff41f422/wikitexthtml/render/parser_function.py#L16-L34).
- **[scatter-wikitext-expand 0.2.0](https://github.com/scatterbase/triplespace/tree/bcba2e614df7ac3c656db954ab6262d7eb10206e/crates/scatter-wikitext-expand)**, of December 2026, from crates.io.
  - It was told the pages of the case, by its own `ExpandHost`, which finds a title by the wiki's names of namespaces, as the program that it is a part of does; a redirect is not followed there either; the wiki's own texts of some messages, by the same way.
  - Its README says that variables and functions are not there yet: it leaves a call of them as it is written. Such an answer is right only where MediaWiki leaves the call too.
  - It knows which names are functions by a list of its own, with the English names. It can read another list, but only to count what a text calls: the text is expanded by its own list. So a call by a Ukrainian name without `#` is taken for a template that is not there.
  - What it lacks was read by its own `census`, told of the wiki's names, from the calls that it left in its answer.
  - It writes no HTML; that is the work of another library of the same project, `scatter-wikitext`, which was not asked.
- **[rWikiText 1.0.1](https://github.com/librewiki/rWikiText)**, of November 2026, from crates.io.
  - It was told the pages and files of the case and the one picture of the probes, by its own `WikiData`, under the English names of namespaces, which it asks by; the title of the page, the wiki's language and the time (`WikiContext`). It has no place for a wiki's own names of functions and namespaces or its messages.
  - It puts templates and functions in on the way to HTML and gives no expanded text, so it was asked only the probes, each for its HTML.
  - Its README leaves the tags and parser functions of extensions out of the first release.
- **[WikiCloth 0.9.0.rc1](https://github.com/nricciar/wikicloth)**, the newest version on RubyGems, of December 2026, a candidate for a release.
  - It was told templates, by the block that it asks for them (`template`); addresses of pages and of the one picture of the probes, by `url_for` and `image_url_for`; the wiki's language with its names of namespaces and of four switches, as a file of the library I18n, from which it reads such names; the name of the page, as `PAGENAME` by its option `params`, as its README shows it.
  - A function or a variable that it does not have leaves nothing in the page. A program can work out others itself, by its block `function` and by `params`; of these only `PAGENAME` was given.
  - It knows functions by their English names, and takes `{{Template:…}}`, with the namespace in the call, for a function.
  - Of a page's parts it tells a program the calls of templates (`include_resource`), with the values as HTML and with the templates in them put in, and the links and categories.
- **[WikiOxide 0.1.1](https://github.com/Newmcpe/WikiOxide)**, of November 2026, from crates.io.
  - It was told the wiki by its own `SiteConfig`: namespaces, words, tags, addresses, letters after a link and months. It has no place for the wiki's messages, but for the months; the pages of the case, by its own `TemplateSource` and `ExistenceProvider`, the title and the time.
  - It puts templates and functions in, and gives the page then as plain text and lists, not as wikitext or HTML. So it was asked only the probes, each for its plain text, whose words were compared.
  - With a wiki's own words, as its settings for the English and the Russian Wikipedia have them, it does not know `#time`: another word of MediaWiki, `timef-time`, is spelled `time` too and goes first. With its general settings `#time` works for the present time and `@` with seconds; any other time that it is given is read as the present one, without a warning.
  - Its lists tell the places of calls and headings. Links have a field for the place, which is empty, and the arguments of a call come sorted by their names, a name that is given twice once.
- **[wikitext2html 1.1.7](https://github.com/LesBoys43/wikitext2html)**, of December 2026, from npm.
  - It was told the address of the wiki's pages, as `linkURLTemplate`; it can be told nothing else.
  - It gives no expanded text, so it was asked only the probes, each for its HTML.
  - It writes bold, italics, titles, lists and links as HTML, and leaves all else as it is written.
- **[wikrs 0.4.0](https://github.com/SFARL/wikrs)**, of July 2026, from crates.io.
  - It was told nothing of the wiki: it takes the text of a page alone, and knows files and categories by their English names.
  - It drops templates and functions with a warning, and gives neither expanded text nor HTML, so it was asked only the probes, each for its plain text, whose words were compared.
- **[wtf_wikipedia 10.5.0-9fc6662](https://github.com/spencermountain/wtf_wikipedia)**, the newest commit, of December 2026, with its plugins for HTML and for other languages: the version 10.4.2 on npm is of May.
  - It was told the wiki's language and address; the wiki's names of files, categories and redirects, and its other wikis, added to those that the parser has built in; its authors' plugins for HTML and for templates of other languages.
  - It does not put in the text of a template from its page. For many templates of the English Wikipedia and some of others, and for functions such as `#if`, `#expr` and `#time`, it has code of its own that writes what a reader would see; a program can add its own by `wtf.extend`, and none was given. What it does not know leaves nothing in the text, though its values can be read.
  - A call whose name is that of an infobox, such as `Картка`, comes out as a table of its values.
  - It was run from its source: the built files that lie beside it at this commit are older, and their HTML fails at a table.
  - Its lists do not tell the kind of an item nor how deep it stands, so all items count as those of a plain list of one level; and it does not tell where in a text a link or a call stands.
  - Its authors' plugin [wtf-plugin-wikitext](https://github.com/spencermountain/wtf_wikipedia/blob/9fc66628dbe546890310571750fe77c7815b3d79/plugins/_misc/wikitext/README.md?plain=1#L48-L64) sets a value of a call and writes a page anew (`makeWikitext`), "a lossy, and error-prone process" in its own words. It is made for an older form of the parser: tried with this one, it fails with an error at any page that has a paragraph, writes `[object Object]` in the place of each value, and the value that its example sets (`tmpl.data`) is not there any more. So nothing of it is counted.

### Trees

What a parser finds in a page, and where: we asked for the calls, tags, links and the like of 223 short made-up texts on an English wiki, and compare them with what MediaWiki's own preprocessor and its lists of links tell. **mediawiki4s's authors wrote the texts**, before any parser was asked, and about half of them are nested, broken or odd ones, which real pages seldom have: what a parser has right of the usual ones stands in the last table. mediawiki4s was built to give the trees of this very preprocessor and is tested against it with other texts, which the others are not, so its shares are what was to be expected.

**Parsoid, XOWA, Bliki, wikitextprocessor and mwlib have trees too, and were not asked these texts.** We began with the parsers whose main product is a tree. The others were asked for the trees of a few [small pages](#the-probes) only.

- **n %**: of the texts of the row, those in which every element of the kind is as MediaWiki has it, with no more and no fewer. Of links only the pages are compared, since MediaWiki tells no more. Comments and blanks around names do not count.
- **0 %** has also who finds none of the kind at all.
- **not told apart**: the parser gives such links as links of one kind; who uses it has to look at the name of the page. They are not counted against it among the links to pages.
- **Where the page has something else than the preprocessor**, the page decides. We looked at MediaWiki's HTML of every text. Behind a comment on its line the preprocessor finds no heading, and the page has one (`<!-- a -->== A ==`): it is expected here. One text was taken out: `{{}}`, a call for the preprocessor and plain text on the page. `{{{}}}` stays, as a parameter without a name.
- **The text comes back unchanged** is certain in advance for mediawiki4s and wikitextparser, which keep the text itself. The others write it anew from their trees.
- The title of a heading is cut out of its line for mediawiki4s, whose tree has the line.
- Tables, lists, bold text and HTML have no row: MediaWiki has no tree of them to compare with.
- A page is read as one that is viewed; `<noinclude>` and `<onlyinclude>` as another page gets it, by who can read it so.

| What | Texts | mediawiki4s | mwparserfromhell 0.7.3 | MwParserFromScratch 0.3.0-int.9-43d4b97 | ParseWiki 2.0-1c67b21 | react-wikitext 0.12.0 | Sweble 4.1.0 | wikiapi 1.20.0-55a7733 | WikiOxide 0.1.1 | wikiparser-node 2.4.0 | wikitextparser 4.0.7 | wikrs 0.4.0 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| calls of templates, and where they stand | 15 | 100 % | 93 % | 87 % | 87 % | 100 % | 93 % | 93 % | 80 % | 100 % | 93 % | 0 % |
| names of the templates | 13 | 100 % | 100 % | 100 % | 92 % | 100 % | 100 % | 100 % | 85 % | 100 % | 92 % | 0 % |
| arguments, their names and values | 25 | 100 % | 92 % | 92 % | 56 % | 100 % | 92 % | 92 % | 76 % | 100 % | 96 % | 0 % |
| parameters of a template, with defaults | 15 | 100 % | 93 % | 93 % | 0 % | 100 % | 100 % | 100 % | 0 % | 100 % | 87 % | 0 % |
| tags of extensions, as `<ref>` | 18 | 100 % | 89 % | 94 % | 56 % | 100 % | 94 % | 89 % | 0 % | 100 % | 100 % | 0 % |
| `<nowiki>` | 13 | 100 % | 100 % | 92 % | 15 % | 100 % | 92 % | 100 % | 0 % | 100 % | 100 % | 0 % |
| comments | 15 | 100 % | 87 % | 100 % | 0 % | 100 % | 100 % | 100 % | 0 % | 100 % | 100 % | 0 % |
| headings | 20 | 100 % | 80 % | 90 % | 0 % | 95 % | 85 % | 90 % | 85 % | 100 % | 100 % | 50 % |
| `<includeonly>` | 10 | 100 % | 90 % | 90 % | 0 % | 100 % | 100 % | 90 % | 0 % | 100 % | 90 % | 0 % |
| `<noinclude>` | 10 | 100 % | 80 % | 80 % | 0 % | 0 % | 100 % | 80 % | 0 % | 100 % | 80 % | 0 % |
| `<onlyinclude>` | 8 | 100 % | 100 % | 100 % | 0 % | 0 % | 100 % | 75 % | 0 % | 100 % | 100 % | 0 % |
| links to pages | 24 | 100 % | 92 % | 79 % | 71 % | 100 % | 92 % | 92 % | 88 % | 100 % | 92 % | 62 % |
| categories | 12 | 100 % | not told apart | not told apart | 92 % | 100 % | not told apart | 100 % | 92 % | 100 % | not told apart | 8 % |
| files | 13 | not told apart | not told apart | 92 % | not told apart | 100 % | 100 % | 100 % | 8 % | 100 % | not told apart | 8 % |
| links to other languages | 12 | not told apart | not told apart | not told apart | not told apart | not told apart | not told apart | not told apart | 83 % | not told apart | not told apart | not told apart |
| the text comes back unchanged | 223 | 100 % | 100 % | 99 % | 0 % | 0 % | over 99 % | 100 % | 0 % | 100 % | 100 % | 0 % |

The same by the sort of the text, all rows together:

| Parser | usual | one in another | broken or odd |
| --- | --- | --- | --- |
| *Texts* | 96 | 61 | 66 |
| mediawiki4s | 100 % | 100 % | 100 % |
| mwparserfromhell 0.7.3 | 99 % | 92 % | 78 % |
| MwParserFromScratch 0.3.0-int.9-43d4b97 | 100 % | 85 % | 83 % |
| ParseWiki 2.0-1c67b21 | 45 % | 33 % | 39 % |
| react-wikitext 0.12.0 | 90 % | 90 % | 94 % |
| Sweble 4.1.0 | 99 % | 91 % | 93 % |
| wikiapi 1.20.0-55a7733 | 100 % | 93 % | 84 % |
| WikiOxide 0.1.1 | 49 % | 39 % | 47 % |
| wikiparser-node 2.4.0 | 100 % | 100 % | 100 % |
| wikitext&#8203;parser 4.0.7 | 99 % | 98 % | 85 % |
| wikrs 0.4.0 | 17 % | 5 % | 14 % |

Only asked for trees:

- **[mwparserfromhell 0.7.3](https://github.com/earwig/mwparserfromhell)**, of December 2026. It gives an element without its place in the text: the places are counted from the texts of the nodes before it.
- **[MwParserFromScratch 0.3.0-int.9-43d4b97](https://github.com/CXuesong/MwParserFromScratch)**, of January 2025: the newest commit, newer than the last version on NuGet, 0.3.0-int.8. It gives what stands in a tag of an extension, and in `<includeonly>` and the like, as one text: a call or a link in a `<ref>` is not in its tree. A program can have that text read again. It has a node for the marks of bold text, one where it begins and one where it ends, and no element with what stands between them. It has classes for tables, but its parser never makes one: a table in wikitext is plain text with links and calls in it. The blanks around a value of a template call are part of the value, so our program puts them around a new one.
- **[ParseWiki 2.0-1c67b21](https://github.com/wiki-connect/ParseWiki)**, of July 2025: the newest commit, a few days after the release 2.0. It has a list of each kind of elements, by patterns, and does not tell what stands in what. It tells no places, but the text of each call and of each footnote; the places were counted from these. It sets, adds and removes the values of a single call and writes this call anew: it did so rightly for the calls of all 15 small pages of that. It writes no page, so putting the call in its place there is left to the program that uses it.
- **[wikitextparser 4.0.7](https://github.com/5j9/wikitextparser)**, of December 2026.

## The probes

Small pages made for the first tables, for what no name stands for. Expanded text has to be MediaWiki's to the character. Who gives none, as Parsoid, has its page compared as HTML is, which tells less ("by its page"). Who writes no HTML either, but gives a page as words without markup, has these compared ("by its words"). HTML has to show the same words as the classic parser's and to have the elements named here, `strong` and `em` being as good as `b` and `i`; other elements, attributes and spaces do not count. The pages of `html-1` and `html-2` need templates. The texts are in [probes.jsonl](../parser-features/cases/probes.jsonl).

| Probe | Wiki | Asked for | Classic | Parsoid | mediawiki4s | XOWA | wikitextprocessor | wikiparser-java | Bliki | Sweble | wikiparser-node | wikiapi | mwlib | react-wikitext | WikiExtractor | wikitexthtml | scatter-wikitext-expand | rWikiText | WikiCloth | WikiOxide | wikitext2html | wikrs | wtf_wikipedia | mwparserfromhell | MwParserFromScratch | ParseWiki | wikitextparser |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `expanded-text-1` | uk | expanded text | yes | yes, by its page | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes, by its page | yes, by its page | yes, by its words | no, by its page | no, by its words | no, by its page | not asked | not asked | not asked | not asked |
| `expanded-text-2` | en | expanded text | yes | yes, by its page | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes, by its page | yes, by its page | yes, by its words | no, by its page | no, by its words | no, by its page | not asked | not asked | not asked | not asked |
| `html-1` | uk | HTML with `b` | yes | yes | yes | yes | no | yes | yes | yes | yes | cannot be asked | cannot be asked | yes | yes | yes | cannot be asked | yes | yes | cannot be asked | no | cannot be asked | no | not asked | not asked | not asked | not asked |
| `html-2` | en | HTML with `b` | yes | yes | yes | yes | no | yes | yes | yes | yes | cannot be asked | cannot be asked | yes | yes | yes | cannot be asked | yes | yes | cannot be asked | no | cannot be asked | no | not asked | not asked | not asked | not asked |
| `html-3` | en | HTML with `b` | yes | yes | yes | yes | no | yes | yes | yes | yes | cannot be asked | cannot be asked | yes | yes | yes | cannot be asked | yes | yes | cannot be asked | yes | cannot be asked | yes | not asked | not asked | not asked | not asked |
| `headings-1` | uk | HTML with `h2`, `h3`, `b`, `i` | yes | yes | yes | yes | no | yes | yes | yes | yes | cannot be asked | cannot be asked | yes | yes | yes | cannot be asked | yes | yes | cannot be asked | yes | cannot be asked | yes | not asked | not asked | not asked | not asked |
| `headings-2` | en | HTML with `h2`, `h3`, `b`, `i` | yes | yes | yes | yes | no | yes | yes | yes | yes | cannot be asked | cannot be asked | yes | yes | yes | cannot be asked | yes | yes | cannot be asked | yes | cannot be asked | yes | not asked | not asked | not asked | not asked |
| `links-1` | uk | HTML with `a[href]` | yes | yes | yes | yes | no | no | yes | yes | no | cannot be asked | cannot be asked | yes | no | no | cannot be asked | no | no | cannot be asked | no | cannot be asked | no | not asked | not asked | not asked | not asked |
| `links-2` | uk | HTML with `a[href]` | yes | yes | yes | yes | no | no | yes | yes | yes | cannot be asked | cannot be asked | yes | yes | yes | cannot be asked | yes | yes | cannot be asked | yes | cannot be asked | yes | not asked | not asked | not asked | not asked |
| `links-3` | uk | HTML with `a[href]` | yes | yes | yes | yes | no | no | yes | yes | yes | cannot be asked | cannot be asked | yes | no | no | cannot be asked | no | yes | cannot be asked | no | cannot be asked | no | not asked | not asked | not asked | not asked |
| `lists-tables-1` | uk | HTML with `ul li ul li`, `ol li` | yes | yes | yes | yes | no | yes | yes | yes | yes | cannot be asked | cannot be asked | yes | no | yes | cannot be asked | yes | yes | cannot be asked | yes | cannot be asked | no | not asked | not asked | not asked | not asked |
| `lists-tables-2` | uk | HTML with `table tr th`, `table tr td` | yes | yes | yes | yes | no | yes | yes | yes | yes | cannot be asked | cannot be asked | yes | no | yes | cannot be asked | yes | yes | cannot be asked | no | cannot be asked | no | not asked | not asked | not asked | not asked |
| `pictures-1` | uk | HTML with `a img[src=*]`, `b` | yes | yes | yes | no | no | no | yes | yes | yes | cannot be asked | cannot be asked | yes | no | no | cannot be asked | no | yes | cannot be asked | no | cannot be asked | no | not asked | not asked | not asked | not asked |
| `pictures-2` | uk | HTML with `ul li img[src=*]` | yes | yes | yes | no | no | no | no | no | yes | cannot be asked | cannot be asked | no | no | no | cannot be asked | no | no | cannot be asked | no | cannot be asked | no | not asked | not asked | not asked | not asked |
| `pictures-3` | en | HTML with `a img[src=*]` | yes | yes | yes | no | no | no | yes | yes | yes | cannot be asked | cannot be asked | yes | no | no | cannot be asked | yes | yes | cannot be asked | no | cannot be asked | no | not asked | not asked | not asked | not asked |
| `parameters-1` | uk | expanded text | yes | yes, by its page | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes, by its page | yes, by its page | yes, by its words | no, by its page | no, by its words | no, by its page | not asked | not asked | not asked | not asked |
| `parameters-2` | uk | expanded text | yes | yes, by its page | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes, by its page | yes, by its page | yes, by its words | no, by its page | no, by its words | no, by its page | not asked | not asked | not asked | not asked |
| `lua-language-1` | uk | expanded text | yes | yes, by its page | yes | yes | yes | yes | yes | no | no | no | no | no | no | no | no | no, by its page | no, by its page | no, by its words | no, by its page | no, by its words | no, by its page | not asked | not asked | not asked | not asked |
| `lua-language-2` | uk | expanded text | yes | yes, by its page | yes | yes | yes | yes | yes | no | no | no | no | no | no | no | no | no, by its page | no, by its page | no, by its words | no, by its page | no, by its words | no, by its page | not asked | not asked | not asked | not asked |
| `lua-libraries-1` | uk | expanded text | yes | yes, by its page | yes | yes | yes | yes | yes | no | no | no | no | no | no | no | no | no, by its page | no, by its page | no, by its words | no, by its page | no, by its words | no, by its page | not asked | not asked | not asked | not asked |
| `lua-libraries-2` | uk | expanded text | yes | yes, by its page | yes | yes | yes | yes | yes | no | no | no | no | no | no | no | no | no, by its page | no, by its page | no, by its words | no, by its page | no, by its words | no, by its page | not asked | not asked | not asked | not asked |
| `lua-libraries-3` | uk | expanded text | yes | yes, by its page | yes | yes | no | no | no | no | no | no | no | no | no | no | no | no, by its page | no, by its page | no, by its words | no, by its page | no, by its words | no, by its page | not asked | not asked | not asked | not asked |
| `language-rules-1` | uk | expanded text | yes | yes, by its page | yes | yes | no | no | no | no | no | no | no | no | no | no | no | no, by its page | no, by its page | no, by its words | no, by its page | no, by its words | no, by its page | not asked | not asked | not asked | not asked |
| `language-rules-2` | en | expanded text | yes | yes, by its page | yes | yes | yes | yes | yes | yes | no | yes | no | no | no | no | no | no, by its page | no, by its page | no, by its words | no, by its page | no, by its words | yes, by its page | not asked | not asked | not asked | not asked |
| `language-rules-3` | de | expanded text | yes | yes, by its page | yes | yes | no | yes | yes | no | no | no | no | no | no | no | no | no, by its page | no, by its page | no, by its words | no, by its page | no, by its words | no, by its page | not asked | not asked | not asked | not asked |
| `language-rules-4` | ar | expanded text | yes | yes, by its page | yes | no | no | no | no | no | no | no | no | no | no | no | no | no, by its page | no, by its page | no, by its words | no, by its page | no, by its words | no, by its page | not asked | not asked | not asked | not asked |
| `language-rules-5` | tr | expanded text | yes | yes, by its page | yes | yes | no | yes | yes | no | no | no | no | no | no | no | no | no, by its page | no, by its page | no, by its words | no, by its page | no, by its words | no, by its page | not asked | not asked | not asked | not asked |
| `right-to-left-1` | ar | expanded text | yes | yes, by its page | no | no | no | no | no | no | yes | no | no | no | no | no | no | no, by its page | no, by its page | no, by its words | no, by its page | no, by its words | no, by its page | not asked | not asked | not asked | not asked |
| `variants-1` | sr | HTML with `b` | yes | yes | no | yes | no | no | no | no | yes | cannot be asked | cannot be asked | no | no | no | cannot be asked | no | no | cannot be asked | no | cannot be asked | no | not asked | not asked | not asked | not asked |
| `own-names-1` | uk | expanded text | yes | yes, by its page | yes | yes | no | yes | yes | yes | yes | no | no | yes | no | no | no | no, by its page | no, by its page | yes, by its words | no, by its page | no, by its words | no, by its page | not asked | not asked | not asked | not asked |
| `own-names-2` | uk | expanded text | yes | yes, by its page | yes | yes | yes | no | no | no | yes | no | no | no | no | no | yes | no, by its page | no, by its page | no, by its words | no, by its page | no, by its words | no, by its page | not asked | not asked | not asked | not asked |

**What a program does with a parser.** For each parser that has something to call we wrote a small [program](../parser-features/programs/README.md) as its documentation shows it, and asked all the same small pages: to change, add or remove a value of a call, to read one, to give the tree, the cells of tables, the items of lists, the links to the web, the tags of HTML, and the bold and italic text. mediawiki4s's authors made the pages, 81 of them with their right answers before any parser was run, mediawiki4s too. Three, `run-tree-13` to `run-tree-15`, came after a first look at four parsers: each of the first twelve trees had a template call, so a parser that expands calls before it makes its tree could show nothing of what it has. All were asked them. mwlib, Bliki and XOWA have three right pages more by them, and mediawiki4s has all three wrong. The 36 of `run-weblinks`, `run-tags` and `run-emphasis` came on 2027-01-01, **after mediawiki4s had learned these three**: its authors knew the rules by then, so that it has them all right says less than of another parser. Nine of each twelve are the forms on the most pages, in 225 articles of nine wikis and 1,563 project pages, and three are rules that change what is found. All were written before any other parser was asked them, and count only among the parsers that read or change wikitext. The pages stand in [runs.jsonl](../parser-features/cases/runs.jsonl). MediaWiki was asked whether these are right: a changed call has to give the new value there, and the cells, items, links, tags, texts and elements are those of its page. In a change neither the blanks beside the marks of a call count nor how many blanks stand outside of it; in "all but the change as it was" every character does. But for the trees and the calls, a page is asked of with its templates put in, by whoever can expand them. "–": the parser has nothing to call for it.

**Who keeps the blanks around a value** that is changed: mwparserfromhell, wikitextparser (and wikitexthtml by it), Parsoid and mediawiki4s do by themselves. In the trees of Classic, wikiparser-node, Sweble, wikitextprocessor, XOWA and MwParserFromScratch they are part of the value, and our program puts them around the new one, as who uses these parsers would have to.

| Parser | a tree | a value | a change of a call | all but the change as it was | the cells of tables | the items of lists | the links to the web | the tags of HTML | the bold and italic texts |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| **Classic** | 3 of 15 | 15 of 15 | 15 of 15 | 13 of 13 | – | – | 11 of 12 | – | – |
| **Parsoid** | 12 of 15 | 15 of 15 | 15 of 15 | 11 of 13 | 13 of 13 | 13 of 13 | 12 of 12 | 12 of 12 | 12 of 12 |
| mediawiki4s | 9 of 15 | 15 of 15 | 15 of 15 | 13 of 13 | 13 of 13 | 13 of 13 | 12 of 12 | 12 of 12 | 12 of 12 |
| XOWA | 6 of 15 | 15 of 15 | 15 of 15 | 4 of 13 | 13 of 13 | 13 of 13 | 12 of 12 | 12 of 12 | 12 of 12 |
| wikitext&#8203;processor | 13 of 15 | 15 of 15 | 15 of 15 | 2 of 13 | 12 of 13 | 13 of 13 | 10 of 12 | 12 of 12 | 12 of 12 |
| Bliki | 3 of 15 | 14 of 15 | – | – | 11 of 13 | 13 of 13 | 12 of 12 | 12 of 12 | 11 of 12 |
| Sweble | 11 of 15 | 15 of 15 | 15 of 15 | 13 of 13 | 13 of 13 | 13 of 13 | 12 of 12 | 11 of 12 | 12 of 12 |
| wikiparser-node | 15 of 15 | 15 of 15 | 15 of 15 | 13 of 13 | 13 of 13 | 13 of 13 | 12 of 12 | 12 of 12 | 11 of 12 |
| wikiapi | 15 of 15 | 15 of 15 | 15 of 15 | 13 of 13 | 12 of 13 | 13 of 13 | 11 of 12 | 12 of 12 | 12 of 12 |
| mwlib | 5 of 15 | 13 of 15 | – | – | 13 of 13 | 13 of 13 | 11 of 12 | 11 of 12 | 10 of 12 |
| react-wikitext | 15 of 15 | 15 of 15 | – | – | 13 of 13 | 13 of 13 | 12 of 12 | 12 of 12 | 12 of 12 |
| WikiExtractor | – | 13 of 15 | – | – | – | – | – | – | – |
| wikitext&#8203;html | 12 of 15 | 15 of 15 | 15 of 15 | 9 of 13 | 12 of 13 | 13 of 13 | 11 of 12 | 12 of 12 | 12 of 12 |
| scatter-wikitext-expand | 1 of 15 | – | – | – | – | – | – | – | – |
| rWikiText | – | 15 of 15 | 14 of 15 | 0 of 13 | – | – | – | – | – |
| WikiCloth | – | 12 of 15 | – | – | – | – | 8 of 12 | 8 of 12 | – |
| WikiOxide | 2 of 15 | 15 of 15 | – | – | – | – | 12 of 12 | – | – |
| wikrs | 2 of 15 | – | – | – | 5 of 13 | 2 of 13 | 7 of 12 | – | 9 of 12 |
| wtf_wikipedia | 2 of 15 | 12 of 15 | – | – | 6 of 13 | 2 of 13 | 8 of 12 | – | 10 of 12 |
| mwparserfromhell | 15 of 15 | 15 of 15 | 15 of 15 | 13 of 13 | 10 of 13 | 1 of 13 | 12 of 12 | 11 of 12 | 11 of 12 |
| MwParserFromScratch | 8 of 15 | 15 of 15 | 15 of 15 | 13 of 13 | 0 of 13 | 11 of 13 | 10 of 12 | 11 of 12 | 10 of 12 |
| ParseWiki | 2 of 15 | 13 of 15 | – | – | – | – | 6 of 12 | – | – |
| wikitext&#8203;parser | 15 of 15 | 15 of 15 | 15 of 15 | 13 of 13 | 12 of 13 | 13 of 13 | 10 of 12 | 11 of 12 | 12 of 12 |

<details>
<summary>Each of these pages</summary>

| Page | Classic | Parsoid | mediawiki4s | XOWA | wikitextprocessor | Bliki | Sweble | wikiparser-node | wikiapi | mwlib | react-wikitext | WikiExtractor | wikitexthtml | scatter-wikitext-expand | rWikiText | WikiCloth | WikiOxide | wikrs | wtf_wikipedia | mwparserfromhell | MwParserFromScratch | ParseWiki | wikitextparser |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `run-tree-1` | yes | yes | yes | yes | yes | no | yes | yes | yes | yes | yes | – | yes | yes | – | – | yes | no | yes | yes | yes | yes | yes |
| `run-tree-2` | no | no | yes | no | yes | no | no | yes | yes | no | yes | – | yes | no | – | – | no | no | no | yes | yes | no | yes |
| `run-tree-3` | no | yes | no | no | yes | no | yes | yes | yes | no | yes | – | yes | no | – | – | no | no | no | yes | no | no | yes |
| `run-tree-4` | no | yes | no | no | yes | no | yes | yes | yes | no | yes | – | yes | no | – | – | no | no | no | yes | no | no | yes |
| `run-tree-5` | no | yes | yes | no | no | no | no | yes | yes | no | yes | – | no | no | – | – | no | no | no | yes | yes | no | yes |
| `run-tree-6` | no | yes | yes | no | yes | no | no | yes | yes | no | yes | – | yes | no | – | – | no | no | no | yes | no | no | yes |
| `run-tree-7` | yes | no | yes | yes | yes | no | yes | yes | yes | yes | yes | – | no | no | – | – | no | no | no | yes | yes | no | yes |
| `run-tree-8` | no | yes | yes | no | yes | no | yes | yes | yes | no | yes | – | yes | no | – | – | no | no | no | yes | yes | no | yes |
| `run-tree-9` | no | yes | yes | no | yes | no | yes | yes | yes | no | yes | – | yes | no | – | – | yes | no | no | yes | yes | yes | yes |
| `run-tree-10` | no | yes | no | no | yes | no | yes | yes | yes | no | yes | – | yes | no | – | – | no | no | no | yes | no | no | yes |
| `run-tree-11` | no | yes | yes | no | yes | no | yes | yes | yes | no | yes | – | yes | no | – | – | no | no | no | yes | yes | no | yes |
| `run-tree-12` | yes | no | yes | yes | no | no | yes | yes | yes | no | yes | – | no | no | – | – | no | no | no | yes | yes | no | yes |
| `run-tree-13` | no | yes | no | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | no | – | – | no | yes | no | yes | no | no | yes |
| `run-tree-14` | no | yes | no | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | no | – | – | no | yes | yes | yes | no | no | yes |
| `run-tree-15` | no | yes | no | yes | yes | yes | no | yes | yes | yes | yes | – | yes | no | – | – | no | no | no | yes | no | no | yes |
| `run-read-1` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | yes | yes | – | yes | yes | yes | yes | yes |
| `run-read-2` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | yes | yes | – | yes | yes | yes | yes | yes |
| `run-read-3` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | yes | yes | – | yes | yes | yes | yes | yes |
| `run-read-4` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | yes | yes | – | yes | yes | yes | yes | yes |
| `run-read-5` | yes | yes | yes | yes | yes | no | yes | yes | yes | no | yes | yes | yes | – | yes | no | yes | – | no | yes | yes | yes | yes |
| `run-read-6` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | no | yes | – | yes | yes | yes | yes | yes |
| `run-read-7` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | no | yes | – | yes | yes | yes | yes | yes |
| `run-read-8` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | yes | yes | – | yes | yes | yes | yes | yes |
| `run-read-9` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | yes | yes | – | yes | yes | yes | yes | yes |
| `run-read-10` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | yes | yes | – | yes | yes | yes | yes | yes |
| `run-read-11` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | yes | yes | – | no | yes | yes | yes | yes |
| `run-read-12` | yes | yes | yes | yes | yes | yes | yes | yes | yes | no | yes | yes | yes | – | yes | yes | yes | – | yes | yes | yes | yes | yes |
| `run-read-13` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | no, failed | yes | – | yes | yes | yes | – | yes | yes | yes | no, failed | yes |
| `run-read-14` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | no, failed | yes | – | yes | yes | yes | – | no, failed | yes | yes | yes | yes |
| `run-read-15` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | yes | yes | – | yes | yes | yes | no | yes |
| `run-change-1` | yes | yes | yes | yes | yes | – | yes | yes | yes | – | – | – | yes | – | yes | – | – | – | – | yes | yes | – | yes |
| `run-change-2` | yes | yes | yes | yes | yes | – | yes | yes | yes | – | – | – | yes | – | yes | – | – | – | – | yes | yes | – | yes |
| `run-change-3` | yes | yes | yes | yes | yes | – | yes | yes | yes | – | – | – | yes | – | yes | – | – | – | – | yes | yes | – | yes |
| `run-change-4` | yes | yes | yes | yes | yes | – | yes | yes | yes | – | – | – | yes | – | yes | – | – | – | – | yes | yes | – | yes |
| `run-change-5` | yes | yes | yes | yes | yes | – | yes | yes | yes | – | – | – | yes | – | yes | – | – | – | – | yes | yes | – | yes |
| `run-change-6` | yes | yes | yes | yes | yes | – | yes | yes | yes | – | – | – | yes | – | yes | – | – | – | – | yes | yes | – | yes |
| `run-change-7` | yes | yes | yes | yes | yes | – | yes | yes | yes | – | – | – | yes | – | yes | – | – | – | – | yes | yes | – | yes |
| `run-change-8` | yes | yes | yes | yes | yes | – | yes | yes | yes | – | – | – | yes | – | yes | – | – | – | – | yes | yes | – | yes |
| `run-change-9` | yes | yes | yes | yes | yes | – | yes | yes | yes | – | – | – | yes | – | yes | – | – | – | – | yes | yes | – | yes |
| `run-change-10` | yes | yes | yes | yes | yes | – | yes | yes | yes | – | – | – | yes | – | yes | – | – | – | – | yes | yes | – | yes |
| `run-change-11` | yes | yes | yes | yes | yes | – | yes | yes | yes | – | – | – | yes | – | yes | – | – | – | – | yes | yes | – | yes |
| `run-change-12` | yes | yes | yes | yes | yes | – | yes | yes | yes | – | – | – | yes | – | yes | – | – | – | – | yes | yes | – | yes |
| `run-change-13` | yes | yes | yes | yes | yes | – | yes | yes | yes | – | – | – | yes | – | yes | – | – | – | – | yes | yes | – | yes |
| `run-change-14` | yes | yes | yes | yes | yes | – | yes | yes | yes | – | – | – | yes | – | yes | – | – | – | – | yes | yes | – | yes |
| `run-change-15` | yes | yes | yes | yes | yes | – | yes | yes | yes | – | – | – | yes | – | no | – | – | – | – | yes | yes | – | yes |
| `run-stays-1` | yes | no | yes | no | no | – | yes | yes | yes | – | – | – | no | – | no | – | – | – | – | yes | yes | – | yes |
| `run-stays-2` | yes | yes | yes | no | no | – | yes | yes | yes | – | – | – | yes | – | no | – | – | – | – | yes | yes | – | yes |
| `run-stays-3` | yes | yes | yes | no | no | – | yes | yes | yes | – | – | – | yes | – | no | – | – | – | – | yes | yes | – | yes |
| `run-stays-4` | yes | yes | yes | yes | no | – | yes | yes | yes | – | – | – | yes | – | no, failed | – | – | – | – | yes | yes | – | yes |
| `run-stays-5` | yes | yes | yes | yes | no | – | yes | yes | yes | – | – | – | yes | – | no | – | – | – | – | yes | yes | – | yes |
| `run-stays-6` | yes | yes | yes | no | no | – | yes | yes | yes | – | – | – | yes | – | no | – | – | – | – | yes | yes | – | yes |
| `run-stays-7` | yes | yes | yes | yes | no | – | yes | yes | yes | – | – | – | yes | – | no | – | – | – | – | yes | yes | – | yes |
| `run-stays-8` | yes | yes | yes | yes | no | – | yes | yes | yes | – | – | – | no | – | no | – | – | – | – | yes | yes | – | yes |
| `run-stays-9` | yes | yes | yes | no | no | – | yes | yes | yes | – | – | – | no | – | no | – | – | – | – | yes | yes | – | yes |
| `run-stays-10` | yes | yes | yes | no | no | – | yes | yes | yes | – | – | – | yes | – | no | – | – | – | – | yes | yes | – | yes |
| `run-stays-11` | yes | no, failed | yes | no | yes | – | yes | yes | yes | – | – | – | yes | – | no, failed | – | – | – | – | yes | yes | – | yes |
| `run-stays-12` | yes | yes | yes | no | yes | – | yes | yes | yes | – | – | – | yes | – | no | – | – | – | – | yes | yes | – | yes |
| `run-stays-13` | yes | yes | yes | no | no | – | yes | yes | yes | – | – | – | no | – | no | – | – | – | – | yes | yes | – | yes |
| `run-tables-1` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | yes | yes | yes | no | – | yes |
| `run-tables-2` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | yes | yes | yes | no | – | yes |
| `run-tables-3` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | no | no | no | no | – | yes |
| `run-tables-4` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | yes | yes | yes | no | – | yes |
| `run-tables-5` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | no | no | yes | no | – | yes |
| `run-tables-6` | – | yes | yes | yes | yes | no | yes | yes | no | yes | yes | – | yes | – | – | – | – | no | yes | yes | no | – | yes |
| `run-tables-7` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | no | no | yes | no | – | yes |
| `run-tables-8` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | no | – | – | – | – | yes | no | no | no | – | no |
| `run-tables-9` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | yes | yes | yes | no | – | yes |
| `run-tables-10` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | no | yes | yes | no | – | yes |
| `run-tables-11` | – | yes | yes | yes | no | no | yes | yes | yes | yes | yes | – | yes | – | – | – | – | no | no | no | no | – | yes |
| `run-tables-12` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | no | no | yes | no | – | yes |
| `run-tables-13` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | no | no | yes | no | – | yes |
| `run-lists-1` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | yes | yes | no | yes | – | yes |
| `run-lists-2` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | no | no | no | yes | – | yes |
| `run-lists-3` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | yes | no | no | yes | – | yes |
| `run-lists-4` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | no | no | no | no | – | yes |
| `run-lists-5` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | no | no | no | yes | – | yes |
| `run-lists-6` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | no | no | no | yes | – | yes |
| `run-lists-7` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | no | yes | no | yes | – | yes |
| `run-lists-8` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | no | no | no | yes | – | yes |
| `run-lists-9` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | no | no | no | yes | – | yes |
| `run-lists-10` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | no | no | no | yes | – | yes |
| `run-lists-11` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | no | no | yes | no | – | yes |
| `run-lists-12` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | no | no | no | yes | – | yes |
| `run-lists-13` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | no | no | no | yes | – | yes |
| `run-weblinks-1` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | yes | yes | yes | yes | yes | yes | yes | yes |
| `run-weblinks-2` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | no | yes | no | no | yes | yes | no | yes |
| `run-weblinks-3` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | yes | yes | yes | yes | yes | yes | no | yes |
| `run-weblinks-4` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | no | yes | no | no | yes | yes | no | yes |
| `run-weblinks-5` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | yes | yes | yes | yes | yes | yes | yes | yes |
| `run-weblinks-6` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | yes | yes | yes | yes | yes | no | no | yes |
| `run-weblinks-7` | yes | yes | yes | yes | no | yes | yes | yes | yes | yes | yes | – | yes | – | – | yes | yes | yes | yes | yes | yes | yes | yes |
| `run-weblinks-8` | no | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | yes | yes | yes | yes | yes | yes | yes | yes |
| `run-weblinks-9` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | yes | yes | yes | yes | yes | yes | yes | yes |
| `run-weblinks-10` | yes | yes | yes | yes | no | yes | yes | yes | no | no | yes | – | no | – | – | no | yes | no | no | yes | no | no | no |
| `run-weblinks-11` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | no | yes | no | no | yes | yes | no | no |
| `run-weblinks-12` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | yes | yes | no | yes | yes | yes | yes | yes |
| `run-tags-1` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | yes | – | – | – | yes | yes | – | yes |
| `run-tags-2` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | yes | – | – | – | yes | yes | – | yes |
| `run-tags-3` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | no | – | – | – | yes | yes | – | yes |
| `run-tags-4` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | yes | – | – | – | yes | yes | – | yes |
| `run-tags-5` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | yes | – | – | – | yes | yes | – | yes |
| `run-tags-6` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | no | – | – | – | yes | yes | – | yes |
| `run-tags-7` | – | yes | yes | yes | yes | yes | yes | yes | yes | no | yes | – | yes | – | – | yes | – | – | – | yes | yes | – | yes |
| `run-tags-8` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | yes | – | – | – | yes | yes | – | yes |
| `run-tags-9` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | no | – | – | – | yes | yes | – | yes |
| `run-tags-10` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | yes | – | – | – | yes | yes | – | no |
| `run-tags-11` | – | yes | yes | yes | yes | yes | no | yes | yes | yes | yes | – | yes | – | – | yes | – | – | – | yes | no | – | yes |
| `run-tags-12` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | no | – | – | – | no | yes | – | yes |
| `run-emphasis-1` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | yes | yes | yes | yes | – | yes |
| `run-emphasis-2` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | yes | yes | yes | yes | – | yes |
| `run-emphasis-3` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | yes | yes | yes | yes | – | yes |
| `run-emphasis-4` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | yes | yes | yes | yes | – | yes |
| `run-emphasis-5` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | yes | yes | yes | yes | – | yes |
| `run-emphasis-6` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | yes | yes | yes | yes | – | yes |
| `run-emphasis-7` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | yes | yes | yes | yes | – | yes |
| `run-emphasis-8` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | yes | yes | yes | yes | – | yes |
| `run-emphasis-9` | – | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | – | yes | – | – | – | – | yes | yes | yes | yes | – | yes |
| `run-emphasis-10` | – | yes | yes | yes | yes | yes | yes | no | yes | yes | yes | – | yes | – | – | – | – | no | no | no | no | – | yes |
| `run-emphasis-11` | – | yes | yes | yes | yes | no | yes | yes | yes | no | yes | – | yes | – | – | – | – | no | no | yes | no | – | yes |
| `run-emphasis-12` | – | yes | yes | yes | yes | yes | yes | yes | yes | no | yes | – | yes | – | – | – | – | no | yes | yes | yes | – | yes |

</details>

## All names

The states of mediawiki4s:

| State | Names | Meaning |
| --- | --- | --- |
| yes | 135 | every answer is MediaWiki's, to the character for the made-up cases ([how the others are compared](#the-pages-of-our-tests)) |
| partly n/m | 24 | n of m answers are |
| no | 26 | none is |
| no, says so | 37 | the judge lacks the name, so nothing was compared; mediawiki4s tells that it lacks it |
| not measured | 7 | no judge and it tells nothing, or fewer than 3 cases |

**Silent** is an answer that is not MediaWiki's while mediawiki4s tells no problem. All others that differ are told (`Problem`), so a caller knows of them.

What the page does not say is that a name is right in every case. A "yes" stands for its cases, at least 3, asked on a Ukrainian and partly on an English wiki. A case in which MediaWiki does not run the name and leaves its call in the text is a control: it counts only when mediawiki4s differs. The numbers of a wiki (`numberofedits`) are made up, and mediawiki4s is told them.

Of a switch, "yes" means that it is taken out of the text, that the page looks the same, and that `Rendered.switches` tells of it. Some change nothing in the page itself (`noindex`, `hiddencat`, `nogallery`, `newsectionlink`): what the wiki does with them is left to the caller.

### Tags

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | mediawiki4s, as classic |
| --- | --- | --- | --- | --- | --- |
| `abschnitt` | 3 | 0.1% (334, dewikisource) | lacks it | lacks it | no, says so |
| `article-guidance` | 15 | – | lacks it | lacks it | no, says so |
| `categorytree` | 33 | 0.5% (1,491, hewikisource) | judge | same text 1/3 | no |
| `ce` | 33 | <0.1% (7, kawiki) | judge | same | yes |
| `charinsert` | 33 | – | lacks it | lacks it | no, says so |
| `chem` | 33 | 0.2% (366, kawiki) | judge | same | yes |
| `dynamicpagelist` | 7 | <0.1% (1, enwikisource) | lacks it | lacks it | no, says so |
| `gallery` | 33 | 5.7% (23,290, hewiki) | judge | same | yes |
| `graph` | 33 | 5.8% (1,731, crhwiki) | lacks it | lacks it | no, says so |
| `hiero` | 33 | 0.5% (864, thwiki) | lacks it | lacks it | no, says so |
| `imagemap` | 33 | 67% (20,024, crhwiki) | judge | same text 3/3 | yes |
| `indicator` | 33 | >99.9% (34,967, enwikivoyage) | judge | same text 1/3 | partly 102/104, **silent** |
| `inputbox` | 33 | 3.0% (691, bnwikisource) | judge | same | no |
| `langconvert` | 33 | – | judge | same | no |
| `languages` | 4 | – | lacks it | lacks it | no, says so |
| `mapframe` | 33 | 23% (163,816, trwiki) | judge | not measured | partly 473/484 |
| `maplink` | 33 | 84% (29,551, enwikivoyage) | judge | not measured | partly 255/275, **silent** |
| `math` | 33 | 88% (1,180,961, arwiki) | judge | same | yes |
| `nowiki` | 33 | 99.4% (7,226,350, enwiki) | judge | same | yes |
| `page-collection` | 33 | – | lacks it | lacks it | no, says so |
| `pagelist` | 7 | – | lacks it | lacks it | no, says so |
| `pagequality` | 7 | – | lacks it | lacks it | no, says so |
| `pages` | 7 | 95% (533,506, frwikisource) | lacks it | lacks it | no, says so |
| `phonos` | 33 | 39% (329,400, plwiktionary) | lacks it | lacks it | no, says so |
| `poem` | 33 | 49% (11,542, bnwikisource) | judge | same | yes |
| `pre` | 33 | 32% (3,305,373, enwiktionary) | judge | same | yes |
| `quiz` | 3 | – | lacks it | lacks it | no, says so |
| `ref` | 33 | >99.9% (34,966, enwikivoyage) | judge | differs 1/4 | yes |
| `references` | 33 | 95% (1,273,393, arwiki) | judge | same text 3/3 | yes |
| `rss` | 1 | – | lacks it | lacks it | no, says so |
| `score` | 33 | 3.8% (51,169, arwiki) | lacks it | lacks it | no, says so |
| `section` | 33 | 63% (355,147, frwikisource) | lacks it | lacks it | no, says so |
| `source` | 33 | 85% (1,137,919, arwiki) | judge | same | no |
| `syntaxhighlight` | 33 | 34% (177,236, jawiktionary) | judge | same | no |
| `templatedata` | 33 | 71% (292,538, hewiki) | judge | same | no |
| `templatestyles` | 33 | 100% (23,378, bnwikisource) | judge | same | yes |
| `timeline` | 33 | 4.9% (70,394, ukwiki) | lacks it | lacks it | no, says so |
| `קטע` | 2 | 62% (171,641, hewikisource) | lacks it | lacks it | no, says so |

### Text

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | mediawiki4s, as classic |
| --- | --- | --- | --- | --- | --- |
| `!` | 33 | >99.9% (34,950, enwikivoyage) | judge | same | yes |
| `=` | 33 | 84% (1,124,314, arwiki) | judge | same | yes |
| `anchorencode` | 33 | 54% (830,834, jawiki) | judge | same | yes |
| `bidi` | 33 | – | judge | same | no |
| `formal` | 33 | – | judge | same | no |
| `isbn` | 33 | 24% (200,453, plwiktionary) | judge | same | no |
| `lc` | 33 | >99.9% (711,678, srwiki) | judge | same | yes |
| `lcfirst` | 33 | 69% (43,570, ukwiktionary) | judge | same | yes |
| `padleft` | 33 | 74% (1,126,804, jawiki) | judge | same | yes |
| `padright` | 33 | 4.3% (58,316, arwiki) | judge | same | yes |
| `rel2abs` | 33 | 92% (515,565, frwikisource) | judge | same | yes |
| `special` | 33 | <0.1% (65, enwiktionary) | judge | same | no |
| `speciale` | 33 | – | judge | same | no |
| `tag` | 33 | 99% (1,326,067, arwiki) | judge | same | yes |
| `titleparts` | 33 | >99.9% (1,276,784, dewiktionary) | judge | same | yes |
| `uc` | 33 | 58% (834,223, ukwiki) | judge | same | yes |
| `ucfirst` | 33 | 98% (826,606, plwiktionary) | judge | same | yes |
| `urlencode` | 33 | >99.9% (23,370, bnwikisource) | judge | same | yes |

### Other

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | mediawiki4s, as classic |
| --- | --- | --- | --- | --- | --- |
| `PAGEBANNER` | 2 | – | judge | not measured | yes |
| `assessment` | 5 | 92% (32,333, enwikivoyage) | judge | not measured | yes |
| `babel` | 33 | – | lacks it | lacks it | no, says so |
| `categorytree` | 33 | 2.5% (13,113, jawiktionary) | judge | same | no |
| `chart` | 33 | 0.1% (4,232, dewiki) | lacks it | lacks it | no, says so |
| `coordinates` | 18 | 87% (30,496, enwikivoyage) | judge | not measured | yes |
| `dd2dms` | 1 | – | lacks it | lacks it | no, says so |
| `deg2dd` | 1 | – | lacks it | lacks it | no, says so |
| `geoLink` | 1 | – | lacks it | lacks it | no, says so |
| `insider` | 1 | 0.2% (86, enwikivoyage) | judge | not measured | yes |
| `lqtpagelimit` | 2 | – | lacks it | lacks it | no, says so |
| `mentor` | 17 | – | lacks it | lacks it | no, says so |
| `related` | 16 | 2.5% (874, enwikivoyage) | judge | not measured | yes |
| `target` | 33 | – | lacks it | lacks it | no, says so |
| `useliquidthreads` | 2 | – | lacks it | lacks it | no, says so |

### Addresses and links

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | mediawiki4s, as classic |
| --- | --- | --- | --- | --- | --- |
| `articlepath` | 33 | – | judge | same | yes |
| `canonicalurl` | 33 | 54% (168,945, dewikisource) | judge | same | yes |
| `canonicalurle` | 33 | <0.1% (5, jawiki) | judge | same | yes |
| `filepath` | 33 | 39% (276,722, trwiki) | judge | same | partly 196/207 |
| `fullurl` | 33 | 85% (1,145,052, arwiki) | judge | same | yes |
| `fullurle` | 33 | 2.6% (35,429, arwiki) | judge | same | yes |
| `interlanguagelink` | 33 | <0.1% (752, enwiki) | judge | same | no |
| `interwikilink` | 33 | <0.1% (839, dewiki) | judge | same | no |
| `localurl` | 33 | 23% (72,937, dewikisource) | judge | same | yes |
| `localurle` | 33 | <0.1% (8, bnwiki) | judge | same | yes |
| `noexternallanglinks` | 33 | <0.1% (9, jawiki) | judge | not measured | yes |
| `scriptpath` | 33 | <0.1% (80, jawiki) | judge | same | yes |
| `server` | 33 | 23% (72,937, dewikisource) | judge | differs 1/5 | yes |
| `servername` | 33 | 6.4% (26,272, hewiki) | judge | same | yes |
| `stylepath` | 33 | – | judge | same | no |

### Titles and namespaces

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | mediawiki4s, as classic |
| --- | --- | --- | --- | --- | --- |
| `basepagename` | 33 | 90% (357,453, ukwikisource) | judge | same | partly 10/11, **silent** |
| `basepagenamee` | 33 | <0.1% (289, jawiki) | judge | same | partly 8/9, **silent** |
| `fullpagename` | 33 | 82% (1,095,847, arwiki) | judge | same | partly 15/16, **silent** |
| `fullpagenamee` | 33 | >99.9% (34,967, enwikivoyage) | judge | same | partly 10/11, **silent** |
| `namespace` | 33 | >99.9% (34,979, enwikivoyage) | judge | same | yes |
| `namespacee` | 33 | 8.3% (130,624, zhwiki) | judge | same | yes |
| `namespacenumber` | 33 | >99.9% (1,276,787, dewiktionary) | judge | same | yes |
| `ns` | 33 | >99.9% (34,979, enwikivoyage) | judge | same | yes |
| `nse` | 33 | – | judge | same | yes |
| `pagename` | 33 | >99.9% (1,277,125, dewiktionary) | judge | same | partly 22/23, **silent** |
| `pagenamee` | 33 | 29% (924,764, dewiki) | judge | same | partly 11/12, **silent** |
| `rootpagename` | 33 | 35% (138,552, ukwikisource) | judge | same | partly 7/8, **silent** |
| `rootpagenamee` | 33 | <0.1% (24, hiwiki) | judge | same | partly 8/9, **silent** |
| `subjectpagename` | 33 | 5.7% (182,016, dewiki) | judge | same | partly 10/11, **silent** |
| `subjectpagenamee` | 33 | 9.8% (30,763, dewikisource) | judge | same | partly 8/9, **silent** |
| `subjectspace` | 33 | 18% (31,280, hiwiki) | judge | same | yes |
| `subjectspacee` | 33 | <0.1% (6, ukwiki) | judge | same | yes |
| `subpagename` | 33 | 99.8% (23,321, bnwikisource) | judge | same | partly 12/13, **silent** |
| `subpagenamee` | 33 | <0.1% (9, bnwiki) | judge | same | partly 9/10, **silent** |
| `talkpagename` | 33 | 17% (30,516, hiwiki) | judge | same | partly 10/11, **silent** |
| `talkpagenamee` | 33 | <0.1% (457, enwiki) | judge | same | partly 8/9, **silent** |
| `talkspace` | 33 | 18% (31,250, hiwiki) | judge | same | yes |
| `talkspacee` | 33 | – | judge | same | yes |

### Languages

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | mediawiki4s, as classic |
| --- | --- | --- | --- | --- | --- |
| `bcp47` | 33 | – | judge | same | no |
| `commaSeparatedList` | 33 | – | lacks it | lacks it | no, says so |
| `contentlanguage` | 33 | >99.9% (34,967, enwikivoyage) | judge | same | yes |
| `dir` | 33 | 0.6% (570, arwikisource) | judge | same | no |
| `directionmark` | 33 | <0.1% (1, jawiki) | judge | same | no |
| `formatnum` | 33 | 96% (1,075,819, fawiki) | judge | same | yes |
| `gender` | 33 | <0.1% (966, ukwiki) | judge | same | partly 40/72 |
| `grammar` | 33 | 1.0% (2,648, hewikisource) | judge | same | yes |
| `int` | 33 | >99.9% (846,716, plwiktionary) | judge | same | partly 36/37 |
| `isin` | 1 | 93% (32,674, enwikivoyage) | judge | not measured | yes |
| `language` | 33 | 44% (595,207, arwiki) | judge | same | yes |
| `numberofwikis` | 33 | – | lacks it | lacks it | no, says so |
| `pagelanguage` | 33 | 0.4% (1,819, hewiki) | judge | same | no |
| `plural` | 33 | 67% (20,011, crhwiki) | judge | same | yes |
| `uic` | 33 | <0.1% (1, hewiki) | lacks it | lacks it | no, says so |
| `userlanguage` | 33 | <0.1% (600, dewiki) | judge | same | no |

### Dates and times

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | mediawiki4s, as classic |
| --- | --- | --- | --- | --- | --- |
| `calendar` | 1 | – | lacks it | lacks it | no, says so |
| `currentday` | 33 | 21% (275,892, arwiki) | judge | same | yes |
| `currentday2` | 33 | 3.8% (27,090, srwiki) | judge | same | yes |
| `currentdayname` | 33 | <0.1% (15, bnwiki) | judge | same | yes |
| `currentdow` | 33 | <0.1% (92, ukwiki) | judge | same | yes |
| `currenthour` | 33 | 0.5% (1,014, bnwiki) | judge | same | yes |
| `currentmonth` | 33 | 21% (284,690, arwiki) | judge | same | yes |
| `currentmonth1` | 33 | 0.4% (11,626, dewiki) | judge | same | yes |
| `currentmonthabbrev` | 33 | <0.1% (18, zhwiki) | judge | same | yes |
| `currentmonthname` | 33 | 17% (29,879, hiwiki) | judge | same | yes |
| `currentmonthnamegen` | 33 | 0.1% (1,567, ukwiki) | judge | same | yes |
| `currenttime` | 33 | 9.8% (30,769, dewikisource) | judge | same | yes |
| `currenttimestamp` | 33 | 2.3% (166,512, enwiki) | judge | same | yes |
| `currentweek` | 33 | <0.1% (133, enwiki) | judge | same | yes |
| `currentyear` | 33 | 33% (1,051,664, dewiki) | judge | same | yes |
| `formatdate` | 33 | 15% (1,537,580, enwiktionary) | judge | same | yes |
| `localday` | 33 | 1.7% (53,000, dewiki) | judge | same | yes |
| `localday2` | 33 | 8.1% (57,786, srwiki) | judge | same | yes |
| `localdayname` | 33 | <0.1% (10, hewikisource) | judge | same | yes |
| `localdow` | 33 | – | judge | same | yes |
| `localhour` | 33 | <0.1% (1, thwiki) | judge | same | yes |
| `localmonth` | 33 | 8.1% (57,793, srwiki) | judge | same | yes |
| `localmonth1` | 33 | 0.9% (6,579, srwiki) | judge | same | yes |
| `localmonthabbrev` | 33 | – | judge | same | yes |
| `localmonthname` | 33 | 0.2% (6,464, dewiki) | judge | same | yes |
| `localmonthnamegen` | 33 | <0.1% (7, ukwiki) | judge | same | yes |
| `localtime` | 33 | <0.1% (3, dewiki) | judge | same | yes |
| `localtimestamp` | 33 | <0.1% (610, dewiki) | judge | same | yes |
| `localweek` | 33 | <0.1% (73, enwiki) | judge | same | yes |
| `localyear` | 33 | 8.7% (61,950, srwiki) | judge | same | yes |
| `time` | 33 | 68% (1,037,697, jawiki) | judge | same | partly 86/96 |
| `timef` | 33 | <0.1% (1, thwiki) | judge | same | yes |
| `timefl` | 33 | 1.3% (41,329, dewiki) | judge | same | yes |
| `timel` | 33 | 44% (1,398,868, dewiki) | judge | same | yes |

### The page and its revision

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | mediawiki4s, as classic |
| --- | --- | --- | --- | --- | --- |
| `cascadingsources` | 33 | – | judge | same | no |
| `categorysort` | 33 | – | judge | same | no |
| `contentmodel` | 33 | – | judge | same | no |
| `defaultsort` | 33 | >99.9% (10,486,159, enwiktionary) | judge | differs 1/3 | yes |
| `displaytitle` | 33 | >99.9% (10,483,094, enwiktionary) | judge | same | yes |
| `pageid` | 33 | 0.8% (24,124, dewiki) | judge | same | no |
| `pagesize` | 33 | 29% (456,270, zhwiki) | judge | same | yes |
| `pendingchangelevel` | 4 | <0.1% (60, hiwiki) | lacks it | lacks it | no, says so |
| `protectionexpiry` | 33 | 0.9% (13,932, jawiki) | judge | same | yes |
| `protectionlevel` | 33 | 90% (356,062, ukwikisource) | judge | same | yes |
| `revisionday` | 33 | 0.3% (4,640, jawiki) | judge | same | yes |
| `revisionday2` | 33 | 13% (39,333, dewikisource) | judge | same | yes |
| `revisionid` | 33 | 100% (10,486,259, enwiktionary) | judge | same | yes |
| `revisionmonth` | 33 | 13% (39,333, dewikisource) | judge | same | yes |
| `revisionmonth1` | 33 | <0.1% (5, dewikisource) | judge | same | yes |
| `revisionsize` | 33 | 67% (20,007, crhwiki) | judge | differs 3/5 | yes |
| `revisiontimestamp` | 33 | 0.8% (3,370, hewiki) | judge | same | yes |
| `revisionuser` | 33 | 0.2% (308, bnwiki) | judge | same | partly 4/5 |
| `revisionyear` | 33 | 13% (39,338, dewikisource) | judge | same | yes |
| `shortdesc` | 1 | 94% (6,861,566, enwiki) | judge | not measured | yes |
| `translatablepage` | 4 | – | lacks it | lacks it | no, says so |
| `translation` | 4 | – | lacks it | lacks it | no, says so |

### The wiki

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | mediawiki4s, as classic |
| --- | --- | --- | --- | --- | --- |
| `currentversion` | 33 | <0.1% (1, bnwiki) | judge | same | no |
| `numberingroup` | 33 | <0.1% (1, arwiki) | judge | same | yes |
| `numberofactiveusers` | 33 | <0.1% (3, bnwiki) | judge | same | yes |
| `numberofadmins` | 33 | <0.1% (3, bnwiki) | judge | same | yes |
| `numberofarticles` | 33 | <0.1% (142, fawiki) | judge | same | partly 13/16 |
| `numberofedits` | 33 | <0.1% (2, bnwiki) | judge | same | yes |
| `numberoffiles` | 33 | <0.1% (141, fawiki) | judge | same | yes |
| `numberofpages` | 33 | <0.1% (5,595, enwiki) | judge | same | yes |
| `numberofusers` | 33 | <0.1% (141, fawiki) | judge | same | yes |
| `pagesincategory` | 33 | 92% (32,333, enwikivoyage) | judge | same | no |
| `sitename` | 33 | 0.8% (55,928, enwiki) | judge | same | yes |

### Conditions and calculation

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | mediawiki4s, as classic |
| --- | --- | --- | --- | --- | --- |
| `expr` | 33 | 93% (290,385, dewikisource) | judge | same | yes |
| `if` | 33 | 100% (1,277,130, dewiktionary) | judge | same | yes |
| `ifeq` | 33 | >99.9% (846,748, plwiktionary) | judge | same | yes |
| `iferror` | 33 | 96% (1,289,793, arwiki) | judge | same | yes |
| `ifexist` | 33 | >99.9% (846,748, plwiktionary) | judge | same | yes |
| `ifexpr` | 33 | 99.4% (7,225,017, enwiki) | judge | same | yes |
| `switch` | 33 | >99.9% (846,748, plwiktionary) | judge | same | yes |

### Modules and Wikidata

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | mediawiki4s, as classic |
| --- | --- | --- | --- | --- | --- |
| `invoke` | 33 | 100% (10,486,259, enwiktionary) | judge | same | partly 1092/1110, **silent** |
| `property` | 33 | >99.9% (34,967, enwikivoyage) | judge | not measured | yes |
| `statements` | 33 | 36% (516,275, ukwiki) | judge | not measured | yes |
| `wbreponame` | 33 | – | judge | not measured | not measured |

### Parts of other pages

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | mediawiki4s, as classic |
| --- | --- | --- | --- | --- | --- |
| `lst` | 33 | 50% (138,628, hewikisource) | lacks it | lacks it | no, says so |
| `lsth` | 33 | 0.2% (16,851, enwiktionary) | lacks it | lacks it | no, says so |
| `lstx` | 33 | 1.4% (3,955, hewikisource) | lacks it | lacks it | no, says so |

### Switches

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | mediawiki4s, as classic |
| --- | --- | --- | --- | --- | --- |
| `archivedtalk` | 33 | – | lacks it | lacks it | not measured |
| `disambiguation` | 33 | 12% (374,273, dewiki) | judge | not measured | yes |
| `expectedUnconnectedPage` | 33 | 0.2% (2,765, jawiki) | judge | not measured | not measured |
| `expectshortpage` | 33 | 12% (377,842, dewiki) | judge | same | yes |
| `expectunusedcategory` | 33 | – | judge | same | yes |
| `expectunusedtemplate` | 33 | 1.8% (55,656, dewiki) | judge | same | yes |
| `expectwithoutscans` | 7 | 2.8% (8,831, dewikisource) | lacks it | lacks it | not measured |
| `forcetoc` | 33 | <0.1% (4,566, enwiktionary) | judge | same | yes |
| `hiddencat` | 33 | <0.1% (67, hewikisource) | judge | same | yes |
| `index` | 33 | <0.1% (231, trwiki) | judge | same | yes |
| `newsectionlink` | 33 | <0.1% (606, dewiki) | judge | same | yes |
| `nocontentconvert` | 33 | <0.1% (2, crhwiki) | judge | same | yes |
| `noeditsection` | 33 | 96% (89,632, arwikisource) | judge | same | yes |
| `nogallery` | 33 | <0.1% (4, trwiki) | judge | same | yes |
| `noglobal` | 33 | – | lacks it | lacks it | not measured |
| `noindex` | 33 | 0.3% (506, hiwiki) | judge | same | yes |
| `nomediaviewercarousel` | 33 | <0.1% (2,156, enwiki) | lacks it | lacks it | not measured |
| `nonewsectionlink` | 33 | <0.1% (600, dewiki) | judge | same | yes |
| `notalk` | 33 | <0.1% (2, ukwiktionary) | lacks it | lacks it | not measured |
| `notitleconvert` | 33 | 6.0% (178,029, zhwiktionary) | judge | same | yes |
| `notoc` | 33 | 12% (33,969, hewikisource) | judge | same | yes |
| `staticredirect` | 33 | <0.1% (3, thwiki) | judge | same | yes |
| `toc` | 33 | 11% (2,479, bnwikisource) | judge | same text 1/3 | yes |
