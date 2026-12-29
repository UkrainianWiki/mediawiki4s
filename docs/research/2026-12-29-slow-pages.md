# Two pages that took long to render

Two articles of the Ukrainian Wikipedia stood out in the comparison with MediaWiki's parsers: `a7743` (146 kB of wikitext, 269 short footnotes) and `a18385` (4 kB of
wikitext, 131 kB of HTML). This is where their time went, and what was changed.

Measured on 2026-12-29 at commit `14c65220e`: Core i7-8700K, Java 21.0.13, Scala 3.9.0, one page at a time on one thread, warm. The computer had other work to do (load 3 to 5), so the
times are those of the thread's processor time, medians, with the versions run in turn. The shares are of a profile's samples (JFR).

## Where the time went

Over nine tenths of both pages is their expansion, and nearly all of that is Lua. Footnotes and HTML are not the cause.

| share of the samples | a7743 | a18385 |
| --- | ---: | ---: |
| Lua's own patterns (`string.gmatch`, `find`, `gsub`) | 47% | 3% |
| the rest of the modules' run | 43% | 90% |
| expansion of templates | 5% | 3% |
| footnotes | 1% | 0% |
| the rest of the HTML | 5% | 4% |

- **a7743**: the module `Footnotes` runs once for each `{{Sfn}}` and each time looks through the whole page for templates, by `gmatch('%b{}')`. That is 73,687 searches over 20.7 million
  characters, and each place was tried as if a match could begin there.
- **a18385**: about 60% is one function of Scribunto, `validateData` of `mw.lua`, which `mw.loadData` runs over each value of a table of data, calling `type` up to several times for each.
  The page loads two large tables, those of the modules `Statistical` (44% of the time in Lua) and `Lang/data` (23%).

## What was changed

- A pattern that begins with a plain character or with `%b` goes at once to the next place that has the character. The work is counted as before.
- Whether a character is in a class (`%s`) is told without making an object.
- `type` gives one text for each kind and does not make it anew.

| processor time, ms | before | after |
| --- | ---: | ---: |
| a7743 | 876, 885, 889 | 598, 569, 592 |
| a18385 | 201, 198, 211 | 191, 186, 193 |
| 58 other articles, the median | 71.3, 70.9 | 67.9, 67.3 |

So a7743 takes a third less, the others about 5%. a18385 allocates 162 MB in place of 186, the median article 56 in place of 63. The HTML, the problems and all else that a render gives are the same,
byte for byte, for 200 articles.

## The check of data

`DataCheck` then does the work of `validateData`, as `mw.clone` is done already. What is wrong in the data is still told by Scribunto's own function. It counts the same work as Lua does, to the step,
for 3,000 random tables (`DataCheckSpec`), and the 200 articles are again the same byte for byte.

| processor time, ms | at first | with the patterns | with the check too |
| --- | ---: | ---: | ---: |
| a7743 | 880, 838 | 573, 595 | 536, 537 |
| a18385 | 204, 194 | 192, 189 | 92, 90 |
| 58 other articles, the median | 73.9 | 68.6 | 49.0 |

## What was left

- The copy of the global tables for each `{{#invoke}}` is 8% of what a7743 takes now.
- Lua in general. The host's version of one function is several times as fast as the same function in Lua, which runs here as a tree of objects. Whether functions that run often
  could be made into Java's bytecode is not tried; a first trial would be `validateData` itself, whose two versions are here to compare it with.

## Doing it again

The programs, profiles and results are in `$XDG_CACHE_HOME/mediawiki4s/perf/2026-12-29-slow-pages/`, with a README. The texts name accounts and stay there.
