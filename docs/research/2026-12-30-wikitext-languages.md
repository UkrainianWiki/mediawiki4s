# Pages of other languages, before and after the rules of all languages

Measured on 2026-12-30 for [the plan of the languages](../superpowers/plans/2026-12-30-wikitext-languages.md): numbers, plurals, dates and names by the rules of every language that MediaWiki 1.47 knows, where our modules had Ukrainian and English alone.

**In short:** no page waits for the rules of its wiki's language any more. Of 121 random pages of the German, French, Polish, Japanese and Arabic Wikipedias 63% are expanded as MediaWiki does it, where it was 32%. On the Crimean Tatar Wikipedia another gap shows now: 88% of the articles hold `-{…}-`, a text for one way of writing, which we tell and do not read.

## The Crimean Tatar Wikipedia

2,000 random articles of [the dump of 2026-12-01](https://dumps.wikimedia.org/crhwiki/20261201/), with the items of [a store made from a part of Wikidata's dump](2026-12-29-wikitext-wikidata.md), made to HTML:

| | Before (`1f591a4d7`) | After (`2d50a4b0d`) |
| --- | --- | --- |
| wait for the rules of Crimean Tatar (`NoLanguage(crh)`) | 524 (26%) | 0 |
| hold `-{…}-` and say so (`ScriptConversion`) | not told | 1,769 (88%) |
| need an item or property that the store has not | 1,360 (68%) | 1,753 (88%) |
| no problem | 213 (11%) | 182 (9%) |

- **Fewer pages are without a problem because one that was silent is told.** `-{abc}-` stood on the page before too, where MediaWiki shows `abc`.
- **More pages lack an item** since a call now goes on to the next question, where it stopped at the language. The store has 454 of the 2,000 articles' own items.
- **5 articles** ask for `crh-cyrl` and still get `NoLanguage`.

**200 of them beside MediaWiki** (its 1.47 in a container without a network, in Crimean Tatar, neither side with items; the whole expanded text, to the character): **200 are the same**. `{{REVISIONSIZE}}`, which 128 of them (64%) call and which we do not have ([it is planned](../superpowers/plans/2026-12-30-wikitext-image-maps-timelines-sizes.md)), was written as a number beforehand for both. Without that these 128 differ, and say so.

## Five Wikipedias

The pages of [the trial over nine wikis](2026-12-29-other-wikis-trial.md), 25 of each, by the same judge. These pages had been studied, so the figures show progress and are no neutral score. Before is `57d5881c3` with that trial's own mending of its inputs; between it and `2d50a4b0d` other work was merged as well.

| Wiki | Expanded, the same | HTML, the same | Words of the HTML found, median |
| --- | --- | --- | --- |
| German | 32% → 40% | 8% → 25% | 97.5% → 99.0% |
| French | 4% → 76% | 4% → 71% | 92.5% → 100% |
| Polish | 72% → 72% | 32% → 56% | 99.1% → 100% |
| Japanese | 32% → 59% | 19% → 52% | 92.2% → 100% |
| Arabic | 21% → 67% | 0% → 32% | 78.6% → 100% |
| together | 32% → 63% (of 121) | 13% → 47% (of 119) | |

- **No page of the nine wikis tells `NoLanguage`.** The English and Ukrainian ones are as they were.
- **No expanded page is worse. Two French ones differ in HTML without a problem**, which `NoLanguage` hid before: `__DISAMBIG__` stays in the text, and a picture whose link is given leads to the whole address, where MediaWiki has the local one.
- **What stops most of the others**: `{{#coordinates:}}`, and in German and Arabic the message `lang`.

## Pages with a text for several ways of writing

1,000 random articles of each Wikipedia, drawn and read through the API on 2026-12-30:

| Wiki | `-{` in the article's own text | in it, or in a template or module that it takes |
| --- | --- | --- |
| Chinese | 5% | 99% |
| Serbian | 54% | 95% |
| Crimean Tatar | 4% | 93% |
| Kazakh | 0% | 55% |

The last column is the most that it can be: a template may have such a text only in a part that the page does not use. For Crimean Tatar the pages themselves show 88%, as above. MediaWiki 1.47 has no other ways of writing Kazakh any more, so there `-{` is text as any other, and we tell nothing.

So **conversion between scripts is the next gap of these three wikis**; of the 176 among the 200 Crimean Tatar articles that have such a text, 171 have the simplest form alone, `-{abc}-`.

## Size and time

| Jar | Before | After |
| --- | --- | --- |
| `mediawiki4s-wikitext-expand` | about 1,527,700 bytes | 1,689,327 bytes |
| `mediawiki4s-wikitext-lua` | 1,716,677 bytes | 1,744,997 bytes |
| `mediawiki4s-wikitext-language-names` (new, optional) | – | 883,890 bytes |

**No change of time was seen** for the 25 Ukrainian pages of the trial, by the CPU time of the whole process, on a computer that had other work (load 8 to 30 on 12 threads):

| | Before | After |
| --- | --- | --- |
| first page of a process, 12 processes each, median (least to most) | 8.2 s (6.8 to 10.5) | 8.1 s (6.9 to 10.5) |
| all 25 pages, best of 8 rounds, three processes each | 4.7, 4.8 and 4.4 s | 5.1, 3.7 and 3.2 s |

The table of rules is read once in a process, about 0.1 s; a difference of that size cannot be seen here.

## Again

The scripts are in `$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-30-languages/` (else `~/.cache/…`), with a README; the pages are not in this repository.
