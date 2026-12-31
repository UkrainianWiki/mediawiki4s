# Packages of the topics tool: design

Approved in conversation on 2026-12-31. Plan: [2026-12-31-topics-packages.md](../plans/2026-12-31-topics-packages.md).

## Why

The package `bots.topics` is big and flat: 27 main files, 29 once the branch `wikidata-links-topics` has landed. A folder's
list of files does not tell what belongs together, nor where a new file goes.

## Goals and limits

- Files are grouped by their job, in packages under `bots.topics`. Nothing else changes: no behaviour, no name of a type,
  no file that `prepare` keeps, no output of a command.
- `book` (10 files), `rule` (20) and `cli` (5) stay as they are. `rule` does one job; reading a rule and running it could be
  parted later.
- No file is split, `Prepared.scala` included: a change of its own, if at all.

## Approaches

1. **Packages by job, inside the present projects** (chosen): moves alone, as designed for the metrics bot the same day.
2. **Separate sbt projects:** the compiler would keep the layers apart, at the price of more build for an unpublished tool.
3. **Only splitting the big files:** makes the flat package longer.

## The packages

All are under `ua.org.wikimedia.mediawiki4s.bots.topics`, which itself has no main file left.

| Package | What it is | Main files |
|---|---|---|
| `facts` (11) | what the rules are asked about, and where Wikidata's part comes from | `DumpStatements`, `Facts`, `FreshConnections`, `LinkSet`, `Once`, `Property`, `Replacement`, `StatementAnswers`, `StatementSource`, `Statements`, `StatementsFile` |
| `project` (4) | the projects of other wikis | `ProjectSource`, `ReplicaProjects`, `TheirProject`, `TheirProjectFile` |
| `prepare` (3) | what a run needs, made and kept | `Kept`, `Prepared`, `Runs` |
| `decide` (4) | from the rulebook to the links | `ArticleStatements`, `Decider`, `Decisions`, `EntryCount` |
| `list` (7) | from the links to a topic's articles | `Comparison`, `Explain`, `Grades`, `Settling`, `TopicList`, `TopicProject`, `Walk` |

`DumpStatements` and `StatementAnswers` come with `wikidata-links-topics`. `Replacement`, which puts a file whole in the
place of another, is in `facts` because `project` and `prepare` stand on that package already.

No two packages refer to each other:

- `facts` needs none of the others;
- `rule` and `project` need `facts`;
- `book` needs `facts`, `project` and `rule`;
- `decide` needs `facts`, `rule` and `book`;
- `list` needs `facts`, `project`, `book` and `decide`;
- `prepare` needs `facts` and `project`.

It stays so: `CLAUDE.md` says it. No check is added for it.

A spec goes with its class. The fixtures that specs share (`MadeLinks`, `MadeRun`, `SmallWiki`) stay in `topics`.

## What stays the same, and why

- **Visibility.** `private[topics]` includes the packages under it. The companions `DumpStatements` and `Preparation`,
  which were `private` and are needed by another package, become `private[topics]`; nothing is made public.
- **Links in scaladoc** keep their short names, though some no longer resolve across packages: no documentation is generated
  for the bots, and an import for a comment alone is refused as unused.

## Pull request

One, after `wikidata-links-topics` is merged, since that branch changes many of the same files. It changes only places,
`package` and `import` lines, the two visibilities above and the package map in `bots/topics/CLAUDE.md`; a script compares the rest of every file.
