package ua.org.wikimedia.mediawiki4s.wikitext.api

import scala.annotation.tailrec

import ua.org.wikimedia.mediawiki4s.id.{PageId, RevisionId}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle, Title, TitleText}
import ua.org.wikimedia.mediawiki4s.wikitext.expand.Titles

/** Finds the pages that requests name. */
final private[api] class AskedPages(wiki: ServedWiki):

  private val titles = wiki.site.syntax.titles
  private val ownTitles = Titles.of(wiki.site)

  /** The page called `text`, for the action `module`. */
  def titleOf(module: String, text: String): Either[ApiFailure, Title] =
    titles
      .read(text)
      .toOption
      .flatMap(ownTitles.onThisWiki)
      .filter(_.interwiki.isEmpty)
      .toRight(ApiFailure(module, "invalidtitle", ApiText("Bad title \"$1\".", text)))

  def named(title: Title): PageTitle = PageTitle(titles.format(title.copy(fragment = None)))

  /** The page of `revision`. */
  def revised(module: String, revision: RevisionId): Either[ApiFailure, SavedPage] =
    wiki
      .saved(PageAsked.Revision(revision))
      .toRight(
        ApiFailure(
          module,
          "nosuchrevid",
          ApiText("There is no revision with ID $1.", revision.value.toString)
        )
      )

  /** The page that `title`, one that the wiki writes, is kept as. */
  def parsed(title: PageTitle): Title =
    titles.parse(title.value).toOption.getOrElse(Title(Namespace.Main, TitleText(title.value)))

  def saved(title: Title): Option[SavedPage] =
    Option.when(canExist(title))(wiki.saved(PageAsked.Title(named(title)))).flatten

  /** Whether a page may be called so: none can that MediaWiki makes itself. */
  private def canExist(title: Title): Boolean = title.ns.value >= 0

  /** The page called `text`. */
  def named(module: String, text: String): Either[ApiFailure, SavedPage] =
    for
      title <- titleOf(module, text)
      _ <- Either.cond(
        canExist(title),
        (),
        ApiFailure(module, "pagecannotexist", ApiText("Namespace doesn't allow actual pages."))
      )
      page <- saved(title).toRight(missing(module))
    yield page

  private def missing(module: String): ApiFailure =
    ApiFailure(module, "missingtitle", ApiText("The page you specified doesn't exist."))

  def numbered(module: String, page: PageId): Either[ApiFailure, SavedPage] =
    wiki
      .saved(PageAsked.Id(page))
      .toRight(
        ApiFailure(
          module,
          "nosuchpageid",
          ApiText("There is no page with ID $1.", page.value.toString)
        )
      )

  /** Where `page` leads to when it is a redirect, and the redirects passed on the way there, that
    * included which leads back to one of them.
    */
  def followed(module: String, page: SavedPage): Either[ApiFailure, (SavedPage, Vector[Passed])] =
    follow(module, page, Vector.empty)

  @tailrec private def follow(
      module: String,
      page: SavedPage,
      passed: Vector[Passed]
  ): Either[ApiFailure, (SavedPage, Vector[Passed])] =
    val target = ownTitles
      .redirect(page.text, wiki.site.syntax)
      .map((title, _) => title)
      .filter(_.interwiki.isEmpty)
    target match
      case None        => Right((page, passed))
      case Some(title) =>
        val step = Passed(page.title, named(title), title.fragment.filter(_.nonEmpty))
        val isKnown = (passed :+ step).exists(_.from == step.to)
        saved(title) match
          case None                  => Left(missing(module))
          case Some(next) if isKnown => Right((next, passed :+ step))
          case Some(next)            => follow(module, next, passed :+ step)

  /** The page that a text is taken for: that of `revision`, or the one called `title`, with a
    * warning when both are given and are not the same.
    */
  def context(
      module: String,
      title: Option[String],
      revision: Option[RevisionId]
  ): Either[ApiFailure, Context] =
    for
      asked <- titleOf(module, title.getOrElse(AskedPages.Default))
      saved <- revision.fold(Right(None))(revised(module, _).map(Some(_)))
    yield
      val name = named(asked)
      val other = saved.filter(one => title.isDefined && one.title != name)
      val warning = other.map: one =>
        ApiWarning(
          module,
          "revwrongpage",
          ApiText("r$1 is not a revision of $2.", one.revision.value.toString, name.value)
        )
      Context(saved.fold(name)(_.title), saved, warning)

private[api] object AskedPages:

  /** What MediaWiki calls the page of a text without a title. */
  private val Default = "API"

/** A redirect that was followed, to the `part` of a page. */
final private[api] case class Passed(from: PageTitle, to: PageTitle, part: Option[String])

/** The page that a text is taken for; `saved` when it was found by a revision. */
final private[api] case class Context(
    title: PageTitle,
    saved: Option[SavedPage],
    warning: Option[ApiWarning]
)
