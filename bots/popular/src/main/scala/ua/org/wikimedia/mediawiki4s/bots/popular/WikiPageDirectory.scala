package ua.org.wikimedia.mediawiki4s.bots.popular

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.modules.{Backlinks, BacklinksParams, Info}
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.title.Namespace

/** [[PageDirectory]] over the wiki's API, without a login. */
final class WikiPageDirectory(wiki: Wiki[Identity]) extends PageDirectory:

  private lazy val mainPage: String = wiki.site.info.general.mainpage

  def lookup(ids: Vector[Long]): Map[Long, PageNow] =
    val pages = wiki.query.pageIds(ids).prop(Info()).pages.all
    val redirects = pages.collect {
      case PageResult.Found(id, _, title, props, _) if props.info.redirect => id -> title
    }.toMap
    val targets = targetsOf(redirects.values.toVector)
    val found = pages.collect { case PageResult.Found(id, ns, title, _, _) =>
      id -> redirects
        .get(id)
        .fold(current(id, ns, title))(from => PageNow.Redirect(targets.get(from)))
    }.toMap
    ids.map(id => id -> found.getOrElse(id, PageNow.Gone)).toMap

  private def current(id: Long, ns: Int, title: String): PageNow =
    if ns == Namespace.Main && title != mainPage then PageNow.Current(Article(id, title))
    else PageNow.NotArticle

  /** The articles that redirects lead to, by the redirect's title. */
  private def targetsOf(titles: Vector[String]): Map[String, Article] =
    if titles.isEmpty then Map.empty
    else
      wiki.query
        .titles(titles)
        .redirects()
        .prop(Info())
        .batches
        .all
        .flatMap { batch =>
          val articles = batch.pages.collect { case PageResult.Found(id, ns, title, _, _) =>
            title -> current(id, ns, title)
          }.toMap
          for
            from <- batch.titles.redirects.keys
            article <- articles.get(batch.titles.resolve(from)).collect {
              case PageNow.Current(article) => article
            }
          yield from -> article
        }
        .toMap

  /** The wiki lists the redirects that link to the title anywhere; those that lead elsewhere are
    * dropped.
    */
  def redirectsTo(article: Article): Vector[String] =
    val linking = wiki
      .pager(
        Backlinks(
          BacklinksParams().title(article.title).filterredir(BacklinksParams.Filterredir.Redirects)
        )
      )
      .all
    if linking.isEmpty then Vector.empty
    else
      val now = lookup(linking.map(_.pageId))
      linking
        .filter(link =>
          now.get(link.pageId).exists {
            case PageNow.Redirect(target) => target.exists(_.pageId == article.pageId)
            case _                        => false
          }
        )
        .map(_.title)
