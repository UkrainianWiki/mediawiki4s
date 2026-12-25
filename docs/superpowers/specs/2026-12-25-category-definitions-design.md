# Categories as definitions: class, property, value (design, 25 December 2026)

**Status:** draft, awaiting the owner's approval. The second plan of the topic rulebook
([its design](2026-12-24-topic-lists-design.md)); it starts when the first plan's last pull request has landed.

In this document **decided** marks what the owner chose; everything else is the author's proposal, open to correction.

## Intent

The owner's idea (decided): an article's subject is an instance of a class. A class has properties: a person has an occupation,
a citizenship, a place of birth. Each value of such a property can have a category, and so can an intersection of several,
such as occupation and country. **Map this exhaustively**: every class, every property, the categories that belong to it.

"Українські поети" then is no longer a name in a tangled tree but a statement one can check: *person, occupation poet, citizenship
Ukraine*. From such definitions follow, each with a reason:

- **links**: a subcategory that keeps every condition of its parent and adds one belongs under it;
- **articles**: who fits a category and is not in it, and who is in it and contradicts it;
- **topics that are intersections**: "Українська музика" is music and Ukraine. The first plan cannot say that, and its first judge,
  Wikidata, is nearly silent on local topics for this reason;
- **other wikis**: a definition is made of items, not words, so categories compare across languages by what they mean.

## Goals

- For each class a **scheme**: its properties, each ruled on, as a category's dimension or not, with a reason.
- For each category a **definition**: the class, the conditions, where each condition comes from, and **what of the category it does
  not explain**.
- Definitions used where the first plan needs them: as a rule on links, in Wikidata's part as judge, and for topics that are intersections.
- Progress in two numbers per class: the share of its categories with a whole definition, and the share of the conditions editors
  wrote that are found again without looking at them.

## Non-goals

- Writing to Wikidata or a wiki. The lists of missing and doubtful articles are for people; publishing them gets its own design.
- Fields of knowledge as classes. "Теоретики марксизму" can be read as a condition; "Фізика" cannot: it holds laws, devices and people. Such
  topics stay with the rulebook and the judges.
- A definition for every category. A category that has none is told so.

## Anti-goals

- **A coincidence taken for a meaning.** Most footballers of an Italian club may have died in one town; the category does not mean that.
- **A missing statement taken for a contradiction.** Wikidata is incomplete; silence says nothing.
- **A category called wrong because its definition does not explain a link.** Most such links are sound (below).
- A second rulebook. Definitions enter the first one's files, tests, verdicts and log.

## What was measured

On ukwiki's run of 1 December 2026 with Wikidata's statements of 24 and 25 December, by throwaway code outside the repository.

**What Wikidata has already.** Of 386,232 ukwiki categories with an item:

