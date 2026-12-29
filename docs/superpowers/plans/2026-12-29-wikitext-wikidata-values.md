# Wikidata, step 3: Values as text: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `{{#property:…}}`, `{{#statements:…}}` and the Lua functions that write values out (`renderSnak`, `formatValue`, `formatPropertyValues`, `formatStatements` and the lists) give what Wikibase gives.

**Architecture:** `ValueText` in `wikitextWikidata` writes one snak in one of two forms, plain or rich. The parser functions and Lua call the same code. The parser functions reach the expander through the port that modules already use (`Scripts`), so a page has
one state for both: the items it read, its limit and its usage. `LuaModules().having(Wikidata(source, settings))` stays all that a caller writes.

**Tech Stack:** Scala 3.9.0, no new library; ScalaTest; the judge of `scripts/wikitext-truth.sh save-wikidata wikitext/wikidata/src/test/resources/wikidata/mediawiki-1.47.jsonl`.

**Spec:** [the design](../specs/2026-12-29-wikitext-wikidata-design.md), with [what 200 articles show](../../research/2026-12-29-wikitext-wikidata.md).

**Two pull requests:** tasks 1 to 4 are the first, the plain form, which 138 of the 200 articles wait for (136 for `{{#property:}}`, 2 for `formatPropertyValues`). Tasks 5 and 6 are the second, the rich form.

## Global Constraints

- Wikibase REL1_47 at the commit of `scripts/extension-source.sh` decides, with its libraries `data-values/{number,geo,time}`. Our own code; no file of theirs is added.
- MediaWiki's answers come before our code: each task's cases go to the judge first and fail here first.
- Languages: Ukrainian and English. Another one is `NoLanguage`, as elsewhere, wherever a number, a date or a message is written.
- What cannot be told leaves the call as it is written, with a problem. Never an empty text in its place.
- Nothing of a real item goes into the repository.
- Style: scalafix, scalafmt, warnings fatal; no `var`, no `null`, no magic numbers. Decisions and gaps go to `wikitext/wikidata/DECISIONS.md` alone.

## Facts read in the PHP, to be confirmed by the judge

| Type | Plain (`#property`, `renderSnak`) | Rich (`#statements`, `formatValue`) |
| --- | --- | --- |
| item, property | the label by the chain of languages, else the id | `[[page\|label]]` for an item with a page on this wiki, else the label or id |
| text, external identifier | the text | the text; an identifier is `[address text]` by the property's P1630 |
| address on the web | as it is, **not escaped** | as it is |
| text in a language | the text | `<span lang="…">text</span>` |
| file of Commons | its name | `[[File:name\|frameless]]` |
| quantity | the number as the language writes it, `±` the margin, the unit's label | the same |
| time | by precision 0 to 11, years before our era, no calendar | the same |
| coordinates | `50°27'0"N, 30°31'24"E`, by the precision | the same; `<maplink>` on Wikimedia's wikis |
| unknown value, no value | the messages `wikibase-snakview-snaktypeselector-{somevalue,novalue}` | the same |

- Everything else is escaped as `wfEscapeWikiText` does (`Escaping.wikitext`). Several values are joined by the language's `comma-separator`; empty ones are left out. In the rich form each value and the whole list stand in a `<span>`.
- `#property` takes the best statements of the page's own item or of `from=`. An id that is none, or the page without an item, gives an empty text. A first use of a foreign item by `from=` is expensive; over the limit it gives an empty text.
- A property that is not there gives `<p class="error wikibase-error">` with `wikibase-property-render-error` and the category `unresolved-property-category`; from Lua it gives `nil`.
- The result is read again as wikitext (`noparse` is false).
- Usage: `C.{property}` of the item, the languages asked for of each label (`L.uk`, …) and of each unit, and `T` of each item in the rich form.

## Review Focus

1. **A value that looks like wikitext** (`[[x]]`, `{{t}}`, `|`, a line that begins with `*`): it shows as text, inside a template's argument and a table cell too; an address is the one exception, as in Wikibase.
2. **An odd date:** the year 0, 13,800,000,000 years before our era, month 0 with precision "day", 29 February of a year without one, a year of one or two digits.
3. **An odd quantity:** 40 digits, `-0`, bounds that are not symmetric, a unit whose item is missing or not known.
4. **An item without a label in any language of the chain, and a value that names a merged item.**
5. **A page that mixes both ways:** `{{#property:}}` and modules share the limit of 500 items, and a call that was given up does not make the other begin anew.

