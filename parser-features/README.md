# What mediawiki4s and other parsers of wikitext support

This folder makes [docs/parser-features.md](../docs/parser-features.md) and [docs/parser-archive.md](../docs/parser-archive.md): every tag, parser function, variable and switch that Wikimedia's wikis have, and whether mediawiki4s and other parsers have it. It is outside the sbt build.
The [design](../docs/superpowers/specs/2026-12-29-parser-features-design.md) says why, and the [plan](../docs/superpowers/plans/2026-12-29-parser-features-gaps.md) what comes next.

What is known to be wrong or missing stands in [DECISIONS.md](DECISIONS.md).

MediaWiki decides. Nothing here is written by hand but the list of wikis, the made-up cases, the notes and the scripts.

| | What it is | Made by |
| --- | --- | --- |
| `wikis.tsv` | the wikis, why each is there and, for a reason of its language, the case of `cases/languages.jsonl` that shows it | hand |
| `siteinfo/{wiki}.json` | what a wiki tells of itself: its names, their words, its namespaces | `names.py` |
| `names.json` | the names of all of them, and which wikis have each | `names.py` |
| `asked.txt` | the day on which the wikis were asked | `names.py` |
| `notes.tsv` | what a person has to say of a name: why it differs, why it has no judge | hand |
| `cases/names.jsonl` | made-up pages: for a name that MediaWiki's image has as many as it needs to have three cases with the pages of mediawiki4s's tests (`saved.jsonl`), and one for each other name | hand |
| `cases/languages.jsonl` | pages whose answer goes by the language of the wiki | hand |
| `answers/mediawiki-1.47.jsonl`, `answers/languages/{language}.jsonl` | MediaWiki's answers to them; the first line has the names that it has itself (`judged`) | `scripts/wikitext-truth.sh names` |
| `cases/parsers.jsonl` | pages for the names whose cases are all pages of mediawiki4s's tests, for `parsers-1.47.jsonl` alone | hand |
| `answers/parsers-1.47.jsonl` | the page of each case of `names.jsonl` and `parsers.jsonl` by MediaWiki's two parsers, classic and Parsoid, which `shown.py` compares | `scripts/wikitext-truth.sh parsers` |
| `answers/ours.jsonl`, `answers/ours-languages.jsonl` | those of mediawiki4s: whether it is the same, what it is where it is not, the problems that it tells | `wikitextTools` |
| `answers/saved.jsonl` | the pages that the tests of mediawiki4s have, counted for the one name that each calls | `wikitextTools` |
| `answers/saved-others.jsonl` | how many of these pages call several names or none, and which of them differ | `wikitextTools` |
| `answers/saved-pages.jsonl` | which pages of mediawiki4s's tests are asked of other parsers, each with its one name, and the answer of mediawiki4s where it is another | `wikitextTools` |
| `cases/trees.jsonl` | short made-up texts for the table of trees, each for one row (`row`) and usual, one in another or broken (`sort`); `page` has what stands in the page where the preprocessor alone does not tell it | hand |
| `answers/trees-1.47.jsonl`, `answers/ours-trees.jsonl` | what MediaWiki's preprocessor and its lists of links have of them, and the trees of mediawiki4s | `scripts/wikitext-truth.sh elements`, `wikitextTools` |
| `parsers/{name}/` | the adapter to another parser, its container, and what the parser is told (`parser.json`); [the rules](parsers/README.md) | hand |
| `results/{name}-{version}.tsv` | what became of each case with that parser, not its answers: these are in `~/.cache/mediawiki4s/perf/2026-12-30-parser-overview/` | `run.py` |
| `results/trees-{name}-{version}.tsv` | what became of each text with that parser's tree | `run.py --trees all` |
| `results/words-{name}-{version}.tsv`, `results/words-official-{name}-{version}.tsv` | what a parser without expanded text shows of the cases of functions and variables, and of the official tests of ParserFunctions, by the words of its pages (`words.py`) | `run.py --words all` |
| `results/{name}-{version}+{key}.tsv`, `results/official-{name}-{version}+{key}.tsv` | the same as of the parser, with a setting of its own changed (`variants` in its `parser.json`) | `run.py --variant {key}` |
| `overview.tsv` | the rows of the first tables ("At a glance"): the kind of parsers that each is asked of (`table`: `page`, `text` or `both`), the names that each stands for, the beginning of the ids of its probes, and the official tests that count in the place of both (`suite`) | hand |
| `official/suites.json` | the official tests: the commit and the SHA-256 of what is downloaded, the files that are run, how many tests each has | hand |
| `official/site.json`, `official/wikibase-items.json` | the wikis that they are run on, with their pages, files, settings and items, as MediaWiki's own set-up of them has them | hand |
| `official/driver.lua` | the module that runs one test of a file | hand |
| `official/lua-cuts.tsv`, `official/left-out.tsv`, `official/not-run.tsv` | lines of Lua's files that are cut and why; tests that MediaWiki does not pass and why; files of tests that nobody is asked and why | hand |
| `official/siteinfo.jsonl`, `results/official-mediawiki.tsv` | what MediaWiki's wikis tell of themselves, and which tests it passes | `official.py judged` |
| `results/official-{name}-{version}.tsv`, `results/official-mediawiki4s.tsv` | what became of each official test, without its text | `run.py --official`, `official.py ours` |
| `cases/probes.jsonl` | small pages for that table, for what no name stands for: HTML of a table. `elements` are paths to what the HTML has to have, with the same words in it as MediaWiki's: `ol li`; `b` is `<strong>` too, and `i` `<em>`; `a[href]` leads to the same page; `img[src=*]` has some address | hand |
| `answers/probes-1.47.jsonl` | MediaWiki's answers to them: the expanded text, and the page by both of its parsers | `scripts/wikitext-truth.sh parsers` |
| `answers/ours-probes.jsonl` | those of mediawiki4s | `wikitextTools` |
| `cases/runs.jsonl` | small pages for what a program does with a parser: changing and reading a call, trees, tables, lists, links to the web, tags, bold and italic text | hand |
| `answers/words-1.47.jsonl` | MediaWiki's page of each case of functions and variables, by whose words `words.py` judges | `words.py judge` |
| `answers/without-1.47.jsonl` | MediaWiki's answer to each case of functions and variables with the calls of the name taken out, and with them left as text (`without.py`) | `without.py judge` |
| `answers/runs-1.47.jsonl` | what MediaWiki 1.47 tells of them, by which their right answers are checked | `runs.py judge` |
| `answers/ours-runs.jsonl` | the answers of mediawiki4s | `wikitextTools` |
| `programs/{parser}/` | the program that asks another parser; [the rules](programs/README.md) | hand |
| `results/runs-{parser}-{version}.tsv` | what became of each page in it | `run.py {parser} --runs all` |
| `parsers/said.json` | what the documentation of MediaWiki's two parsers and of mediawiki4s says, for the rows that nobody ran, and the day of the last change of each (`changed`). That of mediawiki4s is set anew whenever its answers are | hand |
| `wiki-list.tsv` | the entries of the wiki's page [Alternative parsers](https://www.mediawiki.org/wiki/Alternative_parsers) at one revision, and the name of each on our pages (`ours`) | `wiki_list.py`, `ours` by hand |
| `archive.tsv` | the parsers that were looked at and not run, for [docs/parser-archive.md](../docs/parser-archive.md): `candidate`, or a `reason` of `archive.py` with its facts and the day of the look. Age alone is no reason: an old parser whose source puts templates in with functions, or writes wikitext back, is a candidate. `make.py` refuses an entry of `wiki-list.tsv` that is neither here nor compared | hand |
| `groups.tsv` | the rows of `#invoke` and `mw.wikibase` in the table of other parsers, by the beginnings of the cases' ids | hand |
| `checked.tsv` | how many pages have a name by MediaWiki's own table `page_props`, beside our count, on ten wikis | hand, once |
| `use/{wiki}-{date}.tsv` | how many pages of the wiki use each name, and which libraries of Lua (`library`): `own` in their own text, `all` also by what they transclude, `scans` a Wikisource's scanned pages by themselves | `wikitextTools` |

