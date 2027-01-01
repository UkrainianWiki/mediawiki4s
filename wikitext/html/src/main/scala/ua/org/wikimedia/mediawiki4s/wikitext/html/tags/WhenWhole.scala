package ua.org.wikimedia.mediawiki4s.wikitext.html.tags

import java.util.regex.{Matcher, Pattern}

import scala.collection.mutable
import scala.util.Random

import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.Passage

/** Places in the HTML of one page that are filled when it is whole. Until then nobody knows whether
  * the pages are there to which its texts lead.
  */
final private[html] class WhenWhole:
  import WhenWhole.*

  private val fills = mutable.ArrayBuffer.empty[(Passage => String) => String]

  /** Marks the places of this page: a text can have any character, so also what looks like one. */
  private val own = Vector.fill(OwnDigits)(Random.nextInt(Base)).mkString

  private val places = Pattern.compile(s"$Mark$own([0-9]{$NumberDigits})$Filling*+$Mark")

  /** What stands there until then, `length` characters ([[WhenWhole.Shortest]] at least). `fill`
    * gives what comes there, of the same length or not; it can ask for the whole HTML of a text, in
    * which the places made before this one are filled.
    */
  def place(length: Int, fill: (Passage => String) => String): String =
    require(length >= Shortest, s"a place of $length characters, fewer than $Shortest")
    val number = fills.size.toString.reverse.padTo(NumberDigits, '0').reverse
    fills += fill
    s"$Mark$own$number${Filling.toString * (length - Shortest)}$Mark"

  /** Fills each place once, now, in the order in which they were made, also one that nothing shows;
    * gives what puts them into a text. `whole` gives the whole HTML of a text.
    */
  def filled(whole: Passage => String): String => String =
    if fills.isEmpty then identity
    else
      val all = fills.foldLeft(Vector.empty[String]): (known, fill) =>
        known :+ fill(text => put(whole(text), known))
      put(_, all)

  private def put(html: String, known: Vector[String]): String =
    places
      .matcher(html)
      .replaceAll: found =>
        Matcher.quoteReplacement(known.lift(found.group(1).toInt).getOrElse(found.group))

private[html] object WhenWhole:

  /** Whether `text` ends with a place. */
  def isPlace(text: String): Boolean = text.lastOption.contains(Mark)

  /** No page has it in its HTML. */
  private val Mark = '\u007f'

  /** Makes a place longer. */
  private val Filling = 'x'

  private val OwnDigits = 26
  private val NumberDigits = 9
  private val Base = 10

  val Shortest: Int = OwnDigits + NumberDigits + 2
