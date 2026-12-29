# What our wikitext modules support

Written by `parser-features/make.py`: change what it reads, not this page ([how](../parser-features/README.md)). Every figure is in [parser-features.json](parser-features.json).

Every tag, parser function, variable and behaviour switch that 33 of Wikimedia's wikis have, and whether `mediawiki4s-wikitext` and the modules on it give what MediaWiki gives, for made-up cases and for the pages that the tests of our modules have.

| State | Names | Meaning |
| --- | --- | --- |
| yes | 90 | every answer is MediaWiki's, to the character for the made-up cases ([how the others are compared](#the-pages-of-our-tests)) |
| partly n/m | 28 | n of m answers are |
| no | 54 | none is |
| no, says so | 50 | the judge lacks the name, so nothing was compared; we tell that we lack it |
| not measured | 7 | no judge and we tell nothing, or fewer than 3 cases |

**Silent** is an answer that is not MediaWiki's while we tell no problem. All others that differ are told (`Problem`), so a caller knows of them.

What the page does not say: how much each name is used (to come), and that a name is right in every case. A "yes" stands for its cases, at least 3, asked on a Ukrainian and partly on an English wiki. A case in which MediaWiki does not run the name and leaves its call in the text is a control: it counts only when we differ. The numbers of a wiki (`numberofedits`) were asked of an empty one.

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
| `basepagename` | partly 7/11, **silent** | `call-basepagename-7`, `call-basepagename-8`, `uk/call-basepagename-1`, `en/call-basepagename-1` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `basepagenamee` | partly 7/9, **silent** | `call-basepagenamee-7`, `call-basepagenamee-8` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `canonicalurl` | partly 3/6, **silent** | `call-canonicalurl-6` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `canonicalurle` | partly 3/6, **silent** | `call-canonicalurle-6` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `fullpagename` | partly 12/16, **silent** | `call-fullpagename-7`, `call-fullpagename-8`, `uk/call-fullpagename-2`, `en/call-fullpagename-2` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `fullpagenamee` | partly 7/11, **silent** | `call-fullpagenamee-7`, `call-fullpagenamee-8`, `uk/call-fullpagenamee-1`, `en/call-fullpagenamee-1` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `fullurl` | partly 5/8, **silent** | `call-fullurl-6` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `fullurle` | partly 3/6, **silent** | `call-fullurle-6` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `ifexist` | partly 5/7, **silent** | `call-ifexist-1` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `invoke` | partly 832/850, **silent** | `table-of-commons-88`, `table-of-commons-89` | Two pages read a table of Commons with comments in its JSON, which Commons does not keep when a table is saved: no wiki can have such a page. |
| `localurl` | partly 5/10, **silent** | `call-localurl-6`, `uk/call-localurl-1`, `en/call-localurl-1` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `localurle` | partly 3/6, **silent** | `call-localurle-6` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `pagename` | partly 19/23, **silent** | `call-pagename-7`, `call-pagename-8`, `uk/call-pagename-3`, `en/call-pagename-3` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `pagenamee` | partly 8/12, **silent** | `call-pagenamee-7`, `call-pagenamee-8`, `uk/call-pagenamee-1`, `en/call-pagenamee-1` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `rootpagename` | partly 4/8, **silent** | `call-rootpagename-1`, `call-rootpagename-2`, `uk/call-rootpagename-1`, `en/call-rootpagename-1` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `rootpagenamee` | partly 7/9, **silent** | `call-rootpagenamee-7`, `call-rootpagenamee-8` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `subjectpagename` | partly 7/11, **silent** | `call-subjectpagename-7`, `call-subjectpagename-8`, `uk/call-subjectpagename-1`, `en/call-subjectpagename-1` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `subjectpagenamee` | partly 7/9, **silent** | `call-subjectpagenamee-7`, `call-subjectpagenamee-8` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `subpagename` | partly 9/13, **silent** | `call-subpagename-7`, `call-subpagename-8`, `uk/call-subpagename-1`, `en/call-subpagename-1` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `subpagenamee` | partly 8/10, **silent** | `call-subpagenamee-7`, `call-subpagenamee-8` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `talkpagename` | partly 7/11, **silent** | `call-talkpagename-7`, `call-talkpagename-8`, `uk/call-talkpagename-1`, `en/call-talkpagename-1` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `talkpagenamee` | partly 7/9, **silent** | `call-talkpagenamee-7`, `call-talkpagenamee-8` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |
| `titleparts` | partly 5/6, **silent** | `call-titleparts-1` | A title that begins with a Georgian letter, `ǆ`, `ß` or `ﬁ`: MediaWiki writes another first letter. |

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
| `pagename` | en, uk, ar, bn, crh, de, fa, fr, he, hi, ja, ka, pl, sr, th, tr, zh |
| `fullpagename` | en, uk, ar, bn, crh, de, fa, fr, he, hi, ja, ka, pl, sr, th, tr, zh |
| `pagenamee` | en, uk, ar, bn, crh, de, fa, fr, he, hi, ja, ka, pl, sr, th, tr, zh |
| `fullpagenamee` | en, uk, ar, bn, crh, de, fa, fr, he, hi, ja, ka, pl, sr, th, tr, zh |
| `basepagename` | en, uk, ar, bn, crh, de, fa, fr, he, hi, ja, ka, pl, sr, th, tr, zh |
| `rootpagename` | en, uk, ar, bn, crh, de, fa, fr, he, hi, ja, ka, pl, sr, th, tr, zh |
| `subpagename` | en, uk, ar, bn, crh, de, fa, fr, he, hi, ja, ka, pl, sr, th, tr, zh |
| `subjectpagename` | en, uk, ar, bn, crh, de, fa, fr, he, hi, ja, ka, pl, sr, th, tr, zh |
| `talkpagename` | en, uk, ar, bn, crh, de, fa, fr, he, hi, ja, ka, pl, sr, th, tr, zh |
| `localurl` | en, uk, ar, bn, crh, de, fa, fr, he, hi, ja, ka, pl, sr, th, tr, zh |
| `ref` | ar, bn, crh, de, fa, fr, hi, pl, sr, tr |
| `nocontentconvert` | crh, sr, zh |
| `notitleconvert` | crh, sr, zh |