## Making it again

The scripts need Python 3.9 or newer and no package. `-I` keeps Python from loading code out of the folder that it stands in.

```bash
python3 -I parser-features/names.py            # asks the wikis, 5 s apart: new names
python3 -I parser-features/names.py --check    # no network: is names.json that of siteinfo/?
python3 -I parser-features/make.py             # writes docs/parser-features.md, .json and docs/parser-archive.md
python3 -I parser-features/make.py --check     # are they up to date?
python3 -I -m unittest discover parser-features/tests
```

A new case, or a new MediaWiki, needs its answers (Docker), then those of mediawiki4s, then those of the other parsers, then the page:

```bash
A=parser-features/answers
scripts/wikitext-truth.sh names parser-features/cases/names.jsonl $A/mediawiki-1.47.jsonl
cat parser-features/cases/{names,parsers}.jsonl > {in.jsonl}
scripts/wikitext-truth.sh parsers {in.jsonl} $A/parsers-1.47.jsonl
scripts/wikitext-truth.sh names parser-features/cases/languages.jsonl $A/languages/{language}.jsonl {language}
# for each language of the probes:
python3 -I -c 'import json, sys
for line in open(sys.argv[1]):
    case = json.loads(line)
    if case["language"] == sys.argv[2]: print(line, end="")' parser-features/cases/probes.jsonl {language} > {in.jsonl}
scripts/wikitext-truth.sh parsers {in.jsonl} {out.jsonl} {language}     # its lines but the first go into probes-1.47.jsonl
sbt "wikitextTools/run answers parser-features"
python3 -I parser-features/run.py {parser}     # each folder of parsers/, when an expanded text or a probe changed; with "--ask new" only what its last run was not asked
python3 -I parser-features/words.py judge      # MediaWiki's pages of the cases of functions and variables
python3 -I parser-features/without.py judge    # the same cases without the name that each is of
python3 -I parser-features/run.py {parser} --words all     # those that have a result about words
python3 -I parser-features/run.py {parser} --trees all     # those that have a result about trees, when one of its texts changed
python3 -I parser-features/make.py
```

