# The API client's modules in one group: `api/`

Status: approved on 2026-12-30, with the approach (A below) and the exception to the rule of two pull
requests. The plan: [2026-12-30-api-group.md](../plans/2026-12-30-api-group.md).

## Why

The project began as an API client, so the client's modules are folders of the repository's root. The
modules that came later are in groups (`bots/`, `wikitext/`, `dumps/`, `tables/`, `database/`), and
now nine folders of the client stand among them with nothing to show that they belong together. The
root should show what the project consists of.

## Goals

- Every module of the API client is under `api/`.
- `pageviews`, which reads dump files and Wikimedia's page view API over the client of `dumpsCore`,
  is under `dumps/`.
- The folders of the root that hold sbt projects go from 19 to 10.

Not goals: a change of any code's behaviour, of a Scala package, of an artifact's name or of an sbt
project's id; a split or a merge of modules; a move of `parser-features/`, `apps/`, `docker/` or
`scripts/`.

It has failed if a user of the library or somebody who types `sbt core/test` notices it.

## Approaches

- **A. One group `api/`, and `pageviews` in `dumps/` (chosen).** The nine modules depend, inside the
  build, only on one another, on `model` and, for `cli`, on `tables`, so the group has a clear edge.
  789 files move.
- **B. Only the core of the client in `api/`.** `cache`, `cli`, `apidocs` and `pageviews` stay in the
  root. Fewer files move, and the client is still in several places.
- **C. Groups by role, `libs/` and `tools/`.** The shortest root, but nearly every file moves, the
  paths get deeper, and work in progress under `wikitext/` conflicts.

## The layout

| Now | Then | sbt project (unchanged) |
|---|---|---|
| `core/` | `api/core/` | `core` |
| `testkit/` | `api/testkit/` | `testkit` |
| `cache/` | `api/cache/` | `cache` |
| `cli/` | `api/cli/` | `cli` |
| `apidocs/`, `apidocs/gen/` | `api/apidocs/`, `api/apidocs/gen/` | `apidocs`, `apidocsGen` |
| `integrations/{cats,zio,pekko,ox}/` | `api/integrations/{cats,zio,pekko,ox}/` | `cats`, `zio`, `pekko`, `ox`, the aggregate `integrations` |
| `ext-wikibase/`, `ext-wikimedia/`, `ext-wikisource/` | the same under `api/` | `extWikibase`, `extWikimedia`, `extWikisource` |
| `pageviews/` | `dumps/pageviews/` | `pageviews` |

What stays in the root, and why:

- `model/`: every group uses it, and `wikitext/` and `tables/` use it without the client.
- `codegen/` and `snapshots/`: they serve the client and the dump tables alike.
- `benchmarks/`, `examples/`, `smoke/`: they are about several groups.
- `bots/`, `database/`, `dumps/`, `tables/`, `wikitext/`: they are groups already.

A new unpublished aggregate `api` (`publish / skip := true`, `compatNotPublished`, as the other
aggregates) has `core`, `testkit`, `cache`, `cli`, `apidocs`, `apidocsGen`, `integrations` and the
three packs. The root aggregates `api` in their place, and `dumps` aggregates `pageviews`. So
`sbt api/test` runs the client's tests; `testOthers` goes by the root's aggregates at every depth and
needs no change.

`cli` holds the command-line layer that the bots and `wikitextServer` use as well as `mwx`. It goes to
`api/` whole, since it is one module and depends on the client.

## What names a path and changes with it

- `build.sbt`: the `file(…)` of each project, and `core`'s test sources, which take `testkit`'s
  folder.
- `snapshots/{core,wikibase,wikimedia,wikisource}/set.json`: `output`, `testOutput`, `docsOutput`.
- `WriteExamples` (`Directory`, and the path in the header it writes) and `WriteExamplesSpec`.
- The specs that find sources by a folder: the callers of `BindingStyle.sourceDir` (`BindingStyleSpec`,
  `IdKeyCheckSpec`, `OracleCoverageSpec`, `TypedBindingsSpec` and the three packs' binding specs),
  `ContainerScriptSpec`, `SetupTraceSpec` and, in `wikitext/core`, `SuiteFilesSpec`, which reads
  `core`'s `WikiConfig.scala`.
- `.gitattributes` (ten lines) and the `paths` of `.github/workflows/native.yml`. A path missed there
  fails nothing: a generated file would show in reviews, or the workflow would not start. Both files
  are therefore checked by hand against the new folders.
- `CLAUDE.md`, `CONTRIBUTING.md`, `README.md` and the other documents that describe the present.
- Written by the generator, never by hand: the headers of the `{Set}Examples.scala` files and
  `docs/coverage.md`.

Plans, specs and research notes with a date keep the paths they were written with, but for a link that
would break.

## One pull request

The generated folders move together with hand-written code, which the rule "generated code in a pull
request of its own" forbids. The owner granted an exception for this pull request, and `CLAUDE.md`
records it with the others. It holds moves and corrected paths only; anything else found on the way
is a pull request of its own.

Two commits make the review short: the moves alone, which git shows as renames without a changed line,
then the paths. The first does not build by itself; the squash makes them one on `main`.

## How it is checked

- `git diff -M origin/main` shows every moved file as a rename, and changed lines only in the files
  listed above.
- `sbt generateModules coverageReport`, once the paths are committed, changes no file.
- `sbt publishLocal` before and after gives the same list of artifacts, and the `smoke` build runs
  on them.
- CI's checks are green: the tests, `scalafmtCheckAll`, `scalafixAll --check`, `compatCheck`, and the
  workflow `Native`, which starts because `build.sbt` changes.
- `git grep` for the old paths finds only the dated documents, text that is no path of this repository
  and the made-up path in the self-test of `scripts/check-private-strings.py`.

## Work in progress

`wikitext-coordinates` is the one branch in review with code. It changes nothing in the folders that
move, only `CLAUDE.md` and `CONTRIBUTING.md` beside them. `ci-share-classes` changes `build.sbt` and
`topic-metrics` changes `CLAUDE.md`. Whichever lands second merges `main` and settles those lines.

In each checkout the old folders stay behind with their `target/`, which git ignores. They can be
deleted, and an IDE has to import the build again.

## Left to the builder

The order of the projects in `build.sbt`, and the wording of the documents.