Pages of our tests that use several names or none:

| Page | Of | Why |
| --- | --- | --- |
| `mark-4` | modules | MediaWiki numbers the marks of a page with modules from 1, which only a page that cuts a mark shows. |

## Gaps

Every name that is not a "yes", those that most wikis have first. A wiki may have a name and never use it.

| Name | Kind | Wikis | State | What we tell |
| --- | --- | --- | --- | --- |
| `babel` | function or variable | 33 | no, says so | `NoFunction:babel` |
| `basepagename` | function or variable | 33 | partly 7/11, **silent** | – |
| `basepagenamee` | function or variable | 33 | partly 7/9, **silent** | – |
| `bcp47` | function or variable | 33 | no | `NoFunction:bcp47` |
| `bidi` | function or variable | 33 | no | `NoFunction:bidi` |
| `canonicalurl` | function or variable | 33 | partly 3/6, **silent** | `OtherWiki:de`, `OtherWiki:near` |
| `canonicalurle` | function or variable | 33 | partly 3/6, **silent** | `OtherWiki:de`, `OtherWiki:near` |
| `cascadingsources` | function or variable | 33 | no | `NoFunction:cascadingsources`, `NoVariable:cascadingsources` |
| `categorysort` | function or variable | 33 | no | `NoFunction:categorysort` |
| `categorytree` | function or variable | 33 | no | `NoFunction:categorytree` |
| `chart` | function or variable | 33 | no, says so | `NoFunction:chart` |
| `commaSeparatedList` | function or variable | 33 | no, says so | `NoFunction:commaSeparatedList` |
| `contentmodel` | function or variable | 33 | no | `NoFunction:contentmodel` |
| `currentversion` | function or variable | 33 | no | `NoVariable:currentversion` |
| `dir` | function or variable | 33 | no | `NoFunction:dir` |
| `directionmark` | function or variable | 33 | no | `NoVariable:directionmark` |
| `displaytitle` | function or variable | 33 | partly 3/4 | `NoFunction:displaytitle` |
| `filepath` | function or variable | 33 | no | `NoFunction:filepath` |
| `formal` | function or variable | 33 | no | `NoFunction:formal` |
| `formatdate` | function or variable | 33 | no | `NoFunction:formatdate` |
| `fullpagename` | function or variable | 33 | partly 12/16, **silent** | – |
| `fullpagenamee` | function or variable | 33 | partly 7/11, **silent** | – |
| `fullurl` | function or variable | 33 | partly 5/8, **silent** | `OtherWiki:de`, `OtherWiki:near` |
| `fullurle` | function or variable | 33 | partly 3/6, **silent** | `OtherWiki:de`, `OtherWiki:near` |
| `gender` | function or variable | 33 | partly 40/72 | `NoFunction:gender` |
| `ifexist` | function or variable | 33 | partly 5/7, **silent** | `SpecialPage:Version` |
| `int` | function or variable | 33 | partly 1/6 | `MessageNotKnown:edit`, `MessageNotKnown:немає_такого` |
| `interlanguagelink` | function or variable | 33 | no | `NoFunction:interlanguagelink` |
| `interwikilink` | function or variable | 33 | no | `NoFunction:interwikilink` |
| `invoke` | function or variable | 33 | partly 832/850, **silent** | `MessageNotKnown:x{{C}}`, `MessageNotKnown:zz-nothing`, `NoLanguage:en`, `NoLuaFunction:mw.language:formatDuration`, `NoLuaFunction:mw.title.new(id)`, `SpecialPage:Нема` |
| `isbn` | function or variable | 33 | no | `NoFunction:isbn` |
| `language` | function or variable | 33 | no | `NoFunction:language` |
| `localurl` | function or variable | 33 | partly 5/10, **silent** | `OtherWiki:de`, `OtherWiki:near` |
| `localurle` | function or variable | 33 | partly 3/6, **silent** | `OtherWiki:de`, `OtherWiki:near` |
| `lst` | function or variable | 33 | no, says so | `NoFunction:lst` |
| `lsth` | function or variable | 33 | no, says so | `NoFunction:lsth` |
| `lstx` | function or variable | 33 | no, says so | `NoFunction:lstx` |
| `noexternallanglinks` | function or variable | 33 | no, says so | `NoVariable:noexternallanglinks` |
| `numberingroup` | function or variable | 33 | no | `NoFunction:numberingroup` |
| `numberofactiveusers` | function or variable | 33 | no | `NoFunction:numberofactiveusers`, `NoVariable:numberofactiveusers` |
| `numberofadmins` | function or variable | 33 | no | `NoFunction:numberofadmins`, `NoVariable:numberofadmins` |
| `numberofarticles` | function or variable | 33 | no | `NoFunction:numberofarticles`, `NoVariable:numberofarticles` |
| `numberofedits` | function or variable | 33 | no | `NoFunction:numberofedits`, `NoVariable:numberofedits` |
| `numberoffiles` | function or variable | 33 | no | `NoFunction:numberoffiles`, `NoVariable:numberoffiles` |
| `numberofpages` | function or variable | 33 | no | `NoFunction:numberofpages`, `NoVariable:numberofpages` |
| `numberofusers` | function or variable | 33 | no | `NoFunction:numberofusers`, `NoVariable:numberofusers` |
| `numberofwikis` | function or variable | 33 | no, says so | `NoVariable:numberofwikis` |
| `pageid` | function or variable | 33 | no | `NoFunction:pageid`, `NoVariable:pageid` |
| `pagelanguage` | function or variable | 33 | no | `NoVariable:pagelanguage` |
| `pagename` | function or variable | 33 | partly 19/23, **silent** | – |
| `pagenamee` | function or variable | 33 | partly 8/12, **silent** | – |
| `pagesincategory` | function or variable | 33 | no | `NoFunction:pagesincategory` |
| `pagesize` | function or variable | 33 | no | `NoFunction:pagesize` |
| `property` | function or variable | 33 | no, says so | `NoFunction:property` |
| `protectionexpiry` | function or variable | 33 | no | `NoFunction:protectionexpiry` |
| `protectionlevel` | function or variable | 33 | no | `NoFunction:protectionlevel` |
| `revisionday` | function or variable | 33 | no | `NoFunction:revisionday`, `NoVariable:revisionday` |
| `revisionday2` | function or variable | 33 | no | `NoFunction:revisionday2`, `NoVariable:revisionday2` |
| `revisionid` | function or variable | 33 | partly 3/4 | `NoVariable:revisionid` |
| `revisionmonth` | function or variable | 33 | no | `NoFunction:revisionmonth`, `NoVariable:revisionmonth` |
| `revisionmonth1` | function or variable | 33 | no | `NoFunction:revisionmonth1`, `NoVariable:revisionmonth1` |
| `revisionsize` | function or variable | 33 | no | `NoVariable:revisionsize` |
| `revisiontimestamp` | function or variable | 33 | no | `NoFunction:revisiontimestamp`, `NoVariable:revisiontimestamp` |
| `revisionuser` | function or variable | 33 | no | `NoFunction:revisionuser`, `NoVariable:revisionuser` |
| `revisionyear` | function or variable | 33 | no | `NoFunction:revisionyear`, `NoVariable:revisionyear` |
| `rootpagename` | function or variable | 33 | partly 4/8, **silent** | – |
| `rootpagenamee` | function or variable | 33 | partly 7/9, **silent** | – |
| `special` | function or variable | 33 | no | `NoFunction:special` |
| `speciale` | function or variable | 33 | no | `NoFunction:speciale` |
| `statements` | function or variable | 33 | no, says so | `NoFunction:statements` |
| `stylepath` | function or variable | 33 | no | `NoVariable:stylepath` |
| `subjectpagename` | function or variable | 33 | partly 7/11, **silent** | – |
| `subjectpagenamee` | function or variable | 33 | partly 7/9, **silent** | – |
| `subpagename` | function or variable | 33 | partly 9/13, **silent** | – |
| `subpagenamee` | function or variable | 33 | partly 8/10, **silent** | – |
| `talkpagename` | function or variable | 33 | partly 7/11, **silent** | – |
| `talkpagenamee` | function or variable | 33 | partly 7/9, **silent** | – |
| `target` | function or variable | 33 | no, says so | `NoFunction:target` |
| `time` | function or variable | 33 | partly 86/96 | `NoFunction:time` |
| `titleparts` | function or variable | 33 | partly 5/6, **silent** | – |
| `uic` | function or variable | 33 | no, says so | `NoFunction:uic` |
| `userlanguage` | function or variable | 33 | no | `NoVariable:userlanguage` |
| `wbreponame` | function or variable | 33 | no, says so | `NoVariable:wbreponame` |
| `archivedtalk` | switch | 33 | not measured | – |
| `disambiguation` | switch | 33 | not measured | – |
| `expectedUnconnectedPage` | switch | 33 | not measured | – |
| `noglobal` | switch | 33 | not measured | – |
| `nomediaviewercarousel` | switch | 33 | not measured | – |
| `notalk` | switch | 33 | not measured | – |
| `categorytree` | tag | 33 | no | `NoTag:categorytree` |
| `ce` | tag | 33 | no | `NoTag:ce` |
| `charinsert` | tag | 33 | no, says so | `NoTag:charinsert` |
| `chem` | tag | 33 | no | `NoTag:chem` |
| `graph` | tag | 33 | no, says so | `NoTag:graph` |
| `hiero` | tag | 33 | no, says so | `NoTag:hiero` |
| `imagemap` | tag | 33 | no | `NoTag:imagemap` |
| `indicator` | tag | 33 | no | `NoTag:indicator` |
| `inputbox` | tag | 33 | no | `NoTag:inputbox` |
| `langconvert` | tag | 33 | no | `NoTag:langconvert` |
| `mapframe` | tag | 33 | no, says so | `NoTag:mapframe` |
| `maplink` | tag | 33 | no, says so | `NoTag:maplink` |
| `math` | tag | 33 | no | `NoTag:math` |
| `page-collection` | tag | 33 | no, says so | `NoTag:page-collection` |
| `phonos` | tag | 33 | no, says so | `NoTag:phonos` |
| `poem` | tag | 33 | no | `NoTag:poem` |
| `score` | tag | 33 | no, says so | `NoTag:score` |
| `section` | tag | 33 | no, says so | `NoTag:section` |
| `source` | tag | 33 | no | `NoTag:source` |
| `syntaxhighlight` | tag | 33 | no | `NoTag:syntaxhighlight` |
| `templatedata` | tag | 33 | no | `NoTag:templatedata` |
| `timeline` | tag | 33 | no, says so | `NoTag:timeline` |
| `coordinates` | function or variable | 18 | no, says so | `NoFunction:coordinates` |
| `mentor` | function or variable | 17 | no, says so | `NoFunction:mentor` |
| `related` | function or variable | 16 | no, says so | `NoFunction:related` |
| `article-guidance` | tag | 15 | no, says so | `NoTag:article-guidance` |
| `expectwithoutscans` | switch | 7 | not measured | – |
| `dynamicpagelist` | tag | 7 | no, says so | `NoTag:dynamicpagelist` |
| `pagelist` | tag | 7 | no, says so | `NoTag:pagelist` |
| `pagequality` | tag | 7 | no, says so | `NoTag:pagequality` |
| `pages` | tag | 7 | no, says so | `NoTag:pages` |
| `assessment` | function or variable | 5 | no, says so | `NoFunction:assessment` |
| `pendingchangelevel` | function or variable | 4 | no, says so | `NoVariable:pendingchangelevel` |
| `translatablepage` | function or variable | 4 | no, says so | `NoVariable:translatablepage` |
| `translation` | function or variable | 4 | no, says so | `NoFunction:translation` |
| `languages` | tag | 4 | no, says so | `NoTag:languages` |
| `abschnitt` | tag | 3 | no, says so | `NoTag:abschnitt` |
| `quiz` | tag | 3 | no, says so | `NoTag:quiz` |
| `PAGEBANNER` | function or variable | 2 | no, says so | `NoFunction:PAGEBANNER` |
| `lqtpagelimit` | function or variable | 2 | no, says so | `NoFunction:lqtpagelimit` |
| `useliquidthreads` | function or variable | 2 | no, says so | `NoFunction:useliquidthreads` |
| `קטע` | tag | 2 | no, says so | `NoTag:קטע` |
| `calendar` | function or variable | 1 | no, says so | `NoFunction:calendar` |
| `dd2dms` | function or variable | 1 | no, says so | `NoFunction:dd2dms` |
| `deg2dd` | function or variable | 1 | no, says so | `NoFunction:deg2dd` |
| `geoLink` | function or variable | 1 | no, says so | `NoFunction:geoLink` |
| `insider` | function or variable | 1 | no, says so | `NoFunction:insider` |
| `isin` | function or variable | 1 | no, says so | `NoFunction:isin` |
| `shortdesc` | function or variable | 1 | no, says so | `NoFunction:shortdesc` |
| `rss` | tag | 1 | no, says so | `NoTag:rss` |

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
| `pagename` | 5/6, **silent** | 5/6, **silent** | 5/6, **silent** | 5/6, **silent** | 2/6, **silent** | 5/6, **silent** | 5/6, **silent** | 5/6, **silent** | 5/6, **silent** | 5/6, **silent** | 5/6, **silent** | 5/6, **silent** | 5/6, **silent** | 5/6, **silent** | 5/6, **silent** | 2/6, **silent** | 5/6, **silent** |
| `fullpagename` | 2/3, **silent** | 2/3, **silent** | 2/3, **silent** | 2/3, **silent** | no, **silent** | 2/3, **silent** | 2/3, **silent** | 2/3, **silent** | 2/3, **silent** | 2/3, **silent** | 2/3, **silent** | 2/3, **silent** | 2/3, **silent** | 2/3, **silent** | 2/3, **silent** | no, **silent** | 2/3, **silent** |
| `pagenamee` | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** |
| `fullpagenamee` | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** |
| `basepagename` | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** |
| `rootpagename` | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** |
| `subpagename` | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** |
| `subjectpagename` | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** |
| `talkpagename` | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** |
| `localurl` | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** |
| `ns` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `int` | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `language` | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `sitename` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `langconvert` | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `ref` | yes | yes | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | yes | no, **silent** | yes | yes | no, **silent** | no, **silent** | yes | no, **silent** | yes |
| `nocontentconvert` | yes | yes | yes | yes | 2/4, **silent** | yes | yes | yes | yes | yes | yes | yes | yes | 2/4, **silent** | yes | yes | 2/4, **silent** |
| `notitleconvert` | yes | yes | yes | yes | no, **silent** | yes | yes | yes | yes | yes | yes | yes | yes | no, **silent** | yes | yes | no, **silent** |

