# Rules of All Languages Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** numbers, plurals, dates and names by the rules of every language that MediaWiki knows, in place of Ukrainian and English alone. Of 2,000 random articles of the Crimean Tatar Wikipedia 524 wait for that; on every wiki but those in our two languages any `{{formatnum:}}` with a grouped number, `{{plural:}}` or date by name is a problem today, and 13 to 87 % of the counted Wikipedias' and Wikivoyage's pages use `formatnum`.

**Architecture:** MediaWiki writes one table of what each language decides, with its fallbacks already worked out, and `LanguageRules` reads it; the two hand-written languages go. Plural rules are kept as CLDR writes them and read by a small evaluator. Nothing asks a wiki.

**Tech Stack:** Scala 3, ScalaTest, the judge's container. No new library: `botsCommon`'s `cldr-plural-rules` has another version of CLDR than MediaWiki and lacks its own changes (`plurals-mediawiki.xml`).

**Spec:** [the renderer's design](../specs/2026-12-26-wikitext-html-design.md), "a language without rules is a problem"; [wikitext/expand/DECISIONS.md](../../../wikitext/expand/DECISIONS.md).

**When:** on `main`; it touches `LanguageRules`, `Times` and the Lua functions of languages, so it can be built beside [image maps and timelines](2026-12-30-wikitext-image-maps-timelines-sizes.md). One pull request.

## Decided here, for the owner to look at

1. **All languages at once, from a table**, not Crimean Tatar by hand: the work for one is nearly that for all, and a table made by MediaWiki has none of our mistakes.
2. **`{{grammar:}}` for the 12 languages whose rules MediaWiki keeps as data** (uk, ru, he, …). For the 17 with rules in PHP code (fi, hu, hy, la, sl, …) the call stays a problem. None of these wikis has been counted, so how often it stands on their pages is not known.
3. **Conversion between scripts is not built, but told.** Chinese, Serbian, Kazakh, Crimean Tatar and some ten more wikis can show a page in another script, and their pages may hold `-{…}-`. Today we show it as written, **without a word**. A page that holds it on such a wiki gets the problem `ScriptConversion`; task 4 counts how many do, for a later decision ([the figures](../../research/2026-12-30-wikitext-languages.md): 88% of the Crimean Tatar articles). MediaWiki 1.47 has no other ways of writing Kazakh any more, so there nothing is told.
4. **Digits**: MediaWiki writes the language's own digits (Persian, Bengali) unless a wiki turns that off (`$wgTranslateNumerals`), as the Arabic and Hindi Wikipedias do ([their settings](https://noc.wikimedia.org/conf/InitialiseSettings.php.txt)), and nothing in the API's source reads that setting. The setting is a parameter, and `LiveWiki` has the Wikimedia wikis that turn it off as a list kept by hand, as the sizes of pictures are.
5. **Names of languages** (`{{#language:de|fr}}`, `mw.language.fetchLanguageName`) in every language that MediaWiki's extension cldr has names in: 287 files with 99,555 names, 2.0 MB plain and 0.84 MB in a jar (measured 2026-12-30 on the files that `save-languages` writes, at its commit `a9b93c49539bc09537040a0338c99643cb82c4b2`), a file for each language, read when it is asked for. **Changed on 2026-12-30, the owner's wish:** they go in a published module of their own, `wikitextLanguageNames` (`wikitext/language-names/`, `mediawiki4s-wikitext-language-names`), which a caller gives by a port of `wikitextExpand` (`LanguageNames`) and which `wikitextApi` has; not in `wikitextLua`, as first written. The table stays full, not the differences from Java's names. `wikitextLua` keeps each language's name in itself and the names in English and in Ukrainian, in files like the others. Without the module Java's own name stands in for a plain code, and where Java has none a problem tells so; with the module Java is never asked.

## Global Constraints

- MediaWiki 1.47.1 decides, in its image (PHP 8.3.38, ICU 76.1). The table is written only by `scripts/wikitext-truth.sh save-language-rules`, never by hand; its head tells the versions.
- Ukrainian and English must not change: their saved cases pass unchanged.
- At most 1 MB more in the jar of `wikitextExpand` and as much in that of `wikitextLua` (the names of languages have a jar of their own since 2026-12-30); a page reads only the lines and files of its languages.
- An unknown code, or a rule that the table does not have, is the problem `NoLanguage`, never the rules of another language in silence.
- CONTRIBUTING.md's code style, warnings fatal; decisions and gaps in `DECISIONS.md`; never merge without the owner's word.

## What the table has, for each language code

| column | from |
| --- | --- |
| decimal, group, pattern (`#,##0.###`, `#,##,##0.###`), least digits grouped | `separatorTransformTable`, `digitGroupingPattern`, `minimumGroupingDigits`, and what `NumberFormatter` makes of 1234567.891 where these are silent |
| ten digits | `digitTransformTable` |
| plural rules | `getCompiledPluralRules`' sources, in order (`n % 10 = 1 and n % 100 != 11`), fallback applied |
| months, months after a day, short months, days, short days | the messages, as `Language` gives them |
| formats of dates | `getDateFormatString` for time, date, both, pretty, by the language's default |
| rules of grammar | `grammarTransformations`, for those that have them |
| `isCode` | whether `Language{Code}.php` overrides grammar, or first letters |

## Review Focus

- Plurals of fractions, of negative numbers, of `1.0` against `1`, of numbers over 2^53, of texts that are no numbers: CLDR's operands (`v`, `w`, `f`, `t`, `c`, `e`) follow the text, not the value.
- More rules than forms, fewer forms than rules, `0=` and `1=` forms.
- Groups of 2 and 3 (Indian), none at all (`bg`: from five digits), a group of more than one character, right-to-left marks taken out as MediaWiki does; `{{formatnum:|R}}` back from other digits.
- A date by name where the month after a day has another form; formats with `xg`, `xn`, `xr` and quoted letters of the language itself.
- A module that asks for another language than the page's; many languages in one page: memory bounded.
- First letters in Turkish, Azerbaijani and Crimean Tatar (`i` and `İ`): one rule with `title.FirstLetter`, not two.

### Task 1: The table

**Files:** Create `docker/wikitext/LanguageRules.php`, `wikitext/expand/src/main/resources/…/expand/languages/rules.tsv`. Modify `scripts/wikitext-truth.sh`. Test: `LanguageTableSpec`.

- [x] **Step 1:** `save-language-rules {out}`, for every code of `LanguageNameUtils::getLanguageNames(null, SUPPORTED)` and each fallback. Run it twice: the same bytes.
- [x] **Step 2:** the spec: every line reads; `uk` and `en` equal what stands in `LanguageRules` by hand today; no code twice; size under the bound.
- [x] **Step 3:** commit.

### Task 2: Numbers and plurals

**Files:** Create `PluralRules.scala` (`PluralRules.parse(text: String): PluralRules`, `form(number: String): Int`). Modify `LanguageRules.scala`, `NumberFormat` or where numbers are written. Test: `PluralRulesSpec`, saved cases `languages.jsonl`.

- [x] **Step 1:** the judge's answers for all languages: `formatnum` of 14 numbers, `plural` of 25, as one row for each language (some 500 rows, no single cases by hand).
- [x] **Step 2:** see them fail; the evaluator by [CLDR's syntax](https://unicode.org/reports/tr35/tr35-numbers.html#Plural_rules_syntax); numbers by the table; see all pass.
- [x] **Step 3:** commit.

### Task 3: Dates, words, Lua

- [x] **Step 1:** the judge's rows for all languages: `#time` with `F xg M l D` for each month and day, `#timef` in its four forms, `{{CURRENTMONTHNAME}}` and its kin, `{{ucfirst:i}}`, `{{lcfirst:İ}}`; `grammar` for the 12; and the same through `mw.language.new(code)`: `formatNum`, `formatDate`, `plural`, `convertPlural`, `grammar`, `getDurationIntervals`.
- [x] **Step 2:** see them fail; implement; see them pass or have a line in `DECISIONS.md`.
- [x] **Step 3:** names of languages: `save-languages` writes a file for each language; the module's reader gives the one asked for, `LanguageNaming` of `wikitextLua` then asks those it falls back to, as cldr does (decision 5 as changed). The judge's rows: 20 names in each of the languages.
- [x] **Step 4:** Wikidata's values (`mw.wikibase.formatValue`, dates and amounts) in Crimean Tatar, German, Polish and Arabic against the judge: what still has Ukrainian and English alone is a problem, told and listed.
- [x] **Step 5:** commit.

### Task 4: Real pages and documents

- [x] **Step 1:** the 2,000 Crimean Tatar articles: expected none with `NoLanguage(crh)`. 200 of them against the judge, whole text.
- [x] **Step 2:** pages with `-{` on zh, sr, kk, crh among 1,000 random ones of each (text of the page and of its templates, in batches, one request at a time): the count, in the note.
- [x] **Step 3:** when the trial over nine wikis has ended (`docs/research/2026-12-29-other-wikis-trial.md`): its German, French, Polish, Japanese and Arabic pages again, before and after.
- [x] **Step 4:** time of a Ukrainian page and of the first page of a process: no change beyond noise.
- [x] **Step 5:** documents: `DECISIONS.md` of expand, lua, wikidata; CLAUDE.md; README; `docs/parser-features.md` made again. All checks. Commit.

## Not in this plan

Conversion between scripts; grammar written in PHP; texts of the interface in other languages (`mw.message.new(…):inLanguage`), which only the wiki has; calendars that `#time` does not have today.
