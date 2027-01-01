# Broken markup reported, step 1 Implementation Plan

> **For agentic workers:** use superpowers:executing-plans to implement this plan task by task. Steps use checkbox (`- [x]`) syntax.

**Goal:** `Document.faults` tells what is broken in the calls, links, tags and parameters of a page, and where.

**Architecture:** A finder in `wikitext/core` walks the tree that the parser made already. What never closed is text there, so the finder looks for openings and ends in `Node.Text` alone; it reads no source by patterns of its own. Each kind is a small object of its own with one rule.

**Tech Stack:** Scala 3, ScalaTest; nothing new.

**Spec:** [the design](../specs/2027-01-01-reporting-broken-markup-design.md), its step 1. Steps 2–5 (HTML tags, tables and quotes; a template's fields; repairs; Java and a command) get their plans after the numbers of task 4, which may change what they take in.

## Global Constraints

- A kind with more than 1 in 10 false alarms is not shipped.
- Finding the faults takes at most a tenth of the time of reading the page with its links.
- No text of the page is in a `Fault` but a name of a tag or a parameter.
- Pages of wikis stay in the cache folder; the repository gets made-up cases and numbers only.
- `edited`, `set` and `remove` do not change.

## Review Focus

- `[https://example.org a [b]]`: the `]]` ends two single brackets, so nothing is stray.
- `{|` … `|}}` of a table in a call, and `|}` at a line's start followed by `}`: no stray `}}`.
- `[[a<b]]`, a link that is none for its name: both brackets are there, so neither is a fault.
- `<nowiki>`, `<pre>`, `<syntaxhighlight>` and `<math>` hold anything: nothing in them is looked at.
- A page of 100,000 openings gives its faults within the time of `HostileInputSpec`.

## The names

```scala
/** Something broken. `span` is the piece to show; `related` are the others that belong to it. */
final case class Fault(kind: FaultKind, span: Span, related: Vector[Span])

/** More cases may come in any release, so a `match` needs a last `case _`. */
enum FaultKind:
  case UnclosedCall, UnclosedLink             // `{{`, `{{{` and `[[` without an end
  case StrayEnd                               // `}}`, `]]`, `</ref>`, `-->`
  case UnclosedTag(name: String)              // `<ref>` without `</ref>`, `<ref` without `>`
  case UnclosedComment
  case SwallowedCalls                         // related: the calls in the value
  case DoubledParameter(name: String, isSame: Boolean) // related: the earlier ones

// Document, in the order of the text
lazy val faults: Vector[Fault]
```

### Task 1: brackets

**Files:** create `Fault.scala` and `FaultFinder.scala` in `wikitext/core/src/main/scala/…/wikitext/`; modify `Document.scala`; test `FaultsSpec.scala`, `HostileInputSpec.scala`.

**Produces:** the names above with the first three kinds for brackets; `private[wikitext] object FaultFinder { def in(page: Document): Vector[Fault] }`.

The rule: the texts of one list of siblings are read from left to right with a stack of runs of `{` and one of `[`. An end takes from the innermost run, single brackets too. Left at the end are the unclosed runs of two or more; an end that finds nothing and has two characters is stray. A `|}` that begins a line takes its `}` with it. Each name, value, label, heading, and content of a tag is a list of its own.

- [x] Failing tests, each `faults` as `(kind, text of the span)`:
  `{{a|b` → UnclosedCall `{{`; `{{{a` → UnclosedCall `{{{`; `[[a` → UnclosedLink `[[`; `a}}` → StrayEnd `}}`; `a]]` → StrayEnd `]]`; `{{a|[[b}}` → UnclosedLink and UnclosedCall, as the `[[` keeps the call open; and none for the five lines of Review Focus, `{{a}}`, `[[a]]`, `{a}`, `[a]`, `{{{1|}}}`, `-{a}-`.
- [x] See them fail; write the finder; see them pass.
- [x] `faults` of every text in `HostileInputSpec`'s `inputs`, in its time.
- [x] `sbt wikitextCore/test`, scalafmt, scalafix; commit.

### Task 2: tags and comments

**Consumes:** `TreeReader.isTag`, the opening and closing patterns of `Surroundings` (moved to a file of their own, `TagMarks.scala`, and used by both).

- [x] Failing tests: `<ref>a` → UnclosedTag("ref") `<ref>`; `<ref name="a"` → the same with the span to the line's end; `a</ref>` → StrayEnd `</ref>`; `<!-- a` → UnclosedComment `<!--`; `a -->` → StrayEnd `-->`; `<ref name="a">b <ref>c</ref>` → UnclosedTag("ref") at the **first** tag, whose content has an opening of its own name; none for `<ref name="a" />`, `<br>`, `<nowiki><ref></nowiki>`, `{{#tag:ref|a}}`, `-->` in an arrow of `<math>`.
- [x] `<noinclude>`, `<includeonly>` and `<onlyinclude>` give none: a template may open one and never end it.
- [x] Implement, all green; commit.

### Task 3: swallowed calls and doubled parameters

**Consumes:** `TemplateCall.title`, `Surroundings.holdsCallOf`, `HiddenCalls`.

- [x] Failing tests:
  `{{Row|a=<ref name="x">b}}\n{{Row|a=<ref>c</ref>}}` → SwallowedCalls at `<ref name="x">` with the second `{{` in `related`, and UnclosedTag("ref") at the same place;
  a `{{Row}}` in `<nowiki>` and one that rightly stands in a `{{Row}}` → none;
  `{{a|b=1|b=2}}` → DoubledParameter("b", false) at the second, `related` the first; `{{a|b|1=b}}` → DoubledParameter("1", true); `{{#switch:a|b=1|b=2}}` and `{{a|{{{x}}}=1|{{{x}}}=2}}` → none.
- [x] Only the tags that stand right in an argument's value are asked, so that the time grows with the page.
- [x] Implement, all green; commit.

### Task 4: what it finds on real pages

**Files:** `CountFaults` in `wikitext/tools` (reads a dump as `MarkupCount` does; writes the number of pages and faults by kind, and a sample drawn with a fixed seed); the note `docs/research/{date}-broken-markup.md`; data and scripts in `~/.cache/mediawiki4s/perf/{date}-faults/`.

- [x] A part of each dump of ukwiki, enwiki, dewiki and frwikisource, 100,000 pages in all, articles only: pages with a fault, by kind.
- [x] 100 faults of each kind drawn from ukwiki are read by hand with MediaWiki's HTML of the page: real or false, and why. A kind above 1 in 10 is mended by a rule, or left out with its numbers in the note.
- [x] The 2,510 broken old versions of the monument lists: the editor's `found` (`unclosed`, `unbalanced`, `stray-close`, `duplicate-param`, `swallowed`) against ours, page by page. Each kind of difference gets a reason; a fault of ours gets a test.
- [x] The time of `faults` beside that of `links`, on 1,000 articles.
- [x] `DECISIONS.md`: "No report" becomes what is reported and what is not; `README.md` gets a compiled example. `DocSnippetsSpec`, `DocumentsSpec`; commit.

**One pull request**, reviewed by a fresh reader. The comparison of parsers gets no row for it: no other has been asked.
