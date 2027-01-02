# Decisions and known gaps of `mediawiki4s-wikitext-lua`

What the module does where MediaWiki leaves a choice, where it does otherwise than MediaWiki 1.47, and what it does not have. A new decision or gap goes
here. How it is checked against MediaWiki is in [CONTRIBUTING.md](../CONTRIBUTING.md#the-wikitext-parser).

## The packages

- Each uses only those before it: `lua.value` (plain values, texts, numbers, errors), `lua.parser` (a tree of a chunk), `lua.vm` (tables, functions, the
  machine and its limits), `lua.lib` (Lua's libraries as LuaSandbox leaves them) and `lua.scribunto` (what Scribunto has in PHP). `lua` itself has only
  what others use: `LuaModules` and `LuaLimits`.

## Values

- `pairs` and `#` go by the layout of a table in Lua 5.1's C source, so a list in a page has the order that MediaWiki gives it. A **table or a function as
  a key** goes by its address there, which changes from run to run; here it goes by when it was made.
- **The sign of a NaN**: MediaWiki writes `0/0` as `-nan` and `-(0/0)` as `nan`, as the C library does on its computers. So does the module.
- A number as text ends at a zero byte: `tonumber("10\0 20")` is 10, as in C.

## The language

- **What the errors say** is Lua's own, with its line (the one that the reader had reached when it wrote the instruction, often the end of an expression)
  and its name of the value (`local 'x'`, `field '?'`, or none). One name is by chance in Lua: that of a value after `in` that cannot be called, for which
  it shows whatever its register held before. Here such a message has no name.
- **Lua's limits are kept**: 200 calls in one another by way of C ("C stack overflow"), 16,384 of Lua's own ("stack overflow"), 200 levels of syntax,
  200 variables and 60 variables of functions around in a function. A program can catch the first two, as there.
- **The stack of the computer's thread** may end before Lua's 16,384 calls. The program is then stopped, and no `pcall` catches it: what it gave would else
  depend on the computer. On a thread as Java makes it that is after about 900 calls in one another, so `LuaModules` expands each page on a thread
  of its own with a stack of 1 GB, of which only what is used is taken. The page source is asked on that thread. An interrupt of the caller is passed on
  to it.
- After a first "stack overflow" LuaSandbox lets the next one come only after about 20,000 calls; here it is 16,384 each time.
- **A function that needs over 250 registers** is refused there ("function or expression too complex"), as with 200 variables and a call with 60 arguments.
  Here it runs.
- **An error in the handler of an `xpcall`** ends the program, as in LuaSandbox, and no `pcall` around catches it.

## The libraries

- `math.sin`, `exp`, `log`, `pow` and their like are Java's, whose last bit may be another than that of the C library. A number as text has 14 digits,
  which hide it but for one that is nearly a half of the last digit.
- `math.random` gives the numbers of MediaWiki, those of glibc's `rand_r`. A module that begins them by `os.clock()` (`Модуль:Sports table` does, for the names
  of notes) gets others on each view of the page in MediaWiki. Here `os.clock()` goes by the work done, so the page is the same each time.
- A pattern that begins with a plain character or with `%b` is not tried at each place: the search goes to the next place that has the character. That
  counts as the work of trying each, so the limits and `os.clock()` are as they would be without it (`MatcherSpec` compares the two).
- `os.time` and `os.date` know only UTC, whatever the wiki's own zone is.
- `loadstring`, `load`, `coroutine`, `io` and what else LuaSandbox does not give is not there. What Lua's own tests ask of it is left out of the suite,
  each place with its reason in `src/test/resources/suites/lua-5.1.tsv`.

## The limits of work and memory

- **Work is counted, not timed**: a step is what LuaSandbox does in about 10 ns, so 1,000,000,000 of them stand for Wikimedia's 10 s. The same page gives the
  same on a slow computer. The count is an estimate: a module near the limit may be stopped here and not in MediaWiki, or the other way round. A loop with
  nothing in it is stopped in less than half the time that LuaSandbox gives it.
- What takes Java much longer than C (an error that is caught, `string.format`, a number read from a text) counts for more, so that a program does not run
  long past the 10 s. That is no promise of a time: on one computer 51 endless programs, each written against one kind of work, ended within 20 s
  (`HostileLua`). What reads or copies much must count by its size, which `WorkSpec` asks of each function of Lua's own libraries. For what a module asks of
  the host (`mw.ustring`, `mw.text`, `mw.uri`, a frame and so on) `HostLimitsSpec` runs endless programs (`HostileModules`), one or more for each function
  that takes a long text or table, and counts calls that take long for a short text (a number, a date). A text that the host takes apart (wikitext, an address, JSON) counts 150 ns a byte, more than it often takes.
- **Memory is what a program still uses**, found by walking all that it can reach whenever it has taken another quarter of the limit; the walk counts as work.
  What the host holds for it counts too: child frames and up to 100 texts that were expanded for the running module, which MediaWiki has in PHP's memory
  and does not count, and arrays that are being made of tables.
  C counts what the garbage collector has not taken away yet as well, so a wasteful program may go on here and be stopped there.
- Equal texts count each time they are made; C keeps one of them. So `t[i] = s .. 'y'` for a long `s`, forty times, may pass the limit here alone.
- The texts that stand in a chunk itself do not count: machines share them, and they are no more than the page of the module.
  Nor do the names that `type` gives, of which there is one text each, as in C.
- The arguments of a call count until it ends, also when the function no longer uses them. What only a weak table holds counts, and a weak table never loses
  a value: in Lua too nobody can tell when it would.
- Nothing catches a passed limit, neither `pcall` nor `xpcall`, and each later module of the page is stopped at once.
- The limits cost about a tenth of the time (ten small programs, JDK 21, December 2026: 12 % in the mean, `string.format` up to a half).

## Modules in a page

- **Calls in an error's text are expanded** (`error('{{#expr:1+1}}', 0)` shows 2), as MediaWiki does: the text is put into a message before the message's
  calls are expanded. A `<nowiki>` beside such a call stays as it is written there, and is the mark of a tag here.
- **A module's own text counts as work** each time a page has it read, also when it was kept from an earlier page, so that a page always gives the same.

- **After an outermost call that is given up** (a problem, and the call stays as it is written) the next call begins with a new machine: what the stopped
  module has left half done, and data of `mw.loadData` with marks of tags that are forgotten, must not reach it. So data may be loaded again after such a
  call. It takes about 0.4 ms. Work and memory go on being counted for the page.

- Scribunto's own Lua files run as they are (`scripts/scribunto-files.sh`); only what they ask of PHP is written here, and two functions (`mw.clone` and the next point's). `mw.clone` is done by
  the host as long as no metamethod has a say in the copy: each `{{#invoke}}` copies all global tables. The copy has the order that Lua's has, and costs the
  work that Lua's would. A table remembers the layout of its copies until it gets a new key, and they share its keys until one of them gets one.
- `mw.loadData` looks through the data by a function of the host too (`DataCheck`), for the work that Scribunto's own `validateData` costs. What it finds wrong,
  a table with a metatable, or one more than a hundred tables deep goes to Scribunto's own, which tells what is wrong. It is found by its name, a local
  variable of `mw.lua`; when a new version of the file has none, no module runs and the tests fail.
- **What is not here is never `nil` in silence.** A module that looks for `mw.wikibase`, `mw.smw`, a `mw.ext.…` but `ParserFunctions`, `data` and, where the wiki has the tag, `TemplateStyles`, or a library that
  is still to come leaves its call as it is written, with the problem `NoLuaLibrary`, and no `pcall` hides that. For a wiki that does not have the library
  either, `LuaModules.without` makes it `nil`. An unknown name (`mw.other`) is `nil`, as there. Two ways past this are open: `rawget(mw, 'wikibase')` is
  `nil`, and `pairs(mw)` does not have the libraries that are missing. Gap: `mw.ext.proofreadPage`, which tells modules of index pages and how far scans are proofread, for 80 pages of the English Wikisource and 6 of the French by their templates, and in the tables of contents of some works.
- **The blanks around the first argument of `frame:callParserFunction`** do not count for the functions of MediaWiki and its small extensions, and do for `#property` and `#statements`, which find no such
  property, as in MediaWiki.
- `getmetatable(mw)` and `getmetatable(mw.ext)` give the tables that do this, where MediaWiki has none.
- **An error of a module is MediaWiki's notice and no problem**, since the page of the wiki has it too. A passed limit of work or memory is a notice and a
  problem. Where the computer's stack ends, the call stays as it is written, with the problem `luaDepth`.
- The class `mw-scribunto-error-…` of a notice is MediaWiki's only for an error without a place in a module: else MediaWiki makes it of the whole trace. So
  two notices with the same words may be the same text here and not there, which a page that compares them (`{{#ifeq:}}`) shows.
- MediaWiki numbers the marks of tags (`UNIQ…QINU`) of a page with modules from 1, here from 0. Only a module that takes a mark apart shows it.
- A module, a style sheet (`Module:A/styles.css`, as a wiki with TemplateStyles has it) and data on a page of JSON are known by the page's name, as MediaWiki knows them by default; a page whose content model was changed by hand is
  read by its name here too.
- A **text that a module gives** loses what is not UTF-8, as there: half a letter of `string.sub` becomes U+FFFD.

## `mw.ustring` and `mw.text`

- The patterns of `mw.ustring` are matched by a matcher of our own (`UstringMatcher`) on the bytes of the text, which follows the regular expression that
  Scribunto makes of them, and not Lua's own rules: the errors, `$` before a last new line and a `%b()` that is tried again are PCRE's. 150,000 random
  calls gave the same as MediaWiki.
- **A mistake of PCRE 10.42 is kept**, since pages are written against it: after a repeat of `%A`, `%C`, `%D`, `%L`, `%P` or `%U` before another of these
  the repeat gives nothing back, so `%D+%C` finds nothing in `їж.` (`KeptRepeats`).
- `%z` before a digit is another character, as there: Scribunto writes it as `\0`, and PCRE reads up to two octal digits after that as one number with it.
- PCRE's own limit of tries is not here: a pattern that tries every way ends at the limit of work, a problem, where MediaWiki gives an error of Lua's.
- **Characters newer than Unicode 14** may be in another class than in MediaWiki: PCRE there knows 14, Java 21 knows 15, and the normal forms there are
  those of 16. All others were compared, each code point in each class, in capitals, small letters and the four forms.
- `mw.ustring.upper` and `lower` (and `string.uupper`, `ulower`) are those of `mw.language`, as there, and follow no rules of a language: MediaWiki has
  such only for a first letter (`ucfirst`).
- `require('ustring')` gives the functions of `mw.ustring`. In Scribunto it is a version in Lua, with some other errors; its other files
  (`ustring/upper` and so on) are not there.
- `mw.text.unstrip` gives a `<nowiki>` with its tags where only calls are expanded, as `action=expandtemplates` does, and in a page as it is viewed (`HtmlRenderer`)
  its text alone. So the hidden data of a citation has no tag. Where they are too deep in one another or too long, the call stays as it is written.
- `mw.text.jsonEncode` writes a number as PHP does.
- Scribunto's own tests of these libraries run in `ScribuntoSuiteSpec`; those that need what LuaSandbox 4.1.4 does not have are listed with the reason in
  `src/test/resources/suites/scribunto.tsv`.

## `mw.uri`, `mw.html`, `mw.hash` and `mw.svg`

- `mw.uri` writes an address and a place in a page as the parser functions `fullurl` and `anchorencode` do, so on a wiki whose `$wgFragmentMode` begins
  with `html5`. A title of another wiki has the address that the wiki's map of prefixes gives; a prefix that is not there leaves the call as it is
  written, with the problem `OtherWiki`.
- `mw.hash` has what Java has: `md2`, `md5`, `sha1`, `sha224` to `sha512`, `sha512/224`, `sha512/256`, `sha3-…`, `adler32`, `crc32b` and `crc32c`. Another
  algorithm of PHP's is the problem `NoLuaFunction`, and only a name that PHP does not know either is Lua's error. `listAlgorithms` gives PHP 8.3's list.
- `mw.svg` puts an image in the page as a mark (`…-item-…`), which stands in `Expansion.marked` and for which `Expansion.tags` has nothing;
  `Expansion.text` has the image. A `style` of over 10,000 characters is the problem `NoLuaFunction`: MediaWiki's check of it would take too long.

## `mw.title` and `mw.site`

- **What a module asks of a page is what the `PageSource` tells**: `exists`, `id` (from `PageSource.ids`), `isRedirect`, `redirectTarget`, `getContent`.
  Each title costs one of the page's expensive questions, once, as there.
- **What only a wiki can tell is the problem `NoLuaFunction`**: a page asked for by its number (`mw.title.new(5)`), the categories of a page, what protects it from another page (`cascadingProtection`) and `mw.site.stats.pagesInNamespace`. Its own protections (`protectionLevels`) are those of `PageSource.protections`, and the numbers of `mw.site.stats` those of
  `PageSource.numbers`, asked for when a module first reads one. A special page exists when the wiki lists its
  name (`ExpansionSite.specialPages`); whether another does is the problem `SpecialPage`. The address of a page by a prefix that `ExpansionSite.interwiki` lacks is the problem `OtherWiki`.
- **`isDisambiguationPage`**, a field of the extension Disambiguator, is what `PageSource.disambiguations` tells, `nil` in a wiki that does not list its switch. Each question costs one of the page's expensive
  questions, also a second one about a page, as there; one title table asks once. A page that the source does not know is the problem `PageNotKnown`.
- **Known gap: `pageImage` and `pageAssessments`**, the fields of PageImages and PageAssessments, are the problem `NoLuaFunction` in every wiki, since nothing here tells whether it has these extensions ([a design](../../docs/superpowers/specs/2026-12-31-title-fields-design.md)). Any
  other field that is not known is `nil` without a problem, as in MediaWiki.
- **What a module asks of a file** (`mw.title.new('File:…').file`) is what `PageSource.files` tells: `exists`, `width`, `height`, `mimeType`, `size` and
  `length`. When that does not know the file, `filesExist` is asked: a file that is missing by either is missing. Any other is the problem
  `PageNotKnown` with the name `Media:…`. The source is asked once a page, and each new title object costs one of the page's expensive questions, as there.
- **A file with pages** (PDF, DjVu, TIFF) has the size of its first page, as in MediaWiki, and as many `pages` as it has. The size of any other page, which the API does not tell, is the
  problem `NoLuaFunction` with `mw.title.file.pages` when a module reads it. Gap: one that goes over it with `pairs` or `next` finds nothing. `metadata` and `languages`
  of a file that is there are such a problem too.
- `mw.site.interwikiMap` gives the prefixes that the caller gave (`ExpansionSite.interwiki`, from `meta=siteinfo`), in their order; without them it is
  the problem `NoLuaFunction`. The words for an extra language (`displayText`, `tooltip`) are those of `meta=siteinfo` too.
- The content of a page in one of `$wgNonincludableNamespaces` is given, where MediaWiki gives `nil`, and `isIncludable` is true of every namespace: the
  settings of the wiki do not tell them.
- `defaultContentModel` is `nil` for the namespaces of MediaWiki and Scribunto, as there, and the problem `NoLuaFunction` for one that the wiki or another
  extension adds, since `NamespaceInfo` does not have it. `getmetatable` of such a one gives the table that does this, where MediaWiki has none.
- `mw.site.currentVersion` is the version alone. On a wiki that runs from git, as Wikimedia's do, MediaWiki adds the commit: `1.47.0 (0123456)`.
- `mw.site.stylePath` is `{scriptPath}/skins`, MediaWiki's default, since `meta=siteinfo` does not tell it. The `aliases` of a namespace stand in the
  order of `meta=siteinfo`, which sorts them.

## `mw.loadJsonData`

- **A page whose title tells that it is JSON** (`Module:….json`, and such pages of `MediaWiki:` and of users) is read without a question about its content model. Of any other page that is there `PageSource.models` is asked: `json` is read, another model is Lua's
  error, as in MediaWiki, and one that the source does not know is the problem `PageNotKnown`. A page with such a title but another content model is read as JSON here, while MediaWiki refuses it.
- `mw.title`'s `contentModel` goes by the title alone.

## `mw.ext.data`

- **The tables of Commons** (the extension JsonConfig, as every wiki of Wikimedia has it) come from `PageSource.data`. One that the source does not know
  about is the problem `PageNotKnown` with the name `Data:…`, and one that is not there is `false`, as in MediaWiki. A table is asked for once a page and
  then counts as one expensive question; MediaWiki forgets the oldest of over 10 and counts it again.
- **Only tables** (`….tab`): a map or a chart is the problem `NoLuaFunction`. Any other name is Lua's error, as there.
- **The name and the address of a licence** are messages of the wiki in the language asked for, which `ExpansionSite.messages` or `PageSource.messages` may have for the wiki's
  own language (`jsonconfig-license-name-CC0-1.0`, `jsonconfig-license-url-CC0-1.0`). One that is not known stops only a module that reads it, with the
  problem `MessageNotKnown`; `pairs` over the licence passes it by. `mw.clone` keeps that but where a table in the copy has a metamethod for
  it (`__newindex`, `__pairs`, `__metatable`): there a licence that is not known reads as `nil`. `getmetatable` does not tell that the licence is watched so, since `mw.loadData` takes no table
  that has a metatable.
- Commons checks a table before it is saved, so only such tables are read as MediaWiki reads them. One with comments is `nil` here, and one whose rows
  have another number of cells than there are columns, for which MediaWiki fails, is given as it is.

## `mw.language` and `mw.message`

- **Numbers, words and dates are written in every language that MediaWiki knows**, by the rules of the expansion (`languages/rules.tsv` of
  `mediawiki4s-wikitext-expand`), in a module as in `{{formatnum:}}`. A code that MediaWiki does not have is the
  problem `NoLanguage`.
- **Codes are known of all languages**, from a table that MediaWiki writes itself (`languages/languages.tsv`): its fallbacks, its direction and its name in
  itself. The table is that of a wiki with the extension `cldr`, which all wikis of Wikimedia have; without it MediaWiki gives each language's own name only.
- **The names of languages in all others are a module of their own** (the owner's wish, 2026-12-30), `mediawiki4s-wikitext-language-names`: 287 files, 99,555 names,
  2.0 MB plain and 0.84 MB in a jar, which few callers need. It is given by `LuaModules().naming(AllLanguageNames)`, beside `having`: `{{#language:}}` asks the
  same `LuaModules`, since the table of codes and fallbacks is here. `mediawiki4s-wikitext-api` has it, so `LiveWiki.scripting` gives it.
  The names in English and in Ukrainian stay here too (43 kB plain, 17 kB in the jar): they were here before, and every language falls back to English.
- **Which names**: those of the extension `cldr` at REL1_47, with its fallbacks: a language's own file, then those of the languages that stand in for it, then
  English, then the name in itself. They are not plain CLDR: the extension has codes that CLDR lacks ([T231755](https://phabricator.wikimedia.org/T231755)), names changed on purpose (`nl-be`
  is "Belgian Dutch", [T357351](https://phabricator.wikimedia.org/T357351); `ro-md`, [T401385](https://phabricator.wikimedia.org/T401385)) and the work of the translators of translatewiki.net. So Java's names, or a file of the differences from them, are not
  used in their place: 32% are others on Java 21, and 8.5% change between Java 17 and 21 (measured 2026-12-30).
- **Without that module Java's name stands in** (the owner's wish, 2026-12-30), only for a plain code (`crh`, not `crh-latn`) and only a real one: not the code
  itself, nor, in another language than English, the English name. It may differ from the wiki's and from one version of Java to another: of plain codes that Java 21 names it is
  MediaWiki's in 96% over all languages, 99% in uk, de, fr and ar together, 89% in English, and in a few languages seldom (`sh`, which Java writes with small letters, `ig`, `ps`, `be-tarask`). Where Java
  has none (its data may be cut down too), and for a list of all names (`fetchLanguageNames`), it is the problem `NoLanguageNames`, which names the language that is missing.
  The first language of the chain whose names are not known decides: in Crimean Tatar, whose own file is `crh-latn`, with 4 names, Java has none, so it is a problem
  although Java has Turkish ones. With the module, or with `LanguageNames.None`, Java is never asked.
- `formatDuration` is the problem `NoLuaFunction`; `getDurationIntervals` is here.
- **A message is known when the site has its text or the source tells of it** (`ExpansionSite.messages`, `PageSource.messages`), in the wiki's own language. Any
  other is the problem `MessageNotKnown`, also where a module only asks whether there is one, and in another language `NoLanguage`.
  So is every message by its key with `useDatabase(false)`, which asks for the software's own text: only the wiki's is known.
- `gender` knows nothing of accounts: for a name that may be one it is a problem, as `{{gender:}}` is.
