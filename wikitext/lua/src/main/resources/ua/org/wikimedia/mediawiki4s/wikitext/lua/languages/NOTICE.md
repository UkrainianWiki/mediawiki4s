`languages.tsv` is what MediaWiki 1.47 knows of each language, and `names` what languages are called in English and in Ukrainian
(all others are in `mediawiki4s-wikitext-language-names`), with the extension
[cldr](https://github.com/wikimedia/mediawiki-extensions-cldr) (GNU General Public License, version 2 or later) at the
commit `a9b93c49539bc09537040a0338c99643cb82c4b2` of its branch `REL1_47`. The names of languages are for the most part those of
the Unicode Common Locale Data Repository, under the Unicode licence (`LICENSE`); others are MediaWiki's and those of
the extension's translators.

Written by `scripts/wikitext-truth.sh save-languages` alone.
