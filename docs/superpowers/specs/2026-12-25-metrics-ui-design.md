# The metrics bot's page (design, 25 December 2026)

**Status:** approved by the owner, 25 December 2026. The plan is in
[docs/superpowers/plans/2026-12-25-metrics-ui.md](../plans/2026-12-25-metrics-ui.md). It builds on the metrics bot
(`2026-12-24-metrics-report-design.md`, `bots/metrics/README.md`) and takes back that design's non-goal
"a web page". It starts from `main` with the edit history files (#96); the engine's part waits for the
third pull request of `2026-12-24-edit-history-files.md`, which changes the same files.

## Intent

The metrics bot counts a year well, but the work around the count is done by hand: up to seven files kept
in the right form, mistakes looked up by line number, a long text of notes read beside a table, decisions
on accounts typed into a TSV, and a command run again after each change. The page does that work in one
place, on the person's own computer. The user is taken to be the member of an affiliate's staff who keeps
the register and prepares the yearly report (an assumption, stated to the owner and not corrected).

## What the owner decided

- A local app first, with a hosted tool in view.
- Vue with Wikimedia Codex; the page is built with Vite and TypeScript.
- The order: check and count, results, decisions, and last the editing of the register.

## Goals

- `metrics ui` in a project's folder opens a page that goes from the files to a finished report.
- Every mistake in the files is shown beside the row it is in.
- Every figure shows its marks (incomplete, so far, at least) and the notes that explain it.
- A disputed account is decided on the page, with a reason, and the year counted again from there.
- The files stay the record: a spreadsheet and the command line work on the same folder as before.
- A hosted version could later replace the storage and the access check and keep the rest.

## Non-goals

- Hosting, logins, several people at once, or anything built only for them.
- Counting or judging anything in the browser: every figure and every check is the engine's.
- Publishing to a wiki: the page gives the wikitext to copy.
- A screen for the objects of `wlx` rows, which the bot counts.
- A screen for retention, which the bot counts since #102: the page offers `retention.tsv` and says whose editors could
  not be followed.
- Changing the popular bot's page, but for the server code that both use.
- A desktop app in the eight pull requests: it comes after them (see "After the eight pull requests"). `metrics ui
  --no-browser` is there for it (asked for by the owner, 2026-12-25): no browser is opened, the address is printed
  alone on the standard output, and the bot stops when its standard input closes.

## Anti-goals

- A second set of rules: a check or a sum in TypeScript that can drift from Scala.
- Account names anywhere but the decisions' and the people's own requests.
- Losing what a person wrote: a decision, a comment, a column of their own.
- A figure shown without the mark that qualifies it.

## Approaches

**The front end.** The owner picked the first.

1. **Vite and TypeScript, chosen.** Single-file Vue components, type-checked and tested, only the parts of
   Codex that are used in the result, which goes into the bot's jar. The cost is npm packages to keep up
   to date and Node in CI and wherever the jar is built. The register's editor and the decisions are
   enough code to need types and tests.
2. **Vue and Codex as files, without a build.** Codex 2.9.0's `dist/codex.js` imports nothing but `vue`, so
   it would work with an import map. No npm, but no type checks, and templates compiled in the browser
   need `unsafe-eval` in a content security policy, which a hosted version should not allow.
3. **htmx with Codex's styles,** as the popular bot's page has. Set aside by the choice of Vue.

**What the page reads after a count.** The engine writes one more file, `report.json`, beside the others
(chosen), and the page shows that. The alternative, keeping the result in the server's memory, would lose
it at each restart and could not show a report that the command line counted. Reading the TSV files back
would lose the notes' and the marks' structure.

**Where the built page is kept.** It is built when the jar is (chosen), and not committed: a committed
bundle would be a large unreadable diff in every pull request. So `sbt test` needs no Node, and
`sbt botsMetricsCli/assembly` does.

## The parts

| part | what it is |
|---|---|
| `botsUi` (`bots/ui`, package `bots.ui`) | new: the local server taken out of `botsPopularUi`: `Server`, `Guard`, `Request`, `Response`, the opening of the browser |
| `botsMetrics` | the engine, changed as below |
| `botsMetricsUi` (`bots/metrics/ui`, package `bots.metrics.ui`) | new: the project's folder, the run in progress, the JSON API; on `botsMetrics` and `botsUi` |
| `bots/metrics/web` | new: the npm project, no sbt project; its built files are served by `botsMetricsUi` |
| `botsMetricsCli` | the command `metrics ui`, and the one jar as before |

None is published. The Scala is in direct style, like the other bots.

### The shared server

`Guard` reads every POST as a form today, and `Server` percent-encodes the body's bytes beyond ASCII before
that. Both change: the routes are given the body's bytes, the popular bot's routes do that encoding and read
their form themselves, and `PUT` is added. Everything else stays: `127.0.0.1` only, a port the
system picks, a random token in every address, the `Host` check, the 1 MB limit of a body, `no-store`,
`no-referrer`, a failure told as its class and code. The popular bot behaves as before, which its specs
hold.

### The engine

1. **Events instead of lines.** `Engine` tells typed `RunEvent`s: the files are being downloaded or read
   (file, size), an activity's lists are read, it is counted or failed (id, code), the report is being
   written, what was kept aside. `RunEvent.line` gives the text of today, so the command line prints what
   it does now. No event names an account.
2. **A check without a count.** `Engine.check(options)` reads every input as a run does and gives the
   problems (`ReadError`: file, line, column, message), asking no wiki and writing nothing. Each keeps its
   file's whole path, which a run cuts to the name, so that the page can tell the document's role.
3. **`report.json`.** Written in the same step as the report's other files, naming no account. It has a
   format version, the year, when it was counted and the oldest answer used; the activities with their
   figures, whether each figure is typed, the marks and the notes; with programmes given, the targets, the
   people in three figures, the programmes, the directions and the comparison of the rules; the activities that failed,
   have not begun or count in another year; and a fingerprint of what was counted from. A figure that is not known is `null`,
   never 0.
4. **The fingerprint** is a SHA-256 of each input file, and of the decisions as they are read rather than
   of their file, because a run writes `differences.tsv` again; beside them the time zone and the report's
   language as they are. It tells the page which of the files, the decisions and the settings have changed
   since the count.
5. **Reading the differences.** `Decisions` gets a reader of the whole table (the difference as well as
   the decision). Today it reads the decisions only.

## The project's folder

A project is a folder, and its files have the names the README uses:

| file | |
|---|---|
| `activities.tsv` | the register, required |
| `programmes.tsv`, `directions.tsv`, `targets.tsv` | for the report of the year |
| `rules.tsv`, `not-people.txt` | optional |
| files that the register's `accounts` rows name | beside the register |
| `project.json` | the page's settings: the time zone, the report's language and the addresses of the grant request and of each year's published report |
| `report-{year}/` | the report, as the command line writes it |

`metrics ui` takes the current folder, or `metrics ui {folder}`. A folder without `project.json` is opened
with UTC and English, and the file is written when a setting is first changed. A person's contact and
any bot password still come from the environment only, never from this file. Without
`MEDIAWIKI4S_USER_AGENT` the page's requests name the project's page as the contact, as the popular bot's
desktop app does (amended 2026-12-25, and 2026-12-26: so do the command line's). With one that holds no contact the
page opens and checks files, and says how to set it where the count would start.

A run takes the decisions from `report-{year}/local/differences.tsv` when it is there. If a run was stopped
while writing and left the decisions only in a `differences-before-…` file, the page says so and offers to
use that file, as the engine's refusal does on the command line.

## The API

JSON under the token's address. The page never sends a path: it names a document by its role (`register`,
`programmes`, `rules`, …), and an accounts file by the name the register gives it. The
register may name any path today, so the page has a rule of its own: it opens and writes an accounts file
only inside the project's folder, links followed. One elsewhere is counted as before, but the page says that
it does not open it. The engine and the command line do not change.

| request | |
|---|---|
| `GET api/project` | the settings, which files are there, the years of the register, the reports there are, whether a count can start |
| `PUT api/project/settings` | the time zone, the language, the links |
| `GET api/documents/{role}` | a table's columns and its rows with their line numbers |
| `GET api/names/{file}` | an accounts file or `not-people.txt`; **names accounts** |
| `POST api/check` | the problems for a year |
| `POST api/runs` | starts a count: the year, whether to use saved answers, however old, whether to use the history files; 409 while one runs |
| `GET api/runs/current` | the count's state, asked once a second while it runs |
| `POST api/runs/current/stop` | stops it |
| `POST api/runs/current/skip`, `…/later`, `…/continue` | leaves the activity that the body names out of the count, puts it off, or takes it up again, and gives the count's state; 409, and nothing changed, when its lists are read, it is counted, or no count runs |
| `POST api/runs/current/finish` | skips every activity whose lists are not read or that is not counted, so that the count goes on to its report; 409 when there is none |
| `GET api/runs/current/live` | the report of what the running count has so far, with its number, which `GET api/runs/current` tells too (`live`, and `liveFailed` when it could not be made the last time); 404 when there is none |
| `GET api/runs/current/people/{activity}` | who the running count has counted so far for an activity, from memory; 404 when it has not counted it or no count runs; **names accounts** |
| `GET api/runs/current/report` | the partial report that waits to be saved, and how many activities the year's own has; 404 when none waits |
| `POST api/runs/current/report/save` | writes it over the year's; 404 when none waits, 409 while a count runs, 422 when it cannot be written, and then it still waits |
| `GET api/reports/{year}` | `report.json`; `changed`, the inputs and settings that are not as they were counted; `files`, the names that can be fetched now; `newer`, the report's files changed after `report.json`, `people.tsv` among them; `certain`, the targets reached whatever is still counted |
| `GET api/reports/{year}/files/{name}` | `report.wiki`, `totals.tsv`, `activity-figures.tsv`, `retention.tsv` or `notes.txt`, when `files` has it; the first two only for a report of the year as a whole |
| `GET api/reports/{year}/people/{activity}` | who an activity counted, and as what, from the saved report's `local/people.tsv`; **names accounts** |
| `GET api/reports/{year}/decisions` | the differences and decisions, a card for each activity, rule and account, with the activity's programme and, for `named`, the lists of the register that name its editors; `version`, the SHA-256 of the file read; `problems` and no cards when the file cannot be read or is a link; 404 without the report's folder; **names accounts** |
| `GET api/reports/{year}/undecided` | how many decisions wait, as the answer above tells it, and nothing else; `null` without a report or a table that can be read |
| `PUT api/reports/{year}/decisions` | saves one card's decision on the `version` read and gives them all; 409 while a count runs, 412 for another version, 404 for no report, table or card, 422 for a verdict on `named`, a file that cannot be read, one that cannot be written and one that would not read back as the same; **names accounts** |
| `POST api/reports/{year}/decisions/restore` | puts back a copy of the last `differences-before-…` and gives the decisions; 409 while a count runs or when there is a `differences.tsv`, 404 when none was kept aside, 422 when it cannot be written; **names accounts** |

Every changing request needs `Content-Type: application/json`, so that no form of another site can send
one. Account names are only in the answers marked so, which a hosted version can close; a refusal names none.

The types are written in both languages. A Scala spec writes a sample of every answer from made-up data
and compares it with the committed one; the web project's tests read the same samples through its types.
So a change on one side fails a test on the other.

## The screens

One page with three tabs, later four. The interface is in English and Ukrainian from the start, its texts
in MediaWiki's JSON format (`en.json`, `uk.json`, `qqq.json`) read with Wikimedia's `banana-i18n`. The chosen
language is kept in a cookie, which the ports of 127.0.0.1 share, since the bot takes a new port at each start. The
problems and the notes come from the engine and are in English at first (see "Known limits").

### 1. Check and count

```
┌ Example affiliate 2025 ───────── [Check and count] [Results] [Decisions (12)] ┐
│ Year [2025 ▾]   Files: register ✓  programmes ✓  directions ✓  targets –      │
│                                                                               │
│ ✗ 2 problems in activities.tsv                              [Check again]     │
│  line  activity   start        wiki            source                         │
│    7   marathon   2025-01-35   en.wikipedia    template                       │
│                   └ not a date                                                │
│   12   training   2025-04-12                   typd                           │
│                                                └ not a source                 │
│                                                                               │
│ [ ] Use saved answers, however old   [✓] Use the edit history files   [Count 2025] │
├───────────────────────────────────────────────────────────────────────────────┤
│ Counting, 3 min   downloading the history of en.wikipedia, 240 MB     [Stop]  │
│  photos ✓   marathon ✓   proofreading …   training waiting                    │
└───────────────────────────────────────────────────────────────────────────────┘
```

- Opening the page, choosing a year and returning to its browser tab check the files again, so a person
  can correct a row in the spreadsheet, save and look back.
- Problems are grouped by file, and only the rows at fault are shown, with a way to see the whole table. A
  problem of a whole file (a missing column) stands above it. An accounts file that cannot be read is a
  problem of the register's row that names it, as now.
- `Count` is off while there are problems, and says why.
- "Use saved answers, however old" is the command line's `--keep`: answers of any age are used. Without it those of up to a
  day are, as now, and the page says so. It is on for a recount from the decisions, which change nothing on
  the wikis, and off for every other count. The results say how old the oldest answer is and, after a count
  with saved answers older than a day, that the last count before publishing is better made without them.
- One count at a time. It goes on when the tab is closed, and the page finds it again. `Stop` interrupts it
  and leaves the last report as it was. Once the report is being written it can no longer be stopped.
- An activity that failed says why, and the results open all the same, marked incomplete.
- An activity whose lists are not read yet can be skipped or put off, and a count finished with what is counted
  (see "Skipping, putting off and finishing").

### 2. Results

```
│ ⚠ The register has changed since this count.                       [Recount]  │
│ Counted on day 359 of 365. The targets are for the whole year.                │
│ 2 activities were not counted. Show in the table                              │
│                                                                               │
│ Everything | People | Pages and files | Other rules (3) | How it is counted | Files
│ [Open all] [Close all]  ☐ Only what is behind its target                      │
│ Direction, programme, activity   Participants   Editors   New editors         │
│ Whole year                       1 042          310       at least 187        │
│                                  / 1 000 ⓘ                / 200 ⓘ             │
│                                  104%                                         │
│ ▾ Content                        640            201       90                  │
│     Contests                                                                  │
│   ▾ Marathons                    120            42        17                  │
│     ▸ Example marathon           120            42        17                  │
│ ▸ Education                      402            109       97                  │
```

The owner, on 26 December 2026, of a year with some ninety activities, some forty programmes and a few directions: the
same names stood in four tables one under another, so the figures are one grouped table, and what else there is stands
in tabs.

- The figures are a tree that is a table: the whole year, then direction, programme and activity, and what an
  activity opens to: its notes, what was typed and, only when asked for, its people with what each counts as. A
  section is a heading between the programmes of an open direction. The directions are closed at first; what a person
  opened stays while the screen lives, also over a new live report.
- A second set of tabs shows one thing at a time. "Everything" has all columns under the headings "People" and "Pages
  and files", and "Other measures" for the register's own; it alone scrolls sideways, by itself, with the names and
  the headings in sight. "People" and "Pages and files" are the same tree with a half of the columns. "Other rules"
  has the comparisons whose figures differ and tells how many do not. "How it is counted" has the year's people in
  three figures, the notes on the totals, what the report was made of and, folded, the activities of other years
  (`elsewhere`), those whose editors could not be followed (`notFollowed`), the coefficients and the rules used, with
  each setting in words and who set it. "Files" has the files and the copying. A tab with nothing to show is not
  there, and the open one is in the address (`#results/pages`).
- A cell has the figure and, where there is a target, the target, the percentage and "Target reached", with the marks
  under it; the way it was counted, the exact count, how many of it count under another programme and what the
  totals have of it are in what its button opens. The page sums nothing. Of a direction there are no pages and files,
  which a line under the table says once. An empty cell means that nothing is asked, "not known" that something was.
  A programme without activities or figures is in "N programmes without figures", at the end of its direction.
  In a narrow window each row is a card, its figures one in a line.
- The day of the year, and another year's targets, are told once above the tabs. "Only what is behind its target"
  leaves the rows with a target not reached, or that may turn out not to be, all open. It goes by the columns of the
  tab: where these have no such target, the page says so of this tab and names another that has one.
- A line below the table says how its people were counted: by the exact count, by the affiliate's method, an estimate,
  or, for what no coefficient changes in a programme, as a plain sum. Which figures of the programmes are estimates is
  told by the server (`ReportView.estimated`), as is what a report lacks (`ReportView.lacks`).
- The activities not counted are told by their number above the tabs, with a link to their places in the tree, where
  each has its reason. For a failure the engine tells its kind, a wiki or something else, which the page puts into
  words, with the failure's name in brackets. A finished report does not tell their programme, so there they are a
  group of their own.
- Each mark is a word beside its figure, never colour alone, with its meaning in a popover. An unknown
  figure reads "not known".
- Whether a report is complete is told by the engine, in `report.json` (`completeness`), never judged by the
  page. `count-again`, exactly when the run's outcome is incomplete: a warning not to publish it, with
  *Recount*, and a word beside the copy button. `gaps`, when figures are marked incomplete though nothing
  failed, as when a contest's page does not tell its objects: a calm notice without a button, since a new
  count may not fill them, and a short word beside the copy button. When the history files were off for
  that count, the notice adds that a count with them may fill some. The engine tells also whether kept
  answers were over a day old at the count (`oldAnswers`), which brings the advice to count without them.
- Files of the report changed after `report.json` are named above the figures (`newer`), without claiming
  that they are wrong.
- *Recount* checks the files first and leads to the first screen when they have problems. It uses no kept
  answers, and the history files when the report was allowed them (`historyAllowed`). The old report stays
  in sight while it runs, and what the bot said in it stands above the new one. One notice at most has the
  button.
- Without programmes and directions there is no year: the activities are shown, with a line saying which
  files are missing.
- A report without a `report.json` of its year that can be read, such as one of an earlier version, is offered
  to be counted again. Its files can still be downloaded, but there is no copy button.

- The screen opens on the year of the count that runs or whose report is held, else on the newest year that has a
  report, else on the newest. The first screen opens on the newest without a report. A year that a person picks is that
  of both, and the link *See the results* picks that of its count.

### While a count runs, and groups of activities

Decided by the owner on 2026-12-25, after trying the page.

- Activities are shown under the sections of the affiliate's own report, two levels at most: the direction, then the
  programme's `section`, an optional column of `programmes.tsv`, or without one the programme. A group has no sum, since
  people overlap, only the number of its activities.
- An activity says what was found for it, then what of it is being counted and how far, then its figures, which are the
  report's own. Figures of a count that ended without a report stay, marked as not saved. A big one shows its steps.
- The whole count shows its step, a percentage that never goes back, the time so far and, once something supports it,
  about how long is left. A measured part is told as measured, an estimate as an estimate.
- In plain words: no megabytes, file names or words of the engine; those are behind "Details".

How it is told: the engine tells the stages of a run, how far each is and the steps of each activity as `RunEvent`s
without a line, so the command line prints what it did. `RunProgress` of the server makes `RunView.progress` of them:
the stage with what is done of it, `percent`, and `secondsLeft`, `null` while nothing supports it. The stages weigh
what they took in the last whole count of the project and year (`RunTimes`, seconds by the ids of stages, of
activities and of the wikis of each pass over the edit history, and the sizes of the activities, in the cache folder;
never an input of the report; a file of an earlier form is ignored), else fixed parts.

**Group by group** (26 December 2026; before, every activity waited for the slowest list and then for the pass over
all files). Reading the lists, reading the edit history and counting are one stage, "reading and counting the
activities", told as *N of M done*. M is the activities of the year, each once, those skipped among them; N those that
are counted or failed. How many were skipped is told apart, as beside the groups, and one that is counted for its
cohort alone is in none of these numbers:

- What is only typed is counted as the run begins, before the edit history files are chosen or downloaded.
- The activities that share a wiki are a group, over those of the year and of the cohorts. The groups go on at once.
  Each reads its lists one after another, makes one pass over the files of its own wikis, with the windows of the
  cohorts there, and counts. What needs no files is counted beside that pass, and earlier while only lists are left
  that a person put off. The question about a wiki's edits is
  the one it was before, so the edits kept from an earlier count are found again.
- One pass is made at a time, in the order in which the groups come to it.
- Files that cannot be read, a stop or an interrupt end all groups at once. The report does not depend on the order in
  which the groups end.
- An activity's row says what it is at: *reading its lists*; *waiting for the edit history of uk.wikipedia*, with the
  part that is read once the pass is made; or *counting*. "Details" tells of the pass too.

The percentage and the time left come from one reckoning: the percentage is the time gone of the time gone and left
(since 26 December 2026; as a share of the work it said 93 % for the whole of a count whose answers were saved, as the
contest that had taken most of the last count was read in moments, and the passes were still to come). The time left is
that of the longest way: what each group has left, with the passes in one queue. Each group goes by its own pace, or
while it has none by that of all, and a pass by that of the passes. What an earlier count picked of the files is no
pass and no pace: once the lists of a group are read, the bot looks whether the picks are there (`PassKept`), and
until then the pass is in the time left. Time in which the count waited for a person is not counted as gone.

While no time is told, or only the least, the percentage goes by what is to be expected (`RunReckoning.expected`): what
has no pace takes as long as in the last count, or as it usually does, and what was begun lasts at least as long again
as it did so far. An activity whose size nobody knows yet is taken to need ten minutes, rather too many, or, while it
waits and three such are done, as long as those took on average, while the others weigh what is known of them: the
percentage never falls, so an early one that is too high would stand for long beside a time that contradicts it. For
the same reason the time told by the last count's times is "at least" as long, and the percentage goes by what is to be
expected, while that is more and the way that ends last has shown no pace of its own: the last times may be much too
short. A pass weighs the bytes that it is to read: of a year's file the share of the year up to the end of the last
period asked, as the read ends there (`HistorySource.bytes`); a file of all time counts whole, as nobody knows where
that end is in it. The percentage is that of the last event, the time left that of the moment of asking.

The work of an activity is its size: the people, articles and files of its lists together, and ten for each account
that is asked for its edits with a hashtag. The sizes of all categories are asked before the first stage that goes by
activities (`SizesKnown`; `categoryinfo`, one question for each wiki and 50 categories, in place of the one for each
category that was asked before), so a large contest that comes last in its group is known from the start. A failure of
that question changes nothing but what is shown, and the count does not wait for it: each wiki is asked on a thread of
its own, the activities begin once all have answered or after three seconds (`Engine.SizesPatience`), what comes later
is told when it comes and counts for the activities that begin after it, and the questions end with the count, a
stopped one too. A size that is known of some rows only (a category of those who signed up beside a hashtag) is told as
the least that the lists can have (`SizesInPart`): it may raise what the activity had in the last count, never lower
it, and an activity without such a time is still taken as one of unknown size, but never as less than that least takes.
The last count only gives the scale: an activity takes as long as it did, and what it has more, or all of a new one, as
long as so many things took on average; the counting is as long as its longest way when that is more than it took.
While the size of no activity is known, each weighs as much as another. The time left is then from this run's own pace;
in a first count once a tenth of the activities, three at least, are counted, each being counted has a pace of its own
or is at most twenty times what is counted by then, once sizes are known none that still waits is without one, and no
pass is to come while none has told how fast the files are read, and the group with the most to ask has a pace of its
own (how fast short lists come tells nothing of the files of a contest; after a last count the time is then told as the
least). Lists that were read tell nothing either of the step after them. Those that are only typed do not count for
that. Otherwise, and whenever it takes longer than all the rest, the longest list that is being read gives the least
that it can be (`atLeast`), told as "at least about 40 minutes left"; a list tells its own time once a twentieth and a
minute of it are done. The times of a run are kept only when nothing failed, no edits picked by an earlier run were
used and at least half of the answers, by their size, were asked anew (`AnswersUsed`); an activity or a pass that takes
longer than in the last run, without a pace of its own, leaves no time told once it holds up the end. What failed is
neither work done nor work to do, and the time it took is left out of its group's. An activity that needs no edit
history, such as a contest on Commons alone, has its lists as a part of its counting. A step of several rows, or wikis,
is done after the last; while the size of some row is not known it tells the row ("category 3 of 30"). The files of
edit history are downloaded before the lists are read, so that a run that cannot have them ends at once, and read after
them. Of a folder of dumps (`MEDIAWIKI4S_DUMPS`, or Toolforge's own) nothing is downloaded: such a run has no download
stage, and the messages say where the files are; that they are the site's is told under "Details" alone. Telling how far a file is read costs nothing that can be measured (2026-12-26, Java 21, two reads each, another
build beside them): a file of 240 MB took 153 and 155 s before and 152 and 132 s after, one of 13 MB 7.9 and 8.6 s
before and 8.1 and 7.7 s after.

**With the wikis' replicas** ([their design](2026-12-26-metrics-replicas-design.md)), which the count reads when the
environment of the bot says how to reach them, the messages say so. A question to a replica tells its things at once,
when it is answered: it takes seconds, and minutes for the edits with a hashtag, of which nothing is told before all
are found. What the wiki is asked in the replica's place it tells itself. Such a count goes by the times of the last one that read the replicas, and
without one by its own pace, since the wikis' API takes far longer for the same lists. A skip, *Later* or *Stop* ends a
question to a replica as it ends a request, and says nothing of the replica. One that cannot be read ends the count as
`no-replicas`, whatever a person skipped or put off, and nothing is saved.

Added by the owner on 26 December 2026:

- One activity can be skipped, or put off until the others are done, and taken up again. A report without the skipped
  ones is marked incomplete. How it works is below.
- Results can be opened at any moment of a count and show what is there so far, with the targets from the start. Nothing
  is saved by it, and a partial report never replaces a fuller one unless a person says so.
- Targets are of a year, which `targets.tsv` must name. Those of another year are used only when chosen, and are marked.
- The figures, with their targets, are shown as a tree: the whole year, then direction, section and programme. A programme's target is compared
  with all who took part in it, those counted in a larger activity of another programme too, with a note; the
  year's totals do not change.
- Each measure has a hint: what it counts, and what the grant calls it, with links to the grant request and the
  year's report, set in the project's settings.
- The page is light, dark or as the system is, in Codex's own colours.
- Each kind of kept answer has its own version, so that a change of one asks the wikis only for that kind.

#### The report of a running count

- *Results* shows it from the first moment of a count: "Counting: 41 of 58 activities so far", then the same report,
  made by the same code as the finished one. A saved report can be shown in its place by a button. Nothing is
  written, and no decision is made on it.
- The engine tells its `RunControl` what is counted (`CountSoFar`) as the run begins and each time an activity of the year
  is counted or fails. The report is made of it on one thread of its own (`LiveCount`), never at a poll nor on a
  counting thread; of what is added meanwhile only the last state is made next. For 60 activities with 10,000 people it
  takes about 0.2 s, the first time 0.4 s (2026-12-26, Java 21). A failure is told in one line and the last good one
  stays. With the end of the count, or once it is stopped, it is gone.
- The page asks for it only when its number changed, and only while *Results* is open on that year. What was opened, and
  the focus, stay.
- Above it stands in short how far the count is: the time, the bar, the step and *Stop*, with a link to the activities
  and what can be done with them on the first screen. How far each activity is, the report itself says.
- What is not counted yet has the failure `waiting`, which the page tells as "waiting", or as what is read of it and what
  was found, never as 0 and never as failed. Who edited later, and some notes, come with the end of the count, which
  the page says.
- Whether a figure waits is decided by the engine for the figure's own scope, the year or the programme: it has the mark
  `waiting` beside `incomplete` when an activity still to be counted may give that measure, or when nothing
  is missing but such activities. Without it, what is missing failed, was skipped or is not known, and the page calls it
  neither waiting nor not counted yet.
- "At least" and "at most" stand beside a figure of a live or partial report only when what is missing cannot make them
  untrue (`Bounds`): "at most" when nothing of the scope is missing, "at least" when no part is counted before its whole.
- The targets are there before anything is counted, with "waiting" in place of the figures, then "55% so far". A target is
  "reached" only when counting more cannot change that (`Reached`): the new editors, organisers, partnerships, files and
  pages created only grow, while pages improved, returning editors and objects may fall, and any figure may while a part
  is counted and its whole is not. Of a target that is met but not yet certain, the figure's *i* says that the number may
  still fall. A partial report says both too; a finished one is as it was. "Only what is behind its
  target" shows such a target too, and is not offered while the count runs.
- The people of a counted activity can be listed, from memory, and those of the saved report from its file: two requests,
  so that neither stands in the way of the other.

#### Skipping, putting off and finishing

- *Skip* leaves an activity out of this count, *Later* puts it off, *Continue* puts it first in the queue of its
  wiki, *Finish with what is counted* skips all that is left, also when that is only who edited later. *Skip*
  asks first whatever the activity is at, and *Stop* once something is counted. They hold until the lists of the
  activity are read or, for one read from the wikis alone, until it is counted. The pass over the edit history
  is one for its group and is not cut; an activity that was put off holds up its own group alone. The lists of
  an activity that was being read are begun again from the saved answers of the wikis, and only what is missing
  or too old is asked. So *Later* asks no question before; *Skip* does, since the report will lack the activity.
- When no group can go on before an activity that was put off, the count waits for the person and says so. That may be
  before the edit history of its wiki is read, though others of its group are still to come after it.
- The engine has one `RunControl` for a run, which only the page gives it: the command line counts as before. Each
  activity is then read on a thread of its own, and only that one is interrupted. Each event of an activity goes
  through the control under one lock, so an activity is either counted or skipped, whichever came first, and the
  answer to the request says which. The bot's lines for the terminal are printed outside that lock, in their order.
- The control goes by the unit of work (`RunUnit`), not by the activity's id: under the rule `year = days` one activity
  may be counted for its year and once more, whole, for its cohort. What a person says of it is for both. Once its
  year's count can no longer be skipped neither can the cohort's, but by *Finish with what is counted*.
- A skipped activity goes the way of one that failed, with a kind of its own (`skipped`): the report names it, each
  total that it belongs to is marked incomplete, and `completeness` is `count-again`. The parts of a skipped whole
  count for themselves, as when the whole fails.
- A partial report is written when the year has none. Otherwise the server holds it in memory, and the year's report
  stays as it is until a person presses *Save this report* and confirms, having been told which of the two has more
  activities. It is lost when the bot ends or another count begins, and the page asks before that. Until it is saved
  the page gives no files of it, no wikitext to copy and no names.
- A report that lacks only later edits, as a cohort alone was skipped, says so rather than that activities were
  skipped.
- *Count the missing* counts the whole year with the saved answers, so the wikis are asked mostly for what is missing.
- When nothing was counted there is no report, and the last one stays.
- Skipped activities are neither done nor failed in the progress. Once one is put off no time left is told for
  that step, and the times of a count in which one was skipped or put off are not kept.

### 3. Decisions

```
│ 9 questions wait for your decision.                                               │
│ The figures were counted with other decisions than these.            [Recount]    │
│ Activity [All ▾]   Question [All ▾]   Show [What waits for you ▾]                 │
│ ⌃ Training                                              to decide: 1 of 2         │
│   ⌃ Example marathon                                    to decide: 1 of 2         │
│     ExampleUser   Who is a new editor   contributions                             │
│     The ways of telling who is new disagree on this account. It is new if …       │
│     First registered on a wiki of the activity: January 26, 2025.                 │
│     [ Count as new | Do not count as new ]  Reason [ first edits in the contest ] [Clear] │
│ ⌄ Names on your lists to look at (1)                                              │
│ ⌄ Decisions without a question now (2)                                            │
```

- One card for each account, activity and rule, with every compared value on it, since a decision holds for
  all of them.
- Each choice is saved as it is made, and a reason when its field is left. A reason alone is a note, as in
  the file.
- The page sends the fingerprint of the file it read. If a spreadsheet has saved the file since, nothing is
  written: the page says so, loads the file again and keeps what was typed so that it can be sent again.
- Saving replaces the file whole or not at all, and keeps its "incomplete" line. As with a recount,
  comments and extra columns in this one file are not kept, which the page says when the file has any.
- Nothing can be decided while a count runs.
- A decision that no longer meets a difference is listed apart, and can be cleared. It still applies to each count, which
  the page says.
- The rule `named` (the third pull request of the history files) lists named editors without an edit, or with deleted ones only, and
  the engine takes no verdict on them. Such a card says to take the name off the list, and which list. It has
  a reason and no choice, and is not among the undecided.
- The rule `tagged` is compared without a row in `rules.tsv` for an activity that asks for the sources of its edits with
  a hashtag, so its cards come unasked; the pages edited stand on the card.
- When no compared value is set there are no differences of that kind: the page says what a compared value is and how to
  set one in `rules.tsv`.

- The cards stand under their activities, and these under the directions and programmes, as on the other
  screens. With more than 20 cards the activities are closed at first, and an open one shows 50 cards at a time.
- A card says why the person is asked in a sentence; the values as `rules.tsv` has them are under its details.
- What waits for a decision is shown first. One just decided stays in sight until other cards are chosen.
- The number of undecided is in the tab's name, for the year on which the results and the decisions open. It comes from
  a request that names nobody; the names are asked for only when the tab is opened.
- What the bot found is told in the page's language. The values of a rule each say what they give, and no more: that an
  account is not taken for new may also mean that it is not known.
- "The ways of counting agree on everybody" is said only of a count that compared them by the rules as they are now;
  else the year is to be counted first.
- A save that was refused is told on every tab, with its year, and no count starts before a person has seen it.
  On the screen the refused cards stand in one message above the filters, whatever is chosen, until each is saved or dropped.
- *Recount* uses the saved answers, waits for a save that is under way, and is off while something was refused.
- Every start of a count, on each screen, saves what was said, checks the files, saves what was said meanwhile and locks
  the cards until the start is answered. When another year is chosen before that, nothing is started.

### 4. Editing the register

A table of activities, each opening to its sources, with a form for one activity: Codex date, select and
text fields, and for each kind of source the bot then has only the cells it uses. What the page writes is
checked by the engine as soon as it is saved, and the problems are shown at their fields. A draft with
problems can be saved, since a register is often filled in over months.

- Comments, the order of rows and columns, and columns of the person's own are kept: only the rows that
  were changed are written anew. A spec holds that a file opened and saved unchanged is the same bytes.
- The same guard against a spreadsheet's save as for the decisions.
- An accounts file can be made and edited as a list of names.
- The programmes, directions, targets and rules have a screen of their own, the fifth.

### 5. Rules, programmes, directions and targets

Decided by the owner on 2026-12-25, after trying the page: every file of the project can be edited on it.

```
│ Rules                                                                         │
│  An activity across the new year counts                                       │
│   (•) in the year of its last day   ( ) in the year of its first day          │
│   ( ) in each year, only its days there                                       │
│   In 2026–2027 this is about: Example school contest                          │
│   Exceptions: Example marathon: only its days there         [Edit] [Remove]   │
│   [Add an exception for a programme or an activity]                           │
│  Who is new        registered at most [ 0 ] days before the activity          │
│   Compare with     registered at most [ 2 ] days before the activity  [Clear] │
│                                                                               │
│ Programmes    Directions    Targets                                           │
```

- **Rules are choices, not rows.** Each rule of `rules.tsv` has a question in plain words, its values as choices with the
  number they take, what it is when nothing is set, exceptions for a programme or an activity, and, where the rule
  takes one, a value to compare with. `year` names the activities of the register that cross a new year.
- **Programmes, directions and targets are small tables** edited in place, with the cells that name another table's row
  (a programme's direction, a target's programme and metric) as choices from it.
- They are saved as the register is: only the changed rows are written anew, comments, order and a person's own columns
  stay, a spreadsheet's save is never overwritten, and the engine checks as soon as it is saved, with each problem at its
  field. A missing file is made with its header.
- A programme or direction that is still named elsewhere can be removed only after the page says where.
- After a save the results say, as today, that the settings have changed since the count.

## After the eight pull requests: a desktop app

Decided by the owner on 2026-12-25: once the page is complete, the metrics bot gets a desktop app as the popular
bot has (`apps/popular-desktop`, [its design](2026-12-22-popular-desktop-design.md)), so that a person installs it
like any other program and needs no Java and no terminal. A window shows the page of `metrics ui --no-browser`; the
bot is a native executable beside it; nothing of the bot is written again in the app. It gets a short design and a
plan of its own then, which settle:

- **The native executable, tried first,** since it may not work out: whether the metrics bot compiles with GraalVM's
  `native-image`, and whether a count over a large wiki's edit history files takes about the time and memory that it
  takes on Java. If it does not, an installer that brings a Java runtime with the jar is the other way.
- **The folder.** The popular bot's app starts in the person's Documents folder; this one lets the person choose the
  project's folder, remembers it and opens another.
- **What the two apps share:** the window, starting and ending the bot, the workflow's jobs and the check of the
  installed app. No second copy of these.
- **The contact** is the project's page, as for the page in a browser.
- **Signing the installers:** without certificates Windows and macOS warn whoever installs them.

## In view of hosting

What is made separate now, because each is needed for the local page or its tests anyway:

- `ProjectFolder`: the one class that knows where a project's files are. It reads and writes documents by role
  and reports by year. The engine takes paths, so an interface over it would have a single
  implementation now; a hosted version takes the interface from this class.
- The run in progress is a value of one `Workspace`, never global, given a function that runs the engine.
- The access check stands before the routes, which know nothing of the token.
- The page uses relative addresses and no inline script, under the policy `default-src 'self'` (with the
  images and styles that Codex needs), so it can be served from another host.

What a hosted tool would still have to settle, in a design of its own: logins, who may see account names
and for how long they are kept, the engine's own paths (its report folder, its cache and
the accounts files a register names), where the history
files (hundreds of MB a wiki) are kept, how many counts run at once, and whose contact the requests carry.

