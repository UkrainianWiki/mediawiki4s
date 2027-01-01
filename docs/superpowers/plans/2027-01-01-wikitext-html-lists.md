# Lists in HTML: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans (or superpowers:subagent-driven-development) to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `Document.lists` gives the lists written as `<ul>`, `<ol>` and `<dl>` too, as MediaWiki makes them, with those of marks in their items and the other way round.

**Architecture:** As for tables in HTML. `ListReader` is split: `ListLines` goes over the lines and turns marks into tags, as `BlockLevelPass` does; the page's own tags of lists, and the borders of its tables, are put between them in the order of the text. `ListReader` makes the lists of that one sequence by HTML's rules for lists.

**Tech Stack:** Scala 3.9.0, ScalaTest; Java 21 with JUnit for the one member in `wikitext/java`; MediaWiki 1.47 in the test container for the recorded answers.

**Spec:** [the design](../specs/2027-01-01-wikitext-inline-design.md), "Lists"

## Global constraints

- MediaWiki 1.47's classic parser decides. Its answers are written by `scripts/wikitext-truth.sh` only, never by hand.
- No depth of lists takes stack of the thread; the time grows with the text.
- A text with neither a mark nor `<ul`, `<ol` or `<dl` is not made into lines.
- Nothing public but `WikiList.isHtml` is added, and nothing is removed.
- Texts of real pages stay outside the repository, in `~/.cache/mediawiki4s/perf/2027-01-01-html-lists/`.

## The rules, as MediaWiki's answers have them

