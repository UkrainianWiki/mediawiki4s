package ua.org.wikimedia.mediawiki4s.bots.popular

import java.time.Instant

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.modules.{AllRedirects, AllRedirectsParams, Info, Redirects}
import ua.org.wikimedia.mediawiki4s.query.PageResult
import ua.org.wikimedia.mediawiki4s.title.Namespace

/** [[PageDirectory]] over the wiki's API, without a login. */
final class WikiPageDirectory(wiki: Wiki[Identity], now: () => Instant) extends PageDirectory:

  private lazy val mainPage: String = wiki.site.info.general.mainpage

  def lookup(ids: Vector[PageId]): Map[PageId, PageNow] =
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

  private def current(id: PageId, ns: Int, title: String): PageNow =
    if ns == Namespace.Main && title != mainPage then PageNow.Current(Article(id, title))
    else PageNow.NotArticle

  /** The articles that redirects lead to, by the redirect's title. */
  private def targetsOf(titles: Vector[String]): Map[String, Article] =
    articlesAt(titles).collect { case (title, Some(article)) => title -> article }

  def articlesAt(titles: Vector[String]): Map[String, Option[Article]] =
    if titles.isEmpty then Map.empty
    else
      // Each batch resolves the titles it was asked: those it normalized, converted or followed,
      // and the pages it found; so no title is matched against another batch's pages.
      val resolved = wiki.query
        .titles(titles)
        .redirects()
        .prop(Info())
        .batches
        .all
        .flatMap { batch =>
          val articles = batch.pages.collect { case PageResult.Found(id, ns, title, _, _) =>
            title -> current(id, ns, title)
          }.toMap
          val map = batch.titles
          val asked = map.normalized.keySet ++ map.converted.keySet ++ map.redirects.keySet ++
            articles.keySet
          asked.iterator.flatMap(title =>
            articles.get(map.resolve(title)).collect { case PageNow.Current(article) =>
              title -> article
            }
          )
        }
        .toMap
      titles.map(title => title -> resolved.get(title)).toMap

  def redirectTargets(): RedirectTargets =
    val builder = RedirectTargets.builder(now())
    val fields = AllRedirects.ids ++ AllRedirects.title ++ AllRedirects.interwiki
    wiki
      .pager(AllRedirects(fields, AllRedirectsParams().namespace(Namespace.Main)))
      .foldLeft(builder) { (into, row) =>
        if row.interwiki.isEmpty then into.add(row.fromid, row.title)
        into
      }
      .result()

  /** The wiki's `prop=redirects` of the pages: the redirects that lead to each, in any namespace;
    * interwiki redirects are not there.
    */
  def redirectsOf(ids: Vector[PageId]): Map[PageId, Vector[RedirectPage]] =
    if ids.isEmpty then Map.empty
    else
      wiki.query
        .pageIds(ids)
        .prop(Redirects(Redirects.pageid ++ Redirects.title))
        .pages
        .all
        .collect { case PageResult.Found(id, _, _, props, _) =>
          id -> props.redirects.map(row => RedirectPage(row.pageid, row.title))
        }
        .groupMapReduce((id, _) => id)((_, pages) => pages)(_ ++ _)
