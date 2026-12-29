package ua.org.wikimedia.mediawiki4s.wikitext.html.maps

import java.util.regex.{Matcher, Pattern}

import scala.collection.mutable

import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.Passage

/** The ids of the maps of one page. A map is shown while the page is still read, when nobody knows
  * yet whether the pages are there to which its titles lead: something else stands for its id until
  * then.
  */
final private[html] class MapIds:
  import MapIds.*

  private val maps = mutable.ArrayBuffer.empty[PageMap]

  /** What stands for the id of `map`, as long as that. */
  def placeOf(map: PageMap): String =
    maps += map
    s"_${Mark}map${(maps.size - 1).toString.reverse.padTo(Digits, '0').reverse}$Mark"

  /** What puts the ids into their places. `titleOf` gives the HTML of a title. */
  def known(titleOf: Passage => String): String => String =
    if maps.isEmpty then identity
    else
      // A map in a title of another one was read before that.
      val ids = maps.foldLeft(Vector.empty[String]): (known, map) =>
        known :+ map.data.withTitles(map.titles.map(title => put(titleOf(title), known))).id
      put(_, ids)

  private def put(html: String, ids: Vector[String]): String =
    Place
      .matcher(html)
      .replaceAll: found =>
        Matcher.quoteReplacement(ids.lift(found.group(1).toInt).getOrElse(found.group))

private[html] object MapIds:

  /** No page has it in its HTML. */
  private val Mark = '\u007f'

  /** So many that the whole is as long as an id. */
  private val Digits = 35

  private val Place = Pattern.compile(s"_${Mark}map0{26}([0-9]{9})$Mark")