| Text | What is given |
| --- | --- |
| `<ul><li>a<li>b</ul>`, `<dl><dt>a<dd>b</dl>`, `<ul><li>a` | an item ends at the next one of its list, at the list's end and at the text's end |
| `* a <ul><li>b</li></ul> c` | the list in HTML is under the item `a  c`, and its words are not the item's |
| `<ul><li>a⏎* b⏎</li></ul>` | the list of marks is under the item `a` |
| `<ul><li>a</li><ul><li>b</li></ul></ul>`, `<ul>⏎* a⏎</ul>` | two lists: the inner one stands in no item, so it is given by itself |
| <code>{&#124;⏎&#124; &lt;ul&gt;&lt;li&gt;a⏎&#124; b⏎&#124;}</code> | the cell's end ends the list, and a `</li>` in the next cell does nothing |
| `<ul><li><div>a<li>b</div></ul>` | a `<div>` does not keep an item open; a table does |
| `<ol><li>a</ul><li>b</ol>` | an end tag of another kind does nothing |
| `<ul><li/>a</ul>` | an empty item |
| `<ul></ul>`, `<ul>⏎* a⏎</ul>` | a list without items is given too, with `items` empty |
| `<li>a</li>` in no list, `*<li>a</li>` | no list of its own; behind a mark it begins the next item of the mark's list |
| `<dl><li>a</li></dl>`, `<ul><dd>a</dd></ul>` | the item is given; `isTerm` is true for `<dt>` only |

The design said that what stands in a list but in no item is not given. That holds for text. For a list it is changed here, since a list written right in another one is common and would be lost.

## Review focus

1. **Code that took `lists.head` for the first list of marks:** a `<ul>` before it is now the first. The documents say so, and how to leave them out (`filterNot(_.isHtml)`).
2. **`words` of an item or a cell with a list in HTML in it:** its words leave the item and are in its `lists`. A cell has no `lists`, so its words stay as they are, as for lists of marks.
3. **A `<ul>` that is never closed before a long page:** the lists of marks behind it are still found, each where MediaWiki has it.
4. **A `</ul>` or `</li>` too many:** the lists behind it are those that MediaWiki shows.
5. **Lists in the expanded text of a navigation box:** `<div><ul><li>` with `<li>` lines and tables around.

---

### Task 1: The cases and MediaWiki's answers

**Files:** `wikitext/html/src/test/resources/html/lists.jsonl`; test `ListsAsMediaWikiSpec`, `ListShape` (reads the lists in HTML of ours now)

- [ ] Add the 50 asked texts of `asked.jsonl` and about 40 more as `html-1…`: each row of the table above, with `ol` and `dl`; end tags too many, before, in and behind a list; lists in `<div>`, `<span>`, `<b>`, `<blockquote>`, `<ref>`, `<poem>`, a caption, a heading; tags in comments, `<nowiki>`, `<pre>`, calls and attributes; categories and files in and between items; marks of every kind before, in and behind a list; `<LI >`, a tag over two lines.
- [ ] Record twice, equal; the answers of the old cases do not change. `ListsAsMediaWikiSpec` fails for the new ones only. Commit with task 3.

### Task 2: The reader in two steps, with nothing changed

**Files:** create `ListLines.scala`, `ListTag.scala` in `wikitext/core/src/main/scala/…/wikitext/`; modify `ListReader.scala`

**Interfaces, all `private[wikitext]`:** `enum ListTag` with `Begin(kind: ListKind, at, isHtml)`, `End(kind, at, until)`, `Item(isTerm, at, until, isHtml)`, `ItemEnd(isTerm, at, until)`, `Border(at, until, isEnd)` for a table's cell; positions of `SourceLines.text`. `ListLines(…).tags: Vector[ListTag]`; `ListReader.read(document): Vector[WikiList]` as now.

- [ ] Move the reading of lines; the tests of core, html and the metrics bot pass with none changed. Commit.

### Task 3: The tags of HTML

**Files:** `SourceLines.scala` (`listTags` beside `tableTags`, both from one walk), `ListReader.scala`, `WikiList.scala` (`isHtml`, scaladoc), `Document.scala` (scaladoc of `lists`), `Words.scala`/`CellSource.scala` (an item's words without its `lists`); `wikitext/java/…/WikiList.java`, `Faces.scala`; tests `ListReaderSpec`, `caller/ReadListsSpec`, `ListsTest` (Java)

- [ ] Write in `ListReaderSpec`, and watch each fail: every row of the table above with `kind`, `isHtml`, the items' `text`, `words`, `isTerm` and `lists`; `page.text(list.span)` from `<ul>` to `</ul>`; `item.span` from `<li>` to its `</li>`, or to its last character without one.
- [ ] Implement. One stack of open lists, items and cells; an item's tag looks as far as the innermost list or cell, a list's end as far as the innermost cell.
- [ ] `ListsAsMediaWikiSpec`: PASS. A case that cannot be right is added there with its reason.
- [ ] Java: `isHtml()`; `SameAsScalaSpec` over the new cases. Commit.

### Task 4: Random and hostile texts

- [ ] 3,000 random texts with marks, tags of lists, tables and `<div>`s, with a fixed seed, against the renderer. Put one wrong rule in, see it fail, take it out. In each: what is in a list stands within its span, and what stands beside it does not overlap, but for lists right in a list.
- [ ] `HostileInputSpec`, on a small stack, each under its limit: 100,000 `<ul><li>` in each other, closed and not; 200,000 `<li>` in one list; 200,000 `</li>` alone; `<ul>` and `*` in turn; 100,000 cells with an open list each; 200,000 `<ul` without a `>`. Commit.

### Task 5: Real pages, time, the comparison

- [ ] The 225 articles against MediaWiki's HTML: all 1,712 lists by kind and items, and with words. Each that differs is corrected or listed with its reason.
- [ ] The metrics bot's tests, and its figures on the kept pages before and after: none may change.
- [ ] Processor time of `lists` before and after, on the three texts of the earlier notes.
- [ ] The two suites' lines for a list; `answers parser-features`, and the page made again if an answer changes.
- [ ] The numbers go into `docs/research/2026-12-31-wikitext-lists.md`, with the date. Commit.

### Task 6: Documents, review, pull request

- [ ] README of `core` and `java` ("Lists written as HTML are not read" goes; `filterNot(_.isHtml)`), `DECISIONS.md` (the rules come in, the gap goes), `CLAUDE.md`.
- [ ] `scalafmtCheckAll`, `scalafixAll --check`, `compatCheck`, `DocumentsSpec`, `DocSnippetsSpec`, all wikitext modules' and the metrics bot's tests, private strings.
- [ ] One fresh reviewer over the whole branch, with "Review focus"; correct what it finds, each with a test that failed first.
- [ ] Open the pull request, and merge it through the queue as the owner approved.
