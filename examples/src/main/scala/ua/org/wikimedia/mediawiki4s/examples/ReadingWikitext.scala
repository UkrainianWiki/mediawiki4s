package ua.org.wikimedia.mediawiki4s.examples

/** The README's snippet of reading wikitext. Compiled, never run. */
object ReadingWikitext:

  def read(): Unit =
    import ua.org.wikimedia.mediawiki4s.Wiki
    import ua.org.wikimedia.mediawiki4s.wikitext.{WikiSyntax, Wikitext}

    val syntax = WikiSyntax.wikimedia(Wiki("commons.wikimedia.org").site.titleCodec)
    val text = "{{Information|description=An example|author=[[User:ExampleUser|Example]]}}"
    val page = Wikitext.parse(text, syntax)
    val authors = page.templates("information").flatMap(_.value("author"))
    println(authors) // Vector([[User:ExampleUser|Example]])
    println(page.links.map(link => page.text(link.target.span))) // Vector(User:ExampleUser)
