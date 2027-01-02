# Checking the wikitext modules against MediaWiki

## The wikitext parser

`mediawiki4s-wikitext` reads wikitext as MediaWiki does, so MediaWiki judges it. Its decisions and known gaps are listed in
[wikitext/core/DECISIONS.md](core/DECISIONS.md). `sbt "wikitextCore/test"` needs no
Docker, but the network once, for the suites below. `SavedTreesSpec` compares the parser with MediaWiki 1.47's own trees, about 3,900 of pages as they are viewed and
1,000 of pages as they are transcluded, kept in `wikitext/core/src/test/resources/trees/`, and needs no network. **Only the script writes those files.** A text that finds a
bug goes into the table of `TreeReaderSpec` with the tree MediaWiki gives for it.

A change to how the parser reads is compared again, by hand, with `scripts/wikitext-truth.sh`. It asks a throw-away
`mediawiki:1.47` of its own, without network (the container `mediawiki4s-wikitext-truth-{process id}`, removed at
the end), and reads and writes JSON lines, a text a line:

```bash
M=ua.org.wikimedia.mediawiki4s.wikitext
sbt "wikitextCore/Test/runMain $M.WriteGenerated {seed} 30000 $PWD/target/generated.jsonl"   # made-up texts; take a new seed
scripts/wikitext-truth.sh trees target/generated.jsonl target/trees.jsonl                # MediaWiki's preprocessor
sbt "wikitextCore/Test/runMain $M.CompareTrees $PWD/target/trees.jsonl"                      # exits 1 when a tree differs
sbt "wikitextCore/Test/runMain $M.WriteGenerated {seed} 30000 $PWD/target/marked.jsonl marked"  # texts full of <noinclude> and its kin
scripts/wikitext-truth.sh transcluded target/marked.jsonl target/marked-trees.jsonl      # as pages that call them get them; then CompareTrees
scripts/wikitext-truth.sh links {pages}.jsonl target/links.jsonl                         # MediaWiki's recorded links
sbt "wikitextCore/Test/runMain $M.CompareLinks $PWD/target/links.jsonl"                      # exits 1 when a text differs
```

