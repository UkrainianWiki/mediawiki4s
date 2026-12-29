# Decisions and known gaps of `mediawiki4s-wikitext-api`

What the module does where MediaWiki leaves a choice, where its answers are other than those of MediaWiki 1.47, and what it does not have. A new decision or gap
goes here. How it is checked against MediaWiki is in [CONTRIBUTING.md](../../CONTRIBUTING.md#the-wikitext-parser); each difference that a saved answer shows has a line
in `src/test/resources/api/differs.tsv`.

## Requests

- **The truth is the classic parser's HTML**, as Wikimedia's wikis answer. MediaWiki 1.47 by itself answers `action=parse` with Parsoid's; `parsoid` and `parser=parsoid` are refused.
- **What is known and not supported is refused** with the code `mediawiki4s-unsupported` (`Unsupported` has the list), not left out in silence, but for these, which are taken and
  change nothing:
  - `sectionpreview`: MediaWiki shows the footnotes of a section's preview in a box of their own and gives no error for a note that stands in another section. Here they are shown as in a page;
  - `variant`: no language with variants is supported;
  - `maxlag`, `maxage`, `smaxage`, `origin`, `crossorigin` and `servedby` are for the server that sends the answer;
  - `errorsuselocal`, `disablepp`, `disablelimitreport`, `showstrategykeys` and `usearticle` ask for what is so here in any case, or for a report that is refused.
- **Without `action`, or with one that is not here,** the answer is MediaWiki's `badvalue` with a sentence on what there is; without `format` it is JSON. MediaWiki shows HTML pages for both.
- **Of a parameter given twice the last counts**, as in PHP. Values are read by the facts of `mediawiki4s-apidocs`, those of 1.47 without extensions.
- **A text that is not UTF-8** is for the caller to refuse or to mend: the module gets strings. Characters that no text may have are replaced with the warning of MediaWiki.

## Texts

- **Errors and warnings are in English**, whatever `errorlang` says, and `errorformat=raw` is refused, since the keys of the messages are not kept with their values.
- **Texts of the interface are in the wiki's language**: `uselang` with another gives them all the same, with the warning `mediawiki4s-uselang`.
- **The link to the special page of categories** has the page's English name, which every wiki knows, not the wiki's own.

## What an answer tells

- **What was not rendered** is told by one warning for each kind of problem, code `mediawiki4s-notrendered`, with at most 10 places. `ApiAnswer.problems` has them all.
- **Tracking categories** (pages with missing files, with errors in a script) are not told, neither in `categories` nor in the box.
- **`parsewarnings` and `parsewarningshtml`** are always empty: MediaWiki's advice to an editor, as on a parameter given twice, is not made.
- **`links` and `templates`** stand by their namespaces and titles. MediaWiki's order within a namespace goes by what its cache knows. A page of which the source does not know whether it is
  there counts as there.
- **`langlinks`** stand in the order of the page with `effectivelanglinks` too, which MediaWiki has deprecated.
- **`ttl`** of `expandtemplates` is 60 for a text that tells the time, where MediaWiki takes the shortest life of the words used; `volatile` is always false.
- **`modules`** are found by what stands in the HTML: footnotes, thumbnails, galleries. `headitems`, `indicators` and the variables of scripts are empty but for what a page always has.
- **A report of limits, MediaWiki's comment on its cache and `servedby`** are not there.
- **Whether a category is hidden** is known from the text of its page, which is asked of the source and expanded: a request with `categories` or `categorieshtml` reads one more page for each.
- **With `categorieshtml` or `subtitle`** MediaWiki leaves the contents box to its skin and puts a mark in its place. Here the box is in the text.

## Texts to be saved (`pst`)

- **A signature (`~~~`) is refused**: nobody is logged in who could sign.
- **A `[[Media:…]]` in a summary** is left as written.

## Bounds

- **Redirects** are followed as far as they go, and once around when they lead to one another, as MediaWiki does. One to another wiki is not followed.
- **Any text is answered in a time that grows with its length** (`HardRequestsSpec`): a summary is searched for its links and comments once.
