# Topic lists

The tool in `bots/topics` (the sbt projects `botsTopics`, the engine, in `core/`, and `botsTopicsCli`,
the command line, in `cli/`) answers one question: which articles of a wiki belong to a topic?
Taking every subcategory does not work: from "Фізика" (physics) more than nine tenths of ukwiki's
categories can be reached. So a written **rulebook** says, for every link from a category to a
subcategory, whether what is below it still belongs: the link is followed, stopped, or left
undecided. A rule is made once and serves every topic, and the tool can always show which entry
decided a link. It reads the wiki's database dumps and Wikidata's statements, and never writes to a
wiki. The reasons are in
[the design](../../docs/superpowers/specs/2026-12-24-topic-lists-design.md).

## From nothing to a list

The tool is one jar, run on Java 21 or newer. Run it from the root of the repository, where it finds
the rulebooks.

```bash
sbt botsTopicsCli/assembly
JAR=bots/topics/cli/target/mediawiki4s-topics.jar

# Once for each run of the dumps: the category graph, and Wikidata's statements of today
java -Xmx4g -jar "$JAR" prepare --wiki uk.wikipedia

# How much of the tree is decided, and by what
java -jar "$JAR" status --wiki uk.wikipedia

# The articles of a topic
java -jar "$JAR" list --wiki uk.wikipedia --topic Музика --out muzyka.tsv

# Why an article is in the list, or is not
java -jar "$JAR" explain --wiki uk.wikipedia --topic Фізика --article "Майкл Фарадей"

# What to look at next: where clearly wrong articles come into a topic
java -Xmx4g -jar "$JAR" wrongs Філософія --wiki uk.wikipedia
```

