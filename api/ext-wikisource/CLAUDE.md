# api/ext-wikisource

The bindings of ProofreadPage's modules, package `wikisource`. What holds for every pack is in [api/CLAUDE.md](../CLAUDE.md#the-extension-packs), and how a binding is made in [core/CLAUDE.md](../core/CLAUDE.md#adding-a-new-api-action). The scaladoc of each says what its fields are and when one is `None`.

| Name | Module | What it is |
|---|---|---|
| `Proofread` | `prop=proofread` | a prop module of a fixed row: a scanned page's level and category |
| `ProofreadPagesInIndex` | `list=proofreadpagesinindex` | a work's scanned pages, a list of a selection and a generator |
| `ProofreadInfo` | `meta=proofreadinfo` | a call of a fixed row: the namespaces and the levels' categories, only `apply()` |
| `PageLevel`, `PageLevels` | | how far a page is, and what each edit did to it, read from the edits' tags; no request |

On a wiki without the extension each fails with `ModuleUnavailable`.

- **A list that the wiki cuts is an error** (the pager's `DecodeError`) and is never taken for a whole one: the module gives a continuation that it does not read itself.
- An empty list may be a work that is not there: a mistyped title is no error.
- As a list the pages are in the work's order, as a generator in the server's.
- `PageLevels` takes the edits of one page in the order of time, holds one level a page and is for one thread. `before` is `None` when no earlier edit that it took told a level.
- What counts in a contest is not here but in the metrics bot (`ContestRule`).
