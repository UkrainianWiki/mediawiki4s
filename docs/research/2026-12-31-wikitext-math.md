# Formulas: the module against MediaWiki

2026-12-31. How `mediawiki4s-wikitext-math` ([design](../superpowers/specs/2026-12-30-wikitext-math-design.md), [plan](../superpowers/plans/2026-12-30-wikitext-math.md)) was compared with the extension
[Math](https://www.mediawiki.org/wiki/Extension:Math) on the formulas of three Wikipedias. What the module decides is in [its list of decisions](../../wikitext/math/DECISIONS.md), what a page does with a formula in
[that of the pages](../../wikitext/html/DECISIONS.md#formulas-math).

**In short:** every formula of the articles of the Ukrainian, Crimean Tatar and German Wikipedia that could be asked is MediaWiki's to the byte: 166,529 different ones in Ukrainian, 338,735 in German. 2,191 and 3,113 of them are chemistry.

## Conditions

- **The judge** is MediaWiki 1.47.1 in a container with the Math of its image, at the commit [`f2a0a129`](https://github.com/wikimedia/mediawiki-extensions-Math/tree/f2a0a12962950c1e1978239006b6690fbb8da1e7) of the branch REL1_47. It is asked for each formula through the hooks of the
  extension (`scripts/wikitext-truth.sh formulas`), about 1,000 a second in one process, in the mode of Wikimedia's wikis (`mathjax`). Compared is the whole element, or the notice of an error in English.
- **The formulas** are the tags `<math>`, `<chem>` and `<ce>` in the articles' own wikitext, of the Ukrainian Wikipedia's [content export of 2026-12-01](https://dumps.wikimedia.org/other/mediawiki_content_current/) and of the dumps of the same day of the
  [Crimean Tatar](https://dumps.wikimedia.org/crhwiki/20261201/) and the [German](https://dumps.wikimedia.org/dewiki/20261201/) one. Those that templates or `{{#tag:math|…}}` make are not among them. The same text with the same attributes counts as one.
- **The German ones were drawn before anything was run on them**: 5,000 of all 338,739, those with the least hash of a fixed word and the formula. After they had been looked at, all the others were asked too.

## Formulas

| | Articles with formulas | Formulas | Different ones | Links to Wikidata | Compared | The same | Chemistry among them | The same |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| ukwiki | 12,147 | 281,887 | 166,533 | 4 | 166,529 | **100%** | 2,191 | **100%** |
| crhwiki | 17 | 84 | 62 | 0 | 62 | **100%** | 0 | |
| dewiki, all | 25,455 | 673,240 | 338,739 | 4 | 338,735 | **100%** | 3,113 | **100%** |

- **The draw** of 5,000 German ones, looked at before all the others, was the same but for one with a link to Wikidata and 53 with chemistry, which was written later.
- **Chemistry** (`<chem>`, `<ce>`, `\ce` with the attribute `chem`) is 1.3% of the different formulas in Ukrainian, 0.9% in German; by use 0.9% and 0.6%. None of these formulas has a unit (`\pu`), so units are held by the made-up cases alone.
- **Links to Wikidata** (`qid`): the judge of these had no Wikibase, and gave nothing for the eight. They were compared later, with their items ("Links by an item").
- **Errors:** ten of the Ukrainian ones are errors for MediaWiki, seven of them chemistry. All ten have the same notice here. Of the German ones none is.
- None came near a limit of the module: the longest formula has 5,063 characters (100,000 may be), the deepest 24 parts within each other (64), and the largest gives 62,442 characters of MathML (a million). The longest TeX that chemistry becomes has 953 characters (100,000). All formulas of an article take 30,400 steps at most (five million).

This says less than it seems about formulas that nobody has written yet: articles hold what a wiki has let through. The commands that they lack, and errors, are held by the made-up cases.

## Made-up formulas

| | Formulas | The same |
|---|---:|---:|
| Our own cases, over the rules of the grammar and what errors tell | 1,345 | all |
| One for each command | 840 | all |
| The extension's `reference.json` (from its repository, never copied here) | 524 | all; 5 of them are errors there and here |
| Its `Mhchemv4mml.json`: the MathML of the TeX that chemistry becomes | 116 | all |
| The same file: chemistry and units as that TeX | 107 without marks of LaTeXML in them | all |
| Our own cases of chemistry and units, broken ones among them | 683 | all |
| Chemistry and units put together at random of parts and of changed cases and real formulas, as TeX, against the extension's own classes | 1,100,000 | all but 5 |

The five have seven or eight fractions in one another, whose TeX is longer than our limit.

## Whole pages

30 articles of the Ukrainian Wikipedia drawn at random of its 12,147 with formulas, and the one with the most (560). The judge had all templates and modules of the wiki, no items of Wikidata and made-up sizes of files; we had the same. The judge was told to leave `<syntaxhighlight>` empty.

- **All 1,108 formulas** on them, those of templates included, are the judge's.
- **28 of the 31 pages are the same to the byte.** The other three have a tag that we lack, `<syntaxhighlight>`. We tell so on each.
- **40 more, drawn of the 506 with chemistry**, and the one of these with the most formulas (146): all 437 formulas and 40 of the 41 pages are the same. The other one has a `<timeline>`, which the judge was told to leave empty too.

What else a page can do with a formula (in a heading, a footnote, a link, a caption, a module, an indicator, with an error) is in 292 made-up pages. 267 are the same; the other 25 are otherwise on purpose. 19 of these are in `html/math.jsonl` with the equal ones, 18 of them where MediaWiki leaves marks of its own in the page, and each is named in `SavedHtmlSpec`
with its reason. Six more with chemistry were asked and are not in the file: MediaWiki leaves its marks in a heading (`chem-26`), in the notice about a `<nowiki>` within the tag (`chem-36`) and in a `title` (`chem-45`); the judge had no Wikidata for a `qid` (`chem-38`); and for `A_ж`, in
`<chem>` and in `<math chem>` (`chem-41`, `chem-42`), it showed no page. `FormulasInPagesSpec` holds what ours does there.

## Links by an item

Written on 2026-12-31 with the attribute `qid`; the judge was the same MediaWiki with Wikibase and the items.

- **The eight formulas** of the Ukrainian and German Wikipedias, with their eight items and the ten things that these name, as they were on that day: all are the same. Two of the eight get links, five together; the other six items name no sign that is in the formula and has a page. uk.wikipedia.org gives the same eight but for how it writes the first line.
- **60 pages with made-up items** (`html/math-links.jsonl`): 55 are the same. On two MediaWiki leaves its marks, in a heading and a `title`, and for the three with a thing that is not there it shows no formula.
- **22,840 formulas with the same made-up item**, which has pages for 40 signs: 2,845 saved ones and 19,995 of articles. All are the same but one with an unknown word in `forcemathmode`, where the judge has another default.
- **The plain text of 225 pages with such formulas**, against the extension TextExtracts of the same MediaWiki: 222 are the same, and the other three are those with the thing that is not there.

What formulas with items may cost was tried with made-up ones, with 2 GB of memory. 20,000 formulas, the first 20 with an item of 5 MB, ask for 14 entities, then the work of the page is used up. 300 items of 4.4 MB: 16 are asked for. One formula with 300 things of 4.4 MB, of a source that gives entities only whole: 24.

## Time and memory

On JDK 21 with 2 cores and 2 GB, beside much other work (load 22 on 12 cores), so these are upper bounds more than measurements:

| | The first time | Median of the last 20 of 60 | Allocated |
|---|---:|---:|---:|
| the 560 formulas of the Ukrainian article with the most (18,849 characters) | 1.6 s | 118 ms (44 to 399) | 21 MB |
| the 2,078 formulas of the German one with the most (42,548 characters) | 0.9 s | 103 ms (69 to 170) | 54 MB |
| the Ukrainian article whole, without its templates | 2.7 s | 248 ms (196 to 393) | 58 MB |
| the same with an `x` for each formula | | 126 ms (69 to 207) | 40 MB |

The article whole, with its templates, took 546 ms on a warm machine; its HTML has 554,899 characters. So a formula costs about a tenth of a millisecond, and the page with the most of them is a page of usual cost.

## What was not looked at

Whether a browser draws the formulas well is MediaWiki's matter, since the HTML is its own. Those that only templates make on pages outside the 31, and wikis other than these three were not compared.