The input is lines `{"id","text"}` (the id may be left out). `trees` expects `0 differ` for any text: a difference is
a bug of the parser. `links` compares the pages that the links of a text name, with its template calls taken out;
some texts differ for known reasons, listed with their kinds in
[the research note](../docs/research/2026-12-26-wikitext-parsers.md#9-the-parser-of-stage-1). Pages of a wiki name
accounts: keep them, and what is made of them, out of the repository.

**What we support** of the tags, functions, variables and switches that Wikimedia's wikis have is on
[docs/parser-features.md](../docs/parser-features.md), made from cases that MediaWiki answered. A change of what a module
supports changes our answers there, and `OurAnswersSpec` fails until they are written again
([parser-features/README.md](../parser-features/README.md#making-it-again)).

The saved trees are written again, after a change to `Generated` or for a new MediaWiki, with

```bash
scripts/wikitext-truth.sh save {seed} wikitext/core/src/test/resources/trees/mediawiki-1.47.jsonl [{more}.jsonl]
scripts/wikitext-truth.sh save-transcluded {seed} wikitext/core/src/test/resources/trees/mediawiki-1.47-transcluded.jsonl
```

which makes 3,000 texts of `Generated` from the seed, adds the texts of `{more}.jsonl` (made-up texts only: they are
committed) and keeps as many as fit in 2 MB; the second makes 1,000 and keeps 1 MB (the file has the seed 20261231). The first file has the seed 20261228 and, as `{more}`,
the random texts on which a parser of the research note differed from MediaWiki. The extension tags that the
throw-away wiki knows are listed in `docker/wikitext/Truth.php`; they are those of `WikiSyntax.wikimedia`, which
`SavedTreesSpec` checks.

`mediawiki4s-wikitext-expand` is compared in the same way, by the text of whole pages with their templates expanded. Its
decisions and gaps are in [wikitext/expand/DECISIONS.md](expand/DECISIONS.md). A new case goes into
`wikitext/expand/src/test/resources/expansions/cases.jsonl` (made-up texts only), and MediaWiki's answers beside it are
written again, never by hand. What goes by the language of the wiki has cases for an English one too, in `cases-en.jsonl`
and `mediawiki-1.47-en.jsonl`, for which the script takes a last word `en`:

```bash
E=ua.org.wikimedia.mediawiki4s.wikitext.expand
scripts/wikitext-truth.sh save-expansions 20261227 wikitext/expand/src/test/resources/expansions/mediawiki-1.47.jsonl
scripts/wikitext-truth.sh save-expansions 20261227 wikitext/expand/src/test/resources/expansions/mediawiki-1.47-en.jsonl en
T=wikitext/expand/src/test/resources/expansions/date-forms.jsonl; scripts/wikitext-truth.sh expand $T $T   # dates in another order, in the same way; date-forms-en.jsonl with `en`
T=wikitext/expand/src/test/resources/expansions/file-paths.jsonl; scripts/wikitext-truth.sh expand $T $T   # addresses of files, in the same way; a page `not-yet` is a problem here
T=wikitext/expand/src/test/resources/expansions/protection.jsonl; scripts/wikitext-truth.sh expand $T $T   # protections, a case's in "protections"
T=wikitext/expand/src/test/resources/expansions/revisions.jsonl; scripts/wikitext-truth.sh expand $T $T    # when pages were saved and by whom, a case's in "revisions"; "saved":true for a page that is
T=wikitext/expand/src/test/resources/expansions/numbers-of-wiki.jsonl; scripts/wikitext-truth.sh expand $T $T   # what the wiki counts, a case's in "numbers"; for modules all three in wikitext/lua/src/test/resources/modules/facts.jsonl, and functions called with blanks around the arguments in calls.jsonl beside it
T=wikitext/expand/src/test/resources/expansions/categories.jsonl; scripts/wikitext-truth.sh expand $T $T   # how many pages categories have, a case's in "categories"; a category is of one case alone, which the script checks; for modules wikitext/lua/src/test/resources/modules/categories.jsonl
T=wikitext/expand/src/test/resources/expansions/display-titles.jsonl; scripts/wikitext-truth.sh expand $T $T   # titles that pages give themselves; a new case goes at its end
T=wikitext/expand/src/test/resources/expansions/coordinates.jsonl; scripts/wikitext-truth.sh expand $T $T      # {{#coordinates:}}, each case with "coordinates":true; coordinates-en.jsonl with en at the end
T=wikitext/expand/src/test/resources/expansions/silent.jsonl; scripts/wikitext-truth.sh expand $T $T           # functions that write nothing, each case with "silent":true
T=wikitext/expand/src/test/resources/expansions/sections.jsonl; scripts/wikitext-truth.sh expand $T $T         # parts of pages, each case with "lst":true; sections-de.jsonl, sections-he.jsonl, sections-pt.jsonl and sections-en.jsonl with de, he, pt or en at the end
T=wikitext/expand/src/test/resources/expansions/messages.jsonl; scripts/wikitext-truth.sh expand $T $T         # messages that pages name, the wiki's in "messages" of each case; for modules wikitext/lua/src/test/resources/modules/messages.jsonl, and json.jsonl there for pages of data, their content models in "models"
T=wikitext/expand/src/test/resources/expansions/sizes.jsonl; scripts/wikitext-truth.sh expand $T $T            # {{PAGESIZE:}} and {{REVISIONSIZE}}; sizes-en.jsonl with en at the end
T=wikitext/lua/src/test/resources/modules/disambiguation.jsonl; scripts/wikitext-truth.sh expand $T $T   # pages of disambiguation, a case's in "disambiguations", each case with "silent":true; for links wikitext/html/src/test/resources/html/disambiguation.jsonl, with html
sbt "wikitextExpand/Test/runMain $E.WritePages {seed} 30000 $PWD/target/pages.jsonl"                  # made-up pages with templates; take a new seed
scripts/wikitext-truth.sh expand target/pages.jsonl target/expanded.jsonl
sbt "wikitextExpand/Test/runMain $E.CompareExpansions $PWD/target/expanded.jsonl $PWD/target/differences.txt"   # expects 0 wait, 0 differ
```

`WritePages` takes `expr`, `numbers`, `words` or `times` as a last word, for pages of nothing but `#expr`, `formatnum`,
`plural` and `grammar`, or `#time`.

How PHP reads a date is asked of PHP itself, in a container whose clock stands still, so that `now` and `next monday` have
one answer. A new case goes into `wikitext/expand/src/test/resources/dates/cases.jsonl`:

```bash
scripts/php-dates.sh save 20261227                             # PHP's answers for PhpDateSpec
sbt "wikitextExpand/Test/runMain $E.WriteDates {seed} 300000 $PWD/target/dates.jsonl"   # random dates; take a new seed
scripts/php-dates.sh read target/dates.jsonl target/php.jsonl
sbt "wikitextExpand/Test/runMain $E.CompareDates $PWD/target/php.jsonl $PWD/target/differences.txt"
scripts/php-dates.sh zones                                     # writes the short names of zones that PHP knows to zones.tsv, which PhpZones reads
```

The rules of numbers, plurals, dates and cases of every language are a table that MediaWiki writes, with its versions in the first line, never
edited by hand:

```bash
scripts/wikitext-truth.sh save-language-rules wikitext/expand/src/main/resources/ua/org/wikimedia/mediawiki4s/wikitext/expand/languages/rules.tsv
```

What comes of them is compared in every language that MediaWiki knows, by calls on a text of the interface in it (`SavedLanguagesSpec`,
and `ModuleLanguagesSpec` for modules). A new line of calls, `{"id","calls","pages"}`, goes before the answers, in which `$code` is the
language; `"codes"` names the only languages to ask, and `"numerals":false` turns the digits of languages off. The answers are written again,
never by hand:

```bash
F=wikitext/expand/src/test/resources/expansions/languages.jsonl; scripts/wikitext-truth.sh languages $F $F
F=wikitext/lua/src/test/resources/modules/languages.jsonl; scripts/wikitext-truth.sh languages $F $F
```

Pages that call modules are compared as the pages with templates are. A new case goes into
`wikitext/lua/src/test/resources/modules/cases.jsonl` (made-up modules only). Scribunto is taken at one pinned commit, by
`scripts/extension-source.sh`, both for the wiki that answers and for its Lua files in the module's resources, which are
never edited by hand. The names of languages come from the extension `cldr`, and the tables of Commons in the cases are read by the extension
`JsonConfig`, both pinned in the same script:

```bash
scripts/wikitext-truth.sh save-modules wikitext/lua/src/test/resources/modules/mediawiki-1.47.jsonl
F=wikitext/lua/src/test/resources/modules/files.jsonl; scripts/wikitext-truth.sh expand $F $F   # modules that ask of files; a new case goes at its end
F=wikitext/lua/src/test/resources/modules/titles.jsonl; scripts/wikitext-truth.sh expand $F $F  # modules that ask of titles, in the same way
F=wikitext/lua/src/test/resources/modules/template-styles.jsonl; scripts/wikitext-truth.sh expand $F $F   # modules that ask for styles; their pages as HTML are html/module-styles.jsonl (mode html)
scripts/scribunto-files.sh                                     # writes the Lua files again, that of TemplateStyles too, after a new pin
scripts/wikitext-truth.sh save-languages wikitext/lua/src/main/resources/ua/org/wikimedia/mediawiki4s/wikitext/lua/languages/languages.tsv \
  wikitext/language-names/src/main/resources/ua/org/wikimedia/mediawiki4s/wikitext/languagenames/names   # the names of languages, those in English and Ukrainian beside the table too
```

Formulas are compared one by one with what the extension Math of the image writes, about 1,000 a second. A new case goes into
`wikitext/math/src/test/resources/formulas/formulas.jsonl` (made-up formulas only), a line `{"id","tex","attributes"}`; `commands.jsonl`
beside it has one for each command, `chemistry.jsonl` those with chemistry and units. The answers are written again, never by hand. `"mathMode":"native"` in a line has the mode of a plain MediaWiki,
`"tag":"chem"` the tag `<chem>`:

```bash
F=wikitext/math/src/test/resources/formulas/formulas.jsonl; scripts/wikitext-truth.sh formulas $F $F   # and commands.jsonl, chemistry.jsonl
sbt "wikitextMath/Test/runMain ua.org.wikimedia.mediawiki4s.wikitext.math.CompareFormulas {answers.jsonl} {differences.jsonl}"   # any other formulas, those of a dump
```

What modules take from Wikidata is compared with a wiki that has Wikibase, at the commit of `scripts/wikibase-files.sh`, and items of its own.
The decisions and gaps are in [wikitext/wikidata/DECISIONS.md](wikidata/DECISIONS.md). A new case, or an item, goes into
`wikitext/wikidata/src/test/resources/wikidata/cases.jsonl` (made-up ones only; its first line has the items), and the answers beside it are written again,
never by hand, with what each page took of which item:

```bash
scripts/wikitext-truth.sh save-wikidata wikitext/wikidata/src/test/resources/wikidata/mediawiki-1.47.jsonl
scripts/wikitext-truth.sh save-wikidata wikitext/wikidata/src/test/resources/wikidata/mediawiki-1.47-de.jsonl de   # and ar, crh, ja, pl, sr, zh
scripts/wikibase-files.sh                                      # writes the Lua files again, after a new pin
```

`WikibaseSuiteSpec` runs Wikibase's own Lua tests, downloaded once as the suites below are; those that do not pass have a line in
`suites/wikibase.tsv`, and a line that is not needed fails.

A change to the patterns of `mw.ustring` is compared on random calls, 50 to a page:

```bash
L=ua.org.wikimedia.mediawiki4s.wikitext.lua
sbt "wikitextLua/Test/runMain $L.WriteModules {seed} 1000 $PWD/target/modules.jsonl"   # take a new seed
scripts/wikitext-truth.sh expand target/modules.jsonl target/answers.jsonl
sbt "wikitextLua/Test/runMain $L.CompareModules $PWD/target/answers.jsonl $PWD/target/differences.txt"   # expects 0 differ
```

`mediawiki4s-wikitext-lua` is compared with the Lua of MediaWiki, its LuaSandbox, by what small chunks give. Its decisions and
gaps are in [wikitext/lua/DECISIONS.md](lua/DECISIONS.md). A new case goes into
`wikitext/lua/src/test/resources/lua/cases.jsonl`, and the answers beside it are written again, never by hand:

```bash
L=ua.org.wikimedia.mediawiki4s.wikitext.lua.vm
scripts/lua-truth.sh save 20261227                             # LuaSandbox's answers for SavedChunksSpec
sbt "wikitextLua/Test/runMain $L.WritePrograms {seed} 3000 $PWD/target/lua.jsonl"      # random programs; take a new seed
sbt "wikitextLua/Test/runMain $L.WriteCalls {seed} 60000 $PWD/target/lua.jsonl"        # or random calls of the library
scripts/lua-truth.sh run target/lua.jsonl target/lua-c.jsonl
sbt "wikitextLua/Test/runMain $L.ComparePrograms $PWD/target/lua-c.jsonl $PWD/target/differences.txt"   # expects 0 differ
```

A change to what counts as work is tried with `HostileLua {number}`, which runs one of the programs that never end or fill the
memory with a page's whole limits, in a JVM of its own (`-Xmx512m`): each must end within 20 s. `LuaCosts {file}` prints, for chunks that
return the seconds they took, those of LuaSandbox, those counted and those that Java takes.

`LuaSuiteSpec` runs the tests of Lua 5.1 itself, downloaded once from lua.org and kept as the two suites below are. What they ask of
functions that LuaSandbox does not give is left out, each place with a line in `wikitext/lua/src/test/resources/suites/lua-5.1.tsv`, and a
line that is not needed fails. `ScribuntoSuiteSpec` runs Scribunto's own tests of its libraries in the same way, with
`suites/scribunto.tsv`, at the commit of `scripts/extension-source.sh`.

`mediawiki4s-wikitext-html` is compared with MediaWiki part by part: its repair of badly nested tags (`tidy`), its filter of tags
(`filter`), its other steps each alone (`passes`) and whole pages (`html`). Its decisions and gaps are in [wikitext/html/DECISIONS.md](html/DECISIONS.md). After a change compare random texts
too:

```bash
H=ua.org.wikimedia.mediawiki4s.wikitext.html
X=ua.org.wikimedia.mediawiki4s.wikitext.expand
sbt "wikitextExpand/Test/runMain $X.tidy.WriteTags {seed} 100000 $PWD/target/tags.jsonl"       # take a new seed
scripts/wikitext-truth.sh tidy target/tags.jsonl target/tidied.jsonl
sbt "wikitextExpand/Test/runMain $X.tidy.CompareTidy $PWD/target/tidied.jsonl $PWD/target/differences.txt"      # expects 0 differ
sbt "wikitextExpand/Test/runMain $X.filter.WriteFiltered {seed} 100000 $PWD/target/texts.jsonl"       # take a new seed
scripts/wikitext-truth.sh filter target/texts.jsonl target/filtered.jsonl
sbt "wikitextExpand/Test/runMain $X.filter.CompareFiltered $PWD/target/filtered.jsonl $PWD/target/differences.txt"     # expects 0 differ
sbt "wikitextHtml/Test/runMain $H.WritePasses {seed} 100000 $PWD/target/steps.jsonl"         # take a new seed
scripts/wikitext-truth.sh passes target/steps.jsonl target/passed.jsonl
sbt "wikitextHtml/Test/runMain $H.ComparePasses $PWD/target/passed.jsonl $PWD/target/differences.txt"         # expects 0 differ
sbt "wikitextHtml/Test/runMain $H.WritePages {seed} 50000 $PWD/target/pages.jsonl"           # take a new seed
scripts/wikitext-truth.sh html target/pages.jsonl target/rendered.jsonl
sbt "wikitextHtml/Test/runMain $H.ComparePages $PWD/target/rendered.jsonl $PWD/target/differences.txt"        # about 1 in 5,000 differs, by the headings of DECISIONS.md; `footnotes`, `pictures`, `galleries`, `imagemaps` or `poems` after WritePages' file gives pages of those
```

What a skin adds to a page, the contents box and the links for editing, and the sections are compared by `PageViewSpec` with `html/boxes.jsonl`, which the
script's mode `boxes` writes in the same way (`"wrapper"` beside a page is the class of the `<div>` around it), and on random pages by `CompareViews`:

```bash
scripts/wikitext-truth.sh boxes wikitext/html/src/test/resources/html/boxes.jsonl wikitext/html/src/test/resources/html/boxes.jsonl
scripts/wikitext-truth.sh boxes target/pages.jsonl target/boxes.jsonl
sbt "wikitextHtml/Test/runMain $H.CompareViews $PWD/target/boxes.jsonl $PWD/target/differences.txt"           # about 1 in 1,000 differs, by DECISIONS.md
```

The text of a page (`Rendered.plainText`) is compared by `SavedExtractsSpec` with what MediaWiki's own TextExtracts makes of the page, with the settings of Wikimedia's wikis. The mode
`extracts` asks it for the text of HTML that is there already, lines `{"id","html"}` as the mode `html` gives them:

```bash
E=wikitext/html/src/test/resources/html/extracts.jsonl; scripts/wikitext-truth.sh html $E $E
scripts/wikitext-truth.sh extracts {html}.jsonl target/extracts.jsonl
```

Highlighted code has the cases `html/highlight.jsonl`, which MediaWiki shows without colours, and `html/highlight-known.jsonl`, which it gives colours: there `HighlightSpec` compares the frame and the text. The languages are written by

```bash
scripts/highlight-languages.sh wikitext/html/src/main/resources/ua/org/wikimedia/mediawiki4s/wikitext/html/highlight/languages.tsv
```

The table of the digits of footnotes (`cite/numbers.tsv`) is MediaWiki's too:

```bash
scripts/wikitext-truth.sh save-numbers wikitext/html/src/main/resources/ua/org/wikimedia/mediawiki4s/wikitext/html/cite/numbers.tsv
```

`mediawiki4s-wikitext-api` is compared with the answers of MediaWiki's own API to the requests of `wikitext/api/src/test/resources/api/answers.jsonl`, whole. Its
decisions and gaps are in [wikitext/api/DECISIONS.md](api/DECISIONS.md). A new case is a line `{"id","query"}` at the end of that file, its id beginning with
`parse-` or `expand-`; the pages of the wiki that is asked are in the file's line `{"saved"…}`. A part of an answer that differs for good has a line with its
reason in `api/differs.tsv`, and a line that is not needed fails:

```bash
A=wikitext/api/src/test/resources/api/answers.jsonl; scripts/wikitext-truth.sh api $A $A
A=wikitext/api/src/test/resources/api/formulas.jsonl; scripts/wikitext-truth.sh api $A $A   # of a wiki with formulas, each case with "math":true and an id that begins with formula-
```

What a page takes from Wikidata (`{{#property:}}`, `{{#statements:}}` and `mw.wikibase` of modules) is asked of the same
wiki with Wikibase and the libraries that it needs, which `scripts/wikibase-source.sh` puts together once and keeps in the
cache: the extension at the commit of `scripts/extension-source.sh`, its libraries by
`docker/wikitext/wikibase/composer.lock`, Composer's own lock file for that commit without the people whom it names. The
first line of the input has the items and the properties, each as `wbgetentities` gives it with `formatversion=2`; an
answer has the HTML and `usage`, what the page took from which item. The items are written back, so a file of answers can
be asked about again:

```bash
scripts/wikitext-truth.sh wikidata docker/wikitext/wikidata-cases.jsonl target/taken.jsonl
```

`docker/wikitext/wikidata-cases.jsonl` holds made-up items. Items of Wikidata may name people, so they are never copied
into the repository. Saving takes a tenth of a second for each small item and up to a third for real ones, so many pages
are asked about in one run. To take another commit of Wikibase, change its lines in `scripts/extension-source.sh`, then run
`scripts/wikibase-source.sh lock`, which writes the lock file anew without names of people, and the cases above.

`LinkRulesSpec` (in `core`) holds the rules of links of MediaWiki's own languages against its answers, which only
`scripts/wikitext-truth.sh save-link-rules api/core/src/test/resources/siteinfo/link-rules.jsonl` writes.

A new case goes at the end of `tidy/tidy.jsonl` or `filter/filter.jsonl` (both of `wikitextExpand`), `html/passes.jsonl`, `html/pages.jsonl`, `html/references.jsonl` (footnotes), `html/group-labels.jsonl` (groups of footnotes with labels of the wiki, in "messages" of each case), `html/tables.jsonl` and `html/lists.jsonl` (which the readers of tables and lists are held against too, by `Outline`), `html/special-pages.jsonl` (links to special pages), `html/indicators.jsonl` (what stands beside the title), `html/silent.jsonl` (functions that write nothing), `html/maps-groups.jsonl` and `html/maps-no-groups.jsonl` (maps with `"maps":true` in each case, the first with `"groups":true` too, for a wiki that has groups of maps and coloured numbers), `html/files.jsonl` (pictures and galleries), `html/image-maps.jsonl` (image maps, each case with `"imagemap":true`), `html/math.jsonl` (formulas in a page, each case with `"math":true`), `html/math-links.jsonl` (the same with `qid`; its second line has the items, and `scripts/wikitext-truth.sh wikidata` answers it), `html/poems.jsonl` (poems, each case with `"poem":true`), `html/poems-math.jsonl` (poems with formulas, each case with both), `html/sections.jsonl` (parts of pages and `<section>`, each case with `"lst":true`; `sections-de.jsonl` and `sections-he.jsonl` beside it with `de` or `he` at the end, and `sections-boxes.jsonl` with `boxes`), `html/scans.jsonl` (`<pages>`, each case with `"scans":true` and `"poem":true`, without which a `<poem>` shows nothing; the book is in `"files"` with its `"pages"`, the judge adds `"works"`, the scans that it has; `scans-en.jsonl`, `-fa`, `-bn`, `-sr`, `-ja` and `-zh` beside it with the language at the end, the last two with `"scanJoins"`, the wiki's `"separator"` and `"joiner"`), `html/extracts.jsonl` (the text of a page by TextExtracts, each case with `"extracts":true`, `"maps":true` and `"imagemap":true`) or `html/module-files.jsonl` (modules that place pictures by their sizes) in the test resources, as
`{"id","html"}`, `{"id","text"}`, `{"id","pass","text"}` or `{"id","title","text","pages"}`, with `"wikimedia":true` for footnotes with the settings of Wikimedia's wikis and `"files"` for the wiki's files (`width`, `height`, `mime`, `repository`, and for modules `size` and `length`); give
the file to the script as its input and its output, and it writes MediaWiki's answer for every case.

`html/language-tags.tsv` has each language code of MediaWiki and its tag in HTML, as `LanguageCode::bcp47` of 1.47 gives it:

```bash
docker run --rm --entrypoint php mediawiki:1.47 -r '
spl_autoload_register(function ($c) { $f = "/var/www/html/includes/Language/" . basename(str_replace("\\", "/", $c)) . ".php"; if (is_file($f)) require $f; });
require "/var/www/html/includes/Languages/Data/Names.php";
foreach (array_keys(MediaWiki\Languages\Data\Names::NAMES) as $k) echo $k, "\t", MediaWiki\Language\LanguageCode::bcp47($k), "\n";' \
  > wikitext/html/src/test/resources/html/language-tags.tsv
```

Timelines alone are held against uk.wikipedia, whose extension is newer than that of 1.47: `scripts/live-timelines.py {cases.jsonl} wikitext/html/src/test/resources/html/timelines.jsonl` asks it for lines `{"id","text"}`, one request a second. Give it made-up texts only, all cases at once.

`ParserTestsSpec` runs MediaWiki's own tests of its parser and of its extensions Cite, Kartographer, ImageMap, Poem, SyntaxHighlight, LabeledSectionTransclusion and ProofreadPage, those that show a page of an English wiki, downloaded once at the commits of 1.47 and
kept as the suites below are. A test that does not pass has a line with its reason in `wikitext/html/src/test/resources/suites/parser-tests.tsv`, and a line
that is not needed fails. `sbt "wikitextHtml/Test/runMain ua.org.wikimedia.mediawiki4s.wikitext.html.suites.CompareParserTests {file}"` writes the differences to a file.

The tests of two other parsers, mwparserfromhell and Sweble, are run too (`TokenSuiteSpec`, `SwebleSuiteSpec`). Their
files hold whole pages that name accounts, so they are never copied into the repository: `SuiteFiles` downloads each
suite once from GitHub, at a pinned commit, into `$XDG_CACHE_HOME/mediawiki4s/suites/{name}-{commit}/` (else
`~/.cache/…`) and checks at every run that the files are the pinned ones; files that were changed are downloaded
again. A case that does not pass whole has a line in `wikitext/core/src/test/resources/suites/{suite}.tsv`: its kind
(`exception`, or `stage 2` or `stage 3` for what the parser reads from then on), in how many pieces it differs, why,
and what MediaWiki gives. A case that needs a line and has none fails, and so does a line that is not needed.

To renew a pin:

1. Put the new `commit` in the suite's entry of `SuiteFiles` and run its spec. It fails and tells the `hash` of the
   files that it got. Look at what changed between the two commits, then put that hash in `sha256`.
2. Run the spec again, and correct the numbers of cases that it states and the lines of the table. A new `exception`
   needs MediaWiki's answer (`scripts/wikitext-truth.sh`). In Sweble's table a real page's case is named by a number
   (`page-1`), in the order of the files, so a page added there moves the numbers after it.
3. Remove the old folder from the cache; nothing else does.
