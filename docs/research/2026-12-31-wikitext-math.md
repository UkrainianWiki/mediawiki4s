# Formulas: the module against MediaWiki

2026-12-31. How `mediawiki4s-wikitext-math` ([design](../superpowers/specs/2026-12-30-wikitext-math-design.md), [plan](../superpowers/plans/2026-12-30-wikitext-math.md)) was compared with the extension
[Math](https://www.mediawiki.org/wiki/Extension:Math) on the formulas of three Wikipedias. What the module decides is in [its list of decisions](../../wikitext/math/DECISIONS.md), what a page does with a formula in
[that of the pages](../../wikitext/html/DECISIONS.md#formulas-math).

**In short:** every formula of the articles of the Ukrainian, Crimean Tatar and German Wikipedia that has no chemistry and could be asked is MediaWiki's to the byte: 164,338 different ones in Ukrainian, 335,622 in German.

## Conditions

- **The judge** is MediaWiki 1.47.1 in a container with the Math of its image, at the commit [`f2a0a129`](https://github.com/wikimedia/mediawiki-extensions-Math/tree/f2a0a12962950c1e1978239006b6690fbb8da1e7) of the branch REL1_47. It is asked for each formula through the hooks of the
  extension (`scripts/wikitext-truth.sh formulas`), about 1,000 a second in one process, in the mode of Wikimedia's wikis (`mathjax`). Compared is the whole element, or the notice of an error in English.
- **The formulas** are the tags `<math>`, `<chem>` and `<ce>` in the articles' own wikitext, of the Ukrainian Wikipedia's [content export of 2026-12-01](https://dumps.wikimedia.org/other/mediawiki_content_current/) and of the dumps of the same day of the
  [Crimean Tatar](https://dumps.wikimedia.org/crhwiki/20261201/) and the [German](https://dumps.wikimedia.org/dewiki/20261201/) one. Those that templates or `{{#tag:math|…}}` make are not among them. The same text with the same attributes counts as one.
- **The German ones were drawn before anything was run on them**: 5,000 of all 338,739, those with the least hash of a fixed word and the formula. After they had been looked at, all the others were asked too.

## Formulas

| | Articles with formulas | Formulas | Different ones | Chemistry | Links to Wikidata | Compared | The same |
|---|---:|---:|---:|---:|---:|---:|---:|
| ukwiki | 12,147 | 281,887 | 166,533 | 2,191 | 4 | 164,338 | **100%** |
| crhwiki | 17 | 84 | 62 | 0 | 0 | 62 | **100%** |
| dewiki, the draw | | | 5,000 | 53 | 1 | 4,946 | **100%** |
| dewiki, all | 25,455 | 673,240 | 338,739 | 3,113 | 4 | 335,622 | **100%** |

- **Chemistry** (`<chem>`, `<ce>`, `\ce` with the attribute `chem`) is not there yet: 1.3% of the different formulas in Ukrainian, 0.9% in German. By use it is 0.9% and 0.6%.
- **Links to Wikidata** (`qid`): the judge had no Wikibase, and gave nothing for these eight. They were not compared.
- **Errors:** ten of the Ukrainian ones are errors for MediaWiki, seven of them chemistry. The other three have the same notice here. Of the German ones none is.
- None came near a limit of the module: the longest formula has 5,063 characters (100,000 may be), the deepest 24 parts within each other (64), and the largest gives 62,442 characters of MathML (a million).

This says less than it seems about formulas that nobody has written yet: articles hold what a wiki has let through. The commands that they lack, and errors, are held by the made-up cases.

## Made-up formulas

| | Formulas | The same |
|---|---:|---:|
| Our own cases, over the rules of the grammar and what errors tell | 1,345 | all |
| One for each command | 840 | all |
| The extension's `reference.json` (from its repository, never copied here) | 516 with an answer | all; 5 more are errors there and here; 8 wait for chemistry |
| Its `Mhchemv4mml.json`: the TeX that chemistry becomes | 116 | 113; the other 3 have chemistry within them |

## Whole pages

30 articles of the Ukrainian Wikipedia drawn at random of its 12,147 with formulas, and the one with the most (560). The judge had all templates and modules of the wiki, no items of Wikidata and made-up sizes of files; we had the same. The judge was told to leave `<syntaxhighlight>` empty.

- **All 1,102 formulas** on them, those of templates included, are the judge's.
- **27 of the 31 pages are the same to the byte.** The other four have a tag that we lack: `<syntaxhighlight>` (3) and `<chem>` (1). We tell so on each.

What else a page can do with a formula (in a heading, a footnote, a link, a caption, a module, an indicator, with an error) is in 240 made-up pages (`html/math.jsonl`). 221 are the same; the other 19 are otherwise on purpose, 18 of them where MediaWiki leaves marks of its own in the page, and each is named in `SavedHtmlSpec`
with its reason.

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

Whether a browser draws the formulas well is MediaWiki's matter, since the HTML is its own. The formulas of `qid`, those that only templates make on pages outside the 31, and wikis other than these three were not compared.