Only `prepare` uses the network. It downloads the dumps' tables, unless it finds them
[mounted on Toolforge](#on-toolforge).
Wikimedia asks every program for a contact in its
[User-Agent](https://foundation.wikimedia.org/wiki/Policy:Wikimedia_Foundation_User-Agent_Policy),
the place it writes to when a program causes trouble. The tool names this project's page. To give your own,
which is better when you run it often or on a server, set it before the start:

```bash
export MEDIAWIKI4S_USER_AGENT="{tool}/{version} ({contact page or address})"
```

A User-Agent set without a contact is refused.

## The commands

| Option | Commands | Meaning |
|---|---|---|
| `--wiki NAME` | all | the wiki, `{language}.{project}`, such as `uk.wikipedia` |
| `--run YYYYMMDD` | all | the run of the dumps (the newest) |
| `--rules DIR` | all | the rulebook's folder (`bots/topics/rules/{wiki}` below the current folder) |
| `--folder DIR` | all | read the run's files from this folder ([Without the network](#without-the-network)) |
| `--statements FILE` | all but `prepare` | the statements' file (the newest that is kept) |
| `--wikidata DIR` | `prepare` | take the statements from a dump of Wikidata, not from its query service ([From a dump of Wikidata](#from-a-dump-of-wikidata)) |
| `--no-replicas` | `prepare` | read the projects of other wikis from their API alone ([From the replicas](#from-the-replicas)) |
| `--topic CATEGORY` | `list`, `explain` | any category of the wiki, with or without `Категорія:`, with spaces or underscores |
| `--out FILE` | `list` | where the certain articles go; `FILE.about.txt` is written beside it |
| `--undecided FILE` | `list` | write the undecided and contradictory articles too, to a file of their own |
| `--beside FILE` | `list` | write where the articles of a project of another wiki stand in the topic ([Beside another wiki](#beside-another-wiki)) |
| `--past-discussed` | `list` | follow the [links to discuss](#links-to-discuss), as if the wiki had decided so; no file is changed |
| `--wikitext` | `discuss` | as a wiki table to paste |
| `--graph-only` | `prepare` | make the graph alone: no statements, and no rulebook is needed |
| `--article TITLE` | `explain` | the article |
| `--most N` | `explain`, `wrongs`, `leaks`, `gaps`, `overlaps`, `cuts`, `discuss`, `diff` | at most so many ways, findings or topics of a link (10), or links in each part of a `diff` (20) |
| `--reason TEXT` | `accept`, `reject` | why, in one line, for the rulebook's log; `reject` needs it |
| `--all` | `test` | [every entry of the rulebook](#several-at-once), each alone, as a table |
| `--blame` | `diff` | also the links behind what the subjects gain and lose |

All but `prepare` and `list` answer on the standard output. What a person should know as a command runs
goes to the standard error. Control and format characters in a title or a reason are shown there, and
in the file about a list, as escapes such as `\u202e`; a list itself keeps titles as they are.

Exit statuses:

- 0: done;
- 2: a wrong option, a `MEDIAWIKI4S_DUMPS` that names no folder, a `MEDIAWIKI4S_REPLICA_TUNNEL` that does not read or has no account, a mistake in the rulebook, an entry that `accept` does not take, a topic, article or run that is not there, a wiki
  without a complete run, a graph or statements that must be prepared first, or a statements' file that
  is damaged, of an older form or another wiki's;
- 1: a dump, the service's answer or the reading or writing of a file failed (the line names the file
  or the folder), a rule failed or took too
  long, the output was closed before all was written, or java had too little memory;
- 3: anything else, such as no connection to the dumps' site or to Wikidata's service.

All output is UTF-8, whatever the locale. What you type is read by the locale, though: under one that
is not UTF-8 (`LC_ALL=C`) java loses the letters of a Ukrainian title. Use one that is, such as
`LC_ALL=C.UTF-8`.

### prepare

It makes the graph of the newest run that has finished the tables it needs (`page`,
`categorylinks`, `linktarget` and `page_props`), or of `--run`. A run that is not there or not
finished stops it; another run is never taken in its place:

```text
the run 20261115 of uk.wikipedia cannot be used: it is not there; complete runs nearest to it: 20261101 before, 20261201 after
```

The site removes its runs after some months. When it no longer has the run of `--run` but the graph of
it is kept, that graph stays, and `prepare` goes on to the statements.

Its first line says where it reads the dumps:

```text
looking for the run; source: the dumps' site; a table that is not kept yet is downloaded
```

When the rulebook has a [`ratings.tsv`](#a-rulebook), it also reads from the same run what the wiki's
projects say of the articles, which takes about as long as the graph. They are kept beside the
graph, and made again when `ratings.tsv` changes. Categories whose names almost fit that file are
told: the wiki may have a new grade. A graph that was kept before has no ratings until `prepare` runs
again; when the site has its run no more, `prepare` says so and goes on without them.

When a topic's file names a [project of another wiki](#beside-another-wiki), `prepare` reads that project
from [the wiki's replica](#from-the-replicas) or its API, once a day. One that cannot be read, or that has no articles, is told, and
`prepare` goes on:

```text
project Chess of en.wikipedia, read from the wiki's API: 8,105 articles, 86 of them without an item, kept in {file}
```

Then it fetches from [Wikidata's query service](https://query-next.wikidata.org/) what the rules may
ask, what articles are judged by (occupation, field of work, genre, main subject and sport of the wiki's pages;
every "part of", "facet of" and "studied by"), and the statements with every other property that a topic's file
names. The service sometimes
cuts a long answer, so each set is counted first and asked again, three times in all, when it did not
come whole. A graph or a statements' file of today that is kept already is not made again. The file
says which wiki it is for and what was fetched: when the rulebook has come to need more on the same
day, `prepare` says so and fetches all of it again. Another wiki's file is refused by every command.

A file that an older version of the tool made lacks the eight sets for judging. `list`, `status` and `explain` work with it as
before, and the [commands that judge](#what-the-judges-need) say what is missing. A `prepare` on the day of that file, or with the [dump](#from-a-dump-of-wikidata) of that day, makes all of it again:

```text
the kept statements lack P361, every item; P1269, every item; P2579, every item; P106, the wiki's pages; …: fetching all of them again
```

For ukwiki the eight sets took 140 seconds on 24 December 2026, 100 of them for an answer that was cut and asked again, and the
file is twice as large with them ([what is fetched](../../docs/superpowers/specs/2026-12-24-topic-lists-design.md#wikidatas-statements)).
When one set fails all three times, `prepare` fails and keeps none of the statements it fetched, so each of the eight is one more way to fail; what was kept before stays.

With `--graph-only` it stops after the graph, for a wiki that the [judges](#what-the-judges-need) only compare with, which needs no rulebook. It asks nothing of Wikidata, the
replicas or the API of a wiki and reads no rulebook, so neither `--wikidata` nor `--rules` can stand beside it:

```bash
java -Xmx4g -jar "$JAR" prepare --graph-only --wiki pl.wikipedia
```

#### From a dump of Wikidata

`--wikidata DIR` takes the statements from a folder of the links between Wikidata's items, and asks the
query service nothing. [`ItemLinks.make`](../../dumps/wikidata/README.md) makes such a folder of a dump
of Wikidata, once for all wikis and all properties: half an hour, 2 GB.

```bash
java -Xmx4g -jar "$JAR" prepare --wiki uk.wikipedia --run 20261201 --wikidata DIR
```

These statements are of the dump's day. So the statements for an old run can be made at any time, if
there is a dump of about its day. `status`, and the file beside a list, tell the day and the source,
and whether the dump was cut short. Statements of a cut dump are never taken as kept: the next
`prepare --wikidata` makes them again.

The other commands take the statements of the newest day, whatever their source. When there are newer
ones than those just made, `prepare` says so and gives the `--statements` option that takes these.
One file is kept for a day. When both sources have the same day, or a cut dump gives a set that the
kept file lacks, the one that was there is kept as `statements-{wiki}-{yyyyMMdd}.service.tsv.gz` or `….dump.tsv.gz`, which `--statements` takes. One that
was put aside before is never written over: the next is `….service-2.tsv.gz`.

#### From the replicas

The [wiki replicas](https://wikitech.wikimedia.org/wiki/Help:Wiki_Replicas), Wikimedia's copies of the
wikis' databases, give such a project in one question, where the API takes many. `prepare` reads them
when it can reach them, and the line then says `read from the replicas`:

- on [Toolforge](https://wikitech.wikimedia.org/wiki/Help:Toolforge), by itself, with the account that
  Toolforge gives (`TOOL_REPLICA_USER` and `TOOL_REPLICA_PASSWORD`, or the file `replica.my.cnf`);
- elsewhere with such an account through an SSH tunnel, which you open and describe in
  `MEDIAWIKI4S_REPLICA_TUNNEL`, as `enwiki=3310`
  ([how to open it](../../database/README.md#the-wiki-replicas)).

When a replica does not give the project, `prepare` tells why and asks the API:

```text
project Chess of en.wikipedia is not read from the replicas: cannot reach {host}
```

`--no-replicas` asks the API alone. Only these projects are read from the replicas; the graph is always
made of the dumps.

### status

```text
wiki        uk.wikipedia
run         20261201: 425,493 categories, 1,445,165 articles, 1,062,849 links
ratings     829,431 articles, by 150 projects
statements  20261224, from Wikidata's query service
rulebook    f5ccb50ebb5e
cache       18 kept selections of rules, 2.4 MB

links                   count   share
--------------------  -------  ------
followed              651,528  61.30%
stopped                82,257   7.74%
  of them contested    14,366   1.35%
  of them to discuss        0   0.00%
undecided             329,064  30.96%

entry                    says    selects  decides
-----------------------  ------  -------  -------
class-follow             follow   10,828   10,743
contents-follow          follow  162,837  157,844
…
lock Час                 stop         23       23
```

This is for the wiki as a whole, without a topic. An entry **selects** the links that it speaks of
and **decides** those where it is the one named; several entries often select one link. `rulebook` is
the version: twelve digits that change with any file of the rulebook. `cache` is what is [kept of the
rules](#what-is-kept-where). Notes at the end name what the
rulebook speaks of and the graph or the statements lack.

### rules

Which rules overlap, which contradict each other, and which are of no use any more:

```text
rule                  says    selects  decides    alone  alone in topics  contested alone
--------------------  ------  -------  -------  -------  ---------------  ---------------
head-follow           follow  215,999  190,612   51,674              509              750
occupation-follow     follow      691      284      279                0                0
…

every rule decides a link that the others leave otherwise, or shows that one is contested

rule                  other rule            both select  of the rule's  of the other's  they say
--------------------  --------------------  -----------  -------------  --------------  ------------
head-follow           split-follow               92,065          42.6%           31.5%  follow
split-follow          time-stop                   2,468           0.8%           19.4%  the opposite
…
40 pairs of rules with no link in common
```

**alone** is how many links would be in another state without the rule: undecided instead of followed, say, or followed instead of stopped.
**alone in topics** counts the links for which that is so only for a subject or a topic with a file. **contested alone** counts the other
links that only the rule shows to be contested, or keeps from being so. A rule with 0 in all three changes nothing for the wiki, the subjects and the topics with a file, and is named below the table; when not
all the statements that it asks for were fetched, nothing is known of it, which is said instead. Of two rules that say the same neither is needed while the other is
there, so take out one and look again. The second table has every pair that selects links in common, the most first. It counts what
the rules select without a topic, so `NOT EXISTS` about `?topic` keeps nothing out there.

### list

```text
topic       Музика
run         20261201 of uk.wikipedia
statements  20261224, from Wikidata's query service
rulebook    f5ccb50ebb5e
project     Музика, by the topic's name
articles    39,130 certain, 7,827 undecided (0 of them contradictory), 0 left out by outside
categories  6,548 over followed links, 10,522 over all that are not stopped
links       14,273 followed, 554 stopped, 5,570 undecided, of those from these categories

undecided links that would settle the most articles:
  1,493  Музичні твори > Пісні
    623  Музичні твори > Мюзикли
    503  Музичні твори > Музичні фільми
…
```

The same text is in `muzyka.tsv.about.txt`. The ten links are where a new entry helps this topic
most. The list is tab-separated: `page_id`, `title`, `item` (Wikidata's), `part`, `way` (the
categories from the topic to the article), `entries` (what decided each link of the way), `quality`,
`importance` and `ratings`:

```text
1273218	Анна Моффо	Q235105	certain	Музика > Музика за країною > Опера за країною > Оперні співаки за країною > Італійські оперні співаки	head-follow | split-follow | split-follow | head-follow	III	середня	Музика: III, середня
```

`ratings` has what every project of the wiki says of the article, its quality and then its
importance: `Київ: II, низька | Фізика: III, ?`, where `?` is a grade that the project says is
unknown. Of these, `quality` is that of the topic's own project, and when it has none the best that
any project gives. `importance` is that of the topic's own project alone, since what matters to
another says nothing of this topic. The topic's own
project is the one that its file [names](#a-rulebook), else the one with exactly the name of the
topic's category; the summary's line `project` says which it is and why. When there is neither,
`importance` is empty and `list` says so. It then also tells the project that has rated much of the
topic and little else, if there is one, but does not use it: a wider project's importance is not
the topic's. An article that nobody has rated has three empty cells; when all are empty
because no ratings are kept, `list` says so.

When a [link to discuss](#links-to-discuss) keeps articles out, `to discuss` tells how many, each article once: those that are only behind
such links, and so in no part of the list, and those that an undecided link brings too, which stay in the undecided part. The line below it tells
how many of them all would be certain and how many undecided if the links were followed. The links stand at the end, each with its own numbers and its
question; an article may be behind several of them.

With `--past-discussed` the list is the wider one that it would be if the links to discuss
were followed, and a line `to discuss` says how many of them are below the topic, or that none is.

A file that is there already is replaced whole or not at all. The undecided part of a topic can be
large: that of "Фізика" takes over 700 MB, for each row has its way. An
output may not be a file that the tool reads, nor stand in the rulebook's folder or in that of the
kept files.

### Beside another wiki

A project of another wiki, such as WikiProject Chess of the English Wikipedia, has its own view of
what belongs to a subject, how good each article is and how much it matters. `--beside FILE` writes its
articles to a file of their own, each with its place in the topic here. The project is named by a line
of the [topic's file](#a-rulebook), and `prepare` reads it:

```bash
java -jar "$JAR" list --wiki uk.wikipedia --topic Шахи --out shakhy.tsv --beside chess.tsv
```

The articles are matched by their Wikidata items. The columns are `part`, `page_id`, `title`, `item`,
`their_title`, `their_quality`, `their_importance`, `quality` and `importance`. The words of the other
wiki are in the columns `their_…` alone; `quality` and `importance` are this wiki's, as in the list. The
rows are in the order of their importance, then of their quality: what matters most there comes first.

| `part` | Meaning |
|---|---|
| `certain`, `undecided`, `contradictory` | the article is in that part of the topic's list |
| `elsewhere` | the article is here, but the topic does not bring it, or an `outside` line leaves it out |
| `missing` | no article here has that item |

The summary counts them:

```text
beside      Chess of en.wikipedia, 20261231: 8,105 articles, 86 of them without an item
  1,798 certain, 412 undecided, 0 contradictory, 58 elsewhere, 5,751 missing
```

What to know when reading it:

- Their importance is for readers of that wiki, and for that project. The English one says little of
  subjects of Ukraine.
- A good article there is a source to translate or to compare with. It says nothing of ours.
- An article here without an item, or with a wrong one, has its subject counted as `missing`. An
  article there without an item is only counted, in no row.
- "Here" is this wiki on the day of the run, while the project is as `prepare` read it. An article
  written since the run is still `missing`: look before you write one.
- Many projects give no importance. The summary then says so.
- The order knows the words of the English Wikipedia (`Top`, `High`, `FA`, `GA`…). For a wiki that uses
  others, the rows are in the order of the titles there.
- Only wikis with the extension PageAssessments have such projects. The project's name is written as
  that wiki writes it, capitals too.

### explain

```text
Майкл Фарадей is certain in Фізика

way 1, 4 links:
  Фізика > Фізика за країною: followed by head-follow
  Фізика за країною > Фізики за країною: followed by split-follow
  Фізики за країною > Британські фізики: followed by contents-follow
  Британські фізики > Англійські фізики: followed by contents-follow
…
```

The first way is the one that the list gives. For an article that is not in the list it gives the
shortest way that was closed, and by what:

```text
AMBER (Дуже великий телескоп) is not in the list of Астрономія: every way to it is stopped; the shortest, 2 links:
  Астрономія > Астрономічні установи: followed by inflected-follow
  Астрономічні установи > Європейська південна обсерваторія: stopped by organisation-stop
```

A way that a [link to discuss](#links-to-discuss) closes is told as `stopped by link discuss …`. An article that only such links keep out is said to be behind them, with each question; it
is not told as "not in the list". Of an undecided one it says when such a link would make it certain.

The rulebook's notes, which `status` and `list` give too, go to the standard error.

Other answers: the run has no such article; the article is not below the topic, so no links lead to
it from there; or it was not looked far enough, since a tangle has more ways than can be gone
through.

### wrongs, leaks, gaps, overlaps and cuts

They find what to look at next, and change neither the rulebook nor a wiki. What a command that judges may write is the
vote of the other wikis, kept beside the graphs so that the next one need not make it again. Each begins with the answer, and says
how many findings or links it leaves out.

| Command | What it finds |
|---|---|
| `wrongs TOPIC` | the links by which clearly wrong articles come into a subject of `subjects.tsv` |
| `leaks` | the places by which subjects reach what `foreign.tsv` says is foreign to them |
| `gaps` | groups of undecided links that would settle the most articles |
| `overlaps` | pairs of subjects that share more articles than they may, and the links that bring them |
| `cuts` | entries that keep a topic's own articles out of its list |

```text
Філософія: 240,929 articles of its list, the undecided ones too, are clearly wrong; stopping the 10 links below, in their order, takes 44,572 (18.5%) of them away and leaves 196,357
Of the 196,357 left: 178,020 in categories that are mostly clearly wrong, to which the links and places below lead; 8,888 in categories of which as many articles belong as are clearly wrong, or more; 9,449 only in categories of which fewer than 5 articles are judged as belonging or clearly wrong. So no link is marked for 18,337 of them
…
 2. Аналіз > Математичний аналіз
    brings 8,951 clearly wrong articles; stopping it loses 1,131 that belong; with them go 32 that differ between the wikis and 5,272 not judged
    without stopping the links before it: brings 8,950 clearly wrong articles; stopping it loses 1,131 that belong; with them go 32 that differ between the wikis and 5,271 not judged
    way: Філософія 16/1/2 > Методологія філософії 7/0/1 > Аналіз 13/0/9 > [Математичний аналіз 48/0/107] > Ряди та послідовності 10/0/19 > Числові послідовності 1/0/13 > Цілочисельні послідовності 2/0/91 > Прості числа 6/0/34 > 2 (число) 5/0/13 > Бінарні сполуки 0/0/5 > Оксиди 2/0/85 > Вода 8/0/37 > Водні організми 1/0/0 > Біота за океаном 0/0/0 > Фауна за океаном 0/0/0 > Риби за океаном 0/0/0 > Риби Атлантики 0/0/299
    or cut lower, in its place, with the links before it stopped:
      Математичний аналіз > Ряди та послідовності: brings 7,774, stopping it loses 834 that belong
      Ряди та послідовності > Числові послідовності: brings 7,766, stopping it loses 833 that belong
      Числові послідовності > Цілочисельні послідовності: brings 7,758, stopping it loses 833 that belong
      and 6 further links on the way, bringing some alone
      4 links below it on the way, bringing nothing alone
    Wikidata: none found (has use, P366, not fetched)
    …
    for Філософія alone in a new file of its own in topics/, or in marks.tsv for every topic (what others lose by it was not counted):
link	stop	Category:Аналіз	Category:Математичний аналіз	leads out of Філософія
…
```

- `wrongs` marks the link where a way leaves the topic. The mark may stand a step too high, so the links
  below it are given with what each would bring in its place, the links before it stopped. Then come the marked links that bring
  nothing alone with the findings of the first list stopped, since what is behind them comes by other ways too, and the places without a mark.
- `gaps` ranks by size, and a large gap is no advice to follow it: look at how many of its articles
  belong and how many are clearly wrong.
- An article behind a [link to discuss](#links-to-discuss) is not judged, whatever other way brings it: `wrongs` leaves it out and says how many
  it left out, and `gaps` counts it as not judged and says how many of those there are.
- `wrongs` says where the wrong articles are that stay: in mostly wrong categories, to which further links and places lead, or in
  categories that are not mostly wrong or have under 5 judged articles, for which no link is marked.
- `leaks` can find nothing while `foreign.tsv` is empty. It says so; that does not mean that there are no leaks. Pairs with a category
  that the run does not have are counted apart. It reads one way for each pair, a shortest one. For a lock that it offers it counts how many of the pairs
  through the category are reached no more with this lock alone; the others can still be reached. What topics lose by the lock was not counted.
- `overlaps` compares the `general` subjects of `subjects.tsv`, and names the `local` ones, which it does not compare. An article that both of two
  subjects lose by a stop is counted for each. What leaves a subject's certain articles may stay among its undecided
  ones by another way; the numbers under "certain and undecided" say what leaves the list.

#### The lines that are offered

A finding may end with a line for the rulebook, as it stands in the file, with tabs between its cells. `cuts`, for one:

```text
 6. lock Абстрактні поняття, in Філософія
    keeps out: 7,577 belong, 76 differ between the wikis, 106,935 clearly wrong, 139,128 not judged
    one link after another, opening it brings:
      Абстрактні поняття > Структура: 7,574 belong, 75 differ between the wikis, 106,934 clearly wrong, 139,126 not judged
        way: …
        no line is offered: of what it brings to Філософія more is clearly wrong than belongs
      Абстрактні поняття > Переконання: 3 belong, 1 differ between the wikis, 1 clearly wrong, 2 not judged
        without the links before it: 27 belong, 2 differ between the wikis, 9 clearly wrong, 21 not judged
        way: …
        for Філософія alone in a new file of its own in topics/, or in marks.tsv for every topic (what others gain by it was not counted):
link	follow	Category:Абстрактні поняття	Category:Переконання	brings to Філософія: 27 belong, 9 clearly wrong, 2 differ, 21 not judged; was stopped by lock Абстрактні поняття
```

To take one for `marks.tsv`, give it to `test` and then to `accept` ([how](#test-accept-and-reject)); one for a topic's own file is written there by hand.
`Category:` is understood on every wiki. A terminal may copy the tabs as spaces, so take the line from an
output that was written to a file (`> cuts.txt`). A topic's new file begins with its `topic` line ([a rulebook](#a-rulebook)).

- **What it promises:** the line is offered by numbers that hold when it is taken alone. A finding's links are found one after another, and the first numbers
  of each are counted with those before it stopped (`wrongs`, `overlaps`) or opened (`cuts`). Where the link alone does something else, a line
  "without stopping the links before it" or "without the links before it" says what. `gaps` counts each link alone, and `leaks` what each lock alone ends. The reasons in the lines of `cuts` and
  `gaps` hold the numbers of the link alone; those of `wrongs` and `overlaps` hold none, and that of a lock counts the ways through its category, not those that it ends, so look at the numbers above them.
- **When there is none:** `cuts` and `gaps` offer no line where more is clearly wrong than belongs or none belongs, `gaps` none where a topic that would
  get articles has no judge, `wrongs` none where more that belongs would leave than is clearly wrong, by either count, or where the link alone takes no wrong article away.
  `overlaps` offers none where the link alone ends no sharing; it asks no judge whether what leaves belongs.
  `leaks` offers no lock that alone ends no leak, none for a subject, and none where one subject alone goes astray. The reason stands in the line's place.
- **When few are judged,** under a tenth of the articles that the link alone moves, a sentence before the line says so: `only 107 of 20,206 are judged: the numbers say little`.
- **What it does not:** that the link is right. The judges err, and articles that they do not judge move too: with this repository's rulebook `cuts` offers
  Біологія the link "Династії > Чингізиди". Look at the link before you take its line.
- **In `marks.tsv` it holds for every topic.** `gaps` counts every subject of `subjects.tsv`, those too for which a lock or a rule stops the link now: a `link`
  line wins over both, so it opens the link there as well, and "its line would also open it" says what comes. Counted is what becomes certain; where a stop is opened, more may come as undecided. `cuts` and `wrongs` count one topic and `overlaps` two; what others gain
  or lose was not counted, and they say so. In a topic's own file a `link` holds for that topic, and wins over `marks.tsv`.
- **A line with a character that is not seen,** such as a zero-width space in a category's name, is not printed: the character is shown as an escape (`\u200b`), and a copy of that would name another category. What is
  said before the line stands. `test`, `accept` and `reject` take such a name when it holds the character itself, which bash writes in `$'…'`: `test $'lock | Ray\u200bs | reason'`.
- **Where a person's line for the link stands already,** `cuts`, `wrongs` and `overlaps` name its file and line. Two for one link in one file are a mistake, so
  the new line takes its place. So are two `share` lines for one pair.

#### What the judges need

`leaks` and `overlaps` ask no judge. All six tell which statements the rules and the topics' files name and the kept file lacks. The others ask two, which say of an article whether it belongs to a subject or is clearly wrong there:

- **Wikidata**, by the statements that `prepare` fetches and, when it is there, [`concepts.tsv`](#concepts).
- **The vote of other wikis:** whether those of `references` in `wiki.tsv` have the same article, by its item, under their category of the
  subject. It needs the graphs of two at least, each made once for a run:

```bash
java -Xmx4g -jar "$JAR" prepare --graph-only --wiki de.wikipedia --run 20261201
```

One judge is enough, and the other makes it surer. The one that is missing is told on the standard error, with what makes it:

```text
judges: reference de.wikipedia: no graph is kept; make one with: prepare --graph-only --wiki de.wikipedia --run 20261201
judges: vote: there is no vote: graphs of 0 reference wikis are kept, and two are needed
judges: wikidata: no P361 statements of every item: prepare fetches them
```

A topic for which they judge under 100 articles has no judge. The command says so, which is not to say that nothing is wrong there.

### discuss

`discuss` lists the [links to discuss](#links-to-discuss), with what is behind each for every topic of `subjects.tsv` and every one with a file, and what the
judges say of it:

```text
topic       link                                    articles  only behind  also undecided another way  would be certain  would be undecided  belong  differ  wrong  question
----------  --------------------------------------  --------  -----------  --------------------------  ----------------  ------------------  ------  ------  -----  --------
Біологія    Біологія > Організми                      47,301       40,985                       6,316            36,715              10,586  46,584      60     47  …
Біологія    Історія біології > Види за роком опису    43,699       37,135                       6,564            43,393                 306  43,590       1      0  …
Література  Література > Пісні                         6,224        4,033                       2,191             5,460                 764     509     401  2,767  …
```

(These numbers are of a rulebook with 84 links to discuss. That of ukwiki in this repository has none, and `discuss` says so.)

All the links to discuss are taken as open for these counts, so an article may be behind several of them and is counted for each. `articles` is split
twice: into those `only behind` such links and those `also undecided another way`, which are in the undecided part of the list
already; and into those that `would be certain` and those that `would be undecided`. A link by which no topic would gain anything has "nothing comes over it today" in the place of a
topic: no topic comes to its category, or other ways bring the same articles as well already. `--wikitext` gives a table to paste into a
wiki page: an `http` or `https` address in a question is a link there, and everything else of it plain text; the headers are English. What `--most` leaves out
of it, and that there is no link to discuss, is told on the standard error, so the table stays clean. The tool posts nothing.

### test, accept and reject

The examples of this section and the next are of ukwiki's run of 2026-12-01 with a larger rulebook than this repository's, so the numbers of yours will differ.

They try one **entry** of the rulebook: a rule, given as its `.rq` file, or a line of `marks.tsv`, in quotes and with ` | `
or tabs between its cells. `test` writes nothing:

```bash
java -Xmx4g -jar "$JAR" test --wiki uk.wikipedia 'link | stop | Методологія філософії | Аналіз | leads out of the topic'
```

```text
would be accepted: possible overlap falls and hardly anything is lost
entry       link stop Методологія філософії > Аналіз
it is in marks.tsv already, with the reason: holds the analysis of every science
…
it speaks of 1 link and decides 1 of them, 1 of which nothing else decides
no other entry says the opposite of one of its links
…
articles of  certain  come  go  with undecided   come      go
-----------  -------  ----  --  --------------  -----  ------
Філософія      3,824     0   0         928,816      0  -4,366
23 subjects without a change

what the judges say of the articles that come or go, all subjects together:
  certain and undecided, 4,366 go: 4 belong, 68 differ between the wikis, 2,605 clearly wrong, 1,689 not judged
…
certain and undecided articles: 0 come and 4,366 go
  links by closing take away 4,366, each counted with those above it done:
  1. Методологія філософії > Аналіз: 4,366 (100.0% so far)
     of Філософія 4,366
     way: Філософія > Методологія філософії > Аналіз
…
```

The first line is the answer, by the measures. Below it stand the numbers, what each subject gains and loses, what the judges say of
the articles that come or go, the links that caused it, each counted with those above it done, and 20 of the entry's links to read, always the same ones for the same entry and run. The
rulebook without the entry is compared with the rulebook that has it, so an entry that is there already
can be tried too. An entry may take the place of another: a rule of the one of its name, a `link` of the same one with another word, a
`share` of the one of the same pair with another percentage. `test` then says `replaces: …` with the old reason, and `accept` needs
`--reason`. A rule's numbers are then of the
rulebook without either text and with the new one, which `test` says; the two texts are compared by `diff`.

**How much is judged.** An entry may move articles that no judge speaks of, and then its answer rests on few. So `test` counts them, for the
certain lists and for those with the undecided:

```text
what the judges say of the articles that come or go, all subjects together:
  certain, 141 come: 3 belong, 4 differ between the wikis, 4 clearly wrong, 130 not judged
```

When under a tenth is judged, a sentence below the answer says so, in the table of several and in the log too: `of the certain articles that come or go only 11
of 141 are judged: the numbers say little`. It bars nothing: look at the links yourself.

**From a finding to an entry.** A finder prints a [line](#the-lines-that-are-offered) as it stands in the file. Write its output to a file, and give the line by its
number there, in double quotes, which keep its tabs and an apostrophe:

```bash
java -Xmx4g -jar "$JAR" cuts --wiki uk.wikipedia > cuts.txt
grep -nP '^(link|lock|share)\t' cuts.txt
java -Xmx4g -jar "$JAR" test --wiki uk.wikipedia "$(sed -n 79p cuts.txt)"  # 79 is one of the numbers that grep gave
```

`test` and `accept` put it into `marks.tsv`, where it holds for every topic, while `cuts`, `wrongs` and `overlaps` counted one topic or two. So `test` may say something
else of it. A line for one topic alone goes into the topic's own file by hand, which no command tries; `diff now {folder}` with a changed copy of the rulebook does.

**Links to discuss.** What is behind them is judged on neither side, and `test` tells for which topics and how many articles. Leaving
them out moves the numbers by itself, so scores with links to discuss are not to be compared with scores without them, or with others. An entry can open or close another way to such
articles. Then a `warning:` says how many of the articles that come or go nobody has judged, a line below the table says it by
subject, and `accept` needs `--reason`.

| Answer | Meaning | `accept` |
|---|---|---|
| accepted | it does what it is for, and no harm over the limits is seen; a `warning:` below names a subject that falls all the same | writes it |
| left out | it gains too little, or costs too much beside its gain, such as when it cuts a subject, brings clearly wrong articles, or loses a tenth or more of what it gains. The answer says which | writes it only with `--reason` |
| rejected | its own measure or the score gets worse | writes it only with `--reason` |
| refused | it adds a loop, or puts two subjects above the share they may have in common, or puts a subject inside another that is not `nested`, or a line of `marks.tsv` forbids it | never writes it |
| no verdict | a rule whose statements are not all fetched: nothing is known of it, and the numbers are without them. `prepare` fetches them. When even these numbers refuse it, the answer is "refused" | writes it only with `--reason` |
| no verdict | a `share`, `nested` or `avoid` line, which decides no link: what it changes is told | writes it; its own reason goes into the log |
| no verdict | a `link`, `discuss` line: no number judges a question of scope; what is behind the link is told | writes it; its question goes into the log |

#### Several at once

`test` takes any number of entries, or `--all` for every one of the rulebook, and then gives a table with a line for each:

```bash
java -Xmx4g -jar "$JAR" test --wiki uk.wikipedia --all
```

```text
173 entries, each tried alone against today's rulebook: one that is in it by taking it out. After an accept or a reject try the rest again, …
…
entry         verdict   by                                                          right           found           score           come  go  first link behind it
------------  --------  ----------------------------------------------------------  --------------  --------------  --------------  ----  --  --------------------
lock Процеси  accepted  possible overlap falls and hardly anything is lost          0.944 (0.0000)  0.525 (0.0000)  0.752 (0.0000)     0   0  Процеси > Процеси за природою -241,297
…
```

- Each line says what `test` of that one entry says, which has all the rest: the numbers with their intervals, the subjects, every link behind
  the change. A long reason is cut in the table. What was rejected before, replaces another, or has a `warning:` is told below it.
- **The entries are tried each alone, not one after another**, against the rulebook as it is now. Two that do the same can both be told as of no
  use, for each is tried while the other is there. So accept or reject one, then try the rest again.
- The rules come first, then the lines of `marks.tsv`, in the files' order. One that names what the run lacks is `not tried`, and one that
  the rulebook's own lines forbid is `refused`; both say why.
- It loads once and shares what all the trials need. Several are tried at once, as many as the
  memory has room for; the answers are the same with any number. Nothing is written.

`accept` writes the entry into the rulebook, a rule under the name of its file, and a line into the
rulebook's log, `log.tsv`. When one cannot be written, as on a full disk, neither is changed. A program that is killed between the two leaves the entry without its
line in the log, and both files whole: the same `accept` again writes the line ([what it then lacks](#a-killed-command)). An entry that is there already gets only the line in the log, and keeps the reason it has.
The old text of a rule that it replaces is kept in `rejected/`, as by `reject`, and the answer and the log say under which name.
When it does not accept, it says why, writes nothing and ends with status 2. Whatever keeps it from writing is told
after `nothing is written:`, such as a file that is read-only or that somebody changed while the entry was tried, or a rule's file that is a link to another one, or that another one is a link to.

`reject ENTRY --reason TEXT` takes the entry out of the rulebook when it is there, and writes the line into the log. A
rule's file is not deleted but moved to `rejected/` in the rulebook's folder, where no command looks for rules, with the day in its
name when one of that name is there already; the reason that a line of `marks.tsv` had goes into the log. The next
`test` of the same entry begins with that line. An entry that names what the run lacks is rejected too, but not tried, which the answer and the log say. A rule counts as the same when its text is, a mark when it
says the same, whatever its reason and the order of a `share`'s pair.

A rule or a lock that an `except` line of a topic's file names is not rejected: the answer gives the file and the line, which you take out first.

##### A killed command

`accept` and `reject` change the rulebook first and write the line of the log last. After a kill between the two the rulebook can be read (but for a rejected rule to which the file of another rule is a link), and only the line is missing:

- **`accept`:** run it again, and it writes the line. When the entry had taken the place of another, the line lacks `replaced: … with the reason: …`, and for a line of `marks.tsv` its numbers are against no entry and not against the old one. So write in `--reason` what it replaced; `git diff` shows it, and the old text of a rule is in `rejected/`.
- **`reject` of a line of `marks.tsv`:** run it again. The line of the log lacks the reason that the line had.
- **`reject` of a rule:** its file is in `rejected/` already, so the same command finds none. Give it the file there: `reject …/rejected/{name}.rq --reason TEXT`. When it has a day in its name there, copy it elsewhere as `{name}.rq` and give that, since the log names a rule by its file.

Last of all they read the rulebook again, and take everything back when it is not the one of before with that one change; after a kill during this such a change may stay, with its line.

When the disk refuses more writes in the middle, so that the first file cannot be put back either, the command says so: what failed first, which file still has the change, and where its old text is. A file that somebody changed in the meantime is not put back either: it is left as it is, and named in the same way.

Two commands never write to one rulebook at a time: one waits, up to 30 seconds, until the other is done. The file
`.lock` that is left in the folder means nothing by itself and is not in the repository. A killed command may leave files `.mediawiki4s-….part` there too, which nothing reads and which can be deleted.

`log.tsv` has a line for each entry accepted or rejected, and none is ever changed: `date`, `run`, `rulebook` (the
version it was tried on), `verdict`, `entry`, `sha256`, then `right`, `found`, `score`, `reach`, `overlap` and `settled`, each
without the entry and with it (the first three are those of `test`: means over the general topics that are judged, `right` only over those that have a judged certain article on both sides), `left_out`, how many judged articles of the general topics are behind links to discuss and so left out of `right`, `found` and
`score` (lines with another number there are not to be compared), and `reason`: yours, what the entry replaced or where it was moved to, what the numbers said, and the first three links behind the
change, with the count of all that are decided otherwise. The
log is in the repository, so name nobody in a reason.

### diff

`diff A B` compares two rules or two rulebooks, and writes nothing. Each of the two is a rule's `.rq` file, a rulebook's
folder, or `now`, the rulebook as it is. Here a stop rule that lacks one line is compared with the one
that has it:

```bash
java -Xmx4g -jar "$JAR" diff wide.rq bots/topics/rules/uk.wikipedia/rules/event-stop.rq --blame --wiki uk.wikipedia
```

```text
A selects 6,437 links that B does not, and B selects no link that A does not; both select 19,454
A  wide.rq
B  bots/topics/rules/uk.wikipedia/rules/event-stop.rq

only in A, 20 of 6,437 links, drawn at random and the same each time:
  Захоплення > Кулінарія: now undecided
  Історія за країною > Історія Ямайки: now followed by split-follow
…
certain and undecided articles: 771,157 come and 0 go
  links by opening bring 771,157, each counted with those above it done:
  1. Сприйняття > Спостереження: 185,069 (24.0% so far)
…
```

- Of two rules it tells the links that only one selects, in SPARQL `A MINUS { B }` and the other way round,
  without a topic.
- Of two rulebooks it tells the links that are followed or stopped in only one of them, and by what in each; the lists that
  differ, of the subjects and of every topic that has a file in either, by a link or by an `inside` or `outside` line; and
  every line and rule that only one of them has, also one that changes neither. A
  rule beside a rulebook stands for the rulebook as it is now with that rule.
- What only one side names and the run lacks is told as a warning, for a mistyped category changes no link either.
- `--blame` tells which links move the most articles on the way from A to B. Two rules are each put into
  the rulebook as it is now, without the other, and their lists are compared too.

## What the words mean

| Word | Of | Meaning |
|---|---|---|
| **followed** | a link | what is below it belongs to the parent's subject |
| **stopped** | a link | what is below it is only associated with the parent |
| **contested** | a stopped link | a follow rule and a stop rule both select it, and neither has all the other's conditions; stop wins |
| **to discuss** | a stopped link | whether it belongs is for the wiki to decide ([links to discuss](#links-to-discuss)) |
| **undecided** | a link | no entry speaks of it |
| **certain** | an article | it is in the topic's own category or in one that followed links reach, or an `inside` line takes it in; no `outside` line speaks of it |
| **undecided** | an article | no link of some way to it is stopped, but every such way has an undecided link |
| **contradictory** | an article | an `inside` and an `outside` line both speak of it |

A `link` wins over a `lock`, and a `lock` over the rules. Of two rules that disagree, one that has
all the other's conditions and more wins; two whose conditions are too many and too alike to compare in
a moment count as neither having more. The order of the files and lines never matters.

Certain means that the rulebook says so. It does not mean that a person has looked.

## A rulebook

A rulebook is a folder of text files, tab-separated but for the rules. An empty line and one that
starts with `#` say nothing. Mistakes are printed with their file and line, every one of the
tables and the first of each rule file, and nothing else is done until they are mended.

| File | Lines |
|---|---|
| `wiki.tsv` (needed) | `wiki`, `prefix` (of its category namespace), `root` (the category all articles should be below), `references` (other wikis, whose vote [judges](#what-the-judges-need)) and, if the wiki has one, `split`: the word of a split's title, "за" in "X за країною", which no command uses yet |
| `rules/{name}.rq` | one rule in each file |
| `marks.tsv` | `lock`, category, reason: nothing below it is followed, from any topic. `link`, `follow` or `stop`, parent, child, reason: this one link. `link`, `discuss`, parent, child, question: it stops until the wiki has decided ([links to discuss](#links-to-discuss)). `share`, category, category, percentage, reason, and `nested`, inner, outer, reason: what two subjects may have in common, for `overlaps` and the judges. `avoid`, property, reason: no rule may use it. A second line of the same is a mistake |
| `subjects.tsv` | `general` or `local`, category: the topics that the [finders](#wrongs-leaks-gaps-overlaps-and-cuts) look at; `overlaps` compares the `general` ones alone. `main`, category: a main subject, under one of which every article should be; a category may be both |
| `topics/{name}.tsv` | what holds for one topic only |
| `log.tsv` | what was accepted and rejected; written by the tool alone |
| `rejected/{name}.rq` | rules that `reject` took out, and old texts that `accept` replaced; not read |
| `ratings.tsv` | how the wiki names the categories of the articles that its projects have rated: `project`, the word before a project's name; `kind`, `level` and `importance`, each with a grade's word, or `-` for none, and how a name begins or ends. The best grade comes first, `kind` and `level` in one order. A wiki without the file has no ratings |
| `foreign.tsv` | subject, category plainly not of it, another than itself: for `leaks` |
| `concepts.tsv` | for the judge that asks Wikidata: `lock`, item, reason. `topic`, category, `in` or `out`, item, reason ([below](#concepts)) |

A lock is for a vague category, one whose members have nothing in common, such as "Час". A sound
category that leaks is not locked: a `link` below it is stopped instead.

A topic needs no file. One that has a file names its category first:

```text
topic	Категорія:Козацтво
except	event-stop	uprisings and wars are the topic itself
except	organisation-stop	so are hosts and regiments
```

`except` takes a rule (by its file's name) or a lock (by its category) away for this topic. The file
may also have `link` lines, and lines about the articles' own statements:

```text
inside	P641	Q718	with subclasses	articles whose sport is chess
outside	P31	Q5	people are not wanted in this list
```

`with subclasses` is optional and takes the item's subclasses in too.

One more line names the wiki's project for the topic, whose ratings the [list](#list) shows first. It
is needed only when the project has another name than the topic's category:

```text
project	Залізниця
```

`project	-` says that the topic has no project, not even one with its name.

A `project` line of three cells names a project of another wiki, to [compare the topic
with](#beside-another-wiki). It may stand beside the line of the wiki's own:

```text
project	en.wikipedia	Chess
```

### Links to discuss

Whether some links belong is not for one person to say: is every article about a species an article of biology? Such a
link is written with its question, or with the address of the discussion, in `marks.tsv` or in a topic's file:

```text
link	discuss	Категорія:Біологія	Категорія:Організми	is every species an article of biology?
```

Until the wiki has decided, it stops as `link`, `stop` does. But it is no verdict: `status` counts these links apart, `cuts` and `gaps` do not list them as
mistakes, the judges are not asked about what is behind them, neither for the topic nor against it, [`discuss`](#discuss) tells what is behind each, and
`list --past-discussed` gives a topic's list with them followed. A topic's own `link` wins over the wiki's, so
a topic can follow what the wiki still discusses. When the wiki has decided, write `follow` or `stop` in the place of `discuss`,
with the discussion's address as the reason. One link has one line: `discuss` beside `follow` or `stop` for the same
link in one file is a mistake.

### Concepts

The judge by Wikidata asks which articles belong to a subject: one whose class, occupation, genre
or other statement leads to what the subject is about, as in `occupation: chemist, works in chemistry`. Some
concepts lead there wrongly. `concepts.tsv` names them by their items. It changes no list and decides no link, and a rulebook can do
without it:

```text
lock	Q795052	individual: every person is one, and biology and philosophy have it as a facet
topic	Категорія:Біологія	in	Q16521	taxon: every article about a species has this class
topic	Категорія:Астрономія	out	Q22719	spaceflight: engineering, and holds every astronaut
```

- `lock` is for a vague concept: nothing below it belongs to any subject because of it. The article about the
  concept itself may still belong.
- `topic … in` gives a concept, and all kinds of it, to one subject, even a locked one. `topic … out` takes one away
  from it. Take away what is not the subject's by its own name; if only something below it is wrong, name that. The category must be a `general` or `local` one of `subjects.tsv`.
- Two locks of one item, or two lines of one item for one subject, are a mistake.

An article about something of another subject counts as wrong, unless Wikidata puts it in both subjects, or the two are
`nested` or `share` articles. So write those lines of `marks.tsv` first.

### Writing a rule

A rule is a pattern in SPARQL, the language of Wikidata's query service. It selects links: a `?child`
in its `?parent`.

```sparql
# follow
# reason: a split of a subject "за" something holds only parts of that subject, as "Пісні за мовою" holds "Пісні мовою африкаанс"
?child mediawiki:isInCategory ?parent .
?parent rdfs:label ?p .
FILTER(CONTAINS(?p, " за "))
```

The first comments must say `# follow` or `# stop`, and give the reason. A rule that should not hold
for topics of its own kind names the `?topic`:

```sparql
# stop
# reason: a category about one place holds everything that is in the place, as "Хеврон" in "Міста Ханаану"; a kind of place has a class above it and is left out
?child mediawiki:isInCategory ?parent .
?child schema:about/wdt:P301 ?m .
?m wdt:P31/wdt:P279* wd:Q27096213 .
FILTER NOT EXISTS { ?m wdt:P279 ?class }
FILTER NOT EXISTS {
  ?topic schema:about/wdt:P301/wdt:P31/wdt:P279* wd:Q27096213
}
```

The first `FILTER` keeps the rule to one place. A main topic with a class above it (P279) is a kind of
thing and not one thing, and what is below it may well belong. In `event-stop` the same line keeps
"Розділи фізики > Оптика" from being stopped.

What a rule may say:

- `mediawiki:isInCategory` (a category's parent), `rdfs:label` (its name, with spaces and without
  `Категорія:`), `schema:about` (its item), `mediawiki:pages` and `mediawiki:subcategories` (how many
  it has);
- `wdt:` with P31 (instance of), P279 (subclass of), P301 (a category's main topic), P425 (field of an
  occupation), P971 (the topics a category combines), P4224 (what a category contains) and P361 (part
  of), and `wd:` with an item;
- paths with `/`, `|` and parentheses, and `*` or `+` on one `wdt:` property;
- `FILTER` with `=`, `!=`, `<`, `<=`, `>`, `>=`, `&&`, `||`, `!`, `+`, `-`, `CONTAINS`, `STRSTARTS`,
  `STRENDS`, `REGEX`, `LCASE`, `SUBSTR`, `STRLEN`, `REPLACE`, `STRBEFORE`, `CONCAT`, and `EXISTS` and
  `NOT EXISTS`.

Anything else (`OPTIONAL`, `UNION`, `IN`, `SERVICE`, sub-queries, aggregates) is refused with its line.
Write a second rule instead of a union. After a change run `status`: it shows how many links the rule
selects and decides.

## What is kept where

| Folder | Files | Size for ukwiki |
|---|---|---|
| `~/.cache/mediawiki4s/topics` | `graph-{wiki}-{yyyyMMdd}.bin`, one for each run prepared | 147 MB |
| the same | `graph-{wiki}-{yyyyMMdd}.checked`, beside a graph whose run's files were checked | empty |
| the same | `statements-{wiki}-{yyyyMMdd}.tsv.gz`, one for each day | 62 MB |
| the same | `statements-….tsv.gz.mediawiki4s-copy`, the same statements in a form that is read faster | 120 MB |
| the same | `selection-{wiki}-….links`, the links that one rule selects, one for each text of a rule that was run | 133 KB each |
| the same | `vote-{wiki}-{yyyyMMdd}.bin`, what the wikis of `references` say of the subjects, made by the first command that judges | 14 MB |
| the same | `project-{wiki}-{name}-{yyyyMMdd}.tsv.gz`, a project of another wiki, one for each day read | under 1 MB |
| the same | `graph-{wiki}-{yyyyMMdd}.mounted`, beside a graph made of a [mounted](#on-toolforge) run with its `dumpstatus.json` | empty |
| `~/.cache/mediawiki4s/dumps` | the dumps' tables that `prepare` downloaded, laid out as at the dumps' site: `ukwiki/20261201/ukwiki-20261201-page.sql.gz` | the sizes that the dumps' site gives |

`$XDG_CACHE_HOME` takes the place of `~/.cache` when it is set. Nothing is removed by itself but the selections (below). Any of
these files can be deleted at any time: `prepare` makes them again, but the statements will be those
of that day. The copy of the statements needs no `prepare`:
the next command makes it from the text, also when the text is another one than it was made of. A file given with `--statements` gets such
a copy beside it too, unless its folder cannot be written to. Tables that an older version of the tool kept in `~/.cache/mediawiki4s/dumps` itself, all
side by side, are not read any more and never deleted: remove them by hand. A file named `.mediawiki4s-….part` is left by a program that was killed and is safe to
delete.

**What a rule selected is kept**, so the next command does not run the rule again. The file's name is made
of the rule's text, the topic when the rule needs it, and the very graph and statements that it was run on, so a rule that was edited is run, and a
file never has to be deleted for being old. `status` tells what they take. `prepare` removes those whose graph or statements are not
kept any more, those run on a file given with `--statements` among them, and says so. With `--folder` none are kept.

**The statements' day matters.** The query service gives those of the day it is asked, whatever the
run, a dump those of its own day. When the two are more than 45 days apart, every command warns, and so does the file beside a
list. To work on an old run again, keep the statements of its time and give them with `--statements`,
or take them from [a dump](#from-a-dump-of-wikidata) of that time.

Memory and time on ukwiki, on a desktop of 6 cores: `status`, `list` and `explain` run with `-Xmx1g`. With `-Xmx4g`, on a
computer that other programs kept busy, `status` took 10.8 to 11.9 seconds when nothing was kept of the statements and the rules, and
3.9 to 4.7 from then on, most of it for loading (three runs each, with the statements for judging in the file); a list whose undecided articles are written takes longer, and an idle computer less; making the graph takes half a minute once the
tables are there, with `-Xmx4g`. The commands that look for findings need `-Xmx4g`. With everything kept,
on the same busy computer, `leaks` took 3 to 4 seconds, `gaps`, `overlaps` and `discuss` 7 to 10, `cuts` 13 to 16, and `wrongs` of a wide topic 9 to 11,
or up to 33 when others used all the processors. The first that judges makes the vote of the other wikis too, which made `wrongs` take 21 to 36. With a rulebook of 173 entries `rules` took 4 seconds, `diff --blame` 5 to 6,
and `test --all` 37 to 53 on that computer. A larger wiki takes more: enwiki's graph needed about 10 GB.

## Without the network

With `--folder DIR` nothing at all is asked of the network. With `--wikidata DIR` beside it the
statements are made too. The folder holds the files of any number
of wikis and runs where the dumps' site has them, as `~/.cache/mediawiki4s/dumps` does:
`DIR/ukwiki/20261201/ukwiki-20261201-page.sql.gz`.

```bash
java -Xmx4g -jar "$JAR" prepare --wiki uk.wikipedia --folder DIR
```

```text
reading the run 20261201
the run 20261201: its files are not known to have been checked
graph of 425,493 categories, 1,445,165 articles and 1,062,849 links kept in {file}
statements left as they are, since --folder asks nothing of the network: none are kept, so run: java -jar bots/topics/cli/target/mediawiki4s-topics.jar prepare --wiki uk.wikipedia
```

With the run's `dumpstatus.json` beside them the files are checked by their size and
SHA-1. Without it every command that uses the kept graph says that they are not known to have been, and
so does the file beside a list, until a `prepare` without `--folder` makes that graph again from the
dumps' site, or from a [mounted](#on-toolforge) copy of it. The newest run of a folder is the newest with all four tables; an older run, whose
`categorylinks` names a category by its title and needs no `linktarget`, is taken with `--run`. The other commands take `--folder` too, but then read the run's tables each time; after a
`prepare` with it they need it no more.

## On Toolforge

[Toolforge](https://wikitech.wikimedia.org/wiki/Help:Shared_storage) has the dumps in a folder,
`/public/dumps/public`. When that is there, `prepare` reads the run from it and downloads no table:

```text
looking for the run; source: the dumps in /public/dumps/public
```

`MEDIAWIKI4S_DUMPS` names another folder laid out as the dumps' site is, on any computer. One that is not
there is refused before anything is done, and a run or a file that the folder lacks is told, never
downloaded instead. The folder is only read. `MEDIAWIKI4S_DUMPS=site` takes the site although
`/public/dumps/public` is there, as when the folder is behind it. `--folder` goes before all of these. The statements still come from
Wikidata's service, or with `--wikidata` from a dump of it.

Nobody checks these files by their SHA-1, only by their size, so `prepare` and `status` say that they are
not known to have been checked. `list` and `explain` do not, since nothing can be done about it there. The
graph of a run is made once and kept, as anywhere. Of a run without a `dumpstatus.json`, which is taken only
with `--run`, not even the sizes are compared: every command says so, and each `prepare` makes the graph
again. So it does with a graph that `--folder` made of such files. When a `prepare` with the same kept files later reads
the dumps' site instead, it makes that graph again from checked files.

## What is not there yet

- `split` of `wiki.tsv` is read and checked, and changes no answer.
- This repository's rulebook for ukwiki has no `concepts.tsv` and no `foreign.tsv`. So `leaks` finds nothing with it, and Wikidata's judge
  takes some things for a subject's that are not.
- Only ukwiki has a rulebook. Rules on Wikidata's statements carry over to another wiki; those on
  names, and the locks, do not.
- Its rules were chosen by measurement, but no person has judged their links yet. Lists on Ukrainian
  subjects are the least sure.

## Known gaps

- `contents-follow` joins any two categories that contain people, whatever they are known for, so the
  people of a science take in other people: the certain list of "Фізика" holds mathematicians and
  engineers. What it does to a topic, `wrongs` tells by the links that bring clearly wrong articles.
- The stop rules leave a kind of thing undecided, so more is reached than belongs: over undecided links
  "Фізика" reaches more than half of all articles, much of it through "Оптика".
- A rule sees one link, not the way that led to it: "below people only people" cannot be written.
- The query service gives only the statements of today. For an older run there must be a dump of
  Wikidata of its time.
- The query service leaves out the items that are scholarly articles, a dump has them: 39 with a page on
  ukwiki.
- A rule cannot use the properties that only the judging of articles asks for, but for P361 (part of).
- Statements that an older version of the tool kept have P361 (part of) only when a rule or a topic's file named it, and then of
  the wiki's pages and of the topics of its categories alone. The commands that judge say that the rest is missing; `list`, `status` and `explain` do not. Run `prepare` again.
- Without `--folder`, `prepare` always takes a run too: statements alone cannot be fetched.
- A connection that stalls without breaking, while the statements are fetched, is waited for without
  a limit: stop `prepare` with Ctrl-C and run it again.
- `IN` is refused, and one filter takes at most about 100 alternatives joined by `||`.
- A rule that takes over 30 seconds is stopped, and the command with it. A pattern of `REGEX` or
  `REPLACE` is refused with a count over 1,000 (`{1001}`) or with counts inside each other that come to
  more than 100,000, and so is one with more than 20 parts that may match nothing, such as `()?`, or
  with the flag `x`. A rule whose `REPLACE` or `CONCAT` makes a text of more than 10,000 characters fails.
- A title's first letter is raised as MediaWiki does it, but for Georgian, whose Mkhedruli letters
  Java raises and MediaWiki does not, for a few letters that MediaWiki writes otherwise (`ǆ`, `ﬁ`,
  `ŉ`), and for wikis in Turkish, Azerbaijani, Crimean Tatar and Karakalpak, where MediaWiki raises
  `i` to `İ` or `ı` to `Í`.
- Hidden categories and categories without a page are not in the graph. An article is found by its
  own title only, not by a redirect's.
- The kept graph has no checksum: a byte changed inside a title or a number is not noticed.
