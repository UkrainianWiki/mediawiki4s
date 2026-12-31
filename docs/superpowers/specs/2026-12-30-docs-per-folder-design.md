# Each folder describes itself

Status: approved on 2026-12-30, with the approach (A below). The plan of the first pull request:
[2026-12-30-docs-per-folder.md](../plans/2026-12-30-docs-per-folder.md).
It builds on [the `api/` group](2026-12-30-api-group-design.md), whose paths it uses.

## Why

`README.md`, `CLAUDE.md` and `CONTRIBUTING.md` describe everything about everything.

- `CLAUDE.md` is 275 KB, 253 KB of it "Architecture", and every Claude session loads all of it for any
  task. [Claude Code's documentation](https://code.claude.com/docs/en/memory.md) advises at most 200
  lines a file, since a longer one costs context and is followed less well.
- About 120 commits since 2026-12-20 changed it, so branches that run side by side conflict in it.
- `README.md` is 72 KB: somebody who wants the API client scrolls past Lua modules, edit history files
  and the wiki replicas.
- 53 of the 78 KB of `CONTRIBUTING.md` are about the generated code, the wikitext parser and the
  version scan.

## Goals

- The root files say what the project is, the rules that hold everywhere and where the rest is. A
  folder's own files say the rest.
- A session loads the description of what it works on, not of everything.
- Nothing is lost: the text moves first and is shortened later, in other pull requests.
- The files do not grow back: a test holds their sizes.

Not goals: a change of code but for the tests and comments that name these files; new user
documentation; a change of the plans, specs and research notes under `docs/`.

It has failed if a rule that holds everywhere is no longer in front of somebody, or an agent, who works
in one folder.

## Approaches

- **A. Each folder has its own files (chosen).** The text is beside the code that it describes, and
  Claude Code loads it with that code. The cost: more files, and a rule for where a new sentence goes.
- **B. Split `CLAUDE.md` alone.** Quicker, and the README stays as it is.
- **C. The long text under `docs/`.** The root gets short, but the text is far from the code, and
  nothing loads it.

## How a nested `CLAUDE.md` loads

By the documentation (read on 2026-12-30): one below the working folder loads once Claude reads, writes
or edits a file in that folder, or shows a single one with `cat` or `head`; a search is not named among
these. After a compaction only the root's file comes back by itself, the others with the next file
read. Text that is imported with `@` loads with the file that imports it, so it saves nothing and is
not used here.

So the root's file has a map with the line "before you plan or change something in a folder, read its
`CLAUDE.md`, and that of the folder of each module you use", and every rule that holds everywhere stays
in the root.

`GEMINI.md` and `QWEN.md` stay links to the root's file. Other folders get no such links: whether those
tools load files of subfolders on demand could not be confirmed, and the map names the files for them
too.

## What a file is for

| File | For whom | Holds |
|---|---|---|
| `README.md` | who uses the module | what it does, how to call it, examples |
| `CLAUDE.md` | who changes it, an agent or a person | what the code does not say by itself: how the parts fit, rules, reasons, traps, how it is tested |
| `DECISIONS.md` | both | decisions and known gaps, as the `wikitext` modules have them |
| `CONTRIBUTING.md` | who changes it, for long procedures | how to regenerate, record or compare something, step by step |

A folder has a file only when it has something to say. A new sentence goes in the lowest folder that
holds all it is about. The root's `CLAUDE.md` says this in two lines.

## The root's files

**`CLAUDE.md`** (at most 20 KB): the rules on privacy, pull requests and experiments as they are; the
commands of every day (compile, test, one class, format, style, compatibility) with links to the others;
the summary of the code style, that bots use bindings among it; the map; where to look up a library's
sources.

**`README.md`** (at most 15 KB): what the project is; Install, whose table of artifacts gets a link to
each module's folder; Quick start; the bots and apps, a line each; Etiquette defaults; Compatibility;
Not in scope; Licence.

**`CONTRIBUTING.md`**: Setup, CI, Pull requests, Code style, Tests that write, Releasing, Private strings
and Benchmarks stay. The headings that move out (Generated code, Extension packs, The mwx command line,
The version scan, The wikitext parser) stay with one line that links to the new place, so that links to
them still lead somewhere.

## Where the text goes

| From `CLAUDE.md` | To |
|---|---|
| Layering 1 to 5, 7 to 9 and 11, the generated request sides (6), "Adding a New API Action", the rule for response types, `core`'s tests and the response oracle | `api/core/CLAUDE.md` |
| the entries `api` and `testkit`, what holds for all packs | `api/CLAUDE.md` |
| each pack's bindings | `api/ext-{wikibase,wikimedia,wikisource}/CLAUDE.md` |
| the entries `apidocs` and `apidocsGen`, `cli`, `cache`, the four adapters | `CLAUDE.md` in `api/apidocs`, `api/cli`, `api/cache`, `api/integrations` |
| the shared model (10) | `model/CLAUDE.md` |
| `codegen`, the name files, recording snapshots, its tests, the version scan | `codegen/CLAUDE.md` |
| the containers' commands | `docker/README.md` |
| `tables`; `replicas` | `tables/CLAUDE.md`; `database/CLAUDE.md` |
| `dumps`, each of its modules by itself; `pageviews` | `dumps/CLAUDE.md` for the source of dumps and `dumpsCore`, and one each in `categories`, `history`, `pages`, `wikidata`, `pageviews` |
| the `wikitext` modules | `wikitext/CLAUDE.md` for the group and one in each module |
| `bots`, `botsCommon`, `botsUi` | `bots/CLAUDE.md` |
| the oversight, popular, topics and metrics bots | `CLAUDE.md` in `bots/oversight`, `bots/popular`, `bots/topics`, `bots/metrics`, and `bots/metrics/ui` for the page |
| the desktop app, the monument lists editor | `CLAUDE.md` in each folder of `apps/` |
| `benchmarks`, `examples`, `smoke` | their line in the map |
| Known gaps | `DECISIONS.md` of the module each is about; one about several modules goes to that of their group |
| Roadmap | deleted: its links are in the design documents (the one text that is not kept) |

| From `README.md` | To the `README.md` of |
|---|---|
| Logging in and editing, Three response tiers | `api/core` |
| Extension packs | `api` |
| Streaming; Keeping answers; API help and request checks; mwx | `api/integrations`; `api/cache`; `api/apidocs`; `api/cli` |
| Reading wikitext; Expanding templates; Running Lua modules; Rendering pages; Answering as the API | `wikitext/core`; `expand`; `lua`; `html`; `api` |
| Database dumps, The site or a folder | `dumps` |
| Edit history files; Page texts; Wikidata's items; Page views | `dumps/history`; `dumps/pages`; `dumps/wikidata`, which has one; `dumps/pageviews` |
| The wiki replicas, A tool's own database | `database` |

| From `CONTRIBUTING.md` | To |
|---|---|
| Generated code, Extension packs | `codegen/CONTRIBUTING.md` |
| The version scan | `docs/version-scan/README.md` |
| The wikitext parser | `wikitext/CONTRIBUTING.md` |
| The mwx command line | `api/cli/CONTRIBUTING.md` |

An entry of a group that is one long line today, as `dumps` and `wikitext`, is cut at its sentences.

## What holds it

- `DocSnippetsSpec` finds every `README.md` that git tracks under the folders of the published modules
  and checks each Scala block and that no secret or contact is named, as it does for the root's. The
  order of the root's sections and the count of artifacts are checked as now. `MwxReadmeSpec` reads
  `api/cli/README.md`.
- A new `DocumentsSpec`, in `examples` beside them, checks that:
  - the root's `CLAUDE.md` is at most 20 KB, its `README.md` at most 15 KB, and any other `CLAUDE.md` at
    most 20 KB, but for those of a table in the spec with the size that each may have for now, which a
    later pull request may only lower;
  - every `CLAUDE.md` of a folder is in the root's map, and every one that the map names is there;
  - every relative link of the living documents, with its heading, leads to something. The dated ones
    under `docs/superpowers`, `docs/research` and `docs/version-scan` (but for its new `README.md`) and
    `reports/` are left out.
- The comments in the code that name `CLAUDE.md` (`TypedBindings`, `OracleTable`, `RunSpec`) name the new
  file.

## The pull requests

1. **The text moves.** Sentences are moved and not rewritten; only links, paths and the words that join
   a text to its new place change. A script, kept outside the repository, compares the sentences of the
   three old files with those of all the new ones: each is there once, or on a list of the changed ones,
   which the pull request shows. The three checks above come with it.
2. **The text gets shorter**, a pull request for a group, the largest first: the metrics bot, the dumps,
   the popular bot, `core`, `codegen`, and then the rest. What goes is what the scaladoc or the names in
   the code already say; what stays is a rule, a reason, a trap or how parts fit. Where something is said
   in the `CLAUDE.md` alone and belongs to a class, it goes to that class's scaladoc. The table of sizes
   gets shorter with each and is empty at the end.
   *Done on 2026-12-31:* the 38 files had 241,519 bytes together after the first pull request, and the
   39 files have 143,745 now; the largest but the root's is `api/core/CLAUDE.md`, 17,260.

The first is worth having without the second: the root's file is short at once, and a session in one
bot loads that bot's text alone.

## Work in progress

It begins when #209 and `wikitext-coordinates` are on `main`, since both change `CLAUDE.md`. A branch
that is open then (`topic-metrics` changes two lines of it) puts its lines into the new file when it
merges `main`. The first pull request should land within a day of its start, because each change of the
old files on `main` meanwhile has to be moved by hand.

## Left to the builder

Which sentences of a shared entry go to which module, and the headings inside a file.
