# codegen

The generator serves both the API client and the dump tables, so it is in the root and not under `api/`. It is unpublished, depends on no project of the build, only on ujson and sttp client4; nothing depends on it.

[CONTRIBUTING.md](CONTRIBUTING.md) has the procedures: a new MediaWiki, a new set, the dump tables, each name file. The scaladoc of a class has its traps. Read them before a change here.

## How it fits together

1. **Recording.** `snapshot {set}` (`Crawler`, `Snapshot.write`) records a wiki's `paraminfo` as `snapshots/{set}/modules/`, and in the same run its help as `help/`, which `HelpFilter` cleans. `manifest.json` tells what was left out or kept whole. `snapshot-groups {set}` (`GroupProbe`, `ContainerSession`) probes the container as its admin and records which parameters of each module exclude each other as `groups.json`. With `sum-params.tsv` it makes a group's parameters one argument or setter, a tagged sum (`Sums`, `SumCode`), and `docs.json` carries the groups and sums for `apidocs`. `snapshot-tables` (`TableCrawl`) records the schemas of the dump tables in `snapshots/tables/`, which is no set.
2. **Generating.** `generate` reads each `snapshots/{set}/set.json` (`Snapshot.read`, which checks it) and writes the request classes and the registry to the set's `output`, the examples to its `testOutput` and `docs.json` to its `docsOutput` (`DocsResource`: the names in the code, the facts and the help, for `apidocs`). The scaladoc of a generated class is the recorded help beside the generated facts. From `snapshots/tables/` it writes an object for each dump table to `dumps` (`TableSchema`, `TableNotes`, `TableRenderer`).
3. **Counting.** `coverage` writes `docs/coverage.md`. A module is typed when a file beside the set's `output` has `export generated.{Class}Params` and the line `Response tier: fixed` or `selected`.
4. **The version scan.** `scan-crawl`, `scan-diff`, `scan-report` and `scan-shapes` are steps of `scripts/version-scan.sh`.

What the hand-kept files leave open stops the generation with a `GenerationError`, a refused snapshot or a malformed line with an `IllegalArgumentException`: all before a file is written.

## Rules

- A snapshot file, a help file included, and a generated file are never edited by hand: change the generator or a hand-kept file, or record again.
- **Names.** No account's name is recorded but a placeholder or a documentation address. An example that names another is dropped; any other text that does fails the crawl. Such a name in a help file is a bug of `HelpFilter`, fixed there and recorded again, never in the file. An error tells the file and the place, never the name.
- A stricter `HelpFilter` may refuse stored help. Run `sbt generateModules` before you open such a change, and record the refused sets again in the same pull request.
- Values that people define on a wiki (tags, wiki ids, language codes) are recorded without the values: their parameter goes in the set's `enumsAsString`.
- The help of a module under a licence that the project cannot carry is left out (`HelpFilter.compatibleLicence`).
- The four sets of Wikimedia's wikis are refreshed by hand, one wiki at a time with at least 60 s between the crawls, never by a workflow. The User-Agent names the project page as the contact (`Main.ProjectAgent`; `MEDIAWIKI4S_USER_AGENT` overrides it).
- A set's crawl that passes a bound of `CrawlLimits`, meets another version or finds an account's name in a text writes nothing. After one that wrote, read the manifest's `unpairedHelp`, `droppedExamples`, `excludedValues` and `droppedKeys`, and the diff for names, before you commit.
- Text of a wiki goes into a message only through `Shown`.
- The version scan writes under `target/version-scan/` and `docs/version-scan/`, never under `snapshots/`.
- Generate on the JDK major that CI uses ([DECISIONS.md](DECISIONS.md)).
- **Exceptions to the root `CLAUDE.md`'s "generated code in a pull request of its own".** The owner made exceptions: for the two pull requests of the opaque-ids design's step 2 (namespaces, then ids, in the generated setters), for the remaining-ids pull request of its continuation (`docs/superpowers/specs/2026-12-24-remaining-ids-design.md`), for the second pull request of its users step (`docs/superpowers/specs/2026-12-24-user-names-design.md`) and for the second pull request of its titles step (`docs/superpowers/specs/2026-12-24-titles-design.md`): each holds the generator, the regenerated files and the hand-written call sites the new types force to change, since with no `Int`, `Long` or `String` overload the build would not compile between two halves; the step-2 pull requests' hand-written part is only those mechanical edits, and the remaining-ids pull request also holds, as its approved design lays out, the response side of the same ids (the bindings' `rcid`, block and AbuseFilter log ids, the Wikimedia pack's `FilterRef` and the oversight bot's ids); the users step's second pull request also holds the docs resource's `userTypes`, `apidocs`' reading of them and `Snippet`'s writing of a user value, without which the regenerated examples would not compile, while its first pull request (the types, the answers, the hand-written entry points and the bot) changes nothing generated; the titles step's second pull request, likewise, holds the docs resource's `titleForm`, `apidocs`' reading of it, `Snippet`'s writing of a title value and `wiki.query.titles`, and beside them, as its approved design lays out, the dump tables' title columns with a run's own site info (`DumpRun.titleCodec`) and `PageIndex`'s titles. The pull request of the `api/` group (`docs/superpowers/specs/2026-12-30-api-group-design.md`) is another exception: it moves generated and hand-written files together and changes nothing but paths.
- **The tagged sums' pull requests 3 and 4** ([the design](../docs/superpowers/specs/2026-12-31-tagged-sums-design.md)) are an exception the owner made on 2026-12-31 to the root `CLAUDE.md`'s "generated code in a pull request of its own": each holds the table's lines, the generator, the regenerated files and the hand-written call sites together, since a removed setter breaks the build between two halves. Pull request 3 also holds `apidocs`' reading of the groups and sums, and `RevisionDelete`'s items by their kind. Their follow-up of pull request 4's review points is one too (the owner, 2027-01-01), since renaming `UnblockParams.Target`'s case breaks a call site.