## The web project

- Vue 3.5, `@wikimedia/codex` and `codex-icons` 2.9, Vite 8, TypeScript, `vue-tsc`, Vitest with
  `@vue/test-utils`. No router and no state library: the tab is in the address's hash, and the state is a
  few composables.
- Exact versions, a committed `package-lock.json`, `npm ci --ignore-scripts`. Node 26 is pinned in
  one file that CI reads: Codex 2.9.0 declares Node 26.12.1 or newer, and Vite 8 and Vitest 5 take it.
- Styles of its own are for layout only and use Codex's tokens.
- The licences of the bundled packages (Codex is GPL-2.0-or-later, Vue, the icons and banana-i18n are MIT)
  are written into the jar.
- `sbt` builds it only for the jar and for running the bot from sbt, and names Node when it is missing. In
  development Vite serves the page and passes the API's requests on to a running `metrics ui`.
- CI's build job gets Node, the web project's type check, tests and build, and a check that the jar's page
  and its script are served.

## Testing

- The engine: the lines of a run are the same as before; `check` asks no wiki; `report.json` agrees with
  `report.wiki` and `totals.tsv` on made-up years, has every mark, and names none of the made-up accounts.
- The API: each route through handlers without a socket, over a temporary folder and `FakeReads`; an unknown
  role or accounts file refused; a stop before and during the writing; a file changed under the page.
