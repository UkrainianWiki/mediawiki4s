# Ratings of articles: design

Projects of a wiki rate its articles: how good one is (quality) and how much it matters to the project (importance). One reader gives these ratings whichever way the wiki keeps them. Its first use is two columns in the lists of the topics tool. Approved on 2026-12-31.

## Why

- A list of a topic's articles does not tell which of them are stubs, or which the topic cannot do without. With the ratings, a list shows at once the important articles that are bad.
- Later uses read the same ratings: the lists of the popular bot, the metrics (articles that got better in a campaign), and a check of a topic against the project that already rates its articles.

## What there is

| Wikis | Where the ratings are |
|---|---|
| Ukrainian Wikipedia | categories of talk pages: `Статті проєкту {project} {I, II, III, IV, невідомого} рівня`, `… {найвищої, високої, середньої, низької, невідомої} важливості`, both in one name too, and `Вибрані статті`, `Вибрані списки`, `Добрі статті` or `Списки проєкту {project}` in the place of a level |
| Wikipedias in English, French, Turkish, Arabic, Hungarian and Chinese, English Wikivoyage | the extension PageAssessments: `prop=pageassessments` of the API and two tables of the replicas. The dumps lack these tables. |

On the Ukrainian Wikipedia, by its tables of 2026-12-01, in the forms with `Статті` alone:

| | Quality | Importance |
|---|---|---|
| articles that a project has put in a category | 831,056 | 833,973 |
| with a rating that is not "unknown" | 129,380 | 412,384 |
| rated by two projects or more | 14,172 | 59,389 |
| of these, rated differently | 964 (7%) | 22,896 (39%) |

So quality is nearly a property of the article, and importance is one of the article **and** a project.

## Goals

- `Rating(project, quality, importance)`: **every rating of an article, one for each project**, with "unknown" told apart from "not rated". The reader and the kept file never merge them or choose among them: a program that uses them groups them and decides.
- Three columns at the end of a topic's list: `quality` and `importance`, which the topics tool chooses, and `ratings`, all of them, so that who reads the list can decide otherwise. All are empty when nobody has rated the article.
- No request to a wiki for the Ukrainian Wikipedia: the ratings are of the same run as the graph.

Not goals: writing ratings; the field `pageAssessments` of `mw.title` (it has a design and a plan of its own, which come with the pull request of poems); one scale for all wikis; ratings by a model in the first part.

## Approaches

**Where the ratings are read from.**

1. *From what the wiki itself keeps, behind one port* (recommended): the run's tables for wikis with categories; the API or the replicas for wikis with the extension. Exact, and for the Ukrainian Wikipedia from files that the tool has already. Each wiki with categories needs its names described once.
2. *Always the API.* One way for all, but the Ukrainian Wikipedia has no such module: its talk pages' categories would be asked for in batches, slowly, and be of another day than the graph.
3. *Lift Wing's model of quality.* It covers every article, also the 84% of the rated ones whose quality is "unknown". But it takes one request a revision, gives a number and not a class of the wiki, and knows nothing of importance. It may become a column of its own later, never mixed with what people said.

**Who chooses among the ratings of several projects.**

1. *The program that uses them* (the owner's choice): a topic wants its own project's, the metrics may want each project by itself, a list of popular articles the best one.
2. *The reader.* Simpler to use, but what it drops nobody gets back.

What follows is only how the topics tool fills its own two columns.

**Which importance a list shows.**

1. *That of the topic's own project, which its file names* (recommended): a line `project "Фізика"`. Without the line the column is empty, and the summary says why.
2. *The highest of all projects.* No line is needed, but it is wrong for four in ten of the articles that several projects rate: an article of the highest importance to a city's project would stand so in the list of physics.

**Which quality a list shows.** The topic's project first, else the highest known one of any project. The projects agree on 93%.

## Parts

- **`Rating`, `Quality` and `Importance`** in `model`, with small helpers that a program may use or leave (the rating of one project, the best known quality): the wiki's own word and its place in the wiki's order, so a list can be sorted and nothing is translated from one scale to another.
- **The names of a wiki's categories** in a file beside its rulebook, `rules/{wiki}/ratings.tsv`: the parts that a name is put together of, the words of each scale from the best to the worst, the words for "unknown". It is a file and not code, since the names are the community's.
- **The reader** in `dumpsCategories`: from `linktarget` the categories that have such a form, from `categorylinks` their pages, from `page` the talk pages and their articles by title. The result is kept beside the graph in a file of its own, since `CategoryGraph` leaves talk pages out and its file stays as it is.
- **The topics tool:** `prepare` makes the file, `list` has the columns (`ratings` as `Фізика: III, висока | Київ: II, низька`), `status` tells how many articles have ratings. A graph that was prepared before has none until `prepare` runs again; `list` then says so and leaves the columns empty.

Wikis with the extension are a second part. It needs a binding of `prop=pageassessments`, which Commons, the source of the `wikimedia` set, lacks.

## What to know when reading them

- A rating is of the day on which somebody gave it. An article may have grown since.
- Each project has its own rules, and few articles have a quality that is known.
- A featured or a good article has that in the place of its level, so both stand in the order of quality before the levels. A list that is no featured one stands last: it is of another kind, not worse.

## Checks

- Small tables made by hand: each form, a project with and without «», "unknown", a talk page without an article, an article with two projects that disagree, both of whose ratings are kept, a category whose name only looks like a form.
- On the run of 2026-12-01 the counts are those of the table above, and what the list writes without the three columns is the same to the byte as before.
- Categories that begin as a form does and fit none are counted and told by `prepare`, so a new name of the community is seen.

## Left to the builder

The names of private classes, and the form of the kept file.
