# Topic lists from a rulebook (design, 24 December 2026)

**Status:** approved on 2026-12-24. The second of four steps towards reports on articles by topic; the first,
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

- **One rulebook per wiki**, in text files a person can read, for all topics at once.
- Every link of the category tree is **followed, stopped or undecided**, and the rule that decided it
  can be shown.
- A cycle that finds the worst leak and the largest gap, tries an entry on it, measures it and records the
  outcome.
- A topic's list with the reason for every article, and the undecided part counted apart.
- Progress in two numbers a wiki: how many articles are reached from the root for certain, and how much subjects
  overlap that should not (decided).
- Any dump run, also an old one in a folder with no network (decided).

## Non-goals

- The report (step 3). Writing to a wiki: nothing here does. Enforcement and the proposal to the
  community (step 4) get their own design; see "Later: on the wiki".
- Judging single articles by a model.
- A finished rulebook for ukwiki: this delivers the tool and a first rulebook that shows it working.

## Anti-goals

- A decision that no written rule or mark explains. A model never decides.
- A rule accepted because it sounds right, or a question put to a person that the data can answer.
- A result that depends on the order of the rules.
- A silent change: another dump, a rule that stopped fitting, a missing table is told.

## What was measured

On ukwiki's run of 1 December 2026, over 12 general topics and 12 about Ukraine, with throwaway code
kept outside the repository. "Found" is the share of dewiki's articles on the topic (its own tree cut by
a walk) that the descent still reaches; F joins it with the share of reached articles that belong.

### Two turns of the cycle, by hand

