# The metrics bot reads the wiki replicas (design, 26 December 2026)

**Status:** the outline (when the replicas are used, what moves, what stays, what stops a run, the
comparison, two pull requests) was approved by the owner on 26 December 2026. The rest is the
author's, open to correction at review.

## Intent

The metrics bot will run on Toolforge, where the
[wiki replicas](https://wikitech.wikimedia.org/wiki/Help:Wiki_Replicas) answer in one query what takes
the API a request for each page. The
[edit history files](2026-12-24-edit-history-files-design.md) already replaced those requests for a
whole year's edits, but they come once a month: an activity of the last weeks is still read page by
page. Accounts, categories and uploads are never in those files. `mediawiki4s-replicas` has the
lookups ([its design](2026-12-25-replicas-design.md)); this is the first bot that uses them.

## Approaches

| | For | Against |
|---|---|---|
| **A layer between the API's reads and the kept answers** (chosen) | the collector, the rules and the history files' layer stay as they are; each read is answered by one source | one more layer |
| A second implementation of the whole port | no layers | page texts, links and global accounts would be written twice |
| The replicas in place of the history files | one source for edits | a year of a large wiki is hours of queries; pages deleted since and earlier page levels are not there |

## When the replicas are used

- **A tunnel is described** (`MEDIAWIKI4S_REPLICA_TUNNEL`): the replicas are read through it. One that
  does not read, or for which there is no account, refuses the run: somebody meant to use it.
- **The bot is on Toolforge and has an account** (`TOOL_REPLICA_USER` and `TOOL_REPLICA_PASSWORD`, else
  `replica.my.cnf`): they are read directly. Toolforge documents
  [one variable](https://wikitech.wikimedia.org/wiki/Help:Toolforge/Envvars) by which a job knows
  where it runs and none for its login hosts, so the signs are a variable that only it sets
  (`TOOL_DATA_DIR`, `TOOL_TOOLFORGE_API_URL`; the account's own are set for a tunnel too) or its mounted dumps
  (`DumpSource.Mounted`).
- **Else the API**, as before. An account file on somebody's own computer is no sign: without a tunnel
  it leads nowhere, and the bot would refuse every count there.
- `--no-replicas` turns them off. The page (`metrics ui`) goes by the environment alone.
- The first lines of a run say when the replicas are read, on the page too, and so does `notes.txt`.

## What moves

| Read | By the API | By the replicas |
|---|---|---|
| accounts by name or id | 50 a request, 500 for a bot | 500 a query |
| pages of a category, pages with a template | 500 a request, 5,000 for a bot | one query |
| a file's first version, without its author | with the category, 50 files a request | 500 files a query |
| who began a page | a request a page | 500 pages a query |
| edits of listed pages | a request a page or more | 500 pages a query |
| edits with a hashtag | only of accounts that are known | all of the period, one query |
| who edited in a later month | 50 accounts a request, asked again while cut | 500 accounts a query |

The API keeps page texts (and so the files whose description names their author, whose versions come
in the same answer), links of sign-up pages, pages by title, global accounts, the wiki's own settings
and the log of new pages. The history files stay the main source of edits: `HistoryReads` stands above
and asks this layer for what the files do not have.

## What must give the same answer

- **Titles** are looked for exactly as the wiki writes them, so a title from the register goes through
  the wiki's `TitleCodec` first: its prefix in any form, its first letter's case. One that is no title,
  or that only the wiki can read (a percent sequence, a character reference), is given to the
  API, whose refusal stays the same.
- **Shared files.** A category of a wiki may hold the local page of a Commons file. The API answers
  with Commons' versions; a replica has only its own wiki's. So the files a wiki lacks are asked of
  Commons' replica.
- **Redirects** to a file are left out, as now, and subcategories only counted.
- **Order.** The replicas promise none, so pages are sorted by namespace and title.
- **Who began a page** in an activity of up to a month is still told by the log of new pages, and only
  for the others by the first revision: the two differ for a page that was given older revisions
  later.

- **Hashtags.** The replica is asked for every summary of the period with a `#`, and the bot's own rule
  (`Hashtag.isIn`) decides, as for the history files: the database does not take the same letters for one.
  It reads all summaries of the period in either case, so it is asked about a week at a time: a year of
  the largest wikis would not end within one query's limit. Edits brought in from another wiki are left out, as
  from the files.

- **Sizes.** A replica hides the length of a revision whose text is hidden, so neither that edit's size nor
  the next one's is known, while the API gives both. The edits of such an article are asked of the wiki.
- **New articles.** One that the replica has no first revision of, since it is some time behind, is asked of
  the wiki too.

Known differences, to be told and not hidden: an account that a block hides is not in a replica; a
page deleted since, with its tagged edits, is not there either, and nothing tells that there was one;
a file's version that is hidden has no size; and a file of Commons renamed there since is not
found by the old name that another wiki's category has, where the API follows Commons' redirect.

## The age of an answer

A replica is some seconds behind its wiki, at times hours. Each read asks first how far, and its
answer is as old as that: the time of asking less the lag. The kept answer and the mark "not final" go
by it, so an activity that ended an hour ago, read from a replica two hours behind, is not final. A
replica more than a day behind, the age at which the bot asks again anyway (`CachedReads.MaxAge`),
refuses the run.

Kept answers of the two sources never mix: with the replicas the key of a kept answer names them. An
answer of the API under it is kept by `AnswerCache` as before, so nothing is asked of the API twice.

## When a replica does not answer

The run stops: `Outcome.NoReplicas` with one line that names the host and what to do, exit status as
for the history files, nothing written. Before anything is counted every wiki of the activities, and with
somebody to follow (`cohort`) every wiki of the register, is
asked for its lag (not with `--keep`, whose answers may all be kept), so a missing port or a closed tunnel is told at once. A failure later stops the
activities that are being counted beside it as soon as they ask for anything. What was read is kept,
so the next run goes on from there. The bot never turns to the API in place of a replica that
fails (only for what one that answers cannot tell, above), since a figure would then
come from two sources and nobody could say which.

A query is stopped after 10 minutes, so that a connection that broke without a word is noticed.

A `ReplicaError` names hosts and tables, never an account or a value, so its text is printed.

## Inside

- `ReplicaReads(under: Wikis, tables, titles, creations, now)`, a `Wikis`: the reads above from `tables`, the
  rest from `under`.
- `WikiTables`, the port with the lookups the bot asks of one replica and its lag; `LiveTables` is
  `WikiReplica` behind it, and the specs have one in memory.
- `Wikis.source` tells `Api` or `Replicas`, for the kept answers' key and `notes.txt`;
  `Wikis.ready(wikis)` is the check before counting; `Wikis.timed` gives an answer's age and whether
  it was saved before, which a replica's never is, however far that is behind, nor one for which a
  replica was asked beside a saved answer of the wiki.
- `ReplicaReads.tellingTo(progress)` tells how much of an activity's lists, files, beginnings, edits
  and accounts is read, as `LiveReads` does; a page that the wiki is asked about is told by that.
- `Counting` chooses by the environment and the option, before anything is sent.

## Tests

The layer over a made-up `WikiTables`: every read, titles in all forms, shared files, the age, the
refusal and that it reaches the others. `Container` specs run `LiveTables` on the two servers of
`scripts/replica-container.sh`. The engine: a run refused writes nothing.

**Before the bot relies on them:** the same activities are counted twice, with and without
`--no-replicas`, each with a cache folder of its own, on Toolforge or through a tunnel that the
owner opens. Every difference in `activity-figures.tsv` and `local/people.tsv` is explained, and what
was found goes here, in counts only.

### What the comparison found

On 26 December 2026 (main at 44427454), seven past activities of 2025 on a Wikipedia, a Wikiquote and
Commons were counted in four ways, each with a cache of its own, the replicas through a tunnel. They
have categories, templates, a hashtag, files without a photo's author, and one group followed 1, 3, 6
and 12 months later.

| edits from | rest from | against the history files with the API | time |
|---|---|---|---|
| history files | API | | 205 s |
| API (`--no-history`) | API | the hashtag campaign: 1 editor and 11 edits fewer | 497 s |
| replicas (`--no-history`) | replicas | no difference | 128 s |
| history files | replicas | no difference | 346 s |

- "No difference" is every figure of `activity-figures.tsv` and `retention.tsv` and all 179 lines of
  `local/people.tsv`.
- The API's difference is the hashtag tool's: it did not have all the edits, as `notes.txt` said.
- Each way was timed once, so the times are only a rough guide. In the last run, reading the history
  files took over four of the nearly six minutes.
- Not compared: a run on Toolforge itself, a Wikisource, a large wiki, a campaign with edits on pages
  deleted since, and a whole year.

## Order of work

1. The choice, the layer, accounts, categories, templates and files.
2. Who began a page, edits, hashtags and later edits.

The rule for added sources (1Lib1Ref) follows.
