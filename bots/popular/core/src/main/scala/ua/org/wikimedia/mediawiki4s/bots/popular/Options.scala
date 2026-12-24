package ua.org.wikimedia.mediawiki4s.bots.popular

import java.io.IOException
import java.nio.file.{Files, Path}
import java.time.LocalDate

import ua.org.wikimedia.mediawiki4s.bots.popular.cards.{CardSvg, Cards}
import ua.org.wikimedia.mediawiki4s.bots.popular.publish.{CardFiles, Titles}
import ua.org.wikimedia.mediawiki4s.pageviews.{DumpFile, Dumps}

/** How the list is written. */
enum Format:
  case Text, Wiki, Tsv

/** The cards to write beside the list.
  *
  * @param folder
  *   where the four SVG cards and the sheet go
  * @param barWidth
  *   the longest bar of the Figma template the sheet fills, in pixels; the square card's when
  *   `None`
  * @param rows
  *   the rows a card holds, one of [[CardSvg.RowRange]]
  */
final case class CardOptions(folder: Path, barWidth: Option[Int], rows: Int)

/** What to publish, to the counted wiki and to Wikimedia Commons.
  *
  * @param listPage
  *   the page of the counted wiki the list goes on, if it is published
  * @param cards
  *   how the cards are uploaded to Commons, if they are
  * @param confirm
  *   whether to publish; without it what would be published is only shown
  */
final case class Publish(listPage: Option[String], cards: Option[CardPublish], confirm: Boolean)

/** How the cards are uploaded to Wikimedia Commons, made only by [[CardPublish.apply]], which every
  * front end goes through, so a category is always kept by its name alone.
  *
  * @param prefix
  *   what the files' names start with; [[CardFiles.defaultPrefix]] when `None`
  * @param licence
  *   the licence's template on Commons, by its name or as `{{name}}`
  * @param categories
  *   the categories on Commons the files are put in, by their names without `Category:`
  *   ([[CardPublish.category]] has taken it off a name given with it)
  * @param replace
  *   whether a file that is there already is uploaded over
  */
final case class CardPublish private (
    prefix: Option[String],
    licence: String,
    categories: Vector[String],
    replace: Boolean
)

object CardPublish:
  /** The licence of the cards unless another is asked for. */
  val DefaultLicence: String = "Cc-by-sa-4.0"

  /** How the cards are uploaded, each of `categories` by its name ([[category]]). */
  def apply(
      prefix: Option[String],
      licence: String,
      categories: Vector[String],
      replace: Boolean
  ): CardPublish =
    new CardPublish(prefix, licence, categories.map(category), replace)

  /** The namespace's canonical English name, which a category may be given with. */
  private val CategoryPrefix = "category:"

  /** A category's `name` as given, without white space at either end and without the canonical
    * `Category:` (in any case) it may start with; a localised prefix is left as it is.
    */
  def category(name: String): String =
    val trimmed = name.trim
    if trimmed.regionMatches(true, 0, CategoryPrefix, 0, CategoryPrefix.length) then
      trimmed.drop(CategoryPrefix.length).trim
    else trimmed

/** A setting a rule is about; each front end names it its own way. */
enum Field:
  case Wiki, From, To, Top, MinViews, Spare, FlagBelow, FlagAbove, Connections, CardRows,
    BarWidth, ReviewIn, ReviewOut, Out, Cards, PublishList, PublishCards, CardPrefix, CardLicence,
    CardCategory

/** A rule a value of [[Options]] breaks.
  *
  * @param fields
  *   the settings it is about
  * @param text
  *   the refusal, given each setting's name
  */
final case class Problem(fields: Vector[Field], text: (Field => String) => String)

/** What was asked for: the settings of a count.
  *
  * @param wiki
  *   the wiki as the dumps name it: its language code and project, `{language}.{project}`
  * @param selection
  *   the articles of the published list
  * @param spare
  *   the articles counted beyond `--top`, to fill the places of those the review leaves out; 0 with
  *   `--min-views`
  * @param review
  *   the review table to apply: what to leave out, and the cards' names
  * @param reviewOut
  *   where the review table is written, filled with this count
  * @param flag
  *   the mobile shares that mark an article for a person to look at
  * @param out
  *   where the list goes; the standard output when `None`
  * @param connections
  *   connections to the dumps' site at once, at most the site's cap
  * @param cards
  *   the cards to write, when asked for
  * @param publish
  *   what to publish, when asked for
  */