---

### Task 1: Parser functions of an extension

**Files:**
- Modify: `wikitext/expand/…/{Scripting,Functions,Run}.scala`, `wikitext/lua/…/{LuaExtension,LuaModules}.scala`, `wikitext/lua/…/scribunto/ScriptRun.scala`
- Test: `wikitext/lua/…/LuaExtensionSpec.scala`

**Interfaces, produced:**
```scala
// wikitextExpand
private[mediawiki4s] trait Scripts:
  /** What the parser function `id` of an extension gives, as wikitext that is read again; `None` when there is no such function. */
  def function(id: String, call: ExtensionCall): Option[String]
/** `first` is what follows the colon; `named` gives a named argument, expanded when it is asked for. */
private[mediawiki4s] final class ExtensionCall(val first: String, named: String => Option[String]):
  def argument(name: String): Option[String]

// wikitextLua, in LuaExtension.OnPage
def parserFunctions(calls: Calls): Map[String, ExtensionCall => String]    // by MediaWiki's id: "property"
```
`Functions.result` asks `Scripts` before it throws `NoFunction(id)`. A page without modules but with such a call begins `Scripts` too.

- [ ] **Step 1: Failing tests** with the made-up extension of the spec: a function gets its first and named arguments expanded; gives `'''x'''`, which is read as wikitext, and `{{t}}`, which is expanded; shares a counter with the library of the same extension, also after a call
  was given up; `Calls.fail` and `stop` in it show the notice; without the extension the problem is still `NoFunction(property)`.
- [ ] **Step 2:** `sbt "wikitextLua/testOnly *LuaExtensionSpec"`. Expected: does not compile.
- [ ] **Step 3:** Write it.
- [ ] **Step 4:** `sbt wikitextExpand/test wikitextLua/test wikitextHtml/test`. Expected: all pass, saved answers unchanged. Commit.

### Task 2: MediaWiki's answers for values

**Files:** the generator of the cases (`~/.cache/mediawiki4s/perf/2026-12-29-wikidata-use/cases/make.py`), `docker/wikitext/Truth.php` where a setting is missing (P1630 as `formatterUrlProperty`), `wikitext/wikidata/src/test/resources/wikidata/{cases.jsonl,mediawiki-1.47.jsonl}`, `SavedWikidataSpec`

- [ ] **Step 1:** Made-up items with one property per type, and a page for each of: precisions 0 to 11 on both sides of our era, both calendars; 20 quantities (whole, fraction, negative, 5 digits and more, margin, unit with and without a label); coordinates by 8 precisions, all
  four directions; each text of Review Focus 1; unknown and no value; ranks; two values, one of them empty.
- [ ] **Step 2:** Each as `{{#property:P…}}`, `{{#statements:P…}}`, `renderSnak`, `formatValue`, `renderSnaks`, `formatValues`, `formatPropertyValues`, `formatStatements`. Then the ways to call: by label, by a wrong label, `from=` with an item, a wrong id, a merged item, no id; 501 foreign
  items with `from=`; the plain form in an English wiki too.
- [ ] **Step 3:** `scripts/wikitext-truth.sh save-wikidata wikitext/wikidata/src/test/resources/wikidata/mediawiki-1.47.jsonl`. Compare the answers with the table above and correct the table where it is wrong.
- [ ] **Step 4:** `sbt "wikitextWikidata/testOnly *SavedWikidataSpec"`. Expected: the new groups fail with `NoFunction` and `NoLuaFunction`. Commit with task 3.

### Task 3: Values in the plain form

**Files:**
- Create: `wikitext/wikidata/…/{ValueText,TimeText,QuantityText,CoordinateText}.scala`, a spec for each of the last three
- Modify: `ItemMessages.scala` (the 21 messages of dates and unknown values, `wikibase-property-render-error`), `ScriptLanguage` where a date in the language's form is missing