## All names

### Tags

| Name | Wikis | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- |
| `abschnitt` | 3 | lacks it | lacks it | no, says so |
| `article-guidance` | 15 | lacks it | lacks it | no, says so |
| `categorytree` | 33 | judge | same text 1/3 | no |
| `ce` | 33 | judge | same | no |
| `charinsert` | 33 | lacks it | lacks it | no, says so |
| `chem` | 33 | judge | same | no |
| `dynamicpagelist` | 7 | lacks it | lacks it | no, says so |
| `gallery` | 33 | judge | same | yes |
| `graph` | 33 | lacks it | lacks it | no, says so |
| `hiero` | 33 | lacks it | lacks it | no, says so |
| `imagemap` | 33 | judge | same text 3/3 | no |
| `indicator` | 33 | judge | same text 1/3 | no |
| `inputbox` | 33 | judge | same | no |
| `langconvert` | 33 | judge | same | no |
| `languages` | 4 | lacks it | lacks it | no, says so |
| `mapframe` | 33 | lacks it | lacks it | no, says so |
| `maplink` | 33 | lacks it | lacks it | no, says so |
| `math` | 33 | judge | same | no |
| `nowiki` | 33 | judge | same | yes |
| `page-collection` | 33 | lacks it | lacks it | no, says so |
| `pagelist` | 7 | lacks it | lacks it | no, says so |
| `pagequality` | 7 | lacks it | lacks it | no, says so |
| `pages` | 7 | lacks it | lacks it | no, says so |
| `phonos` | 33 | lacks it | lacks it | no, says so |
| `poem` | 33 | judge | same | no |
| `pre` | 33 | judge | same | yes |
| `quiz` | 3 | lacks it | lacks it | no, says so |
| `ref` | 33 | judge | differs 1/4 | yes |
| `references` | 33 | judge | same text 3/3 | yes |
| `rss` | 1 | lacks it | lacks it | no, says so |
| `score` | 33 | lacks it | lacks it | no, says so |
| `section` | 33 | lacks it | lacks it | no, says so |
| `source` | 33 | judge | same | no |
| `syntaxhighlight` | 33 | judge | same | no |
| `templatedata` | 33 | judge | same | no |
| `templatestyles` | 33 | judge | same | yes |
| `timeline` | 33 | lacks it | lacks it | no, says so |
| `קטע` | 2 | lacks it | lacks it | no, says so |

