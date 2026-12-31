# Parsers of wikitext that are not compared

Written by `parser-features/make.py`: change `parser-features/archive.tsv`, not this page ([how](../parser-features/README.md)).

[The comparison](parser-features.md#at-a-glance) shows the parsers that were run. Here is everybody else of the wiki's list [Alternative parsers](https://www.mediawiki.org/wiki/Alternative_parsers) (revision 8788303 of 2026-12-15), and some that it does not have.

- We looked at each shortly, by its source or its documentation, and ran none. This is no judgement of how well a parser does what it does.
- A licence, few users, or what the authors say of their aims is no reason. [The bar](parser-features.md#parsers-that-make-a-page) is that of the comparison.
- A parser comes back when its reason no longer holds: each line has the day of our look.

## Candidates, not run yet

No reason below holds for them. Their tier follows from a run. Where a run needs more than a small program of ours, the table says what.

| Parser | What it gives | Written in | Last change | What its source or documentation shows | Looked at |
| --- | --- | --- | --- | --- | --- |
| [JAMWiki](https://sourceforge.net/projects/jamwiki/) | HTML, as a wiki of its own | Java | 2016-10 | Old, but it puts templates in, with `#if`, `#ifeq`, `#switch`, `#expr` and others (`ParserFunctionUtil.java`). A run needs its module jamwiki-core of 2016 built with the Java and the libraries of its time, and the templates written into its database, which the module sets up in a folder by itself (`JAMWikiUnitTest.java`) | 2026-12-31 |
| [libmwparser](https://archive.softwareheritage.org/browse/origin/directory/?origin_url=https://gitorious.org/wikiparser/wikiparser.git) | expanded text and HTML | C | 2011-12 | Old, and gone from its own address, but Software Heritage has the source; its README names templates, parser functions, magic words and `<gallery>`. A run needs its C code of 2011 built with Eina, ICU, PCRE and libxml2 of that time; its README calls it unfinished and says that the check for infinite loops is still to be finished | 2026-12-31 |
| [mediawiki2latex](https://packages.debian.org/sid/mediawiki2latex) | LaTeX, PDF, EPUB, ODT and HTML | Haskell | 2026-12 | By default it reads the HTML that MediaWiki made; only with `--mediawiki` or `--internal` it reads wikitext, and with the first the wiki puts the templates in (its manual, `mediawiki2latex.1.in`). With the second it turns those of a list into commands of LaTeX (`latex/templates.user`). On the wiki's list it is called wb2pdf. A run needs a wiki beside it, from which it loads the page, and a whole LaTeX; one by default would measure MediaWiki | 2026-12-31 |
| [MwParserFromScratch](https://github.com/CXuesong/MwParserFromScratch) | a tree, and wikitext from it | C# | 2025-01 | The arguments of a call can be set, and the tree is written back as wikitext, both in its README | 2026-12-31 |
| [Mylyn WikiText](https://github.com/eclipse-mylyn/org.eclipse.mylyn) | HTML and other formats | Java | 2026-12 | Puts templates in that the caller hands over, with parameters and dates, but without parser functions (`TemplateProcessor.java` of `mylyn.docs`). A run needs a Java program of ours that hands its library the templates; its newest packages at Maven Central are of 2023, its source is of 2026 | 2026-12-31 |
| [ParseWiki](https://github.com/wiki-connect/ParseWiki) | templates, links, citations and categories as objects, and wikitext from them | PHP | 2025-07 | Changes the parameters of a call and writes it back (`src/DataModel/Template.php`) | 2026-12-31 |
| [react-wikitext](https://www.npmjs.com/package/react-wikitext) | components of React, and HTML by React | TypeScript | 2026-12 | Puts templates in that the caller hands over, with parser functions (`src/expand`) | 2026-12-31 |
| [smc.mw](https://github.com/lambdafu/smc.mw) | HTML | Python | 2018-03 | Old, but it puts templates in, with `#if`, `#ifeq`, `#switch`, `lc` and `uc` (`smc/mw/preprocessor.py`). A run needs Python 2.7 or 3.3, for which it was written, with a grako and an lxml of that time | 2026-12-31 |
| [TomeRaider export](http://web.archive.org/web/20161002082326/http://infodisiac.com/Wikipedia/YourOptions.html) | a file for the reader TomeRaider, by way of files with HTML | Perl | 2008-05 | Old, but it puts templates in, with `#if`, `#ifeq`, `#ifexist` and `#switch`, and cuts `#expr` out (`WikiToTomeTemplates.pl`, in the web archive). A run needs its Perl scripts of 2008 with a whole dump made for them, and the HTML taken from the files that its first two phases leave for the third | 2026-12-31 |
| [WikiCloth](https://github.com/nricciar/wikicloth) | HTML | Ruby | 2026-12 | Puts templates in that the caller hands over, with variables, `#if`, `#ifeq`, `#switch` and `#expr` (`lib/wikicloth/wiki_buffer/var.rb`); footnotes, `<poem>` and `<math>` | 2026-12-31 |
| [WikiExtractor](https://github.com/attardi/wikiextractor) | plain text of the pages of a dump, or simple HTML | Python | 2026-10 | Puts templates in, with parser functions and an entry for `#invoke` (`wikiextractor/extract.py`) | 2026-12-31 |
| [wikiparser-java](https://github.com/javalc6/wikiparser-java) | expanded text and HTML | Java | 2026-12 | Puts templates in, with parser functions and Lua modules (`TemplateParser`); its classes for Lua are partly copies of those of Bliki, which is compared | 2026-12-31 |
| [WikiTaxi](https://www.yunqa.de/delphi/apps/wikitaxi/index) | pages in a window of its own, as a reader of a dump | a program for Windows, no source | 2015-07 | Old, but it has templates and parser functions, by its history of versions. The date is that of the file of its importer 1.3.1. A run needs Windows, or a stand-in for it, with a window: the program shows a page there, and its manual names no way to have the page as text or HTML | 2026-12-31 |
| [wtf_wikipedia](https://github.com/spencermountain/wtf_wikipedia) | plain text, and the parts of a page as data; HTML by a plugin | JavaScript | 2026-12 | Works out `#if`, `#ifeq`, `#expr` and many known templates by rules of its own (`src/world/templates`); it does not take the text of a template from its page | 2026-12-31 |

## They read wikitext by a parser that is compared

To compare them would be to compare that parser twice.

| Parser | What it gives | Written in | Last change | Facts | Looked at |
| --- | --- | --- | --- | --- | --- |
| [parsoid of npm](https://www.npmjs.com/package/parsoid) | HTML, and wikitext from it | JavaScript | 2021-04 | An old release of Parsoid, from before it was written anew in PHP; Parsoid itself is compared | 2026-12-31 |
| [wiktextract](https://github.com/tatuylonen/wiktextract) | the entries of a Wiktionary as data | Python | 2026-12 | Reads wikitext by wikitextprocessor (`pyproject.toml`) | 2026-12-31 |
| [wiktionary-dumps](https://github.com/excarnateSojourner/wiktionary-dumps) | lists of terms and forms of the English Wiktionary | Python | 2026-09 | Reads wikitext by wikitextparser (`import wikitextparser` in ten of its scripts) | 2026-12-31 |
| [XWiki Rendering](https://www.xwiki.org/) | HTML and other formats | Java | 2026-12 | Its own repository has no parser of MediaWiki's wikitext; the extension that adds it reads by Bliki (`mediawiki-syntax-bliki/pom.xml` of xwiki-contrib/mediawiki) | 2026-12-31 |

## They do not read wikitext

The table says what they read.

| Parser | What it gives | Written in | Last change | Facts | Looked at |
| --- | --- | --- | --- | --- | --- |
| [mw2html](https://barnesc.blogspot.com/2005/10/mw2html-export-mediawiki-to-static.html) | a copy of a wiki as files of HTML | Python | 2013-01 | Loads the pages of a running MediaWiki as HTML (`mw2html.py` of the copy samuell/mw2html) | 2026-12-31 |
| [other wiktionary parsers](https://www.mediawiki.org/wiki/Alternative_parsers) | no program | – | unknown | Not a parser: the entry of the wiki's list is a link to a question, whose answers name others | 2026-12-31 |
| [Tero-dump](http://web.archive.org/web/20050309053335/http://www.hut.fi/~tkarvine/tero-dump/) | a copy of Wikipedia as files of HTML | a set of rules for a web server | unknown | Loads the pages of a running MediaWiki as HTML with `wget`, by its own page (of 2005, in the web archive) | 2026-12-31 |
| [Wikiwyg](http://web.archive.org/web/20081216011148/http://www.wikiwyg.net/) | an editor in a page for wikis | JavaScript | 2012-08 | Turns the HTML of its editor into the markup of other wikis, and back. We looked at three copies, audreyt/wikiwyg-js, foswiki/WikiwygContrib and gitpan/Kwiki-Wikiwyg: they are for Socialtext, TWiki and Kwiki, and no file of theirs is named for MediaWiki's markup | 2026-12-31 |
| [wiktei](https://github.com/hcholm/wiktei) | entries of the English Wiktionary in TEI | Python | 2026-12 | Reads the HTML of Parsoid, by its README | 2026-12-31 |
| [WiktionaryParser](https://github.com/suyashb95/WiktionaryParser) | entries of the English Wiktionary as data | Python | 2025-07 | Reads the HTML of the wiki's pages (`wiktionaryparser/core.py`, by BeautifulSoup) | 2026-12-31 |

## They take a few fields

Of one kind of page or of one wiki, or a few parts of a page and no more.

| Parser | What it gives | Written in | Last change | Facts | Looked at |
| --- | --- | --- | --- | --- | --- |
| [Wiki-infobox-parser](https://github.com/0x333333/wiki-infobox-parser) | the infobox of a page as JSON | JavaScript | 2015-11 | Takes the values of the infobox of an article of Wikipedia, nothing else, by its README | 2026-12-31 |
| [wiki-tools](https://github.com/sanskrit-coders/wiki-tools) | the sections of a page, and the page with sections added or deleted | Scala | 2017-06 | Divides a page at its headings, adds and deletes sections and writes the page back (`Section.scala`). It reads no call of a template, so it changes none, and it writes no HTML | 2026-12-31 |

## They cannot reach the bar of either table

Their source shows it, whatever their age: they put no templates of a MediaWiki wiki into a page, and they do not change a call of a template and write it back. A run could show only what else they do, which may be much.

| Parser | What it gives | Written in | Last change | Facts | Looked at |
| --- | --- | --- | --- | --- | --- |
| [DKPro JWPL](https://github.com/dkpro/dkpro-jwpl) | a page as objects, or as HTML | Java | 2026-09 | Its module dkpro-jwpl-parser has a parser of its own (`ModularParser.java`); only the modules `-api` and `-util` use Sweble, which is compared. For a page: a call becomes its name and arguments as text, or nothing, or what rules for some templates of the German Wikipedia say (`ShowTemplateNamesAndParameters.java`, `FlushTemplates.java`, `GermanTemplateParser.java`); none of these takes the text of a template. For a change: gives objects (`ParsedPage`) and HTML (`HtmlWriter.java`); a search of the module found nothing that writes wikitext | 2026-12-31 |
| [gensim.segment_wiki](https://radimrehurek.com/gensim/scripts/segment_wiki.html) | the title, the names of the sections and the plain text of the articles of a dump, as JSON | Python | 2025-10 | For a page: deletes every call (`remove_template` in `gensim/corpora/wikicorpus.py`); no template is put in, and no HTML is written. For a change: writes lines of JSON (`gensim/scripts/segment_wiki.py`), no wikitext | 2026-12-31 |
| [LuaWiki](https://github.com/LuaWiki/LuaWiki) | HTML, as a wiki of its own | Lua | 2024-04 | For a page: its templates are in a language of its own, with `$name` for a parameter (`luawiki/core/preprocessor.lua`), so it cannot put in those of a MediaWiki wiki that have parameters or functions; one of plain text would go in. For a change: writes HTML; a search and a look at its main files found nothing that writes wikitext from what it read | 2026-12-31 |
| [Pandoc](https://pandoc.org/) | HTML, plain text, wikitext and many other formats | Haskell | 2026-12 | For a page: puts no template in. Most calls are kept as raw text, which its HTML leaves out, and others, as `{{#if:…}}`, stay as ordinary text with their braces (`template` in `src/Text/Pandoc/Readers/MediaWiki.hs`). For a change: writes a document as wikitext (`Writers/MediaWiki.hs`), with a call as that same text, so a value of a call cannot be reached. It was not run: how well it converts pages without templates is not judged here | 2026-12-31 |
| [parse-wiki-text-2](https://crates.io/crates/parse-wiki-text-2) | a tree with the place of each node | Rust | 2026-05 | It goes on with parse_wiki_text, and is not on the wiki's list. For a page: a call is a node, and its documentation leaves putting templates in to an earlier step (`src/lib.rs`). For a change: a search found nothing that writes the tree as wikitext | 2026-12-31 |
| [scatter-wikitext](https://crates.io/crates/scatter-wikitext) | HTML, links, categories and sections | Rust | 2026-12 | For a page: puts no templates in, as its README says; a call becomes a box with its source. Its sister scatter-wikitext-expand, which puts them in, was run. For a change: its tree has the places of what stands in the source, but none for the elements that it makes itself, as paragraphs and lists (`src/lib.rs`), and is written as HTML (`src/tree.rs`); a search and a look at its main files found nothing that writes wikitext | 2026-12-31 |
| [tree-sitter-wikitext](https://crates.io/crates/tree-sitter-wikitext) | a tree with the place of each node, for editors of code | C | 2026-06 | For a page: a grammar, which makes a tree and puts no templates in (`grammar.js`, README). For a change: its tree has the place of each node, and nothing writes a changed tree as wikitext | 2026-12-31 |
| [wikitext-parser](https://crates.io/crates/wikitext-parser) | a tree, in part | Rust | 2023-08 | For a page: a call is a node (`src/wikitext.rs`); a search and a look at its main files found nothing that puts a template in or writes HTML. For a change: a piece of text with its calls can be written as wikitext (`Display` in the same file), but not a section nor a page | 2026-12-31 |
| [YaCy](https://yacy.net) | HTML for the index of its search engine | Java | 2026-12 | For a page: takes the marks of a call away and leaves the words inside, the name of the template too, but for coordinates (`net/yacy/data/wiki/WikiCode.java`); no template is put in. For a change: its interface only turns wikitext into HTML (`WikiParser.java`) | 2026-12-31 |

## No change for three years, and short of the bar

Neither the source was changed nor a release made for three years, and by the documentation or the source something is missing that a table of the comparison asks for. Age alone archives nobody.

| Parser | What it gives | Written in | Last change | Facts | Looked at |
| --- | --- | --- | --- | --- | --- |
| [DizzyLogic Wiki Parser](https://github.com/dizzylogicc/WikiParser) | plain text, and XML of the structure | C++ | 2021-05 | Has rules of its own for some templates of the English Wikipedia, as `convert`, `lang`, quotes and pictures (`WikipediaParser.h`), and by its README skips those that it does not understand, and tables; the text of a template is not put in | 2026-12-31 |
| [FlexBisonParse](https://github.com/crosslink/FlexBisonParse) | a tree as XML, or HTML | C | 2013-06 | A call is a node, and nothing puts a template in (`wikiparse.y`, `wiki2html.y`); a search found nothing that writes wikitext back | 2026-12-31 |
| [InstaView](https://en.wikipedia.org/?curid=4040745) | HTML, as a preview while one edits | JavaScript | 2021-02 | Templates stand in its list of what is still to do, at the head of the script, and nothing in it reads `{{`. The date is that of the last change of the script on the English Wikipedia | 2026-12-31 |
| [InstaView for Node.js](https://github.com/cscott/instaview) | HTML | JavaScript | 2013-06 | Templates stand in its list of what is still to do (`main.js`) | 2026-12-31 |
| [Kiwi](https://github.com/aboutus/kiwi) | HTML | C | 2012-10 | Leaves a mark in the page for each call, for the calling program to replace; prints `{{{1}}}` as it stands (`src/syntax.leg`); no parser functions | 2026-12-31 |
| [Marker](https://github.com/rdblue/marker) | HTML and plain text | Ruby | 2012-07 | A call runs a method of the calling program, not a template of a wiki (`lib/marker/templates.rb`); no parser functions | 2026-12-31 |
| [mediawiki-parser (Haskell)](https://github.com/bgamari/mediawiki-parser) | a tree | Haskell | 2023-12 | A call is a node, nothing puts a template in, and nothing writes the tree back (`src/Data/MediaWiki/Markup.hs`) | 2026-12-31 |
| [mediawiki-parser (Python)](https://github.com/peter17/mediawiki-parser) | HTML and plain text | Python | 2022-09 | Puts templates in with their parameters (`mediawiki_parser/preprocessor.py`), but has no parser functions; writes no wikitext back | 2026-12-31 |
| [Mediawiki2HTML Machine](https://github.com/JohannesBuchner/mediawiki2html_machine) | HTML | PHP | 2017-05 | Replaces `{{PAGENAME}}` and writes any other call as the text "Interwiki: name » arguments" (`parseRaw.inc.php`) | 2026-12-31 |
| [parse_wiki_text](https://crates.io/crates/parse_wiki_text) | a tree with the place of each node | Rust | 2019-02 | A call is a node, nothing puts a template in (`src/template.rs`), and nothing writes the tree back. Its repository is gone; the package is there. parse-wiki-text-2 goes on with it and has a line of its own | 2026-12-31 |
| [PHP-Wikipedia-Syntax-Parser](https://github.com/donwilson/PHP-Wikipedia-Syntax-Parser) | sections, tables, templates, infoboxes, links, citations and more of an article, as an array | PHP | 2017-04 | Has rules of its own for some templates of the English Wikipedia, as `convert`, and for `formatnum`, `lc` and `uc`, but does not put the text of a template in, and writes neither a page of HTML nor wikitext (`wiki_parser.php`) | 2026-12-31 |
| [PHP5 WP](https://github.com/d2g/WikiParser) | HTML | PHP | 2013-05 | Reads a call and puts nothing in its place (`plugins/templates.class.php`); another plugin has variables as `CURRENTMONTH`, by its settings switched off (`plugins/simplevariables.class.php`) | 2026-12-31 |
| [Saya.Parser.Wiki](https://archive.softwareheritage.org/browse/origin/directory/?origin_url=https://github.com/saki7/saya) | a tree | C++ | 2015-04 | A call is a node, and nothing puts a template in (`grammar.hpp`, in the state that Software Heritage has of 2015; later states and the repository are without it) | 2026-12-31 |
| [Text_Wiki_Mediawiki](https://pear.php.net/package/Text_Wiki_Mediawiki/) | HTML and other formats | PHP | 2018-02 | Has 21 rules for markup, none for templates; its repository is closed for changes | 2026-12-31 |
| [txtwiki.js](https://github.com/joaomsa/txtwiki.js) | plain text | JavaScript | 2012-11 | Puts no templates in: its example asks the wiki for the expanded text (`query.js`) | 2026-12-31 |
| [Waikiki](https://phabricator.wikimedia.org/diffusion/SVN/browse/trunk/parsers/graveyard/Waikiki/) | HTML, as a reader of a dump | C++ | 2011-05 | Puts messages of the interface in (`{{msg:…}}`), without parameters, and four variables; of any other call it leaves the words inside, no template and no parser functions (`TParser.cpp`). The date is that of its move to a folder called graveyard | 2026-12-31 |
| [wik2dict](https://github.com/guaka/wik2dict) | files for programs that read DICT | Python | 2022-01 | Puts the text of a template in only by its name, without parameters, and only from the old dumps in SQL; from those in XML it takes the messages of the interface (`Providers.py`). A call with arguments stays as its words (`Parser.py`) | 2026-12-31 |
| [wiki2pdf](http://web.archive.org/web/20171108220513/http://wiki.auf-trag.de/) | LaTeX and PDF | Python | 2007-10 | A page that ran the program that WikiPDF goes on with: it deletes every call (`wiki2latex.py`) | 2026-12-31 |
| [Wikifilter](http://wikifilter.sourceforge.net/) | HTML, as a part of a web server | a program for Windows, no source | 2006-05 | Puts templates in with parameters and defaults, by its manual. Neither that nor the names inside its program have `#if`, `#ifeq`, `#switch` or `#expr`; variables and `localurl` are there | 2026-12-31 |
| [WikiOnCD](https://github.com/BackupTheBerlios/wikioncd-svn) | HTML, as a reader of a dump | Perl | 2006-01 | Puts templates in with their parameters (`w2h.pl`), but has no parser functions; writes no wikitext back | 2026-12-31 |
| [WikiPDF](https://sourceforge.net/projects/wikipdf/) | LaTeX and PDF | Python | 2007-10 | Deletes every call (`wiki2latex.py`) | 2026-12-31 |
| [Wikipedia Dump Reader](https://launchpad.net/wikipediadumpreader/) | HTML, as a reader of a dump | Python | 2009-08 | Works out `formatnum:`, `main` and `reflist`, and shows any other call as its name with its arguments (`macroGeneric` in `dumpReader.py`); it does not take the text of a template | 2026-12-31 |
| [wikipedia-js](https://github.com/kenshiro-o/wikipedia-js) | simple HTML of an article that it loads | JavaScript | 2016-08 | Has rules for three kinds of templates of the English Wikipedia, and writes any other call as its arguments in brackets (`lib/converter/wikiToHTMLConverter.js`); the text of a template is not put in | 2026-12-31 |
| [Wiky](https://github.com/tanin47/wiky) | HTML | Ruby | 2011-10 | Knows no templates: nothing in its source reads `{{` | 2026-12-31 |
| [Wiky.js](https://github.com/tanin47/wiky.js) | HTML | JavaScript | 2012-10 | Knows no templates: nothing in its source reads `{{` | 2026-12-31 |
| [Wiky.php](https://github.com/lahdekorpi/Wiky.php) | HTML | PHP | 2014-05 | Knows no templates: a list of patterns for other markup | 2026-12-31 |

## Not to be had

Neither source nor program was found, at the address nor in web archives nor by name.

| Parser | What it gives | Written in | Last change | Facts | Looked at |
| --- | --- | --- | --- | --- | --- |
| [Perl Wikipedia Toolkit](http://mj41.cz/wiki/Perl_Wikipedia_Toolkit) | unknown | Perl | unknown | Its page answers 404. The web archive has the page, which links to a repository for the code, but nothing of that repository. Of a second address, wiki.kn.vutbr.cz/mj/attach/Wikipedia/, it has listings of folders of 2009 with examples of what the program wrote and pieces of dumps; we saw no program in them. Software Heritage and a search by name on GitHub have nothing | 2026-12-31 |
| [WikiPress Publisher](http://wiki.wikipress.de/WikiPress:Wiki_Press_Publisher) | unknown | unknown | unknown | Its address does not answer. The web archive has only an error in the place of the page; Software Heritage and a search by name on GitHub have nothing by this name | 2026-12-31 |
