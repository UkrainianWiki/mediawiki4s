# What our wikitext modules support

Written by `parser-features/make.py`: change what it reads, not this page ([how](../parser-features/README.md)). Every figure is in [parser-features.json](parser-features.json).

Every tag, parser function, variable and behaviour switch that 33 of Wikimedia's wikis have, and whether `mediawiki4s-wikitext` and the modules on it give what MediaWiki gives, for made-up cases and for the pages that the tests of our modules have.

| State | Names | Meaning |
| --- | --- | --- |
| yes | 91 | every answer is MediaWiki's, to the character for the made-up cases ([how the others are compared](#the-pages-of-our-tests)) |
| partly n/m | 27 | n of m answers are |
| no | 54 | none is |
| no, says so | 50 | the judge lacks the name, so nothing was compared; we tell that we lack it |
| not measured | 7 | no judge and we tell nothing, or fewer than 3 cases |

**Silent** is an answer that is not MediaWiki's while we tell no problem. All others that differ are told (`Problem`), so a caller knows of them.

What the page does not say is that a name is right in every case. A "yes" stands for its cases, at least 3, asked on a Ukrainian and partly on an English wiki. A case in which MediaWiki does not run the name and leaves its call in the text is a control: it counts only when we differ. The numbers of a wiki (`numberofedits`) were asked of an empty one.

Of a switch, "yes" means that it is taken out of the text, that the page looks the same, and that `Rendered.switches` tells of it. Some change nothing in the page itself (`noindex`, `hiddencat`, `nogallery`, `newsectionlink`): what the wiki does with them is left to the caller.

## How it was measured