### Text

| Name | Wikis | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- |
| `!` | 33 | judge | same | yes |
| `=` | 33 | judge | same | yes |
| `anchorencode` | 33 | judge | same | yes |
| `bidi` | 33 | judge | same | no |
| `formal` | 33 | judge | same | no |
| `isbn` | 33 | judge | same | no |
| `lc` | 33 | judge | same | yes |
| `lcfirst` | 33 | judge | same | yes |
| `padleft` | 33 | judge | same | yes |
| `padright` | 33 | judge | same | yes |
| `rel2abs` | 33 | judge | same | yes |
| `special` | 33 | judge | same | no |
| `speciale` | 33 | judge | same | no |
| `tag` | 33 | judge | same | yes |
| `titleparts` | 33 | judge | same | partly 5/6, **silent** |
| `uc` | 33 | judge | same | yes |
| `ucfirst` | 33 | judge | same | yes |
| `urlencode` | 33 | judge | same | yes |

### Other

| Name | Wikis | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- |
| `PAGEBANNER` | 2 | lacks it | lacks it | no, says so |
| `assessment` | 5 | lacks it | lacks it | no, says so |
| `babel` | 33 | lacks it | lacks it | no, says so |
| `categorytree` | 33 | judge | same | no |
| `chart` | 33 | lacks it | lacks it | no, says so |
| `coordinates` | 18 | lacks it | lacks it | no, says so |
| `dd2dms` | 1 | lacks it | lacks it | no, says so |
| `deg2dd` | 1 | lacks it | lacks it | no, says so |
| `geoLink` | 1 | lacks it | lacks it | no, says so |
| `insider` | 1 | lacks it | lacks it | no, says so |
| `lqtpagelimit` | 2 | lacks it | lacks it | no, says so |
| `mentor` | 17 | lacks it | lacks it | no, says so |
| `related` | 16 | lacks it | lacks it | no, says so |
| `target` | 33 | lacks it | lacks it | no, says so |
| `useliquidthreads` | 2 | lacks it | lacks it | no, says so |

