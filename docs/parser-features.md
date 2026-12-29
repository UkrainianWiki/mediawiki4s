# What our wikitext modules support

Written by `parser-features/make.py`: change what it reads, not this page ([how](../parser-features/README.md)). Every figure is in [parser-features.json](parser-features.json).

Every tag, parser function, variable and behaviour switch that 33 of Wikimedia's wikis have, and whether `mediawiki4s-wikitext` and the modules on it give what MediaWiki gives, for made-up cases and for the pages that the tests of our modules have.

| State | Names | Meaning |
| --- | --- | --- |
| yes | 93 | every answer is MediaWiki's, to the character for the made-up cases ([how the others are compared](#the-pages-of-our-tests)) |
| partly n/m | 27 | n of m answers are |
| no | 54 | none is |
| no, says so | 47 | the judge lacks the name, so nothing was compared; we tell that we lack it |
| not measured | 8 | no judge and we tell nothing, or fewer than 3 cases |

[Other parsers](#other-parsers) are asked the same cases of functions, variables, Lua and Wikidata.

**Silent** is an answer that is not MediaWiki's while we tell no problem. All others that differ are told (`Problem`), so a caller knows of them.

What the page does not say is that a name is right in every case. A "yes" stands for its cases, at least 3, asked on a Ukrainian and partly on an English wiki. A case in which MediaWiki does not run the name and leaves its call in the text is a control: it counts only when we differ. The numbers of a wiki (`numberofedits`) were asked of an empty one.

Of a switch, "yes" means that it is taken out of the text, that the page looks the same, and that `Rendered.switches` tells of it. Some change nothing in the page itself (`noindex`, `hiddencat`, `nogallery`, `newsectionlink`): what the wiki does with them is left to the caller.

## How it was measured

- **The names** are those that 33 wikis told of themselves on 2026-12-29, with MediaWiki 1.48.0-wmf.9.
- **The judge** is MediaWiki 1.47.1 in a container without network, set up by [wikitext-truth.sh](../scripts/wikitext-truth.sh). It is older than the wikis' own, so a name may do something newer there.
- **MediaWiki has two parsers**, and each has its column. **Classic** is the judge: our modules make its HTML, and the API's `parse` gives it on Wikimedia's wikis unless asked otherwise. **Parsoid** is the default for pages since 1.47, and what [most readers of Wikimedia's wikis](https://www.mediawiki.org/wiki/Parsoid/Parser_Unification/Updates) get. Its page of each made-up case is compared with the classic one, in the same wiki. Ours is not compared with Parsoid's.
- **Its extensions:** CategoryTree, Cite, cldr 4.17.0, ImageMap, InputBox 0.3.0, JsonConfig 1.2.0, Math, ParserFunctions 1.6.1, Poem, Scribunto, SyntaxHighlight 2.0, TemplateData 0.2.0, TemplateStyles 1.0. They are those of MediaWiki's image but for three, each at a commit of its branch REL1_47: cldr `a9b93c495`, JsonConfig `b75e25042`, Scribunto `dd9f03d3c`. The image has an older Scribunto, and no cldr and no JsonConfig.
- **Of Wikidata** (`property`, `statements`, `wbreponame`, the library `mw.wikibase`) the judge is the same MediaWiki with [Wikibase](../scripts/wikibase-source.sh) of the branch REL1_47 and made-up items, asked for the pages of our tests alone. Ours have these names when a caller gives them a source of items (`mediawiki4s-wikitext-wikidata`).
- **Its settings** are MediaWiki's defaults for a Ukrainian wiki, and for footnotes those of Cite itself: a list may stand in columns, and no note gives only a part of another. Most Wikipedias have both the other way round. Six groups of notes (`lower-alpha` and its like) have labels of their own. Some of the saved pages have a list as Wikipedias show it; none of the made-up cases has.

### The pages of our tests

The tests of our modules have 5919 pages with MediaWiki's answers. One counts for a name when it and the templates that it calls use this name and no other: 3003 do. The 2916 others use several names or none. How many of these differ from MediaWiki's: 2, of which 1 silently ([listed](#silent-differences)).

A made-up case is right when every character of the answer is MediaWiki's. The saved pages are compared as our tests do it, where some things may differ:

- in an expanded text, what `#tag` makes, where MediaWiki leaves a mark: only that it is the same tag at the same place;
- such marks that a page shows as text, or has in a sort key: they are left out;
- the number in the id of a Lua error's notice;
- the tracking categories for errors of footnotes and styles, for missing files, for sizes of pictures with letters too many and for links of RFC, PMID and ISBN: we do not tell them.

## Where MediaWiki's two parsers differ

**same**: the same elements with the same attributes, and the same text. **same text** *n/m*: in n of m cases only the elements or attributes are others. **differs** *n/m*: in n of m cases the text is. Left out are spaces and what Parsoid writes for editors and scripts (`data-mw`, `typeof`, `about`, `rel`, its own ids, sections and `<meta>`), and an address counts by the page that it leads to. So "same" does not mean that a script for the one HTML works with the other. The cases are about names: the parsers differ more in [syntax](https://www.mediawiki.org/wiki/Parsoid/Parser_Unification/Known_Issues), which this page does not have yet.

| Name | Parsoid | Cases | Why |
| --- | --- | --- | --- |
| `categorytree` | same text 1/3 | `tag-categorytree-2` | An empty paragraph where the classic page has nothing. |
| `imagemap` | same text 3/3 | `tag-imagemap-1`, `tag-imagemap-2`, `tag-imagemap-3` | Another name of the map, `shape` written out, and an error in a `<span>`. |
| `indicator` | same text 1/3 | `tag-indicator-2` | An error has its language and direction with it. |
| `ref` | differs 1/4 | `both-tag-ref-2`, `both-tag-ref-1`, `both-tag-ref-3`, `both-tag-ref-4` | Other classes. The ways back from a note that is used twice are `↑ 1,0 1,1` in the classic page and `1 2` in Parsoid's. |
| `references` | same text 3/3 | `both-tag-references-1`, `both-tag-references-2`, `both-tag-references-3` | A `<div>` around the list, and other classes. |
| `defaultsort` | differs 1/3 | `both-call-defaultsort-2` | The second `DEFAULTSORT` of a page is an error in the classic parser alone ([T386731](https://phabricator.wikimedia.org/T386731)). |
| `revisionsize` | differs 3/5 | `call-revisionsize-1`, `call-revisionsize-2`, `call-revisionsize-3` | The page of a case is not saved: Parsoid then says 0, the classic parser the size of the text. Nothing is known of a saved page. |
| `server` | differs 1/5 | `call-server-3`, `call-server-2` | Parsoid makes the address a link also between letters and beside a bar. |
| `toc` | same text 1/3 | `both-switch-toc-3` | The place of the contents box ends a paragraph in the classic page alone. |

## Silent differences

| Name | State | Cases | Why |
| --- | --- | --- | --- |
| `basepagename` | partly 10/11, **silent** | `call-basepagename-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and we do as they do. |
| `basepagenamee` | partly 8/9, **silent** | `call-basepagenamee-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and we do as they do. |
| `fullpagename` | partly 15/16, **silent** | `call-fullpagename-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and we do as they do. |
| `fullpagenamee` | partly 10/11, **silent** | `call-fullpagenamee-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and we do as they do. |
| `invoke` | partly 832/850, **silent** | `table-of-commons-88`, `table-of-commons-89` | Two pages read a table of Commons with comments in its JSON, which Commons does not keep when a table is saved: no wiki can have such a page. |
| `pagename` | partly 22/23, **silent** | `call-pagename-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and we do as they do. |
| `pagenamee` | partly 11/12, **silent** | `call-pagenamee-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and we do as they do. |
| `rootpagename` | partly 7/8, **silent** | `call-rootpagename-2` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and we do as they do. |
| `rootpagenamee` | partly 8/9, **silent** | `call-rootpagenamee-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and we do as they do. |
| `subjectpagename` | partly 10/11, **silent** | `call-subjectpagename-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and we do as they do. |
| `subjectpagenamee` | partly 8/9, **silent** | `call-subjectpagenamee-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and we do as they do. |
| `subpagename` | partly 12/13, **silent** | `call-subpagename-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and we do as they do. |
| `subpagenamee` | partly 9/10, **silent** | `call-subpagenamee-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and we do as they do. |
| `talkpagename` | partly 10/11, **silent** | `call-talkpagename-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and we do as they do. |
| `talkpagenamee` | partly 8/9, **silent** | `call-talkpagenamee-8` | A title that begins with `ß`: the image of MediaWiki writes `Ss`, Wikimedia's wikis leave it by a setting of theirs, and we do as they do. |
| `mw.wikibase` | partly 542/545, **silent** | `plain wrong snak-6`, `rich wrong snak-6` | A statement whose own datatype is not that of its property: we believe the statement, Wikibase asks the property. |

Switches that stay in the text of a page, and we tell no problem. A wiki that has the extension takes them out. No case could be compared:

| Switch | Wikis | Why there is no judge |
| --- | --- | --- |
| `archivedtalk` | 33 | MediaWiki's image has its extension, DiscussionTools, but it was not loaded: it needs VisualEditor, Linter and tables of its own. |
| `disambiguation` | 33 | Of the extension Disambiguator, which MediaWiki's image lacks. |
| `expectedUnconnectedPage` | 33 | Of the extension WikibaseClient, which MediaWiki's image lacks. |
| `expectwithoutscans` | 7 | Of the extension ProofreadPage, which MediaWiki's image lacks. |
| `noglobal` | 33 | Of the extension GlobalUserPage, which MediaWiki's image lacks. |
| `nomediaviewercarousel` | 33 | MediaWiki's image has its extension, MultimediaViewer, but it was not loaded: it puts attributes on every picture of a page. |
| `notalk` | 33 | As `archivedtalk`. |

By language:

| Name | Languages |
| --- | --- |
| `nocontentconvert` | crh, sr, zh |
| `notitleconvert` | crh, sr, zh |

Pages of our tests that use several names or none:

| Page | Of | Why |
| --- | --- | --- |
| `mark-4` | modules | MediaWiki numbers the marks of a page with modules from 1, which only a page that cuts a mark shows. |

## Gaps

Every name that is not a "yes", and the libraries of Lua that we lack, the most used first: by the largest share of pages on any wiki.

How much the names are used is counted over whole dumps, of the run 20261201: every page of a wiki's content namespaces that is no redirect. Counted are 30 of 30 wikis.

A page uses a name when its own text has it, or the text of a template or module that it transcludes, which the wiki's table `templatelinks` tells. **A share can be too high**: a template may never reach the branch in which the name stands. **It can be too low**: a template or a module may put a name together. Of a module's text only the names count that it calls by a plain string (`callParserFunction`, `extensionTag`, `preprocess`), and the libraries of extensions (`mw.wikibase`); a switch in the text that it returns does not. Nor does a name inside a tag that holds no wikitext for us (`<gallery>`).

On a Wikisource the works, authors and other content pages are counted and not the scanned pages, nor the pages that list them (`Index:`); a work uses what the scans have that it shows.

What a page transcludes but the files of pages do not have adds nothing: templates that were deleted or never written, and modules that a page only looked for. The most such links are on enwiktionary 4,822,177, zhwiktionary 671,089, frwikisource 161,445, enwiki 161,204, kawiki 102,636.

Each share stands with its number of pages and its wiki, and it is the largest of any wiki of the project. Shares are never added up.

MediaWiki keeps for each page whether some of the names took effect there (the table `page_props`). Its number of pages beside ours, on ten wikis:

| Wiki | `notoc` | `defaultsort` | `noeditsection` | `disambiguation` | `displaytitle` |
| --- | --- | --- | --- | --- | --- |
| arwikisource | 2,135 → 1,213 | 941 → 32 | 89,632 → 89,632 | – | – |
| bnwikisource | 58 → 58 | 1,631 → 3,146 | 58 → 58 | 671 → 671 | – |
| crhwiki | 2 → 2 | 869 → 869 | 2 → 2 | 56 → 56 | 1 → 2 |
| enwikivoyage | 1,016 → 1,016 | 134 → 134 | 3 → 3 | 2,268 → 2,268 | 9 → 9 |
| hewikisource | 32,981 → 33,969 | 82 → 83 | 86,681 → 86,682 | 172 → 172 | 6,211 → 6,209 |
| jawiktionary | – | 227,912 → 228,338 | 747 → 747 | – | 55,796 → 351,195 |
| kawiki | 116 → 116 | 32,243 → 32,256 | 2 → 2 | 5,735 → 5,735 | 14,293 → 14,294 |
| plwiktionary | 37 → 37 | – | 5 → 5 | – | – |
| thwiki | 1,422 → 1,434 | 10,139 → 20,517 | 3 → 2 | 5,066 → 5,113 | 19,014 → 19,817 |
| ukwiktionary | 19 → 19 | 619 → 619 | 2 → 2 | – | 1 → 1 |

So for a switch the count is near the truth, and for a function in a template it may be several times too high (`displaytitle` on jawiktionary). Too low is arwikisource: one module there returns the switch and the key of 922 author pages.

### Lacking or not measured

| Name | Kind | Wikipedias | Wiktionaries | Wikisources | Wikivoyage | Used on | State | What we tell |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `indicator` | tag | 71% (21,356, crhwiki) | <0.1% (4, plwiktionary) | 66% (15,333, bnwikisource) | >99.9% (34,967, enwikivoyage) | 22 | no | `NoTag:indicator` |
| `pages` | tag | – | – | 95% (533,506, frwikisource) | – | 7 | no, says so | `NoTag:pages` |
| `shortdesc` | function or variable | 94% (6,861,566, enwiki) | – | – | – | 1 | no, says so | `NoFunction:shortdesc` |
| `isin` | function or variable | – | – | – | 93% (32,674, enwikivoyage) | 1 | no, says so | `NoFunction:isin` |
| `assessment` | function or variable | <0.1% (1, zhwiki) | – | – | 92% (32,333, enwikivoyage) | 2 | no, says so | `NoFunction:assessment` |
| `pagesincategory` | function or variable | 31% (452,287, ukwiki) | 0.3% (20,788, frwiktionary) | 11% (2,475, bnwikisource) | 92% (32,333, enwikivoyage) | 22 | no | `NoFunction:pagesincategory` |
| `protectionlevel` | function or variable | 0.6% (44,157, enwiki) | – | 90% (356,062, ukwikisource) | – | 11 | no | `NoFunction:protectionlevel` |
| `math` | tag | 88% (1,180,961, arwiki) | <0.1% (449, jawiktionary) | 39% (120,570, dewikisource) | 1.2% (428, enwikivoyage) | 30 | no | `NoTag:math` |
| `coordinates` | function or variable | 71% (21,148, crhwiki) | – | – | 87% (30,496, enwikivoyage) | 15 | no, says so | `NoFunction:coordinates` |
| `source` | tag | 85% (1,137,919, arwiki) | 0.2% (18,073, enwiktionary) | 0.1% (102, arwikisource) | – | 9 | no | `NoTag:source` |
| `maplink` | tag | 72% (2,296,619, dewiki) | – | 30% (94,820, dewikisource) | 84% (29,551, enwikivoyage) | 15 | no, says so | `NoTag:maplink` |
| `templatedata` | tag | 71% (292,538, hewiki) | – | <0.1% (251, hewikisource) | – | 14 | no | `NoTag:templatedata` |
| `imagemap` | tag | 67% (20,024, crhwiki) | <0.1% (2,881, enwiktionary) | <0.1% (231, dewikisource) | <0.1% (14, enwikivoyage) | 25 | no | `NoTag:imagemap` |
| `revisionsize` | function or variable | 67% (20,007, crhwiki) | – | – | – | 2 | no | `NoVariable:revisionsize` |
| `section` | tag | 0.5% (37,156, enwiki) | <0.1% (526, enwiktionary) | 63% (355,147, frwikisource) | – | 23 | no, says so | `NoTag:section` |
| `קטע` | tag | <0.1% (3, hewiki) | – | 62% (171,641, hewikisource) | – | 2 | no, says so | `NoTag:קטע` |
| `lst` | function or variable | 1.6% (117,428, enwiki) | <0.1% (6, jawiktionary) | 50% (138,628, hewikisource) | – | 20 | no, says so | `NoFunction:lst` |
| `poem` | tag | 4.9% (20,044, hewiki) | <0.1% (18, enwiktionary) | 49% (11,542, bnwikisource) | <0.1% (2, enwikivoyage) | 26 | no | `NoTag:poem` |
| `language` | function or variable | 44% (595,207, arwiki) | 29% (18,144, ukwiktionary) | <0.1% (198, frwikisource) | – | 22 | no | `NoFunction:language` |
| `phonos` | tag | 1.2% (38,449, dewiki) | 39% (329,400, plwiktionary) | – | <0.1% (1, enwikivoyage) | 14 | no, says so | `NoTag:phonos` |
| `filepath` | function or variable | 39% (276,722, trwiki) | – | – | – | 14 | no | `NoFunction:filepath` |
| `syntaxhighlight` | tag | 0.7% (1,269, thwiki) | 34% (177,236, jawiktionary) | <0.1% (21, enwikisource) | – | 21 | no | `NoTag:syntaxhighlight` |
| `pagesize` | function or variable | 29% (456,270, zhwiki) | 0.3% (1,449, jawiktionary) | – | – | 12 | no | `NoFunction:pagesize` |
| `isbn` | function or variable | <0.1% (1, ukwiki) | 24% (200,453, plwiktionary) | – | – | 4 | no | `NoFunction:isbn` |
| `mapframe` | tag | 23% (163,816, trwiki) | <0.1% (377, enwiktionary) | 11% (2,475, bnwikisource) | 0.2% (53, enwikivoyage) | 21 | no, says so | `NoTag:mapframe` |
| `formatdate` | function or variable | 0.4% (4,037, fawiki) | 15% (1,537,580, enwiktionary) | <0.1% (6, enwikisource) | <0.1% (1, enwikivoyage) | 18 | no | `NoFunction:formatdate` |
| `revisionyear` | function or variable | 0.3% (4,642, jawiki) | <0.1% (48, enwiktionary) | 13% (39,338, dewikisource) | <0.1% (6, enwikivoyage) | 14 | no | `NoFunction:revisionyear`, `NoVariable:revisionyear` |
| `revisionday2` | function or variable | <0.1% (125, dewiki) | – | 13% (39,333, dewikisource) | – | 8 | no | `NoFunction:revisionday2`, `NoVariable:revisionday2` |
| `revisionmonth` | function or variable | 0.3% (4,642, jawiki) | – | 13% (39,333, dewikisource) | <0.1% (6, enwikivoyage) | 14 | no | `NoFunction:revisionmonth`, `NoVariable:revisionmonth` |
| `disambiguation` | switch | 12% (374,273, dewiki) | <0.1% (48, frwiktionary) | 2.9% (671, bnwikisource) | 6.5% (2,268, enwikivoyage) | 23 | not measured | – |
| `graph` | tag | 5.8% (1,731, crhwiki) | – | – | – | 14 | no, says so | `NoTag:graph` |
| `timeline` | tag | 4.9% (70,394, ukwiki) | <0.1% (13, plwiktionary) | <0.1% (1, hewikisource) | – | 19 | no, says so | `NoTag:timeline` |
| `score` | tag | 3.8% (51,169, arwiki) | <0.1% (66, jawiktionary) | 0.8% (4,262, frwikisource) | – | 25 | no, says so | `NoTag:score` |
| `inputbox` | tag | <0.1% (889, enwiki) | <0.1% (2,435, frwiktionary) | 3.0% (691, bnwikisource) | <0.1% (5, enwikivoyage) | 23 | no | `NoTag:inputbox` |
| `expectwithoutscans` | switch | – | – | 2.8% (8,831, dewikisource) | – | 4 | not measured | – |
| `categorytree` | function or variable | 0.4% (5,491, ukwiki) | 2.5% (13,113, jawiktionary) | <0.1% (27, ukwikisource) | – | 8 | no | `NoFunction:categorytree` |
| `related` | function or variable | <0.1% (523, enwiki) | – | – | 2.5% (874, enwikivoyage) | 12 | no, says so | `NoFunction:related` |
| `lstx` | function or variable | <0.1% (4, fawiki) | – | 1.4% (3,955, hewikisource) | – | 6 | no, says so | `NoFunction:lstx` |
| `mw.ext.FlaggedRevs` | Lua library | 0.9% (13,932, jawiki) | – | – | – | 7 | no, says so | `NoLuaLibrary:mw.ext.FlaggedRevs` |
| `mw.ext.TitleBlacklist` | Lua library | 0.9% (13,932, jawiki) | – | – | – | 8 | no, says so | `NoLuaLibrary:mw.ext.TitleBlacklist` |
| `protectionexpiry` | function or variable | 0.9% (13,932, jawiki) | – | – | – | 7 | no | `NoFunction:protectionexpiry` |
| `revisiontimestamp` | function or variable | 0.8% (3,370, hewiki) | – | <0.1% (27, dewikisource) | – | 15 | no | `NoFunction:revisiontimestamp`, `NoVariable:revisiontimestamp` |
| `pageid` | function or variable | 0.8% (24,124, dewiki) | – | 0.6% (2,482, ukwikisource) | – | 6 | no | `NoFunction:pageid`, `NoVariable:pageid` |
| `dir` | function or variable | – | – | 0.6% (570, arwikisource) | – | 1 | no | `NoFunction:dir` |
| `categorytree` | tag | 0.1% (1,258, fawiki) | <0.1% (2, frwiktionary) | 0.5% (1,491, hewikisource) | <0.1% (24, enwikivoyage) | 17 | no | `NoTag:categorytree` |
| `hiero` | tag | 0.5% (864, thwiki) | <0.1% (90, jawiktionary) | <0.1% (38, enwikisource) | – | 23 | no, says so | `NoTag:hiero` |
| `pagelanguage` | function or variable | 0.4% (1,819, hewiki) | – | – | – | 3 | no | `NoVariable:pagelanguage` |
| `revisionday` | function or variable | 0.3% (4,640, jawiki) | – | 0.1% (668, frwikisource) | <0.1% (6, enwikivoyage) | 6 | no | `NoFunction:revisionday`, `NoVariable:revisionday` |
| `insider` | function or variable | – | – | – | 0.2% (86, enwikivoyage) | 1 | no, says so | `NoFunction:insider` |
| `chem` | tag | 0.2% (366, kawiki) | <0.1% (44, enwiktionary) | <0.1% (210, enwikisource) | – | 21 | no | `NoTag:chem` |
| `expectedUnconnectedPage` | switch | 0.2% (2,765, jawiki) | – | – | – | 5 | not measured | – |
| `lsth` | function or variable | 0.1% (8,554, enwiki) | 0.2% (16,851, enwiktionary) | <0.1% (118, hewikisource) | <0.1% (2, enwikivoyage) | 18 | no, says so | `NoFunction:lsth` |
| `revisionuser` | function or variable | 0.2% (308, bnwiki) | <0.1% (7, enwiktionary) | 0.1% (668, frwikisource) | – | 14 | no | `NoFunction:revisionuser`, `NoVariable:revisionuser` |
| `chart` | function or variable | 0.1% (4,232, dewiki) | – | <0.1% (104, dewikisource) | – | 13 | no, says so | `NoFunction:chart` |
| `abschnitt` | tag | – | – | 0.1% (334, dewikisource) | – | 1 | no, says so | `NoTag:abschnitt` |
| `numberofpages` | function or variable | <0.1% (5,595, enwiki) | – | <0.1% (1, ukwikisource) | – | 8 | no | `NoFunction:numberofpages`, `NoVariable:numberofpages` |
| `mw.ext.TemplateStyles` | Lua library | – | <0.1% (34, ukwiktionary) | – | – | 1 | no, says so | `NoLuaLibrary:mw.ext.TemplateStyles` |
| `pendingchangelevel` | function or variable | <0.1% (60, hiwiki) | – | – | – | 2 | no, says so | `NoVariable:pendingchangelevel` |
| `nomediaviewercarousel` | switch | <0.1% (2,156, enwiki) | – | – | – | 3 | not measured | – |
| `interwikilink` | function or variable | <0.1% (839, dewiki) | – | – | – | 2 | no | `NoFunction:interwikilink` |
| `userlanguage` | function or variable | <0.1% (600, dewiki) | – | – | – | 1 | no | `NoVariable:userlanguage` |
| `numberofarticles` | function or variable | <0.1% (142, fawiki) | <0.1% (2, ukwiktionary) | <0.1% (3, arwikisource) | <0.1% (1, enwikivoyage) | 21 | no | `NoFunction:numberofarticles`, `NoVariable:numberofarticles` |
| `numberoffiles` | function or variable | <0.1% (141, fawiki) | – | – | – | 8 | no | `NoFunction:numberoffiles`, `NoVariable:numberoffiles` |
| `numberofusers` | function or variable | <0.1% (141, fawiki) | – | – | – | 12 | no | `NoFunction:numberofusers`, `NoVariable:numberofusers` |
| `mw.ext.proofreadPage` | Lua library | – | – | <0.1% (80, enwikisource) | – | 3 | no, says so | `NoLuaLibrary:mw.ext.proofreadPage` |
| `interlanguagelink` | function or variable | <0.1% (752, enwiki) | – | – | – | 4 | no | `NoFunction:interlanguagelink` |
| `ce` | tag | <0.1% (7, kawiki) | – | <0.1% (9, enwikisource) | – | 11 | no | `NoTag:ce` |
| `notalk` | switch | – | <0.1% (2, ukwiktionary) | – | – | 1 | not measured | – |
| `revisionmonth1` | function or variable | – | – | <0.1% (5, dewikisource) | – | 1 | no | `NoFunction:revisionmonth1`, `NoVariable:revisionmonth1` |
| `numberofactiveusers` | function or variable | <0.1% (3, bnwiki) | – | – | – | 9 | no | `NoFunction:numberofactiveusers`, `NoVariable:numberofactiveusers` |
| `numberofadmins` | function or variable | <0.1% (3, bnwiki) | – | – | – | 10 | no | `NoFunction:numberofadmins`, `NoVariable:numberofadmins` |
| `numberofedits` | function or variable | <0.1% (2, bnwiki) | – | – | – | 8 | no | `NoFunction:numberofedits`, `NoVariable:numberofedits` |
| `special` | function or variable | <0.1% (8, zhwiki) | <0.1% (65, enwiktionary) | – | – | 2 | no | `NoFunction:special` |
| `noexternallanglinks` | function or variable | <0.1% (9, jawiki) | – | – | – | 7 | no, says so | `NoVariable:noexternallanglinks` |
| `currentversion` | function or variable | <0.1% (1, bnwiki) | – | – | – | 3 | no | `NoVariable:currentversion` |
| `uic` | function or variable | <0.1% (1, hewiki) | – | – | – | 2 | no, says so | `NoFunction:uic` |
| `dynamicpagelist` | tag | – | – | <0.1% (1, enwikisource) | – | 1 | no, says so | `NoTag:dynamicpagelist` |
| `numberingroup` | function or variable | <0.1% (1, arwiki) | – | – | – | 3 | no | `NoFunction:numberingroup` |
| `directionmark` | function or variable | <0.1% (1, jawiki) | – | – | – | 1 | no | `NoVariable:directionmark` |
| `PAGEBANNER` | function or variable | – | – | – | – | – | no, says so | `NoFunction:PAGEBANNER` |
| `archivedtalk` | switch | – | – | – | – | – | not measured | – |
| `article-guidance` | tag | – | – | – | – | – | no, says so | `NoTag:article-guidance` |
| `babel` | function or variable | – | – | – | – | – | no, says so | `NoFunction:babel` |
| `bcp47` | function or variable | – | – | – | – | – | no | `NoFunction:bcp47` |
| `bidi` | function or variable | – | – | – | – | – | no | `NoFunction:bidi` |
| `calendar` | function or variable | – | – | – | – | – | no, says so | `NoFunction:calendar` |
| `cascadingsources` | function or variable | – | – | – | – | – | no | `NoFunction:cascadingsources`, `NoVariable:cascadingsources` |
| `categorysort` | function or variable | – | – | – | – | – | no | `NoFunction:categorysort` |
| `charinsert` | tag | – | – | – | – | – | no, says so | `NoTag:charinsert` |
| `commaSeparatedList` | function or variable | – | – | – | – | – | no, says so | `NoFunction:commaSeparatedList` |
| `contentmodel` | function or variable | – | – | – | – | – | no | `NoFunction:contentmodel` |
| `dd2dms` | function or variable | – | – | – | – | – | no, says so | `NoFunction:dd2dms` |
| `deg2dd` | function or variable | – | – | – | – | – | no, says so | `NoFunction:deg2dd` |
| `formal` | function or variable | – | – | – | – | – | no | `NoFunction:formal` |
| `geoLink` | function or variable | – | – | – | – | – | no, says so | `NoFunction:geoLink` |
| `langconvert` | tag | – | – | – | – | – | no | `NoTag:langconvert` |
| `languages` | tag | – | – | – | – | – | no, says so | `NoTag:languages` |
| `lqtpagelimit` | function or variable | – | – | – | – | – | no, says so | `NoFunction:lqtpagelimit` |
| `mentor` | function or variable | – | – | – | – | – | no, says so | `NoFunction:mentor` |
| `noglobal` | switch | – | – | – | – | – | not measured | – |
| `numberofwikis` | function or variable | – | – | – | – | – | no, says so | `NoVariable:numberofwikis` |
| `page-collection` | tag | – | – | – | – | – | no, says so | `NoTag:page-collection` |
| `pagelist` | tag | – | – | – | – | – | no, says so | `NoTag:pagelist` |
| `pagequality` | tag | – | – | – | – | – | no, says so | `NoTag:pagequality` |
| `quiz` | tag | – | – | – | – | – | no, says so | `NoTag:quiz` |
| `rss` | tag | – | – | – | – | – | no, says so | `NoTag:rss` |
| `speciale` | function or variable | – | – | – | – | – | no | `NoFunction:speciale` |
| `stylepath` | function or variable | – | – | – | – | – | no | `NoVariable:stylepath` |
| `target` | function or variable | – | – | – | – | – | no, says so | `NoFunction:target` |
| `translatablepage` | function or variable | – | – | – | – | – | no, says so | `NoVariable:translatablepage` |
| `translation` | function or variable | – | – | – | – | – | no, says so | `NoFunction:translation` |
| `useliquidthreads` | function or variable | – | – | – | – | – | no, says so | `NoFunction:useliquidthreads` |
| `wbreponame` | function or variable | – | – | – | – | – | not measured | – |

### Right in part

| Name | Kind | Wikipedias | Wiktionaries | Wikisources | Wikivoyage | Used on | State | What we tell |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `invoke` | function or variable | >99.9% (1,341,134, arwiki) | 100% (10,486,259, enwiktionary) | 100% (23,378, bnwikisource) | >99.9% (34,970, enwikivoyage) | 30 | partly 832/850, **silent** | `MessageNotKnown:x{{C}}`, `MessageNotKnown:zz-nothing`, `NoLanguage:en`, `NoLuaFunction:mw.language:formatDuration`, `NoLuaFunction:mw.title.new(id)`, `SpecialPage:Нема` |
| `revisionid` | function or variable | 99.8% (7,260,347, enwiki) | 100% (10,486,259, enwiktionary) | 95% (89,095, arwikisource) | 84% (29,467, enwikivoyage) | 25 | partly 3/4 | `NoVariable:revisionid` |
| `ifexist` | function or variable | 74% (1,075,005, ukwiki) | >99.9% (846,748, plwiktionary) | 90% (357,233, ukwikisource) | 94% (32,801, enwikivoyage) | 30 | partly 6/7 | `SpecialPage:Version` |
| `pagename` | function or variable | >99.9% (711,668, srwiki) | >99.9% (1,277,125, dewiktionary) | 91% (363,701, ukwikisource) | 94% (32,795, enwikivoyage) | 30 | partly 22/23, **silent** | – |
| `int` | function or variable | 90% (1,201,733, arwiki) | >99.9% (846,716, plwiktionary) | 95% (88,763, arwikisource) | 83% (28,952, enwikivoyage) | 27 | partly 1/6 | `MessageNotKnown:edit`, `MessageNotKnown:немає_такого` |
| `mw.wikibase` | Lua library | 99.4% (7,231,437, enwiki) | >99.9% (1,276,778, dewiktionary) | 99.9% (703,657, enwikisource) | >99.9% (34,970, enwikivoyage) | 30 | partly 542/545, **silent** | `NoLanguage:zh` |
| `displaytitle` | function or variable | 23% (164,646, trwiki) | >99.9% (10,483,094, enwiktionary) | 2.2% (6,209, hewikisource) | <0.1% (9, enwikivoyage) | 27 | partly 3/4 | `NoFunction:displaytitle` |
| `fullpagenamee` | function or variable | 38% (552,843, ukwiki) | 13% (942,102, frwiktionary) | <0.1% (20, hewikisource) | >99.9% (34,967, enwikivoyage) | 23 | partly 10/11, **silent** | – |
| `subpagename` | function or variable | 78% (1,045,380, arwiki) | 18% (1,303,538, frwiktionary) | 99.8% (23,321, bnwikisource) | 67% (23,375, enwikivoyage) | 27 | partly 12/13, **silent** | – |
| `basepagename` | function or variable | 54% (381,451, srwiki) | 0.5% (36,479, frwiktionary) | 90% (357,453, ukwikisource) | 2.1% (733, enwikivoyage) | 27 | partly 10/11, **silent** | – |
| `fullurl` | function or variable | 85% (1,145,052, arwiki) | 26% (330,562, dewiktionary) | 32% (88,015, hewikisource) | <0.1% (7, enwikivoyage) | 29 | partly 6/8 | `OtherWiki:de`, `OtherWiki:near` |
| `fullpagename` | function or variable | 82% (1,095,847, arwiki) | 14% (175,874, dewiktionary) | 69% (487,090, enwikisource) | <0.1% (8, enwikivoyage) | 30 | partly 15/16, **silent** | – |
| `time` | function or variable | 68% (1,037,697, jawiki) | 1.8% (9,302, jawiktionary) | 13% (3,070, bnwikisource) | 2.9% (1,013, enwikivoyage) | 28 | partly 86/96 | `NoFunction:time` |
| `canonicalurl` | function or variable | 31% (974,078, dewiki) | <0.1% (5, enwiktionary) | 54% (168,945, dewikisource) | – | 8 | partly 4/6 | `OtherWiki:de`, `OtherWiki:near` |
| `rootpagename` | function or variable | 22% (710,906, dewiki) | <0.1% (2,418, frwiktionary) | 35% (138,552, ukwikisource) | – | 21 | partly 7/8, **silent** | – |
| `pagenamee` | function or variable | 29% (924,764, dewiki) | 0.3% (22,749, frwiktionary) | <0.1% (1, arwikisource) | – | 20 | partly 11/12, **silent** | – |
| `localurl` | function or variable | 12% (175,312, ukwiki) | 12% (855,597, frwiktionary) | 23% (72,937, dewikisource) | – | 24 | partly 8/10 | `OtherWiki:de`, `OtherWiki:near` |
| `talkpagename` | function or variable | 17% (30,516, hiwiki) | <0.1% (241, jawiktionary) | 0.9% (6,306, enwikisource) | – | 27 | partly 10/11, **silent** | – |
| `subjectpagenamee` | function or variable | <0.1% (212, enwiki) | – | 9.8% (30,763, dewikisource) | – | 5 | partly 8/9, **silent** | – |
| `subjectpagename` | function or variable | 5.7% (182,016, dewiki) | – | – | – | 14 | partly 10/11, **silent** | – |
| `fullurle` | function or variable | 2.6% (35,429, arwiki) | <0.1% (4,331, enwiktionary) | <0.1% (5, arwikisource) | – | 13 | partly 4/6 | `OtherWiki:de`, `OtherWiki:near` |
| `gender` | function or variable | <0.1% (966, ukwiki) | – | – | – | 5 | partly 40/72 | `NoFunction:gender` |
| `basepagenamee` | function or variable | <0.1% (289, jawiki) | – | – | – | 9 | partly 8/9, **silent** | – |
| `rootpagenamee` | function or variable | <0.1% (24, hiwiki) | – | – | – | 6 | partly 8/9, **silent** | – |
| `talkpagenamee` | function or variable | <0.1% (457, enwiki) | – | – | – | 6 | partly 8/9, **silent** | – |
| `subpagenamee` | function or variable | <0.1% (9, bnwiki) | – | – | – | 10 | partly 9/10, **silent** | – |
| `localurle` | function or variable | <0.1% (8, bnwiki) | – | – | – | 7 | partly 4/6 | `OtherWiki:de`, `OtherWiki:near` |
| `canonicalurle` | function or variable | <0.1% (5, jawiki) | – | – | – | 1 | partly 4/6 | `OtherWiki:de`, `OtherWiki:near` |

### The most used gaps of each wiki

Of what is lacking or not measured, the names that most pages of the wiki use.

| Wiki | Pages | Gaps |
| --- | --- | --- |
| ukwiki | 1,444,946 | `math` 72%, `pagesincategory` 31%, `indicator` 30%, `coordinates` 30%, `disambiguation` 6.1% |
| enwiki | 7,272,048 | `shortdesc` 94%, `indicator` 28%, `math` 26%, `coordinates` 19%, `disambiguation` 7.1% |
| dewiki | 3,168,425 | `maplink` 72%, `coordinates` 22%, `disambiguation` 12%, `indicator` 2.5%, `phonos` 1.2% |
| hewiki | 409,911 | `templatedata` 71%, `indicator` 13%, `coordinates` 12%, `pagesize` 10%, `language` 6.5% |
| arwiki | 1,341,135 | `math` 88%, `source` 85%, `indicator` 53%, `language` 44%, `coordinates` 13% |
| fawiki | 1,116,964 | `indicator` 24%, `coordinates` 24%, `math` 5.0%, `filepath` 4.4%, `disambiguation` 2.4% |
| jawiki | 1,530,470 | `coordinates` 15%, `math` 9.0%, `disambiguation` 6.1%, `filepath` 2.2%, `language` 1.5% |
| zhwiki | 1,568,493 | `indicator` 40%, `pagesize` 29%, `coordinates` 26%, `math` 20%, `filepath` 7.5% |
| hiwiki | 176,320 | `coordinates` 16%, `indicator` 2.0%, `math` 1.9%, `filepath` 1.8%, `disambiguation` 0.8% |
| bnwiki | 193,381 | `filepath` 18%, `indicator` 13%, `coordinates` 13%, `math` 6.0%, `disambiguation` 1.4% |
| thwiki | 190,447 | `indicator` 21%, `math` 14%, `coordinates` 11%, `disambiguation` 2.7%, `imagemap` 2.4% |
| srwiki | 711,758 | `indicator` 54%, `coordinates` 53%, `math` 39%, `pagesize` 27%, `disambiguation` 6.3% |
| trwiki | 711,859 | `filepath` 39%, `indicator` 25%, `mapframe` 23%, `coordinates` 23%, `math` 7.3% |
| kawiki | 202,490 | `disambiguation` 2.8%, `imagemap` 0.8%, `math` 0.4%, `hiero` 0.2%, `chem` 0.2% |
| crhwiki | 29,977 | `math` 87%, `indicator` 71%, `coordinates` 71%, `maplink` 71%, `imagemap` 67% |
| ukwiktionary | 63,593 | `language` 29%, `mw.ext.TemplateStyles` <0.1%, `imagemap` <0.1%, `syntaxhighlight` <0.1%, `inputbox` <0.1% |
| plwiktionary | 846,750 | `phonos` 39%, `isbn` 24%, `math` <0.1%, `inputbox` <0.1%, `pagesincategory` <0.1% |
| jawiktionary | 514,585 | `syntaxhighlight` 34%, `categorytree` 2.5%, `language` 0.8%, `formatdate` 0.5%, `pagesize` 0.3% |
| dewiktionary | 1,277,130 | `isbn` 14%, `math` <0.1%, `hiero` <0.1%, `mapframe` <0.1%, `imagemap` <0.1% |
| zhwiktionary | 2,949,176 | `syntaxhighlight` 13%, `formatdate` 3.0%, `categorytree` <0.1%, `math` <0.1%, `imagemap` <0.1% |
| frwiktionary | 7,062,584 | `pagesincategory` 0.3%, `inputbox` <0.1%, `math` <0.1%, `hiero` <0.1%, `disambiguation` <0.1% |
| enwiktionary | 10,486,259 | `formatdate` 15%, `syntaxhighlight` 4.5%, `source` 0.2%, `lsth` 0.2%, `categorytree` 0.2% |
| ukwikisource | 397,513 | `protectionlevel` 90%, `pages` 35%, `section` 34%, `mapframe` 3.8%, `poem` 2.6% |
| arwikisource | 93,375 | `pages` 11%, `section` 9.6%, `indicator` 7.6%, `dir` 0.6%, `protectionlevel` 0.5% |
| bnwikisource | 23,378 | `pages` 87%, `indicator` 66%, `poem` 49%, `section` 45%, `mapframe` 11% |
| hewikisource | 277,841 | `קטע` 62%, `lst` 50%, `indicator` 2.2%, `lstx` 1.4%, `poem` 1.3% |
| dewikisource | 312,742 | `math` 39%, `lst` 33%, `maplink` 30%, `section` 30%, `revisionyear` 13% |
| frwikisource | 561,665 | `pages` 95%, `section` 63%, `indicator` 32%, `poem` 19%, `math` 1.8% |
| enwikisource | 704,429 | `pages` 68%, `section` 45%, `poem` 6.1%, `indicator` 2.3%, `disambiguation` 1.2% |
| enwikivoyage | 34,980 | `indicator` >99.9%, `isin` 93%, `assessment` 92%, `pagesincategory` 92%, `coordinates` 87% |

### Why these wikis

Each wiki was chosen for a reason, written before its count. It earns its place by a name that is **noticeable there alone** (on at least 1% of its pages and 100 of them, and on under 0.1% of any other wiki's that is still in), by one that is **much higher there** (among its 50 most used and among the 100 most used of no other still in), or by its language, when MediaWiki answers the case that stands for the reason as in no other language here. The wikis are tried one at a time, the largest first, each against those still in: of two that show the same the smaller stays. So a redundant wiki is one whose names the others show as well, not one that nobody needs, and a name may be on redundant wikis too ("also").

By this rule 13 of 30 are redundant and can be left out of the next count.

| Wiki | Why it was chosen | Noticeable there alone | Much higher there |  |
| --- | --- | --- | --- | --- |
| ukwiki | our own tools work there | – | – | stays: our own tools work there |
| enwiki | scale | `shortdesc` | `shortdesc` | stays, by use |
| dewiki | scale | `expectunusedtemplate`, `timefl` | – | stays, by use |
| hewiki | right to left | – | – | **redundant** |
| arwiki | right to left | `fullurle` | – | stays, by use |
| fawiki | right to left, with digits of its own | – | – | stays, by language |
| jawiki | no spaces between words | – | – | **redundant** by use; no case tests its reason yet |
| zhwiki | no spaces between words; conversion between scripts, with many variants | – | – | stays, by language |
| hiwiki | combining letters | – | – | **redundant** by use; no case tests its reason yet |
| bnwiki | digits of its own | – | – | stays, by language |
| thwiki | no spaces between words | – | – | **redundant** by use; no case tests its reason yet |
| srwiki | conversion between Cyrillic and Latin | – | – | stays, by language |
| trwiki | dotted and dotless i | – | – | **redundant** |
| kawiki | capital letters that no title begins with | – | – | **redundant** |
| crhwiki | the owner's wish: the letters of Turkish, and conversion between Cyrillic and Latin, on a very small wiki | `graph` | – | stays, by use and language |
| ukwiktionary | our own tools work there | – | `mw.ext.TemplateStyles`, `notalk` | stays: our own tools work there |
| plwiktionary | much Lua | `isbn` (also dewiktionary) | `isbn` | stays, by use |
| jawiktionary | much Lua | – | – | **redundant** |
| dewiktionary | much Lua | – | – | **redundant** |
| zhwiktionary | much Lua | – | – | **redundant** |
| frwiktionary | much Lua | – | – | **redundant** |
| enwiktionary | much Lua | – | – | **redundant** |
| ukwikisource | our own tools work there | – | – | stays: our own tools work there |
| arwikisource | scanned pages, and texts transcluded from them | – | `dir`, `mw.ext.proofreadPage` | stays, by use |
| bnwikisource | scanned pages, and texts transcluded from them | `rel2abs` (also frwikisource) | – | stays, by use |
| hewikisource | scanned pages, and texts transcluded from them | `קטע`, `lstx` | `קטע`, `grammar` | stays, by use |
| dewikisource | scanned pages, and texts transcluded from them | `revisionyear` (also jawiki), `revisionday2`, `revisionmonth` (also frwikisource, jawiki), `currenttime`, `subjectpagenamee` | `revisionday2`, `currenttime`, `subjectpagenamee` | stays, by use |
| frwikisource | scanned pages, and texts transcluded from them | – | – | **redundant** |
| enwikisource | scanned pages, and texts transcluded from them | – | – | **redundant** |
| enwikivoyage | maps and listings | `isin`, `assessment`, `related` | `isin`, `assessment`, `related`, `insider` | stays, by use |

113 of 229 names are used noticeably on no wiki that is counted: `abschnitt`, `article-guidance`, `categorytree`, `ce`, `charinsert`, `chem`, `dynamicpagelist`, `hiero`, `langconvert`, `languages`, `page-collection`, `pagelist`, `pagequality`, `quiz`, `rss`, `PAGEBANNER`, `articlepath`, `babel`, `basepagenamee`, `bcp47`, `bidi`, `calendar`, `canonicalurle`, `cascadingsources`, `categorysort`, `chart`, `commaSeparatedList`, `contentmodel`, `currentdayname`, `currentdow`, `currenthour`, `currentmonth1`, `currentmonthabbrev`, `currentmonthnamegen`, `currentversion`, `currentweek`, `dd2dms`, `deg2dd`, `dir`, `directionmark`, `formal`, `gender`, `geoLink`, `grammar`, `insider`, `interlanguagelink`, `interwikilink`, `localdayname`, `localdow`, `localhour`, `localmonth1`, `localmonthabbrev`, `localmonthname`, `localmonthnamegen`, `localtime`, `localtimestamp`, `localurle`, `localweek`, `lqtpagelimit`, `lsth`, `mentor`, `noexternallanglinks`, `nse`, `numberingroup`, `numberofactiveusers`, `numberofadmins`, `numberofarticles`, `numberofedits`, `numberoffiles`, `numberofpages`, `numberofusers`, `numberofwikis`, `pageid`, `pagelanguage`, `pendingchangelevel`, `protectionexpiry`, `revisionday`, `revisionmonth1`, `revisiontimestamp`, `revisionuser`, `rootpagenamee`, `scriptpath`, `sitename`, `special`, `speciale`, `stylepath`, `subjectspacee`, `subpagenamee`, `talkpagenamee`, `talkspacee`, `target`, `timef`, `translatablepage`, `translation`, `uic`, `useliquidthreads`, `userlanguage`, `wbreponame`, `archivedtalk`, `expectedUnconnectedPage`, `expectunusedcategory`, `forcetoc`, `hiddencat`, `index`, `newsectionlink`, `nocontentconvert`, `nogallery`, `noglobal`, `noindex`, `nomediaviewercarousel`, `nonewsectionlink`, `notalk`, `staticredirect`.

## By language

The same cases on wikis of several content languages, with MediaWiki's defaults, which a wiki may have changed. In Serbian, Chinese and Crimean Tatar MediaWiki converts pages between scripts (`-{…}-`), which we do not, and tell no problem. Rules for a language (`LanguageRules`) are there for `uk` and `en` alone, whose cases count for the states above (`uk/…`, `en/…`); for another we tell `NoLanguage`, and it does not count.

| Name | en | uk | ar | bn | crh | de | fa | fr | he | hi | ja | ka | pl | sr | th | tr | zh |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `formatnum` | yes | yes | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `plural` | yes | yes | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `time` | 6/11 | 6/11 | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `currentmonthname` | yes | yes | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `currentdayname` | yes | yes | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `currentyear` | yes | yes | no | no | yes | yes | no | yes | yes | no | yes | yes | yes | yes | yes | yes | yes |
| `currenttime` | yes | yes | no | no | yes | yes | no | yes | yes | no | yes | yes | yes | yes | yes | no | yes |
| `directionmark` | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `dir` | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `padleft` | yes | yes | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `numberofarticles` | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `grammar` | yes | yes | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `ucfirst` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `lcfirst` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `uc` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `lc` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `pagename` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `fullpagename` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `pagenamee` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `fullpagenamee` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `basepagename` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `rootpagename` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `subpagename` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `subjectpagename` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `talkpagename` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `localurl` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `ns` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `int` | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `language` | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `sitename` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `langconvert` | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `ref` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `nocontentconvert` | yes | yes | yes | yes | 2/4, **silent** | yes | yes | yes | yes | yes | yes | yes | yes | 2/4, **silent** | yes | yes | 2/4, **silent** |
| `notitleconvert` | yes | yes | yes | yes | no, **silent** | yes | yes | yes | yes | yes | yes | yes | yes | no, **silent** | yes | yes | no, **silent** |

## Other parsers

What other parsers of wikitext make of the cases above whose answer is an expanded text: functions, variables, modules of Lua and items of Wikidata. Tags and switches are not here: MediaWiki leaves them in an expanded text, so a parser that did nothing would be right.

**Read it with care.** The cases were written to test our own modules, which are tested with them at every change; the others met them here for the first time. Many ask about edges that a page seldom has. The judge is MediaWiki, and an answer is right only when every character is the same, so a parser that is right for its own purpose may have a "partly" or a "no". There is no sum over the names, since a sum would count a rare function as much as a common one, and nothing is said of speed.

The wiki of the cases is small and new. It has no articles by its own count and most pages are asked as not saved yet, so for some numbers of the wiki and facts of a revision the right answer is 0 or nothing, and a parser that always says so has a "yes" there.

Each parser runs in a container without network, with the clock at the time at which MediaWiki answered, and gets the pages, templates and modules of a case. [How they are asked](../parser-features/parsers/README.md), with each adapter. An answer that is wrong through our adapter is our mistake: please tell us.

- **partly** *n/m*: n of m cases are right. A case in which MediaWiki leaves the call as it is written counts only when the parser does something else, so m may be other for another parser;
- **no**: none is right; **no, says so**: none is, and the parser itself tells that it lacks the name, by an error or by its list of names. Ours are read in the same way, so a "no" of [all names](#all-names) may be a "no, says so" here;
- **failed**: the parser gave an error or ended; **slow**: no answer in 10 seconds, twice;
- **not measured**: fewer than 3 cases, or no result;
- **not its aim**: its own pages say so.

Two things are not held against anybody: the digits in the id of a Lua error, and how a tag made by `#tag` is written, where MediaWiki leaves a mark. The texts of Lua's errors are compared. No parser was told the wiki's system messages but where it is said, nor the gender of an account.

### Expansion: Text

| Name | Cases | Ours | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikitextprocessor 76598f8 |
| --- | --- | --- | --- | --- | --- | --- |
| `=` | 5 | yes | no, says so | partly 4/5 | partly 4/5 | partly 4/5 |
| `bidi` | 3 | no, says so | no, says so | no, says so | no, says so | no |
| `formal` | 5 | no, says so | no, says so | no, says so | yes | no, says so |
| `isbn` | 5 | no, says so | no, says so | no, says so | no, says so | no |
| `lcfirst` | 24 | yes | partly 23/24 | yes | yes | partly 23/24 |
| `padleft` | 7 | yes | partly 4/7 | yes | partly 5/7 | partly 6/7 |
| `special` | 3 | no, says so | no, says so | no, says so | partly 1/3 | no, says so |
| `speciale` | 3 | no, says so | no, says so | no, says so | no | no, says so |
| `titleparts` | 6 | yes | partly 1/6 | partly 2/6 | partly 3/6 | partly 1/6 |
| `uc` | 24 | yes | yes | yes | yes | partly 22/24 |
| `ucfirst` | 23 | yes | partly 18/23 | partly 18/23 | partly 18/23 | partly 18/23 |
| `urlencode` | 4 | yes | partly 2/4 | yes | yes | partly 3/4 |
| `lc` | 27 | yes | partly 24/27 | partly 25/27 | partly 25/27 | partly 24/27 |
| `!` | 4 | yes | partly 2/4 | partly 3/4 | yes | yes |
| `rel2abs` | 9 | yes | no, says so | partly 5/9 | partly 6/9 | partly 5/9 |
| `anchorencode` | 27 | yes | partly 2/27 | partly 21/27 | partly 12/27 | partly 4/27 |
| `padright` | 4 | yes | partly 1/4 | partly 2/4 | partly 2/4 | partly 3/4 |

### Expansion: Addresses and links

| Name | Cases | Ours | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikitextprocessor 76598f8 |
| --- | --- | --- | --- | --- | --- | --- |
| `articlepath` | 4 | yes | no, says so | no, says so | partly 3/4 | no |
| `canonicalurl` | 7 | partly 4/6 | no, says so | partly 4/7 | no | no, says so |
| `canonicalurle` | 7 | partly 4/6 | no, says so | partly 4/7 | no | no |
| `filepath` | 4 | no, says so | no | partly 3/4 | no | no |
| `fullurl` | 9 | partly 6/8 | no | partly 5/9 | no | partly 4/9 |
| `fullurle` | 7 | partly 4/6 | no | partly 4/7 | no | partly 4/7 |
| `interlanguagelink` | 6 | no, says so | no, says so | no, says so | no, says so | no, says so |
| `interwikilink` | 5 | no, says so | no, says so | no, says so | no, says so | no, says so |
| `localurl` | 11 | partly 8/10 | partly 1/11 | partly 8/11 | partly 1/11 | partly 4/11 |
| `localurle` | 7 | partly 4/6 | no, says so | partly 4/7 | no | no |
| `scriptpath` | 4 | yes | no | partly 3/4 | no, says so | no, says so |
| `server` | 5 | yes | no | partly 3/5 | partly 3/5 | partly 1/5 |
| `servername` | 4 | yes | no | partly 3/4 | partly 3/4 | partly 1/4 |
| `stylepath` | 4 | no, says so | no | no, says so | no, says so | no |

### Expansion: Titles and namespaces

| Name | Cases | Ours | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikitextprocessor 76598f8 |
| --- | --- | --- | --- | --- | --- | --- |
| `basepagename` | 11 | partly 10/11 | partly 5/11 | partly 8/11 | partly 6/11 | partly 5/11 |
| `basepagenamee` | 9 | partly 8/9 | partly 5/9 | partly 6/9 | partly 6/9 | no, says so |
| `fullpagename` | 16 | partly 15/16 | partly 7/16 | partly 10/16 | partly 10/16 | partly 7/16 |
| `fullpagenamee` | 11 | partly 10/11 | partly 5/11 | partly 8/11 | partly 4/11 | partly 5/11 |
| `namespace` | 7 | yes | partly 5/7 | partly 6/7 | yes | partly 5/7 |
| `namespacee` | 6 | yes | partly 5/6 | partly 5/6 | yes | no, says so |
| `namespacenumber` | 6 | yes | partly 5/6 | partly 5/6 | yes | partly 2/6 |
| `nse` | 3 | yes | no, 1 failed | yes | yes | no |
| `pagename` | 23 | partly 22/23 | partly 14/23 | partly 17/23 | partly 17/23 | partly 11/23 |
| `pagenamee` | 12 | partly 11/12 | partly 6/12 | partly 9/12 | partly 5/12 | partly 6/12 |
| `rootpagename` | 8 | partly 7/8 | no, says so | partly 6/8 | partly 3/8 | partly 3/8 |
| `rootpagenamee` | 9 | partly 8/9 | no, says so | partly 6/9 | partly 6/9 | partly 6/9 |
| `subjectpagename` | 11 | partly 10/11 | partly 3/11 | partly 6/11 | partly 6/11 | no, says so |
| `subjectpagenamee` | 9 | partly 8/9 | partly 5/9 | partly 6/9 | partly 4/9 | no, says so |
| `subjectspace` | 6 | yes | partly 5/6 | partly 5/6 | yes | no, says so |
| `subjectspacee` | 6 | yes | partly 5/6 | partly 5/6 | yes | no, says so |
| `subpagename` | 13 | partly 12/13 | partly 5/13 | partly 8/13 | partly 8/13 | partly 5/13 |
| `subpagenamee` | 10 | partly 9/10 | partly 6/10 | partly 7/10 | partly 5/10 | no, says so |
| `talkpagename` | 11 | partly 10/11 | partly 2/11 | partly 6/11 | partly 5/11 | partly 1/11 |
| `talkpagenamee` | 9 | partly 8/9 | partly 4/9 | partly 6/9 | partly 3/9 | no, says so |
| `talkspace` | 7 | yes | partly 3/7 | partly 6/7 | yes | partly 2/7 |
| `talkspacee` | 6 | yes | partly 4/6 | partly 5/6 | yes | no, says so |
| `ns` | 7 | yes | partly 5/7, 1 failed | partly 5/7 | partly 5/7 | partly 5/7 |

### Expansion: Languages

| Name | Cases | Ours | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikitextprocessor 76598f8 |
| --- | --- | --- | --- | --- | --- | --- |
| `bcp47` | 3 | no, says so | no, says so | no, says so | no, says so | no |
| `contentlanguage` | 4 | yes | no | partly 3/4 | partly 3/4 | no |
| `dir` | 7 | no, says so | no, says so | no, says so | yes | no, says so |
| `directionmark` | 10 | no, says so | no, says so | no, says so | partly 7/10 | no |
| `int` | 7 | partly 1/6 | no, says so | partly 1/7 | no, says so | no |
| `language` | 8 | no, says so | no, says so | no, says so | partly 4/8 | no, says so |
| `pagelanguage` | 6 | no, says so | no, says so | no, says so | partly 4/6 | partly 4/6 |
| `userlanguage` | 4 | no, says so | no, says so | no, says so | partly 3/4 | no |
| `formatnum` | 285 | yes | partly 141/285 | partly 213/285 | no, says so | partly 190/285 |
| `plural` | 170 | yes | partly 79/170 | partly 126/170 | partly 107/170 | partly 78/170, 6 failed |
| `grammar` | 207 | yes | no, says so | partly 156/207 | no, says so | no |
| `gender` | 72 | partly 40/72 | no, says so | no, says so | partly 45/72 | no, says so |

### Expansion: The page and its revision

| Name | Cases | Ours | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikitextprocessor 76598f8 |
| --- | --- | --- | --- | --- | --- | --- |
| `cascadingsources` | 3 | no, says so | no | no, says so | no, says so | no |
| `categorysort` | 3 | no, says so | no, says so | no, says so | no, says so | no |
| `contentmodel` | 3 | no, says so | no, says so | no, says so | partly 2/3 | no, says so |
| `pageid` | 3 | no, says so | no | no, says so | partly 2/3 | no, says so |
| `pagesize` | 3 | no, says so | no | no, says so | partly 2/3 | partly 1/3 |
| `protectionexpiry` | 3 | no, says so | no | no, says so | no, says so | no, says so |
| `protectionlevel` | 3 | no, says so | no | partly 2/3 | no, says so | partly 1/3 |
| `revisionday` | 3 | no, says so | partly 1/3 | no, says so | partly 1/3 | no, says so |
| `revisionday2` | 3 | no, says so | partly 1/3 | no, says so | partly 2/3 | no, says so |
| `revisionid` | 4 | partly 3/4 | no | no, says so | yes | no |
| `revisionmonth` | 3 | no, says so | partly 1/3 | no, says so | partly 2/3 | no, says so |
| `revisionmonth1` | 3 | no, says so | partly 1/3 | no, says so | partly 1/3 | no |
| `revisionsize` | 5 | no, says so | no, says so | no, says so | partly 3/5 | no |
| `revisiontimestamp` | 3 | no, says so | no | no, says so | partly 2/3 | no, says so |
| `revisionuser` | 3 | no, says so | yes | no, says so | yes | no |
| `revisionyear` | 3 | no, says so | partly 1/3 | no, says so | partly 2/3 | no, says so |
| `defaultsort` | 17 | yes | no | partly 12/17 | partly 11/17 | partly 7/17 |
| `displaytitle` | 4 | partly 3/4 | no | partly 3/4 | partly 3/4 | partly 3/4 |

### Expansion: Other

| Name | Cases | Ours | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikitextprocessor 76598f8 |
| --- | --- | --- | --- | --- | --- | --- |
| `categorytree` | 3 | no, says so | no, says so | no, says so | no, says so | partly 1/3 |

### Expansion: Dates and times

| Name | Cases | Ours | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikitextprocessor 76598f8 |
| --- | --- | --- | --- | --- | --- | --- |
| `currentday` | 4 | yes | partly 3/4 | partly 3/4 | partly 3/4 | partly 1/4 |
| `currentday2` | 4 | yes | partly 3/4 | partly 3/4 | partly 3/4 | partly 1/4 |
| `currentdayname` | 6 | yes | partly 1/6 | partly 1/6 | partly 1/6 | partly 1/6 |
| `currentdow` | 4 | yes | no | partly 3/4 | partly 3/4 | partly 1/4 |
| `currenthour` | 4 | yes | partly 3/4 | partly 3/4 | partly 3/4 | partly 1/4 |
| `currentmonth` | 4 | yes | partly 3/4 | partly 3/4 | partly 3/4 | no |
| `currentmonth1` | 4 | yes | no, says so | partly 3/4 | partly 3/4 | partly 1/4 |
| `currentmonthabbrev` | 4 | yes | partly 3/4 | no, says so | no | no |
| `currentmonthname` | 6 | yes | partly 5/6 | partly 5/6 | partly 5/6 | partly 1/6 |
| `currentmonthnamegen` | 4 | yes | no, says so | partly 3/4 | no | no |
| `currenttime` | 6 | yes | partly 5/6 | partly 5/6 | partly 5/6 | partly 3/6 |
| `currenttimestamp` | 4 | yes | partly 3/4 | partly 3/4 | partly 3/4 | no |
| `currentweek` | 4 | yes | partly 3/4 | partly 3/4 | partly 3/4 | no |
| `currentyear` | 6 | yes | partly 5/6 | partly 5/6 | partly 5/6 | partly 3/6 |
| `formatdate` | 4 | no, says so | partly 3/4 | no, says so | no, says so | partly 1/4 |
| `localday` | 4 | yes | partly 3/4 | partly 3/4 | partly 3/4 | partly 1/4 |
| `localday2` | 4 | yes | partly 3/4 | partly 3/4 | partly 3/4 | partly 1/4 |
| `localdayname` | 4 | yes | no | no, says so | no | no |
| `localdow` | 4 | yes | no | partly 3/4 | partly 3/4 | partly 1/4 |
| `localhour` | 4 | yes | no | partly 3/4 | partly 3/4 | partly 1/4 |
| `localmonth` | 4 | yes | partly 3/4 | partly 3/4 | partly 3/4 | no |
| `localmonth1` | 4 | yes | no, says so | partly 3/4 | partly 3/4 | no |
| `localmonthabbrev` | 4 | yes | partly 3/4 | no, says so | no | no |
| `localmonthname` | 4 | yes | partly 3/4 | partly 3/4 | partly 3/4 | no |
| `localmonthnamegen` | 4 | yes | no, says so | partly 3/4 | no | no |
| `localtime` | 4 | yes | no | partly 3/4 | partly 3/4 | partly 1/4 |
| `localtimestamp` | 4 | yes | no | partly 3/4 | partly 3/4 | partly 1/4 |
| `localweek` | 4 | yes | partly 3/4 | partly 3/4 | partly 3/4 | no |
| `localyear` | 4 | yes | partly 3/4 | partly 3/4 | partly 3/4 | partly 1/4 |
| `timef` | 8 | yes | no, says so | no, says so | no, says so | no, says so |
| `timefl` | 5 | yes | no, says so | no, says so | no, says so | no, says so |
| `time` | 96 | partly 86/96 | partly 8/96 | partly 62/96 | no, says so | partly 41/96 |
| `timel` | 4 | yes | no | partly 1/4 | no, says so | no |

### Expansion: The wiki

| Name | Cases | Ours | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikitextprocessor 76598f8 |
| --- | --- | --- | --- | --- | --- | --- |
| `currentversion` | 4 | no, says so | no | no, says so | no, says so | no, says so |
| `numberingroup` | 3 | no, says so | no, says so | no, says so | partly 1/3 | no, says so |
| `numberofactiveusers` | 3 | no, says so | no, says so | no, says so | yes | no, says so |
| `numberofadmins` | 3 | no, says so | no | no, says so | no | no, says so |
| `numberofarticles` | 6 | no, says so | no | no, says so | yes | partly 5/6 |
| `numberofedits` | 3 | no, says so | no, says so | no, says so | no | no, says so |
| `numberoffiles` | 3 | no, says so | no | no, says so | yes | no, says so |
| `numberofpages` | 3 | no, says so | no | no, says so | no | no |
| `numberofusers` | 3 | no, says so | no | no, says so | no | no, says so |
| `pagesincategory` | 3 | no, says so | no | no, says so | yes | no, says so |
| `sitename` | 6 | yes | no | partly 5/6 | no, says so | no, says so |

### Expansion: Conditions and calculation

| Name | Cases | Ours | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikitextprocessor 76598f8 |
| --- | --- | --- | --- | --- | --- | --- |
| `ifexist` | 7 | partly 6/7 | partly 6/7 | yes | partly 6/7 | partly 5/7 |
| `if` | 15 | yes | partly 9/15 | partly 10/15 | partly 11/15 | partly 11/15 |
| `ifeq` | 6 | yes | partly 3/6 | partly 5/6 | partly 4/6 | partly 2/6 |
| `switch` | 20 | yes | partly 13/20 | partly 16/20 | partly 17/20 | partly 13/20 |
| `expr` | 33 | yes | partly 13/33 | partly 21/33 | partly 15/33 | partly 13/33, 6 failed |
| `ifexpr` | 9 | yes | partly 7/9 | partly 7/9 | partly 7/9 | partly 6/9, 1 failed |
| `iferror` | 3 | yes | partly 1/3 | yes | partly 2/3 | partly 1/3 |

### Expansion: Lua modules

| Name | Cases | Ours | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikitextprocessor 76598f8 |
| --- | --- | --- | --- | --- | --- | --- |
| `#invoke`: calls, arguments and frames | 143 | partly 139/143 | partly 33/143, 20 failed, 7 slow | no, says so | no, says so | partly 51/143 |
| `mw.ext.ParserFunctions` | 4 | yes | no, 4 failed | no, says so | no, says so | partly 2/4 |
| `#invoke`: environment, errors, limits | 36 | yes | partly 8/36, 9 failed, 2 slow | no, says so | no, says so | partly 9/36, 1 failed |
| data of modules (`mw.loadData`, `mw.loadJsonData`, `mw.clone`) | 51 | yes | partly 13/51, 32 failed | no, says so | no, says so | partly 9/51 |
| `mw.ustring` and bytes | 23 | yes | partly 3/23, 15 slow | no, says so | no, says so | partly 1/23 |
| `mw.svg` | 25 | yes | no, 25 failed | no, says so | no, says so | no |
| `mw.title` | 173 | partly 168/173 | partly 10/173, 1 failed | no, says so | no, says so | partly 37/173 |
| `mw.site` | 38 | yes | partly 9/38, 4 failed | no, says so | no, says so | partly 13/38 |
| `mw.language` | 190 | partly 186/190 | partly 36/190 | no, says so | no, says so | partly 73/190 |
| `mw.message` | 32 | partly 29/32 | partly 12/32 | no, says so | no, says so | partly 14/32 |
| `mw.ext.data` | 111 | partly 109/111 | no, 110 failed | no, says so | no, says so | no |

### Expansion: Modules and Wikidata

| Name | Cases | Ours | Bliki 05f830e | Sweble 4.1.0 | wikiparser-node 2.4.0 | wikitextprocessor 76598f8 |
| --- | --- | --- | --- | --- | --- | --- |
| `mw.wikibase`: items and their methods | 59 | yes | partly 4/59, 38 failed | no, says so | no, says so | partly 29/59 |
| `mw.wikibase`: statements | 30 | yes | partly 6/30, 13 failed | no, says so | no, says so | partly 12/30 |
| `mw.wikibase`: labels and descriptions | 77 | partly 76/77 | no, 77 failed | no, says so | no, says so | partly 21/77 |
| `mw.wikibase`: pages and addresses of items | 58 | yes | no, 58 failed | no, says so | no, says so | partly 27/58 |
| `mw.wikibase`: ids, properties, references | 64 | yes | no, 63 failed | no, says so | no, says so | partly 22/64 |
| `mw.wikibase`: errors, limits, the rest | 23 | yes | no, 12 failed | no, says so | no, says so | partly 1/23 |
| `property` | 87 | yes | no, says so | no, says so | no, says so | partly 21/87 |
| `statements` | 87 | yes | no, says so | no, says so | no, says so | partly 12/87 |
| `mw.wikibase`: values as plain text | 117 | partly 116/117 | no, 78 failed | no, says so | no, says so | no |
| `mw.wikibase`: values as wikitext | 117 | partly 116/117 | no, 78 failed | no, says so | no, says so | no |

Without a row, since fewer than 3 cases count: `tag`, `wbreponame`.

### What the other parsers were told

- **[Bliki 05f830e](https://github.com/axkr/info.bliki.wikipedia_parser)**, of 2026-01, the newest commit after the release 3.1.0 of 2016.
  - It was told the wiki's language, address and prefixes of other wikis; the wiki's names of namespaces, functions and variables, for those that it knows by any name; the pages of the case, through its `getRawWikiContent`.
  - It has lists of the functions and variables that it knows. One that both lack counts as said to be lacking.
  - Variables of the site and its numbers (`SITENAME`, `SERVER`, `NUMBEROFARTICLES`) are in its list, but it gives their names and not their values.
  - It has one clock, in UTC, for the current time and for the local one.
  - It runs Lua with a part of Scribunto's functions. An error of a module is written into the page as `TemplateParserError:LuaError`, which counts as failed, also where MediaWiki writes an error of its own there.
  - Its `mw.wikibase` is a stand-in without data, and it has no place to take items from, so it was told none.
- **[Sweble 4.1.0](https://github.com/rzo1/sweble-wikitext)**, of 2026-09, from Maven Central.
  - It was told the wiki's siteinfo (names, namespaces, words of functions and variables, tags, other wikis), read by its own `LanguageConfigGenerator`; the pages of the case, and the addresses of its file, through its `ExpansionCallback`.
  - It has a list of the functions and variables that it knows. One that the list lacks is taken for a template; here it counts as said to be lacking.
- **[wikiparser-node 2.4.0](https://github.com/bhsd-harry/wikiparser-node)**, of 2026-12, from npm.
  - It was told the wiki's siteinfo, from which its own code makes its settings (names of namespaces, words of functions and variables, tags, protocols, addresses); beside them the wiki's own names of namespaces, for which its code keeps the English ones, and the prefixes of other wikis; the pages of the case, as `Parser.templates` and `Parser.redirects`, and the wiki's own texts of some messages, as pages of the namespace MediaWiki; the time, as `Parser.now`, and the wiki's language and time zone, as those of Node.
  - By its README it is best fit for reading, changing and checking the tree of a page. The cases ask its `Token.expand`, which puts templates in and works out a part of the functions. A program can add others by `Parser.setFunctionHook`; none was added.
  - The numbers of the wiki (articles, edits, users, pages in a category) are always 0 in it.
  - A function that it does not work out stays in the text as it is written. It counts as said to be lacking when the parser's own code gives the error "Unsupported magic word" for its name.
- **[wikitextprocessor 76598f8](https://github.com/tatuylonen/wikitextprocessor)**, of 2026-12, the newest commit.
  - It was told the language of the wiki; the wiki's names of namespaces, tags of extensions and prefixes of other wikis; the wiki's names of functions with a `#`, as aliases; it takes none for other functions and for variables; the pages of the case, as from a dump; the items and properties of the case, in the tables where it keeps what Wikidata has answered.
  - It has the addresses of Wikimedia's wikis built in: `uk.wikipedia.org` in its answers is read as the address of our wiki.
  - It asks Wikidata over the network for what its tables lack. Here the network says at once that Wikidata has nothing.

## All names

### Tags

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `abschnitt` | 3 | 0.1% (334, dewikisource) | lacks it | lacks it | no, says so |
| `article-guidance` | 15 | – | lacks it | lacks it | no, says so |
| `categorytree` | 33 | 0.5% (1,491, hewikisource) | judge | same text 1/3 | no |
| `ce` | 33 | <0.1% (7, kawiki) | judge | same | no |
| `charinsert` | 33 | – | lacks it | lacks it | no, says so |
| `chem` | 33 | 0.2% (366, kawiki) | judge | same | no |
| `dynamicpagelist` | 7 | <0.1% (1, enwikisource) | lacks it | lacks it | no, says so |
| `gallery` | 33 | 5.7% (23,290, hewiki) | judge | same | yes |
| `graph` | 33 | 5.8% (1,731, crhwiki) | lacks it | lacks it | no, says so |
| `hiero` | 33 | 0.5% (864, thwiki) | lacks it | lacks it | no, says so |
| `imagemap` | 33 | 67% (20,024, crhwiki) | judge | same text 3/3 | no |
| `indicator` | 33 | >99.9% (34,967, enwikivoyage) | judge | same text 1/3 | no |
| `inputbox` | 33 | 3.0% (691, bnwikisource) | judge | same | no |
| `langconvert` | 33 | – | judge | same | no |
| `languages` | 4 | – | lacks it | lacks it | no, says so |
| `mapframe` | 33 | 23% (163,816, trwiki) | lacks it | lacks it | no, says so |
| `maplink` | 33 | 84% (29,551, enwikivoyage) | lacks it | lacks it | no, says so |
| `math` | 33 | 88% (1,180,961, arwiki) | judge | same | no |
| `nowiki` | 33 | 99.4% (7,226,350, enwiki) | judge | same | yes |
| `page-collection` | 33 | – | lacks it | lacks it | no, says so |
| `pagelist` | 7 | – | lacks it | lacks it | no, says so |
| `pagequality` | 7 | – | lacks it | lacks it | no, says so |
| `pages` | 7 | 95% (533,506, frwikisource) | lacks it | lacks it | no, says so |
| `phonos` | 33 | 39% (329,400, plwiktionary) | lacks it | lacks it | no, says so |
| `poem` | 33 | 49% (11,542, bnwikisource) | judge | same | no |
| `pre` | 33 | 32% (3,305,373, enwiktionary) | judge | same | yes |
| `quiz` | 3 | – | lacks it | lacks it | no, says so |
| `ref` | 33 | >99.9% (34,966, enwikivoyage) | judge | differs 1/4 | yes |
| `references` | 33 | 95% (1,273,393, arwiki) | judge | same text 3/3 | yes |
| `rss` | 1 | – | lacks it | lacks it | no, says so |
| `score` | 33 | 3.8% (51,169, arwiki) | lacks it | lacks it | no, says so |
| `section` | 33 | 63% (355,147, frwikisource) | lacks it | lacks it | no, says so |
| `source` | 33 | 85% (1,137,919, arwiki) | judge | same | no |
| `syntaxhighlight` | 33 | 34% (177,236, jawiktionary) | judge | same | no |
| `templatedata` | 33 | 71% (292,538, hewiki) | judge | same | no |
| `templatestyles` | 33 | 100% (23,378, bnwikisource) | judge | same | yes |
| `timeline` | 33 | 4.9% (70,394, ukwiki) | lacks it | lacks it | no, says so |
| `קטע` | 2 | 62% (171,641, hewikisource) | lacks it | lacks it | no, says so |

### Text

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `!` | 33 | >99.9% (34,950, enwikivoyage) | judge | same | yes |
| `=` | 33 | 84% (1,124,314, arwiki) | judge | same | yes |
| `anchorencode` | 33 | 54% (830,834, jawiki) | judge | same | yes |
| `bidi` | 33 | – | judge | same | no |
| `formal` | 33 | – | judge | same | no |
| `isbn` | 33 | 24% (200,453, plwiktionary) | judge | same | no |
| `lc` | 33 | >99.9% (711,678, srwiki) | judge | same | yes |
| `lcfirst` | 33 | 69% (43,570, ukwiktionary) | judge | same | yes |
| `padleft` | 33 | 74% (1,126,804, jawiki) | judge | same | yes |
| `padright` | 33 | 4.3% (58,316, arwiki) | judge | same | yes |
| `rel2abs` | 33 | 92% (515,565, frwikisource) | judge | same | yes |
| `special` | 33 | <0.1% (65, enwiktionary) | judge | same | no |
| `speciale` | 33 | – | judge | same | no |
| `tag` | 33 | 99% (1,326,067, arwiki) | judge | same | yes |
| `titleparts` | 33 | >99.9% (1,276,784, dewiktionary) | judge | same | yes |
| `uc` | 33 | 58% (834,223, ukwiki) | judge | same | yes |
| `ucfirst` | 33 | 98% (826,606, plwiktionary) | judge | same | yes |
| `urlencode` | 33 | >99.9% (23,370, bnwikisource) | judge | same | yes |

### Other

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `PAGEBANNER` | 2 | – | lacks it | lacks it | no, says so |
| `assessment` | 5 | 92% (32,333, enwikivoyage) | lacks it | lacks it | no, says so |
| `babel` | 33 | – | lacks it | lacks it | no, says so |
| `categorytree` | 33 | 2.5% (13,113, jawiktionary) | judge | same | no |
| `chart` | 33 | 0.1% (4,232, dewiki) | lacks it | lacks it | no, says so |
| `coordinates` | 18 | 87% (30,496, enwikivoyage) | lacks it | lacks it | no, says so |
| `dd2dms` | 1 | – | lacks it | lacks it | no, says so |
| `deg2dd` | 1 | – | lacks it | lacks it | no, says so |
| `geoLink` | 1 | – | lacks it | lacks it | no, says so |
| `insider` | 1 | 0.2% (86, enwikivoyage) | lacks it | lacks it | no, says so |
| `lqtpagelimit` | 2 | – | lacks it | lacks it | no, says so |
| `mentor` | 17 | – | lacks it | lacks it | no, says so |
| `related` | 16 | 2.5% (874, enwikivoyage) | lacks it | lacks it | no, says so |
| `target` | 33 | – | lacks it | lacks it | no, says so |
| `useliquidthreads` | 2 | – | lacks it | lacks it | no, says so |

### Addresses and links

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `articlepath` | 33 | – | judge | same | yes |
| `canonicalurl` | 33 | 54% (168,945, dewikisource) | judge | same | partly 4/6 |
| `canonicalurle` | 33 | <0.1% (5, jawiki) | judge | same | partly 4/6 |
| `filepath` | 33 | 39% (276,722, trwiki) | judge | same | no |
| `fullurl` | 33 | 85% (1,145,052, arwiki) | judge | same | partly 6/8 |
| `fullurle` | 33 | 2.6% (35,429, arwiki) | judge | same | partly 4/6 |
| `interlanguagelink` | 33 | <0.1% (752, enwiki) | judge | same | no |
| `interwikilink` | 33 | <0.1% (839, dewiki) | judge | same | no |
| `localurl` | 33 | 23% (72,937, dewikisource) | judge | same | partly 8/10 |
| `localurle` | 33 | <0.1% (8, bnwiki) | judge | same | partly 4/6 |
| `noexternallanglinks` | 33 | <0.1% (9, jawiki) | lacks it | lacks it | no, says so |
| `scriptpath` | 33 | <0.1% (80, jawiki) | judge | same | yes |
| `server` | 33 | 23% (72,937, dewikisource) | judge | differs 1/5 | yes |
| `servername` | 33 | 6.4% (26,272, hewiki) | judge | same | yes |
| `stylepath` | 33 | – | judge | same | no |

### Titles and namespaces

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `basepagename` | 33 | 90% (357,453, ukwikisource) | judge | same | partly 10/11, **silent** |
| `basepagenamee` | 33 | <0.1% (289, jawiki) | judge | same | partly 8/9, **silent** |
| `fullpagename` | 33 | 82% (1,095,847, arwiki) | judge | same | partly 15/16, **silent** |
| `fullpagenamee` | 33 | >99.9% (34,967, enwikivoyage) | judge | same | partly 10/11, **silent** |
| `namespace` | 33 | >99.9% (34,979, enwikivoyage) | judge | same | yes |
| `namespacee` | 33 | 8.3% (130,624, zhwiki) | judge | same | yes |
| `namespacenumber` | 33 | >99.9% (1,276,787, dewiktionary) | judge | same | yes |
| `ns` | 33 | >99.9% (34,979, enwikivoyage) | judge | same | yes |
| `nse` | 33 | – | judge | same | yes |
| `pagename` | 33 | >99.9% (1,277,125, dewiktionary) | judge | same | partly 22/23, **silent** |
| `pagenamee` | 33 | 29% (924,764, dewiki) | judge | same | partly 11/12, **silent** |
| `rootpagename` | 33 | 35% (138,552, ukwikisource) | judge | same | partly 7/8, **silent** |
| `rootpagenamee` | 33 | <0.1% (24, hiwiki) | judge | same | partly 8/9, **silent** |
| `subjectpagename` | 33 | 5.7% (182,016, dewiki) | judge | same | partly 10/11, **silent** |
| `subjectpagenamee` | 33 | 9.8% (30,763, dewikisource) | judge | same | partly 8/9, **silent** |
| `subjectspace` | 33 | 18% (31,280, hiwiki) | judge | same | yes |
| `subjectspacee` | 33 | <0.1% (6, ukwiki) | judge | same | yes |
| `subpagename` | 33 | 99.8% (23,321, bnwikisource) | judge | same | partly 12/13, **silent** |
| `subpagenamee` | 33 | <0.1% (9, bnwiki) | judge | same | partly 9/10, **silent** |
| `talkpagename` | 33 | 17% (30,516, hiwiki) | judge | same | partly 10/11, **silent** |
| `talkpagenamee` | 33 | <0.1% (457, enwiki) | judge | same | partly 8/9, **silent** |
| `talkspace` | 33 | 18% (31,250, hiwiki) | judge | same | yes |
| `talkspacee` | 33 | – | judge | same | yes |

### Languages

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `bcp47` | 33 | – | judge | same | no |
| `commaSeparatedList` | 33 | – | lacks it | lacks it | no, says so |
| `contentlanguage` | 33 | >99.9% (34,967, enwikivoyage) | judge | same | yes |
| `dir` | 33 | 0.6% (570, arwikisource) | judge | same | no |
| `directionmark` | 33 | <0.1% (1, jawiki) | judge | same | no |
| `formatnum` | 33 | 96% (1,075,819, fawiki) | judge | same | yes |
| `gender` | 33 | <0.1% (966, ukwiki) | judge | same | partly 40/72 |
| `grammar` | 33 | 1.0% (2,648, hewikisource) | judge | same | yes |
| `int` | 33 | >99.9% (846,716, plwiktionary) | judge | same | partly 1/6 |
| `isin` | 1 | 93% (32,674, enwikivoyage) | lacks it | lacks it | no, says so |
| `language` | 33 | 44% (595,207, arwiki) | judge | same | no |
| `numberofwikis` | 33 | – | lacks it | lacks it | no, says so |
| `pagelanguage` | 33 | 0.4% (1,819, hewiki) | judge | same | no |
| `plural` | 33 | 67% (20,011, crhwiki) | judge | same | yes |
| `uic` | 33 | <0.1% (1, hewiki) | lacks it | lacks it | no, says so |
| `userlanguage` | 33 | <0.1% (600, dewiki) | judge | same | no |

### Dates and times

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `calendar` | 1 | – | lacks it | lacks it | no, says so |
| `currentday` | 33 | 21% (275,892, arwiki) | judge | same | yes |
| `currentday2` | 33 | 3.8% (27,090, srwiki) | judge | same | yes |
| `currentdayname` | 33 | <0.1% (15, bnwiki) | judge | same | yes |
| `currentdow` | 33 | <0.1% (92, ukwiki) | judge | same | yes |
| `currenthour` | 33 | 0.5% (1,014, bnwiki) | judge | same | yes |
| `currentmonth` | 33 | 21% (284,690, arwiki) | judge | same | yes |
| `currentmonth1` | 33 | 0.4% (11,626, dewiki) | judge | same | yes |
| `currentmonthabbrev` | 33 | <0.1% (18, zhwiki) | judge | same | yes |
| `currentmonthname` | 33 | 17% (29,879, hiwiki) | judge | same | yes |
| `currentmonthnamegen` | 33 | 0.1% (1,567, ukwiki) | judge | same | yes |
| `currenttime` | 33 | 9.8% (30,769, dewikisource) | judge | same | yes |
| `currenttimestamp` | 33 | 2.3% (166,512, enwiki) | judge | same | yes |
| `currentweek` | 33 | <0.1% (133, enwiki) | judge | same | yes |
| `currentyear` | 33 | 33% (1,051,664, dewiki) | judge | same | yes |
| `formatdate` | 33 | 15% (1,537,580, enwiktionary) | judge | same | no |
| `localday` | 33 | 1.7% (53,000, dewiki) | judge | same | yes |
| `localday2` | 33 | 8.1% (57,786, srwiki) | judge | same | yes |
| `localdayname` | 33 | <0.1% (10, hewikisource) | judge | same | yes |
| `localdow` | 33 | – | judge | same | yes |
| `localhour` | 33 | <0.1% (1, thwiki) | judge | same | yes |
| `localmonth` | 33 | 8.1% (57,793, srwiki) | judge | same | yes |
| `localmonth1` | 33 | 0.9% (6,579, srwiki) | judge | same | yes |
| `localmonthabbrev` | 33 | – | judge | same | yes |
| `localmonthname` | 33 | 0.2% (6,464, dewiki) | judge | same | yes |
| `localmonthnamegen` | 33 | <0.1% (7, ukwiki) | judge | same | yes |
| `localtime` | 33 | <0.1% (3, dewiki) | judge | same | yes |
| `localtimestamp` | 33 | <0.1% (610, dewiki) | judge | same | yes |
| `localweek` | 33 | <0.1% (73, enwiki) | judge | same | yes |
| `localyear` | 33 | 8.7% (61,950, srwiki) | judge | same | yes |
| `time` | 33 | 68% (1,037,697, jawiki) | judge | same | partly 86/96 |
| `timef` | 33 | <0.1% (1, thwiki) | judge | same | yes |
| `timefl` | 33 | 1.3% (41,329, dewiki) | judge | same | yes |
| `timel` | 33 | 44% (1,398,868, dewiki) | judge | same | yes |

### The page and its revision

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `cascadingsources` | 33 | – | judge | same | no |
| `categorysort` | 33 | – | judge | same | no |
| `contentmodel` | 33 | – | judge | same | no |
| `defaultsort` | 33 | >99.9% (10,486,159, enwiktionary) | judge | differs 1/3 | yes |
| `displaytitle` | 33 | >99.9% (10,483,094, enwiktionary) | judge | same | partly 3/4 |
| `pageid` | 33 | 0.8% (24,124, dewiki) | judge | same | no |
| `pagesize` | 33 | 29% (456,270, zhwiki) | judge | same | no |
| `pendingchangelevel` | 4 | <0.1% (60, hiwiki) | lacks it | lacks it | no, says so |
| `protectionexpiry` | 33 | 0.9% (13,932, jawiki) | judge | same | no |
| `protectionlevel` | 33 | 90% (356,062, ukwikisource) | judge | same | no |
| `revisionday` | 33 | 0.3% (4,640, jawiki) | judge | same | no |
| `revisionday2` | 33 | 13% (39,333, dewikisource) | judge | same | no |
| `revisionid` | 33 | 100% (10,486,259, enwiktionary) | judge | same | partly 3/4 |
| `revisionmonth` | 33 | 13% (39,333, dewikisource) | judge | same | no |
| `revisionmonth1` | 33 | <0.1% (5, dewikisource) | judge | same | no |
| `revisionsize` | 33 | 67% (20,007, crhwiki) | judge | differs 3/5 | no |
| `revisiontimestamp` | 33 | 0.8% (3,370, hewiki) | judge | same | no |
| `revisionuser` | 33 | 0.2% (308, bnwiki) | judge | same | no |
| `revisionyear` | 33 | 13% (39,338, dewikisource) | judge | same | no |
| `shortdesc` | 1 | 94% (6,861,566, enwiki) | lacks it | lacks it | no, says so |
| `translatablepage` | 4 | – | lacks it | lacks it | no, says so |
| `translation` | 4 | – | lacks it | lacks it | no, says so |

### The wiki

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `currentversion` | 33 | <0.1% (1, bnwiki) | judge | same | no |
| `numberingroup` | 33 | <0.1% (1, arwiki) | judge | same | no |
| `numberofactiveusers` | 33 | <0.1% (3, bnwiki) | judge | same | no |
| `numberofadmins` | 33 | <0.1% (3, bnwiki) | judge | same | no |
| `numberofarticles` | 33 | <0.1% (142, fawiki) | judge | same | no |
| `numberofedits` | 33 | <0.1% (2, bnwiki) | judge | same | no |
| `numberoffiles` | 33 | <0.1% (141, fawiki) | judge | same | no |
| `numberofpages` | 33 | <0.1% (5,595, enwiki) | judge | same | no |
| `numberofusers` | 33 | <0.1% (141, fawiki) | judge | same | no |
| `pagesincategory` | 33 | 92% (32,333, enwikivoyage) | judge | same | no |
| `sitename` | 33 | 0.8% (55,928, enwiki) | judge | same | yes |

### Conditions and calculation

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `expr` | 33 | 93% (290,385, dewikisource) | judge | same | yes |
| `if` | 33 | 100% (1,277,130, dewiktionary) | judge | same | yes |
| `ifeq` | 33 | >99.9% (846,748, plwiktionary) | judge | same | yes |
| `iferror` | 33 | 96% (1,289,793, arwiki) | judge | same | yes |
| `ifexist` | 33 | >99.9% (846,748, plwiktionary) | judge | same | partly 6/7 |
| `ifexpr` | 33 | 99.4% (7,225,017, enwiki) | judge | same | yes |
| `switch` | 33 | >99.9% (846,748, plwiktionary) | judge | same | yes |

### Modules and Wikidata

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `invoke` | 33 | 100% (10,486,259, enwiktionary) | judge | same | partly 832/850, **silent** |
| `property` | 33 | >99.9% (34,967, enwikivoyage) | judge | not measured | yes |
| `statements` | 33 | 36% (516,275, ukwiki) | judge | not measured | yes |
| `wbreponame` | 33 | – | judge | not measured | not measured |

### Parts of other pages

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `lst` | 33 | 50% (138,628, hewikisource) | lacks it | lacks it | no, says so |
| `lsth` | 33 | 0.2% (16,851, enwiktionary) | lacks it | lacks it | no, says so |
| `lstx` | 33 | 1.4% (3,955, hewikisource) | lacks it | lacks it | no, says so |

### Switches

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `archivedtalk` | 33 | – | lacks it | lacks it | not measured |
| `disambiguation` | 33 | 12% (374,273, dewiki) | lacks it | lacks it | not measured |
| `expectedUnconnectedPage` | 33 | 0.2% (2,765, jawiki) | lacks it | lacks it | not measured |
| `expectshortpage` | 33 | 12% (377,842, dewiki) | judge | same | yes |
| `expectunusedcategory` | 33 | – | judge | same | yes |
| `expectunusedtemplate` | 33 | 1.8% (55,656, dewiki) | judge | same | yes |
| `expectwithoutscans` | 7 | 2.8% (8,831, dewikisource) | lacks it | lacks it | not measured |
| `forcetoc` | 33 | <0.1% (4,566, enwiktionary) | judge | same | yes |
| `hiddencat` | 33 | <0.1% (67, hewikisource) | judge | same | yes |
| `index` | 33 | <0.1% (231, trwiki) | judge | same | yes |
| `newsectionlink` | 33 | <0.1% (606, dewiki) | judge | same | yes |
| `nocontentconvert` | 33 | <0.1% (2, crhwiki) | judge | same | yes |
| `noeditsection` | 33 | 96% (89,632, arwikisource) | judge | same | yes |
| `nogallery` | 33 | <0.1% (4, trwiki) | judge | same | yes |
| `noglobal` | 33 | – | lacks it | lacks it | not measured |
| `noindex` | 33 | 0.3% (506, hiwiki) | judge | same | yes |
| `nomediaviewercarousel` | 33 | <0.1% (2,156, enwiki) | lacks it | lacks it | not measured |
| `nonewsectionlink` | 33 | <0.1% (600, dewiki) | judge | same | yes |
| `notalk` | 33 | <0.1% (2, ukwiktionary) | lacks it | lacks it | not measured |
| `notitleconvert` | 33 | 6.0% (178,029, zhwiktionary) | judge | same | yes |
| `notoc` | 33 | 12% (33,969, hewikisource) | judge | same | yes |
| `staticredirect` | 33 | <0.1% (3, thwiki) | judge | same | yes |
| `toc` | 33 | 11% (2,479, bnwikisource) | judge | same text 1/3 | yes |
