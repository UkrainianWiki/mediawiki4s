# The Functions of a Language Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

> **Changed while building it.** The English wiki has files of its own (`cases-en.jsonl`, `mediawiki-1.47-en.jsonl`) and the script a last word `en`, not a field `wiki`. `plural` follows `Language::convertPlural`, since 1.47 leaves Leximorph's handler off: names of forms (`few=…`) are plain forms. There is no enum `PluralForm`: the rules give the index of a form. PHP's forms of a date are one table of small patterns (`DateForms`, `LongestMatch`) and not regular expressions, `PhpDate.read` gives an `Option`, and PHP's answers come from a script of their own, `scripts/php-dates.sh`, whose clock stands still.

**Goal:** `mediawiki4s-wikitext-expand` writes numbers, plurals, cases and dates as MediaWiki 1.47 does on a Ukrainian or an English wiki.

**Architecture:** What a language decides is one value, `LanguageRules`, of which there are two, `uk` and `en`; the names of months and days are the wiki's own messages first. PHP's reading of dates is a file of its own, a list of its forms of which the longest match wins, as in PHP's timelib. MediaWiki and PHP in the throw-away container of `scripts/wikitext-truth.sh` write the expected answers.

**Tech Stack:** Scala 3, java.time, ScalaTest. No new library.

