# The metrics bot: an affiliate's yearly report, counted

Date: 2026-12-24. Status: the owner chose the approach (a new layer here) and, on 2026-12-25,
that contest objects are read from the page that wlx publishes, not from its cache files, which other operators
do not have. Step 1 is built.

## Intent

A Wikimedia affiliate reports each year how many people took part in its programmes, how many edited,
how many were new, and what they made. Much of that is counted by hand or estimated. The bot counts it
from the wikis, once per person and page, from one table of the year's activities that staff keep.

The bot is first used on three years of one affiliate:

- **A year already reported** is the check: the bot must reproduce the published numbers or explain
  them.
- **The year to be reported next** is the first real use.
- **The year after it** has its targets set beforehand: the same count, run during the year, shows
  progress while there is time to act.

Every grantee of the General Support Fund fills in the same metrics, so nothing about one affiliate is
in the code: programmes, activities, targets and coefficients are input files.

## What such numbers are today

An affiliate's figures usually come from a spreadsheet with one row per programme, the programmes in a
few directions:

- **Overlap is estimated.** Inside a programme of many small campaigns the editors are summed and
  multiplied by a coefficient; the new editors are then taken off to leave the returning ones. Per
  direction, people, organisers and partnerships are each multiplied by a coefficient and rounded.
  Between directions nothing is taken off.
- **Some counts are assumed**, such as the share of a course's participants who edited.
- "Returning" editors are all editors less the new ones. It is not retention.
- Targets are set from such results, so they carry the estimates.

A trial recount of 2025's public contests from public data (2026-12-24) came close to what their
organisers published:

| 2025 | published | recounted |
|---|---|---|
| Wikimarathon: articles / people / new | 905 / 309 / 52 | 896 / 308 / 50–52 |
| Wiki Loves Monuments Ukraine: people / new | 264 / 109 | 271 uploaders, 264 authors / 109 |
| Wiki Loves Earth Ukraine: people / new | 124 / 51 | 127 / 51 |
| Wiki Loves Earth International: people / new / files | 5,251 / 3,940 / 79,204 | 5,272 / 4,003 / 77,784 |

The later run of the bot traced most of the differences account by account, and says which are not
explained (`bots/metrics/README.md`, "Checked against 2025").

## Goals

- One **register** of the year's activities, a table edited in a spreadsheet, from which a run counts
  every activity, every programme and the year.
- For each: participants, editors, new and returning editors, pages created and improved per project,
  files. For the year, each account and each page once.
- The exact count beside the affiliate's own method, so that a stricter count is not read as a fall.
- **Retention** of named cohorts in fixed windows, 1, 3, 6 and 12 months after an activity.
- Progress against yearly targets.
- **The debatable rules are the affiliate's settings**, and what another setting would change is shown,
  down to the account, so that a person can act on it.
- Every number carries its rule and the date it was counted.

## Non-goals

- **Private registration forms**: the owner will take them up later. The register already takes a local
  file of accounts and typed numbers, so nothing here has to change for them.
- **Contribution per participant and contest points.** The next design: scalawiki's `ArticleStatBot`
  (the text of each person still in the article) moved here.
- **Porting wlx.** It moves by its own design. This bot reads a page that it publishes.
- Counting partnerships, organisers, course completion, satisfaction, volunteer hours or social media:
  they are typed in. So, at first, are Wikisource pages and Wikidata items.
- Writing to a wiki: a run writes files, and a person pastes the wikitable. (A web page was a non-goal too;
  the bot has a local one since, `metrics ui`, by [its own design](2026-12-25-metrics-ui-design.md).)

## Anti-goals

- A number nobody can explain: a result without its rule, or a silent drop of an account or a page.
- An estimate presented as a count. What was typed is shown as typed.
- Account names in anything meant to be shared.

## Approaches

1. **A new layer here, wlx's published page read as it is (chosen by the owner).** No code is written twice,
   and scalawiki's bots have one place to move to. It depends on the layout of the page that wlx's report
   `MonumentsPicturedByRegion` writes.
