# Adapters to other parsers

Each folder makes one parser answer our cases: an adapter, a `Dockerfile`, a lock file and `parser.json`. `run.py` builds the image, asks all cases and writes `../results/{parser}-{version}.tsv`.

```bash
python3 -I parser-features/run.py {parser}                    # all cases, and the result
python3 -I parser-features/run.py {parser} --cases modules    # one set, no result
python3 -I parser-features/run.py {parser} --only {id}        # one case, its answer beside MediaWiki's
python3 -I parser-features/run.py {parser} --trees all        # its trees, and their result
python3 -I parser-features/run.py {parser} --judge saved      # nobody is asked: the saved answers judged anew, and the result
python3 -I parser-features/run.py {parser} --variant {key}    # all cases with another setting; with --official all the official tests
```

## Rules

- An adapter tells the parser what its own interface takes: pages, names of namespaces, words of the wiki. It may translate names and forms. It never repairs an answer.
- An error is told (`failed`), never as an empty text. When the adapter's own code threw and not the parser's, `"by": "adapter"` stands beside it: an adapter looks whose the last code was. Such a case says nothing of the parser.
- What the parser was told, and what it could not be told, is in `parser.json` and comes out on the page.
- The parser runs in a container without network and without any folder of the computer, on a disk that it cannot write to but for `/tmp`, with 2 GB of memory and no privileges. Its version, those of its dependencies, of Maven's plugin and of the packages of the system that the adapter needs, and the base image are pinned. Not pinned are the packages that those of the system bring with them, such as those of `git`, `faketime` and `g++`, and what Maven's plugin itself needs. A distribution keeps no old packages: when a pinned one is gone, the build fails and the version is changed here.
- The clock stands where it stood for MediaWiki: 2026-01-02 03:04:05 UTC, by `libfaketime` or, where a parser has a setting for it, by that.

## `parser.json`

`name`, `version`, `about` and `url` tell which parser it is; `purpose` is a sentence of what it is and `language` what most of its own source is written in, whatever its package has, `changed` the day of the last change of its source when we looked, all for the reader, and decide nothing; `told` is what it was given and `notes` what a reader of its cells has to know, both shown on the page. `host`, for a parser with the addresses of Wikimedia's wikis built in, is the address that is read as our wiki's. `says` is what the parser does by its documentation or its source, for a row of the first tables (`../overview.tsv`) that nobody ran: the `row`, the `answer` (`yes`, `partly` or `no`) and the address (`url`) of a file at the commit of this version, or of a page's revision; `note` tells where that is less than it looks. A run overrules it. `makes`, `["tree"]`, is of a parser that makes trees and no pages: it is asked for trees only, and has a column in the table of trees and in the first tables, not in those of expansion. `["html"]` is of one that writes HTML and gives no expanded text: it is asked the probes only, each for its page, whose words are compared; it has no column in the tables of expansion and of official tests, and 0 in the order that these give. `["plain"]` is of one that gives neither, but a page as words without markup: it is asked the same probes, each for these words (`plain`), and "HTML" is what it cannot. `remarks` are notes (`note`) on rows (`rows`) that were run too, such as one lack that makes many cells a "no". `variants` are settings of the parser's own that are worth asking beside what it does as it comes, such as another engine for Lua: the `key` for `--variant`, what the page calls both (`usual`, `name`), what a reader has to know (`about`) and the variables of the container that make it (`environment`). Its results, `{parser}-{version}+{key}.tsv` and the same of the official tests, fill no cell: `../variants.py` puts them beside the others.

A rule for all, not of one parser: who lacks `#invoke` lacks `mw.wikibase` too.

## The protocol

A line of JSON each way. To the adapter, first the wiki:

```json
{"site": {"query": {"general": {}, "namespaces": {}, "magicwords": []}, "time": "20260102030405", "zone": "Europe/Kyiv"}, "entities": []}
```

`site` is the first line of our saved answers: MediaWiki's `meta=siteinfo`, its messages, the time. A page of a case in the namespace MediaWiki is a message that the wiki changed or made, and goes before that of `site`. `entities` are the items and properties of Wikidata, as Wikibase writes them. For [the official tests](../README.md#the-official-tests) `site` has `limits` too: `expensive`, how many expensive functions a page may call, and `entities`, how many items a module may read; an adapter may pass them on where its parser has a place for them. The adapter answers when it is ready for cases:

```json
{"ready": "{version}"}
```

Then a case at a time, and its answer before the next:

```json
{"id": "names/call-uc-1", "title": "A page", "text": "{{uc:b}}", "pages": {"Шаблон:A": "its text"}, "want": "text"}
{"id": "names/call-uc-1", "text": "B"}
{"id": "names/call-uc-1", "failed": "{kind of error}"}
{"id": "names/call-uc-1", "failed": "{kind of error}", "by": "adapter"}
{"id": "probe/html-1", "title": "A page", "text": "'''b'''", "pages": {}, "want": "html"}
{"id": "probe/html-1", "html": "<p><b>b</b></p>"}
{"id": "probe/html-1", "cannot": "html"}
{"id": "tree/calls-1", "title": "Sample", "text": "{{Card|a}}", "pages": {}, "want": "tree"}
{"id": "tree/calls-1", "tree": [{"kind": "template", "at": [0, 10], "name": "Card", "args": [{"name": "1", "value": "a", "place": true}]}], "back": true, "lacks": ["file"]}
```

