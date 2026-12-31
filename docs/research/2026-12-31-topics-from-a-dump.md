# The topics tool with statements from a dump and from the query service

The statements for the Ukrainian Wikipedia of 24 December 2026, asked of [Wikidata's query service](https://query-next.wikidata.org/), against those that `prepare --wikidata` takes from the links of the dump of 21 December 2026. The category graph is that of 1 December in both cases.

**In short:** every difference looked at is an edit of the days between, but for one that is a rule of the service: it leaves out scholarly articles.

## The statements

| Property | Service | Dump | Both | Only the service | Only the dump | Both, of all |
|---|---|---|---|---|---|---|
| P31 | 2,102,170 | 2,101,493 | 2,101,254 | 916 | 239 | 99.945% |
| P279 | 5,277,639 | 5,278,056 | 5,275,835 | 1,804 | 2,221 | 99.924% |
| P301 | 96,173 | 96,149 | 96,139 | 34 | 10 | 99.954% |
| P425 | 8,779 | 8,777 | 8,776 | 3 | 1 | 99.954% |
| P971 | 489,706 | 488,506 | 488,092 | 1,614 | 414 | 99.586% |
| P4224 | 130,850 | 130,800 | 130,793 | 57 | 7 | 99.951% |

P31 is asked for the pages of the wiki and for the topics of its categories; the file does not keep the two apart, so they are one line here.

50 of the 7,320 differences, drawn by a seed, were looked up in the revisions of their items:

- 40: the statement was added, removed or given another rank between the two days;
- 9: the item was given a page on the wiki, or lost it;
- 1: the item is a scholarly article (P31 Q13442814). The service has [a graph of their own](https://www.wikidata.org/wiki/Wikidata:SPARQL_query_service/WDQS_graph_split) for these and does not answer about them otherwise. The dump has 39 such items with a page on the wiki; the service has no statement of any of them.

## The lists

| Topic | Service | Dump | Only the service | Only the dump |
|---|---|---|---|---|
| Фізика | 3,233 | 3,233 | 0 | 0 |
| Музика | 39,130 | 39,118 | 12 | 0 |
| Біологія | 9,347 | 8,765 | 582 | 0 |

Two causes were followed to their edits:

- **Біологія:** on 24 December "organ system" (Q188193) became a subclass of "biological system" (Q30336093). By that `class-follow` follows the link from "Біологічні системи" to "Системи органів". From the dump the link is undecided.
- **Музика:** 7 of the 12 articles stand under "Музика Франції", 5 under "Музика Нідерландів". On 22 December categories about France were given "France" (Q142) among the topics they combine (P971): 659 of the statements that only the service has are of this kind, and 433 more have "Netherlands" (Q55). Two of the categories were looked up in their histories, "Музика Франції" and "Франція на пісенному конкурсі Євробачення"; which rule each of the 12 articles needs was not followed.

So one edit of a general class can move hundreds of articles from certain to undecided, whichever the source is. It is a reason to compare lists of the same day only.

## What it takes

With the graph of the run, read from local files, `prepare` took 138 seconds and 3 GB of memory on two threads, while the computer had much other work. The seven sets were 8 million statements.