2. **Extend scalawiki.** `ArticleStatBot` and wlx are there, so it may be quicker for the first report,
   but the work would be ported within months. Not chosen.
3. **SQL on Quarry.** A query reads one wiki, so people cannot be compared across wikis, and each
   campaign needs its query edited by hand. Not chosen.

## The input files

TSV with a header, read by column name through `tables`; a person may reorder columns or add their own.
They live with the affiliate, not in this repository. The README's examples use made-up activities.
An error names the file, the line and the column and says what is expected; it never quotes the cell,
which may hold a name pasted into the wrong column.

### `activities.tsv`, the register

One row per **source**; an activity with several sources has several rows with the same `activity`.

| column | meaning |
|---|---|
| `activity` | a short id, the same on each row of the activity |
| `name`, `programme` | shown name; a programme of `programmes.tsv` |
| `start`, `end` | first and last day, both included, in `--zone` (default UTC) |
| `wiki` | `en.wikipedia`, `commons.wikimedia`, … (`Site.wikimediaWiki`) |
| `source`, `value` | what to read, below |
| `counts` | `created`, `improved` or `auto` for pages; empty or `sources` ([design](2026-12-26-added-sources-design.md)) for `hashtag`; empty for `proofread`; empty (signed up) or `editors` for people; the metric's id (below) for a typed number |
| `cohort` | `yes` to follow this activity's editors for retention |
| `within` | the activity this one is a part of (a contest's national part): shown, but not added to the sums again. When no activity that it is within is among the year's counts, it is added, and told |

`name`, `programme`, `start`, `end`, `cohort` and `within` may be left empty after an activity's
first row; two rows that disagree are an error naming both lines. A register may hold several years:
`--year` picks the year counted, and the rule `year` below says in which one an activity across the new year
counts: in that of its last day unless set otherwise.

| `source` | `value` | gives |
|---|---|---|
| `category` | a category, without its subcategories | its articles (a talk page stands for its article), or its files |
| `template` | a template | the articles that carry it, or whose talk pages do |
| `people-category` | a category of user pages | accounts that signed up, or editors when `counts` is `editors` |
| `people-page` | a page | accounts whose user or talk page it links to: signed up, or editors when `counts` is `editors` |
| `hashtag` | a hashtag, `#ExampleWeek2026` | the edits whose summary has it, their accounts and articles |
| `proofread` | a page of a Wikisource that links to the works, or `*` for any work | the scanned pages that the activity's editors by its other rows raised to proofread ([design](2026-12-24-edit-history-files-design.md#pages-proofread-on-wikisource)) |
| `accounts` | a file beside the register, one name a line | accounts that signed up, or editors when `counts` is `editors`: then its `wiki`, if given, is where they are looked up |
| `typed` | a whole number | a count entered by hand, for the metric in `counts` |
| `wlx` | the page of the contest's statistics on Commons that wlx writes; the year is that of the activity's last day | objects pictured, and for the first time |

A category that has subcategories is told in the notes, since their pages are not counted.

Campaigns often have such categories or templates on their Wikipedia already, and Commons has the
contests'. **Filling the registers is part of the work**, done in steps 1 and 2 from the wikis' public
pages; the affiliate's staff check them and supply the typed numbers.

### `programmes.tsv`, `directions.tsv`, `targets.tsv`

| file | columns |
|---|---|
| `programmes.tsv` | `programme`, `name`, `direction`, `overlap`: the affiliate's coefficient for the sum of the programme's editors (default 1; less for a programme of many small campaigns) |
| `directions.tsv` | `direction`, `name`, `people`, `organisers`, `partnerships`: its coefficients (default 1); `partnerships_to`: what partnerships are rounded to (default 10) |
| `targets.tsv` | `year` (a report uses those of its own year, another's only with `--targets-of`), `metric`, `programme` (empty for the whole affiliate), `target`, `basis`: `method` (default) or `exact` |

Each file's header has every column listed for it, so that a misspelt one is not read as empty; a
cell may be empty where there is a default, and columns of one's own are not read.

A target of a programme is compared with everybody who took part in that programme, before the direction's
coefficients (the owner, 26 December 2026): its row and, beside it, what its row leaves out because it is a
part of an activity of *another* programme, multiplied by the same `overlap`. A part of an activity of the
same programme stays out, as in the row. The same holds for pages, files and typed numbers. The basis matters
only for people.

For example, a national contest has 138 participants, and is `within` an international contest of another
programme that has 124 of them. Its programme's target is 150. The year and the directions have the
international contest once, so the row of the national programme lacks the 138; its target is compared with all
138, which is 92%, and the note says that 124 of them count in the year's totals under the other programme.
The 14 left are those whom the other contest lacks: they are in the exact count of the year alone, and told.
No total of the year or of a direction changes by this, so the figures beside the programmes' targets may add
up to more than the year, and the report says so.

### `rules.tsv`, who counts

Optional. One row per setting: `rule`, `scope` (empty for everything, or a programme's or an activity's
id; the narrowest wins), `value`, and `compare`, other values to count beside it, separated by commas.

| `rule` | values | built-in value |
|---|---|---|
| `photo-person` | `uploader`: the account that uploaded the file's first version; `author`: the account that the file page's author field links to, and the uploader where it links to none | `uploader` |
| `new` | `wiki:{days}`: registered on the activity's wiki on or after its first day less so many days; `global:{days}`: the same for the unified account's registration; `no-edits-before:{days}`: no edit on any wiki before that day | `wiki:0` |
| `improved` | `added:{bytes}`: the sum of the positive size changes of the person's edits is at least so much; `net:{bytes}`: the sum of all their size changes is; `edits:{n}`: at least so many edits. Reverted edits never count, nor do edits that only bring an earlier text back (the wiki tags them as an undo, a rollback or a manual revert) | `added:1000`, measured in step 1 |
| `tagged` | `tag`: whoever made an edit with the hashtag; `source`: whoever added a source with one, where the register asks for sources ([design](2026-12-26-added-sources-design.md)) | `tag`, compared with `source` |
| `year` | `end`, `start`: an activity across the new year counts whole in the year of its last or first day; `days`: in each year by its days there. A part goes with its whole ([design](2026-12-24-edit-history-files-design.md#the-year-of-an-activity-across-the-new-year)) | `end` |
| `small-group` | the least number of people a retention group must have for its windows to be shown; `1` shows all | `10` |

For example, the photo contests by uploader with the author beside, and one marathon that had registration
open two days early:

```
rule          scope           value     compare
photo-person                  uploader  author
new                           wiki:0    global:0,no-edits-before:0
new           marathon-2025   wiki:2
```

- Every report prints the settings it used and marks those that are not built in. An unknown rule, scope or
  value is an error of step 1 of the run. `small-group` takes no `compare`, since showing the other value
  would show what it hides, and neither does `year`, whose values are of different years' reports.
- **The differences.** For each `compare` value, `report.wiki` has the activity's people or new editors by
  both ("120 by uploader, 119 by author"), and `local/differences.tsv` has a row for each account on which
  they disagree: `activity`, `rule`, `account`, `value`, `compare` (the two settings), `by_value`, `by_compare` (`yes` or `no`), `detail` (the files or
  articles, at most ten and how many more; the dates), `decision` and `reason`.
- **Acting on them.** A person fills `decision` (`count` or `leave-out`) and `reason`, and passes the file to the
  next run with `--decisions`. A decision wins over the rule for that account, activity and rule; an empty one
  leaves the rule, and a `reason` alone is a note. The report gives the number of decisions applied, and
  of those that moved no figure of the activity, compared ones included, without names; the notes also
  tell how many are on an activity that was not counted. The run writes the file again with the decisions kept,
  those that no longer match a difference included, so that work is never lost. To act on all the differences at once, change the rule instead.
- A `compare` value may cost requests (`no-edits-before` asks for each person's global account and edits), so
  none is on unless asked for.
- The totals of the year follow the chosen rules and the decisions, never a `compare` value.

### The metrics

| id | from | may be typed |
|---|---|---|
| `participants` | editors and non-editors | no, a sum |
| `editors` | counted | yes, for an activity without public accounts |
| `new_editors` | counted | yes, with `editors` |
| `returning_editors` | `editors` less `new_editors` | no |
| `non_editors` | accounts that signed up and did not edit | yes, the usual case |
| `pages_created`, `pages_improved`, each with a project (`pages_created:wikipedia`) | counted for Wikipedia, Wikiquote and Wikivoyage, and `pages_created:wikisource` by a `proofread` row | yes, but not beside a `proofread` row of the activity |
| `pages_validated:wikisource` | counted for a `proofread` row only; shown for its activity, never added up | no |
| `files` | counted | yes |
| `edits` | counted for a `hashtag` only; shown for its activity, never added up | no |
| `edits_with_sources`, `sources_added` | counted for a `hashtag` row with `counts` `sources` only; shown for its activity, never added up | no |
| `objects`, `objects_first` | the totals on wlx's page, once for a page and a year; a part's are not added to its whole's | yes, but not beside a `wlx` row of the activity |
| `organisers`, `partnerships` | – | only typed |

Any other id may be typed (`course_completed`): it is shown for its activity and never added up. Typed
values add up over activities; people and pages that were counted are joined.

## The rules

Printed in the report beside the numbers.

- **Account.** A name: a unified account has one name on every wiki. Bots (the group `bot`, or a
  name in `--not-people FILE`), IP addresses and temporary accounts are left out of people and told
  as a count.
- **Editor of an activity.** An account that, between `start` and `end`, uploaded a file of a source (or
  is its author, by `photo-person`), created an article listed as created and edited it in those days, or
  improved an article listed as improved, by the rule `improved`, whose threshold keeps out patrollers who
  only touched the page. An article listed as created counts for its creator only.
  An account that the register names as an editor is one whatever was found of its work: the rule
  `improved` is not asked, and the notes tell how many there are. Whether they edited at all is looked up in the edit
  history files and told, and changes no figure.
- **Participant.** An editor, one named by the register too, or an account that signed up. Typed participants are added on a line
  of their own, "not matched to accounts", and never enter a unique count.
- **New editor.** An editor who is new by the rule `new`. The built-in value is the rule of the Wiki Loves
  tool (<https://wikiloves.toolforge.org/>), and it came close to the published figures above. An account
  that a wiki has without a registration date is an old one, so not new: MediaWiki keeps the date since
  its version 1.6 of 2006 (<https://www.mediawiki.org/wiki/Manual:User_table#user_registration>).
  One whose newness cannot be known is not new, and is told: for `global` without a known date, for
  `no-edits-before` when its unified account is missing or hidden. For the year, a person is new when new in any
  activity. **Returning** is the rest, as the affiliate reports it.
- **Page created or improved.** `created` and `improved` take the organisers' word; the notes tell how
  many of the created were begun outside the dates, and how many of the improved have no edit in them
  that could count. `auto` decides
  by the first revision: inside the dates is created, before them is improved, after them is left
  out and told. A redirect is left out and told. A page deleted since is simply no longer listed, so
  the bot can tell of it only when an earlier run's cache has it. For the year a page counts once;
  created wins over improved.
- **Tagged edits.** Some campaigns ask for a hashtag in the edit summary and use no category. The tag is
  matched whole, whatever its case, in the summaries as the wiki shows them, between `start` and `end`.
  It must be typed as a tag: the heading of the edited section, which the wiki writes into the summary by
  itself (`/* … */`), the target of a link and an address are left out before matching. One glued to a
  word (`sources#ExampleWeek`) is not matched, and nothing tells of it; the README says so.
  Whose edits are read: the accounts that signed up by the activity's other rows, and those the hashtag
  tool (<https://hashtags.wmcloud.org/>) names for the tag, the wiki and the days. **The tool gives only
  names; every edit is read from the wiki.** It listens to a live stream and so loses what is made while
  it is down: in October 2026 it held 104 edits of one campaign whose participants' own contributions
  hold 160, all those missing from its last five days. Its list of users is read (`https://hashtags.wmcloud.org/users_csv/`, the columns `User` and
  `Edits`), since it refuses a list of more than 3,000 edits. That list has no times and goes by days of
  UTC, so it is asked for a day more at each end; whoever has no tagged edit on the wiki between `start`
  and `end` is in no figure and no list. The notes tell how many edits the tool lacked, or has under an
  earlier name of the account, at least, added up account by account. Somebody who did not sign up and
  edited only while the tool was down is not found.
  An account with a tagged edit that was not reverted and restores nothing is an editor, without the rule
  `improved`: the tag is its own word that it took part. `report.wiki` says so below its rules. The articles of such edits are created or
  improved as for `auto`, whoever began them, unless another row lists them; a tagged edit outside the main
  namespace, or on Commons, which has galleries there, counts as an edit and makes an editor, but no article. `edits` has every tagged edit of
  people, the reverted and restoring ones too, whose number the notes tell. The row's `counts` is `auto` or
  empty. An activity whose tool does not answer is not counted, as any other that fails; the reason names the
  tool and the HTTP status or the kind of failure.
- **Files.** The files in the category now; whose they are is the rule `photo-person`.
- **Retained at N months.** An editor of the cohort's activity (not one who only signed up) with at
  least one edit, on any wiki named in the register, in the 30 days that start N months after the
  activity's end (N = 1, 3, 6, 12). A window not yet over reads "not yet", never a partial figure,
  so a result does not depend on the day of the run. The month-1 window is the one that the General
  Support Fund asks for, "at least a month after the activities". New and
  returning editors are shown apart; one of whom it is not known whether they are new is in neither,
  nor are those typed as a number, and the notes tell how many of each.
  The report has the cohorts of its year and of the year before,
  whose later windows have only now closed. The year is that of the activity's last day and the cohort that of
  the whole activity, whatever the rule `year` says; an activity that the report does not count, or not
  whole, is counted once more for its cohort alone. Who edited in a window is told by the edit history
  files of each wiki that the run reads from them, where their version covers the window; the wikis are asked
  for the rest.

## Three figures for people

| figure | how |
|---|---|
| sum | the activities' counts added |
| affiliate's method | per programme, editors = the sum × `overlap`, rounded, and returning = editors less new; per direction, returning, new and non-editors each × `people`, rounded to ten; the directions added |
| exact | the distinct accounts of the year |

Typed people are inside the first two, as in such spreadsheets, and beside the third. A target based on the affiliate's
method is compared with that method; the exact figure is shown next to it. The report does not say
that one replaces the other: that is the affiliate's decision with its funder.

Editors typed without `new_editors` may be new or not: the activity's new and returning editors are "not
known" in `report.wiki` and empty in the data files, and the year keeps these editors among the returning, as the method has it, telling how many: the
year's new are then at least, and its returning at most, so many.

The accounts, pages and files of an activity `within` another are joined into the exact figure and the
content, but not for a metric that the other types: that number has them already. What a third activity
has too stays in through that one. Nor are the objects of its contests joined where the other has its own number
of them, since a page's number does not tell which are the same: that is told. A typed number of the other that cannot hold what was counted for its
part is told, and so is a number typed for the part of which the other has none, or fewer, since no
total of the year has it. The notes say whether the figure that a target of the part's own programme is
compared with has it, and tell of a number that this figure alone lacks. The sum and the method take the other's own people alone, so people counted for the part
whom the other lacks, where it does not type how many it has, are only in the exact figure: they are told
with their number, and the figures are marked.

A programme's returning editors are never fewer than 0: where its `overlap` leaves fewer editors than are
new, its editors are the new ones, and the report names it as one whose coefficient is too low.

A total or a target for which nothing was counted or typed is not known, and shown so, not as 0. A typed 0
is a 0, and so is a count that found nothing.

## The run

```
metrics --year 2025 --register activities.tsv --programmes programmes.tsv \
        --directions directions.tsv --targets targets.tsv --rules rules.tsv \
        --decisions differences-2025.tsv --zone Europe/Paris --out report-2025/
```

A run without `--programmes` and `--directions` counts the activities alone: it has no totals of the year
and writes neither `report.wiki` nor `totals.tsv`.

1. Read and check the input files; every problem is told at once, by file and line, before any request.
   A run whose report would be written over one of its inputs is refused, whatever path or link leads to
   it; only the folder's own `local/differences.tsv` may be both the decisions and the report's.
2. Count each activity: at once per wiki, one wiki's requests in turn. An activity that fails is named
   and the run goes on, but a total that lacks it is marked **incomplete** in every file, and the exit
   status is not 0.
3. Join: programmes, directions, the year, the overlaps, the targets.
4. Follow the cohorts.
5. Write the files: all of them beside their places first, then moved there one by one.

| file | holds | names |
|---|---|---|
| `report.wiki` | totals against targets (a programme's by all who took part in it), programmes, directions with their coefficients (so that the method can be worked out by hand), activities, retention, rules, date | none |
| `totals.tsv`, `activity-figures.tsv`, `retention.tsv` | the same as data (`activity-figures.tsv` is not called `activities.tsv`, so that it and the register may be in one folder) | none |
| `notes.txt` | what was left out or needs a look and why, as counts, by the chosen rules only | none |
| `local/people.tsv` | account, activities, new or not: to check a number | **yes, keep local** |
| `local/differences.tsv` | the accounts on which two rules disagree, for decisions | **yes, keep local** |

- `report.wiki` and the TSVs show a retention group (the new, or the returning, editors of a cohort)
  smaller than `small-group` as "fewer than {n}", without its windows, since such a row can point at a
  person; its people are not asked about. The activities' own counts are shown whatever their size: the
  affiliate already publishes them.
- An activity that had not ended when it was counted, or when an answer used for it was read, is marked
  not final in `activity-figures.tsv` (the column `final`) and in `notes.txt`, and so is one whose
  contest's page was last saved before its end; one that has not begun is left out and told.
- A run without `--decisions` is refused over a folder whose `local/differences.tsv` holds a decision or
  a note. With it, a file there that says what the given one lacks is kept beside, and one changed during
  the run is kept, the new table written beside it.
- Labels come from a file per language in MediaWiki's i18n format, as the popular bot's do:
  `i18n/{language}.json`, with `qqq.json` for translators
  (<https://www.mediawiki.org/wiki/Help:System_message>). `botsCommon`'s `Messages` reads them, English for a
  text that a language lacks, with `$1` and `{{PLURAL:$1|…}}` by CLDR's rules
  (<https://github.com/xyzsd/cldr-plural-rules>). A specification that each bot runs on its files finds a
  missing key, a value the bot does not give and a plural that cannot be read.
- A run during the year counts the activities begun so far and prints each target's share reached,
  and the day of the year. It does not project: most of the people come with two contests.

**Cache.** An activity's answers are kept under `{cache}/metrics/` with the time they were read, and
reused for a day, or for good with `--keep`, so a published figure can be derived again. The cache holds
account names; the README says so.

**Credentials** are optional and only read (`Sites.reader`). The international contest has some 80,000
files and 5,000 accounts, a few hundred requests; an improved article costs at least one request, since
its revisions are read one page at a time; retention comes from the edit history files where
they can tell it, and else costs a request or more for each 50 people (500 with high limits), window and wiki, so
that contest is not a default cohort.

## Parts

| project | holds |
|---|---|
| `botsMetrics` (`bots/metrics/core`, package `bots.metrics`) | the register, the rules, the report; no `Main` |
| `botsMetricsCli` (`bots/metrics/cli`) | the options (decline), `Main`, one jar |

- `Register`, `RuleBook`, `Decisions`: files to checked values, no network. The library's
  `UserName.typed` writes every name one way (amended 2026-12-25: it was the bot's own, with a list of
  prefixes kept by hand). The prefixes of the wikis' languages come from the wikis' siteinfo, asked after
  the files are read and only when a name has a prefix that is not `User:` (`TypedNames`).
- `Wikis` and `WikiReads`: a port that gives plain values (an article's first revision, its edits, a
  file, an account). `CachedReads` keeps the answers. The live one, `LiveReads`, uses the bindings `CategoryMembers`, `EmbeddedIn`, `ImageInfo`,
  `Revisions`, `LogEvents`, `Links`, `Users`, `UserContribs` and, for `global`, the Wikimedia pack's `GlobalUserInfo`; specs use one in memory.
- `Collector`: an activity's facts and notes, through the port.
- `Rules`: the facts, the activity's settings and the decisions to its counts and differences; pure. `Year`: the joins and the three figures;
  pure.
- `HashtagTool`: the accounts the hashtag tool has for a tag, with their numbers of edits, from its CSV of users; it is sent the tag, the wiki and
  the days, nothing else.
- `Retention`: cohorts and windows over the same port.
- `ContestPage`: the totals of a year on the page that wlx publishes, by the names of the columns; pure, and never a guess: whatever is
  not as wlx writes it makes the number not known. When wlx moves here, only this part changes.
- `Report` and `ReportFiles`: the files, through `tables`; `Engine`: the run.

It follows the bots' rules: direct style, bindings and no raw calls, `FanOut` across wikis.

## Order of work

Each step is a pull request and useful alone.

1. The register, photo and article sources, the rules with their settings, differences and decisions, the
   activities' counts. **Check: 2025's
   Wikimarathon and three photo contests against the table above; CEE Spring and Asian Month 2025 to set
   the built-in value of `improved`.** Done.
2. The year: programmes, three figures, targets, `report.wiki`, and the source `hashtag`. **Check: a whole reported year against
   its published totals, each difference explained; then the next one.** This is what a yearly report
   needs.
3. Retention. **Check: Wikimarathon 2025.** In the trial, of 45 newcomers who created an article, 3
   edited Ukrainian Wikipedia in the window at 3 months, 2 at 6 and 2 at 12. The check repeats it with a
   register that names that wiki alone and `new` set to `wiki:2`.
4. Contest objects from wlx's published page.

If time runs short before the report, step 4 is postponed first, then step 3.

## Testing

- `Rules`, `Year` and `Register` on made-up activities: a person in two activities, a page in two
  campaigns, an edit a second outside the dates in the zone, a reverted edit, a window not yet over,
  each value of each rule, a narrower scope, a decision kept and a decision applied.
- The live port scripted with `ScriptedBackend`, synthetic accounts only.
- The 2025 comparison is run by hand and its figures, without names, go in the bot's README.

## Risks

- **An exact count below the published one.** Expected where overlap was guessed too low, and the
  other way where it was guessed too high; the three figures are there for this.
- **The past moves.** Pages are deleted, accounts renamed, categories emptied. Each figure has its
  date, and the cache keeps what was read.
- **A forgotten template or category** loses a page and maybe a person. The bot cannot see it;
  `notes.txt` gives, for an activity that has both sign-ups and articles, how many who signed up
  have no article.
- **The report depends on the registers.** The typed numbers (trainings, offline guests, organisers,
  partnerships) come from staff; without them the totals of participants stay incomplete.

## Calls made by the author, for the owner to check

- The built-in values of `rules.tsv`; each can be changed without code. By uploader, Wiki Loves Monuments
  Ukraine 2025 has 265 people, against 264 authors.
- The built-in value of `improved`, `added:1000`, comes from step 1: of the values tried it is the one
  whose people best match the published participants of CEE Spring 2025 (63) and Asian Month 2025 (38),
  and the highest.
- Decisions are made per account and activity, not per file or article.

## Left to the builder

- The cache's layout, the options' wording, the wikitable's layout, and how creation dates are read most
  cheaply (the creation log for the activity's dates, then first revisions for the rest), and a file's
  first uploader when it has several versions (`ImageInfo.history`).
- A file's author comes from its page's text, as in wlx (`AuthorField`).
