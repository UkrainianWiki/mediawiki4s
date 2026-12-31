# The ratings of another wiki beside a topic

A topic of the Ukrainian Wikipedia is compared with the project of the English Wikipedia on the same subject. It shows which important articles are missing here, what the English project thinks of the articles that are here, and where the topic's rules leave a gap. It goes on from [article ratings](2026-12-31-article-ratings-design.md), whose second part (wikis with the extension PageAssessments) it needs. Approved on 2026-12-31.

## Measured

On 2026-12-31, the lists of the run of 2026-12-01 against the API of en.wikipedia, matched by Wikidata's item. "Ours" are the certain articles of the list.

| | Шахи / Chess | Гриби / Fungi | Динозаври / Dinosaurs | Опера / Opera |
|---|---|---|---|---|
| ours | 2,518 | 2,822 | 1,128 | 3,280 |
| articles of the English project, with an item | 8,018 | 18,211 | 2,893 | 14,151 |
| in both | 1,798 (71%) | 2,330 (83%) | 847 (75%) | 987 (30%) |
| in both, with an English importance | 1,778 | 2,301 | 824 | **0** |
| in both, with an importance of our own project | 317 | 1,474 | 812 | 107 (Музика) |
| both wikis give one: the same / all | 313 / 317 | 1,214 / 1,455 | 808 / 812 | – |
| Top or High in English and not in our list | 112 | 118 | 26 | – |

- **Where both wikis give an importance they nearly always agree.** They are hardly two opinions: a translated article may well have brought its rating along (a guess, not looked into).
- **Not in our list is not the same as missing.** Of the 112 of chess 29 have no Ukrainian article. The other 83 do, and among them are the king, the queen, the rook and "grandmaster": a gap of the topic's rules, or articles that are only undecided.
- **A project may give no importance**, as Opera, which then tells only the quality.
- **It fits subjects of Ukraine worst.** Of the 205 articles of Козацтво 63 (31%) have an English one, and 39 of these are rated by the project Ukraine. Of Джаз it is 89%, of Вино 56%.
- **The project's name is not the topic's:** Гриби is Fungi, and Вино has no project at all, only Food and drink.
- A project takes 24 to 118 requests, one after another.

## Goals

- For a topic whose file names a project of another wiki, one file beside the list with three parts: articles in both, those that this wiki has outside the list, and those that it lacks.
- Whose opinion it is always stands beside it. `quality` and `importance` of the list stay those of this wiki alone.

Not goals: writing ratings to a wiki; one scale for two wikis; saying how good a Ukrainian article is by its English one; choosing what to translate.

## Approaches

**How articles are matched.**

1. *By Wikidata's item* (recommended). The graph has the item of every article, so it also tells, without a request, whether this wiki has the article at all.
2. *By the links between languages.* The same facts, asked for in one more request for every 50 articles.

**Where the ratings come from.**

1. *The API and the replicas, behind one port* (recommended). The replicas are read when they can be reached, on Toolforge or through a tunnel, as the metrics bot does it; else the API. Both give the same rows.
   - *The API* works anywhere and without an account: `list=projectpages` gives up to 500 articles with their ratings a request and is a generator, so their items come the same way.
   - *The replicas* publish both tables of the extension (`page_assessments`, `page_assessments_projects`), and an index by project and page fits the question. One query with `page` and `page_props` gives a project with its items.
2. *The API alone.* Less to build, and enough for one project at a time. But all of the English Wikipedia, or every project's rating of our articles, would take thousands of requests.
3. *The replicas alone.* Nobody without a Toolforge account could use it.
4. *The dumps.* They do not have these tables.

**From which side the question is asked.**

1. *From the other wiki's project* (recommended): the only way that shows what is missing here.
2. *From our articles:* gives every project's rating, also where no project fits, as for Козацтво, and could propose the project by itself. It is a further step, and with the replicas a cheap one.

**Where it is shown.**

1. *A file of its own* (recommended): it has rows that are not of the list, and the list stays of one wiki.
2. *Two more columns of the list.* Handy for sorting, but the missing articles have no place there. They can be added later, and the page id joins the two files already.

**How the English project is found.**

1. *A line of the topic's file* (recommended): `project	en.wikipedia	Chess`.
2. *By itself.* Names do not help here. The score of shared articles would, but it has to ask from the side of our articles. It can come later as a proposal, as in the topic's own wiki.

## Parts

- **Bindings:** `list=projectpages`, from a generated set of its own recorded from the English Wikipedia, since Commons does not have the extension, and core's `prop=pageprops`, which has the item. The plan of the [title fields](2026-12-31-title-fields-design.md) needs the same set for `pageAssessments` of `mw.title`. By the rule for generated code this is a pull request of its own.
- **A lookup of `WikiReplica`:** the articles of a project with their ratings and items. It comes with what every new lookup needs: the views and rows in the container, and its comparison with the API, which a person runs.
- **`prepare`** fetches the projects that the topics' files name and keeps them with their day, as the statements: only `prepare` uses the network. It says which of the two sources it read. When it cannot, it says so and goes on.
- **`list --beside FILE`** writes the comparison: `part`, `page_id`, `title`, `item`, `their_title`, `their_quality`, `their_importance`, and our own `quality` and `importance`. It is ordered by their importance, then their quality. `part` is `certain`, `undecided` or `contradictory` as in the list, `elsewhere` for an article that is here but not of the topic, and `missing`.
- **The summary** has the counts of the parts and the day of the ratings, and says when the project gives no importance.

## What to know when reading it

- Their importance is for readers of English, and of that project. It says little of subjects of Ukraine.
- A good English article is a source to translate or to compare with, not a statement about ours.
- `missing` means that no Ukrainian article has that item. A Ukrainian article without an item, or with a wrong one, has its subject counted as missing. Of their articles, those without an item are only counted, in no part.

## Checks

- A small project made by hand: each part, an article without an item, a rating without importance, `NA` and `Unknown`, two pages of an answer.
- Both sources give the same rows for the same made-up project. No figure of the replicas' speed is claimed before a person has measured it.
- On chess the counts are those of the table, but for what the wikis changed since.
  Tried on 2026-12-31 with the built tool (the run of 2026-12-01): 8,105 articles, 86 of them without an item; 1,798 certain, 412 undecided, 58 elsewhere, 5,751 missing. Of the 291 of top or high importance 179 are certain, 81 undecided, 2 elsewhere and 29 missing.

## Pull requests

1. The generated set.
2. The bindings, the line, `prepare` over the API and `--beside`, with the documents.
3. The replicas as the second source.
