# How the parser reads and edits: decisions and known gaps

MediaWiki 1.47 decides how a text reads. This list has the places where that left a choice, where the parser reads otherwise, and what `set` and
`remove` do. The reasons at length are in [the design](../../docs/superpowers/specs/2026-12-26-wikitext-parser-design.md), the measurements in
[the research note](../../docs/research/2026-12-26-wikitext-parsers.md#9-the-parser-of-stage-1), and the rules for pages that are broken already in
[the note on editing them](../../docs/research/2026-12-26-editing-broken-wikitext.md). A new decision or gap goes here.

## Reading

### Templates and functions

- **Functions with and without `#`:** `{{#if:x}}` is a function and `{{if:x}}` a template. No wiki tells which functions take no `#`, so those are a list
  kept by hand in `MarkupWords` of `model`, asked of ten Wikimedia wikis, with the one of MediaWiki itself that they switch off; any other function gets the `#`, as in MediaWiki. A function that an extension
  outside Wikimedia's wikis registers without it is read as a template.
- **A name with `#` first** is always a function's. The wiki shows `{{#nosuch:x}}` as text, but `WikiSyntax.wikimedia` does not know the words of a wiki's own
  language, so it could not tell `{{#якщо:x}}` from that.
- **`subst:`, `safesubst:`, `msg:`, `msgnw:`, `raw:`** are read by the wiki's own words. `WikiSyntax.wikimedia` knows the English ones only.
- **Capital letters and length:** on a wiki whose template namespace alone keeps the case of the first letter, a name of nearly 255 bytes whose capital
  takes more bytes is read as no page's, unless `Template:` stands before it.

### Tags

- **Tags that hold wikitext** are a list kept by hand, since no wiki tells them: `ref`, `references`, `poem`, `indicator`, `section` and its German name
  `abschnitt`. What any other tag holds, `<gallery>` included, is text.
- **`WikiSyntax.wikimedia`** has the tags of ten wikis together, so a tag that one wiki lacks is read as a tag there too. `WikiSyntax.of` with the wiki's
  own words is exact.
- **`<ref=`** opens no tag, as in MediaWiki, so it may stand in a value.

### Pages as they are transcluded

- `Wikitext.parseTranscluded` is for reading. A change is made on the page as it is viewed, whose edits heed the pages that transclude it anyway.
- **A function only where it is transcluded:** `{{<includeonly>#</includeonly>if:x|b}}`, or `lc:` in the marks, is a template's call on the page as it is
  viewed, so `set` changes its value, which the function then gets. A function in the page itself is refused.
- **`<onlyinclude>`** counts only in exactly this form and with a `</onlyinclude>` somewhere, as in MediaWiki. `<onlyinclude >` and `<ONLYINCLUDE>` are text
  there, though a page that is viewed drops them as tags.

### Links and categories

- **Which `[[` is a link:** the text is cut at every `[[`. A piece is a link when a target that a title may have is followed by `]]`, or by `|`, at least
  one character and then `]]`. So `[[a|]]` is none, and of links in links only the innermost is one.
- **Files:** a caption may hold links. The pieces after the file's are taken while each has exactly one `]]`; one with two ends the file, and one with
  none makes the file text.
- **Targets:** one that no page can have makes no link. One with a template or a parameter in it is a link whose name is not known; one with an
  extension tag is none.
- **Behaviour switches** stay as text, while MediaWiki takes them out before it looks for links: `[[a|__NOTOC__]]` is a link here, and `[[__NOTOC__b]]`
  is not one to `b`.
- **Headings:** no link reaches into or out of a heading's line (`[[a|\n== h]] ==`), though MediaWiki links through it.
- **`link=` of a file** is a part of the file and no link of its own, though MediaWiki records its page as linked.
- **`[[Category:A|]]`** is no link in MediaWiki, so it gives no category.
- **A sort key** is given as written, its calls and markup too.
- **Redirects:** `categories` gives the target of `#REDIRECT [[Category:Example files]]`, though MediaWiki does not put the page there.
  `Wikitext.redirect` tells whether a page is one.

### Headings

- The headings with a number are the preprocessor's, which are the page's sections.
- **A line that begins with a comment or a mark of transclusion** (`<!-- a -->== b ==`, `<noinclude>== b ==</noinclude>`) is a heading without a number
  (`ShownHeadings`): MediaWiki looks for headings once more when these are taken out, and shows one that is no section. In a `<ref>` it shows none.
  None of the 107,302 headings in 15,145 pages of the Ukrainian Wikipedia (2026-12-01) is written so.

Known gap: where only the end of a line has such a mark (`== a ==</noinclude>`), or a link that is never closed keeps the preprocessor from seeing one, no heading is given.

### Tables (`Document.tables`)

The marks of a table are cut as `Parser::handleTables` does, line by line, and the tags of both kinds are then put in order as MediaWiki's last step does (Remex, by the rules of HTML 5),
[checked against MediaWiki](../../docs/research/2026-12-30-wikitext-tables.md).

- **One piece:** no `|`, `!!` or end of a line counts in a call, a parameter, a comment, an extension's tag, or a tag of HTML that MediaWiki allows (it has
  written the attributes in codes by then). In a link they do: `[[a||b]]` is cut. `{{!}}` is the `|` that it gives.