- **The names** are those that 33 wikis told of themselves on 2026-12-29, with MediaWiki 1.48.0-wmf.9.
- **The judge** is MediaWiki 1.47.1 in a container without network, set up by [wikitext-truth.sh](../scripts/wikitext-truth.sh). It is older than the wikis' own, so a name may do something newer there.
- **MediaWiki has two parsers**, and each has its column. **Classic** is the judge: our modules make its HTML, and the API's `parse` gives it on Wikimedia's wikis unless asked otherwise. **Parsoid** is the default for pages since 1.47, and what [most readers of Wikimedia's wikis](https://www.mediawiki.org/wiki/Parsoid/Parser_Unification/Updates) get. Its page of each made-up case is compared with the classic one, in the same wiki. Ours is not compared with Parsoid's.
- **Its extensions:** CategoryTree, Cite, cldr 4.17.0, ImageMap, InputBox 0.3.0, JsonConfig 1.2.0, Math, ParserFunctions 1.6.1, Poem, Scribunto, SyntaxHighlight 2.0, TemplateData 0.2.0, TemplateStyles 1.0. They are those of MediaWiki's image but for three, each at a commit of its branch REL1_47: cldr `a9b93c495`, JsonConfig `b75e25042`, Scribunto `dd9f03d3c`. The image has an older Scribunto, and no cldr and no JsonConfig.
- **Its settings** are MediaWiki's defaults for a Ukrainian wiki, and for footnotes those of Cite itself: a list may stand in columns, and no note gives only a part of another. Most Wikipedias have both the other way round. Six groups of notes (`lower-alpha` and its like) have labels of their own. Some of the saved pages have a list as Wikipedias show it; none of the made-up cases has.

### The pages of our tests

The tests of our modules have 5179 pages with MediaWiki's answers. One counts for a name when it and the templates that it calls use this name and no other: 2283 do. The 2896 others use several names or none. How many of these differ from MediaWiki's: 2, of which 1 silently ([listed](#silent-differences)).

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

How much the names are used is counted over whole dumps, of the run 20261201: every page of a wiki's content namespaces that is no redirect. Counted are 11 of 30 wikis; still to come: ukwiki, enwiki, dewiki, hewiki, arwiki, fawiki, jawiki, zhwiki, bnwiki, thwiki, srwiki, trwiki, zhwiktionary, frwiktionary, enwiktionary, hewikisource, dewikisource, frwikisource, enwikisource.

A page uses a name when its own text has it, or the text of a template or module that it transcludes, which the wiki's table `templatelinks` tells. So a share is **the most that can be**: a template may never reach the branch in which the name stands. It is too low for a name that a template or a module puts together. Of a module's text the names count that stand there as plain strings, and the libraries of extensions (`mw.wikibase`).

On a Wikisource the works are counted and not their scanned pages; a work uses what the scans have that it shows.

Each share stands with its number of pages and its wiki, and it is the largest of any wiki of the project. Shares are never added up.

### Lacking or not measured

| Name | Kind | Wikipedias | Wiktionaries | Wikisources | Wikivoyage | Used on | State | What we tell |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `mw.wikibase` | Lua library | 88% (26,421, crhwiki) | >99.9% (1,276,778, dewiktionary) | 97% (22,707, bnwikisource) | >99.9% (34,970, enwikivoyage) | 11 | no, says so | `NoLuaLibrary:mw.wikibase` |
| `indicator` | tag | 71% (21,356, crhwiki) | <0.1% (4, plwiktionary) | 66% (15,333, bnwikisource) | >99.9% (34,967, enwikivoyage) | 6 | no | `NoTag:indicator` |
| `property` | function or variable | 87% (26,197, crhwiki) | – | 39% (154,894, ukwikisource) | >99.9% (34,967, enwikivoyage) | 6 | no, says so | `NoFunction:property` |
| `isin` | function or variable | – | – | – | 93% (32,674, enwikivoyage) | 1 | no, says so | `NoFunction:isin` |
| `assessment` | function or variable | – | – | – | 92% (32,333, enwikivoyage) | 1 | no, says so | `NoFunction:assessment` |
| `pagesincategory` | function or variable | <0.1% (2, hiwiki) | <0.1% (37, plwiktionary) | 11% (2,475, bnwikisource) | 92% (32,333, enwikivoyage) | 5 | no | `NoFunction:pagesincategory` |
| `protectionlevel` | function or variable | <0.1% (68, hiwiki) | – | 90% (356,062, ukwikisource) | – | 4 | no | `NoFunction:protectionlevel` |
| `math` | tag | 87% (26,213, crhwiki) | <0.1% (449, jawiktionary) | 0.6% (149, bnwikisource) | 1.2% (428, enwikivoyage) | 11 | no | `NoTag:math` |
| `coordinates` | function or variable | 71% (21,148, crhwiki) | – | – | 87% (30,496, enwikivoyage) | 3 | no, says so | `NoFunction:coordinates` |
| `pages` | tag | – | – | 87% (20,232, bnwikisource) | – | 3 | no, says so | `NoTag:pages` |
| `maplink` | tag | 71% (21,148, crhwiki) | – | – | 84% (29,551, enwikivoyage) | 3 | no, says so | `NoTag:maplink` |
| `imagemap` | tag | 67% (20,024, crhwiki) | <0.1% (11, ukwiktionary) | <0.1% (43, arwikisource) | <0.1% (14, enwikivoyage) | 8 | no | `NoTag:imagemap` |
| `revisionsize` | function or variable | 67% (20,007, crhwiki) | – | – | – | 1 | no | `NoVariable:revisionsize` |
| `poem` | tag | <0.1% (171, hiwiki) | – | 49% (11,542, bnwikisource) | <0.1% (2, enwikivoyage) | 7 | no | `NoTag:poem` |
| `section` | tag | <0.1% (37, hiwiki) | <0.1% (6, jawiktionary) | 45% (10,611, bnwikisource) | – | 6 | no, says so | `NoTag:section` |
| `phonos` | tag | 0.1% (245, hiwiki) | 39% (329,400, plwiktionary) | – | <0.1% (1, enwikivoyage) | 3 | no, says so | `NoTag:phonos` |
| `statements` | function or variable | <0.1% (33, hiwiki) | – | 35% (139,796, ukwikisource) | – | 3 | no, says so | `NoFunction:statements` |
| `syntaxhighlight` | tag | 0.4% (649, hiwiki) | 34% (177,236, jawiktionary) | – | – | 4 | no | `NoTag:syntaxhighlight` |
| `language` | function or variable | 0.2% (325, hiwiki) | 29% (18,144, ukwiktionary) | <0.1% (5, arwikisource) | – | 6 | no | `NoFunction:language` |
| `isbn` | function or variable | – | 24% (200,453, plwiktionary) | – | – | 2 | no | `NoFunction:isbn` |
| `mapframe` | tag | 0.5% (147, crhwiki) | <0.1% (10, dewiktionary) | 11% (2,475, bnwikisource) | 0.2% (53, enwikivoyage) | 7 | no, says so | `NoTag:mapframe` |
| `disambiguation` | switch | 2.8% (5,735, kawiki) | – | 2.9% (671, bnwikisource) | 6.5% (2,268, enwikivoyage) | 6 | not measured | – |
| `graph` | tag | 5.8% (1,731, crhwiki) | – | – | – | 3 | no, says so | `NoTag:graph` |
| `inputbox` | tag | <0.1% (21, hiwiki) | <0.1% (47, jawiktionary) | 3.0% (691, bnwikisource) | <0.1% (5, enwikivoyage) | 9 | no | `NoTag:inputbox` |
| `categorytree` | function or variable | – | 2.5% (13,113, jawiktionary) | <0.1% (27, ukwikisource) | – | 2 | no | `NoFunction:categorytree` |
| `related` | function or variable | – | – | – | 2.5% (874, enwikivoyage) | 1 | no, says so | `NoFunction:related` |
| `filepath` | function or variable | 1.8% (3,180, hiwiki) | – | – | – | 2 | no | `NoFunction:filepath` |
| `pageid` | function or variable | – | – | 0.6% (2,482, ukwikisource) | – | 2 | no | `NoFunction:pageid`, `NoVariable:pageid` |
| `dir` | function or variable | – | – | 0.6% (570, arwikisource) | – | 1 | no | `NoFunction:dir` |
| `lst` | function or variable | <0.1% (3, hiwiki) | <0.1% (6, jawiktionary) | 0.5% (2,174, ukwikisource) | – | 4 | no, says so | `NoFunction:lst` |
| `formatdate` | function or variable | <0.1% (28, kawiki) | 0.5% (2,630, jawiktionary) | – | <0.1% (1, enwikivoyage) | 4 | no | `NoFunction:formatdate` |
| `templatedata` | tag | 0.4% (643, hiwiki) | – | – | – | 1 | no | `NoTag:templatedata` |
| `expectwithoutscans` | switch | – | – | 0.3% (1,246, ukwikisource) | – | 1 | not measured | – |
| `pagesize` | function or variable | <0.1% (38, hiwiki) | 0.3% (1,449, jawiktionary) | – | – | 2 | no | `NoFunction:pagesize` |
| `hiero` | tag | 0.2% (503, kawiki) | <0.1% (90, jawiktionary) | – | – | 5 | no, says so | `NoTag:hiero` |
| `insider` | function or variable | – | – | – | 0.2% (86, enwikivoyage) | 1 | no, says so | `NoFunction:insider` |
| `chem` | tag | 0.2% (366, kawiki) | <0.1% (1, jawiktionary) | – | – | 3 | no | `NoTag:chem` |
| `timeline` | tag | 0.1% (209, hiwiki) | <0.1% (13, plwiktionary) | – | – | 4 | no, says so | `NoTag:timeline` |
| `source` | tag | <0.1% (49, kawiki) | – | 0.1% (102, arwikisource) | – | 2 | no | `NoTag:source` |
| `lsth` | function or variable | <0.1% (201, kawiki) | – | – | <0.1% (2, enwikivoyage) | 3 | no, says so | `NoFunction:lsth` |
| `categorytree` | tag | – | – | <0.1% (4, arwikisource) | <0.1% (24, enwikivoyage) | 2 | no | `NoTag:categorytree` |
| `revisiontimestamp` | function or variable | <0.1% (103, hiwiki) | – | – | – | 2 | no | `NoFunction:revisiontimestamp`, `NoVariable:revisiontimestamp` |
| `revisionuser` | function or variable | <0.1% (98, hiwiki) | – | – | – | 1 | no | `NoFunction:revisionuser`, `NoVariable:revisionuser` |
| `mw.ext.TemplateStyles` | Lua library | – | <0.1% (34, ukwiktionary) | – | – | 1 | no, says so | `NoLuaLibrary:mw.ext.TemplateStyles` |
| `mw.ext.FlaggedRevs` | Lua library | <0.1% (89, hiwiki) | – | – | – | 1 | no, says so | `NoLuaLibrary:mw.ext.FlaggedRevs` |
| `mw.ext.TitleBlacklist` | Lua library | <0.1% (89, hiwiki) | – | – | – | 1 | no, says so | `NoLuaLibrary:mw.ext.TitleBlacklist` |
| `protectionexpiry` | function or variable | <0.1% (89, hiwiki) | – | – | – | 1 | no | `NoFunction:protectionexpiry` |
| `pendingchangelevel` | function or variable | <0.1% (60, hiwiki) | – | – | – | 1 | no, says so | `NoVariable:pendingchangelevel` |
| `score` | tag | <0.1% (10, kawiki) | <0.1% (66, jawiktionary) | <0.1% (130, ukwikisource) | – | 6 | no, says so | `NoTag:score` |
| `revisionday` | function or variable | <0.1% (1, hiwiki) | – | – | <0.1% (6, enwikivoyage) | 2 | no | `NoFunction:revisionday`, `NoVariable:revisionday` |
| `revisionmonth` | function or variable | <0.1% (1, hiwiki) | – | – | <0.1% (6, enwikivoyage) | 2 | no | `NoFunction:revisionmonth`, `NoVariable:revisionmonth` |
| `revisionyear` | function or variable | <0.1% (1, hiwiki) | – | – | <0.1% (6, enwikivoyage) | 2 | no | `NoFunction:revisionyear`, `NoVariable:revisionyear` |
| `numberofarticles` | function or variable | <0.1% (3, crhwiki) | <0.1% (2, ukwiktionary) | <0.1% (3, arwikisource) | <0.1% (1, enwikivoyage) | 7 | no | `NoFunction:numberofarticles`, `NoVariable:numberofarticles` |
| `mw.ext.proofreadPage` | Lua library | – | – | <0.1% (7, arwikisource) | – | 1 | no, says so | `NoLuaLibrary:mw.ext.proofreadPage` |
| `ce` | tag | <0.1% (7, kawiki) | – | – | – | 1 | no | `NoTag:ce` |
| `notalk` | switch | – | <0.1% (2, ukwiktionary) | – | – | 1 | not measured | – |
| `numberofusers` | function or variable | <0.1% (2, hiwiki) | – | – | – | 1 | no | `NoFunction:numberofusers`, `NoVariable:numberofusers` |
| `noexternallanglinks` | function or variable | <0.1% (1, hiwiki) | – | – | – | 1 | no, says so | `NoVariable:noexternallanglinks` |
| `lstx` | function or variable | – | – | <0.1% (1, ukwikisource) | – | 1 | no, says so | `NoFunction:lstx` |
| `numberofpages` | function or variable | – | – | <0.1% (1, ukwikisource) | – | 1 | no | `NoFunction:numberofpages`, `NoVariable:numberofpages` |
| `PAGEBANNER` | function or variable | – | – | – | – | – | no, says so | `NoFunction:PAGEBANNER` |
| `abschnitt` | tag | – | – | – | – | – | no, says so | `NoTag:abschnitt` |
| `archivedtalk` | switch | – | – | – | – | – | not measured | – |
| `article-guidance` | tag | – | – | – | – | – | no, says so | `NoTag:article-guidance` |
| `babel` | function or variable | – | – | – | – | – | no, says so | `NoFunction:babel` |
| `bcp47` | function or variable | – | – | – | – | – | no | `NoFunction:bcp47` |
| `bidi` | function or variable | – | – | – | – | – | no | `NoFunction:bidi` |
| `calendar` | function or variable | – | – | – | – | – | no, says so | `NoFunction:calendar` |
| `cascadingsources` | function or variable | – | – | – | – | – | no | `NoFunction:cascadingsources`, `NoVariable:cascadingsources` |
| `categorysort` | function or variable | – | – | – | – | – | no | `NoFunction:categorysort` |
| `charinsert` | tag | – | – | – | – | – | no, says so | `NoTag:charinsert` |
| `chart` | function or variable | – | – | – | – | – | no, says so | `NoFunction:chart` |
| `commaSeparatedList` | function or variable | – | – | – | – | – | no, says so | `NoFunction:commaSeparatedList` |
| `contentmodel` | function or variable | – | – | – | – | – | no | `NoFunction:contentmodel` |
| `currentversion` | function or variable | – | – | – | – | – | no | `NoVariable:currentversion` |
| `dd2dms` | function or variable | – | – | – | – | – | no, says so | `NoFunction:dd2dms` |
| `deg2dd` | function or variable | – | – | – | – | – | no, says so | `NoFunction:deg2dd` |
| `directionmark` | function or variable | – | – | – | – | – | no | `NoVariable:directionmark` |
| `dynamicpagelist` | tag | – | – | – | – | – | no, says so | `NoTag:dynamicpagelist` |
| `expectedUnconnectedPage` | switch | – | – | – | – | – | not measured | – |
| `formal` | function or variable | – | – | – | – | – | no | `NoFunction:formal` |
| `geoLink` | function or variable | – | – | – | – | – | no, says so | `NoFunction:geoLink` |
| `interlanguagelink` | function or variable | – | – | – | – | – | no | `NoFunction:interlanguagelink` |
| `interwikilink` | function or variable | – | – | – | – | – | no | `NoFunction:interwikilink` |
| `langconvert` | tag | – | – | – | – | – | no | `NoTag:langconvert` |
| `languages` | tag | – | – | – | – | – | no, says so | `NoTag:languages` |
| `lqtpagelimit` | function or variable | – | – | – | – | – | no, says so | `NoFunction:lqtpagelimit` |
| `mentor` | function or variable | – | – | – | – | – | no, says so | `NoFunction:mentor` |
| `noglobal` | switch | – | – | – | – | – | not measured | – |
| `nomediaviewercarousel` | switch | – | – | – | – | – | not measured | – |
| `numberingroup` | function or variable | – | – | – | – | – | no | `NoFunction:numberingroup` |
| `numberofactiveusers` | function or variable | – | – | – | – | – | no | `NoFunction:numberofactiveusers`, `NoVariable:numberofactiveusers` |
| `numberofadmins` | function or variable | – | – | – | – | – | no | `NoFunction:numberofadmins`, `NoVariable:numberofadmins` |
| `numberofedits` | function or variable | – | – | – | – | – | no | `NoFunction:numberofedits`, `NoVariable:numberofedits` |
| `numberoffiles` | function or variable | – | – | – | – | – | no | `NoFunction:numberoffiles`, `NoVariable:numberoffiles` |
| `numberofwikis` | function or variable | – | – | – | – | – | no, says so | `NoVariable:numberofwikis` |
| `page-collection` | tag | – | – | – | – | – | no, says so | `NoTag:page-collection` |
| `pagelanguage` | function or variable | – | – | – | – | – | no | `NoVariable:pagelanguage` |
| `pagelist` | tag | – | – | – | – | 1 | no, says so | `NoTag:pagelist` |
| `pagequality` | tag | – | – | – | – | 3 | no, says so | `NoTag:pagequality` |
| `quiz` | tag | – | – | – | – | – | no, says so | `NoTag:quiz` |
| `revisionday2` | function or variable | – | – | – | – | – | no | `NoFunction:revisionday2`, `NoVariable:revisionday2` |
| `revisionmonth1` | function or variable | – | – | – | – | – | no | `NoFunction:revisionmonth1`, `NoVariable:revisionmonth1` |
| `rss` | tag | – | – | – | – | – | no, says so | `NoTag:rss` |
| `shortdesc` | function or variable | – | – | – | – | – | no, says so | `NoFunction:shortdesc` |
| `special` | function or variable | – | – | – | – | – | no | `NoFunction:special` |
| `speciale` | function or variable | – | – | – | – | – | no | `NoFunction:speciale` |
| `stylepath` | function or variable | – | – | – | – | – | no | `NoVariable:stylepath` |
| `target` | function or variable | – | – | – | – | – | no, says so | `NoFunction:target` |
| `translatablepage` | function or variable | – | – | – | – | – | no, says so | `NoVariable:translatablepage` |
| `translation` | function or variable | – | – | – | – | – | no, says so | `NoFunction:translation` |
| `uic` | function or variable | – | – | – | – | – | no, says so | `NoFunction:uic` |
| `useliquidthreads` | function or variable | – | – | – | – | – | no, says so | `NoFunction:useliquidthreads` |
| `userlanguage` | function or variable | – | – | – | – | – | no | `NoVariable:userlanguage` |
| `wbreponame` | function or variable | – | – | – | – | – | no, says so | `NoVariable:wbreponame` |
| `קטע` | tag | – | – | – | – | – | no, says so | `NoTag:קטע` |

### Right in part

| Name | Kind | Wikipedias | Wiktionaries | Wikisources | Wikivoyage | Used on | State | What we tell |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `invoke` | function or variable | 90% (158,976, hiwiki) | >99.9% (846,748, plwiktionary) | 100% (23,378, bnwikisource) | >99.9% (34,970, enwikivoyage) | 11 | partly 832/850, **silent** | `MessageNotKnown:x{{C}}`, `MessageNotKnown:zz-nothing`, `NoLanguage:en`, `NoLuaFunction:mw.language:formatDuration`, `NoLuaFunction:mw.title.new(id)`, `SpecialPage:Нема` |
| `ifexist` | function or variable | 72% (21,536, crhwiki) | >99.9% (846,748, plwiktionary) | 90% (357,233, ukwikisource) | 94% (32,801, enwikivoyage) | 11 | partly 6/7 | `SpecialPage:Version` |
| `pagename` | function or variable | 88% (26,332, crhwiki) | >99.9% (1,277,125, dewiktionary) | 91% (363,701, ukwikisource) | 94% (32,795, enwikivoyage) | 11 | partly 22/23, **silent** | – |
| `int` | function or variable | 44% (77,321, hiwiki) | >99.9% (846,716, plwiktionary) | 95% (88,763, arwikisource) | 83% (28,952, enwikivoyage) | 10 | partly 1/6 | `MessageNotKnown:edit`, `MessageNotKnown:немає_такого` |
| `fullpagenamee` | function or variable | 30% (60,192, kawiki) | 0.4% (2,013, jawiktionary) | – | >99.9% (34,967, enwikivoyage) | 5 | partly 10/11, **silent** | – |
| `subpagename` | function or variable | 51% (90,482, hiwiki) | 6.5% (4,118, ukwiktionary) | 99.8% (23,321, bnwikisource) | 67% (23,375, enwikivoyage) | 9 | partly 12/13, **silent** | – |
| `revisionid` | function or variable | 62% (109,610, hiwiki) | <0.1% (179, dewiktionary) | 95% (89,095, arwikisource) | 84% (29,467, enwikivoyage) | 9 | partly 3/4 | `NoVariable:revisionid` |
| `basepagename` | function or variable | 24% (42,999, hiwiki) | 0.2% (1,598, plwiktionary) | 90% (357,453, ukwikisource) | 2.1% (733, enwikivoyage) | 9 | partly 10/11, **silent** | – |
| `displaytitle` | function or variable | 7.1% (14,294, kawiki) | 68% (351,195, jawiktionary) | 1.9% (7,498, ukwikisource) | <0.1% (9, enwikivoyage) | 8 | partly 3/4 | `NoFunction:displaytitle` |
| `fullpagename` | function or variable | 29% (59,088, kawiki) | 14% (175,874, dewiktionary) | 56% (220,791, ukwikisource) | <0.1% (8, enwikivoyage) | 11 | partly 15/16, **silent** | – |
| `fullurl` | function or variable | 38% (77,308, kawiki) | 26% (330,562, dewiktionary) | <0.1% (33, arwikisource) | <0.1% (7, enwikivoyage) | 10 | partly 6/8 | `OtherWiki:de`, `OtherWiki:near` |
| `rootpagename` | function or variable | <0.1% (1, crhwiki) | – | 35% (138,552, ukwikisource) | – | 4 | partly 7/8, **silent** | – |
| `talkpagename` | function or variable | 17% (30,516, hiwiki) | <0.1% (241, jawiktionary) | 0.6% (588, arwikisource) | – | 8 | partly 10/11, **silent** | – |
| `time` | function or variable | 8.8% (2,641, crhwiki) | 1.8% (9,302, jawiktionary) | 13% (3,070, bnwikisource) | 2.9% (1,013, enwikivoyage) | 9 | partly 86/96 | `NoFunction:time` |
| `localurl` | function or variable | 11% (22,804, kawiki) | 0.7% (420, ukwiktionary) | – | – | 6 | partly 8/10 | `OtherWiki:de`, `OtherWiki:near` |
| `pagenamee` | function or variable | 1.7% (3,421, kawiki) | <0.1% (345, dewiktionary) | <0.1% (1, arwikisource) | – | 4 | partly 11/12, **silent** | – |
| `subjectpagename` | function or variable | <0.1% (39, hiwiki) | – | – | – | 2 | partly 10/11, **silent** | – |
| `basepagenamee` | function or variable | <0.1% (24, hiwiki) | – | – | – | 2 | partly 8/9, **silent** | – |
| `rootpagenamee` | function or variable | <0.1% (24, hiwiki) | – | – | – | 1 | partly 8/9, **silent** | – |
| `fullurle` | function or variable | – | <0.1% (50, jawiktionary) | <0.1% (5, arwikisource) | – | 2 | partly 4/6 | `OtherWiki:de`, `OtherWiki:near` |
| `localurle` | function or variable | <0.1% (4, hiwiki) | – | – | – | 1 | partly 4/6 | `OtherWiki:de`, `OtherWiki:near` |
| `subjectpagenamee` | function or variable | <0.1% (2, hiwiki) | – | – | – | 1 | partly 8/9, **silent** | – |
| `talkpagenamee` | function or variable | <0.1% (1, kawiki) | – | – | – | 1 | partly 8/9, **silent** | – |
| `canonicalurl` | function or variable | – | – | – | – | – | partly 4/6 | `OtherWiki:de`, `OtherWiki:near` |
| `canonicalurle` | function or variable | – | – | – | – | – | partly 4/6 | `OtherWiki:de`, `OtherWiki:near` |
| `gender` | function or variable | – | – | – | – | – | partly 40/72 | `NoFunction:gender` |
| `subpagenamee` | function or variable | – | – | – | – | – | partly 9/10, **silent** | – |

### The most used gaps of each wiki

Of what is lacking or not measured, the names that most pages of the wiki use.

| Wiki | Pages | Gaps |
| --- | --- | --- |
| hiwiki | 176,320 | `mw.wikibase` 55%, `coordinates` 16%, `property` 5.1%, `indicator` 2.0%, `math` 1.9% |
| kawiki | 202,490 | `mw.wikibase` 59%, `property` 54%, `disambiguation` 2.8%, `imagemap` 0.8%, `math` 0.4% |
| crhwiki | 29,977 | `mw.wikibase` 88%, `math` 87%, `property` 87%, `indicator` 71%, `coordinates` 71% |
| ukwiktionary | 63,593 | `language` 29%, `mw.wikibase` 16%, `mw.ext.TemplateStyles` <0.1%, `imagemap` <0.1%, `syntaxhighlight` <0.1% |
| plwiktionary | 846,750 | `phonos` 39%, `isbn` 24%, `mw.wikibase` 0.4%, `math` <0.1%, `inputbox` <0.1% |
| jawiktionary | 514,585 | `mw.wikibase` 81%, `syntaxhighlight` 34%, `categorytree` 2.5%, `language` 0.8%, `formatdate` 0.5% |
| dewiktionary | 1,277,130 | `mw.wikibase` >99.9%, `isbn` 14%, `math` <0.1%, `hiero` <0.1%, `mapframe` <0.1% |
| ukwikisource | 397,513 | `protectionlevel` 90%, `mw.wikibase` 45%, `property` 39%, `statements` 35%, `pages` 35% |
| arwikisource | 93,375 | `mw.wikibase` 96%, `pages` 11%, `section` 9.6%, `indicator` 7.6%, `dir` 0.6% |
| bnwikisource | 23,378 | `mw.wikibase` 97%, `pages` 87%, `indicator` 66%, `poem` 49%, `section` 45% |
| enwikivoyage | 34,980 | `mw.wikibase` >99.9%, `indicator` >99.9%, `property` >99.9%, `isin` 93%, `assessment` 92% |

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

## All names

### Tags

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `abschnitt` | 3 | – | lacks it | lacks it | no, says so |
| `article-guidance` | 15 | – | lacks it | lacks it | no, says so |
| `categorytree` | 33 | <0.1% (24, enwikivoyage) | judge | same text 1/3 | no |
| `ce` | 33 | <0.1% (7, kawiki) | judge | same | no |
| `charinsert` | 33 | – | lacks it | lacks it | no, says so |
| `chem` | 33 | 0.2% (366, kawiki) | judge | same | no |
| `dynamicpagelist` | 7 | – | lacks it | lacks it | no, says so |
| `gallery` | 33 | 2.6% (5,234, kawiki) | judge | same | yes |
| `graph` | 33 | 5.8% (1,731, crhwiki) | lacks it | lacks it | no, says so |
| `hiero` | 33 | 0.2% (503, kawiki) | lacks it | lacks it | no, says so |
| `imagemap` | 33 | 67% (20,024, crhwiki) | judge | same text 3/3 | no |
| `indicator` | 33 | >99.9% (34,967, enwikivoyage) | judge | same text 1/3 | no |
| `inputbox` | 33 | 3.0% (691, bnwikisource) | judge | same | no |
| `langconvert` | 33 | – | judge | same | no |
| `languages` | 4 | – | lacks it | lacks it | no, says so |
| `mapframe` | 33 | 11% (2,475, bnwikisource) | lacks it | lacks it | no, says so |
| `maplink` | 33 | 84% (29,551, enwikivoyage) | lacks it | lacks it | no, says so |
| `math` | 33 | 87% (26,213, crhwiki) | judge | same | no |
| `nowiki` | 33 | 83% (705,450, plwiktionary) | judge | same | yes |
| `page-collection` | 33 | – | lacks it | lacks it | no, says so |
| `pagelist` | 7 | – | lacks it | lacks it | no, says so |
| `pagequality` | 7 | – | lacks it | lacks it | no, says so |
| `pages` | 7 | 87% (20,232, bnwikisource) | lacks it | lacks it | no, says so |
| `phonos` | 33 | 39% (329,400, plwiktionary) | lacks it | lacks it | no, says so |
| `poem` | 33 | 49% (11,542, bnwikisource) | judge | same | no |
| `pre` | 33 | <0.1% (57, hiwiki) | judge | same | yes |
| `quiz` | 3 | – | lacks it | lacks it | no, says so |
| `ref` | 33 | >99.9% (34,966, enwikivoyage) | judge | differs 1/4 | yes |
| `references` | 33 | 60% (105,147, hiwiki) | judge | same text 3/3 | yes |
| `rss` | 1 | – | lacks it | lacks it | no, says so |
| `score` | 33 | <0.1% (130, ukwikisource) | lacks it | lacks it | no, says so |
| `section` | 33 | 45% (10,611, bnwikisource) | lacks it | lacks it | no, says so |
| `source` | 33 | 0.1% (102, arwikisource) | judge | same | no |
| `syntaxhighlight` | 33 | 34% (177,236, jawiktionary) | judge | same | no |
| `templatedata` | 33 | 0.4% (643, hiwiki) | judge | same | no |
| `templatestyles` | 33 | 100% (23,378, bnwikisource) | judge | same | yes |
| `timeline` | 33 | 0.1% (209, hiwiki) | lacks it | lacks it | no, says so |
| `קטע` | 2 | – | lacks it | lacks it | no, says so |

### Text

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `!` | 33 | >99.9% (34,950, enwikivoyage) | judge | same | yes |
| `=` | 33 | 20% (41,430, kawiki) | judge | same | yes |
| `anchorencode` | 33 | 17% (35,177, kawiki) | judge | same | yes |
| `bidi` | 33 | – | judge | same | no |
| `formal` | 33 | – | judge | same | no |
| `isbn` | 33 | 24% (200,453, plwiktionary) | judge | same | no |
| `lc` | 33 | 91% (57,554, ukwiktionary) | judge | same | yes |
| `lcfirst` | 33 | 69% (43,570, ukwiktionary) | judge | same | yes |
| `padleft` | 33 | 29% (51,851, hiwiki) | judge | same | yes |
| `padright` | 33 | 0.2% (58, bnwikisource) | judge | same | yes |
| `rel2abs` | 33 | 87% (20,232, bnwikisource) | judge | same | yes |
| `special` | 33 | – | judge | same | no |
| `speciale` | 33 | – | judge | same | no |
| `tag` | 33 | 88% (30,735, enwikivoyage) | judge | same | yes |
| `titleparts` | 33 | >99.9% (1,276,784, dewiktionary) | judge | same | yes |
| `uc` | 33 | 10% (129,166, dewiktionary) | judge | same | yes |
| `ucfirst` | 33 | 98% (826,606, plwiktionary) | judge | same | yes |
| `urlencode` | 33 | >99.9% (23,370, bnwikisource) | judge | same | yes |

### Other

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `PAGEBANNER` | 2 | – | lacks it | lacks it | no, says so |
| `assessment` | 5 | 92% (32,333, enwikivoyage) | lacks it | lacks it | no, says so |
| `babel` | 33 | – | lacks it | lacks it | no, says so |
| `categorytree` | 33 | 2.5% (13,113, jawiktionary) | judge | same | no |
| `chart` | 33 | – | lacks it | lacks it | no, says so |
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
| `canonicalurl` | 33 | – | judge | same | partly 4/6 |
| `canonicalurle` | 33 | – | judge | same | partly 4/6 |
| `filepath` | 33 | 1.8% (3,180, hiwiki) | judge | same | no |
| `fullurl` | 33 | 38% (77,308, kawiki) | judge | same | partly 6/8 |
| `fullurle` | 33 | <0.1% (50, jawiktionary) | judge | same | partly 4/6 |
| `interlanguagelink` | 33 | – | judge | same | no |
| `interwikilink` | 33 | – | judge | same | no |
| `localurl` | 33 | 11% (22,804, kawiki) | judge | same | partly 8/10 |
| `localurle` | 33 | <0.1% (4, hiwiki) | judge | same | partly 4/6 |
| `noexternallanglinks` | 33 | <0.1% (1, hiwiki) | lacks it | lacks it | no, says so |
| `scriptpath` | 33 | – | judge | same | yes |
| `server` | 33 | 9.2% (18,579, kawiki) | judge | differs 1/5 | yes |
| `servername` | 33 | 0.4% (701, hiwiki) | judge | same | yes |
| `stylepath` | 33 | – | judge | same | no |

### Titles and namespaces

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `basepagename` | 33 | 90% (357,453, ukwikisource) | judge | same | partly 10/11, **silent** |
| `basepagenamee` | 33 | <0.1% (24, hiwiki) | judge | same | partly 8/9, **silent** |
| `fullpagename` | 33 | 56% (220,791, ukwikisource) | judge | same | partly 15/16, **silent** |
| `fullpagenamee` | 33 | >99.9% (34,967, enwikivoyage) | judge | same | partly 10/11, **silent** |
| `namespace` | 33 | >99.9% (34,979, enwikivoyage) | judge | same | yes |
| `namespacee` | 33 | 0.9% (1,644, hiwiki) | judge | same | yes |
| `namespacenumber` | 33 | >99.9% (1,276,787, dewiktionary) | judge | same | yes |
| `ns` | 33 | >99.9% (34,979, enwikivoyage) | judge | same | yes |
| `nse` | 33 | – | judge | same | yes |
| `pagename` | 33 | >99.9% (1,277,125, dewiktionary) | judge | same | partly 22/23, **silent** |
| `pagenamee` | 33 | 1.7% (3,421, kawiki) | judge | same | partly 11/12, **silent** |
| `rootpagename` | 33 | 35% (138,552, ukwikisource) | judge | same | partly 7/8, **silent** |
| `rootpagenamee` | 33 | <0.1% (24, hiwiki) | judge | same | partly 8/9, **silent** |
| `subjectpagename` | 33 | <0.1% (39, hiwiki) | judge | same | partly 10/11, **silent** |
| `subjectpagenamee` | 33 | <0.1% (2, hiwiki) | judge | same | partly 8/9, **silent** |
| `subjectspace` | 33 | 18% (31,280, hiwiki) | judge | same | yes |
| `subjectspacee` | 33 | – | judge | same | yes |
| `subpagename` | 33 | 99.8% (23,321, bnwikisource) | judge | same | partly 12/13, **silent** |
| `subpagenamee` | 33 | – | judge | same | partly 9/10, **silent** |
| `talkpagename` | 33 | 17% (30,516, hiwiki) | judge | same | partly 10/11, **silent** |
| `talkpagenamee` | 33 | <0.1% (1, kawiki) | judge | same | partly 8/9, **silent** |
| `talkspace` | 33 | 18% (31,250, hiwiki) | judge | same | yes |
| `talkspacee` | 33 | – | judge | same | yes |

### Languages

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `bcp47` | 33 | – | judge | same | no |
| `commaSeparatedList` | 33 | – | lacks it | lacks it | no, says so |
| `contentlanguage` | 33 | >99.9% (34,967, enwikivoyage) | judge | same | yes |
| `dir` | 33 | 0.6% (570, arwikisource) | judge | same | no |
| `directionmark` | 33 | – | judge | same | no |
| `formatnum` | 33 | 87% (30,501, enwikivoyage) | judge | same | yes |
| `gender` | 33 | – | judge | same | partly 40/72 |
| `grammar` | 33 | – | judge | same | yes |
| `int` | 33 | >99.9% (846,716, plwiktionary) | judge | same | partly 1/6 |
| `isin` | 1 | 93% (32,674, enwikivoyage) | lacks it | lacks it | no, says so |
| `language` | 33 | 29% (18,144, ukwiktionary) | judge | same | no |
| `numberofwikis` | 33 | – | lacks it | lacks it | no, says so |
| `pagelanguage` | 33 | – | judge | same | no |
| `plural` | 33 | 67% (20,011, crhwiki) | judge | same | yes |
| `uic` | 33 | – | lacks it | lacks it | no, says so |
| `userlanguage` | 33 | – | judge | same | no |

### Dates and times

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `calendar` | 1 | – | lacks it | lacks it | no, says so |
| `currentday` | 33 | 5.2% (10,598, kawiki) | judge | same | yes |
| `currentday2` | 33 | 1.3% (2,277, hiwiki) | judge | same | yes |
| `currentdayname` | 33 | <0.1% (6, hiwiki) | judge | same | yes |
| `currentdow` | 33 | – | judge | same | yes |
| `currenthour` | 33 | <0.1% (120, hiwiki) | judge | same | yes |
| `currentmonth` | 33 | 5.4% (10,955, kawiki) | judge | same | yes |
| `currentmonth1` | 33 | – | judge | same | yes |
| `currentmonthabbrev` | 33 | – | judge | same | yes |
| `currentmonthname` | 33 | 17% (29,879, hiwiki) | judge | same | yes |
| `currentmonthnamegen` | 33 | <0.1% (1, crhwiki) | judge | same | yes |
| `currenttime` | 33 | <0.1% (2, hiwiki) | judge | same | yes |
| `currenttimestamp` | 33 | <0.1% (1, hiwiki) | judge | same | yes |
| `currentweek` | 33 | <0.1% (3, hiwiki) | judge | same | yes |
| `currentyear` | 33 | 20% (35,009, hiwiki) | judge | same | yes |
| `formatdate` | 33 | 0.5% (2,630, jawiktionary) | judge | same | no |
| `localday` | 33 | <0.1% (6, plwiktionary) | judge | same | yes |
| `localday2` | 33 | <0.1% (1, enwikivoyage) | judge | same | yes |
| `localdayname` | 33 | <0.1% (6, plwiktionary) | judge | same | yes |
| `localdow` | 33 | – | judge | same | yes |
| `localhour` | 33 | – | judge | same | yes |
| `localmonth` | 33 | <0.1% (1, enwikivoyage) | judge | same | yes |
| `localmonth1` | 33 | – | judge | same | yes |
| `localmonthabbrev` | 33 | – | judge | same | yes |
| `localmonthname` | 33 | – | judge | same | yes |
| `localmonthnamegen` | 33 | – | judge | same | yes |
| `localtime` | 33 | – | judge | same | yes |
| `localtimestamp` | 33 | – | judge | same | yes |
| `localweek` | 33 | – | judge | same | yes |
| `localyear` | 33 | <0.1% (110, dewiktionary) | judge | same | yes |
| `time` | 33 | 13% (3,070, bnwikisource) | judge | same | partly 86/96 |
| `timef` | 33 | – | judge | same | yes |
| `timefl` | 33 | – | judge | same | yes |
| `timel` | 33 | <0.1% (179, dewiktionary) | judge | same | yes |

### The page and its revision

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `cascadingsources` | 33 | – | judge | same | no |
| `categorysort` | 33 | – | judge | same | no |
| `contentmodel` | 33 | – | judge | same | no |
| `defaultsort` | 33 | 44% (228,338, jawiktionary) | judge | differs 1/3 | yes |
| `displaytitle` | 33 | 68% (351,195, jawiktionary) | judge | same | partly 3/4 |
| `pageid` | 33 | 0.6% (2,482, ukwikisource) | judge | same | no |
| `pagesize` | 33 | 0.3% (1,449, jawiktionary) | judge | same | no |
| `pendingchangelevel` | 4 | <0.1% (60, hiwiki) | lacks it | lacks it | no, says so |
| `protectionexpiry` | 33 | <0.1% (89, hiwiki) | judge | same | no |
| `protectionlevel` | 33 | 90% (356,062, ukwikisource) | judge | same | no |
| `revisionday` | 33 | <0.1% (6, enwikivoyage) | judge | same | no |
| `revisionday2` | 33 | – | judge | same | no |
| `revisionid` | 33 | 95% (89,095, arwikisource) | judge | same | partly 3/4 |
| `revisionmonth` | 33 | <0.1% (6, enwikivoyage) | judge | same | no |
| `revisionmonth1` | 33 | – | judge | same | no |
| `revisionsize` | 33 | 67% (20,007, crhwiki) | judge | differs 3/5 | no |
| `revisiontimestamp` | 33 | <0.1% (103, hiwiki) | judge | same | no |
| `revisionuser` | 33 | <0.1% (98, hiwiki) | judge | same | no |
| `revisionyear` | 33 | <0.1% (6, enwikivoyage) | judge | same | no |
| `shortdesc` | 1 | – | lacks it | lacks it | no, says so |
| `translatablepage` | 4 | – | lacks it | lacks it | no, says so |
| `translation` | 4 | – | lacks it | lacks it | no, says so |

### The wiki

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `currentversion` | 33 | – | judge | same | no |
| `numberingroup` | 33 | – | judge | same | no |
| `numberofactiveusers` | 33 | – | judge | same | no |
| `numberofadmins` | 33 | – | judge | same | no |
| `numberofarticles` | 33 | <0.1% (3, crhwiki) | judge | same | no |
| `numberofedits` | 33 | – | judge | same | no |
| `numberoffiles` | 33 | – | judge | same | no |
| `numberofpages` | 33 | <0.1% (1, ukwikisource) | judge | same | no |
| `numberofusers` | 33 | <0.1% (2, hiwiki) | judge | same | no |
| `pagesincategory` | 33 | 92% (32,333, enwikivoyage) | judge | same | no |
| `sitename` | 33 | <0.1% (46, hiwiki) | judge | same | yes |

### Conditions and calculation

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `expr` | 33 | 89% (31,211, enwikivoyage) | judge | same | yes |
| `if` | 33 | 100% (1,277,130, dewiktionary) | judge | same | yes |
| `ifeq` | 33 | >99.9% (846,748, plwiktionary) | judge | same | yes |
| `iferror` | 33 | 75% (132,274, hiwiki) | judge | same | yes |
| `ifexist` | 33 | >99.9% (846,748, plwiktionary) | judge | same | partly 6/7 |
| `ifexpr` | 33 | 93% (32,658, enwikivoyage) | judge | same | yes |
| `switch` | 33 | >99.9% (846,748, plwiktionary) | judge | same | yes |

### Modules and Wikidata

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `invoke` | 33 | 100% (23,378, bnwikisource) | judge | same | partly 832/850, **silent** |
| `property` | 33 | >99.9% (34,967, enwikivoyage) | lacks it | lacks it | no, says so |
| `statements` | 33 | 35% (139,796, ukwikisource) | lacks it | lacks it | no, says so |
| `wbreponame` | 33 | – | lacks it | lacks it | no, says so |

### Parts of other pages

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `lst` | 33 | 0.5% (2,174, ukwikisource) | lacks it | lacks it | no, says so |
| `lsth` | 33 | <0.1% (201, kawiki) | lacks it | lacks it | no, says so |
| `lstx` | 33 | <0.1% (1, ukwikisource) | lacks it | lacks it | no, says so |

### Switches

| Name | Wikis | Used most | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- | --- |
| `archivedtalk` | 33 | – | lacks it | lacks it | not measured |
| `disambiguation` | 33 | 6.5% (2,268, enwikivoyage) | lacks it | lacks it | not measured |
| `expectedUnconnectedPage` | 33 | – | lacks it | lacks it | not measured |
| `expectshortpage` | 33 | 2.5% (21,376, plwiktionary) | judge | same | yes |
| `expectunusedcategory` | 33 | – | judge | same | yes |
| `expectunusedtemplate` | 33 | – | judge | same | yes |
| `expectwithoutscans` | 7 | 0.3% (1,246, ukwikisource) | lacks it | lacks it | not measured |
| `forcetoc` | 33 | <0.1% (22, hiwiki) | judge | same | yes |
| `hiddencat` | 33 | – | judge | same | yes |
| `index` | 33 | <0.1% (33, hiwiki) | judge | same | yes |
| `newsectionlink` | 33 | <0.1% (16, hiwiki) | judge | same | yes |
| `nocontentconvert` | 33 | <0.1% (2, crhwiki) | judge | same | yes |
| `noeditsection` | 33 | 96% (89,632, arwikisource) | judge | same | yes |
| `nogallery` | 33 | – | judge | same | yes |
| `noglobal` | 33 | – | lacks it | lacks it | not measured |
| `noindex` | 33 | 0.3% (506, hiwiki) | judge | same | yes |
| `nomediaviewercarousel` | 33 | – | lacks it | lacks it | not measured |
| `nonewsectionlink` | 33 | <0.1% (2, hiwiki) | judge | same | yes |
| `notalk` | 33 | <0.1% (2, ukwiktionary) | lacks it | lacks it | not measured |
| `notitleconvert` | 33 | 0.7% (196, crhwiki) | judge | same | yes |
| `notoc` | 33 | 2.9% (1,016, enwikivoyage) | judge | same | yes |
| `staticredirect` | 33 | <0.1% (1, hiwiki) | judge | same | yes |
| `toc` | 33 | 11% (2,479, bnwikisource) | judge | same text 1/3 | yes |
