# bots/metrics

The metrics bot counts a year's activities of an affiliate from its register, and only reads wikis:

- `botsMetrics` (`bots/metrics/core`, packages under `bots.metrics`): the engine, with no `Main` and no argument reading.
- `botsMetricsCli` (`bots/metrics/cli`): the command line. `Counting` runs one count for it and for the page, opens only Wikimedia hosts and refuses a User-Agent set without a contact.
- `botsMetricsUi` ([ui/CLAUDE.md](ui/CLAUDE.md)) and [web](web/CLAUDE.md): the local page.

What a person sees and types is in [README.md](README.md), what was decided and is missing in [DECISIONS.md](DECISIONS.md), the first design [here](../../docs/superpowers/specs/2026-12-24-metrics-report-design.md). `sbt botsMetricsCli/assembly` makes the jar, the page in it.

Read a class's scaladoc, which has its details and traps, before you use or change it.

## The packages

A new file goes in the package of its job, never in `bots.metrics` itself, where only the fixtures that specs share are. The packages refer to each other.

- `input`: what staff edit, and the names in it.
- `reads`: what a wiki, a file or a replica is asked, and what is kept.
- `count`: from facts to an activity and a year, and who still edits.
- `report`: a report's files, their texts in `i18n/` beside `Labels`.
- `run`: one run, from its options to its outcome.
- `published` and `budget`: below.

## The input files

- `Register`, `RuleBook`, `Decisions` and `Affiliate` read the files that staff edit. Before any wiki is asked every input is read, and a run that would write over one, links followed, is refused.
- A new kind of row is a `Reading`: match it in `Register`, `Collector`, `Rules`, `Progress` and, for a new figure, `Year`, and add it to the README's table of sources.
- `AccountName.normal` writes every account's name one way. When a name has another prefix than `User:`, the register's wikis are asked what they call their user pages, before anything is counted (`TypedNames`); decisions that then contradict one another refuse the run, which `Engine.check` cannot foresee.

## What a wiki is asked, and what is kept

`Collector` reads the facts of an activity through the port `Wikis`: `gather` reads the lists, which give what is asked of the edits (`Wanted`), and `collect` the rest. The layers, from the top:

1. `HistoryReads`: edits from the edit history files, one for each activity.
2. `CachedReads`: each answer as the bot read it, kept for a day, or used at any age with `--keep`.
3. `ReplicaReads`, where the replicas can be reached.
4. `LiveReads`, over the bindings; under it `api/cache`'s `AnswerCache` keeps the wikis' own answers in the same folder.

- A new form or a new meaning of what a kind of read keeps takes a new number in `CachedReads.Versions`, for that kind alone and for the API and the replicas alike; `CachedReadsSpec` pins each form.
- An answer is as old as the oldest of the wikis' answers it was read from (`Wikis.timed`).
- A new read goes in every layer: `WikiReads`, `LiveReads`, `CachedReads` with its number, `HistoryReads`' export, and `ReplicaReads`, which may pass it on.

## The edit history files

The edits come by default from Wikimedia's files ([design](../../docs/superpowers/specs/2026-12-24-edit-history-files-design.md)).

- `HistorySource` chooses one version for the whole run: the newest that has every wiki needed, `--history-version`, or none with `--no-history`.
- A wiki's files are read once in a run, after the lists of its group of activities, into an `EditIndex`, which keeps only what is `Wanted` and refuses any other question. The wiki is asked for the rest and for today's names and titles, by the ids.
- `KeptEdits` keeps what a pass picked, for good whatever `--keep` says; it holds account names. `KeptEdits.Format` takes a new number whenever the form changes or a pass would pick or mean something else (`KeptEditsSpec`).
- Read from the wikis alone, and told in the notes: an activity whose counted days were not over at the version's end, a wiki whose files are split by month, and an article with a change whose size the files lack. In the first two cases, and with `--no-history`, pages proofread are not counted (the year's figure is marked incomplete) and named editors not checked.
- A file that cannot be had or read refuses the run (`Outcome.NoHistory`), never a silent change of source.

## The replicas

`ReplicaReads` ([design](../../docs/superpowers/specs/2026-12-26-metrics-replicas-design.md)) is there when `ReplicaChoice.of` finds a tunnel or Toolforge with an account, unless `--no-replicas` is given. A tunnel that does not read or lacks an account refuses the run.