**Interfaces, produced:**
```scala
private[wikidata] final class ValueText(page: ScriptPage, kept: KeptEntities, language: ScriptLanguage):
  /** One snak, escaped; empty for what has nothing to show. */
  def plain(snak: Php): String
  def list(texts: Vector[String]): String
private[wikidata] object TimeText:
  def of(time: String, precision: Int, words: TimeText.Words): String         // MwTimeIsoFormatter.php
private[wikidata] object QuantityText:
  def of(amount: String, bounds: Option[(String, String)], number: String => String): String
private[wikidata] object CoordinateText:
  def of(latitude: Double, longitude: Double, precision: Option[Double]): String   // LatLongFormatter.php; PHP's round and sprintf
```

- [ ] **Step 1: Failing unit tests:** `+2001-02-03` with precision 11 is `3 лютого 2001`; `-0044-00-00` with 9 is `44 до н. е.`; `+1950` with 8 is `1950 десятиріччя`; `+1234.50` is `1234,5` and `+12345.6` as `formatNum` groups it; 50.45 and 30.5233 with 1/3600 are `50°27'0"N, 30°31'24"E`;
  the odd ones of Review Focus 2 and 3 as the judge answered them.
- [ ] **Step 2:** Run them. Expected: do not compile.
- [ ] **Step 3:** Write the four files. The type is the snak's own `datatype`, else that of its property; a type that is not in the table is `Unsupported(NoValueType(type))`, a new kind of problem.
- [ ] **Step 4:** `renderSnak`, `renderSnaks` and `formatPropertyValues` over it (`EntityFunctions`), with the ranks that Lua gives.
- [ ] **Step 5:** `sbt wikitextWikidata/test`. Expected: the plain groups of the saved answers pass, and of `suites/wikibase.tsv` the lines of the plain form are gone. Commit.

### Task 4: `{{#property:}}`, and the first pull request

**Files:** create `wikitext/wikidata/…/PropertyFunction.scala`; modify `Wikidata.scala`, `WikidataSettings` (`repositoryName`, for `{{WBREPONAME}}`), `DECISIONS.md`, `README.md`, the research note, `parser-features/`

- [ ] **Step 1:** The function by the facts above; the error, its category, `from=`. `{{WBREPONAME}}` gives the name, so the notice of the 501st item is whole: `limit-1` and `limit-3` leave the exceptions of `SavedWikidataSpec`.
- [ ] **Step 2:** `sbt wikitextWikidata/test`. Expected: every group but the rich one passes.
- [ ] **Step 3:** The 200 real articles (`judge/ours/run.sh` with `in/whole.jsonl`) against MediaWiki's kept answers. Expected: no page waits for `{{#property:}}`; each page without a problem has the same words and usage. A difference is looked into and fixed, or is a line of `DECISIONS.md`.
- [ ] **Step 4:** Whole-build tests, `scalafixAll --check`, `scalafmtCheckAll`, `compatCheck`; one fresh review; the pull request, merged only on the owner's approval.

### Task 5: Values in the rich form

**Files:** modify `ValueText.scala` (`rich(snak: Php): String`), `EntityFunctions.scala`, `PropertyFunction.scala` (`statements`)

- [ ] **Step 1:** The rich groups of task 2 fail. Add cases for an identifier whose property has no P1630, two of them, and one with `$1` twice; an item with a page here, without one, and one whose page has another name than its label.
- [ ] **Step 2:** Write `rich`; `formatValue`, `formatValues`, `formatStatements` and `#statements` over it.
- [ ] **Step 3:** Coordinates give `<maplink>` where `WikidataSettings.hasMaps` says so, as on Wikimedia's wikis; the renderer then tells `NoTag(maplink)`. Values that are a table or a map shape of Commons give a link, as Wikibase does.
- [ ] **Step 4:** `sbt wikitextWikidata/test`. Expected: all groups pass, no exception but `label by language-29`; `suites/wikibase.tsv` is empty. Commit.

### Task 6: The second pull request

- [ ] **Step 1:** The 200 articles again, with the pictures and links compared too; the median time beside step 2's.
- [ ] **Step 2:** The design's status, the research note, the comparison table. The checks and the review as in task 4.

## Not in this plan

Items from the API (step 4) or a dump (step 5); labels asked for in batches; pages in several scripts (Chinese, Serbian); lexemes and formulas; `{{#commaSeparatedList:}}`, `{{noexternallanglinks}}` and `{{SHORTDESC:}}`, which show nothing of an item.