**Spec:** [the renderer's design](../specs/2026-12-26-wikitext-html-design.md), its step 2, whose plan left these functions to one of their own ([Not in this step](2026-12-27-wikitext-expansion.md#not-in-this-step)). What pages need is counted in [the note on expansion](../../research/2026-12-27-wikitext-expansion.md).

## Why now

- Of the 23,563 real pages that were compared, 3,493 need `formatnum`, 2,468 `plural` and 780 `#time`. Every row of a monument list has a `plural`.
- Lua's `mw.language` (step 3) asks for the same numbers, plurals and dates.

## Global Constraints

- MediaWiki 1.47 decides every disagreement, and PHP 8.3 (timelib 2022.14) how a date reads. The sources: `CoreParserFunctions::{formatnum,plural,grammar,gender}`, `Language::{formatNum,parseFormattedNumber,sprintfDate}`, `includes/libs/Leximorph/Handler/{Plural,Grammar,Gender}.php`, ParserFunctions' `timeCommon` and `timefCommon`.
- Nothing is wrong in silence: a result is MediaWiki's, or the outermost call is left as written and a `Problem` tells why. A date that PHP refuses is MediaWiki's error (`#iferror` goes by it), never a problem; one that we cannot read is a problem, never an error.
- `expand` throws for no page. No text of a page takes more than a few seconds or fills the memory.
- The module reads no clock, no locale of the computer and no network, and depends on `wikitext` alone.
- CONTRIBUTING.md's code style; warnings are fatal. Decisions and gaps go in `wikitext-expand/DECISIONS.md` and nowhere else. No text of a wiki's page in the repository.
- Two pull requests: Tasks 1 and 2, then Tasks 3 to 5. Never merge without the owner's word.

## Not in this plan

- **Other languages than Ukrainian and English**, those with digits or cases of their own among them: `Problem.Kind.NoLanguage(code)`, new here. A language is one more `LanguageRules`; the templates that were counted name no other.
- **The gender of an account.** Only the wiki's database has it. `{{gender:…}}` with none or one form needs none; with more forms it is written for the empty name and for one that no account can have, and is a problem for every other. (Nine calls in a quarter of the templates.)
- **Calendars** other than ours: `xi…`, `xj…`, `xm…`, `xk…`, `xo…`, `xt…` and `xh` in a format are a problem.
- `#formatdate`, `#language`, `#dir`, `#bcp47`, `bidi`, `#formal`: still problems.

## Review Focus

1. A date with a month's name in Ukrainian, `1 січня 2020`, is an error in MediaWiki too, and pages hide it with `#iferror`: neither a problem nor a guess (Task 3).
2. A number that is already written with separators, or holds a tag or a nowiki: `{{formatnum:1 234}}`, `{{formatnum:12<ref>x</ref>}}` (Task 1).
3. Four digits: `{{#time:Y|2020}}` is a year, and `{{#time:Y|20:20}}` a time (Task 3); `{{formatnum:1234}}` has no space in Ukrainian and a comma in English (Task 1).
4. `{{plural:{{formatnum:1234,5}}|…}}`, `{{plural:|a|b|c}}`, `{{plural:x|a|b|c}}`: what is no number still has a form (Task 2).
5. Ages and terms around midnight and the change of clocks: `now` is the time of the expansion in every call of a page, and `#timel` adds a day over the change as PHP does (Tasks 3 and 4).

## File Structure

`X` is `wikitext-expand/src/main/scala/ua/org/wikimedia/mediawiki4s/wikitext/expand`, `T` is the same under `src/test/scala`, `R` is `wikitext-expand/src/test/resources`.

| file | what it holds |
| --- | --- |
| `X/LanguageRules.scala` (new) | what a language decides: separators, plural forms, cases, names of months and days; `uk`, `en` |
| `X/Numbers.scala` (new) | `formatnum`, `plural` |
| `X/Words.scala` (new) | `grammar`, `gender` |
| `X/PhpDate.scala`, `X/DateForms.scala` (new) | a date as PHP's `DateTime` reads it; the forms it knows |
| `X/PhpZones.scala` (new), `src/main/resources/…/zones.tsv` | the short names of time zones that PHP knows, with their offsets |
| `X/DateFormat.scala` (new) | a time written by a format, `Language::sprintfDate` |
| `X/Times.scala` (new) | `#time`, `#timel`, `#timef`, `#timefl` |
| `X/Clock.scala` | also the names of months and days as variables |
| `docker/wikitext/Truth.php`, `scripts/wikitext-truth.sh` | the messages above; a mode `dates`; `ExampleWiki` in English beside the Ukrainian one |
| `R/expansions/cases.jsonl`, `mediawiki-1.47.jsonl` | the new groups with MediaWiki's answers |
| `R/dates/php-8.3.tsv` (new) | dates, chosen and random, as PHP reads them; only the script writes it |

---

### Task 1: The rules of a language, and `formatnum`

**Files:** create `X/LanguageRules.scala`, `X/Numbers.scala`. Modify `X/Functions.scala`, `X/Problem.scala`, `docker/wikitext/Truth.php`, `scripts/wikitext-truth.sh`. Test: `T/NumbersSpec.scala`, the group `formatnum-` of the cases.

**Interfaces — produces:**

- `LanguageRules(code: String, decimal: String, group: String, leastGrouped: Int, …)`, `LanguageRules.of(code: String): Option[LanguageRules]`; `Run.language: LanguageRules`, which throws `Unsupported(Kind.NoLanguage(code))` for another.
- `Numbers.written(number: String, rules: LanguageRules): String`, `Numbers.ungrouped(number: String, rules: LanguageRules): String`, `Numbers.read(written: String, rules: LanguageRules): String`; `Numbers.ById` with the id `formatnum`.
- `scripts/wikitext-truth.sh expand … en`: the same wiki in English; a saved line has the field `wiki`, `uk` when absent.

Values: Ukrainian has `,` before the fraction, U+00A0 between groups, and groups from 5 digits on; English `.`, `,`, from 4. The words of the options are the wiki's `rawsuffix`, `nocommafysuffix` and `lossless` (`words.others`), in the second or third argument. `-` is written U+2212. A text that is no number has each number in it written; marks of tags are passed over (`markerSkipCallback`). A number goes through a `Double` with 17 digits, the rest zeros.

- [ ] **Step 1: Write the failing test.**

```scala
"Ukrainian numbers" should "be written as MediaWiki does" in {
  written("1234") shouldBe "1234"
  written("12345.6789") shouldBe "12\u00a0345,6789"
  written("-12345") shouldBe "\u221212\u00a0345"
  written("007") shouldBe "007"
  written("1234567.") shouldBe "1\u00a0234\u00a0567,"
  written("12345678901234567890") shouldBe "12\u00a0345\u00a0678\u00a0901\u00a0234\u00a0567\u00a0000"
  written("від 10000 до 20000") shouldBe "від 10\u00a0000 до 20\u00a0000"
  written("") shouldBe ""
  written("INF") shouldBe "∞"
}

it should "be read back" in {
  read("12\u00a0345,5") shouldBe "12345.5"
  read("\u2212∞") shouldBe "-INF"
}
```

  And about 40 cases `formatnum-…`: each option in both places and in both languages' words, a tag and a nowiki in the number, `1e20`, `1.5E-7`, `.5`, `- 5`, a number of 400 digits, blanks around.
- [ ] **Step 2: Run it.** `sbt "wikitextExpand/testOnly *NumbersSpec *SavedExpansionsSpec"`. Expected: it does not compile; with empty stubs both fail.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Save MediaWiki's answers and run again.** `scripts/wikitext-truth.sh save-expansions 20261227 {file}`. Expected: all pass.
- [ ] **Step 5: Compare 30,000 random numbers and texts with numbers** in each language (`Pages.numbers`, new). Expected: `0 differ`.
- [ ] **Step 6: Commit.** `Numbers written in Ukrainian and English`

---

### Task 2: `plural`, `grammar`, `gender`

**Files:** create `X/Words.scala`. Modify `X/Numbers.scala`, `X/LanguageRules.scala`. Test: `T/WordsSpec.scala`, the groups `plural-`, `grammar-`, `gender-`.

**Interfaces — consumes** `LanguageRules`, `Numbers.read`. **Produces:** `LanguageRules.plural(count: Double): PluralForm`, an enum in the order in which the language's forms are given, with its CLDR name (`one`, `few`, `many`, `other`); `LanguageRules.inCase(word: String, name: String): String`; the ids `plural`, `grammar`, `gender`.

`plural`, by `Leximorph\Handler\Plural`: a form with a `=` is one for that number or for a CLDR name (`few=…`), and is left out otherwise; the others go by their order, the last for all that are missing; a form that is itself the word `few` counts as the form of that name. Ukrainian: `one` for 1, 21, `few` for 2–4, 22, `many` for 0, 5–20, `other` for a fraction. `grammar`: the rules of `languages/data/grammarTransformations/uk.json`, the first that matches; none in English; an unknown case leaves the word.

- [ ] **Step 1: Write the failing test.**

```scala
"plural" should "take the form of the number" in {
  def of(n: String) = expand(s"{{plural:$n|об'єкт|об'єкти|об'єктів|об'єкта}}").text
  Vector("1", "21", "101").map(of).distinct shouldBe Vector("об'єкт")
  Vector("2", "34").map(of).distinct shouldBe Vector("об'єкти")
  Vector("0", "5", "11", "12", "111").map(of).distinct shouldBe Vector("об'єктів")
  Vector("1,5", "0.1").map(of).distinct shouldBe Vector("об'єкта")
}

it should "take a form that is given for the number, and the last for one that is missing" in {
  expand("{{plural:0|0=жодного|один|кілька}}").text shouldBe "жодного"
  expand("{{plural:7|один|кілька}}").text shouldBe "кілька"
  expand("{{plural:7}}").text shouldBe ""
}

"gender" should "be a problem for an account that may have told one" in {
  expand("{{gender:ExampleUser|a}}").text shouldBe "a"
  expand("{{gender:|a|b|c}}").text shouldBe "c"
  expand("{{gender:ExampleUser|a|b|c}}").problems.map(_.kind) shouldBe Vector(Kind.NoFunction("gender"))
}
```

- [ ] **Step 2: Run it.** Expected: the calls stay as they are written, `NoFunction`.
- [ ] **Step 3: Implement.** The CLDR rules of the two languages are written by hand; a test goes through every whole number up to 1,000 against the saved answers.
- [ ] **Step 4: Compare 30,000 random calls** in each language with MediaWiki. Expected: `0 differ`.
- [ ] **Step 5: The first pull request.** The tests of the module, `scalafixAll --check`, the formats and `compatCheck`; a fresh reviewer; then the pull request with this plan.

---

### Task 3: Dates as PHP reads them

The largest part. A page may give anything: the dates in the Ukrainian Wikipedia's templates are mostly `-30 day`, `+3 hours`, `now-365 days`, `2026-1-1 + 5 second`, `last year`, or put together of parameters.

**Files:** create `X/PhpDate.scala`, `X/DateForms.scala`, `X/PhpZones.scala` with `zones.tsv`; `R/dates/php-8.3.tsv`; the mode `dates` in the script. Test: `T/PhpDateSpec.scala`, `T/ComparePhpDates.scala` (a main, by hand).

**Interfaces — produces:** `PhpDate.read(text: String, now: Instant): Either[PhpDate.Refused, ZonedDateTime]`, the default zone UTC, `Refused.Invalid` or `Refused.NotRead` (what we know that we do not read).

How it works, after timelib's `parse_date.re`: at each place every form is tried, the longest match wins and among equals the first in the list; each fills in fields (year, month, day, hour, minute, second, zone) or adds to the relative ones (days, months, weekdays, `first day of`); a field given twice, or a sign that no form takes, is `Invalid`. In the end the absolute fields are put together, then months, then days, then hours are added, each overflowing into the next. A word that is neither a form, a zone of `zones.tsv` nor a zone's identifier is `Invalid`. `zones.tsv` is written by the script from `DateTimeZone::listAbbreviations()`.

- [ ] **Step 1: The truth.** `scripts/wikitext-truth.sh dates {in} {out}` gives for each line `Y-m-d H:i:s P` or `invalid`, at the time 2026-01-02 03:04:05 UTC. Save about 400 chosen dates (every form of PHP's documentation, those in the pages' shapes, wrong ones) and 2,000 random ones made of pieces of forms.
- [ ] **Step 2: Write the failing test.** `PhpDateSpec` goes through the saved file, and by hand:

```scala
"PhpDate" should "read what pages give" in {
  read("now - 9 days") shouldBe "2025-12-24T03:04:05"
  read("last year") shouldBe "2025-01-02T03:04:05"
  read("2025-01-01+90000 second") shouldBe "2025-01-02T01:00:00"
  read("12.3.2020") shouldBe "2020-03-12T00:00:00"
  read("1.5.20") shouldBe "2026-01-02T01:05:20"
  read("31.02.2020") shouldBe "2020-03-02T00:00:00"
  read("first day of next month") shouldBe "2026-02-01T03:04:05"
}

it should "refuse what PHP refuses" in {
  Vector("1 січня 2020", "2020-13-45", "20200", "5", "foo", "2020-01-01 25:00").foreach: text =>
    withClue(text)(PhpDate.read(text, Now) shouldBe Left(Refused.Invalid))
}
```

- [ ] **Step 3: Run it.** Expected: all fail.
- [ ] **Step 4: Implement.**
- [ ] **Step 5: Compare 200,000 random dates** with PHP. Expected: `0 differ` but for `NotRead`, which must be under 1 % of them and none of the shapes counted in the pages; what is not read goes in `DECISIONS.md`.
- [ ] **Step 6: Commit.** `Dates read as PHP reads them`

---

### Task 4: `#time` and the names of months and days

**Files:** create `X/DateFormat.scala`, `X/Times.scala`. Modify `X/Clock.scala`, `X/Notices.scala`, `X/LanguageRules.scala`. Test: `T/TimesSpec.scala`, the groups `time-`, `timef-`, `month-`.

**Interfaces — consumes** `PhpDate.read`, `Numbers.ungrouped`. **Produces:** `DateFormat.written(format: String, time: ZonedDateTime, names: TimeNames): String`; `TimeNames` (`month`, `monthOf` (the genitive), `monthShort`, `day`, `dayShort`, each by its number), from the wiki's messages (`january`, `january-gen`, `jan`, `sunday`, `sun` and their like) for the wiki's own language, else and for the other language from `LanguageRules`; the ids `time`, `timel`, `timef`, `timefl`, and the variables `currentmonthname`, `currentmonthnamegen`, `currentmonthabbrev`, `currentdayname` with `local…`.

- `#time` has the format, the date, a language and whether the zone is the wiki's. A language that is not known to MediaWiki is the wiki's own; whether another code is known is not told here, so it is `NoLanguage`.
- Four digits alone are a year at 00:00. An empty date is the expansion's time.
- Errors by their messages, in `<strong class="error">`: `pfunc_time_error`, `…_too_long` when a page's formats pass 6,000 bytes, `…_too_big` after 9999, `…_too_small` before 0, `pfunc_timef_bad_format`.
- MediaWiki keeps a result by format, date and language within one page and does not count it again towards the 6,000.
- `"…"` and `\` in a format are literals; `xn`, `xN` write digits as they are; `xr` in Roman numbers up to 10,000.

- [ ] **Step 1: Write the failing test.**

```scala
"#time" should "write a date in the wiki's language, or the one that is asked for" in {
  expand("{{#time:j xg Y|2020-3-1}}").text shouldBe "1 березня 2020"
  expand("{{#time:F Y|2020-3-1|en}}").text shouldBe "March 2020"
  expand("{{#time:xrU|3}}").text should include("strong class=\"error\"")
  expand("{{#iferror:{{#time:Y|1 січня 2020}}|так|ні}}").text shouldBe "так"
  expand("{{#time:Y|2020}}").text shouldBe "2020"
  expand("{{#time:d\".\"m|2020-3-1}}").text shouldBe "01.03"
  expand("{{#timel:H:i|2020-07-01 00:00}}").text shouldBe "03:00"
  expand("{{#time:F|now|pl}}").problems.map(_.kind) shouldBe Vector(Kind.NoLanguage("pl"))
}
```

- [ ] **Step 2: Run it.** Expected: `NoFunction("time")`.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Compare 30,000 random calls** in each language with MediaWiki: every letter of a format, dates of Task 3. Expected: `0 differ`.
- [ ] **Step 5: Hostile pages,** in `HostileExpansionSpec`, each within 5 s: a date of 1 MB, of signs and digits, of spaces; `+999999999999999999 years`; 100,000 calls of `#time`; a number of 1 MB in `formatnum`; 100,000 forms of `plural`.
- [ ] **Step 6: Commit.** `Times written by a format`

---

### Task 5: Real pages, documents, the second pull request

- [ ] **Step 1: The real pages again.** The 23,563 pages of `{cache}/perf/2026-12-27-expansion/` against MediaWiki, now without the stand-ins for these functions, with `nice`. No download. Expected: no difference without a cause that is noted; report how many more pages are whole.
- [ ] **Step 2: Time** of the same pages as before: no slower than the last note's figures by more than a tenth.
- [ ] **Step 3: Documents.** Counts only, in the note `docs/research/2026-12-27-wikitext-expansion.md`; `wikitext-expand/DECISIONS.md`; `ExpansionSite`'s scaladoc on the messages worth asking for, with a list `ExpansionSite.MessageKeys`; the README's example asks for them; `docs/compatibility.md`; CONTRIBUTING.md (the mode `dates`, the language).
- [ ] **Step 4: The second pull request,** checked and reviewed as in Task 2.