final case class Options(
    wiki: String,
    from: LocalDate,
    to: LocalDate,
    selection: Selection,
    spare: Int,
    allTraffic: Boolean,
    review: Option[Path],
    reviewOut: Option[Path],
    flag: MobileFlag,
    format: Format,
    out: Option[Path],
    cache: Path,
    connections: Int,
    cards: Option[CardOptions],
    publish: Option[Publish]
):
  /** The articles to count: the list's and the spare ones. */
  def counted: Selection = selection match
    case Selection.Top(count) => Selection.Top(count + spare)
    case atLeast              => atLeast

object Options:
  /** The articles of a list unless `--top` or `--min-views` say otherwise. */
  val DefaultTop: Int = 50

  /** The articles counted beyond `--top` unless asked otherwise. */
  val DefaultSpare: Int = 50
  private val WikiName = "[a-z][a-z-]*\\.wik[a-z]+".r

  private val PageTitle = "a page's title"
  private val TemplateName = "a template's name"
  private val CategoryName = "a category's name"

  /** The rules `options` breaks, in the order below; none when it may run. `today` is the current
    * day in UTC.
    */
  def problems(options: Options, today: LocalDate): Vector[Problem] =
    val top = options.selection match
      case Selection.Top(count) => Some(count)
      case _                    => None
    val minViews = options.selection match
      case Selection.AtLeast(views) => Some(views)
      case _                        => None
    val cardRows = options.cards.map(_.rows)
    val barWidth = options.cards.flatMap(_.barWidth)
    val below = options.flag.below
    val above = options.flag.above
    val most = Dumps.SiteConnections
    val listPage = options.publish.flatMap(_.listPage)
    val cardPublish = options.publish.flatMap(_.cards)
    val licence = cardPublish.map(cards => CardFiles.licenceTemplate(cards.licence))
    val categories = cardPublish.fold(Vector.empty[String])(_.categories)
    Vector(
      rule(!WikiName.matches(options.wiki), Field.Wiki)(name =>
        s"${name(Field.Wiki)} is a language code and a project, {language}.{project}"
      ),
      rule(options.from.isBefore(DumpFile.Earliest), Field.From)(_ =>
        s"page views are counted from ${DumpFile.Earliest.toString}"
      ),
      rule(options.to.isBefore(options.from), Field.From, Field.To)(_ =>
        "the last day is before the first"
      ),
      rule(!options.to.isBefore(today), Field.From, Field.To)(name =>
        s"the period must end before today, ${today.toString} (UTC); give ${name(Field.From)} " +
          s"and ${name(Field.To)}"
      ),
      rule(top.exists(_ < 1), Field.Top)(name => s"${name(Field.Top)} is at least 1"),
      rule(minViews.exists(_ < 1), Field.MinViews)(name =>
        s"${name(Field.MinViews)} is at least 1"
      ),
      rule(options.spare < 0, Field.Spare)(name => s"${name(Field.Spare)} is at least 0"),
      rule(top.exists(_.toLong + options.spare > Int.MaxValue), Field.Top, Field.Spare)(name =>
        s"${name(Field.Top)} and ${name(Field.Spare)} together are too many articles"
      ),
      percentRule(below, Field.FlagBelow),
      percentRule(above, Field.FlagAbove),
      rule(
        MobileFlag.Range.contains(below) && MobileFlag.Range.contains(above) && below >= above,
        Field.FlagBelow,
        Field.FlagAbove
      )(name => s"${name(Field.FlagBelow)} is less than ${name(Field.FlagAbove)}"),
      rule(options.connections < 1 || options.connections > most, Field.Connections)(name =>
        s"${name(Field.Connections)} is 1 to ${most.toString}: the dumps' site blocks more"
      ),
      rule(cardRows.exists(!CardSvg.RowRange.contains(_)), Field.CardRows)(name =>
        s"${name(Field.CardRows)} is ${CardSvg.RowRange.start.toString} to " +
          s"${CardSvg.RowRange.end.toString}: more would set the names too small"
      ),
      rule(
        cardRows.exists(rows =>
          CardSvg.RowRange.contains(rows) && top.exists(count => count >= 1 && rows > count)
        ),
        Field.CardRows,
        Field.Top
      )(name => s"${name(Field.CardRows)} is at most ${name(Field.Top)}"),
      rule(barWidth.exists(_ < 1), Field.BarWidth)(name =>
        s"${name(Field.BarWidth)} is at least 1"
      ),
      rule(!filesApart(options), Field.Out, Field.ReviewOut, Field.ReviewIn, Field.Cards)(name =>
        s"${name(Field.Out)}, ${name(Field.ReviewOut)} and ${name(Field.Cards)} are all " +
          s"different, and ${name(Field.ReviewIn)} is none of them but " +
          s"${name(Field.ReviewOut)}: give each its place"
      ),
      rule(listPage.exists(_.isBlank), Field.PublishList)(name =>
        s"${name(Field.PublishList)} is a page's title, not a blank"
      ),
      titleProblem(listPage.toVector, PageTitle, Field.PublishList),
      cardPrefixProblem(options),
      rule(licence.exists(_.isBlank), Field.CardLicence)(name =>
        s"${name(Field.CardLicence)} is a licence template's name, not a blank"
      ),
      titleProblem(licence.toVector, TemplateName, Field.CardLicence),
      rule(categories.exists(_.isBlank), Field.CardCategory)(name =>
        s"${name(Field.CardCategory)} is a category's name, not a blank"
      ),
      rule(categories.exists(_.startsWith(":")), Field.CardCategory)(name =>
        s"${name(Field.CardCategory)} is a category's name, without a leading ':'"
      ),
      titleProblem(categories, CategoryName, Field.CardCategory)
    ).flatten

  /** Why the first of `titles` that cannot be `what` cannot, named by `field`; a blank one is the
    * blank rule's.
    */
  private def titleProblem(titles: Vector[String], what: String, field: Field): Option[Problem] =
    titles
      .filterNot(_.isBlank)
      .flatMap(Titles.problem(_, what))
      .headOption
      .map(reason => Problem(Vector(field), name => s"${name(field)}: $reason"))

  /** Why the cards' files cannot be named: by the prefix given, or else by the default one of the
    * wiki and period, which is read only for a wiki's name that is one.
    */
  private def cardPrefixProblem(options: Options): Option[Problem] =
    options.publish.flatMap(_.cards).flatMap { cards =>
      cards.prefix match
        case Some(prefix) =>
          CardFiles
            .nameProblem(prefix)
            .map(reason =>
              Problem(Vector(Field.CardPrefix), name => s"${name(Field.CardPrefix)}: $reason")
            )
        case None =>
          Option
            .when(WikiName.matches(options.wiki))(
              CardFiles.defaultPrefix(options.wiki, options.from, options.to)
            )
            .flatMap(CardFiles.nameProblem)
            .map(reason =>
              Problem(
                Vector(Field.PublishCards, Field.CardPrefix),
                name =>
                  s"${name(Field.PublishCards)} names the files after the wiki: $reason; " +
                    s"give ${name(Field.CardPrefix)}"
              )
            )
    }

  private def rule(broken: Boolean, fields: Field*)(
      text: (Field => String) => String
  ): Option[Problem] =
    Option.when(broken)(Problem(fields.toVector, text))

  private def percentRule(share: Int, field: Field): Option[Problem] =
    rule(!MobileFlag.Range.contains(share), field)(name =>
      s"${name(field)} is a whole percent, 0 to 100"
    )

  /** The file a path names, links followed: its real path when it exists, else its folder's real
    * path with its name, so two paths to one file compare equal.
    */
  private def identity(path: Path): Path =
    val absolute = path.toAbsolutePath.normalize
    def real(p: Path): Option[Path] =
      try Option.when(Files.exists(p))(p.toRealPath())
      catch case _: IOException => None
    real(absolute)
      .orElse(
        Option(absolute.getParent).flatMap(real).map(_.resolve(absolute.getFileName.toString))
      )
      .getOrElse(absolute)

  /** Whether the list, the review table and the cards go to different files, so none replaces
    * another, and none of them replaces the review read in, which may only be the one written.
    */
  private def filesApart(options: Options): Boolean =
    def absolute(path: Path) = identity(path)
    val written = (options.out.toVector ++ options.reviewOut ++
      options.cards.toVector.flatMap(card => Cards.files(card.folder))).map(absolute)
    val review = options.review.map(absolute).filterNot(options.reviewOut.map(absolute).contains)
    written.distinct.size == written.size && review.forall(!written.contains(_))
