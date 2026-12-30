package ua.org.wikimedia.mediawiki4s.wikitext.html.maps

import java.util.regex.{Matcher, Pattern}

import scala.collection.mutable
import scala.util.Random

import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.Passage

/** The ids of the maps of one page. A map is shown while the page is still read, when nobody knows
  * yet whether the pages are there to which its titles lead: something else stands for its id until
  * then.
  */
final private[html] class MapIds:
  import MapIds.*

  private val maps = mutable.ArrayBuffer.empty[PageMap]

  /** Marks the places of this page: a title can have any character, so also what looks like one. */
  private val own = Vector.fill(OwnDigits)(Random.nextInt(Base)).mkString

  private val places = Pattern.compile(s"${Mark}map$own([0-9]{$NumberDigits})$Mark")

  /** What stands for the id of `map`, as long as that. */
  def placeOf(map: PageMap): String =
    maps += map
    val number = (maps.size - 1).toString.reverse.padTo(NumberDigits, '0').reverse
    s"$Beginning${Mark}map$own$number$Mark"

  /** What puts the ids into their places. `titleOf` gives the HTML of a title. */
  def known(titleOf: Passage => String): String => String =
    if maps.isEmpty then identity
    else
      // A map in a title of another one was read before that.
      val ids = maps.foldLeft(Vector.empty[String]): (known, map) =>
        known :+ map.data.withTitles(map.titles.map(title => put(titleOf(title), known))).id
      put(_, ids)

  private def put(html: String, ids: Vector[String]): String =
    places
      .matcher(html)
      .replaceAll: found =>
        Matcher.quoteReplacement(
          ids.lift(found.group(1).toInt).fold(found.group)(_.stripPrefix(Beginning))
        )

private[html] object MapIds:

  /** Whether `name` stands for an id, and is no name of a group. */
  def isPlace(name: String): Boolean = name.lastOption.contains(Mark)

  /** No page has it in its HTML. */
  private val Mark = '\u007f'

  /** With what each id begins. It stays where it is: an attribute may have a code for it. */
  private val Beginning = "_"

  /** So many that the whole is as long as an id. */
  private val OwnDigits = 26
  private val NumberDigits = 9

  private val Base = 10
