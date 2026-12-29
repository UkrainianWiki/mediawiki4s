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
- **It is MediaWiki's classic parser**, not Parsoid, whose HTML is another.
- **Its extensions:** CategoryTree, Cite, cldr 4.17.0, ImageMap, InputBox 0.3.0, JsonConfig 1.2.0, Math, ParserFunctions 1.6.1, Poem, Scribunto, SyntaxHighlight 2.0, TemplateData 0.2.0, TemplateStyles 1.0. They are those of MediaWiki's image but for three, each at a commit of its branch REL1_47: cldr `a9b93c495`, JsonConfig `b75e25042`, Scribunto `dd9f03d3c`. The image has an older Scribunto, and no cldr and no JsonConfig.
- **Its settings** are MediaWiki's defaults for a Ukrainian wiki, and for footnotes those of Cite itself: a list may stand in columns, and no note gives only a part of another. Most Wikipedias have both the other way round. Six groups of notes (`lower-alpha` and its like) have labels of their own. Some of the saved pages have a list as Wikipedias show it; none of the made-up cases has.

### The pages of our tests

The tests of our modules have 5179 pages with MediaWiki's answers. One counts for a name when it and the templates that it calls use this name and no other: 2283 do. The 2896 others use several names or none. How many of these differ from MediaWiki's: 2, of which 1 silently ([listed](#silent-differences)).

A made-up case is right when every character of the answer is MediaWiki's. The saved pages are compared as our tests do it, where some things may differ:

- in an expanded text, what `#tag` makes, where MediaWiki leaves a mark: only that it is the same tag at the same place;
- such marks that a page shows as text, or has in a sort key: they are left out;
- the number in the id of a Lua error's notice;
- the tracking categories for errors of footnotes and styles, for missing files, for sizes of pictures with letters too many and for links of RFC, PMID and ISBN: we do not tell them.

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

| Name | Wikis | State |
| --- | --- | --- |
| `abschnitt` | 3 | no, says so |
| `article-guidance` | 15 | no, says so |
| `categorytree` | 33 | no |
| `ce` | 33 | no |
| `charinsert` | 33 | no, says so |
| `chem` | 33 | no |
| `dynamicpagelist` | 7 | no, says so |
| `gallery` | 33 | yes |
| `graph` | 33 | no, says so |
| `hiero` | 33 | no, says so |
| `imagemap` | 33 | no |
| `indicator` | 33 | no |
| `inputbox` | 33 | no |
| `langconvert` | 33 | no |
| `languages` | 4 | no, says so |
| `mapframe` | 33 | no, says so |
| `maplink` | 33 | no, says so |
| `math` | 33 | no |
| `nowiki` | 33 | yes |
| `page-collection` | 33 | no, says so |
| `pagelist` | 7 | no, says so |
| `pagequality` | 7 | no, says so |
| `pages` | 7 | no, says so |
| `phonos` | 33 | no, says so |
| `poem` | 33 | no |
| `pre` | 33 | yes |
| `quiz` | 3 | no, says so |
| `ref` | 33 | yes |
| `references` | 33 | yes |
| `rss` | 1 | no, says so |
| `score` | 33 | no, says so |
| `section` | 33 | no, says so |
| `source` | 33 | no |
| `syntaxhighlight` | 33 | no |
| `templatedata` | 33 | no |
| `templatestyles` | 33 | yes |
| `timeline` | 33 | no, says so |
| `קטע` | 2 | no, says so |

### Text

| Name | Wikis | State |
| --- | --- | --- |
| `!` | 33 | yes |
| `=` | 33 | yes |
| `anchorencode` | 33 | yes |
| `bidi` | 33 | no |
| `formal` | 33 | no |
| `isbn` | 33 | no |
| `lc` | 33 | yes |
| `lcfirst` | 33 | yes |
| `padleft` | 33 | yes |
| `padright` | 33 | yes |
| `rel2abs` | 33 | yes |
| `special` | 33 | no |
| `speciale` | 33 | no |
| `tag` | 33 | yes |
| `titleparts` | 33 | partly 5/6, **silent** |
| `uc` | 33 | yes |
| `ucfirst` | 33 | yes |
| `urlencode` | 33 | yes |

### Other

| Name | Wikis | State |
| --- | --- | --- |
| `PAGEBANNER` | 2 | no, says so |
| `assessment` | 5 | no, says so |
| `babel` | 33 | no, says so |
| `categorytree` | 33 | no |
| `chart` | 33 | no, says so |
| `coordinates` | 18 | no, says so |
| `dd2dms` | 1 | no, says so |
| `deg2dd` | 1 | no, says so |
| `geoLink` | 1 | no, says so |
| `insider` | 1 | no, says so |
| `lqtpagelimit` | 2 | no, says so |
| `mentor` | 17 | no, says so |
| `related` | 16 | no, says so |
| `target` | 33 | no, says so |
| `useliquidthreads` | 2 | no, says so |

### Addresses and links

| Name | Wikis | State |
| --- | --- | --- |
| `articlepath` | 33 | yes |
| `canonicalurl` | 33 | partly 3/6, **silent** |
| `canonicalurle` | 33 | partly 3/6, **silent** |
| `filepath` | 33 | no |
| `fullurl` | 33 | partly 5/8, **silent** |
| `fullurle` | 33 | partly 3/6, **silent** |
| `interlanguagelink` | 33 | no |
| `interwikilink` | 33 | no |
| `localurl` | 33 | partly 5/10, **silent** |
| `localurle` | 33 | partly 3/6, **silent** |
| `noexternallanglinks` | 33 | no, says so |
| `scriptpath` | 33 | yes |
| `server` | 33 | yes |
| `servername` | 33 | yes |
| `stylepath` | 33 | no |

### Titles and namespaces

| Name | Wikis | State |
| --- | --- | --- |
| `basepagename` | 33 | partly 7/11, **silent** |
| `basepagenamee` | 33 | partly 7/9, **silent** |
| `fullpagename` | 33 | partly 12/16, **silent** |
| `fullpagenamee` | 33 | partly 7/11, **silent** |
| `namespace` | 33 | yes |
| `namespacee` | 33 | yes |
| `namespacenumber` | 33 | yes |
| `ns` | 33 | yes |
| `nse` | 33 | yes |
| `pagename` | 33 | partly 19/23, **silent** |
| `pagenamee` | 33 | partly 8/12, **silent** |
| `rootpagename` | 33 | partly 4/8, **silent** |
| `rootpagenamee` | 33 | partly 7/9, **silent** |
| `subjectpagename` | 33 | partly 7/11, **silent** |
| `subjectpagenamee` | 33 | partly 7/9, **silent** |
| `subjectspace` | 33 | yes |
| `subjectspacee` | 33 | yes |
| `subpagename` | 33 | partly 9/13, **silent** |
| `subpagenamee` | 33 | partly 8/10, **silent** |
| `talkpagename` | 33 | partly 7/11, **silent** |
| `talkpagenamee` | 33 | partly 7/9, **silent** |
| `talkspace` | 33 | yes |
| `talkspacee` | 33 | yes |

### Languages

| Name | Wikis | State |
| --- | --- | --- |
| `bcp47` | 33 | no |
| `commaSeparatedList` | 33 | no, says so |
| `contentlanguage` | 33 | yes |
| `dir` | 33 | no |
| `directionmark` | 33 | no |
| `formatnum` | 33 | yes |
| `gender` | 33 | partly 40/72 |
| `grammar` | 33 | yes |
| `int` | 33 | partly 1/6 |
| `isin` | 1 | no, says so |
| `language` | 33 | no |
| `numberofwikis` | 33 | no, says so |
| `pagelanguage` | 33 | no |
| `plural` | 33 | yes |
| `uic` | 33 | no, says so |
| `userlanguage` | 33 | no |

### Dates and times

| Name | Wikis | State |
| --- | --- | --- |
| `calendar` | 1 | no, says so |
| `currentday` | 33 | yes |
| `currentday2` | 33 | yes |
| `currentdayname` | 33 | yes |
| `currentdow` | 33 | yes |
| `currenthour` | 33 | yes |
| `currentmonth` | 33 | yes |
| `currentmonth1` | 33 | yes |
| `currentmonthabbrev` | 33 | yes |
| `currentmonthname` | 33 | yes |
| `currentmonthnamegen` | 33 | yes |
| `currenttime` | 33 | yes |
| `currenttimestamp` | 33 | yes |
| `currentweek` | 33 | yes |
| `currentyear` | 33 | yes |
| `formatdate` | 33 | no |
| `localday` | 33 | yes |
| `localday2` | 33 | yes |
| `localdayname` | 33 | yes |
| `localdow` | 33 | yes |
| `localhour` | 33 | yes |
| `localmonth` | 33 | yes |
| `localmonth1` | 33 | yes |
| `localmonthabbrev` | 33 | yes |
| `localmonthname` | 33 | yes |
| `localmonthnamegen` | 33 | yes |
| `localtime` | 33 | yes |
| `localtimestamp` | 33 | yes |
| `localweek` | 33 | yes |
| `localyear` | 33 | yes |
| `time` | 33 | partly 86/96 |
| `timef` | 33 | yes |
| `timefl` | 33 | yes |
| `timel` | 33 | yes |

### The page and its revision

| Name | Wikis | State |
| --- | --- | --- |
| `cascadingsources` | 33 | no |
| `categorysort` | 33 | no |
| `contentmodel` | 33 | no |
| `defaultsort` | 33 | yes |
| `displaytitle` | 33 | partly 3/4 |
| `pageid` | 33 | no |
| `pagesize` | 33 | no |
| `pendingchangelevel` | 4 | no, says so |
| `protectionexpiry` | 33 | no |
| `protectionlevel` | 33 | no |
| `revisionday` | 33 | no |
| `revisionday2` | 33 | no |
| `revisionid` | 33 | partly 3/4 |
| `revisionmonth` | 33 | no |
| `revisionmonth1` | 33 | no |
| `revisionsize` | 33 | no |
| `revisiontimestamp` | 33 | no |
| `revisionuser` | 33 | no |
| `revisionyear` | 33 | no |
| `shortdesc` | 1 | no, says so |
| `translatablepage` | 4 | no, says so |
| `translation` | 4 | no, says so |

### The wiki

| Name | Wikis | State |
| --- | --- | --- |
| `currentversion` | 33 | no |
| `numberingroup` | 33 | no |
| `numberofactiveusers` | 33 | no |
| `numberofadmins` | 33 | no |
| `numberofarticles` | 33 | no |
| `numberofedits` | 33 | no |
| `numberoffiles` | 33 | no |
| `numberofpages` | 33 | no |
| `numberofusers` | 33 | no |
| `pagesincategory` | 33 | no |
| `sitename` | 33 | yes |

### Conditions and calculation

| Name | Wikis | State |
| --- | --- | --- |
| `expr` | 33 | yes |
| `if` | 33 | yes |
| `ifeq` | 33 | yes |
| `iferror` | 33 | yes |
| `ifexist` | 33 | partly 5/7, **silent** |
| `ifexpr` | 33 | yes |
| `switch` | 33 | yes |

### Modules and Wikidata

| Name | Wikis | State |
| --- | --- | --- |
| `invoke` | 33 | partly 832/850, **silent** |
| `property` | 33 | no, says so |
| `statements` | 33 | no, says so |
| `wbreponame` | 33 | no, says so |

### Parts of other pages

| Name | Wikis | State |
| --- | --- | --- |
| `lst` | 33 | no, says so |
| `lsth` | 33 | no, says so |
| `lstx` | 33 | no, says so |

### Switches

| Name | Wikis | State |
| --- | --- | --- |
| `archivedtalk` | 33 | not measured |
| `disambiguation` | 33 | not measured |
| `expectedUnconnectedPage` | 33 | not measured |
| `expectshortpage` | 33 | yes |
| `expectunusedcategory` | 33 | yes |
| `expectunusedtemplate` | 33 | yes |
| `expectwithoutscans` | 7 | not measured |
| `forcetoc` | 33 | yes |
| `hiddencat` | 33 | yes |
| `index` | 33 | yes |
| `newsectionlink` | 33 | yes |
| `nocontentconvert` | 33 | yes |
| `noeditsection` | 33 | yes |
| `nogallery` | 33 | yes |
| `noglobal` | 33 | not measured |
| `noindex` | 33 | yes |
| `nomediaviewercarousel` | 33 | not measured |
| `nonewsectionlink` | 33 | yes |
| `notalk` | 33 | not measured |
| `notitleconvert` | 33 | yes |
| `notoc` | 33 | yes |
| `staticredirect` | 33 | yes |
| `toc` | 33 | yes |
