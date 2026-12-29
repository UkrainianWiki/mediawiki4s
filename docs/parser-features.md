# What our wikitext modules support

Written by `parser-features/make.py`: change what it reads, not this page ([how](../parser-features/README.md)). Every figure is in [parser-features.json](parser-features.json).

Every tag, parser function, variable and behaviour switch that 33 of Wikimedia's wikis have, and whether `mediawiki4s-wikitext` and the modules on it give what MediaWiki gives. The judge is MediaWiki 1.47.1 in a container, with its answers to made-up cases and to the pages that the tests of our modules have.

| State | Names | Meaning |
| --- | --- | --- |
| yes | 114 | every answer is MediaWiki's, to the character |
| partly n/m | 13 | n of m answers are |
| no | 45 | none is |
| no, says so | 50 | MediaWiki's image lacks the name, so nothing was compared; we tell that we lack it |
| not measured | 7 | no judge and we tell nothing, or fewer than 3 cases |

**Silent** is an answer that is not MediaWiki's while we tell no problem. All others that differ are told (`Problem`), so a caller knows of them.

What the page does not say: how much each name is used (to come), and that a name is right in every case. A "yes" stands for its cases, at least 3, asked on a Ukrainian and partly on an English wiki. The numbers of a wiki (`numberofedits`) were asked of an empty one.

## Silent differences

| Name | State | Cases |
| --- | --- | --- |
| `invoke` | partly 808/826, **silent** | `table-of-commons-88`, `table-of-commons-89` |

By language:

| Name | Languages |
| --- | --- |
| `pagename` | en, uk, ar, bn, crh, de, fa, fr, he, hi, ja, ka, pl, sr, th, tr, zh |
| `fullpagename` | crh, tr |
| `ref` | ar, bn, crh, de, fa, fr, hi, pl, sr, tr |

## Gaps

Every name that is not a "yes", those that most wikis have first. A wiki may have a name and never use it.

| Name | Kind | Wikis | State | What we tell |
| --- | --- | --- | --- | --- |
| `babel` | function or variable | 33 | no, says so | `NoFunction:babel` |
| `bcp47` | function or variable | 33 | no | `NoFunction:bcp47` |
| `bidi` | function or variable | 33 | no | `NoFunction:bidi` |
| `cascadingsources` | function or variable | 33 | no | `NoFunction:cascadingsources`, `NoVariable:cascadingsources` |
| `categorysort` | function or variable | 33 | no | `NoFunction:categorysort` |
| `categorytree` | function or variable | 33 | no | `NoFunction:categorytree` |
| `chart` | function or variable | 33 | no, says so | `NoFunction:chart` |
| `commaSeparatedList` | function or variable | 33 | no, says so | `NoFunction:commaSeparatedList` |
| `contentmodel` | function or variable | 33 | no | `NoFunction:contentmodel` |
| `currentversion` | function or variable | 33 | partly 1/3 | `NoVariable:currentversion` |
| `dir` | function or variable | 33 | no | `NoFunction:dir` |
| `directionmark` | function or variable | 33 | partly 3/5 | `NoVariable:directionmark` |
| `displaytitle` | function or variable | 33 | partly 3/4 | `NoFunction:displaytitle` |
| `filepath` | function or variable | 33 | no | `NoFunction:filepath` |
| `formal` | function or variable | 33 | partly 1/3 | `NoFunction:formal` |
| `formatdate` | function or variable | 33 | no | `NoFunction:formatdate` |
| `gender` | function or variable | 33 | partly 40/72 | `NoFunction:gender` |
| `ifexist` | function or variable | 33 | partly 5/6 | `SpecialPage:Version` |
| `int` | function or variable | 33 | partly 2/4 | `MessageNotKnown:edit`, `MessageNotKnown:немає_такого` |
| `invoke` | function or variable | 33 | partly 808/826, **silent** | `MessageNotKnown:x{{C}}`, `MessageNotKnown:zz-nothing`, `NoLanguage:en`, `NoLuaFunction:mw.language:formatDuration`, `NoLuaFunction:mw.title.new(id)`, `SpecialPage:Нема` |
| `isbn` | function or variable | 33 | partly 2/3 | `NoFunction:isbn` |
| `language` | function or variable | 33 | no | `NoFunction:language` |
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
| `pagelanguage` | function or variable | 33 | partly 2/5 | `NoVariable:pagelanguage` |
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
| `revisionsize` | function or variable | 33 | partly 2/3 | `NoVariable:revisionsize` |
| `revisiontimestamp` | function or variable | 33 | no | `NoFunction:revisiontimestamp`, `NoVariable:revisiontimestamp` |
| `revisionuser` | function or variable | 33 | no | `NoFunction:revisionuser`, `NoVariable:revisionuser` |
| `revisionyear` | function or variable | 33 | no | `NoFunction:revisionyear`, `NoVariable:revisionyear` |
| `special` | function or variable | 33 | no | `NoFunction:special` |
| `speciale` | function or variable | 33 | no | `NoFunction:speciale` |
| `statements` | function or variable | 33 | no, says so | `NoFunction:statements` |
| `stylepath` | function or variable | 33 | no | `NoVariable:stylepath` |
| `target` | function or variable | 33 | no, says so | `NoFunction:target` |
| `uic` | function or variable | 33 | no, says so | `NoFunction:uic` |
| `userlanguage` | function or variable | 33 | partly 1/3 | `NoVariable:userlanguage` |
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

