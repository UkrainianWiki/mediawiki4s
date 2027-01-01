# Wikisource: sections and scanned pages Implementation Plan

> **For agentic workers:** use superpowers:executing-plans to implement this plan task by task. Steps use checkbox (`- [ ]`) syntax.

**Goal:** `{{#lst:}}`, `{{#lstx:}}`, `{{#lsth:}}`, `<section>` and `<pages>` give what MediaWiki gives, so that a work of a Wikisource is rendered.

**Architecture:** The three functions are functions of `wikitext-expand`, over the tree that it has of each page. `<section>` and `<pages>` are two extensions of `wikitext-html` by `TagExtension`; `<pages>` writes the wikitext that ProofreadPage writes and has it expanded. What only the wiki knows, the scans of a work and their numbers, comes by `PageSource.scans`.

**Tech Stack:** Scala 3, ScalaTest; nothing new. The judge gets two extensions.

**Spec:** [the design](../specs/2027-01-01-wikisource-pages-design.md), parts 1 and 2. The rules below are read from LabeledSectionTransclusion at `4343d886` and ProofreadPage at `806cb9b3`, both of `REL1_47`; where this plan and their answers differ, they are right.

**Begins when** the highlighting of code is merged: both add to `Extensions.of` and to the judge.

## Global Constraints

- MediaWiki 1.47.1 with these two commits is the judge; the answers are saved by `scripts/wikitext-truth.sh` and made up by nobody.
- A source that does not know the scans leaves `<pages>` as it is written, with a problem; no answer is guessed.
- No page of a Wikisource comes into the repository, and none with `<pagequality user="…">` but with `ExampleUser`.
- No new artifact; `wikitextApi` takes `extWikisource` as it has `extWikibase`.
- Messages in the wiki's language by `ExpansionSite.messages`.
- Patterns made from a section's name are quoted; time grows with the page's length only.

## Review Focus

- A page that includes itself through `#lst`, and two that include each other: the warning of a loop, and an end.
- The same section opened twice, an end before a begin, a begin without an end: text up to the page's end.
- A work of 1,000 scans: one question for the titles, one for the texts, and the limits of a page tell when they are passed.
- `from=iv`, `from=٥`, `from="5 "`, `from=0`, `to` beyond the last, `step=0`, `include=1-3,7`, `exclude` of all.
- A footnote that begins on one scan and ends on the next (`<ref follow=…>`), and a word cut by a hyphen at a scan's end.

## Pull request 1: sections

### Task 1: the judge

**Files:** `scripts/extension-source.sh`, `scripts/wikitext-truth.sh`, `docker/wikitext/*`; cases `sections.jsonl` in the tests of `wikitext/expand` and `wikitext/html`.

- [ ] `labeledsectiontransclusion` in `extension-source.sh` by commit and sha256; the flag `"sections":true` loads it, for a wiki in uk, de, he and en.
- [ ] About 80 cases: each row of the rules in tasks 2 and 3, each of the review's points on sections, in the four languages; the answers saved for expanded text and HTML.
- [ ] The extension's own tests (`lstParserTest`, `lsthParserTest`, `lstIncorrectParserTest`) in `SuiteFiles`, with the known failures listed. Commit.

### Task 2: `#lst` and `#lstx`

**Files:** create `LabeledSections.scala` in `wikitext/expand`; modify `Functions.scala`, `Run.scala`, `Frame.scala`. Test: `LabeledSectionsSpec`.

**Rules, as the extension has them:**

- Without a page, with one that is no title or of another wiki: nothing. In a loop: `<span class="error">` and the message `parser-template-loop-warning`. A page that is missing: `[[its name]]`. Only the page: the page as a template without arguments.
- `#lst:page|a|b`: every stretch from `<section begin=a>` to `<section end=b>`; `b` left out is `a`; an empty `a` is the page's beginning, and then only one stretch. `#lstx:page|a|text|b`: all else, `text` once for each stretch, nothing where it is left out.
- Names are trimmed; over 2,048 bytes of either: nothing.
- Only tags at the top of the page's tree count. The attribute may be in `"`, `'` or bare, its name in any case of letters, the tag in any place among other attributes; the section's own name has to be exact.
- What stands inside a `<section>…</section>` is expanded and kept, but for the tag that begins a stretch.

- [ ] Failing test by the saved cases (`SavedExpansionSpec`) and one for each rule in `LabeledSectionsSpec`.
- [ ] The names `#lst`, `#section`, `#lstx`, `#section-x` and the wiki's own (`#Abschnitt`, `#קטע`) come from the magic words of its siteinfo. The tag's and the attributes' own names are not in siteinfo: a table of the extension's languages (`de`, `he`, `pt`), from `HOOK_TRANSLATION` in its `Hooks.php`.
- [ ] `Used` has the page among the templates; `Problem.NoFunction` of these names goes. Commit.

### Task 3: `#lsth` and the tag

**Files:** `LabeledSections.scala`; create `html/tags/SectionTags.scala`; modify `Extensions.scala`.

- `#lsth:page|heading|to` looks in the page's source, in any case of letters, for a line `== heading ==`; from behind it up to the line of `to`, or else to the next heading of its level or above; an empty heading begins at the top; none found: nothing. The result is trimmed, and its headings are numbered on from those before it.
- `<section …/>` and `<section>text</section>` show nothing on the page that has them.

- [ ] Failing tests by the saved cases; a page of 2 MB with 20,000 lines of `=` ends within the limit of `HostileInputSpec`.
- [ ] `README.md`, `DECISIONS.md` of `expand` and `html`; the names in the comparison of parsers asked and the page made again; all suites of the wikitext modules, scalafmt, scalafix; commit.

