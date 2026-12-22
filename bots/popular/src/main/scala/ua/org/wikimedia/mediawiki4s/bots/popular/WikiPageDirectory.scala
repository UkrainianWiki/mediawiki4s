package ua.org.wikimedia.mediawiki4s.bots.popular

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.modules.{Info, Redirects}
import ua.org.wikimedia.mediawiki4s.pageviews.PageId
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.title.Namespace

/** [[PageDirectory]] over the wiki's API, without a login. */
final class WikiPageDirectory(wiki: Wiki[Identity]) extends PageDirectory:

  private lazy val mainPage: String = wiki.site.info.general.mainpage

  def lookup(ids: Vector[PageId]): Map[PageId, PageNow] =
    val pages = wiki.query.pageIds(ids.map(_.value)).prop(Info()).pages.all
    val redirects = pages.collect {
      case PageResult.Found(id, _, title, props, _) if props.info.redirect => id -> title
    }.toMap
    val targets = targetsOf(redirects.values.toVector)
    val found = pages.collect { case PageResult.Found(id, ns, title, _, _) =>
      PageId(id) -> redirects
        .get(id)
        .fold(current(id, ns, title))(from => PageNow.Redirect(targets.get(from)))
    }.toMap
    ids.map(id => id -> found.getOrElse(id, PageNow.Gone)).toMap

  private def current(id: Long, ns: Int, title: String): PageNow =
    if ns == Namespace.Main && title != mainPage then PageNow.Current(Article(PageId(id), title))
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

  /** The wiki's `prop=redirects` of the pages: the redirects that lead to each, in any namespace;
    * interwiki redirects are not there.
    */
  def redirectsOf(ids: Vector[PageId]): Map[PageId, Vector[RedirectPage]] =
    if ids.isEmpty then Map.empty
    else
      wiki.query
        .pageIds(ids.map(_.value))
        .prop(Redirects(Redirects.pageid ++ Redirects.title))
        .pages
        .all
        .collect { case PageResult.Found(id, _, _, props, _) =>
          PageId(id) -> props.redirects.map(row => RedirectPage(PageId(row.pageid), row.title))
        }
        .groupMapReduce((id, _) => id)((_, pages) => pages)(_ ++ _)
