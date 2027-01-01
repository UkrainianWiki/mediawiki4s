package ua.org.wikimedia.mediawiki4s.bots.popular

import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

import sttp.shared.Identity
import ua.org.wikimedia.mediawiki4s.Wiki
import ua.org.wikimedia.mediawiki4s.id.PageId
import ua.org.wikimedia.mediawiki4s.modules.*
import ua.org.wikimedia.mediawiki4s.query.{PageResult, TitleMap}
import ua.org.wikimedia.mediawiki4s.title.{Namespace, PageTitle}

/** [[PageDirectory]] over the wiki's API, read as `wiki` reads: logged in when it is. How far its
  * reads are is told to `advanced`, after each answer.
  */
final class WikiPageDirectory(
    wiki: Wiki[Identity],
    now: () => Instant,
    advanced: Progress => Unit
) extends PageDirectory:
  import WikiPageDirectory.*

  /** A directory that tells nobody how far it is. */
  def this(wiki: Wiki[Identity], now: () => Instant) = this(wiki, now, _ => ())

  // How many pages have been looked up, over all the rounds of a count.
  private val looked = AtomicLong(0)

  private lazy val mainPage: PageTitle = wiki.site.info.general.mainpage

  def lookup(ids: Vector[PageId]): Map[PageId, PageNow] =
    advanced(Progress(Phase.Articles, looked.get, None))
    val pages = wiki.query.pageIds(ids).prop(Info()).pages.all
    val redirects = pages.collect {
      case PageResult.Found(id, _, title, props, _) if props.info.redirect => id -> title
    }.toMap
    advanced(Progress(Phase.Articles, looked.addAndGet(ids.size.toLong), None))
    val targets = targetsOf(redirects.values.toVector)
    val found = pages.collect { case PageResult.Found(id, ns, title, _, _) =>
      id -> redirects
        .get(id)
        .fold(current(id, ns, title))(from => PageNow.Redirect(targets.get(from)))
    }.toMap
    ids.map(id => id -> found.getOrElse(id, PageNow.Gone)).toMap

  private def current(id: PageId, ns: Namespace, title: PageTitle): PageNow =
    if ns == Namespace.Main && title != mainPage then PageNow.Current(Article(id, title))
    else PageNow.NotArticle

  /** The articles that redirects lead to, by the redirect's title. */
  private def targetsOf(titles: Vector[PageTitle]): Map[PageTitle, Article] =
    resolvedBy(titles, _ => ()).collect { case (title, Resolution(Some(article), _)) =>
      title -> article
    }

  /** Where the titles one batch was asked lead: those it normalized, converted or followed, and the
    * pages it found; so no title is matched against another batch's pages. A way that ends at a
    * redirect (a loop, which the wiki stops following where a title repeats) leads to no article.
    */
  private def resolvedIn(
      map: TitleMap,
      found: Vector[(PageTitle, PageNow)]
  ): Vector[(PageTitle, Resolution)] =
    val articles = found.toMap
    val asked =
      map.normalized.keySet ++ map.converted.keySet ++ map.redirects.keySet ++ articles.keySet
    asked.toVector.map { title =>
      val path = map.path(title)
      val article = articles.get(path.last).collect { case PageNow.Current(found) => found }
      title -> Resolution(article, path.drop(1))
    }

  def resolve(titles: Vector[PageTitle]): Map[PageTitle, Resolution] =
    resolvedBy(titles, done => advanced(Progress(Phase.Targets, done, Some(titles.size.toLong))))

  /** [[resolve]], telling `done` how many of the titles the answers so far cover. */
  private def resolvedBy(
      titles: Vector[PageTitle],
      done: Long => Unit
  ): Map[PageTitle, Resolution] =
    if titles.isEmpty then Map.empty
    else
      done(0)
      // The titles are asked in their order, so the last one an answer names tells how far it is.
      val places = titles.zipWithIndex.toMap
      val pager = wiki.query.titles(titles).redirects().prop(Info()).batches
      val resolved = pager
        .foldLeft(Vector.empty[(PageTitle, Resolution)]) { (before, batch) =>
          val named = batch.titles.normalized.keySet ++ batch.titles.converted.keySet ++
            batch.titles.redirects.keySet ++ batch.pages.flatMap(_.title)
          named.flatMap(places.get).maxOption.foreach(last => done(last + 1L))
          before ++ resolvedIn(
            batch.titles,
            batch.pages.collect {
              case PageResult.Found(id, ns, title, props, _) if !props.info.redirect =>
                title -> current(id, ns, title)
            }
          )
        }
        .toMap
      titles.map(title => title -> resolved.getOrElse(title, Resolution(None, Vector.empty))).toMap

  /** Read from the wiki's recent changes and logs since `since` (MediaWiki core's rules, which the
    * bot's README cites): an edit that turns a redirect into another page is tagged
    * `mw-removed-redirect`, or `mw-blank` when it blanks it; a page made a redirect or retargeted
    * is in the recent changes of pages that are redirects now; an article created at a title that
    * led nowhere is a new page; a deletion keeps the page's id in the deletion log, and a page
    * moved, restored, imported or merged is asked about by the titles its log names, since a log
    * entry does not say whether the page is a redirect now (an import writes no recent change at
    * all).
    */
  def redirectChangesSince(since: Instant): RedirectChanges =
    import RecentChangesParams.{Show, Type}
    val recent = RecentChangesParams().start(since).dir(RecentChangesParams.Dir.Newer)
    val lists = AtomicLong(0)
    def read[A](list: => A): A =
      val found = list
      advanced(Progress(Phase.Changes, lists.incrementAndGet(), Some(ChangeLists)))
      found
    advanced(Progress(Phase.Changes, 0, Some(ChangeLists)))
    val redirectsNow = read(changed(recent.show(Show.Redirect).`type`(Type.Edit, Type.New)))
    val unredirected = ChangeTags.flatMap(tag => read(changed(recent.tag(tag).`type`(Type.Edit))))
    val created = read(createdSince(recent))
    val logged = LoggedKinds.flatMap(kind => read(entries(kind, since)))
    val now = read(pagesAt(logged.flatMap(_.ask).distinct))
    val redirectsThere = now.collect { case Now(id, title, true) => RedirectPage(id, title) }
    RedirectChanges(
      removed = (unredirected.map(_.pageId) ++ logged.flatMap(_.removed) ++
        now.collect { case Now(id, _, false) => id }).toSet,
      redirects = newestOf(redirectsNow ++ redirectsThere),
      touched = (redirectsNow.map(_.title) ++ unredirected.map(_.title) ++ created ++
        logged.flatMap(_.touched)).toSet,
      hidden = logged.count(_.hidden)
    )

  /** The titles of the articles created in the recent changes `recent` asks for. */
  private def createdSince(recent: RecentChangesParams): Vector[PageTitle] =
    import RecentChangesParams.{Show, Type}
    wiki
      .pager(
        RecentChanges(
          RecentChanges.title,
          recent.`type`(Type.New).namespace(Namespace.Main).show(Show.NotRedirect)
        )
      )
      .foldLeft(Vector.empty[PageTitle])((seen, change) => seen ++ change.title)

  /** The pages of the recent changes `params` asks for, oldest first, with the title of each. */
  private def changed(params: RecentChangesParams): Vector[RedirectPage] =
    wiki
      .pager(RecentChanges(RecentChanges.ids ++ RecentChanges.title, params))
      .foldLeft(Vector.empty[RedirectPage]) { (seen, change) =>
        (change.pageid, change.title) match
          case (Some(id), Some(title)) => seen :+ RedirectPage(id, title)
          case _                       => seen
      }

  /** The entries of the log `kind` since `since`, each as what it changed. */
  private def entries(kind: LogEventsParams.Type, since: Instant): Vector[Logged] =
    val fields = LogEvents.ids ++ LogEvents.title ++ LogEvents.`type`
    val params = LogEventsParams().`type`(kind).start(since).dir(LogEventsParams.Dir.Newer)
    if kind == LogEventsParams.Type.Move then
      wiki.pager(LogEvents(fields ++ LogEvents.details, params)).foldLeft(Vector.empty[Logged]) {
        (seen, entry) =>
          val target =
            entry.params.flatMap(_.value.get(MoveTarget)).flatMap(_.strOpt).map(PageTitle(_))
          seen :+ entry.title.fold(Logged.Hidden)(title => Logged.asked(title +: target.toVector))
      }
    else
      wiki.pager(LogEvents(fields, params)).foldLeft(Vector.empty[Logged]) { (seen, entry) =>
        val deletion = kind == LogEventsParams.Type.Delete
        val logged =
          if deletion && Deletions.contains(entry.action) then
            entry.title.fold(Logged.Hidden)(title =>
              Logged(Vector.empty, entry.logpage.toVector, Vector(title), hidden = false)
            )
          else if deletion && entry.action != Restore then Logged.Unchanged
          else entry.title.fold(Logged.Hidden)(title => Logged.asked(Vector(title)))
        seen :+ logged
      }

  /** The pages at `titles` now, without following redirects; a title without a page is left out. */
  private def pagesAt(titles: Vector[PageTitle]): Vector[Now] =
    if titles.isEmpty then Vector.empty
    else
      wiki.query.titles(titles).prop(Info()).pages.all.collect {
        case PageResult.Found(id, _, title, props, _) => Now(id, title, props.info.redirect)
      }

  def redirectTargets(): RedirectTargets =
    val builder = RedirectTargets.builder(now(), RedirectSource.Api)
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

