# `{{PAGESINCATEGORY:}}` Implementation Plan

> **For agentic workers:** use superpowers:executing-plans to implement this plan task by task. Steps use checkbox (`- [ ]`) syntax.

**Goal:** `{{PAGESINCATEGORY:}}` and `mw.site.stats.pagesInCategory` give the wiki's number when the caller's source knows it.

**Why:** pages on 22 of the 30 counted wikis use it, 92% of the English Wikivoyage's and 31% of the Ukrainian Wikipedia's ([the gaps](../../parser-features.md#gaps)). Nearly all use comes through templates: the share is an upper bound, since a template may never reach the branch.

**Approach:** one more question to `PageSource`, as `protections` and `revisions` are. A source that does not know leaves the category out, and the call stays as it is written with the problem `NoFunction`, as today. Counting the categories of the pages in a `PageSource.of(Map)` was rejected: templates add most categories, so the number would be wrong without a word.

**Spec:** this page; MediaWiki 1.47.1 `CoreParserFunctions::pagesincategory` and Scribunto's `SiteLibrary::pagesInCategory`.

## Global Constraints

- MediaWiki 1.47.1 is the judge: answers only from `scripts/wikitext-truth.sh` and `scripts/lua-truth.sh`.
- What a source does not know is told by a `Problem`, never guessed.
- A category counts once for the limit `expensive`, whichever of its four numbers are asked; past the limit it is 0 for the rest of the page. Lua counts its own categories once more, and past the limit the module fails with MediaWiki's error.
- Read `wikitext/CLAUDE.md` and the `CLAUDE.md` of `expand`, `lua` and `api` first.

## Review Focus

- `{{PAGESINCATEGORY:A|R|files}}` and `{{PAGESINCATEGORY:A|files|R}}` are the same: either order, in the wiki's own words (`pagesincategory_files`, `rawsuffix`).
- A name that is no title gives 0 and asks nothing; `Category:A` and `:Category:A` as names read as MediaWiki reads them.
- An unknown type is `all` in the parser function and an error in Lua.
- `pages` leaves out subcategories and files; `all` has them.
- A category without a page of its own still has a number.

### Task 1: the question

**Files:** `expand/…/PageSource.scala`, `expand/…/PageFacts.scala`, `expand/…/Run.scala`; specs beside theirs.

**Produces:**

```scala
/** How many pages a category has: `all` with its subcategories and files. */
final case class CategorySize(all: Long, subcategories: Long, files: Long):
  def pages: Long   // without these two

// PageSource
def categorySizes(@unused titles: Vector[PageTitle]): Map[PageTitle, CategorySize] = Map.empty
```

- [ ] Cases in the recorded file of `expand`: no type, each of the four, `R` in both places, small letters, `Category:` in the name, an invalid name, an empty category, one without a page, 101 categories with the limit of 100. The judge's wiki gets its categories from pages of the case.
- [ ] Record the answers; see the cases fail with `NoFunction`.
- [ ] `"pagesincategory"` in `PageFacts.ById`, its sizes kept by the page's run. Numbers are written by `NumberFunctions.shown`.
- [ ] A spec with a source that counts its questions: two calls for one category ask once. One with a source that knows nothing: the call stays and the problem is told.
- [ ] `wikitextExpand/test` green; commit.

### Task 2: Lua

**Files:** `lua/…/scribunto/SiteFunctions.scala`, `lua/…/Scripting` port of `expand`; `InvokeSpec`.

- [ ] Failing cases: `pagesInCategory('A')`, each `which`, `'*'` (a table of the four), an unknown one (the error's text from the judge), and the limit, where a module gets MediaWiki's error.
- [ ] Replace `notHere("mw.site.stats.pagesInCategory")`. `pagesInNamespace` stays as it is.
- [ ] `wikitextLua/test` green; commit.

### Task 3: where the numbers come from

**Files:** `api/…/LiveWiki.scala` and its spec; `expand/DECISIONS.md`, `expand/README.md`, `lua/DECISIONS.md`.

- [ ] `LiveWiki` asks `prop=categoryinfo` by the binding `CategoryInfo`, all categories of one question in requests of `multiValueLimit`, kept as long as `protections` are. A category that the wiki does not know at all is 0. A scripted spec holds the request and the answer.
- [ ] The two DECISIONS entries are rewritten: namespaces alone are left out.
- [ ] `parser-features`: the probe, our answers and the page made again ([README](../../../parser-features/README.md#making-it-again)).
- [ ] The module's suites, `OurAnswersSpec`, `DocumentsSpec`, scalafmt, scalafix; commit.

**One pull request.** Left out: `{{PAGESINNAMESPACE:}}`, which a wiki has to allow (`$wgAllowSlowParserFunctions`), and a source over the dump's table `category`, which can come when somebody renders from dumps.
