# The metrics bot

The bot counts what a Wikimedia affiliate reports each year about its activities: how many people
edited, how many of them were new, how many signed up, and how many pages and files they made. It
counts from the wikis, each account and each page once for each activity. You keep one table of the
year's activities, the **register**, and the bot does the rest. It only reads the wikis; it never
writes to them.

It does not count the year as a whole yet (programmes, the whole year's totals, targets, retention
and the wikitable come later), and it does not count contest objects (`wlx` rows) yet.

## Running it

You need Java 21 or newer and the bot's jar, which someone who builds the project makes with
`sbt botsMetricsCli/assembly` (`bots/metrics/cli/target/mediawiki4s-metrics.jar`).

Wikimedia asks every program to say who runs it. Set this once in the terminal, with your own
contact; without it the bot does not start:

```bash
export MEDIAWIKI4S_USER_AGENT="{tool}/{version} ({contact page or address})"
```

Put your files in one folder, open a terminal there and run:

```bash
java -jar mediawiki4s-metrics.jar --year 2025 --register activities.tsv \
  --rules rules.tsv --not-people not-people.txt --zone Europe/Paris --out report-2025
```

The bot says which activities it has counted and writes the report into `report-2025`. If your files
have mistakes it lists all of them, with the file and the line, asks the wikis nothing and writes
nothing. It does the same when the report would be written over one of the files you gave it.

| option | meaning |
|---|---|
| `--help` | show the options |
| `--year` | required: count the activities that start in this year |
| `--register` | required: the register of activities |
| `--out` | required: the folder the report is written to |
| `--rules` | the rules file, where you want other rules than the built-in ones |
| `--decisions` | a `differences.tsv` in which you wrote decisions |
| `--not-people` | a file of names that are not people, one a line |
| `--zone` | the time zone of the register's days, as `Europe/Paris`; `UTC` without it |
| `--cache` | the folder that keeps the wikis' answers |
| `--keep` | reuse kept answers however old they are, to repeat a count (see below) |

The program ends with status 0 when everything was counted, 1 when an activity could not be counted
(the report is then marked `incomplete`) or the run failed, and 2 when it was refused.

It logs in if you give it a bot password (`MEDIAWIKI4S_BOT_USER` and `MEDIAWIKI4S_BOT_PASSWORD`);
it needs none, but an account with higher limits reads faster. Never write a password into a file.

## The register

A table with tabs between the columns, saved from a spreadsheet as TSV (tab-separated values). The
bot finds the columns by their names in the first line, so you may reorder them or add your own.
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
```

One row is one **source**. An activity with several sources has several rows with the same
`activity`; `name`, `programme`, `start`, `end`, `cohort` and `within` may stay empty after its
first row.

| column | meaning |
|---|---|
| `activity` | a short id, the same on each row of the activity |
| `name`, `programme` | the shown name, and the id of the programme it belongs to |
| `start`, `end` | the first and the last day, both included, as `2025-03-01` |
| `wiki` | `en.wikipedia`, `commons.wikimedia`, … |
| `source`, `value` | what to read, below |
| `counts` | for pages `created`, `improved` or `auto` (empty is `auto`); for a typed number what it counts |
| `cohort` | `yes` to follow this activity's editors later (not used yet) |
| `within` | the activity this one is a part of |

| `source` | `value` | gives |
|---|---|---|
| `category` | a category, without its subcategories | its articles (a talk page stands for its article), or its files |
| `template` | a template | the articles that carry it, or whose talk pages do |
| `people-category` | a category of user pages | accounts that signed up |
| `people-page` | a page | accounts whose user or talk page it links to: signed up |
| `accounts` | a file beside the register, one name a line | accounts that signed up |
| `typed` | a whole number | a count you enter by hand, for what `counts` names |
| `wlx` | `{folder}:{campaign}` | not counted yet |

`auto` means: an article begun during the activity's days is created, one begun before is improved.
A typed number may count `editors`, `new_editors`, `non_editors`, `pages_created:wikipedia`,
`pages_improved:wikipedia` (or another project), `files`, `objects`, `organisers`, `partnerships`,
or a measure of your own such as `course_completed`. When you type `editors`, type `new_editors` too,
`0` when there were none: without it the activity's new and returning editors are not known, and their
cells are empty.

The accounts file of the marathon above:

```text signed-up.txt
# one account a line
ExampleUser
User:Another example
```

And the names that are not people, for `--not-people` (bots with a bot flag are left out anyway):

```text not-people.txt
# accounts of a tool
ExampleTool
```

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
```

