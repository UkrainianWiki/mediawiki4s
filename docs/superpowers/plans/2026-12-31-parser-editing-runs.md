# Trees, tables, lists and edits of the other parsers: runs in place of documentation

Aim, approved by the owner on 2026-12-31: in the first tables of [docs/parser-features.md](../../parser-features.md) the cells for the tree, the cells of tables and the editing of template calls come from the parsers' documentation or source ("says yes"), and only mediawiki4s was run for editing. Each parser that has something to call is run instead, by the same small pages for all.

## The rows

| Row | What a program gives | Right is |
| --- | --- | --- |
| tree | the elements of the page, one in another | what the probe asks for (calls, parameters, tags, comments, links, headings, bold, tables): each with its name, and the one that it stands in |
| rows and cells of tables | the tables, each as rows of cells | the rows and the words of the cells in MediaWiki's HTML |
| items of lists (new) | the items of the page | the kind, the level and the words of each `<li>`, `<dt>`, `<dd>` in MediaWiki's HTML |
| read a value of a template call (new) | the value of one parameter of one call | the value that the template gets, or that there is none |
| change, add, remove a value of a template call | the text of the page after it | the wanted text; blanks beside names, values and marks do not count here |
| the rest stays as it was when a call is changed | the same | the wanted text to the byte |

Plain text stays as it is, by documentation: nobody can be the judge of it.

## How

1. **Probes first.** `cases/runs.jsonl` has 8 to 15 made-up pages for each row, with the right answers written by hand, and `answers/runs-1.47.jsonl` what MediaWiki says of the same pages: its HTML for tables and lists, its preprocessor's tree for calls, parameters, tags and comments. `make.py` refuses a probe whose answer is not MediaWiki's. They are committed before any parser is run, mediawiki4s included. One that is changed later has its reason in the commit.
2. **Programs apart from the adapters.** `programs/{parser}/` has a program and a Dockerfile that begins with the image of the parser's adapter, so no saved result becomes stale. A program uses the parser's public interface as its documentation shows it, by the shortest way that a user would take. It does not make up for what the parser lacks: where there is nothing to call it answers `cannot`, and the cell stays with the documentation or the source.
3. **mediawiki4s is run by the same probes**, by `wikitextTools`, and judged by the same code. Its lists are those of `Document.lists`, which came with #242 while this was in review.
4. **Judging** is in `runs.py`, for all alike; `run.py {parser} --runs all` asks a parser and writes `results/runs-{parser}-{version}.tsv`. The parsers run as before: in a container, without network, with nothing to write to.
5. **The page.** The probes `edit-…`, which only mediawiki4s was asked, go away, with the sentences that say so. A run takes the place of "says" in a cell.
6. **Wrong answers are read by hand**, at least ten of each parser where there are as many, to tell a fault of the parser from one of our program or probe.

A parser whose whole interface is one text in and one HTML out (wikitext2html, wikitexthtml) has nothing to call: its cells stay as they are.