private object WikiPageDirectory:

  /** The tags MediaWiki gives an edit that leaves a redirect another page
    * (`ContentHandler::getChangeType`: blanking is tested first, so a blanked redirect has
    * `mw-blank`).
    */
  private val ChangeTags = Vector("mw-removed-redirect", "mw-blank")

  /** The logs whose entries can make or unmake a redirect. */
  private val LoggedKinds = Vector(
    LogEventsParams.Type.Delete,
    LogEventsParams.Type.Move,
    LogEventsParams.Type.Import,
    LogEventsParams.Type.Merge
  )

  /** What [[WikiPageDirectory.redirectChangesSince]] reads: the pages that are redirects now, those
    * of each tag, the new articles, each log, and the logged pages as they are.
    */
  private val ChangeLists = (ChangeTags.size + LoggedKinds.size + 3).toLong

  /** The deletion log's actions that delete a page; `delete_redir` deletes the redirect a page is
    * moved over.
    */
  private val Deletions = Set("delete", "delete_redir", "delete_redir2")

  /** The deletion log's action that restores a page. */
  private val Restore = "restore"

  /** The move log's parameter naming where the page went, with its namespace's prefix. */
  private val MoveTarget = "target_title"

  /** What one log entry changed: the titles to ask about, the ids it removed and the titles it
    * touched; `hidden` when the reader may not see its page.
    */
  private final case class Logged(
      ask: Vector[PageTitle],
      removed: Vector[PageId],
      touched: Vector[PageTitle],
      hidden: Boolean
  )

  private object Logged:
    val Unchanged: Logged = Logged(Vector.empty, Vector.empty, Vector.empty, hidden = false)
    val Hidden: Logged = Logged(Vector.empty, Vector.empty, Vector.empty, hidden = true)
    def asked(titles: Vector[PageTitle]): Logged =
      Logged(titles, Vector.empty, titles, hidden = false)

  /** A page as it is now: its id, its title and whether it is a redirect. */
  private final case class Now(id: PageId, title: PageTitle, redirect: Boolean)

  /** Each page once, with the title of its last appearance, in the order of its first. */
  private def newestOf(pages: Vector[RedirectPage]): Vector[RedirectPage] =
    val newest = pages.groupMapReduce(_.pageId)(identity)((_, later) => later)
    pages.map(_.pageId).distinct.map(newest)
