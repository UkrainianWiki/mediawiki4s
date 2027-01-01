# Packages of the oversight bot: design

Approved in conversation on 2026-12-31. Plan: [2026-12-31-oversight-packages.md](../plans/2026-12-31-oversight-packages.md).

## Why

The oversight bot has 26 main files and 24 test files in one flat package, `bots.oversight`. The list of files does not
tell what belongs together, nor where a new file goes.

## Goals and limits

- Files are grouped by their job, in packages under the present one.
- Nothing else changes: no behaviour, no name of a type, no text the operator reads.
- `Main` stays where it is: `build.sbt` and the commands in [bots/README.md](../../../bots/README.md) name it.
- No file is split. `Run` (633 lines) and `WikiSiteReader` (530) are big, but splitting them changes code, so it is a
  change of its own, later if at all.

## Approaches

1. **Packages by job, inside the present project** (chosen). It is moves alone.
2. **Separate sbt projects.** The compiler would keep the layers apart, but that is too much for 26 files.
3. **Splitting only the biggest files.** It makes the flat package longer.

## The packages

All are under `ua.org.wikimedia.mediawiki4s.bots.oversight`. Main code of a package uses only the packages above it in this
table.

| Package | What it does | Main files | Specs |
|---|---|---|---|
| `text` | finds the sensitive strings in a text, and masks them | `Display`, `Matcher`, `Sensitive` | `DisplaySpec`, `MatcherSpec` |
| `site` | the items, the ports and their adapters to a wiki | `Dealing`, `Model`, `Ports`, `Vocabulary`, `WikiCentral`, `WikiSiteReader`, `WikiSiteWriter` | `DealingSpec`, `KindSpec`, `WikiPortsSpec` |
| `find` | the search | `Finder`, `FinderItems`, `FinderRun`, `History`, `NearMisses` | `FinderSpec`, `HistorySpec`, `NearMissesSpec` |
| `plan` | what is to be done with what was found | `Planner`, `PlannerSite` | `PlannerSpec` |
| `write` | the plan carried out, and checked afterwards | `Applier`, `Verifier` | `ApplierSpec`, `ApplierStopSpec`, `VerifierSpec` |
| `run` | one run, from the options to the report | `ConsoleOperator`, `Operator`, `Options`, `Report`, `Run`, `RunResult` | `OptionsSpec`, `ReportSpec`, `RunResultSpec`, `RunSpec`, `RunStopSpec` |
| `oversight` itself | `Main`, and what the specs share | `Main` | `MainSpec`, `OversightContainerSpec`, `FakeSiteSpec`, and the fixtures `ContainerSites`, `FakeSite`, `Forwarding`, `RunScene` |

Two places are not obvious:

- `Report` is in `run`, not in `write`: it and `Operator` refer to each other.
- `Dealing` is in `site`: the search and the writes both deal their work to a wiki's workers with it.

## What stays the same

- **Visibility.** `private[oversight]` includes the packages under it, so it stays as written, and nothing is made public.
- **Test resources.** They are read from `oversight/` on the class path, not from beside a class, and do not move.
- **Links in scaladoc** (`[[Name]]`) keep their short names, though some no longer resolve across packages: no
  documentation is generated for the bots, and an import for a comment alone is an unused one, which the build refuses.

## Pull request

One. It changes only places, `package` and `import` lines and `bots/oversight/CLAUDE.md`; a script compares the rest of
every file before and after. The branch `recent-change-kinds` changes one line of `WikiSiteReader`; whichever lands second
takes the other with a merge, which follows the rename.
