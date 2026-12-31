// The values of a template, read without a wiki: scala-cli run values.scala
//> using scala 3.9.0
//> using dep ua.org.wikimedia::mediawiki4s-wikitext:0.0.0-SMOKE

import ua.org.wikimedia.mediawiki4s.title.TitleCodec
import ua.org.wikimedia.mediawiki4s.wikitext.{WikiSyntax, Wikitext}

@main def values(): Unit =
  // A wiki's own names of namespaces come from Wiki("…").site.titleCodec, which asks the wiki.
  val syntax = WikiSyntax.wikimedia(TitleCodec(Vector.empty))
  val page = Wikitext.parse("{{Card|name=Example|year=1650}} {{Card|name=Other}}", syntax)
  for card <- page.templates("Card") do
    println(s"${card.value("name").getOrElse("?")}: ${card.value("year").getOrElse("no year")}")