`make.py` refuses answers that are not to the cases as they are now, and a case of a name that no wiki has. So it does with the result of another parser ([how they are asked](parsers/README.md)).

A case with `"control": true` is one in which MediaWiki does not run the name and leaves its call in the text (`{{CURRENTDAY|x}}`). It does not count when mediawiki4s does the same, since a name that it lacks would do so too; it counts when it differs. `make.py` refuses a case that is wrongly one or none.

The section "Other parsers" opens with sums in percent, which `summary.py` makes of the same cells as the tables by name. They leave out the controls, and the cases in which a call at most gives nothing, 0 or a word like `nil`, or stays as it is written, or whose answer MediaWiki gives without the name too (`is_telling` in `expansion.py`, `without.py`). A right answer of that kind counts for a name only where another shows that the parser has it.

**The section "At a glance"** is made by `overview.py` of the columns that `columns.py` gives it. It has two tables (`tables`): of the parsers that make a page, and of those that read or change wikitext. A parser is judged by what it does, not by what its authors say of their aims, and that decides the table too (`kinds_of`): it makes a page when it has "expanded text" or "HTML" at least in part, and changes wikitext when it has a row of Editing at least in part, whether by a run, its documentation or its source. It may stand in both. One that stands in neither is told below the tables. Each row of `overview.tsv` is of one of them or of both.