### Addresses and links

| Name | Wikis | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- |
| `articlepath` | 33 | judge | same | yes |
| `canonicalurl` | 33 | judge | same | partly 3/6, **silent** |
| `canonicalurle` | 33 | judge | same | partly 3/6, **silent** |
| `filepath` | 33 | judge | same | no |
| `fullurl` | 33 | judge | same | partly 5/8, **silent** |
| `fullurle` | 33 | judge | same | partly 3/6, **silent** |
| `interlanguagelink` | 33 | judge | same | no |
| `interwikilink` | 33 | judge | same | no |
| `localurl` | 33 | judge | same | partly 5/10, **silent** |
| `localurle` | 33 | judge | same | partly 3/6, **silent** |
| `noexternallanglinks` | 33 | lacks it | lacks it | no, says so |
| `scriptpath` | 33 | judge | same | yes |
| `server` | 33 | judge | differs 1/5 | yes |
| `servername` | 33 | judge | same | yes |
| `stylepath` | 33 | judge | same | no |

### Titles and namespaces

| Name | Wikis | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- |
| `basepagename` | 33 | judge | same | partly 7/11, **silent** |
| `basepagenamee` | 33 | judge | same | partly 7/9, **silent** |
| `fullpagename` | 33 | judge | same | partly 12/16, **silent** |
| `fullpagenamee` | 33 | judge | same | partly 7/11, **silent** |
| `namespace` | 33 | judge | same | yes |
| `namespacee` | 33 | judge | same | yes |
| `namespacenumber` | 33 | judge | same | yes |
| `ns` | 33 | judge | same | yes |
| `nse` | 33 | judge | same | yes |
| `pagename` | 33 | judge | same | partly 19/23, **silent** |
| `pagenamee` | 33 | judge | same | partly 8/12, **silent** |
| `rootpagename` | 33 | judge | same | partly 4/8, **silent** |
| `rootpagenamee` | 33 | judge | same | partly 7/9, **silent** |
| `subjectpagename` | 33 | judge | same | partly 7/11, **silent** |
| `subjectpagenamee` | 33 | judge | same | partly 7/9, **silent** |
| `subjectspace` | 33 | judge | same | yes |
| `subjectspacee` | 33 | judge | same | yes |
| `subpagename` | 33 | judge | same | partly 9/13, **silent** |
| `subpagenamee` | 33 | judge | same | partly 8/10, **silent** |
| `talkpagename` | 33 | judge | same | partly 7/11, **silent** |
| `talkpagenamee` | 33 | judge | same | partly 7/9, **silent** |
| `talkspace` | 33 | judge | same | yes |
| `talkspacee` | 33 | judge | same | yes |

