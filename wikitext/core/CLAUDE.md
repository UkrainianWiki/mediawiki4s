# wikitext/core

`wikitextCore` (`mediawiki4s-wikitext`, package `wikitext`, on `model` alone): a parser of our own, which reads wikitext as MediaWiki 1.47 does and changes the values of calls ([the design](../../docs/superpowers/specs/2026-12-26-wikitext-parser-design.md); [decisions and gaps](DECISIONS.md)).

[`wikitext/java`](../java/CLAUDE.md) gives the same to programs in Java: its `FacesSpec` fails for a public member that is added here and not there.

## Reading

- `Wikitext.parse(source, syntax)` gives a `Document` for any text and never fails. It reads the page as it is viewed: an `<includeonly>` is one `Ignored` node, and a call in it is not found. `Wikitext.parseTranscluded` reads it as the pages that call it get it, for reading only.
- **It reads only as far as it is asked.** Calls, values and changes seldom need the links, and code here must not ask for `nodes`, `all` or `links` where the readings without links do: that reads the page a second time.
- `nodes` and `all` give `Node`s, each a `Span` of the source; no depth takes stack. An `Extension` has `children` only for the tags that hold wikitext, a list kept by hand.
- `templates` gives functions and variables too. `TemplateCall.title` is `None` where no page of this wiki is called or only the wiki can tell. Nothing is expanded.
- `tables` is a reading of its own beside the tree (`TableReader` on `SourceLines`), joined to the nodes by places (`TableCell.contains`). `lists` is one too: `ListLines` makes tags of the marks as `BlockLevelPass` does, with `TermColons` for the `:` of `; term : text`, and `ListReader` makes lists of these, the tags of HTML and the borders of `tables` by the rules of HTML 5. A rule for lists goes into the one of the two that has it in MediaWiki. `Quotes` and `DefinitionColon` are here because the renderer needs them as well.
- `TemplateCall` and `TableRecord` (a row of `Table.records`, still a `Map` of its cells) are `Fields`: `as`, `to` and `over` read them into a named tuple or a case class by `FieldReader`s and `FieldNames`, and tell all `FieldErrors`. Only the names and the readers are inlined (`FieldPlan`); the reading is an ordinary method.
- `WikiSyntax` is what a wiki decides: `of(titles, words)` with the wiki's own words is exact, `wikimedia(titles)` knows the English ones only.
- `webLinks` is a reading of its own too (`WebLinkReader` on `SourceLines`), and reads `nodes` and `tables`. `AddressRules` has where an address ends, for it, for the words of cells and items and for the renderer: a change there changes the HTML.
- `tags` is one too (`TagReader`), and reads `tables` for the borders of cells. What a tag is, and where it ends, is in `SourceLines`, for tables, lists and links to the web as well. `TagAttributes` reads attributes, here and for the renderer's `AttributeFilter` in `expand`: a change there changes the HTML. `HtmlTags.attributes` is a second reader, for how many cells one covers: it gives what is no name too, as a call among the attributes. `tags` and `webLinks` go over the rows of siblings that `SiblingRows` gives.
- `emphasis` is one too (`EmphasisReader`), and makes texts of the marks that `Quotes.marksOf` finds in each line. The renderer calls it too, so a change there changes the HTML. `webLinks` asks `Document.marks` what a `'''` or `''''` in the word of an address means, and only then, since that reads the marks of the whole page. `Borders` cuts the lines at cells and headings, for it and for `webLinks`.
- `faults` (`FaultFinder`, with a finder for each sort) reads `allWithoutLinks`' tree in one walk, never `links` (only a call with a `[` and another call in its name makes `calledBy` read them), and has to stay at about a tenth of the time of `links` when the calls were read before; alone, or after `links`, which reads another tree, it costs nearly 4 tenths. Nearly every page is sound. A new kind or a looser rule is tried with `wikitextTools`' `faults` and read by hand first: more than 1 false in 10 is not told.

## Editing

`TemplateCall.set` and `remove`, `TableCell.set`, `TableRow.remove` and `Table.addRow` alone make an `Edit`, and `Document.edited` puts edits in and changes nothing else. A mistake of the program, an edit of another document (of one parsed from the same text too: `Document.Mark`) or of a page read with `parseTranscluded`, is a plain `IllegalArgumentException`. The rest is refused with an `EditRefusedException`, which names no value and whose `EditRefusal` goes by what can be done about it:

- a change after which the page would read otherwise than promised (`Surroundings`; the scaladoc of `set` and `remove` lists the cases);
- edits that overlap;
- one that would take away other calls of the same template, which a tag that is not closed makes a part of the value (`Surroundings.holdsCallOf`, with `HiddenCalls` and `CallNames` for those that the parser does not read), unless it is given `Swallowed.Drop`. A call without a `title` has no such guard.

An edit of a cell is checked by reading, not by rules: `CellEdit` reads the new text in a small table, and `edited` the finished page, and `TableGuard` compares each with what was there. It compares what the parser sees; where MediaWiki's HTML depends on more (the lines of a table in HTML, the indent of the last `{|`), the guard asks for that by itself. A row is found and laid out by `TableRows` and `RowLayout`; a new one is made in a small table too, and its `RowShape` is looked for in the finished page. A new rule is tried against MediaWiki first: [the note](../../docs/research/2027-01-02-table-edits.md) tells how.

## Tests

`SavedTreesSpec` compares the trees with MediaWiki's, `TokenSuiteSpec` and `SwebleSuiteSpec` run the suites of two other parsers, `EditPropertySpec` and `TableEditPropertySpec` hold what an edit promises, `HostileInputSpec` the time for long and deep texts. A text that finds a bug goes into the table of `TreeReaderSpec`.
