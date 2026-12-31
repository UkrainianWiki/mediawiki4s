# wikitext/html

`wikitextHtml` (`mediawiki4s-wikitext-html`, package `wikitext.html`, on `wikitextExpand` and `wikitextMath`): the HTML of a page as MediaWiki 1.47 gives it ([the plan](../../docs/superpowers/plans/2026-12-28-wikitext-html.md); [decisions and gaps](DECISIONS.md)).

`HtmlRenderer(site, rules, source).render(title, text, at)` gives a `Rendered`; `viewed(page, view)` adds what a skin does (`PageView`). `PageRules` is what the wiki decides of links, footnotes, files, styles, maps and the mode of formulas; without `MapRules` maps are not supported.

**Not supported, and shown as written:** calls that are left unexpanded, files of other kinds than drawings and photos, and the tags of extensions but `<ref>`, `<references>`, `<gallery>`, `<templatestyles>`, `<indicator>`, `<imagemap>`, `<timeline>`, `<poem>`, `<mapframe>`, `<maplink>`, `<math>`, `<chem>` and `<ce>`.

## The steps, in MediaWiki's order

All are private.

1. **While the page is expanded**, `PageTags` reads its tags (the port `TagsOfPage` of `wikitextExpand`): footnotes become wikitext (`Passage`), galleries, image maps, timelines, poems and maps things of their own (`Made`), styles HTML at once, formulas a mark of `Formulas`.
2. `PageRun` makes the page. It asks for all files at once (`PageFiles`), then each text goes through `FirstSteps` by itself, those that the tags made before the page's own, but for the lists of footnotes that the page does not write itself, which come after it: `TagFilter`, `TableMarkup`, `Rules`, `Switches`, `Headings`, `InternalLinks`, `Quotes`, `ExternalLinks`, `FreeLinks`, `HeadingAnchors`.
   The HTML of what the tags made is written in `FirstSteps.passages`.
3. On the whole: `SetAside` puts back what `<pre>` and the supported tags hold, so `Blocks` (lists and paragraphs) reads it; then `LinkHolders` (all links are asked about at once), `SetAside` again for `<nowiki>` and the tags that are not supported, `Tidy`, `HeadingTags`, and last `Formulas` puts the formulas in, which nothing may change.

`Places` tells where a problem stands.

**A new tag** needs a case in `PageTags.read`, its name among those read (`PageTags.Always`), a decision in `printOf` on when two calls show the same, and for a `Made` of its own cases in `FirstSteps.askForFiles` and `passages`; then the list above, the one in [README.md](README.md) and `DECISIONS.md`. A new file of cases goes into `HtmlCases` and `SavedHtmlSpec`.

## The packages

- `cite`: footnotes.
- `files`: pictures, galleries and image maps, by what the source knows of the files (`record.FileFacts`).
- `styles`: the style sheets of templates. `StyleSheetFilter` lets through what MediaWiki's css-sanitizer does, by the table `grammar.tsv`; `StyleSheets` keeps those read.
- `math`: `<math>`, `<chem>` and `<ce>` by `mediawiki4s-wikitext-math`.
- `maps`: `<mapframe>` and `<maplink>` as Kartographer has them, a picture and a link; nothing is asked of the map server.
- `text`: `Rendered.plainText(rules)`, the text of the article. `TextRules.Extract` gives it as TextExtracts does (`SavedExtractsSpec` compares with saved answers), `Reading` has no judge; `not-text.txt` has the boxes that are no text, counted on 13 wikis.
- `Poem` keeps the lines of a `<poem>`; its text is a `Passage` as any other.
- `Timelines` shows the picture that the wiki has drawn, as Wikimedia's wikis do and not 1.47.

## Tests

`PassSpec` compares each step alone with MediaWiki's saved answers, `SavedHtmlSpec` whole pages, `PageViewSpec` what a skin adds, and `ParserTestsSpec` runs MediaWiki's own tests of its parser. `HtmlCheck` looks for what no page's HTML may hold, in hostile and random ones.