ukwiki has 1,060,463 links between categories that are neither hidden nor redirects, self-links left out. (The
tool's graph keeps the last two: 425,493 categories and 1,062,849 links.) Rules of the kind described below were
tried, then more were read off a random sample of what was left undecided. "Certain" is what a topic
holds over followed links only.

| | Links settled | General topics: right, found, F | About Ukraine: right, found, F |
|---|---|---|---|
| stop rules only (the kinds below) | 7.9% | nothing is certain | nothing is certain |
| **turn 1:** five follow rules | 51.4% | 82%, 22%, 0.28 | 52%, 13%, 0.13 |
| **turn 2:** four more rules, five locks | 71.0% | 80%, 47%, 0.55 | 51%, 28%, 0.29 |

| Follow rule | Links it decides |
|---|---|
| the parent is a split ("Скульптури за роком") | 28.2% |
| the child's name holds the parent's whole name or its head ("Поети", "Поети США") | 27.2% |
| both contain the same things (P4224: people, films) | 15.4% |
| the same words with another year, country or place ("1979 в Африці", "1979 в Уганді") | 10.7% |
| the child combines all topics of the parent (P971) | 6.0% |
| the child combines the parent's main topic | 5.1% |
| the child names the parent's word, inflected | 2.8% |
| the main topic is a class or a part of the parent's, one step | 1.6% |
| the child is the occupation of the parent's field (P425) | 0.1% |

Astronomy went from 2% to 64% found with 97% right, music from 13% to 77% with 94%, physics from 2% to
28% with 75%. What was undecided after turn 2 shows the next rules plainly: "Роки в Малайзії > 2019 у
Малайзії", "Водойми Непалу > Озера Непалу", "Села воєводства > Села повіту".

The limits: the rules were written while looking at this wiki and scored against dewiki's tree, which is
wrong in places; no rule's links have been checked by a person yet; the certain part of topics about
Ukraine looks half wrong, and it is not known how much of that is the key's fault.

### A few places leak the most

For 11 topics, the shortest ways to 16 plainly foreign categories (sedans, football, villages, fashion)
were followed, with the kind rules on. **One link, "Абстрактні поняття > Структура", lies on 28 of the 45
ways.** Cutting the ten links on most ways takes medicine from 336,169 reached categories to 71,779, biology
from 347,221 to 83,106 and physics from 336,753 to 186,000.

The machine's choice is a suggestion only. After the five vague categories it picked
"Електротехніка", a sound category that leaks: locking it takes physics from 86,658 to 5,664, and would be
wrong. It also picked "Поети" and the link "Література за країною > Письменники за країною".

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
- With the five locks and the kind rules physics still reaches 86,658 categories, all but a few undecided.
- The numbers of the kind rules here and in the other tables were measured on incomplete statements (30,540 of 95,006
  main topics had no P31 in them), and are measured again with the first rulebook.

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
| **rule** | every link with these facts is followed, or stopped | the parent is a split: follow |
| **lock** | nothing below this category is followed, from any topic; the category itself, with its own articles, may still be reached | Абстрактні поняття |
| **link** | this one link is followed or stopped, as a person judged it | Час > Майбутнє: stop |
| **link, to discuss** | whether this one link belongs is for the wiki to decide; until then it stops | Біологія > Організми: is every species biology? |
| **except** | a named rule or lock does not hold for this topic | the Cossacks: not the rule on events |
| **inside** | an article with this statement belongs to this topic | chess: sport (P641) is chess |
| **outside** | an article with this statement does not, whatever the links say | physics: a taxon |
| **share**, **nested** | two subjects may hold the same articles, up to a ceiling; one lies inside the other | physics and chemistry, 15% |
| **avoid** | a relation no rule may use, with the reason | "shares a border with" (P47) |

- `except`, `inside` and `outside` speak of a topic and stand in its file; the others in the wiki's rulebook.
- **A lock is for a vague category, one whose members have nothing in common.** A sound category that
  leaks is not locked: the links below it are looked at, which `leaks` shows one step further on request.
- **A link to discuss is a stop, and no verdict** (the owner's decision). Some links raise a question of what a topic covers, which
  no judge answers. They are collected with the question, and stop the analysis whatever the wiki decides later. They are never
  counted as a mistake. A person replaces the word by `follow` or `stop`, with the discussion as the reason.
- `except` only takes an entry away; the next one that fits decides, or the link is undecided. To
  follow, the topic's file has a rule or link of its own.
- `inside` and `outside` take the statement's own value; `with subclasses` widens it, which is where
  such rules begin to drift, so `test` shows how many classes it takes in.
- `avoid` refuses every rule that uses the relation. An entry that was only refused stands in the log, and on another
  dump it may be tried once more, with the old numbers shown.

### Rules are SPARQL patterns

A rule is written in the query language of the Wikidata query service (the owner's idea). It selects links: a
`?child`, its `?parent` and, only where a rule depends on it, the `?topic`.

```sparql
# follow
# reason: a split "X за Y" holds only parts of X
?child mediawiki:isInCategory ?parent .
?parent rdfs:label ?name .
FILTER(CONTAINS(?name, " за "))
```

```sparql
# stop
# reason: a place has everything in it
?child mediawiki:isInCategory ?parent .
?child schema:about/wdt:P301/wdt:P31/wdt:P279* wd:Q27096213 .
FILTER NOT EXISTS { ?topic schema:about/wdt:P301/wdt:P31/wdt:P279* wd:Q27096213 }
```

- **The words are Wikimedia's own.** The [weekly dumps of the category graph](https://dumps.wikimedia.org/other/categoriesrdf/)
  use `mediawiki:isInCategory`, `rdfs:label`, `mediawiki:pages` and `mediawiki:subcategories`; `schema:about` leads to the
  item and `wdt:` to its statements, as in Wikidata. Parts of a rule can be tried in a browser. The tool still builds its
  graph from the wiki's SQL dumps, which have the runs of a period.
- **A closed part of SPARQL 1.1**: triple patterns; paths with `/`, `|` and `*` or `+` on one property; `FILTER` with
  comparisons, `&&`, `||`, `!`, `+`, `-`, `CONTAINS`, `STRSTARTS`, `STRENDS`, `REGEX`, `LCASE`, `SUBSTR`, `STRLEN`,
  `REPLACE`, `STRBEFORE`, `CONCAT`; `FILTER EXISTS` and `NOT EXISTS`. Anything else (`OPTIONAL`, `UNION`, sub-queries, `SERVICE`, aggregates) is refused with its line. A second rule
  is written instead of a union.
- A property on the `avoid` list is refused in any rule. A rule without a direction or a reason is refused.
- A rule sees one link, not the way that led to it. The measured rule "below a category of people only people" needs the way,
  and gains little; its one-link form is a candidate like any other.

### Who wins

`link` wins over `lock`, `lock` over `rule`; a link to discuss counts as a `link`, and a topic's own `link` wins over the wiki's. Of two rules that disagree, one that has all the other's
conditions and more wins; otherwise **stop wins**, the careful choice, and the link is reported as
contested. The metrics show no difference to "follow wins" today. In the two turns about 1.6% of the links were. The order
of lines never matters.

An article that is both `inside` and `outside` is reported and counted as undecided.

### The files

In the repository beside the tool, so that every change has an author, a date and a reviewer:

```
bots/topics/rules/uk.wikipedia/
  rules/split-follow.rq     one file per rule, named as `except` and the log name it
  rules/place-stop.rq
  marks.tsv                 locks, links, shares, nested, avoid: plain facts, one a line
  topics/kozatstvo.tsv      what holds for one topic only
  concepts.tsv              where Wikidata's statements mislead when articles are judged by them
  log.tsv                   written by the tool alone
  rejected/{name}.rq        rules that `reject` took out, old texts that `accept` replaced; not read
```

`marks.tsv`, tab-separated, the last field always the reason:

```
lock	Категорія:Абстрактні поняття	holds structures of anything
link	stop	Категорія:Час	Категорія:Майбутнє	planning and strategy hang under it
link	discuss	Категорія:Біологія	Категорія:Організми	is every species an article of biology?
avoid	P47	neighbouring countries share all their articles
```

A topic's file, here that of the Cossacks:

```
topic	Категорія:Козацтво
except	event-stop	uprisings and wars are the topic itself
except	organisation-stop	so are hosts and regiments
```

`concepts.tsv`, whose lines are explained [below](#wikidata-the-first-judge):

```
lock	Q795052	individual: every person is one, and biology and philosophy have it as a facet
topic	Категорія:Біологія	in	Q16521	taxon: every article about a species has this class
topic	Категорія:Астрономія	out	Q22719	spaceflight: engineering, and holds every astronaut
```

**The log** has a line for every entry accepted or rejected: the date, the dump, the entry with its text's SHA-256, the
verdict, and the metrics before and after. The rulebook stays short and the evidence is not lost. A rejected rule is
in `rejected/`, which no reader takes as rules, and in the log, which `test` looks into before it tries one again. Its reason holds the person's words, the verdict of the numbers and
the first three links behind the change, that few of the articles that move are judged when it is so, and the old reason of a mark that was replaced or taken out. What the numbers would leave
out, and what takes the place of another entry, needs a person's reason as a rejected entry does. `accept` and `reject` write the entry's file and then the log; when one fails the other is taken back. Only a program killed between the two
leaves an entry without its line. `accept` again writes it, without what the entry replaced and with numbers against no entry; a rule that
`reject` had moved is given by its file in `rejected/`, and when a topic's `except` line names it, the rulebook can be read again only once the file is moved back or the line is out. They write neither when the
rulebook could not be read with the change, nor when somebody changed it since the entry was tried; a line added to the log
since then is kept. A lock of the operating system keeps two of them from writing at once.

## The cycle

1. **Find.** Five lists, each ranked by what an answer would settle:
   - `wrongs`: the links by which clearly wrong articles come into a topic, each with what stopping it would take away
     and what it would cost; what to **stop** first (see "Where a way leaves its topic").
   - `leaks`: undecided places on the ways from the topics to categories foreign to them; what to **stop**.
     The foreign pairs are a list in the repository, which grows whenever a person sees something foreign.
   - `gaps`: undecided links that would bring the most articles into the topics' certain part, grouped by what they
     have in common (the words of the names, the facts); what to **follow**, after a look at what the judges say of these articles.
   - `overlaps`: pairs of subjects above their ceiling, with the links that bring the shared articles; what to stop
     or to **declare**.
   - `cuts`: stopped links that keep a topic's own articles out of both parts of its list, grouped by the entry that stops
     them; what to **follow** again. Nobody sees a wrong stop otherwise.
2. **Propose.** A person writes an entry, or the tool offers some: a lock for a category on many ways, a
   rule from facts that a group shares, a model's suggestion with its reason. All in the same form.
3. **Test.** `test` shows, before anything changes: how many links the entry decides, how many of these were
   undecided, which `link` entries it contradicts, which other rules it disagrees with, what each topic's
   certain part gains and loses, what the judges say of the articles that come or go and how many they judge, the change of the metrics with its interval, and 20 of its links drawn at random for a person to look at.
4. **Decide.** The metrics propose a verdict (see "Measuring and tuning") and a person confirms it; every verdict
   goes to the log with its numbers. The 20 links are there for whoever wants to look: what a
   person says of one is kept as a `link` entry.
5. **Apply and measure.** The state is written down: links followed, stopped, contested and undecided, and each
   topic's certain and undecided articles. Then again from 1.

**A change is traced to its links** (decided). A number says that something changed, not what to do. So `test` names the links
that caused the change, ranked by what each brings, with the way that leads to them; and `diff` compares two rules or two
rulebooks as one query without the other (`diff A B`, each a rule's file, a rulebook's folder or `now`; with `--blame` also the links behind it). When `event-stop` was narrowed, overlap over possible links rose from 72% to 84%:
of 6,424 links it freed, nine brought 68% of that, "Відчуття > Зір" and "Регіонознавство > Європеїстика" first.

What a link brings is what is lost without it alone, or gained with it alone, counted exactly over the graph with its loops; the
best is taken and the rest counted again, until one brings under 1% of the change or ten are named. What is left over is told
as a remainder: small links, and articles that come only when two links open, or go only when two close. Links that close are
taken before links that open. So an article that comes by one link instead of another is told as lost and as gained; beside that stand the net
numbers, what is in the lists after the change and was not before it, and the reverse. An article that a topic's `inside` or `outside`
line decides is not counted, and how many such the links moved is told. Taking `event-stop` out of today's rulebook changes 10,738 links and brings 55,500 articles into
the possible lists; ten links bring 59% of them. Putting it back takes the same articles away, but seven links explain only 46% and no
other closes 1% alone: what one link is enough to open, several must close.

### What the lists of the cycle count

Every number is exact, over the graph with its loops: what a group of links brings is walked with all of them open, so an article that
two of them bring counts once, and one that needs two of them counts too. Whatever a limit leaves out is told with its number.

- **A gap's group** is a word that both names of a link share. Names are compared as the rules compare them, cut at spaces and in lower
  case, without endings. Left out are words of under three letters and words that over 1% of all categories have, on ukwiki
  "засновані", "області" or "україни", which say nothing of a link. Without a shared word it is a shared statement, else the link
  stands alone. A link is in one group only, that of the word most links share.
- **A gap is not advice.** The largest are ranked by their articles, not by how good these are: the 609 links with the word
  "україні" would settle 36,414 articles, of which 384 belong and 9,365 are clearly wrong. The judges' numbers stand beside each.
  A link that settles nothing alone, because all behind it is undecided too, is in no gap; it comes up when the links behind it are decided.
- **A cut is ranked by what belongs**, not by all it takes, since a good stop keeps out many times more. `taxon-stop` keeps 4,928
  articles that belong out of biology and 353 clearly wrong ones; the lock on "Абстрактні поняття" keeps 1,422 belonging out of medicine, and
  457,762 clearly wrong ones.
- **A cut may need several links open.** An entry often stops links in a row, with nothing of the topic between them, and then no single
  one brings anything. So a cut tells three things apart: what the links named bring, what further ones would bring one after another, and what comes only
  when several are open together. For the last it names the outer links, where the ways to it leave the topic, each with what lies behind it when all links of
  the entry are open. Of the 4,928 articles that `taxon-stop` keeps out, 778 are such; "Костисті > Остаріофізи" has the most behind it,
  276.
- **An overlap tells three things apart too**: the shared articles each of which some one further link, stopped alone, would take away; what goes
  only when several more links are stopped beside those named; and what stays shared whatever is stopped, since both subjects hold it themselves.
  The second depends on how many links are named, for each may move articles out of it; the last number of a cut never depends on that limit. So
  the two are not printed under one label. Each link says which of the two subjects loses the articles. A pair
  has one ceiling, for its certain and its possible articles alike: accepting the `share` line offered for the possible ones mostly silences the certain ones too.
- **A leak on a long way counts everywhere on it**, so the categories just below a subject stand in the list beside the vague one
  that joins the ways of several. The number of subjects tells them apart: "Зір" joins 13 ways of 3 subjects, "Розділи
  філософії" 7 of one. A `lock` line is offered only for a place that leads several subjects astray and is no subject itself; for the others
  the list says why not.

### Where a way leaves its topic

A way slides out of its topic: physics by Оптика (91 of its own articles belong, 9 differ, 16 are clearly wrong), Світло 13/0/3, Зір
8/4/22, Зображування 2/1/4, Образотворче мистецтво 0/1/45. The first category that is wholly wrong lies too deep to be the place to cut. So
for each **foreign** place, a category of whose own articles more are clearly wrong than belong, a shortest way to it is read, and the
mark stands on the first link at which two things hold: the share of what belongs says where the topic is left, the wrong articles say where the harm begins.

- **Where the topic is left:** the steepest fall of the share over all steps of the way, or the earliest that is at least half as steep.
- **Where the harm begins:** the share may fall only because the wikis differ, which is no fault (a category 0/780/0 of football). So from
  that fall on the mark moves down to the first foreign place. One that lies below a fall always gets a mark; one on whose way
  the share falls nowhere is told apart, never dropped.
- **What takes part:** two constants, 5 articles and one half. A category with fewer than 5 judged articles has no share, and one with fewer than 5 that belong or
  are wrong is not foreign, however many differ. Beside them, each share is taken with one more article that belongs and one more that does
  not, and a fall counts only beyond one standard error.

The rule was changed twice after real lists had been seen, for reasons that name no link: the first version marked categories of
which most articles belong, the second lost the places below them. The two constants stayed as they were first chosen. Halving or doubling them leaves
the first ten findings of physics as they are and nine or ten of medicine's, but only five or six of philosophy's when the 5 changes; the one
half hardly matters. Philosophy would explain more with a 2 or a 3; that is no reason to choose it here, only one to look at again.

Ways with the same marked link are one finding. The findings are ranked by the clearly wrong articles that only their link brings, and
after each the rest is counted again without it. The first ten explain 98% of what is clearly wrong in physics, 94% in medicine, 76% in
literature, but **14% in philosophy**, where most comes by several ways at once and no single link takes it away.

**Nothing is left out silently.** A marked link that brings no wrong article alone is told apart, with the places behind it, how many wrong articles these
hold, and the links further down the way with what each brings alone. After philosophy's first ten findings these are 15,769 links, with places that
hold 413,754 clearly wrong articles of their own. The same links down the way stand beside each finding, for the mark may be one step too high:
medicine's first is "Нейропсихологія > Когнітивна нейробіологія", and "Обчислювальна нейробіологія > Штучний інтелект" below it, the plainer cut, brings
nearly as much.

**The judged links hold the ground gained.** A rule's error is the share of `link` entries it would decide
otherwise. `test` and `status` show it for every rule, with the number it rests on.

**A new dump tests everything again.** An entry that names a category that is gone, or a rule whose error or
reach has changed much, is reported and stays as it is until a person changes it.

## A topic's list

A topic is a category and, optionally, a file with entries that hold only for it (`except`, `link`,
`inside`, `outside`). Its articles come in two parts, never mixed:

- **certain**: an article of the topic's own category or of one reached over followed links only, or one that is
  `inside`; never one that is `outside`;
- **undecided**: reached, but only with an undecided link on every way; given with the links that would settle
  the most articles.

**Behind a link to discuss** are the articles that stand otherwise than they would if exactly these links were followed:
those that would be certain and are not, and those that would be undecided and are in no part. They are told as a number of their own, by
link and each article once in the total; an article may be behind several of these links. One that an undecided link brings too stays in the undecided part, and is told among them: most species
are undecided in biology today (36,523 of the 36,715 behind "Біологія > Організми"). `--past-discussed` gives the list with the links followed.

A topic's first link matters most: while "Фізика > Розділи фізики" is undecided, nothing below it is
certain. `gaps` for one topic shows such links first. Each row has the page id,
the title, the Wikidata item and the shortest way that brought it, with the entry behind each link. A
file beside it names the dump, the rulebook's version and the counts. `explain` prints all ways from a
topic to one article.

For a usable list before the rulebook is far enough, `--guess` adds a column to the undecided part: the
share of random climbs from the category that reach the topic (measured: mean F 0.72 general, 0.50
Ukrainian), other wikis' view and, when its service runs, the model's chance. The part stays named undecided.

## What a person does

```
$ topics leaks --wiki uk.wikipedia
 ways  undecided place                      e.g.
   28  Абстрактні поняття                   Математика > … > Структура > Ієрархія > Владні посади
    5  Час                                  Фізика > … > Розмірність > Час > Майбутнє > Планування

$ topics test --wiki uk.wikipedia split-follow.rq
decides 299,504 links, 134,016 of them undecided; contradicts no judged link; contested 4,587
```

(The numbers are the measured ones, with the other rules above in place.) An evening of ten entries helps every
topic; stopping after it loses nothing.

## Which engine runs the rules

**What Wikimedia found.** It has just replaced the query service's engine, in public:

- [The first survey](https://www.wikidata.org/wiki/Wikidata:SPARQL_query_service/WDQS_backend_update/WDQS_backend_alternatives) (2022 to 2025),
  [the benchmark report](https://upload.wikimedia.org/wikipedia/commons/4/47/WDQS_Triple_Store_Evaluation_-_Benchmark_Results_Report.pdf)
  (January 2026) and [the decision](https://www.wikidata.org/wiki/Wikidata:SPARQL_query_service/WDQS_backend_update/Backend_Replacement):
  Blazegraph gives way to **QLever**. It loaded about 20 billion facts in 6 hours (Virtuoso 20, Blazegraph failed), and had no errors
  or timeouts in either suite. Apache Jena and Oxigraph were left out because they could not load Wikidata.
- [The new service](https://www.wikidata.org/wiki/Wikidata:SPARQL_query_service/WDQS_backend_update) opened on 23 November 2026; the old one
  begins to slow in February 2027. The pages read do not say what becomes of the old service's category graph, so nothing here depends on it.
- [Another benchmark](https://ad-publications.informatik.uni-freiburg.de/ISWC_sparqloscope_BKTU_2025.pdf) by QLever's own
  authors, so not independent, on 8 billion facts: 2% of queries failed on QLever, 14.7% on Virtuoso, and Jena
  did not finish loading in a week.

**Their question is not ours.** They serve the world from 20 billion facts. Here 8 million facts are read by one program on one
computer, which would rather not start a server. So eight of our rules were run on ukwiki's 1,060,463 links, on a 6-core desktop, each
twice, at most 12 s; the second time is given:

| Rule | Jena 6.4 | RDF4J 5.3 | QLever 0.7 | Oxigraph 0.5 | Prototype of our own |
|---|---|---|---|---|---|
| the parent is a split | 9.2 s | 1.3 s | 1.3 s | over 12 s | 0.06 s |
| the same contents | 7.7 s | over 12 s | 0.7 s | over 12 s | 0.06 s |
| the parent's main topic combined | 3.0 s | 0.6 s | 0.3 s | over 12 s | 0.06 s |
| all the parent's topics combined | 4.6 s | 1.4 s | **wrong count** | over 12 s | 0.12 s |
| a class or part, one step | 1.3 s | 0.3 s | 0.1 s | not run | 0.08 s |
| a place | over 12 s | 2.3 s | 0.2 s | not run | 0.16 s |
| the field's occupation | 1.7 s | 0.1 s | 0.05 s | not run | 0.10 s |
| the name holds the name | 10.2 s | 2.2 s | 0.4 s | not run | 1.1 s |
| **loading, memory** | 24 s, 2.4 GB | 30 s, 3.5 GB | 17 s, 1.1 GB | 15 s, 0.4 GB | 10 s, 1.5 GB |
| **runs inside the program** | yes | yes (6.x needs Java 25, this project has 21) | no, a server | no, a server | yes |

- Wherever an engine finished, its count was the same as the others', with one exception: a `NOT EXISTS` inside a `NOT EXISTS`, where
  QLever gave 658,829 links and the other three 63,565. Written with `MINUS` it agreed.
- Two queries timed out because of the order the engine chose; written another way they ran (RDF4J 2.1 s, Jena 2.4 s). A person
  who writes a rule should not have to know that.
- Jena and RDF4J ran at the same time, so their times are somewhat too high. The prototype had the rules written in code, not
  read from text, so a real one will be slower.

**Decision (proposed): the rules are read by Jena's parser and run by a small engine of our own.** `test` scores an entry against 24
topics and must answer in seconds, and only this one does. It is small because the language is closed: each rule is
checked link by link, class trees are closed once, and the order is always the same. Being SPARQL, the rules stay
usable in any other engine:

- the specs run every rule of the rulebook and a set of made-up ones on small graphs in our engine and in Jena's, and the
  answers must be equal;
- if ours turns out to need more than the closed part, QLever is the engine to turn to.

`jena-arq` is a dependency of the unpublished bot only.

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
- **A run names a category link's parent in one of three forms**: by title, in
  `categorylinks.cl_to` (older runs, without `cl_target_id`); by the id of a link target, in
  `cl_target_id` (today's, without `cl_to`); or with both columns (runs of the schema's migration,
  whose `cl_target_id` is `NULL` in rows not yet filled in). The graph is read as the run's own
  `CREATE TABLE` says: the typed table for today's form; where there is a `cl_to`, the raw reader of
  `dumps`, taking the title and, only for a row whose `cl_to` is empty, the id and `linktarget`. A
  row with neither is left out. A spec reads the same small graph in every form.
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

1. **From a query service**, whole properties at a time, today's statements only. This is the first version.
   Wikidata's new service gave all 5,277,715 "subclass of" pairs in 17 seconds. The old one cut the same answer
   after 67 seconds and still reported success, so every answer is checked against a separate count.
2. **From the truthy dump**, for a whole set of properties at a known date, streamed and filtered. It is
   a pull request of its own after the first version works, in `dumps`, with `Bzip2` moved where both
   modules reach it. The site kept about six weeks of entity dumps, and the newest found at
   [the Internet Archive](https://archive.org/details/wikimediadownloads) was of April 2022, so a
   person who wants Wikidata as it was makes such a file every month.

**What is fetched** (24 December 2026, the first way, for ukwiki):

| For | Whole | Of the wiki's pages |
|---|---|---|
| the rules | P279 5,277,813; P425 8,779 | P31, P301, P971, P4224 (P31 also of the categories' topics) |
| judging articles by Wikidata ([below](#wikidata-the-first-judge)) | P361 5,514,213; P1269 291,818; P2579 12,908 | P106 627,477; P101 81,622; P136 150,621; P921 23,769; P641 162,082 |

"Has part" (P527, 2,830,812) is left out: "part of" (P361) is mostly its mirror. What is lost is a part that only
the whole names, which stays without that step. The judge's eight sets took 140 seconds, 100 of them for a first
answer that was cut and asked again. They bring the file from 32 to 62 MB, its loading from 5.8 to 7.7
seconds and its memory from 130 to 243 MB. Of P361 and P1269 the judge needs only the statements of the wiki's
own articles and those that name a topic (one in eight): keeping these alone would save 78 MB and two seconds,
which is not worth a file whose sets are not what its first line says. The text is the source; a binary copy beside it (120 MB, the
numbers sorted by item) is loaded in 0.5 seconds instead of 5. It names the text's size and time, and is made again from the
text when it is missing, cut or of another one.

**The statements' date is always checked**, whichever way the file was made. The output names it, and warns when it
is over 45 days from the main wiki's run: for an older period a rule may then admit an article by a statement
made later. With `--folder` only a kept statements file is used, never the service.

**Own reader or a tool.** [WDSub](https://github.com/weso/wdsub) (Scala, MIT) cuts subsets out of the
JSON dump by shape expressions. Its last change is of February 2023, it builds on Scala 3.2, and it
brings Jena, the Wikidata Toolkit, cats-effect and fs2.
[Jena](https://github.com/apache/jena) and [RDF4J](https://github.com/eclipse-rdf4j/rdf4j) are alive and
read N-Triples, as general RDF frameworks. The rules need only "item, property, item" from lines of
one fixed form, so a small reader of our own is less to carry than any of them.

## Measuring and tuning

The owner asked for metrics to decide by, not opinions (decided). Every entry and every choice of the engine
is scored the same way, and the score proposes the verdict.

### The two main metrics: the tree against itself

Both are the owner's (decided). They need no other wiki and no answer key, so they hold for topics about
Ukraine as for any other.

1. **Reach: every article is reached from the root** ("Категорія:Статті"), up.
2. **Overlap: subjects do not share articles, except where sharing is declared**, down.

Neither is enough alone: following everything gives full reach, stopping everything gives no overlap.
Together they pull the rulebook towards the right tree. On ukwiki's run of 1 December 2026, the
overlap over the 12 general topics:

| Links taken | Articles reached from the root | Articles in two or more of the 12 topics | Mean overlap of a pair |
|---|---|---|---|
| every link | 99.8% | 98.0% | 72.6% |
| all but the stopped and locked | 96.3% | 71.3% | 41.4% |
| followed only (turn 2) | 1.1% | 4.5% | 3.3% |

- Over every link philosophy holds all of football. Over followed links the pairs that share most are the ones a
  person would name: physics and mathematics 25%, biology and medicine 23%, physics and astronomy 18%.
- Stop rules and locks, which no list showed to matter, show here: reach loses 3.5 points, overlap 27.
- **The first gap is at the top.** From the root almost nothing is certain, since the links below it ("Статті >
  Природа") are of no measured kind. A few dozen links near the root come first.

The overlap of a pair is the articles both hold, as a share of the smaller one's.

**Declared sharing.** The rulebook has an entry for it, with a ceiling and a reason:

```
share	Категорія:Фізика	Категорія:Хімія	15%	physical chemistry, spectroscopy
share	Категорія:Біологія	Категорія:Медицина	30%	anatomy, genetics, microbiology
nested	Категорія:Птахи	Категорія:Біологія	birds are a part of biology
```

- A pair with no entry may share 1%. More is a finding: `overlaps` lists such pairs, the shared articles
  and the links that bring them, and proposes a stop or a declaration.
- `nested` says that one lies inside the other and is not counted as overlap.
- **Only subjects are compared.** Countries, times and kinds of people cross every subject by design:
  "Українські фізики" is rightly under physics, Ukraine and people. The list of subjects that must not
  overlap is kept in the repository: the 12 general topics first, later the main subjects below the root.
- **Inside one split the children should not share either**: an article directly under two countries of "X за
  країною". Today 8.0% do by country, 4.3% by year, 11.6% by profession, 14.1% by century. Much of it is right (a battle has
  several countries, a person two professions), so each kind of split has its own usual level and only a
  split far above it is listed ("Паровози за країною", 83%).

What they cannot see: an article that sits in one wrong subject and no other, and a wrong link inside one
subject. The metrics below and a person's look are for that.

### More of the same kind

Six further checks of the tree against itself were measured; those that tell a good set of links from a bad one
are kept.

| Check | Every link | Not stopped, not locked | Followed only | Use |
|---|---|---|---|---|
| 3. **No loops:** no category lies below itself | 343 categories in 86 loops, the largest 91 | 115 in 49, the largest 4 | 21 in 10, the largest 3 | must be 0 over followed links |
| 4. **No subject inside another,** unless `nested` (131 ordered pairs) | 25 | 0 | 0 | must be 0 over followed links |
| 5. **Every article has a subject:** it is under a main subject below the root | 97.9% | 94.2% | 58.0% | up; `gaps` ranks by it |
| 6. **Short ways:** steps from a subject to its categories, median and most | 10, 22 | 9, 17 | 4, 7 | no target; the longest ways are looked at first |
| 7. **A category of people leads to people** (300 at random; share of something else) | 4.6% | 3.7% | 2.9% | finds wrong data, see below |

- **3 and 4 are rules without exceptions**, so `test` refuses a follow entry that adds a loop or puts one subject
  inside another. The entry names the loop.
- **5 completes the reach from the root**: 1.1% of the articles are certain from "Статті", but 58.0% from some main
  subject, so the missing part is mostly the few links between the root and the subjects.
- **6 is a sign, not a fault**: the way from physics to military ranks has 13 steps. `leaks` and `overlaps` put the longest ways first.
- **7 hardly differs between the sets of links**, so it does not judge rules. Where it is high something is
  described wrongly: Wikidata says that "Винаходи США" (inventions) contains people. For living things it is 14% everywhere,
  because breeds are no taxa to Wikidata. The outliers are printed as a list for whoever wants to mend them.

**Left out:** an article both in a category and in its direct subcategory (5.9% of all memberships). It
is a question of the wiki's habits and says nothing of the links; the count can go into the report.

**Not measured yet: a calm list.** Between two monthly dumps a topic's certain part should change by about as much
as the wiki itself did; a jump points at one edit that moved a branch. The nine monthly runs at hand allow
it, once the tool reads them.

### The other metrics

| Metric | What it is | Better |
|---|---|---|
| **right** | of the certain articles, the share that belongs by the judges | up |
| **found** | of the articles that belong by the judges, the share that is certain | up |
| **score** | F0.5 of the two: a wrong article costs more than a missing one | up |
| **kept** | of the articles that belong by the judges, the share still reached over all but stopped links: what a wrong stop takes away | up |
| **wrong** | of the judged articles, the share that is clearly wrong (below), for the certain and for the possible ones | down |
| **settled** | the share of links that are followed or stopped | up |
| **leaks** | how many of the foreign pairs can still be reached, over undecided links too | down |
| **error** | of the links a person has judged, the share an entry decides otherwise | down |

`right`, `found` and `score` are means over the 24 topics, given apart for general and Ukrainian ones, with the
worst topic named.

**Who says what belongs: two judges.** Wikidata's statements first ([below](#wikidata-the-first-judge)), and where
they are silent a vote of other wikis. In the vote an article counts when at least two of dewiki, ruwiki, plwiki and frwiki have
it, and belongs when more than half of those put it under the topic, each tree cut by the walk at 0.1. One
drifted tree is outvoted, which one reference alone could not offer.
A reference has no voice for a general topic that holds over 3 times the median share of the references'
articles (its physics holds poets and kings); a note names it. Fewer than half of them can lose their voice so.
For a local topic it keeps its voice and only the note is written: ruwiki may simply cover Ukraine more.
An article is **clearly wrong** for a topic when two or more references with a voice have it and none
of them has it under the topic. Where only some have it the trees differ, which is no fault.

### Wikidata, the first judge

The owner's decision of 24 December. The trees of other wikis drift and cannot say why an article is where it is;
a statement of Wikidata has a type, and so a chain of them is a reason that a person can read:
`occupation: chemist, works in chemistry`.

**The concepts of a topic.** A topic is about the main topic (P301) of its category's item. One step from there lead
"kind of" (P279), "part of" (P361), "facet of" (P1269) and, for an occupation, its field (P425); then come the kinds of all
that was reached, and the occupations of the topic's kinds and parts. "Studied by" (P2579) is no such step: physics
studies every physical object.

**An article** is, for a topic,

- **in**, when its item is such a concept or a statement of it names one: class (P31), occupation (P106), field of
  work (P101), genre (P136), main subject (P921), sport (P641), kind of, part of, facet of; or when it is studied by the
  topic itself;
- **out** of a general topic, when it is not in it but in another general one, and the two are neither `nested` nor declared to
  `share`. Nothing is out of a local topic, which crosses the general ones by design;
- else **silent**: no statement is no evidence.

**The two together.** Wikidata's word counts, and the vote's where Wikidata is silent. An article that is in by one and clearly
wrong by the other, or out and belonging, is **contradicted**, and Wikidata counts; the tool does not list these. **Clearly wrong** is what is out by Wikidata, or
silent there and clearly wrong by the vote. A topic is judged when the judges judge 100 articles or more
for it and one is in; that does not depend on the rulebook, so two rulebooks are always judged in the same topics. A verdict prints
the numbers of each judge alone beside the joined ones.

**Vague concepts.** The classes drift as the trees do, but each drift goes through a concept that has a name.
`Typed.widest(topic, count)` lists the concepts one step from a topic by the articles that come in by them, and how many of these by it
alone. `concepts.tsv` corrects them, each line with its reason:

- `lock`, item: nothing below it belongs, for any topic. The concept's own article stays; a topic that is about it
  or is given it is not touched;
- `topic`, category, `in`, item: the concept is given to this topic, such as what it studies;
- `topic`, category, `out`, item: the statements do not lead to this topic by it. It is for a concept that is not the topic's
  by its own label. One that is stays, and the narrowest concept below it that lets the wrong articles in is taken out: chemistry
  keeps "chemical technique" and loses the laboratory techniques of biology below it, with inbreeding and cloning.

The judge says nothing, and names what to fetch, unless each set of statements it reads was fetched for the items it needs: "part of"
of the wiki's pages alone, which a topic's file may ask for, would lose the chains through items without a page.

Measured on ukwiki's run of 1 December with the statements of 24 December. Before the file and with it, articles in:

| Topic | Before | With the file |
|---|---|---|
| Фізика | 62,412 | 5,310 |
| Математика | 248,356 | 14,616 |
| Біологія | 355,223 | 109,680 |
| Хімія | 4,653 | 10,871 |
| Медицина | 37,848 | 12,482 |
| Музика | 41,882 | 41,882 |
| Футбол | 71,542 | 71,542 |
| Шахи | 3,395 | 3,395 |
| Птахи | 415 | 415 |
| Астрономія | 3,130 | 43,143 |
| Філософія | 461,325 | 6,298 |
| Література | 33,925 | 47,599 |

The local topics, which no line names, stay as they are.

Of the locks the widest were "individual" (327,703 articles, in biology and in philosophy), "mathematical concept" (241,735;
not locked itself, but the two kinds of relation below it that hold every worker and every event) and theoretical philosophy
(275,511; locked at science, below it). Locks were chosen by reading the chains, the vote's opinion beside them, so the agreement below
is not independent of them.

**Coverage and agreement.** Of 1,445,165 articles 1,397,526 have a statement that is read, but most say nothing of the 24
topics (a village, a year): 346,312 are in at least one. For the general topics, of the articles that the vote judges:

| Topic | in | out | silent | most wikis have it: in, out | none has it: in, out | contradicted |
|---|---|---|---|---|---|---|
| Фізика | 3,540 | 156,331 | 441,901 | 36%, 18% | 0.1%, 26% | 1,779 |
| Математика | 10,672 | 182,471 | 547,216 | 87%, 1% | 0.4%, 24% | 3,079 |
| Біологія | 32,214 | 127,587 | 441,971 | 85%, 6% | 0.2%, 22% | 3,229 |
| Хімія | 7,777 | 185,366 | 547,216 | 71%, 6% | 0.1%, 25% | 1,118 |
| Медицина | 8,417 | 184,726 | 547,216 | 45%, 35% | 0.3%, 24% | 5,404 |
| Музика | 26,212 | 166,931 | 547,216 | 90%, 1% | 0.2%, 23% | 1,648 |
| Футбол | 48,594 | 144,549 | 547,216 | 100%, 0% | 0.0%, 21% | 257 |
| Шахи | 2,128 | 191,015 | 547,216 | 97%, 0% | 0.0%, 26% | 48 |
| Птахи | 359 | 154,979 | 585,021 | 2%, 0% | 0.0%, 21% | 151 |
| Астрономія | 26,429 | 166,714 | 547,216 | 90%, 1% | 0.0%, 23% | 594 |
| Філософія | 4,849 | 167,350 | 440,864 | 63%, 10% | 0.4%, 26% | 2,447 |
| Література | 28,094 | 165,049 | 547,216 | 77%, 2% | 0.9%, 23% | 6,285 |

Together it says "in" of 81% of what most wikis have there and "out" of 4%, and "in" of 0.2% of what none has. Of species of
birds it is silent for "Птахи": their class is taxon, and what a taxon is below (P171) is not read. The wikis know them all.

**Where "out" is weak.** It rests on another subject alone. A film about a singer is out of music because its genre is
literature's; Alan Turing is out of chess as a mathematician. Without `share` lines the subjects that a person
would name (physics with mathematics, chemistry and astronomy; medicine with biology and chemistry; biology with chemistry)
throw each other's articles out: with these six lines, tried before two concepts were narrowed, the contradictions fell from 26,063 (now 26,039) to 19,977 over the 12
topics and the clearly wrong of the certain from 11.0% to 8.3%, and `main-combined-follow` is no longer refused, for its two pairs
may then share. So `share` and `nested` lines come before verdicts. `nested` of birds in
biology is in the rulebook already, since the taxa given to biology would put every bird out of "Птахи".

**Local topics.** Wikidata has almost nothing in for them (5 to 198 articles): their items have few parts. A line that
joins a field with a country (`topic … both Q638 Q212`) could judge more, with Ukraine taken by P17 and P27: 2,342 articles for "Українська музика", 3,041 for "Українська література", 12,259 for "Спорт в Україні", 4,597 for
"Релігія в Україні" and 24,019 for "Архітектура України"; more than half of what most wikis have in the last three, a third to a half in the
first two.
It needs statements that are not fetched (P17, P27, P495, and P131 up to the country) and a kind of line of its own, so it is left to the second plan.

### How an entry is judged

`test` scores the rulebook with and without the entry. Reach and overlap are counted twice: over followed
links (what is certain) and over all but stopped ones (what is possible).

**Many entries at once.** `test A B C` and `test --all` try each entry alone against the same rulebook and give a table. The graph, the statements, the
judges and the lists and numbers of today's rulebook are made once and changed by nothing; a trial owns the lists that its entry changes and
what the links behind them need. Where no link that a list comes to is decided otherwise, a trial takes today's walk itself: a follow
rule leaves the possible lists of all 24 topics alone, a stop rule the certain ones of most. A trial of a rule was measured to own up to 471 MB on ukwiki, beside 1.2 GB that all share; half of the
free memory divided by that is how many run at once (three with `-Xmx4g`). The number changes no answer.

**What a rule selects is kept between commands**, as a set of links of 133 KB, under a name made of everything that it depends on: the rule's text,
the topic for a rule that joins `?topic` to the link, the graph's file, the statements' file and the format number of the rule engine, which is raised whenever a rule may select
other links than before. So nothing old can be found, and nothing has to be compared. A file that is cut or changed has another sum and is made again.

The command `rules` sets these sets beside each other: how many links each two rules both select, whether they agree, and which
rules could go without a link changing its state for the wiki, a subject or a topic with a file. Of a rule whose statements were not all fetched it says that nothing is known.

**The overlap that judges a stop** is the articles in two or more general topics as a share of **all the wiki's
articles**. As a share of the articles in any topic (the tables above) it can rise when links are cut: a lock
that took 180,000 articles out of every topic "raised" it by 8 points. Of all articles it never does, and it
is in reach's unit, so the tenth below compares like with like.

**What is behind a link to discuss is not judged**, on either side: the judges' answers about these articles are left out for the
topic, both when the entry on trial is such a link and when it is another. Else biology would be punished for 36,132 species it was told not to
hold, or paid for them. With six such links as a trial biology's `found` is 9.5% where it was 5.2%, its `score` 0.329 for 0.209; `right` is the same,
0.864. Literature, whose songs are mostly clearly wrong, stays at 0.756 (0.754). The entry itself has no verdict by numbers.

**Scores with such links are not to be compared with scores without them.** Biology's list is no better at 0.329 than at 0.209: fewer
articles are asked about. A trial compares like with like, for both its sides leave out the same; two rulebooks, or two lines of the log,
do so only when they leave out the same. So `test` says it, and the log has a column `left_out`, the number of judged articles left out.

An entry may open or close another way to such articles. Then the numbers do not speak of all that it does: the verdict carries a warning with how many of the
articles that come or go are behind links to discuss, `test` tells it by subject, and `accept` needs a reason. `wrongs` and `gaps` do not judge
them either, whatever other way brings them, and say how many they left out.

**The general topics judge.** `right`, `score`, `kept`, `wrong` and the halves are taken over the general topics that
the joined judges judge; the local ones are printed beside. Without a judged general topic reach and overlap alone
decide, and with fewer than five there is no interval; the verdict says so. `right`, `score` and `wrong` rise or
fall only when the mean changes by 0.002 or more and the 90% interval lies on that side of 0: a change may be
certain and still of no size.

| Result | Verdict proposed |
|---|---|
| a follow entry that adds a loop, or puts a subject inside another that is not `nested` | refuse |
| a follow entry: certain reach (from the root or from a main subject) rises, no undeclared pair goes above its ceiling, `right` does not fall, no more of the certain is clearly wrong | accept |
| a stop or a lock: possible overlap falls, and possible reach and `kept` each lose less than a tenth of what overlap loses | accept |
| a stop: `kept` of one general topic falls by more than 5 points; a follow entry: `wrong` of one rises by more than 5 points | leave out, the topic named, whatever the mean says |
| `right` or `score` of one general topic falls by more than 0.05 | only a warning beside the verdict: categories may differ, but not bring what is clearly wrong (the owner's principle) |
| no harm over the limits is seen and nothing gained but `settled`, by 0.1 point or more | accept, "settles links only" |
| either makes its own metric worse, or `score` falls (by 0.002 or more, the 90% interval below 0) | reject |
| anything else, no change at all among it | leave out, with the numbers: what cannot be shown to help is only something to maintain |

The tenth is a first value, as the ceilings are; both are looked at again after the first rulebook.

- **Halves.** Entries are chosen on one half of the topics and checked on the other. An entry whose score rises
  by more than 0.002 on one half (the even or the odd general topics) and falls by more than 0.002 on the
  other is not accepted; one that leaves the other half as it is does no harm. The interval is drawn again and again over the topics.
- A person confirms the verdicts, all at once if they like, and may overrule any with a reason.

### What the vote says of the first rules

Measured with throwaway code before either judge was built.

Score 0.472 with everything on (general 0.648, Ukrainian 0.295). The change when one thing is taken away:

| Taken away | General | Ukrainian | Verdict |
|---|---|---|---|
| the parent is a split | -0.100 | -0.068 | keep |
| the child names the parent's word, inflected | -0.099 | +0.002 | keep |
| the same contents (P4224) | 0.000 | -0.082 | keep |
| the name holds the parent's name or head | -0.002 | -0.082 | keep |
| the main topic is a class or part, one step | -0.019 | -0.017 | keep |
| the child combines the parent's main topic, or its topics | -0.003, 0.000 | -0.004, -0.001 | not shown to matter |
| another year or place; the field's occupation | 0.000 | 0.000 | no effect on these topics; the first settles links |
| any one of the seven kind stops | -0.000 to +0.001 | -0.001 to +0.006 | not shown to matter for certain lists |
| the five locks | 0.000 | 0.000 | none for certain lists; judged by `leaks` |
| "stop wins" (follow wins instead) | +0.002 | +0.008 | not shown to matter |

(The interval holds 0 wherever the verdict is not "keep".) So five rules carry the certain lists today.
Locks and stops work on the undecided part and against leaks of later follow rules. "Stop wins" stays only
because it is the careful choice; the setting is scored again when there are more rules.

### What the vote cannot judge

**Topics about Ukraine.** Other wikis have few of these articles and file them differently: by the vote 344
articles belong to the culture of Ukraine, while the list holds 33,347. "Right" of 7% there says more of the vote than
of the list. Reach and overlap measure them as any other. Whether a certain article is right only a person can say, and
**it is optional**: about 100 articles, drawn from the certain
part and from the nearest undecided ones of five Ukrainian topics, shown without the tool's answer, "belongs"
or "does not". Asked once, used for every later test. Until it exists, verdicts rest on the general topics
and the output says so.

## Where the code goes

- `dumps/core` (published, `mediawiki4s-dumps`): opening a run kept in a folder; later the reader of Wikidata's truthy dump.
- `dumps/categories` (published, `mediawiki4s-dumps-categories`, on `dumps/core`): a `CategoryGraph` of one run.
- `bots/topics/core` (unpublished): the facts, the rulebook, the engine that runs the rules and decides links,
  the leaks, the test of an entry, the lists.
- `bots/topics/cli` (unpublished): `wrongs`, `leaks`, `gaps`, `overlaps`, `cuts`, `discuss`, `test`, `accept`, `reject`, `diff`, `list`, `explain`, `status`, `rules`, `prepare`.
- `bots/topics/rules/{wiki}/`: the rules, the marks, the topics' files, the foreign pairs and the log.

In order, each usable alone: the graph and the facts, with `explain`; the rulebook with every kind of entry, and
`list`; `leaks`, `gaps`, `overlaps` and `test`, the reference wikis among what `test` shows; `--guess` and the models'
suggestions.

**The first rulebook** holds what the metrics keep of the 21 entries measured here (nine follow rules, seven kind
rules, five locks). Written in SPARQL two of the follow rules become two each, so there are 23. The builder runs each through
`test`; the owner confirms the verdicts. The work is done when each has a verdict with its numbers; no level of the metrics is promised.

## Later: on the wiki

Not part of this work, but the rulebook is shaped for it: an entry names categories and statements and
gives its reason, so it can be read outside the tool. Possible uses, each with the community's agreement
and a design of its own:

- the table of `discuss`, pasted by a person, to ask what a topic covers;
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
- The rulebook holds category names only, no account names.

## Left to the builder

The names of types, the layout of the prepared graph, how ways are counted
in a graph with loops, and the wording of messages.

## Risks and open points

- **How far rules reach is not known.** Two turns settled 71% of the links and about half of what general
  topics should hold. If a few further turns add little to the certain articles of the 24 topics, the
  approach is looked at again.
- **Vague is a judgement.** The machine shows that a category leaks; that it is vague, and not merely
  large, a person decides.
- **Facts are missing**: 27% of ukwiki's categories have none of the three statements used (P301, P4224,
  P971), and half have neither a main topic nor contents. A rule says nothing of them, so they stay
  undecided.
- **Other wikis need rulebooks of their own.** Entries over Wikidata's facts carry over; locks and names do not.
