# Wikisource proofreading in the library

Status: approved by the owner on 2026-12-26, who asked for it on 2026-12-25.

## Why

On a Wikisource every scanned page has a level, from "without text" to "validated". The metrics bot counts the pages that a
contest raised, and what it knows of the levels is its own code (`Level`, `EditIndex`). The API of the extension behind it,
ProofreadPage, is not in the library: no recorded wiki has the extension.

## A pack of its own

`mediawiki4s-ext-wikisource` (`ext-wikisource/`, package `wikisource`), as the Wikibase and Wikimedia packs are: a snapshot
set `wikisource` recorded from `en.wikisource.org` with the modules of ProofreadPage, three of them typed
(<https://en.wikisource.org/w/api.php?action=help&modules=query>), with the bindings beside the generated classes. The recording
found two more: `imageforpage` (addresses of a scan's image), which gets its parameters only, and `defaultcontentforpage`, which
the extension marks internal and which is therefore not generated.

Not in the Wikimedia pack: a set is recorded from one wiki, that one from Commons, which has no ProofreadPage.

## Levels

- `PageLevel`: `WithoutText`, `NotProofread`, `Problematic`, `Proofread`, `Validated`, in this order, each with its number 0 to 4.
- `PageLevel.ofTags(tags)`: the level that an edit gave its page, from the mark that ProofreadPage puts on the edit
  (`proofreadpage-quality3`). The same marks are in the edit history files and in the API's answers.
- `PageLevels`: fed the edits of pages in the order of time, it tells for each the level before it and after it. The level before is
  `None` when no earlier edit it was given told one.

What counts in a contest stays in the bot: which raise counts, whose, in which works, and what becomes of a problematic page.

## Bindings

Decided from the extension's source
(<https://github.com/wikimedia/mediawiki-extensions-ProofreadPage/tree/master/includes/Api>) and tried on `en.wikisource.org`:

| Binding | Gives |
| --- | --- |
| `Proofread` (`prop=proofread`) | a page's level now and the level's category; none for a page that is not a scanned one |
| `ProofreadPagesInIndex` (`list=proofreadpagesinindex`, also a generator) | the scanned pages of a work in order: the place, the id (none for a page not begun), the title and the printed page number |
| `ProofreadInfo` (`meta=proofreadinfo`) | the wiki's namespaces of scanned pages and of works, and its categories of the levels |

The list has no limit parameter. By its source, when a work does not fit in one answer the wiki names a place to go on from and
then does not read it, so the same pages would come again. The pager already fails rather than repeat an answer; a spec pins
that it does so here, so a cut list is never taken for a whole one.

## In the metrics bot

`Level` becomes `PageLevel`, the levels before an edit come from `PageLevels`, and the namespaces from `ProofreadInfo` and not from
the names `Page` and `Index`. No figure changes. The names of the levels stay as they are in the kept picks, so the history files
are not read again.

## Two pull requests

1. The snapshot set, its generated classes, the registry and the empty pack.
2. The levels, the bindings and the metrics bot on them, with specs. Before it is merged the bot counts a past contest on the old
   and the new code, and the figures have to be the same.

Not now: writing levels, and the fields of a work's own page (author, year, progress).
