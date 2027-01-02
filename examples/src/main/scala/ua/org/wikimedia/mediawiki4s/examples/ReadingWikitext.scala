package ua.org.wikimedia.mediawiki4s.examples

/** The snippets of `wikitext/core/README.md`. Compiled, never run. */
object ReadingWikitext:

  def read(): Unit =
    import ua.org.wikimedia.mediawiki4s.Wiki
    import ua.org.wikimedia.mediawiki4s.wikitext.{Span, WikiSyntax, Wikitext}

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

    val recounted =
      for
        record <- table.records.toVector.flatten
        if record("Name").words == "Another"
      yield record("Photos").set("13")
    println(results.edited(recounted).linesIterator.toVector(6)) // | Another || 13

    val longer =
      Wikitext.parse(results.edited(Vector(table.addRow(Vector("Third", "3", "5")))), syntax)
    println(longer.tables.head.rows.last.cells.map(_.text)) // Vector(Third, 3, 5)
    val shorter = longer.edited(longer.tables.head.rows.lastOption.map(_.remove))
    println(shorter == results.source) // true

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

    val cited = Wikitext.parse(
      "Old.<ref>[https://example.org/a The ''report'']</ref> New.<ref>{{cite web|url=https://example.org/b}}</ref>",
      syntax
    )
    println(cited.webLinks.map(link => link.target -> link.words))
    // Vector((https://example.org/a,Some(The report)), (https://example.org/b,None))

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

    val mill = Wikitext.parse(
      "{{Card|name=Mill}}\nThe '''Old mill''' (''Vodianyi mlyn'') is a '''mill'''.",
      syntax
    )
    val names = mill.emphasis.filter(_.isBold).map(name => mill.text(name.content))
    println(names.headOption) // Some(Old mill)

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

  def fields(): Unit =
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

    case class Site(id: Int, name: String, area: Option[BigDecimal])

    // this wiki writes 12,5
    given FieldReader[BigDecimal] = FieldReader.decimal(',')
    val names = FieldNames("id" -> "ID")
    println(rows.head.to[Site](names)) // Right(Site(101,Old mill,Some(12.5)))
    rows(1).to[Site](names).left.foreach(errors => println(errors.message))
    // ID: not a whole number: new
    // name: no such parameter

    case class Listed(page: String, id: String, name: String, others: Map[String, String])

    val settings = Map("id" -> "ID", "name" -> "name") // from a file
    val listed = FieldNames.of(settings)
    val before = Listed(page = "Example list", id = "1", name = "", others = Map.empty)
    for site <- rows(1).over(before, listed)
    do println(site.copy(others = rows(1).others(listed)))
    // Listed(Example list,new,,VectorMap(area -> 3, note -> lost))

    println(listed.unseen(rows)) // Set()
    println(FieldNames("name" -> "Name").unseen(rows)) // Set(Name)

    val towns = Wikitext.parse("{|\n! Town !! People\n|-\n| [[Example]] || 1200\n|}", syntax)
    val people = towns.tables.head.records.map(_.map(_.as[(Town: String, People: Int)]))
    println(people) // Some(Vector(Right((Example,1200))))
