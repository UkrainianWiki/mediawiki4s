# Topic lists (design, 24 December 2026)

**Status:** proposed. The second of four steps towards reports on articles by topic; the first,
[typed dump tables](2026-12-23-typed-dump-tables-design.md), has landed. Background:
[the investigation of the dumps' schema](../../research/2026-12-23-dumps-schema-and-relations.md).

In this document **decided** marks what the owner chose; everything else is the author's proposal,
open to correction at review.

## Intent

A topic list is the set of a wiki's articles that belong to a topic, subcategories included. The
report (step 3) will ask of it which articles are popular but short, unillustrated or unsourced, and
how a topic compares between wikis.

Taking every subcategory does not work: the tree drifts. From "Фізика" (physics) 395,567 of ukwiki's
433,082 categories can be reached. Cutting the tree by hand has been tried for decades and tires a
person out in a day or two, so the work must be automatic over a million articles and thousands of
categories (decided). A person corrects; a person never has to finish.

## Goals

- One command gives a topic's articles in one wiki, from dumps, with the category that brought each.
- General topics and local ones (decided: physics as well as Ukrainian literature).
- It runs on a person's own computer, the language model included (decided).
- A person sees a short list, the most articles first, and may stop at any line. Every answer is
  kept and never asked again.
- Any dump run can be used, also an old one kept in a folder, with no network (decided: a report on a
  period uses the dumps of that period).
- The quality is measured, not assumed.

## Non-goals

- The report, page views and article properties (step 3); proposals to the community (step 4).
- Editing categories on a wiki. Nothing here writes to one.
- Judging single articles: the judge's unit is a category.
- Wikidata's descriptions of categories (P971, P4224) in the judge's question: measured, no gain.
  Showing where they contradict the judge is a possible later step.
- A model trained by us on the tree's shape and other wikis' shares. It was measured (below) and
  can be added later; it needs a learning library and gains less than the ready-made model.

## Anti-goals

- A list that is silently wrong: a missing wiki, model or table is told, and a list says which dump,
  model and rules made it.
- An endless review queue, or a run that waits for a person.
- Quietly using another dump than the one asked for.

## What was measured

On ukwiki's run of 1 December 2026, 12 general and 12 Ukrainian topics. F joins the share of listed
articles that belong and the share found, against dewiki's tree for the topic, over articles that
exist in both wikis. The measuring code was throwaway and is kept outside the repository.

| Method | General, mean F | Ukrainian, mean F |
|---|---|---|
| every subcategory | 0.44 | not measured |
| subcategories to depth 4 | 0.71 | not measured |
| the upward walk alone | 0.72 | 0.50 |
| trees trained on shape and the ru, pl, fr wikis | 0.77 | 0.59 |

Judging each candidate category of physics (1,496 of them) with a language model:

| Judge | F | F, from a chance of 0.9 | Categories a second |
|---|---|---|---|
| none | 0.51 | | |
| Claude Sonnet, by hand-written rules | 0.73 | | |
| SenseNova-Decision-4B | 0.67 | 0.71 | 8 |
| Qwen4-35B-A3B, 3-bit, on Strata | 0.68 | gives no chance | 12 |
| Qwen3.6-35B-A3B, 4-bit | 0.65 | 0.67 | 4 |
| Gemma 4 E2B | 0.62 | 0.63 | 28 |
| Qwen3.5-4B (SenseNova's base) | 0.62 | not measured | 8 |

The limits of these numbers:

- **The key is itself wrong in places.** dewiki's "Philosophie" holds galaxies, so philosophy cannot
  be scored against it. Read by eye, the 550 of 10,456 categories SenseNova accepts from 0.9 are
  sound but for one large mistake, "Доктори філософії" (people with a PhD, 1,409 articles).
- **The cut-off 0.9 was chosen after seeing the results** for three topics.
- **Ukrainian topics have no sound key at all**; see "Measuring quality".
- **The question measured is not quite the one designed here**: it had no borders, at most three
  parents, and four articles in no fixed order. The new form is measured on physics again before
  0.9 is relied on.
- The speeds are of a script that sends texts of one length together. SenseNova's own HTTP service
  answers one question at a time: 5 a second, however many are sent at once, with the same answers
  up to 0.02 in the chance.
- The judges' agreement was compared with always answering "yes" (59% for physics, 75% for Ukrainian
  literature, 85% for the Cossacks), since a high agreement can mean nothing.

### Wikidata

Wikidata was tried as the source of fixed rules, with no model: a topic is a set of concepts under
its item, and an article belongs when its item or its occupation, field, genre, sport or main subject
is among them; a category when a topic it combines (P971, set for 239,493 of ukwiki's categories) is.
F against the same key, the best of the rule sets tried:

| Football | Chess | Sport in Ukraine | Birds | Biology | Physics | Literature | Cossacks |
|---|---|---|---|---|---|---|---|
| **0.99** | **0.97** | 0.87 | 0.75 | 0.60 | 0.57 | 0.35 | 0.12 |

- It is exact where a direct statement says the topic: a sport, an occupation.
- Its class tree drifts as the category tree does: with "studied by" and "field of this occupation"
  physics reaches 4.2 million concepts. With strict links it finds half of the articles.
- **Its description of a category, added to the judge's question, did not help**: physics 0.72 at best
  against 0.73 without, less agreement at 0.9 on all three topics, and "Доктори філософії" kept its
  chance of 0.98.

### Borders

One or two sentences of borders did help, on 9 categories of philosophy and 39 of physics (a trial, not
a score):

| | Without | With borders |
|---|---|---|
| Одиниці довжини (units of length) | 0.91 | 0.05 |
| Телескопи (telescopes) | 0.75 | 0.01 |
| Оптичні ілюзії (optical illusions) | 0.92 | 0.04 |
| Доктори філософії (holders of a PhD) | 0.98 | 0.74 |
| Українські фізики, Термодинаміка (wanted) | 1.00, 0.97 | 1.00, 0.97 |

So one sentence from a person does what many marks would.

## Approaches

| | What it is | Trade-off |
|---|---|---|
| A. Marks by hand | a person cuts the tree, the cuts are kept | exact where done; tried for decades, never finished |
| B. By example | a category belongs when a sound wiki puts its articles under the topic | best score for general topics (0.86 against the wiki it copies); weak for local topics; needs a sound wiki |
| C. A judge over candidates | the walk finds candidates, a local model judges each by name, parents and sample articles | works for any topic; needs a graphics card for a good speed |
| D. Fixed rules over Wikidata | an article belongs by its item's statements | repeatable and exact for sports and occupations; misses most of a field of knowledge |

The owner picked A and B together, then ruled out hand cuts as the method (decided). The proposal is
**C, helped by B and D, with A only for corrections**: other wikis suggest candidates and contradict
the judge, a topic that Wikidata states directly can say so in a rule, and a person's marks overrule
everything.

## How a list is made

### 1. The graph

From one run of the wiki's dump: `page`, `categorylinks`, `linktarget` and `page_props` (the Wikidata
item, `wikibase_item`, and `hiddencat`). Hidden categories are left out, both as members and as
parents, and so are articles that are redirects.

### 2. The topic in each wiki

A topic is a category in the main wiki. In another wiki it is the category with the same Wikidata
item, or one named in the topic file, or none, which the output says.

### 3. The walk

Each category gets the chance that a random climb, choosing a parent evenly each time, reaches the
topic before the top of the tree. The topic has 1, a category outside its tree 0, any other the mean
of its parents. It is repeated until no value changes by 0.000001; at most 300 rounds.

The same walk cuts the topic's tree in each reference wiki, at 0.1. This replaced a list of "sound"
wikis: frwiki's philosophy falls from 94% of the wiki's articles to 0.4%, its mathematics from 87% to
2%. A reference whose topic still holds more than three times the median share of the other
references is left out for that topic and the output says so (frwiki's physics stays at 31%). The
rule needs at least three references; the topic file can keep one in (`keep fr`), since a neighbour
may rightly cover a local topic far better.

### 4. Candidates

A category is a candidate when its walk is at least 0.05, or when it is under the topic at all, at
least two of its articles are in one reference's cut topic, and those are at least 30% of its
articles that exist there. The share of dewiki's articles that can still be found, and the mean number
of categories to judge:

| | walk from 0.05 | with the references | everything below the topic |
|---|---|---|---|
| general | 80% (6,834) | 85% (16,307, before leaving out frwiki's physics) | 90% (179,145) |
| Ukrainian | 74% (4,621) | 83% (5,290) | 90% (16,557) |

Philosophy (20% found) is in these means although its key is wrong.

### 5. The judge

The judge gets the topic's name, its borders, the category's name, up to three parents inside the
topic's tree (the highest walk first) and up to four of its articles, and gives the chance that the category belongs. From **0.9** it
is accepted, below **0.3** rejected, between them unsure. An unsure category is not in the list
until a person or a later rule accepts it, and is counted in the output.

The question's fixed part, the rules, says what belongs: a specialist listing the topic's articles
would want most of the category's articles. People of the topic, its works, institutions,
instruments, awards and history belong; things named after its people, places and general notions do
not. A topic's **borders** are one or two sentences of its own ("units of measurement: no;
astrophysics: yes; a doctorate alone does not make a philosopher").

The first judge is [SenseNova-Decision-4B](https://huggingface.co/sensenova/SenseNova-Decision-4B)
(Apache 2.0), which answers with a chance in one pass and fits a 12 GB card (9.2 GB). It runs as its
own local HTTP service; the bot does not install, start or bundle it. A judge is a port, so another
model is another adapter.

The service names no version of its weights, so the person states it when starting a run
(`--judge-version`, for this model the revision of its page or the file's SHA-256, as free text). It
is required the first time and remembered with the address; the notes tell to state it anew after
changing the model.

### 6. Answers kept

An answer is kept under the model with its version, the version of the rules, the topic with its
borders, and everything the question said. The same question is never asked twice; a changed name,
parent or border asks again. Runs of neighbouring months therefore ask only about what changed. An
interrupted run continues. When every answer is already kept, no judge has to run.

The four sample articles are the ones with the lowest page ids, so that they are the same in every
run while they stay in the category.

### 7. The articles

An article is in the topic when at least one accepted category holds it directly. Accepting a
category says nothing about its subcategories, which are judged themselves.

**Rules from Wikidata.** A topic file may name a statement, such as "sport: association football". An
article whose item has it, or has a value that is a subclass of it, is in the topic without asking
the judge. Rules only add articles; an accepted category still adds its own. Rules read a
**statements file**: the chosen properties of all items, with the date it speaks for. See
"Wikidata's statements".

The list is a TSV with one row per article: page id, title, Wikidata item (empty without one), and
the accepted category or the rule that brought it (of several, the one with the highest chance; a person's `yes`
first), with that chance. Beside it `{name}.about.txt` holds what made it: each wiki's run, the
references used and left out, the model and its version, the rules' version, the topic file's
SHA-256, and the counts.

### 8. The person

The review table holds, the most articles first:

- unsure categories;
- accepted ones that the references contradict: at least two references have 5 or more of its
  articles, and all of those put under 10% in the topic;
- rejected ones that the references support: at least two have 5 or more of its articles, and most
  of those put over 70% in the topic.

A row has the category, its article count, the chance, the references' shares, the parents and four
articles. The person writes `yes`, `no` or nothing. A mark goes to the topic file and overrules
everything from then on. Nothing waits for the table to be finished.

What a mark reaches:

- `no` takes out the category's own articles **and stops the climb there**: the walk treats it as
  outside the topic, so a subcategory with no other way to the topic is no longer a candidate, and
  one with others gets a lower chance. One correction near the top so clears a whole branch.
- `yes` takes the category in, also one that was no candidate; its subcategories are candidates and
  are judged as usual.
- A mark names its wiki. One for a reference wiki corrects that wiki's tree in the same way.

What a person would see for philosophy:

```
category              articles  chance  de   pl   parents                  belongs
Атеїсти США                229    0.39   -    -   Атеїсти за країною
Американські агностики     148    0.89   -    -   Агностики за країною
Марксизм                   108    0.62  0.8  0.7  Філософські напрямки
```

(The shares and parents of this sketch are made up.)

## The topic file

One UTF-8 text file per topic, kept by the person, readable without the tool:

```
topic	uk	Категорія:Філософія
borders	A doctorate alone (доктор філософії) does not make a philosopher. Religion belongs only as philosophy of religion.
root	fr	Catégorie:Philosophie
rule	P106	Q4964182	occupation: philosopher
no	uk	Категорія:Доктори філософії	people with a PhD
yes	uk	Категорія:Логіка
```

Tab-separated: a word, then its fields; the last field of `yes`, `no` and `rule` is an optional reason. `keep` names a
reference that the size rule must not leave out. An unknown word or two marks for one category is an
error; a category that does not exist in the run is a note, since it may be created or renamed
between runs. The tool only ever adds
`yes` and `no` lines, from the review table, and never rewrites a person's lines.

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

- **A person's key, once.** For each of three Ukrainian topics about 70 categories (200 in all),
  drawn evenly from chances under 0.3, 0.3 to 0.9 and over 0.9, shown in random order **without** the
  judge's answer. `key` draws them from a finished list's saved candidates and writes two files: the
  sheet for the person, and beside it the groups, their sizes and the chances, not to be looked at.
- `score` reads the two, so it needs no dump and no judge. It scores the judge alone, among the
  candidates: the share of accepted categories that belong and the share of belonging ones accepted,
  weighted back to the groups' sizes, by categories and by articles, with an interval. What the
  candidate step loses is not in these numbers.
- The key is the owner's to fill in, when they want. **Nothing waits for it**: until then a list says
  that its quality for local topics is not measured. If 0.9 or 0.3 turns out wrong, both are
  parameters, and their defaults change with the measurement noted here.
- Scoring against a reference wiki stays outside the tool; the measuring kit has it, and the builder
  runs it once for the designed question, on physics and on two general topics not used to choose
  the cut-offs (chemistry and music, whose trees in dewiki looked sound).
- Every list says how many categories were accepted, rejected, unsure and marked, and how many
  articles each group holds.

## Where the code goes

- `dumps` (published): opening a run kept in a folder; later the reader of Wikidata's truthy dump; a `CategoryGraph` of one run beside
  `PageIndex` (categories, parents, members, items), since other tasks need it.
- `bots/topics/core` (unpublished): the walk, candidates, the judge's port and its HTTP adapter over
  sttp, the kept answers, the topic file, the review table (over the `tables` modules), the scoring.
- `bots/topics/cli` (unpublished): the command line.

A small client on sttp is enough for one request; [llm4s](https://llm4s.org/1.1/) was looked at and
its generic client [sends no log probabilities](https://llm4s.org/1.1/reference/providers/openai-compatible/).

```
topics list   --topic physics.topic --out physics.tsv --review-out review.tsv
              [--run 20260301] [--folder DIR] [--references de,pl,ru,fr]
topics review --topic physics.topic --table review.tsv   # takes the person's marks over
topics key    --list physics.tsv --out key.tsv           # the sheet for measuring
topics score  --key key.tsv
```

`list` saves its candidates with their chances beside the list. When answers are missing and no
judge runs, it stops and says how to start one; with `--no-judge` it writes the
walk's own list (from 0.1), marked as such.

## Constraints

- Scala 3 in direct style, code style and checks as in `CLAUDE.md`; no test needs a network, a dump
  or a model: the graph's specs use small made-up tables, the judge's a scripted service.
- At most three connections to dumps.wikimedia.org.
- The judge's address is a loopback one by default. Category names and article titles are public, but
  another host must be named by the person.
- Memory: ukwiki and four references are read one after another; only the main wiki's graph and, for
  each reference, which of the main wiki's articles exist there and which are in its cut topic
  stay in memory. The goal is a 4 GB heap with enwiki as a reference, to be measured.
- Time: at the service's 5 a second a topic of 1,500 candidates takes 5 minutes, one of 16,000
  about 55 the first time and little afterwards. That is accepted: a service that groups questions
  is a later step, if it proves too slow.

## Left to the builder

The names of types, the storage format of kept answers, how the graph is held in memory, how many
questions are sent at once, and the wording of messages.

## Risks and open points

- **The model is days old** and its scores are its authors'. Its revision is recorded with every
  answer, and the port keeps it replaceable.
- **It was tested only on Ukrainian names.** Before step 3 compares wikis, the judge is measured in
  the other languages; until then a list of another wiki says it is unmeasured.
- **It accepts too easily** at 0.5. The cut-off of 0.9 leaves more to the unsure group; how long the
  review table gets is reported for the first ten topics before anything is tuned.
- **What no candidate rule reaches is lost**: a tenth of the articles even with every subcategory,
  since the main wiki files them elsewhere. Articles the references hold and the list lacks are
  counted in the output; listing them is a possible later step.
