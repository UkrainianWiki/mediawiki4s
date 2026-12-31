package ua.org.wikimedia.mediawiki4s.bots.topics

import sttp.shared.Identity

import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.dumps.categories.ItemId
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.modules.{PageProps, PagePropsParams}
import ua.org.wikimedia.mediawiki4s.query.PageResult.Found
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}
import ua.org.wikimedia.mediawiki4s.wikimedia.assessments.ProjectPages
import ua.org.wikimedia.mediawiki4s.wikimedia.model.Assessment

/** Where the projects of other wikis are read from. */
trait ProjectSource:

  /** What the source is, for the texts: `the wiki's API`. */
  def line: String

  /** The articles of the project, each once; none for a project that the wiki does not know. What
    * goes wrong is thrown, and then nothing is given.
    */
  def articles(name: ProjectName): Vector[TheirArticle]

object ProjectSource:

  private val ItemProperty = "wikibase_item"

  /** The API of each wiki, which `open` gives by its name (`en.wikipedia`).
    *
    * The project's pages are asked for twice, since the wiki tells their ratings in a list and
    * their items as pages of a generator. A page that is in one of the two alone, since the wiki
    * changed between them, has what that one tells.
    */
  def api(open: String => Wiki[Identity]): ProjectSource = new ProjectSource:

    val line: String = "the wiki's API"

    def articles(name: ProjectName): Vector[TheirArticle] =
      val wiki = open(name.wiki)
      val rated = wiki.pager(ProjectPages(name.project)).all.filter(_.ns == Namespace.Main)
      val items = if rated.isEmpty then Map.empty else itemsOf(wiki, name.project)
      val ratings = rated.map(page => page.id -> page).toMap
      val order = (rated.map(_.id) ++ items.keys).distinct
      order.flatMap { id =>
        val page = ratings.get(id)
        val found = items.get(id)
        val title = page.map(_.title).orElse(found.map((title, _) => title))
        val rating = page.flatMap(_.assessment)
        title.map(
          TheirArticle(
            _,
            found.flatMap((_, item) => item),
            word(rating)(_.quality),
            word(rating)(_.importance)
          )
        )
      }

  private def itemsOf(
      wiki: Wiki[Identity],
      project: String
  ): Map[PageId, (PageTitle, Option[ItemId])] =
    wiki.query
      .generator(ProjectPages(project))
      .prop(PageProps(PagePropsParams().prop(ItemProperty)))
      .pages
      .all
      .collect { case Found(id, Namespace.Main, title, found, _) =>
        id -> (title, found.pageprops.get(ItemProperty).flatMap(ItemId.parse))
      }
      .toMap

  private def word(rating: Option[Assessment])(of: Assessment => String): Option[String] =
    rating.map(of).map(_.trim).filter(_.nonEmpty)
