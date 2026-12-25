# Edit history files (design, 24 December 2026)

**Status:** approved by the owner, 24 December 2026. The plan is in [docs/superpowers/plans/2026-12-24-edit-history-files.md](../plans/2026-12-24-edit-history-files.md).

In this document **decided** marks what the owner chose; everything else is the author's proposal,
open to correction at review.

## Intent

The metrics bot asks a wiki about every improved article on its own, to see who added how much
during a campaign. A year of an affiliate's campaigns is thousands of such requests, and the wikis
answer many of them with a request to wait. The first count of a whole year had 53 of its 59
activities after more than half an hour, with the processor idle.

Wikimedia publishes the history of every edit, without texts, as monthly files
([listing](https://dumps.wikimedia.org/other/mediawiki_history/),
[description](https://dumps.wikimedia.org/other/mediawiki_history/readme.html),
[fields](https://wikitech.wikimedia.org/wiki/Data_Platform/Data_Lake/Edits/MediaWiki_history_dumps)).
Read the edits of finished months from there (the owner's idea). The files also hold the edit
summaries, so every edit with a hashtag can be found without the hashtag tool, which misses some.

## Goals

- The figures of an activity are the same from the files as from the wiki, or the difference is
  explained.
- A count of a year whose files are downloaded waits for the wikis only for lists, accounts and
  photos.
- Every edit with a hashtag in the months of the files is found, but those of deleted revisions and
  hidden summaries, which the wiki does not show either.
- Participants whom the register names are checked against their edits (decided).
- Pages proofread in a Wikisource contest are counted, not typed by hand (decided).
- The reader is a library module that other tools can use (the owner's rule that finished parts of
  a check become library code).

## Non-goals

- Texts of articles, and so the rule "added a source": it reads chosen revisions from the wiki, in
  a design of its own. This design gives it their ids.
- Photos: Commons' files are 1.1 to 1.5 GB a month, and its categories are quick to read.
- The full-text dumps (`pages-meta-history`: 9.7 GB for Ukrainian Wikipedia, ordered by page).
- Following edits as they happen.
- Finding contests by itself: a design of its own. It would only suggest them.
- The points of a contest, which each contest gives by its own rules.
- Counting retention: the plan's next part. It can use this module.

## Anti-goals

- A figure mixed of two sources without a word about it.
- A value read from the wrong column: the files have no header.
- A cut or damaged file read as a complete one.
- A large download that the user is not told about.

## What was measured

Files of the version `2026-11`: Ukrainian Wikipedia's 2025 (240 MB, 3,831,741 rows) and Ukrainian
Wikiquote (13 MB, 253,386 rows), against the live wikis' answers kept by the running count.

| Question | Result |
|---|---|
| edits the bot had read, January to November 2025 | all 5,421 are in the files |
| marked as reverted, or as undoing another (5,612 article edits) | equal in all, by the column of tags |
| the change in size, the same edits | equal in all but 9 |
| the start of a page | equal for 6,523 of 6,524 |
| registration date and bot group, 50 accounts of each wiki | equal in all 100 |
| one pass over 240 MB, one thread | about 55 s with `bzcat` and a filter |
| the download of 240 MB | 6 min on that day |

Ukrainian Wikisource (one file for all years, 82 MB, 2,421,023 rows) was read for its seven
contests of 2025. The download took 25 s and one pass 20 to 30 s; the same questions to the wiki took
many minutes, most of them waiting.

| Question | Result |
|---|---|
| pages edited by a participant during a contest, against the wiki | equal in 52 of 53, one page more in the file |
| the 27 participants named in the tables of results | all edited; 26 during a contest that lists them, one only in the two days before it |

What the files are like:

- **Versions.** Each month the whole set of files, all years since 2001, is made anew in the first
  days of the month and named by the month before. The site keeps the newest two sets. No edit is
  lost by that, but a later set shows the wikis as they were later: edits reverted, pages deleted
  and accounts renamed since then differ.
- **Parts.** One file a month for the largest wikis (Commons, Wikidata, English Wikipedia), one a
  year for about forty others, one for all years for the rest. The rows of both files are in the
  order of time, to the end.
- **Columns.** 78, tab-separated, without a header. The documentation's introduction still says 76.
- **No checksums** were seen in the listing. Bzip2 has its own for each block and for the stream.
- **Deleted revisions** are in the files: 56,610 of 2,867,154 in Wikipedia's 2025, without summaries.
  The wiki's own history does not list them.
- **Names and titles** are given twice, as at the time of the edit and as at the time of the
  version.
- **Reverts** are given twice as well: MediaWiki's tags, as the API shows them, and a computed
  column that calls 16 more of the 5,612 edits reverted. The tags are used.
- **Hidden parts.** A revision with a hidden name is not marked as anonymous in the files, contrary
  to the documentation; a column lists the hidden parts and is asked first. One compared revision
  with a hidden summary had no change in size; 2,428 revisions of
  Wikipedia's live pages have none.

**Proofread pages.** Wikisource's ProofreadPage extension marks an edit with the page's level, as a
tag `proofreadpage-quality3` (proofread) or `proofreadpage-quality4` (validated), the same in every
language. Pages that a listed participant raised to level 3 from a lower one, in the works that the
contest's page and its results link to:

| contest | published | in the contest's works | in all works |
|---|---|---|---|
| for beginners | 541 | 533 | 570 |
| March | 659 | 652 | 730 |
| three weeks | 1,410 | 1,404 | 1,474 |
| May | 902 | 757 | 1,031 |
| book shelf | 2,468 | its page links to no work | 2,468 |

Three are within 8 pages of the published numbers and one is equal. May's list of works is probably
not complete on its pages; this is to be explained.

## Approaches

| | what | for | against |
|---|---|---|---|
| **A. a library module, and a layer of the bot (recommended)** | `dumps` gets a module `history` that reads the files; the bot answers its questions from it where it can | reusable; the bot's rules do not change; both ways can be compared | two pull requests |
| B. in the bot alone | the reader is written inside the bot | quickest | the next tool writes it again |
| C. a database | the files are loaded into SQLite or DuckDB and queried | any question can be asked in SQL | a native library in the jar, a second copy of the data, and a schema to keep |

## The library module

`mediawiki4s-dumps-history`, in `dumps/history`, package `dumps.history`, on `dumpsCore` and
commons-compress. Direct style, as its neighbours.

- **`HistoryFiles(http, store)`**: `versions` (the newest first), `parts(version, wiki)` from the
  site's listing, never from a table of which wiki is split how, and `file(part)`, downloaded once.
- **`HistoryStore(folder)`**: by default `$XDG_CACHE_HOME/mediawiki4s/history`. A download goes to
  a temporary file, its length is checked against the one the site gave, and then it gets its name.
  Nothing is deleted by itself. A folder can be read without the site.
- **`HistoryPart.revisions(from, until)(use)`**: the edits in the order of the file, as
  `RevisionRow`s, and how many there were. Reading stops after `until`, since the rows are in the
  order of time; a row out of order is an error, not a missed row.
- **`RevisionRow`**: time, summary, user and user id, page id, title and namespace as at the version,
  the page's first edit, revision and parent ids, size, change in size, tags, and which parts are
  hidden. Ids are `model`'s; a user is a `UserTarget.Actor`, or hidden. A summary, a user or a
  change in size that the file does not give is `None`.
- Deleted revisions are left out and their number is given with the count of rows.
- Only revisions are read. Events of pages and accounts are left for whoever needs them.
- **The layout is checked**: 78 columns in every row, the wiki's name in the first, and values that
  read as what they should be. Anything else stops the read, naming the file, the row's number and
  the column, never a value.
- **Speed**: one thread first. If a year's file takes more than two minutes, the decoder of single
  bzip2 blocks that `pageviews` has moves to `dumpsCore` and is used by both.

## In the bot

The files are used by default (decided, since they are faster); `--no-history` reads everything from
the wikis, as now. Before a download the console says which file and how many megabytes. A file is
downloaded once, so the first count with a wiki's file can be slower than asking the wiki when the
register is small, and later ones are not.

For a wiki whose files are split by month (Commons, Wikidata, English Wikipedia) everything is read
as now, its hashtags through the tool: its files are of a gigabyte and more for each month.

**The version** is the newest one at the site that has the files of every wiki needed, and one run
uses one version. When a newer one has appeared since the last run, it is downloaded.
`--history-version 2026-11` asks for a certain one, and takes it from the folder without the site
when it is there: that is how a report is counted again as it was.

**What comes from where**

| question | by default |
|---|---|
| articles of a category or template, sign-up lists | the wiki |
| does the article exist, is it a redirect, its title now | the wiki, 50 at a time |
| who started it and when | the file for an article edited in the activity's days: every row has the time of the page's first edit, and the creator is needed only for an article begun in those days. The wiki for a listed article without such an edit |
| who edited it, how much, reverted or not | **the file** |
| edits with a hashtag, in any namespace | **the file**; the hashtag tool is not asked |
| when an account registered, whether it is a bot | the wiki, 50 at a time |
| photos | the wiki |

- **One source for an activity's edits.** The file is used when its version covers the whole
  activity to its last second, else the wiki for all of it. An activity of December is therefore
  read from the wiki until the first days of January.
- **Gather what is wanted, then read once** (the owner's change, 24 December 2026; before, every edit in
  the activities' days was to be kept). The bot first reads the lists of all activities, which tell
  what each wants of a wiki's edits: its days, the ids of its pages and its hashtags. Then it reads
  the wiki's files once and keeps only the edits that somebody wants. So the memory grows with the
  campaigns and not with the wiki. Keeping all of Ukrainian Wikipedia's 2025 would have been
  2,810,544 edits, about 140 MB. A list that cannot be read fails its activity alone.
- **Nothing is missed in silence.** A question about a page or a hashtag that nobody wanted is an error of
  the program, never an empty answer. Bots' edits are kept too; the rules leave them out, as now.
- **By page id.** The bot already has an article's id, so the reading interface's `edits` takes the
  article's facts, not its title. An edit with a hashtag gets its page's id too, and the pages are
  then looked up on the wiki by id, 50 at a time. So a move after the version does not matter: the
  namespace and title are today's. A page that is gone by then is left out with its edits, as the
  wiki's own answer would leave it out.
- **By account id.** The accounts are looked up on the wiki by the ids in the file, which gives their
  names of today. An account renamed after the version is so the same person as in a sign-up list.
- **Creators.** The reading interface separates the two facts: when an article was begun, for every
  article, and by whom, only for those begun in the activity's days. This spares the wiki one request
  for each older article.
- **Above the kept answers.** The layer of the files stands above the bot's cache, and nothing it
  answers goes in there, so that runs with and without the files never take each other's edits.
- **A hashtag's accounts** come from the edits themselves. The accounts that signed up are found the
  same way, so nobody is missed because a tool was down.
- **What the file does not know**: a revision without its change in size. The bot then reads that
  article's edits from the wiki. The notes say of how many articles.
- **As at the version.** Edits reverted or hidden later, and histories merged later, are in the file
  as they were. The report says for each activity which version its edits come from. An activity counts as final only when it was
  over by the version's end, as the rule for old answers says now.
- **With `--no-history`** nothing changes. By default a file that cannot be had stops the run with a
  message that names the option; the bot does not fall back to the wiki by itself, since the two
  ways differ in what they find for a hashtag.
- **Privacy.** The files hold account names, as the bot's cache does, and stay in the user's cache
  folder. The report's rules are unchanged: names only in `local/`.

Because the site keeps only two versions, the README says to keep the downloaded files with the
report's inputs.

## Participants named by the register

A row can name an activity's editors, for a contest with a table of results. When the files are used,
the bot looks at what each of them did on the activity's wiki in its days:

- `notes.txt` says how many made no edit then, and how many made none in the contest's works, when
  these are known. `local/differences.tsv` names them, for a person to look at.
- **They stay counted.** The organisers listed them, and the one case found had edited just before the
  first day. To leave someone out, take the name off the list.
- With `--no-history` this is not checked, and the notes say so.

## Pages proofread on Wikisource

A new source of the register, `proofread`. Its `value` is a page of the wiki that links to the
contest's works (their `Index:` pages), and one activity may have several such rows. The value `*`
stands for all works, for a contest open to any.

- A page counts when an editor of the activity raised it to proofread, from a lower level or from
  none, during the activity's days. It counts once, whoever raised it again later.
- Validated pages are a figure of their own, not added to it.
- The editors are those whom the activity's other rows give. A `proofread` row without any such row
  is a problem of the register: the bot does not take everyone who proofread for a participant.
- The level before comes from the page's earlier edits in the file. Where a wiki's files are split
  and the earlier edits are in another part, the page counts, and the notes say how many are such.
- A work is matched by its title as at the version, so a file renamed since the contest is found when
  the link leads to it, also through a redirect.
- The figure is `pages_created:wikisource`, under which such pages have been typed until now, so
  that years can be compared; the report says that these are pages proofread. Typing that number too
  for the same activity is a problem of the register.
- It needs the file: with `--no-history`, or for days after the version, the activity's pages are not
  counted, and the notes say so. Its people are.

## How it is checked

- Offline specs on small made-up files: every field, hidden parts, imported users, temporary
  accounts, deleted revisions, escaped tabs and line ends in a summary, a row short of a column, rows out of order, a
  file cut inside a block and at the end of one, days at the edges of a time zone.
- The specs of the bot's rules run over both sources with the same made-up edits, among them a page
  moved, a page deleted and an account renamed after the version.
- **The whole of 2025, both ways.** Every activity's figures are set side by side; each difference
  is traced to an edit. For hashtags the file should find at least what the tool led to. The result is
  [below](#the-year-counted-both-ways).
- The seven Wikisource contests of 2025 beside their published numbers, May's difference explained.
- Offline: a page raised twice, raised by someone not listed, lowered and raised again, proofread
  before the first day, a renamed work, a participant without edits.
- The time of a count before and after, with the files at hand and with their download.

### The year counted both ways

A register of a whole year was counted twice on 25 December 2026, one count after the other, each with an
empty folder of kept answers. The files were three, of one large and one small wiki, of the version
`2026-11`.

| | from the files | with `--no-history` |
|---|---|---|
| the whole count | 15 min 27 s | 38 min 58 s |
| of it the download, 437 MB | about 1.5 min | – |
| of it the reading of the three files | about 2 min | – |
| of it the photo contests on Commons, read from the wiki either way | about 8.5 min | about 6 min |
| answers of a wiki to wait (HTTP 429) | 7 | 57 |
| the most memory held | 0.82 GB | 0.78 GB |

**The figures** are the same but for one campaign with a hashtag, where the files give one participant, 8
improved articles and 11 edits more, all of one account. It was renamed since. The hashtag tool has it
under its old name, which the wiki does not have; the files tell it by its id. The list of people has the
same one line more, and the year's totals differ by that person and those articles.

**The edits** that the wikis gave for the listed articles were compared one by one with the files, by their
time, the size of the change and whether they were reverted or undo another. Of more than 8,000 edits two
differ, and of about 8,000 beginnings of articles one:

- The two edits are next to each other on one article: the text of the first is hidden, so the files have
  no size for it and none for the change after it. The bot asks the wiki about such an article, and the
  figure is the same.
- The article was made during a campaign, and an older article's history was merged into it a few days
  later. The files have the older beginning, and so does the wiki's list of revisions; its log of
  creations, which the bot reads for a short activity, has the later one. The campaign lists it as
  improved, so it counts as such either way. Listed by a row with `auto` it would have been improved by the
  files and created by the wiki.

**Hashtags.** The files have every edit that the wikis gave by the contributions of each account, and those
11 more. Five other edits of the files have the tag only in the heading of a section (4) or glued to a word
(1), and count neither way.

**The notes** differ, beside the lines that say where the edits come from, in what each way can tell. By the
tool they say how many edits it lacks. IP addresses and temporary accounts left out are counted by their
pages from the files, whose layer gives no names of such editors, and by the addresses from the wikis: the
same edits gave 5 and 2.

**The differences of the first measurement** above come from the comparison itself, which matched edits by
the account and the second. When an article is moved, the redirect left behind is saved in the same second
by the same account. Repeated that way over all the edits kept of that day it gave 13 changes in size that
differ (9 when it was first made, before the count was over): one is the second of the two edits above, and
12 are of another page. Matched by the page too, only the two above remain. The one start of a page is taken
to be the merged history, the only one that differs now.

No fault of the bot was found by this.

## Calls the author made

After a second reader's questions: accounts and pages are looked up by id; the newest version by
default and a certain one on request; the largest wikis stay as they are; the creators of older
articles are not read; the files' layer stands above the cache.

## Order of work

1. The library module, with its specs and documentation: a pull request of its own.
2. The bot reads them, with `--no-history`, and the comparison over 2025: a second one. It lands
   only when the comparison's differences are explained, since it changes what every run does.
3. The check of named participants and the source `proofread`: a third one.

The moves planned after the yearly report stay: user names into the model, then keeping the wikis'
answers. The second loses most of its urgency, since the repeated reads are what the file replaces.

## Left to the builder

The parser, the form the edits are kept in, the wording of messages and of the notes, and the
exact names of methods that are not part of the bot's reading interface.

## For the owner

- Validated pages are shown beside the proofread ones and not added to them.
- For a hashtag the files replace the tool. A campaign's numbers may then be higher than those
  published from the tool.
