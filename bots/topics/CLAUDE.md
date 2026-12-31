# bots/topics

The topics tool: which articles of a wiki belong to a topic ([README](README.md), [the design](../../docs/superpowers/specs/2026-12-24-topic-lists-design.md); decisions and gaps in [DECISIONS.md](DECISIONS.md)). **It writes to no wiki, and only `prepare` uses the network.**

| Project | Package | What it is |
|---|---|---|
| `botsTopics` (`core/`) | packages under `bots.topics` | the engine, with no `Main`, argument reading or console; on `botsCommon`, `dumpsCategories`, `dumpsWikidata`, `extWikimedia`, `tablesCore` and `jena-arq`, which only this unpublished tool has |
| `botsTopicsCli` (`cli/`) | `bots.topics.cli` | the commands, over a `Main.Wiring` that a spec fills |

## The packages

- `facts`: what the rules are asked about, and where Wikidata's part comes from.
- `rule`: one rule, read and run.
- `project`: the projects of other wikis.
- `book`: the rulebook's files.
- `decide`: from the rulebook to the links.
- `list`: from the links to a topic's articles.
- `prepare`: what a run needs, made and kept.

A new file goes in the package of its job, never in `topics` itself, where only the fixtures of specs are. No two packages refer to each other: each uses only those above it in this list, and `prepare` only `facts` and `project`.

## Deciding the links

- **The rulebook** (`rules/{wiki}/`, package `book`) decides every link of the category graph. `Rulebook.read` gives every error of every file; `resolve` puts the graph's nodes in the place of titles and notes what is gone.
- **A category is a `CategoryName`, an article a `PageTitle`:** `WikiFile.category` and `article` make them of what a person wrote, in NFC and without the prefix. A label in a rule that has an underscore names no category (`Facts.labelled`), though `CategoryName` would read it as a space.
- **A rule** (package `rule`) is a closed part of SPARQL 1.1. `RuleParser` refuses the rest with its line. `RuleEngine` runs it link by link, 30 s at most; `Repetitions` refuses a pattern that would escape that limit. Our engine must answer as Jena does: `JenaAgreesSpec` and `RandomRulesSpec` compare the two, so a new form of a rule goes there too.
- **`Decider`:** a `link` wins over a `lock`, a lock over the rules, a rule over one of the other direction whose conditions it has and more (`Specificity`). Else stop wins, and the link is `contested`. The order of files and lines never matters.
- **`TopicList`** gives a topic's certain and undecided articles, never mixed. `Explain` gives the ways to one article, `EntryCount` what each entry decides.
- **Ratings** (`ratings.tsv`, `ArticleRatings`) are kept as the wiki has them, every project's. Only `TopicList` chooses: the topic's project (`TopicProject`: named by its file, else of its name) first, for `importance` it alone. `list` and `status` read them (`Prepared.ratings`), `explain` does not.
- **A project of another wiki** (`TheirProject`, named by a topic's file) is only compared with a list (`Comparison`, `list --beside`). Its words never go into `quality`, `importance` or `ratings`, and a list is the same with it and without.

## Preparing

`Preparation` makes a run's `CategoryGraph` and fetches Wikidata's `Statements`, once, into `Kept` (`$XDG_CACHE_HOME/mediawiki4s/topics`, else `~/.cache/…`).

- **A run asked for that cannot be used is a `PrepareError.NoRun`** that names the nearest complete ones. It is never replaced by another.
- **What is known of a graph's files** is an empty file beside it: `.checked`, or `.mounted` for a mounted copy of the site, whose SHA-1s are not compared. Without either every command says so, and `prepare` without `--folder` makes the graph again, unless the site no longer has the run. For a mounted one only `prepare` and `status` say so; it is kept while `prepare` reads a mounted copy, and made again when it reads the site.
- **The ratings of a run** are kept beside its graph and removed when that graph is made anew. `prepare` never fails for them (`RatingsNotMade`), and a list without them says why (`NoRatings`).
- **`StatementSource`** counts each set first and asks again when it does not come whole, since the service cuts long answers. A file of another wiki is refused. `prepare` fetches again unless today's file has every set that the rulebook needs.
- **`StatementAnswers`** is what statements are taken from: the service (`StatementSource`) or the links of a dump (`DumpStatements`, `--wikidata`), whose day is the dump's. `Kept` has one file a day; one of the other source is put aside (`Kept.putAside`), one of a cut dump always made again.
- **`ProjectSource`** is where the projects of other wikis are read from: `ReplicaProjects` first when `Access.found` finds a way to the replicas, then the API. Both give the same articles of a project. The next is asked when one fails or has none (`ProjectElsewhere`); `prepare` never fails for a project (`ProjectNotMade`), and then the older file stays. Only a tunnel that does not read or has no account stops it.
- A User-Agent set without a contact is refused; with `--folder` none is needed.
- A command warns when the statements are over 45 days from the run (`Prepared.Near`).

`sbt botsTopicsCli/assembly` writes `cli/target/mediawiki4s-topics.jar`, which CI's build job builds and starts. The jar joins the `META-INF/services` files, by which Jena finds its parts (`botJar` in `build.sbt`).
