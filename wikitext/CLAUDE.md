# wikitext

A page's text read, expanded and rendered as MediaWiki 1.47 does it, without a wiki. `wikitext` is an unpublished aggregate of the modules here, which build on each other: `core`, `expand`, `lua` (with `language-names`), `wikidata`, and beside these two `html`, which takes formulas from `math`, on none of them; then `api`; `java` is `core` for programs in Java and Kotlin. `server` and `tools` are not published.

## What holds for all

- **MediaWiki 1.47 decides**, its classic parser and not Parsoid.
- **No wiki is asked.** What a page needs of one comes through ports that the caller fills (`PageSource`, `EntitySource`, `ServedWiki`). Only the `Live…` classes of `api`, and the server, use the network.
- **No page makes them fail**: expansion, rendering and the API's answers fail only by what the caller's ports throw. (The parser refuses some edits with an `IllegalArgumentException`.)
- **What is not supported is not left out in silence**: expansion and rendering leave it as it is written, with a `Problem`; the API refuses a parameter with `mediawiki4s-unsupported`. The exceptions are in the `DECISIONS.md` files. The parser has no problems: what it does not read is text.
- **A new decision or gap goes to the `DECISIONS.md` of its module**; that of `language-names` to lua's, that of `tools` to [parser-features/README.md](../parser-features/README.md).

## Recorded files

Their scripts alone write the answers and the tables. A new case, a made-up one, is added by hand, often to the very file that has the answers, and the script then writes its answer. An extension that the script's wiki does not load has to be loaded by a flag in each case of the file, as `"imagemap":true` or `"math":true`: without it a tag gives an empty answer and no error ([CONTRIBUTING.md](CONTRIBUTING.md#the-wikitext-parser) has the commands).

| Script | What it writes |
|---|---|
| `scripts/wikitext-truth.sh` | MediaWiki's answers in the test resources and in `parser-features/answers/`, but for those below; `rules.tsv` (expand), `languages.tsv` and the names of languages (lua, language-names), `numbers.tsv` and `grammar.tsv` (html) |
| `scripts/lua-truth.sh` | the answers of LuaSandbox |
| `scripts/php-dates.sh` | how PHP reads dates, and `zones.tsv` (expand) |
| `scripts/live-timelines.py` | uk.wikipedia's answers to timelines |
| `scripts/math-files.sh` | the tables of the extension Math (math) |
| `scripts/highlight-languages.sh` | `highlight/languages.tsv`, the languages of SyntaxHighlight (html) |
| `scripts/scribunto-files.sh`, `scripts/wikibase-files.sh` | the Lua files of Scribunto, TemplateStyles and Wikibase |

No script writes `named-characters.tsv` (core, MediaWiki's own table) and `maps/languages.txt` (html, held by `MapArgumentsSpec`).

## Tests

- The test suites of other projects are never put in the repository, since some hold pages that name accounts: `SuiteFiles` (core) downloads each once into the cache, at a pinned commit or version and checked by its SHA-256.
- A case of a suite that does not pass has a line with its reason in `suites/*.tsv` of the test resources, and a line that is no longer needed fails too.
- `OurAnswersSpec` and `OfficialAnswersSpec` (tools) fail when a change of a module changes what [docs/parser-features.md](../docs/parser-features.md) says, until the answers and the page are [made again](../parser-features/README.md#making-it-again).