The same cases on wikis of several content languages, with MediaWiki's defaults, which a wiki may have changed. They do not count for the states above. Rules for a language (`LanguageRules`) are there for `uk` and `en` alone; for another we tell `NoLanguage`.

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
| `fullpagename` | yes | yes | yes | yes | no, **silent** | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | no, **silent** | yes |
| `ns` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `int` | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `language` | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `sitename` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |
| `langconvert` | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no | no |
| `ref` | yes | yes | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | no, **silent** | yes | no, **silent** | yes | yes | no, **silent** | no, **silent** | yes | no, **silent** | yes |
| `nocontentconvert` | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes | yes |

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
| `formal` | 33 | partly 1/3 |
| `isbn` | 33 | partly 2/3 |
| `lc` | 33 | yes |
| `lcfirst` | 33 | yes |
| `padleft` | 33 | yes |
| `padright` | 33 | yes |
| `rel2abs` | 33 | yes |
| `special` | 33 | no |
| `speciale` | 33 | no |
| `tag` | 33 | yes |
| `titleparts` | 33 | yes |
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
| `canonicalurl` | 33 | yes |
| `canonicalurle` | 33 | yes |
| `filepath` | 33 | no |
| `fullurl` | 33 | yes |
| `fullurle` | 33 | yes |
| `interlanguagelink` | 33 | yes |
| `interwikilink` | 33 | yes |
| `localurl` | 33 | yes |
| `localurle` | 33 | yes |
| `noexternallanglinks` | 33 | no, says so |
| `scriptpath` | 33 | yes |
| `server` | 33 | yes |
| `servername` | 33 | yes |
| `stylepath` | 33 | no |

### Titles and namespaces

| Name | Wikis | State |
| --- | --- | --- |
| `basepagename` | 33 | yes |
| `basepagenamee` | 33 | yes |
| `fullpagename` | 33 | yes |
| `fullpagenamee` | 33 | yes |
| `namespace` | 33 | yes |
| `namespacee` | 33 | yes |
| `namespacenumber` | 33 | yes |
| `ns` | 33 | yes |
| `nse` | 33 | yes |
| `pagename` | 33 | yes |
| `pagenamee` | 33 | yes |
| `rootpagename` | 33 | yes |
| `rootpagenamee` | 33 | yes |
| `subjectpagename` | 33 | yes |
| `subjectpagenamee` | 33 | yes |
| `subjectspace` | 33 | yes |
| `subjectspacee` | 33 | yes |
| `subpagename` | 33 | yes |
| `subpagenamee` | 33 | yes |
| `talkpagename` | 33 | yes |
| `talkpagenamee` | 33 | yes |
| `talkspace` | 33 | yes |
| `talkspacee` | 33 | yes |

### Languages

| Name | Wikis | State |
| --- | --- | --- |
| `bcp47` | 33 | no |
| `commaSeparatedList` | 33 | no, says so |
| `contentlanguage` | 33 | yes |
| `dir` | 33 | no |
| `directionmark` | 33 | partly 3/5 |
| `formatnum` | 33 | yes |
| `gender` | 33 | partly 40/72 |
| `grammar` | 33 | yes |
| `int` | 33 | partly 2/4 |
| `isin` | 1 | no, says so |
| `language` | 33 | no |
| `numberofwikis` | 33 | no, says so |
| `pagelanguage` | 33 | partly 2/5 |
| `plural` | 33 | yes |
| `uic` | 33 | no, says so |
| `userlanguage` | 33 | partly 1/3 |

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
| `time` | 33 | yes |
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
| `revisionsize` | 33 | partly 2/3 |
| `revisiontimestamp` | 33 | no |
| `revisionuser` | 33 | no |
| `revisionyear` | 33 | no |
| `shortdesc` | 1 | no, says so |
| `translatablepage` | 4 | no, says so |
| `translation` | 4 | no, says so |

### The wiki

| Name | Wikis | State |
| --- | --- | --- |
| `currentversion` | 33 | partly 1/3 |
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
| `ifexist` | 33 | partly 5/6 |
| `ifexpr` | 33 | yes |
| `switch` | 33 | yes |

### Modules and Wikidata

| Name | Wikis | State |
| --- | --- | --- |
| `invoke` | 33 | partly 808/826, **silent** |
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