- `pages` have a file of the wiki as an empty page `Media:{name}`, which only the official tests have.
- `statistics`, of some cases, are the numbers of the wiki, under the names of MediaWiki's API: `pages`, `articles`, `edits`, `images`, `users`, `activeusers` and `admins`. Without them nothing is known of the numbers. An adapter passes them on where its parser has a place for them.
- `want` is `text`, the page with its templates expanded, as `action=expandtemplates` gives it, `html`, its HTML, `plain`, its words without markup, or `tree`, [its elements](#a-tree). What a program does with a parser, such as changing a call, is asked by [programs of their own](../programs/README.md).
- `cannot` is the answer of a parser that makes no HTML at all, by its own word, which `says` in its `parser.json` has with the address. Expanded text has no such answer: a parser that gives none has `"makes": ["html"]` or `["plain"]` in its `parser.json`, and is asked only the probes, each for its page or the words of it.
- `lacks` beside an answer: the names (as in `names.json`) that the parser itself says it lacks. Nothing else is read from it; an adapter may add more, such as `told`, the parser's own errors, for whoever reads the answers.
- A line that is no JSON object is the parser's own talk and is left out. An object without the key that is waited for (`ready`, then `id`) ends the run: nothing is said of the parser.

A case that is not answered in 10 seconds, or at which the process dies, is asked once more in a new process, alone. The others go on in a new process. A container that does not run (`docker run` ends with 125, 126 or 127) ends the run: nothing is said of the parser.

## A tree

A list of what the parser found in the page, in any order, with what stands inside of another element too. `at` is where an element stands in the text, from and until, in characters of Unicode: an adapter to a parser that counts units of UTF-16 counts anew. What stands in a field is as it is written; `trees.py` takes comments and blanks away (those around a comment too) and reads the titles, for all parsers alike.

| `kind` | Fields beside `at` |
| --- | --- |
| `template` | `name`, `args`: each `name`, `value` and whether it goes by its `place`, whose number is then its name |
| `parameter` | `name`, `default` (null for none) |
| `tag` | a tag of an extension, `<nowiki>` too: `name`, `content` (null for one that closes itself). Tags of HTML may be there and do not count |
| `heading` | `level`, `title` |
| `comment`, `includeonly`, `noinclude`, `onlyinclude` | |
| `link`, `file`, `category`, `language` | `target`. `at` may be left out here and of a `heading` by a parser that tells no places, since they are not compared |

- `back` tells whether the parser, asked to write its tree as text, gives the page back unchanged; null when it cannot write.
- `lacks` has the kinds that the parser does not tell apart, such as `category` when a category is a link as any other. The row of such a kind is `cannot`, and these links are left out of the row of links. An element in another form than this, or with a place outside of the text, fails its case as the adapter's fault (`adapter`). An element that the parser should have and has not is simply not there: an adapter adds nothing of its own.
- The page is one that is viewed. `noinclude` and `onlyinclude` may come from a second reading of it, as another page gets it, where the parser has one.

The cases are `../cases/trees.jsonl`, and MediaWiki's answers `../answers/trees-1.47.jsonl`; `trees.py` compares them.

## States

| State | |
| --- | --- |
| `same` | every character is MediaWiki's. The digits in the id of a Lua error do not count, and where MediaWiki leaves its mark for a tag made by `#tag`, any one tag of that name does. In a control the call may be left as it was written or as the link to a template that is not there, and the entries that a module writes by `pairs()` may stand in any order (`is_right` in `run.py`). HTML is the same when it shows the same words as MediaWiki's and has the elements that the probe names, with the same words in them (`shows` in `overview.py`) |
| `other` | something else |
| `cannot` | the parser makes no HTML, or does not tell the kind of an element apart |
| `failed` | the parser threw an error, or its process died |
| `slow` | no answer in 10 seconds, twice |
| `adapter` | the adapter threw an error, not the parser. The case is left out of all counts, and a probe is "unknown" |

The first line of a result has two hashes: of the wikis (their siteinfo, messages, clocks and items) and of the adapter's files with the version and `host`. `make.py` refuses a result when one of them, or a case, is another now; a change of what `parser.json` tells the reader needs no new run. A change of the rules in `run.py` itself is not noticed: after one, run each parser again, or judge its saved answers anew (`--judge saved`), which asks nobody. The saved answers begin with the same line as the result. Those of another adapter or wiki, without that line, to other questions or of another run than the result are refused, by `--ask new` too: then the parser has to be asked anew.

`run.py {parser} --official all` asks the official tests in the same way, with the states `passed`, `failed`, `slow`, `no Lua` and `unknown`; the name of one suite in the place of `all` runs that one and writes no result.
