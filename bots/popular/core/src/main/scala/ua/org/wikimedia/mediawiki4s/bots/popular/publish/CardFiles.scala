package ua.org.wikimedia.mediawiki4s.bots.popular.publish

import java.nio.charset.StandardCharsets.UTF_8
import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.popular.Labels
import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{CardText, Look, Shape}

/** A card as a file to upload: its name, which card it is and the text of its description page. */
final case class CardFile(name: String, look: Look, shape: Shape, description: String)

/** What a card's description page says.
  *
  * @param wiki
  *   the counted wiki, `{language}.{project}`
  * @param from
  *   the first day of the counted period
  * @param to
  *   its last day
  * @param today
  *   the day the file is made
  * @param author
  *   the account that publishes it
  * @param listPage
  *   the list's page on the counted wiki, if it is published
  * @param licence
  *   the licence's template on Commons, by its name or as `{{name}}`
  * @param categories
  *   the categories on Commons the file is put in, by their names without `Category:`
  * @param logos
  *   the file names on Commons of the logos the card holds
  */
final case class CardDescription(
    wiki: String,
    from: LocalDate,
    to: LocalDate,
    today: LocalDate,
    author: String,
    listPage: Option[String],
    licence: String,
    categories: Vector[String],
    logos: Vector[String]
)

