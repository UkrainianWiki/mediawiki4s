# wikitext/html

`wikitextHtml` (`mediawiki4s-wikitext-html`, package `wikitext.html`, on `wikitextExpand` alone): the HTML of a page as MediaWiki 1.47 gives it ([the plan](../../docs/superpowers/plans/2026-12-28-wikitext-html.md); [decisions and gaps](DECISIONS.md)).

`HtmlRenderer(site, rules, source).render(title, text, at)` gives a `Rendered`; `viewed(page, view)` adds what a skin does (`PageView`). `PageRules` is what the wiki decides of links, footnotes, files, styles and maps; without `MapRules` maps are not supported.

**Not supported, and shown as written:** calls that are left unexpanded, files of other kinds than drawings and photos, and the tags of extensions but `<ref>`, `<references>`, `<gallery>`, `<templatestyles>`, `<indicator>`, `<imagemap>`, `<timeline>`, `<mapframe>` and `<maplink>`.

## The steps, in MediaWiki's order

All are private.

1. **While the page is expanded**, `PageTags` reads its tags (the port `TagsOfPage` of `wikitextExpand`) and makes wikitext of footnotes, galleries and the like. A new tag begins there.
2. `PageRun` makes the page. It asks for all files at once (`PageFiles`), then each text goes through `FirstSteps` by itself, those that the tags made before the page's own: `TagFilter`, `TableMarkup`, `Rules`, `Switches`, `Headings`, `InternalLinks`, `Quotes`, `ExternalLinks`, `FreeLinks`, `HeadingAnchors`.
3. On the whole: `Blocks` (lists and paragraphs), `LinkHolders` (all links are asked about at once), `SetAside` (puts back what `<nowiki>`, `<pre>` and tags hold), `Tidy`, `HeadingTags`.

`Places` tells where a problem stands.

## The packages

- `cite`: footnotes.
- `files`: pictures, galleries and image maps, by what the source knows of the files (`record.FileFacts`).
- `styles`: the style sheets of templates. `StyleSheetFilter` lets through what MediaWiki's css-sanitizer does, by the table `grammar.tsv`; `StyleSheets` keeps those read.
- `maps`: `<mapframe>` and `<maplink>` as Kartographer has them, a picture and a link; nothing is asked of the map server.
- `Timelines` shows the picture that the wiki has drawn, as Wikimedia's wikis do and not 1.47.

## Tests

`PassSpec` compares each step alone with MediaWiki's saved answers, `SavedHtmlSpec` whole pages, `PageViewSpec` what a skin adds, and `ParserTestsSpec` runs MediaWiki's own tests of its parser. `HtmlCheck` looks for what no page's HTML may hold, in hostile and random ones.
