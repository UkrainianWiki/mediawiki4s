# Decisions and known gaps of `mediawiki4s-wikitext-html`

What the module does where MediaWiki leaves a choice, where it does otherwise than MediaWiki 1.47, and what it does not have. A new decision or gap goes
here. How it is checked against MediaWiki is in [CONTRIBUTING.md](../../CONTRIBUTING.md#the-wikitext-parser).

## What a page comes with (`HtmlRenderer`)

- **What is not supported is shown as the page has it**, as text in `<span class="mw4s-unsupported">`, and a problem tells where: a call that was not expanded, a
  tag that only an extension reads (`<poem>`, `<math>`) with its attributes and its end, a file. Nothing in it is read as wikitext.
- **The place of a problem** is the outermost call that gave the link or the tag. For one that the page itself has it is the stretch between two calls. Links are found
  by their order: when a step has taken a `[[` away, as with one in an attribute, all problems of links have the whole page as their place.
- **A limit that was passed** has the whole page as its place.
- **Characters of number 0 are taken out of the page first**, as MediaWiki does. A template's stay.
- **`cite="javascript:…"`** on a quotation is let through, as in MediaWiki. No browser follows it.
- **Every page of random and hostile text is checked by `HtmlCheck`**, which knows nothing of the module: only tags, attributes and addresses of its own lists, all tags
  closed in order. One page it does not try would fail: a heading inside another that was not closed on its line keeps the mark `data-mw-wikitext`.
- **The name of an attribute of `{{#tag:pre}}`** must be a name. MediaWiki lets marks and quotes through there, which breaks the tag.
- **After the limit of 200,000 repaired tags** no formatted text begins again and no paragraph is cut in two, not even a few times. Only the closing of a badly
  nested tag still makes its copies, a bounded number for each.
- **Real pages** were compared too: [the note](../../docs/research/2026-12-28-wikitext-html.md).

## The repair of badly nested tags (`html.tidy`)

- **It is ours, not a library's.** MediaWiki leaves codes of characters as they are written, and wraps loose text in paragraphs while the tree is still being
  changed. A library that gives a finished tree offers neither.
- **It knows the tags that a page can have.** Left out are forms, frames, scripts, `<template>`, `<select>`, `<col>` and `<colgroup>`, which the filter of
  tags does not let through, and the insides of `<svg>` and `<math>`, which only extensions write. They are read as unknown tags.
- **Whether an element of some name is open** is known by counts and not by a search, so that no page can make the repair slow by opening many.
- **Formatted text that is never closed begins again in every paragraph**, by the rules of HTML 5, so a page of 1 MB can ask for hundreds of millions of
  elements. The repair makes 200,000 of them by itself at most, and then leaves the text unformatted and tells the problem `OverLimit("formatting")`. MediaWiki has no such limit and runs out of memory.

## The filter of tags (`TagFilter`)

- **Its lists are copied from MediaWiki 1.47**: the tags and attributes that `Sanitizer` lets through. A wiki cannot add to them here, as an extension can
  in MediaWiki.
- **An attribute `data-…` with a Cyrillic `м` or `п` in its name is taken out**, as in MediaWiki, which looks for the wide `＿` (U+FF3F) byte by byte and
  so meets its bytes in other letters.
- **`attr(` many times in one style** is looked at in one pass. MediaWiki's search gives up on such a style and calls it insecure; here it is insecure only
  when it holds what is looked for.

## Tables, lists, headings and the rest of a page

- **Each step is a class of its own, in MediaWiki's order**, and can be compared alone (`PassSpec`). `PageRun` puts them together.
- **A heading that the page or a template writes at the start of a line, outside every call, has a mark** (`Marks.heading`), as in MediaWiki: by it the
  section has its number and its link for editing, and the template's page where it is one of a template (`T-1`). A heading written as HTML, or in a call,
  has neither. `Node.Heading.number` has the numbers; headings in calls are counted too.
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
  gives `abc`, and a title given by `-{T|…}-` is not told. No problem tells it ([the cases](../../docs/parser-features.md#silent-differences)).

## Links to pages, categories and other wikis

- **All links of a page are asked about in one question** (`PageSource.linked`), each page once, after the page is read. A page that the source does not know
  about gets a plain link and the problem `PageNotKnown`, never a red one.
- **What the wiki shows without a page** is asked about where it can be: a file of a shared repository by `filesExist`, a message of the software by the
  site's messages. When neither tells, the link is plain, with a problem.
- **A special page** gets a plain link under the name that the page writes, and the problem `SpecialPage`. MediaWiki writes its name in the wiki's language, and
  a link to one that does not exist in red.
- **The class `mw-disambig`** of links to pages of disambiguation is not there: an extension adds it.
- **A sort key has none of MediaWiki's marks.** MediaWiki leaves its own in the key of a category whose text holds a `<nowiki>`, a `<pre>` or a heading.
- **A `<nowiki>` in a `<pre>` in the words of a link** is put back. MediaWiki shows its mark there.
- **The line of a heading in the contents box** may close and open a `<b>` or `<i>` once more than MediaWiki's when a tag in the heading was never closed: 4 of
  60,000 random pages. The heading in the page is the same.

## Links to the web

- **An image by its address** (`$wgAllowExternalImages`) is a link here. MediaWiki does so too unless a wiki says otherwise, which `siteinfo` does not tell.
- **`RFC`, `PMID` and `ISBN`** are links where the wiki says so (`LinkRules.magicLinks`). The categories by which MediaWiki finds such pages are not among the
  page's categories, as none is that only finds pages with something in them.
- **`ISBN` leads to `Special:BookSources`**, the name that every wiki knows. MediaWiki writes the name in the wiki's own language.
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
- **A red link leads to** `FileRules.uploadPage`, else to `Special:Upload` with the wiki's name of the namespace. MediaWiki writes the name of the page in the wiki's language too. A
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
- **A gallery whose `widths` no whole number of 64 bits holds** has the address for finer screens, which MediaWiki leaves out.

## Switches

- **The switches of extensions** (`__DISAMBIG__`, `__NOTALK__`, `__EXPECTED_UNCONNECTED_PAGE__`) stay in the text, where a wiki with the extension takes them out, and no problem tells it. MediaWiki's own are taken out.

## Footnotes (`<ref>`, `<references>`)

- **They are read while the page is expanded** (`PageTags`), since their numbers go by the order in which MediaWiki comes to them: a `<ref>` in a condition that is not taken may
  count. Each text goes through the first steps of a page by itself, and what stands for the tag is put into the page as other tags are.
- **Three things are a wiki's own.** Whether a long list stands in columns is `ReferenceRules.responsive` (`citeresponsivereferences` in `siteinfo`). The labels of a
  group are the message `cite_link_label_group-{group}`: those of six usual groups are asked for (`MessageKeys`), and any other group is numbered plainly, without a
  problem. All other texts are messages too. A footnote without `dir` gets none: a wiki that turns `$wgCiteDefaultRefDirAuto` on is not known by its `siteinfo`.
- **Footnotes are numbered as the wiki's language does**: its digits and what stands before a fraction come from a table that MediaWiki writes (`cite/numbers.tsv`, `scripts/wikitext-truth.sh save-numbers`). A wiki may have turned its own digits off (`ReferenceRules.ownDigits`), as [19 of Wikimedia's have](https://github.com/wikimedia/operations-mediawiki-config/blob/master/wmf-config/InitialiseSettings.php) (`wgTranslateNumerals`, a list kept by hand, read on 2026-12-29); `siteinfo` does not tell it.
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
- **A sheet named by the wiki's own prefix** (`src="w:Template:A.css"` on that wiki) is refused as another wiki's. MediaWiki takes it.
- **A renderer keeps the last 1,000 sheets**, or fewer when they are over 20 million characters together, by their revisions, or by their text when the source tells no revision.
- **The styles of one page** have a bound that MediaWiki has only when it puts them in: once those read or written are over `Limits.unstripBytes` (5 MB), each one more is MediaWiki's notice of too
  much text, with the problem `OverLimit("unstripBytes")`. So is a sheet that its `wrapper` would make longer than 5 MB. The most that one of 21,000 real pages has is 18,000 characters.
- **An error message that the wiki has changed** may hold more than links to pages. What it then has of web addresses, categories, footnotes, galleries or switches counts for the page, which it does not in
  MediaWiki. A `<nowiki>` in the words of its links is not put back when the error itself stands in the words of a link.
- **An address with a tab or the end of a line in it** (`.\9 ./x.png`) is not let through. MediaWiki lets it, and a browser then reads `../x.png`.
- **The library `mw.ext.TemplateStyles`** of modules is not here: a module that asks for it stands as it is written, with the problem `NoLuaLibrary`.

## Maps (`<mapframe>`, `<maplink>`)

- **They are as Kartographer of MediaWiki 1.47 makes them**, and only where the caller gives `MapRules` (`PageRules.maps`). Without them the tags are shown as they are written, with `NoTag`.
- **The pictures are those of the server that `MapRules` names**, for Wikimedia's wikis `https://maps.wikimedia.org`, as in MediaWiki. The module asks for none of them. Whoever shows the HTML on a site outside
  the Wikimedia projects needs permission: [the terms](https://foundation.wikimedia.org/wiki/Policy:Terms_of_Use_for_Wikimedia_Maps).
- **The list of what is wrong with a map's data** is not there. MediaWiki lists every message of its library of JSON schemas under the error, 23 lines for one missing key. Here the error stands without the list, and the
  problem `MapErrors` tells it. Whether the data is wrong is the same.
- **A map in a template that also calls `{{#coordinates:}}`** (GeoData), as most infoboxes of Ukrainian Wikipedia do, is not shown: the module that expands pages lacks the function, so the whole template stands as it is written, with
  `NoFunction(coordinates)` ([counted](../../docs/research/2026-12-29-wikitext-maps.md#what-came-out-2026-12-29)).
- **What a script needs to make the map move** (`wgKartographerLiveData`, the modules) is not in `Rendered`: a map is its picture and its link.
- **Groups of maps from other tags (`show=`) and coloured numbers** are not there. Wikivoyage and mediawiki.org have them on, so `LiveWiki` gives no `MapRules` for these, and their maps are told as `NoTag`.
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

## MediaWiki's own tests of its parser

- **`ParserTestsSpec` runs the 1,755 of 2,181** that show a page of an English wiki, those of its extensions Cite and Kartographer with them. The others are of another language, of something else than a page (a section, a
  summary, a text before it is saved) or have settings that no `siteinfo` tells.
- **1,610 pass.** Each of the others has its line with a reason in `suites/parser-tests.tsv`: 14 show a page of a book or a picture by one of the gaps above, 64 have a tag that only an extension reads, 58 a call that
  needs the wiki and is told as a problem, 3 have settings of Wikivoyage's maps, one the list of a map's errors, and 5 have a reason of their own.
- **The tests' wiki writes one anchor for a heading**, the older one. Here there are two, as in Wikimedia's wikis, so the spec compares the older.
- **`<pre format="wikitext">`** shows its text as it is. MediaWiki reads it as wikitext.
