# Programs that use a parser

An [adapter](../parsers/README.md) asks a parser for a whole page. A program here does with it what one writes a program for: it changes, adds or removes a value of a template call, reads one, walks through the tree, takes the cells of tables and the items of lists. The answers fill the rows "tree", "read a value of a template call", "rows and cells of tables" and "items of lists" of Output and those of Editing in [the first tables](../../docs/parser-features.md).

A program stands apart from the adapter, so that a change here makes no answer of an adapter stale.

```bash
python3 -I parser-features/run.py {parser} --runs all      # asks every page, and writes results/runs-{parser}-{version}.tsv
python3 -I parser-features/run.py {parser} --runs tables   # one row, for a look: it writes no result
python3 -I parser-features/runs.py judge                   # asks MediaWiki whether the right answers are right
sbt "wikitextTools/run answers parser-features"            # the answers of mediawiki4s
```

## Rules

- **The parser's own public interface**, as its documentation shows it, and the shortest way that a user would take. Where there are two, the one that keeps more.
- **Nothing of ours stands in for what the parser lacks**, and nothing that its authors document is held back. A program may walk through a tree, choose the nodes of a kind and join texts; it does not read wikitext itself.
- **The same pages for all**, mediawiki4s too, judged by the same code (`is_right` in [runs.py](../runs.py)).
- **The pages and their right answers were made before any parser was run.** One that is changed or added later has its reason in the commit.
- The parsers run as the adapters do: in a container without a network, on a disk that they cannot write to.

## The pages

[cases/runs.jsonl](../cases/runs.jsonl) has them, a line each. MediaWiki's answers, in `answers/runs-1.47.jsonl`, tell whether the right ones are right; `make.py` refuses a page for which they do not.

| `row` | The program is told | Its answer | Right is |
| --- | --- | --- | --- |
| `tree` | `kinds`, those that count | `tree`: elements `{"kind", "name", "children"}`, one in another | the same elements of these kinds, in the same order and in the same one of them. A comment, bold text and a table have no name |
| `read` | `call`, `name` | `value`, null for none | the value without the blanks around it |
| `change` | `call`, and `set` or `remove` | `text`, the whole page | the page with the change, whatever blanks stand beside the marks inside of a call. Some have several right texts |
| `stays` | the same | the same | the same to the character |
| `tables` | | `tables`: rows of cells, each the text of one, without tables inside of it | the same rows and cells. A cell has the words that a reader sees, or is as the page writes it |
| `lists` | | `lists`: items `[kind, level, text]`, `ul`, `ol`, `dt` or `dd`, without lists inside of it | the same, compared as cells are |

`text` is the page and `pages` has the templates that it calls. Rows without cells and items without words are left out of all answers.

## The protocol

That of the [adapters](../parsers/README.md), with lines of JSON: the first line is empty of news, and the program answers `{"ready": version}`. Each line after it is a page, and the answer has its `id` and the key of its row. `{"cannot": row}` is a parser that has nothing to call for it: then its documentation or source tells the state. `failed` is an error of the parser, with `"by": "program"` one of ours, which counts for nothing.

A folder has the program and a `Dockerfile`, whose context is this folder and whose `PARSER` is the image of the adapter. `protocol.py` and `Protocol.java` are what the programs of a language share.
