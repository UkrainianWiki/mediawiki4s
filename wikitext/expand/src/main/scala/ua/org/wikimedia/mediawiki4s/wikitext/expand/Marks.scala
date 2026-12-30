package ua.org.wikimedia.mediawiki4s.wikitext.expand

import java.util.regex.Matcher

import scala.annotation.tailrec
import scala.collection.mutable
import scala.util.matching.Regex

import ua.org.wikimedia.mediawiki4s.title.PageTitle
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Marks.*

/** The tags of one expansion, which stand in its texts as marks, as MediaWiki's do. A page cannot
  * write a mark, so what looks at a text, such as `{{lc:…}}`, never sees or changes a tag.
  *
  * @param passed
  *   gives the notice for a limit that was passed: the message, its number and the limit's name
  */
private[wikitext] final class Marks private[expand] (
    limits: Limits,
    passed: (String, Long, String) => String
):

  private val made = mutable.ArrayBuffer.empty[Tag]

  /** The headings that have a mark. */
  private val headings = mutable.ArrayBuffer.empty[HeadingMark]

  /** What stands for no tag, by the number in its mark, in the order in which it was made. */
  private val items = mutable.LinkedHashMap.empty[String, Held.OfItem]

  // scalafix:off DisableSyntax.var
  /** How much has been written out. */
  private var bytes = 0L

  /** How many characters the tags have. */
  private var held = 0L

  // scalafix:on DisableSyntax.var

  def tags: Vector[Tag] = made.toVector

  /** The same marks for when the expansion is over: they do not hold what has made it. */
  def kept: Marks =
    val copy = Marks(limits, (_, _, _) => "")
    copy.made ++= made
    copy.items ++= items
    copy.headings ++= headings
    copy.held = held
    copy

  /** How much there is, for [[cutTo]]. */
  def size: Size = Size(made.size, items.size, headings.size)

  /** Forgets what was made after `size`. */
  def cutTo(size: Size): Unit =
    held -= made.iterator.drop(size.tags).map(lengthOf).sum
    made.takeInPlace(size.tags)
    headings.takeInPlace(size.headings)
    items.keys.drop(size.items).toVector.flatMap(items.remove).foreach(held -= lengthOf(_))

  /** Whether `length` characters more may be held in tags. */
  def mayHold(length: Long): Boolean = held + length <= limits.mostText

  /** What comes last may be one text in many places: who makes such texts bounds them, and they
    * count where they are put in.
    */
  private def lengthOf(item: Held.OfItem): Long =
    if item.isLast then 0L else item.html.length.toLong

  private def lengthOf(tag: Tag): Long =
    tag.attributeText.length.toLong + tag.content.fold(0)(_.length) +
      tag.attributes.iterator.map((name, value) => name.length.toLong + value.length).sum

  /** Keeps `tag`, with those in its attributes written out, and gives its mark. */
  def add(tag: Tag): String = added(tag).mark

  def added(tag: Tag): Added =
    val whole =
      tag.copy(attributes = tag.attributes.map((name, value) => name -> writtenOut(value)))
    held += lengthOf(whole)
    made += whole
    Added(whole, markOf(whole, made.size - 1))

  /** A mark for the heading of section `number` of `page`, which stands after its first `=`s and
    * shows nothing.
    */
  def heading(page: PageTitle, number: Int): String =
    headings += HeadingMark(page, number)
    s"$Prefix-h-${headings.size - 1}-$Suffix"

  /** The heading whose mark `text` begins with, and how long the mark is. */
  private[wikitext] def headingAt(text: String): Option[(HeadingMark, Int)] =
    Option
      .when(text.startsWith(Prefix))(Mark.findPrefixMatchOf(text))
      .flatten
      .flatMap(mark => headingOf(mark).map(_ -> mark.end))

  private def headingOf(mark: Regex.Match): Option[HeadingMark] =
    Option(mark.group("heading")).flatMap(_.toIntOption).flatMap(headings.lift)

  /** A mark that stands for [[Marks.OmittedNotice]], so that no function sees it as text. */
  def omitted(): String = item(OmittedNotice)

  /** A mark that stands for `html`. Its number goes on from those of the tags, as MediaWiki's: its
    * length counts where the text is put in.
    */
  def item(html: String): String = item(new Held.OfItem(html, isLast = false))

  /** One for `html` that is put in only when all else is, so that no step reads it as wikitext. */
  def lastItem(html: String): String = item(new Held.OfItem(html, isLast = true))

  private def item(one: Held.OfItem): String =
    val number = (made.size + items.size).toString
    items += number -> one
    held += lengthOf(one)
    s"$Prefix-item-$number-$Suffix"

  /** `text` with the tags written out in place of their marks. Like MediaWiki it stops at tags that
    * are too deep in one another or too much text together, which `#tag` can make: each tag may
    * stand in the next one twice.
    */
  def writtenOut(text: String): String = writtenOut(text, 0)

  private def writtenOut(text: String, depth: Int): String =
    if !text.contains(Prefix) then text
    else
      Mark.replaceAllIn(
        text,
        mark =>
          val written = tagOf(mark) match
            case None =>
              itemOf(mark).map(_.html).getOrElse(headingOf(mark).fold(mark.matched)(_ => ""))
            case Some(_) if depth >= limits.unstripDepth =>
              passed("unstrip-depth-warning", limits.unstripDepth.toLong, "unstripDepth")
            // What is over the limit once stays so: no tag after that is put together.
            case Some(_) if bytes > limits.unstripBytes => tooLong
            case Some(tag)                              =>
              val inside = source(tag)
              bytes += Escaping.bytes(inside)
              if bytes > limits.unstripBytes then tooLong else writtenOut(inside, depth + 1)
          Matcher.quoteReplacement(written)
      )

  /** The notice for tags that are too much text together, which is told as a problem too. */
  private[expand] def tooLong: String =
    passed("unstrip-size-warning", limits.unstripBytes, "unstripBytes")

  /** The tag that `mark` stands for. A module can write a mark that stands for none. */
  private def tagOf(mark: Regex.Match): Option[Tag] =
    Option(mark.group("index"))
      .map(Integer.parseUnsignedInt(_, Hexadecimal))
      .filter(made.indices.contains)
      .filter(index => markOf(made(index), index) == mark.matched)
      .map(made)

  /** `text` with what `put` gives in place of each mark. A mark for which it gives nothing, or that
    * stands for nothing, stays.
    */
  private[wikitext] def replaced(text: String)(put: Held => Option[String]): String =
    if !text.contains(Prefix) then text
    else
      Mark.replaceAllIn(
        text,
        mark => Matcher.quoteReplacement(heldBy(mark).flatMap(put).getOrElse(mark.matched))
      )

  /** `text` cut at its marks; one that stands for nothing is text. */
  private[wikitext] def partsOf(text: String): Vector[Either[String, (String, Held)]] =
    if !text.contains(Prefix) then Vector(Left(text))
    else
      val found =
        Mark.findAllMatchIn(text).flatMap(mark => heldBy(mark).map(mark -> _)).toVector
      val starts = found.map((mark, _) => mark.start) :+ text.length
      val ends = 0 +: found.map((mark, _) => mark.end)
      val between = ends.zip(starts).map((from, until) => Left(text.substring(from, until)))
      between.head +: found
        .zip(between.tail)
        .flatMap { case ((mark, held), after) => Vector(Right(mark.matched -> held), after) }

  /** What stands behind the marks in `text`, with the place of each. */
  private[wikitext] def heldIn(text: String): Vector[(Int, Held)] =
    if !text.contains(Prefix) then Vector.empty
    else
      Mark
        .findAllMatchIn(text)
        .flatMap(mark => heldBy(mark).map(mark.start -> _))
        .toVector

  private def heldBy(mark: Regex.Match): Option[Held] =
    tagOf(mark)
      .map(Held.OfTag(_))
      .orElse(itemOf(mark))
      .orElse(headingOf(mark).map(Held.OfHeading(_)))

  private def itemOf(mark: Regex.Match): Option[Held.OfItem] =
    Option(mark.group("item")).flatMap(items.get)

  private def markOf(tag: Tag, index: Int): String = f"$Prefix-${tag.name}-$index%08X$Suffix"

  /** `text` with what stands in each `<nowiki>` in place of its mark; `None` when that is too much.
    */
  def withoutNowiki(text: String): Option[String] =
    val length = Mark.findAllMatchIn(text).flatMap(nowiki).map(_.length.toLong).sum
    Option.when(length <= limits.mostText):
      Mark.replaceAllIn(
        text,
        mark => Matcher.quoteReplacement(nowiki(mark).getOrElse(mark.matched))
      )

  /** `text` with what `change` gives for each `<nowiki>`, in place of its mark. */
  def withNowiki(text: String)(change: Tag => String): String =
    val made = Mark.findAllMatchIn(text).flatMap(tagOf).filter(isNowiki).map(lengthOf).sum
    if made > limits.mostText then throw Unsupported.TooLong
    Mark.replaceAllIn(
      text,
      mark =>
        val tag = tagOf(mark).filter(isNowiki)
        Matcher.quoteReplacement(tag.fold(mark.matched)(change))
    )

  /** The same also for those that stand in what `change` gives. Each may stand in the next one
    * twice, so there is an end to how deep and how long that may be.
    */
  def withEveryNowiki(text: String)(change: Tag => String): String =
    @tailrec def from(text: String, depth: Int): String =
      val next = withNowiki(text)(change)
      if next == text then text
      else if depth >= limits.unstripDepth then throw Unsupported.TooLong
      else from(next, depth + 1)
    from(text, 0)

  /** What stands in the `<nowiki>` of `mark`. */
  private def nowiki(mark: Regex.Match): Option[String] =
    tagOf(mark).filter(isNowiki).map(_.content.getOrElse(""))

  private def isNowiki(tag: Tag): Boolean = tag.name.equalsIgnoreCase("nowiki")

  /** `tag` as a page writes it; it may hold marks of other tags. */
  def source(tag: Tag): String =
    val attributes = tag.attributes.map(attribute(_, _))
    val opening = s"<${tag.name}${tag.attributeText}${attributes.mkString}"
    tag.content.fold(s"$opening/>")(content => s"$opening>$content${tag.close}")