| Statement | What it says | ukwiki categories |
|---|---|---|
| [P4224](https://www.wikidata.org/wiki/Property:P4224), category contains | the class, with conditions as qualifiers: person, occupation X, born in Y | 129,933 |
| [P971](https://www.wikidata.org/wiki/Property:P971), category combines topics | the values, without saying by which property | 239,586 |
| [P1464](https://www.wikidata.org/wiki/Property:P1464), people born here | from the place straight to its category | 11,473 |
| [P1792](https://www.wikidata.org/wiki/Property:P1792), associated people | the same | 6,254 |
| [P6112](https://www.wikidata.org/wiki/Property:P6112), members of a team | the same | 6,116 |
| [P1465](https://www.wikidata.org/wiki/Property:P1465), people who died here | the same | 3,403 |
| [P2517](https://www.wikidata.org/wiki/Property:P2517), recipients of this award | the same | 3,113 |
| [P1791](https://www.wikidata.org/wiki/Property:P1791), people buried here | the same | 1,819 |
| [P3876](https://www.wikidata.org/wiki/Property:P3876), alumni | the same | 1,688 |

The last seven are the owner's mapping in its purest form: a property whose value has a category of its own.

**Which classes.** Of 158,985 categories with five or more articles, 99,899 hold one class (70% of their articles or more): **people
57,230**, taxa 5,143, films 4,593, Ukrainian villages 2,247, sports seasons 1,538, literary works 1,167, albums 1,116, rivers 866. The other
59,086 have no single class; some of them are of one kind by a common superclass, which was not measured.

**People, read off their articles alone.** 314,191 people, twelve properties. A condition was taken when 70% of a category's people have the value, three
times as often as people do in general.

| | Exact values only | Values within values (sample) |
|---|---|---|
| Categories with a condition | 43,666 of 56,451 (77%) | 5,299 of 5,886 (90%) |
| The editors' conditions found again | 24,738 of 37,833 (65%) | 2,299 of 3,149 (73%) |
| Whole definitions found again | 17,844 of 30,460 (59%) | 1,678 of 2,500 (67%) |

"Within" means that an actress is an actor (P279) and that a town lies in its region (P131). The second column's categories were drawn at random,
partly as ends of links, so the two are not strictly alike.

**The statistics must not decide.** In the sample they also gave 3,717 conditions that the editors' definition lacks. 1,612 of them follow from
it (a club's footballer plays football). The other **2,105 do not**: some fill a gap ("Кінопродюсери Мексики", citizenship Mexico),
others are chance ("Футболісти «Галларатезе»", died in one town; "Етики", field of work philosophy). Numbers cannot tell the two apart.

**Confirming helps, and costs reach.** When a condition also needs the category's own topics (P971) or the editors' definition, 1,377 of
2,500 categories of people drawn at random keep at least one, and 393 two or more.

**Links are explained, not condemned.** Of 1,069 links between categories with confirmed definitions, 629 (59%) keep every condition of the parent.
Reading 20 of the rest showed sound links nearly all through: "Актори США > Американські актори", "Уродженці Польщі > Уродженці
Галичини" (within P131 alone; more below), "Поховані в Уфі > Поховані на Південному кладовищі (Уфа)". A fact was missing somewhere.
And one of 8 links read as "explained" was not: "Журналісти XX століття > Югославські журналісти" passed since nothing had read the century.
**So a definition must know what it leaves out.**

**Where a place lies, and where it once lay** (the owner's distinction). 10,487 links join two categories of a birthplace with different places. Wikidata's statements
on them (P131, P17, P361, P3842, with their end dates) explain:

| | Links | |
|---|---|---|
| **lies there today** | 8,940 | 85.2% |
| **lay there once**, the parent's place is gone or was replaced ("Уродженці Снятинського району > Уродженці Заболотова") | 752 | 7.2% |
| **lay there once**, the parent's place still exists ("Уродженці Алматинської області > Уродженці Талдикоргана") | 125 | 1.2% |
| joined only by "replaced by" (P1366): Prussia and Germany, Königsberg and Kaliningrad | 15 | 0.1% |
| nothing explains it | 655 | 6.2% |

A state of the past is an item of its own, with dates: Lviv lay in the Second Polish Republic (Q207272) from 11 November 1918 to 22 September 1939. The 655 are mostly
facts missing on Wikidata, and so a list to clean up: a continent (P30) that was not asked for, and villages of today's Ukrainian communities
("Уродженці Бучацької міської громади", 24 links) that do not say so. "Уродженці Польщі > Уродженці Галичини" counts as today only because one statement on Galicia has no end date.

**One place, many states** (raised by the owner). Of 2,132 people born in Lviv with an article and a date of birth, the date picks the state of that day: Soviet Union 1,117,
Austria-Hungary 471, Second Polish Republic 172, Ukraine 162, Austrian Empire 121, Polish-Lithuanian Commonwealth 49, others 17. For 23, born from 1941 to 1944, two states are
given at once; 207 have 1 January as their date, which may mean that only the year is known. Wikidata's data also has a mistake that a plain reading would trip over: "Kievan Rus' since 1086" has no end
date, so all 2,132 would be born there too. 1,318 of the 10,608 birthplaces with a category here have several states without an end date, some truly divided, many only lacking the date.

**Local topics.** Joining a field with Ukraine by P17 and P27 gives 2,342 articles for "Українська музика", 3,041 for "Українська література", 12,259 for "Спорт в
Україні", 4,597 for "Релігія в Україні" and 24,019 for "Архітектура України", where the first plan's judge has 5 to 198.
With country of origin (P495) as well, another cut of music gave 2,688. Nobody has read these articles yet.

## Approaches

| | What it is | Trade-off |
|---|---|---|
| A. Statistics alone | the definition is what the articles share | widest reach; more than half of what it adds cannot be told from chance |
| B. The editors' definitions alone | P4224 with its qualifiers | exact; a third of the categories, and mostly one condition each |
| C. Names alone | "{occupation} {country}" patterns per language | reads what people meant; starts anew in every language, and Ukrainian inflects |
| **D. A scheme per class, with evidence joined (proposed)** | the scheme says which properties can be meant; editors, topics, names and articles each testify | a table to keep per class; every condition has a source, and what is not explained is seen |

D uses A to propose, B as its best witness and its test, and C only to confirm: a value's label found in the category's name.

## The scheme of a class

A file per class, for all wikis at once, since it speaks of items and properties only: `bots/topics/classes/person.tsv`.

```
class	Q5
dimension	occupation	P106	within P279	many	-	what people are filed by most
dimension	country	P27	exact	many	-	citizenship
dimension	birthplace-now	P19	within place today	one	P1464	born in a place that is part of it now
dimension	born-in-state	P19 at P569	within place on that day	one	P1464	born in that state
dimension	team	P54	exact	many	P6112	a club or national team
dimension	award	P166	within P279	many	P2517	an order, a prize
dimension	born-year	P569	year	one	-	gives decade and century too
leave	P735	a given name is no reason for a category here
```

- **A dimension** names a property, how its values lie within one another (`exact`; `within` a property; `within place`, today or once, as below; or `year`, which also gives decade and century), whether a
  subject has `one` value or `many`, and the property that leads from a value to its category, if there is one.
- **A dimension may read several properties**, written `P17|P495`: a value of any of them counts.
- **A few dimensions belong to no class** and stand in `classes/common.tsv`: `country` (P27, P17, P495) and `field`, which is what the first plan's judge reads
  (occupation, genre, class, field of work). A topic can so say "country Ukraine" of people, bands and songs before each has a scheme.
- **Exhaustive means that every property is ruled on.** `schemes` lists the properties a class's articles use, those in P4224's qualifiers for that class, and
  [P1963](https://www.wikidata.org/wiki/Property:P1963) (properties for this type), by how many articles have them. Each is a `dimension` or a `leave`
  with a reason; what is in neither is reported as open, with its count. No property is dropped silently.

## The definition of a category

```
Категорія:Уродженці Нью-Йорка      person; born: New York            whole     P1464, P4224, 96% of 812
Категорія:Журналісти XX століття   person; occupation: journalist    rest: "XX століття"
Категорія:Футболісти «Галларатезе» person; team: Gallaratese         whole     P4224; seen, not meant: died …
```

(The counts in this picture are made up.)

**Witnesses**, for each condition: the editors' definition (P4224 with qualifiers), the value's own pointer (P1464 and its kind), the category's topics
(P971, main topic P301), the name (it holds the title of the value's article on this wiki, or of a redirect to it), and the articles (their share, and how much more often
than in the class).

**Only a category's own articles testify**, never those below it: the links are what definitions shall decide, so they must not rest on them. A category
with fewer than five articles of its own takes its class and conditions from the editors or a pointer, or from topics *and* name together.

**A condition is one of three:**

- **meant**: the editors' definition or a pointer says so and the articles do not contradict it; or its topics or its name say so
  *and* the articles agree (the share is tuned; it starts at 70% and three times the class). Only these are used to decide anything.
- **seen**: only the articles say so. Shown to a person, never used.
- **disputed**: the editors say so and the articles do not. Listed; one of the two is wrong.

**The rest.** The topics and the words of the name that no condition accounts for. A definition without a rest is **whole**. Words that every category of a kind has ("Персоналії",
"за алфавітом") are listed per wiki, so that they are no rest.

A category whose articles have no single class gets none; one whose articles share only a superclass (rivers and lakes: bodies of water) may take that as its class, if a scheme has it.

## What definitions decide

**Links.** Definitions become facts that a rule can ask for, beside those of the first design, so nothing new enters the rulebook: they are named in `except`, ranked,
tested, logged and blamed as every rule is.

```sparql
# follow
# reason: the child keeps every condition of its parent
?child topics:refines ?parent .
```

- `topics:refines` holds when the parent's definition is whole and the child has each condition of it, or a value within it. `explain` prints the difference: "adds citizenship: Ukraine".
- `topics:class` gives a category's class, so that a rule can be tried for people alone.
- **A place within a place has two cases, and the reason names which.** *Today*: a chain of statements without an end date. *Once*: a chain with an ended one; the reason then
  gives the state or region of that time and the dates ("in the Second Polish Republic, 1918 to 1939"), never just "Poland". A state of the past counts as an instance of today's
  only by a line in the scheme that says so with a reason; "replaced by" is not followed from state to state, since it leads from Austria-Hungary to half of Europe.
- **"Born in Ukraine" and "born in a place that is part of Ukraine now" are two statements** (decided by the owner), and the tool never gives one for the other. Somebody born in Lviv in 1900 was
  born in Austria-Hungary, in a city that is part of Ukraine now; not in Ukraine. So a birthplace gives two dimensions: `born in state` (the place *and* the date, P19 with P569) and
  `birthplace now in` (the place alone). Without a date of birth the first is not known, and the second still is.
  The wiki has one category for both: "Уродженці України" holds "Уродженці Львівської області", and that "Уродженці Львова", with people of every century. Such a chain of places is sound for the second
  statement and only for it, so `topics:refines` holds there under `birthplace now in`, its reason says so in these words, and no list, report or judge calls these people born in Ukraine.
  Nothing on the wiki is called wrong for it: what the category's name promises and what it holds is told, with the count of each.
- **A region may belong to several states, and there are two ways to** (decided by the owner as a distinction; the treatment is proposed):
  - *in different states at different times* (Lviv): **the date decides**. Between place and state nothing is said of the category as a whole; each person's date of birth picks the state;
  - *divided at one time* (Galicia, today in Poland and Ukraine): the region has no state at all, so **the narrower place decides**: the town of birth, then its state on that day. Of
    somebody whose birthplace is known only as "Galicia" nothing is said.
  So a divided region refines no state, today's included, and "Уродженці Галичини" gets no state from any single statement. It is a dimension of its own, beside the state, not below it.
- **A state inside a state is no conflict**: the Ukrainian SSR lies in the Soviet Union, and a person is born in both. Two states of one day of which neither holds the other (occupation, a
  contested border) are both told and neither is used.
- **A statement lasts no longer than the state it names.** Kievan Rus' has ended, so a statement on it without an end date has ended too. Such statements go to the clean-up list.
- **What "once" is worth.** When the parent's place or the child's no longer exists, the link holds whole, and it refines. When both exist and have parted, or the place has had several states (Lviv and Poland), only the people born within the
  dates belong: the link does not refine, and `topics:refinesOnce` says so to whoever asks; P569 decides for each person.
- **No stop rule.** What no case explains is not wrong, it is a **clean-up list**: the link, both definitions and the statement that would explain it, if it were there.

**A topic as an intersection**, for the judge, in the wiki's `concepts.tsv`, where the first plan keeps what the judge is told:

```
topic	Категорія:Українська музика	both	field Q638	country Q212	music made by people or in the country
```

An article is in when it meets both; where a statement is missing the judge is silent and the other wikis are asked. It never says "out" by such a line:
a person may belong to Ukrainian music without Ukrainian citizenship.

**The judge does not feed the list.** Were the same line to put articles into the topic and then to judge them, "right" would rise by itself. So the line changes the judge only;
what meets it and is not reached by the topic is a list of its own ("fits, but no way leads there"), which shows missing links and memberships.

**Articles.** Two lists per category, for people:

- *fits and is absent*: meets a whole definition and is in neither the category nor anything below it;
- *is there and contradicts it*: only for dimensions of `one` value. For a birthplace: the place lay in the category's place neither today nor on the day the person was born. A hint: the category,
  the article or Wikidata is wrong; the list does not say which.

**Other wikis.** Categories of two wikis with the same definition are the same category, also without a shared item. The report on differences between wikis (step 3 of
the whole work) starts there.

## How it is tested

- **The editors' definitions are the key, and are hidden while testing.** P4224 is taken away as a witness and the conditions are found from the others; half of the
  categories are for tuning, the other half is looked at once per pull request. Reported: found again, wrong, and *extra*.
- **Extra conditions need a person once**: 100 of those that are *meant* but not in the key, drawn at random, "means this" or "does not". It is
  the only way to know how often a coincidence slips through. Asked once per class.
- **Links** go through the first plan's `test`: right, found, kept, wrong, reach and overlap, with blame. A random 20 are shown.
- **Local topics** cannot be judged by the first plan's verdict, which rests on the general ones. A person reads 50 articles, drawn at random, that the line for
  "Українська музика" puts in, and 50 for "Українська література".
- Any threshold (70%, three times) is tuned on the first half only and stands in one place.

## Order of work

Each step is of use alone and is a pull request.

1. **The scheme and definitions of people**, with `define` for one category (its definition, witnesses and rest) and `schemes`. People come first: over half of all categories with one class.
2. **Links and intersections**: the rule on links, the facts for rules, intersections in the judge, with `country` from `common.tsv`. **The work goes on only if** the rule on links is accepted by the first plan's verdict
   (more found or more links settled, nothing harmed), or at least 90% of the 100 articles read are right. If neither holds, it stops here and says why.
3. **Works and places**: films, books, albums, seasons; villages, rivers. The scheme's file is the test of the idea: a new class should need a file, not code.
4. **Taxa**, by P171 (parent taxon), a tree of its own.
5. **The two lists of articles**, and definitions compared between wikis.

## Where the code goes

`bots/topics/core`, a package `define` beside `measure` and `cycle`; the files under `bots/topics/classes/` (schemes, for all wikis) and
`bots/topics/rules/{wiki}/` (words that are no rest). Unpublished, as the tool is. If other tools want definitions, they move to a module of their own later.

**Statements.** The first plan's file holds plain statements from item to item, about 12 million for ukwiki with the class tree. This needs more:

- nine more properties (P19, P20, P21, P39, P54, P69, P131, P166, P495), about 2.3 million statements on ukwiki's pages, in the present form;
- **P4224 with its qualifiers**, **dates** (P569, P570, P577) and **where places lay, with end dates** (P131, P17, P361, P3842; P30 for continents), which that form cannot hold: a second kept file, with its own version, fetched one qualifier at a time (asked for at once it timed out);
- no names: a value's name is the title of its article on the wiki, which the graph of the run has; redirects to it come from the `redirect` and `page` tables of the same run. A value without an article has no name, and the name cannot testify.

With works, places and taxa for several wikis the query service is no longer the right source: the reader of Wikidata's dump, already foreseen in the `dumps` group, should come before step 3.

## Constraints

- As in the first design: Scala 3 in direct style, no test needs a network or a dump, `test` answers in seconds, 4 GB.
- The files hold items, properties and category names, no names of accounts. Articles on living people appear only in lists made on a person's own computer, not in the repository.

## Risks and open points

- **The key has gaps too.** Editors left out what seemed plain (the citizenship of Mexico's producers). "Extra" is not "wrong", which is why a person reads 100.
- **Dates have gaps.** Some statements on places lack an end date, or say "country: Poland" where a state of the past is meant. A chain is only as good as its
  weakest statement, so the reason prints all of them.
- **The rest may stay large** where names say what no statement does ("Діячі", "Персоналії:Макіївка"). Then few definitions are whole and few links are decided. Step 1 shows
  it before anything is built upon it.
- **Loops of meaning.** A bot may have written a statement because of the category. Then category and statement agree and prove nothing. P887 (based on heuristic) in a reference would show some; not measured.

## Settled by the author, for the owner to check

- The intersection line changes the judge and not the topic's list.
- Definitions only follow links; they never stop one. What they cannot explain becomes a clean-up list.
- A link that holds only for a time does not count as whole.
- Only a category's own articles testify.
- Step 2 has a condition for going on: an accepted rule, or 90 of 100 read articles right.

## Questions for the owner

1. **"Українська музика": who belongs?** Proposed: citizenship *or* country of origin Ukraine, without place of birth. Somebody born in Ukraine who made music only elsewhere would then not be put in by the definition.
2. **Is the order right**: people, then links and intersections, then works and places?
3. **Reading by a person**: 100 conditions once per class, and 100 articles once for the two Ukrainian topics. Is that acceptable?
