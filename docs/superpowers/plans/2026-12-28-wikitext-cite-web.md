# Citations of Real Pages Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `{{Cite web}}` and the other citation templates of Wikipedia become the HTML that MediaWiki makes of them, with nothing cut out of their module.

**Architecture:** The caller tells three more things, and each has its place: whether the page is saved (an argument of `expand` and `render`), the prefixes of other wikis (`ExpansionSite`, from `meta=siteinfo`), and tables of Commons (`PageSource`). What the caller does not tell stays a `Problem`, as today.

**Tech Stack:** Scala 3, ScalaTest. No new library.

**Spec:** [the renderer's design](../specs/2026-12-26-wikitext-html-design.md), the first part of its step 6. Wikidata is the second part and gets a plan of its own.

## Global Constraints

- MediaWiki 1.47.1 decides every disagreement, with JsonConfig's branch `REL1_47` for tables. The image `mediawiki:1.47` does not have JsonConfig, so `scripts/extension-source.sh` fetches it at a pinned commit.
- Nothing is wrong in silence: what the caller does not tell is a `Problem` with its place, never an empty text and never `nil`.
- No network in the modules. No page of a wiki in the repository: cases are made up.
- CONTRIBUTING.md's code style; warnings are fatal. Decisions and gaps go in the `DECISIONS.md` of the module they are in.
- One pull request. Never merge without the owner's word.

## What the citation module asks

Read in the live modules of the Ukrainian Wikipedia on 2026-12-28 ([`Citation/CS1`](https://uk.wikipedia.org/wiki/Модуль:Citation/CS1), [its configuration](https://uk.wikipedia.org/wiki/Модуль:Citation/CS1/Configuration)):

| it asks | to | the answer there |
| --- | --- | --- |
| `frame:preprocess('{{REVISIONID}}')` | know a preview, in which it shows more warnings | `-` for a saved page: [the wiki tells `misermode`](https://uk.wikipedia.org/w/api.php?action=query&meta=siteinfo&siprop=general), and then MediaWiki gives no numbers in namespaces that are not talk |
| `mw.site.interwikiMap('local')` | know which prefixes are languages | [783 prefixes](https://uk.wikipedia.org/w/api.php?action=query&meta=siteinfo&siprop=interwikimap) |
| `mw.ext.data.get('CS1/Identifier limits.tab')` | tell a number of PMID, PMC, OCLC and others that is too high | [7 rows](https://commons.wikimedia.org/wiki/Data:CS1/Identifier_limits.tab) |

It asks `mw.wikibase` only for a citation that gives a number of Wikidata. Such a call stays as it is written until the second part.

28 modules among the pages at hand name `mw.ext.data`, tests and sandboxes among them. Every one read asks for a `.tab`.

## Review Focus

1. A caller that tells nothing new gets what it gets today: the same problems, and no call that fails.
2. A page of a talk namespace, and a wiki without `misermode`: there `{{REVISIONID}}` is the number itself.
3. A table that is missing (`false`, which the module handles) is not one that the source does not know about (a problem).
4. A table with a cell `null`, a row shorter than the schema, a number with a fraction or beyond 2^53, or that is no JSON at all.
5. A module that changes the table it was given: another `{{#invoke:}}` of the page must not see the change.

---

### Task 1: Whether the page is saved

**Files:**
- Create: `wikitext/expand/src/main/scala/…/expand/PageState.scala`
- Modify: `Expander.scala`, `Functions.scala` and `PageFacts.scala` of `wikitext/expand`; `HtmlRenderer.scala` of `wikitext/html`; `SiteInfo.General` of `model` and its reader in `core`; the entry `query.general.misermode` of `core`'s `OracleTable`, which becomes stale; the places that build a `General` (`smoke`, two specs)
- Test: `RevisionIdSpec` in `wikitext/expand`; `SiteInfoSpec`; `HtmlRendererSpec`

**Interfaces — produces:**
- `enum PageState { case Unsaved; case Saved(revision: RevisionId) }`
- `Expander.expand(title: PageTitle, text: String, at: Instant, state: PageState): Expansion` and `HtmlRenderer.render(title, text, at, state): Rendered`, beside those without a state
- `SiteInfo.General.miserMode: Boolean` (`misermode`; `false` when the wiki does not tell it)

- [ ] **Step 1: Write the failing tests** of `RevisionIdSpec`, with page revision 101:

| call | page | wiki | state | gives |
| --- | --- | --- | --- | --- |
| `{{REVISIONID}}` | `Example` | miser | `Saved` | `-` |
| `{{REVISIONID}}` | `Talk:Example` | miser | `Saved` | `101` |
| `{{REVISIONID}}` | `Example` | not miser | `Saved` | `101` |
| `{{REVISIONID}}` | `Example` | either | `Unsaved` | nothing |
| `{{REVISIONID}}` | `Example` | either | not told | as written, with a problem |
| `{{REVISIONID:Other}}` | `Example` | either | any | the revision that `PageSource.pages` has for `Other`; nothing for a missing page; as written, with a problem, when it tells no revision |
| `{{REVISIONID:Example}}` | `Example` | miser | `Saved` | `-` |

- [ ] **Step 2: Run them** (`sbt "wikitextExpand/testOnly *RevisionIdSpec"`). Expected: they do not compile for want of `PageState`.
- [ ] **Step 3: Implement** as `CoreParserFunctions::revisionid` does. A template and `frame:preprocess` get the state of the page, not their own. Whether `{{REVISIONID:Other}}` counts as an expensive call is read in `getCachedRevisionObject`.
- [ ] **Step 4: Run** the tests of `wikitextExpand`, `wikitextHtml`, `model` and `core`. Expected: all pass.
- [ ] **Step 5: Commit** "Whether a page is saved, for {{REVISIONID}}".

### Task 2: The prefixes of other wikis for modules

**Files:**
- Modify: `SiteInfo.Interwiki` (`model`) and its reader (`core`); `ExpansionSite.scala`; `SiteFunctions.scala` of `wikitext/lua`; `docker/wikitext/Truth.php` and `modules/cases.jsonl`
- Test: `SavedModulesSpec` (saved answers), `SiteInfoSpec`, `InterwikiMapSpec` in `wikitext/lua`

**Interfaces — produces:**
- `SiteInfo.Interwiki` also has `protocolRelative`, `transcludable`, `currentWiki: Boolean` and `extraLanguage: Option[ExtraLanguage]`, where `ExtraLanguage(text: Option[String], siteName: Option[String])` (the keys `protorel`, `trans`, `localinterwiki`, `extralanglink`, `linktext`, `sitename`)
- `ExpansionSite.interwiki: Option[Vector[SiteInfo.Interwiki]]`, `None` when the caller does not tell them

- [ ] **Step 1: Write the cases**: no filter, `'local'`, `'!local'`, the order of `pairs`, each field of a prefix of each kind, a changed table asked for again, and the errors for `'other'` and for a number. Give the container's wiki prefixes of each kind, and save its answers with `scripts/wikitext-truth.sh save-modules`.
- [ ] **Step 2: Run** `SavedModulesSpec`. Expected: the new cases fail with `NoLuaFunction(mw.site.interwikiMap)`.
- [ ] **Step 3: Implement `interwikiMap`** as `SiteLibrary.php` does. An address of a prefix with `protocolRelative` begins with `//`, which `siteinfo` writes with the protocol. `None` stays the problem of today.
- [ ] **Step 4: Run** the tests of `wikitextLua`, `core` and `model`. Expected: all pass.
- [ ] **Step 5: Commit** "The prefixes of other wikis, for modules".

### Task 3: Tables of Commons

**Files:**
- Create: `wikitext/lua/src/main/scala/…/lua/scribunto/DataFunctions.scala`, `TabularData.scala`
- Modify: `PageSource.scala`; `Host.scala`; `scripts/extension-source.sh` and `scripts/wikitext-truth.sh` (JsonConfig, pinned); `Truth.php`; `modules/cases.jsonl`
- Test: `SavedModulesSpec`, `TabularDataSpec`

**Interfaces — produces:**
- `PageSource.data(titles: Vector[TitleText]): Map[TitleText, PageAnswer]`: pages of the namespace `Data` by their names without its prefix, as their JSON. Every one is left out unless a source says otherwise
- `TabularData.read(json: String, language: String): Option[Php]`: the table as `getLocalizedData` and `reindexTabularData` leave it

- [ ] **Step 1: Write the cases** of `mw.ext.data.get`, each with a made-up table:
  - in the page's language, in another one, with `'_'` (nothing chosen), and in a language that the texts lack (its fallbacks, then as `JCUtils::pickLocalizedString` goes on);
  - columns of the types `number`, `string`, `boolean` and `localized`, with `null` cells; no rows; no columns; whole numbers, fractions and `1e20`;
  - a missing page (`false`), a name that is no title, a wrong code of a language, no name;
  - a table changed by one `{{#invoke:}}` and read by the next.
- [ ] **Step 2: Save MediaWiki's answers** with JsonConfig in the container, its namespace `Data` kept on that wiki itself. Run `SavedModulesSpec`. Expected: the new cases fail with `NoLuaLibrary(mw.ext.data)`.
- [ ] **Step 3: Implement.** A page not told of is `PageNotKnown` with the name `Data:…`. Each table is asked of the source once a page and counts as one expensive call. A page of another kind than `.tab` is `NoLuaFunction(mw.ext.data.get)`. The name and the address of a licence are messages of JsonConfig: they come from `ExpansionSite.messages`, and only a module that reads one that is not there gets a problem.
- [ ] **Step 4: Run** the tests of `wikitextLua` and `wikitextExpand`. Expected: all pass, `LuaModules.without(Set("mw.ext.data"))` as before among them.
- [ ] **Step 5: Commit** "Tables of Commons, for modules".

### Task 4: Citations of real pages

**Files:**
- Modify: `docs/research/2026-12-28-wikitext-html.md`, the `DECISIONS.md` of `expand`, `lua` and `html`, `CLAUDE.md`, `docs/compatibility.md`, the example of `examples` and the README's text on expansion
- Test: `CitationSpec` in `wikitext/html`: a made-up module that asks all three in the way of `Citation/CS1`, in a footnote, saved and unsaved

- [ ] **Step 1: Write `CitationSpec` and run it.** Expected: it passes; if not, the fault goes back to its task with a test there.
- [ ] **Step 2: Compare the 23,563 pages of step 5 again**, now with their citation modules as they are: `misermode` on, the wiki's 783 prefixes and the table of Commons on both sides. In 12 parts that can be taken up again. Expected: at most the 190 pages of step 5 that differ, and no new cause.
- [ ] **Step 3: Compare 100 articles with the live wiki.** Expected: every citation the same but for those that ask Wikidata, which are counted.
- [ ] **Step 4: Measure the time** of the three longest lists and of 957 articles beside step 5's figures (270 ms; median 6.1 ms).
- [ ] **Step 5: Write what was found** and take the gap "`{{Cite web}}` stands as it is written" out of `html`'s `DECISIONS.md`.
- [ ] **Step 6: Run** `scalafixAll --check`, `scalafmtCheckAll`, the whole tests, `compatCheck` and the smoke build. Expected: all pass. Commit "Citations of real pages".
- [ ] **Step 7: One review by a fresh reviewer**, one pass of fixes, then the pull request.

## Not in this plan

Wikidata (`mw.wikibase`, `{{#property:}}`), the other words of a revision (`{{REVISIONTIMESTAMP}}`, `{{REVISIONUSER}}` and their like), maps and charts of the namespace `Data`, and sizes of files for modules, which come next.
