# Special Pages, Addresses of Other Wikis and Titles in Italics Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A link to a special page, an address of a page of another wiki and a title with markup (`{{DISPLAYTITLE:''Quercus''}}`) become what MediaWiki makes of them, without a problem.

**Architecture:** The wiki tells the names of its special pages in one more answer about itself, which `ExpansionSite` carries as `title.SpecialPages`; links, addresses that the software makes and `#ifexist` read it. The addresses of other wikis are in `ExpansionSite.interwiki` already. The filter of tags moves from `wikitextHtml` to `wikitextExpand`, where titles are read.

**Tech Stack:** Scala 3, ScalaTest. No new library.

**Spec:** [the renderer's design](../specs/2026-12-26-wikitext-html-design.md). This closes three gaps listed in the modules' `DECISIONS.md`.

## Global Constraints

- MediaWiki 1.47.1 decides every disagreement. Its code: `SpecialPageFactory::resolveAlias` and `getLocalNameFor`, `LinkRenderer::normalizeTarget`, `Title::getLocalURL`, `getFullURL` and `getCanonicalURL`, `CoreParserFunctions::displaytitle`.
- Nothing is wrong in silence: what the site does not tell stays a `Problem` with its place.
- No network in the modules. No page or module of a wiki in the repository: cases are made up.
- CONTRIBUTING.md's code style; warnings are fatal. Decisions and gaps go in the `DECISIONS.md` of the module they are in.
- A file of saved answers stays under 1,000,000 bytes; only `scripts/wikitext-truth.sh` writes them.
- One pull request. Never merge without the owner's word.

## What pages need

Measured on the 200 random articles of the Ukrainian Wikipedia that we compare with a local MediaWiki (2026-12-29), 64 of them without a problem today:

| cause | articles |
| --- | --- |
| links to special pages: `EditPage` 97, `BookSources` 12, `Whatlinkshere` 10, `PrefixIndex` 4, `Search` 1 | 114 |
| addresses of pages of other wikis, asked by modules (`commons`, `q`) | 10 |
| a title with markup, such as a species in italics | 8 |

**Without these three, 133 of the 200 have no problem.** Most of the rest wait for maps.

`EditPage` is the letter for editing in the head of a navigation box. We write `Спеціальна:EditPage/…`, MediaWiki `Спеціальна:Редагувати_сторінку/…`: the words that a reader sees are the same, the address and the tooltip are not.

## Decisions

1. **The names come from `siprop=specialpagealiases`**, a request of its own, sent once and only when asked, as `linkRules` is. Ukrainian Wikipedia tells 281 pages.
2. **A name that the list does not have keeps today's plain link and its problem.** MediaWiki shows a page that is not there in red, but its list leaves out a special page that has no other names, so the two cannot be told apart.
3. **An address that a page asks for keeps the name as written** (`{{fullurl:Special:WhatLinksHere/A}}`), as in MediaWiki; only links, `ISBN` links and links for uploading use the wiki's name.
4. **`{{Special:PrefixIndex/…}}`**, a special page put into a page, stays a problem: it needs the database.
5. **The filter of tags moves, unchanged,** to `wikitextExpand` as `private[wikitext]` classes. A port instead would leave `action=expandtemplates`, which has no renderer, without such titles.

## Review Focus

- A name in other capitals, with blanks or `_`, or in the wiki's second language (`special:whatlinkshere`, `Служебная:Ссылки_сюда`): the same link as for the first name.
- `İ` and `i` on a Turkish wiki: `Special:Import` is found.
- A subpage with `/`, `?`, `&` or quotes, and a link with `#part`: kept whole, escaped.
- An address of another wiki with a query and a part (`{{fullurl:c:File:A.jpg|x=1}}`): the query joined with `?` or `&`, whatever the wiki's own address has, and before the `#`.
- A title that hides a part of itself or names another page (`<span style="display:none">`, `''Other''`): not taken, as in MediaWiki.

---

### Task 1: The names of special pages

**Files:**
- Create: `model/src/main/scala/ua/org/wikimedia/mediawiki4s/title/SpecialPages.scala`
- Modify: `core/…/modules/SiteInfo.scala` (beside `linkRules`), `core/…/SiteOps.scala`
- Test: `core/src/test/scala/ua/org/wikimedia/mediawiki4s/title/SpecialPagesSpec.scala`, `core/…/SiteOpsSpec.scala`, a line in `BindingsOracleSpec`; fixture `core/src/test/resources/siteinfo/`

**Interfaces — produces:**
- `final case class SpecialPages(pages: Vector[SpecialPages.Page], language: String)`; `SpecialPages.Page(name: String, aliases: Vector[String])`
- `def named(text: TitleText): Option[TitleText]`: the page's first usable name in the wiki's language, with the subpage of `text`; `None` for a name that is not listed
- `def local(name: String): TitleText`: the same for a page that the software names (`"Upload"`), `name` itself when it is not listed
- `SiteInfo.specialPages(): ApiCall[SpecialPages]`, `wiki.site.specialPages: F[SpecialPages]`

- [ ] **Step 1: Write the failing tests**

```scala
private val pages = SpecialPages(
  Vector(
    Page("Whatlinkshere", Vector("Посилання_сюди", "Ссылки_сюда", "WhatLinksHere")),
    Page("Import", Vector("Імпорт", "Import")),
    Page("Export", Vector("Import", "Експорт"))
  ),
  "uk"
)
def named(text: String) = pages.named(TitleText(text)).map(_.value)

"a special page" should "be called as the wiki calls it" in:
  for written <- Vector("Whatlinkshere", "whatLINKShere", "Ссылки сюда", "Посилання_сюди") do
    named(s"$written/A b/c") shouldBe Some("Посилання сюди/A b/c")
  named("Nothing/A") shouldBe None

it should "not take a name that belongs to another page" in:
  named("Export") shouldBe Some("Експорт")

it should "be found by an ASCII I on a Turkish wiki" in:
  pages.copy(language = "tr").named(TitleText("import")) shouldBe Some(TitleText("Імпорт"))
```

  In `SpecialPagesSpec` too: the request of `SiteInfo.specialPages()` is `meta=siteinfo&siprop=general|specialpagealiases`, and the fixture's pages are read. In `SiteOpsSpec`: two reads send one request.

- [ ] **Step 2: Run them, see them fail** — `sbt "core/testOnly *SpecialPagesSpec *SiteOpsSpec"`: does not compile, `SpecialPages` is not there.
- [ ] **Step 3: Implement.** Names are compared in capitals by the language's rule, blanks as `_`; after a miss `İ` is read as `I`. Every page's own name counts first, then the aliases in the wiki's order, the first page to take a name keeping it (`getAliasList`). The first letter of the result is `FirstLetter`'s capital.
- [ ] **Step 4: Run them, see them pass.**
- [ ] **Step 5: Commit** — "The names of a wiki's special pages".

### Task 2: Links to special pages

**Files:**
- Modify: `wikitext/expand/…/ExpansionSite.scala`, `Run.scala` (`isThere`, `isPage`); `wikitext/html/…/LinkHtml.scala`, `LinkHolders.scala`, `FreeLinks.scala`, `files/FileHtml.scala`; `wikitext/api/…/LiveWiki.scala`; `docker/wikitext/Truth.php` (the site line tells the names); `smoke/`, `examples/` and the specs that make an `ExpansionSite`
- Test: `wikitext/html/…/LinksSpec.scala`, `SavedHtmlSpec` with new cases in `html/pages.jsonl`; `wikitext/expand` cases for `#ifexist`; `wikitext/lua` cases for `mw.title`

**Interfaces — consumes** Task 1's `SpecialPages`. **Produces:** `ExpansionSite(general, syntax, messages, zone, interwiki, specialPages: Option[SpecialPages])`; without them every such link is a problem, as today.

- [ ] **Step 1: Add the cases and have MediaWiki answer them:** a link by the English, the Ukrainian and the second alias, in other capitals; with words and without; with a subpage holding `?`, `"` and `&`; with `#part`; to a page that is not there; twice on a page under two names; `ISBN 978-0-19-211579-9` with `magicLinks`; a missing file; `{{#ifexist:Special:Version|y|n}}`; `mw.title.new('Special:Version').exists`; `{{fullurl:Special:WhatLinksHere/A}}`.
- [ ] **Step 2: Run `SavedHtmlSpec`, `SavedExpansionsSpec` and `SavedModulesSpec`, see the new cases fail** with the problem `SpecialPage` or another address.
- [ ] **Step 3: Implement.** `LinkHtml.toPage` and `target` take the title through `specialPages.named` first, so the address, the tooltip and the words of a link without words all have the wiki's name. `isThere` and `isPage` give `true` for a listed name, else throw `Unsupported` as now.
- [ ] **Step 4: Run them, see them pass.** The case of the page that is not there stays in the spec's list of differences, with decision 2 as the reason.
- [ ] **Step 5: Commit** — "Links to special pages by the wiki's names for them".

### Task 3: Addresses of pages of other wikis

**Files:**
- Modify: `wikitext/expand/…/Urls.scala`; `wikitext/lua/…/scribunto/TitleFunctions.scala` (`isLocal`)
- Test: `UrlsSpec` or the expansion cases, module cases

**Interfaces — consumes** `ExpansionSite.interwiki: Option[Vector[SiteInfo.Interwiki]]` (`prefix`, `ownUrl`, `local`).

- [ ] **Step 1: Add the cases and have MediaWiki answer them:** `localurl`, `fullurl`, `canonicalurl` and their `…e` forms of `de:A b`, of a wiki whose address begins with `//`, of one whose address has a `?`, each with and without a query, with `#part`; from a module `mw.title.new('de:A'):fullUrl('x=1', 'https')`, `:localUrl()`, `:canonicalUrl()`, `.isLocal`, `mw.uri.fullUrl('de:A')`.
- [ ] **Step 2: Run the saved specs, see them fail** with the problem `OtherWiki`.
- [ ] **Step 3: Implement.** The wiki's address with `$1` as `Urls.ofPage` of the text, then the query after `?`, or `&` when a `?` is there (`wfAppendQuery`), then the part, which `localurl` leaves out. A prefix that `interwiki` lacks, or no `interwiki`, keeps the problem. `{{de:Page}}`, a page of another wiki put into this one, stays a problem.
- [ ] **Step 4: Run them, see them pass; `sbt "wikitextTools/testOnly *OurAnswersSpec"`** then names the features whose state changed (`fullurl`, `localurl`, `canonicalurl`, `ifexist`): take the new answers with `parser-features/make.py` and commit the table with them.
- [ ] **Step 5: Commit** — "Addresses of pages of other wikis".

### Task 4: Titles with markup

**Files:**
- Move: `TagFilter`, `AttributeFilter`, `Attributes`, `HtmlAttributes`, `StyleFilter`, `Comments` and what they alone use, from `wikitext/html/…/html/` to `wikitext/expand/…/expand/filter/`, `private[wikitext]`; `FilterSpec` with its saved answers goes along
- Modify: `wikitext/expand/…/PageFacts.scala` (`displayTitle`)
- Test: expansion cases; `wikitext/api` cases for `prop=displaytitle` and `properties`

- [ ] **Step 1: Move the filter alone; `FilterSpec` and all of `wikitextHtml`'s tests pass unchanged. Commit** — "The filter of tags where titles are read".
- [ ] **Step 2: Add the cases and have MediaWiki answer them** on the page `Приклад`: `''Приклад''`, `<i>Приклад</i>`, `<span style="color:red">Приклад</span>`, `При<b>клад`, `П&#1088;иклад`, `<div>Приклад</div>`, `<span style="display:none">x</span>Приклад`, `<span style="visibility: hidden">Приклад</span>`, `''Інша''`, `Приклад#a`, `Приклад<ref>a</ref>`; two titles, with `noerror` and `noreplace`; the same from `frame:callParserFunction`.
- [ ] **Step 3: Run `SavedExpansionsSpec`, see them fail** with the problem `NoFunction(displaytitle)`.
- [ ] **Step 4: Implement** in MediaWiki's order: `Quotes`, `Marks.removed`, the filter, which here also writes as text the tags `h1`–`h6`, `div`, `blockquote`, `ol`, `ul`, `li`, `hr`, `table`, `tr`, `th`, `td`, `dl`, `dd`, `caption`, `p`, `ruby`, `rb`, `rt`, `rtc`, `rp`, `br`, and puts `/* attempt to bypass $wgRestrictDisplayTitle */` for a style with `display`, `user-select` or `visibility`; then the text without tags is read as a title, which must be the page's own, without a part. The title kept is the filtered HTML.
- [ ] **Step 5: Run them, see them pass; commit** — "Titles of pages with markup".

### Task 5: Real articles, documents, review

- [ ] **Step 1: Judge the 200 articles again without the cut.** The local judge replaces links to special pages with a mark (`FileTruth.php`), since we could not write them; run it with the cut off and compare the links' addresses and tooltips too, which `compare.py` does not look at yet.
  Expected: 133 articles without a problem, each with MediaWiki's words, and each link to a special page the same. A difference is a finding, not a new exception.
- [ ] **Step 2: Documents.** `DECISIONS.md` of `expand`, `lua` and `html` (the three gaps go, decisions 2 to 5 come), the README's `ExpansionSite`, CLAUDE.md's line on `wiki.site`, `docs/parser-features.md` by its script, the figures in `docs/research/2026-12-29-wikitext-wikidata.md`.
- [ ] **Step 3: The whole build** (`scalafixAll --check`, the format checks, all tests, `compatCheck`), one review by a fresh reviewer, fixes, then the pull request.