- It answers accounts, categories, templates, files without their author, and the edits that the files do not have. Its answers are kept apart. The wiki is still asked about a page with a change of unknown size (a replica has no length of a hidden text), about one that the replica does not have yet, and for a title that only the wiki can read.
- An answer is as old as the replica was behind when it was asked, and counts as asked, not as saved.
- A replica that does not answer, or is over `CachedReads.MaxAge` behind, stops the run (`Outcome.NoReplicas`, exit status 2, nothing written), never a silent change of source. `Wikis.ready` checks every wiki before counting, but not with `--keep`.

## Rows with rules of their own

- **The year** (`Register.of`, by the rule `year`): `end` (built in) or `start` counts the whole activity in the year of its last or first day; `days` counts in each year only its days there. `Period.of` is the days counted, `Period.whole` all, and who is new goes by the real first day. A part goes with its outermost whole. Under `days` files go by their upload and articles by the work on them, typed numbers, sign-ups and named editors are whole in each year, and a contest's objects whole in that of the last day.
- **Named editors** count whether or not an edit of theirs is found. The files tell whether they edited: `notes.txt` has the numbers and `differences.tsv` the names, under the rule `named`, on which a decision is refused.
- **`proofread`** counts the scanned pages that the activity's editors by its other rows raised to proofread, as `pages_created:wikisource`. Those validated from a known level are `PagesValidated`, never added up. The pass then reads each file from its first row, for the earlier levels.
- **`wlx`** counts the objects that a photo contest pictured, and those pictured for the first time, from wlx's page of statistics on Commons; it gives no files, no editors and no wiki to look for people on. `ContestPage` reads the one row `Total` by the names of the columns, and never adds up regions nor guesses: anything else is a `ContestGap`, by which the number is not known. A number is of a wiki, a page and a year, counted once; different pages add up, but a part's number is never added to that of its whole (`YearCount.contestsNotAdded`).
- **`hashtag`** has every tagged edit of the files or of a replica. Without both the hashtag tool only names accounts, and the edits of these and of those who signed up are read from the wiki, never from the tool. With `counts` `sources` ([design](../../docs/superpowers/specs/2026-12-26-added-sources-design.md)) `Citations` tells from the texts before and after an edit what it did to the sources; the texts come from the wiki whatever the source of the edits. `AddedSources`, both figures, are never added up.

## From activities to the year

- `Rules` counts an activity and `Year` joins the activities; both are pure.
- People are added up only by the method that a figure names: the sum, the affiliate's method, the exact count. People of a part whom its whole lacks are in the exact count alone, and told.
- A figure that is not known is `None`, never 0: read it with `Figures.of`, `Exact.of` or `Exact.accounts`, never from the plain numbers. Every total of `report.wiki` says beside it when it is incomplete, may still change, is only a bound or is not known.
- A programme's row (`ProgrammeRow`) is what its direction is made of; its targets are compared with all that it has (`inAll`), its parts of other programmes' activities too.
- A count has the targets of its own year or none. Another year's only when a person chose it (`--targets-of`); each place that shows one then says its year, and the choice is in the `Fingerprint`, which hashes only the targets compared with.

## Who still edits

`Retention` follows the editors of the activities with `cohort` `yes` whose last day is in the year or the year before, always the whole activity whatever the rule `year`. One that the year does not count whole is counted again for its cohort alone, in the same pass and in no other figure.

- It asks who made an edit in the 30 days that begin 1, 3, 6 and 12 calendar months after the last day, new and returning editors apart; those of whom it is not known whether they are new, or who were typed as a number, are in neither and told.
- The activity's own wikis come first, then each other of the register for those not found so far: from the files where the run reads that wiki's anyway and they cover the window, else live.
- A group smaller than the rule `small-group` is neither asked about nor shown.

## A run

`Engine` counts what is typed alone first, before the history files are chosen, then the groups of activities that share a wiki (`Engine.sharingWikis`), all groups at once. In a group come the lists one after another, one pass over the files of its wikis, beside it what needs no files, then the rest.