`scope` is empty for everything, or the id of a programme or an activity; the narrowest wins.

| `rule` | values | built-in |
|---|---|---|
| `photo-person` | `uploader`: the account that uploaded the file first; `author`: the account that the file page's author field links to, and the uploader where it links to none | `uploader` |
| `new` | `wiki:{days}`: registered on the activity's wiki on or after its first day less so many days; `global:{days}`: the same for the unified account; `no-edits-before:{days}`: no edit on any wiki before that day | `wiki:0` |
| `improved` | `added:{bytes}`, `net:{bytes}` or `edits:{n}`: what it takes to have improved an article | `added:1000` |
| `small-group` | the least number of people a retention group must have to be shown (retention is not counted yet) | `10` |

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
  pages and user templates in the languages the bot knows. Otherwise the uploader counts.
- An account that the activity's wikis do not know is not new: an author who has no account on them
  is not new.
- Nor is an account new when the rule needs what cannot be known: a date of registration that the
  wiki lacks or, for `no-edits-before`, a unified account that is missing or hidden. `notes.txt` says
  how many there are.
- IP addresses, temporary accounts and bots are left out of the people.

### Working with differences.tsv

When a compared value is set, `local/differences.tsv` has a row for each account on which the two
values disagree. To act on a row, write `count` or `leave-out` in `decision`, and why in `reason`,
then run again and give the file with `--decisions report-2025/local/differences.tsv`. The bot writes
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

`notes.txt` says how many of your decisions changed nothing, for example because the account counts
already or its name is misspelt.

## What the bot writes

| file | holds | account names |
|---|---|---|
| `activity-figures.tsv` | one row for each activity with its figures; the column `final` says whether it was over when it was read, and `typed` which part you typed | none |
| `notes.txt` | the year and the time zone, when it was counted, the rules used, and for each activity what was left out and why, the decisions applied and the compared figures | none |
| `local/people.tsv` | each account of each activity and what it counts as (`new_editors`, `returning_editors`, `non_editors`), to check a figure | **yes** |
| `local/differences.tsv` | the accounts on which two values of a rule disagree, for your decisions | **yes** |

Read `notes.txt` before you use a figure. A wrong date shows there, as many of these:

- articles listed as `created` that were begun outside the activity's days; they count as created;
- articles counted as improved that nobody edited in those days (edits that were reverted or only
  undid another are not looked at); they count as improved, and make nobody an editor;
- articles begun after the activity in a row counted by `auto`; they do not count;
- files uploaded outside those days; they count as files, and make nobody an editor.

So do a row that gave nothing, and accounts that the wikis do not know. What no row lists does not
show: the bot cannot know of an article that somebody forgot to put into the category or to give the
template.

When an activity could not be counted, every file begins with a line `# incomplete: …`; run again.

**Do not publish `local/` or the cache folder: they hold account names.** Unless
`--cache` says otherwise, the cache is `$XDG_CACHE_HOME/mediawiki4s/metrics`, or
`~/.cache/mediawiki4s/metrics` when `XDG_CACHE_HOME` is not set. A stopped run may leave
files that end in `.part` in `local/`: they hold account names too, and are safe to delete.

## The final count, and the same figures again

The wikis change: pages are deleted and accounts renamed. The bot keeps their answers and reuses
them for a day; after a day it asks again.

An activity that had not ended when it was counted, or when an answer used for it was read, has `no`
in the column `final`, and `notes.txt` names its end and the date of its oldest answer. Its figures
are not the last ones.

1. Make the final count once the activities have ended, **without `--keep`**. If `notes.txt` still
   says `Not final`, an answer read while the activity ran was reused: run again a day later.
2. To get the same figures again later, run the same jar with `--keep`, the same files and the same
   cache. It then takes the answers of the final count, however old they are. A newer jar may keep
   answers in another form; it then reads the wikis anew, even with `--keep`.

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
