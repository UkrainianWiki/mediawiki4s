package ua.org.wikimedia.mediawiki4s.wikitext.html.cite

import java.util.Arrays

import ua.org.wikimedia.mediawiki4s.wikitext.expand.{Marks, Tag}
import ua.org.wikimedia.mediawiki4s.wikitext.html.TextPrint
import ua.org.wikimedia.mediawiki4s.wikitext.html.cite.TagText.Part

/** Wikitext put together from the texts of tags and what stands between them. */
final private[html] case class TagText(parts: Vector[Part]):

  def ++(other: TagText): TagText = TagText(parts ++ other.parts)

  lazy val text: String = parts.map(_.text).mkString

  lazy val hasMarks: Boolean = parts.exists(_.text.contains(Marks.Prefix))

  // One thread reads one page.
  private var print = Option.empty[TextPrint] // scalafix:ok DisableSyntax.var

  /** Its print, which `make` gives the first time. */
  def printed(make: => TextPrint): TextPrint =
    print.getOrElse:
      val made = make
      print = Some(made)
      made

  private lazy val starts: Array[Int] = parts.scanLeft(0)(_ + _.text.length).toArray

  /** The tag whose text has the character at `at`. */
  def tagAt(at: Int): Option[Tag] =
    val found = Arrays.binarySearch(starts, at)
    // Of the parts that begin at one place all but the last are empty, and any may be found.
    val last =
      if found < 0 then -(found + 1) - 1
      else found + starts.iterator.drop(found + 1).takeWhile(_ == at).size
    parts.lift(last).flatMap(_.tag)

  /** Without the ends of lines after it. */
  def trimmed: TagText =
    val (blank, before) = parts.reverse.span(_.text.forall(_ == '\n'))
    if blank.isEmpty && !parts.lastOption.exists(_.text.endsWith("\n")) then this
    else
      TagText(before.headOption.fold(Vector.empty): last =>
        val length = last.text.lastIndexWhere(_ != '\n') + 1
        before.tail.reverse :+ last.copy(text = last.text.substring(0, length)))

private[html] object TagText:

  /** `text`, which stands in `tag` or, without one, in none. */
  final case class Part(text: String, tag: Option[Tag])

  val Empty: TagText = TagText(Vector.empty)

  def apply(text: String): TagText = TagText(Vector(Part(text, None)))

  def of(tag: Tag, text: String): TagText = TagText(Vector(Part(text, Some(tag))))
