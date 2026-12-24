# Topic lists from a rulebook (design, 24 December 2026)

**Status:** proposed. The second of four steps towards reports on articles by topic; the first,
[typed dump tables](2026-12-23-typed-dump-tables-design.md), has landed. Background:
[the investigation of the dumps' schema](../../research/2026-12-23-dumps-schema-and-relations.md).

In this document **decided** marks what the owner chose; everything else is the author's proposal,
open to correction at review.

## Intent

A topic list is the set of a wiki's articles that belong to a topic, subcategories included. The
report (step 3) will ask of it which articles are popular but short, unillustrated or unsourced, and
how a topic compares between wikis.

Taking every subcategory does not work: from "Фізика" (physics) 395,567 of ukwiki's 433,082
categories can be reached. The way to military ranks, for example, is physical quantities, geometric
measurement, dimension, time, future, planning, strategy, military strategy, defence, armed forces.

The owner's direction (decided): **no guess per topic, no oracle, no single attempt, but a systematic
process**. Rules say what is surely inside and surely outside; rules that work are kept and rules that
do harm are named so that nobody tries them again; they are applied again and again, and the
undecided territory shrinks. Extremely vague categories are locked. Established rules may later be
enforced on the wiki.

Cutting trees by hand, topic by topic, has been tried for decades and tires a person out in a day or
two (decided: not the method). A rule or a lock is made once and serves every topic.

## Goals

- **One rulebook per wiki**, in a text file a person can read, for all topics at once.
- Every link of the category tree is **followed, stopped or undecided**, and the rule that decided it
  can be shown.
- A cycle that finds the worst leak, tries a rule on it, measures the rule and records the outcome.
- A topic's list with the reason for every article, and the undecided part counted apart.
- Progress in one number a wiki: how much is still undecided.
- Any dump run, also an old one in a folder with no network (decided).

## Non-goals

- The report (step 3). Writing to a wiki: nothing here does. Enforcement and the proposal to the
  community (step 4) get their own design; see "Later: on the wiki".
- Judging single articles by a model.
- A finished rulebook for ukwiki: this delivers the tool and a first rulebook that shows it working.

## Anti-goals

- A decision that no written rule or mark explains. A model never decides.
- A rule accepted because it sounds right. Each is measured first.
- A result that depends on the order of the rules.
- A silent change: another dump, a rule that stopped fitting, a missing table is told.

## What was measured

On ukwiki's run of 1 December 2026, over 12 general topics and 12 about Ukraine, with throwaway code
kept outside the repository. "Found" is the share of dewiki's articles on the topic (its own tree cut by
a walk) that the descent still reaches; F joins it with the share of reached articles that belong.

### Few places hold the tangle together

For 11 topics, the shortest ways to 16 plainly foreign categories (sedans, football, villages, fashion)
were followed. **One link, "Абстрактні поняття > Структура", lies on 28 of the 45 ways.** Cutting
links one at a time, always the one on most ways:

| Categories reached | No cut | 10 links cut | 10 categories locked |
|---|---|---|---|
| Physics | 336,753 | 186,000 | 5,664 |
| Medicine | 336,169 | 71,779 | 56,439 |
| Biology | 347,221 | 83,106 | 66,712 |
| Mathematics | 335,781 | 225,680 | 65,379 |
| Philosophy | 338,338 | 333,138 | 281,868 |

(With the kind rules below. The machine's choice is a suggestion only: it also picked sound places,
such as "Література за країною > Письменники за країною" and the category "Поети".)

### Locks and kind rules on all 24 topics

Five vague categories locked: Абстрактні поняття, Час, Антропогеографія, Класифікація, Процеси. A kind
rule does not enter a category whose main topic is a person, place, organisation, time, event, work or
taxon, unless the topic is of that kind.

| Mean of 12 general topics | Categories reached | Found | F |
|---|---|---|---|
| no rule | 179,145 | 90% | 0.43 |
| five locks | 110,865 | 89% | 0.43 |
| kind rules | 147,909 | 87% | 0.47 |
| both | 54,224 | 85% | 0.49 |
| both, and a category of people leads only to people (and so on for each kind) | 49,812 | 83% | 0.50 |

- The topics about Ukraine are not in the big tangle: the locks change nothing there, the kind rules
  raise F from 0.28 to 0.36 and the inheritance rule to 0.39 (architecture 0.23 to 0.55).
- **The kind rules can do harm**: the Cossacks fall from 81% found to 44%, since events and organisations are
  what that topic is about. A general rule needs exceptions, and the measuring shows where.
