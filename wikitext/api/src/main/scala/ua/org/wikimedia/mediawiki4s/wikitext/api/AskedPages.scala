package ua.org.wikimedia.mediawiki4s.wikitext.api

import ua.org.wikimedia.mediawiki4s.id.RevisionId
import ua.org.wikimedia.mediawiki4s.title.{PageTitle, Title}

/** Finds the pages that requests name. */
final private[api] class AskedPages(wiki: ServedWiki):

  private val titles = wiki.site.syntax.titles

  /** The page called `text`, for the action `module`. */
  def titleOf(module: String, text: String): Either[ApiFailure, Title] =
    titles
      .read(text)
      .toOption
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

/** The page that a text is taken for; `saved` when it was found by a revision. */
final private[api] case class Context(
    title: PageTitle,
    saved: Option[SavedPage],
    warning: Option[ApiWarning]
)
