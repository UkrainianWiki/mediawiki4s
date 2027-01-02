# Decisions and known gaps of `mediawiki4s-wikitext-api`

What the module does where MediaWiki leaves a choice, where its answers are other than those of MediaWiki 1.47, and what it does not have. A new decision or gap
goes here. How it is checked against MediaWiki is in [CONTRIBUTING.md](../CONTRIBUTING.md#the-wikitext-parser); each difference that a saved answer shows has a line
in `src/test/resources/api/differs.tsv`.

## Requests

- **The truth is the classic parser's HTML**, as Wikimedia's wikis answer. MediaWiki 1.47 by itself answers `action=parse` with Parsoid's; `parsoid` and `parser=parsoid` are refused.
- **What is known and not supported is refused** with the code `mediawiki4s-unsupported` (`Unsupported` has the list), not left out in silence, but for these, which are taken and
  change nothing:
  - `sectionpreview`: MediaWiki shows the footnotes of a section's preview in a box of their own and gives no error for a note that stands in another section. Here they are shown as in a page;
  - `preview`: in MediaWiki it changes who saved the page (`{{REVISIONUSER}}`): there it is the reader, here whoever saved the revision, or not known for a text that is not saved;
  - `variant`: no language with variants is supported;
  - `maxlag`, `maxage`, `smaxage`, `origin`, `crossorigin` and `servedby` are for the server that sends the answer;
  - `utf8` and `ascii`: the answer is a tree of JSON, and whoever writes it chooses the characters;
  - `errorsuselocal`, `disablepp`, `disablelimitreport`, `showstrategykeys` and `usearticle` ask for what is so here in any case, or for a report that is refused.
- **Without `action`, or with one that is not here,** the answer is MediaWiki's `badvalue` with a sentence on what there is; without `format` it is JSON. MediaWiki shows HTML pages for both.
- **Of a parameter given twice the last counts**, as in PHP. Values are read by the facts of `mediawiki4s-apidocs`, those of 1.47 without extensions.
- **A text that is not UTF-8** is for the caller to refuse or to mend: the module gets strings. Characters that no text may have are replaced with the warning of MediaWiki.

- **Only wikitext is rendered.** Another page is refused (`contentmodel`), by the model that the wiki tells of a saved page, or by the title of a text without `contentmodel`: styles, scripts
  and JSON in `MediaWiki:` and under user pages, modules but their documentation (`scribunto-doc-page-name`), style sheets under templates. MediaWiki shows such pages as code.

## Texts

- **Errors and warnings are in English**, whatever `errorlang` says, and `errorformat=raw` is refused, since the keys of the messages are not kept with their values.
- **Texts of the interface are in the wiki's language**: `uselang` with another gives them all the same, with the warning `mediawiki4s-uselang`.

## What an answer tells

- **What was not rendered** is told by one warning for each kind of problem, code `mediawiki4s-notrendered`, with at most 10 places. `ApiAnswer.problems` has them all.
- **Tracking categories** (pages with missing files, with errors in a script or in a formula) are not told, neither in `categories` nor in the box.
- **`parsewarnings` and `parsewarningshtml`** are always empty: MediaWiki's advice to an editor, as on a parameter given twice, is not made.
- **`links` and `templates`** stand by their namespaces and titles. MediaWiki's order within a namespace goes by what its cache knows. A page of which the source does not know whether it is
  there counts as there.
- **`langlinks`** stand in the order of the page with `effectivelanglinks` too, which MediaWiki has deprecated.
- **`indicators` with `formatversion=1`**: a name that is a whole number of 16 to 19 digits is a text here, where MediaWiki writes the number, which most readers of JSON round.
- **`ttl`** of `expandtemplates` is 60 for a text that tells the time, where MediaWiki takes the shortest life of the words used; `volatile` is always false.
- **`modules`** are found by what stands in the HTML: footnotes, thumbnails, galleries. Those of formulas are known from their tags, since a formula in its source or with an error needs them too and does not show which. MediaWiki names modules in the order in which the page needs them first, here they stand in a fixed one; a wiki loads them all the same. Left out are `ext.scribunto.errors` for the errors of modules, the style `mediawiki.action.view.redirectPage` of a redirect, those of footnotes where a `<ref>` gives nothing but an error, and those of image maps (read in the code of the extension, not compared). `headitems` and the variables of scripts are empty but for what a page always has.
- **A report of limits, MediaWiki's comment on its cache and `servedby`** are not there.
- **Whether a category is hidden** is known from the text of its page, which is asked of the source and expanded: a request with `categories` or `categorieshtml` reads one more page for each.
- **With `categorieshtml` or `subtitle`** MediaWiki leaves the contents box to its skin and puts a mark in its place. Here the box is in the text.

- **A redirect to another redirect** is linked without `redirect=no`, and the style `mediawiki.action.view.redirectPage` is not told. With `redirects`, one to a special page gives `missingtitle`, where
  MediaWiki has `pagecannotexist`.

## Texts to be saved (`pst`)

- **A signature (`~~~`) is refused**: nobody is logged in who could sign.
- **A `[[Media:…]]` in a summary** is left as written.

## Bounds

- **Redirects** are followed as far as they go, and once around when they lead to one another, as MediaWiki does. One to another wiki is not followed.
- **Any text is answered in a time that grows with its length** (`HardRequestsSpec`): a summary is searched for its links and comments once.

## A live wiki as the source (`LiveWiki`)

- **The renderer asks for templates one by one**, so a wiki is told before what a text calls (`ServedWiki.expect`). `LiveWiki` then asks for all templates that the wiki knows the page to have, and for the calls that are not among them with their own. What a new parameter of a template brings in is still asked for by itself.
- **The links of a page are asked for together**: when more than 100 of them are not known (1,000 with a login that may ask for more), the wiki is asked for all that the saved page has, 500 at a time (or 5,000), and then by name for those left. Whether a page is there whose text is known is not asked.
- **Templates, links and files are kept for 5 minutes**, also that one is missing. A page that a request names is asked for anew each time, and its text then serves the modules that read it. When it is edited while two requests render it, a module of the one may read the text of the other.
- **`{{filepath:}}` in a template asks for one file at a time.** The files that the page's own text names are asked for in one question; those that a template or an argument names are known only when it is
  expanded, and nothing limits them, as in MediaWiki, which has the files in its own database: a made-up page with 10,000 calls of such a template asks 10,000 questions (2026-12-30), each a request to the wiki. A file that
  was asked for is not asked for again. To gather them the page would have to be expanded twice.
- **The settings are those of most Wikipedias** (`ReferenceRules.ofWikimedia`, `StyleRules.Wikimedia`): a wiki does not tell its own. The 19 wikis of Wikimedia that write numbers, dates and footnotes with the digits 0 to 9, not with those of their language, are known by their ids (`ExpansionSite.ownDigitsOn`), and so are the three that put other things between two scans ([`ScanJoins.on`](../expand/DECISIONS.md#scans-of-a-work)).
- **Not known**: in which languages a drawing has texts, and a template whose text the reader may not see. The last is told as a problem.
- **A message that a page names** beyond `WikitextApi.MessageKeys`, which come with the site, is asked for when it is needed, those of one question 50 to a request, and kept for 5 minutes, also that it is missing. A usual one that the wiki did not say was missing is asked for again. No request is sent for a key longer than a page's name may be, which no message has, nor for `*`, by which the API means all messages: that one is told as not known. So is one for which the wiki answers with an error.
- **Pictures of timelines are looked for at `upload.wikimedia.org`** (`LiveTimelines`), only for a wiki whose files lie there and only when `LiveWiki` is given a backend for it: `HEAD` for the picture, and the file of its links only where the text has a `[` or the word `link`. Three requests at a time for all pages together, which take turns, 5 s for one answer and 10 s for all timelines of a page, 5 MB for a file. Of a page only the first 500 are looked for; the page with the most writes 40 itself in the German Wikipedia and 10 in the Ukrainian one (dumps of 2026-12-01). What is not answered by then, or was not asked for, is the problem `TimelineNotSeen`. After an error, a 429 or a 5xx, or an answer that does not come in time, nothing is asked for 10 s, by any page; another refusal is known for 5 minutes. A picture is asked for once, since another text has another name; that there is none is known for 5 minutes, as the wiki may draw it.
- **When a page was saved and by whom comes with its text**, so `{{REVISIONUSER:}}` of a page asks for its text too. It is kept as the text is.
- **Protections are asked for page by page, when a page needs them**, and kept for 5 minutes. They come with what the page is, so whether it is there is not asked again. Of a page that is not there the protection
  from being made is asked for by itself.
- **How many pages a category has** (`{{PAGESINCATEGORY:}}`) is asked for when a page needs it (`CategoryInfo.byNames`) and kept for 5 minutes. A category without a page of its own has its number too; one that the wiki does not know has 0. Categories are asked for one at a time as the page is expanded, as protections are. Counts that are wrong in the wiki are raised as MediaWiki does it (`Category::initialize`), since the API tells them as they are.
- **What the wiki counts is asked for when a page first needs it**, and used again for an hour, for all pages: on a big wiki it is another with each edit, and a page is rarely made anew for that.
- **Which links lead to pages of disambiguation** comes with what the pages are, by `inprop=linkclasses`: the wiki has followed redirects then, and no request more is sent. A wiki that does not tell the classes (MediaWiki 1.35) leaves it unknown.
- **How far scans are proofread** comes by the same answer (`inprop=linkclasses`), without a request more.
- **The scans of a work** are asked for with `list=proofreadpagesinindex`, work by work, and kept like the other answers, up to 100,000 scans together. Without the module, and for a work whose list the API cuts, they are not known, and `<pages>` stays as it is written. The texts of the scans come in one question, 50 to a request.
- **The templates of scans** are asked for together once the texts of the scans are there, by the scans that call one which is not kept (`generator=templates`, 50 scans to a request); what is still not there then is asked for by name, with its own templates. So they come together also when the page itself calls nothing, when its own templates are kept, as in the second chapter of a book, and for a text that is not saved. 200 scans with 69 templates took 78, 75 and 85 requests and take 11, 9 and 17 (`ScansOfLiveWikiSpec`), without those for the page's messages and items. A module that scans call without any template comes by itself.
- **The header of a work** asks for its index page, the wiki's header and its page of settings in the same question as the scans, and for their templates with those of the scans: one request more for a page of 200 scans (`ScansOfLiveWikiSpec`). Gap: each work is asked for when its tag is read, so a page with tags of many works takes some requests for each.
- **The language of scans** comes with what the pages are (`prop=info`), which the links to them need too. Of a file the first 50 scans are asked, since all have the language of its index page, or the first that are there when none of these is: one request more for a longer chapter of a saved page. Gap: when none of the scans that a tag names is there, `lang` is the wiki's, where MediaWiki has that of the index page for a missing scan too; our query tells nothing of a page that is not there.
- **The templates of a page with `<pages>`** (`prop=templates`) have the index page, as in MediaWiki. They have the style sheet of the work too when it is not there, which MediaWiki leaves out.
- **What ProofreadPage adds outside the text** is not there: its styles (`ext.proofreadpage.article`), the bar of how far the scans are, and the link to the index.
- **Known gap of the tests:** `LiveTimelinesSpec`, "be asked by two pages in turns", waits for the second page with ScalaTest's usual 150 ms (`eventually`), so it can fail on a busy computer.

## The items of Wikidata (`LiveEntities`)

- **All that a saved page takes is asked for before it is rendered.** The wiki tells which items the page used when it last rendered it, and what of each (`prop=wbentityusage`). Those of which statements were read come whole, 10 a request, the rest with their names and their page here, 50 a request (500 for an account that may). With them comes whether the properties exist whose statements the page reads.
- **What the usage lacks is asked for when it is needed**, item by item: for a text that was changed, a page that is not saved, and what the wiki leaves out. The page is whole all the same, only slower.
- **A property is read whole** for its type, or for the address to which its identifiers lead, and modules do that one after another. When the first is needed, up to nine others whose statements the page takes are asked for with it, identifiers with identifiers.
- **A property by its label** (`{{#property:occupation}}`) is looked for in Wikidata's search, in the wiki's language alone, and taken only when the text is its very label. When the search gives as many hits as fit and none is it, the call stays as it is written, with a problem. The search may not know a label of the last minutes.
- **One bad item does not spoil the others:** for an item merged into a merged one Wikidata refuses the whole request (`unresolved-redirect`). Then each half is asked for by itself, and so on: one bad item among 50 costs some 12 requests, and it alone is a problem of the page.
- **When Wikidata does not answer the page is still made**, with the problem `ItemNotKnown` where something is missing. It is asked one question at a time, and nothing for 10 s after one without an answer, so neither the other items of the page nor the pages made beside it wait for it again. An item that another page needs in that time is a problem there too.
- **Whole items are kept for 5 minutes, 64 MB of them at most**, the oldest going first; names are counted as pages are. A page that takes more from Wikidata has all of it, until newer items need the room. So a change of an item shows up to 5 minutes later.
- **Properties are kept for a day**: their names, all of them, and which has a label. They are few and change little, and more than half of the requests for entities were for them alone ([measured](../../docs/research/2026-12-29-wikitext-wikidata.md)). It costs that a changed label, type or address of a property shows up to a day later; a restart forgets all. That there is no such property or label is known for 5 minutes only, as somebody may just have made it.
- **Whole properties have 64 MB of their own**, so that big items do not push them out. A common one has some 90,000 letters of JSON, 180 KB of memory at most, so at least some 350 of them fit. They are kept whole, though the page itself reads only the type and the address for identifiers: a module may ask for all of one (`mw.wikibase.getEntity('P31')`).
- **A wiki that does not show Wikidata's items** is known by its list of extensions (`WikibaseClient`): its modules find no `mw.wikibase` (`LiveWiki.scripting`). Without that extension the wiki does not know `prop=wbentityusage`, and nothing is asked of Wikidata.
- **More than 50 languages or wikis of one item** are asked for by naming none, which gives all.
- **`maxlag` should be off** in the `WikiConfig` of Wikidata: there it also tells how far the query service is behind.