## What is kept by hand

The `.tsv` files are in `src/main/resources/`, sorted; the head of each has its fields.

| File | Settles | Without its line |
|---|---|---|
| `snapshots/{set}/set.json` | the wiki and its version, the modules kept, where the code goes, what is not recorded | |
| `module-names.tsv` | a class name of several words | the class is the name capitalised |
| `open-enums.tsv` | an enumeration whose values depend on the wiki | it is closed |
| `id-params.tsv` | the id type of an `integer` parameter | `NameFilesSpec` fails for a name ending in `id` or `ids` |
| `sum-params.tsv` | for core's modules only, a recorded group's sum: its type, setter or argument and cases; a group MediaWiki checks in PHP that no probe finds; one left out, with its reason | the group's members stay setters of their own |
| `title-params.tsv` | the title type of a `string` or `title` parameter | `NameFilesSpec` fails for a `title`, and for a `string` named like one |
| `id-keys.tsv` | the kind of a key in an answer: `docs.json`'s answer keys, and core's test `IdKeyCheck` | `IdKeyCheck` fails for a key read as one or named like one; `NameFilesSpec` fails for a line whose module no set generates |
| `bindings/{set}/{path}.tsv` (none yet) | what a module's answer holds, filled in by `recordBinding` from rows and a recording and completed by a person ([CONTRIBUTING.md](CONTRIBUTING.md#the-metadata-of-an-answer)) | `{Module}Binding`, by `BindingCode`; the generation stops for an open cell or groups not checked |
| `table-names.tsv`, `table-columns.tsv`, `table-differences.tsv` | what the schemas of the dump tables leave open | the generation stops |
| `table-reserved-labels.tsv` | the names that no column may have, as core's `Fields.Reserved` | `GeneratedTablesSpec` fails |
| `snapshots/tables/sources.tsv` | the schema files, each at one commit | the next `sbt snapshotTables` removes the schema file, and then the generation stops for its table |

What rightly has no line goes in a list with the reason: a parameter in `NameFilesSpec`'s `LeftOut` (`TitleLeftOut` for a title), a key of an answer, a title too, in `IdKeyCheck.LeftOut`.

## Commands

```bash
sbt generateModules                                   # Regenerate all, then the examples as code (apidocsGen), then format
MEDIAWIKI4S_CONTAINER=1 sbt "snapshotParamInfo core"  # Record core from the running container, anonymously
MEDIAWIKI4S_CONTAINER=1 sbt "snapshotGroups core"     # Then its groups, as the admin of a fresh container
sbt "snapshotParamInfo wikimedia https://commons.wikimedia.org/w/api.php"  # Record a live wiki's set, by hand
sbt snapshotTables                                    # Record the dump tables' schemas, by hand
sbt coverageReport                                    # Write docs/coverage.md
```

- `core` comes from the container, `wikibase` from `www.wikidata.org`, `wikimedia` from `commons.wikimedia.org`, `wikisource` from `en.wikisource.org` and `assessments` from `en.wikipedia.org`. `wikibase` and `wikimedia` have no help yet.
- CI's `generated` job runs `generateModules` and `coverageReport` and fails on any difference: commit what both write.
- The container's crawl reads `MEDIAWIKI4S_CONTAINER_URL` (default `http://localhost:8080/api.php`) and refuses a host that is not loopback. It needs no credentials, so do not `eval` the container's `env` for it; `snapshotGroups` needs the admin's, from that `env`, never printed.
- When `snapshotTables` was cut while it wrote, restore `snapshots/tables/` from git before you run it again. After a refresh read its diff for names, licences and `published.tsv`.
- The version scan compares MediaWiki 1.27 to 1.48 with 1.47, locally and on demand: [its page](../docs/version-scan/README.md).

## Tests

- `SumParamsSpec` reads core's snapshot and holds `sum-params.tsv` to its groups, whole: every group has a line, none is stale. Its `Unreached` (the probe's codes it cannot reach, by why) and `ValueConflicts` are kept by hand ([CONTRIBUTING.md](CONTRIBUTING.md#mediawiki-added-or-changed-a-parameter)).
- `GeneratorSpec` compares what is generated from the sample set in `src/test/resources/golden/snapshots/` with `golden/expected/`.
- `UnpairedHelpSpec` has a hand-kept table of the texts that each set keeps whole, with the reasons: a new one fails it, and so does one that is no longer there.
- The specs run in a JVM of their own, one suite after another, since `LocaleSpec` changes the default locale.
- `SetupTraceSpec` and `ContainerScriptSpec`, in core's tests, trace the container's scripts without docker and compare with a golden trace; on a bash older than 4.4 they cancel. The scan's other specs, here and in core's `oracle/`, are offline too.