- The first table has the order of the official tests, below. No such tests are of reading and changing, so the second goes by the mean of the shares of its own groups but "Where the data comes from", behind Parsoid.
- Who stands in a table goes by `tier_of`, by the words of the groups and without a name in it: who makes a page needs "some" of Templates, and "most" of Output or of "Basic markup in HTML"; who reads or changes wikitext needs "most" of Editing. MediaWiki's two always have one. The bar was chosen with the results in view, and holds for mediawiki4s too. Who stands in neither has a row under "Narrower parsers", with its `purpose`, a sentence for the reader that decides nothing, and its shares of the groups that decide, by the rows of the table that each decides of. The table of a group's features has all that are asked of it, whatever their tier.

A cell comes from a run where there is one, then from what the parser's documentation says that it does or its source shows, else it is "unknown". What a parser does not do is "no", with its evidence, and counts as nothing, for all alike:

- A run is of the row's names and probes together: "yes" when all are right, "no" when none is, not even in part, else "partly" with how many are right in every case, and how many in some. A name that was not measured, or has nothing right but empty answers, does not count and is told as "not measured". Without a probe a parser has to have results for half of the row's names, or one name would speak for forty.
- The controls are left out here (`without_controls` in `expansion.py`): that a parser does something else with a call that is written wrongly does not take the name from it. The tables by name count them.
- The cases of `#invoke` are divided into rows by `groups.tsv`, so the name itself is left out.
- What is said (`says` in a `parser.json` and in `parsers/said.json`: `yes`, `partly` or `no`) needs the address where it stands: a file at a commit, or a page's revision. What its authors plan, leave out of a list or call not their aim is no evidence: then the source is read. An address in the source of a program makes it "by its source", since nobody but us says it then. A `note` tells where a "yes" is less than it looks; `remarks` are of rows that were run too, for one lack that stands behind many cells. Both stand below the table, with who alone was run for a feature. A row without an entry stays "unknown".
- Above the rows stand the groups, one word a cell (`in_short`), by the mean of its rows' shares (`share_of`). What is right in part counts by its count: a name gives the share of its cases that are right (`counts` of a cell), and a row that is said to be "partly" the share of its official tests, or of its functions and variables, that the parser shows (`count`, below). A half (`HALF`) is left only where nobody counted, as for tags. What is unknown counts nothing, or a parser would gain by it. The words are pictures, `docs/parser-features/{word}.svg`, which `make.py` writes (`pictures`), since GitHub takes no colours in a table.
- A table with few features and many parsers has a row for each parser (`by_parser` in `common.py`), with the features as columns: the first tables and those of their groups, the official tests, the sums in percent, the trees by the sort of the text and the sums of the programs' probes. The page calls a row of `overview.tsv` a feature. A table of many names, pages or libraries has a row for each of these and a column for each parser (`table`). That goes by the kind of the table, so none turns when a parser more comes in. What is told of a feature itself, as its number of cases, stands above the parsers.
- The features of a group stand by how widely the parsers but MediaWiki's support them (`by_support`). The parsers stand by their official tests, below.
- A row or group of which one parser alone was run says so by itself (`alone`). The last cell of a line of `overview.tsv` is for what else is to be known of the row; it stands beside the names and probes that the row holds.
- Every name of `names.json` has to be in a row, so a new one stops `make.py` until it is put into `overview.tsv`.

- A row with a `suite` (a whole suite, `lua`, or some of its tests, `parserfunctions/funcsParserTests/1-17`) has its share of those official tests, for every parser that was asked them, and the row's own cases do not count there. The parsers but MediaWiki's stand by the mean of their shares, the highest first; a suite that a parser cannot run gives 0. Each test of a suite is of exactly one row (`check_parts`).

**What a parser without expanded text shows** is counted by `words.py`. Such a parser is asked the probes alone, so `run.py {parser} --words all` asks it the pages of ParserFunctions' own tests and of the cases of functions and variables too, each for its page:

- It writes `results/words-official-{parser}-{version}.tsv` and `results/words-{parser}-{version}.tsv`, by the case and its state, as the other results are.
- A test is right when the page shows the words of the test's own HTML, and a case when it shows the words of MediaWiki's own page of the same text (`answers/words-1.47.jsonl`), so the mark of a list or a heading is no word, and one that stands in the text is. An empty page for an empty answer shows nothing, as for all parsers.
- The counts are used where `says` has "partly" or "yes". A "no" that is said stays.
- A "partly" or "yes" in `says` for a row with official tests, or with mostly functions and variables that parsers are asked cases of, is refused without its count, whatever the parser gives (`by_words` in `overview.py`), so a new one cannot count a half or a whole.
- What the counts change against a half for each is worked out at every run of `make.py` (`moved`), and the page names each change of three points or more.

### The official tests

Lua's, Scribunto's, Wikibase's and ParserFunctions' own tests, asked of every parser by the same pages. `official.py` makes the pages; the texts of the tests are downloaded into `~/.cache/mediawiki4s/suites` and never kept here.

- Each test is a page of its own. A module (`driver.lua`) runs the test and gives a token when its answer is right, else what differs, so a parser that writes an error differently does not pass by it. A test of ParserFunctions has its HTML in the suite; a parser is compared with the text that MediaWiki expands it to.
- MediaWiki 1.47 judges, in a container, twice. A test that it does not pass is left out for all, and needs its reason in `left-out.tsv`; `judged` refuses one without, and a reason for one that it passes.
- A parser is told what MediaWiki has: pages, items, limits and what the wiki tells of itself. It is told a file of the wiki as a page `Media:{name}`.
- A parser that says at the first test that it lacks `#invoke` is asked no more of that suite ("no Lua"). When our adapter fails, the suite is "unknown" and not counted against the parser.
- A file of tests that is neither in `suites.json` nor in `not-run.tsv` is refused (`check_all_told`), so a new version of a suite cannot bring one that nobody tells of. `OfficialAnswersSpec` runs this too.
- No name of a parser is in `official.py`.

A new version of a suite or a change in `official/` needs everything again, in this order:

```bash
python3 -I parser-features/official.py cases {cases.jsonl}
scripts/wikitext-truth.sh official {cases.jsonl} {answers.jsonl}
python3 -I parser-features/official.py judged {answers.jsonl}
python3 -I parser-features/official.py asked {asked.jsonl}
sbt "wikitextTools/run official {asked.jsonl} {ours.jsonl}"
python3 -I parser-features/official.py ours {ours.jsonl}
python3 -I parser-features/run.py {parser} --official all     # each folder of parsers/
python3 -I parser-features/make.py
```

`official.py uncut {out.jsonl}` writes Lua's files with one cut taken back each, to see by MediaWiki that every cut is needed, and `counts` pages that tell how many tests each file has. A change of mediawiki4s that changes which tests they pass fails `OfficialAnswersSpec` until the lines with `asked`, `sbt` and `ours` are run, then `make.py`.

**The use of a wiki** is counted over its dumps, in the site's own layout, `{dumps}/{wiki}/{date}/`: `dumpstatus.json`, all files of the job `articlesdump`, `templatelinks` and `linktarget`. The English Wikipedia (7.3 million pages) took 36 minutes and 3.4 GB of memory
on 12 threads, beside other work, the 29 others from 8 seconds to 13 minutes; the English Wiktionary took the most memory, 7.3 GB. A wiki's pages may come from another export of the same day instead: a fourth argument names the folder of its files (so was the Ukrainian Wikipedia counted, from the content export of 2026-12-01). Remove the wiki's older file: `make.py` refuses two counts of one wiki.

```bash
sbt "wikitextTools/run count {dumps}/{wiki}/{date} parser-features/siteinfo/{wiki}.json parser-features/use/{wiki}-{date}.tsv"
```

The wikis may be counted one at a time: the page tells which are still to come, and a name's largest share only grows.

A change of mediawiki4s that changes an answer fails `OurAnswersSpec` until `run answers` and `make.py` are run.

A wiki that does not answer stops `names.py`, and nothing is written.

A name of a group that `names.py` does not know goes to "Other", and the script tells it. A Wikimedia wiki may have a tag under a word of its own language: `קטע` is the Hebrew `section`, `abschnitt` the German one.
