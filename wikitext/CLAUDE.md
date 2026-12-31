# wikitext

A page's text read, expanded and rendered as MediaWiki 1.47 does it, without a wiki. `wikitext` is an unpublished aggregate of the modules here, which build on each other: `core`, `expand`, `lua` (with `language-names`), `wikidata`, and beside these two `html`; then `api`. `server` and `tools` are not published.

## What holds for all

- **MediaWiki 1.47 decides**, its classic parser and not Parsoid.
- **No wiki is asked.** What a page needs of one comes through ports that the caller fills (`PageSource`, `EntitySource`, `ServedWiki`). Only the `Live…` classes of `api`, and the server, use the network.
- **No page makes them fail**: expansion, rendering and the API's answers fail only by what the source throws. (The parser refuses some edits with an `IllegalArgumentException`.)
- **What is not supported is never left out in silence**: it stays as it is written, with a `Problem`; the API refuses a parameter with `mediawiki4s-unsupported`. The exceptions are in the `DECISIONS.md` files.
- **A new decision or gap goes to the `DECISIONS.md` of its module**; that of `language-names` to lua's.

## Recorded files

Their scripts alone write them. A new case, a made-up one, is added by hand, and its answer comes from the script ([CONTRIBUTING.md](CONTRIBUTING.md#the-wikitext-parser) has the commands).

| Script | What it writes |
|---|---|
| `scripts/wikitext-truth.sh` | MediaWiki's answers in the test resources, but for those below; `rules.tsv` (expand), `languages.tsv` and the names of languages (lua, language-names), `numbers.tsv` and `grammar.tsv` (html) |
| `scripts/lua-truth.sh` | the answers of LuaSandbox |
| `scripts/php-dates.sh` | how PHP reads dates, and `zones.tsv` (expand) |
| `scripts/live-timelines.py` | uk.wikipedia's answers to timelines |
| `scripts/scribunto-files.sh`, `scripts/wikibase-files.sh` | the Lua files of Scribunto, TemplateStyles and Wikibase |

## Tests

- The test suites of other projects are never put in the repository, since they hold pages that name accounts: `SuiteFiles` (core) downloads each once into the cache, at a pinned commit and checked by its SHA-256.
- A case of a suite that does not pass has a line with its reason in `suites/*.tsv` of the test resources, and a line that is no longer needed fails too.
- `OurAnswersSpec` (tools) fails when a change of a module changes what [docs/parser-features.md](../docs/parser-features.md) says.