private[wikitext] object Marks:

  /** A heading in the text of `page`, which begins its section `number`. */
  final case class HeadingMark(page: PageTitle, number: Int)

  /** What a mark stands for: a tag, HTML that MediaWiki or a module made, or nothing but the place
    * of a heading.
    */
  enum Held:
    case OfTag(tag: Tag)
    case OfItem(html: String, isLast: Boolean)
    case OfHeading(mark: HeadingMark)

  final case class Size(tags: Int, items: Int, headings: Int)

  /** A tag as it is kept, and its mark. */
  final case class Added(tag: Tag, mark: String)

  val Prefix: String = "\u007f'\"`UNIQ-"
  val Suffix: String = "-QINU`\"'\u007f"

  private val OmittedNotice =
    "<!-- WARNING: template omitted, post-expand include size too large -->"

  private val Mark =
    s"$Prefix-(?:item-(?<item>[0-9]+)-|h-(?<heading>[0-9]+)-|[^\u007f<>&'\"]+-(?<index>[0-9A-F]{8}))$Suffix".r

  private val Hexadecimal = 16

  /** `text` without its marks. */
  def removed(text: String): String =
    if text.contains(Prefix) then Mark.replaceAllIn(text, "") else text

  private val MarkInAnyCase = s"(?i)${Mark.regex}".r

  /** `text` without its marks, also when it was put in small letters. */
  def removedInAnyCase(text: String): String = MarkInAnyCase.replaceAllIn(text, "")

  /** ` name="value"`, as it stands in a tag. */
  def attribute(name: String, value: String): String =
    s""" ${Escaping.htmlWithApostrophe(name)}="${Escaping.html(value)}""""

  def errorStrong(text: String): String = s"""<strong class="error">$text</strong>"""

  def errorSpan(text: String): String = s"""<span class="error">$text</span>"""

  /** `text` with `change` made on all of it but the marks (`Parser::markerSkipCallback`). */
  def around(text: String)(change: String => String): String =
    if !text.contains(Prefix) then change(text)
    else
      val out = StringBuilder()
      val end = Mark
        .findAllMatchIn(text)
        .foldLeft(0): (from, mark) =>
          out ++= change(text.substring(from, mark.start))
          out ++= mark.matched
          mark.end
      out ++= change(text.substring(end))
      out.toString
