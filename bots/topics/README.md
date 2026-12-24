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
export MEDIAWIKI4S_USER_AGENT="{tool}/{version} ({contact page or address})"
JAR=bots/topics/cli/target/mediawiki4s-topics.jar

# Once for each run of the dumps: the category graph, and Wikidata's statements of today
java -Xmx4g -jar "$JAR" prepare --wiki uk.wikipedia

# How much of the tree is decided, and by what
java -jar "$JAR" status --wiki uk.wikipedia

# The articles of a topic
java -jar "$JAR" list --wiki uk.wikipedia --topic Музика --out muzyka.tsv

# Why an article is in the list, or is not
java -jar "$JAR" explain --wiki uk.wikipedia --topic Фізика --article "Майкл Фарадей"
```

Only `prepare` uses the network. Wikimedia asks for a contact in the User-Agent; without one
`prepare` does not start.

## The commands

| Option | Commands | Meaning |
|---|---|---|
| `--wiki NAME` | all | the wiki, `{language}.{project}`, such as `uk.wikipedia` |
| `--run YYYYMMDD` | all | the run of the dumps (the newest) |
| `--rules DIR` | all | the rulebook's folder (`bots/topics/rules/{wiki}` below the current folder) |
| `--folder DIR` | all | read the run's files from this folder ([Without the network](#without-the-network)) |
| `--statements FILE` | all but `prepare` | the statements' file (the newest that is kept) |
| `--topic CATEGORY` | `list`, `explain` | any category of the wiki, with or without `Категорія:`, with spaces or underscores |
| `--out FILE` | `list` | where the certain articles go; `FILE.about.txt` is written beside it |
| `--undecided FILE` | `list` | write the undecided and contradictory articles too, to a file of their own |
| `--article TITLE` | `explain` | the article |
| `--most N` | `explain` | at most so many ways (10) |

`status` and `explain` answer on the standard output. What a person should know as a command runs
goes to the standard error. Exit statuses: 0 done; 2 a wrong option, a mistake in the rulebook, a
topic, article or run that is not there, or something that must be prepared first; 1 a dump, the
statements or a file failed, or java had too little memory; 3 anything else, such as no connection.

### prepare

It makes the graph of the newest run that has finished the tables it needs (`page`,
`categorylinks`, `linktarget` and `page_props`), or of `--run`. A run that is not there or not
finished stops it; another run is never taken in its place:

```text
the run 20261115 of uk.wikipedia cannot be used: it is not there; complete runs nearest to it: 20261101 before, 20261201 after
```

Then it fetches from [Wikidata's query service](https://query-next.wikidata.org/) what the rules may
ask, and the statements with every other property that a topic's file names. The service sometimes
cuts a long answer, so each set is counted first and asked again, three times in all, when it did not
come whole. A graph or a statements' file of today that is kept already is not made again. When you
add a property to a topic's file on the same day, delete the file of today first; `prepare` says so.

### status

```text
wiki        uk.wikipedia
run         20261201: 425,493 categories, 1,445,165 articles, 1,062,849 links
statements  20261224
rulebook    625b1a7a7904

links                  count   share
-------------------  -------  ------
followed             648,808  61.04%
stopped               91,156   8.58%
  of them contested   17,086   1.61%
undecided            322,885  30.38%

entry                    says    selects  decides
-----------------------  ------  -------  -------
class-follow             follow   10,828    9,916
contents-follow          follow  162,837  157,506
…
lock Час                 stop         23       23
```

This is for the wiki as a whole, without a topic. An entry **selects** the links that it speaks of
and **decides** those where it is the one named; several entries often select one link. `rulebook` is
the version: twelve digits that change with any file of the rulebook. Notes at the end name what the
rulebook speaks of and the graph or the statements lack.

### list

```text
topic       Музика
run         20261201 of uk.wikipedia
statements  20261224
rulebook    625b1a7a7904
articles    38,133 certain, 7,900 undecided (0 of them contradictory), 0 left out by outside
categories  5,873 over followed links, 10,301 over all that are not stopped
links       13,848 followed, 654 stopped, 5,280 undecided, of those from these categories