### Languages

| Name | Wikis | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- |
| `bcp47` | 33 | judge | same | no |
| `commaSeparatedList` | 33 | lacks it | lacks it | no, says so |
| `contentlanguage` | 33 | judge | same | yes |
| `dir` | 33 | judge | same | no |
| `directionmark` | 33 | judge | same | no |
| `formatnum` | 33 | judge | same | yes |
| `gender` | 33 | judge | same | partly 40/72 |
| `grammar` | 33 | judge | same | yes |
| `int` | 33 | judge | same | partly 1/6 |
| `isin` | 1 | lacks it | lacks it | no, says so |
| `language` | 33 | judge | same | no |
| `numberofwikis` | 33 | lacks it | lacks it | no, says so |
| `pagelanguage` | 33 | judge | same | no |
| `plural` | 33 | judge | same | yes |
| `uic` | 33 | lacks it | lacks it | no, says so |
| `userlanguage` | 33 | judge | same | no |

### Dates and times

| Name | Wikis | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- |
| `calendar` | 1 | lacks it | lacks it | no, says so |
| `currentday` | 33 | judge | same | yes |
| `currentday2` | 33 | judge | same | yes |
| `currentdayname` | 33 | judge | same | yes |
| `currentdow` | 33 | judge | same | yes |
| `currenthour` | 33 | judge | same | yes |
| `currentmonth` | 33 | judge | same | yes |
| `currentmonth1` | 33 | judge | same | yes |
| `currentmonthabbrev` | 33 | judge | same | yes |
| `currentmonthname` | 33 | judge | same | yes |
| `currentmonthnamegen` | 33 | judge | same | yes |
| `currenttime` | 33 | judge | same | yes |
| `currenttimestamp` | 33 | judge | same | yes |
| `currentweek` | 33 | judge | same | yes |
| `currentyear` | 33 | judge | same | yes |
| `formatdate` | 33 | judge | same | no |
| `localday` | 33 | judge | same | yes |
| `localday2` | 33 | judge | same | yes |
| `localdayname` | 33 | judge | same | yes |
| `localdow` | 33 | judge | same | yes |
| `localhour` | 33 | judge | same | yes |
| `localmonth` | 33 | judge | same | yes |
| `localmonth1` | 33 | judge | same | yes |
| `localmonthabbrev` | 33 | judge | same | yes |
| `localmonthname` | 33 | judge | same | yes |
| `localmonthnamegen` | 33 | judge | same | yes |
| `localtime` | 33 | judge | same | yes |
| `localtimestamp` | 33 | judge | same | yes |
| `localweek` | 33 | judge | same | yes |
| `localyear` | 33 | judge | same | yes |
| `time` | 33 | judge | same | partly 86/96 |
| `timef` | 33 | judge | same | yes |
| `timefl` | 33 | judge | same | yes |
| `timel` | 33 | judge | same | yes |