- This is the first turn of the cycle, not its end: physics still reaches 86,658 categories with five
  locks.

### Fixed rules over Wikidata

Topics by statements alone (occupation, sport, field, class): football F 0.99, chess 0.97, sport in Ukraine
0.87, but physics 0.57 and literature 0.35. Relations differ: "sport", "occupation" and "topics a category
combines" (P971, set for 239,493 ukwiki categories) are exact; "studied by" (P2579) leads from physics to
4.2 million concepts.

### Models

- They can **suggest**. [SenseNova-Decision-4B](https://huggingface.co/sensenova/SenseNova-Decision-4B), run
  locally, agreed with a larger judge on 92% of 1,496 categories of physics from a chance of 0.9, a
  cut-off chosen after seeing the results; always answering yes gives 59%. It gives a number and no reason.
- A chat model (Qwen4-35B-A3B, local) judged 18 links with reasons, mostly soundly, and turned its
  reasons into eight rules. Some are usable ("the child only adds a country or a language: follow"),
  others contradict its own answers. **A reason a model gives need not be why it answered so**, so
  its rule is a hypothesis like any other.

## Approaches

| | What it is | Trade-off |
|---|---|---|
| A. Marks by hand, per topic | a person cuts each tree | exact where done; never finished |
| B. By example | what other wikis put under the topic | good for general topics; their trees drift too (dewiki's philosophy holds galaxies) |
| C. A model judges each category for each topic | the previous version of this design | quick to a first list; every topic starts anew, and no answer teaches anything about the next |
| **D. A rulebook over links (picked)** | rules, locks and marks shared by all topics, found and measured in a cycle | slower to the first good list of a tangled topic; each step stays and helps every topic; can be enforced on the wiki |

The owner chose D (decided). B and C stay as suggestions and checks inside it.

## The rulebook

### What is decided

The unit is a **link**: a category and one of its subcategories. Followed means that what belongs to
the parent's subject includes the child's content. Stopped means the two are only associated. A link
that nothing decides is undecided.

### Kinds of entries

| Entry | Says | Example |
|---|---|---|
| **lock** | nothing below this category is followed, from any topic; the category itself, with its own articles, may still be reached | Абстрактні поняття |
| **link** | this one link is followed or stopped | Час > Майбутнє: stop |
| **rule** | every link with these facts is followed or stopped | the child's main topic is a place: stop |
| **inside** | an article or category with this statement belongs to the subject | sport: chess |
| **outside** | one with this statement surely does not | a taxon is never inside physics |
| **except** | a rule or lock does not hold here | in the topic Cossacks, events are followed |
| **avoid** | tried and rejected, with the reason; the tool refuses a rule that uses it | "shares a border with" (P47) |

A locked category that is itself the topic is not locked for that topic.

### The facts a rule may use

Only what a program can check without a model:

- of the two categories: the kind of the main topic (P301, then its class P31 up P279), what it contains
  (P4224), the topics it combines (P971), the same of the parent, and how they differ (the child adds a
  country);
- of names: a fixed text at the start or end ("… за країною"), per wiki;
- of the articles: the share that has a statement;
- of the graph: the number of parents, articles and subcategories.

A relation is on a list of its own with what is known of it: exact, usable with care, or avoid. "Shares
a border with" is the model case of avoid: it gives every country its neighbours' articles.

### Who wins

The narrower entry wins: except, then link, then lock, then rule. Two rules that say opposite things of one link
leave it **undecided** and are reported. The order of lines never matters.

`inside` and `outside` speak of articles whatever the links say; an article under both is reported
and undecided.

### The file

Tab-separated UTF-8 text, one file per wiki, in the repository beside the tool, so that every change
has an author, a date and a reviewer:

```
lock	Категорія:Абстрактні поняття	holds structures of anything	28 of 45 foreign ways, 2026-12-01
link	stop	Категорія:Час	Категорія:Майбутнє	planning and strategy hang under it
rule	stop	child.main is place	a place has everything in it	kinds
except	Категорія:Козацтво	kinds	events and hosts are the topic itself
avoid	P47	neighbouring countries share all their articles
```

The reason is required for every entry. The grammar of a condition is small and closed: a fact, a
comparison, `and`; no `or` (write two rules) and no code.

## The cycle

1. **Find.** `leaks` follows the ways from the topics to categories known to be foreign to them and ranks
   the undecided places by how many ways cross them. The foreign pairs are a list in the
   repository, which grows whenever a person sees something foreign in a list.
2. **Propose.** A person writes an entry, or the tool offers some: a lock for a category on many ways, a
   rule from facts that the stopped links share, a model's suggestion with its reason. All in the
   same form.
3. **Test.** `test` shows, before anything changes: how many links the entry decides, how many of these were
   undecided, which earlier decisions and examples it contradicts, what each topic loses and
   gains, and 20 links drawn at random for a person to look at.
4. **Decide.** A person accepts it, or it goes to `avoid` with the reason. Nothing is accepted by itself.
5. **Apply and measure.** The state of the wiki is written down: links followed, stopped, undecided, and the
   same for each topic. Then again from 1.

**Examples hold the ground gained.** Links whose answer is certain are kept in a list, some followed, some
stopped. An entry that breaks one cannot be accepted until the example or the entry is changed. Every
random link a person has looked at joins the list.

**A new dump tests everything again.** An entry that names a category that is gone, or whose rule now breaks
an example, is reported and stays as it is until a person changes it.

## A topic's list

A topic is a category and, optionally, a file with entries that hold only for it (`except`, `link`,
`inside`, `outside`). Its articles come in two parts, never mixed:

- **certain**: reached over followed links only, or by an `inside` entry;
- **undecided**: reached, but only with an undecided link on every way; given with the links that would settle
  the most articles.

At the start most links are undecided, so the certain part is small and honest. Each row has the page id,
the title, the Wikidata item and the shortest way that brought it, with the entry behind each link. A
file beside it names the dump, the rulebook's version and the counts. `explain` prints all ways from a
topic to one article.

For a usable list before the rulebook is far enough, `--guess` adds a column to the undecided part: the
share of random climbs from the category that reach the topic (measured: mean F 0.72 general, 0.50
Ukrainian), other wikis' view and, when its service runs, the model's chance. The part stays named undecided.

## What a person does

```
$ topics leaks --wiki uk
 ways  undecided place                      e.g.
   28  Абстрактні поняття                   Математика > … > Структура > Ієрархія > Владні посади
    5  Час                                  Фізика > … > Розмірність > Час > Майбутнє > Планування

$ topics test --wiki uk 'lock Категорія:Абстрактні поняття'
decides 7 links, 7 of them undecided; contradicts nothing
```

An evening of ten entries helps every topic; stopping after it loses nothing.

## Dumps

- The main wiki's run is the newest by default, or one named by date. One asked for that is missing
  or broken stops the command, naming the newest complete run before it and after it. The command
  never goes on with another one by itself.
- **A reference uses the same date when it can, else its nearest complete run**, and the output names
  it, with a warning over 45 days apart. An old period can so still use today's references: their
  part is to suggest and contradict, not to be counted. A reference with no run at all is left out,
  and the output says so.
- **`--folder` needs no network at all**, for the main wiki and the references alike.
- A folder holds the files of any number of wikis and runs, named as the site names them
  (`{db}-{date}-{table}.sql.gz`) or as `DumpStore` does (with the SHA-1 in the name), and each run's
  status as `{db}-{date}-dumpstatus.json`. A table is checked against its status; without a status it
  is read, and the output says it was not checked. `DumpStore` starts to keep the status, so that
  every run it has downloaded can be opened later without the site.
- There is no limit on a run's age.
- **Older runs name a category link's parent by title**, in `categorylinks.cl_to`, and have no
  `cl_target_id`. The graph is read from whichever of the two the run's own `CREATE TABLE` has: the
  typed table for today's form, the raw reader of `dumps` for the older one, which needs no
  `linktarget`. A spec reads the same small graph in both forms.
- A table whose format changed in another way fails as `DumpError` already does, before any list is written.

## Wikidata's statements

The wikis' SQL dumps hold no statements, but Wikidata publishes
[dumps of its entities](https://www.wikidata.org/wiki/Wikidata:Database_download). On 24 December
2026 [the site](https://dumps.wikimedia.org/wikidatawiki/entities/) had:

| File | Size, bzip2 | Holds |
|---|---|---|
| **truthy, N-Triples** | 43.9 GB | the direct value of every best statement, one a line |
| all, JSON | 104.6 GB | everything, one entity a line |
| all, Turtle | 127.2 GB | everything |

The truthy file is enough for the rules. Three samples of 40 MB, from different places of one file:

- 18 properties the rules may use come to about 2% of it, so **about 1 GB is kept** for all of
  Wikidata, and the dump itself never has to be stored.
- One connection gave 2.4 to 2.9 MB/s, so one pass takes about 5 hours, less if the site's three
  connections add up; unpacking is of the same order (4 to 10 MB/s in a script on 6 threads).
- The file is one bzip2 stream of blocks that start at any bit. `pageviews`' `Bzip2` reads such blocks
  alone and in parallel already.

A statements file is made in one of two ways:

1. **From a query service**, for the properties and values the rules name: seconds to minutes, today's
   statements only. This is the first version.
2. **From the truthy dump**, for a whole set of properties at a known date, streamed and filtered. It is
   a pull request of its own after the first version works, in `dumps`, with `Bzip2` moved where both
   modules reach it. The site kept about six weeks of entity dumps, and the newest found at
   [the Internet Archive](https://archive.org/details/wikimediadownloads) was of April 2022, so a
   person who wants Wikidata as it was makes such a file every month.

With `--folder` only a statements file is used. The output names its date, and warns when it is over 45
days from the main wiki's run.

**Own reader or a tool.** [WDSub](https://github.com/weso/wdsub) (Scala, MIT) cuts subsets out of the
JSON dump by shape expressions. Its last change is of February 2023, it builds on Scala 3.2, and it
brings Jena, the Wikidata Toolkit, cats-effect and fs2.
[Jena](https://github.com/apache/jena) and [RDF4J](https://github.com/eclipse-rdf4j/rdf4j) are alive and
read N-Triples, as general RDF frameworks. The rules need only "item, property, item" from lines of
one fixed form, so a small reader of our own is less to carry than any of them.

## Measuring quality

- **Settled:** the share of links, and of the articles reached from the topics, that is no longer undecided.
- **Right:** a person's sample. 200 links drawn evenly from those followed, stopped and undecided, shown
  without the answer; scored with an interval. Once for the first rulebook, again when the owner wants.
- **Nothing lost:** for the general topics, what share of the reference wikis' articles is still reached. A drop
  is shown in `test`; it is a warning and never a verdict, since those trees are wrong in places.

## Where the code goes

- `dumps` (published): opening a run kept in a folder; a `CategoryGraph` of one run beside `PageIndex`;
  later the reader of Wikidata's truthy dump.
- `bots/topics/core` (unpublished): the facts, the rulebook with its grammar, the engine that decides links,
  the leaks, the test of an entry, the lists.
- `bots/topics/cli` (unpublished): `leaks`, `test`, `accept`, `avoid`, `list`, `explain`, `status`.
- `bots/topics/rules/` : the rulebook, the examples and the foreign pairs of each wiki.

In order, each usable alone: the graph with `explain`; the rulebook with locks, links and `list`; `leaks` and
`test`; rules over Wikidata's facts; suggestions by other wikis and models. The first rulebook is made with
the tool as it grows.

## Later: on the wiki

Not part of this work, but the rulebook is shaped for it: an entry names categories and statements and
gives its reason, so it can be read outside the tool. Possible uses, each with the community's agreement
and a design of its own:

- a report page, kept by a bot, of new links that a rule stops;
- a tracking category or a warning from the category's own template or module;
- a site script that warns while a category is being added;
- a proposal to dissolve or rename the vague categories, with the measured ways as evidence.

## Constraints

- Scala 3 in direct style, code style and checks as in `CLAUDE.md`; no test needs a network, a dump or a
  model: the specs use small made-up graphs and rulebooks.
- At most three connections to dumps.wikimedia.org.
- `test` answers in seconds, or nobody will use it: the graph and the facts are prepared once per dump and
  kept. The throwaway code did 24 topics and five rule sets in under half a minute.
- The rulebook and the examples hold category names only, no account names.

## Left to the builder

The names of types, the layout of the prepared graph, the exact words of the grammar, how ways are counted
in a graph with loops, and the wording of messages.

## Risks and open points

- **How far rules reach is not known.** Five locks and seven kind rules leave 86,658 categories under physics.
  If after about 50 entries the undecided share stops falling, the approach is looked at again.
- **Vague is a judgement.** The machine shows that a category leaks; that it is vague, and not merely
  large, a person decides.
- **Facts are missing**: 27% of ukwiki's categories have none of the three statements used (P301, P4224,
  P971), and half have neither a main topic nor contents. A rule says nothing of them, so they stay
  undecided.
- **Other wikis need rulebooks of their own.** Entries over Wikidata's facts carry over; locks and names do not.
