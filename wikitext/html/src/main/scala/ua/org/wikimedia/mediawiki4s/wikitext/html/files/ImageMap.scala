package ua.org.wikimedia.mediawiki4s.wikitext.html.files

import java.util.regex.Pattern

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.title.{FileName, Namespace, Title}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.{ImageMapMessages, Php, PhpNumber, Titles}
import ua.org.wikimedia.mediawiki4s.wikitext.html.PageTags.Passage

/** The tag `<imagemap>` of a page, a picture whose parts are links.
  *
  * @param options
  *   what stands after the picture's name, if anything
  * @param areas
  *   its links, or the text of what is wrong with them
  * @param noPicture
  *   the text for a picture that cannot be shown
  * @param written
  *   the tag as the page writes it
  */
final private[html] class ImageMap(
    val title: Title,
    val options: Option[Passage],
    val areas: Either[Passage, ImageMap.Areas],
    val noPicture: Passage,
    val written: String
):

  def file: FileName = FileName(title.text.value)

private[html] object ImageMap:

  /** Where a link leads to. */
  enum Target:
    case Page(title: Title)
    case Web(address: String)

  /** The parts of a picture that may be links; the numbers are those of its original size. */
  enum Shape(val name: String, val least: Int):
    /** All that has no other link. */
    case Default extends Shape("default", 0)
    case Rectangle extends Shape("rect", 4)
    case Circle extends Shape("circle", 3)
    case Polygon extends Shape("poly", 1)

  /** `words` tell what the link is. */
  final case class Area(shape: Shape, numbers: Vector[Double], target: Target, words: String)

  /** Where the sign that leads to the file's page stands. */
  enum Corner(val name: Option[String]):
    case TopRight extends Corner(Some("top-right"))
    case BottomRight extends Corner(Some("bottom-right"))
    case BottomLeft extends Corner(Some("bottom-left"))
    case TopLeft extends Corner(Some("top-left"))
    case Nowhere extends Corner(None)

  final case class Areas(corner: Corner, all: Vector[Area]):

    /** The link of the whole picture: the last one counts. */
    def ofWhole: Option[Area] = all.findLast(_.shape == Shape.Default)

    def ofParts: Vector[Area] = all.filterNot(_.shape == Shape.Default)

  /** What is wrong with a line: a message with its value. */
  final case class Fault(key: String, value: String)

  /** What a tag has: its picture, the options of that, and its links or the first fault. */
  final case class Lines(title: Title, options: Option[String], areas: Either[Fault, Areas])

  /** Reads the text of tags `<imagemap>` (`ImageMap::render`). `places` gives the wiki's own words
    * for the corners, `protocols` the beginnings of addresses.
    */
  final class Reader(titles: Titles, protocols: Set[String], places: => String):

    import Syntax.*

    /** `None` when `text` does not begin with a picture. */
    def read(text: String): Option[Lines] =
      val lines = text
        .split('\n')
        .iterator
        .zipWithIndex
        .map((line, n) => Line(Php.trimmed(line), n + 1))
        .filterNot(line => line.text.isEmpty || line.text.startsWith("#"))
      for
        first <- lines.nextOption()
        name = first.text.takeWhile(_ != '|')
        title <- titles.read(name)
        if title.interwiki.isEmpty && title.ns == Namespace.File
      yield
        val options = first.text.drop(name.length + 1)
        Lines(title, Option.when(options.nonEmpty)(options), areas(lines))

    private def areas(lines: Iterator[Line]): Either[Fault, Areas] =
      val all = Vector.newBuilder[Area]
      @tailrec def from(corner: Corner): Either[Fault, Areas] =
        lines.nextOption() match
          case None                          => Right(Areas(corner, all.result()))
          case Some(line) if line.isOfCorner =>
            cornerOf(line) match
              case Right(other) => from(other)
              case Left(fault)  => Left(fault)
          case Some(line) =>
            area(line) match
              case Right(one) =>
                all += one
                from(corner)
              case Left(fault) => Left(fault)
      from(Corner.BottomRight)

    private lazy val allNames: String =
      val own = places
      if own == Canonical then own else s"$Canonical, $own"

    private lazy val names: Vector[String] =
      allNames.split(",", -1).toVector.map(Php.trimmed)

    private def cornerOf(line: Line): Either[Fault, Corner] =
      val name = Php.trimmed(line.text.drop(Command.length))
      val at = names.indexOf(name)
      val corners = Corner.values.length
      Corner.values
        .lift(if at >= corners then at - corners else at)
        .toRight(Fault(ImageMapMessages.InvalidPlace, allNames))

    private def area(line: Line): Either[Fault, Area] =
      val at = line.text.indexOf('[')
      val (before, link) = if at < 0 then (line.text, "") else line.text.splitAt(at)
      for
        (target, words) <- targetOf(link).left.map(line.fault)
        shape <- shapeOf(before, line)
        numbers <- shape match
          case Shape.Default => Right(Vector.empty)
          case _             => numbersOf(before, shape).left.map(line.fault)
      yield Area(shape, numbers, target, words)

    private def shapeOf(text: String, line: Line): Either[Fault, Shape] =
      val name = tokens(text).nextOption()
      Shape.values
        .find(shape => name.contains(shape.name))
        .toRight(line.fault(ImageMapMessages.UnknownShape))

    /** The message about them when they are not as `shape` needs them. */
    private def numbersOf(text: String, shape: Shape): Either[String, Vector[Double]] =
      val written = tokens(text).drop(1).toVector
      val numbers = written.map(PhpNumber.number)
      def isWrong(number: Double) = number > Largest || shape != Shape.Polygon && number < 0
      if !written.forall(PhpNumber.isNumeric) || numbers.exists(isWrong) then
        Left(ImageMapMessages.InvalidNumber)
      else if numbers.size < shape.least then Left(ImageMapMessages.MissingNumber)
      else if shape == Shape.Polygon && numbers.size % OfPoint != 0 then
        Left(ImageMapMessages.OddNumbers)
      else Right(numbers)

    private def targetOf(link: String): Either[String, (Target, String)] =
      val named = Named.matcher(link)
      val bare = Bare.matcher(link)
      if named.matches then toPage(named.group(Leads), Some(named.group(Words)))
      else if bare.matches then toPage(bare.group(Leads), None)
      else if isWeb(link) then
        val (described, alone) = (Described.matcher(link), Alone.matcher(link))
        if described.matches then toWeb(described.group(Leads), Php.trimmed(described.group(Words)))
        else if alone.matches then
          val address = Php.trimmed(alone.group(Leads))
          toWeb(address, address)
        else Left(ImageMapMessages.InvalidTitle)
      else Left(ImageMapMessages.NoLink)

    private def toPage(name: String, words: Option[String]): Either[String, (Target, String)] =
      titles
        .read(name)
        .map(title => (Target.Page(title), words.fold(nameOf(title))(Php.trimmed)))
        .toRight(ImageMapMessages.InvalidTitle)

    private def toWeb(address: String, words: String): Either[String, (Target, String)] =
      Right((Target.Web(address), words))

    // `Title::getFullText`
    private def nameOf(title: Title): String =
      val page = title.interwiki.fold(titles.format(title))(wiki => s"$wiki:${title.text.value}")
      page + title.fragment.filter(_.nonEmpty).fold("")(part => s"#$part")

    /** Whether an address begins after the `[` of `link`, by one of the wiki's protocols. */
    private def isWeb(link: String): Boolean =
      def upTo(end: String): String =
        val at = link.indexOf(end)
        if at < 1 then "" else link.substring(1, at + end.length)
      protocols(upTo("//")) || protocols(upTo(":"))

  private object Syntax:

    final case class Line(text: String, number: Int):
      def isOfCorner: Boolean = tokens(text).nextOption().contains(Command)
      def fault(key: String): Fault = Fault(key, number.toString)

    val Command: String = "desc"
    val Canonical: String =
      Corner.values.map(_.name.getOrElse("none")).mkString(", ")

    /** No number may be larger. */
    val Largest: Double = 1e9

    /** How many numbers a point has. */
    val OfPoint: Int = 2

    /** The parts of the patterns below. */
    val Leads: String = "leads"
    val Words: String = "words"

    // `\s` and `\w` are those of ASCII alone, as in PHP.
    val Named: Pattern = Pattern.compile("\\[\\[(?<leads>[^|]*+)\\|(?<words>[^\\]]*+)\\]\\]\\w*+")
    val Bare: Pattern = Pattern.compile("\\[\\[(?<leads>[^\\]]*+)\\]\\]\\w*+")
    val Described: Pattern = Pattern.compile("\\[(?<leads>\\S*+)\\s(?<words>[^\\]]*+)\\]\\w*+")
    val Alone: Pattern = Pattern.compile("\\[(?<leads>[^\\]]*+)\\]\\w*+")

    /** What stands between blanks and tabs (`strtok`). */
    def tokens(text: String): Iterator[String] =
      Iterator.unfold(0): from =>
        val start = text.indexWhere(!isBlank(_), from)
        Option.when(start >= 0):
          val end = text.indexWhere(isBlank, start)
          val last = if end < 0 then text.length else end
          (text.substring(start, last), last)

    private def isBlank(char: Char) = char == ' ' || char == '\t'