- **A row without a cell** is none, a table that is not closed ends with the page, and a text after `|}` belongs to the cell around the table.
- **Marks know only marks.** `|-` ends a row, a cell or a caption that a mark has begun. After a `<td>` without a mark it ends nothing, and a `<td>` after it goes on
  in the same row; a `|` after it begins a new one. Such a line is in the cell's `text` but not in its `words`, since MediaWiki takes it out. A `|}` or a `</table>` ends a table of either kind, and the marks of a `{|` that a `</table>` has ended are text.
- **Tags end what they end in HTML 5:** `<tr>`, `<td>`, `<th>` and `<caption>` need no end, a `<td>` needs no `<tr>`, `</td>` does not end a `<th>`, and a tag in no table is text. `<tbody>`,
  `<thead>`, `<tfoot>` and `<col>` are text, as MediaWiki does not allow them, and `<td/>` begins a cell.
- **A table that begins in no cell** of the one around it, nor in its caption, ends that one: it stands beside it in `tables`, and not in it.
- **What is in no cell is in `loose`:** a text before a row's first cell, a second caption (a cell that begins with `+` makes one by mistake,
  `|+100`), a call where a row is expected. MediaWiki moves such a text before the table.
- **What may give rows is in `loose` too,** though it is in a cell's text: each line of a `{|` that begins with a call, whatever stands behind it. In a table in HTML only a call outside its
  cells is there, since a call in a cell seldom gives a tag of it.
- **Merged cells** are laid out as a browser does it. Where two would cover one place, the lower one is given there for as long as it goes on, then the upper one again.
  A row ends at the first column without a cell.
- **The grid is not whole**, with the reason in `lack`, when a cell from above goes on behind the end of a row (`Gap`: the rows are laid out, that cell is not in
  the short one), when the merged cells would fill more than 100,000 places (`TooLarge`), and when the columns are not known (`Unknown`):
  a call stands among a cell's attributes. In the value of another attribute (`class={{a}}`) a call is taken to do no harm.
- **`column` and `records`** give nothing rather than guess: not for a heading that is there twice or stands over several columns, not with two rows of headings,
  and not for a grid that is not whole. A line with a call does not make them `None`, as most such calls give a text and no rows: `loose` must be looked at.
- **`TableCell.text` is made anew each time:** the text of a cell holds those of all tables in it, so many levels of them would keep the page as many times.
- **`section`** is the last heading before the table, also one that stands in a cell of the table around it.
- **Tables in tags that hold wikitext** (`<ref>`) are given too, in the order of the text.
- **`words`** leaves out nested tables of both kinds. A call and a parameter stay as they are written.

Known gaps:

- A table in an argument of a call is found in the expanded text only.
- A call inside a line of a cell may give more cells, and nothing tells of it.
- `words` takes the `;` from `; a : b` but leaves the ` : `, takes quotes away by their runs without pairing them as MediaWiki does, and leaves
  `{{{⏎!}}` as it is written.
- MediaWiki gives a `{| … |}` in which no mark begins a cell an empty one, also when it has rows in HTML; here it has only those that are written.
- A `|-` after a `<td>` without a mark gives its attributes to no row: the row of the next `|` has none, though MediaWiki writes them there. Its line is in the cell before.
- A comment in the name of a tag (`<ta<!-- -->ble>`) hides a table from a page that has no other.
- A link over two cells in HTML (`[[a|b</td><td>c]]`) is cut, as one over `||` is; MediaWiki makes the link of both halves.
- A call in a value without quotes may give a blank and another attribute: `style={{a}}` with `red colspan=2` covers two columns, and nothing tells of it. In quotes it cannot.
- `words` keeps behaviour switches and the links to other languages, and has nothing of the lists that `{{#tag:references}}` makes.

### Lists (`Document.lists`)

The marks of lines are made into tags as `BlockLevelPass` does, and lists are then made of these and of the tags of HTML as MediaWiki's last step does (Remex, by the rules of HTML 5),
[checked against MediaWiki](../../docs/research/2026-12-31-wikitext-lists.md). `Document.lists` has those that stand in no item of another one; those under an item are in it.

- **One piece:** a line does not end in a call, a comment, a link or an extension's tag, and no `:` of these ends a term, nor one in a tag of HTML, in an element that is still
  open, in bold text or in an address. MediaWiki has other text there by then.
- **A mark too many** (`** a` alone) makes a list in an item without text.
- **A category** is not there, with the blanks and ends of lines before it, so it ends no list, and a mark behind it at the beginning of a line counts. `*[[Category:B]]* a` is an item of the
  second level. `<section>`, `<abschnitt>` and `<indicator>` show nothing where they stand, so marks behind them count too, but the end of the line before them stays.
- **An item ends with the last character that the page shows**, so before the blanks and the categories behind it. When a text follows a category on its line (`* a`, then `[[Category:B]] c`),
  MediaWiki puts it into the item: the item goes on to it, and the category is in the middle of `text`.
- **A line that begins with a call** ends the list. The call may give more items, and nothing tells of it: read the lists of the expanded text of a page with such calls.
- **`<gallery>`, `<poem>`, `<references />` and a `<pre>` over several lines** end a list behind their item, since their HTML has lines without marks. A `<poem compact>` with one line does
  not.
