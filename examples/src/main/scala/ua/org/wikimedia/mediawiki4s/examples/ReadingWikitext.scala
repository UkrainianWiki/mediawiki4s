package ua.org.wikimedia.mediawiki4s.examples

/** The README's snippets of reading wikitext. Compiled, never run. */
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
    println(article.links.map(link => article.text(link.target.span)))
    // Vector(Example, File:Example.jpg, A, Category:Example files)
    println(article.categories.map(category => category.name -> category.sortKey))
    // Vector((Example files,Some(key)))