undecided links that would settle the most articles:
  1,557  Музичні твори > Пісні
    624  Музичні твори > Мюзикли
    503  Музичні твори > Музичні фільми
…
```

The same text is in `muzyka.tsv.about.txt`. The ten links are where a new entry helps this topic
most. The list is tab-separated: `page_id`, `title`, `item` (Wikidata's), `part`, `way` (the
categories from the topic to the article) and `entries` (what decided each link of the way):

```text
1273218	Анна Моффо	Q235105	certain	Музика > Музика за країною > Опера за країною > Оперні співаки за країною > Італійські оперні співаки	head-follow | split-follow | split-follow | head-follow
```

A file that is there already is replaced whole or not at all. The undecided part of a topic can be
large: that of "Фізика" takes over 400 MB, for each row has its way.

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
Футбол is not in the list of Фізика: every way to it is stopped; the shortest, 11 links:
  Фізика > Базові поняття фізики: followed by inflected-follow
  Базові поняття фізики > Фізичні величини: undecided
  Фізичні величини > Геометричне вимірювання: undecided
  Геометричне вимірювання > Розмірність: undecided
  Розмірність > Час: undecided
  Час > Дебюти: stopped by lock Час
  Дебюти > Засновані: stopped by event-stop
…
```

Other answers: the run has no such article; the article is not below the topic, so no links lead to
it from there; or it was not looked far enough, since a tangle has more ways than can be gone
through.

## What the words mean

| Word | Of | Meaning |
|---|---|---|
| **followed** | a link | what is below it belongs to the parent's subject |
| **stopped** | a link | what is below it is only associated with the parent |
| **contested** | a stopped link | a follow rule and a stop rule both select it, and neither has all the other's conditions; stop wins |
| **undecided** | a link | no entry speaks of it |
| **certain** | an article | it is in the topic's own category or in one that followed links reach, or an `inside` line takes it in; no `outside` line speaks of it |
| **undecided** | an article | no link of some way to it is stopped, but every such way has an undecided link |
| **contradictory** | an article | an `inside` and an `outside` line both speak of it |

A `link` wins over a `lock`, and a `lock` over the rules. Of two rules that disagree, one that has
all the other's conditions and more wins. The order of the files and lines never matters.

Certain means that the rulebook says so. It does not mean that a person has looked.

## A rulebook

A rulebook is a folder of text files, tab-separated but for the rules. An empty line and one that
starts with `#` say nothing. Every mistake of every file is printed with its file and line, and
nothing else is done until they are mended.