## Pull request 2: `<pages>`

### Task 4: the judge, and what the source tells

**Files:** as in task 1, with `proofreadpage` and the flag `"scans":true`; `PageSource.scala`, `LiveWiki.scala`, `build.sbt`.

**Produces:**

```scala
// PageSource
/** The scans of the work whose index page is `index`; `None` where the source does not know them. */
def scans(@unused index: PageTitle): Option[ScansOf] = None

/** @param number as the index's list of pages shows it, a piece of HTML */
final case class Scan(title: PageTitle, number: String)
/** @param isFile whether the scans are of one file with pages, and not files of their own */
final case class ScansOf(scans: Vector[Scan], isFile: Boolean)
```

- [ ] The judge gets a double of the file's handler: a case tells `"scans":{"Example.djvu":40}`, and its index page has a `<pagelist>` with roman numbers, words, folios and pages left empty.
- [ ] `LiveWiki.scans` by `ProofreadPagesInIndex` (`title`, `pageNumber`), kept as its other answers are; `isFile` is that the titles are the index's name with `/number`. Scripted tests: an index, one that is missing, a wiki without the extension (`None`).
- [ ] An `Index:` and a `Page:` namespace are known by siteinfo's numbers or canonical names; test with fr (104, 112), uk and a wiki without them. Commit.

### Task 5: the tag without its header

**Files:** create `html/tags/PagesTags.scala`, `html/tags/ScanRanges.scala`; tests `ScanRangesSpec`, `PagesTagSpec`, cases `scans.jsonl` (about 120).

**Produces:** `private[html] object ScanRanges: def chosen(attributes: Map[String, String], scans: ScansOf, digits: String => String): Either[PagesError, Vector[Scan]]`

**Rules:**

- In `Index:` or `Page:` itself: an error. No `index`: an error. One that is missing: an error. Errors are `<strong class="error">` with the extension's message; the order in which they are looked for is that of `PagesTagRendererTrait::renderTag`.
- Of one file: `from` and `to` in the language's digits; one alone goes from 1 or to the last; `include` is `1,3-5` and adds, `exclude` takes away, `step` counts from the smallest; over 1,000 pages an error. Of files of their own: `from` and `to` are titles.
- For each scan `<span>{{:MediaWiki:Proofreadpage_pagenum_template|page=…|num=…|formatted=…|quality=…}}</span>` and then the page: `{{:title}}`, or `{{#lst:title|a|b}}` on the first (`fromsection`) and on the last (`tosection`), `{{#lst:title|s}}` on all for `onlysection`, which puts out the other two. `num` is `formatted` without its `<sup>`. Level 0 has neither number nor blank.
- Between scans stands `&#32;`, and nothing behind a hyphen at the end of one. All is in `<div class="prp-pages-output" lang="…">`; the language is the wiki's (a page with one of its own is a gap, and listed).
- Styles of `Index:name/styles.css`, when it is there, with the wrapper `.prp-pages-output`.

- [ ] Failing tests of `ScanRanges` alone, then of the saved cases; the review's points on ranges.
- [ ] All texts of the scans are asked for at once before they are expanded. A test counts the questions of a work of 200 scans: one for the scans, one batch for the texts.
- [ ] The extension's tests of `<pages>` in `SuiteFiles`; commit.

## Pull request 3: the header, and real works

### Task 6: the header

**Files:** create `html/tags/IndexPage.scala`; modify `PagesTags.scala`.

**Produces:** `private[html] object IndexPage: def fields(text: String, config: IndexConfig): Vector[(String, String)]; def chapters(contents: String): Vector[Chapter]`

- An index page is a call of `:MediaWiki:Proofreadpage_index_template` with the fields as its parameters; the config is `MediaWiki:Proofreadpage_index_data_config.json`, else the older page without `.json`, else the two messages `proofreadpage_index_attributes` and `proofreadpage_js_attributes`. Fields with `"header": true` go on, in small letters, and an attribute of the tag of that name goes before the field.
- The chapters are the links to the main namespace in the field of the config with `"data": "toc"`, expanded; without such a field those of all fields but the first link. The one that is the page is `current`, with its neighbours as `prev` and `next`; the tag's own attributes go before them.
- `{{:MediaWiki:Proofreadpage_header_template|value=…|current=…|prev=…|next=…|from=…|to=…|fields…}}` stands before the scans. Without `from`, `to` and `include` the tag is only this, with `value=toc`.

- [ ] Failing tests by about 40 more cases in `scans.jsonl`: each source of the config, a broken JSON, a page that is no chapter, the first and the last one, `header=0` and `header=""`.
- [ ] `invalid attributes` and the other tracking categories are as those of the other extensions: not kept, a line in `DECISIONS.md`. Commit.

### Task 7: real works

- [ ] In `~/.cache/mediawiki4s/perf/{date}-wikisource/`: 100 works drawn at random from each of frwikisource, ukwikisource, hewikisource and enwikisource, with their scans and templates from the dumps (20261201), rendered by the judge and by us. Each page that differs is read and has a reason; what is ours is mended, with a case for each.
- [ ] Time and memory of a work of 50 scans, and of the longest.
- [ ] The note `docs/research/{date}-wikisource-works.md`: how many are the same, why the others are not, how footnotes over two scans do. The comparison of parsers made again; before a parser moves to another table or tier the owner is told. Documents of `html`, `expand` and `api`; all suites; commit.

Each pull request is reviewed by a fresh reader.
