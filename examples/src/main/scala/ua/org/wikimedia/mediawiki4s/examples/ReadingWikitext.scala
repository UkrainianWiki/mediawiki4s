package ua.org.wikimedia.mediawiki4s.examples

/** The snippets of `wikitext/core/README.md`. Compiled, never run. */
object ReadingWikitext:

  def read(): Unit =
    import ua.org.wikimedia.mediawiki4s.Wiki
    import ua.org.wikimedia.mediawiki4s.wikitext.{WikiSyntax, Wikitext}

    val syntax = WikiSyntax.wikimedia(Wiki("commons.wikimedia.org").site.titleCodec)
    val text = "{{Information|description=An example|author=[[User:ExampleUser|Example]]}}"
    val page = Wikitext.parse(text, syntax)
    val authors = page.templates("information").flatMap(_.value("author"))
    println(authors) // Vector([[User:ExampleUser|Example]])

    val list = Wikitext.parse("{{Row|name=A|photo=|note=none}} {{Row|photo=B.jpg}}", syntax)
    val edits = list.templates("Row").filter(_.value("photo").contains("")).flatMap { row =>
      Vector(row.set("photo", "Example.jpg"), row.remove("note"))
    }
    println(list.edited(edits)) // {{Row|name=A|photo=Example.jpg}} {{Row|photo=B.jpg}}

    val article = Wikitext.parse(
      "[[Example|An example]] [[File:Example.jpg|thumb|From [[A]]]] [[Category:Example files|key]]",
      syntax
    )
    val links = article.links // read anew each time, so keep them
    println(links.map(link => article.text(link.target.span)))
    // Vector(Example, File:Example.jpg, A, Category:Example files)
    println(article.categories.map(category => category.name -> category.sortKey))
    // Vector((Example files,Some(key)))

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
