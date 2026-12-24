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

  /** What a title cannot hold, and what a file name cannot (`/`, `:` and `\`). */
  private val Forbidden = "#<>[]|{}/:\\"

  /** What MediaWiki refuses in a title, or reads as another character. */
  private val PercentEscape = "%[0-9A-Fa-f]{2}".r
  private val HtmlEntity = "&(?:[\\p{L}\\p{N}]+|#[0-9]+|#[xX][0-9A-Fa-f]+);".r
  private val Signature = "~~~"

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

  /** Why files cannot be named with this prefix: what a name cannot have (a character, a percent
    * escape, an HTML entity or `~~~`), what the wiki would change (a run of spaces or underscores,
    * or one at either end, an empty prefix among them), or a longest name (of any card and period)
    * over 240 bytes; `None` when they can.
    */
  def nameProblem(prefix: String): Option[String] =
    // The entity first: `&#123;` would else be refused for its `#` alone.
    entity(prefix)
      .orElse(forbidden(prefix))
      .orElse(sequence(prefix))
      .orElse(spacing(prefix))
      .orElse(tooLong(prefix))

  private def entity(prefix: String): Option[String] =
    HtmlEntity
      .findFirstIn(prefix)
      .map(found => s"a file name cannot have an HTML entity, such as '$found'")

  private def forbidden(prefix: String): Option[String] =
    prefix
      .find(c => Forbidden.indexOf(c.toInt) >= 0 || c.isControl)
      .map { c =>
        val shown = if c.isControl then f"U+${c.toInt}%04X" else s"'${c.toString}'"
        s"a file name cannot have the character $shown"
      }

  private def sequence(prefix: String): Option[String] =
    PercentEscape
      .findFirstIn(prefix)
      .map(found => s"a file name cannot have a percent escape, such as '$found'")
      .orElse(
        Option.when(prefix.contains(Signature))(s"a file name cannot have '$Signature'")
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

  /** The link from Commons to a page of the counted wiki; `None` for a wiki that is not one of
    * [[InterwikiPrefixes]]' projects, where no link is better than a wrong one.
    */
  private def interwiki(wiki: String, page: String): Option[String] =
    val language = wiki.takeWhile(_ != '.')
    val project = wiki.drop(language.length + 1)
    InterwikiPrefixes.get(project).map(prefix => s"[[:$prefix$language:$page]]")

  /** The wikitext of a card's description page: the information (described in English, and in the
    * wiki's language where the bot has the text), the licences, the logos it is derived from and
    * the categories.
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
    val licence = in.licence.trim.stripPrefix("{{").stripSuffix("}}")
    val derived = Option.when(in.logos.nonEmpty)(in.logos.mkString("{{Derived from|", "|", "}}"))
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
      s"{{$licence}}",
      Trademark
    )
    val categories = in.categories.map(category => s"[[Category:$category]]")
    (information ++ derived ++ categories).map(_ + "\n").mkString