### The page and its revision

| Name | Wikis | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- |
| `cascadingsources` | 33 | judge | same | no |
| `categorysort` | 33 | judge | same | no |
| `contentmodel` | 33 | judge | same | no |
| `defaultsort` | 33 | judge | differs 1/3 | yes |
| `displaytitle` | 33 | judge | same | partly 3/4 |
| `pageid` | 33 | judge | same | no |
| `pagesize` | 33 | judge | same | no |
| `pendingchangelevel` | 4 | lacks it | lacks it | no, says so |
| `protectionexpiry` | 33 | judge | same | no |
| `protectionlevel` | 33 | judge | same | no |
| `revisionday` | 33 | judge | same | no |
| `revisionday2` | 33 | judge | same | no |
| `revisionid` | 33 | judge | same | partly 3/4 |
| `revisionmonth` | 33 | judge | same | no |
| `revisionmonth1` | 33 | judge | same | no |
| `revisionsize` | 33 | judge | differs 3/5 | no |
| `revisiontimestamp` | 33 | judge | same | no |
| `revisionuser` | 33 | judge | same | no |
| `revisionyear` | 33 | judge | same | no |
| `shortdesc` | 1 | lacks it | lacks it | no, says so |
| `translatablepage` | 4 | lacks it | lacks it | no, says so |
| `translation` | 4 | lacks it | lacks it | no, says so |