- One pass at a time in the whole run. Each wiki has one question in a run, the windows of the cohorts in it, so that its kept picks are found again.
- The first refusal or interrupt ends every group. The order in which groups end changes no byte of the report (`WholeReportsSpec`, `EngineGroupsSpec`).
- The report's files are in the README. Only `local/` names accounts. `ReportData` is `report.json`: the same figures, marks and notes as data; its `completeness` is `count-again` exactly when the outcome is `Incomplete`.
- The texts of `report.wiki` are `botsCommon`'s `Messages`, one key for each case of `Label`, in `en.json`, `uk.json` and `qqq.json`.
- A run is told as `RunEvent`s, none with an account's name. Those that only tell how far it is have no `line`.

## What a person does during a run

Only the page gives a `RunControl`. By it a person skips an activity, puts it off, takes it up again or finishes with what is counted, until its lists are read, or until it is counted when it is read from the wikis alone.

- All goes by the `RunUnit`, never by the id alone: one id may be the activity of the year and that of its cohort.
- Each activity is read on a virtual thread of its own, the only one that is interrupted, never the pass that its group shares.
- Each event of an activity is told under the control's lock, which is taken before any lock of who takes the events, never after.
- A skipped activity goes the way of a failed one. Such a report is written only for a year without one; else it is a `HeldReport`, for a person to save.
- `CountSoFar` gives the report so far, by the same code: `Mark.Waiting` stands beside a figure that may still grow, `Bounds` leaves out an "at least" or "at most" that may become untrue, and `Reached.certain` has the targets reached for good.
- No decision is lost: a run without `--decisions` over a folder whose differences hold a decision or a note is refused; with it, such a file that says anything else than the given one is kept in `local/` under the time of the run; and a `differences.tsv` changed during the run stays, the new table beside it.

## The published report

The package `published` ([design](../../docs/superpowers/specs/2026-12-26-metrics-published-design.md)) reads what an affiliate published for a year and compares it with the count, for the page alone. No count reads what was published; of the code, `ContestPage` alone uses a part, `PageTables`, to read its own page. Under it, `workbook` has an .xlsx file's cells, `sheet` a sheet with a row for each programme (`budget.form` reads a workbook by its `SheetView` too), `fund` the tables of a wiki page, and `findings` the pairs and the checks.

- What is not certain is told (`NotRead`, with a `Reason`), never guessed. A `PublishedForm` finds tables, rows and columns by their names, and only the one form that fits reads.
- Its files are listed [in the README](README.md#the-files): `PublishedTable`, `ReadingFile` (which tells a table that a person edited), `Pairs` and `Explained`, whose reasons hold while both figures stay the same.
- A finding accuses somebody's report: a check is silent where something it needs was not read, and names a cause only when no other is possible (`Findings`).
- `PublishedFetch` asks Wikimedia's wikis for the page and, for a sheet, `docs.google.com` and the hosts under `googleusercontent.com` alone, each redirect looked at first, over https, without cookies or credentials. Google is sent the sheet's address and the project's page as the contact, never `MEDIAWIKI4S_USER_AGENT`'s.

## The budget

The package `budget` ([design](../../docs/superpowers/specs/2026-12-26-metrics-budget-design.md)) has an affiliate's budget by line and year, pure, for the page alone. No count reads any of it. Under it, `form` reads a workbook that is a budget, `statement` tables of payments, and `spending` puts the payments on lines and tells what is left.

- `BudgetForms.read` finds the one sheet that is a budget, in one of three forms; what is not certain is told, never guessed. A line is known by its `LineKey`, never by its number.
- `Merge.of` puts a workbook into the lines kept, for the one column that it `Fills`. A report's budgeted sums fill `granted` only where neither a workbook of the grant nor a person gave any. A public source takes the place of a file or of what was typed where the sum is the same, never the other way.
- `BudgetView` adds up by fund, never over funds. A sum that is not known is `None`, never 0; `atLeast` names those that are only the least.
- A payment goes on a line by what a person chose for it (`PaymentChoice`), else by the line's number, name or a person's `LinePair`; what is not counted is told with an `UnusedReason`. `payments.tsv` never has whom somebody paid or for what.
- Rows of two tables are one payment only when day, amount, currency, document and both accounts are there and equal; others that look alike are told (`Repeated`). An account is only compared and is in no answer, file, note or log.
- Without a payment of the fund and year nothing is known of what was spent; while one that may be theirs is not counted, or a table did not read, what was spent is told as the least it can be, and what is left as the most (`Spending`).
- A number of a file or a request has an end before anything is computed with it (`CellAmount`, `PlainNumber`).
