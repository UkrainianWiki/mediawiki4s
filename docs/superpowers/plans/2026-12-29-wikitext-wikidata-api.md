# Items from Wikidata's API Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A page rendered over a live wiki shows what it takes from Wikidata: `wikitext-server` and anybody who uses `LiveWiki` get the items from Wikidata's API.

**Architecture:** `LiveEntities` in `wikitextApi`, beside `LiveWiki`, fills the port `EntitySource` over the bindings of `ext-wikibase`. Before a page is rendered it asks the wiki what the saved page takes from which item (`prop=wbentityusage`) and has all of it in a few requests; what a changed text takes besides is asked one by one. The port learns to give the names and pages of an item apart from the whole item.

**Tech Stack:** Scala 3, ScalaTest, the library's own bindings. No new library.

**Spec:** [the design of Wikidata in the renderer](../specs/2026-12-29-wikitext-wikidata-design.md), its step 4. The lists' preview itself is a plan of its own.

## Global Constraints

- Nothing is wrong in silence: what the API does not tell stays the problem `ItemNotKnown`, never an item that is missing.
- `mediawiki4s-wikitext-wikidata` stays without a network and without `core`; only `wikitextApi` asks.
- Bindings, not raw calls. No arbitrary cap on what is read: requests are split, not cut.
- Reads only, one request at a time to a wiki. A program's User-Agent rules stay as they are.
- Items name people: fixtures are made up, and real items stay out of the repository.
- CONTRIBUTING.md's code style; warnings are fatal. Decisions and gaps go in the `DECISIONS.md` of the module they are in.
- One pull request. Never merge without the owner's word.

## What was measured (2026-12-29)

What the 200 random articles of the Ukrainian Wikipedia take, by our own rendering of them:

| from an item | an article: half / nine in ten / the most |
| --- | --- |
| its statements or all of it | 2 / 11 / 89 items |
| only its page or that and a label | 0 / 92 / 106 items; over 50 in 41 articles |

Thirty of them asked of the live wikis, one request after another:

- **`prop=wbentityusage` told every item that our rendering took in 29 of 30**; in one it lacked 18 of 564, which had to be asked besides.
- The usage, the whole items and the names of the rest took **0.7 s for half of the articles, 2.2 s for nine in ten, 5.5 s at most** (only the first 50 names of each; three articles take over 560 names, 12 requests).
- The names, descriptions and one wiki's page of 5 items are 1.7 KB; twenty whole items came to 3 MB.

One request an item, as the port is asked today, would be hundreds of requests for such a page.

## Decisions

