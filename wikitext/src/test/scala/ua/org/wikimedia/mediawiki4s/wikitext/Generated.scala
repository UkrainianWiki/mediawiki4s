package ua.org.wikimedia.mediawiki4s.wikitext

import scala.util.Random

/** Made-up wikitext, for comparing the parser with MediaWiki: valid markup of every kind the
  * preprocessor reads, nested up to six deep, and in two of three texts broken in one or two
  * places. The same seed gives the same texts.
  */
object Generated:

  private val Deepest = 6

  def texts(seed: Long, count: Int): Vector[String] =
    val random = Random(seed)
    val maker = Maker(random)
    Vector.fill(count)(maker.page)

  /** The same kind of texts with one to four marks of what a page gives to those that transclude
    * it, each at any place.
    */
  def marked(seed: Long, count: Int): Vector[String] =
    val random = Random(seed)
    val maker = Maker(random)
    Vector.fill(count):
      (0 to random.nextInt(MostMarks)).foldLeft(maker.page): (text, _) =>
        val at = text.offsetByCodePoints(0, random.nextInt(text.codePointCount(0, text.length) + 1))
        s"${text.take(at)}${Marks(random.nextInt(Marks.size))}${text.drop(at)}"

  private val MostMarks = 4
  private val Pieces = Vector("<onlyinclude>", "</onlyinclude>")
  private val Marks = Pieces ++ Pieces ++ Vector(
    "<noinclude>",
    "</noinclude>",
    "<includeonly>",
    "</includeonly>",
    "<noinclude/>",
    "<NoInclude>",
    "<onlyinclude >",
    "</onlyinclude >"
  )

  private val Words = Vector("alpha", "beta", "Файл", "ї", "𝒳", "😀", "x", "1")
  private val Spaces = Vector(" ", "\n", "  ", "\t", "\u00a0")
  private val Brackets = "{}[]<>"

  /** Where the markup stands: in a heading's line no line ends, but for those in a bracket. */
  private enum Place:
    case Line, Anywhere

  private final class Maker(random: Random):

    def page: String =
      def nodes = some(0, 2)(node(Deepest - 1, Place.Anywhere))
      // Most texts of a wiki that matter here hold a call, so one stands among the other nodes.
      val whole = s"$nodes${template(Deepest, Place.Anywhere)}$nodes"
      random.nextInt(3) match
        case 0 => whole
        case 1 => broken(whole)
        case _ => broken(broken(whole))

    private def oneOf[A](from: Vector[A]): A = from(random.nextInt(from.size))

    private def chance(of: Int): Boolean = random.nextInt(of) == 0

    private def some(least: Int, most: Int)(make: => String): String =
      Vector.fill(least + random.nextInt(most - least + 1))(make).mkString

    private def leaf(place: Place): String = random.nextInt(8) match
      case 0     => oneOf(Spaces.filter(space => place == Place.Anywhere || !space.contains('\n')))
      case 1     => oneOf(Vector("=", "|", "a=b", "x = y", "'"))
      case 2     => comment
      case 3 | 4 => s"${oneOf(Words)} ${oneOf(Words)}"
      case _     => oneOf(Words)

    private def node(depth: Int, place: Place): String =
      if depth <= 0 then leaf(place)
      else
        // What may hold more is chosen less often the deeper it stands, so that texts stay short.
        def inside = some(0, 2)(node(depth - 1 - random.nextInt(2), place))
        random.nextInt(18) match
          case 0 | 1 | 2 => template(depth, place)
          case 3         => s"{{{${oneOf(Words)}${some(0, 2)(s"|$inside")}}}}"
          case 4         => s"[[${oneOf(Words)}${some(0, 1)(s"|$inside")}]]"
          case 5         => s"-{${oneOf(Words)}${oneOf(Vector("|", "=>", ";"))}$inside}-"
          case 6         => heading(depth, place)
          case 7         => wikitextTag(depth, place)
          case 8         => otherTag(depth, place)
          case 9         => ignored(depth, place)
          case 10        => ownLine(comment, place)
          case _         => leaf(place)

    /** What a call holds may end lines, wherever the call stands. */
    private def template(depth: Int, place: Place): String =
      def inside = some(0, 2)(node(depth - 1 - random.nextInt(2), Place.Anywhere))
      def line = if place == Place.Anywhere && chance(3) then "\n" else ""
      val arguments = some(0, 3):
        val name = if random.nextBoolean() then s"$inside=" else ""
        s"$line|$name$inside"
      s"{{${oneOf(Words)}$arguments$line}}"

    private def heading(depth: Int, place: Place): String =
      val marks = "=" * (1 + random.nextInt(if chance(8) then 7 else 3))
      val closing = if chance(6) then "=" * (1 + random.nextInt(4)) else marks
      val content = some(1, 2)(node(depth - 1, Place.Line))
      val after = oneOf(Vector("", "", " ", "<!--c-->", " <!--c--> "))
      ownLine(s"$marks $content $closing$after", place)

    private def ownLine(markup: String, place: Place): String = place match
      case Place.Anywhere => s"\n$markup\n"
      case Place.Line     => markup

    private def wikitextTag(depth: Int, place: Place): String =
      val name = oneOf(Vector("ref", "ref", "REF", "poem", "references", "section"))
      val attributes = oneOf(Vector("", "", " name=a", " name=\"b c\"", " name=/"))
      if chance(6) then s"<$name$attributes />"
      else
        val content = some(0, 2)(node(depth - 1, place))
        s"<$name$attributes>$content</$name${oneOf(Vector("", "", " "))}>"

    private def otherTag(depth: Int, place: Place): String =
      val name = oneOf(Vector("nowiki", "pre", "gallery", "math"))
      if chance(6) then s"<$name/>"
      else s"<$name>${some(0, 2)(node(depth - 1, place))}</$name>"

    private def ignored(depth: Int, place: Place): String =
      val name = oneOf(Vector("noinclude", "includeonly", "onlyinclude"))
      if chance(8) then s"<$name/>"
      else s"<$name>${some(0, 2)(node(depth - 1, place))}</$name>"

    private def comment: String = s"<!--${oneOf(Vector("c", " }} ", "|", "", "[["))}-->"

    /** `text` with one thing wrong: a bracket dropped or doubled, a comment or a line's end put in,
      * or two neighbours swapped. Characters outside the basic plane stay whole.
      */
    private def broken(text: String): String =
      val points = text.codePoints.toArray.toVector.map(Character.toString)
      val brackets = points.indices.filter(n => Brackets.contains(points(n))).toVector
      def at = random.nextInt(points.size + 1)
      val changed = random.nextInt(5) match
        case 0 if brackets.nonEmpty => points.patch(oneOf(brackets), Vector.empty, 1)
        case 1 if brackets.nonEmpty =>
          val n = oneOf(brackets)
          points.patch(n, Vector(points(n)), 0)
        case 2                    => points.patch(at, Vector(comment), 0)
        case 3 if points.size > 1 =>
          val n = random.nextInt(points.size - 1)
          points.patch(n, Vector(points(n + 1), points(n)), 2)
        case _ => points.patch(at, Vector("\n"), 0)
      changed.mkString