/** The names and description pages of the cards' files. */
object CardFiles:

  /** The most bytes of a file's name, in UTF-8, that MediaWiki takes. */
  private val MaxNameBytes = 240

  /** What a file name cannot hold beyond what a title cannot ([[Titles]]). */
  private val FileOnly = "/:\\"

  private val FileName = "a file name"

  /** The spaces MediaWiki reads as a space (`MediaWikiTitleCodec`'s white space). */
  private val UnicodeSpaces: Vector[Range] = Vector(
    0x00a0 to 0x00a0,
    0x1680 to 0x1680,
    0x2000 to 0x200a,
    0x2028 to 0x2029,
    0x202f to 0x202f,
    0x205f to 0x205f,
    0x3000 to 0x3000
  )

  /** The bidi marks MediaWiki drops from a title. */
  private val BidiMarks: Vector[Range] = Vector(0x200e to 0x200f, 0x202a to 0x202e)

  /** MediaWiki reads an underscore as a space, folds a run of them and trims the ends. */
  private val SpaceRun = "[ _]{2}".r
  private val Spaces = " _"

  private val PrefixKey = "card.file.prefix"
  private val DescriptionKey = "card.description"
  private val EnglishDescription =
    "Most read articles of {wiki} from {from} to {to}, by readers' views."
  private val English = "en"
  private val Project = "[https://github.com/UkrainianWiki/mediawiki4s mediawiki4s]"
  private val Trademark = "{{Wikimedia trademark}}"

  /** What Commons writes before `{language}:` to link to a page of a language's project, by the
    * project's name; Wikipedia's pages need no more than the language.
    */
  private val InterwikiPrefixes = Map(
    "wikipedia" -> "",
    "wiktionary" -> "wikt:",
    "wikisource" -> "s:",
    "wikiquote" -> "q:",
    "wikibooks" -> "b:",
    "wikinews" -> "n:",
    "wikivoyage" -> "voy:",
    "wikiversity" -> "v:"
  )

  /** A period that is no whole year, the longest a name gives one: its dates' lengths count. */
  private val LongestFrom = LocalDate.of(2000, 1, 2)
  private val LongestTo = LocalDate.of(2000, 12, 30)

  /** `{prefix} {look} {shape} {period}.svg`, the period a year or its first and last day. */
  def name(prefix: String, look: Look, shape: Shape, from: LocalDate, to: LocalDate): String =
    val period =
      if CardText.wholeYear(from, to) then from.getYear.toString
      else s"${from.toString}\u2013${to.toString}"
    s"$prefix ${look.name} ${shape.fileName} $period.svg"

  /** Why files cannot be named with this prefix: what a title cannot have ([[Titles.problem]]) or a
    * file name (`/`, `:` and `\`), what the wiki would change (a Unicode space, which it reads as a
    * space; a bidi mark, which it drops; a run of spaces or underscores, or one at either end, an
    * empty prefix among them; a lower-case first letter, which Commons makes a capital), or a
    * longest name (of any card and period) over 240 bytes; `None` when they can.
    */
  def nameProblem(prefix: String): Option[String] =
    Titles
      .problem(prefix, FileName, FileOnly)
      .orElse(changed(prefix))
      .orElse(spacing(prefix))
      .orElse(capital(prefix))
      .orElse(tooLong(prefix))

  private def changed(prefix: String): Option[String] =
    def within(ranges: Vector[Range])(codePoint: Int) = ranges.exists(_.contains(codePoint))
    val codePoints = prefix.codePoints.toArray.toVector
    codePoints
      .find(within(UnicodeSpaces))
      .map(space => f"$FileName cannot have the space U+$space%04X: the wiki reads it as a space")
      .orElse(
        codePoints
          .find(within(BidiMarks))
          .map(mark => f"$FileName cannot have the bidi mark U+$mark%04X: the wiki drops it")
      )

  private def capital(prefix: String): Option[String] =
    Option.when(Character.isLowerCase(prefix.codePointAt(0)))(
      "Commons makes a file name's first letter a capital: give the prefix with one"
    )

  private def spacing(prefix: String): Option[String] =
    def spaceAt(index: Int): Boolean =
      prefix.lift(index).exists(c => Spaces.indexOf(c.toInt) >= 0)
    if prefix.isEmpty then Some("the prefix is empty")
    else if spaceAt(0) then Some("a file name cannot start with a space or an underscore")
    else if spaceAt(prefix.length - 1) then
      Some("the prefix cannot end with a space or an underscore")
    else
      Option.when(SpaceRun.findFirstIn(prefix).isDefined)(
        "a file name cannot have two or more spaces or underscores in a row: the wiki makes " +
          "them one"
      )

  private def tooLong(prefix: String): Option[String] =
    val bytes = longestName(prefix).getBytes(UTF_8).length
    Option.when(bytes > MaxNameBytes)(
      s"the file names would be ${bytes.toString} bytes long, " +
        s"over the ${MaxNameBytes.toString} a wiki takes: give a shorter prefix"
    )

  private def longestName(prefix: String): String =
    (for
      look <- Look.All
      shape <- Shape.values.toVector
    yield name(prefix, look, shape, LongestFrom, LongestTo)).maxBy(_.getBytes(UTF_8).length)

  /** The labels' `card.file.prefix` with the wiki's name, else the card's title. */
  def defaultPrefix(wiki: String, from: LocalDate, to: LocalDate): String =
    Labels
      .texts(wiki)
      .get(PrefixKey)
      .fold(CardText.forWiki(wiki, from, to).title)(_.replace("{wiki}", wiki))

  /** The licence's template by its name: `licence` without white space at either end and without
    * the braces of a template it is given as.
    */
  def licenceTemplate(licence: String): String =
    licence.trim.stripPrefix("{{").stripSuffix("}}").trim

  /** The link from Commons to a page of the counted wiki; `None` for a wiki that is not one of
    * [[InterwikiPrefixes]]' projects, where no link is better than a wrong one.
    */
  private def interwiki(wiki: String, page: String): Option[String] =
    val language = wiki.takeWhile(_ != '.')
    val project = wiki.drop(language.length + 1)
    InterwikiPrefixes.get(project).map(prefix => s"[[:$prefix$language:$page]]")

  /** The wikitext of a card's description page: the information (described in English, and in the
    * wiki's language where the bot has the text), the licence, the Wikimedia trademark and the
    * logos it is derived from (both only when the card holds a logo) and the categories.
    */
  def description(in: CardDescription): String =
    val language = in.wiki.takeWhile(_ != '.')
    def said(language: String, text: String) =
      val filled = text
        .replace("{wiki}", in.wiki)
        .replace("{from}", in.from.toString)
        .replace("{to}", in.to.toString)
      s"{{$language|1=$filled}}"
    val own = Labels.texts(in.wiki).get(DescriptionKey).filter(_ => language != English)
    val descriptions = said(English, EnglishDescription) + own.fold("")(said(language, _))
    val source = (Project +: in.listPage.flatMap(interwiki(in.wiki, _)).toVector).mkString(", ")
    val licence = licenceTemplate(in.licence)
    val derived = Option.when(in.logos.nonEmpty)(in.logos.mkString("{{Derived from|", "|", "}}"))
    // The logos are what carries Wikimedia's marks: without one the card has none to mark.
    val trademark = Option.when(in.logos.nonEmpty)(Trademark)
    val information = Vector(
      "=={{int:filedesc}}==",
      "{{Information",
      s"|description=$descriptions",
      s"|date=${in.today.toString}",
      s"|source=$source",
      s"|author=[[User:${in.author}|${in.author}]]",
      "}}",
      "",
      "=={{int:license-header}}==",
      s"{{$licence}}"
    ) ++ trademark
    val categories = in.categories.map(category => s"[[Category:$category]]")
    (information ++ derived ++ categories).map(_ + "\n").mkString
