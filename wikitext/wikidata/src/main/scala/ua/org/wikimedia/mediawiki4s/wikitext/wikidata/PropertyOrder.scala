package ua.org.wikimedia.mediawiki4s.wikitext.wikidata

import java.util.Locale

import scala.collection.immutable.VectorMap

/** The order of properties that a page of a wiki gives (`WikiTextPropertyOrderProvider.php`). */
private[wikidata] object PropertyOrder:

  val Page: String = "Wikibase-SortedProperties"

  private val Comment = "(?s)<!--.*?-->".r
  private val Line = """(?imd)^[*#]+\h*(?:\[\[(?:d:)?Property:)?(?:\{\{[a-z]+\|)?(P\d+\b)""".r

  /** The places of the properties that `text` lists, from 0; the last place of one counts. */
  def of(text: String): VectorMap[String, Int] =
    Line
      .findAllMatchIn(Comment.replaceAllIn(text, ""))
      .map(_.group(1).toUpperCase(Locale.ROOT))
      .zipWithIndex
      .foldLeft(VectorMap.empty[String, Int])((all, place) => all + place)
