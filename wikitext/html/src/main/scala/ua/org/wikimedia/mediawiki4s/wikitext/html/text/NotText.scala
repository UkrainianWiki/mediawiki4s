package ua.org.wikimedia.mediawiki4s.wikitext.html.text

import java.nio.charset.StandardCharsets.UTF_8

import scala.io.Source
import scala.util.Using

/** The boxes that wikis put beside their articles, by `not-text.txt`: a line for each selector,
  * with the wikis on which it was seen.
  */
private[text] object NotText:

  val selectors: Vector[String] =
    Using.resource(getClass.getResourceAsStream("not-text.txt")): in =>
      Source.fromInputStream(in, UTF_8.name).getLines().map(_.takeWhile(_ != '\t')).toVector