- **In a `<poem>`** a line that begins with `:` and has something behind its colons is no item: the extension moves it to the right itself. Marks `*`, `#` and `;` make lists there. `ListReader`
  has this rule for itself: a renderer rewrites the text of the poem, so it cannot use one that reads places.
- **Lists in cells and in tags that hold wikitext** are given in the order of the text. The first line of a `<ref>` begins no list, since MediaWiki puts its text into a line.
- **`ListItem.span`** begins at the item's own mark, the last one of its line, and has the lists under it. `content` has neither, but for a list with more of the item's text behind it, which needs tags of HTML.
- **Tags end what they end in HTML 5:** `<li>`, `<dt>` and `<dd>` need no end, and one of them ends the one before it in its list, also out of a `<div>`. A cell of a table keeps in all that began in it, and the lists that
  began in a `<div>`, `<blockquote>`, `<center>` or heading in HTML end with it. An end of another kind does nothing, `<li/>` is an empty item, and `<ul/>` begins a list.
- **Marks and tags end each other's lists,** since the page has one kind of tag in the end. After `* a</ul>` or a `</div>` whose `<div>` stands before the list the next `* b` stands in no list, and is not given.
- **An item in no list** is a text of the item around it, if any: a `<li>` alone, one in a cell of a table in a list, a `<dd>` in a `<li>`.
- **A list right in another one,** in none of its items, is given by itself in `Document.lists`, also where the outer one stands in an item, so spans may overlap (the other place is among the gaps below). The outer one is given too, if need be without items: what is
  in a list and in no item of it is not given otherwise.
- **A list in a cell of a table in an item** is under that item. The item's `words` leave out such tables, as those of a cell do; the words of a cell have the texts of its lists.

Known gaps:

- `:{|` makes no list; the table is among the tables. MediaWiki puts it into a definition, and what stands under it goes there too.
- A list in an argument of a call is found in the expanded text only, and the default of a parameter is not looked for.
- The lines in a `<pre>` that stands in an item are not looked at. MediaWiki makes items of those with a mark.
- A behaviour switch (`__NOTOC__* a`) and a link to another language hide a mark behind them, and such a link alone on a line ends a list, since the wiki's words do not tell them from text.
- An empty `<references />` ends a list too.
- A tag of a list in the heading of a section that does not end there (`== <ul><li>a ==`) goes on behind it, and in MediaWiki it ends with the heading.
- An `<li>` in the caption of a file ends the item around the file, and in MediaWiki it stays in the caption. A list in the caption of a file without a frame is given, though the page shows none of it.
- A heading in HTML ends the one right around it. With another tag between them (`<h1><b><h2>`) MediaWiki leaves the outer one open, and here it ends too.
- Text behind the last item of a list in HTML without its end tag (`<ul><li>a</ol>b`) is in the `words` of the item around that list, though it stands in the list and in no item.
- What a table has outside of its cells stays where it is written. MediaWiki moves it before the table, so a list there comes before those in the cells.
- `words` leaves out a mark at the beginning of a line inside a link or behind a category.
- An address right behind a link is none for MediaWiki, which takes its letters into the link: the `:` of `; [[a]]http://example.org` ends the term there and not here.
- In `;; a : b` the list of the second mark begins before the item of the `:` that holds it, so their spans overlap.

### Links to the web (`Document.webLinks`)

[The design](../../docs/superpowers/specs/2027-01-01-wikitext-inline-design.md); [checked against MediaWiki](../../docs/research/2027-01-01-wikitext-web-links.md).

- **Beside the tree:** a link to the web is text among the nodes, as tables and lists are, so no reading or edit of calls changed with it.
- **MediaWiki's order of reading** decides: tables and headings come before links to the web, so an address ends at the border of a cell (`| https://example.org/a||b`) and before the `==` of a heading; links to pages come before them too, so `[[a]]https://example.org` has no address, its letters go on with the link `[[a]]`. A file and a category take no letters.
- **In a file** the links in brackets are read before the text is parted at each `|`, and bare addresses after that: `[[File:a.jpg|[https://example.org/a|b c]]]` has one link, to `https://example.org/a%7Cb`.
  All texts of a file are read, though the page shows only the last one that is no option.
- **In the label of a link to a page,** and in `link=` and `alt=`, the text makes no link. Footnotes and other tags in them are read, since their links stand elsewhere: `[[a|b<ref>https://example.org</ref>]]`.
- **The label is told whole.** MediaWiki ends it before a link to a page (`[https://example.org a [[b]] c]`) and before a footnote, since HTML has no link in a link.
- **An address with a call** in it goes over the call, and so does a bare one with a call right behind it: what the call gives is not known. `target` shows the call as it is written.
- **In calls** each value is read, and for a function what stands behind its `:` and each argument with its name and `=`, since the function shows them so. What the page does not show is given too, such as an address in the condition of an `{{#if:}}`. The name of a template's argument is not, nor are the defaults of a parameter after its first.

Known gaps:

- An address in a tag that holds no wikitext here, such as a caption of `<gallery>`, is not found.
- An address that only a call begins (`{{{scheme}}}://example.org`) is not found.
- One right behind a link to another language (`[[de:A]]https://example.org`) or behind a switch (`__TOC__https://example.org`) is not found. Nor is one behind a link to a page on a wiki whose language adds no letters to links, as Chinese: `WikiSyntax` does not know that.
- A category goes from the page before links are read, so `https://example.org/a[[Category:B]]c` has the address `https://example.org/ac` there and `https://example.org/a` here.
- A heading with braces or brackets that never close does not end an address in it: `== [[a https://example.org/b=`.

### Tags of HTML (`Document.tags`)

[The design](../../docs/superpowers/specs/2027-01-01-wikitext-inline-design.md); [checked against MediaWiki](../../docs/research/2027-01-01-wikitext-html-tags.md).

- **Each tag by itself, and not a tree of elements:** pages close tags in another order than they open them, and a tree would have to mend that, so its parts would stand nowhere in the source. Among the nodes a tag is text, so no reading or edit of calls changed with it.
- **What is written is given,** also what MediaWiki leaves out of the HTML: a `<td>` outside a table, a second `</b>`, an `onclick`.
- **The end of a tag** is the next one of its name that belongs to no later tag, as an editor marks it, and not where the element ends in the HTML: of `<b>a<i>b</b>c</i>` MediaWiki ends the `<i>` at the `</b>` and begins it again. A tag that may leave its end out (`<li>`, `<dt>`, `<dd>`, `<td>`, `<th>`, `<tr>`, `<p>` and the like) has none behind the end of what is around it.
- **Across a link, and not across a call:** tags are read before links, as MediaWiki does, so `<b>[[a|b</b>c]]` has its end. A call gives a text of its own, and what it does with a tag in a value only the call knows.
- **In the same cell:** MediaWiki ends all that is open at the border of a cell, so a tag in one cell has no end in the next.
- **Attributes** are read by the same code as the renderer's (`TagAttributes`), before it takes out what is not allowed. What `<nowiki>` holds counts as if it stood in the tag, so a quote in it ends a value, and a `>` in it does not. The tag of another extension in a value is there as it is written.

Known gaps:

- `<meta>` and `<link>`, which MediaWiki allows with some attributes (`itemprop`), are not given.
- A tag in the name of a template or of its argument is not found, nor one in a tag that holds no wikitext here, such as a caption of `<gallery>`.

### Bold and italic (`Document.emphasis`)

[The design](../../docs/superpowers/specs/2027-01-01-wikitext-inline-design.md); [checked against MediaWiki](../../docs/research/2027-01-01-wikitext-emphasis.md).