- The page: each screen's states from the samples (no files, problems, counting, failed, incomplete, not
  known, no differences, a changed file), by role and label, so that a missing label fails.
- By hand before each pull request: the page in a browser, by keyboard alone, in both languages and at a
  narrow width, on a made-up project.

## The order of work

Each is a pull request that can be merged by itself, on the owner's approval.

1. The shared server, with the popular bot unchanged.
2. The engine's events, check, `report.json` and reader of differences.
3. The web project, `metrics ui`, check and count.
4. Results.
5. The API of the decisions, groups, progress, targets by year, hints, results during a count, a dark theme.
6. The screen for decisions.
7. Editing the register.
8. Editing the rules, programmes, directions and targets.

The bot's README, `CLAUDE.md` and the metrics design's non-goal are changed with the pull request that makes
each of them untrue.

## Known limits

- The problems and the notes are in English whatever the page's language, because the engine writes them as
  English text. Giving each a key is work across the whole engine and would be a project of its own.
- Java 21 and a terminal are still needed to start it.
- The page does not hold the folder against other programs: a save is refused when a file changed, but two
  saves at the same instant are not told apart.
- The page was tried in Chromium alone: not in Safari or Firefox, and with no screen reader.
- The percentage and the time left are estimates. A held report is lost when the bot ends or another count begins.
- `Handlers` has two tables of routes: that by which it answers, and that by which a request with another method is
  told which ones the address has.
