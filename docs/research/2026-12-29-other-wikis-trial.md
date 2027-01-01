# A trial on random pages of nine wikis

Measured on 2026-12-29 and 2026-12-30. It asks how our wikitext modules do on wikis that we have not studied, and what a sample would have to be like to be believed. **It is a trial to learn from:** its shares are not to be quoted as a score of ours or of another parser.

**In short**

- On eight wikis new to us, **32% of the pages are expanded exactly as MediaWiki does it, and 19% have the same HTML**. On new pages of the Ukrainian Wikipedia it is 71% and 50%. That distance is our bias.
- **We nearly always say so when a page is wrong.** Pages wrong without a problem told: 2% (expansion) and 7% (HTML). None failed; the slowest took 2.2 s.
- **A few gaps explain nearly all of it.** With the languages, `{{#coordinates:}}`, `<indicator>` and some small functions added in an experiment, 94% of the expansions and 82% of the HTML pages are MediaWiki's.
- **Which wikis are chosen matters far more than how many pages.** The share of the same expansions goes from 0% to 92% between wikis. More wikis would tell more than more pages.

## How

- **Pages:** 25 of each wiki by `generator=random` (articles, no redirects), 225 in all, written down with their revisions before anything was run; none exchanged.
- **Judge:** MediaWiki 1.47 without a network, set up from each wiki's own settings, messages, templates, modules, items, tables and facts of files. The time stood still for everybody.
- **Ours:** commit `57d5881c3` (maps of a page, #204), JDK 21, 3 threads, on a shared computer (load 10 to 16). The first results were kept before any failure was read.
- **The others**, expansion only: wikitextprocessor `76598f8`, Sweble 4.1.0, Bliki `05f830e`, wikiparser-node 2.4.0, through the adapters of the branch `parser-adapters` at `eb8b98f1d` (for wikiparser-node, the adapter that tells as lacked only what it meets while it expands). Two processors and 4 GB each.
- **States:** *same*: equal to the byte, but for the random ids in errors. *Told*: differs, and a problem is told. *Silent*: differs, and nothing is told. *Slow*: over 10 s for a page.
- **Words found:** the share of MediaWiki's words that the answer has, in order (longest common subsequence). **Words right:** the share of the answer's words that are MediaWiki's.

### Is the judge fair?

Its answers were compared with those of the live wikis (1.48.0-wmf.9) for all 225 pages.

| | Expansion the same to the byte | HTML with the same words |
| --- | --- | --- |
| Eight wikis (200 pages) | 94% | 96% |
| Ukrainian Wikipedia (25) | 56%, nearly all others by line breaks that 1.48 writes otherwise | 100% |

**Left out for everybody:** 11 pages for expansion and 10 for HTML, 17 pages in all, where the judge's words are not the live wiki's or where it lacks a tag (`<timeline>`, `<phonos>`). The rule was set before our results were looked at. Four of them use the Lua library `mw.date`, which only 1.48 has. The judge has no GeoData, PageAssessments, WikidataPageBanner and other small extensions: their functions give nothing there.

## Ours, first results

### Expansion

| Wiki | Pages | Same | Told | Silent | Same, 95% interval | Words found: median, lowest tenth | Words right: median, lowest tenth |
| --- | --- | --- | --- | --- | --- | --- | --- |
| English Wikipedia | 24 | 4% | 96% | 0% | 1–20% | 97%, 25% | 99%, 89% |
| German Wikipedia | 25 | 32% | 68% | 0% | 17–52% | 89%, 20% | 99%, 70% |
| French Wikipedia | 25 | 4% | 96% | 0% | 1–20% | 61%, 35% | 98%, 89% |
| Polish Wikipedia | 25 | 72% | 28% | 0% | 52–86% | 100%, 35% | 100%, 95% |
| Japanese Wikipedia | 22 | 27% | 68% | 5% | 13–48% | 76%, 47% | 99%, 94% |
| Arabic Wikipedia | 24 | 21% | 79% | 0% | 9–40% | 67%, 34% | 100%, 96% |
| English Wiktionary | 25 | 92% | 8% | 0% | 75–98% | 100%, 99% | 100%, 100% |
| English Wikivoyage | 23 | 0% | 91% | 9% | 0–14% | 94%, 77% | 99%, 96% |
| **The eight** | 193 | **32%** | **66%** | **2%** | 26–39% | 93%, 42% | 100%, 95% |
| *Ukrainian Wikipedia, apart* | 21 | 71% | 29% | 0% | 50–86% | 100%, 32% | 100%, 95% |

### HTML

| Wiki | Pages | Same | Told | Silent | Same, 95% interval | Words found: median, lowest tenth | Words right: median, lowest tenth |
| --- | --- | --- | --- | --- | --- | --- | --- |
| English Wikipedia | 24 | 4% | 96% | 0% | 1–20% | 100%, 65% | 98%, 57% |
| German Wikipedia | 24 | 8% | 75% | 17% | 2–26% | 98%, 63% | 94%, 16% |
| French Wikipedia | 24 | 4% | 96% | 0% | 1–20% | 91%, 60% | 87%, 37% |
| Polish Wikipedia | 25 | 32% | 52% | 16% | 17–52% | 99%, 77% | 96%, 46% |
| Japanese Wikipedia | 21 | 14% | 71% | 14% | 5–35% | 92%, 81% | 95%, 68% |
| Arabic Wikipedia | 25 | 0% | 92% | 8% | 0–13% | 79%, 50% | 63%, 38% |
| English Wiktionary | 23 | 96% | 4% | 0% | 79–99% | 100%, 100% | 100%, 100% |
| English Wikivoyage | 25 | 0% | 100% | 0% | 0–13% | 95%, 84% | 45%, 23% |
| **The eight** | 191 | **19%** | **74%** | **7%** | 14–26% | 97%, 73% | 90%, 40% |
| *Ukrainian Wikipedia, apart* | 24 | 50% | 42% | 8% | 31–69% | 100%, 73% | 99%, 58% |

The words right are low where a call that we cannot expand stays in the page as written.

**Two faults of the setup, not of our code,** were in these first results: an address written with `http` for `https` (one Japanese page), and five templates and pages that only our modules ask for and that had not been fetched (three French pages, two of Wiktionary). With them mended the same code gives **34%** the same expansions and **1%** silent, and for HTML **20%** and **6%**; Wiktionary has 100% of both. No page became worse.

## The other parsers, expansion, the eight wikis

| Parser | Same | Told | Silent | Failed | Slow | Same, 95% interval | Words found: median, lowest tenth | Words right: median, lowest tenth |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| **Ours** | 32% | 66% | 2% | 0% | 0% | 26–39% | 93%, 42% | 100%, 95% |
| wikitextprocessor | 10% | 16% | 70% | 0% | 4% | 7–15% | 92%, 44% | 95%, 66% |
| Sweble | 3% | 97% | 1% | 0% | 0% | 1–6% | 50%, 10% | 66%, 32% |
| Bliki | 2% | 4% | 6% | 86% | 2% | 1–4% | 0%, 0% | 0%, 0% |
| wikiparser-node | 1% | 93% | 0% | 0% | 7% | 0–3% | 45%, 9% | 55%, 14% |

Pages expanded the same, by wiki:

| Parser | en | de | fr | pl | ja | ar | Wiktionary | Wikivoyage | *uk* |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| **Ours** | 4% | 32% | 4% | 72% | 27% | 21% | 92% | 0% | *71%* |
| wikitextprocessor | 0% | 12% | 0% | 8% | 0% | 0% | 60% | 0% | *10%* |
| Sweble | 0% | 20% | 0% | 0% | 0% | 0% | 0% | 0% | *5%* |
| Bliki | 0% | 4% | 0% | 8% | 0% | 0% | 0% | 0% | *0%* |
| wikiparser-node | 0% | 4% | 0% | 0% | 0% | 0% | 0% | 0% | *0%* |

- Sweble and wikiparser-node run no Lua, and nearly every page of these wikis needs it. wikitextprocessor is made for Wiktionary, where it does best.
- For Bliki a page with an error of a module written into it counts as failed.
- "Same to the byte" is hard on tools with other aims; the words found are kinder to them.
- The judge and the setup are ours, and only our modules were studied for faults of the setup. That favours us.

## How much the figures jump

The pages were drawn again from the sample 10, 25, 50 or 100 a wiki, with replacement, first with these eight wikis and then with the wikis drawn too. The figure is the mean of the wikis; the range holds 95% of the draws.

| Ours | Mean | From wiki to wiki | 10 pages | 25 pages | 50 pages | 100 pages |
| --- | --- | --- | --- | --- | --- | --- |
| Expansion the same, these wikis | 32% | 0–92% | 24–39% | 27–36% | 28–35% | 29–34% |
| … other wikis | | | 11–55% | 11–56% | 11–55% | 12–54% |
| Expansion silent, these wikis | 2% | 0–9% | 0–5% | 0–4% | 0–3% | 1–3% |
| … other wikis | | | 0–6% | 0–5% | 0–4% | 0–4% |
| HTML the same, these wikis | 20% | 0–96% | 15–25% | 16–24% | 18–22% | 18–22% |
| … other wikis | | | 2–44% | 4–44% | 4–44% | 4–44% |
| HTML silent, these wikis | 7% | 0–17% | 2–12% | 4–11% | 5–9% | 5–8% |
| … other wikis | | | 1–15% | 2–14% | 2–13% | 2–12% |

**What the sample can tell:** the large gaps; that we are far better on the wiki we studied; that wrong pages are nearly always told; the order of ours and the others on these wikis.

**What it cannot tell:**

- **A share for "Wikipedia" or for all wikis.** With other wikis the 32% could as well be 11% or 56%, and more pages do not help. The intervals of "the eight" in the tables above hold for these eight wikis only.
- **One wiki closely.** With 25 pages a share is known to 15 or 20 points. No silent page among 24 still allows up to 14%.
- **Rare gaps.** What spoils one page in a hundred is met on 25 pages in 22% of draws, on 200 pages in 87%.
- **What readers see.** A random page is mostly short and little read. Long and much read pages are rare here.
- **Pages with the newest features.** They are among those left out, since the judge is 1.47.

## Our gaps

### Told, by the pages that they spoil

Of 214 pages (expansion) and 215 (HTML), the Ukrainian ones with them, from the run with the two faults mended. "Alone": the only kind of problem on the page.

| Gap | Expansion: pages, alone | HTML: pages, alone | Where | One fix for |
| --- | --- | --- | --- | --- |
| **Languages other than `uk` and `en`** (rules of numbers, plurals and dates; names of languages) | 30%, 24% | 39%, 25% | fr, de, ja, ar, pl | each language, but the names of languages are one table for all |
| **`{{#coordinates:}}`** | 21%, 6% | 23%, 6% | 8 of 9 wikis | all |
| **Small functions that give nothing in the text** (`{{SHORTDESC:}}`, `{{#isin:}}`, `{{#assessment:}}`, `{{#related:}}`) | 20%, 8% | 21%, 7% | English Wikipedia (the first), Wikivoyage (the rest) | all |
| **`<indicator>`** | – | 17%, 1% | de, ar, Wikivoyage; in fr and pl hidden behind the languages | all |
| **Messages of the wiki outside our list** (`{{int:lang}}`, `{{int:Dot-separator}}`) | 9%, 4% | 9%, 2% | de, ja, en, ar, pl | all |
| **Maps where we have no map server** | – | 9%, 0% | Wikivoyage | that project |
| `{{#language:}}` | 2% | 2% | ar, en | all |
| `{{CURRENTYEAR}}` in Arabic, whose wiki writes Latin digits | 1% | 1% | ar | that language |
| `{{PAGESIZE:}}`, `<imagemap>`, `{{PAGESINCATEGORY:}}`, `<poem>` | 1% each or less | 1% each or less | | all |

**In what order they pay.** Pages without a told problem, one fix after another, by the first problems told (a fix can uncover others):

| After | Expansion | HTML |
| --- | --- | --- |
| today | 38% | 30% |
| languages | 62% | 54% |
| + coordinates | 70% | 63% |
| + small functions | 88% | 71% |
| + `<indicator>` | 88% | 78% |
| + any message of the wiki | 96% | 86% |
| + maps on Wikivoyage | 96% | 94% |

### What hides behind them

To see it, the first five were added roughly in a copy of our classes outside the repository (rules and names of the five languages, functions and `<indicator>` that give nothing, all messages; `__DISAMBIG__` too). It is no result of ours, and was made after the failures were studied.

| With them | Same | Told | Silent |
| --- | --- | --- | --- |
| Expansion, the eight wikis | 94% (90–97%) | 5% | 1% |
| HTML, the eight wikis | 82% (76–87%) | 16%, mostly the maps of Wikivoyage | 2% |

### Silent ones

Each was made small with made-up text and asked of the judge.

| Pages | Example | What goes wrong | Known before? | One fix for |
| --- | --- | --- | --- | --- |
| 11 (HTML; de, ja, ar, uk, pl) | `a __DISAMBIG__ b` | the switch of an extension stays in the text | yes | all wikis |
| 3 (HTML; pl) | `a<ref group="infobox">b</ref><references group="infobox"/>` | the mark is `infobox 1`, not the wiki's own label for the group | yes | all wikis |
| 2 (expansion), and untold on many more (Wikivoyage) | `{{PAGEBANNER:Example.jpg}}` | a function without `#` that we do not know is taken for a missing template | **no** | all wikis: tell any function that the wiki lists and we lack |
| 2 (behind told ones; de) | `mw.loadJsonData` of a page whose content model was changed to JSON by hand | gives nothing | yes | all wikis |
| 1 (behind told ones; fr) | `[[File:Example.svg\|20px\|link=fr:Exemple]]` on the French wiki | the link goes to the wiki's full address, not to its own page | **no** | all wikis |
| 1 (behind told ones; en) | a citation with `title=a <nowiki>http://</nowiki>b` | the hidden data of the citation has the tag `<nowiki>` in it | **no** | all wikis |

The last silent page of the first results was the `http` address of our setup.

## What is closed since

Measured on 2026-12-30 with the same saved pages and judge, at `81ebab29a` (with coordinates, `<indicator>` and the languages, #211 and #215) and at `fca47b382` (with [the small gaps](../superpowers/plans/2026-12-30-wikitext-small-gaps.md) too), JDK 21, 2 threads. Both runs were given the switches that each wiki lists (`siprop=doubleunderscores`), which the first results lacked. **This sample is no longer new to us**, so its shares tell only what was closed.

| Wiki | Expansion the same: first, before the small gaps, after | HTML the same: first, before, after | HTML silent: first, before, after |
| --- | --- | --- | --- |
| English Wikipedia | 4%, 8%, 96% | 4%, 8%, 96% | 0%, 0%, 0% |
| German Wikipedia | 32%, 60%, 100% | 8%, 42%, 96% | 17%, 21%, 0% |
| French Wikipedia | 4%, 100%, 100% | 4%, 92%, 100% | 0%, 8%, 0% |
| Polish Wikipedia | 72%, 100%, 100% | 32%, 76%, 100% | 16%, 24%, 0% |
| Japanese Wikipedia | 27%, 82%, 91% | 14%, 71%, 90% | 14%, 10%, 0% |
| Arabic Wikipedia | 21%, 67%, 100% | 0%, 56%, 92% | 8%, 8%, 0% |
| English Wiktionary | 92%, 100%, 100% | 96%, 100%, 100% | 0%, 0%, 0% |
| English Wikivoyage | 0%, 0%, 100% | 0%, 0%, 92% | 0%, 8%, 0% |
| **The eight** | **32%, 65%, 98%** | **19%, 55%, 96%** | **7%, 10%, 0%** |
| *Ukrainian Wikipedia, apart* | 71%, 100%, 100% | 50%, 88%, 96% | 8%, 8%, 0% |

No page became worse. What is left is told: `{{PAGESIZE:}}`, `{{PAGESINCATEGORY:}}`, `{{filepath:}}`, `<imagemap>`, `<timeline>`, `<poem>`, `<phonos>`, and a few messages and files that were not saved with the pages.

**Four wikis that nobody had studied**, 10 random pages each, drawn before anything was run on them and judged in the same way (too few for a share; the 95% interval of each is about 50 points wide):

| Wiki | HTML the same: before the small gaps, after | Silent: before, after | What is left, all told |
| --- | --- | --- | --- |
| Spanish Wikipedia | 80%, 80% | 0%, 0% | `{{PROTECTIONEXPIRY:}}`, `<timeline>` |
| Dutch Wikipedia | 60%, 70% | 10%, 0% | `{{#formatdate:}}`, `{{filepath:}}` |
| Hindi Wikipedia | 70%, 80% | 0%, 0% | `{{NUMBEROFUSERS}}`, `{{filepath:}}` |
| German Wikivoyage | 0%, 10% | 0%, 0% | the Lua library `mw.ext.TemplateStyles`, on 9 of the 10 pages |

The library `mw.ext.TemplateStyles` is a gap of a whole community, as `{{SHORTDESC:}}` was: every article of German Wikivoyage's sample but one calls it through one module.

**After [the small functions](../superpowers/plans/2026-12-30-wikitext-small-functions.md)** (`mw.ext.TemplateStyles`, `{{filepath:}}`, `{{#formatdate:}}`, protections, last revisions, the wiki's
numbers), measured on 2026-12-30 at `ff076701d` (before) and `64eccb7dc` (after) in the same way, JDK 21, 2 threads. The last two rows are new pages, 20 of each wiki, drawn before anything was run on
them; nobody had tried the Turkish Wikipedia before:

| Wiki | Pages | HTML the same: before, after | Silent: before, after | What is left, all told |
| --- | --- | --- | --- | --- |
| Spanish Wikipedia | 10 | 80%, 80% | 0%, 0% | `<timeline>`, whose pictures were not looked for; whether pages are protected that the saved inputs do not have |
| Dutch Wikipedia | 10 | 70%, 100% | 0%, 0% | |
| Hindi Wikipedia | 10 | 80%, 100% | 0%, 0% | |
| German Wikivoyage | 10 | 10%, 100% | 0%, 0% | |
| German Wikivoyage, new pages | 20 | 10%, 95% | 0%, 0% | `<phonos>` |
| Turkish Wikipedia, new pages | 20 | 70%, 90% | 0%, 0% | two messages that the saved inputs do not have |

No page became worse, and the 200 Ukrainian articles are the same to the byte with as many questions to the source. The judge was told the protections, last revisions and numbers only of the new
pages; on the older ones it has no protections, and ours was told the same. Before and after had the same
inputs. A live wiki would tell what three pages lacked. With that put in beside the saved inputs, after the change alone, the Turkish pages are 100% the same and the Spanish ones 90%: the two Turkish
messages were asked of the wiki, which has neither, and seven Spanish categories were put in by hand as pages that are not there, as the judge, which has only the saved pages, sees them.

## What surprised us

- **Languages, not wikitext, are the largest gap.** For 20 of the 25 French pages they are the only problem; nearly every one asks for the names of languages. We found no page of the nine wikis that is wrong in its lists, tables or quotes, though a told problem may still hide one, on Wikivoyage above all.
- **Whole communities need one small function.** `{{SHORTDESC:}}` spoils 22 of 24 pages of the English Wikipedia, for 15 it is the only problem, and it writes nothing.
- **A wiki that we never looked at does better than the one we studied:** Wiktionary, 100% once its templates were fetched.
- **`mw.date`, a library of 1.48, is used on 4 of 225 pages already.** A renderer of 1.47 will fall behind the live wikis.
- **Our modules ask for a page's text only to learn whether it is a redirect, one page at a time.** On saved pages it costs nothing; over a live wiki each is a request.

## What we propose

1. The languages: names for all from one table first, then the rules of de, fr, pl, ja and ar.
2. `{{#coordinates:}}` and `<indicator>` (planned already), and with them the small functions that give nothing.
3. Tell every function and switch that the wiki lists and we lack. This closes the silent cases of `PAGEBANNER` and `__DISAMBIG__` for any wiki.
4. Any message that a page asks for, not a fixed list.
5. The three small new faults above.

## The next time

- **More wikis, not more pages:** 20 to 30 wikis with 10 to 25 pages, drawn by kind (size, script, project), would narrow the range that matters.
- **New pages for each check.** Once these gaps are fixed, this sample is as biased as the Ukrainian one. It stays good for one thing: that nothing becomes worse.
- **Two draws:** random pages, and pages drawn by how often they are read.
- **Fetch what a more able renderer would ask for,** from the start, so that a gap in the saved pages is not taken for one of the code.
- **The judge at the version of the live wikis.**

## Not done

- HTML of the other parsers, and Parsoid's HTML.
- The failures of the other parsers were not studied; some may be faults of our adapters.
- Times were not measured, only the limit of 10 s.
- Nothing was fixed in the trial itself; what was fixed later is under [What is closed since](#what-is-closed-since).

The pages, settings, answers and scripts are kept outside the repository, in the folder `2026-12-29-other-wikis` of [the measurements' cache](../../CLAUDE.md#experiments-and-measurements), with a README and a checksum for each file. One command there runs any later commit over them and tells what became better and worse. Two of the wikis were made again from the saved files alone, with the judge's image built anew: the same answers on all 50 pages, of the judge and of ours.
