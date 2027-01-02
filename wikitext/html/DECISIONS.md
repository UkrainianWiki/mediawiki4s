# Decisions and known gaps of `mediawiki4s-wikitext-html`

What the module does where MediaWiki leaves a choice, where it does otherwise than MediaWiki 1.47, and what it does not have. A new decision or gap goes
here. How it is checked against MediaWiki is in [CONTRIBUTING.md](../CONTRIBUTING.md#the-wikitext-parser). The repair of badly nested tags and the filter of tags
are in `mediawiki4s-wikitext-expand`, and so is [what was decided of them](../expand/DECISIONS.md#the-repair-of-badly-nested-tags-expandtidy).

## What a page comes with (`HtmlRenderer`)

- **What is not supported is shown as the page has it**, as text in `<span class="mw4s-unsupported">`, and a problem tells where: a call that was not expanded, a
  tag that only an extension reads (`<score>`, `<graph>`) with its attributes and its end, a file. Nothing in it is read as wikitext.
- **The place of a problem** is the outermost call that gave the link or the tag. For one that the page itself has it is the stretch between two calls. Links are found
  by their order: when a step has taken a `[[` away, as with one in an attribute, all problems of links have the whole page as their place.
- **A limit that was passed** has the whole page as its place.
- **The category of pages with a template argument given twice** (`duplicate-args-category`), which MediaWiki adds, is not among the `categories`. The HTML is the same.
- **Characters of number 0 are taken out of the page first**, as MediaWiki does. A template's stay.
- **`cite="javascript:…"`** on a quotation is let through, as in MediaWiki. No browser follows it.
- **Every page of random and hostile text is checked by `HtmlCheck`**, which knows nothing of the module: only tags, attributes and addresses of its own lists, all tags
  closed in order. One page it does not try would fail: a heading inside another that was not closed on its line keeps the mark `data-mw-wikitext`.
- **The name of an attribute of `{{#tag:pre}}`** must be a name. MediaWiki lets marks and quotes through there, which breaks the tag.
- **After the limit of 200,000 repaired tags** no formatted text begins again and no paragraph is cut in two, not even a few times. Only the closing of a badly
  nested tag still makes its copies, a bounded number for each.
- **Real pages** were compared too: [the note](../../docs/research/2026-12-28-wikitext-html.md).

## Tables, lists, headings and the rest of a page

- **Each step is a class of its own, in MediaWiki's order**, and can be compared alone (`PassSpec`). `PageRun` puts them together.
- **A heading that the page or a template writes at the start of a line, outside every call, has a mark** (`Marks.heading`), as in MediaWiki: by it the
  section has its number and its link for editing, and the template's page where it is one of a template (`T-1`). A heading written as HTML, or in a call,
  has neither. `Node.Heading.number` has the numbers; headings in calls are counted too.
- **Extensions stand behind one interface of their own** (`tags.TagExtension`), which is private and may change: poems, timelines, image maps, maps, formulas, highlighted code and the names of parts. `<ref>`, `<references>`, `<gallery>`,
  `<templatestyles>` and `<indicator>` stay in `PageTags`, since the page depends on them: its lists, links, styles and what stands beside its title. An extension gets
  an artifact of its own only when it brings a library of somebody else or more than about 1 MB.
- **What a skin adds is put in by a call of its own**, `HtmlRenderer.viewed`: the contents box, the links for editing and the `<div>` around the page.
  `Rendered.html` has none of them. The words are the wiki's, in its language: a reader's own language cannot be chosen.
- **The links for editing are those of MediaWiki's plain skins**: `[edit]`, with no link of an extension (VisualEditor's "edit source") beside it.
- **MediaWiki reads and writes the whole page once more to put the box in**, or to take its place out. Here only the characters that this changes are
  changed (`ContentsBox`). So an element in which the box's place was the only thing has no class `mw-empty-elt`, a `<pre>` where the place stood has one
  empty line less, and the wrong end tag of a heading inside another that was never closed (`<h2>…</h3>`) stays. Of 20,000 random pages 22 differ in their
  views, all by these three.
- **Tags set aside are put back 20 deep and up to 5,000,000 bytes**, as in MediaWiki; beyond that its error message stands there. So whole
  galleries are missing at the end of a page of some 4,500 pictures. `Limits.Large` shows them, and longer lists of rows, where a page need not be cut as the wiki cuts it.
- **Conversion between scripts** (`-{…}-`, and whole pages in Serbian, Chinese, Crimean Tatar and other languages with variants) is not done: `-{abc}-` stays in the text, where MediaWiki
  gives `abc`, and a title given by `-{T|…}-` is not told. The problem `ScriptConversion` tells where such a text stands ([decided for the expansion](../expand/DECISIONS.md)).
- **The hint of a link for editing a section** (`editsectionhint`) has the heading in it as often as the wiki's own message has `$1`, without a bound, as in MediaWiki. It is written after the page is made, by the view of a skin
  (`PageViews`), where no problem can be told any more. Only a message with very many `$1`, which the wiki's administrators write, makes it long.
- **A heading with a code or a `<pre>` of several lines in it** (`<pre>`, `<nowiki>`, `<poem>`, `<syntaxhighlight>`) keeps the tag `mw:editsection` with the heading's
  text where that text makes a list or a paragraph, as in `== a <pre>x\n* b</pre> ==`. MediaWiki has nothing there, or the link for editing. The text is escaped.

## Links to pages, categories and other wikis

- **All links of a page are asked about in one question** (`PageSource.linked`), each page once, after the page is read. A page that the source does not know
  about gets a plain link and the problem `PageNotKnown`, never a red one.
- **What the wiki shows without a page** is asked about where it can be: a file of a shared repository by `filesExist`, a message of the software by the
  site's messages and `messages`, all in one question. When neither tells, the link is plain, with a problem.
- **A link to a special page** has the wiki's own name for it, as MediaWiki writes it (`ExpansionSite.specialPages`). One that the list does not have gets a plain
  link under the name that the page writes, and the problem `SpecialPage`; MediaWiki links it in red. It is not red here, since a list from another day or
  another wiki would make a good link red without a word.
- **The class `mw-disambig`** of links to pages of disambiguation is there in a wiki that lists the switch `disambiguation`, thus has the extension Disambiguator, when the source tells (`PageSource.disambiguations`), for a redirect to such a page too. Their texts do not tell: of 87,777 such pages of the Ukrainian Wikipedia 13 have the switch in their own text (dump of 2026-12-01), the others from a template. When the source does not know, the page gets **one** problem, `DisambiguationNotKnown`, at the first such link, not one a link. The links of the box of categories and of summaries have no such class in MediaWiki either, nor has one to a file that is there or to a page `MediaWiki:…` whose message the software has. Of the messages only those of `ExpansionSite.messages` are known here: a page of disambiguation over another one gets the class.
- **A sort key has none of MediaWiki's marks.** MediaWiki leaves its own in the key of a category whose text holds a `<nowiki>`, a `<pre>` or a heading.
- **A `<nowiki>` in a `<pre>` in the words of a link** is put back. MediaWiki shows its mark there.
- **The line of a heading in the contents box** may close and open a `<b>` or `<i>` once more than MediaWiki's when a tag in the heading was never closed: 4 of
  60,000 random pages. The heading in the page is the same.

## Links to the web

- **An image by its address** (`$wgAllowExternalImages`) is a link here. MediaWiki does so too unless a wiki says otherwise, which `siteinfo` does not tell.
- **`RFC`, `PMID` and `ISBN`** are links where the wiki says so (`LinkRules.magicLinks`). The categories by which MediaWiki finds such pages are not among the
  page's categories, as none is that only finds pages with something in them.
- **`ISBN` leads to `Special:BookSources`** by the wiki's own name for it, and by this one, which every wiki knows, where the site does not tell its names.
- **The number of a link without words** is written as numbers of the page's language are, and as it is where the rules of that language are not here.
- **The addresses of a page** are recorded as MediaWiki does (`Parser::normalizeLinkUrl`), without those of the wiki itself. Domains that a wiki leaves out by
  `$wgExternalLinksIgnoreDomains` are there, since `siteinfo` does not tell them.
- **A `<nowiki>` in an attribute that `{{#tag:pre}}` gives** is written out in the attribute. MediaWiki leaves it out there.
- **`{{PAGENAME}}` of a page called `RFC 1234`** is a link here where the wiki links such numbers. MediaWiki writes the blank as a code there, by a setting of the
  links that the expansion does not have.

## Pictures and other files

- **The files of a page are asked for in one question** (`PageSource.files`), before its links are read: the text is looked through for links to files first, so a few may be asked for
  that the page then does not show. A file that the source does not know about stands as it is written, with the problem `NoFile`; one that it says is missing is red.
- **Drawings and photos are shown** (SVG, PNG, JPEG, GIF, WebP). Sound, video, books (`page=`) and every other kind stand as they are written, with `NoFile`.
- **A red link leads to** `FileRules.uploadPage`, else to `Special:Upload` by the wiki's names, or by the English one where the site does not tell them. A
  wiki where nobody may upload has another link there, which `siteinfo` does not tell.
- **A missing file whose page leads to another missing one** gets the red link here. MediaWiki links the page, with the class `mw-redirect`.
- **The list of pictures that are not shown** (`MediaWiki:Bad image list`) is not read: such a picture is shown.
- **`Rendered.files` has the files that the page shows or leads to by `[[Media:…]]`, and those whose sizes its modules read** (`mw.title.new('File:…').file`), as
  MediaWiki counts them. It also counts those that are only asked about by `{{#ifexist:Media:…}}`.
- **A drawing is always a PNG** made of it, as in Wikimedia's wikis (`$wgSVGNativeRendering` off).
- **The words of options** (`thumb`, `праворуч`) are the wiki's own (`MarkupWords`, from `siteinfo`), and the English ones where it has told none (`WikiSyntax.wikimedia`).
- **The categories of pages with missing files or with odd sizes** are not among the page's categories, as none is that only finds pages with something in them.
- **A bare address after a link to a file's page, both in the words of a link to the web** (`[http://a.b [[:File:C.jpg]] http://d.e]`), is no link here. MediaWiki makes it one, since
  it knows of files before it comes to the web. Of 40,000 random pages of pictures one differs by this, and one by the `<nowiki>` in a `<pre>` told above.
- **Galleries** (`<gallery>`) are made of the same pictures. The line of a file that is not known stands in its box as its name is written, with `NoFile`. A gallery is as
  large as MediaWiki makes it without settings (120 pixels, `$wgGalleryOptions`), which no `siteinfo` tells; Wikimedia's wikis have the same.
- **A picture that cannot be made** (`upright=-1`) has `thumbnail_invalid_params` alone as its words. MediaWiki puts them into `thumbnail_error`.
- **A file whose width or height is 0** gets the words of a picture that cannot be made, or a picture of no height. MediaWiki links its page.
- **The place of a file that is not known** is the whole page when the file stands in a footnote or in a caption of a gallery, and `NoFile` names the picture, not the other one that
  `thumb=…` would show in its place.
- **A heading in the caption of a gallery** (`Example.jpg|== a ==`) is told once in the title of its picture. MediaWiki tells it twice there, by the words of its link to edit the
  section. Of 12,000 random pages of galleries four differ, all by this.
- **A tag in an attribute that `{{#tag:gallery}}` gives** (`caption=<ref>a</ref>`) is read a second time, so such a footnote counts twice.
- **A width over 1,000,000,000** (`[[File:A.jpg|99999999999999999999px]]`, in a caption of `<imagemap>` too) is taken as so many. MediaWiki counts in 64 bits: it writes such a width as it is, and past them
  `width="-9223372036854775808"`, of which an image map says that it has no picture. A height past them (`50x99999999999999999999px`) costs the picture its address for finer screens there.
- **A gallery whose `widths` no whole number of 64 bits holds** has the address for finer screens, which MediaWiki leaves out.

## Image maps (`<imagemap>`)

- **They are as ImageMap of MediaWiki 1.47 makes them**: the picture is made as any other (`Pictures`), its HTML is read into a tree and written again with what the extension adds. 341 of
  343 saved cases are the same to the byte (the other two are the width below), and so was the HTML of 3,000 random pages. These are made of image maps with pictures of five files and nine sets of
  options, ten links in six shapes, eight wrong lines, footnotes, galleries, and maps in the captions of maps up to three deep; they have no Lua, no long pages and no numbers out of the ordinary.
- **The first thing that is wrong ends the tag**, and its message stands there alone. The links and the footnotes of the picture's caption still count for the page, those of the parts do not.
- **A file that the source does not know about** leaves the tag as it is written, with the problem `NoFile`. One that is missing, or that has no size, has MediaWiki's message.
- **What a script does** (`ext.imagemap`: a map that follows a picture whose size the reader's window changes) is not in `Rendered`. The classes that it looks for are there.
- **The text of the tags** counts with the other texts beside a page (`Limits.mostText`).
- **The list of pictures that are not shown** is not read, as for other pictures.
- **A tag in the caption that is not supported** (`<score>`) is shown as it is written, where MediaWiki has what the extension makes.

## Poems (`<poem>`)

- **They are as Poem of MediaWiki 1.47 makes them.** 114 of 115 saved cases are the same to the byte, and so was the HTML of 39,998 of 40,000 random pages, about half of whose pieces were poems, their lines and tags. Of 182 poems on 80 pages of the Ukrainian, Hebrew and English Wikipedias and the Ukrainian Wikisource (2026-12-31), 181 were as the wiki's classic parser has them; the other has a picture without `data-file-width`.
- **How long its lines may become** is told before they are made, and counts with the other texts beside a page (`Limits.mostText`): one colon becomes a hundred characters.
- **A mark that MediaWiki leaves in the page** is not the same here. For a `<nowiki>` in an attribute that `{{#tag:poem}}` gives, both write a mark, with another number (`poem-49`); for a link in the words of a link, around a poem, MediaWiki shows its own `<!--LINK'" …-->`, which is left out here.
- **A formula in a poem** may not go over several lines, in MediaWiki too: the poem puts a line break into its TeX, which is an error then. 22 of 24 saved cases are the same to the byte (`html/poems-math.jsonl`); in the other two that error has MediaWiki's own marks, and `<br />` here.
- **Two footnotes of one name with poems** are compared by the poems' attributes and the wikitext of their lines after templates. So poems that are written differently and look the same (`<b>x</b>` and `'''x'''`) get the error of a name defined twice, which MediaWiki, comparing their HTML, should not give: the lines are not rendered yet when the footnotes are compared.

## Highlighted code (`<syntaxhighlight>` and `<source>`)

- **The code has no colours.** MediaWiki runs Pygments, a program in Python, for them. A code in a language that it knows stands here in the same frame as it is written, with the problem `NoHighlighting` and the language's name in Pygments: without the numbers of its lines (`line`, `start`), the links to them (`linelinks`) and the marked lines (`highlight`) too, which Pygments writes as well. `lang="text"` is such a language, though it has no colours. Colours by another highlighter's tables are [designed](../../docs/superpowers/specs/2027-01-01-code-highlighting-design.md).
- **Where MediaWiki gives no colours, it is as SyntaxHighlight of MediaWiki 1.47 makes it**, without a problem: no language or an unknown one, more than 102,400 bytes, or the text `x-pygments-tokens`. 122 of 124 saved cases are the same to the byte, and so was the HTML of 5,986 of 6,000 random pages, about half of whose pieces were codes and what stands around them.
- **Each code that could have colours counts as a question for `expensive`**, as in MediaWiki. Past that limit it is plain there too, so the problem is `OverLimit` and not `NoHighlighting`.
- **A mark that MediaWiki leaves in the page** is not here, by which the other 2 cases and 14 pages differ. A mark in an attribute that `{{#tag:}}` gives is left out (`call-19`), and a code within a code (`call-22`) or in the text of a link shows its text, for which MediaWiki shows a mark.
- **Two footnotes of one name with codes** are compared by how the codes are written, as with formulas: `lang=c` and `lang="c"` are two.
- **The languages** are those of 1.47, in `highlight/languages.tsv`. A wiki with a newer Pygments knows a few more, whose code has here neither the class of its language nor a problem.
- **The style sheet** (`ext.pygments`) and the script of the copy button (`ext.pygments.view`) are named by the API and are not in `Rendered` but for `scripts`.

## Names of parts (`<section>`)

- **`<section begin=a/>` shows nothing, nor does what such a tag holds** (`<section begin=a>text</section>`), as in MediaWiki. [`{{#lst:}}`](../expand/DECISIONS.md#parts-of-pages-lst-lstx-lsth) puts the part in.
- **It has a second name in a German, a Hebrew and a Portuguese wiki** (`<abschnitt>`, `<קטע>`, `<trecho>`). In a wiki of another language that name is a tag that is not supported, with the problem `NoTag`, if the wiki lists it.

## Scans of a work (`<pages>`)

- **They are as ProofreadPage of MediaWiki 1.47 puts them in**, where the source knows the scans (`PageSource.scans`). 478 of 481 saved cases are the same to the byte, for Ukrainian, English, Persian, Bengali, Serbian, Japanese and Chinese wikis; `twice-1`, `raised-6` and [`chain-1`](../expand/DECISIONS.md#parts-of-pages-lst-lstx-lsth) are below and there. Of 15,600 pages by chance without a header, and 5,200 with one, no other differs by these tags, but for MediaWiki's own marks in links within links, its categories of errors and, in a Chinese wiki, the `-{R|…}-` around addresses, as on any page there ([conversion between scripts](#tables-lists-headings-and-the-rest-of-a-page) is not done).
- **The header of a work** (`header=`, or a tag without `from`, `to` and `include`, which shows the table of contents) is a call of the wiki's page `MediaWiki:Proofreadpage_header_template` above the scans, with the fields of the index page, the first and the last number and the chapters before and after the page. Which fields an index page has is said by the wiki's page `MediaWiki:Proofreadpage_index_data_config.json`, before by `…_config`, else by two messages.
- **The chapters are the links in the work's table of contents**, its text expanded as a page of its own: with its own limits, and with the index page as `{{PAGENAME}}`. All tables of contents of a page share these limits for nodes, expensive calls and the work of Lua, where MediaWiki gives each new ones: a page with very many works may miss chapters, with the problem `OverLimit`. Lua's memory is each one's own. They are read once a page for each work, as its fields are, also when the call with the tag is given up, and not at all when the tag names the chapters itself (`current`, `prev`, `next`).
- **When something that the table of contents calls is not known**, that call stays as it is written in it, and the links around it are the chapters, with that problem: a neighbour may be wrong, or missing. Such a call is mostly beside the links, as the numbers of proofread scans are, and the reader would lose the whole text with the tag. Gap: `{{PAGEID}}` and `{{PAGELANGUAGE}}` are such calls there, as in any text (`NoVariable`).
- **Settings in JSON that MediaWiki fails on** (a field that is no object) are read as if the field said nothing. The name of a field on an index page is taken as it is written, also with a call in it.
- **When the source does not know the scans**, the tag stays as it is written, with the problem `ScansNotKnown`. Nothing is guessed from the names of pages.
- **The namespaces** are those with the canonical names `Page` and `Index`, else 250 and 252, and only where the wiki lists the tag ([why](../expand/DECISIONS.md#scans-of-a-work)).
- **Whether a work is a file** is seen by the titles of its scans: `Page:{name}/1`, `/2` and so on, in their order, for `Index:{name}`. Then `from` and `to` are numbers, else titles. An index without `<pagelist>` that links to just such titles is mistaken for a file. A work without scans is never one, so MediaWiki's "no such file" is not told.
- **A list (`include`, `exclude`) of more than 100,000 numbers** is an interval too large. MediaWiki has no limit there, and ends by its memory. So a longer one of which `exclude` leaves little is an error here alone. Each number counts as 20 characters of what a page may hold, so a page has at most some 20 such lists, and the tags after them stay as they are written.
- **A title that an index has twice** has the number of the first one both times (`twice-1`), since the API tells only that.
- **A link to a scan** has the class of how far it is proofread (`prp-pagequality-3`, and on an index page `quality3` too), when the source tells (`PageSource.scanLevels`), else none and no problem.
- **The language of the scans** (`lang`) is that of their work, which a wiki may have in a field of the index page (`zh-Hant` for a work in the Chinese Wikisource, whose own is `zh`). The source tells it (`PageSource.scanLanguages`), else it is the wiki's. Scans of several languages have no `lang`, as in MediaWiki.
- **Between two scans** stands a blank, and a hyphen at the end of a scan joins a word, but not in every wiki (`ExpansionSite.scanJoins`, [which](../expand/DECISIONS.md#scans-of-a-work)).
- **Gap: the number of a leaf** (`12<sup>r</sup>`) is given to the wiki's template without the tag (`num=12r`), as MediaWiki does where the index counts by leaves. An index that writes `x<sup>r</sup>` itself keeps the tag there, which the API does not tell apart (`raised-6`). Any other `<sup>` stays.
- **The style sheet of a work** (`Index:…/styles.css`) stands before the scans. When it is a redirect, the page to which it leads does, as in MediaWiki; that is followed no further (gap: a second redirect has another notice of error there, as the content model of a sheet is not asked). Any sheet whose text is written as a redirect counts for one, since a wiki does not save such a text as a style sheet.
- **The categories** of pages with wrong attributes or an index that is not there are not told, like the other ones for the wiki's own work.
- **Of 400 works by chance of four Wikisources** 393 are the same to the byte as MediaWiki's ([how, and what the others lack](../../docs/research/2027-01-02-wikisource-works.md)).
- **Not there:** `<pagelist>`, `<pagequality>`, the library `mw.ext.proofreadPage` of modules, and the view that a page `Page:…` has by itself.

## Timelines (`<timeline>`)

- **They are as Wikimedia's wikis show them, not as MediaWiki 1.47 does.** Its EasyTimeline (commit `e4f3fc2d1283`) gives an SVG picture under another name than the PNG of 1.47. So the judge is not the container but uk.wikipedia, whose answers for made-up texts `scripts/live-timelines.py` saved (`html/timelines.jsonl`): the 14 timelines that it draws are the same to the byte.
- **Nothing is drawn here.** The name of the picture follows from the text (a SHA-1), so its address is known without asking. Whether the wiki has drawn it, and which parts of it are links, the source is asked in one question for a page (`PageSource.timelines`).
- **When the source did not look**, the page has the picture's address without the links, with the problem `TimelineNotSeen`. When there is no picture (`TimelineNotDrawn`), the tag is shown as it is written: its text may be wrong, for which the wiki shows a message, or the wiki has not shown it since the text was changed.
- **Of the file with the links** only `<area>` with the attributes that EasyTimeline allows gets into a page, and an address only when it begins with `/` or a protocol of the wiki. Its XML is read without definitions of its own. A file that does not read is told as `TimelineNotDrawn`, where the wiki has a message.
- **A text over 200,000 bytes, or with another tag in it** (only `{{#tag:timeline|…}}` can have one), has no picture that could be found, and is told so.
- **The text of the tags** counts with the other texts beside a page (`Limits.mostText`).

## Formulas (`<math>`)

What one formula becomes is [the module of formulas'](../math/DECISIONS.md) matter.

- **A formula is put into the page when all else is done**, as in MediaWiki, so that nothing changes it. Until then a mark stands for it, with digits that are other ones each time the page is made, so nothing may be made of it: the id of a map is
  that of its data with the formulas in their titles (`FormulaMarksSpec`). In MediaWiki 1.47 it is made of the mark, whose number goes on from page to page, so ours is another one.
- **Formulas have marks of their own** (`Formulas`), not places of `WhenWhole`: a formula shows itself, its signs or nothing by where its mark stands, and all of them together have a limit.
- **In the name of a heading** (its anchor, and the title of its link for editing) a formula is its signs, as Parsoid has it. MediaWiki 1.47 leaves its own mark there (`id="…UNIQ--postMath-00000027-QINU…"`),
  whose number counts what the page had before, so no link could lead to it for long.
- **In a `title` and in the `alt` of a picture** a formula is its signs, as Parsoid has it (`\frac{a}{b}` is `ab`; asked of en.wikipedia.org on 2026-12-31), so that a screen reader has something to read. The classic parser puts the whole element there, whose first
  quotation mark ends the attribute, or, in 1.47, leaves two characters of its mark. **In any other attribute** it is left out: an attribute was looked at before the formula came into it, and the words of one could do harm in a `style`.
- **Chemistry in names and titles** has an `A` that nobody sees on the page: numbers stand at the height of an invisible one, so `H2O` is `HA2O` in an anchor and in a `title`. Parsoid has it so too (asked of en.wikipedia.org on 2026-12-31).
- **In an indicator** a formula is shown, where MediaWiki leaves its mark.
- **An error is no problem of the page:** the notice that MediaWiki shows is there in the wiki's words. Only its `class="error texerror"` tells of it, neither `problems` nor a category. A tag within a formula, which only `{{#tag:math|…}}` can have, is an error too, and the notice leaves it out.
- **Chemistry** (`<chem>`, `<ce>`, and `\ce` in `<math chem>`) is as in MediaWiki. Where its program ends in an error and the wiki shows no page (`<chem>A_ж</chem>`), the tag is shown as it is written, with the problem `NoTag` and its name. A formula past the limits of the module is too, with `OverLimit(formula-…)`.
- **Links of signs (`qid`)** come from the same items as `mw.wikibase` has: `TagPage.signs` asks the scripting of the page, whose extension `Wikidata` knows them ([what it reads](../wikidata/DECISIONS.md#signs-of-formulas)). Without that extension the formula stands there without links, with the problem `NoFormulaLinks`; when the source does not know about the item, with `ItemNotKnown`. When it does not know about a thing, only that sign has no link, with the same problem; MediaWiki never comes to that, since it knows its own items.
- **A formula with an item is a document of its own**, as in MediaWiki: `<?xml version="1.0"?>` and the end of a line stand before it, the end of a line behind it, its letters outside ASCII are numbers, and `xmlns` is its first attribute, also when no sign has a link (`LinkedFormula`). The names of its things may be long, so it is given up while it is written, not when it is whole, once it is past what may stand beside the page. A browser takes the first line for a comment. The links are `<mrow href title>`; MediaWiki means to write `<a>` for them [one day](https://phabricator.wikimedia.org/T415005).
- **When a thing that the item names is not there** any more, MediaWiki 1.47.1 shows nothing in place of the formula, by a mistake of its program. Here the formula stands there, and that sign has no link.
- **The mode** (`PageRules.formulas`) is that of Wikimedia's wikis, and `siteinfo` does not tell it. An unknown word in `forcemathmode` stands for the mode that the wiki has by default: en.wikipedia.org gives `<math forcemathmode="foo">` the same class as `<math>` (asked on 2026-12-31), while the wiki of our saved answers has another default (`attribute-28`).
- **How long the formulas of a page may take:** five million [steps](../math/DECISIONS.md#what-is-refused) together; those after them stay as they are written, with `OverLimit(formula-steps)`.
- **How much the formulas of a page may be:** their TeX and their HTML count with the other texts beside a page, twenty times `includeBytes` together, 40 million characters by `Limits.Default`; the German article with the most has 0.9 million of HTML. A formula past that
  stays as it is written, or the call that gave it does, with `OverLimit(includeBytes)`. A template can write one formula in many places, which is counted when the page is whole: past the same number MediaWiki's notice for tags that are too long stands for each, with `OverLimit(formulas)`. In the lines of a contents box they may have a million characters together.
- **The categories** of pages with errors are not told, like the other ones for the wiki's own work.

## Switches

- **The switches of extensions** (`__DISAMBIG__`, `__NOTALK__`, `__EXPECTED_UNCONNECTED_PAGE__`) are taken out when the wiki tells of them (`siprop=doubleunderscores`, `MarkupWords.switches`), and `Rendered.switches` names them, as `prop=properties` of the API does. With words that do not tell of any, as those of `WikiSyntax.wikimedia` or an answer kept from before, only MediaWiki's own are known, and an extension's stay in the text without a problem.

## Footnotes (`<ref>`, `<references>`)

- **They are read while the page is expanded** (`PageTags`), since their numbers go by the order in which MediaWiki comes to them: a `<ref>` in a condition that is not taken may
  count. Each text goes through the first steps of a page by itself, and what stands for the tag is put into the page as other tags are.
- **Three things are a wiki's own.** Whether a long list stands in columns is `ReferenceRules.responsive` (`citeresponsivereferences` in `siteinfo`). The labels of a
  group are the message `cite_link_label_group-{group}`: those of six usual groups come with the site (`MessageKeys`), the source is asked about all others of a page in one
  question after the page is expanded (`PageSource.messages`), in one more about those that only the texts of the lists at its end have, and a group of which it does not know is numbered plainly, with the problem `MessageNotKnown`. All other texts are messages too. A footnote without `dir` gets none: a wiki that turns `$wgCiteDefaultRefDirAuto` on is not known by its `siteinfo`.
- **Footnotes are numbered as the wiki's language does**: its digits and what stands before a fraction come from a table that MediaWiki writes (`cite/numbers.tsv`, `scripts/wikitext-truth.sh save-numbers`). A wiki may have turned its own digits off (`ExpansionSite.ownDigits`), as [19 of Wikimedia's have](https://github.com/wikimedia/operations-mediawiki-config/blob/master/wmf-config/InitialiseSettings.php) (`wgTranslateNumerals`, a list kept by hand, read on 2026-12-29); `siteinfo` does not tell it.
- **The letters of links back** (`↑ а б в`) are the older ones, from the message `cite_references_link_many_format_backlink_labels` or as numbers (`1,0`). No Wikimedia wiki has
  turned them off (`$wgCiteUseLegacyBacklinkLabels`); the newer ones need the alphabet of every language, which is not here.
- **Footnotes in parts** (`details`) are off in MediaWiki 1.47 and on in Wikimedia's wikis (`ReferenceRules.inParts`). They are not read: with `inParts` such a footnote is shown without its part, with the problem `NoTag(ref)`. Without it `details` is an attribute that Cite does not know.
- **The numbers of footnotes** are written as in Ukrainian and English, with the digits 0 to 9 and `.` in the numbers of links back. MediaWiki writes them by the wiki's language: `2,0` in German,
  French, Polish, Serbian, Turkish and Crimean Tatar, and with its own digits (`۱`) in Persian, Arabic, Bengali and Hindi. No problem tells it ([the cases](../../docs/parser-features.md#silent-differences)).
- **Two texts of one name are compared by their length and a hash of 61 bits** when tags stand in them (`TextPrint`), since a template can make them far longer than the page. MediaWiki compares them whole, up to its limit of 5,000,000 bytes.
- **U+0000 in the name of a footnote**, which only a template or a module can have, is left out.
- **The categories of pages with errors** are not among the page's categories, as none is that only finds pages with something in them.
- **A `<ref>` in a `<references>` that `{{#tag:references}}` gives** was read before as one of the page, and is taken back by counting, as in MediaWiki, with its mistakes: the last
  ones that were read are taken back, whichever they are.

## Styles of templates (`<templatestyles>`)

- **The filter of style sheets** (`styles.StyleSheetFilter`) is written after css-sanitizer 6.2.1 and TemplateStyles of MediaWiki 1.47, and lets through nothing that they stop. It has its
  own reader of CSS, since a library would neither give the places of the errors nor write the same text. In nested rules the errors may stand in another order, and a number that
  PHP cannot hold may be written otherwise.
- **Which addresses a style may ask for** is `StyleRules`: `Default` as the extension comes, `Wikimedia` as on its wikis. No `siteinfo` tells them.
- **A page is a style sheet when its name ends in `.css`**, in any namespace, since a source does not tell the kind of a page. MediaWiki takes only pages whose kind is so set, by itself those in the namespace of
  templates. Any other page is told as one of wikitext.
- **What is wrong in a sheet** stands in a comment before it, as in MediaWiki. A `{{…}}` in a value of an error is not expanded there.
- **A style in the words of a link to a page** stands there whole. MediaWiki leaves a mark of its own (`UNIQ…`) in its place.
- **A style in the name of a footnote** stands there as the tag is written. MediaWiki has its own mark in the name.
- **A renderer keeps the last 1,000 sheets**, or fewer when they are over 20 million characters together, by their revisions, or by their text when the source tells no revision.
- **The styles of one page** have a bound that MediaWiki has only when it puts them in: once those read or written are over `Limits.unstripBytes` (5 MB), each one more is MediaWiki's notice of too
  much text, with the problem `OverLimit("unstripBytes")`. So is a sheet that its `wrapper` would make longer than 5 MB. The most that one of 21,000 real pages has is 18,000 characters.
- **An error message that the wiki has changed** may hold more than links to pages. What it then has of web addresses, categories, footnotes, galleries or switches counts for the page, which it does not in
  MediaWiki. A `<nowiki>` in the words of its links is not put back when the error itself stands in the words of a link.
- **An address with a tab or the end of a line in it** (`.\9 ./x.png`) is not let through. MediaWiki lets it, and a browser then reads `../x.png`.
- **The library `mw.ext.TemplateStyles`** of modules gives the tag that `{{#tag:templatestyles||src=…}}` gives, on a wiki that has the tag. `link(nil)` or `link({})`, at which MediaWiki fails to show the page at all, leaves the module's call as it is written, with the problem `NoLuaFunction`.

## Maps (`<mapframe>`, `<maplink>`)

- **They are as Kartographer of MediaWiki 1.47 makes them**, and only where the caller gives `MapRules` (`PageRules.maps`). Without them the tags are shown as they are written, with `NoTag`.
- **The pictures are those of the server that `MapRules` names**, for Wikimedia's wikis `https://maps.wikimedia.org`, as in MediaWiki. The module asks for none of them. Whoever shows the HTML on a site outside
  the Wikimedia projects needs permission: [the terms](https://foundation.wikimedia.org/wiki/Policy:Terms_of_Use_for_Wikimedia_Maps).
- **The list of what is wrong with a map's data** is not there. MediaWiki lists every message of its library of JSON schemas under the error, 23 lines for one missing key. Here the error stands without the list, and the
  problem `MapErrors` tells it. Whether the data is wrong is the same.
- **What a script needs to make the map move** (`wgKartographerLiveData`, the modules) is not in `Rendered`: a map is its picture and its link.
- **Groups of maps (`group=`, `show=`) and coloured numbers** are there where the wiki has them on, which Wikivoyage and mediawiki.org do (`MapRules.groups`, `MapRules.markerColours`). The picture names the groups, whose data the server of maps asks the
  wiki for by the page's saved revision: groups of a text that is not saved are not in its picture, as in a preview. That a map shows a group that no map of the page has is no error, as in MediaWiki.
- **A page that is not saved** (`PageState.Unsaved`) has pictures without the number of a revision, as a preview has.
- **Newer versions of Kartographer** make a coordinate out of range an error, where 1.47 reads it as not given, and have other names for some messages. Which of it a live wiki has is not told by it.
- **A link in the title of a marker** that has the place of the last link of the page: MediaWiki counts such links anew for each title, and in one of the 569 saved cases (`counter-29`) puts a link of the page in the place of one of the title. Here each link stays where it is.
- **A `<maplink>` in the title of a marker of another `<maplink>`**: MediaWiki reads both with one object, so the outer link takes the place, the words and the class of the inner one. Here each has its own.
- **The words of a map and the titles and descriptions of its data** are read with the arguments of the template in which the tag stands, as in MediaWiki, where `<ref>`, `<gallery>` and `<templatestyles>` are read without them. A footnote in
  an attribute that `#tag` gives (`text=`, a gallery's `caption=`) is the one that was read with the attribute. In an attribute that is no wikitext (`alt`) MediaWiki leaves its own mark of the tag; here the tag stands as it is written.
- **Which error of JSON is told**: when the first half of a surrogate pair stands before a broken `\u` (`"\ud83d\u12"`), MediaWiki tells wrong UTF-16 and we a syntax error. Of 250 random broken strings only two of this form differed.
- **The name of a page with data in the text of an error** (`"title":"<div>а</div>"`) is read as wikitext. MediaWiki puts paragraphs around the blocks in it, and we do not; and a category in it is one of the page here, where MediaWiki
  leaves it out.
- **The categories of pages with maps** (and with wrong ones) are not among the page's categories, as none is that only finds pages with something in them.

## What a page shows beside its title (`<indicator>`)

- **`Rendered.indicators` has the name and the HTML of each**, and the page's HTML has nothing in their place. Of several with one name the last counts, in the place of the first, as in MediaWiki. The `<div>` that a
  skin puts around one is not there.
- **A heading in an indicator** is finished as one of the page, with its anchor and without a link for editing, and the place of a contents box is taken out. MediaWiki 1.47 leaves marks of its own there
  (`data-mw-anchor`, `<mw:editsection>`, `<meta property="mw:PageProp/toc">`). Three saved cases (`text-31`, `text-32`, `text-34`) and 12 of 2,000 random pages differ by this alone.
- **The styles of templates** stand once in the page and its indicators together, those of the page first.
- **An indicator whose name comes again** is still read, and counts for the limit of the texts beside a page: its links, its categories and the numbers of its links to the web are the page's, as in MediaWiki.

## The text of an article (`text`)

- **`TextRules.Extract` is the text of TextExtracts**, `prop=extracts&explaintext=1` of 1.47 with Wikimedia's settings: `SavedExtractsSpec` compares it with saved answers, of the whole text with
  both forms of headings and of the introduction. What looks odd there is the extension's: items of lists have no marks, all that stands in a `<div>` is gone, and what follows a heading on its line is a
  part of the heading.
- **TextExtracts reads the page before the skin puts a `<div class="mw-heading …">` around each heading**; our HTML has it. So that `<div>`, directly around a heading, is not a `<div>` for the rules.
  A page that writes the same by itself keeps the heading that the wiki would leave out.
- **The introduction and the texts of the sections have no blanks at their ends.** The answer of `exintro=1` may end in empty lines.
  In the text for reading a first line keeps the blanks that it stands to the right, as any other line. A wiki asked for `exintro=1` alone may cut the page at a heading that stands in a table, before the table is
  left out (`ApiQueryExtracts.parse`; read in its source, not run); our introduction goes on to the first heading of the text.
- **An id that stands twice** (`#coordinates`) is left out each time. TextExtracts leaves out only the first element that has it.
- **What is not supported is never in the text**, whatever the rules: neither the call as it is written nor a sign that something is missing. `problems` tells it.
- **`TextRules.Reading` has no judge.** Its form is that of a page in a browser: paragraphs, lists, quotations and tables have an empty line between them, a `<div>`, an item and a `<br>` begin a line,
  a nested list and what stands under a word that is explained have two blanks more. After 20 steps nothing goes further to the right, or the blanks of a hostile page would grow with the square of its length.
- **A box is known by its class** (`not-text.txt`, with the wikis where each was found, 13 in all) or because the page hides it by itself (`display:none`, `visibility:hidden` in its `style`). A box
  without a class of its own is read, such as the notice of the Dutch disambiguation pages; the style sheets of templates are not asked, but the classes that they hide most often are in the list. In the Polish
  citations, which hide one of two forms of a name by the place where they stand, the text has the form of a list of footnotes everywhere.
- **`.noexcerpt` and `.nomobile` are read**, though TextExtracts leaves them out: wikis put them on parts of the article that only a short extract does without, such as how a word is spoken or the legend of a
  chart. The notices that have them are in the list by their own classes.
- **`navigation-not-searchable` counts only on `<div>`, `<p>` and `<ul>`**: the German Wikipedia has it on the pronunciation of a word in a sentence, too.
- **A heading with nothing under it goes** with what was left out, such as "References" with only footnotes. One over other sections stays.
- **A table that is asked for** has a line for each row and tabs between its cells; a cell has one line, and a table in it is read as its words. A cell over several
  columns or rows is written in the first place and leaves the others empty, as a browser lays the table out, and so does a cell that is left out. Cells of a page may cover 100,000 places, and cover nothing more after them; the most on 465 real pages is 53. A table that only sets columns is left out as any other, with the text in it: `withTables` has it.
- **A power has raised characters** (`10⁶`, `m²`, `10⁻³`) where a `<sup>` has only digits and signs, a footnote mark written by hand too. Any other `<sup>`, one with another in it, and every `<sub>`
  stand on the line (`XIXe`, `H2O`). `Extract` has `106`, as the wiki does.
- **How a word is read** (`<rt>`) stands in brackets after it where the page has none of its own (`<rp>`).
- **A caption is asked for as a reader sees it** (`withCaptions`): that of a picture with a frame or a thumbnail, `mw:File/Thumb` and `mw:File/Frame`. MediaWiki's styles show no other (`content.media-common.less`).
- **`keeping` refuses what is not left out**, with an error; `leftOut` shows the list.
- **Gaps:** a list of letters or Roman numerals has numbers, a soft hyphen and a character of no width stay as they are. What is made visible again inside an element with `visibility:hidden` is left out with it: wikis have
  that style on signs that only keep a place.
- **Formulas are left out of the text for reading**: `\frac{a}{b}` would be `ab`. They are to stand there as `$…$`, for which the HTML has no TeX, so they wait. `Extract` has their signs, as TextExtracts does (`a ab c`).
- **What a selector may be**: a tag, a class, an id, or a tag with a class. Another one is refused with an error that names it. `keeping` takes one selector away: with `keeping("div")` a `<div class="noprint">` is still left out, by its class.
- **Real pages** were compared too: [the note](../../docs/research/2026-12-30-plain-text.md).

## MediaWiki's own tests of its parser

- **`ParserTestsSpec` runs the 1,909 of 2,341** that show a page of an English wiki, those of its extensions Cite, Kartographer, ImageMap, Poem, SyntaxHighlight, LabeledSectionTransclusion and ProofreadPage with them. The others are of another language, of something else than a page (a section, a
  summary, a text before it is saved) or have settings that no `siteinfo` tells.
- **1,760 pass.** Each of the others has its line with a reason in `suites/parser-tests.tsv`: 12 show a page of a book or a picture by one of the gaps above, 70 have a tag that only an extension reads, 5 ask for the header of a work, one shows when and by whom a page was saved, 49 have a call that
  needs the wiki and is told as a problem, one has the list of a map's errors, 6 have a code in colours, and 5 have a reason of their own.
- **The indicators of a page** are compared where a test shows them (`showindicators`).
- **The tests' wiki writes one anchor for a heading**, the older one. Here there are two, as in Wikimedia's wikis, so the spec compares the older.
- **`<pre format="wikitext">`** shows its text as it is. MediaWiki reads it as wikitext.
