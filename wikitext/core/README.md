# mediawiki4s-wikitext

[How to depend on it](../../README.md#install). For programs in Java and Kotlin there is [`mediawiki4s-wikitext-java`](../java/README.md).

## Reading wikitext

Which tags, functions, variables and switches the wikitext modules have is on [a page of its own](../../docs/parser-features.md).

`mediawiki4s-wikitext` finds the template calls, the links and the categories of a wikitext as MediaWiki reads them, inside other templates too. The text is read as its own page shows it, so a call inside `<includeonly>` is not found. Nor are calls through a redirect to a template: ask for each redirect's name too. A wiki is asked only for the names of its namespaces, once. `value` gives a parameter of a call as the template gets it, its text not expanded, and `values` gives all of them:

```scala
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.wikitext.{WikiSyntax, Wikitext}

val syntax = WikiSyntax.wikimedia(Wiki("commons.wikimedia.org").site.titleCodec)
val text = "{{Information|description=An example|author=[[User:ExampleUser|Example]]}}"
val page = Wikitext.parse(text, syntax)
val authors = page.templates("information").flatMap(_.value("author"))
println(authors) // Vector([[User:ExampleUser|Example]])
```

`set` and `remove` change a parameter of a call, and `edited` gives the text with the changes. Each part of a text is known by its place in the source, so the rest stays as it was, blanks and comments too; only parameters without a name may get their numbers written out. A change after which the text would read otherwise than asked, such as a value with a `|` outside links and calls, is refused with an `IllegalArgumentException`. So is a change made for another `Document`: for a page that is read again, find the calls and make the changes anew. In a page that was broken before, a parameter may have swallowed other rows, as after a `<ref name="x">` that lacks its slash. A change that would take away other calls of the same template is refused too, unless you ask for it with `Swallowed.Drop` as the last argument.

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

`tables` gives the tables that the page writes as `{| … |}`, cut where MediaWiki cuts them. `rows` has the cells as the page has them, and `grid` a merged cell in every place that it covers. `column` gives the cells under a heading, and `records` the rows by their headings; both are `None` where the page does not tell the columns apart (`grid.isWhole` and `grid.lack` tell why), and where the headings do not name them: one is there twice, stands over several columns or has a second row of headings below it. `column` leaves out the rows that lack its cell, so take two values of one row from `records`. A cell's `text` is its wikitext, and `words` what a reader sees of it:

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

A template may make rows, and only the wiki knows them: a call where a row is expected is in the table's `loose`, and so is each line that begins with a call. **Look at `loose` before you count the rows:** where it is not empty, `column` and `records` may lack some of them. For those rows, and for the tables that a template makes as a whole, expand the page with [`mediawiki4s-wikitext-expand`](../expand/README.md#expanding-templates) and read the tables of that text in the same way: `Wikitext.parse(expanded, syntax).tables`. Tables written as HTML are not read, nor are rows and cells written as `<tr>` and `<td>` in a `{| … |}`, which some infoboxes have: their tags are in `loose`, and `column` and `records` give nothing for such a table.

Templates are found, not expanded: that is for [`mediawiki4s-wikitext-expand`](../expand/README.md#expanding-templates). Lists, HTML tags, links to the web, bold and italic are still text. `WikiSyntax.wikimedia` has the English words of functions and variables; `WikiSyntax.of(wiki.site.titleCodec, wiki.site.markupWords)` takes the wiki's own. Where the parser reads otherwise than MediaWiki, and which edits it refuses, is in [its list of decisions](DECISIONS.md).