- Whether a figure is behind its target, whether that is not known and whether it may still fall is compared by the page
  (`isBehind`, `isUnsure` and `mayStillFall` of `targetRows.ts`). The figures, marks and `certain` it goes by are the
  engine's, but the comparison may drift from `Reached`. To be moved into Scala.
- Whether a count can be finished early is decided by the page (`isOpen`, and `leftOut`, `leavesLater` and `canFinish`
  of `RunProgress.vue`) by a rule that `RunControl` has too. Follow-up: `RunView` tells how many units `finish` would
  leave out.
- A saved report does not tell the programme of an activity that was not counted or that counts in another year, so on
  the page these stand in a group of their own. To be added to `report.json`, optional, since the reports of today lack
  it.
- The people of an activity whose id is exactly `.` or `..` cannot be listed on the page, since a browser
  resolves such a part of an address; `local/people.tsv` has them.

## Calls made here, for the owner to check

- A project is a folder with fixed file names, and `project.json` holds its settings.
- `report.json` is written by every run, the command line's too.
- The page is in English and Ukrainian; the engine's texts stay in English.
- The local server is moved out of the popular bot into a project both use.
- The built page is not committed, so building the jar needs Node.
- A running count can be stopped.
- A partial report is held in memory alone, never in a file, until it is saved.
- The people of an activity can be listed in the results, by a request of its own.
- The people of the running count have a request of their own beside it.
- Each screen opens on a year of its own until a person picks one.
- The page opens accounts files only inside the project's folder.
- A recount from the decisions uses kept answers of any age; every other count does not.

## Left to the builder

- The names of components, composables and events, and the exact JSON.
- How sbt calls npm, and how the licences are collected.
- The wording of the page's texts, checked by a reader of each language.
