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

- 3 have a link to a page whose name begins with a letter that MediaWiki makes a capital otherwise: `ß` (2 pages), which becomes `Ss`, and the Georgian `ჹ`, which stays as it is.
  `TitleCodec` has this gap for all modules.
- 1 has a link to the main page, the one page that the container has.
- 1 has a file in the name of a file, of which the cut left the outer one.

## Pages with their footnotes, MediaWiki 1.47 in a container

The same 23,563 pages once more, with their footnotes (step 5). Now each side expanded the page itself, with its templates and modules, since a footnote's text is read only
where its list stands. Files, links to special pages and all tags but `<ref>`, `<references>`, `<nowiki>` and `<pre>` were cut out after the expansion, so that the footnotes
keep their order. On both sides `{{REVISIONID}}` was 1, and the module of citations did without `mw.site.interwikiMap` and the table on Commons, which this library does not have yet: without that
the citations of `Cite web` would have stopped most pages. The container has no Wikidata.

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

## Real lists, the wiki itself

100 of the lists, chosen by a seed, went to `action=parse` of the Ukrainian Wikipedia as text, cut in the same way, one at a time. Our side had the wiki's own site info, words,
rules of links and pages (`linked`). The wiki writes its HTML out again for the extension DiscussionTools, so this was compared as trees, without that
extension's marks.

**98 of 100 are the same.** The other 2 lack the class `mw-disambig` on a link, which the extension Disambiguator adds.

One list with nothing cut out, drawn by Chrome with the wiki's styles, shows the same table on both sides. Ours lacks its pictures and the styles
of a box (`<templatestyles>`), which step 5 brings.

## Random pages

Of 80,000 random pages 18 differ: MediaWiki leaves a mark of its own in a page (`<nowiki>` in a `<pre>` in the words of a link), a `<b>` split in the line of
a contents box, and a blank in a heading inside one that was not closed. 10,000 of them are of an English wiki.

## Time

Core i7-8700K, Java 21, one thread, a computer in use. The time is that of `render` for a text that is expanded already.

| | first | warm (median of 11) |
| --- | ---: | ---: |
| the longest list, 701,652 characters, 940,125 of HTML | 861 ms, Java just started | 152 ms |
| the second | 141 ms | 140 ms |
| the third | 144 ms | 139 ms |

957 articles, every 23rd: 4.4 ms at the median, 46 ms for the 99th of 100, 234 ms at most. With its expansion (296 ms, step 3) the longest list takes about 0.45 s; the aim
was 1 s.

The plan wanted 100 ms. The first measurement was 476 ms. Over 60% of it was one step that tried each word like `__NOTOC__` at each character. Such patterns now look at the first character
before they try a word (`AnyOf`), and the step is left out where a page has no `__`. All saved answers were compared again after that, with the same result. What is left is about fifteen passes over the
text, none with more than a few percent of the time. To be faster they would have to be joined, which would cost the likeness to MediaWiki's order that makes them easy to check.
