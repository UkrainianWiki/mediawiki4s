# Programs that use a parser

An [adapter](../parsers/README.md) asks a parser for a whole page. A program here does with it what one writes a program for: it changes, adds or removes a value of a template call, reads one, walks through the tree, takes the cells of tables, the items of lists, the links to the web, the tags of HTML, and the bold and italic texts. The answers fill the rows "tree", "read a value of a template call", "rows and cells of tables", "items of lists", "links to the web", "tags of HTML" and "bold and italic text" of Output and those of Editing in [the first tables](../../docs/parser-features.md).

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
- **What a public interface returns counts**, whether its documentation tells of it or not, and though it is an object of another library that the parser is built on: wikitexthtml gives a tree of wikitextparser, and is asked what that can do. What stays inside counts for nobody.
- **A tree is the one that the parser gives.** What it keeps as one text, as Sweble and MwParserFromScratch do with the inside of a `<ref>`, is not given to it again, here or by an adapter: which of these texts are wikitext would be our knowledge. A remark tells that a program can do it.
- **A place in the text is not an edit.** A program does not cut the page at the places that a parser tells and put a value in between: that would be an editor of ours. The parser itself has to write the page. One that writes the changed call and no page (ParseWiki) changes nothing in a page, and its note tells what it does.
- **Look before a "no".** Before a "no" or a wrong answer is put down to a parser, look for the way that its documentation or its public interface offers: a hook, a class to extend, a function that its own programs use. The ledger of the work names where you looked.
- **Tables, lists, links to the web, tags, bold and italic texts are those of the page with its templates put in**, by whoever can expand, in the parser's own way to be given pages. Who cannot is asked for the page as it is written, which is right too.
- **Two steps.** A parser that first makes a tree of calls and then, from the expanded text, one of the rest (XOWA, Sweble, mwlib) answers "tree" by the first where a page asks for nothing else than calls, parameters, tags and comments, and by the second else. Classic too: its preprocessor has the tree, and links are only a list beside its page, so that list is its answer where a page asks for links.
- **Cells, items, links, tags and texts are not read out of a page in HTML**, which would need a parser of HTML that is not the parser's: MediaWiki's classic parser, wikitext2html and rWikiText write tables and lists there, and it counts for none of them. Parsoid's HTML is the tree that its specification tells of.
- **The pages and their right answers were made before any parser was run**, but for `run-tree-13` to `run-tree-15`, which came after four parsers: all other trees have a template call, so a parser that expands first could show nothing. One that is changed or added later has its reason in the commit.
- **The pages of `weblinks`, `tags` and `emphasis` came on 2027-01-01**, after mediawiki4s had got functions for the three, whose authors knew MediaWiki's rules for them by then. So they go by use: nine of each twelve are the forms on the most pages, in 225 articles of nine wikis and 1,563 project pages, counted by patterns without a parser; the last three are rules that change what is found. They too were made before any parser was asked them; `run-emphasis-12` then got two more ways to write its text with its marks, which are right too and which two marks around one word allow.
- The parsers run as the adapters do: in a container without a network, on a disk that they cannot write to.

## The pages

[cases/runs.jsonl](../cases/runs.jsonl) has them, a line each. MediaWiki's answers, in `answers/runs-1.47.jsonl`, tell whether the right ones are right; `make.py` refuses a page for which they do not.

| `row` | The program is told | Its answer | Right is |
| --- | --- | --- | --- |
| `tree` | `kinds`, those that count | `tree`: elements `{"kind", "name", "children"}`, one in another | the same elements of these kinds, in the same order and in the same one of them. A comment, bold text and a table have no name |
| `read` | `call`, `name` | `value`, null for none | the value without the blanks around it |
| `change` | `call`, and `set` or `remove` | `text`, the whole page | the page with the change, whatever blanks stand beside the marks of a call, and however many outside of it. Some have several right texts |
| `stays` | the same | the same | the same to the character |
| `tables` | | `tables`: rows of cells, each the text of one, without tables inside of it | the same rows and cells. A cell has the words that a reader sees, or is as the page writes it |
| `lists` | | `lists`: items `[kind, level, text]`, `ul`, `ol`, `dt` or `dd`, without lists inside of it | the same, compared as cells are |
| `weblinks` | `labels` where they are asked | `weblinks`: `[address, label]`, null for no label | the same addresses in the order of the page, as MediaWiki links them or as the page writes them, and the same labels where they are asked, compared as cells are |
| `tags` | | `tags`: `[name, {attribute: value}]` for each tag that opens or stands alone | the same in the order of the page, in any case of letters. An end tag is none of them, nor is a mark like `'''`, and `<b>` and `<i>` are on no page |
| `emphasis` | | `emphasis`: `["bold" or "italic", text]` in the order in which they begin | the same, compared as cells are. One that is both gives two, in either order. Texts that cross are on no page: MediaWiki splits them, a tree has to, a list of places need not |

`text` is the page and `pages` has the templates that it calls. Rows without cells and items without words are left out of all answers.

## The protocol

That of the [adapters](../parsers/README.md), with lines of JSON: the first line has nothing for a program, which answers `{"ready": version}`. Each line after it is a page, and the answer has its `id` and the key of its row. `{"cannot": row}` is a parser that has nothing to call for it: then its documentation or source tells the state. `failed` is an error of the parser, with `"by": "program"` one of ours, which counts for nothing.

A folder has the program and a `Dockerfile`, whose context is this folder and whose `PARSER` is the image of the adapter. `protocol.py`, `Protocol.java`, `Protocol.php` and `wikitextparser_tree.py` are what the programs of a language share.
