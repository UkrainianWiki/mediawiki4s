# The HTML of pages: the module against MediaWiki

2026-12-28. How `mediawiki4s-wikitext-html` ([plan](../superpowers/plans/2026-12-28-wikitext-html.md), step 4 of [the renderer's
design](../superpowers/specs/2026-12-26-wikitext-html-design.md)) was compared with MediaWiki. What it does otherwise on purpose is in
[its list of decisions](../../wikitext/html/DECISIONS.md).

## Real pages, MediaWiki 1.47 in a container

The pages are [those of step 3](2026-12-27-wikitext-lua.md): 21,913 articles of the Ukrainian Wikipedia of 2026-12-01 and the 1,650 lists of monuments
of 2026-12-26. Both sides got the same text, with its templates and modules expanded by our module, without Wikidata. What the module does not support was
cut out first: files, links to special pages and the tags of extensions (`<ref>`, `<gallery>`, `<templatestyles>` and others). The container has none of the
pages that are linked to, so nearly all links are red. The HTML was compared byte for byte, and beside it the headings, links, languages, categories and addresses.

**5 of 23,563 pages differ, and no list:**

- 3 have a link to a page whose name begins with a letter that MediaWiki makes a capital otherwise: `ß` (2 pages), which becomes `Ss`, and the Georgian `ჹ`, which stays as it is. (Mended since, but for `ß`, which stays as it is, as on Wikimedia's wikis.)
  `TitleCodec` has this gap for all modules.
- 1 has a link to the main page, the one page that the container has.
- 1 has a file in the name of a file, of which the cut left the outer one.

## Pages with their footnotes, MediaWiki 1.47 in a container

The same 23,563 pages once more, with their footnotes (step 5). Now each side expanded the page itself, with its templates and modules, since a footnote's text is read only
where its list stands. Files, links to special pages and all tags but `<ref>`, `<references>`, `<nowiki>` and `<pre>` were cut out after the expansion, so that the footnotes
keep their order. On both sides `{{REVISIONID}}` was 1, and the module of citations did without `mw.site.interwikiMap` and the table on Commons, which this library does not have yet: without that
the citations of `Cite web` would have stopped most pages. [Below](#pages-with-their-citations-mediawiki-147-in-a-container) it has both. The container has no Wikidata.

**149 of 23,563 pages differ; 15,912 of all have footnotes.** Of the 1,650 lists six differ, and only by a category.

| pages | cause |
| ---: | --- |
| 97 | a module fails for want of Wikidata, and MediaWiki makes the class of its notice of the whole trace: on 52 pages only that class differs, on 45 a template compares two notices |
| 28 | told as problems: a date in Russian, German or another language without rules here (27), and a message that the source does not know |
| 8 | a category of MediaWiki's own maintenance: too large templates, a title that is not shown |
| 6 | a module draws a random number for the name of a footnote |
| 5 | MediaWiki's running number of a tag's mark, which a module put into an address |
| 3 | the capitals of `ß` and of Georgian letters, as above |
| 1 | the main page, as above |
| 1 | the mark of a `<templatestyles>` in the name of a footnote, a tag that the module does not read yet |

Of 63,000 random pages of footnotes one differs, by the blank in a heading inside an unclosed one, as below.

## Pages with their pictures and galleries, MediaWiki 1.47 in a container

The same 23,563 pages again, with their files and galleries (step 5). Each name of a file got a made-up size on both sides, from a hash of the name, and one in 50 was missing, as was
everything that is no picture. Links to special pages and the other tags of extensions were cut out as before.

**190 of 23,563 pages differ. Pictures and galleries are as MediaWiki makes them**, but for the address of two files with Georgian names and for ten pages with a template that
asks a module for the size of a file (`{{Multiple image}}`, `{{Wide image}}`), which stands as it is written.

| pages | cause |
| ---: | --- |
| 111 | a module fails for want of Wikidata, as above; six of them have a template of pictures too |
| 33 | the HTML is the same, but MediaWiki counts files that a template only asks about (`{{#ifexist:Media:…}}`), or a category of its own maintenance |
| 27 | told as problems: a date in a language without rules here |
| 6 | a random number, as above |
| 5 | MediaWiki's running number of a tag's mark, as above |
| 4 | a template of pictures alone |
| 3 | the capitals of `ß` and of Georgian letters, as above |
| 1 | the name of `Special:FilePath` in the wiki's language |

## Pages with all that step 5 brings, MediaWiki 1.47 in a container

The same 23,563 pages a last time, with their footnotes, pictures, galleries and styles. 20,926 of them have a `<templatestyles>`. A source gave both sides the style sheets under the same
revisions. Only the tags of other extensions (`<math>`, `<section>` and the like) were cut out.

**190 of 23,563 pages differ, as many as without styles and by the same causes**, which the table for pictures below tells: 111 for want of Wikidata, 33 by what MediaWiki counts beside the same HTML, 27 by a
language without rules, 6 by a random number, 5 by a mark's number, 4 by a template of pictures alone, 3 by capitals and one by `Special:FilePath`. Some have two of these. No page differs in what a style sheet became. On one
of the 190 a `<templatestyles>` stands in the name of a footnote, where MediaWiki writes its own mark and this module the tag.

The filter of style sheets by itself was compared on 196 sheets of the Ukrainian Wikipedia, all that the pages use and the wiki still has, once with the addresses that MediaWiki allows and once with those of
Wikimedia's wikis: **the same CSS and the same errors for all 392.**

## Pages with their citations, MediaWiki 1.47 in a container

The same 23,563 pages with the modules of citations as they are on the wiki (step 6, [plan](../superpowers/plans/2026-12-28-wikitext-cite-web.md)). Both sides had a saved page on a wiki with
`$wgMiserMode`, as Wikimedia's are, the 783 prefixes of the Ukrainian Wikipedia and the table `CS1/Identifier limits.tab` of Commons. The 143 pages that read five other tables of Commons were compared
with those too. The articles have about 58,000 templates of citations.

**190 of 23,563 pages differ, as many as before and by the same causes, and no citation is among them.** 128 more, articles of Italian municipalities, show the same errors for want of Wikidata, and
differ only in the class of a notice, which MediaWiki makes of the error's whole trace.

The first sample found a fault: a link to a wiki whose address is kept without a protocol has to begin with `//`.

## Citations, the wiki itself

1,606 citations of 100 articles, chosen by a seed among those with five or more, went to `action=parse` of the Ukrainian Wikipedia, those of one article at a time. Our side had the templates, modules and
messages of that wiki and the tables of Commons as they were at that time. The wiki takes such a text for a page that is not saved, so ours was not either, and the random number that a citation then
has was left out.

| citations | |
| ---: | --- |
| 1,455 | the same |
| 70 | need Wikidata, and stand as they are written with a problem |
| 62 | differ by the name of `Special:BookSources`, which the wiki writes in Ukrainian |
| 16 | follow one of the 70: a number of a link, or the place of the style sheet |
| 2 | lack the class `mw-disambig` |
| 1 | has another class of a notice of an error, as above |

## Pages whose modules read the size of a file

Modules such as those of `{{Multiple image}}` and `{{Wide image}}` read the width and height of a file (`mw.title.new('File:…').file`,
[plan](../superpowers/plans/2026-12-29-wikitext-module-files.md)). The same 23,563 pages were compared again with the answers that MediaWiki 1.47 gave for the comparison of citations, with the same
made-up sizes on both sides.

**The 10 pages that differed for want of these sizes are now the same, and no other page changed.** Without the 128 that differ in the class of a notice, 180 of 23,563 pages still differ, by the causes
told above.

The 47 calls of such templates on 38 articles went to `action=parse` of the Ukrainian Wikipedia too, one article at a time, with the real facts of the files from the API. Compared as trees, **37 of 38 are the
same**. The other one shows two videos, which stand here as they are written.

## Real lists whole, the wiki itself

100 lists from `action=parse` of the Ukrainian Wikipedia, one at a time, with nothing left out of the pages: their footnotes, pictures and 2,182 `<templatestyles>`. They were compared as trees.

**92 of 100 are the same, and the styles are in all.** 6 differ by the wiki's own address for uploads, one of them by the class `mw-disambig` too, one by that class alone and one by a TIFF picture.

The longest list (1,006,404 characters of HTML) and the smallest were drawn by Chrome, 1,200 pixels wide and 2,400 high from the top of the page, with the wiki's own styles around ours and around
the wiki's HTML: **no pixel differs.**

## Real lists with their pictures, the wiki itself

100 lists from `action=parse` of the Ukrainian Wikipedia once more, one at a time, with the files' sizes from its API and without footnotes. Left out of the wiki's side were the
`utm_…` that it adds to the addresses of pictures, and the attributes `data-file-width` and `data-file-height` of its viewer of pictures.

**92 of 100 are the same.** 6 differ by the wiki's own address for uploads, which `FileRules.uploadPage` can give, one by the class `mw-disambig` and one by a TIFF picture, which is
not shown yet.

## Long pages of galleries on Commons

60 of the 1,852 pages that a bot writes on Commons for a photo contest: the 12 longest and 48 chosen by a seed, up to 5,046 pictures each, with the files' sizes from Commons.

**50 of 60 are the same.** 5 differ by `{{#target:}}` of the extension MassMessage, and one has a video. The other 4 are too long for MediaWiki: what tags give may have 5,000,000 bytes, and
each further gallery is replaced by "Unstrip size limit exceeded". Commons shows only 7 to 30 of their 88 to 126 galleries. A picture there takes about 1,150 bytes, some 15% more than
here, for the `utm_…` and the attributes told above, so with the same limit ours is cut a little later. With `Limits.Large` ours shows them whole, 5.6 to 6.7 MB of HTML in 1.0 to 1.3 s.

## Real lists without pictures, the wiki itself

100 of the lists, chosen by a seed, went to `action=parse` of the Ukrainian Wikipedia as text, cut in the same way, one at a time. Our side had the wiki's own site info, words,
rules of links and pages (`linked`). The wiki writes its HTML out again for the extension DiscussionTools, so this was compared as trees, without that
extension's marks.

**98 of 100 are the same.** The other 2 lack the class `mw-disambig` on a link, which the extension Disambiguator adds.

One list with nothing cut out, drawn by Chrome with the wiki's styles, shows the same table on both sides. Ours lacks its pictures and the styles
of a box (`<templatestyles>`), which step 5 brings.

## Random pages

Of 80,000 random pages 18 differ: MediaWiki leaves a mark of its own in a page (`<nowiki>` in a `<pre>` in the words of a link), a `<b>` split in the line of
a contents box, and a blank in a heading inside one that was not closed. 10,000 of them are of an English wiki.

Of 40,000 random pages of pictures 2 differ, and of 12,000 of galleries 4, by gaps that the list of decisions tells.

Of 9,000 random pages with styles in all places 9 differ, each by a style in the words of a link, where MediaWiki leaves its own mark. Of 2,500 more of footnotes none does.

20,000 random and hostile pages of footnotes, pictures and styles together went through a check of what no page may have in its HTML (`HtmlCheck`): nothing was found, and the slowest took 1.3 s.

## Time

Core i7-8700K, Java 21, one thread, a computer in use. The time is that of `render` for a text that is expanded already.

| | first | warm (median of 11) |
| --- | ---: | ---: |
| the longest list, 701,652 characters, 940,125 of HTML | 861 ms, Java just started | 152 ms |
| the second | 141 ms | 140 ms |
| the third | 144 ms | 139 ms |

957 articles, every 23rd: 4.4 ms at the median, 46 ms for the 99th of 100, 234 ms at most. With its expansion (296 ms, step 3) the longest list takes about 0.45 s; the aim
was 1 s.

With their footnotes, 486 pictures and the rest of what the first figures were without, the same three lists take 273 to 292 ms warm (1.0 MB of HTML), and the articles 5.8 ms at the median
and 65 ms for the 99th of 100. The plan of step 5 wanted 250 ms for the longest. The pictures take about 60 ms of it, most of that for the long address that each row's link for an upload has.

With their styles too the three lists take 265 to 274 ms warm, and the articles 6.1 ms at the median, 56 ms for the 99th of 100 and 244 ms at most: a style sheet is read once and then kept.

These times are of texts that were expanded before. A whole render, with the templates and modules, takes 78 ms at the median of the articles and 374 ms for the 99th of 100, and 102 ms at the median for
those with citations. The article with the most, 636 templates of citations, takes 3.3 s, and the three lists 511 to 623 ms.

The plan of step 4 wanted 100 ms. The first measurement was 476 ms. Over 60% of it was one step that tried each word like `__NOTOC__` at each character. Such patterns now look at the first character
before they try a word (`AnyOf`), and the step is left out where a page has no `__`. All saved answers were compared again after that, with the same result. What is left is about fifteen passes over the
text, none with more than a few percent of the time. To be faster they would have to be joined, which would cost the likeness to MediaWiki's order that makes them easy to check.
