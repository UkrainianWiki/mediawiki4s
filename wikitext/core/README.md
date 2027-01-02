# mediawiki4s-wikitext

[How to depend on it](../../README.md#install). For programs in Java and Kotlin there is [`mediawiki4s-wikitext-java`](../java/README.md).

## Reading wikitext

Which tags, functions, variables and switches the wikitext modules have is on [a page of its own](../../docs/parser-features.md).

`mediawiki4s-wikitext` finds the template calls, the links and the categories of a wikitext as MediaWiki reads them, inside other templates too. The text is read as its own page shows it, so a call inside `<includeonly>` is not found. Nor are calls through a redirect to a template: ask for each redirect's name too. A wiki is asked only for the names of its namespaces, once. `value` gives a parameter of a call as the template gets it, its text not expanded, and `values` gives all of them:

```scala
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.wikitext.{Span, WikiSyntax, Wikitext}

val syntax = WikiSyntax.wikimedia(Wiki("commons.wikimedia.org").site.titleCodec)
val text = "{{Information|description=An example|author=[[User:ExampleUser|Example]]}}"
val page = Wikitext.parse(text, syntax)
val authors = page.templates("information").flatMap(_.value("author"))
println(authors) // Vector([[User:ExampleUser|Example]])
```

`set` and `remove` change a parameter of a call, and `edited` gives the text with the changes. Each part of a text is known by its place in the source, so the rest stays as it was, blanks and comments too; only parameters without a name may get their numbers written out. A change after which the text would read otherwise than asked, such as a value with a `|` outside links and calls, is refused with an `EditRefusedException`, whose `reason` tells what can be done about it. A change made for another `Document` is a plain `IllegalArgumentException`: for a page that is read again, find the calls and make the changes anew. In a page that was broken before, a parameter may have swallowed other rows, as after a `<ref name="x">` that lacks its slash. A change that would take away other calls of the same template is refused too, unless you ask for it with `Swallowed.Drop` as the last argument.

```scala
val list = Wikitext.parse("{{Row|name=A|photo=|note=none}} {{Row|photo=B.jpg}}", syntax)
val edits = list.templates("Row").filter(_.value("photo").contains("")).flatMap { row =>
  Vector(row.set("photo", "Example.jpg"), row.remove("note"))
}
println(list.edited(edits)) // {{Row|name=A|photo=Example.jpg}} {{Row|photo=B.jpg}}
```

`links` gives the links, also those in a file's caption, and `categories` the categories that the text itself puts the page in, with their sort keys:

```scala
val article = Wikitext.parse(
  "[[Example|An example]] [[File:Example.jpg|thumb|From [[A]]]] [[Category:Example files|key]]",
  syntax
)
val links = article.links // read anew each time, so keep them
println(links.map(link => article.text(link.target.span)))
// Vector(Example, File:Example.jpg, A, Category:Example files)
println(article.categories.map(category => category.name -> category.sortKey))
// Vector((Example files,Some(key)))
```

`tables` gives the tables of the page, written as `{| … |}` or as `<table>` (`isHtml`), cut where MediaWiki cuts them; rows and cells may be written either way in both. `rows` has the cells as the page has them, and `grid` a merged cell in every place that it covers. `column` gives the cells under a heading, and `records` the rows by their headings; both are `None` where the page does not tell the columns apart (`grid.isWhole` and `grid.lack` tell why), and where the headings do not name them: one is there twice, stands over several columns or has a second row of headings below it. `column` leaves out the rows that lack its cell, so take two values of one row from `records`. A cell's `text` is its wikitext, and `words` what a reader sees of it:

```scala
val results = Wikitext.parse(
  """== Results ==
    |{| class="wikitable"
    |! Name !! Place !! Photos
    ||-
    || [[User:ExampleUser|Example]] || rowspan="2" | 1 || 12
    ||-
    || Another || 12
    ||}""".stripMargin,
  syntax
)
val table = results.tables.head
println(table.rows(2).cells.map(_.text)) // Vector(Another, 12)
println(table.column("Name").map(_.map(_.words))) // Some(Vector(Example, Another))
println(table.grid.rows(2).map(_.cell.words)) // Vector(Another, 1, 12)
println(table.records.map(_.map(_("Photos").words))) // Some(Vector(12, 12))
```

A template may make rows, and only the wiki knows them: a call where a row is expected is in the table's `loose`, and so is each line of a `{| … |}` that begins with a call. **Look at `loose` before you count the rows:** where it is not empty, `column` and `records` may lack some of them. For those rows, and for the tables that a template makes as a whole, expand the page with [`mediawiki4s-wikitext-expand`](../expand/README.md#expanding-templates) and read the tables of that text in the same way: `Wikitext.parse(expanded, syntax).tables`. Most tables in HTML are made by templates, infoboxes and navigation boxes among them, so the expanded text has far more of them than the page: `filterNot(_.isHtml)` leaves them out. A page's first table (`tables.head`) may be one of them.

`TableCell.set` makes an edit that gives a cell another text, and `Document.edited` puts it in, with edits of other cells and of calls:

```scala
val recounted =
  for
    record <- table.records.toVector.flatten
    if record("Name").words == "Another"
  yield record("Photos").set("13")
println(results.edited(recounted).linesIterator.toVector(6)) // | Another || 13
```

Nothing else of the page changes, the attributes of the cell and the blanks around its text included. A text that MediaWiki would not read as that of one cell, such as `a || b`, and one that would change something elsewhere in the page, is refused with an `EditRefusedException`; for a `|` in a text write `<nowiki>|</nowiki>`. What a template in the new text gives is not known here: one that gives a `|` or the end of a line by itself may still make more cells of it ([the decisions and gaps of cells](DECISIONS.md#cells-of-tables-tablecellset)). Nor is it told that the numbers of footnotes in other cells change, or that an old `<nowiki>` or `<math>` had taken cells, which go with it. A line of the cell that begins with a call may stand for rows or cells, as in `loose`, and would go with the old text: such a cell is refused too, unless `set` is given `Swallowed.Drop`. To hold all this `edited` reads the finished page once more when a cell or a row is among the edits.

`Table.addRow` adds a row, at the end or below one that you give, and `TableRow.remove` takes one away:

```scala
val longer =
  Wikitext.parse(results.edited(Vector(table.addRow(Vector("Third", "3", "5")))), syntax)
println(longer.tables.head.rows.last.cells.map(_.text)) // Vector(Third, 3, 5)
val shorter = longer.edited(longer.tables.head.rows.lastOption.map(_.remove))
println(shorter == results.source) // true
```

The new row is written as the one above it: with marks or tags, in one line or with a line for each cell. It needs a text for each column, `""` for an empty cell. What may hit other rows is refused with an `EditRefusedException`: a merged cell that reaches over the place or the row, and a call that may stand for rows, one between the rows or at the beginning of a line in the row above (`addRow`) or in the row itself (`remove`, which `Swallowed.Drop` allows). `remove` and `TableCell.set` also refuse to take the only text of a footnote that others use by its name, `<ref name="x" />`: put the text at another of them in the same `edited`, or take them away too. Templates give rows in many tables, so expect that refusal, and see [the decisions and gaps of rows](DECISIONS.md#rows-of-tables-tableaddrow-and-tablerowremove).

`lists` gives the lists that lines with `*`, `#`, `:` and `;` make, and those written as `<ul>`, `<ol>` and `<dl>` (`isHtml`), as MediaWiki makes them. An item has the `lists` under it, and its `words` leave them and the tables in it out. The categories at the end of a page belong to no item made by a mark, so an edit at `span.end` stands before them. `; term : text` makes two items, and the first `isTerm`:

```scala
val city = Wikitext.parse(
  """* [[Kyiv]]
    |** [[Podil]]
    |* [[Lviv]]
    |
    |; Area : 839 km²
    |; Founded : 482""".stripMargin,
  syntax
)
val cities = city.lists.head
println(cities.items.map(_.words)) // Vector(Kyiv, Lviv)
println(cities.items.head.lists.flatMap(_.items).map(_.text)) // Vector([[Podil]])
println(city.lists(1).items.map(item => item.isTerm -> item.words))
// Vector((true,Area), (false,839 km²), (true,Founded), (false,482))
```

A line without a mark ends a list, an empty one and a call alone on its line too. A template may make items, and unlike a table's `loose` nothing here tells of it: for a page with such calls read the lists of the expanded text. The expanded text has more lists in HTML too, those of navigation boxes among them, so **the first list of a page may be one of them**: `filterNot(_.isHtml)` leaves them out.

An item's `text` has a list in HTML in it only where more of the text follows: of `* a <ul><li>b</li></ul> c` it is all behind the mark, and `words` are `a c`. A list that stands right in another one, in none of its items (`<ul><ul><li>a</li></ul></ul>`), is given by itself in `lists`.

An end of a tag may end lists of marks as well: after `<div>`, a line `* a</div>` and a line `* b`, the `b` is an item in no list of the page's HTML, and `lists` do not have it.

`webLinks` gives the links to the web, `[https://example.org words]` and bare addresses, at any depth: also those in footnotes, wherever these stand, and in the values of calls. `target` is the address as MediaWiki links it, and `words` what a reader sees of the label:

```scala
val cited = Wikitext.parse(
  "Old.<ref>[https://example.org/a The ''report'']</ref> New.<ref>{{cite web|url=https://example.org/b}}</ref>",
  syntax
)
println(cited.webLinks.map(link => link.target -> link.words))
// Vector((https://example.org/a,Some(The report)), (https://example.org/b,None))
```

Whether an address in a call becomes a link only the call knows, and a call that stands in an address or right behind a bare one is a part of it, `https://example.org{{dead link}}`: for what the page links to as a whole read the links of the expanded text. An address in the name of an argument is not found: in `{{cite|https://example.org?a=b}}` the name is `https://example.org?a`, for MediaWiki too, and in such a page the template gets no address.

`tags` gives the tags of HTML that MediaWiki allows, each by itself and at any depth, with its name and `attributes`. `end` is the one that belongs to a tag, and what stands between the two is the span from one to the other:

```scala
val built = Wikitext.parse(
  "Built <span class=\"year\">1650</span>,<br>burnt <span class=\"year\">1711</span>.",
  syntax
)
val texts =
  for
    tag <- built.tags if tag.attributes.get("class").contains("year")
    end <- tag.end
  yield built.text(Span(tag.span.end, end.span.start))
println(texts) // Vector(1650, 1711)
```

Nothing is mended: a tag is there also where MediaWiki moves it or leaves it out, and an attribute also where MediaWiki drops it. The `end` is looked for in the same text, so not behind the `}}` of a call, and in the same cell of a table; `<br>` has none, and a `<li>` or `<td>` may leave it out. In the name of an argument no tag is found: in `{{note|<b class="a">b</b>}}` the name is `<b class`, for MediaWiki too, and only the `</b>` is a tag. `{{note|1=<b class="a">b</b>}}` has both. Tags of extensions, as `<ref>`, are nodes.

`emphasis` gives the bold and italic texts that `''`, `'''` and `'''''` make. `span` has the marks and `content` what stands between them. The first bold text of an article is most often the name of what it is about:

```scala
val mill = Wikitext.parse(
  "{{Card|name=Mill}}\nThe '''Old mill''' (''Vodianyi mlyn'') is a '''mill'''.",
  syntax
)
val names = mill.emphasis.filter(_.isBold).map(name => mill.text(name.content))
println(names.headOption) // Some(Old mill)
```

A text that is both is one, `'''''a'''''`, and the italic one in a bold one is not `isBold` itself. Each line is read by itself, and a mark without an end goes to the end of its line, often with an empty `content`. `<b>` and `<i>` are among the `tags`, and what a call gives is in the expanded text only.

`faults` tells what is broken in the calls, links, tags of extensions and comments of a page, each `Fault` with its kind and its place, in the order of the text:

```scala
val broken = Wikitext.parse(
  """{{Row|name=A|photo=|photo=A.jpg}}
    |{{Row|name=B|note=[[Old mill}}""".stripMargin,
  syntax
)
for fault <- broken.faults do
  println(s"${fault.kind} at ${fault.span.start}: ${broken.text(fault.span)}")
// DoubledParameter(photo,false) at 20: photo=A.jpg
// UnclosedCall at 34: {{
// UnclosedLink at 52: [[
```

Two signs may come from one mistake, as the last two do: the `[[` keeps the call open. A `DoubledParameter` whose `isSame` is true loses nothing. `SwallowedCalls` are calls that a tag without an end has made a part of a value: `set` and `remove` refuse to take them away. A `StrayEnd` says what it would end, such as `PairedMark.Link`. **A fault is a sign and not a repair:** a few are meant so, as the bracket of an interval in a label, and [the list of decisions](DECISIONS.md#pages-that-are-broken-already) has what is not told.

Templates are found, not expanded: that is for [`mediawiki4s-wikitext-expand`](../expand/README.md#expanding-templates). Among the nodes links to the web, tags of HTML and marks of bold and italic are text: only `webLinks`, `tags` and `emphasis` give them. `WikiSyntax.wikimedia` has the English words of functions and variables; `WikiSyntax.of(wiki.site.titleCodec, wiki.site.markupWords)` takes the wiki's own. Where the parser reads otherwise than MediaWiki, and which edits it refuses, is in [its list of decisions](DECISIONS.md).

## Parameters and rows as values of your own

`as` reads the parameters of a call into a named tuple, whose type tells the names and what each is. A name that the type lacks, such as `row.nmae`, does not compile:

```scala
import ua.org.wikimedia.mediawiki4s.title.TitleCodec
import ua.org.wikimedia.mediawiki4s.wikitext.{FieldNames, FieldReader, WikiSyntax, Wikitext}

val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))
val sites = Wikitext.parse(
  "{{Row|ID=101|name=Old mill|area=12,5|photo=}} {{Row|ID=new|area=3|note=lost}}",
  syntax
)
val rows = sites.templates("Row")
for row <- rows.head.as[(name: String, photo: Option[String])]
do println(s"${row.name}, ${row.photo}") // Old mill, None
```

`to` reads them into a case class. `FieldNames` has the wiki's names for the fields that are called otherwise there; a parameter without a name has its number. A class that refuses a value in its constructor, as with `require`, throws out of `to`. A parameter that is absent, empty or only blanks is `None` for an `Option`, and for any other type an error, also where the class has a default value. All the errors of a call are told at once. `String`, `Int`, `Long`, `BigDecimal` and an `Option` of these can be read; for a wiki that writes its numbers with another mark there is `FieldReader.decimal`, and for other types make a reader of your own, such as `FieldReader.text.emap(text => Year.parse(text).toRight("not a year"))`:

```scala
case class Site(id: Int, name: String, area: Option[BigDecimal])

// this wiki writes 12,5
given FieldReader[BigDecimal] = FieldReader.decimal(',')
val names = FieldNames("id" -> "ID")
println(rows.head.to[Site](names)) // Right(Site(101,Old mill,Some(12.5)))
rows(1).to[Site](names).left.foreach(errors => println(errors.message))
// ID: not a whole number: new
// name: no such parameter
```

A number is digits with a sign and a point: `1 200`, `12,5` and `about 5` are errors, for only you know what they mean on your pages. The mark that you give to `decimal` never parts thousands: with a comma `1,200` is 1.200.

`over` changes a value that you have. It reads only the fields that `FieldNames` has, so the others need no reader, and a field keeps its value where the page has none. `others` gives the parameters that `FieldNames` has no field for, so beside `to` also those that were read by a field's own name:

```scala
case class Listed(page: String, id: String, name: String, others: Map[String, String])

val settings = Map("id" -> "ID", "name" -> "name") // from a file
val listed = FieldNames.of(settings)
val before = Listed(page = "Example list", id = "1", name = "", others = Map.empty)
for site <- rows(1).over(before, listed)
do println(site.copy(others = rows(1).others(listed)))
// Listed(Example list,new,,VectorMap(area -> 3, note -> lost))
```

A name in `FieldNames` that is no field of the type is refused with an `IllegalArgumentException`. One that no page has, as a mistyped one, leaves its field empty in every row. So ask for these once over all the rows:

```scala
println(listed.unseen(rows)) // Set()
println(FieldNames("name" -> "Name").unseen(rows)) // Set(Name)
```

A row that `records` gives for a table has the same methods, with the `words` of its cells as the texts:

```scala
val towns = Wikitext.parse("{|\n! Town !! People\n|-\n| [[Example]] || 1200\n|}", syntax)
val people = towns.tables.head.records.map(_.map(_.as[(Town: String, People: Int)]))
println(people) // Some(Vector(Right((Example,1200))))
```

Some cells are an error for every type but `TableCell`, which gives you the cell with its links and its source:

- One that covers several columns, for each field that it reaches: tables have rows such as `| colspan="3" | Region A` as headings for the rows below. A cell that covers several rows is the value of each.
- One with a picture and no words. A picture or a nested table beside words is left out and not told.
- For a number, one with markup among the digits: `10<sup>6</sup>` is not 106, while `'''12'''` is 12.

A cell behind the last heading is in neither the fields nor the `others`: it is in `grid` alone.
