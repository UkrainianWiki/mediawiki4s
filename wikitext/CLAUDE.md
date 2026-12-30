# wikitext

`wikitext` (`wikitext/`, an unpublished aggregate of seven published modules and `wikitextTools`): a page's text read and expanded as MediaWiki does it, without a wiki.

`mediawiki4s-wikitext`: where it reads otherwise than MediaWiki, and what its edits refuse or miss, is in [wikitext/core/DECISIONS.md](core/DECISIONS.md); a new decision or gap goes there. The same for `mediawiki4s-wikitext-expand` and [wikitext/expand/DECISIONS.md](expand/DECISIONS.md), for `mediawiki4s-wikitext-lua` and [wikitext/lua/DECISIONS.md](lua/DECISIONS.md), for `mediawiki4s-wikitext-html` and [wikitext/html/DECISIONS.md](html/DECISIONS.md), and for `mediawiki4s-wikitext-api` and [wikitext/api/DECISIONS.md](api/DECISIONS.md).

## Tests

- The wikitext parser: `SavedTreesSpec` compares it with trees of MediaWiki 1.47's preprocessor, about 3,900 of pages as they are viewed and 1,000 as they are transcluded, saved in `wikitext/core/src/test/resources/trees/`, which only `scripts/wikitext-truth.sh` writes (`save`, `save-transcluded`). `ParserTestsSpec` (of `wikitextHtml`) runs MediaWiki's own tests of its parser, `TokenSuiteSpec` and `SwebleSuiteSpec` run the test suites of mwparserfromhell (580 cases) and Sweble (244), which `SuiteFiles` downloads once, each at a pinned commit and checked by its SHA-256, into `$XDG_CACHE_HOME/mediawiki4s/suites` (else `~/.cache/…`) and never into the repository, since they hold pages that name accounts. A case that does not pass whole has its line in `suites/mwparserfromhell.tsv` or `suites/sweble.tsv` of the test resources: an `exception` with what MediaWiki does, or the `stage` that reads what it has; a line no longer needed fails as well ([CONTRIBUTING.md](CONTRIBUTING.md#the-wikitext-parser)).
