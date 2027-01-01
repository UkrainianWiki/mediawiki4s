# Broken markup reported: design

A program that edits a page is told what is broken in it, where, and what may mend it. Today nothing tells it ([the parser's list](../../../wikitext/core/DECISIONS.md#pages-that-are-broken-already)).

## Why

Of 116,474 versions of the Ukrainian monument lists 1,981 edits left something broken ([the lists' note](../../research/2026-12-26-monument-list-markup.md)). What spoils the whole page is mended within an hour; **what spoils one value stays**: text without a field's name for 14 months, half the time. So a report is worth most for what nobody sees on the page. And a broken place makes edits dangerous: a `<ref name="x">` without its slash put up to 435 rows into one value ([the note on editing](../../research/2026-12-26-editing-broken-wikitext.md)).

## What the monument lists editor has worked out

Its finder, fixes and guard are some 1886 lines of TypeScript ([`detect.ts`](../../../apps/monument-lists/editor/detect.ts), [`fixes.ts`](../../../apps/monument-lists/editor/fixes.ts), [`damage.ts`](../../../apps/monument-lists/editor/damage.ts)), tried on the lists' real history. What we take from it:

| What it does | Here |
|---|---|
| It finds 13 kinds of signs. Most need only the text; six need to know the template's fields or its rows. | Two reports: one of any page, one that is told a template's fields. |
| Finding is cheap and apart from mending, which costs a reading of the page for each try. | `faults` finds; `repairs` is asked of one fault. |
| A fix is **proposed, then tried on the whole page**: the sign is gone, no new one is there, every other row is byte for byte the same. Else it is not offered. | The same rule, by reading the page again. |
| Every fix tells the words that it loses. It is "safe" only where one answer is surely right and nothing is lost. | `Repair.loses`, `Repair.isSafe`. |
| The guard is written apart from the code that makes changes, so that it finds that code's mistakes. | The check of a repair does not use the edit's own code. |
| A row that an unclosed row swallowed is counted, and only a start of a row is enough. | `Swallowed(calls)`, by the search that `set` has already. |
| A kind that was mostly false ("without a header") was taken out again. | A kind comes in only with its share of false alarms measured. |

It stays as it is: it runs in a browser, and the Scala parser does not. The two are held together by one file of cases (step 2).

## What is reported

```scala
final case class Fault(kind: FaultKind, span: Span, related: Vector[Span])

// Document
lazy val faults: Vector[Fault]                                  // of any page
def faults(template: String, fields: Set[String]): Vector[Fault] // of the calls of one template
```

`span` is the piece to show, `related` the others that belong to it: the earlier parameters of the name, the calls that are swallowed. `FaultKind` is an enum that may grow.

| Kind | Example | Step |
|---|---|---|
| a call, a link or a parameter that is not closed | `{{a\|b` , `[[a` | 1 |
| an end without a beginning | `}}`, `]]`, `</ref>` | 1 |
| an extension's tag or a comment that is not closed | `<ref>a`, `<!-- a` | 1 |
| calls of a template in a value of the same template, after an open tag | `<ref name="x">` … | 1 |
| a parameter given twice, with whether the values are the same | `\|a=1\|a=2` | 1 |
| a tag of HTML without its end, or ended in the wrong order | `<small>a`, `<b><i>a</b></i>` | 2 |
| a table that is not closed, and text in a table but in no cell | `{\|` …, `\|-⏎a⏎\|b` | 2 |
| a bold or italic mark without an end | `''a` | 2 |
| a field that the template does not have, with the one it is likely a slip of | `\|phto=` | 3 |
| a field's name on a line of a value, its bar lost | `a⏎photo = b` | 3 |
| a value without a name where the template takes none | `\|thumb` | 3 |

**Not faults**, or the report is noise: a missing optional end (`<li>`, `<td>`), old tags (`<center>`), `[[` in `<nowiki>`, a `}}` in a template's own source that closes what another template opens. The last is why the report is for a page as it is viewed; a page in the namespace Template is asked with care, and the documentation says so.

## Repairs

```scala
final case class Repair(edit: Edit, loses: String, isSafe: Boolean)
def repairs(fault: Fault): Vector[Repair]   // on Document
```

Step 4, for the kinds with few answers: take the stray end away; close the tag, at the end of its line or as `<ref name="x" />`; keep the first or the second of two values; put the bar back. **None is ever made by itself** (rule 6 of the note), and `edited` does not change.

## Approaches

1. *From the tree and the readers that we have* (recommended). An unclosed piece is text in the tree, so the finder looks for openings in `Node.Text`, and knows by the tree that nothing closed them. Everything it says agrees with how our parser reads.
2. *Port the editor's finder.* Quick, but it is patterns over the source that a second reader of pages has to agree with, and half of it is about lists of monuments.
3. *Ask Parsoid's linter.* It has 28 kinds and runs on Wikimedia's wikis. But it needs a wiki, tells mostly what changes the look of a page, and not a parameter given twice or swallowed rows. It is our **judge** for step 2's kinds instead: the image has Parsoid and the extension Linter.

## How it is checked

- **Made-up cases** for each kind, and for each thing that is none.
- **Parsoid's linter** on the same cases and on a sample of pages of four wikis, for tags, tables and quotes. Each difference is read and listed.
- **The editor's finder** on the 2,510 broken old versions, which are in the cache only, for the kinds that both have.
- **False alarms:** 100 faults of each kind drawn from the Ukrainian Wikipedia are read by hand, and the share goes into a research note. A kind with more than one in ten false is not shipped.
- **Time:** at most a tenth of reading the page with its links, and `HostileInputSpec` has a case for each opening.
- **Repairs:** each is tried on all faults of its kind in those pages; MediaWiki reads the page before and after.

## Steps, each a pull request

1. `Document.faults` with the five kinds of calls, links and tags; the note with the numbers.
2. Tags of HTML, tables and quotes, against the linter. The file of cases shared with the editor: one JSON file of made-up rows that both suites read.
3. `faults(template, fields)`. A slip of a name by the editor's rule: a distance of 1 up to eight letters, 2 above, none for two or fewer.
4. `repairs`.
5. Java: the same under `javaapi`, and a command in `wikitext/tools` that counts the faults of a dump.

Left out: a report on a wiki or by a bot, changes of the editor, and a fix without a person.

## For the owner

- Is approach 1 right, with the linter as the judge?
- Is the bar of one false alarm in ten right?
