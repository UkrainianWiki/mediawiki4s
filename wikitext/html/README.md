# mediawiki4s-wikitext-html

[How to depend on it](../../README.md#install).

## Rendering pages

`mediawiki4s-wikitext-html` makes the HTML of a page as MediaWiki 1.47 does, without asking the wiki to. Give it the same `ExpansionSite` and `PageSource` as an `Expander`, the wiki's `PageRules` and, when templates call modules, a `LuaModules`. With the `live` of [Expanding templates](../expand/README.md#expanding-templates):

```scala
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Limits, PageState}
import ua.org.wikimedia.mediawiki4s.wikitext.html.HtmlRenderer
import ua.org.wikimedia.mediawiki4s.wikitext.lua.LuaModules

val limits = Limits.Default
val renderer = HtmlRenderer(live.site, live.rules, live.source, limits, LuaModules())
// the text and its revision by one reading: most citations ask whether a text is saved
val saved = wiki.pages.text(title)
val state = saved.fold(PageState.Unsaved)(page => PageState.Saved(page.revId))
val shown = renderer.render(title, saved.fold("")(_.content), Instant.now(), state)
println(shown.html)
println(shown.problems.map(_.kind)) // what is shown as it is written, as NoTag(score)
```

No page makes it fail. Templates of citations, as `{{Cite web}}`, ask whether the page is saved (`{{REVISIONID}}`): without a `PageState` each of them is shown as it is written, with a problem. Links to pages of disambiguation get their class when the source answers `disambiguations`, which `LiveWiki` does; a source of your own that does not gets one problem a page, on a wiki with that extension. They also read a table of Commons, so they need `data`. **Sound, video, books and TIFF pictures, and the tags of extensions but `<ref>`, `<references>`, `<gallery>`, `<templatestyles>`, `<indicator>`, `<imagemap>`, `<timeline>`, `<poem>`, `<mapframe>`, `<maplink>`, `<math>`, `<chem>`, `<ce>`, `<section>`, `<pages>`, `<syntaxhighlight>` and `<source>` are not there yet**: each is shown as it is written, in `<span class="mw4s-unsupported">`, as a call is that could not be expanded, and `problems` tells what and where. Formulas are MathML, of which matrices and `\cancel` need the wiki's style sheet [`ext.math.styles`](../math/DECISIONS.md#what-is-not-there). Highlighted code stands in MediaWiki's frame, but without its colours, which the problem `NoHighlighting` tells. The scans that `<pages>` of a Wikisource puts into a page come from the source too (`scans`), which `LiveWiki` answers; a tag that asks for the header of the work stays as it is written, with the problem `NoScansHeader`. The source is asked once for all pages that the page has links to (`linked`), so that links to missing ones are red; a page that it does not know about gets a plain link and a problem. It is asked for the files that the page shows in the same way (`files`: their sizes and kinds), and `FileRules` (`wiki.site.fileRules`) has the wiki's sizes and addresses of pictures. `ReferenceRules` tells whether the wiki puts long lists of footnotes in columns: `Wikimedia` for most of its wikis, `Default` as MediaWiki comes. The style sheets of templates (`<templatestyles>`) are asked of the source as pages, and stand in the page with only what MediaWiki lets through; `StyleRules` has the addresses that they may ask for, `Wikimedia` those of its wikis. Maps are shown as a picture and a link where `PageRules` has `MapRules`, which `live.rules` has for a wiki of Wikimedia with maps (`groups` and `markerColours` tell whether maps show the places of other maps in the page and coloured numbers, as on Wikivoyage); the pictures are those of Wikimedia's map server, which sites outside its projects [may not show without permission](https://foundation.wikimedia.org/wiki/Policy:Terms_of_Use_for_Wikimedia_Maps). A `<timeline>` is shown by the picture that a wiki of Wikimedia has drawn: the source tells whether it is there (`timelines`), which `LiveWiki` looks for only when it is given a backend for it (`LiveWiki(wiki, commons, wikidata, DefaultSyncBackend())`). Formulas (`<math>`) are the MathML that MediaWiki writes, by [`mediawiki4s-wikitext-math`](../math/README.md), chemistry (`<chem>`, `<ce>`) too; with `Wikidata` among the modules, those with `qid` have the links of their signs. `PageRules.formulas` is only for a wiki outside Wikimedia that has not turned MathJax on. A page that is too long is cut where MediaWiki cuts it, with its words in the place; `Limits.Large` instead of `Limits.Default` shows long lists and pages of thousands of pictures whole. The HTML has only the tags, attributes and addresses that MediaWiki lets a page have, whatever its text is. It is the content of a page without the wiki's styles, contents box and links for editing; `headings` has what a contents box needs, and beside it are the `categories`, `links`, `languageLinks` and `webLinks` of the page. Where the module does otherwise than MediaWiki is in [its list of decisions](DECISIONS.md).

## The text of an article

`plainText` gives the page as text without tags, with its introduction and its sections. Nothing is asked of the wiki. With the `shown` of [Rendering pages](#rendering-pages):

```scala
import ua.org.wikimedia.mediawiki4s.wikitext.html.text.TextRules

println(shown.plainText.text) // what the wiki's TextExtracts gives

val article = shown.plainText(TextRules.Reading)
println(article.introduction)
article.sections.foreach(section => println(s"${section.heading}: ${section.text.length}"))

val more = TextRules.Reading.withTables.withCaptions.without(".quotebox")
println(shown.plainText(more).text)
```

- **`TextRules.Extract`**, which `plainText` without rules goes by, gives what `prop=extracts&explaintext=1` of a wiki of Wikimedia gives ([TextExtracts](https://www.mediawiki.org/wiki/Extension:TextExtracts)): to compare with it, or to take its place. Items of lists have no marks there, and a `<div>` is left out with all that is in it.
- **`TextRules.Reading`** is for reading and for counting words: paragraphs stand apart, lists have their marks and numbers, powers are raised (`10⁶`), and footnotes, infoboxes, navigation, notices and what a reader does not see are left out. Tables and captions are too, unless `withTables` (a line for each row, a tab between its cells, an empty cell for each place that a wide or a high one covers) and `withCaptions` ask for them.
- **`without`** and **`keeping`** change what is left out, by a tag, a class, an id or a tag with a class (`table`, `.navbox`, `#toc`, `div.note`). `leftOut` shows the list; `keeping` refuses what is not on it. `headings(HeadingForm.Plain)` writes headings without their `==`.
- **Formulas** are left out of `Reading`: their signs without their places would say something else. `Extract` has the signs, as the wiki does.
- What the renderer does not support is never in the text, and nothing tells its place there: see `problems`.

The boxes of the wikis are known by their classes, counted on 13 wikis: on another one, look at a few pages first and add its own with `without`. What the text does not have is in [the list of decisions](DECISIONS.md#the-text-of-an-article-text).