- **Which apostrophes count** is decided once (`Quotes.marksOf`), for these texts, for the links to the web (`Document.marks`) and for the renderer's HTML: in a line with an uneven number of both `''` and `'''` one `'''` is an apostrophe and a `''`, chosen as MediaWiki chooses it.
- **A text goes to its own mark, also over others:** `'''a ''b''' c''` are two that cross. HTML has no such thing, so MediaWiki ends the italic one at the `'''` and begins it again; each character looks the same.
- **`'''''a'''''` is one text** that is both bold and italic. Where the five end at two places they are two texts, and the one that ends last is the outer one.
- **A mark without an end** is given, to the end of its line. Many are empty, as the second of `''a⏎b''`. The HTML ends it earlier where the repair of the page does, at a `</td>` or `</span>`.
- **A line is what MediaWiki has as one** when it looks for the marks: a cell written with a mark (`|`, `!`), a heading, a footnote, a value of a call and the label of a link are read by themselves. The `<td>` and `<tr>` of a line are not, in a table that begins with `{|` too. In a label and in a file an end of a line is a blank.
- **Of a file** all texts are read as one line, before the links in them, so a text may end in the label of a link there (`[[File:a.jpg|thumb|a [[b|''c]] d'' e]]`). What stands in `alt=` and `link=` alone is not given, since the page shows it without marks.
- **The words** of cells, items and labels take the marks away by their runs as before, and do not ask for these texts.

Known gaps:

- A category goes from the page before the marks are read, so the apostrophes on both sides of it are one mark there and two here: `''[[Category:A]]''`.
- Four apostrophes in an uneven line, or seven and more, may leave two as text in a label or a file. MediaWiki reads these again with the line around.
- A behaviour switch (`__NOTOC__`) goes from the page before the marks are read too, and the wiki's words do not tell it from text: in `'__NOTOC__''b'''` there are two marks here and one there.
- A heading with a `[[` or `{{` that never closes does not end a text in it: of `== ''a [[b ==` the `==` is in the `content`.
- MediaWiki loses what stands behind a `'''''` without an end when it is nothing but `0`, and it is given here.
- A mark in a tag that holds no wikitext here, such as a caption of `<gallery>`, is not found.

### Parameters and rows as values (`Fields`)

[The design](../../docs/superpowers/specs/2026-12-30-wikitext-named-fields-design.md).

- **Absent, empty and only blanks are one:** `None` for an `Option`, else an error. Never a default in silence, so the default values of a class are not looked at; `over` has a value to
  begin with. Blanks are those that MediaWiki cuts, so a no-break space in a parameter is a text; in a cell it is none, as for `words`.
- **`over` reads the fields that `FieldNames` has, and no others.** Otherwise a list's `page` parameter would take the place of the field `page`, which the program knows. An empty parameter keeps
  the value that was there, also one that is not empty; an error is only for a text that cannot be read.
- **`others` leaves out empty parameters**, as they are absent everywhere else here. It knows the names in `FieldNames` only, not the fields that are read by their own names.
- **A number** is digits with a sign and a point between digits. `1 200`, `12,5`, `about 5`, `.5`, `1e9` and digits of other scripts are errors, and so are more than 1,000 characters. Of the
  9,206 rows of the Ukrainian lists of natural monuments 61 % write the area with a comma: a reader of the caller's own reads those. Blanks around a number do not count, since
  a parameter without a name keeps them (`{{t| 5 }}`); a `String` has them, as `value` does.
- **A number in a cell** must stand in one piece in the source, with markup around the whole of it only. `words` joins what is on both sides of a tag, so `10<sup>6</sup>`, `<s>12</s>15`,
  `[[A|5]]6` and a hidden sort key before a number would give a number that the page does not say. A number struck out as a whole (`<s>12</s>`) is one.
- **A cell over several columns** is an error for each field that it reaches, also when it reaches only one: about 1 % of the rows of real tables are a heading over the whole row. `others` has its
  words under each of its columns. One over several rows is the value of each.
- **An absent name** has a reason of its own, `no such parameter` or `no such column`, unless the reader gives one. A row that ends early has the column. An `Option` and `over` tell nothing, for most
  parameters are left out rightly somewhere: `FieldNames.unseen` tells what no row has.
- **`over` without any name** is refused: it would read nothing, while the same names mean every field for `as` and `to`.
- **The mark of a number** is the caller's to tell (`FieldReader.decimal`), and it never parts thousands. There is no reader for `Double`: it would round, and take `NaN`.
- **A cell without words that is not empty** (only a picture, a footnote, a table inside, a `<br>`) is an error, also for an `Option`, since `None` would hide it. Its error and `others` have its source.
- **`FieldNames` that do not fit the type** are refused when they are used and not when they are made, so the settings of one wiki do not stop a program that reads another. Two fields may read one
  parameter.
- **`Table.records` gives `TableRecord`s**, maps with the methods of `Fields`. Extension methods on `Map[String, TableCell]` could not have been called `to`: `Map` has a `to` of its own, and the
  compiler does not look further.

Known gaps:

- A name in `FieldNames` that no page has makes no error for an `Option` or with `over`: only `unseen` tells it, when it is asked, and it knows nothing of fields read by their own names.
- A cell behind the last heading is in neither the fields nor `others`, and a picture or a nested table beside words is not told.
- Classes in classes are not read, and nothing is written back: an edit for each field that differs may come later.
- A named tuple or a class is read from Scala only; [the Java module](../java/README.md#parameters-and-rows-as-records) reads records, by the same `FieldPlan`.

### What a text uses (`Document.markupUsed`)

Looked up in MediaWiki 1.47 (`scripts/wikitext-truth.sh names`).

- **On a page that is shown:** a call with `subst:` stays as written there, so it uses nothing. `safesubst:` is passed over, and so is a parameter whose first default is blank
  (`{{{subst|}}}`) or, before a call's word, `safesubst:` (`{{{|safesubst:}}}`), whatever the parameter is called. `TemplateCall.title` and `isFunction` do not read a name that begins so.
- **All branches count.** Nothing is expanded, so a call in the branch of an `{{#if:}}` that is not taken is told too. A default of a parameter after its first is never looked at, so nothing in
  it counts.
- **Not found:** a name that a call or a parameter makes (`{{ {{{1}}}: }}`, `{{#tag:{{{1}}}}}`, a default with another parameter in it, `{{{a|{{{b|}}}}}}`), what stands in a tag that holds no
  wikitext here (`<gallery>`), and a switch with a comment in it.
- **Switches** are given by their names, since a wiki lists its switches (`siprop=doubleunderscores`) apart from its words. One is found in a text that may be shown, so not in the
  name of a template or of a parameter, nor in the name of a template's argument. In the value of a template's argument it counts, whether the template shows that value or not. Of two with
  the same underscores the one counts that MediaWiki takes first: `__TOC__`, then those in any case, then those whose case matters. Switches that are not asked for are text there.

Known gaps:

- Switches in the name of a call that MediaWiki leaves as text are missed: `{{subst:A__NOTOC__}}`, `{{#nosuch:__NOTOC__}}`.
- A switch in the attribute of an HTML tag, `<span title="__NOTOC__">`, counts, though MediaWiki does not take it.
- `{{{{{|safesubst:}}}safesubst:lc:A}}`, a template for MediaWiki, is told as `lc`.
- `{{#tag:ref<nowiki/>|x}}` is told as `tag` alone, without the tag that it makes.

### Not read yet

Until stage 2:

- A link to the web in a file's caption is not read first (`[[File:a.jpg|[//example.org b]] ]]`), so its `]` may end the file.
- `<meta itemprop="a" content="b">` and `<link itemprop="a" href="b">` in a link's target are text; MediaWiki keeps them as tags and makes no link.
- A link in an HTML tag (`<span title="[[a]]">`) is given, though the page has none.
- A comment after a tag that does not close (`<ref <!-- … -->`) stays text.

`Document.links` heeds no table: a link on a table's own line (`|- [[a]]`) is given, and so is one over two cells (`| [[a||b]]`), which stands in neither
cell.

### No reading without a tree

A second way of reading, which gives values without building a tree, was not worth it: collecting the garbage took under 4 % of the time. A tree takes about five times
the memory of its text, so a tool that reads many pages keeps the values and not the trees.

## Editing

- **Nothing else changes:** after an edit every other parameter and call reads as before, also where another page transcludes this one. Where that cannot
  be promised the edit is refused, so a few odd values are refused that would have been right.
- **Blanks:** a named value with blanks at its ends is refused, since it would be read back without them. The caller trims.
- **Functions** and names that no page can have cannot be edited.
- **Layout:** a new parameter is laid out as the last named one of its call. An empty value without a blank gets none: `| photo =` becomes
  `| photo =E.jpg`.
- **Several edits at once:** two of one parameter are refused, and so are one inside a value that another replaces and two of unnamed parameters where one
  has to write the other's number. Setting and removing one parameter is refused where the call has it; where it lacks it, the parameter is added.
  Several new parameters come in the order of the edits.
- **Edits inside a parameter's name** may make it equal to another name. Then the later one counts, as in MediaWiki; this is not refused.
- **Refusals** are an `IllegalArgumentException`, never a value, and some messages do not name the parameter.

### Cells of tables (`TableCell.set`)

[The design](../../docs/superpowers/specs/2027-01-01-editing-tables-design.md); [checked against MediaWiki](../../docs/research/2027-01-02-table-edits.md).

- **The finished page is read again:** tables, rows, cells, calls, links, tags of extensions and headings outside of the new texts have to be as
  before, else the edit is refused as `Page`. An edit of calls alone is not read again. The new text is first read in a small table of its own, and
  refused as `Value` when it is not the text of one cell there, whatever the page is.
- **`{{!}}` is read as the `|` that it gives:** refused in a plain cell, where MediaWiki ends the attributes at it and shows only what follows, and
  allowed where a `|` is. So a `|` is allowed in a cell in HTML, behind attributes that the cell has, and in a link.
- **Blanks** at the ends of a new text are allowed, unlike in a named value of a call: a list or a table in a cell has to begin a line. `text` is then
  read back without them. An empty cell gets the blanks that the one beside it has, and a text that begins with `-`, `+` or `}` a blank behind a `|`
  that begins a line. So does one that begins with a call, whatever it is: `{{#expr:2-7}}` gives `-5`, and `|-5` is a row. An emptied one with attributes keeps a blank before a `||` or `!!`: `| class=c|||b` would show `class=c`.
- **The end of a line in a value of a call** is refused as `Value` where a `||` or `!!` follows in the line of the cell: the template gives it, and the
  rest of the line is text. At the ends of a named value MediaWiki takes it away, so a call with a line for each named parameter is allowed. Refused
  though it would do no harm: one at the ends of a value of a function (`{{#if:a|⏎b⏎}}`), which takes it away too, and one in a value that the template
  does not show. An old text with such a call is refused as well, since the cells behind it become cells only when it goes.
- **A line of the old text that begins with a call** may stand for rows or cells, and only the wiki knows. Such an edit is refused as `OtherCalls`,
  which says what can be done: `Swallowed.Drop`. So is a cell with a `<ref>` that has other cells in it, since it lacks its end. In a `<td>` of a
  table that is all in HTML a call makes no rows by its line, and is not asked about.
- **In HTML cells of one line** MediaWiki reads bold, italic and `[https://… ]` over the line as a whole, and begins paragraphs and ends lists by it.
  An edit that would change those of other cells is refused. That holds for a `<td>` in a table that begins with `{|` too, and for a cell with a mark that has one
  behind it in its line, `| a <td>''b''</td>`. A `''` without its end in such a cell also ends an `<i>` that is open before it, as far up as
  that stands, and a `'''` a `<b>`: refused, coming and going, also where that tag is in another cell, which ends it by itself.
- **A call with the end of a line in a value** (`{{t|⏎b}}`; at the ends of a named value MediaWiki takes it away) parts the line of a cell in HTML, and
  MediaWiki pairs the `''` and `'''` of each part. It is refused, coming and going, where the line has such marks in other cells.
- **A list whose last line goes on behind its cell in HTML** is refused, coming and going, where MediaWiki then changes the page. It ends the list behind
  that line, so one with `:` or `;` ends the indent of a table that was left open before it (`:{|` with a `{|` in it, or with a `</table>` for its end).
  And it does not look for tags in the line of a list: it does not see that a `<td>` begins behind a `<caption>`, and makes no paragraphs there, nor
  that a `<blockquote>` begins or ends. With the end of a line behind the list all are allowed. Refused too is a text that brings or takes the end of
  the line in which such a list of a `<caption>` stands, though the next cell may have no paragraphs to lose: so in
  `<caption>⏎* a</caption><tr><td>b</td>`, whose first cell then takes no second line.
- **A table in HTML in the line of an item** (`* <table><td>a</td></table>`) takes no text that brings or takes the end of a line or a list:
  MediaWiki ends the item at the end of that line, its HTML does not, and the rest of the page goes into the item. Refused too where the new list
  has the mark of the outer one, which does no harm.
- **A table of marks without its `|}`** goes on for MediaWiki to the end of the page, so marks are looked for in the HTML tables behind it too.
- **An indented table (`:{|`)** is ended by the indent of the last `{|` before its `|}`. A table in its cell with another indent is refused, coming
  and going.
- **Refused though MediaWiki would change one cell only:** a text with a bracket, comment or table that is not closed, one that would lose a part
  (`a | b` shows `b`), one with `<onlyinclude>` and its kin, and some edits next to an open `<blockquote>`.
- **Old text that is broken:** a table without its end, or a call whose name no page can have with a `|` or a line in it (`{{a<b>|c}}`, whose braces
  are text for MediaWiki, so that the cell ends at the `|`), is not taken away.
- **Known gaps:** cells that a tag without wikitext in it (`<math>`, `<nowiki>`) has taken are not seen, and go with the old text. Footnotes are
  numbered over the page, so the numbers in other cells change, and a `<ref>` or `<references/>` in a `<ref>` is an error that goes when the inner one is taken. A fourth
  heading brings the table of contents, which MediaWiki puts before the first one, in its line; that changes the page there. What a
  template gives by itself is not known: a call that begins or ends a table or a tag, or gives a `|` or the end of a line, is taken as text, in the page
  and in a new text. A call whose name no page
  can have is read as a call in the rest of the page too. In `| {{t|x|⏎}} || b` the second cell is set, though MediaWiki may have none there.
- **Not yet:** Java has no edits of tables.

### Rows of tables (`Table.addRow` and `TableRow.remove`)

[The design](../../docs/superpowers/specs/2027-01-01-editing-tables-design.md); [checked against MediaWiki](../../docs/research/2027-01-02-table-edits.md#rows). What is said of cells above holds here: the page is read again, and lines of HTML are looked at as a whole.

- **What goes with a row:** its `|-` or `<tr>`, its cells and the lines that it has for itself. Comments before its `|-` stay. The `|-` below a first row without
  one of its own stays too, unlike in the design: it has the attributes of the row below, and a row added below the one that goes still has its place.
- **The last row of a table without its end** is not removed, since MediaWiki gives it all that follows.
- **A `|-` that ends no row** is an empty line for MediaWiki, and two empty lines one behind another make a paragraph before the table. A row between
  such marks is not removed where they would then meet. So in a table that doubles each `|-`, no row between two others can be removed.
- **A table of marks without a `|-` or a cell with a mark** gets an empty row at its end, so the last of these is not removed from a table that has rows in HTML.
- **How a new row is written:** as the row above, or where that has one cell, as the nearest one with several: one line or a line for each cell, and the
  blanks. Each cell gets its line when a text before the last one has several. In HTML the new row has all its ends, whatever the others lack. It is
  refused below a row with cells in marks and in HTML.
- **Headers:** a column gets one where all rows with another cell have one. In a table of headings alone the new cells are no headers.
- **A table without a row** gets none, since nothing tells its columns. The only row of a table may be removed.
- **A call that may give rows:** between the rows of the table it has every `addRow` refused, and at the beginning of a line in the last cell of the row
  above that one place. `Swallowed.Drop` has no meaning here, and the reason is `Page`. In another cell of the row above it is not asked about, since
  the cells behind it stand in the page.
- **A mark without its end in a row in HTML** (`''`, `'''`), where an `<i>` or `<b>` is open before the table: MediaWiki may put its end behind the
  cell, where it ends the tag too. Such a row is neither removed nor added.
- **A link that one cell begins and another one ends** (`[[a|b</td>…<td>c]]`) is one for MediaWiki. No row is added in it, and none with one of its ends removed. Where
  the parser does not see such a link, since other marks are between the two, a list in a new row shows its `*` as text.
- **Refused though it may do no harm:** a row in HTML behind a table that leaves its indent open (`:{|` with a `{|` in it), and one in HTML with a text in
  no cell right behind it or right before one that goes, such as a `<tbody>`; any in a table in HTML that has two empty lines one behind another between its
  rows, which MediaWiki shows as a paragraph before the table, but not behind every line.
- **The attributes of a `|-`** wait for the next cell with a mark, whatever stands between the two, as in MediaWiki: a caption or a row in HTML. So `TableRow.attributes` may
  stand before the row. A `|-` in a cell in HTML without an end, `<td>a⏎|- class=x⏎| b`, would go with that cell, and the row is not removed.
- **A footnote whose only text would go** while others use its name (`<ref name="x" />`) makes `TableRow.remove` and `TableCell.set` refuse, as Cite would show an error there.
  All edits of a page are looked at together, so the text may be moved to another place with them. A name counts in its group, and for the list
  (`<references>`) that shows it; a text in the `<references>` is one too. So a row with a list is refused, coming or going, where the list would part
  a footnote from its text. Names of the digits 0 to 9 alone are errors already and are left out. The captions of `<gallery>` and `<imagemap>` are read too.
- **Together with other edits:** several rows added below one come in the order of the edits. A row added below one that another edit removes stands in
  its place. A row removed with a cell of it set, or removed twice, is an `Overlap`.
- **Known gaps:** footnotes get other numbers. A footnote whose name or text a template gives, one written as `{{#tag:ref}}`, and a list that a template
  gives (`{{reflist}}` twice on a page) are not seen, so an error may come after all. Nor is `<ref follow="x">`, which can be left without the text of `x`,
  and a text in a line of a `<gallery>` that names no file counts, though MediaWiki skips it. A footnote with its text in `<references>` is an error
  there once the last place that uses it goes: 0.1% of the removals on real pages, 0.24% in the German Wikipedia. That is not refused, since no edit of a table could
  mend it. In a broken table two texts in no cell, the first with a `<p>` or `<div>` without its end, may become one
  paragraph when the row between them goes. What a
  call in a cell gives is not known, a `rowspan` or a row in the middle of a line.

### Pages that are broken already

- **Rows in a value:** a tag that is not closed can make the next rows a part of a value. `set` and `remove` refuse to take away another call of the same
  template, unless they are given `Swallowed.Drop`. A template that rightly stands in itself needs that too.
- **What this does not see:** a call without a `title` (a template or a character by its name in the name, a page of another wiki), one whose name is
  followed by a comment with the closing tag in it (`{{Row <!-- </ref> -->`), and one after a `<!--` that never ends.
- **What is told:** `Document.faults` has the calls, links, tags of extensions and comments without their other end, the calls that a tag made a part of a
  value, and the parameters given twice, with their places. Edits do not ask for it: a broken page is edited or refused as before. How often each is there,
  and how often it is a false alarm, is in [the note on broken markup](../../docs/research/2027-01-01-broken-markup.md).
- **Told though it is meant so:** a single bracket in the label of a link (`[[Interval|[0,1)]]`), a `]]` whose `[[` is in `<nowiki>`, and `|=` twice in a
  call, which MediaWiki counts as a parameter without a name. Each is rare, and a rule for it would hide mistakes of the same form.
- **Calls that a tag took** are told with each call of a template that is called around the tag, at any depth, and with the calls behind the tag in the same
  call when the tag took its `}}` too. So whenever `set` or `remove` refuses since calls would go which the lost end of a tag has put there, `faults` has
  `SwallowedCalls`; `FaultsPropertySpec` holds this for made-up pages. A template that is rightly in itself is refused as well, and no fault. Two mistakes
  may hide each other: the calls behind a `<math>` or `<nowiki>` that took the end of a tag whose beginning is lost are not told, since a `}}` in a formula
  is mostly its own.
- **A tag in a tag of its name:** `<math>a <math>b</math>` is an `UnclosedTag`, as the first takes the end of the second. `<nowiki>` and `<pre>` may show such
  a tag, so theirs are told only when calls were taken, and so is a tag with no second one in it but a `}}` that ends a call outside of it.
- **A call whose name has the `]]` of an open link**, `[[a|{{b]]}}`, is text for MediaWiki, and the link is whole: its `{{` and `}}` are told.
- **Not told:** a single brace or bracket (`{{a|b}`, when a `}}` follows later, is a call without an end and no more); a `-->` in the middle of a line, which
  is an arrow more often than what is left of a comment; the brackets in a tag that took the end of another, until that is mended; tables, HTML tags
  and the marks of bold and italic; a `<noinclude>` or its kin without an end, since a page may do that. Calls that a tag swallowed are not told where
  `HiddenCalls` does not see them, as above.
- **A parameter given twice is told for any template:** also for one of another wiki (`{{w:a}}`) and for a subpage (`{{/a}}`), which have no `title` here.
- **Not told for a name that only the wiki knows:** a parameter given twice to `{{#invoke:}}`, which is a function here, to a call whose name has a call in
  it, and one whose own name has a call in it. MediaWiki counts them once the names are expanded.
- **Not told in captions of `<gallery>`:** they are wikitext for MediaWiki, but the content of the tag is none here, so a `[[` or `<ref>` without its end
  there is not seen.
- **Not told either:** a call that lost its `}}` and is closed by one too many further down. It is a call that holds the ones between, as a template may
  rightly stand in itself; who knows that it never does can look for calls of one title in its values.
- **Templates:** the source of a template is read as a page, so a template that begins a call or a link which another one ends has faults that are none.

## How this is checked

- **The suites of other parsers:** where they and MediaWiki disagree, MediaWiki is right. Each such case is an `exception` in
  `src/test/resources/suites/{suite}.tsv` with its reason and MediaWiki's answer: 33 of mwparserfromhell, 7 of Sweble.
- **Hostile texts:** `HostileInputSpec` reads long and deep texts, up to 100,000 openings that never close, and allows 10 s of CPU time for each, so that it never
  fails by chance on a busy computer. It finds quadratic time, not a parser that has become a few times slower: measure that by hand.
- **The metrics bot's authors:** three pages of `AuthorFieldSpec` are read otherwise than with Sweble's parser, each as MediaWiki reads it. A `[[` that is never
  closed keeps the `}}` after it from ending the template, so the page names no author; a page with 20,000 templates in one another is read, where Sweble's
  parser gave up; and `[[User:ExampleUser\t]]`, with a tab, is no link.