1. **`LiveEntities` goes in `wikitextApi`.** It is what a live wiki tells, as `LiveWiki` is, and shares its kept answers. `wikitextApi` then depends on `ext-wikibase` and `wikitextWikidata`; the renderer's own modules do not.
2. **Whole items come 10 to a request, names 50** (500 for an account that may). Whole items are megabytes; ten keep an answer near one.
3. **Whole items are kept for 5 minutes as everything else, but at most 64 MB of them,** the oldest going first; one page may use more while it is made. (Later, by the owner's decision: properties for a day, 64 MB of whole ones.) Names are counted as pages are.
4. **`maxlag` is off for Wikidata's wiki.** There it also tells how far the query service is behind, for which a read need not wait.
5. **A property by its label** (`{{#property:occupation}}`) is looked for by `wbsearchentities` in the wiki's language alone, and taken only when a hit's label is the very text. Hits without it, on a page that is full, tell nothing: the problem stays.
6. **`AnswerCache` is not built in.** Who wants the answers on disk gives a `Wiki` over it, as for `LiveWiki`.
7. **The typed values stay where they are.** This source passes JSON on and needs none; to share them with bots is a change of its own.

## Review Focus

- A page that is not saved, or saved without the usage of the new text: rendered whole, only slower.
- An item merged into another, one merged twice (the API refuses the whole request, `unresolved-redirect`) and one deleted, each among 49 good ones: the good ones are not lost.
- Wikidata not answering while the wiki does: the page is made, its calls told as problems, and a page made 10 s later asks again; several pages made at once wait for one answer that does not come, not each for its own.
- A page with hundreds of names: requests split, none left out, each item asked for once.
- Two threads at one page: no wrong answer, at most a request twice.

---

### Task 1: Names and pages apart from the whole item

**Files:**
- Modify: `wikitext/wikidata/…/EntitySource.scala`, `KeptEntities.scala`, `EntityReads.scala`, `EntityFunctions.scala`
- Test: `EntitySourceSpec`/`WikidataSpec` of the module

**Interfaces — produces**, in place of `Terms` and `EntitySource.terms`:
- `final case class Summary(labels: Map[String, String], descriptions: Map[String, String], pages: Map[String, String], mergedInto: Option[EntityId], isThere: Boolean)`
- `EntitySource.summaries(ids: Vector[EntityId], languages: Vector[String], sites: Vector[String]): Map[EntityId, Summary]`, empty unless a source has them; `pages` by the wikis' ids

- [ ] **Step 1: Write the failing test:** a source that has summaries and counts what is asked: a page with `{{#statements:P1}}` whose value is `Q2`, and a module with `mw.wikibase.getLabel('Q2')`, `getSitelink('Q2')` and `entityExists('Q2')`.

```scala
source.askedWhole shouldBe Set(Q1) // never Q2
html should include("""<a href="/wiki/%D0%94%D1%80%D1%83%D0%B3%D0%B0" title="Друга">""")
```

  Beside it: `Q2` merged into `Q3` (the page uses both, as with whole items); a source without summaries gives the same HTML and usage.
- [ ] **Step 2: See it fail:** `Q2` is asked for whole.
- [ ] **Step 3: Implement.** `terms`, `pageOf`, `mergedInto` and `exists` of `KeptEntities` look at the summary first and read the whole entity when there is none, or when it is here already.
- [ ] **Step 4: All tests of the module pass,** `SavedWikidataSpec` unchanged.
- [ ] **Step 5: Commit** — "Names and pages of an item apart from the whole".

### Task 2: What a page takes from which item

**Files:**
- Create: `ext-wikibase/…/wikibase/WbEntityUsage.scala`; a fixture and `WbEntityUsageSpec`
- Modify: `WikibaseBindingsSpec` (the oracle's line), `docs/coverage.md` by `sbt coverageReport`, in a commit of its own

**Interfaces — produces:** `WbEntityUsage()`, a `PropModule["wbentityusage", …]` whose rows are `(entity: String, aspects: Vector[String])` (`C.P31`, `L.uk`, `S`, `T`, `O`, `X`), `Response tier: fixed`, continued by the engine.

- [ ] **Step 1: Read `ApiPropsEntityUsage`** of Wikibase REL1_47 for what it leaves out, and write the failing spec: a page with two items over two answers, a page without items, a wiki without Wikibase (`ModuleUnavailable`).
- [ ] **Step 2: See it fail; implement; see it pass.**
- [ ] **Step 3: Commit** — "What a page takes from Wikidata's items (prop=wbentityusage)".

### Task 3: The source

**Files:**
- Create: `wikitext/api/…/LiveEntities.scala`
- Modify: `build.sbt`, `wikitext/api/…/Kept.scala` (a weight for each value and the most of it)
- Test: `LiveEntitiesSpec` (`ScriptedBackend`), `KeptSpec`

**Interfaces — produces:**
- `final class LiveEntities(wiki: Wiki[Identity], repository: Wiki[Identity], site: => String, clock: () => Instant) extends EntitySource`
- `def expect(page: PageTitle): Unit`

- [ ] **Step 1: Write the failing tests,** each with its exact requests:
  - `expect("Приклад")` asks for the usage, then for the page's item, 10 whole items at a time (those with `C`, `O` or `X`) and 50 summaries at a time (the rest, in the languages that the usage names, `sitefilter` the wiki's own); rendering then sends nothing.
  - An item not expected is asked for alone, and once.
  - `Q5` merged into `Q6` gives `Redirect(Q6)`, and `Q6` is known; a missing one gives `Missing`.
  - `unresolved-redirect` for ten items: each is asked for alone, and only the bad one is left out.
  - An `HttpError` of `expect` is swallowed and nothing is kept; one of a question by the renderer passes on, as `LiveWiki`'s do.
  - `itemsOf` and `itemsWith` ask by `sites` and `titles`; `properties` as decision 5 says.
  - More than 64 MB of whole items: the oldest go.
- [ ] **Step 2: See them fail; implement** over `WbGetEntities` and `WbSearchEntities`. The JSON of `Found` is made of the default selection's fields.
- [ ] **Step 3: See them pass; commit** — "Items of Wikidata from its API".

### Task 4: The live wiki and the server

**Files:**
- Modify: `LiveWiki.scala` (`apply(wiki, commons, wikidata)`, `val entities: LiveEntities`; `expect` tells it), `WikitextApi.MessageKeys` (with `Wikidata.MessageKeys`), `wikitext/server/…/Main.scala` (`LuaModules().having(Wikidata(wiki.entities, WikidataSettings.wikimedia(site)))`)
- Test: `LiveWikiSpec`, `ExpectedPagesSpec`, `AskWikiSpec`, `LiveWikiIntegrationSpec`, a line in the README's example

- [ ] **Step 1: Write the failing tests:** `action=parse` of a page with `{{#property:P1}}` over a scripted wiki gives the value; a wiki without Wikibase (its first `wbentityusage` answers `ModuleUnavailable`) sends nothing to Wikidata and leaves the call as it is without the extension; with Wikidata silent the page comes with a problem and `AskWiki` passes the request on.
- [ ] **Step 2: See them fail; implement; see them pass.**
- [ ] **Step 3: Commit** — "Pages over a live wiki have Wikidata's items".

### Task 5: Real pages, documents, review

- [ ] **Step 1: The thirty articles through the server,** first asked and asked again, against `action=parse` of the Ukrainian Wikipedia: the requests sent, the time, and whether what comes from Wikidata is the same. One at a time. Expected: at most 5 requests to Wikidata for an article with under 50 names and 10 whole items; the second time none. The figures go in [the note](../../research/2026-12-29-wikitext-wikidata.md) as counts and times alone.
- [ ] **Step 2: Documents:** the three `DECISIONS.md` (wikidata, api, server), the README, CLAUDE.md's lines on the modules, the design's status.
- [ ] **Step 3: The whole build** (`scalafixAll --check`, the format checks, all tests, `compatCheck`, the server's jar), one review by a fresh reviewer, fixes, then the pull request.
