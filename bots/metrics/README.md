# The metrics bot

The bot counts what a Wikimedia affiliate reports each year about its activities: how many people
edited, how many of them were new, how many signed up, how many pages and files they made, and how many
monuments or natural sites a photo contest pictured. It counts from the wikis and from Wikimedia's
[files of edit history](#where-the-edits-come-from), each account and each page once for each activity. You keep one table of the year's activities, the
**register**, and the bot does the rest. It only reads the wikis; it never writes to them.

Given also your programmes and their directions, it adds the year up, compares it with your targets
and writes a report ready to paste into a wiki page.

For the activities you choose it also tells [who still edits](#who-still-edits) 1, 3, 6 and 12 months
later.

## The page

The bot has a page of its own, in English and Ukrainian. It opens in your browser and runs on your
computer only: it shows the mistakes in your files beside the rows they are in, and counts a year. This
is the easiest way to use the bot. You type one line each time you start it.

**What you need.** Java 21 or newer, and the file `mediawiki4s-metrics.jar`. Someone who
[builds the project](#running-it) makes that file for you. Java is free: download the installer for your
system from [Adoptium](https://adoptium.net/) and run it. To check which Java you have, type
`java -version` in a terminal: the number in the first line must be 21 or more.

**Your folder.** Make a folder for your reports and put `mediawiki4s-metrics.jar` and your tables in it.
The page finds the tables by these names:

| file | |
|---|---|
| `activities.tsv` | [the register](#the-register) of activities, the one file you must have |
| `programmes.tsv`, `directions.tsv` | [for the report of the year](#programmes-directions-and-targets), both or neither: the page warns when one is missing |
| `targets.tsv` | your targets, each with its year, if you have any |
| `rules.tsv` | [other rules](#who-counts-rules-compared-values-and-decisions) than the built-in ones |
| `not-people.txt` | names of accounts that are not people, one a line |

Files of accounts that the register names go in the same folder. The page opens no list that is outside
it, though the bot still counts from one.

**Starting it.** Open a terminal in the folder. On Windows, right-click in the folder and choose *Open in
Terminal*; on a Mac, right-click the folder and choose *Services*, *New Terminal at Folder*; on Linux,
right-click in the folder and choose *Open in Terminal*.

Then type:

```bash
java -jar mediawiki4s-metrics.jar ui
```

The browser opens it. If it does not, copy the address after `metrics ui:` from the terminal into the
browser. The address is new each time, so do not bookmark it, and do not give it to anyone while the bot
runs: whoever uses your computer with it can open your files' tables and lists of names.

**Using it.**

1. Choose the year. The page has checked the files already. Under *problems* it shows each mistake with its
   row: correct it in your spreadsheet or text editor, save, come back to the page and press *Check again*.
2. Under *Settings* choose the time zone of the register's days and the language of the report. There you can
   also give the address of your grant request and that of the report you published for each year: the page
   then links to them, and can [compare the published report](#comparing-with-the-report-you-published) with the
   count. They are kept [in the file `project.json`](#the-settings-in-projectjson) in your folder.
3. When there are no problems, press *Count*. The first count of a year downloads
   [some hundreds of megabytes](#where-the-edits-come-from) for a large wiki and takes minutes, and a contest
   with tens of thousands of photos longer still. Where the dumps are [in a folder](#on-toolforge) it downloads
   nothing. The page shows the step, how much is done, the time so far and, once it can tell, about how long is
   left. The percentage is the time gone of all that the count takes, as far as the bot can tell. It goes by the times of the last count of the year that had
   all the work to do: one that failed in part, or took most answers from those saved before, is not used, and
   counts that read [the wikis' replicas](#on-toolforge-the-wikis-replicas) go by the last of their own. While
   only a long list tells how long the count takes, the page says *at least*.
   An activity that is being counted shows its own steps, and a long list how long it has left. Below each
   activity the page shows how much its lists have and, once the activity is counted, its figures; *Nothing
   found* may mean a wrong category or template in the register. *Stop* ends the count, and the last report
   stays as it was: the figures shown until then are not saved, so the page asks first when there are some.
   Above *Count* the page says of which year the targets are. When only other years have targets, nothing is
   compared unless you choose one of them there.

   What is only typed in the register is counted at once. The rest goes wiki by wiki: activities that share a
   wiki are read one after another, those of other wikis at the same time, so the first figures come while a
   long list is still being read. An activity whose lists are read may wait for the edit history of its wiki;
   its line then names the wiki. The histories of several wikis are read one at a time.

   If one activity takes too long, press *Later* beside it: the bot goes on with the others and reads this one
   when you press *Continue*. If it was reading the activity already, it begins its lists again with the answers
   it has saved, and asks the wikis only for what is missing or too old. When the count can go no further
   without such an activity, it waits for you. *Skip* leaves an activity out of this count, and *Finish with
   what is counted* leaves out all that are not read yet, and who edited later where that is still looked for.
   The report is then a **partial** one: it names what is missing, and its totals are marked incomplete. If the
   year has a report already, the partial one does not replace it. You find it under *Results*, where you can
   save it. Until you do, the bot keeps it only as long as it runs and you start no other count. *Count the
   missing* counts the year again and uses the saved answers, so that it asks mostly for what is missing.
4. *Results* shows the report. You can open it while the bot counts: it then shows what is counted so far beside
   the targets of the year, *waiting* where nothing is counted yet, and *Target reached* only where counting
   more cannot change that; where it can, the *i* of the figure says that the number may still fall. None of it
   is saved before the count ends. A button there shows the saved report instead, and *Activities and details*
   leads back to the activities, where you can skip one or put it off.

   The figures are one table: the whole year, then its directions. Open a direction to see its programmes, a
   programme to see its activities, and an activity to see its notes and, when you ask, its people. *Open all*
   and *Close all* do it for the whole table. *Everything* has all figures side by side; *People* and *Pages and
   files* have a half each. A figure with a target stands beside it with its percentage, and *Only what is
   behind its target* leaves those whose target is not reached or may turn out not to be, among the columns of
   the tab that is open. Pages and files are not counted for a direction, so its cells are empty there. *Other
   rules* shows where another rule would give another number. *How it is counted* has the year's people in three
   ways, the coefficients, the rules used, the activities of other years and those whose editors could not be
   followed. *Files* has the report's files and *Copy the wikitext*, which gives you the report for a wiki page.
   *Compared with the report* sets the report that you published
   [beside the count](#comparing-with-the-report-you-published).
   Activities that were not counted are told above the tabs, with a link to their places.

   The *i* beside the name of a measure opens what it counts, whether the bot finds it or you enter it in the
   register, and what a grant's report form calls it; beside a figure also how that figure was counted. A dotted
   word beside a number, such as *incomplete*, opens what it means. When the targets are of another year, the
   heading and the *i* of each figure say so. When you change your files afterwards, the page says so and offers
   *Recount*, which compares with the targets of the same year as before while the file has some. The files are
   in the folder `report-{year}` in your folder and [are described below](#what-to-look-at-first).
5. *Decisions* asks you about the accounts that one value of a rule counts and another does not, and the number
   in its name is how many wait for you. Each says why you are asked and links to what the account did. Press
   *Count* or *Do not count* (for a new editor *Count as new* or *Do not count as new*), and write a reason if you
   like. A choice is saved at once, a reason when you leave its field or press Enter, both in the file [`local/differences.tsv`](#working-with-differencestsv) of the report.
   The figures change with the next count: *Recount* above the accounts counts the year again with the saved answers.
   While a count runs nothing can be decided. *Names on your lists to look at* are editors you named of whom the bot
   found no edit, or only edits deleted since; they count until you take them off the list that is told there.
   *Decisions without a question now* still apply to every count, so clearing one may change the figures. The
   questions are those of the last count. When it left none and you have changed the rules or the register since, the
   page asks you to count again before it tells whom to decide on. A
   decision that could not be saved is told on every tab and stands at the top of *Decisions* until you save it again
   or drop it, and nothing is counted until you have looked at it. When the register has no activity of its year any
   more, it can only be dropped, unless you put the activities back.

   You can go on using a spreadsheet for the same file. If you save it there while the page is open, the page
   writes nothing over it: it shows what the file says now beside what you typed, and *Save again* takes yours.
   Comments, columns and rows of your own in this file are not kept once the page saves a decision; it warns you.
   When no rule has [a second value to compare](#working-with-differencestsv) and no activity of the year asks for
   [the sources that tagged edits added](#the-sources-that-tagged-edits-added), there is nothing to decide, and the
   page shows a line for `rules.tsv` that sets such a value.

The tab *Budget*, between *Results* and *Decisions*, is for the money: [the budget beside the
activities](#the-budget-beside-the-activities). No count needs it.

You can close the page while the bot counts and open the same address again. To end the bot, press Ctrl-C in
the terminal or close the terminal; a count that is running then ends without a report.

Wikimedia asks every program for [a contact](https://foundation.wikimedia.org/wiki/Policy:Wikimedia_Foundation_User-Agent_Policy), the place it writes to when a
program causes trouble. The bot names this project's page. To give your own, stop the bot, write a name for
your tool, its version, and a page or an address where you can be reached in the place of the words in
braces, and start the bot again in the same terminal. On a Mac or Linux:

```bash
export MEDIAWIKI4S_USER_AGENT="{tool}/{version} ({contact page or address})"
```

On Windows:

```powershell
$env:MEDIAWIKI4S_USER_AGENT = "{tool}/{version} ({contact page or address})"
```

With a text there that has no contact the page opens and checks your files, but does not count.

The page counts as the command below does, with the decisions from `report-{year}/local/differences.tsv` when that file is there, so you can use
either on the same folder. To open another folder than the one you are in, give its path after `ui`.

The problems found in your files are told in English, also when the page is in Ukrainian.

(For a program that shows the page itself there is `ui --no-browser`: no browser is opened, the address
stands alone on the first line of the standard output, everything else goes to the standard error, and the
bot stops with status 0 when its standard input closes, also while a count runs.)

### The settings in `project.json`

The page writes this file, and you can also edit it yourself:

```json
{
  "zone": "Europe/Paris",
  "language": "en",
  "links": {
    "grant": "https://example.org/grant",
    "reports": { "2025": "https://example.org/report-2025" }
  },
  "workbooks": { "2025": "example.xlsx" }
}
```

`links` and everything in it may be left out. An address begins with `https://`: the page saves no other, and
makes no link of another that it finds in the file. No figure of a count depends on the links. On the pages at
these addresses the bot also looks for [the spreadsheets of the budget](#reading-a-budget). `workbooks`
has, by year, the file of your folder from which the page takes
[the spreadsheet of the published report](#reading-the-report), and may be left out. What else the file holds
stays when the page writes it.

## Running it

This is the bot as a command, without the page. You need Java 21 or newer and the bot's jar, which someone
who builds the project makes with `sbt botsMetricsCli/assembly`
(`bots/metrics/cli/target/mediawiki4s-metrics.jar`). Building it also needs Node 26 and npm, for the page.

The bot names this project's page as its contact; [to give your own](#the-page), set
`MEDIAWIKI4S_USER_AGENT`.

Put your files in one folder, open a terminal there and run:

```bash
java -jar mediawiki4s-metrics.jar --year 2025 --register activities.tsv \
  --programmes programmes.tsv --directions directions.tsv --targets targets.tsv \
  --rules rules.tsv --not-people not-people.txt --zone Europe/Paris --out report-2025
```

Without `--programmes`, `--directions` and `--targets` the bot counts the activities alone and
writes no report of the year.

The bot says which activities it has counted and writes the report into `report-2025`. If your files
have mistakes it lists them, with the file and the line, asks the wikis nothing and writes nothing. Of
a file that lacks columns, or has their names misspelt, it names only the first: correct it and run
again. It does the same when the report would be written over one of the files you gave it.

| option | meaning |
|---|---|
| `--help` | show the options |
| `--year` | required: count the activities of this year; for one across the new year [a rule says which year](#an-activity-across-the-new-year) |
| `--register` | required: the register of activities |
| `--out` | required: the folder the report is written to |
| `--programmes` | your programmes; with `--directions`, for the report of the year |
| `--directions` | the directions of your programmes |
| `--targets` | your targets, each with its year, if you have any |
| `--targets-of` | compare with the targets of this year instead ([below](#programmes-directions-and-targets)); without it, with those of `--year`, or with none when it has none |
| `--language` | the language of `report.wiki`: `en` (without it) or `uk` ([another one](#adding-a-language)) |
| `--rules` | the rules file, where you want other rules than the built-in ones |
| `--decisions` | a `differences.tsv` in which you wrote decisions |
| `--not-people` | a file of names that are not people, one a line |
| `--zone` | the time zone of the register's days, as `Europe/Paris`; `UTC` without it |
| `--cache` | the folder that keeps the wikis' answers and the edits picked from the files of edit history |
| `--keep` | use saved answers, however old, to repeat a count (see below); without it, answers older than a day are asked for again |
| `--no-history` | ask the wikis for every edit, and read no [files of edit history](#where-the-edits-come-from) |
| `--history-version` | the version of these files, as `2026-11`; the newest without it |
| `--no-replicas` | ask the wikis for everything, and read no [replicas of their databases](#on-toolforge-the-wikis-replicas) |

The program ends with status 0 when everything was counted, 1 when an activity could not be counted
(the report is then marked `incomplete`) or the run failed, and 2 when it was refused.

It logs in if you give it a bot password (`MEDIAWIKI4S_BOT_USER` and `MEDIAWIKI4S_BOT_PASSWORD`);
it needs none, but an account with higher limits reads faster. Never write a password into a file.

## Where the edits come from

Each month Wikimedia publishes files with the
[history of every edit](https://dumps.wikimedia.org/other/mediawiki_history/readme.html), without the
texts. The bot downloads the files it needs and reads the edits there, since to ask a wiki about each
article takes far longer. All else it asks the wikis:

| from the files | from the wikis |
|---|---|
| who edited an article in the activity's days, how much, and whether it was reverted | the articles of a category or a template, and who signed up |
| when such an article was begun | when an article was begun that nobody edited in those days |
| the edits with a hashtag | whether a page still exists, and its title now |
| the pages [proofread on a Wikisource](#a-proofreading-contest-on-wikisource), and by whom | the works that a contest's page links to |
| whether an editor whom you name [edited in those days](#did-the-people-you-name-edit) | an account's name now, when it was registered, whether it is a bot |
| | photos, and everything on Commons |

Three cases are read from the wikis alone, as with `--no-history`. `notes.txt` tells of each.
`report.wiki` tells of the first two, and only when some of the year's edits or pages proofread came from the
files:

- an activity that was not over at the end of the files' version, by the days counted where only
  [some of them](#an-activity-across-the-new-year) are;
- a wiki whose files are split by month, which are too large: Wikidata and English Wikipedia are such, as
  Commons is;
- a single article, when the files lack the size of a change to it.

Two things are in the files only. In the first two cases, and with `--no-history`, pages proofread are not
counted, and it is not checked whether the editors you name edited. `notes.txt` says so.

**The version.** The files are made anew at the start of each month and named by the month before: the
version `2026-11` came in the first days of December and has the edits to the end of November. So
an activity of December is read from the wikis until the version `2026-12` is there. For the last
count of a year wait for the version of its December, in the first days of January.

The month ends in UTC, and your days in your `--zone`. West of UTC an activity that ends on the last day of
the version's month ends after the version, so it needs the next one. East of UTC an activity that starts on
1 January begins in the old year by UTC, so the bot also needs the file of the year before.

A version shows the wikis as they were when it was made. An edit reverted later still counts, and one
whose author's name was hidden later does too. The bot takes the newest version that has the files of all
your wikis, one for the whole run, and says which as it runs. `notes.txt` and `report.wiki` name the version
when edits or pages proofread were counted from its files. When the files served only to check whether the
people you name edited, neither names it, so note it down from what the run says.

**The folder.** The files are kept in `$XDG_CACHE_HOME/mediawiki4s/dumps`, or in
`~/.cache/mediawiki4s/dumps` when `XDG_CACHE_HOME` is not set, each where the dumps' site has it:
`other/mediawiki_history/2026-11/ukwiki/2026-11.ukwiki.2025.tsv.bz2`. An older version of the bot kept them in
`mediawiki4s/history`, all side by side. Those are not read any more and never deleted: move each into its
place in the new folder, or delete it. A year of a large Wikipedia is some
hundreds of megabytes; a small wiki has one file for all years, of some ten megabytes. The bot says what it
downloads and how large it is, and downloads a file once. A new version is downloaded beside the old one, and
the bot deletes nothing. You can delete any file there: the bot downloads it again at the next run, **while
the site has it**. The site keeps only the newest two versions, so keep the files of a published report
([below](#the-final-count-and-the-same-figures-again)).

<a id="on-toolforge"></a>**On Toolforge.** [Toolforge](https://wikitech.wikimedia.org/wiki/Help:Shared_storage)
has the dumps in a folder, `/public/dumps/public`. When that is there, the bot reads the files from it,
downloads none and says so:

```text
the history files are those of the dumps in /public/dumps/public
edits are read from the history files of version 2026-11
```

Elsewhere the first line is `the history files are those of the dumps' site`. The page shows the first line
too, among what the bot said.

`MEDIAWIKI4S_DUMPS` names another folder laid out as the dumps' site is, on any computer, for the command line
and the page alike, and `MEDIAWIKI4S_DUMPS=site` takes the site although `/public/dumps/public` is there. A
folder is only read, and what it lacks is told and never downloaded instead. All else
still comes from the wikis.

A new version is copied into such a folder file by file. The bot passes over a version in which a year of a wiki
is seen to be missing, up to the version's own year, when an older version is whole, and says so.
**It cannot see** that a file is not all there yet, unless it is cut in the middle of the packed data, which
stops the run, or that a wiki split by month lacks a month. In the first days of a month compare the file's
size with the one at the [dumps' site](https://dumps.wikimedia.org/other/mediawiki_history/), or name the
version before with `--history-version`. A version that you name is taken as it is.

**How long it takes.** On 25 December 2026 a whole year of one large and one small wiki was counted
with nothing kept from before:

| | time |
|---|---|
| from the files | 15 min 27 s, of it 1.5 min for the download of 437 MB and 8.5 min for photo contests on Commons |
| with `--no-history` | 38 min 58 s |

The figures were the same but where an account that used a campaign's hashtag had been renamed since: the
files know it, and the hashtag tool has its old name.

**A repeat run is quick.** The bot keeps the edits it picked from the files in its
[cache folder](#what-to-look-at-first), and the next run with the same question reads those. With the files
downloaded and the wikis' answers kept, a run took 127 s, and 7 s when repeated. The question is the same while
the register's days, the lists (articles, accounts, works), the tags and the version of the files are. When one
of them changes, the files of that wiki are read again, which takes a minute or so for a large one: so does the
first run after a new version came out. The files of edit history have to stay in their folder: one that is
gone is downloaded again. It is the same question also when the same files are in another folder.

**What you may be told.** Each of these stops the run before anything is written, with exit status 2.
`run with --no-history to ask the wikis instead` ends each of them: that always works, but a campaign with a
hashtag may then have [fewer edits](#a-campaign-with-a-hashtag).

| message | what to do |
|---|---|
| `no history files of {wiki} at version {v}` | look first whether the wiki's name in the register is right; with `--history-version` the version may not be made yet, or the site may not keep it any more |
| `{file}: HTTP 503: run again` and the like | the site did not answer, or the download failed: run again |
| `{file}: the download cannot be written: …` | check that you may write in the folder of the history files and that the disk has free space, then run again |
| `{file} is not the file the site describes: another size or checksum` | run again |
| `damaged dump: {file}: …: delete the file …` | delete this file from the folder and run again; if the message comes back after the new download, use `--no-history` and tell the maintainers: the layout of the files may have changed |
| `the folder of the history files cannot be read` | make it readable |
| `the site lists no history files` | run again later |
| `MEDIAWIKI4S_DUMPS names no folder: {folder}` | correct the variable (a folder, or `site`), or unset it |

When the files are in a [folder of dumps](#on-toolforge), which the bot only reads, it says instead:

| message | what to do |
|---|---|
| `no history files of {wiki} at version {v} in the dumps in {folder}` | look first whether the wiki's name in the register is right, then whether the folder has the version |
| `{folder or file} is not there` | the folder is not one of dumps, is not mounted now, or a file was removed during the run |
| `the dumps in {folder} have no history files` | look whether it is the right folder |
| `{folder or file} cannot be read: …` | you may not read it, or the disk or the network behind it failed |
| `damaged dump: {file}: …: it may still be being copied: …` | run again later; if the message comes back the next day, use `--no-history` |

These only tell you something, and the count goes on:

- `{wiki}: its history files are split by month, so its edits are asked of the wiki`;
- `no activity was over by the end of the history files of version {v}: the edits are asked of the wikis`.
  Both may end with `pages proofread are not counted`, or, when the files were needed for the names alone,
  with `whether those named as editors edited is not checked`;
- `version {v} of the history files is passed over: the folder lacks files of {wiki} in it, and may still be
  being filled`: an older version is read ([above](#on-toolforge));
- `{wiki}: the edits that an earlier run picked from the history files are used`;
- `{wiki}: the edits picked from the history files cannot be kept: …` (the cache folder is full or cannot be
  written), and the same with `a history file changed while the files were read` or `a history file is gone or
  cannot be looked at since the files were read`: this count is right, and the next run reads the files again.

**What the files do not show**, beside what changed after their version:

- Who made an edit whose author's name is hidden. Nobody gets it.
- Edits deleted since, mostly with their page. No figure has them; the bot looks at them only to tell whether
  somebody you [named as an editor](#did-the-people-you-name-edit) edited at all. The files lack the page of some
  of these edits, most of them made in 2004 to 2007.
- A page that was deleted when the version was made, and has been restored since. Of a listed article the
  bot asks the wiki, but an edit with a hashtag on such a page is not found, and nothing tells you.
- A listed article restored only in part, when the files have others of its edits in those days: the
  restored ones are missing.
- An article whose history was merged with an older one's: the files have the older beginning. The wiki
  may give the day on which the later page was made.
- A listed article into which another page was merged after the version was made: the edits of the other page
  are missing, and nothing tells you.
- A listed article without a tagged edit that was deleted after the bot read the list, or after it kept the
  list in an earlier run: it still counts.
- A wiki whose files have a name that the bot does not know, as Wikitech and Test Commons: use
  `--no-history`.

## On Toolforge: the wikis' replicas

[Toolforge](https://wikitech.wikimedia.org/wiki/Help:Wiki_Replicas) has a copy of each wiki's database, a
replica, which answers in one question what takes the wiki hundreds. The bot reads there, for every wiki of the
register:

- accounts: when they were registered and whether they are bots;
- the pages of a category or with a template;
- the photos of a category and who uploaded them, unless the rules ask for a photo's author, who is named in the
  text of its page;
- what the files of edit history do not have, or all of it with `--no-history`: who began an article, the edits of
  the listed articles, every edit with a hashtag, and who still edited months later.

The files of edit history stay the first source of edits. All else comes from the wikis as before, also the log of new
pages, by which the bot tells who began an article in an activity of up to a month, and the edits of an article of
which a text was hidden, since a replica does not tell how long it was. Where this guide or a line of the run says
that the wikis are asked about edits, their replicas are asked instead.

**When.** On Toolforge the bot reads the replicas by itself, with the account that Toolforge gives each tool and
member (`TOOL_REPLICA_USER` and `TOOL_REPLICA_PASSWORD`, or the file `replica.my.cnf`). On your own computer it reads
them only through an SSH tunnel, which you open and describe in `MEDIAWIKI4S_REPLICA_TUNNEL`: a port for each wiki,
and one for Commons' links (with a `cohort` to follow, every wiki of the register), as `ukwiki=3307,commonswiki=3308,links.commonswiki=3309`. Open it with
`ssh -o ServerAliveInterval=30 …`, so that a broken connection is noticed within two minutes. The run then begins with

```text
accounts, categories, templates, who uploaded files and the edits that are not in the history files are read from the wikis' replicas
```

and `notes.txt` says so too. Without this line everything is asked of the wikis. `--no-replicas` turns the
replicas off; for the page, unset the tunnel's variable (on Toolforge the page has no way to
turn them off: count on the command line).

**A replica is a little behind its wiki**, mostly by seconds. The bot asks how far and takes the answers to be
that much older, so an activity that ended an hour ago is `Not final` when the replica is two hours behind.

**When one does not answer**, or is more than a day behind, the run stops with status 2 and writes nothing. It never
goes on with the wiki instead: nobody could tell then where a figure came from. What was read is kept, so the next run
goes on from there. The message begins with `the replica of {wiki} cannot be read` and says why:

| message | what to do |
|---|---|
| `no port for {host} in the tunnel: open one with ssh …` | open the tunnel with this port too and add it to the variable |
| `cannot reach {host}` | look whether the tunnel is open and the wiki's name in the register is right; on Toolforge, run again later. A private wiki has no replica, and one with an unusual database name, as Wikitech, is not found: use `--no-replicas` |
| `the query of … was stopped by the server` or `the connection ended …` | a query took over 10 minutes, or the connection broke: run again |
| `it is {n} hours behind the wiki` | run again later |
| `MEDIAWIKI4S_REPLICA_TUNNEL does not read …` or `no account found: …` | correct the variable, or give the account |

`--no-replicas` helps with each of them. Answers of the replicas and of the wikis are kept apart, so with it the
bot asks the wikis anew. To [repeat a count](#the-final-count-and-the-same-figures-again) with `--keep`, describe the
same tunnel as before; it need not be open while every answer is kept.

**What a replica does not show:**

- an account that was blocked with its name hidden: nobody finds it there, so when it was registered is not known;
- a page deleted since: its edits with a hashtag are not found, and nothing tells you;
- in a category of another wiki than Commons, a photo of Commons that was renamed there since: the wiki still shows it
  by its old name, and the replica does not, so it is not counted. `notes.txt` counts it among the pages without a
  file.

## The register

A table with tabs between the columns, saved from a spreadsheet as TSV (tab-separated values). The
bot finds the columns by their names in the first line, so you may reorder them or add your own.
Save this file, and every other that you give the bot, as UTF-8: it refuses one that is not and says so.
Where your spreadsheet offers no such choice, open the saved file in a text editor and save it as UTF-8.
Lines that start with `#` are skipped. A made-up year:

```tsv activities.tsv
activity	name	programme	start	end	wiki	source	value	counts	cohort	within
photos	Example photo contest	contests	2025-03-01	2025-03-31	commons.wikimedia	category	Example photo contest 2025			
photos-national	National part	contests	2025-03-01	2025-03-31	commons.wikimedia	category	Example photo contest 2025 national			photos
marathon	Example marathon	community	2025-01-25	2025-01-31	en.wikipedia	template	Example marathon 2025	auto	yes	
marathon					en.wikipedia	people-page	Project:Example marathon/Participants			
marathon						accounts	signed-up.txt			
training	Example training	education	2025-04-12	2025-04-12		typed	25	non_editors		
training						typed	2	organisers		
proofreading	Example proofreading contest	community	2025-05-01	2025-05-14	en.wikisource	accounts	results.txt	editors		
proofreading					en.wikisource	proofread	Project:Example proofreading contest/Works			
winter	Example winter contest	community	2024-12-10	2025-01-20	fr.wikipedia	category	Example winter contest	auto		
```

One row is one **source**. An activity with several sources has several rows with the same
`activity`; `name`, `programme`, `start`, `end`, `cohort` and `within` may stay empty after its
first row.

| column | meaning |
|---|---|
| `activity` | a short id, the same on each row of the activity; it cannot start with `#` |
| `name`, `programme` | the shown name, and the id of the programme it belongs to |
| `start`, `end` | the first and the last day, both included, as `2025-03-01` |
| `wiki` | `en.wikipedia`, `commons.wikimedia`, … |
| `source`, `value` | what to read, below |
| `counts` | for pages `created`, `improved` or `auto` (empty is `auto`); for `hashtag` empty, or `sources` to count [the sources added](#the-sources-that-tagged-edits-added); empty for `proofread`; for people empty when they signed up, `editors` when they are [known to have edited](#a-contest-with-a-results-table); for a typed number what it counts |
| `cohort` | `yes` to tell [how many of its editors still edit](#who-still-edits) months later |
| `within` | the activity this one is a part of |

| `source` | `value` | gives |
|---|---|---|
| `category` | a category, without its subcategories | its articles (a talk page stands for its article), or its files |
| `template` | a template | the articles that carry it, or whose talk pages do |
| `people-category` | a category of user pages | accounts that signed up, or editors |
| `people-page` | a page | accounts whose user or talk page it links to: they signed up, or are editors |
| `hashtag` | a hashtag, as in `#ExampleWeek2026` | the edits whose summary has it, the accounts that made them and the articles, [below](#a-campaign-with-a-hashtag) |
| `proofread` | a page of a Wikisource that links to the works, or `*` for any work | the pages that the activity's editors proofread, [below](#a-proofreading-contest-on-wikisource) |
| `accounts` | a file beside the register, one name a line | accounts that signed up, or editors |
| `typed` | a whole number | a count you enter by hand, for what `counts` names |
| `wlx` | the page of a contest's statistics that the tool wlx writes, with `wiki` `commons.wikimedia` | the objects that a photo contest pictured, and those pictured for the first time, [below](#the-objects-of-a-photo-contest) |

`auto` means: an article begun during the activity's days is created, one begun before is improved.
A typed number may count `editors`, `new_editors`, `non_editors`, `pages_created:wikipedia`,
`pages_improved:wikipedia` (or another project), `files`, `objects`, `objects_first`, `organisers`,
`partnerships`, or a measure of your own such as `course_completed`. `edits`, `edits_with_sources` and
`sources_added` are counted for a hashtag only, and `pages_validated:wikisource` for a `proofread` row only. A typed number is added to what the bot finds for
the same activity, so type only what it cannot find. Two things cannot be typed beside a row that finds them, and a
register with both is refused: `pages_created:wikisource` beside a `proofread` row, and `objects` or
`objects_first` beside a `wlx` row. When you type `editors`,
type `new_editors` too, `0` when there were none: without it the activity's new and returning editors are not
known, and their cells are empty.

When an activity has parts (`within` names it), a number typed for the whole stands in the place of what the
bot found for its parts, in the exact count of people and in the year's totals of pages, files and objects: so
type for the whole also what only its parts have.

### A contest with a results table

Some contests publish only a table of results: you know who took part, but no category or template lists
the pages. Name these people in a row with `counts` `editors`, as `proofreading` does above
with the file `results.txt`:

```text results.txt
ExampleUser
Third example
```

- Each of them is an editor, also when the bot finds no work of theirs: the rule `improved` is not asked.
  An account that is named and has works too, or that signed up too, is one editor. In the exact count
  of the year it is one person, whatever else it took part in.
- `wiki` is where the bot looks up who is new and whether they edited, so give the wiki they worked on, for a
  file of accounts too. Without any wiki in the activity it is not known who is new: they count as
  returning, and `notes.txt` says so. (For accounts of a file that only signed up, nobody is looked up on the `wiki` of the row.)
- If the page or the category with the names is on another wiki than their work, put the names into a file.
- A `people-page` gives everyone whose user or talk page it links to, the jury and the organisers too. Use a
  file when it names others than the editors.
- Such an editor cannot be left out by a row of the decisions: take the name out of the list.
  `--not-people` leaves an account out of all activities. IP addresses are left out anyway, and so are bots
  with a bot flag, but only where the activity has a wiki to look them up on: give the row its `wiki`, or
  name the bot in `--not-people`.
- Do not also type `editors` for the people you name: a typed number is added to them.
- `notes.txt` says how many of an activity's editors were named so.

#### Did the people you name edit?

The bot looks in the files of edit history whether each of them edited the wiki in the activity's days: any
edit, on any page, a talk page too. **They count either way.** `notes.txt` gives the numbers, and
`local/differences.tsv` the names, under the rule `named`. Each sentence ends with the number of people:

| `notes.txt` says | what to do |
|---|---|
| `Named as editors and without an edit on the wiki in the activity's days, as far as the history files show (they leave out hidden names)` | look whether the name is misspelt, the wiki or the days are wrong, or they worked on another wiki. If they did not take part, take the name off the list |
| `Named as editors, whose only edits on the wiki in the activity's days were deleted since, mostly with their page` | they did edit; decide whether that is to count |
| `Named as editors and without an edit on a page of the works in the activity's days, as far as the history files show (they leave out hidden names and may lack a page's title)` | in a [proofreading contest](#a-proofreading-contest-on-wikisource): look whether the page you gave links to all works |
| `Named as editors, whose only edits on pages of the works in the activity's days were deleted since, mostly with their page` | as the second |
| `Whether those named as editors edited was not checked`, maybe with `for some of them` | the files were [not read](#where-the-edits-come-from) for that wiki, or the names have no wiki, or it is Commons |

- With the rule [`year` = `days`](#an-activity-across-the-new-year) these notes say `on the days counted` in
  place of `in the activity's days`: somebody without an edit in one year may have edited in the other. Look at
  the reports of both years before you take a name off the list.
- To leave somebody out take the name off the list. In `differences.tsv` a `decision` on such a row is
  refused; a `reason` alone may stay as your note.
- With names on several wikis an edit on one of them is enough.
- For this check a run needs the files of the wiki of the names, also when the activity has no other rows.
  Where a wiki has none the run stops with `no history files of {wiki} …`, and `--no-history` goes on
  without the check.

### A proofreading contest on Wikisource

On Wikisource people proofread the scanned pages of a work, and the wiki keeps the level of each page:
without text, not proofread, problematic, proofread, validated. A `proofread` row counts the pages that the
activity's editors raised to proofread. The made-up contest above has two rows:

- **who took part**, here the file `results.txt` with `counts` `editors`. A category or a hashtag will do too,
  or a template on another wiki than Commons: any row that names or finds editors. The bot does not take
  everybody who proofread for a participant, so without such a row the register is refused.
- **which works**, here the page `Project:Example proofreading contest/Works`. Give the page that has the
  links to the works (their `Index:` pages). That is often not the contest's main page but one of its
  subpages, or the page of results. Give several `proofread` rows when several pages have links. For a contest
  open to any work write `*`.

What counts:

- A page counts when one of the editors raised it to proofread in the activity's days, from a lower level or
  from none. It counts **once**, however often it was lowered and raised, and once in the year.
- The levels are taken as they were saved. A raise that somebody reverted later still counts, and an undo that
  brings back "proofread" counts for whoever made the undo.
- Where a wiki's files are split by year, the bot does not read earlier years than the activity's, unless another
  activity or cohort of the run needs them; the figure may then be more exact. A page that was
  proofread in one of those and is saved as proofread again may then count again; with the rule `year` = `days` it
  may count in both years. `notes.txt` tells how many pages may be such.
- The figure is `pages_created:wikisource`, and it is in the totals. Do not type that number too for the same
  activity: the register is then refused.
- Pages raised to **validated** are a figure of their own, `pages_validated:wikisource`, shown for the activity
  and never added to anything. One counts only if the files tell which level it had before.
- A page that an editor left at **problematic** does not count. Some contests count such pages by hand, so
  `notes.txt` tells how many there are: brought to that level by an editor in the days counted, still at it when
  these end, whoever saved them last, and not among the pages proofread or validated.
  A page whose earlier edits tell no level is told here too, though it may have been at problematic before.
- A page proofread before the first day does not count.
- Only a contest that began on **3 December 2021** or later is counted. The levels are read from the tags of the
  edits, which the Wikisources have had since the day before. For an earlier contest take the number from its
  results: a row `typed` with `pages_created:wikisource` in place of the row `proofread`.
- Bots and the names in `--not-people` are left out, and so is whoever only signed up.

**Beside a published total** the figure can be lower. Such totals often add the validated pages to those
proofread, and a jury may count pages left at problematic, or some proofread just before the first day.

What `notes.txt` says of it:

| `notes.txt` says | means |
|---|---|
| `Pages proofread: from the edit history files of version {v}, without pages deleted since and hidden names.` | where the figure comes from |
| `Pages proofread were not counted: only the edit history files tell of them, and they were not read for this activity` | the activity's cell is empty: the files were not read, as with `--no-history` or for a contest not over by the end of their version. The year's figure is marked incomplete. When the activity has two Wikisources and only one was not read, its cell is empty too, and the year has the pages of the other |
| `Pages proofread are not known: the activity began before 3 December 2021, and the edits of Wikisource tell the levels of pages only since 2 December 2021` | the activity's cell is empty and the year's figure is marked incomplete, whatever the files have. Those of its pages that the later days tell are in the year's figure |
| `Line {n} of the register: {wiki} has no proofreading (the extension ProofreadPage is not installed there), so the pages proofread are not known` | the activity's cell is empty and the year's figure is marked incomplete: check the row's wiki |
| `Line {n} of the register gave nothing: check its wiki and value.` | the page links to no work: give the page that does |
| `Pages counted as proofread whose earlier edits tell no level, so that they may have been proofread before the activity` | they count; look at them when they are many |
| `Pages saved as validated with no level known before, by their first edit or after edits that tell none, not counted as validated` | they are in neither figure |
| `Pages that editors left at "problematic", not counted as proofread` | if the contest's rules count them, add them in your own text: the register does not take a typed `pages_created:wikisource` beside a `proofread` row |
| `Pages raised only by people who signed up and are no editors by another row, not counted` | name these people with `counts` `editors` if they took part |
| `Editors who are bots on the Wikisource` | with the number of pages that only they raised, which do not count |

### The objects of a photo contest

In a contest such as Wiki Loves Monuments each photo names the monument or the natural site that it shows.
For some of these contests the scalawiki tool `wlx` publishes a page of statistics on Commons, with a table
of the regions, a row `Total` and columns for each year. A `wlx` row reads the totals from that page:

```text
photos					commons.wikimedia	wlx	Commons:Wiki Loves Monuments in Exampleland/Statistics
```

- `objects` is the total in the column `2025 Objects`, and `objects_first` the one in `2025 newly pictured`.
  The year is that of the activity's last day.
- **The contest needs such a page.** Without one, leave the row out and type `objects` and `objects_first`
  in `typed` rows. An activity with a `wlx` row cannot have them typed too: the register is refused.
- The page has `newly pictured` for its newest year only. For an earlier year `objects` is counted, and
  `objects_first` is not known and is marked incomplete. So make the final count before the next year's
  contest is on the page. For an earlier year replace the `wlx` row with typed ones when you know both numbers.
- The bot takes the published total as it is and adds up no regions. When the wiki has no such page, or hides its text, or the
  page has no such table, no single row `Total`, or a total that is not a whole number, both numbers are not known
  and are marked incomplete, and `notes.txt` says why. While the contest goes on, its year may not be on
  the page yet; `notes.txt` says that too.
- `notes.txt` links to the exact revision of the page that was read and gives its time. When that revision is
  older than the end of the contest, the activity is not final: wlx has to write the page again. "Final" goes
  by the last save of the page, whoever made it: somebody's small edit after the contest looks the same as new
  numbers. So check that wlx wrote the page after the contest.
- The bot keeps the page it read for a day, as every answer. After wlx has written the page again, run a day after your last run,
  or with an empty folder in `--cache`.
- The page has numbers and not the objects themselves. So one page and year is counted once in a total,
  however many activities have it, and the numbers of two pages are added: an object on both counts twice.
- An activity `within` another is not added to it here either, since a page's number does not tell which
  objects are the same. Where the whole has a number of its own, from its `wlx` row or typed, the total has
  that one alone; the part's own line, and the row of its programme when the whole is in another, keep the
  part's. The report names a part's number that was not added to one from a `wlx` row. Where the whole has no
  number, the numbers of its parts are added, and marked incomplete when its page does not tell its own. This
  goes for `objects` and for `objects_first`, each by itself.
- The row gives no files and no editors. Those come from the contest's category on Commons, in a row of its
  own.

### A campaign with a hashtag

Some campaigns ask for a hashtag in the edit summary and use no category or template. Give a `hashtag`
row the wiki and the tag, `counts` empty, and **add a row with whoever signed up** (`people-page`,
`people-category` or `accounts`) if there is a list:

- Every edit with the tag is found in the [files of edit history](#where-the-edits-come-from), whoever made
  it. The figures may be higher than those of the [hashtag tool](https://hashtags.wmcloud.org/), which
  misses edits. An edit whose summary is hidden is not found.
- Where the bot reads neither the files nor [the replicas](#on-toolforge-the-wikis-replicas), it [goes by the tool](#without-the-files-by-the-hashtag-tool).
- The tag is found whole and in any case: `#ExampleWeek` is not found in `#ExampleWeek2026`. It is `#`, then
  letters, digits or `_`, and not digits alone. Tell participants to **put a space before it**: a tag glued
  to a word (`sources#ExampleWeek`) is not found, and nothing tells you of it.
- A tag that nobody typed as one does not count: in the heading of the edited section, which the wiki
  writes into the summary by itself (`/* #ExampleWeek */ reply`), in the target of a link
  (`[[Page#ExampleWeek]]`, `[[#ExampleWeek]]`) or in an address (`https://example.org/#ExampleWeek`). One
  typed beside these does, and so does a link's label (`[[Page|#ExampleWeek]]`).
- Whoever made a tagged edit is an editor, however small the edit: the rule `improved` is not asked. An
  edit that was reverted, or that undoes another, makes nobody an editor.
- To leave an editor by a hashtag out of one activity, write a decision `leave-out` for the rule `tagged` in
  [the differences](#working-with-differencestsv). When the table has no row for them, add one with
  `activity`, `rule`, `account` and `decision`, and give the file with `--decisions`. `--not-people` leaves an account out of all activities.
- An article with such an edit counts as `auto` says: created if it was begun during the activity's days,
  by whomever, else improved. One that another row lists counts as that row says. An edit of another
  page, a talk page too, is an edit and no article.
- The number of the edits is the figure `edits`, of this activity only: the year does not add it up. It has
  every edit of a person with the tag, the reverted ones too; `notes.txt` says how many were reverted.
- IP addresses and temporary accounts are no editors, and their edits are not in the figure. `notes.txt`
  tells how many were left out: from the files the number of their pages, by the tool that of the
  addresses.
- On Commons a tagged upload is an edit, not a file of the activity: list the files by a category. A gallery
  is an edit too, and no article.

#### The sources that tagged edits added

Some campaigns, such as [#1Lib1Ref](https://meta.wikimedia.org/wiki/The_Wikipedia_Library/1Lib1Ref), ask
for one thing: add a source. With `counts` `sources` in the `hashtag` row the bot reads the text of each
article before and after each tagged edit and compares them:

```tsv
activity	name	programme	start	end	wiki	source	value	counts	cohort	within
week	Example week	content	2026-02-19	2026-03-11	en.wikipedia	hashtag	#ExampleWeek	sources		
```

- `edits_with_sources` is how many edits added a source to an article that was there before, and
  `sources_added` how many new sources they added. Like `edits`, both are the activity's own and never
  added up to the year. Edits that were reverted, or that undo another, are in neither.
- **A source is** a footnote with a text of its own; an entry of a section of literature or sources; or an
  entry of a section of external links that describes a printed work (a template for a book or an article,
  an ISBN, or pages). The same text in several footnotes is one source. A footnote of a group
  (`<ref group="note">`) is a comment and no source.
- An edit that only cites once more a source that the article had already is one that added a source, but adds
  no new one. Where one source took another's place, nothing was added.
- An edit that only added another external link is not counted; `notes.txt` says how many there are.
- **Articles begun with a tagged edit** are in neither figure: `notes.txt` gives their number and that of their
  sources.
- An edit of which a text is hidden or was deleted is not checked, and `notes.txt` says how many there are.
- The headings of these sections are known in English and Ukrainian, on the wikis of these languages. On
  another wiki only footnotes are found, and `notes.txt` says so. A source under a heading that the bot does not know, or
  behind markup that is never closed, is missed.
- What an edit moved or marked otherwise may be told as added: entries whose section got a heading that the
  bot knows, for example.
- The texts stay in the [cache folder](#what-to-look-at-first), about 1 MB for a hundred edits.
- Templates are read as they are written: a source that a template brings by itself is not seen.

Everyone with a tagged edit stays an editor. Who would not be one if only edits with a source counted is in
`local/differences.tsv`, under the rule `tagged`. To count only those, set the rule:

```tsv
rule	scope	value	compare
tagged	week	source	
```

Then an account is an editor by an edit that added a source, began an article with one, or could not be checked.

In two rounds of a campaign on the Ukrainian Wikipedia in 2026 nine tagged edits of ten that stood added a
source. Of 50 of these taken at random none was wrong; all 99 that the bot took for having no source were
read too, and 3 had one ([how it was measured](../../docs/superpowers/specs/2026-12-26-added-sources-design.md#measured)).

#### Without the files: by the hashtag tool

For an activity that is read from the wikis:

- The edits are read from the contributions of each account that signed up or is named as an editor and of
  each that the tool names. The tool misses edits, whole days of them too, so it tells only whose edits to
  read. The bot sends it the tag, the wiki and the days, nothing else.
- Somebody who did not sign up and edited only while the tool was down is not found, nor are the edits of
  an account that was renamed since, when only the tool names it.
- `notes.txt` says how many of the edits the tool does not have under the account's name. The true number
  can be higher. Such an edit was made while the tool was down, or the account was renamed since and the
  tool has it under the earlier name.
- When the tool is down the activity is not counted, and the others are. The console and `notes.txt` then say
  `HashtagToolNotAnswering` with the HTTP status or the kind of failure, as in
  `HashtagToolNotAnswering(502)`, or `HashtagToolAnswerNotRead` when it answered with something else than
  its list. Run again later.

The accounts file of the marathon above:

```text signed-up.txt
# one account a line
ExampleUser
User:Another example
```

A name may be written with or without the prefix of a user page, here, among the names that are not people
and in your decisions. `User:` is always understood. When a name has another prefix (`Benutzer:`,
`Користувачка:`), the bot asks the wikis of the register what they call their user pages and takes it off.
`notes.txt` says how many names still have a prefix that none of them knows: these are taken as written.
Two decisions that differ for one account, written with and without its prefix, stop the run.

And the names that are not people, for `--not-people` (bots with a bot flag are left out anyway):

```text not-people.txt
# accounts of a tool
ExampleTool
```

## Programmes, directions and targets

For the report of the year the bot needs to know how your programmes are grouped, and the
coefficients by which your organisation takes off people counted twice. If you use none, leave the
cells empty: nothing is taken off then. Write a coefficient with a point, from 0 to 1. Each file
needs all its columns, but `section` may be left out; you may add your own.

```tsv programmes.tsv
programme	name	direction	overlap	section
contests	Photo contests	content		Contests and campaigns
marathons	Article marathons	content		Contests and campaigns
community	Community	content	0.8	
education	Education	learning		
```

`programme` is the id that the register uses (it cannot start with `#`), and `overlap` the coefficient
for the sum of the programme's editors.

`section` is the part of your own report or grant in which the programme stands. The activities are shown
under their directions, and in each under its sections, in the order in which the file first names them; a
programme without a section stands after them under its own name. So above *Community* comes *Contests and
campaigns*, with the activities of two programmes. In a direction without sections they are shown by programme.
A section changes no figure and has none of its own, since the same people may be in several activities: only
the number of its activities stands beside it.

```tsv directions.tsv
direction	name	people	organisers	partnerships	partnerships_to
content	Content	0.9	0.5	0.5	10
learning	Learning				
```

`people`, `organisers` and `partnerships` are the direction's coefficients, and `partnerships_to`
what partnerships are rounded to (10 when empty).

```tsv targets.tsv
year	metric	programme	target	basis
2025	participants		1000	
2025	new_editors		200	exact
2025	pages_created:wikipedia	community	100	
2025	pages:wikipedia		900	
2026	participants		1200	
2026	new_editors		250	exact
```

`year` is the year that a target is for, of four digits, and every row needs one; a year may have one target
for a metric and a programme. A file made before there was this column is refused: put `year` first in its
header and the year first in every other line, each with a tab after it.

`metric` is one of those a typed number may count (not a measure of your own), or `participants` or
`returning_editors`. It may also be `pages:{project}`, as in `pages:wikipedia`, for a plan that sets one number
for the pages created and improved together: what is reached is the two added up. Only a target can have it, not
the register. An empty `programme` stands for the whole organisation. Any other must be in
`programmes.tsv`, in the rows of every year: when you take a programme out there, take its old targets out
too, or no year can be counted. `basis` says which figure of people the target is compared with: `method`
(also when empty), your organisation's method, or `exact`, the exact count.

The target of a programme is compared with everybody who took part in that programme, also in an activity
that is `within` one of another programme and so counts in the year's totals there. Say a national contest had
138 participants, and 124 of them are also in the international contest that it is a part of, in another
programme. With a target of 150 the national programme has reached 138, which is 92%. The page says that 124 of
them count in the year's totals under the other programme. So the figures beside the programmes' targets may
add up to more than the whole organisation has. When the international contest only types a number, say 100
editors, no more than 100 are told to count there, however many the national one found: the year's totals have
the 100, and a note tells that the typed number is lower than what was counted for its parts. The totals of the
year and of the directions have each activity once, as below, and a part of an activity in the *same* programme
is not added there either.

A report is compared with the targets of its own year. With the file above the report of 2025 has four
targets and that of 2026 two. The report of 2027 has none and says so: the bot never takes another year's by
itself. To see how 2027 does against the targets of 2026, add `--targets-of 2026`, or choose them on the page
beside *Count*. The report then says at each place of which year the targets are. A year that has none in the
file is refused before any wiki is asked.

People are counted in three ways, side by side:

| figure | how |
|---|---|
| sum | the figures of the activities added: whoever took part in two is counted twice |
| method | an estimate, as many organisations make it: each programme's editors multiplied by `overlap`, then each direction's people by its coefficient and rounded to tens |
| exact | each account once in the whole year, and beside the accounts the people you typed in |

An activity `within` another is not added again, also when the two are in different programmes: the
figures of the other should have its people already. Those whom the other lacks, such as the editors of a
hashtag week within a month that has only a list of who signed up, are in the exact count of the year but
not in its sum or its total by the method, so the exact count can be the higher one. The report says how many
they are. The figure that a target of the part's own programme is compared with has them, as above, unless
the part is within an activity of that programme that lacks them too. A number
typed for the part is not added to the totals of the year: it should be in the other's number. When the
other has no such number, or a smaller one, the report says that the year lacks it. The figure that a target
of the part's own programme is compared with has the number, unless the part is within an activity of the
same programme that lacks it: the report says that too. What you type in is matched to no account or page.
For the objects of a photo contest see [above](#the-objects-of-a-photo-contest).

## Comparing with the report you published

The page can set the report that you published for a year beside the bot's count of that year. It tells what
does not add up inside the report, what differs from the count, and what only one of the two has. The bot
changes neither your report nor its count, and a count never reads the published report. Only the page does
this: the command line has no option for it.

### Reading the report

1. Give the address of the year's report under *Settings*, in the field *Address of the report of* the year.
   It must be a page of a Wikimedia wiki, such as Meta.
2. Open *Results*, choose the year and open the tab *Compared with the report*. It is there also for a year
   that the bot has not counted: it then shows only what the report tells by itself.
3. Press *Read the report*. The bot reads the page and then the Google sheets that the page links to. This may
   take a few minutes, and you can open other tabs meanwhile. Nothing is read before you press.

The bot can read two forms: the yearly report of a Community Fund grant on Meta, which has the year's totals,
and a spreadsheet with a row for each programme under its directions, with the totals named "Preliminary
total", "Total" and "Grand total". For any other report [fill in the table
yourself](#the-table-of-published-figures).

**What the sites are told.** The wiki is asked as in a count, with the contact that you set, if any. Google is
sent the address of the sheet and the bot's name with this project's page as the contact: never your own
contact, and nothing of your files. The bot does not sign in, so it reads only what is public.

**A sheet with its comments.** Google's public link leaves out the comments of cells, which often explain a
number. To have them, open the spreadsheet in Google Sheets, choose *File*, *Download*, *Microsoft Excel
(.xlsx)*, and put the file into your folder. Then choose it in the tab under *Where to take the spreadsheet*
and read the report again. From then on the file is read in place of the sheets that the page links to, and
Google is not asked. The page of the report is still read from the wiki. A tab of the file is read only when
its name has the year. Download the file again when the spreadsheet has changed. The bot keeps a comment
without who wrote it, and puts `…` in place of the full names of people whom the file lists; a first name
alone may stay. A column "Comment" of the sheet is read either way.

**Reading again.** *Read again* tells which figures are not as before. It asks first when you changed the
table by hand, since a new reading replaces your corrections; when figures by programme were there and none
came; and when the file of matched names would have to be changed too, but has a mistake or columns of your
own. Until you say *Keep what was read*, nothing in your folder changes. When there is nothing to ask, what
was read is saved at once.

### What the page shows

- **Not read, or good to know:** what the bot could not read in the report or left out, each with its place
  and why. It never guesses a number. Where something was not read, it does not look for differences that
  depend on it.
- **Names in the report that are not among yours:** see [below](#matching-names).
- **In the report itself:** a total that is not what its rows make, with the rows it leaves out or takes away
  where that can be told; another coefficient than in your `directions.tsv`; the page and the spreadsheet with
  two numbers for one thing; people whose parts do not make the whole.
- **The report and the bot's count:** two different numbers, or a programme or a number that only one of the
  two has. People are compared by [your organisation's method](#programmes-directions-and-targets), pages and
  files for the year and for each programme. The published targets are compared with `targets.tsv` here too;
  those that the file lacks have a list of their own.
- **Small differences** are folded, not left out. A difference is measured by its share of the larger number:
  against the count and the targets it is small below 10 % (101 and 109, but not 1 and 9), in the report
  itself below 1 %, since those numbers should fit exactly. What only one side has is never small, unless it
  is 0.
- **The report beside the count:** all results in one table. *No number found in the report* does not say that
  the report has none: the bot may not have been able to read it, or it stands under a name that you have not
  matched.

**A difference does not say who is right.** The count may lack an activity that is missing in the register,
and the report may have been made by another rule. Look at both before you correct either. When the page finds
no difference, that holds only for what it could compare.

The comparison goes by the saved report of the year. Without `programmes.tsv` and `directions.tsv` only the
report itself is checked.

**Explaining a difference.** Press *Explain…* and write why the numbers differ. The difference then stands
under *Explained* with your reason. It comes back when one of its two numbers changes, in the report or in the
count. *Take the explanation back* brings it back too.

### Matching names

The report may call a programme otherwise than your `programmes.tsv`. Equal names are matched by themselves;
for each of the others the page asks which of your programmes or directions it is, or whether it is none of
yours. Until you say so, its figures are compared with nothing. *Matched names* has what you said, to change
it or take it back.

A match holds for the reports of all years, and the page tells which other years a change concerns. Directions
that a sheet gives no name are called by their order, "direction 1", and that of one year is not that of
another, so you match them once for each year. When a new reading finds other rows under such a direction, its
match is dropped, with those of the programmes in it that nothing else tells apart, and the page names them.

### The files

All are in your folder:

| file | what it has | may you change it? |
|---|---|---|
| `published-{year}.tsv` | the published figures | yes, [see below](#the-table-of-published-figures) |
| `published-{year}.json` | when and where they were read, what was not read, and the table as the bot wrote it | no. Without it the bot does not know what was not read, and finds nothing in the figures of a spreadsheet until you read the report again |
| `published-names.tsv` | the matched names of all years | yes, [see below](#the-table-of-matched-names) |
| `published-explained.tsv` | the explained differences of all years, with their numbers and your reasons | the reasons, yes; the rest is how the bot knows a difference again |

The file that you chose for the spreadsheet is kept [in `project.json`](#the-settings-in-projectjson). The
page saves no match or explanation into a file that has columns of your own, since they would be lost, or into
one with a mistake; it tells you so. None of these files may be a link.

Do not delete `published-{year}.tsv` to read the report anew: press *Read again*. Without the table the bot
cannot tell whether the rows are the same, so it drops the matches of directions without a name in that year,
and of programmes in them, and you match them anew.

If the bot is killed while it saves a reading, each file is still whole, but they may not fit together:

- the matches of directions without a name, and of programmes in them, may be gone. These names then wait
  again among those that are not yours, and you match them anew;
- the page may say that the table was changed by hand though you did not touch it. Read the report again;
- a hidden file whose name ends in `.part` may stay. You can delete it when the bot does not run.

### The table of published figures

`published-{year}.tsv` has a row for each published figure. It comes from reading the report, and you may
correct it, or fill it in yourself for a report that the bot cannot read. This one is made up:

```tsv published-2025.tsv
part	level	name	direction	metric	figure	place	comment	sums	times
result	year			editors	270	2025 Results!C2			
result	direction	Example contests	Example contests	editors	270	2025 Results!C7		Preliminary total	0.9 to 10
result	rows	Example contests	Example contests	editors	300	2025 Results!C6		Example photos; Example articles	
result	programme	Example photos	Example contests	editors	200	2025 Results!C4	with the workshops		
result	programme	Example articles	Example contests	editors	100	2025 Results!C5			
target	year			pages:wikipedia	900	2025 Plan!D2			
```

| column | |
|---|---|
| `part` | `result` or `target` |
| `level` | `year`, `direction`, `programme`, or `rows`: the sum of a direction's rows before its coefficient |
| `name` | the programme or direction as published; empty for the year |
| `direction` | the published direction that a programme stands in, empty where it is not known; for a direction its own name, which you may leave out; empty for the year |
| `metric` | a metric as in [`targets.tsv`](#programmes-directions-and-targets), `pages:{project}` too |
| `figure` | a whole number |
| `place` | where it was read: the table and its row, or the cell |
| `comment` | what is written beside it, on one line |
| `sums` | for a total, the rows that it adds, with `;` between them and `-` before one that it takes away; for a direction it may be the row "Preliminary total" alone, as in the sheet; empty when not known. In a name, put `\` before a `;`, a `\` or a `-` that begins it |
| `times` | the coefficient of that total and what it is rounded to, `0.9 to 10`, or one of the two |

You may change any cell, but the header needs every column. A row that does not read, and a figure given
twice, is told with its line.

**When you correct a figure** that the bot read:

- of a spreadsheet: the differences that used this figure go, and all others stay. What the corrected figure
  makes instead is not looked for, since the bot knows what was not read only of the table as it read it;
- of the report's page: it is compared at once as you corrected it.

New differences in the spreadsheet are found only by a new reading, which replaces your corrections. So
correct the published spreadsheet itself, if it is yours, and read it again.

**When you fill in the table yourself**, leave `place` empty or write a place in your own words, such as
`page 4`. A cell such as `2025 Results!B5` tells the bot that the figure was read from a spreadsheet, and
without a reading it finds nothing there.

### The table of matched names

The page writes this file for you. `published-names.tsv` says which published name is which of yours. Equal
names need no row; capital letters, spaces and quotation marks make no difference.

```tsv published-names.tsv
name	direction	programme
Example contests		direction:content
Example trips		direction:-
Example photos		contests
Example articles	Example contests	marathons
Example grants		-
```

`programme` is the id of a programme in `programmes.tsv`, or `-` for none of yours. For the name of a
direction it is `direction:` and the id from `directions.tsv`, or `direction:-` for none of yours. A name that
covers several of your programmes has a row for each: their pages and files are added, their people are not
compared. `direction` is the published direction that the programme's name stands in, for a name that stands
in two; empty, the row holds for any. The column itself must be there. A name that nothing tells apart is
matched with nothing and told.

Directions that a sheet gives no heading are called `direction 1`, `direction 2` and so on, in their order,
and need a row each. The page writes them with their year, `direction 1 (2025)`. A plain `direction 1` that
you type yourself holds for every year, and is dropped for every year when a new reading of one finds other
rows under it.

### What the bot cannot read

- **What is not public.** A sheet that asks to sign in is told and left out.
- **One tab for the results and one for the targets.** When several tabs could be the year's, the one that the
  page links to is read, else none, and that is told. When a linked tab could not be had, no tab of another
  document is read in its place.
- **One year:** a page whose title names another year than the one asked for is refused, and so is one that an
  address leads on to.
- **Limits:** a sheet or file of at most 10 MB, unpacked 50 MB a part and 100 MB together, a tab of at most
  50,000 cells, 30 seconds for the page and for each sheet, 20 linked tabs, and about three minutes for all.
  What is over a limit is told as not read.

## The budget beside the activities

The page can keep your budget beside your activities: line by line, what you asked for, what was granted and
what was spent, by the financial report of the year or [during the year](#what-was-spent-during-the-year) by your
payments. It says what does not add up, and leads from a line to the
activities that it paid for and back. The bot reads spreadsheets; it writes to none, and to no accounting
program. Only the page does this: the command line has no option for it.

**Internal: not for publishing.** The tab *Budget* says so at its top. The budget stays in your folder and on
this page. It is in none of the files of a report, in no text to copy and in nothing that the terminal shows;
*Results* only has links to the lines, without a name or a sum. A count does not read the budget, so a mistake
in its files stops no count and changes no figure. Your folder is as private as you keep it: who can open it
sees the budget whole.

### Reading a budget

Open *Budget* and choose the year. Without a budget the page begins with these questions, later they are under
*Read a spreadsheet*.

1. **Where is the budget?**
   - *In a spreadsheet that the grant request or the report links to.* The bot looks for them when you press
     *Look for spreadsheets*, and reads none until it has finished. It needs the addresses of the grant request
     and of the year's report from [the settings](#the-settings-in-projectjson); one of them is enough.
   - *At another public address*: a Google spreadsheet that anybody may open by its link. Save any other as a
     file.
   - *In a file of the project's folder*: an `.xlsx` file.
2. **What does it tell?** *What was asked for*, *What was granted*, or *What was spent, by the year's
   financial report*. The page may propose an answer by the spreadsheet's name; look at it. It is up to you
   which of the first two a plan is, since both look the same.
3. **For which year**, and for which **fund**: a grant, or money of your own. A grant for three years is one
   fund. When it is new, the next step asks for its name, its currency and the first and last day of the whole
   grant. Leave *One budget for each calendar year* ticked, unless the grant has one budget for all its time.
4. Press *Read the spreadsheet*. **Nothing is saved yet.** You see [what was read](#what-the-preview-tells),
   and only *Keep* puts it into your budget.

Read the application first, then the budget that was granted, then the report of a year that is over: each
fills its own column, *Asked for*, *Granted* and *Spent (reported)*. A report often repeats what was granted.
The bot takes that only when nothing else has told it for the year; otherwise it leaves it out and shows where
the two differ.

The bot finds the lines by the headings of the columns, which must be in English or have English beside
another language. It knows three kinds of spreadsheets:

| kind | how the bot knows it |
|---|---|
| a budget's plan | lines with a total each, often also a unit, a number of units and a price |
| a report of expenses | what was budgeted and what was spent, in the grant's currency and perhaps also in the local one |
| the budget template of the Wikimedia funds for conferences and small grants | the expense type, details, units, price and total |

Anything else is refused, such as a timesheet, the hours that people worked by month.

What the sites are told is the same as for [the published report](#reading-the-report): the bot does not sign
in, and Google is sent the address of the spreadsheet, never your contact or your files.

### What the preview tells

- The spreadsheet, its sheet, its totals, and the total that your budget had until now when that is another.
- **Not read** and **Good to know**: what the bot could not read, a sum that is not what its lines make, a
  rate that does not fit the two currencies. The bot tells what is not certain and does not guess.
- **Lines with another name.** The bot took them for lines that you have, by their number, their sum or like
  words. Look at each pair. If two are not one line, press *Do not keep* and do what the page says there.
- **Lines that go**: your budget has them and the spreadsheet does not, with what you said of them. A line that payments, moves or
  names in your tables are put on stays all the same, and the page says why.
- **Sums that change**, from what to what; the new lines; and what else changes.
- **Left out**: income, since the budget here is of spending alone, and other funds of the same sheet. Read
  each of those by itself.

A spreadsheet that is older than what you keep puts its sums over the newer ones: the bot goes by what you read
last. Look at *Sums that change* before you keep it.

When several sheets have a budget, the page asks which one is meant. *Keep* takes all that was read, *Do not
keep* none of it. The bot holds only the last spreadsheet that it read, until you say one or the other, and
loses it when it ends. While a count runs nothing can be saved: what you read or typed waits on the page, and
you press *Keep* or *Save* again once the count has ended.

Reading the same spreadsheet again doubles nothing, and what you said of a line stays with it. A line of the
same name in the next year starts with the programmes or the direction of the year before, and without an
activity, since an activity belongs to one year.

### The table

Each fund has a table of its own, in its own currency; nothing is added over funds. Open a line to see those
under it.

- *not known* is not nothing: the spreadsheet gives no sum. Where a line has none of its own, the page adds up
  those under it, and says *at least* when one of these is not known. *not broken down* is a line whose sum is
  known only together with others, in the line above.
- **What a line pays for.** Under *Details*, press *Say what it pays for* and choose one or more of your
  programmes, or a whole direction, and an activity if it paid for one. The lines under it have the same until
  you say otherwise. The page offers a programme of the same name, but chooses none by itself. *Details* then
  has the results of the year beside the money, and in *Results* the programme or activity has a link *In the
  budget*. A line that pays for several programmes stands once with its whole sum: the bot divides no money.
- **A note** can stand at any line, and at the total when the spreadsheet gave one.
- **Where the sums are from.** *Published* is what was read at a public address, whoever read it. *From your
  file* and *Typed by hand* are not known to be public, though the same sum may be published elsewhere: read
  it at its public address, and the page marks it so.

### What does not add up

Below the table the page tells, in a list that is closed when it is long:

- a line whose sum is not what the lines under it make;
- a total that is not what the lines make;
- what was spent in all, where the page of your published report has another sum. For this, the bot must have
  read [the report](#comparing-with-the-report-you-published); if you read it with an earlier version of the
  bot, read it again. The page says so when it could not compare, and why.

A difference below 1 of the currency is taken for rounding. *Explain…* puts a difference aside with your
reason until one of its two sums changes. The bot does not say which of the two is right.

### What was spent during the year

Give the bot a table of your payments, and the page shows for each line what was spent and what is left. Any
program will do: a bank's statement, or a report of the accounting program. **Give each payment once**: a
bank's statement and the accounting's report of the same payments would count them twice.

1. Save the table to your project's folder as `.xlsx` or `.csv`, **with a row for each payment**. An old
   `.xls` has to be opened in a spreadsheet program and saved as `.xlsx` first.
2. Open *Budget*, choose the year and press *Add a table of expenses*. The bot proposes which column is
   which and shows examples from it. Look at them, above all at *Sum* and *Money received*: these must be sums,
   and not the codes of accounts, such as 311. Of a column whose heading it does not know the bot shows only
   short numbers: anything longer may name a person or an account.
3. Press *Count these payments*. When you save a newer table over the file, the page
   reads it again as you come back to it.

| column | is it needed? |
|---|---|
| the day of the payment | yes |
| the sum | yes |
| the currency | yes, or say that all are in one; its letters, such as `USD`, or its number, such as `840` |
| the budget line: its number, such as `1.3.2`, or its name | no; without it you choose the lines on the page |
| money received, the sum in the fund's currency, the fund, the year of the budget | when the table has them |
| who was paid and for what, the tax number, the number of the document | no; these are for you, to know a payment again |
| the account that paid and the account that was paid | no; with the number of the document they tell the bot that a payment stands in two tables |

**No column for the budget line**, as in a bank's statement? None is needed: [choose the line of each payment on
the page](#a-banks-statement-from-the-file-to-what-is-left). A table that you keep yourself may have the column. **Format it as
text**: as a number, `2.10` loses its zero and becomes `2.1`, and `1.3.2` may become a day.
Where that may have happened, the page says so. Payments that no grant pays for stay empty.

**A table without headings** has its columns named by letters, `A`, `B`. When the page asks which row has the headings, write `0`.

Then the page may ask, and nothing is counted by a guess:

- **Line names that the budget does not have.** Say once which line each is, and the bot knows it in every table.
- **Rates**, when payments are in another currency than the fund: one for the year, or one for each month.
- **Two tables with the same payments.** A payment that has the same day, sum, currency, number of the document and
  both accounts in two tables is counted once, and the page says how many there are. Of other payments that only look the
  same nobody knows: both count until you say that the newer table takes the place of the other. The page warns of them at the
  table, at the fund and beside each payment in the list.
- **What a sum or a day means** when it can be read in two ways, such as `1.234`. Where the bot does not show what is
  in the column, since it may name people, it asks with an example that is made up, and says so.

*Why payments are not counted* tells how many are left out, their sum and the reason. While there are any,
the page writes *at least* beside what was spent and *at most* beside what is left. It always says until which
day the payments are known. Below all funds it names each fund of whose spending nothing is known. A line without payments has `0`; what the bot cannot know is *not known*, never `0`.

**To move money between two lines**, open *Details* of the line and press *Move money from this line*. The page shows
what both will have. A line may go below nothing: you are warned, and may save it. *Take back* undoes a move.

**A line over its budget** is marked in the table. Above the table the page says how many such lines there are, and
*Show them* opens the table down to them. In *Details* of the line you can explain it. A line that is over only
because of the lines under it says so, and is not in that number. Lines that you explained have a button of their
own there. In a year with a report the page says that a line is over *by the payments* while it does not show them.

**What stays private.** The bot reads the table where it lies, changes nothing in it and sends it nowhere. Who
was paid, for what, tax numbers and accounts are written into no file, and the accounts are never shown either. In `project.json` the bot keeps the name of the
file and the headings of its columns. The table itself stays in your folder, as private as the folder is.

### A bank's statement, from the file to what is left

1. **Save the statement** from your bank as `.xlsx` or `.csv` into your project's folder, and add it as [above](#what-was-spent-during-the-year).
   Choose the columns: the day, the sum, and under *More columns* who was paid, for what, and the number of the document. With both accounts too,
   a payment that stands in two statements is counted once.
2. The page says how many payments are on no line yet. Press **Put … payments on budget lines**. The list opens with
   those payments, the newest first, with whom you paid and for what.
3. **Choose** beside a payment: write the number or a word of the budget line, take the line from the list, choose a
   category when you want one, and save. A whole number, such as `1.1.2`, is enough without the list. The page then says what is left on that line.
4. **Several payments of one line?** Find them by a month or by words, such as a shop's name, press *Tick all*, then *Choose
   for the … ticked*. What you leave empty stays with each payment as it is.
   The form says how much the ticked payments make, beside what is left on the line.
5. **The same payee again?** The page suggests the line and the category of the last payments to them. A suggestion counts
   only when you press *Take this*. When the last payments were on several lines, press *Choose* and pick one of them. For many at once, tick them and press *Take the suggestions of the ticked*: you
   see what will be saved before it is.
6. **One payment for two things?** Press *Divide this payment* and give each part its line and its sum. It can be
   saved once the parts make the whole payment.
7. A payment that no grant pays for: tick **Not from a grant**. It is then in no line, and is not asked about any more.
8. If the payments are in another currency than the fund, the page asks for a **rate** among the spending. Until then they
   are on their lines, but not counted.
9. **Back to the budget** leads to the lines, with what was spent and what is left on each.

A payment **without a currency, a sum or a day** says what is missing and where to write it. It can take a line after that.

*Undo* takes back the last save, also one of many payments, until you go back to the budget. To change an older choice, choose *Chosen by hand* under *Show*. When the
next statement comes, add it too: what you chose for a payment is known in it, and only the new ones wait.

**Categories** tell what was paid for, such as prizes or postage, whatever line it is on. *Categories* above the list
opens yours: rename them, add, remove, or change their order. The names are your project's own; name nobody in them. What was spent by
category stands in *Details* of a line, and for the whole year below the funds.

**Choices that count nowhere** stand below the list: their payment is in no table any more, or another number of equal payments is
there now. Add the table again, choose anew, or take the choice back.

Whom you paid and for what is shown in this list alone, and the page forgets it when you go back to the budget. In `payments.tsv` the bot
keeps the day, the sum, the number of the document and your choice.

### The files of the budget

They are in the folder `budget` in your folder. The page writes them, and you may edit them in a spreadsheet,
as tables with tabs between the columns. When a file has a mistake, the page names the file and the line and
shows no budget until it is corrected.

| file | a row is | columns |
|---|---|---|
| `funds.tsv` | a grant, or money of your own | `id`, `name`, `currency`, `first_day`, `last_day`, `by_year` |
| `lines.tsv` | a line of the budget, or its total | `fund`, `year`, `key`, `under`, `number`, `name`, `requested`, `granted`, `reported`, `programme`, `activity`, `note`, `name_from`, `requested_from`, `granted_from`, `reported_from` |
| `sources.tsv` | a spreadsheet that was read, or a day on which you typed | `id`, `kind`, `where`, `sheet`, `read_on`, `fills` |
| `explained.tsv` | a difference that you explained | `year`, `finding`, `sum`, `other`, `reason` |
| `expense-lines.tsv` | a name of a line as it stands beside payments, and the line that it is | `fund`, `year`, `written`, `key` |
| `rates.tsv` | how much of the `local` currency one of the other is | `currency`, `local`, `period`, `rate` |
| `moves.tsv` | money moved between two lines | `date`, `fund`, `year`, `from`, `to`, `amount`, `reason` |
| `categories.tsv` | what payments are for, such as prizes | `key`, `name` |
| `payments.tsv` | a line or a category chosen for a single payment | `day`, `amount`, `currency`, `document`, `nth`, `fund`, `year`, `key`, `no_grant`, `category`, `part` |

| column | what it has |
|---|---|
| `currency` | three capital letters, such as `USD` |
| `first_day`, `last_day`, `read_on` | a day, `2026-01-31` |
| `by_year` | `yes` when the fund has a budget for each calendar year, else `no` or empty |
| `year` | the year of the line; empty when the fund has no budget by year |
| `key`, `under` | the line's own name for the bot, of letters, digits and `-`, and that of the line it stands under. `total` is the total of the fund. Do not change them |
| `requested`, `granted`, `reported` | the sums, in the fund's currency. Empty is not known, `0` is nothing |
| `programme` | ids from `programmes.tsv` with `;` between them, or `direction:` and an id from `directions.tsv` |
| `activity` | an id from `activities.tsv` |
| `name_from` and the other three | the `id` in `sources.tsv` of where the name or the sum is from. Each sum needs one |
| `kind`, `where` | `address` with the address, `file` with the file's name, or `typed` with nothing |
| `fills` | which sums the spreadsheet gave: `requested`, `granted` or `reported`; empty for `typed` |
| `finding`, `sum`, `other` | how the bot knows the difference again. Change only the `reason` |

**To type a sum yourself**, add a row to `sources.tsv` with an `id` of your own, the `kind` `typed` and the
day, write the sum into `lines.tsv`, and that `id` into the column beside it, such as `granted_from`.

These tables take no remarks: a line that begins with `#` is read as a row, and the page tells it as a mistake.
Empty lines are read over, and a save leaves them out. A header needs every column. The page saves nothing into
a file that has columns of your own, since they would be lost, and opens none that is a link. When you save a file elsewhere while the page is open, the page writes
nothing over it: it tells you, and you save again. When a programme, a direction or an activity that a line
names is taken out of your files, the page tells the line; correct it there.

### What the budget does not do yet

- The payments are known as far as your tables go: the page tells the first and the last day, but not that a
  table lacks a month between them.
- A payment made in January for last year's budget cannot be put on last year's lines on the page: it counts in
  the new year, or not at all. A table with a column for the year of the budget can say so.
- A line's sum in the local currency is compared only while a spreadsheet is read, and not kept.
- A fund cannot be removed on the page. Without its lines it can be taken out of `funds.tsv`.
- When you change both the name of a line and what was granted for it in `lines.tsv`, the next reading of a report
  does not know the line again: the preview shows a new line beside yours. Join the two in `lines.tsv`.
- What stands under *Good to know* is in English, also when the page is in Ukrainian.
- What you typed and did not save, and a spreadsheet that you read and did not keep, are not in your files.
  The browser asks before you close or reload the page, and they are lost when you go on.

## Who counts: rules, compared values and decisions

- A **rule** says who counts. Without a rules file the built-in value is used.
- A **compared value** is another value of a rule, counted beside it, to show who would be counted
  differently. It changes no figure.
- A **decision** is what you say about one account: it counts, or it is left out, whatever the rule
  says.

```tsv rules.tsv
rule	scope	value	compare
photo-person		uploader	author
new		wiki:0	global:0
new	marathon	wiki:2	
year	winter	days	
```

`scope` is empty for everything, or the id of a programme or an activity; the narrowest wins.

| `rule` | values | built-in |
|---|---|---|
| `photo-person` | `uploader`: the account that uploaded the file first; `author`: the account that the file page's author field links to, and the uploader where it links to none | `uploader` |
| `new` | `wiki:{days}`: registered on the activity's wiki on or after its first day less so many days; `global:{days}`: the same for the unified account; `no-edits-before:{days}`: no edit on any wiki before that day | `wiki:0` |
| `improved` | `added:{bytes}`, `net:{bytes}` or `edits:{n}`: what it takes to have improved an article | `added:1000` |
| `tagged` | `tag`: whoever made an edit with the hashtag; `source`: whoever [added a source](#the-sources-that-tagged-edits-added) with one. Only for a `hashtag` row with `counts` `sources` | `tag`, compared with `source` |
| `year` | `end`, `start` or `days`: which year [an activity across the new year](#an-activity-across-the-new-year) counts in; it takes no `compare` | `end` |
| `small-group` | the least number of people a group must have to be shown in the table of [who still edits](#who-still-edits); `1` shows all | `10` |

### An activity across the new year

A contest from 10 December 2024 to 20 January 2025 has days in two years. The rule `year` says where it
counts. It changes nothing for an activity within one year.

| `year` | `--year 2024` | `--year 2025` |
|---|---|---|
| `end` (built in) | not counted | the whole contest |
| `start` | the whole contest | not counted |
| `days` | its days of December | its days of January |

**Without a rules file such an activity counts in the year of its last day.** An older jar counted it in the
year of its first day, so a report made with one may have it in the other year. Keep to one value from year to
year, or an activity is counted twice or not at all.

With `days` a year has only what happened on its own days:

| divided by the days | not divided |
|---|---|
| files, by the day of the upload; one from before the activity is in its first year, one from after it in its last, one without a date in every year | a number you typed: whole in each year |
| articles: a created one in the year it was begun, an improved one in each year with an edit that counts | whoever signed up, and the editors you name: in each year |
| tagged edits and pages proofread | the first day by which somebody is new: the activity's real one |
| editors, by what they did on those days | the objects of a photo contest: whole in the year of the last day, and in no other |

- **Do not add up the figures of two years.** Somebody who edited in both is in both. And each year is judged
  by itself: 600 bytes added to an article in December and 600 in January pass `added:1000` in neither.
- `notes.txt` tells how many files and listed articles of the activity are left out of this year. They may count in
  another year, but not all do: an article that nobody created or improved on the days of either year is in
  neither.
- The report shows the days that were counted, not all days of the activity.
- An activity `within` another goes with it: with `end` or `start` it counts in the year of the whole, wherever
  its own days lie, and with `days` by its own days. A row of `year` for the part alone is refused.
- With `days`, look at the reports of both years before you take a name off a list of
  [people you named](#did-the-people-you-name-edit).
- With `days`, a photo or article that only the part lists, or only the whole, and that belongs to a year in
  which that one has no days, is in no year.
- You cannot compare two values in one run: run again with the other value, into another folder.

`notes.txt` names the activities that have days in this year and are counted whole in another, and for each one
across the new year how it was counted. When no activity counts in the year you asked for, the run is refused
and says in which year they do.

### What it takes to have improved an article

The rule `improved` looks at one person's edits to one article during the activity.

- `added:{bytes}` adds up only the edits that made the article longer. With `added:100`, someone who
  added 300 bytes and later removed 250 has added 300, so it counts. Choose it to credit writing,
  also by someone who cut old text too. It is the built-in one, with 1000 bytes, a value measured on
  two campaigns ([below](#what-it-takes-to-have-improved-an-article-measured)). Set fewer bytes for an
  activity that asks for small additions.
- `net:{bytes}` adds up all the size changes, removals too. With `net:100`, the same person has 300
  less 250, that is 50, so it does not count. Choose it when the article has to have grown.
- `edits:{n}` counts the edits, whatever their size. With `edits:3`, three small fixes count and one
  long addition does not. Choose it for activities of many small changes, such as adding sources or
  categories.

A byte is about one Latin letter; a letter of most other alphabets takes two or more.

Some more things to know:

- An edit that only undoes another adds nothing, and an edit that undoes something and adds text in
  the same save is not counted either. Edits that were reverted never count.
- A photo's author is read from the `{{Information}}` template of the file page, from links to user
  pages and user templates. In a template that is never closed, which the wiki shows as plain text,
  nobody is named. One thing is read otherwise than the wiki reads it: when a page gives the author several times, once as `author` and
  once as `Author`, it is not always the last one that the bot takes. A link to another Wikimedia wiki
  (`[[:de:Benutzer:…]]`) is read by what that wiki calls its user pages, so the bot asks it, and when
  that wiki does not answer the activity is not counted: run again later. Otherwise the uploader counts.
- An account that the activity's wikis do not know is not new: an author who has no account on them
  is not new.
- An account that a wiki has without a date of registration is not new either. MediaWiki keeps these
  dates only since 2006, and an older account
  [may have none](https://www.mediawiki.org/wiki/Manual:User_table#user_registration).
  `differences.tsv` then says `registered on an unknown date, so long ago`.
- Nor is an account new when the rule needs what cannot be known: for `global` the date of the unified
  account, for `no-edits-before` a unified account that is missing or hidden. `notes.txt` says how many
  there are.
- IP addresses, temporary accounts and bots are left out of the people. A temporary account is told by how
  the wikis of its activity name them; for an activity without a wiki nobody can tell, so such a name counts
  as any other.

### Working with differences.tsv

When a compared value is set, `local/differences.tsv` has a row for each account on which the two
values disagree; for a `hashtag` row with `counts` `sources` the rule `tagged` is compared without a line in
`rules.tsv`. It also has the rows of the rule `named`, on
[people you named](#did-the-people-you-name-edit), which take no decision. To act on a row, write `count` or
`leave-out` in `decision`, and why in `reason`, then run again and give the file with `--decisions report-2025/local/differences.tsv`. The bot writes
the file again with what you wrote kept, also for rows that no longer differ.

- An account may have several rows for one rule (one for each compared value): edit every row of one
  account and rule the same way. Rows that say different things are an error.
- Columns of your own and lines that start with `#` are not kept.
- A spreadsheet may change cells that start with `=` or with a quote mark: check them.
- To change all the differences at once, change the rule instead.
- Close `differences.tsv` before a run: a program that keeps the old file open can write into a file
  that is gone.

Without `--decisions`, a run refuses to start when the report folder's `differences.tsv` holds a
decision or a note. With `--decisions`, it goes by your file; when the folder's `differences.tsv`
says something that your file lacks or has otherwise, it is first kept in `local/` as
`differences-before-{time}.tsv`, and the run tells you. If you save the folder's `differences.tsv`
while a run is going, your file is kept and the new table is written beside it as
`differences-new.tsv`; one saved at the very moment the report is written is kept as
`differences-before-{time}.tsv`, and the run tells you.

A run that was stopped while it wrote the report may leave your `differences.tsv` only as
`differences-before-{time}.tsv`. When that file holds a decision or a note, the next run without
`--decisions` refuses to start and names it: give it with `--decisions`.

`notes.txt` says how many of your decisions changed no figure, for example because the account counts
already, is an editor by another article or file all the same, or has its name misspelt. It also says how
many are on an activity that this run did not count, or that the register does not have.

For an activity counted by [its days of the year](#an-activity-across-the-new-year), `count` holds only in a
year in which the person did something: an edit of a listed page on those days, also one that was reverted, or
a work that counts there. The decisions not applied for this reason have a line of their own in `notes.txt` and
`report.wiki`. They stay in the file for the other year. On a Wikisource only a page raised to proofread or
validated is seen as something done. Where the pages proofread were not read, the bot cannot tell who did
nothing, and your `count` holds.

## Who still edits

Write `yes` in the column `cohort` of an activity, and the bot follows its editors after it: how many of
them made an edit 1, 3, 6 and 12 months later. A made-up example, counted on 1 September 2025 for the
marathon that ended on 31 January:

| Activity | Days | Group | People | After 1 month | After 3 months | After 6 months | After 12 months |
|---|---|---|---|---|---|---|---|
| Example marathon | 2025-01-25 – 2025-01-31 | New editors | 24 | 5 | 3 | 2 | not yet |
| Example marathon | 2025-01-25 – 2025-01-31 | Returning editors | fewer than 10 | – | – | – | – |

- **After 3 months** means: at least one edit in the 30 days that begin three calendar months after the last
  day, here from 30 April to 29 May. The day is the last one of the month where the month is shorter. The
  numbers are not shares, and each window is looked at by itself: somebody may be missing after 1 month
  and be there after 6.
- An edit on any wiki that your register names will do, in a row of whatever activity and year, on any page.
  The wiki of a `wlx` row does not count for this: Commons is looked at only when another row names it.
  To look on one more wiki, name it in some row. An edit deleted since is not seen.
- **not yet**: the 30 days were not over when the run began.
- **The people** are the activity's editors as it counts them, with your decisions, without bots and the names
  of `--not-people`. Whoever only signed up is not followed. The editors of whom it is not known whether
  they are new, and those you typed as a number, are in neither group; `notes.txt` and `report.wiki` tell how
  many of each. An activity whose editors are all typed has no rows, and `notes.txt` says so.
- **fewer than 10**: a small group is not shown, as its numbers could point at a single person. The rule
  `small-group` sets the least size.

A report has the activities that ended in its year **and in the year before**, whose later windows have only
now closed. So keep last year's rows in the register. The bot reads last year's activities again, by the
rules and decisions you give it now, for this table alone: they are in no other figure. `notes.txt` says
what was left out of their editors. If you decided on some of their accounts, copy those rows into the
decisions you give. They then stay in `local/differences.tsv` with the others, so you copy them once.

Last year's activities need the [files of edit history](#where-the-edits-come-from) of their year too, so the
first download takes longer. When these files cannot be had, the run is refused, as for this year's.
`--no-history` is the way out.

An activity [across the new year](#an-activity-across-the-new-year) is followed whole, from its last day,
whatever the rule `year` says.

Who edited later comes from the files of edit history where they can tell it, in the same reading of them:
on every wiki of the register whose edits this run reads from the files, for the windows that were over
when the files were made. A window that reaches into the next year needs that year's file too, and the bot
downloads it when it has to, for each of these wikis. `notes.txt` says which windows came from the files, and of which
version.

The rest is asked of the wikis: a later window, a wiki whose edits this run does not read from the files, a
person whose account the wiki does not know, and everything with `--no-history`. So is a window whose file
the site no longer lists, as may be with an old `--history-version`; the run says so. A listed file that
cannot be downloaded or read still refuses the run. So does a run without a connection that lacks a file, even
one that only a window needs: run with `--no-history`, or once with a connection, so that the file is
downloaded. One question takes 50 people, or 500 when the
bot's account may ask for more, and is asked again about the others while one busy editor fills the
answer.

For a single activity the two ways take about as long: with some 300 editors on one large wiki a whole run
took 2 to 3 minutes either way. With the files nearly all of that is one reading of two yearly files, which
any number of activities share, so the files pay off with several activities.

When a wiki does not answer, that activity has no rows and the run ends with
status 1; the other figures are not touched. The run and `notes.txt` name the wiki, as in
`on xx.wikipedia: HttpError(503)`: it may be one of another activity's row. Run again, or, when its name is
wrong, correct that row. A reason that names no wiki is no wiki's fault: the cache folder, for example, could
not be written.

In `retention.tsv` the column `group` is `new_editors` or `returning_editors`, and `final` is `no` while the
activity was not over. The windows of a small group are empty.

## What the bot writes

| file | holds | account names |
|---|---|---|
| `activity-figures.tsv` | one row for each activity with the days counted and its figures; the column `final` says whether it was over when it was read, and `typed` which part you typed | none |
| `report.wiki` | the report of the year, wikitext to paste into a page: the totals against the targets, the people in three figures, the programmes, the directions with their coefficients, the activities, who still edits, what other rules would give, the rules, the number of decisions and the date | none |
| `totals.tsv` | the totals of the year and of each programme as data | none |
| `retention.tsv` | [who still edits](#who-still-edits), two rows for each activity with `cohort` `yes`; the header alone when there is none | none |
| `notes.txt` | the year and the time zone, when it was counted, the rules used, and for each activity what was left out and why, the decisions applied and the compared figures | none |
| `report.json` | the same report, without the figures of who still edits, as data for a program that shows it: the figures with their marks, the notes, the activities not counted, those whose editors could not be followed, and a fingerprint of your files, which tells whether they have changed since the count; for the local page, not for publishing | none |
| `local/people.tsv` | each account of each activity and what it counts as (`new_editors`, `returning_editors`, `non_editors`), to check a figure | **yes** |
| `local/differences.tsv` | the accounts on which two values of a rule disagree, for your decisions, and the people you named whose edits were not found | **yes** |

`report.wiki` and `totals.tsv` are written only with `--programmes` and `--directions`. A run without
them leaves those of an earlier run in the folder as they are, and tells you.

### The marks in the report

A figure that is not a plain count says so beside it. `report.wiki` explains each mark that it uses:

| in `report.wiki` | in the data | means |
|---|---|---|
| not known | an empty cell | nothing was counted or typed for it, or it could not be found out; it is not 0. A 0 is a count that found nothing, or a 0 you typed |
| incomplete | `incomplete` is `yes` | an activity that belongs to the total could not be counted, or was skipped on the page: run again. The objects of [a photo contest](#the-objects-of-a-photo-contest) are so too, or those pictured for the first time alone, where its page does not tell them: `notes.txt` says why. So are the pages created on Wikisource where [pages proofread](#a-proofreading-contest-on-wikisource) could not be counted: run again when the files cover the contest (one that began before 3 December 2021 they never tell) |
| so far | `final` is `no` | an activity of the total has not begun, or was not over when it was counted, or when what the count used was made. In `totals.tsv` `final` is `no` also when an activity could not be counted, so look at `incomplete` too |
| at least, at most | `bound` is `at-least` or `at-most` | you typed `editors` without `new_editors`: they are among the returning ones, and some may be new. |
| see the notes | `see_notes` is `yes` | the notes below the tables tell of something to check, for example a number typed for an activity that is lower than what was counted for its parts, people of a part whom the whole activity lacks, or a coefficient that leaves fewer editors than are new |

In `report.json` a figure that is not known is `null`, and the other marks are `incomplete`, `so-far`,
`at-least`, `at-most` and `see-notes`. Its `completeness` is `count-again` when an activity could not be
counted or its editors followed, or was skipped on the page (its `failure` is then `skipped`), `gaps` when something is marked incomplete though nothing failed, so that a
new count may lack it too, and else `complete`. `historyAllowed` tells whether the count might use the edit
history files (`--no-history` turns them off), and `historyVersion` which version it read, if any. A file of
another shape, such as one that an earlier version of the bot wrote, is read as none, and the local page then
asks for a new count; one that lacks only the `section`, the `direction` or the `inAll` of the programmes, or the
`year` or the `underOthers` of the targets, is read: its activities are shown by programme, and its targets
without a year. Without `inAll`, all that a programme has, a programme's target was compared with its row
alone, so the page says that a new count gives the rest. The file is for the local page, not for publishing: it names no account, but whoever has
it can test a guess at whom your decisions are about.

In the report's table of activities an empty cell is a figure that the activity's rows do not give, such as
the files of a training.

Before the year is over the report also shows the day of the year and the share reached of each target,
rounded down (one of a figure that is "at most" so much is rounded up). Do not publish a report that lacks an
activity which could not be counted: run again first.

The table of the directions has their coefficients and what they give, so a reader can work out the
totals of your own method from the table of the programmes. The comparison of the rules is made before
your decisions on the rule compared; the totals follow them.

In `totals.tsv` one row is one figure. `programme` is empty for the whole organisation, `target_year` is the
year that the `target` beside it was set for, and `figure` is one of these:

- `sum`, `method` and `exact`, as above. The `method` of a programme is its row in the report, before
  the coefficients of its direction, so the programmes do not add up to the year.
- `in_all`: all that a programme has, by your method or counted, also what counts under another programme. The
  targets of the programmes stand here, or at `exact`, which for a programme has these people too.
- `exact_accounts`: the accounts of `exact` alone, without the people you typed in.
- `count`: pages, files and objects, each once, and the ones you typed. A target of `pages:{project}` has a row of
  its own, with the created and improved pages added; a programme's is at `in_all`.

In `activity-figures.tsv` a cell is empty when nothing in the activity's rows could give the figure,
such as the files of a training.

### Adding a language

The texts of `report.wiki` are kept in the format of MediaWiki's own: a JSON file a language in
`bots/metrics/core/src/main/resources/ua/org/wikimedia/mediawiki4s/bots/metrics/report/i18n/`.

1. Copy `en.json` to `{language}.json` and translate the texts; `qqq.json` says where each one stands and what
   `$1`, `$2` and `$3` are.
2. A text with a number has plural forms, `{{PLURAL:$1|day|days}}`, in the order of your language's
   [plural categories](https://www.unicode.org/cldr/charts/latest/supplemental/language_plural_rules.html)
   for whole numbers: Ukrainian has three, `{{PLURAL:$1|день|дні|днів}}`. The last form serves for those you
   leave out, and `1=…` is the form of that number alone. No other `{{…}}` is supported.
3. Add the language to `Labels.Languages` and run `sbt "botsMetrics/testOnly *LabelsSpec"`, which names a
   text that is missing or cannot be used.

### What to look at first

Read `notes.txt` before you use a figure. A wrong date shows there, as many of these:

- articles listed as `created` that were begun outside the activity's days; they count as created;
- articles counted as improved that nobody edited in those days (edits that were reverted or only
  undid another are not looked at); they count as improved, and make nobody an editor;
- articles begun after the activity in a row counted by `auto`; they do not count;
- files uploaded outside those days; they count as files, and make nobody an editor.

So do a row that gave nothing, accounts that the wikis do not know, and
[people you named](#did-the-people-you-name-edit) who made no edit. What no row lists does not
show: the bot cannot know of an article that somebody forgot to put into the category or to give the
template.

When an activity could not be counted, every file but `report.wiki` and `report.json` begins with a line
`# incomplete: …`. `report.wiki` names the activity at its top, and `report.json` has it under `notCounted`
with the reason; run again. `retention.tsv` has a line of its own, which names only the activities
whose editors could not be followed; `report.json` has them under `notFollowed`, each with the reason.

**Do not publish `local/`, the cache folder or the files of edit history: they hold account names.** Unless
`--cache` says otherwise, the cache is `$XDG_CACHE_HOME/mediawiki4s/metrics`, or
`~/.cache/mediawiki4s/metrics` when `XDG_CACHE_HOME` is not set. It holds the wikis' answers, each
as it came (`….answer.gz`) and as the bot read it (`….json.gz`), and the edits picked from the files of edit
history. The bot never deletes any of them. A stopped run may leave files that end in `.part` in `local/` and in the
cache folder: they hold account names too, and are safe to delete once no run is going.

## The final count, and the same figures again

The wikis change: pages are deleted and accounts renamed. The bot saves their answers and uses the saved
ones for a day; after a day it asks again, unless it is told to use saved answers, however old: with `--keep`,
or by that choice on the page. The edits it picked from the files of edit history do not age,
since a version never changes: they are used with and without `--keep`, and the bot never deletes them. Their
files begin with the version, as `2026-11-….jsonl.gz`, so you can delete those of versions you no longer need.

An activity that had not ended when it was counted, or when an answer used for it was read, has `no`
in the column `final`, and `notes.txt` names its end and the date of its oldest answer. Its figures
are not the last ones.

1. Make the final count once the activities have ended, **without `--keep`**. If `notes.txt` still
   says `Not final`, an answer read while the activity ran was reused: run again a day later. If it names the
   page of a contest, wlx has to write that page again first; then too run a day after your last run, or with an empty
   folder in `--cache`.
2. To get the same figures again later, run the same jar with `--keep`, the same files, the same cache and
   `--history-version` with the version that `notes.txt` names. It then takes the answers of the final
   count, however old they are. A newer jar may read more or something else from one kind of answer, the
   files of a category say; it then takes that kind from the wikis' own answers, which the bot keeps too, and
   asks the wikis only for what is not among them. The other kinds it takes as they are kept. The table
   [who still edits](#who-still-edits) may change all the same: a window that was
   `not yet` over then has a number once it is over, and the bot asks the wikis for it.
3. **Keep the files of edit history of that version with your register and the other files of the report.**
   Their names begin with the version, as `2026-11.ukwiki.2025.tsv.bz2`. The site has a version for about
   two months. To use them again put them back into their places in the
   [folder](#where-the-edits-come-from). On Toolforge copy them from the mounted folder, which loses them too.
   There the bot reads only the mounted folder, so to use them again put them into a folder of your own, laid
   out as the dumps' site is (`{folder}/other/mediawiki_history/2026-11/ukwiki/`), and set
   `MEDIAWIKI4S_DUMPS` to `{folder}` for that run.

Do not make the final count with `--keep`: it would use answers of earlier runs during the year too.
A later run without `--keep` on the same cache replaces old answers with new ones; to keep those of
the final count, give it a cache folder of its own with `--cache`, and do not run anything else on it
without `--keep`. `notes.txt` says when the oldest answer used was read.

## Checked against 2025

On 2026-12-24 the bot counted six public activities of 2025 whose organisers had published figures. A
published figure without a link is from a report of the organisers' own. The
[Wiki Loves tool](https://wikiloves.toolforge.org/) counts anew from time to time; its figures are
those of the same day.

People, the new ones by the built-in rule:

| activity | editors: published | counted | new: published | counted |
|---|---|---|---|---|
| Wikimarathon, Ukrainian Wikipedia | 309 | 304 | [52](https://uk.wikipedia.org/wiki/Вікіпедія:Вікімарафон_2025) | 43 |
| Wiki Loves Earth, Ukraine | [124](https://wikiloves.toolforge.org/earth/2025) | 124 | [51](https://wikiloves.toolforge.org/earth/2025) | 51 |
| Wiki Loves Earth, international | [5,256](https://commons.wikimedia.org/wiki/Commons:Wiki_Loves_Earth_2025/Report) | 5,251 | [3,945](https://commons.wikimedia.org/wiki/Commons:Wiki_Loves_Earth_2025/Report) | 4,017 |
| Wiki Loves Monuments, Ukraine | [264](https://uk.wikipedia.org/wiki/Вікіпедія:Вікі_любить_пам'ятки/Статистика) | 265 | [109](https://wikiloves.toolforge.org/monuments/2025) | 109 |
| CEE Spring, Ukrainian Wikipedia | [63](https://uk.wikipedia.org/wiki/Вікіпедія:Європейська_весна_2025/Результат) | 63 | – | – |
| Asian Month, Ukrainian Wikipedia | [38](https://uk.wikipedia.org/wiki/Вікіпедія:Проєкт:Тематичний_тиждень/Місяць_Азії_2025/Підсумки) | 40 | – | – |

Pages and files:

| activity | what | published | counted |
|---|---|---|---|
| Wikimarathon | articles | [905](https://uk.wikipedia.org/wiki/Вікіпедія:Вікімарафон_2025) | 892 |
| CEE Spring | articles | [833](https://uk.wikipedia.org/wiki/Вікіпедія:Європейська_весна_2025/Результат) | 836 (619 created, 217 improved) |
| Asian Month | articles | [724](https://uk.wikipedia.org/wiki/Вікіпедія:Проєкт:Тематичний_тиждень/Місяць_Азії_2025/Підсумки) (614 created, 110 improved) | 723 (614 created, 109 improved) |
| Wiki Loves Earth, Ukraine | files | [7,436](https://wikiloves.toolforge.org/earth/2025) | 7,438 |
| Wiki Loves Earth, international | files | [79,216](https://commons.wikimedia.org/wiki/Commons:Wiki_Loves_Earth_2025/Report) | 77,784 |
| Wiki Loves Monuments, Ukraine | files | [38,230](https://wikiloves.toolforge.org/monuments/2025) | 38,241 |

Why the figures of people differ:

- **Wikimarathon, editors:** an earlier recount from the wiki's public data found 308 authors; one of
  the 309 published is not traced. Of the 308 the bot leaves out six: two IP addresses, two authors
  whose article is now a redirect and two who began theirs after the last day's midnight in Kyiv. It
  adds two: one who began an article on the first day in Kyiv, when it was still the day before in
  UTC, and one who edited, during the marathon, an article of their own begun earlier. That gives 304.
- **Wikimarathon, new editors:** 52 is also what one gets by counting every author of a listed
  article who registered from two days before the marathon on, also after it. Seven of them registered
  and wrote after its last day, and two registered in the two days before it (`new` as `wiki:2` counts
  those).
- **Wiki Loves Monuments:** 265 by the uploader; by the author 264, as on the statistics page.
- **Wiki Loves Earth, international, editors:** five fewer than the report's; not explained.
- **Wiki Loves Earth, international, new editors:** the countries began on different days, and the
  register has one first day, 1 May. Those registered since the day their own country began are 3,965.
  The other 20 above the report's 3,945 are not explained.
- **Asian Month:** the 38 leave out three people whose only article did not meet the campaign's
  technical conditions. The bot does not know of disqualified articles, nor of who took part: one
  such author is among its 40, and so is an editor who added much to a listed article without taking
  part.

Why those of pages and files differ:

- **Wikimarathon:** three listed articles are now redirects and one was deleted. The other nine of the
  difference are not explained; the bot sees only the articles that the category has now.
- **CEE Spring and Asian Month:** the differences, of three articles and of one, are not explained.
- **Wiki Loves Earth, Ukraine:** two of the files were uploaded outside July, which would explain the
  difference if the tool leaves them out; that was not checked.
- **Wiki Loves Earth, international, and Wiki Loves Monuments:** not explained. The bot counts the
  files that the category has on the day of the count, so one deleted or taken out since is missing,
  and one added since is there.

### What it takes to have improved an article, measured

The editors of the two article campaigns by each value of `improved`, their articles taken from the
organisers' categories of created and improved ones:

| | published | `added:1` | `added:50` | `added:100` | `added:200` | `added:500` | `added:1000` |
|---|---|---|---|---|---|---|---|
| CEE Spring | 63 | 86 | 73 | 71 | 66 | 65 | 63 |
| Asian Month | 38 | 49 | 44 | 44 | 43 | 42 | 40 |

`added:1000` comes nearest of the values tried, and is the highest of them. Of its 63 and 40 people,
62 and 38 are among those published.
Both campaigns asked for at least 1,000 bytes added to an article
([CEE Spring's rules](https://uk.wikipedia.org/wiki/Вікіпедія:Європейська_весна_2025/Умови_конкурсу),
[Asian Month's](https://uk.wikipedia.org/wiki/Вікіпедія:Проєкт:Тематичний_тиждень/Місяць_Азії_2025)).
