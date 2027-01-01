# bots/metrics/ui

`botsMetricsUi` (on the engine and `botsUi`): the Scala side of the metrics bot's local page ([design](../../../docs/superpowers/specs/2026-12-25-metrics-ui-design.md)), which `metrics ui` serves. `Ui.start` starts a `botsUi` `Server` over `Handlers`, the JSON API under `api/`; `Assets` has the built page. The page itself is `bots/metrics/web`: read [its README](../web/README.md) before a change there.

Its packages, under `bots.metrics`:

- `ui`: the server, its answers, the project's folder and the published report's files.
- `ui.budget`: the budget's requests, files and answers.
- `ui.run`: the one count in progress, and the time that is left.

The rules of the API:

- A changing request must be `application/json`.
- Only `GET api/names/{file}`, `GET api/reports/{year}/people/{activity}`, `GET api/runs/current/people/{activity}` and the three requests of `api/reports/{year}/decisions` (`GET`, `PUT` and `POST …/restore`) name accounts, a refusal none.
- What the page would else work out by a rule of its own is in the answers (`needsLine`, `countAgain`, `maybeTwice`, `maybeIn`).

## The project's folder

- `ProjectFolder` is the one class that knows where a project's files are. It opens a file of accounts only inside the folder, links followed.
- What is in `project.json` and changes no count (`Links`, the workbooks, the tables of expenses) is no part of the `Fingerprint` and stops no count.
- A save of the decisions, of the published report or of the budget is on the version that the page read; the settings have none. A decision is saved only on a card that the file has, inside one `Workspace.saving`; the file is replaced whole, and only when it reads back as the same (`DecisionsTable`).

## The one count

- `Workspace` has the one count in progress, a value and no global state. Once `stop` gave `true` no report is written; once the report is being written it gives `false`.
- Its `RunControl` is never called with the workspace's lock held. A partial report is held in memory until `saveHeld` writes it or another count begins.
- `LiveCount` makes the report of what is counted so far on one thread of its own, never at a request; a failure there never reaches the count.
- `ReportView.lacks` and `estimated` are made when a report is viewed, so of an earlier report too.

## The time that is left

`RunProgress`, pure, follows the events with their times; `RunReckoning` has the rules of the estimate.

- The percentage never falls, and is 100 only once the report is written. The seconds left are `None` while nothing supports an estimate, and with `atLeast` only the least they can be.
- An activity's work is always the size of its lists; the times of the last whole count (`RunTimes`, in the cache folder, by ids alone, apart for the replicas) only give the scale.
- Times are kept only of a count in which nothing failed, was skipped or was put off, no kept picks were used and at least half of the answers were asked anew (`timesToKeep`).

## The published report

`PublishedFiles` answers under `api/reports/{year}/published`. One reading at a time, saved at once unless a person is to be asked, then held in memory until `keep`. Its files are written in the order names, table, JSON, and put back when one fails, since old pairs over new rows would accuse the report falsely.

## The budget

`BudgetFiles` has the budget, in `budget/` of the project, under `api/budget/`. A workbook read waits in memory, the last one alone, until `keep` merges it anew.

**Nothing of the budget is in another answer, a log line, a refusal or a file of a report** (no line's name, no sum; only the refused save of payments names them, by day and sum and never by the payee), so that one gate can close it on a hosted page, and no count reads it (`HandlersSpec`: the report is the same byte for byte).

- The tables of expenses are files that a person chose, only read. `ProjectFolder.tables` offers no file that the register names as a list of accounts, by whatever link, and none while the register does not read.
- `ExpenseReads` keeps their rows in memory alone. No answer has a row of them, but the examples of the columns that `headings` proposes, what the column of the line has where it is no line of the budget (`ways`, `pairs`), and `PaymentsAnswer` (`GET payments/{year}`): the one answer with single payments, whom they were paid to and for what, for which the tables are read anew and nothing is kept.
- A new column of these tables also goes in `ColumnsView.Later`, else an earlier `project.json` no longer reads, and in `ExpenseHeadingView.Columns` at its place in `ExpenseColumn`. One that tells of people goes in `Columns.withoutPeople` and `showsPeople` too, and in `PaymentsAnswer` alone.
- `OneReading` (one reading at a time, and the lock of the files) and `HeldWrite` (several files in order, all or none) are shared with `PublishedFiles`; the two do not hold each other up.

## How it is built

`web/dist/` is not committed: `botsMetricsCli/metricsPage` builds it with npm when a file there changed, for `assembly` and `run` only, which fail without npm (`the metrics page needs Node 26 and npm`); `compile` and `test` never need it.

```bash
(cd bots/metrics/web && npm ci --ignore-scripts && npm run check && npm test)   # The metrics page's types and tests
sbt botsMetricsCli/assembly                                                  # bots/metrics/cli/target/mediawiki4s-metrics.jar, with the page built by npm
```