### The wiki

| Name | Wikis | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- |
| `currentversion` | 33 | judge | same | no |
| `numberingroup` | 33 | judge | same | no |
| `numberofactiveusers` | 33 | judge | same | no |
| `numberofadmins` | 33 | judge | same | no |
| `numberofarticles` | 33 | judge | same | no |
| `numberofedits` | 33 | judge | same | no |
| `numberoffiles` | 33 | judge | same | no |
| `numberofpages` | 33 | judge | same | no |
| `numberofusers` | 33 | judge | same | no |
| `pagesincategory` | 33 | judge | same | no |
| `sitename` | 33 | judge | same | yes |

### Conditions and calculation

| Name | Wikis | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- |
| `expr` | 33 | judge | same | yes |
| `if` | 33 | judge | same | yes |
| `ifeq` | 33 | judge | same | yes |
| `iferror` | 33 | judge | same | yes |
| `ifexist` | 33 | judge | same | partly 5/7, **silent** |
| `ifexpr` | 33 | judge | same | yes |
| `switch` | 33 | judge | same | yes |

### Modules and Wikidata

| Name | Wikis | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- |
| `invoke` | 33 | judge | same | partly 832/850, **silent** |
| `property` | 33 | lacks it | lacks it | no, says so |
| `statements` | 33 | lacks it | lacks it | no, says so |
| `wbreponame` | 33 | lacks it | lacks it | no, says so |

### Parts of other pages

| Name | Wikis | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- |
| `lst` | 33 | lacks it | lacks it | no, says so |
| `lsth` | 33 | lacks it | lacks it | no, says so |
| `lstx` | 33 | lacks it | lacks it | no, says so |

### Switches

| Name | Wikis | MediaWiki, classic | MediaWiki, Parsoid | Ours, as classic |
| --- | --- | --- | --- | --- |
| `archivedtalk` | 33 | lacks it | lacks it | not measured |
| `disambiguation` | 33 | lacks it | lacks it | not measured |
| `expectedUnconnectedPage` | 33 | lacks it | lacks it | not measured |
| `expectshortpage` | 33 | judge | same | yes |
| `expectunusedcategory` | 33 | judge | same | yes |
| `expectunusedtemplate` | 33 | judge | same | yes |
| `expectwithoutscans` | 7 | lacks it | lacks it | not measured |
| `forcetoc` | 33 | judge | same | yes |
| `hiddencat` | 33 | judge | same | yes |
| `index` | 33 | judge | same | yes |
| `newsectionlink` | 33 | judge | same | yes |
| `nocontentconvert` | 33 | judge | same | yes |
| `noeditsection` | 33 | judge | same | yes |
| `nogallery` | 33 | judge | same | yes |
| `noglobal` | 33 | lacks it | lacks it | not measured |
| `noindex` | 33 | judge | same | yes |
| `nomediaviewercarousel` | 33 | lacks it | lacks it | not measured |
| `nonewsectionlink` | 33 | judge | same | yes |
| `notalk` | 33 | lacks it | lacks it | not measured |
| `notitleconvert` | 33 | judge | same | yes |
| `notoc` | 33 | judge | same | yes |
| `staticredirect` | 33 | judge | same | yes |
| `toc` | 33 | judge | same text 1/3 | yes |