| File | Lines |
|---|---|
| `wiki.tsv` (needed) | `wiki`, `prefix` (of its category namespace), `root` (the category all articles should be below) and `references` (other wikis, for later checks) |
| `rules/{name}.rq` | one rule in each file |
| `marks.tsv` | `lock`, category, reason: nothing below it is followed, from any topic. `link`, `follow` or `stop`, parent, child, reason: this one link. `share`, category, category, percentage, reason, and `nested`, inner, outer, reason: for later checks. `avoid`, property, reason: no rule may use it |
| `subjects.tsv` | `general` or `local`, category: the topics that later checks are made on |
| `topics/{name}.tsv` | what holds for one topic only |
| `foreign.tsv` | subject, category plainly not of it: for later checks |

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
# reason: a category about one place holds everything that is in the place, as "Хеврон" in "Міста Ханаану"
?child mediawiki:isInCategory ?parent .
?child schema:about/wdt:P301/wdt:P31/wdt:P279* wd:Q27096213 .
FILTER NOT EXISTS {
  ?topic schema:about/wdt:P301/wdt:P31/wdt:P279* wd:Q27096213
}
```

What a rule may say:

- `mediawiki:isInCategory` (a category's parent), `rdfs:label` (its name, with spaces and without
  `Категорія:`), `schema:about` (its item), `mediawiki:pages` and `mediawiki:subcategories` (how many
  it has);
- `wdt:` with P31 (instance of), P279 (subclass of), P301 (a category's main topic), P425 (field of an
  occupation), P971 (the topics a category combines) and P4224 (what a category contains), and `wd:`
  with an item;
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
| the same | `statements-{wiki}-{yyyyMMdd}.tsv.gz`, one for each day fetched | 32 MB |
| `~/.cache/mediawiki4s/dumps` | the dumps' tables that `prepare` downloaded | the sizes that the dumps' site gives |

`$XDG_CACHE_HOME` takes the place of `~/.cache` when it is set. Nothing is removed by itself. Any of
these files can be deleted at any time: `prepare` makes them again, but the statements will be those
of that day. A file named `.mediawiki4s-….part` is left by a program that was killed and is safe to
delete.

**The statements' day matters.** They are always Wikidata's of the day they were fetched, whatever
the run. When the two are more than 45 days apart, every command warns, and so does the file beside a
list. To work on an old run again, keep the statements of its time and give them with `--statements`.

Memory and time on ukwiki, on a desktop of 6 cores: `status`, `list` and `explain` take about ten
seconds, most of it for loading, and run with `-Xmx1g`; making the graph takes half a minute once the
tables are there, with `-Xmx4g`. A larger wiki takes more: enwiki's graph needed about 10 GB.

## Without the network

With `--folder DIR` nothing at all is asked of the network. The folder holds the files of any number
of wikis and runs, named as the dumps' site names them (`ukwiki-20261201-page.sql.gz`) or as
`~/.cache/mediawiki4s/dumps` does.

```bash
java -Xmx4g -jar "$JAR" prepare --wiki uk.wikipedia --folder DIR
```

```text
reading the run 20261201
the run 20261201 has no status in the folder: its files were not checked
graph of 425,493 categories, 1,445,165 articles and 1,062,849 links kept in {file}
statements left as they are, since --folder asks nothing of the network: none are kept, so run: java -jar bots/topics/cli/target/mediawiki4s-topics.jar prepare --wiki uk.wikipedia
```

With the run's `ukwiki-20261201-dumpstatus.json` beside them the files are checked by their size and
SHA-1. The other commands take `--folder` too, but then read the run's tables each time; after a
`prepare` with it they need it no more.

## What is not there yet

- The commands that find and test new entries (`leaks`, `gaps`, `overlaps`, `test`, `accept`,
  `reject`) and the log of what was tried. `share`, `nested`, `foreign.tsv`, `subjects.tsv` and
  `references` are read and checked, and nothing uses them yet.
- Only ukwiki has a rulebook. Rules on Wikidata's statements carry over to another wiki; those on
  names, and the locks, do not.
- Its rules were chosen by measurement, but no person has judged their links yet. Lists on Ukrainian
  subjects are the least sure.

## Known gaps

- A rule sees one link, not the way that led to it: "below people only people" cannot be written.
- Statements can only be fetched as they are today, not as they were at an older run.
- P361 (part of) is not fetched, so no rule can use it.
- Without `--folder`, `prepare` always takes a run too: statements alone cannot be fetched.
- A connection that stalls without breaking, while the statements are fetched, is waited for without
  a limit: stop `prepare` with Ctrl-C and run it again.
- `IN` is refused, and one filter takes at most about 100 alternatives joined by `||`.
- A rule that takes over 30 seconds is stopped, and the command with it.
- A title's first letter is raised as MediaWiki does it, but for Georgian, whose Mkhedruli letters
  Java raises and MediaWiki does not.
- Hidden categories and categories without a page are not in the graph. An article is found by its
  own title only, not by a redirect's.
- The kept graph has no checksum: a byte changed inside a title or a number is not noticed.
